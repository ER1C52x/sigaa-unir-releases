package br.unir.sigaa.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import br.unir.sigaa.app.CourseSection
import br.unir.sigaa.app.MainUiState
import br.unir.sigaa.app.ui.components.*
import br.unir.sigaa.sdk.CourseSummary
import br.unir.sigaa.sdk.ScheduleSlot
import br.unir.sigaa.sdk.SigaaScheduleDecoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CoursesScreen(
    state: MainUiState,
    selectedCourseId: String? = null,
    onRefresh: () -> Unit,
    onReconnectOnline: () -> Unit = {},
    onOpenCourse: (CourseSummary) -> Unit,
    onOpenCourseSection: (CourseSummary, CourseSection) -> Unit = { c, _ -> onOpenCourse(c) },
    onOpenSchedule: () -> Unit,
    onOpenNotifications: () -> Unit = {},
    onOpenActivitiesTab: () -> Unit = {},
    onOpenGlobalSearch: () -> Unit = {},
    onOpenStudentIdCard: () -> Unit = {},
    onToggleShowIntegralization: (Boolean) -> Unit = {},
    onToggleShowClassNow: (Boolean) -> Unit = {},
    onToggleShowScheduleCard: (Boolean) -> Unit = {},
    onToggleShowHighlightsCard: (Boolean) -> Unit = {},
    onOpenUpdate: (String) -> Unit = {},
    onDismissUpdate: () -> Unit = {},
    loadImageBytes: suspend (String) -> ByteArray?,
) {
    val haptics = rememberSigaaHaptics()
    var showPastCoursesSheet by rememberSaveable { mutableStateOf(false) }
    var showUpcomingCoursesSheet by rememberSaveable { mutableStateOf(false) }
    var showCustomizeHomeSheet by rememberSaveable { mutableStateOf(false) }
    val useTwoColumnCourses = LocalConfiguration.current.screenWidthDp >= 600 && selectedCourseId == null

    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    val greeting = remember {
        when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
            in 5..11 -> "Bom dia"
            in 12..17 -> "Boa tarde"
            else -> "Boa noite"
        }
    }

    val currentCourses = remember(state.courses) {
        state.courses.filter { SigaaScheduleDecoder.isCourseOngoingNow(it) }
    }
    val upcomingCourses = remember(state.courses) {
        state.courses.filter { SigaaScheduleDecoder.isCourseUpcoming(it) }
    }
    val pastCourses = remember(state.courses) {
        state.courses.filter { !it.isCurrent || (it.isCurrent && SigaaScheduleDecoder.hasCourseEnded(it.schedule)) }
    }

    val todayCalDay = remember { Calendar.getInstance().get(Calendar.DAY_OF_WEEK) }
    val currentSlots = remember(currentCourses) {
        SigaaScheduleDecoder.decodeAllActiveOn(currentCourses)
    }
    val todaySlots = remember(currentSlots, todayCalDay) {
        currentSlots.filter { it.dayOfWeek == todayCalDay }
    }
    val nextDaySlots = remember(currentSlots, todayCalDay) {
        if (todaySlots.isNotEmpty() || currentSlots.isEmpty()) {
            emptyList()
        } else {
            val orderedDays = (1..7).map { offset ->
                ((todayCalDay - 1 + offset) % 7) + 1
            }
            val nextDay = orderedDays.firstOrNull { d -> currentSlots.any { it.dayOfWeek == d } }
            if (nextDay != null) currentSlots.filter { it.dayOfWeek == nextDay } else emptyList()
        }
    }

    // Modo "Aula Agora": detecta aula em andamento ou prestes a começar (<= 15 min)
    val liveClassInfo = remember(todaySlots, currentCourses) {
        val now = Calendar.getInstance()
        val nowMins = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
        val rangeRegex = Regex("""(\d{2}):(\d{2})\s*[-–]\s*(\d{2}):(\d{2})""")
        todaySlots.firstNotNullOfOrNull { slot ->
            val m = rangeRegex.find(slot.timeRange) ?: return@firstNotNullOfOrNull null
            val start = m.groupValues[1].toInt() * 60 + m.groupValues[2].toInt()
            val end = m.groupValues[3].toInt() * 60 + m.groupValues[4].toInt()
            val course = currentCourses.firstOrNull { it.frontEndIdTurma == slot.frontEndIdTurma }
                ?: return@firstNotNullOfOrNull null
            when {
                nowMins in start..end -> Triple(slot, course, "EM ANDAMENTO • termina às ${m.groupValues[3]}:${m.groupValues[4]}")
                start - nowMins in 1..15 -> Triple(slot, course, "COMEÇA EM ${start - nowMins} MIN")
                else -> null
            }
        }
    }

    val pendingActivities = remember(state.customPosts) {
        state.customPosts.filter { !it.completed }.take(3)
    }
    val isRefreshingCourses = state.isLoadingCourses || state.isSyncingBackground || state.isRenewingSession

    if (showCustomizeHomeSheet) {
        ModalBottomSheet(
            onDismissRequest = { showCustomizeHomeSheet = false },
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Personalizar Tela Inicial",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Escolha quais blocos ficam visíveis no topo da aba Turmas.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                HomeToggleRow("Barra de Integralização do curso", state.homeShowIntegralization) {
                    haptics.toggle(it)
                    onToggleShowIntegralization(it)
                }
                HomeToggleRow("Modo \"Aula Agora\" (atalhos ao vivo)", state.homeShowClassNow) {
                    haptics.toggle(it)
                    onToggleShowClassNow(it)
                }
                HomeToggleRow("Card de Horários / Próximas Aulas", state.homeShowScheduleCard) {
                    haptics.toggle(it)
                    onToggleShowScheduleCard(it)
                }
                HomeToggleRow("Novidades e entregas das turmas", state.homeShowHighlightsCard) {
                    haptics.toggle(it)
                    onToggleShowHighlightsCard(it)
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = WindowInsets.statusBars,
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Sigaa",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        state.profile?.currentSemester?.takeIf { it.isNotBlank() }?.let { sem ->
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            ) {
                                Text(
                                    text = sem,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                },
                actions = {
                    // Pílula discreta de expiração / renovação automática da sessão (Item 3.2)
                    AnimatedVisibility(
                        visible = state.isRenewingSession || state.sessionExpiringMinutes != null,
                        enter = fadeIn(),
                        exit = fadeOut(),
                    ) {
                        Surface(
                            onClick = {
                                haptics.tap()
                                onRefresh()
                            },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(end = 4.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                if (state.isRenewingSession) {
                                    LoadingIndicator(
                                        modifier = Modifier.size(14.dp),
                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    )
                                } else {
                                    Icon(
                                        Icons.Rounded.Timer,
                                        contentDescription = "Sessão expirando",
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = "${state.sessionExpiringMinutes ?: 1}m",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }
                    }
                    FilledTonalIconButton(onClick = { haptics.tap(); onOpenGlobalSearch() }) {
                        Icon(Icons.Rounded.Search, contentDescription = "Busca Global")
                    }
                    Spacer(Modifier.width(4.dp))
                    FilledTonalIconButton(onClick = { haptics.tap(); onOpenStudentIdCard() }) {
                        Icon(Icons.Rounded.Badge, contentDescription = "Carteirinha Estudantil")
                    }
                    Spacer(Modifier.width(4.dp))
                    BadgedBox(
                        badge = {
                            if (state.unreadNotificationsCount > 0) {
                                Badge { Text("${state.unreadNotificationsCount}") }
                            }
                        }
                    ) {
                        FilledTonalIconButton(onClick = { haptics.tap(); onOpenNotifications() }) {
                            Icon(Icons.Rounded.Notifications, contentDescription = "Notificações")
                        }
                    }
                    Spacer(Modifier.width(4.dp))
                    FilledTonalIconButton(onClick = { haptics.tap(); showCustomizeHomeSheet = true }) {
                        Icon(Icons.Rounded.Tune, contentDescription = "Personalizar Tela Inicial")
                    }
                },
                scrollBehavior = scrollBehavior,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
            )
        },
        containerColor = MaterialTheme.colorScheme.surface,
    ) { innerPadding ->
        ExpressivePullToRefresh(
            isRefreshing = isRefreshingCourses && state.courses.isNotEmpty(),
            onRefresh = {
                haptics.confirm()
                onRefresh()
            },
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Banner de Nova Atualização Disponível no topo da Tela Inicial
                val pendingUpdate = state.availableUpdate?.takeIf {
                    it.mandatory || it.versionCode != state.dismissedUpdateVersionCode
                }
                if (pendingUpdate != null) {
                    item(key = "app_update_banner") {
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(38.dp),
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(Icons.Rounded.SystemUpdate, contentDescription = null, modifier = Modifier.size(20.dp))
                                        }
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Atualização disponível • v${pendingUpdate.versionName}",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.ExtraBold,
                                        )
                                        Text(
                                            text = pendingUpdate.summary.ifBlank {
                                                "Nova versão do SIGAA UNIR pronta para baixar."
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.86f),
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (!pendingUpdate.mandatory) {
                                        IconButton(
                                            onClick = { haptics.tap(); onDismissUpdate() },
                                            modifier = Modifier.size(32.dp),
                                        ) {
                                            Icon(
                                                Icons.Rounded.Close,
                                                contentDescription = "Dispensar aviso",
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                }
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Button(
                                        onClick = {
                                            haptics.confirm()
                                            onOpenUpdate(pendingUpdate.targetOpenUrl)
                                        },
                                        shape = CircleShape,
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                    ) {
                                        Icon(Icons.Rounded.Download, null, Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Baixar v${pendingUpdate.versionName}")
                                    }
                                }
                            }
                        }
                    }
                }

                // Banner Modo Offline / Status do SIGAA com tempo relativo da última sincronização (#15)
                if (state.isOfflineMode || state.isServerSlowOrDown) {
                    item(key = "offline_banner") {
                        val lastSyncText = remember(state.lastSyncedMillis) {
                            if (state.lastSyncedMillis > 0L) {
                                val mins = ((System.currentTimeMillis() - state.lastSyncedMillis) / 60_000L).coerceAtLeast(0)
                                when {
                                    mins < 1 -> "há poucos segundos"
                                    mins < 60 -> "há $mins min"
                                    mins < 1440 -> "há ${mins / 60}h"
                                    else -> "em " + SimpleDateFormat("dd/MM HH:mm", Locale.forLanguageTag("pt-BR"))
                                        .format(Date(state.lastSyncedMillis))
                                }
                            } else "em cache local"
                        }
                        Surface(
                            shape = RoundedCornerShape(22.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.CloudOff,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (state.isOfflineMode) "Modo Offline • Navegação em cache" else "SIGAA UNIR instável",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(
                                        text = "Última sincronização $lastSyncText.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.82f),
                                    )
                                }
                                FilledTonalButton(
                                    onClick = { haptics.tap(); onReconnectOnline() },
                                    shape = CircleShape,
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary,
                                    ),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                ) {
                                    Text("Reconectar", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }

                // Cartão Hero Moderno (Material 3 Expressive) + Integralização Polida
                state.profile?.let { profile ->
                    item(key = "student_hero") {
                        ExpressiveEntrance(index = 0) {
                            val heroBrush = Brush.linearGradient(
                                colors = listOf(
                                    MaterialTheme.colorScheme.primaryContainer,
                                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.82f),
                                ),
                            )
                            Surface(
                                shape = RoundedCornerShape(30.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .background(heroBrush)
                                        .padding(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(14.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                                    ) {
                                        AuthenticatedAvatar(
                                            photoUrl = profile.photoUrl,
                                            fallbackInitials = profile.name,
                                            loadBytes = loadImageBytes,
                                            size = 60.dp,
                                            shape = MaterialShapes.SoftBurst.toShape(),
                                            containerColor = MaterialTheme.colorScheme.primary,
                                            contentColor = MaterialTheme.colorScheme.onPrimary,
                                            reloadNonce = state.photoReloadNonce,
                                        )
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(3.dp),
                                        ) {
                                            Text(
                                                text = "$greeting, ${profile.name.split(" ").firstOrNull().orEmpty()}",
                                                style = MaterialTheme.typography.titleLarge,
                                                fontWeight = FontWeight.ExtraBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = profile.course,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.padding(top = 2.dp),
                                            ) {
                                                Surface(
                                                    shape = CircleShape,
                                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
                                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                                ) {
                                                    Text(
                                                        text = "Mat. ${profile.registration}",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = FontWeight.SemiBold,
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                                    )
                                                }
                                                if (currentCourses.isNotEmpty()) {
                                                    Surface(
                                                        shape = CircleShape,
                                                        color = MaterialTheme.colorScheme.primary,
                                                        contentColor = MaterialTheme.colorScheme.onPrimary,
                                                    ) {
                                                        Text(
                                                            text = "${currentCourses.size} ativa(s)",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontWeight = FontWeight.Bold,
                                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    if (state.homeShowIntegralization) {
                                        profile.completionPercent?.let { pct ->
                                            Surface(
                                                shape = RoundedCornerShape(20.dp),
                                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                                                contentColor = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.fillMaxWidth(),
                                            ) {
                                                Column(
                                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                                ) {
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                        verticalAlignment = Alignment.CenterVertically,
                                                    ) {
                                                        Row(
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                        ) {
                                                            Icon(
                                                                Icons.Rounded.School,
                                                                contentDescription = null,
                                                                tint = MaterialTheme.colorScheme.primary,
                                                                modifier = Modifier.size(16.dp),
                                                            )
                                                            Text(
                                                                text = "Integralização do curso",
                                                                style = MaterialTheme.typography.labelLarge,
                                                                fontWeight = FontWeight.SemiBold,
                                                            )
                                                        }
                                                        StatusPill(
                                                            text = "$pct%",
                                                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                                                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                                        )
                                                    }
                                                    LinearWavyProgressIndicator(
                                                        progress = { (pct / 100f).coerceIn(0f, 1f) },
                                                        modifier = Modifier.fillMaxWidth(),
                                                        color = MaterialTheme.colorScheme.primary,
                                                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Modo "Aula Agora" — Atalho ao vivo para Materiais, Frequência e Notas
                if (state.homeShowClassNow && liveClassInfo != null) {
                    val (liveSlot, liveCourse, liveBadge) = liveClassInfo
                    item(key = "class_now_card") {
                        ExpressiveEntrance(index = 1) {
                            Surface(
                                shape = RoundedCornerShape(26.dp),
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.55f)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(Icons.Rounded.RadioButtonChecked, null, modifier = Modifier.size(18.dp))
                                        Text(
                                            text = "AULA AGORA • $liveBadge",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.ExtraBold,
                                        )
                                    }
                                    Text(
                                        text = liveCourse.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = listOf(liveSlot.timeRange, liveSlot.location).filter { it.isNotBlank() }.joinToString(" • "),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        FilledTonalButton(
                                            onClick = {
                                                haptics.tap()
                                                onOpenCourseSection(liveCourse, CourseSection.MATERIAIS)
                                            },
                                            shape = CircleShape,
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Icon(Icons.Rounded.Folder, null, Modifier.size(15.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Materiais", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                                        }
                                        FilledTonalButton(
                                            onClick = {
                                                haptics.tap()
                                                onOpenCourseSection(liveCourse, CourseSection.FREQUENCIA)
                                            },
                                            shape = CircleShape,
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Icon(Icons.Rounded.EventAvailable, null, Modifier.size(15.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Faltas", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                                        }
                                        FilledTonalButton(
                                            onClick = {
                                                haptics.tap()
                                                onOpenCourseSection(liveCourse, CourseSection.NOTAS)
                                            },
                                            shape = CircleShape,
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Icon(Icons.Rounded.Grade, null, Modifier.size(15.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Notas", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Bloco relevante de Horários das Disciplinas Atuais (Hoje ou Próxima Aula)
                if (state.homeShowScheduleCard && currentCourses.isNotEmpty()) {
                    item(key = "schedule_today_card") {
                        ExpressiveEntrance(index = 2) {
                            val showingToday = todaySlots.isNotEmpty()
                            val displaySlots = if (showingToday) todaySlots else nextDaySlots
                            val headerLabel = when {
                                showingToday -> "Aulas de hoje"
                                displaySlots.isNotEmpty() -> "Próximas aulas (${displaySlots.first().dayName})"
                                else -> "Meus Horários"
                            }
                            Surface(
                                shape = RoundedCornerShape(24.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Icon(
                                                Icons.Rounded.CalendarViewWeek,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                            Text(
                                                text = headerLabel,
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        TextButton(onClick = { haptics.tap(); onOpenSchedule() }) {
                                            Text("Grade semanal")
                                            Icon(Icons.Rounded.ChevronRight, null, Modifier.size(18.dp))
                                        }
                                    }

                                    if (displaySlots.isEmpty()) {
                                        Text(
                                            text = "Toque em \"Grade semanal\" para consultar seus horários decodificados.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    } else {
                                        displaySlots.forEach { slot ->
                                            val courseObj = currentCourses.firstOrNull { it.frontEndIdTurma == slot.frontEndIdTurma }
                                            CompactScheduleSlotRow(
                                                slot = slot,
                                                onClick = courseObj?.let { c -> { haptics.tap(); onOpenCourse(c) } },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Novidades e Entregas reais das disciplinas atuais (Item 2.3)
                val liveFeedPreview = state.sigaaActivitiesFeed.filter { !it.isCompleted }.take(3)
                val recentNewsPreview = state.recentCourseNews.take(2)
                if (state.homeShowHighlightsCard && (liveFeedPreview.isNotEmpty() || recentNewsPreview.isNotEmpty())) {
                    item(key = "live_course_highlights") {
                        ExpressiveEntrance(index = 2) {
                            Surface(
                                shape = RoundedCornerShape(24.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(20.dp))
                                            Text(
                                                text = "Novidades das turmas atuais",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                            )
                                        }
                                        TextButton(onClick = onOpenActivitiesTab) {
                                            Text("Ver todas")
                                        }
                                    }

                                    liveFeedPreview.forEach { act ->
                                        Surface(
                                            onClick = { onOpenCourse(act.course) },
                                            shape = RoundedCornerShape(14.dp),
                                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                                            contentColor = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            ) {
                                                Icon(
                                                    if (act.kind == "Prova") Icons.Rounded.Event else Icons.Rounded.Task,
                                                    contentDescription = null,
                                                    tint = if (act.isUrgent) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                                Column(Modifier.weight(1f)) {
                                                    Text(act.title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    Text(
                                                        "${act.course.code} • ${act.countdownLabel.ifBlank { act.dateLabel }}",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = if (act.isUrgent) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                                Icon(Icons.Rounded.ChevronRight, null, Modifier.size(18.dp))
                                            }
                                        }
                                    }

                                    recentNewsPreview.forEach { item ->
                                        Surface(
                                            onClick = { onOpenCourse(item.course) },
                                            shape = RoundedCornerShape(14.dp),
                                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f),
                                            contentColor = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            ) {
                                                Icon(Icons.Rounded.Campaign, null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(18.dp))
                                                Column(Modifier.weight(1f)) {
                                                    Text(item.news.title, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    Text("${item.course.code} • ${item.news.date}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Pendências relevantes da agenda pessoal
                if (pendingActivities.isNotEmpty()) {
                    item(key = "pending_activities_card") {
                        ExpressiveEntrance(index = 2) {
                            Surface(
                                shape = RoundedCornerShape(24.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                onClick = onOpenActivitiesTab,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Icon(Icons.Rounded.TaskAlt, null, Modifier.size(20.dp))
                                            Text(
                                                text = "Sua agenda (${state.customPosts.count { !it.completed }})",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                            )
                                        }
                                        Icon(Icons.Rounded.ChevronRight, null, Modifier.size(18.dp))
                                    }
                                    pendingActivities.forEach { post ->
                                        Text(
                                            text = "• ${post.title} — ${post.dueDate}${if (post.dueTime.isNotBlank()) " às ${post.dueTime}" else ""}",
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Seção principal: SOMENTE Disciplinas Cursando Atualmente
                item(key = "current_courses_header") {
                    ExpressiveSectionTitle(
                        title = "Cursando atualmente",
                        trailing = if (currentCourses.isNotEmpty()) {
                            "${currentCourses.size} disciplina(s)"
                        } else {
                            state.profile?.currentSemester?.takeIf { it.isNotBlank() } ?: "Semestre atual"
                        },
                    )
                }

                if (state.isLoadingCourses && state.courses.isEmpty()) {
                    item(key = "courses_shimmer_skeleton") { CoursesSkeletonPlaceholder() }
                } else if (state.coursesError != null && state.courses.isEmpty()) {
                    item {
                        ExpressiveEmptyState(
                            icon = Icons.Rounded.CloudOff,
                            title = "Erro ao carregar turmas",
                            subtitle = state.coursesError,
                            actionLabel = "Tentar novamente",
                            onAction = onRefresh,
                        )
                    }
                } else if (currentCourses.isEmpty()) {
                    item(key = "no_current_courses") {
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(22.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.School,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(36.dp),
                                )
                                Text(
                                    text = "Nenhuma disciplina em andamento",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "Você não possui turmas ativas no semestre atual. Suas disciplinas já cursadas ficam organizadas em \"Turmas anteriores\".",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                } else if (useTwoColumnCourses) {
                    val pairs = currentCourses.chunked(2)
                    itemsIndexed(
                        items = pairs,
                        key = { idx, pair -> "curr_row_${idx}_${pair.first().frontEndIdTurma}" },
                    ) { _, pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            pair.forEach { course ->
                                Box(modifier = Modifier.weight(1f)) {
                                    CourseCardItem(
                                        course = course,
                                        index = 0,
                                        totalCount = 1,
                                        isSelected = false,
                                        onClick = { haptics.tap(); onOpenCourse(course) },
                                    )
                                }
                            }
                            if (pair.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                } else {
                    itemsIndexed(
                        items = currentCourses,
                        key = { _, item -> "curr_${item.frontEndIdTurma}" },
                    ) { index, course ->
                        val isSelected = selectedCourseId != null && selectedCourseId == course.frontEndIdTurma
                        CourseCardItem(
                            course = course,
                            index = index,
                            totalCount = currentCourses.size,
                            isSelected = isSelected,
                            onClick = { onOpenCourse(course) },
                        )
                    }
                }

                // Botão discreto para Turmas Futuras / Férias (cujas aulas ainda não iniciaram)
                if (upcomingCourses.isNotEmpty()) {
                    item(key = "upcoming_courses_button") {
                        val earliestStart = remember(upcomingCourses) {
                            upcomingCourses
                                .mapNotNull { SigaaScheduleDecoder.extractDateBounds(it.schedule) }
                                .minByOrNull { it.startDate }
                                ?.startDateFormatted
                        }
                        Spacer(Modifier.height(4.dp))
                        Surface(
                            onClick = { showUpcomingCoursesSheet = true },
                            shape = RoundedCornerShape(22.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 15.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(
                                        Icons.Rounded.Event,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.secondary,
                                    )
                                    Column {
                                        Text(
                                            text = "Turmas futuras / Férias",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        Text(
                                            text = buildString {
                                                append("${upcomingCourses.size} disciplina(s) ainda não iniciada(s)")
                                                if (!earliestStart.isNullOrBlank()) append(" • inicia em $earliestStart")
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                Icon(Icons.Rounded.ChevronRight, contentDescription = "Ver turmas futuras")
                            }
                        }
                    }
                }

                // Botão explícito e organizado para Turmas Anteriores (sem misturar na tela inicial)
                if (pastCourses.isNotEmpty()) {
                    item(key = "past_courses_button") {
                        Spacer(Modifier.height(4.dp))
                        Surface(
                            onClick = { showPastCoursesSheet = true },
                            shape = RoundedCornerShape(22.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 15.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Icon(
                                        Icons.Rounded.HistoryEdu,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                    Column {
                                        Text(
                                            text = "Turmas anteriores",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        Text(
                                            text = "${pastCourses.size} disciplina(s) de semestres passados",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                Icon(Icons.Rounded.ChevronRight, contentDescription = "Ver turmas anteriores")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showUpcomingCoursesSheet) {
        PastCoursesSheet(
            pastCourses = upcomingCourses,
            selectedCourseId = selectedCourseId,
            onOpenCourse = { c ->
                showUpcomingCoursesSheet = false
                onOpenCourse(c)
            },
            onDismiss = { showUpcomingCoursesSheet = false },
        )
    }

    if (showPastCoursesSheet) {
        PastCoursesSheet(
            pastCourses = pastCourses,
            selectedCourseId = selectedCourseId,
            onOpenCourse = { c ->
                showPastCoursesSheet = false
                onOpenCourse(c)
            },
            onDismiss = { showPastCoursesSheet = false },
        )
    }
}

@Composable
private fun CompactScheduleSlotRow(
    slot: ScheduleSlot,
    onClick: (() -> Unit)?,
) {
    val parts = slot.timeRange.split("–", "-").map { it.trim() }
    val startTime = parts.getOrNull(0).orEmpty().ifBlank { slot.rawCode }
    val endTime = parts.getOrNull(1).orEmpty()
    val barColor = when {
        "Manh" in slot.shift -> MaterialTheme.colorScheme.primary
        "Tarde" in slot.shift -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.secondary
    }

    Surface(
        onClick = { onClick?.invoke() },
        enabled = onClick != null,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier.width(52.dp),
                horizontalAlignment = Alignment.End,
            ) {
                Text(
                    text = startTime,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (endTime.isNotBlank()) {
                    Text(
                        text = endTime,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(34.dp)
                    .clip(CircleShape)
                    .background(barColor)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = slot.courseName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = listOf(slot.shift, slot.location.ifBlank { slot.courseCode })
                        .filter { it.isNotBlank() }
                        .joinToString(" • "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (onClick != null) {
                Icon(
                    Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun CourseCardItem(
    course: CourseSummary,
    index: Int,
    totalCount: Int,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    val decodedSchedule = remember(course.schedule) {
        if (course.schedule.isBlank()) ""
        else SigaaScheduleDecoder.decodeCourse(course)
            .groupBy { it.dayName }
            .entries
            .joinToString(" • ") { (day, slots) ->
                "${day.take(3)} ${slots.joinToString("/") { it.timeRange }}"
            }
            .ifBlank { course.schedule }
    }

    ExpressiveEntrance(index = index) {
        SegmentedSurfaceCard(
            index = index,
            totalCount = totalCount,
            onClick = onClick,
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ClickableCourseCodeChip(
                            code = course.code.ifBlank { "TURMA ${course.classNumber}" },
                            onClick = onClick,
                        )
                        if (course.workloadHours.isNotBlank()) {
                            Text(
                                text = course.workloadHours,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Text(
                        text = course.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )

                    if (decodedSchedule.isNotBlank() || course.location.isNotBlank()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Schedule,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = listOfNotNull(
                                    decodedSchedule.takeIf { it.isNotBlank() },
                                    course.location.takeIf { it.isNotBlank() },
                                ).joinToString(" • "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = "Abrir turma",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PastCoursesSheet(
    pastCourses: List<CourseSummary>,
    selectedCourseId: String?,
    onOpenCourse: (CourseSummary) -> Unit,
    onDismiss: () -> Unit,
) {
    val haptics = rememberSigaaHaptics()
    var searchQuery by remember { mutableStateOf("") }
    val filtered = remember(pastCourses, searchQuery) {
        if (searchQuery.isBlank()) {
            pastCourses
        } else {
            pastCourses
                .mapNotNull { c ->
                    val score = br.unir.sigaa.app.data.FlexibleSearchMatcher.scoreMatch(
                        query = searchQuery,
                        primary = c.name,
                        c.code,
                        c.period,
                        c.location,
                        c.schedule,
                    )
                    if (score > 0) score to c else null
                }
                .sortedByDescending { it.first }
                .map { it.second }
        }
    }
    val grouped = remember(filtered) {
        filtered.groupBy { it.period.ifBlank { "Outros" } }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 640.dp)
                .padding(horizontal = 20.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Rounded.HistoryEdu, null, tint = MaterialTheme.colorScheme.primary)
                Column {
                    Text(
                        text = "Turmas Anteriores",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = if (searchQuery.isBlank()) {
                            "${pastCourses.size} disciplina(s) de semestres anteriores"
                        } else {
                            "${filtered.size} de ${pastCourses.size} disciplina(s) encontrada(s)"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Ex.: calculo 2, solos, 2025, codigo...") },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                trailingIcon = {
                    if (searchQuery.isNotBlank()) {
                        IconButton(onClick = { haptics.tap(); searchQuery = "" }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Limpar")
                        }
                    }
                },
                singleLine = true,
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth(),
            )

            if (filtered.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Nenhuma turma encontrada para \"$searchQuery\".",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    grouped.forEach { (period, list) ->
                        item(key = "past_hdr_$period") {
                            ExpressiveSectionTitle("Semestre $period", "${list.size}")
                        }
                        itemsIndexed(list, key = { _, c -> "past_${period}_${c.frontEndIdTurma}" }) { idx, c ->
                            CourseCardItem(
                                course = c,
                                index = idx,
                                totalCount = list.size,
                                isSelected = selectedCourseId == c.frontEndIdTurma,
                                onClick = { haptics.tap(); onOpenCourse(c) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f).padding(end = 12.dp),
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}


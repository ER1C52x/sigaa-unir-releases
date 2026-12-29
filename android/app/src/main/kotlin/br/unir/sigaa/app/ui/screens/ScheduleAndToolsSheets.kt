package br.unir.sigaa.app.ui.screens

import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import br.unir.sigaa.app.notifications.SigaaAlertCategory
import br.unir.sigaa.app.notifications.SigaaNotificationItem
import br.unir.sigaa.app.ui.components.*
import br.unir.sigaa.sdk.CourseSummary
import br.unir.sigaa.sdk.DetailedIndicesReport
import br.unir.sigaa.sdk.SigaaScheduleDecoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ============================================================================
// 1. GRADE DE HORÁRIOS SEMANAL INTERATIVA (Linha do Tempo Clara e Organizada)
// ============================================================================
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun WeeklyScheduleSheet(
    courses: List<CourseSummary>,
    onOpenCourse: (CourseSummary) -> Unit,
    onExportIcs: () -> Unit = {},
    onSharePng: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val periods = remember(courses) {
        courses.map { it.period }.filter { it.isNotBlank() }.distinct()
    }
    var selectedPeriod by remember(periods) {
        mutableStateOf(
            courses.firstOrNull { it.isCurrent }?.period
                ?: periods.firstOrNull().orEmpty()
        )
    }
    val periodCourses = remember(courses, selectedPeriod) {
        courses.filter { it.period == selectedPeriod }
    }
    val allSlots = remember(periodCourses) {
        SigaaScheduleDecoder.decodeAll(periodCourses)
    }
    val days = listOf(
        2 to "Segunda-feira",
        3 to "Terça-feira",
        4 to "Quarta-feira",
        5 to "Quinta-feira",
        6 to "Sexta-feira",
        7 to "Sábado",
    )
    val nowCal = remember { java.util.Calendar.getInstance() }
    val todayCalDay = remember { nowCal.get(java.util.Calendar.DAY_OF_WEEK) }
    val nowMinutes = remember { nowCal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + nowCal.get(java.util.Calendar.MINUTE) }
    var viewFullWeek by remember { mutableStateOf(true) }
    var selectedDay by remember(allSlots) {
        mutableIntStateOf(
            if (allSlots.any { it.dayOfWeek == todayCalDay }) todayCalDay
            else allSlots.firstOrNull()?.dayOfWeek ?: 2
        )
    }

    val liveOrNextToday = remember(allSlots, todayCalDay, nowMinutes) {
        val timeRegex = Regex("""(\d{2}):(\d{2})\s*[-–]\s*(\d{2}):(\d{2})""")
        val todaySlots = allSlots.filter { it.dayOfWeek == todayCalDay }
        todaySlots.mapNotNull { slot ->
            val m = timeRegex.find(slot.timeRange) ?: return@mapNotNull null
            val startMin = (m.groupValues[1].toIntOrNull() ?: 0) * 60 + (m.groupValues[2].toIntOrNull() ?: 0)
            val endMin = (m.groupValues[3].toIntOrNull() ?: 0) * 60 + (m.groupValues[4].toIntOrNull() ?: 0)
            Triple(slot, startMin, endMin)
        }.sortedBy { it.second }.firstOrNull { (_, _, endMin) -> endMin >= nowMinutes }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 680.dp)
                .padding(horizontal = 20.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Rounded.CalendarViewWeek, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Meus Horários",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Semestre $selectedPeriod • ${allSlots.size} horário(s) na semana",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Ações rápidas: Exportar Google Agenda (.ics) e Compartilhar Grade PNG
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    onClick = onExportIcs,
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Rounded.EventAvailable, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Agenda (.ics)", maxLines = 1)
                }
                OutlinedButton(
                    onClick = onSharePng,
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Rounded.Share, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Imagem PNG", maxLines = 1)
                }
            }

            // Destaque visual da Aula Atual ou Próxima Aula de Hoje (#13)
            liveOrNextToday?.let { (slot, startMin, endMin) ->
                val isNow = nowMinutes in startMin..endMin
                val statusLabel = if (isNow) {
                    "● AULA ACONTECENDO AGORA"
                } else {
                    val diff = (startMin - nowMinutes).coerceAtLeast(1)
                    val h = diff / 60
                    val min = diff % 60
                    if (h > 0) "⏱ Próxima aula em ${h}h${if (min > 0) " ${min}min" else ""}" else "⏱ Próxima aula em $min min"
                }
                val matchedCourse = periodCourses.firstOrNull { it.frontEndIdTurma == slot.frontEndIdTurma }
                Surface(
                    onClick = { matchedCourse?.let { onDismiss(); onOpenCourse(it) } },
                    shape = RoundedCornerShape(20.dp),
                    color = if (isNow) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (isNow) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                        )
                        Text(
                            text = slot.courseName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                        Text(
                            text = listOf(slot.timeRange, slot.location.ifBlank { null }).filterNotNull().joinToString(" • "),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }

            // Alternador Semana Completa vs Por Dia
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = viewFullWeek,
                    onClick = { viewFullWeek = true },
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                ) {
                    Text("Semana completa")
                }
                SegmentedButton(
                    selected = !viewFullWeek,
                    onClick = { viewFullWeek = false },
                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                ) {
                    Text("Por dia")
                }
            }

            if (periods.size > 1) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(periods.take(8)) { p ->
                        FilterChip(
                            selected = selectedPeriod == p,
                            onClick = { selectedPeriod = p },
                            label = { Text(p) },
                            shape = CircleShape,
                        )
                    }
                }
            }

            if (!viewFullWeek) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(days) { (dayNum, dayLabel) ->
                        val count = allSlots.count { it.dayOfWeek == dayNum }
                        val shortLabel = dayLabel.take(3)
                        FilterChip(
                            selected = selectedDay == dayNum,
                            onClick = { selectedDay = dayNum },
                            label = {
                                Text(
                                    buildString {
                                        append(shortLabel)
                                        if (dayNum == todayCalDay) append(" • Hoje")
                                        if (count > 0) append(" ($count)")
                                    }
                                )
                            },
                            shape = CircleShape,
                        )
                    }
                }
            }

            if (allSlots.isEmpty()) {
                ExpressiveEmptyState(
                    icon = Icons.Rounded.EventAvailable,
                    title = "Sem horários cadastrados",
                    subtitle = "Nenhuma aula com código de horário foi encontrada no semestre $selectedPeriod.",
                )
            } else if (viewFullWeek) {
                val activeDays = days.filter { (d, _) -> allSlots.any { it.dayOfWeek == d } }
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    activeDays.forEach { (dayNum, dayLabel) ->
                        val daySlots = allSlots.filter { it.dayOfWeek == dayNum }
                        item(key = "day_hdr_$dayNum") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = dayLabel,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    if (dayNum == todayCalDay) {
                                        StatusPill(
                                            text = "Hoje",
                                            containerColor = MaterialTheme.colorScheme.primary,
                                            contentColor = MaterialTheme.colorScheme.onPrimary,
                                        )
                                    }
                                }
                                Text(
                                    text = "${daySlots.size} aula(s)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                        itemsIndexed(daySlots, key = { idx, s -> "wk_${dayNum}_${s.frontEndIdTurma}_$idx" }) { idx, slot ->
                            val courseObj = periodCourses.firstOrNull { it.frontEndIdTurma == slot.frontEndIdTurma }
                            val isLiveSlot = liveOrNextToday?.let { (liveSlot, startMin, endMin) ->
                                dayNum == todayCalDay &&
                                    nowMinutes in startMin..endMin &&
                                    liveSlot.frontEndIdTurma == slot.frontEndIdTurma &&
                                    liveSlot.timeRange == slot.timeRange
                            } == true
                            ScheduleTimelineCard(
                                slot = slot,
                                index = idx,
                                totalCount = daySlots.size,
                                isLiveNow = isLiveSlot,
                                onClick = courseObj?.let { c ->
                                    {
                                        onDismiss()
                                        onOpenCourse(c)
                                    }
                                },
                            )
                        }
                    }
                }
            } else {
                AnimatedContent(
                    targetState = selectedDay,
                    transitionSpec = {
                        (fadeIn() + slideInHorizontally { it / 6 }) togetherWith
                            (fadeOut() + slideOutHorizontally { -it / 6 })
                    },
                    label = "ScheduleDayTransition",
                ) { day ->
                    val daySlots = allSlots.filter { it.dayOfWeek == day }
                    if (daySlots.isEmpty()) {
                        ExpressiveEmptyState(
                            icon = Icons.Rounded.EventAvailable,
                            title = "Dia livre!",
                            subtitle = "Nenhuma aula agendada para este dia no semestre $selectedPeriod.",
                        )
                    } else {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            contentPadding = PaddingValues(bottom = 24.dp),
                        ) {
                            itemsIndexed(daySlots) { idx, slot ->
                                val courseObj = periodCourses.firstOrNull { it.frontEndIdTurma == slot.frontEndIdTurma }
                                val isLiveSlot = liveOrNextToday?.let { (liveSlot, startMin, endMin) ->
                                    day == todayCalDay &&
                                        nowMinutes in startMin..endMin &&
                                        liveSlot.frontEndIdTurma == slot.frontEndIdTurma &&
                                        liveSlot.timeRange == slot.timeRange
                                } == true
                                ScheduleTimelineCard(
                                    slot = slot,
                                    index = idx,
                                    totalCount = daySlots.size,
                                    isLiveNow = isLiveSlot,
                                    onClick = courseObj?.let { c ->
                                        {
                                            onDismiss()
                                            onOpenCourse(c)
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScheduleTimelineCard(
    slot: br.unir.sigaa.sdk.ScheduleSlot,
    index: Int,
    totalCount: Int,
    isLiveNow: Boolean = false,
    onClick: (() -> Unit)?,
) {
    val parts = slot.timeRange.split("–", "-").map { it.trim() }
    val startTime = parts.getOrNull(0).orEmpty().ifBlank { slot.rawCode }
    val endTime = parts.getOrNull(1).orEmpty()
    val shiftColor = when {
        isLiveNow -> MaterialTheme.colorScheme.primary
        "Manh" in slot.shift -> MaterialTheme.colorScheme.primary
        "Tarde" in slot.shift -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.secondary
    }

    SegmentedSurfaceCard(
        index = index,
        totalCount = totalCount,
        onClick = onClick,
        containerColor = if (isLiveNow) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier.width(56.dp),
                horizontalAlignment = Alignment.End,
            ) {
                Text(
                    text = startTime,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (isLiveNow) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                )
                if (endTime.isNotBlank()) {
                    Text(
                        text = endTime,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isLiveNow) {
                            MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(42.dp)
                    .clip(CircleShape)
                    .then(Modifier.padding(0.dp)),
            ) {
                Surface(
                    color = shiftColor,
                    shape = CircleShape,
                    modifier = Modifier.fillMaxSize(),
                ) {}
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                if (isLiveNow) {
                    StatusPill(
                        text = "● AGORA",
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    )
                }
                Text(
                    text = slot.courseName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (slot.courseCode.isNotBlank()) {
                        ClickableCourseCodeChip(
                            code = slot.courseCode,
                            onClick = { onClick?.invoke() },
                        )
                    }
                    Text(
                        text = listOf(slot.shift, slot.location)
                            .filter { it.isNotBlank() }
                            .joinToString(" • "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (onClick != null) {
                Icon(
                    Icons.Rounded.ChevronRight,
                    contentDescription = "Abrir turma",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

// ============================================================================
// 2. DOCUMENTOS OFICIAIS EM PDF (Histórico, Declaração de Vínculo, Atestado)
// ============================================================================
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun OfficialDocumentsSheet(
    isDownloading: Boolean,
    isOfflineMode: Boolean = false,
    cachedDocs: Map<String, br.unir.sigaa.app.data.CachedOfficialDocumentInfo> = emptyMap(),
    onOpenCachedDocument: (br.unir.sigaa.app.data.CachedOfficialDocumentInfo) -> Unit = {},
    onDownloadHistory: () -> Unit,
    onDownloadEnrollmentCert: () -> Unit,
    onDownloadEnrollmentProof: () -> Unit,
    onDismiss: () -> Unit,
) {
    val haptics = br.unir.sigaa.app.ui.components.rememberSigaaHaptics()
    val dateFmt = remember { java.text.SimpleDateFormat("dd/MM HH:mm", Locale.forLanguageTag("pt-BR")) }
    val cachedTranscript = cachedDocs[br.unir.sigaa.app.data.OfficialDocumentKey.TRANSCRIPT.key]
    val cachedCert = cachedDocs[br.unir.sigaa.app.data.OfficialDocumentKey.ENROLLMENT_CERT.key]
    val cachedProof = cachedDocs[br.unir.sigaa.app.data.OfficialDocumentKey.ENROLLMENT_PROOF.key]

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column {
                    Text(
                        text = "Documentos Oficiais (PDF)",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = if (isOfflineMode) "Modo offline • Abra cópias salvas instantaneamente"
                        else "Cópias salvas offline automaticamente após a primeira emissão",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (isDownloading) {
                ExpressiveLoadingState("Gerando PDF oficial no SIGAA...")
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SegmentedSurfaceCard(
                        index = 0,
                        totalCount = 3,
                        onClick = {
                            haptics.tap()
                            if (cachedTranscript != null) onOpenCachedDocument(cachedTranscript)
                            else onDownloadHistory()
                        },
                    ) {
                        DocumentRow(
                            icon = Icons.Rounded.HistoryEdu,
                            title = "Histórico Acadêmico (PDF)",
                            subtitle = "Registro completo de disciplinas cursadas, notas, CH e índices.",
                            cachedLabel = cachedTranscript?.let { "Salvo offline • ${dateFmt.format(Date(it.savedAtMillis))}" },
                            canRefresh = cachedTranscript != null && !isOfflineMode,
                            onRefresh = { haptics.tap(); onDownloadHistory() },
                        )
                    }
                    SegmentedSurfaceCard(
                        index = 1,
                        totalCount = 3,
                        onClick = {
                            haptics.tap()
                            if (cachedCert != null) onOpenCachedDocument(cachedCert)
                            else onDownloadEnrollmentCert()
                        },
                    ) {
                        DocumentRow(
                            icon = Icons.Rounded.VerifiedUser,
                            title = "Declaração de Vínculo (PDF)",
                            subtitle = "Comprovante oficial de vínculo ativo com a UNIR.",
                            cachedLabel = cachedCert?.let { "Salvo offline • ${dateFmt.format(Date(it.savedAtMillis))}" },
                            canRefresh = cachedCert != null && !isOfflineMode,
                            onRefresh = { haptics.tap(); onDownloadEnrollmentCert() },
                        )
                    }
                    SegmentedSurfaceCard(
                        index = 2,
                        totalCount = 3,
                        onClick = {
                            haptics.tap()
                            if (cachedProof != null) onOpenCachedDocument(cachedProof)
                            else onDownloadEnrollmentProof()
                        },
                    ) {
                        DocumentRow(
                            icon = Icons.Rounded.AssignmentTurnedIn,
                            title = "Atestado de Matrícula",
                            subtitle = "Comprovante das turmas matriculadas no semestre regular.",
                            cachedLabel = cachedProof?.let { "Salvo offline • ${dateFmt.format(Date(it.savedAtMillis))}" },
                            canRefresh = cachedProof != null && !isOfflineMode,
                            onRefresh = { haptics.tap(); onDownloadEnrollmentProof() },
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun DocumentRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    cachedLabel: String? = null,
    canRefresh: Boolean = false,
    onRefresh: () -> Unit = {},
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.size(44.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null)
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (!cachedLabel.isNullOrBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        Icons.Rounded.OfflinePin,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = cachedLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
        if (canRefresh) {
            FilledTonalIconButton(
                onClick = onRefresh,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    Icons.Rounded.Refresh,
                    contentDescription = "Emitir nova via atualizada",
                    modifier = Modifier.size(18.dp),
                )
            }
        } else {
            Icon(Icons.Rounded.Download, contentDescription = "Baixar", tint = MaterialTheme.colorScheme.primary)
        }
    }
}

// ============================================================================
// 3. ÍNDICES ACADÊMICOS DETALHADOS (MC, IRA, MCN, IECH, IEPL, IEA, IEAN + Gráficos)
// ============================================================================
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DetailedIndicesSheet(
    report: DetailedIndicesReport?,
    isLoading: Boolean,
    onRefresh: () -> Unit,
    onOpenImage: (title: String, bytes: ByteArray, fileName: String) -> Unit = { _, _, _ -> },
    onDismiss: () -> Unit,
) {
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
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = "Índices Acadêmicos",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Desempenho acumulado oficial na UNIR",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                ExpressiveRefreshIconButton(
                    isRefreshing = isLoading,
                    onClick = onRefresh,
                    contentDescription = "Atualizar índices",
                )
            }

            if (isLoading && report == null) {
                ExpressiveLoadingState("Carregando índices e gráficos do SIGAA...")
            } else if (report == null || report.indices.isEmpty()) {
                ExpressiveEmptyState(
                    icon = Icons.Rounded.Analytics,
                    title = "Índices indisponíveis",
                    subtitle = "Toque em atualizar para consultar o SIGAA.",
                    actionLabel = "Atualizar",
                    onAction = onRefresh,
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    itemsIndexed(report.indices) { idx, item ->
                        var expanded by remember { mutableStateOf(false) }
                        SegmentedSurfaceCard(
                            index = idx,
                            totalCount = report.indices.size,
                            onClick = { if (item.description.isNotBlank()) expanded = !expanded },
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                ExpressiveShapeBadge(
                                    text = item.acronym,
                                    shape = MaterialShapes.Cookie9Sided.toShape(),
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    size = 54.dp,
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                    if (item.description.isNotBlank()) {
                                        Text(
                                            text = if (expanded) "Ocultar explicação" else "Toque para ver fórmula",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                                Text(
                                    text = item.value,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            AnimatedVisibility(visible = expanded) {
                                Text(
                                    text = item.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 10.dp),
                                )
                            }
                        }
                    }

                    if (report.chartImagesPng.isNotEmpty()) {
                        item {
                            ExpressiveSectionTitle("Gráficos Comparativos SIGAA")
                        }
                        itemsIndexed(report.chartImagesPng) { chartIdx, pngBytes ->
                            val bmp = remember(pngBytes) {
                                BitmapFactory.decodeByteArray(pngBytes, 0, pngBytes.size)
                            }
                            if (bmp != null) {
                                Surface(
                                    onClick = {
                                        onOpenImage(
                                            "Gráfico de Índices #${chartIdx + 1}",
                                            pngBytes,
                                            "grafico_indices_${chartIdx + 1}.png",
                                        )
                                    },
                                    shape = RoundedCornerShape(22.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Image(
                                            bitmap = bmp.asImageBitmap(),
                                            contentDescription = "Gráfico de índice acadêmico",
                                            contentScale = ContentScale.FillWidth,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(14.dp)),
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.End,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(Icons.Rounded.ZoomIn, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                                            Spacer(Modifier.width(4.dp))
                                            Text("Toque para ampliar ou baixar", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ============================================================================
// 4. CENTRAL DE NOTIFICAÇÕES (Inbox + Sincronizar Agora + Alerta de Teste)
// ============================================================================
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationsInboxSheet(
    notifications: List<SigaaNotificationItem>,
    onCheckNow: () -> Unit,
    onSendTest: () -> Unit,
    onMarkAllRead: () -> Unit,
    onClearAll: () -> Unit,
    onClickNotification: (SigaaNotificationItem) -> Unit,
    onDismiss: () -> Unit,
) {
    val fmt = remember { SimpleDateFormat("dd/MM HH:mm", Locale.forLanguageTag("pt-BR")) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 620.dp)
                .padding(horizontal = 20.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = "Central de Alertas",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Toque em um alerta para abrir direto a tela correspondente",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (notifications.isNotEmpty()) {
                    TextButton(onClick = onClearAll) { Text("Limpar") }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                FilledTonalButton(
                    onClick = onCheckNow,
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.Sync, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Verificar SIGAA")
                }
                OutlinedButton(
                    onClick = onSendTest,
                    shape = CircleShape,
                ) {
                    Icon(Icons.Rounded.NotificationsActive, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Testar")
                }
            }

            if (notifications.any { !it.isRead }) {
                TextButton(onClick = onMarkAllRead) {
                    Icon(Icons.Rounded.DoneAll, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Marcar todas como lidas")
                }
            }

            if (notifications.isEmpty()) {
                ExpressiveEmptyState(
                    icon = Icons.Rounded.NotificationsNone,
                    title = "Nenhum alerta ainda",
                    subtitle = "O monitor em segundo plano avisa sempre que surgir uma nova tarefa, nota, notícia, aula ou arquivo.",
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    itemsIndexed(notifications, key = { _, n -> n.id }) { idx, item ->
                        val (bg, fg) = when (item.category) {
                            SigaaAlertCategory.TAREFA -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
                            SigaaAlertCategory.NOTA -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
                            SigaaAlertCategory.NOTICIA -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
                            SigaaAlertCategory.MENSAGEM -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
                            SigaaAlertCategory.LEMBRETE -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
                            SigaaAlertCategory.ATUALIZACAO -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
                        }
                        SegmentedSurfaceCard(
                            index = idx,
                            totalCount = notifications.size,
                            onClick = {
                                onDismiss()
                                onClickNotification(item)
                            },
                            containerColor = if (!item.isRead) {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                StatusPill(item.category.label, bg, fg)
                                Text(
                                    text = fmt.format(Date(item.timestampMillis)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            if (item.courseName.isNotBlank()) {
                                Text(
                                    text = item.courseName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = item.body,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

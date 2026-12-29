package br.unir.sigaa.app.ui.screens

import android.Manifest
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import br.unir.sigaa.app.MainUiState
import br.unir.sigaa.app.data.ThemeMode
import br.unir.sigaa.app.ui.components.AuthenticatedAvatar
import br.unir.sigaa.app.ui.components.ExpressiveEntrance
import br.unir.sigaa.app.ui.components.ExpressiveSectionTitle
import br.unir.sigaa.app.ui.components.ProfilePhotoCropDialog
import br.unir.sigaa.app.ui.components.QuickProfilePhotoConfirmDialog
import br.unir.sigaa.app.ui.components.SegmentedSurfaceCard
import br.unir.sigaa.app.ui.components.rememberSigaaHaptics
import br.unir.sigaa.app.ui.theme.SigaaColorTheme
import br.unir.sigaa.sdk.PersonalDataForm
import br.unir.sigaa.sdk.StudentProfileForm
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ProfileScreen(
    state: MainUiState,
    onToggleDynamicColor: (Boolean) -> Unit,
    onSelectSigaaColor: (Int) -> Unit,
    onSelectThemeMode: (ThemeMode) -> Unit,
    onStartQuickPhotoUpdate: (ByteArray) -> Unit,
    onDismissQuickPhotoUpdate: () -> Unit,
    onConfirmQuickPhotoUpload: (challengeValue: String, confirmPassword: String) -> Unit,
    onOpenEditProfile: () -> Unit,
    onDismissEditProfile: () -> Unit,
    onSaveEditProfile: (
        personalDescription: String,
        areasOfInterest: String,
        lattesUrl: String,
        signature: String,
        challengeValue: String,
        confirmPassword: String,
        photoUri: Uri?,
        croppedPhotoBytes: ByteArray?,
    ) -> Unit,
    onOpenPersonalData: () -> Unit,
    onDismissPersonalData: () -> Unit,
    onSavePersonalData: (PersonalDataForm) -> Unit,
    onOpenChangePassword: () -> Unit,
    onToggleNotifications: (Boolean) -> Unit,
    onSelectSyncInterval: (Long) -> Unit,
    onToggleNotifyTasks: (Boolean) -> Unit,
    onToggleNotifyGrades: (Boolean) -> Unit,
    onToggleNotifyNews: (Boolean) -> Unit,
    onToggleNotifyNextClass: (Boolean) -> Unit,
    onToggleNotifyMessages: (Boolean) -> Unit = {},
    onToggleQuietHours: (Boolean) -> Unit = {},
    onToggleSyncWifiOnly: (Boolean) -> Unit = {},
    onToggleSyncBatterySaver: (Boolean) -> Unit = {},
    onToggleAdaptiveSync: (Boolean) -> Unit = {},
    onSelectDeadlineLeadHours: (Int) -> Unit,
    onCheckNow: () -> Unit,
    onSendTestNotification: () -> Unit,
    onOpenStudentIdCard: () -> Unit = {},
    onOpenOfflineDownloads: () -> Unit = {},
    onOpenDocuments: () -> Unit,
    onOpenIndices: () -> Unit,
    onOpenNotifications: () -> Unit,
    onClearOfflineCache: () -> Unit,
    onRefreshStorageUsage: () -> Unit = {},
    onClearOfflinePdfsOnly: () -> Unit = {},
    onClearAvatarCacheOnly: () -> Unit = {},
    onClearJsonCacheOnly: () -> Unit = {},
    onCheckServicesHealth: () -> Unit = {},
    onExportPreferencesBackup: (Uri) -> Unit = {},
    onImportPreferencesBackup: (Uri) -> Unit = {},
    onToggleTelemetryEnabled: (Boolean) -> Unit = {},
    onDisableAndDeleteTelemetry: () -> Unit = {},
    onLogout: () -> Unit,
    loadImageBytes: suspend (String) -> ByteArray?,
) {
    val haptics = rememberSigaaHaptics()
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val profile = state.profile
    val selectedColorTheme = SigaaColorTheme.fromSigaaId(state.sigaaThemeId)
    var pendingCropPhotoUri by remember { mutableStateOf<Uri?>(null) }
    var showNotificationsConfigSheet by rememberSaveable { mutableStateOf(false) }
    var showStorageBackupSheet by rememberSaveable { mutableStateOf(false) }
    var showPrivacySheet by rememberSaveable { mutableStateOf(false) }
    var showAcademicSummaryExpanded by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        onRefreshStorageUsage()
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) onToggleNotifications(true)
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            haptics.select()
            pendingCropPhotoUri = uri
        }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            haptics.confirm()
            onExportPreferencesBackup(uri)
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            haptics.confirm()
            onImportPreferencesBackup(uri)
        }
    }

    val lastSyncLabel = if (state.lastSyncedMillis > 0L) {
        SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.forLanguageTag("pt-BR")).format(Date(state.lastSyncedMillis))
    } else "Nunca"

    val totalCacheBytes = state.storageUsage.offlinePdfsBytes +
        state.storageUsage.avatarsBytes +
        state.storageUsage.cacheJsonBytes

    val syncIntervalLabel = when (state.syncIntervalMinutes) {
        30L -> "30 min"
        60L -> "1h"
        180L -> "3h"
        360L -> "6h"
        else -> "${state.syncIntervalMinutes} min"
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = WindowInsets.statusBars,
        topBar = {
            TopAppBar(
                title = { Text("Meu Perfil", fontWeight = FontWeight.Bold) },
                scrollBehavior = scrollBehavior,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
            )
        },
        containerColor = MaterialTheme.colorScheme.surface,
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (profile != null) {
                // 1. Cartão Hero do Discente + Ações Rápidas (Carteirinha e Editar Perfil)
                item {
                    ExpressiveEntrance(index = 0) {
                        Surface(
                            shape = RoundedCornerShape(28.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(contentAlignment = Alignment.BottomEnd) {
                                    AuthenticatedAvatar(
                                        photoUrl = profile.photoUrl,
                                        fallbackInitials = profile.name,
                                        loadBytes = loadImageBytes,
                                        size = 92.dp,
                                        shape = MaterialShapes.Cookie9Sided.toShape(),
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary,
                                        reloadNonce = state.photoReloadNonce,
                                    )
                                    FilledIconButton(
                                        onClick = { haptics.tap(); photoPickerLauncher.launch(arrayOf("image/*")) },
                                        enabled = !state.isUploadingPhoto && !state.isSavingQuickPhoto,
                                        modifier = Modifier.size(34.dp),
                                    ) {
                                        if (state.isUploadingPhoto || state.isSavingQuickPhoto) {
                                            LoadingIndicator(modifier = Modifier.size(18.dp))
                                        } else {
                                            Icon(Icons.Rounded.PhotoCamera, contentDescription = "Alterar foto", modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                                Text(
                                    text = profile.name,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = profile.course,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.88f),
                                )
                                Text(
                                    text = "Matrícula ${profile.registration} • Semestre ${profile.currentSemester}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f),
                                )

                                // Atalhos principais logo no topo do perfil
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Button(
                                        onClick = { haptics.tap(); onOpenStudentIdCard() },
                                        shape = CircleShape,
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                    ) {
                                        Icon(Icons.Rounded.Badge, null, Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Carteirinha", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    FilledTonalButton(
                                        onClick = { haptics.tap(); onOpenEditProfile() },
                                        enabled = !state.isLoadingProfileForm,
                                        shape = CircleShape,
                                        colors = ButtonDefaults.filledTonalButtonColors(
                                            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                                            contentColor = MaterialTheme.colorScheme.onSurface,
                                        ),
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                    ) {
                                        if (state.isLoadingProfileForm) {
                                            LoadingIndicator(modifier = Modifier.size(16.dp))
                                        } else {
                                            Icon(Icons.Rounded.Edit, null, Modifier.size(18.dp))
                                        }
                                        Spacer(Modifier.width(6.dp))
                                        Text("Editar Perfil", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }

                                // Resumo compacto de integralização e índices (expansível sob demanda)
                                if (profile.indices.isNotEmpty() || profile.totalCurriculumHours != null) {
                                    Surface(
                                        onClick = {
                                            haptics.select()
                                            showAcademicSummaryExpanded = !showAcademicSummaryExpanded
                                        },
                                        shape = RoundedCornerShape(18.dp),
                                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                                        contentColor = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 4.dp),
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                            ) {
                                                Row(
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    profile.completionPercent?.let { pct ->
                                                        Surface(
                                                            shape = CircleShape,
                                                            color = MaterialTheme.colorScheme.primary,
                                                            contentColor = MaterialTheme.colorScheme.onPrimary,
                                                        ) {
                                                            Text(
                                                                text = "$pct% concluído",
                                                                style = MaterialTheme.typography.labelSmall,
                                                                fontWeight = FontWeight.Bold,
                                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                                            )
                                                        }
                                                    }
                                                    val topIndices = profile.indices.entries.take(2)
                                                    if (topIndices.isNotEmpty()) {
                                                        Text(
                                                            text = topIndices.joinToString(" • ") { "${it.key}: ${it.value}" },
                                                            style = MaterialTheme.typography.labelMedium,
                                                            fontWeight = FontWeight.SemiBold,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                    }
                                                }
                                                Icon(
                                                    imageVector = if (showAcademicSummaryExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(20.dp),
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            profile.completionPercent?.let { pct ->
                                                val animatedProgress by animateFloatAsState(
                                                    targetValue = (pct / 100f).coerceIn(0f, 1f),
                                                    label = "ProfileCompletionProgress",
                                                )
                                                LinearWavyProgressIndicator(
                                                    progress = { animatedProgress },
                                                    modifier = Modifier.fillMaxWidth(),
                                                )
                                            }
                                            AnimatedVisibility(visible = showAcademicSummaryExpanded) {
                                                Column(
                                                    modifier = Modifier.padding(top = 4.dp),
                                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                                ) {
                                                    profile.indices.forEach { (k, v) ->
                                                        InfoRow(k, v)
                                                    }
                                                    if (profile.totalCurriculumHours != null) {
                                                        HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                                                        InfoRow("CH obrigatória pendente", "${profile.pendingMandatoryHours ?: 0}h")
                                                        InfoRow("CH optativa pendente", "${profile.pendingElectiveHours ?: 0}h")
                                                        InfoRow("CH total do currículo", "${profile.totalCurriculumHours}h")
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

                // 2. Vida Acadêmica, Documentos & Offline
                item { ExpressiveSectionTitle("Vida Acadêmica & Documentos") }

                item {
                    ExpressiveEntrance(index = 1) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            SegmentedSurfaceCard(index = 0, totalCount = 4, onClick = onOpenDocuments) {
                                ProfileMenuRow(
                                    icon = Icons.Rounded.PictureAsPdf,
                                    title = "Documentos Oficiais (PDF)",
                                    subtitle = "Histórico, Declaração de Vínculo e Atestado de Matrícula",
                                )
                            }
                            SegmentedSurfaceCard(index = 1, totalCount = 4, onClick = onOpenIndices) {
                                ProfileMenuRow(
                                    icon = Icons.Rounded.Analytics,
                                    title = "Índices Acadêmicos (8)",
                                    subtitle = "MC, IRA, IEPL, IEA, MCN, IECH, IEAN, ISPL e gráficos",
                                )
                            }
                            SegmentedSurfaceCard(index = 2, totalCount = 4, onClick = onOpenOfflineDownloads) {
                                ProfileMenuRow(
                                    icon = Icons.Rounded.OfflinePin,
                                    title = "Modo Estudo Offline (${state.offlineDownloads.size})",
                                    subtitle = "PDFs, slides e materiais salvos por disciplina",
                                )
                            }
                            SegmentedSurfaceCard(index = 3, totalCount = 4, onClick = onOpenNotifications) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    BadgedBox(
                                        badge = {
                                            if (state.unreadNotificationsCount > 0) {
                                                Badge { Text("${state.unreadNotificationsCount}") }
                                            }
                                        }
                                    ) {
                                        Icon(Icons.Rounded.NotificationsActive, null, tint = MaterialTheme.colorScheme.primary)
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Central de Alertas", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                        Text(
                                            text = if (state.unreadNotificationsCount > 0) {
                                                "${state.unreadNotificationsCount} alerta(s) não lido(s)"
                                            } else {
                                                "Histórico de notificações de notas, tarefas e avisos"
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }

                // 3. Conta SIGAA (Dados cadastrais & Senha)
                item { ExpressiveSectionTitle("Conta SIGAA") }

                item {
                    ExpressiveEntrance(index = 2) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            SegmentedSurfaceCard(index = 0, totalCount = 2, onClick = onOpenPersonalData) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    if (state.isLoadingPersonalData) {
                                        LoadingIndicator(modifier = Modifier.size(22.dp))
                                    } else {
                                        Icon(Icons.Rounded.ContactMail, null, tint = MaterialTheme.colorScheme.primary)
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Dados Pessoais, Contato & Banco", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                        Text(
                                            "Endereço, telefones, e-mail e conta bancária no SIGAA",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            SegmentedSurfaceCard(index = 1, totalCount = 2, onClick = onOpenChangePassword) {
                                ProfileMenuRow(
                                    icon = Icons.Rounded.Password,
                                    title = "Alterar Senha no SIGAA",
                                    subtitle = "Trocar sua senha oficial do portal UNIR com segurança",
                                    trailingIcon = Icons.AutoMirrored.Rounded.OpenInNew,
                                )
                            }
                        }
                    }
                }
            }

            // 4. Aparência & Paleta Oficial de 12 Cores do SIGAA
            item { ExpressiveSectionTitle("Aparência & Tema") }

            item {
                ExpressiveEntrance(index = 3) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        val totalCards = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) 3 else 2
                        SegmentedSurfaceCard(index = 0, totalCount = totalCards) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "Cor do SIGAA (${selectedColorTheme.label})",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "Sincronizada com o portal web • ícone do app atualiza ao sair sem fechar a tela",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            SigaaColorTheme.entries.chunked(6).forEach { rowThemes ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 5.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    rowThemes.forEach { themeItem ->
                                        val isSelected = !state.useDynamicColor && state.sigaaThemeId == themeItem.sigaaId
                                        Box(
                                            modifier = Modifier
                                                .size(42.dp)
                                                .clip(CircleShape)
                                                .background(themeItem.primaryHex)
                                                .then(
                                                    if (isSelected) {
                                                        Modifier.border(
                                                            width = 3.dp,
                                                            color = MaterialTheme.colorScheme.onSurface,
                                                            shape = CircleShape,
                                                        )
                                                    } else {
                                                        Modifier.border(
                                                            width = 1.dp,
                                                            color = MaterialTheme.colorScheme.outlineVariant,
                                                            shape = CircleShape,
                                                        )
                                                    }
                                                )
                                                .clickable {
                                                    haptics.confirm()
                                                    onSelectSigaaColor(themeItem.sigaaId)
                                                },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (isSelected) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Check,
                                                    contentDescription = themeItem.label,
                                                    tint = Color.White,
                                                    modifier = Modifier.size(20.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        SegmentedSurfaceCard(index = 1, totalCount = totalCards) {
                            Text("Modo Claro / Escuro", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(10.dp))
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                val items = listOf(
                                    ThemeMode.SYSTEM to "Sistema",
                                    ThemeMode.LIGHT to "Claro",
                                    ThemeMode.DARK to "Escuro",
                                )
                                items.forEachIndexed { idx, (mode, label) ->
                                    SegmentedButton(
                                        selected = state.themeMode == mode,
                                        onClick = {
                                            haptics.select()
                                            onSelectThemeMode(mode)
                                        },
                                        shape = SegmentedButtonDefaults.itemShape(idx, items.size),
                                    ) { Text(label) }
                                }
                            }
                        }

                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            SegmentedSurfaceCard(index = 2, totalCount = totalCards) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Cores Dinâmicas (Material You)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                        Text(
                                            "Usa cores do papel de parede (desligado por padrão)",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Switch(
                                        checked = state.useDynamicColor,
                                        onCheckedChange = {
                                            haptics.toggle(it)
                                            onToggleDynamicColor(it)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 5. Notificações & Monitor SIGAA (compacto; detalhes abrem em BottomSheet)
            item { ExpressiveSectionTitle("Notificações & Sincronização") }

            item {
                ExpressiveEntrance(index = 4) {
                    val notifCards = if (state.notificationsEnabled) 2 else 1
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        SegmentedSurfaceCard(index = 0, totalCount = notifCards) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Alertas em Segundo Plano", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                    Text(
                                        text = if (state.notificationsEnabled) {
                                            "A cada $syncIntervalLabel • Prazos ${state.deadlineLeadHours}h antes • Rematrícula"
                                        } else {
                                            "Receba avisos de notas, tarefas, mensagens e rematrícula"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Switch(
                                    checked = state.notificationsEnabled,
                                    onCheckedChange = { enable ->
                                        haptics.toggle(enable)
                                        if (enable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        }
                                        onToggleNotifications(enable)
                                    },
                                )
                            }
                        }

                        if (state.notificationsEnabled) {
                            SegmentedSurfaceCard(
                                index = 1,
                                totalCount = notifCards,
                                onClick = { showNotificationsConfigSheet = true },
                            ) {
                                ProfileMenuRow(
                                    icon = Icons.Rounded.Tune,
                                    title = "Personalizar alertas, horários e Wi-Fi",
                                    subtitle = buildString {
                                        val active = listOfNotNull(
                                            if (state.notifyTasks) "Tarefas" else null,
                                            if (state.notifyGrades) "Notas" else null,
                                            if (state.notifyNewsAndFiles) "Notícias" else null,
                                            if (state.notifyMessages) "Chat" else null,
                                            if (state.notifyNextClass) "Aulas" else null,
                                        )
                                        append(if (active.isEmpty()) "Nenhum filtro ativo" else active.joinToString(", "))
                                        if (state.quietHoursEnabled) append(" • Silencioso")
                                    },
                                )
                            }
                        }
                    }
                }
            }

            // 6. Sistema & Backup (compacto e direto)
            item { ExpressiveSectionTitle("Sistema & Backup") }

            item {
                ExpressiveEntrance(index = 5) {
                    val health = state.serviceHealth
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        SegmentedSurfaceCard(index = 0, totalCount = 2) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Icon(
                                            imageVector = if (!health.hasDeviceInternet) Icons.Rounded.WifiOff else Icons.Rounded.Dns,
                                            contentDescription = null,
                                            tint = if (!health.hasDeviceInternet || health.sigaaOnline == false) {
                                                MaterialTheme.colorScheme.error
                                            } else {
                                                MaterialTheme.colorScheme.primary
                                            },
                                        )
                                        Column {
                                            Text(
                                                text = when {
                                                    health.isChecking -> "Verificando servidores..."
                                                    !health.hasDeviceInternet -> "Sem conexão com a internet"
                                                    health.sigaaOnline == true -> "Servidores UNIR operacionais"
                                                    health.sigaaOnline == false -> "SIGAA UNIR instável/fora do ar"
                                                    else -> "Status SIGAA & RU"
                                                },
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                            )
                                            Text(
                                                text = "Última sincronização: $lastSyncLabel",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    FilledTonalButton(
                                        onClick = { haptics.tap(); onCheckServicesHealth() },
                                        enabled = !health.isChecking,
                                        shape = CircleShape,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    ) {
                                        if (health.isChecking) {
                                            LoadingIndicator(modifier = Modifier.size(16.dp))
                                        } else {
                                            Text("Testar", style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                }
                                if (health.checkedAtMillis > 0L) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        val sigaaLabel = when {
                                            !health.hasDeviceInternet -> "Offline"
                                            health.sigaaOnline == true -> "SIGAA ${health.sigaaLatencyMs}ms"
                                            else -> "SIGAA instável"
                                        }
                                        val ruLabel = when {
                                            !health.hasDeviceInternet -> "Offline"
                                            health.ruOnline == true -> "RU ${health.ruLatencyMs}ms"
                                            else -> "RU instável"
                                        }
                                        AssistChip(onClick = {}, label = { Text(sigaaLabel) })
                                        AssistChip(onClick = {}, label = { Text(ruLabel) })
                                    }
                                }
                            }
                        }

                        SegmentedSurfaceCard(
                            index = 1,
                            totalCount = 2,
                            onClick = {
                                onRefreshStorageUsage()
                                showStorageBackupSheet = true
                            },
                        ) {
                            ProfileMenuRow(
                                icon = Icons.Rounded.Storage,
                                title = "Armazenamento & Backup",
                                subtitle = "${formatStorageBytes(totalCacheBytes)} em cache • Exportar/restaurar preferências",
                            )
                        }
                    }
                }
            }

            // 7. Transparência, Privacidade & Código Aberto
            item { ExpressiveSectionTitle("Transparência & Sobre") }

            item {
                val context = androidx.compose.ui.platform.LocalContext.current
                ExpressiveEntrance(index = 6) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        SegmentedSurfaceCard(
                            index = 0,
                            totalCount = 3,
                            onClick = {
                                haptics.tap()
                                showPrivacySheet = true
                            },
                        ) {
                            ProfileMenuRow(
                                icon = Icons.Rounded.PrivacyTip,
                                title = "Aviso de Privacidade",
                                subtitle = if (state.telemetryEnabled) {
                                    "100% anônimo • Retenção 30d • Desativar ou apagar dados"
                                } else {
                                    "Estatísticas desativadas • Contato: ${br.unir.sigaa.app.ui.components.SIGAA_PRIVACY_CONTACT_EMAIL}"
                                },
                            )
                        }

                        SegmentedSurfaceCard(
                            index = 1,
                            totalCount = 3,
                            onClick = {
                                haptics.tap()
                                runCatching {
                                    context.startActivity(
                                        android.content.Intent(
                                            android.content.Intent.ACTION_VIEW,
                                            Uri.parse(br.unir.sigaa.app.ui.components.SIGAA_GITHUB_REPO_URL),
                                        ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }
                            },
                        ) {
                            ProfileMenuRow(
                                icon = Icons.Rounded.Code,
                                title = "Código-Fonte Público (GitHub)",
                                subtitle = "github.com/ER1C52x/sigaa-unir-releases • Aberto e auditável",
                                trailingIcon = Icons.AutoMirrored.Rounded.OpenInNew,
                            )
                        }

                        SegmentedSurfaceCard(index = 2, totalCount = 3) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                InfoRow("Versão", "4.11.1 (ME3 Completo)")
                                InfoRow("Projeto", "Não oficial • Sem vínculo com a UNIR")
                                InfoRow("Servidor", "sigaa.unir.br")
                                InfoRow("Segurança", "Android Keystore AES-256-GCM")
                                InfoRow("Contato", br.unir.sigaa.app.ui.components.SIGAA_PRIVACY_CONTACT_EMAIL)
                            }
                        }
                    }
                }
            }

            item {
                FilledTonalButton(
                    onClick = { haptics.reject(); onLogout() },
                    shape = CircleShape,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    ),
                    modifier = Modifier.fillMaxWidth().height(54.dp),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Sair da conta SIGAA")
                }
            }
        }
    }

    if (showPrivacySheet) {
        br.unir.sigaa.app.ui.components.PrivacyNoticeSheet(
            telemetryEnabled = state.telemetryEnabled,
            isDeletingTelemetry = state.isDeletingTelemetry,
            onToggleTelemetryEnabled = onToggleTelemetryEnabled,
            onDisableAndDeleteData = onDisableAndDeleteTelemetry,
            onDismiss = { showPrivacySheet = false },
        )
    }

    // Modal de personalização completa de Notificações e Sincronização
    if (showNotificationsConfigSheet) {
        NotificationPreferencesSheet(
            state = state,
            onSelectSyncInterval = onSelectSyncInterval,
            onSelectDeadlineLeadHours = onSelectDeadlineLeadHours,
            onToggleNotifyTasks = onToggleNotifyTasks,
            onToggleNotifyGrades = onToggleNotifyGrades,
            onToggleNotifyNews = onToggleNotifyNews,
            onToggleNotifyMessages = onToggleNotifyMessages,
            onToggleNotifyNextClass = onToggleNotifyNextClass,
            onToggleQuietHours = onToggleQuietHours,
            onToggleSyncWifiOnly = onToggleSyncWifiOnly,
            onToggleSyncBatterySaver = onToggleSyncBatterySaver,
            onToggleAdaptiveSync = onToggleAdaptiveSync,
            onCheckNow = onCheckNow,
            onSendTestNotification = onSendTestNotification,
            onDismiss = { showNotificationsConfigSheet = false },
        )
    }

    // Modal de Armazenamento & Backup de Preferências
    if (showStorageBackupSheet) {
        StorageAndBackupSheet(
            state = state,
            onClearOfflinePdfsOnly = onClearOfflinePdfsOnly,
            onClearAvatarCacheOnly = onClearAvatarCacheOnly,
            onClearJsonCacheOnly = onClearJsonCacheOnly,
            onClearOfflineCache = onClearOfflineCache,
            onExportBackup = { exportBackupLauncher.launch("sigaa_unir_preferencias.json") },
            onImportBackup = { importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
            onDismiss = { showStorageBackupSheet = false },
        )
    }

    // Passo 1 do fluxo rápido de foto: tela de ajuste de tamanho, zoom e recorte circular
    pendingCropPhotoUri?.let { uri ->
        ProfilePhotoCropDialog(
            sourceUri = uri,
            onDismiss = { pendingCropPhotoUri = null },
            onCropConfirmed = { croppedBytes ->
                pendingCropPhotoUri = null
                onStartQuickPhotoUpdate(croppedBytes)
            },
        )
    }

    // Passo 2 do fluxo rápido de foto: BottomSheet M3 com alça no topo + prévia circular + desafio pré-preenchido
    state.quickPhotoBytes?.let { croppedBytes ->
        QuickProfilePhotoConfirmDialog(
            photoBytes = croppedBytes,
            form = state.quickPhotoForm,
            suggestedChallengeValue = state.suggestedChallengeValue,
            isLoadingForm = state.isLoadingQuickPhotoForm,
            isSaving = state.isSavingQuickPhoto,
            onDismiss = onDismissQuickPhotoUpdate,
            onConfirmUpload = onConfirmQuickPhotoUpload,
        )
    }

    // Modal completo: Edição das Informações do Perfil e Foto (/sigaa/portais/discente/perfil.jsf)
    state.editProfileForm?.let { form ->
        EditStudentProfileSheet(
            form = form,
            suggestedChallengeValue = state.suggestedChallengeValue,
            defaultCpfHint = state.savedUsername,
            initialPhotoUri = state.pendingProfilePhotoUri?.let { Uri.parse(it) },
            isSaving = state.isSavingProfile,
            onDismiss = onDismissEditProfile,
            onSave = onSaveEditProfile,
        )
    }

    // Modal completo: Dados Pessoais, Contato & Dados Bancários (/sigaa/graduacao/discente/dados_discente.jsf)
    state.personalDataForm?.let { form ->
        PersonalDataEditSheet(
            form = form,
            isSaving = state.isSavingPersonalData,
            onDismiss = onDismissPersonalData,
            onSave = onSavePersonalData,
        )
    }
}

@Composable
private fun ProfileMenuRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    trailingIcon: ImageVector = Icons.Rounded.ChevronRight,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(trailingIcon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun formatStorageBytes(b: Long): String = when {
    b >= 1024 * 1024 -> String.format(Locale.forLanguageTag("pt-BR"), "%.2f MB", b / (1024.0 * 1024.0))
    b >= 1024 -> String.format(Locale.forLanguageTag("pt-BR"), "%.1f KB", b / 1024.0)
    else -> "$b B"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NotificationPreferencesSheet(
    state: MainUiState,
    onSelectSyncInterval: (Long) -> Unit,
    onSelectDeadlineLeadHours: (Int) -> Unit,
    onToggleNotifyTasks: (Boolean) -> Unit,
    onToggleNotifyGrades: (Boolean) -> Unit,
    onToggleNotifyNews: (Boolean) -> Unit,
    onToggleNotifyMessages: (Boolean) -> Unit,
    onToggleNotifyNextClass: (Boolean) -> Unit,
    onToggleQuietHours: (Boolean) -> Unit,
    onToggleSyncWifiOnly: (Boolean) -> Unit,
    onToggleSyncBatterySaver: (Boolean) -> Unit,
    onToggleAdaptiveSync: (Boolean) -> Unit,
    onCheckNow: () -> Unit,
    onSendTestNotification: () -> Unit,
    onDismiss: () -> Unit,
) {
    val haptics = rememberSigaaHaptics()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = { BottomSheetDefaults.DragHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Personalizar Notificações", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(
                "Configure a frequência, os tipos de alertas e economia de bateria/dados.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Text("Frequência de verificação", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            val intervals = listOf(30L to "30m", 60L to "1h", 180L to "3h", 360L to "6h")
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                intervals.forEachIndexed { idx, (mins, label) ->
                    SegmentedButton(
                        selected = state.syncIntervalMinutes == mins,
                        onClick = { haptics.select(); onSelectSyncInterval(mins) },
                        shape = SegmentedButtonDefaults.itemShape(idx, intervals.size),
                    ) { Text(label) }
                }
            }

            Text("Antecedência de lembrete de prazos", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            val leads = listOf(1 to "1h", 6 to "6h", 12 to "12h", 24 to "24h")
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                leads.forEachIndexed { idx, (hrs, label) ->
                    SegmentedButton(
                        selected = state.deadlineLeadHours == hrs,
                        onClick = { haptics.select(); onSelectDeadlineLeadHours(hrs) },
                        shape = SegmentedButtonDefaults.itemShape(idx, leads.size),
                    ) { Text(label) }
                }
            }

            HorizontalDivider()
            Text("Tipos de alertas", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            ToggleSettingRow("Tarefas, trabalhos e provas", state.notifyTasks, onToggleNotifyTasks)
            ToggleSettingRow("Notas lançadas e médias", state.notifyGrades, onToggleNotifyGrades)
            ToggleSettingRow("Notícias e novos arquivos", state.notifyNewsAndFiles, onToggleNotifyNews)
            ToggleSettingRow("Mensagens da Caixa Postal", state.notifyMessages, onToggleNotifyMessages)
            ToggleSettingRow("Resumo da próxima aula do dia", state.notifyNextClass, onToggleNotifyNextClass)

            HorizontalDivider()
            Text("Energia & Privacidade", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            ToggleSettingRow("Horário silencioso (${state.quietStartHour}h às ${state.quietEndHour}h)", state.quietHoursEnabled, onToggleQuietHours)
            ToggleSettingRow("Sincronizar apenas no Wi-Fi", state.syncOnlyOnWifi, onToggleSyncWifiOnly)
            ToggleSettingRow("Pausar em Economia de Bateria", state.syncRespectBatterySaver, onToggleSyncBatterySaver)
            ToggleSettingRow("Sincronização adaptativa (madrugada/férias)", state.adaptiveSyncEnabled, onToggleAdaptiveSync)

            Spacer(Modifier.height(4.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                FilledTonalButton(
                    onClick = { haptics.tap(); onCheckNow() },
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.Sync, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Verificar Agora")
                }
                OutlinedButton(
                    onClick = { haptics.tap(); onSendTestNotification() },
                    shape = CircleShape,
                ) {
                    Icon(Icons.Rounded.NotificationsActive, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Testar")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StorageAndBackupSheet(
    state: MainUiState,
    onClearOfflinePdfsOnly: () -> Unit,
    onClearAvatarCacheOnly: () -> Unit,
    onClearJsonCacheOnly: () -> Unit,
    onClearOfflineCache: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onDismiss: () -> Unit,
) {
    val haptics = rememberSigaaHaptics()
    val usage = state.storageUsage
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = { BottomSheetDefaults.DragHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Armazenamento & Backup", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(
                "Gerencie o espaço usado pelo cache offline ou salve suas preferências locais.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SegmentedSurfaceCard(index = 0, totalCount = 3) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("PDFs e Materiais Offline", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text(
                                "${state.offlineDownloads.size} arquivo(s) • ${formatStorageBytes(usage.offlinePdfsBytes)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        OutlinedButton(
                            onClick = { haptics.reject(); onClearOfflinePdfsOnly() },
                            enabled = usage.offlinePdfsBytes > 0L,
                            shape = CircleShape,
                        ) { Text("Limpar") }
                    }
                }
                SegmentedSurfaceCard(index = 1, totalCount = 3) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Cache de Fotos & Avatares", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text(
                                formatStorageBytes(usage.avatarsBytes),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        OutlinedButton(
                            onClick = { haptics.tap(); onClearAvatarCacheOnly() },
                            enabled = usage.avatarsBytes > 0L,
                            shape = CircleShape,
                        ) { Text("Limpar") }
                    }
                }
                SegmentedSurfaceCard(index = 2, totalCount = 3) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Cache de Dados (Turmas, Notas e RU)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text(
                                formatStorageBytes(usage.cacheJsonBytes),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        OutlinedButton(
                            onClick = { haptics.tap(); onClearJsonCacheOnly() },
                            enabled = usage.cacheJsonBytes > 0L,
                            shape = CircleShape,
                        ) { Text("Limpar") }
                    }
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
            Text("Backup das Preferências Locais", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(
                "Salva tema, ordem do Portal, personalização da Tela Inicial e filtros de notificação (sem senhas).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                FilledTonalButton(
                    onClick = { haptics.tap(); onExportBackup() },
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.FileUpload, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Exportar")
                }
                OutlinedButton(
                    onClick = { haptics.tap(); onImportBackup() },
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.FileDownload, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Restaurar")
                }
            }
            TextButton(
                onClick = { haptics.reject(); onClearOfflineCache() },
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
                Text("Limpar todo o cache offline")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PersonalDataEditSheet(
    form: PersonalDataForm,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onSave: (PersonalDataForm) -> Unit,
) {
    var cep by remember(form) { mutableStateOf(form.cep) }
    var logradouro by remember(form) { mutableStateOf(form.logradouro) }
    var numero by remember(form) { mutableStateOf(form.numero) }
    var complemento by remember(form) { mutableStateOf(form.complemento) }
    var bairro by remember(form) { mutableStateOf(form.bairro) }
    var telFixoDdd by remember(form) { mutableStateOf(form.telFixoDdd) }
    var telFixo by remember(form) { mutableStateOf(form.telFixo) }
    var telCelDdd by remember(form) { mutableStateOf(form.telCelDdd) }
    var telCel by remember(form) { mutableStateOf(form.telCel) }
    var email by remember(form) { mutableStateOf(form.email) }
    var banco by remember(form) { mutableStateOf(form.banco) }
    var agencia by remember(form) { mutableStateOf(form.agencia) }
    var dvAgencia by remember(form) { mutableStateOf(form.dvAgencia) }
    var contaCorrente by remember(form) { mutableStateOf(form.contaCorrente) }
    var dvContaCorrente by remember(form) { mutableStateOf(form.dvContaCorrente) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Dados Pessoais, Contato & Banco", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(
                "Alterações salvas diretamente em Meus Dados Pessoais no SIGAA UNIR.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Text("Contato", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            OutlinedTextField(value = email, onValueChange = { email = it }, label = { Text("E-mail") }, singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = telCelDdd, onValueChange = { telCelDdd = it }, label = { Text("DDD") }, singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.width(80.dp))
                OutlinedTextField(value = telCel, onValueChange = { telCel = it }, label = { Text("Celular") }, singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = telFixoDdd, onValueChange = { telFixoDdd = it }, label = { Text("DDD") }, singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.width(80.dp))
                OutlinedTextField(value = telFixo, onValueChange = { telFixo = it }, label = { Text("Telefone Fixo") }, singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f))
            }

            HorizontalDivider()
            Text("Endereço", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = cep, onValueChange = { cep = it }, label = { Text("CEP") }, singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f))
                OutlinedTextField(value = numero, onValueChange = { numero = it }, label = { Text("Número") }, singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.width(110.dp))
            }
            OutlinedTextField(value = logradouro, onValueChange = { logradouro = it }, label = { Text("Logradouro") }, singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = bairro, onValueChange = { bairro = it }, label = { Text("Bairro") }, singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f))
                OutlinedTextField(value = complemento, onValueChange = { complemento = it }, label = { Text("Complemento") }, singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f))
            }
            if (form.municipioLabel.isNotBlank() || form.ufLabel.isNotBlank()) {
                Text(
                    text = "Município / UF atual: ${listOf(form.municipioLabel, form.ufLabel).filter { it.isNotBlank() }.joinToString(" - ")}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            HorizontalDivider()
            Text("Dados Bancários (Bolsas / Auxílios)", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            OutlinedTextField(value = banco, onValueChange = { banco = it }, label = { Text("Banco") }, singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = agencia, onValueChange = { agencia = it }, label = { Text("Agência") }, singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f))
                OutlinedTextField(value = dvAgencia, onValueChange = { dvAgencia = it }, label = { Text("DV") }, singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.width(80.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = contaCorrente, onValueChange = { contaCorrente = it }, label = { Text("Conta Corrente") }, singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f))
                OutlinedTextField(value = dvContaCorrente, onValueChange = { dvContaCorrente = it }, label = { Text("DV") }, singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.width(80.dp))
            }

            Button(
                onClick = {
                    onSave(
                        form.copy(
                            cep = cep,
                            logradouro = logradouro,
                            numero = numero,
                            complemento = complemento,
                            bairro = bairro,
                            telFixoDdd = telFixoDdd,
                            telFixo = telFixo,
                            telCelDdd = telCelDdd,
                            telCel = telCel,
                            email = email,
                            banco = banco,
                            agencia = agencia,
                            dvAgencia = dvAgencia,
                            contaCorrente = contaCorrente,
                            dvContaCorrente = dvContaCorrente,
                        )
                    )
                },
                enabled = !isSaving,
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth().height(54.dp),
            ) {
                if (isSaving) {
                    LoadingIndicator(modifier = Modifier.size(22.dp), color = MaterialTheme.colorScheme.onPrimary)
                    Spacer(Modifier.width(8.dp))
                    Text("Salvando no SIGAA...")
                } else {
                    Icon(Icons.Rounded.Save, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Salvar Dados Pessoais")
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun EditStudentProfileSheet(
    form: StudentProfileForm,
    suggestedChallengeValue: String = "",
    defaultCpfHint: String,
    initialPhotoUri: Uri? = null,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onSave: (
        personalDescription: String,
        areasOfInterest: String,
        lattesUrl: String,
        signature: String,
        challengeValue: String,
        confirmPassword: String,
        photoUri: Uri?,
        croppedPhotoBytes: ByteArray?,
    ) -> Unit,
) {
    val haptics = rememberSigaaHaptics()
    var description by remember(form) { mutableStateOf(form.personalDescription) }
    var areas by remember(form) { mutableStateOf(form.areasOfInterest) }
    var lattes by remember(form) { mutableStateOf(form.lattesUrl) }
    var signature by remember(form) { mutableStateOf(form.signature) }

    val resolvedInitialChallenge = remember(form.challengeFieldName, suggestedChallengeValue, defaultCpfHint) {
        when {
            suggestedChallengeValue.isNotBlank() -> suggestedChallengeValue
            form.challengeType == "cpf" && defaultCpfHint.length == 11 && defaultCpfHint.all { it.isDigit() } ->
                "${defaultCpfHint.substring(0, 3)}.${defaultCpfHint.substring(3, 6)}.${defaultCpfHint.substring(6, 9)}-${defaultCpfHint.substring(9, 11)}"
            form.challengeType == "login" && defaultCpfHint.isNotBlank() -> defaultCpfHint
            else -> ""
        }
    }
    var challengeValue by remember(form.challengeFieldName, resolvedInitialChallenge) {
        mutableStateOf(resolvedInitialChallenge)
    }
    val wasChallengeAutoFilled = resolvedInitialChallenge.isNotBlank() && challengeValue == resolvedInitialChallenge

    var confirmPassword by remember(form) { mutableStateOf("") }
    var selectedPhotoUri by remember(initialPhotoUri) { mutableStateOf(initialPhotoUri) }
    var pendingCropUri by remember { mutableStateOf<Uri?>(null) }
    var croppedPhotoBytes by remember(form) { mutableStateOf<ByteArray?>(null) }

    val croppedPreviewBitmap = remember(croppedPhotoBytes) {
        croppedPhotoBytes?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()
        }
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            haptics.select()
            pendingCropUri = uri
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = { BottomSheetDefaults.DragHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .navigationBarsPadding()
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Editar Perfil do Discente",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "As alterações são gravadas diretamente no seu perfil do SIGAA UNIR.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // Foto com suporte ao recorte circular (item 1.2)
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (croppedPreviewBitmap != null) {
                        Image(
                            bitmap = croppedPreviewBitmap,
                            contentDescription = "Foto recortada",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(52.dp)
                                .clip(CircleShape)
                                .border(2.dp, MaterialTheme.colorScheme.primary, CircleShape),
                        )
                    } else {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(48.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.PhotoCamera, null, Modifier.size(22.dp))
                            }
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (croppedPhotoBytes != null) "Nova foto recortada pronta" else "Foto de perfil (opcional)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = if (croppedPhotoBytes != null) {
                                "Toque em Ajustar para escolher outra foto"
                            } else {
                                "Escolha e ajuste o recorte circular antes de gravar"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    FilledTonalButton(
                        onClick = { haptics.tap(); photoPicker.launch(arrayOf("image/*")) },
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(if (croppedPhotoBytes != null) "Trocar" else "Escolher", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            OutlinedTextField(
                value = description,
                onValueChange = { description = it },
                label = { Text("Descrição Pessoal") },
                minLines = 3,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = areas,
                onValueChange = { areas = it },
                label = { Text("Áreas de Interesse (ensino e pesquisa)") },
                minLines = 2,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = lattes,
                onValueChange = { lattes = it },
                label = { Text("Currículo Lattes (URL)") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = signature,
                onValueChange = { signature = it },
                label = { Text("Assinatura (Caixa Postal / Fóruns)") },
                minLines = 2,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            HorizontalDivider()
            Text(
                text = "Confirmação exigida pelo SIGAA",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
            )

            if (form.challengeLabel.isNotBlank()) {
                OutlinedTextField(
                    value = challengeValue,
                    onValueChange = { challengeValue = it },
                    label = { Text(form.challengeLabel) },
                    supportingText = if (wasChallengeAutoFilled) {
                        { Text("Preenchido automaticamente com seus dados do SIGAA") }
                    } else null,
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            OutlinedTextField(
                value = confirmPassword,
                onValueChange = { confirmPassword = it },
                label = { Text("Senha do SIGAA (deixe em branco para usar a da sessão)") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            Button(
                onClick = {
                    haptics.confirm()
                    onSave(
                        description,
                        areas,
                        lattes,
                        signature,
                        challengeValue,
                        confirmPassword,
                        selectedPhotoUri,
                        croppedPhotoBytes,
                    )
                },
                enabled = !isSaving && (form.challengeFieldName.isBlank() || challengeValue.isNotBlank()),
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
            ) {
                if (isSaving) {
                    LoadingIndicator(modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Gravando no SIGAA...")
                } else {
                    Icon(Icons.Rounded.Save, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Gravar Perfil no SIGAA")
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    pendingCropUri?.let { uri ->
        ProfilePhotoCropDialog(
            sourceUri = uri,
            onDismiss = { pendingCropUri = null },
            onCropConfirmed = { bytes ->
                pendingCropUri = null
                selectedPhotoUri = null
                croppedPhotoBytes = bytes
            },
        )
    }
}

@Composable
private fun ToggleSettingRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val haptics = rememberSigaaHaptics()
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Switch(
            checked = checked,
            onCheckedChange = {
                haptics.toggle(it)
                onCheckedChange(it)
            },
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

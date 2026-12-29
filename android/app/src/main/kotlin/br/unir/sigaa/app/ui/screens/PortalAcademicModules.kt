package br.unir.sigaa.app.ui.screens

import android.app.Activity
import android.graphics.BitmapFactory
import android.net.Uri
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.FactCheck
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import br.unir.sigaa.app.MailboxChatThread
import br.unir.sigaa.app.MainUiState
import br.unir.sigaa.app.data.SessionPreferences
import br.unir.sigaa.app.ui.components.*
import br.unir.sigaa.sdk.*
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Locale


/**
 * Módulo dedicado às Pesquisas / Avaliações Institucionais (obrigatórias antes da rematrícula na UNIR).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun InstitutionalEvaluationModuleView(
    hub: InstitutionalEvaluationHub?,
    isOpeningEvaluation: Boolean,
    onOpenEvaluation: (InstitutionalEvaluationItem) -> Unit,
    onRefresh: () -> Unit,
) {
    val pending = hub?.pending.orEmpty()
    val currentCompleted = hub?.currentCompleted.orEmpty()
    val currentSemesterItems = remember(pending, currentCompleted) { pending + currentCompleted }
    val previous = hub?.previous.orEmpty()

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = if (pending.isNotEmpty()) {
                    MaterialTheme.colorScheme.errorContainer
                } else {
                    MaterialTheme.colorScheme.secondaryContainer
                },
                contentColor = if (pending.isNotEmpty()) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onSecondaryContainer
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(18.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        if (pending.isNotEmpty()) Icons.Rounded.AssignmentLate else Icons.Rounded.Verified,
                        contentDescription = null,
                        modifier = Modifier.size(26.dp),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = if (pending.isNotEmpty()) {
                                "${pending.size} Pesquisa(s) Institucional(is) Aberta(s)"
                            } else {
                                "Avaliação Institucional em dia"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = if (pending.isNotEmpty()) {
                                "A UNIR exige o preenchimento das pesquisas institucionais abertas para liberar a rematrícula online no SIGAA. Toque em \"Responder no App\" para preencher com sua sessão já autenticada."
                            } else {
                                "Nenhuma pesquisa obrigatória pendente de preenchimento no momento."
                            },
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }

        if (currentSemesterItems.isNotEmpty()) {
            item {
                ExpressiveSectionTitle("Pesquisas do Semestre Atual", "${currentSemesterItems.size}")
            }
            itemsIndexed(currentSemesterItems, key = { idx, item -> "curr_${item.id}_${item.isCompleted}_$idx" }) { idx, item ->
                SegmentedSurfaceCard(
                    index = idx,
                    totalCount = currentSemesterItems.size,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                StatusPill(
                                    text = item.period.ifBlank { "Atual" },
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                                if (item.isCompleted) {
                                    StatusPill(
                                        text = "Já respondida",
                                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    )
                                }
                            }
                            if (item.responsePeriod.isNotBlank()) {
                                Text(
                                    text = item.responsePeriod,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (item.isCompleted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        if (item.profile.isNotBlank()) {
                            Text(
                                text = "Perfil: ${item.profile}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (item.isCompleted) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    Icon(
                                        Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "Já respondida • visualização bloqueada até o encerramento",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        } else {
                            Button(
                                onClick = { onOpenEvaluation(item) },
                                enabled = !isOpeningEvaluation,
                                shape = CircleShape,
                                modifier = Modifier.fillMaxWidth().height(46.dp),
                            ) {
                                if (isOpeningEvaluation) {
                                    LoadingIndicator(modifier = Modifier.size(18.dp), color = MaterialTheme.colorScheme.onPrimary)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Carregando questionário nativo...")
                                } else {
                                    Icon(Icons.AutoMirrored.Rounded.FactCheck, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Responder no App")
                                }
                            }
                        }
                    }
                }
            }
        } else if (hub == null) {
            item {
                ExpressiveEmptyState(
                    icon = Icons.AutoMirrored.Rounded.FactCheck,
                    title = "Consultar Pesquisas Institucionais",
                    subtitle = "Toque abaixo para verificar se há avaliações obrigatórias abertas na UNIR.",
                    actionLabel = "Consultar Agora",
                    onAction = onRefresh,
                )
            }
        }

        if (previous.isNotEmpty()) {
            item {
                ExpressiveSectionTitle("Avaliações Anteriores", "${previous.size}")
            }
            itemsIndexed(previous, key = { idx, item -> "prev_${item.id}_$idx" }) { idx, item ->
                SegmentedSurfaceCard(idx, previous.size) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                StatusPill(
                                    text = "Respondida",
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                                if (item.period.isNotBlank()) {
                                    Text(
                                        text = item.period,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                            Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            if (item.responsePeriod.isNotBlank()) {
                                Text(
                                    text = if (item.canReview) {
                                        "Período: ${item.responsePeriod}"
                                    } else {
                                        "Prazo aberto (${item.responsePeriod}) • Já registrada no SIGAA"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        if (item.canReview) {
                            FilledTonalButton(
                                onClick = { onOpenEvaluation(item) },
                                enabled = !isOpeningEvaluation,
                                shape = CircleShape,
                            ) {
                                Text("Ver Respostas")
                            }
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = "Respondida",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(26.dp),
                            )
                        }
                    }
                }
            }
        }

        val summaryText = hub?.resultSummary.orEmpty()
        if (summaryText.isNotBlank()) {
            item { ExpressiveSectionTitle("Resultado / Situação no SIGAA") }
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = summaryText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun EnrollmentAndMatrixModuleView(
    onlineState: EnrollmentOnlineState?,
    curriculum: CurriculumStructureReport?,
    receipt: EnrollmentReceipt?,
    pendingEvaluationsCount: Int,
    isActionBusy: Boolean,
    isLoadingEnrollment: Boolean = false,
    onOpenCourseByCode: (String) -> Unit,
    onSubmitSelection: (Map<String, String>) -> Unit,
    onOpenEvaluations: () -> Unit,
    onOpenCalendar: () -> Unit = {},
    onOpenOfficialEnrollmentWebView: () -> Unit,
    onRefresh: () -> Unit,
) {
    val haptics = rememberSigaaHaptics()
    val selectedMap = remember(onlineState) {
        mutableStateMapOf<String, String>().apply {
            onlineState?.offeredClasses?.filter { it.selected }?.forEach {
                put(it.checkboxName, it.checkboxValue)
            }
        }
    }
    var subTab by remember { mutableIntStateOf(0) }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (pendingEvaluationsCount > 0) {
            item {
                Surface(
                    onClick = { haptics.tap(); onOpenEvaluations() },
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.AssignmentLate, null, Modifier.size(24.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "$pendingEvaluationsCount Pesquisa(s) Institucional(is) pendente(s)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "Obrigatória antes da rematrícula! Toque aqui para responder nativamente agora.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Icon(Icons.Rounded.ChevronRight, contentDescription = "Responder pesquisas")
                    }
                }
            }
        }

        item {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                listOf("Rematrícula Online", "Matriz Curricular", "Comprovante").forEachIndexed { idx, label ->
                    SegmentedButton(
                        selected = subTab == idx,
                        onClick = { haptics.select(); subTab = idx },
                        shape = SegmentedButtonDefaults.itemShape(idx, 3),
                    ) {
                        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        when (subTab) {
            0 -> {
                item {
                    val isOpen = onlineState?.isOpen == true
                    val windows = onlineState?.scheduleWindows.orEmpty()
                    val primaryWindow = remember(windows) {
                        windows.firstOrNull { w ->
                            val low = w.title.lowercase().replace("-", "")
                            "matrícula online" in low || "matricula online" in low || "renova" in low || "rematr" in low
                        } ?: windows.firstOrNull()
                    }
                    val primaryCountdown = remember(primaryWindow) {
                        primaryWindow?.let { computeEnrollmentCountdownDetail(it.dateRange) }
                    }
                    Surface(
                        shape = RoundedCornerShape(26.dp),
                        color = if (isOpen) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                        contentColor = if (isOpen) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = "Matrícula / Rematrícula Online",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    if (!onlineState?.periodLabel.isNullOrBlank()) {
                                        Text(
                                            text = "Semestre ${onlineState?.periodLabel}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (isOpen) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                                            else MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                                StatusPill(
                                    text = if (isOpen) "Aberta" else "Fora do prazo",
                                    containerColor = if (isOpen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = if (isOpen) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                            Text(
                                text = onlineState?.statusMessage?.ifBlank { null }
                                    ?: "Não está no período oficial de matrículas on-line no momento.",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (!isOpen) FontWeight.Medium else FontWeight.Normal,
                            )

                            // Destaque direto de QUANDO abre a rematrícula e QUANTO TEMPO FALTA!
                            if (!isOpen && primaryWindow != null) {
                                val primaryStatus = remember(primaryWindow.dateRange) {
                                    computeEnrollmentWindowStatus(primaryWindow.dateRange)
                                }
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Row(
                                                modifier = Modifier.weight(1f),
                                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Surface(
                                                    shape = CircleShape,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                                    modifier = Modifier.size(36.dp),
                                                ) {
                                                    Box(contentAlignment = Alignment.Center) {
                                                        Icon(Icons.Rounded.EventAvailable, null, Modifier.size(20.dp))
                                                    }
                                                }
                                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                    Text(
                                                        text = primaryWindow.title,
                                                        style = MaterialTheme.typography.titleSmall,
                                                        fontWeight = FontWeight.ExtraBold,
                                                    )
                                                    Text(
                                                        text = primaryWindow.dateRange,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.90f),
                                                    )
                                                }
                                            }
                                            if (primaryStatus != null) {
                                                Spacer(Modifier.width(8.dp))
                                                StatusPill(
                                                    text = primaryStatus.first,
                                                    containerColor = MaterialTheme.colorScheme.primary,
                                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                                )
                                            }
                                        }
                                        if (!primaryCountdown.isNullOrBlank()) {
                                            Text(
                                                text = primaryCountdown,
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Bold,
                                            )
                                        }
                                        if (primaryWindow.source.isNotBlank()) {
                                            Text(
                                                text = "Fonte: ${primaryWindow.source}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f),
                                            )
                                        }
                                    }
                                }
                            }

                            if (!isOpen && primaryWindow == null && isLoadingEnrollment) {
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(14.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(20.dp),
                                            strokeWidth = 2.5.dp,
                                        )
                                        Text(
                                            text = "Consultando datas oficiais de Matrícula Online no calendário UNIR...",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Medium,
                                        )
                                    }
                                }
                            }

                            FilledTonalButton(
                                onClick = { haptics.tap(); onRefresh() },
                                enabled = !isLoadingEnrollment,
                                shape = CircleShape,
                                modifier = Modifier.fillMaxWidth().height(46.dp),
                            ) {
                                if (isLoadingEnrollment) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                    )
                                } else {
                                    Icon(Icons.Rounded.Refresh, null, Modifier.size(18.dp))
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    if (isLoadingEnrollment) "Atualizando janela de matrícula..."
                                    else "Verificar Turmas / Janela de Rematrícula"
                                )
                            }
                        }
                    }
                }

                // Exibe outras janelas de Rematrícula / Redimensionamento além da principal (sem duplicar e sem despejar o calendário inteiro)
                if (onlineState?.isOpen != true) {
                    val allWindows = onlineState?.scheduleWindows.orEmpty().take(3)
                    val primaryWindow = allWindows.firstOrNull { w ->
                        val low = w.title.lowercase().replace("-", "")
                        "matrícula online" in low || "matricula online" in low || "renova" in low || "rematr" in low
                    } ?: allWindows.firstOrNull()
                    val extraWindows = allWindows.filter { it != primaryWindow }
                    if (extraWindows.isNotEmpty()) {
                        item {
                            ExpressiveSectionTitle(
                                title = "Outras Janelas de Matrícula",
                                trailing = "${extraWindows.size}",
                            )
                        }
                        itemsIndexed(extraWindows, key = { idx, w -> "win_${w.title}_$idx" }) { idx, win ->
                            val statusTag = computeEnrollmentWindowStatus(win.dateRange)
                            SegmentedSurfaceCard(
                                index = idx,
                                totalCount = extraWindows.size,
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Surface(
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.primaryContainer,
                                            modifier = Modifier.size(34.dp),
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    Icons.Rounded.DateRange,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                        }
                                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                text = win.title,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                            )
                                            Text(
                                                text = win.dateRange,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            if (win.source.isNotBlank()) {
                                                Text(
                                                    text = "Fonte: ${win.source}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary,
                                                )
                                            }
                                        }
                                    }
                                    if (statusTag != null) {
                                        Spacer(Modifier.width(8.dp))
                                        StatusPill(
                                            text = statusTag.first,
                                            containerColor = if (statusTag.second) {
                                                MaterialTheme.colorScheme.primaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.surfaceContainerHighest
                                            },
                                            contentColor = if (statusTag.second) {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (!onlineState?.orientationsSummary.isNullOrBlank()) {
                        item(key = "enrollment_orientations") {
                            Surface(
                                shape = RoundedCornerShape(22.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(Icons.Rounded.Info, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                        Text(
                                            text = "Orientações de Matrícula (SIGAA)",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                    Text(
                                        text = onlineState?.orientationsSummary.orEmpty(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    if (!onlineState?.processingResultSummary.isNullOrBlank()) {
                        item(key = "enrollment_processing") {
                            Surface(
                                shape = RoundedCornerShape(22.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(Icons.AutoMirrored.Rounded.FactCheck, null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(20.dp))
                                        Text(
                                            text = "Resultado do Último Processamento",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                    Text(
                                        text = onlineState?.processingResultSummary.orEmpty(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    item(key = "enrollment_quick_links") {
                        ExpressiveSectionTitle("Consultas & Atalhos da Matrícula")
                    }
                    item(key = "enrollment_quick_actions") {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            SegmentedSurfaceCard(index = 0, totalCount = 3, onClick = { haptics.tap(); subTab = 2 }) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.ReceiptLong, null, tint = MaterialTheme.colorScheme.primary)
                                    Column(Modifier.weight(1f)) {
                                        Text("Ver Comprovante de Matrícula", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                        Text("Turmas matriculadas e horários do semestre", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            SegmentedSurfaceCard(index = 1, totalCount = 3, onClick = { haptics.tap(); subTab = 1 }) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Icon(Icons.Rounded.AccountTree, null, tint = MaterialTheme.colorScheme.primary)
                                    Column(Modifier.weight(1f)) {
                                        Text("Planejar com Matriz Curricular", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                        Text("Consulte disciplinas pendentes e carga horária", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            SegmentedSurfaceCard(index = 2, totalCount = 3, onClick = { haptics.tap(); onOpenCalendar() }) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Icon(Icons.Rounded.CalendarMonth, null, tint = MaterialTheme.colorScheme.primary)
                                    Column(Modifier.weight(1f)) {
                                        Text("Abrir Calendário Acadêmico UNIR", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                        Text("Todas as datas de matrícula, ajustes e férias", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }

                val offered = onlineState?.offeredClasses.orEmpty()
                val selectedClasses = offered.filter { selectedMap.containsKey(it.checkboxName) }
                val scheduleConflicts = detectEnrollmentScheduleConflicts(selectedClasses)
                if (scheduleConflicts.isNotEmpty()) {
                    item(key = "schedule_conflicts_alert") {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(Icons.Rounded.WarningAmber, null, Modifier.size(20.dp))
                                    Text(
                                        text = "Choque de Horário Detectado (${scheduleConflicts.size})",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                scheduleConflicts.forEach { conflict ->
                                    Text("• $conflict", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
                if (offered.isNotEmpty()) {
                    item {
                        ExpressiveSectionTitle("Turmas Ofertadas", "${offered.size} opção(ões)")
                    }
                    itemsIndexed(offered, key = { idx, c -> "${c.checkboxName}_$idx" }) { idx, cls ->
                        val checked = selectedMap.containsKey(cls.checkboxName)
                        SegmentedSurfaceCard(
                            index = idx,
                            totalCount = offered.size,
                            onClick = {
                                if (checked) selectedMap.remove(cls.checkboxName)
                                else selectedMap[cls.checkboxName] = cls.checkboxValue
                            },
                            containerColor = if (checked) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                        ) {
                            Row(
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = {
                                        if (it) selectedMap[cls.checkboxName] = cls.checkboxValue
                                        else selectedMap.remove(cls.checkboxName)
                                    },
                                )
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    ClickableCourseCodeChip(code = cls.code, onClick = { onOpenCourseByCode(cls.code) })
                                    Text(cls.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                    if (cls.teacher.isNotBlank()) Text("Docente: ${cls.teacher}", style = MaterialTheme.typography.bodySmall)
                                    if (cls.schedule.isNotBlank()) Text("Horário: ${cls.schedule}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                    if (cls.vacancies.isNotBlank()) Text("Vagas: ${cls.vacancies}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    item {
                        Button(
                            onClick = { onSubmitSelection(selectedMap.toMap()) },
                            enabled = !isActionBusy && selectedMap.isNotEmpty(),
                            shape = CircleShape,
                            modifier = Modifier.fillMaxWidth().height(54.dp),
                        ) {
                            if (isActionBusy) {
                                LoadingIndicator(modifier = Modifier.size(20.dp), color = MaterialTheme.colorScheme.onPrimary)
                                Spacer(Modifier.width(8.dp))
                                Text("Enviando solicitação de matrícula...")
                            } else {
                                Icon(Icons.Rounded.HowToReg, null)
                                Spacer(Modifier.width(8.dp))
                                Text("Solicitar Matrícula (${selectedMap.size} turma(s))")
                            }
                        }
                    }
                }
            }

            1 -> {
                if (curriculum == null || curriculum.items.isEmpty()) {
                    item {
                        ExpressiveEmptyState(
                            icon = Icons.Rounded.AccountTree,
                            title = "Matriz Curricular",
                            subtitle = "Toque abaixo para consultar a estrutura curricular do seu curso no SIGAA.",
                            actionLabel = "Consultar Estrutura",
                            onAction = onRefresh,
                        )
                    }
                } else {
                    item {
                        Surface(
                            shape = RoundedCornerShape(22.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(curriculum.courseTitle.ifBlank { "Estrutura Curricular" }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                if (curriculum.matrixLabel.isNotBlank()) Text(curriculum.matrixLabel, style = MaterialTheme.typography.bodySmall)
                                if (curriculum.totalHours.isNotBlank()) Text("Carga Horária: ${curriculum.totalHours}", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                    val grouped = curriculum.items.groupBy { it.semester.ifBlank { "Componentes" } }
                    grouped.forEach { (semLabel, items) ->
                        item { ExpressiveSectionTitle(semLabel, "${items.size} disc.") }
                        itemsIndexed(items) { idx, comp ->
                            SegmentedSurfaceCard(idx, items.size) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    ClickableCourseCodeChip(code = comp.code, onClick = { onOpenCourseByCode(comp.code) })
                                    if (comp.workload.isNotBlank()) {
                                        StatusPill(comp.workload, MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(comp.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                if (comp.nature.isNotBlank()) {
                                    Text(comp.nature, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }

            2 -> {
                if (receipt == null) {
                    item {
                        ExpressiveEmptyState(
                            icon = Icons.AutoMirrored.Rounded.ReceiptLong,
                            title = "Comprovante de Matrícula",
                            subtitle = "Nenhum comprovante disponível no momento para este período.",
                            actionLabel = "Recarregar",
                            onAction = onRefresh,
                        )
                    }
                } else {
                    item {
                        Surface(
                            shape = RoundedCornerShape(22.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Solicitação ${receipt.number} • ${receipt.period}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                if (receipt.issuedAt.isNotBlank()) Text(receipt.issuedAt, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                HorizontalDivider()
                                receipt.items.forEach { line ->
                                    Text("• $line", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Página dedicada reutilizável para Pesquisa, Extensão, Monitoria, Ações Associadas e Estágios.
 * Exibe chips de sub-seções nativas correspondentes a cada submenu real do SIGAA.
 */
@Composable
internal fun PortalDedicatedSectionView(
    report: PortalSectionReport?,
    fallbackTitle: String,
    fallbackSubtitle: String,
    icon: ImageVector,
    lastUpdatedLabel: String = "",
    onOpenActionUrl: (title: String, url: String) -> Unit = { _, _ -> },
    onRefresh: () -> Unit,
) {
    val sections = report?.sections.orEmpty()
    var selectedGroupIndex by remember(report) { mutableIntStateOf(-1) } // -1 = Todas
    var inspectedItem by remember { mutableStateOf<PortalOpportunityItem?>(null) }

    inspectedItem?.let { item ->
        AlertDialog(
            onDismissRequest = { inspectedItem = null },
            icon = { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text(item.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (item.category.isNotBlank()) {
                        StatusPill(item.category, MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
                    }
                    if (item.subtitle.isNotBlank()) {
                        Text(item.subtitle, style = MaterialTheme.typography.bodyMedium)
                    }
                    if (item.status.isNotBlank()) {
                        Text("Situação: ${item.status}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                    }
                    if (item.extraInfo.isNotBlank()) {
                        Text(item.extraInfo, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            },
            confirmButton = {
                if (item.actionUrl.isNotBlank()) {
                    Button(
                        onClick = {
                            inspectedItem = null
                            onOpenActionUrl(item.title, item.actionUrl)
                        },
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Abrir / Baixar")
                    }
                } else {
                    TextButton(onClick = { inspectedItem = null }) { Text("Fechar") }
                }
            },
            dismissButton = if (item.actionUrl.isNotBlank()) {
                { TextButton(onClick = { inspectedItem = null }) { Text("Fechar") } }
            } else null,
        )
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(icon, null)
                        Text(report?.title?.ifBlank { fallbackTitle } ?: fallbackTitle, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        text = report?.statusNotice?.ifBlank { fallbackSubtitle } ?: fallbackSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (lastUpdatedLabel.isNotBlank()) {
                        Text(
                            text = "Última atualização: $lastUpdatedLabel",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.75f),
                        )
                    }
                    FilledTonalButton(onClick = onRefresh, shape = CircleShape) {
                        Icon(Icons.Rounded.Refresh, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Atualizar")
                    }
                }
            }
        }

        if (sections.isNotEmpty()) {
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = selectedGroupIndex == -1,
                            onClick = { selectedGroupIndex = -1 },
                            label = { Text("Todas (${sections.size})") },
                            shape = CircleShape,
                        )
                    }
                    itemsIndexed(sections) { idx, group ->
                        FilterChip(
                            selected = selectedGroupIndex == idx,
                            onClick = { selectedGroupIndex = idx },
                            label = { Text("${group.heading} (${group.items.size})") },
                            shape = CircleShape,
                        )
                    }
                }
            }
        }

        val visibleSections = if (selectedGroupIndex in sections.indices) {
            listOf(sections[selectedGroupIndex])
        } else {
            sections
        }

        if (visibleSections.isEmpty()) {
            item {
                ExpressiveEmptyState(
                    icon = icon,
                    title = "Consultar $fallbackTitle",
                    subtitle = "Toque em atualizar para consultar as subseções de $fallbackTitle diretamente no SIGAA.",
                    actionLabel = "Atualizar",
                    onAction = onRefresh,
                )
            }
        } else {
            visibleSections.forEach { group ->
                item(key = "sec_${group.heading}") {
                    ExpressiveSectionTitle(group.heading, "${group.items.size}")
                }
                if (group.items.isEmpty()) {
                    item(key = "empty_${group.heading}") {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = group.statusMessage.ifBlank { "Nenhum registro encontrado nesta seção no SIGAA." },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(14.dp),
                            )
                        }
                    }
                } else {
                    itemsIndexed(group.items, key = { idx, it -> "${group.heading}_${it.title}_$idx" }) { idx, item ->
                        SegmentedSurfaceCard(
                            index = idx,
                            totalCount = group.items.size,
                            onClick = { inspectedItem = item },
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                StatusPill(item.category, MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
                                if (item.actionUrl.isNotBlank()) {
                                    Icon(
                                        Icons.AutoMirrored.Rounded.OpenInNew,
                                        contentDescription = "Ver detalhes",
                                        modifier = Modifier.size(16.dp),
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            if (item.subtitle.isNotBlank()) {
                                Text(item.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (item.status.isNotBlank()) {
                                Text(item.status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            }
                            if (item.extraInfo.isNotBlank()) {
                                Text(item.extraInfo, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Página dedicada apenas a Bolsas & Auxílios (SAE / Cadastro Único / Declaração / Editais / SIPAC).
 */
@Composable
internal fun ScholarshipsAndSaeView(
    saeReport: SaeAssistanceReport?,
    opportunities: List<PortalOpportunityItem>,
    onDownloadPriorityCert: () -> Unit = {},
    onOpenWebView: (title: String, url: String) -> Unit,
    onRefresh: () -> Unit,
) {
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.VolunteerActivism, null)
                        Text("Assistência Estudantil (SAE / Cadastro Único)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        text = saeReport?.cadastroUnicoStatus?.ifBlank { null }
                            ?: "Consulte suas solicitações de auxílios (moradia, alimentação, transporte), bolsas ativas e editais abertos.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = onRefresh, shape = CircleShape) {
                            Icon(Icons.Rounded.Refresh, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Atualizar")
                        }
                        OutlinedButton(onClick = onDownloadPriorityCert, shape = CircleShape) {
                            Icon(Icons.Rounded.PictureAsPdf, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Decl. Prioritário")
                        }
                        OutlinedButton(
                            onClick = { onOpenWebView("Portal SIPAC / Pagamentos", "/sigaa/entrarSistema.do?sistema=sipac") },
                            shape = CircleShape,
                        ) {
                            Text("SIPAC")
                        }
                    }
                }
            }
        }

        val assistance = saeReport?.assistanceRequests.orEmpty()
        if (assistance.isNotEmpty()) {
            item { ExpressiveSectionTitle("Solicitações de Auxílio SAE", "${assistance.size}") }
            itemsIndexed(assistance) { idx, item ->
                SegmentedSurfaceCard(idx, assistance.size) {
                    StatusPill(item.category, MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
                    Spacer(Modifier.height(6.dp))
                    Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    if (item.subtitle.isNotBlank()) Text(item.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (item.status.isNotBlank()) Text(item.status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        }

        val activeScholarships = saeReport?.activeScholarships.orEmpty()
        if (activeScholarships.isNotEmpty()) {
            item { ExpressiveSectionTitle("Minhas Bolsas Ativas", "${activeScholarships.size}") }
            itemsIndexed(activeScholarships) { idx, item ->
                SegmentedSurfaceCard(idx, activeScholarships.size) {
                    StatusPill(item.category, MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
                    Spacer(Modifier.height(6.dp))
                    Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    if (item.subtitle.isNotBlank()) Text(item.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (item.status.isNotBlank()) Text(item.status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        }

        val calls = (saeReport?.openCalls.orEmpty() + opportunities.filter { "bolsa" in it.category.lowercase() })
            .distinctBy { "${it.title}|${it.subtitle}" }
        item { ExpressiveSectionTitle("Oportunidades & Editais de Bolsa", "${calls.size}") }
        if (calls.isEmpty()) {
            item {
                ExpressiveEmptyState(
                    icon = Icons.Rounded.VolunteerActivism,
                    title = "Nenhum edital de bolsa aberto",
                    subtitle = "Não há editais de bolsas ou auxílios listados no seu vínculo neste momento.",
                    actionLabel = "Atualizar",
                    onAction = onRefresh,
                )
            }
        } else {
            itemsIndexed(calls) { idx, opp ->
                SegmentedSurfaceCard(idx, calls.size) {
                    StatusPill(opp.category, MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
                    Spacer(Modifier.height(6.dp))
                    Text(opp.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    if (opp.subtitle.isNotBlank()) Text(opp.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (opp.status.isNotBlank()) Text(opp.status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

/**
 * Página dedicada exclusivamente ao Registro de Atividades Curriculares Complementares.
 */
@Composable
internal fun ComplementaryActivitiesDedicatedView(
    summary: ComplementaryActivitySummary?,
    onOpenRegister: () -> Unit,
    onOpenCertificate: (title: String, url: String) -> Unit = { _, _ -> },
    onRefresh: () -> Unit,
) {
    var targetHours by remember { mutableIntStateOf(200) }
    val approvedFloat = remember(summary?.approvedHours) {
        val raw = summary?.approvedHours.orEmpty()
        Regex("""(\d+(?:[.,]\d+)?)""").find(raw)?.groupValues?.get(1)?.replace(',', '.')?.toFloatOrNull() ?: 0f
    }
    val progressRatio = (approvedFloat / targetHours.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            ExpressiveSectionTitle("Registro de Atividades Curriculares Complementares", "${summary?.entries?.size ?: 0}")
        }
        item {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = summary?.infoMessage?.ifBlank { null }
                            ?: "Envie seus certificados de eventos, cursos, projetos e atividades complementares diretamente para validação da coordenação.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Horas validadas: ${summary?.approvedHours?.ifBlank { "0h" } ?: "0h"}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "${(progressRatio * 100).toInt()}% de ${targetHours}h",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        LinearProgressIndicator(
                            progress = { progressRatio },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(CircleShape),
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(listOf(100, 150, 200, 300)) { goal ->
                                FilterChip(
                                    selected = targetHours == goal,
                                    onClick = { targetHours = goal },
                                    label = { Text("Meta ${goal}h") },
                                    shape = CircleShape,
                                )
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onOpenRegister, shape = CircleShape) {
                            Icon(Icons.Rounded.UploadFile, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Cadastrar Certificado")
                        }
                        FilledTonalButton(onClick = onRefresh, shape = CircleShape) {
                            Icon(Icons.Rounded.Refresh, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Atualizar")
                        }
                    }
                }
            }
        }

        val entries = summary?.entries.orEmpty()
        if (entries.isEmpty()) {
            item {
                ExpressiveEmptyState(
                    icon = Icons.Rounded.WorkspacePremium,
                    title = "Nenhuma atividade registrada ainda",
                    subtitle = "Toque em \"Cadastrar Certificado\" para enviar suas horas complementares ao SIGAA.",
                    actionLabel = "Cadastrar Certificado",
                    onAction = onOpenRegister,
                )
            }
        } else {
            itemsIndexed(entries) { idx, entry ->
                SegmentedSurfaceCard(idx, entries.size) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(entry.description, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        if (entry.hours.isNotBlank()) {
                            StatusPill("${entry.hours}h", MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
                        }
                    }
                    if (entry.status.isNotBlank() || entry.date.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            listOf(entry.category, entry.status, entry.date).filter { it.isNotBlank() }.joinToString(" • "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (entry.certificateUrl.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { onOpenCertificate(entry.description, entry.certificateUrl) },
                            shape = CircleShape,
                        ) {
                            Icon(Icons.Rounded.PictureAsPdf, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Ver / Baixar Comprovante")
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun RegisterComplementaryActivitySheet(
    isSubmitting: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (description: String, hours: String, certUri: Uri?) -> Unit,
) {
    var description by remember { mutableStateOf("") }
    var hours by remember { mutableStateOf("") }
    var certUri by remember { mutableStateOf<Uri?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> certUri = uri }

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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Registrar Atividade Complementar", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(
                "Envie a descrição, carga horária e o certificado em PDF para solicitação de validação no SIGAA.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = description,
                onValueChange = { description = it },
                label = { Text("Descrição da atividade / evento *") },
                minLines = 2,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = hours,
                onValueChange = { hours = it.filter { c -> c.isDigit() } },
                label = { Text("Carga horária (horas) *") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedButton(
                onClick = { picker.launch(arrayOf("application/pdf", "image/*")) },
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Rounded.AttachFile, null)
                Spacer(Modifier.width(8.dp))
                Text(
                    if (certUri != null) "Certificado: ${certUri?.lastPathSegment?.takeLast(24)}"
                    else "Anexar Certificado (PDF ou imagem)"
                )
            }
            Button(
                onClick = { onSubmit(description, hours, certUri) },
                enabled = !isSubmitting && description.isNotBlank() && hours.isNotBlank(),
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth().height(54.dp),
            ) {
                if (isSubmitting) {
                    LoadingIndicator(modifier = Modifier.size(20.dp), color = MaterialTheme.colorScheme.onPrimary)
                    Spacer(Modifier.width(8.dp))
                    Text("Enviando ao SIGAA...")
                } else {
                    Icon(Icons.Rounded.UploadFile, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Enviar Registro")
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
internal fun CalendarTabView(
    calendars: List<CalendarSummary>,
    detail: AcademicCalendarDetail?,
    onRefresh: () -> Unit,
    onSelectCalendar: (CalendarSummary) -> Unit,
    onImportEvent: (AcademicCalendarEvent, String) -> Unit,
) {
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (calendars.isNotEmpty()) {
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(calendars.take(10), key = { it.id }) { cal ->
                        val active = detail?.periodLabel?.isNotBlank() == true &&
                            cal.label.contains(detail.periodLabel.replace("/", "."))
                        FilterChip(
                            selected = active,
                            onClick = { onSelectCalendar(cal) },
                            label = { Text(cal.label.replace("Calendário ", "").take(18)) },
                            shape = CircleShape,
                        )
                    }
                }
            }
        }

        if (detail == null || detail.events.isEmpty()) {
            item {
                ExpressiveEmptyState(
                    icon = Icons.Rounded.CalendarMonth,
                    title = "Calendário Acadêmico",
                    subtitle = "Carregue as datas oficiais de matrícula, aulas, férias e consolidação da UNIR.",
                    actionLabel = "Carregar Calendário",
                    onAction = onRefresh,
                )
            }
        } else {
            item {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(18.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text("Calendário Oficial UNIR", style = MaterialTheme.typography.labelMedium)
                            Text("Semestre ${detail.periodLabel}", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        }
                        StatusPill("${detail.events.size} datas", MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
            val grouped = detail.events.groupBy { it.category }
            grouped.forEach { (cat, evs) ->
                item { ExpressiveSectionTitle(cat, "${evs.size}") }
                itemsIndexed(evs) { idx, ev ->
                    SegmentedSurfaceCard(idx, evs.size) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(ev.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(2.dp))
                                Text(ev.dateRange, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                            }
                            FilledTonalIconButton(onClick = { onImportEvent(ev, detail.periodLabel) }) {
                                Icon(Icons.Rounded.EventAvailable, contentDescription = "Salvar na agenda do celular")
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun LibraryTabView(
    loans: List<LibraryLoanItem>,
    searchResults: List<LibrarySearchResult>,
    extraReport: PortalSectionReport? = null,
    isActionBusy: Boolean,
    onOpenDigitalLibrary: () -> Unit,
    onDownloadClearancePdf: () -> Unit = {},
    onRefreshLoans: () -> Unit,
    onRenewAll: () -> Unit,
    onSearch: (String) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Biblioteca Digital UNIR + Quitação PDF integrados na aba Biblioteca!
        item {
            Surface(
                onClick = onOpenDigitalLibrary,
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.MenuBook,
                            contentDescription = null,
                            modifier = Modifier.padding(10.dp).size(22.dp),
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        Text("Biblioteca Digital UNIR", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            "Acessar Minha Biblioteca e coleções digitais autenticadas",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "Abrir Biblioteca Digital")
                }
            }
        }

        item {
            FilledTonalButton(
                onClick = onDownloadClearancePdf,
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Rounded.PictureAsPdf, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Emitir Documento de Quitação (PDF)")
            }
        }

        extraReport?.sections.orEmpty().forEach { group ->
            item(key = "lib_ext_${group.heading}") {
                ExpressiveSectionTitle(group.heading, "${group.items.size}")
            }
            if (group.items.isEmpty()) {
                item(key = "lib_empty_${group.heading}") {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = group.statusMessage.ifBlank { "Nenhum registro encontrado." },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                }
            } else {
                itemsIndexed(group.items.take(15), key = { idx, it -> "lib_${group.heading}_${it.title}_$idx" }) { idx, item ->
                    SegmentedSurfaceCard(idx, group.items.take(15).size) {
                        Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        if (item.subtitle.isNotBlank()) Text(item.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (item.status.isNotBlank()) Text(item.status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }

        item { ExpressiveSectionTitle("Pesquisar no Acervo Físico UNIR") }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Título ou assunto do livro") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(1f),
                )
                FilledIconButton(onClick = { onSearch(query) }, enabled = query.isNotBlank()) {
                    Icon(Icons.Rounded.Search, contentDescription = "Buscar")
                }
            }
        }
        if (searchResults.isNotEmpty()) {
            itemsIndexed(searchResults.take(25)) { idx, book ->
                SegmentedSurfaceCard(idx, searchResults.take(25).size) {
                    Text(book.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    if (book.author.isNotBlank()) Text(book.author, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (book.callNumber.isNotBlank() || book.year.isNotBlank()) {
                        Text(listOf(book.year, book.callNumber, book.availability).filter { it.isNotBlank() }.joinToString(" • "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ExpressiveSectionTitle("Meus Empréstimos", "${loans.size}", Modifier.weight(1f))
                if (loans.isNotEmpty()) {
                    FilledTonalButton(
                        onClick = onRenewAll,
                        enabled = !isActionBusy,
                        shape = CircleShape,
                    ) {
                        if (isActionBusy) {
                            LoadingIndicator(modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Renovando...")
                        } else {
                            Text("Renovar")
                        }
                    }
                }
            }
        }
        if (loans.isEmpty()) {
            item {
                ExpressiveEmptyState(
                    icon = Icons.AutoMirrored.Rounded.MenuBook,
                    title = "Sem empréstimos ativos",
                    subtitle = "Você não possui livros emprestados na Biblioteca da UNIR no momento.",
                    actionLabel = "Atualizar",
                    onAction = onRefreshLoans,
                )
            }
        } else {
            itemsIndexed(loans) { idx, loan ->
                SegmentedSurfaceCard(idx, loans.size) {
                    Text(loan.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text("Devolução: ${loan.dueDate} • Código: ${loan.barcode}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ComponentSearchModuleView(
    results: List<ComponentSearchResult>,
    isLoading: Boolean,
    onOpenCourseByCode: (String) -> Unit,
    onSearch: (String) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Nome ou código da disciplina") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(1f),
                )
                FilledIconButton(onClick = { onSearch(query) }, enabled = query.isNotBlank() && !isLoading) {
                    if (isLoading) {
                        LoadingIndicator(modifier = Modifier.size(18.dp))
                    } else {
                        Icon(Icons.Rounded.Search, contentDescription = "Pesquisar")
                    }
                }
            }
        }
        if (results.isEmpty() && !isLoading) {
            item {
                ExpressiveEmptyState(
                    icon = Icons.Rounded.Search,
                    title = "Consultar Componentes Curriculares",
                    subtitle = "Digite o nome ou código de uma disciplina da UNIR para consultar carga horária e departamento.",
                )
            }
        } else {
            itemsIndexed(results.take(40)) { idx, comp ->
                SegmentedSurfaceCard(idx, results.take(40).size) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ClickableCourseCodeChip(code = comp.code, onClick = { onOpenCourseByCode(comp.code) })
                        if (comp.workload.isNotBlank()) {
                            StatusPill(comp.workload, MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(comp.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    if (comp.unit.isNotBlank() || comp.type.isNotBlank()) {
                        Text(listOf(comp.type, comp.unit).filter { it.isNotBlank() }.joinToString(" • "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
internal fun BondsTabView(
    bonds: List<StudentBond>,
    onRefresh: () -> Unit,
    onSwitchBond: (StudentBond) -> Unit,
) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (bonds.isEmpty()) {
            item {
                ExpressiveEmptyState(
                    icon = Icons.Rounded.SwitchAccount,
                    title = "Vínculos Acadêmicos",
                    subtitle = "Consulte seus vínculos de graduação/pós-graduação ativos no SIGAA.",
                    actionLabel = "Consultar Vínculos",
                    onAction = onRefresh,
                )
            }
        } else {
            item { ExpressiveSectionTitle("Seus Vínculos", "${bonds.size}") }
            itemsIndexed(bonds) { idx, bond ->
                SegmentedSurfaceCard(idx, bonds.size, onClick = { onSwitchBond(bond) }) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            StatusPill(bond.type, MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
                            Spacer(Modifier.height(6.dp))
                            Text(bond.description, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text("Identificador: ${bond.identifier}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Icon(Icons.Rounded.SwapHoriz, contentDescription = "Alternar vínculo", tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}

/**
 * Decodifica códigos de horário SIGAA (ex.: "24M12", "35T34", "6N12") das turmas selecionadas
 * na Rematrícula Online e retorna descrições amigáveis de qualquer choque de horário encontrado.
 */
internal fun detectEnrollmentScheduleConflicts(
    selectedClasses: List<OfferedCourseClass>,
): List<String> {
    if (selectedClasses.size < 2) return emptyList()
    val tokenRegex = Regex("""([2-7]+)([MTN])([1-6]+)""", RegexOption.IGNORE_CASE)
    val dayNames = mapOf('2' to "Seg", '3' to "Ter", '4' to "Qua", '5' to "Qui", '6' to "Sex", '7' to "Sáb")

    fun expandTokens(schedule: String): Set<String> {
        val out = linkedSetOf<String>()
        tokenRegex.findAll(schedule).forEach { m ->
            val days = m.groupValues[1]
            val shift = m.groupValues[2].uppercase()
            val slots = m.groupValues[3]
            days.forEach { d ->
                slots.forEach { s ->
                    out.add("$d$shift$s")
                }
            }
        }
        return out
    }

    val expanded = selectedClasses.map { cls ->
        cls to expandTokens(cls.schedule)
    }

    val conflicts = mutableListOf<String>()
    for (i in expanded.indices) {
        val (clsA, slotsA) = expanded[i]
        if (slotsA.isEmpty()) continue
        for (j in (i + 1) until expanded.size) {
            val (clsB, slotsB) = expanded[j]
            val overlap = slotsA.intersect(slotsB)
            if (overlap.isNotEmpty()) {
                val prettySlots = overlap.take(4).joinToString(", ") { tok ->
                    val d = dayNames[tok[0]] ?: tok[0].toString()
                    "$d ${tok[1]}${tok[2]}"
                }
                val labelA = clsA.code.ifBlank { clsA.name }
                val labelB = clsB.code.ifBlank { clsB.name }
                conflicts.add("$labelA × $labelB ($prettySlots)")
            }
        }
    }
    return conflicts
}

/**
 * Calcula status amigável e contagem regressiva para uma janela de matrícula
 * (ex.: "Abre em 12d", "Em andamento", "Encerrado"). Retorna Pair(label, isHighlighted).
 */
private fun computeEnrollmentWindowStatus(dateRange: String): Pair<String, Boolean>? {
    val matches = Regex("""(\d{2})/(\d{2})/(\d{4})""").findAll(dateRange).toList()
    if (matches.isEmpty()) return null
    val fmt = java.text.SimpleDateFormat("dd/MM/yyyy", Locale.ROOT).apply { isLenient = false }
    val startDate = runCatching { fmt.parse(matches.first().value) }.getOrNull() ?: return null
    val endDate = runCatching { fmt.parse(matches.last().value) }.getOrNull() ?: startDate

    val todayCal = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    val todayMs = todayCal.timeInMillis
    val dayMs = 86_400_000.0
    val startDays = kotlin.math.round((startDate.time - todayMs) / dayMs).toInt()
    val endDays = kotlin.math.round((endDate.time - todayMs) / dayMs).toInt()

    return when {
        startDays > 0 -> {
            if (startDays == 1) "Abre amanhã" to true
            else "Abre em ${startDays}d" to true
        }
        endDays >= 0 -> "Em andamento" to true
        else -> "Encerrado" to false
    }
}

private fun computeEnrollmentCountdownDetail(dateRange: String): String? {
    val matches = Regex("""(\d{2})/(\d{2})/(\d{4})""").findAll(dateRange).toList()
    if (matches.isEmpty()) return null
    val fmt = java.text.SimpleDateFormat("dd/MM/yyyy", Locale.ROOT).apply { isLenient = false }
    val startDate = runCatching { fmt.parse(matches.first().value) }.getOrNull() ?: return null
    val endDate = runCatching { fmt.parse(matches.last().value) }.getOrNull() ?: startDate

    val todayCal = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    val todayMs = todayCal.timeInMillis
    val dayMs = 86_400_000.0
    val startDays = kotlin.math.round((startDate.time - todayMs) / dayMs).toInt()
    val endDays = kotlin.math.round((endDate.time - todayMs) / dayMs).toInt()

    return when {
        startDays > 1 -> "Faltam $startDays dias para abrir (${matches.first().value})"
        startDays == 1 -> "Abre amanhã (${matches.first().value})!"
        endDays >= 0 -> "Janela prevista em andamento (até ${matches.last().value})"
        else -> "Última janela registrada: ${matches.first().value} a ${matches.last().value}"
    }
}

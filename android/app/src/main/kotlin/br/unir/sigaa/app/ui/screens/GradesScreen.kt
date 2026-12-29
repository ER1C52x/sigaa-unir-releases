package br.unir.sigaa.app.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import br.unir.sigaa.app.MainUiState
import br.unir.sigaa.app.ui.components.*

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun GradesScreen(
    state: MainUiState,
    onRefresh: () -> Unit,
    onOpenIndices: () -> Unit,
    onOpenCourseByCode: (String) -> Unit = {},
) {
    val haptics = rememberSigaaHaptics()
    val report = state.gradesReport
    val semesters = report?.semesters.orEmpty()
    var selectedPeriod by remember(semesters) {
        mutableStateOf(
            semesters.firstOrNull { it.entries.any { e -> e.result != "--" && e.result.isNotBlank() } }?.period
                ?: semesters.firstOrNull()?.period.orEmpty()
        )
    }
    val activeSemester = semesters.firstOrNull { it.period == selectedPeriod } ?: semesters.firstOrNull()
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = WindowInsets.statusBars,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            "Minhas Notas",
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        report?.issuedAt?.takeIf { it.isNotBlank() }?.let {
                            Text(
                                text = it,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                actions = {
                    FilledTonalIconButton(onClick = { haptics.tap(); onOpenIndices() }) {
                        Icon(Icons.Rounded.Analytics, contentDescription = "Índices acadêmicos")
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
            isRefreshing = state.isLoadingGrades && report != null,
            onRefresh = {
                haptics.confirm()
                onRefresh()
            },
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            when {
                state.isLoadingGrades && report == null -> {
                    GradesSkeletonPlaceholder()
                }
                state.gradesError != null && report == null -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        ExpressiveEmptyState(
                            icon = Icons.Rounded.CloudOff,
                            title = "Não foi possível carregar notas",
                            subtitle = state.gradesError,
                            actionLabel = "Tentar novamente",
                            onAction = { haptics.tap(); onRefresh() },
                        )
                    }
                }
                activeSemester == null -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        ExpressiveEmptyState(
                            icon = Icons.Rounded.Grade,
                            title = "Sem notas disponíveis",
                            subtitle = "Nenhuma disciplina encontrada no boletim.",
                            actionLabel = "Atualizar",
                            onAction = { haptics.tap(); onRefresh() },
                        )
                    }
                }
                else -> {
                    val spatialSpec = MaterialTheme.motionScheme.defaultSpatialSpec<androidx.compose.ui.unit.IntOffset>()
                    val effectsSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()

                    Column(modifier = Modifier.fillMaxSize()) {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(semesters, key = { it.period }) { sem ->
                                val selected = sem.period == activeSemester.period
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        haptics.select()
                                        selectedPeriod = sem.period
                                    },
                                    label = { Text(sem.period, fontWeight = FontWeight.SemiBold) },
                                    leadingIcon = if (selected) {
                                        { Icon(Icons.Rounded.Check, null, Modifier.size(16.dp)) }
                                    } else null,
                                    shape = CircleShape,
                                )
                            }
                        }

                        AnimatedContent(
                            targetState = activeSemester,
                            transitionSpec = {
                                (fadeIn(effectsSpec) + slideInVertically(spatialSpec) { it / 14 }) togetherWith
                                    (fadeOut(effectsSpec) + slideOutVertically(spatialSpec) { -it / 20 })
                            },
                            label = "SemesterGradesTransition",
                        ) { sem ->
                            val config = androidx.compose.ui.platform.LocalConfiguration.current
                            val useTwoColumns = config.screenWidthDp >= 600
                            val isCompactHeight = config.screenHeightDp < 520
                            val statPadding = if (isCompactHeight) 10.dp else 16.dp
                            val numericResults = sem.entries.mapNotNull {
                                it.result.replace(",", ".").toDoubleOrNull()
                            }
                            val avg = if (numericResults.isNotEmpty()) numericResults.average() else null
                            val approved = sem.entries.count { "APR" in it.status.uppercase() }
                            val totalAbsences = sem.entries.sumOf { it.absences }

                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                item {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Surface(
                                            modifier = Modifier.weight(1f),
                                            shape = RoundedCornerShape(20.dp),
                                            color = MaterialTheme.colorScheme.primaryContainer,
                                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                        ) {
                                            Column(Modifier.padding(statPadding)) {
                                                Text("Média", style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Spacer(Modifier.height(2.dp))
                                                Text(
                                                    text = avg?.let { String.format(java.util.Locale.forLanguageTag("pt-BR"), "%.1f", it) } ?: "--",
                                                    style = if (isCompactHeight) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium,
                                                    fontWeight = FontWeight.Bold,
                                                )
                                            }
                                        }
                                        Surface(
                                            modifier = Modifier.weight(1f),
                                            shape = RoundedCornerShape(20.dp),
                                            color = MaterialTheme.colorScheme.secondaryContainer,
                                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                        ) {
                                            Column(Modifier.padding(statPadding)) {
                                                Text("Aprovadas", style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Spacer(Modifier.height(2.dp))
                                                Text(
                                                    text = "$approved/${sem.entries.size}",
                                                    style = if (isCompactHeight) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium,
                                                    fontWeight = FontWeight.Bold,
                                                )
                                            }
                                        }
                                        Surface(
                                            modifier = Modifier.weight(1f),
                                            shape = RoundedCornerShape(20.dp),
                                            color = MaterialTheme.colorScheme.tertiaryContainer,
                                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                        ) {
                                            Column(Modifier.padding(statPadding)) {
                                                Text("Faltas", style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Spacer(Modifier.height(2.dp))
                                                Text(
                                                    text = "$totalAbsences",
                                                    style = if (isCompactHeight) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium,
                                                    fontWeight = FontWeight.Bold,
                                                )
                                            }
                                        }
                                    }
                                }

                                item {
                                    ExpressiveSectionTitle(
                                        title = "Boletim ${sem.period}",
                                        trailing = "${sem.entries.size} disciplinas",
                                    )
                                }

                                if (useTwoColumns) {
                                    val pairs = sem.entries.chunked(2)
                                    itemsIndexed(
                                        items = pairs,
                                        key = { rowIdx, pair -> "${sem.period}_row_${pair.first().code}_$rowIdx" },
                                    ) { rowIdx, pair ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            pair.forEachIndexed { colIdx, entry ->
                                                val idx = rowIdx * 2 + colIdx
                                                val (statusBg, statusFg) = gradeStatusColors(entry.status)
                                                Box(modifier = Modifier.weight(1f)) {
                                                    ExpressiveEntrance(index = idx) {
                                                        Surface(
                                                            onClick = {
                                                                haptics.tap()
                                                                onOpenCourseByCode(entry.code)
                                                            },
                                                            shape = RoundedCornerShape(22.dp),
                                                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                                                            modifier = Modifier.fillMaxWidth(),
                                                        ) {
                                                            Column(Modifier.padding(14.dp)) {
                                                                Row(
                                                                    verticalAlignment = Alignment.CenterVertically,
                                                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                                ) {
                                                                    ExpressiveShapeBadge(
                                                                        text = entry.result.ifBlank { "--" },
                                                                        shape = MaterialShapes.Cookie9Sided.toShape(),
                                                                        containerColor = statusBg,
                                                                        contentColor = statusFg,
                                                                        size = 48.dp,
                                                                    )
                                                                    Column(
                                                                        modifier = Modifier.weight(1f),
                                                                        verticalArrangement = Arrangement.spacedBy(3.dp),
                                                                    ) {
                                                                        Row(
                                                                            verticalAlignment = Alignment.CenterVertically,
                                                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                                        ) {
                                                                            ClickableCourseCodeChip(
                                                                                code = entry.code,
                                                                                onClick = {
                                                                                    haptics.tap()
                                                                                    onOpenCourseByCode(entry.code)
                                                                                },
                                                                            )
                                                                            StatusPill(
                                                                                text = entry.status.ifBlank { "EM CURSO" },
                                                                                containerColor = statusBg,
                                                                                contentColor = statusFg,
                                                                            )
                                                                        }
                                                                        Text(
                                                                            text = entry.discipline,
                                                                            style = MaterialTheme.typography.titleSmall,
                                                                            fontWeight = FontWeight.Bold,
                                                                            maxLines = 2,
                                                                            overflow = TextOverflow.Ellipsis,
                                                                        )
                                                                    }
                                                                }
                                                                Spacer(Modifier.height(10.dp))
                                                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                                                Spacer(Modifier.height(8.dp))
                                                                Row(
                                                                    modifier = Modifier.fillMaxWidth(),
                                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                                ) {
                                                                    GradeMetricCell("U1", entry.unit1.ifBlank { "—" })
                                                                    GradeMetricCell("U2", entry.unit2.ifBlank { "—" })
                                                                    GradeMetricCell("U3", entry.unit3.ifBlank { "—" })
                                                                    GradeMetricCell("Rec", entry.recovery.ifBlank { "—" })
                                                                    GradeMetricCell("Faltas", "${entry.absences}")
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                            if (pair.size == 1) {
                                                Spacer(Modifier.weight(1f))
                                            }
                                        }
                                    }
                                } else {
                                    itemsIndexed(
                                        items = sem.entries,
                                        key = { idx, e -> "${sem.period}_${e.code}_$idx" },
                                    ) { index, entry ->
                                        val (statusBg, statusFg) = gradeStatusColors(entry.status)
                                        ExpressiveEntrance(index = index) {
                                            SegmentedSurfaceCard(
                                                index = index,
                                                totalCount = sem.entries.size,
                                                onClick = {
                                                    haptics.tap()
                                                    onOpenCourseByCode(entry.code)
                                                },
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                                ) {
                                                    ExpressiveShapeBadge(
                                                        text = entry.result.ifBlank { "--" },
                                                        shape = MaterialShapes.Cookie9Sided.toShape(),
                                                        containerColor = statusBg,
                                                        contentColor = statusFg,
                                                        size = 56.dp,
                                                    )
                                                    Column(
                                                        modifier = Modifier.weight(1f),
                                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                                    ) {
                                                        Row(
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                        ) {
                                                            ClickableCourseCodeChip(
                                                                code = entry.code,
                                                                onClick = {
                                                                    haptics.tap()
                                                                    onOpenCourseByCode(entry.code)
                                                                },
                                                            )
                                                            StatusPill(
                                                                text = entry.status.ifBlank { "EM CURSO" },
                                                                containerColor = statusBg,
                                                                contentColor = statusFg,
                                                            )
                                                        }
                                                        Text(
                                                            text = entry.discipline,
                                                            style = MaterialTheme.typography.titleSmall,
                                                            fontWeight = FontWeight.Bold,
                                                        )
                                                    }
                                                }

                                                Spacer(Modifier.height(12.dp))
                                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                                Spacer(Modifier.height(10.dp))

                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                ) {
                                                    GradeMetricCell("Unid. 1", entry.unit1.ifBlank { "—" })
                                                    GradeMetricCell("Unid. 2", entry.unit2.ifBlank { "—" })
                                                    GradeMetricCell("Unid. 3", entry.unit3.ifBlank { "—" })
                                                    GradeMetricCell("Rec.", entry.recovery.ifBlank { "—" })
                                                    GradeMetricCell("Faltas", "${entry.absences}")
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
    }
}

@Composable
private fun GradeMetricCell(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

package br.unir.sigaa.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import br.unir.sigaa.app.MainUiState
import br.unir.sigaa.app.ui.components.*
import br.unir.sigaa.sdk.CourseSummary

private enum class ActivityFeedFilter(val label: String) {
    TODAS("Todas"),
    PENDENTES("Pendentes"),
    PROVAS("Provas"),
    ENVIADAS("Enviadas"),
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
fun ActivitiesHubScreen(
    state: MainUiState,
    onRefreshSigaaFeed: () -> Unit,
    onOpenCourseActivity: (CourseSummary) -> Unit,
    onOpenCourseByCode: (String) -> Unit = {},
    onToggleCompleted: (String) -> Unit,
    onDeletePost: (String) -> Unit,
    onShowMessage: (String) -> Unit = {},
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val haptics = rememberSigaaHaptics()
    var selectedFilter by remember { mutableStateOf(ActivityFeedFilter.TODAS) }
    var reminderTarget by remember { mutableStateOf<CustomReminderTarget?>(null) }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    val filteredFeed = remember(state.sigaaActivitiesFeed, selectedFilter) {
        when (selectedFilter) {
            ActivityFeedFilter.TODAS -> state.sigaaActivitiesFeed
            ActivityFeedFilter.PENDENTES -> state.sigaaActivitiesFeed.filter { !it.isCompleted }
            ActivityFeedFilter.PROVAS -> state.sigaaActivitiesFeed.filter { it.kind == "Prova" }
            ActivityFeedFilter.ENVIADAS -> state.sigaaActivitiesFeed.filter { it.isCompleted }
        }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = WindowInsets.statusBars,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            "Atividades & Entregas",
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "Puxe para baixo para sincronizar com o SIGAA",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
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
            isRefreshing = state.isSyncingActivitiesFeed && state.sigaaActivitiesFeed.isNotEmpty(),
            onRefresh = {
                haptics.confirm()
                onRefreshSigaaFeed()
            },
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(ActivityFeedFilter.entries) { _, filter ->
                            val count = when (filter) {
                                ActivityFeedFilter.TODAS -> state.sigaaActivitiesFeed.size
                                ActivityFeedFilter.PENDENTES -> state.sigaaActivitiesFeed.count { !it.isCompleted }
                                ActivityFeedFilter.PROVAS -> state.sigaaActivitiesFeed.count { it.kind == "Prova" }
                                ActivityFeedFilter.ENVIADAS -> state.sigaaActivitiesFeed.count { it.isCompleted }
                            }
                            FilterChip(
                                selected = selectedFilter == filter,
                                onClick = {
                                    haptics.select()
                                    selectedFilter = filter
                                },
                                label = { Text("${filter.label} ($count)") },
                                leadingIcon = if (selectedFilter == filter) {
                                    { Icon(Icons.Rounded.Check, null, Modifier.size(16.dp)) }
                                } else null,
                                shape = CircleShape,
                            )
                        }
                    }
                }

                if (state.isSyncingActivitiesFeed && state.sigaaActivitiesFeed.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            ExpressiveLoadingState("Sincronizando tarefas e provas das suas turmas...")
                        }
                    }
                } else if (filteredFeed.isEmpty()) {
                    item {
                        val hasCurrent = state.courses.any { br.unir.sigaa.sdk.SigaaScheduleDecoder.isCourseOngoingNow(it) }
                        ExpressiveEmptyState(
                            icon = Icons.Rounded.TaskAlt,
                            title = if (hasCurrent) {
                                "Nenhuma atividade encontrada"
                            } else {
                                "Sem disciplinas em andamento"
                            },
                            subtitle = if (hasCurrent) {
                                "Quando seus docentes publicarem tarefas, trabalhos ou provas nas turmas atuais do SIGAA, eles aparecerão aqui com contagem regressiva."
                            } else {
                                "Assim que você estiver matriculado em disciplinas no semestre atual, as entregas e avaliações aparecerão automaticamente aqui."
                            },
                            actionLabel = "Sincronizar agora",
                            onAction = {
                                haptics.tap()
                                onRefreshSigaaFeed()
                            },
                        )
                    }
                } else {
                    itemsIndexed(filteredFeed, key = { _, item -> item.id }) { index, item ->
                        val kindColors = when (item.kind) {
                            "Prova" -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
                            "Questionário" -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
                            else -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
                        }
                        val countdownColors = when {
                            item.isCompleted -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
                            item.isUrgent -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
                            else -> MaterialTheme.colorScheme.surfaceContainerHighest to MaterialTheme.colorScheme.onSurfaceVariant
                        }

                        SegmentedSurfaceCard(
                            index = index,
                            totalCount = filteredFeed.size,
                            onClick = {
                                haptics.tap()
                                onOpenCourseActivity(item.course)
                            },
                        ) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                ClickableCourseCodeChip(
                                    code = item.course.code,
                                    onClick = { haptics.tap(); onOpenCourseByCode(item.course.code) },
                                )
                                StatusPill(item.kind, kindColors.first, kindColors.second)
                                if (item.countdownLabel.isNotBlank()) {
                                    StatusPill(item.countdownLabel, countdownColors.first, countdownColors.second)
                                }
                                if (item.isCompleted) {
                                    StatusPill(
                                        "Enviada",
                                        MaterialTheme.colorScheme.primary,
                                        MaterialTheme.colorScheme.onPrimary,
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = item.course.name,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (item.dateLabel.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        Icons.Rounded.Schedule,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp),
                                        tint = if (item.isUrgent) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                    )
                                    Text(
                                        text = item.dateLabel,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        haptics.tap()
                                        reminderTarget = CustomReminderTarget(
                                            id = item.id,
                                            title = item.title,
                                            courseName = item.course.name,
                                            courseId = item.course.frontEndIdTurma,
                                            deadlineHint = item.dateLabel,
                                        )
                                    },
                                    shape = CircleShape,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                ) {
                                    Icon(Icons.Rounded.AlarmAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("Me lembrar", style = MaterialTheme.typography.labelMedium)
                                }
                                val canSubmitNow = item.canSubmitDirectly && !item.isCompleted && item.countdownLabel != "Encerrada"
                                FilledTonalButton(
                                    onClick = { haptics.tap(); onOpenCourseActivity(item.course) },
                                    shape = CircleShape,
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                ) {
                                    Icon(
                                        if (canSubmitNow) Icons.Rounded.UploadFile else Icons.AutoMirrored.Rounded.OpenInNew,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        if (canSubmitNow) "Enviar entrega" else "Abrir na Turma",
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                }
                            }
                        }
                    }
                }

                // Seção de avaliações/entregas salvas com gestos Swipe (Concluir / Remover + Desfazer)
                if (state.customPosts.isNotEmpty()) {
                    item {
                        Spacer(Modifier.height(6.dp))
                        ExpressiveSectionTitle("Avaliações & Entregas Salvas", "Deslize p/ concluir ou remover")
                    }
                    itemsIndexed(state.customPosts, key = { _, p -> p.id }) { idx, post ->
                        val dismissState = rememberSwipeToDismissBoxState()
                        LaunchedEffect(dismissState.currentValue) {
                            when (dismissState.currentValue) {
                                SwipeToDismissBoxValue.StartToEnd -> {
                                    haptics.confirm()
                                    onToggleCompleted(post.id)
                                    dismissState.snapTo(SwipeToDismissBoxValue.Settled)
                                }
                                SwipeToDismissBoxValue.EndToStart -> {
                                    haptics.gestureThreshold()
                                    onDeletePost(post.id)
                                }
                                SwipeToDismissBoxValue.Settled -> Unit
                            }
                        }

                        SwipeToDismissBox(
                            state = dismissState,
                            backgroundContent = {
                                val dir = dismissState.dismissDirection
                                val bgColor = when (dir) {
                                    SwipeToDismissBoxValue.StartToEnd -> MaterialTheme.colorScheme.primaryContainer
                                    SwipeToDismissBoxValue.EndToStart -> MaterialTheme.colorScheme.errorContainer
                                    else -> MaterialTheme.colorScheme.surfaceContainerLowest
                                }
                                val align = if (dir == SwipeToDismissBoxValue.StartToEnd) Alignment.CenterStart else Alignment.CenterEnd
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(segmentedItemShape(idx, state.customPosts.size))
                                        .background(bgColor)
                                        .padding(horizontal = 20.dp),
                                    contentAlignment = align,
                                ) {
                                    if (dir == SwipeToDismissBoxValue.StartToEnd) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Icon(Icons.Rounded.CheckCircle, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                                            Text(
                                                if (post.completed) "Reabrir" else "Concluir",
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            )
                                        }
                                    } else if (dir == SwipeToDismissBoxValue.EndToStart) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Text(
                                                "Remover",
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onErrorContainer,
                                            )
                                            Icon(Icons.Rounded.DeleteOutline, null, tint = MaterialTheme.colorScheme.onErrorContainer)
                                        }
                                    }
                                }
                            },
                        ) {
                            SegmentedSurfaceCard(index = idx, totalCount = state.customPosts.size) {
                                Row(
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Checkbox(
                                        checked = post.completed,
                                        onCheckedChange = {
                                            haptics.toggle(it)
                                            onToggleCompleted(post.id)
                                        },
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            if (post.courseCode.isNotBlank() && post.courseCode != "GERAL") {
                                                ClickableCourseCodeChip(
                                                    code = post.courseCode,
                                                    onClick = { haptics.tap(); onOpenCourseByCode(post.courseCode) },
                                                )
                                            }
                                            if (post.submittedToSigaa) {
                                                StatusPill(
                                                    "Enviada ao SIGAA",
                                                    MaterialTheme.colorScheme.primaryContainer,
                                                    MaterialTheme.colorScheme.onPrimaryContainer,
                                                )
                                            }
                                        }
                                        Text(
                                            text = post.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            textDecoration = if (post.completed) TextDecoration.LineThrough else TextDecoration.None,
                                        )
                                        Text(
                                            text = listOf(post.courseName, post.dueDate, post.dueTime)
                                                .filter { it.isNotBlank() }
                                                .joinToString(" • "),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    IconButton(onClick = { haptics.reject(); onDeletePost(post.id) }) {
                                        Icon(
                                            Icons.Rounded.DeleteOutline,
                                            contentDescription = "Remover",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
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

    reminderTarget?.let { target ->
        CustomReminderSheet(
            target = target,
            onSchedule = { triggerAtMillis, friendlyTime ->
                br.unir.sigaa.app.notifications.CustomReminderWorker.schedule(
                    context = context,
                    reminderId = target.id,
                    title = "Lembrete: ${target.title}",
                    body = "${target.courseName}${if (target.deadlineHint.isNotBlank()) " • ${target.deadlineHint}" else ""}",
                    triggerAtMillis = triggerAtMillis,
                    courseName = target.courseName,
                    courseId = target.courseId,
                    section = "ATIVIDADES",
                )
                reminderTarget = null
                onShowMessage("Lembrete agendado para $friendlyTime!")
            },
            onDismiss = { reminderTarget = null },
        )
    }
}

package br.unir.sigaa.app.ui.screens

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Assignment
import androidx.compose.material.icons.automirrored.rounded.EventNote
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import br.unir.sigaa.app.CourseDetailUiState
import br.unir.sigaa.app.CourseSection
import br.unir.sigaa.app.data.AbsenceRiskLevel
import br.unir.sigaa.app.data.AcademicCalculators
import br.unir.sigaa.app.ui.components.*
import br.unir.sigaa.sdk.*

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CourseDetailScreen(
    detail: CourseDetailUiState,
    busyFileKeys: Set<String> = emptySet(),
    snackbarMessage: String? = null,
    showBackButton: Boolean = true,
    onBack: () -> Unit,
    onSelectSection: (CourseSection, Boolean) -> Unit,
    onOpenNews: (String) -> Unit,
    onDismissNews: () -> Unit,
    onOpenContent: (String) -> Unit,
    onDismissContent: () -> Unit,
    onOpenReferenceDetail: (CourseReference) -> Unit = {},
    onDismissReferenceDetail: () -> Unit = {},
    onPreviewLocalFile: (Uri, String) -> Unit = { _, _ -> },
    onOpenPoll: (String) -> Unit,
    onDismissPoll: () -> Unit,
    onVotePoll: (pollId: String, optionValue: String) -> Unit,
    onDownloadFile: (fileId: String, fromPrincipal: Boolean, previewOnly: Boolean) -> Unit,
    onDownloadAllZip: () -> Unit,
    onDownloadAllOfflineMaterials: () -> Unit = {},
    onDownloadAuthenticatedUrl: (url: String, fallbackName: String) -> Unit,
    onPreviewAuthenticatedUrl: (url: String, fallbackName: String) -> Unit = onDownloadAuthenticatedUrl,
    onOpenImage: (title: String, bytes: ByteArray, fileName: String) -> Unit,
    onOpenTaskSubmission: (String) -> Unit,
    onDismissTaskSubmission: () -> Unit,
    onSubmitSigaaTask: (CourseTask, String, Uri?) -> Unit,
    onSubmitTaskImagesPdf: (CourseTask, String, List<Uri>) -> Unit = { _, _, _ -> },
    onOpenQuiz: (CourseQuiz) -> Unit = {},
    onDismissQuiz: () -> Unit = {},
    onSubmitQuiz: (Map<String, String>, Map<String, Set<String>>, Map<String, String>) -> Unit = { _, _, _ -> },
    onImportExamToPlanner: (CourseExam) -> Unit,
    onFilterTimeline: (String, String) -> Unit,
    onSendDirectMessage: (recipientLogin: String, subject: String, body: String) -> Unit,
    onShowMessage: (String) -> Unit = {},
    loadImageBytes: suspend (String) -> ByteArray?,
) {
    val context = LocalContext.current
    val haptics = rememberSigaaHaptics()
    var taskToSubmit by remember { mutableStateOf<CourseTask?>(null) }
    var directMessageRecipient by remember { mutableStateOf<String?>(null) }
    var showSectionsSheet by remember { mutableStateOf(false) }
    var reminderTarget by remember { mutableStateOf<CustomReminderTarget?>(null) }

    val primarySections = remember {
        listOf(
            CourseSection.PRINCIPAL,
            CourseSection.MATERIAIS,
            CourseSection.ATIVIDADES,
            CourseSection.NOTAS,
        )
    }
    val isSecondarySelected = detail.selectedSection !in primarySections

    val spatialSpec = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
    val effectsSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()

    PredictiveBackContainer(
        enabled = showBackButton,
        onBack = onBack,
    ) {
        Scaffold(
        topBar = {
            Column(modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainerLow)) {
                TopAppBar(
                    navigationIcon = {
                        if (showBackButton) {
                            IconButton(onClick = onBack) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Voltar")
                            }
                        }
                    },
                    title = {
                        Column {
                            Text(
                                text = detail.course.name,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "${detail.course.code} • ${detail.course.period} • Turma ${detail.course.classNumber}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    actions = {
                        FilledTonalIconButton(onClick = { haptics.tap(); showSectionsSheet = true }) {
                            Icon(Icons.Rounded.GridView, contentDescription = "Todas as seções")
                        }
                        Spacer(Modifier.width(4.dp))
                        ExpressiveRefreshIconButton(
                            isRefreshing = detail.isLoading,
                            onClick = { haptics.confirm(); onSelectSection(detail.selectedSection, true) },
                            contentDescription = "Atualizar seção",
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                )

                // Barra enxuta: 4 seções principais + botão "Mais ▾" (sem rolagem infinita!)
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(primarySections) { section ->
                        val selected = detail.selectedSection == section
                        FilterChip(
                            selected = selected,
                            onClick = { haptics.select(); onSelectSection(section, false) },
                            label = {
                                Text(
                                    text = section.label,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = sectionIcon(section),
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            shape = CircleShape,
                        )
                    }
                    item(key = "more_sections_chip") {
                        FilterChip(
                            selected = isSecondarySelected,
                            onClick = { haptics.tap(); showSectionsSheet = true },
                            label = {
                                Text(
                                    text = if (isSecondarySelected) detail.selectedSection.label else "Mais",
                                    fontWeight = if (isSecondarySelected) FontWeight.Bold else FontWeight.Medium,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (isSecondarySelected) sectionIcon(detail.selectedSection) else Icons.Rounded.Apps,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            trailingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            shape = CircleShape,
                        )
                    }
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.surface,
    ) { innerPadding ->
        val hasSectionData = when (detail.selectedSection) {
            CourseSection.PRINCIPAL -> detail.home != null
            CourseSection.NOTICIAS -> detail.news != null
            CourseSection.NOTAS -> detail.grades != null
            CourseSection.FREQUENCIA -> detail.attendance != null
            CourseSection.MATERIAIS -> detail.files != null
            CourseSection.ATIVIDADES -> detail.tasks != null
            CourseSection.FORUNS -> detail.forums != null
            CourseSection.PLANO_CURSO -> detail.syllabus != null
            CourseSection.PROGRAMA -> detail.program != null
            CourseSection.GRUPO -> detail.group != null
            CourseSection.PARTICIPANTES -> detail.participants != null
            CourseSection.ESTATISTICAS -> detail.statistics != null
        }

        ExpressivePullToRefresh(
            isRefreshing = detail.isLoading && hasSectionData,
            onRefresh = { onSelectSection(detail.selectedSection, true) },
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            if (detail.isLoading && !hasSectionData) {
                ExpressiveLoadingState(
                    message = "Carregando ${detail.selectedSection.label}...",
                    modifier = Modifier.align(Alignment.Center),
                )
            } else if (detail.error != null && !hasSectionData) {
                ExpressiveEmptyState(
                    icon = Icons.Rounded.ErrorOutline,
                    title = "Não foi possível carregar",
                    subtitle = detail.error,
                    actionLabel = "Tentar novamente",
                    onAction = { onSelectSection(detail.selectedSection, true) },
                    modifier = Modifier.align(Alignment.Center),
                )
            } else {
                val scaleSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
                AnimatedContent(
                    targetState = detail.selectedSection,
                    transitionSpec = {
                        val dir = if (targetState.ordinal >= initialState.ordinal) 1 else -1
                        (fadeIn(effectsSpec) +
                            slideInHorizontally(spatialSpec) { it / 5 * dir } +
                            androidx.compose.animation.scaleIn(scaleSpec, initialScale = 0.97f)) togetherWith
                            (fadeOut(effectsSpec) +
                                slideOutHorizontally(spatialSpec) { -it / 6 * dir } +
                                androidx.compose.animation.scaleOut(scaleSpec, targetScale = 0.97f))
                    },
                    label = "CourseSectionTransition",
                ) { section ->
                    when (section) {
                        CourseSection.PRINCIPAL -> PrincipalSectionView(
                            home = detail.home,
                            busyFileKeys = busyFileKeys,
                            onDownloadItem = { fileId, preview -> onDownloadFile(fileId, true, preview) },
                        )
                        CourseSection.NOTICIAS -> NewsSectionView(
                            news = detail.news.orEmpty(),
                            onOpenNews = onOpenNews,
                        )
                        CourseSection.NOTAS -> CourseGradesSectionView(
                            grades = detail.grades,
                        )
                        CourseSection.FREQUENCIA -> AttendanceSectionView(
                            attendance = detail.attendance,
                            courseSchedule = detail.course.schedule,
                        )
                        CourseSection.MATERIAIS -> MaterialsSectionView(
                            filesResult = detail.files,
                            references = detail.references.orEmpty(),
                            contents = detail.contents.orEmpty(),
                            videos = detail.videos.orEmpty(),
                            busyFileKeys = busyFileKeys,
                            isDownloadingAllOffline = detail.isDownloadingAllMaterials,
                            isLoadingReferenceDetail = detail.isLoadingReferenceDetail,
                            onDownloadFile = { fileId, preview -> onDownloadFile(fileId, false, preview) },
                            onDownloadAllZip = onDownloadAllZip,
                            onDownloadAllOffline = onDownloadAllOfflineMaterials,
                            onOpenContent = onOpenContent,
                            onOpenReferenceDetail = onOpenReferenceDetail,
                        )
                        CourseSection.ATIVIDADES -> ActivitiesSectionView(
                            tasks = detail.tasks.orEmpty(),
                            exams = detail.exams.orEmpty(),
                            quizzes = detail.quizzes.orEmpty(),
                            polls = detail.polls.orEmpty(),
                            busyFileKeys = busyFileKeys,
                            isLoadingQuiz = detail.isLoadingQuiz,
                            onViewSubmission = onOpenTaskSubmission,
                            onOpenSubmitTask = { taskToSubmit = it },
                            onImportExam = onImportExamToPlanner,
                            onOpenQuiz = onOpenQuiz,
                            onOpenPoll = onOpenPoll,
                            onRequestReminder = { id, title, deadline ->
                                reminderTarget = CustomReminderTarget(
                                    id = id,
                                    title = title,
                                    courseName = detail.course.name,
                                    courseId = detail.course.frontEndIdTurma,
                                    deadlineHint = deadline,
                                )
                            },
                        )
                        CourseSection.FORUNS -> ForumsSectionView(forums = detail.forums.orEmpty())
                        CourseSection.PLANO_CURSO -> SyllabusSectionView(syllabus = detail.syllabus)
                        CourseSection.PROGRAMA -> ProgramSectionView(program = detail.program)
                        CourseSection.GRUPO -> GroupSectionView(group = detail.group)
                        CourseSection.PARTICIPANTES -> ParticipantsSectionView(
                            participants = detail.participants,
                            onMessageLogin = { login -> directMessageRecipient = login },
                            loadImageBytes = loadImageBytes,
                        )
                        CourseSection.ESTATISTICAS -> StatisticsSectionView(
                            courseCode = detail.course.code,
                            statistics = detail.statistics,
                            timeline = detail.timeline.orEmpty(),
                            initialStartDate = detail.timelineStartDate,
                            initialEndDate = detail.timelineEndDate,
                            onFilterTimeline = onFilterTimeline,
                            onOpenImage = onOpenImage,
                            loadImageBytes = loadImageBytes,
                        )
                    }
                }
            }
        }
    }
    }

    // Modal: Detalhe da Notícia
    detail.openedNews?.let { newsDetail ->
        ModalBottomSheet(
            onDismissRequest = onDismissNews,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp, vertical = 8.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                StatusPill(
                    text = newsDetail.dateTime.ifBlank { "Notícia da Turma" },
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Text(newsDetail.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                HorizontalDivider()
                LinkifiedText(newsDetail.contentText.ifBlank { "Sem conteúdo adicional." }, style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    // Modal: Detalhe de Conteúdo / Página Web
    detail.openedContent?.let { contentDetail ->
        ModalBottomSheet(
            onDismissRequest = onDismissContent,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp, vertical = 8.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                StatusPill(
                    text = "Conteúdo / Página Web",
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Text(contentDetail.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                HorizontalDivider()
                LinkifiedText(contentDetail.bodyText.ifBlank { "Sem conteúdo textual." }, style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    // Modal: Visualização de Referência / Disponibilidade do Livro por Campus
    detail.openedReferenceDetail?.let { refDetail ->
        ModalBottomSheet(
            onDismissRequest = onDismissReferenceDetail,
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StatusPill(
                        text = refDetail.type.ifBlank { "Referência" },
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    if (refDetail.bookYear.isNotBlank()) {
                        StatusPill(
                            text = listOf(refDetail.bookEdition.takeIf { it.isNotBlank() }?.let { "Ed. $it" }, refDetail.bookYear)
                                .filterNotNull().joinToString(" • "),
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
                Text(
                    text = refDetail.bookTitle.ifBlank { refDetail.description },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                if (refDetail.bookAuthor.isNotBlank()) {
                    Text(
                        text = refDetail.bookAuthor,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (refDetail.details.isNotBlank()) {
                    LinkifiedText(
                        text = refDetail.details,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                if (!refDetail.url.isNullOrBlank()) {
                    FilledTonalButton(
                        onClick = {
                            haptics.tap()
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(refDetail.url))) }
                        },
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Abrir link da referência")
                    }
                }

                HorizontalDivider()
                Text(
                    text = "Exemplares Disponíveis por Campus (${refDetail.copies.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (refDetail.copies.isEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "Nenhum exemplar físico vinculado/encontrado no acervo da UNIR para esta referência.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        refDetail.copies.forEachIndexed { idx, copy ->
                            val isAvailable = "dispon" in copy.situation.lowercase()
                            SegmentedSurfaceCard(idx, refDetail.copies.size) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = copy.library.ifBlank { "Biblioteca UNIR" },
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    StatusPill(
                                        text = copy.situation.ifBlank { "Consultar" },
                                        containerColor = if (isAvailable) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer,
                                        contentColor = if (isAvailable) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onErrorContainer,
                                    )
                                }
                                val infoLine = listOfNotNull(
                                    copy.callNumber.takeIf { it.isNotBlank() }?.let { "Localização: $it" },
                                    copy.barcode.takeIf { it.isNotBlank() }?.let { "Cód. Barras: $it" },
                                    copy.collection.takeIf { it.isNotBlank() },
                                    copy.status.takeIf { it.isNotBlank() },
                                ).joinToString(" • ")
                                if (infoLine.isNotBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(infoLine, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
                OutlinedButton(
                    onClick = onDismissReferenceDetail,
                    shape = CircleShape,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Fechar")
                }
            }
        }
    }

    // Modal: Votar / Ver Resultados de Enquete
    detail.openedPoll?.let { poll ->
        var selectedOption by remember(poll.pollId) { mutableStateOf(poll.options.firstOrNull()?.id.orEmpty()) }
        ModalBottomSheet(
            onDismissRequest = onDismissPoll,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp, vertical = 8.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Enquete da Turma", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                LinkifiedText(poll.question, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                HorizontalDivider()
                poll.options.forEach { opt ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (selectedOption == opt.id && poll.canVote) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        onClick = { if (poll.canVote) selectedOption = opt.id },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                if (poll.canVote) {
                                    RadioButton(selected = selectedOption == opt.id, onClick = { selectedOption = opt.id })
                                }
                                Text(opt.label, style = MaterialTheme.typography.bodyMedium)
                            }
                            if (!poll.canVote && (opt.votes > 0 || opt.percent.isNotBlank())) {
                                Text(
                                    text = "${opt.votes} (${opt.percent})",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }
                if (poll.canVote && selectedOption.isNotBlank()) {
                    Button(
                        onClick = { onVotePoll(poll.pollId, selectedOption) },
                        enabled = !detail.isSubmittingTask,
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                    ) {
                        if (detail.isSubmittingTask) {
                            LoadingIndicator(modifier = Modifier.size(20.dp), color = MaterialTheme.colorScheme.onPrimary)
                            Spacer(Modifier.width(8.dp))
                            Text("Registrando voto...")
                        } else {
                            Icon(Icons.Rounded.HowToVote, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Confirmar Voto")
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    // Modal: Detalhe de Tarefa Enviada / Corrigida
    detail.openedTaskSubmission?.let { sub ->
        ModalBottomSheet(
            onDismissRequest = onDismissTaskSubmission,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp, vertical = 8.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Resposta Enviada & Correção", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                val subFileName = sub.submittedFileName
                val subFileUrl = sub.submittedFileUrl
                if (!subFileName.isNullOrBlank()) {
                    val canPreviewInline = isLikelyPreviewable(subFileName)
                    val isPreviewBusy = !subFileUrl.isNullOrBlank() && "preview:$subFileUrl" in busyFileKeys
                    val isDownloadBusy = !subFileUrl.isNullOrBlank() && "download:$subFileUrl" in busyFileKeys
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        onClick = {
                            if (!subFileUrl.isNullOrBlank() && !isPreviewBusy && !isDownloadBusy) {
                                if (canPreviewInline) {
                                    onPreviewAuthenticatedUrl(subFileUrl, subFileName)
                                } else {
                                    onDownloadAuthenticatedUrl(subFileUrl, subFileName)
                                }
                            }
                        },
                        enabled = !subFileUrl.isNullOrBlank() && !isPreviewBusy && !isDownloadBusy,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    if (subFileName.endsWith(".pdf", true)) Icons.Rounded.PictureAsPdf
                                    else if (canPreviewInline) Icons.Rounded.Image
                                    else Icons.Rounded.Description,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(subFileName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                    if (!subFileUrl.isNullOrBlank()) {
                                        Text(
                                            text = when {
                                                isPreviewBusy -> "Carregando visualização..."
                                                isDownloadBusy -> "Baixando para Downloads..."
                                                canPreviewInline -> "Toque para visualizar no app"
                                                else -> "Toque para baixar"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                            }
                            if (!subFileUrl.isNullOrBlank()) {
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    if (canPreviewInline) {
                                        IconButton(
                                            onClick = { onPreviewAuthenticatedUrl(subFileUrl, subFileName) },
                                            enabled = !isPreviewBusy,
                                        ) {
                                            if (isPreviewBusy) {
                                                LoadingIndicator(modifier = Modifier.size(20.dp))
                                            } else {
                                                Icon(Icons.Rounded.Visibility, contentDescription = "Visualizar no app")
                                            }
                                        }
                                    }
                                    FilledTonalIconButton(
                                        onClick = { onDownloadAuthenticatedUrl(subFileUrl, subFileName) },
                                        enabled = !isDownloadBusy,
                                    ) {
                                        if (isDownloadBusy) {
                                            LoadingIndicator(modifier = Modifier.size(20.dp))
                                        } else {
                                            Icon(Icons.Rounded.Download, contentDescription = "Baixar para Downloads")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (sub.studentComment.isNotBlank()) {
                    Text("Seu comentário:", style = MaterialTheme.typography.labelLarge)
                    LinkifiedText(sub.studentComment, style = MaterialTheme.typography.bodyMedium)
                }
                HorizontalDivider()
                Text("Correção do Docente", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                if (!sub.correctionGrade.isNullOrBlank()) {
                    StatusPill(
                        text = "Nota: ${sub.correctionGrade}",
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
                LinkifiedText(
                    text = sub.correctionComment.ifBlank { "Sem comentários de correção registrados." },
                    style = MaterialTheme.typography.bodyMedium,
                )
                AnimatedVisibility(visible = !snackbarMessage.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.inverseSurface,
                        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    ) {
                        Text(
                            text = snackbarMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    // Modal: Responder / Visualizar Questionário nativamente
    detail.openedQuiz?.let { openedQuiz ->
        QuizAnswerSheet(
            quizDetail = openedQuiz,
            isSubmitting = detail.isSubmittingQuiz,
            onSubmit = onSubmitQuiz,
            onDismiss = onDismissQuiz,
        )
    }

    // Modal: Enviar Trabalho / Tarefa para o SIGAA (arquivo único ou múltiplas fotos -> PDF)
    taskToSubmit?.let { task ->
        SubmitSigaaTaskSheet(
            task = task,
            isSubmitting = detail.isSubmittingTask,
            onPreviewLocalFile = onPreviewLocalFile,
            onDismiss = { taskToSubmit = null },
            onSubmit = { comment, uri ->
                onSubmitSigaaTask(task, comment, uri)
                taskToSubmit = null
            },
            onSubmitImagesPdf = { comment, uris ->
                onSubmitTaskImagesPdf(task, comment, uris)
                taskToSubmit = null
            },
        )
    }

    // Modal: Enviar Mensagem Direta a Docente/Colega via Caixa Postal
    directMessageRecipient?.let { recipient ->
        ComposeMailboxSheet(
            initialRecipient = recipient,
            isSending = false,
            onPreviewLocalFile = onPreviewLocalFile,
            onDismiss = { directMessageRecipient = null },
            onSend = { to, subj, body, _ ->
                onSendDirectMessage(to, subj, body)
                directMessageRecipient = null
            },
        )
    }

    // Modal: Menu Rápido da Turma Virtual (todas as 12 seções organizadas em grade 2 colunas)
    if (showSectionsSheet) {
        CourseSectionsMenuSheet(
            selected = detail.selectedSection,
            onSelect = { section ->
                haptics.select()
                showSectionsSheet = false
                onSelectSection(section, false)
            },
            onDismiss = { showSectionsSheet = false },
        )
    }

    // Modal: Agendar Lembrete Personalizado para Tarefa ou Avaliação (item 2.3)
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CourseSectionsMenuSheet(
    selected: CourseSection,
    onSelect: (CourseSection) -> Unit,
    onDismiss: () -> Unit,
) {
    val groups = listOf(
        "Dia a dia" to listOf(
            CourseSection.PRINCIPAL to "Tópicos de aula",
            CourseSection.MATERIAIS to "Arquivos, links e vídeos",
            CourseSection.ATIVIDADES to "Tarefas, provas e enquetes",
            CourseSection.NOTICIAS to "Avisos do docente",
        ),
        "Desempenho" to listOf(
            CourseSection.NOTAS to "Unidades e médias",
            CourseSection.FREQUENCIA to "Presenças e faltas",
            CourseSection.ESTATISTICAS to "Gráfico e linha do tempo",
        ),
        "Turma e Documentos" to listOf(
            CourseSection.PARTICIPANTES to "Docentes e colegas",
            CourseSection.FORUNS to "Discussões da turma",
            CourseSection.PLANO_CURSO to "Cronograma e metodologia",
            CourseSection.PROGRAMA to "Ementa oficial",
            CourseSection.GRUPO to "Seu grupo na disciplina",
        ),
    )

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
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = "Seções da Turma Virtual",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            groups.forEach { (groupTitle, entries) ->
                Text(
                    text = groupTitle,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                )
                entries.chunked(2).forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        rowItems.forEach { (section, subtitle) ->
                            val isSel = section == selected
                            Surface(
                                onClick = { onSelect(section) },
                                shape = RoundedCornerShape(18.dp),
                                color = if (isSel) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerLow
                                },
                                contentColor = if (isSel) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        imageVector = sectionIcon(section),
                                        contentDescription = null,
                                        tint = if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = section.label,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = subtitle,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                        if (rowItems.size == 1) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

private fun sectionIcon(section: CourseSection) = when (section) {
    CourseSection.PRINCIPAL -> Icons.Rounded.Home
    CourseSection.NOTICIAS -> Icons.Rounded.Newspaper
    CourseSection.NOTAS -> Icons.Rounded.Grade
    CourseSection.FREQUENCIA -> Icons.Rounded.EventAvailable
    CourseSection.MATERIAIS -> Icons.Rounded.FolderOpen
    CourseSection.ATIVIDADES -> Icons.AutoMirrored.Rounded.Assignment
    CourseSection.FORUNS -> Icons.Rounded.Forum
    CourseSection.PLANO_CURSO -> Icons.Rounded.Description
    CourseSection.PROGRAMA -> Icons.AutoMirrored.Rounded.MenuBook
    CourseSection.GRUPO -> Icons.Rounded.GroupWork
    CourseSection.PARTICIPANTES -> Icons.Rounded.Groups
    CourseSection.ESTATISTICAS -> Icons.Rounded.BarChart
}

// ============================================================================
// FÓRUNS, PROGRAMA, GRUPO & PLANO DE CURSO
// ============================================================================
@Composable
private fun ForumsSectionView(forums: List<CourseForum>) {
    if (forums.isEmpty()) {
        ExpressiveEmptyState(
            icon = Icons.Rounded.Forum,
            title = "Nenhum fórum nesta turma",
            subtitle = "O docente não criou fóruns de discussão nesta disciplina.",
        )
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { ExpressiveSectionTitle("Fóruns da Turma", "${forums.size}") }
        itemsIndexed(forums) { idx, forum ->
            SegmentedSurfaceCard(idx, forums.size) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(forum.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    StatusPill(
                        "${forum.topicsCount} tópicos",
                        MaterialTheme.colorScheme.secondaryContainer,
                        MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
                if (forum.description.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(forum.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun ProgramSectionView(program: CourseProgramInfo?) {
    if (program == null || (program.componentName.isBlank() && program.syllabusEmenta.isBlank())) {
        ExpressiveEmptyState(
            icon = Icons.AutoMirrored.Rounded.MenuBook,
            title = "Programa indisponível",
            subtitle = "Não foi possível carregar o programa oficial deste componente curricular.",
        )
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(program.componentName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        listOf(program.workload, program.componentType, program.responsibleUnit)
                            .filter { it.isNotBlank() }
                            .joinToString(" • "),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
        val sections = listOf(
            "Ementa" to program.syllabusEmenta,
            "Objetivos" to program.objectives,
            "Conteúdo Programático" to program.content,
            "Referências Bibliográficas" to program.references,
        ).filter { it.second.isNotBlank() }

        sections.forEach { (title, body) ->
            item { ExpressiveSectionTitle(title) }
            item {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    LinkifiedText(body, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(16.dp))
                }
            }
        }
    }
}

@Composable
private fun GroupSectionView(group: CourseGroupInfo?) {
    if (group == null || group.members.isEmpty()) {
        ExpressiveEmptyState(
            icon = Icons.Rounded.GroupWork,
            title = "Sem grupo atribuído",
            subtitle = group?.emptyMessage?.ifBlank { null }
                ?: "Você ainda não está cadastrado em nenhum grupo de trabalho nesta turma.",
        )
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        item { ExpressiveSectionTitle(group.groupName, "${group.members.size} integrante(s)") }
        itemsIndexed(group.members) { idx, member ->
            SegmentedSurfaceCard(idx, group.members.size) {
                Text(member, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun SyllabusSectionView(syllabus: CourseSyllabus?) {
    if (syllabus == null || (syllabus.methodology.isBlank() && syllabus.program.isBlank() && syllabus.schedule.isEmpty())) {
        ExpressiveEmptyState(
            icon = Icons.Rounded.Description,
            title = "Plano de Curso não cadastrado",
            subtitle = "O docente ainda não publicou o plano de curso desta turma no SIGAA.",
        )
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (syllabus.methodology.isNotBlank()) {
            item { ExpressiveSectionTitle("Metodologia de Ensino e Avaliação") }
            item {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    LinkifiedText(syllabus.methodology, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(18.dp))
                }
            }
        }
        if (syllabus.program.isNotBlank()) {
            item { ExpressiveSectionTitle("Programa") }
            item {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    LinkifiedText(syllabus.program, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(18.dp))
                }
            }
        }
        if (syllabus.exams.isNotEmpty()) {
            item { ExpressiveSectionTitle("Avaliações Previstas", "${syllabus.exams.size}") }
            itemsIndexed(syllabus.exams) { idx, exam ->
                SegmentedSurfaceCard(idx, syllabus.exams.size) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LinkifiedText(exam.description, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        StatusPill(exam.date, MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
                    }
                }
            }
        }
        if (syllabus.schedule.isNotEmpty()) {
            item { ExpressiveSectionTitle("Cronograma de Aulas", "${syllabus.schedule.size} encontros") }
            itemsIndexed(syllabus.schedule) { idx, row ->
                SegmentedSurfaceCard(idx, syllabus.schedule.size) {
                    val dateLabel = if (row.startDate == row.endDate || row.endDate.isBlank()) row.startDate else "${row.startDate} – ${row.endDate}"
                    Text(dateLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    LinkifiedText(row.description, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

// ============================================================================
// PRINCIPAL, NOTÍCIAS, NOTAS, FREQUÊNCIA, MATERIAIS, ATIVIDADES, PARTICIPANTES, ESTATÍSTICAS
// ============================================================================
private fun isLikelyPreviewable(title: String): Boolean {
    val lower = title.lowercase()
    return lower.endsWith(".pdf") ||
        lower.contains("pdf") ||
        lower.endsWith(".png") ||
        lower.endsWith(".jpg") ||
        lower.endsWith(".jpeg") ||
        lower.endsWith(".webp")
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PrincipalSectionView(
    home: CourseHome?,
    busyFileKeys: Set<String> = emptySet(),
    onDownloadItem: (fileId: String, previewOnly: Boolean) -> Unit,
) {
    val context = LocalContext.current
    if (home == null || home.topics.isEmpty()) {
        ExpressiveEmptyState(
            icon = Icons.AutoMirrored.Rounded.MenuBook,
            title = "Nenhum tópico de aula",
            subtitle = "O docente ainda não publicou tópicos na tela Principal desta disciplina.",
        )
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!home.latestNewsTitle.isNullOrBlank()) {
            item {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Campaign, contentDescription = null)
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Última notícia ${home.latestNewsDate?.let { "• $it" }.orEmpty()}", style = MaterialTheme.typography.labelMedium)
                            Text(home.latestNewsTitle!!, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
        item { ExpressiveSectionTitle("Tópicos de Aula", "${home.topics.size} aulas") }
        itemsIndexed(home.topics) { index, topic ->
            var expanded by remember { mutableStateOf(topic.items.isNotEmpty() || index < 3) }
            SegmentedSurfaceCard(
                index = index,
                totalCount = home.topics.size,
                onClick = { expanded = !expanded },
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        if (topic.periodLabel.isNotBlank()) {
                            Text(topic.periodLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                        }
                        Text(topic.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    }
                    Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
                }
                AnimatedVisibility(visible = expanded) {
                    Column(modifier = Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (topic.description.isNotBlank()) {
                            LinkifiedText(topic.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        topic.items.forEach { item ->
                            val hasFile = !item.fileId.isNullOrBlank()
                            val isPreviewBusy = hasFile && "preview:${item.fileId}" in busyFileKeys
                            val isDownloadBusy = hasFile && "download:${item.fileId}" in busyFileKeys
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                onClick = {
                                    if (isPreviewBusy || isDownloadBusy) return@Surface
                                    when {
                                        hasFile -> onDownloadItem(item.fileId!!, isLikelyPreviewable(item.title))
                                        !item.externalUrl.isNullOrBlank() -> runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(item.externalUrl)))
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = when (item.type) {
                                            LessonItemType.FILE -> Icons.Rounded.Description
                                            LessonItemType.TASK -> Icons.AutoMirrored.Rounded.Assignment
                                            LessonItemType.VIDEO -> Icons.Rounded.PlayCircle
                                            LessonItemType.LINK -> Icons.Rounded.Link
                                            else -> Icons.Rounded.AttachFile
                                        },
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Text(item.title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                                    if (hasFile) {
                                        IconButton(
                                            onClick = { onDownloadItem(item.fileId!!, true) },
                                            enabled = !isPreviewBusy,
                                            modifier = Modifier.size(34.dp),
                                        ) {
                                            if (isPreviewBusy) {
                                                LoadingIndicator(modifier = Modifier.size(18.dp))
                                            } else {
                                                Icon(Icons.Rounded.Visibility, contentDescription = "Visualizar", modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                        IconButton(
                                            onClick = { onDownloadItem(item.fileId!!, false) },
                                            enabled = !isDownloadBusy,
                                            modifier = Modifier.size(34.dp),
                                        ) {
                                            if (isDownloadBusy) {
                                                LoadingIndicator(modifier = Modifier.size(18.dp))
                                            } else {
                                                Icon(Icons.Rounded.Download, contentDescription = "Baixar para Downloads", modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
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
private fun NewsSectionView(
    news: List<CourseNewsItem>,
    onOpenNews: (String) -> Unit,
) {
    if (news.isEmpty()) {
        ExpressiveEmptyState(Icons.Rounded.Newspaper, "Sem notícias", "Nenhuma notícia foi publicada nesta turma.")
        return
    }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item { ExpressiveSectionTitle("Notícias da Turma", "${news.size}") }
        itemsIndexed(news, key = { _, n -> n.id }) { idx, item ->
            SegmentedSurfaceCard(idx, news.size, onClick = { onOpenNews(item.id) }) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Rounded.Campaign, null, tint = MaterialTheme.colorScheme.primary)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(item.date, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(Icons.Rounded.ChevronRight, "Ler notícia")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CourseGradesSectionView(
    grades: CourseGrades?,
) {
    if (grades == null) {
        ExpressiveEmptyState(Icons.Rounded.Grade, "Notas indisponíveis", "O professor ainda não disponibilizou o quadro de notas desta turma.")
        return
    }
    val (statusBg, statusFg) = gradeStatusColors(grades.status)

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Surface(shape = RoundedCornerShape(28.dp), color = statusBg, contentColor = statusFg, modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.padding(22.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    ExpressiveShapeBadge(
                        text = grades.result.ifBlank { "--" },
                        shape = MaterialShapes.Cookie9Sided.toShape(),
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        size = 76.dp,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Resultado Final", style = MaterialTheme.typography.labelMedium)
                        Text(grades.status.ifBlank { "EM ANDAMENTO" }, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Text("Faltas registradas: ${grades.absences}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        item { ExpressiveSectionTitle("Unidades & Avaliações") }
        item {
            Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    grades.unitLabels.zip(grades.unitGrades).forEachIndexed { idx, (label, value) ->
                        val calcType = when (grades.unitCalculationTypes[idx + 1]) {
                            "P" -> "Média Ponderada"
                            "A" -> "Média Aritmética"
                            "S" -> "Soma"
                            else -> null
                        }
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Column {
                                Text(label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                if (calcType != null) Text(calcType, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(value.ifBlank { "—" }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        }
                        if (idx < grades.unitLabels.lastIndex) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    }
                    if (grades.recovery.isNotBlank()) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Reposição / Recuperação", style = MaterialTheme.typography.titleSmall)
                            Text(grades.recovery, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.tertiary)
                        }
                    }
                }
            }
        }
        if (grades.subEvaluations.isNotEmpty()) {
            item { ExpressiveSectionTitle("Desdobramento de Avaliações") }
            itemsIndexed(grades.subEvaluations) { idx, sub ->
                SegmentedSurfaceCard(idx, grades.subEvaluations.size) {
                    Text("${sub.abbreviation} — ${sub.denomination}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text("Peso: ${sub.weight.ifBlank { "-" }} • Nota Máx: ${sub.maxGrade.ifBlank { "-" }}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AttendanceSectionView(
    attendance: CourseAttendance?,
    courseSchedule: String = "",
) {
    if (attendance == null) {
        ExpressiveEmptyState(Icons.Rounded.EventAvailable, "Frequência não lançada", "Ainda não há registros de frequência para esta turma.")
        return
    }
    val isSafe = attendance.percentByWorkload >= 75 || attendance.percentByRegisteredClasses >= 75
    val recordedAbsences = remember(attendance) {
        val fromRecords = attendance.records.sumOf { it.absences }
        if (fromRecords > 0) fromRecords else (attendance.classesWithAttendance - attendance.registeredPresences).coerceAtLeast(0)
    }
    val classesPerMeeting = remember(courseSchedule) {
        val match = Regex("""[2-7]+[MTN]([1-6]+)""", RegexOption.IGNORE_CASE).find(courseSchedule)
        match?.groupValues?.getOrNull(1)?.length?.coerceIn(1, 6) ?: 2
    }
    val budget = remember(attendance, recordedAbsences, classesPerMeeting) {
        AcademicCalculators.calculateAbsenceBudget(
            recordedAbsences = recordedAbsences,
            maxAllowedAbsences = 0,
            workloadHours = attendance.classesDefinedByWorkload,
            classesPerMeeting = classesPerMeeting,
        )
    }
    val animatedWorkloadFrac by androidx.compose.animation.core.animateFloatAsState(
        targetValue = (attendance.percentByWorkload / 100f).coerceIn(0f, 1f),
        animationSpec = MaterialTheme.motionScheme.slowSpatialSpec(),
        label = "AttendanceWorkloadProgress",
    )
    val animatedLimitFrac by androidx.compose.animation.core.animateFloatAsState(
        targetValue = budget.usedPercentOfLimit,
        animationSpec = MaterialTheme.motionScheme.slowSpatialSpec(),
        label = "AbsenceLimitProgress",
    )
    val (riskBg, riskFg) = when (budget.riskLevel) {
        AbsenceRiskLevel.SEGURO -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        AbsenceRiskLevel.ATENCAO -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        AbsenceRiskLevel.CRITICO, AbsenceRiskLevel.REPROVADO -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
    }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            ExpressiveEntrance(index = 0) {
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = if (isSafe) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer,
                    contentColor = if (isSafe) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(modifier = Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(86.dp)) {
                            CircularWavyProgressIndicator(progress = { animatedWorkloadFrac }, modifier = Modifier.fillMaxSize())
                            Text("${attendance.percentByWorkload}%", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(if (isSafe) "Assiduidade Regular (≥ 75%)" else "Atenção à Frequência (< 75%)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text("Presenças: ${attendance.registeredPresences} de ${attendance.classesWithAttendance} aulas lançadas (${attendance.percentByRegisteredClasses}%)", style = MaterialTheme.typography.bodySmall)
                            Text("CH do componente: ${attendance.classesDefinedByWorkload} aulas", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
        item {
            ExpressiveEntrance(index = 1) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Rounded.EventAvailable, null, tint = MaterialTheme.colorScheme.primary)
                                Text("Saldo de Faltas (25%)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            }
                            StatusPill(budget.riskLevel.label, riskBg, riskFg)
                        }
                        // Destaque em linguagem direta (item 2.1): "Você ainda pode faltar X aulas (≈ Y dias)"
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = riskBg,
                            contentColor = riskFg,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = when (budget.riskLevel) {
                                        AbsenceRiskLevel.SEGURO -> Icons.Rounded.Verified
                                        AbsenceRiskLevel.ATENCAO -> Icons.Rounded.Info
                                        AbsenceRiskLevel.CRITICO, AbsenceRiskLevel.REPROVADO -> Icons.Rounded.WarningAmber
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(22.dp),
                                )
                                Text(
                                    text = budget.plainBalanceHeadline,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.ExtraBold,
                                )
                            }
                        }
                        Text(budget.summaryMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        LinearProgressIndicator(
                            progress = { animatedLimitFrac },
                            color = if (budget.riskLevel == AbsenceRiskLevel.SEGURO) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(CircleShape),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("Faltas: ${budget.recordedAbsences}/${budget.maxAllowedAbsences}", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = "Restam: ${budget.remainingAbsences} aula(s) • ~${budget.remainingDays} dia(s)",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        }
        item { ExpressiveSectionTitle("Mapa Diário de Frequência", "${attendance.records.size} datas") }
        itemsIndexed(attendance.records) { idx, rec ->
            val hasAbsence = rec.absences > 0
            ExpressiveEntrance(index = idx.coerceAtMost(8)) {
                SegmentedSurfaceCard(
                    index = idx,
                    totalCount = attendance.records.size,
                    containerColor = if (hasAbsence) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f) else MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(if (hasAbsence) Icons.Rounded.EventBusy else Icons.Rounded.CheckCircle, null, tint = if (hasAbsence) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                            Column {
                                Text(rec.date, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                if (rec.isExtraClass) Text("Aula extra adicional", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                            }
                        }
                        StatusPill(
                            text = rec.status,
                            containerColor = if (hasAbsence) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer,
                            contentColor = if (hasAbsence) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MaterialsSectionView(
    filesResult: CourseFilesResult?,
    references: List<CourseReference>,
    contents: List<CourseContentItem>,
    videos: List<CourseVideo>,
    busyFileKeys: Set<String> = emptySet(),
    isDownloadingAllOffline: Boolean = false,
    isLoadingReferenceDetail: Boolean = false,
    onDownloadFile: (fileId: String, previewOnly: Boolean) -> Unit,
    onDownloadAllZip: () -> Unit,
    onDownloadAllOffline: () -> Unit = {},
    onOpenContent: (String) -> Unit,
    onOpenReferenceDetail: (CourseReference) -> Unit = {},
) {
    val context = LocalContext.current
    val haptics = rememberSigaaHaptics()
    var subTab by remember { mutableIntStateOf(0) }
    val subTabs = listOf(
        "Arquivos (${filesResult?.files?.size ?: 0})",
        "Referências (${references.size})",
        "Conteúdo (${contents.size})",
        "Vídeos (${videos.size})",
    )
    val spatialSpec = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
    val effectsSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()

    Column(modifier = Modifier.fillMaxSize()) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(subTabs) { idx, label ->
                FilterChip(
                    selected = subTab == idx,
                    onClick = { haptics.select(); subTab = idx },
                    label = { Text(label, fontWeight = if (subTab == idx) FontWeight.Bold else FontWeight.Medium) },
                    shape = CircleShape,
                )
            }
        }
        AnimatedContent(
            targetState = subTab,
            transitionSpec = {
                val dir = if (targetState >= initialState) 1 else -1
                (fadeIn(effectsSpec) + slideInHorizontally(spatialSpec) { it / 5 * dir }) togetherWith
                    (fadeOut(effectsSpec) + slideOutHorizontally(spatialSpec) { -it / 6 * dir })
            },
            label = "MaterialsSubTabTransition",
            modifier = Modifier.weight(1f),
        ) { activeSubTab ->
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (activeSubTab) {
                    0 -> {
                        val files = filesResult?.files.orEmpty()
                        if (files.isEmpty()) {
                            item { ExpressiveEmptyState(Icons.Rounded.FolderOff, "Nenhum arquivo publicado", "Esta disciplina não possui arquivos anexados no momento.") }
                        } else {
                            item {
                                ExpressiveEntrance(index = 0) {
                                    FilledTonalButton(
                                        onClick = { haptics.confirm(); onDownloadAllOffline() },
                                        enabled = !isDownloadingAllOffline,
                                        shape = CircleShape,
                                        modifier = Modifier.fillMaxWidth().height(50.dp),
                                    ) {
                                        if (isDownloadingAllOffline) {
                                            LoadingIndicator(modifier = Modifier.size(20.dp))
                                        } else {
                                            Icon(Icons.Rounded.OfflinePin, null)
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            if (isDownloadingAllOffline) {
                                                "Salvando materiais para estudo offline..."
                                            } else {
                                                "Baixar todos p/ Estudo Offline (${files.size})"
                                            }
                                        )
                                    }
                                }
                            }
                            if (filesResult?.downloadAllActionKey != null) {
                                val isZipBusy = "zip_all" in busyFileKeys
                                item {
                                    OutlinedButton(
                                        onClick = { haptics.tap(); onDownloadAllZip() },
                                        enabled = !isZipBusy,
                                        shape = CircleShape,
                                        modifier = Modifier.fillMaxWidth().height(48.dp),
                                    ) {
                                        if (isZipBusy) {
                                            LoadingIndicator(modifier = Modifier.size(20.dp))
                                        } else {
                                            Icon(Icons.Rounded.FolderZip, null)
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        Text(if (isZipBusy) "Gerando ZIP..." else "Exportar pacote (.ZIP)")
                                    }
                                }
                            }
                            itemsIndexed(files, key = { _, f -> f.id }) { idx, file ->
                                val isPreviewBusy = "preview:${file.id}" in busyFileKeys
                                val isDownloadBusy = "download:${file.id}" in busyFileKeys
                                ExpressiveEntrance(index = idx.coerceAtMost(8)) {
                                    SegmentedSurfaceCard(
                                        index = idx,
                                        totalCount = files.size,
                                        onClick = {
                                            if (!isPreviewBusy && !isDownloadBusy) {
                                                onDownloadFile(file.id, isLikelyPreviewable(file.title))
                                            }
                                        },
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            Icon(Icons.Rounded.Description, null, tint = MaterialTheme.colorScheme.primary)
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(file.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                                if (file.topic.isNotBlank()) Text("Tópico: ${file.topic}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                if (file.description.isNotBlank()) Text(file.description, style = MaterialTheme.typography.bodySmall)
                                            }
                                            IconButton(
                                                onClick = { haptics.tap(); onDownloadFile(file.id, true) },
                                                enabled = !isPreviewBusy,
                                            ) {
                                                if (isPreviewBusy) {
                                                    LoadingIndicator(modifier = Modifier.size(20.dp))
                                                } else {
                                                    Icon(Icons.Rounded.Visibility, "Visualizar", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                                }
                                            }
                                            FilledTonalIconButton(
                                                onClick = { haptics.confirm(); onDownloadFile(file.id, false) },
                                                enabled = !isDownloadBusy,
                                            ) {
                                                if (isDownloadBusy) {
                                                    LoadingIndicator(modifier = Modifier.size(20.dp))
                                                } else {
                                                    Icon(Icons.Rounded.Download, "Baixar para Downloads")
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    1 -> {
                        if (isLoadingReferenceDetail) {
                            item {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        LoadingIndicator(modifier = Modifier.size(20.dp))
                                        Text("Consultando disponibilidade e exemplares na biblioteca UNIR...", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                        if (references.isEmpty()) {
                            item { ExpressiveEmptyState(Icons.AutoMirrored.Rounded.MenuBook, "Sem referências", "Nenhuma referência bibliográfica cadastrada.") }
                        } else {
                            itemsIndexed(references) { idx, ref ->
                                val isBook = "livro" in ref.type.lowercase() || "obra" in ref.type.lowercase()
                                val canOpenDetail = ref.id.isNotBlank() || isBook
                                ExpressiveEntrance(index = idx.coerceAtMost(8)) {
                                    SegmentedSurfaceCard(
                                        index = idx,
                                        totalCount = references.size,
                                        onClick = if (canOpenDetail) ({ haptics.tap(); onOpenReferenceDetail(ref) }) else null,
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                StatusPill(
                                                    ref.type.ifBlank { "Referência" },
                                                    if (isBook) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer,
                                                    if (isBook) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                                                )
                                                if (ref.topic.isNotBlank()) Text(ref.topic, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                            if (canOpenDetail) {
                                                Icon(Icons.Rounded.ChevronRight, contentDescription = "Ver exemplares", tint = MaterialTheme.colorScheme.primary)
                                            }
                                        }
                                        Spacer(Modifier.height(8.dp))
                                        LinkifiedText(ref.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                        if (canOpenDetail) {
                                            Spacer(Modifier.height(6.dp))
                                            Text(
                                                text = if (isBook) "Toque para ver exemplares e disponibilidade no campus" else "Toque para ver detalhes da referência",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                        }
                                        if (!ref.url.isNullOrBlank()) {
                                            Spacer(Modifier.height(6.dp))
                                            TextButton(onClick = { haptics.tap(); runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(ref.url))) } }) {
                                                Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(16.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text("Abrir link")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    2 -> {
                        if (contents.isEmpty()) {
                            item { ExpressiveEmptyState(Icons.Rounded.Web, "Sem páginas de conteúdo", "Nenhum conteúdo web cadastrado pelo docente.") }
                        } else {
                            itemsIndexed(contents) { idx, c ->
                                ExpressiveEntrance(index = idx.coerceAtMost(8)) {
                                    SegmentedSurfaceCard(idx, contents.size, onClick = if (c.id.isNotBlank()) ({ onOpenContent(c.id) }) else null) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(c.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                                if (c.topic.isNotBlank()) Text(c.topic, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                            Icon(Icons.Rounded.ChevronRight, "Ler página")
                                        }
                                    }
                                }
                            }
                        }
                    }
                    3 -> {
                        if (videos.isEmpty()) {
                            item { ExpressiveEmptyState(Icons.Rounded.VideoLibrary, "Sem vídeos", "Nenhum vídeo publicado nesta turma.") }
                        } else {
                            itemsIndexed(videos) { idx, v ->
                                ExpressiveEntrance(index = idx.coerceAtMost(8)) {
                                    SegmentedSurfaceCard(idx, videos.size, onClick = v.url?.let { url -> { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } } }) {
                                        Text(v.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                        if (v.description.isNotBlank()) LinkifiedText(v.description, style = MaterialTheme.typography.bodySmall)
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
private fun ActivitiesSectionView(
    tasks: List<CourseTask>,
    exams: List<CourseExam>,
    quizzes: List<CourseQuiz>,
    polls: List<CoursePoll>,
    busyFileKeys: Set<String> = emptySet(),
    isLoadingQuiz: Boolean = false,
    onViewSubmission: (String) -> Unit,
    onOpenSubmitTask: (CourseTask) -> Unit,
    onImportExam: (CourseExam) -> Unit,
    onOpenQuiz: (CourseQuiz) -> Unit = {},
    onOpenPoll: (String) -> Unit,
    onRequestReminder: (id: String, title: String, deadlineHint: String) -> Unit = { _, _, _ -> },
) {
    val haptics = rememberSigaaHaptics()
    var subTab by remember { mutableIntStateOf(0) }
    val subTabs = listOf(
        "Tarefas (${tasks.size})",
        "Avaliações (${exams.size})",
        "Questionários (${quizzes.size})",
        "Enquetes (${polls.size})",
    )
    val spatialSpec = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
    val effectsSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()

    Column(modifier = Modifier.fillMaxSize()) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(subTabs) { idx, label ->
                FilterChip(
                    selected = subTab == idx,
                    onClick = { haptics.select(); subTab = idx },
                    label = { Text(label, fontWeight = if (subTab == idx) FontWeight.Bold else FontWeight.Medium) },
                    shape = CircleShape,
                )
            }
        }
        AnimatedContent(
            targetState = subTab,
            transitionSpec = {
                val dir = if (targetState >= initialState) 1 else -1
                (fadeIn(effectsSpec) + slideInHorizontally(spatialSpec) { it / 5 * dir }) togetherWith
                    (fadeOut(effectsSpec) + slideOutHorizontally(spatialSpec) { -it / 6 * dir })
            },
            label = "ActivitiesSubTabTransition",
            modifier = Modifier.weight(1f),
        ) { activeSubTab ->
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (activeSubTab) {
                    0 -> {
                        if (tasks.isEmpty()) {
                            item { ExpressiveEmptyState(Icons.AutoMirrored.Rounded.Assignment, "Sem tarefas cadastradas", "O docente não cadastrou tarefas nesta turma.") }
                        } else {
                            itemsIndexed(tasks, key = { idx, t -> "${t.id}_$idx" }) { idx, task ->
                                val isExpired = remember(task.deliveryPeriod) {
                                    SigaaClient.isTaskDeadlineExpired(task.deliveryPeriod)
                                }
                                val canSubmitNow = task.canSubmit && !isExpired
                                val isOpeningSubmission = "submission:${task.id}" in busyFileKeys
                                ExpressiveEntrance(index = idx.coerceAtMost(8)) {
                                    SegmentedSurfaceCard(idx, tasks.size) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            StatusPill(
                                                text = when {
                                                    canSubmitNow -> "Aberta para envio"
                                                    task.isGraded -> "Corrigida"
                                                    isExpired -> "Prazo encerrado"
                                                    else -> "Encerrada"
                                                },
                                                containerColor = when {
                                                    canSubmitNow -> MaterialTheme.colorScheme.primaryContainer
                                                    task.isGraded -> MaterialTheme.colorScheme.secondaryContainer
                                                    else -> MaterialTheme.colorScheme.surfaceContainerHighest
                                                },
                                                contentColor = when {
                                                    canSubmitNow -> MaterialTheme.colorScheme.onPrimaryContainer
                                                    task.isGraded -> MaterialTheme.colorScheme.onSecondaryContainer
                                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                            )
                                            if (task.hasGrade) StatusPill("Vale Nota", MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
                                        }
                                        Spacer(Modifier.height(8.dp))
                                        Text(task.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                        if (task.description.isNotBlank()) {
                                            Spacer(Modifier.height(4.dp))
                                            LinkifiedText(task.description, style = MaterialTheme.typography.bodySmall)
                                        }
                                        Spacer(Modifier.height(6.dp))
                                        Text("Entrega: ${task.deliveryPeriod} • ${task.submissionsCount} envio(s)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Spacer(Modifier.height(10.dp))
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            if (canSubmitNow) {
                                                Button(onClick = { haptics.confirm(); onOpenSubmitTask(task) }, shape = CircleShape) {
                                                    Icon(Icons.Rounded.UploadFile, null, Modifier.size(18.dp))
                                                    Spacer(Modifier.width(6.dp))
                                                    Text("Enviar Trabalho")
                                                }
                                            }
                                            if (task.canViewSubmission) {
                                                FilledTonalButton(
                                                    onClick = { haptics.tap(); onViewSubmission(task.id) },
                                                    enabled = !isOpeningSubmission,
                                                    shape = CircleShape,
                                                ) {
                                                    if (isOpeningSubmission) {
                                                        LoadingIndicator(modifier = Modifier.size(18.dp))
                                                    } else {
                                                        Icon(Icons.Rounded.Visibility, null, Modifier.size(18.dp))
                                                    }
                                                    Spacer(Modifier.width(6.dp))
                                                    Text(if (isOpeningSubmission) "Carregando..." else "Ver Envio / Correção")
                                                }
                                            }
                                            OutlinedButton(
                                                onClick = {
                                                    haptics.tap()
                                                    onRequestReminder("task_${task.id}", task.title, task.deliveryPeriod)
                                                },
                                                shape = CircleShape,
                                            ) {
                                                Icon(Icons.Rounded.AlarmAdd, null, Modifier.size(17.dp))
                                                Spacer(Modifier.width(5.dp))
                                                Text("Me lembrar")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    1 -> {
                        if (exams.isEmpty()) {
                            item { ExpressiveEmptyState(Icons.AutoMirrored.Rounded.EventNote, "Sem avaliações agendadas", "Nenhuma data de prova foi cadastrada pelo docente.") }
                        } else {
                            itemsIndexed(exams) { idx, exam ->
                                ExpressiveEntrance(index = idx.coerceAtMost(8)) {
                                    SegmentedSurfaceCard(idx, exams.size) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                StatusPill("${exam.date} • ${exam.time}", MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
                                                Spacer(Modifier.height(8.dp))
                                                LinkifiedText(exam.description, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                            }
                                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                IconButton(
                                                    onClick = {
                                                        haptics.tap()
                                                        onRequestReminder("exam_${idx}_${exam.date}", exam.description, "${exam.date} ${exam.time}")
                                                    },
                                                ) {
                                                    Icon(Icons.Rounded.AlarmAdd, "Agendar lembrete")
                                                }
                                                FilledTonalIconButton(onClick = { haptics.confirm(); onImportExam(exam) }) {
                                                    Icon(Icons.Rounded.BookmarkAdd, "Salvar na agenda")
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    2 -> {
                        if (quizzes.isEmpty()) {
                            item { ExpressiveEmptyState(Icons.Rounded.Quiz, "Sem questionários", "Nenhum questionário online disponível nesta turma.") }
                        } else {
                            itemsIndexed(quizzes) { idx, q ->
                                ExpressiveEntrance(index = idx.coerceAtMost(8)) {
                                    SegmentedSurfaceCard(
                                        index = idx,
                                        totalCount = quizzes.size,
                                        onClick = { if (!isLoadingQuiz) onOpenQuiz(q) },
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                Text(q.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                                Text(
                                                    listOf(q.period, q.status).filter { it.isNotBlank() }.joinToString(" • "),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            Spacer(Modifier.width(8.dp))
                                            if (isLoadingQuiz) {
                                                LoadingIndicator(modifier = Modifier.size(22.dp))
                                            } else {
                                                StatusPill(
                                                    if ("respond" in q.status.lowercase() || "finaliz" in q.status.lowercase()) "Ver" else "Responder",
                                                    MaterialTheme.colorScheme.primaryContainer,
                                                    MaterialTheme.colorScheme.onPrimaryContainer,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    3 -> {
                        if (polls.isEmpty()) {
                            item { ExpressiveEmptyState(Icons.Rounded.Poll, "Sem enquetes", "Nenhuma enquete publicada nesta disciplina.") }
                        } else {
                            itemsIndexed(polls) { idx, p ->
                                ExpressiveEntrance(index = idx.coerceAtMost(8)) {
                                    SegmentedSurfaceCard(idx, polls.size, onClick = if (p.id.isNotBlank()) ({ onOpenPoll(p.id) }) else null) {
                                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(p.question, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                                if (p.deadline.isNotBlank()) Text("Prazo: ${p.deadline}", style = MaterialTheme.typography.bodySmall)
                                            }
                                            StatusPill(
                                                if (p.isOpen) "Votar" else "Resultados",
                                                MaterialTheme.colorScheme.primaryContainer,
                                                MaterialTheme.colorScheme.onPrimaryContainer,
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
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SubmitSigaaTaskSheet(
    task: CourseTask,
    isSubmitting: Boolean,
    onPreviewLocalFile: (Uri, String) -> Unit = { _, _ -> },
    onDismiss: () -> Unit,
    onSubmit: (comment: String, fileUri: Uri?) -> Unit,
    onSubmitImagesPdf: (comment: String, imageUris: List<Uri>) -> Unit = { _, _ -> },
) {
    val context = LocalContext.current
    var comment by remember { mutableStateOf("") }
    var fileUri by remember { mutableStateOf<Uri?>(null) }
    var fileDisplayName by remember { mutableStateOf("") }
    var capturedImages by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            fileUri = uri
            fileDisplayName = runCatching {
                context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/').orEmpty()
            capturedImages = emptyList()
        }
    }
    val multiPhotoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            capturedImages = capturedImages + uris
            fileUri = null
        }
    }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val uri = pendingCameraUri
        if (success && uri != null) {
            capturedImages = capturedImages + uri
            fileUri = null
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Enviar para o SIGAA", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(task.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            OutlinedTextField(value = comment, onValueChange = { comment = it }, label = { Text("Texto da resposta / Comentários") }, minLines = 4, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())

            if (fileUri == null) {
                OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }, shape = CircleShape, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.AttachFile, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Selecionar arquivo (PDF, imagem, DOCX...)")
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Rounded.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
                            Text(
                                text = fileDisplayName.ifBlank { "Arquivo pronto" },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(
                                onClick = { fileUri?.let { onPreviewLocalFile(it, fileDisplayName.ifBlank { "Arquivo selecionado" }) } },
                                shape = CircleShape,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Rounded.Visibility, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Visualizar")
                            }
                            OutlinedButton(
                                onClick = { picker.launch(arrayOf("*/*")) },
                                shape = CircleShape,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Rounded.SwapHoriz, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Trocar")
                            }
                        }
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    onClick = {
                        runCatching {
                            val dir = java.io.File(context.cacheDir, "camera_captures").apply { mkdirs() }
                            val photoFile = java.io.File(dir, "foto_${System.currentTimeMillis()}.jpg")
                            val uri = androidx.core.content.FileProvider.getUriForFile(
                                context,
                                "${context.packageName}.fileprovider",
                                photoFile,
                            )
                            pendingCameraUri = uri
                            cameraLauncher.launch(uri)
                        }
                    },
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.CameraAlt, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Tirar Foto", maxLines = 1)
                }
                FilledTonalButton(
                    onClick = { multiPhotoPicker.launch(arrayOf("image/*")) },
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.PhotoLibrary, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Fotos → PDF", maxLines = 1)
                }
            }

            if (capturedImages.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.PictureAsPdf, null, tint = MaterialTheme.colorScheme.primary)
                            Text(
                                text = "${capturedImages.size} foto(s) serão juntadas em 1 PDF",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        TextButton(onClick = { capturedImages = emptyList() }) {
                            Text("Limpar")
                        }
                    }
                }
            }

            Button(
                onClick = {
                    if (capturedImages.isNotEmpty()) {
                        onSubmitImagesPdf(comment, capturedImages)
                    } else {
                        onSubmit(comment, fileUri)
                    }
                },
                enabled = !isSubmitting && (comment.isNotBlank() || fileUri != null || capturedImages.isNotEmpty()),
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth().height(54.dp),
            ) {
                if (isSubmitting) {
                    LoadingIndicator(modifier = Modifier.size(22.dp), color = MaterialTheme.colorScheme.onPrimary)
                    Spacer(Modifier.width(8.dp))
                    Text(if (capturedImages.isNotEmpty()) "Gerando PDF e enviando..." else "Enviando ao SIGAA...")
                } else {
                    Icon(Icons.AutoMirrored.Rounded.Send, null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (capturedImages.isNotEmpty()) "Juntar em PDF e Enviar" else "Enviar Atividade")
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ParticipantsSectionView(
    participants: CourseParticipants?,
    onMessageLogin: (String) -> Unit,
    loadImageBytes: suspend (String) -> ByteArray?,
) {
    val context = LocalContext.current
    if (participants == null) {
        ExpressiveEmptyState(Icons.Rounded.Groups, "Lista indisponível", "Não foi possível carregar os participantes desta turma.")
        return
    }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item { ExpressiveSectionTitle("Docentes", "${participants.teachers.size}") }
        itemsIndexed(participants.teachers) { idx, teacher ->
            SegmentedSurfaceCard(
                index = idx,
                totalCount = participants.teachers.size,
                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                onClick = teacher.publicProfileUrl?.let { url -> { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } } },
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AuthenticatedAvatar(
                        photoUrl = teacher.photoUrl,
                        fallbackInitials = teacher.name,
                        loadBytes = loadImageBytes,
                        size = 54.dp,
                        shape = MaterialShapes.Cookie9Sided.toShape(),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(teacher.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        if (teacher.department.isNotBlank()) Text(teacher.department, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (teacher.educationLevel.isNotBlank()) Text(teacher.educationLevel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    if (!teacher.login.isNullOrBlank()) {
                        FilledTonalIconButton(onClick = { onMessageLogin(teacher.login!!) }) {
                            Icon(Icons.Rounded.Mail, contentDescription = "Enviar mensagem", modifier = Modifier.size(18.dp))
                        }
                    }
                    if (!teacher.publicProfileUrl.isNullOrBlank()) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "Perfil público", modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
        item {
            Spacer(Modifier.height(6.dp))
            ExpressiveSectionTitle("Discentes", "${participants.students.size}")
        }
        itemsIndexed(participants.students) { idx, student ->
            SegmentedSurfaceCard(idx, participants.students.size) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AuthenticatedAvatar(photoUrl = student.photoUrl, fallbackInitials = student.name, loadBytes = loadImageBytes, size = 46.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(student.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            listOf(student.course, student.registration.takeIf { it.isNotBlank() }?.let { "Mat. $it" })
                                .filterNotNull().filter { it.isNotBlank() }.joinToString(" • "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (!student.email.isNullOrBlank()) Text(student.email!!, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    if (!student.username.isNullOrBlank()) {
                        FilledTonalIconButton(onClick = { onMessageLogin(student.username!!) }) {
                            Icon(Icons.Rounded.Mail, contentDescription = "Enviar mensagem", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatisticsSectionView(
    courseCode: String,
    statistics: CourseStatistics?,
    timeline: List<TimelineEvent>,
    initialStartDate: String,
    initialEndDate: String,
    onFilterTimeline: (String, String) -> Unit,
    onOpenImage: (title: String, bytes: ByteArray, fileName: String) -> Unit,
    loadImageBytes: suspend (String) -> ByteArray?,
) {
    var startDate by remember(initialStartDate) { mutableStateOf(initialStartDate) }
    var endDate by remember(initialEndDate) { mutableStateOf(initialEndDate) }
    val chartBytes = statistics?.chartPngBytes
    val chartBitmap = remember(chartBytes) {
        chartBytes?.let { bytes -> if (bytes.isNotEmpty()) BitmapFactory.decodeByteArray(bytes, 0, bytes.size) else null }
    }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { ExpressiveSectionTitle("Situação dos Discentes (Gráfico SIGAA)") }
        item {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                onClick = {
                    if (chartBytes != null && chartBytes.isNotEmpty()) {
                        onOpenImage("Estatísticas • $courseCode", chartBytes, "estatisticas_${courseCode}.png")
                    }
                },
                enabled = chartBitmap != null,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (chartBitmap != null) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Image(bitmap = chartBitmap.asImageBitmap(), contentDescription = "Gráfico de estatísticas da turma", contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)))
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
                } else {
                    Text("Gráfico Cewolf indisponível para esta turma no momento.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(18.dp))
                }
            }
        }
        item { ExpressiveSectionTitle("Linha do Tempo", "${timeline.size} eventos") }
        item {
            Surface(shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = startDate, onValueChange = { startDate = it }, label = { Text("Início") }, singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f))
                        OutlinedTextField(value = endDate, onValueChange = { endDate = it }, label = { Text("Fim") }, singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f))
                    }
                    FilledTonalButton(onClick = { onFilterTimeline(startDate, endDate) }, shape = CircleShape, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.FilterList, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Filtrar Linha do Tempo")
                    }
                }
            }
        }
        if (timeline.isEmpty()) {
            item { ExpressiveEmptyState(Icons.Rounded.Timeline, "Sem eventos neste período", "Ajuste as datas de início e fim e toque em Filtrar.") }
        } else {
            itemsIndexed(timeline) { idx, ev ->
                SegmentedSurfaceCard(idx, timeline.size) {
                    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        AuthenticatedAvatar(photoUrl = ev.authorPhotoUrl, fallbackInitials = ev.author, loadBytes = loadImageBytes, size = 42.dp)
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(ev.author, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                Text(ev.dateTime, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (ev.actionLabel.isNotBlank()) Text(ev.actionLabel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            if (ev.title.isNotBlank()) Text(ev.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            if (ev.content.isNotBlank()) Text(ev.content, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

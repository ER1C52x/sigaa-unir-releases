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
import androidx.compose.runtime.saveable.rememberSaveable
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

enum class PortalHubModule(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
) {
    CAIXA_POSTAL("Caixa Postal", "Conversas em chat e anexos", Icons.AutoMirrored.Rounded.Chat),
    MATRICULA_MATRIZ("Matrícula & Matriz", "Rematrícula online e currículo", Icons.Rounded.HowToReg),
    AVALIACAO_INST("Avaliação Institucional", "Pesquisas obrigatórias p/ rematrícula", Icons.AutoMirrored.Rounded.FactCheck),
    BIBLIOTECA("Biblioteca", "Acervo, empréstimos e Bib. Digital", Icons.AutoMirrored.Rounded.MenuBook),
    RU_UNIR("Restaurante Universitário", "Carteirinha QR, cardápio e saldo", Icons.Rounded.Restaurant),
    ATIVIDADES_COMPLEMENTARES("Ativ. Complementares", "Registro de certificados e horas", Icons.Rounded.WorkspacePremium),
    BOLSAS_SAE("Bolsas & Auxílios", "SAE, Cadastro Único e editais", Icons.Rounded.VolunteerActivism),
    PESQUISA("Pesquisa", "Iniciação Científica e planos", Icons.Rounded.Science),
    EXTENSAO("Extensão", "Ações, cursos e certificados", Icons.Rounded.Public),
    MONITORIA("Monitoria", "Projetos, seleções e relatórios", Icons.Rounded.CoPresent),
    ACOES_ASSOCIADAS("Ações Associadas", "Ações integradas e planos", Icons.Rounded.Hub),
    ESTAGIOS("Estágios", "Mural de vagas e estágios ativos", Icons.Rounded.WorkOutline),
    CALENDARIO("Calendário", "Datas oficiais da UNIR", Icons.Rounded.CalendarMonth),
    BUSCA_COMPONENTES("Buscar Disciplinas", "Consultar componentes UNIR", Icons.Rounded.Search),
    VINCULOS("Vínculos", "Alternar curso ou matrícula", Icons.Rounded.SwitchAccount),
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PortalModulesScreen(
    state: MainUiState,
    sessionCookieHeader: String = "",
    onLoadMailboxPage: (MailboxFolder, Int) -> Unit,
    onOpenChatThread: (threadKey: String, peerLogin: String, peerDisplayName: String, messages: List<MailboxMessageSummary>) -> Unit,
    onDismissChatThread: () -> Unit,
    onSendChatMessage: (peerLogin: String, subject: String, body: String, attachmentUri: Uri?) -> Unit,
    onSendMail: (recipient: String, subject: String, body: String) -> Unit,
    onMarkAllMailRead: () -> Unit,
    onDeleteMail: (MailboxMessageSummary) -> Unit,
    onDeleteConversation: (MailboxChatThread) -> Unit,
    onEmptyTrash: () -> Unit,
    onDownloadMailAttachment: (MailboxMessageSummary) -> Unit,
    onLoadInstitutionalEvaluations: () -> Unit,
    onPreloadInstitutionalEvaluations: () -> Unit = {},
    onOpenInstitutionalEvaluation: (InstitutionalEvaluationItem) -> Unit,
    onDismissEvaluationForm: () -> Unit = {},
    onSubmitEvaluationForm: (
        item: InstitutionalEvaluationItem,
        selectAnswers: Map<String, String>,
        multiAnswers: Map<String, Set<String>>,
        commentAnswers: Map<String, String>,
        finalize: Boolean,
    ) -> Unit = { _, _, _, _, _ -> },
    onLoadRuSipacSummary: () -> Unit,
    onLoadCalendars: () -> Unit,
    onSelectCalendar: (CalendarSummary) -> Unit,
    onImportCalendarEvent: (AcademicCalendarEvent, String) -> Unit,
    onLoadLibraryLoans: () -> Unit,
    onRenewLibraryLoans: () -> Unit,
    onSearchLibrary: (String, String) -> Unit,
    onOpenLibraryBookCopies: (LibrarySearchResult) -> Unit = {},
    onDismissLibraryBookCopies: () -> Unit = {},
    onPreviewLocalFile: (Uri, String) -> Unit = { _, _ -> },
    onLoadEnrollmentAndMatrix: () -> Unit,
    onSubmitEnrollmentOnline: (Map<String, String>) -> Unit,
    onSearchComponents: (String) -> Unit,
    onLoadComplementaryActivities: () -> Unit,
    onChangeComplementaryGoalHours: (Int) -> Unit = {},
    onLoadComplementaryFormSpec: () -> Unit = {},
    onOpenComplementaryDetail: (ComplementaryActivityEntry) -> Unit = {},
    onDismissComplementaryDetail: () -> Unit = {},
    onPreviewComplementaryCert: (String) -> Unit = {},
    onDownloadComplementaryCert: (String) -> Unit = {},
    onRegisterComplementaryActivity: (typeId: String, description: String, certUri: Uri?) -> Unit,
    onLoadOpportunitiesAndExtras: () -> Unit,
    onLoadBonds: () -> Unit,
    onSwitchBond: (StudentBond) -> Unit,
    onOpenCourseByCode: (String) -> Unit = {},
    onOpenWebView: (title: String, url: String) -> Unit,
    onOpenDocuments: () -> Unit,
    onOpenIndices: () -> Unit,
    onCacheRuCard: (String, String) -> Unit = { _, _ -> },
    onCacheRuMenu: (String) -> Unit = {},
    onLoadSaeReport: () -> Unit = {},
    onLoadResearchReport: () -> Unit = {},
    onLoadExtensionReport: () -> Unit = {},
    onLoadMonitoringReport: () -> Unit = {},
    onLoadAssociatedActionsReport: () -> Unit = {},
    onLoadInternshipsReport: () -> Unit = {},
    onLoadLibraryExtraReport: () -> Unit = {},
    onDownloadLibraryClearancePdf: () -> Unit = {},
    onDownloadPriorityStudentCertificatePdf: () -> Unit = {},
    onConsumePendingPortalModule: () -> Unit = {},
) {
    var activeModule by rememberSaveable { mutableStateOf<PortalHubModule?>(null) }
    var composePreset by remember { mutableStateOf<ComposeMailPreset?>(null) }
    var showRegisterComplementarySheet by rememberSaveable { mutableStateOf(false) }

    val portal = state.portalServices
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    // Fecha o modal de registro de ACC automaticamente somente após conclusão bem-sucedida,
    // mantendo o M3E LoadingIndicator visível no botão durante todo o envio!
    LaunchedEffect(portal.complementarySubmitSuccessNonce) {
        if (portal.complementarySubmitSuccessNonce > 0 && showRegisterComplementarySheet) {
            showRegisterComplementarySheet = false
        }
    }

    LaunchedEffect(state.pendingPortalModule) {
        val target = state.pendingPortalModule ?: return@LaunchedEffect
        PortalHubModule.entries.firstOrNull { it.name == target }?.let { activeModule = it }
        onConsumePendingPortalModule()
    }

    // Pré-carrega silenciosamente o status das Pesquisas Institucionais ao entrar no Portal
    // (não altera portal.isLoading para nunca interromper o carregamento de Matrícula ou outros módulos)
    LaunchedEffect(Unit) {
        if (!state.isOfflineMode && portal.evaluationHub == null) {
            onPreloadInstitutionalEvaluations()
        }
    }

    LaunchedEffect(activeModule) {
        if (state.isOfflineMode) return@LaunchedEffect
        when (activeModule) {
            PortalHubModule.RU_UNIR -> if (portal.ruCardBalance == null) onLoadRuSipacSummary()
            PortalHubModule.CAIXA_POSTAL -> onLoadMailboxPage(portal.mailboxFolder, portal.mailboxPage)
            PortalHubModule.MATRICULA_MATRIZ -> onLoadEnrollmentAndMatrix()
            PortalHubModule.AVALIACAO_INST -> onLoadInstitutionalEvaluations()
            PortalHubModule.ATIVIDADES_COMPLEMENTARES -> onLoadComplementaryActivities()
            PortalHubModule.BOLSAS_SAE -> {
                onLoadSaeReport()
                onLoadOpportunitiesAndExtras()
            }
            PortalHubModule.PESQUISA -> onLoadResearchReport()
            PortalHubModule.EXTENSAO -> onLoadExtensionReport()
            PortalHubModule.MONITORIA -> onLoadMonitoringReport()
            PortalHubModule.ACOES_ASSOCIADAS -> onLoadAssociatedActionsReport()
            PortalHubModule.ESTAGIOS -> onLoadInternshipsReport()
            PortalHubModule.CALENDARIO -> if (portal.activeCalendar == null) onLoadCalendars()
            PortalHubModule.BIBLIOTECA -> {
                onLoadLibraryLoans()
                onLoadLibraryExtraReport()
            }
            PortalHubModule.VINCULOS -> if (portal.bonds.isEmpty()) onLoadBonds()
            else -> {}
        }
    }

    val openedEval = portal.openedEvaluationForm
    if (openedEval != null) {
        PredictiveBackContainer(
            enabled = true,
            onBack = onDismissEvaluationForm,
        ) {
            InstitutionalEvaluationFormScreen(
                form = openedEval,
                isSubmitting = portal.isSubmittingEvaluation,
                onBack = onDismissEvaluationForm,
                onSubmit = { selects, multis, comments, finalize ->
                    onSubmitEvaluationForm(openedEval.item, selects, multis, comments, finalize)
                },
            )
        }
        return
    }

    val openedChat = portal.openedChatThread
    if (activeModule == PortalHubModule.CAIXA_POSTAL && openedChat != null) {
        PredictiveBackContainer(
            enabled = true,
            onBack = onDismissChatThread,
        ) {
            MailboxChatScreen(
                thread = openedChat,
                isTrashFolder = portal.mailboxFolder == MailboxFolder.TRASH,
                isActionBusy = portal.isActionBusy,
                busyFileKeys = state.busyFileKeys,
                onBack = onDismissChatThread,
                onSend = { subj, body, attUri -> onSendChatMessage(openedChat.peerLogin, subj, body, attUri) },
                onDownloadAttachment = onDownloadMailAttachment,
                onDeleteMessage = onDeleteMail,
                onDeleteConversation = { onDeleteConversation(openedChat) },
            )
        }
        return
    }

    val spatialSpec = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
    val effectsSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()

    PredictiveBackContainer(
        enabled = activeModule != null,
        onBack = { activeModule = null },
    ) {
        Scaffold(
            modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
            contentWindowInsets = WindowInsets.statusBars,
            topBar = {
                val isCompactHeight = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 540
                if (activeModule == null) {
                    if (isCompactHeight) {
                        TopAppBar(
                            title = {
                                Text("Portal UNIR", fontWeight = FontWeight.Bold, maxLines = 1)
                            },
                            actions = {
                                FilledTonalIconButton(onClick = onOpenDocuments) {
                                    Icon(Icons.Rounded.PictureAsPdf, contentDescription = "Documentos PDF")
                                }
                                Spacer(Modifier.width(4.dp))
                                FilledTonalIconButton(onClick = onOpenIndices) {
                                    Icon(Icons.Rounded.Analytics, contentDescription = "Índices")
                                }
                            },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = MaterialTheme.colorScheme.surface,
                                scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                            ),
                        )
                    } else {
                        LargeTopAppBar(
                            title = {
                                Column {
                                    Text("Portal UNIR")
                                    Text(
                                        text = "RU, Caixa Postal, Matrícula, Pesquisas e Serviços",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            },
                            actions = {
                                FilledTonalIconButton(onClick = onOpenDocuments) {
                                    Icon(Icons.Rounded.PictureAsPdf, contentDescription = "Documentos PDF")
                                }
                                Spacer(Modifier.width(4.dp))
                                FilledTonalIconButton(onClick = onOpenIndices) {
                                    Icon(Icons.Rounded.Analytics, contentDescription = "Índices")
                                }
                            },
                            scrollBehavior = scrollBehavior,
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = MaterialTheme.colorScheme.surface,
                                scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                            ),
                        )
                    }
                } else {
                    TopAppBar(
                        navigationIcon = {
                            IconButton(onClick = { activeModule = null }) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Voltar ao Hub")
                            }
                        },
                        title = {
                            Column {
                                Text(activeModule!!.title, fontWeight = FontWeight.Bold)
                                Text(
                                    text = activeModule!!.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        },
                        actions = {
                            if (activeModule == PortalHubModule.RU_UNIR) {
                                IconButton(
                                    onClick = { onOpenWebView("Portal RU UNIR", "https://ru.unir.br/#/gera") },
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Rounded.OpenInNew,
                                        contentDescription = "Abrir site ru.unir.br",
                                    )
                                }
                            } else {
                                ExpressiveRefreshIconButton(
                                    isRefreshing = portal.isLoading,
                                    onClick = {
                                        when (activeModule) {
                                            PortalHubModule.CAIXA_POSTAL -> onLoadMailboxPage(portal.mailboxFolder, portal.mailboxPage)
                                            PortalHubModule.MATRICULA_MATRIZ -> onLoadEnrollmentAndMatrix()
                                            PortalHubModule.AVALIACAO_INST -> onLoadInstitutionalEvaluations()
                                            PortalHubModule.ATIVIDADES_COMPLEMENTARES -> onLoadComplementaryActivities()
                                            PortalHubModule.BOLSAS_SAE -> {
                                                onLoadSaeReport()
                                                onLoadOpportunitiesAndExtras()
                                            }
                                            PortalHubModule.PESQUISA -> onLoadResearchReport()
                                            PortalHubModule.EXTENSAO -> onLoadExtensionReport()
                                            PortalHubModule.MONITORIA -> onLoadMonitoringReport()
                                            PortalHubModule.ACOES_ASSOCIADAS -> onLoadAssociatedActionsReport()
                                            PortalHubModule.ESTAGIOS -> onLoadInternshipsReport()
                                            PortalHubModule.CALENDARIO -> onLoadCalendars()
                                            PortalHubModule.BIBLIOTECA -> {
                                                onLoadLibraryLoans()
                                                onLoadLibraryExtraReport()
                                            }
                                            PortalHubModule.VINCULOS -> onLoadBonds()
                                            else -> {}
                                        }
                                    },
                                    contentDescription = "Atualizar módulo",
                                )
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                    )
                }
            },
            floatingActionButton = {
                when (activeModule) {
                    PortalHubModule.CAIXA_POSTAL -> ExtendedFloatingActionButton(
                        onClick = { composePreset = ComposeMailPreset() },
                        icon = { Icon(Icons.Rounded.Edit, null) },
                        text = { Text("Nova Conversa") },
                        shape = RoundedCornerShape(20.dp),
                    )
                    PortalHubModule.ATIVIDADES_COMPLEMENTARES -> ExtendedFloatingActionButton(
                        onClick = {
                            if (portal.complementaryFormSpec == null) onLoadComplementaryFormSpec()
                            showRegisterComplementarySheet = true
                        },
                        icon = { Icon(Icons.Rounded.AddCircleOutline, null) },
                        text = { Text("Novo Registro") },
                        shape = RoundedCornerShape(20.dp),
                    )
                    else -> {}
                }
            },
            containerColor = MaterialTheme.colorScheme.surface,
        ) { innerPadding ->
            AnimatedContent(
                targetState = activeModule,
                transitionSpec = {
                    val forward = targetState != null
                    val dir = if (forward) 1 else -1
                    (fadeIn(effectsSpec) + slideInHorizontally(spatialSpec) { it / 8 * dir }) togetherWith
                        (fadeOut(effectsSpec) + slideOutHorizontally(spatialSpec) { -it / 10 * dir })
                },
                label = "PortalHubTransition",
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) { module ->
                if (module == null) {
                    PortalHubGrid(
                        unreadMailboxCount = portal.mailbox.count { it.isUnread && !isInstitutionalMailboxMessage(it) },
                        enrollmentOpen = portal.enrollmentOnline?.isOpen == true,
                        pendingEvaluationsCount = portal.evaluationHub?.pending?.size ?: 0,
                        onSelectModule = { activeModule = it },
                    )
                } else if (
                    (module == PortalHubModule.MATRICULA_MATRIZ && portal.isLoadingEnrollment && portal.enrollmentOnline == null) ||
                    (module != PortalHubModule.MATRICULA_MATRIZ && portal.isLoading && module != PortalHubModule.BUSCA_COMPONENTES && module != PortalHubModule.RU_UNIR)
                ) {
                    PortalSectionSkeletonPlaceholder()
                } else {
                    when (module) {
                        PortalHubModule.RU_UNIR -> RuDedicatedModuleView(
                            profile = state.profile,
                            sigaaUsername = state.savedUsername,
                            sigaaPassword = state.savedPassword,
                            sessionCookieHeader = sessionCookieHeader,
                            cachedRuQrDataUrl = state.cachedRuQrDataUrl,
                            cachedRuMenuJson = state.cachedRuMenuJson,
                            cachedRuMenuSavedAtMillis = state.cachedRuMenuSavedAtMillis,
                            isOfflineMode = state.isOfflineMode,
                            sipacBalance = portal.ruCardBalance,
                            isLoadingSipac = portal.isLoadingRuSipac,
                            onRefreshSipac = onLoadRuSipacSummary,
                            onOpenGruWebView = {
                                onOpenWebView(
                                    "Comprar Créditos RU (GRU)",
                                    "/sigaa/entrarSistema.do?sistema=sipac&url=restaurante/vendas/form_compra_credito_gru.jsf?voltar=/sigaa/verPortalDiscente",
                                )
                            },
                            onOpenRuSiteFallback = {
                                onOpenWebView("Portal RU UNIR", "https://ru.unir.br/#/gera")
                            },
                            onOpenMenuSiteFallback = {
                                onOpenWebView("Cardápio RU UNIR", "https://ru.unir.br/#/cardapio")
                            },
                            onCacheRuCard = onCacheRuCard,
                            onCacheRuMenu = onCacheRuMenu,
                        )
                        PortalHubModule.CAIXA_POSTAL -> MailboxModuleView(
                            messages = portal.mailbox,
                            sentMessages = portal.mailboxSent,
                            folder = portal.mailboxFolder,
                            currentPage = portal.mailboxPage,
                            totalPages = portal.mailboxTotalPages,
                            isActionBusy = portal.isActionBusy,
                            onChangeFolder = { onLoadMailboxPage(it, 0) },
                            onChangePage = { onLoadMailboxPage(portal.mailboxFolder, it) },
                            onMarkAllRead = onMarkAllMailRead,
                            onEmptyTrash = onEmptyTrash,
                            onDeleteMessageQuick = onDeleteMail,
                            onRefresh = { onLoadMailboxPage(portal.mailboxFolder, portal.mailboxPage) },
                            onOpenConversation = onOpenChatThread,
                        )
                        PortalHubModule.MATRICULA_MATRIZ -> EnrollmentAndMatrixModuleView(
                            onlineState = portal.enrollmentOnline,
                            curriculum = portal.curriculumStructure,
                            receipt = portal.enrollmentReceipt,
                            pendingEvaluationsCount = portal.evaluationHub?.pending?.size ?: 0,
                            isActionBusy = portal.isActionBusy,
                            isLoadingEnrollment = portal.isLoadingEnrollment,
                            onOpenCourseByCode = onOpenCourseByCode,
                            onSubmitSelection = onSubmitEnrollmentOnline,
                            onOpenEvaluations = { activeModule = PortalHubModule.AVALIACAO_INST },
                            onOpenCalendar = { activeModule = PortalHubModule.CALENDARIO },
                            onOpenOfficialEnrollmentWebView = {
                                onOpenWebView("Matrícula Online SIGAA", "/sigaa/verPortalDiscente.do")
                            },
                            onRefresh = onLoadEnrollmentAndMatrix,
                        )
                        PortalHubModule.AVALIACAO_INST -> InstitutionalEvaluationModuleView(
                            hub = portal.evaluationHub,
                            isOpeningEvaluation = portal.isOpeningEvaluation,
                            onOpenEvaluation = onOpenInstitutionalEvaluation,
                            onRefresh = onLoadInstitutionalEvaluations,
                        )
                        PortalHubModule.BIBLIOTECA -> LibraryTabView(
                            loans = portal.libraryLoans,
                            searchResults = portal.librarySearchResults,
                            libraryBranches = portal.libraryBranches,
                            hasSearchedLibrary = portal.hasSearchedLibrary,
                            isSearchingLibrary = portal.isSearchingLibrary,
                            extraReport = portal.libraryExtraReport,
                            isActionBusy = portal.isActionBusy,
                            onOpenDigitalLibrary = {
                                onOpenWebView("Biblioteca Digital UNIR", "https://sistemas.unir.br/autenticador-colecoes")
                            },
                            onDownloadClearancePdf = onDownloadLibraryClearancePdf,
                            onRefreshLoans = {
                                onLoadLibraryLoans()
                                onLoadLibraryExtraReport()
                            },
                            onRenewAll = onRenewLibraryLoans,
                            onSearch = onSearchLibrary,
                            onOpenBookCopies = onOpenLibraryBookCopies,
                        )
                        PortalHubModule.ATIVIDADES_COMPLEMENTARES -> ComplementaryActivitiesDedicatedView(
                            summary = portal.complementaryActivities,
                            goalHours = state.complementaryGoalHours,
                            isRefreshing = portal.isLoading,
                            isLoadingDetail = portal.isLoadingComplementaryDetail,
                            onChangeGoalHours = onChangeComplementaryGoalHours,
                            onOpenRegister = {
                                if (portal.complementaryFormSpec == null) onLoadComplementaryFormSpec()
                                showRegisterComplementarySheet = true
                            },
                            onOpenEntryDetail = onOpenComplementaryDetail,
                            onOpenCertificate = { title, url -> onOpenWebView(title, url) },
                            onRefresh = onLoadComplementaryActivities,
                        )
                        PortalHubModule.BOLSAS_SAE -> ScholarshipsAndSaeView(
                            saeReport = portal.saeReport,
                            opportunities = portal.opportunities,
                            isRefreshing = portal.isLoading,
                            onOpenWebView = onOpenWebView,
                            onDownloadPriorityCert = onDownloadPriorityStudentCertificatePdf,
                            onRefresh = {
                                onLoadSaeReport()
                                onLoadOpportunitiesAndExtras()
                            },
                        )
                        PortalHubModule.PESQUISA -> PortalDedicatedSectionView(
                            report = portal.researchReport,
                            fallbackTitle = "Pesquisa",
                            fallbackSubtitle = "Projetos que Participo, Consultar Projetos, Planos de Trabalho, Relatórios, Iniciação Científica e Certificados.",
                            icon = Icons.Rounded.Science,
                            lastUpdatedLabel = if (state.lastSyncedMillis > 0L) java.text.SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(java.util.Date(state.lastSyncedMillis)) else "",
                            isRefreshing = portal.isLoading,
                            onOpenActionUrl = onOpenWebView,
                            onRefresh = onLoadResearchReport,
                        )
                        PortalHubModule.EXTENSAO -> PortalDedicatedSectionView(
                            report = portal.extensionReport,
                            fallbackTitle = "Extensão",
                            fallbackSubtitle = "Consultar Ações, Planos de Trabalho, Minhas Ações, Relatórios, Certificados e Inscrição On-line.",
                            icon = Icons.Rounded.Public,
                            lastUpdatedLabel = if (state.lastSyncedMillis > 0L) java.text.SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(java.util.Date(state.lastSyncedMillis)) else "",
                            isRefreshing = portal.isLoading,
                            onOpenActionUrl = onOpenWebView,
                            onRefresh = onLoadExtensionReport,
                        )
                        PortalHubModule.MONITORIA -> PortalDedicatedSectionView(
                            report = portal.monitoringReport,
                            fallbackTitle = "Monitoria",
                            fallbackSubtitle = "Consultar Projetos, Meus Projetos, Relatórios, Certificados de Projetos/SID e Seleções de Monitoria.",
                            icon = Icons.Rounded.CoPresent,
                            lastUpdatedLabel = if (state.lastSyncedMillis > 0L) java.text.SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(java.util.Date(state.lastSyncedMillis)) else "",
                            isRefreshing = portal.isLoading,
                            onOpenActionUrl = onOpenWebView,
                            onRefresh = onLoadMonitoringReport,
                        )
                        PortalHubModule.ACOES_ASSOCIADAS -> PortalDedicatedSectionView(
                            report = portal.associatedActionsReport,
                            fallbackTitle = "Ações Associadas",
                            fallbackSubtitle = "Consultar Ações Associadas, Meus Planos de Trabalho e Certificados e Declarações.",
                            icon = Icons.Rounded.Hub,
                            lastUpdatedLabel = if (state.lastSyncedMillis > 0L) java.text.SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(java.util.Date(state.lastSyncedMillis)) else "",
                            isRefreshing = portal.isLoading,
                            onOpenActionUrl = onOpenWebView,
                            onRefresh = onLoadAssociatedActionsReport,
                        )
                        PortalHubModule.ESTAGIOS -> PortalDedicatedSectionView(
                            report = portal.internshipsReport,
                            fallbackTitle = "Estágios",
                            fallbackSubtitle = "Mural de Vagas, Pré-cadastro de Estágio e Gerenciar Estágios.",
                            icon = Icons.Rounded.WorkOutline,
                            lastUpdatedLabel = if (state.lastSyncedMillis > 0L) java.text.SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(java.util.Date(state.lastSyncedMillis)) else "",
                            isRefreshing = portal.isLoading,
                            onOpenActionUrl = onOpenWebView,
                            onRefresh = onLoadInternshipsReport,
                        )
                        PortalHubModule.CALENDARIO -> CalendarTabView(
                            calendars = portal.calendars,
                            detail = portal.activeCalendar,
                            onRefresh = onLoadCalendars,
                            onSelectCalendar = onSelectCalendar,
                            onImportEvent = onImportCalendarEvent,
                        )
                        PortalHubModule.BUSCA_COMPONENTES -> ComponentSearchModuleView(
                            results = portal.componentResults,
                            isLoading = portal.isLoading,
                            onOpenCourseByCode = onOpenCourseByCode,
                            onSearch = onSearchComponents,
                        )
                        PortalHubModule.VINCULOS -> BondsTabView(
                            bonds = portal.bonds,
                            onRefresh = onLoadBonds,
                            onSwitchBond = onSwitchBond,
                        )
                    }
                }
            }
        }
    }

    composePreset?.let { preset ->
        ComposeMailboxSheet(
            initialRecipient = preset.recipient,
            initialSubject = preset.subject,
            initialBody = preset.body,
            isSending = portal.isActionBusy,
            onDismiss = { composePreset = null },
            onSend = { to, subj, body ->
                onSendMail(to, subj, body)
                composePreset = null
            },
        )
    }

    portal.openedLibraryBook?.let { book ->
        LibraryBookCopiesSheet(
            book = book,
            copies = portal.openedLibraryBookCopies,
            isLoading = portal.isLoadingLibraryBookCopies,
            onDismiss = onDismissLibraryBookCopies,
        )
    }

    portal.openedComplementaryDetail?.let { accDetail ->
        ComplementaryActivityDetailSheet(
            detail = accDetail,
            isDownloadingCert = portal.isActionBusy,
            onPreviewCertificate = onPreviewComplementaryCert,
            onDownloadCertificate = onDownloadComplementaryCert,
            onDismiss = onDismissComplementaryDetail,
        )
    }

    if (showRegisterComplementarySheet) {
        RegisterComplementaryActivitySheet(
            formSpec = portal.complementaryFormSpec,
            isLoadingSpec = portal.isLoadingComplementaryForm,
            isSubmitting = portal.isActionBusy,
            onReloadSpec = onLoadComplementaryFormSpec,
            onPreviewLocalFile = onPreviewLocalFile,
            onDismiss = { if (!portal.isActionBusy) showRegisterComplementarySheet = false },
            onSubmit = { typeId, desc, uri ->
                onRegisterComplementaryActivity(typeId, desc, uri)
            },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationApi::class)
@Composable
private fun PortalHubGrid(
    unreadMailboxCount: Int,
    enrollmentOpen: Boolean,
    pendingEvaluationsCount: Int,
    onSelectModule: (PortalHubModule) -> Unit,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val prefs = remember(context) { SessionPreferences(context) }
    val gridState = rememberLazyGridState()

    var orderedModules by remember {
        val defaultList = PortalHubModule.entries.toList()
        val savedNames = prefs.portalModuleOrder
        val restored = if (savedNames.isEmpty()) {
            defaultList
        } else {
            val byName = defaultList.associateBy { it.name }
            val validSaved = savedNames.mapNotNull { byName[it] }.distinct()
            validSaved + defaultList.filter { it !in validSaved }
        }
        mutableStateOf(restored)
    }

    var draggingModule by remember { mutableStateOf<PortalHubModule?>(null) }
    var dragOffset by remember { mutableStateOf(Offset.Zero) }
    var gridRootOffset by remember { mutableStateOf(Offset.Zero) }
    var gridHeightPx by remember { mutableFloatStateOf(0f) }
    var lastSwapMillis by remember { mutableLongStateOf(0L) }
    var lastDragEndMillis by remember { mutableLongStateOf(0L) }
    val itemRects = remember { mutableMapOf<PortalHubModule, Rect>() }
    val latestOrdered by rememberUpdatedState(orderedModules)

    fun persistOrder(list: List<PortalHubModule>) {
        orderedModules = list
        prefs.portalModuleOrder = list.map { it.name }
    }

    val isCustomOrder = orderedModules != PortalHubModule.entries.toList()

    val gridMinCellSize = if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 600) 150.dp else 168.dp
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = gridMinCellSize),
        state = gridState,
        userScrollEnabled = draggingModule == null,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                gridRootOffset = coords.positionInRoot()
                gridHeightPx = coords.size.height.toFloat()
            }
            .pointerInput(Unit) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { downOffset ->
                        val hit = itemRects.entries.firstOrNull { (_, rect) ->
                            rect.contains(downOffset)
                        }?.key ?: return@detectDragGesturesAfterLongPress
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        draggingModule = hit
                        dragOffset = Offset.Zero
                    },
                    onDragEnd = {
                        lastDragEndMillis = System.currentTimeMillis()
                        draggingModule = null
                        dragOffset = Offset.Zero
                    },
                    onDragCancel = {
                        lastDragEndMillis = System.currentTimeMillis()
                        draggingModule = null
                        dragOffset = Offset.Zero
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        val current = draggingModule ?: return@detectDragGesturesAfterLongPress
                        dragOffset += dragAmount

                        val slotRect = itemRects[current] ?: return@detectDragGesturesAfterLongPress
                        val visualCenter = slotRect.center + dragOffset

                        // Auto-scroll suave quando o dedo chega perto do topo ou da base da lista
                        if (gridHeightPx > 200f) {
                            when {
                                visualCenter.y < 84f -> scope.launch { gridState.scrollBy(-14f) }
                                visualCenter.y > gridHeightPx - 84f -> scope.launch { gridState.scrollBy(14f) }
                            }
                        }

                        val now = System.currentTimeMillis()
                        if (now - lastSwapMillis < 120L) return@detectDragGesturesAfterLongPress

                        val targetEntry = itemRects.entries.firstOrNull { (mod, rect) ->
                            mod != current && rect.contains(visualCenter)
                        }
                        if (targetEntry != null) {
                            val currentList = latestOrdered
                            val fromIdx = currentList.indexOf(current)
                            val toIdx = currentList.indexOf(targetEntry.key)
                            if (fromIdx >= 0 && toIdx >= 0 && fromIdx != toIdx) {
                                lastSwapMillis = now
                                val updated = currentList.toMutableList()
                                val moved = updated.removeAt(fromIdx)
                                updated.add(toIdx, moved)
                                persistOrder(updated)

                                // Ajusta imediatamente o offset e o rect para o card continuar colado ao dedo sem pulos
                                val targetRect = targetEntry.value
                                dragOffset += (slotRect.topLeft - targetRect.topLeft)
                                itemRects[current] = targetRect

                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        }
                    },
                )
            },
    ) {
        items(items = orderedModules, key = { it.name }) { mod ->
            val isDragging = draggingModule == mod
            val isHighlighted = !isDragging && (
                (mod == PortalHubModule.MATRICULA_MATRIZ && enrollmentOpen) ||
                    (mod == PortalHubModule.AVALIACAO_INST && pendingEvaluationsCount > 0) ||
                    (mod == PortalHubModule.CAIXA_POSTAL && unreadMailboxCount > 0)
                )
            val cardScale by animateFloatAsState(
                targetValue = if (isDragging) 1.06f else 1f,
                label = "PortalCardDragScale",
            )

            // Box externo captura a posição real de repouso do slot na grade (antes da translação do arraste)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .zIndex(if (isDragging) 10f else 0f)
                    .then(if (!isDragging) Modifier.animateItem() else Modifier)
                    .onGloballyPositioned { coords ->
                        val topLeft = coords.positionInRoot() - gridRootOffset
                        itemRects[mod] = Rect(
                            offset = topLeft,
                            size = Size(coords.size.width.toFloat(), coords.size.height.toFloat()),
                        )
                    },
            ) {
                val tileHaptics = rememberSigaaHaptics()
                Surface(
                    onClick = {
                        if (draggingModule == null && System.currentTimeMillis() - lastDragEndMillis > 180L) {
                            tileHaptics.tap()
                            onSelectModule(mod)
                        }
                    },
                    shape = RoundedCornerShape(24.dp),
                    color = when {
                        isDragging -> MaterialTheme.colorScheme.primaryContainer
                        isHighlighted -> MaterialTheme.colorScheme.primaryContainer
                        else -> MaterialTheme.colorScheme.surfaceContainerLow
                    },
                    contentColor = when {
                        isDragging || isHighlighted -> MaterialTheme.colorScheme.onPrimaryContainer
                        else -> MaterialTheme.colorScheme.onSurface
                    },
                    border = if (isDragging) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
                    tonalElevation = if (isDragging) 8.dp else 0.dp,
                    shadowElevation = if (isDragging) 12.dp else 0.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 124.dp)
                        .graphicsLayer {
                            if (isDragging) {
                                translationX = dragOffset.x
                                translationY = dragOffset.y
                            }
                            scaleX = cardScale
                            scaleY = cardScale
                            alpha = if (draggingModule != null && !isDragging) 0.92f else 1f
                        },
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (isHighlighted || isDragging) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.secondaryContainer
                                },
                                contentColor = if (isHighlighted || isDragging) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                },
                            ) {
                                Icon(
                                    imageVector = mod.icon,
                                    contentDescription = null,
                                    modifier = Modifier.padding(10.dp).size(22.dp),
                                )
                            }
                            if (isDragging) {
                                Icon(
                                    imageVector = Icons.Rounded.DragIndicator,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                            } else {
                                when {
                                    mod == PortalHubModule.CAIXA_POSTAL && unreadMailboxCount > 0 -> {
                                        Badge { Text("$unreadMailboxCount") }
                                    }
                                    mod == PortalHubModule.AVALIACAO_INST && pendingEvaluationsCount > 0 -> {
                                        StatusPill(
                                            "$pendingEvaluationsCount aberta${if (pendingEvaluationsCount > 1) "s" else ""}",
                                            MaterialTheme.colorScheme.error,
                                            MaterialTheme.colorScheme.onError,
                                        )
                                    }
                                    mod == PortalHubModule.MATRICULA_MATRIZ && enrollmentOpen -> {
                                        StatusPill(
                                            "Aberta",
                                            MaterialTheme.colorScheme.primary,
                                            MaterialTheme.colorScheme.onPrimary,
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = mod.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = mod.subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isHighlighted || isDragging) {
                                MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        item(key = "portal_footer_hint", span = { GridItemSpan(2) }) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "Segure e arraste qualquer card para reorganizar.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                if (isCustomOrder) {
                    TextButton(
                        onClick = { persistOrder(PortalHubModule.entries.toList()) },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
                    ) {
                        Text("Restaurar ordem padrão", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}


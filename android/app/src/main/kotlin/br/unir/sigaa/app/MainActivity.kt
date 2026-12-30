package br.unir.sigaa.app

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Assignment
import androidx.compose.material.icons.automirrored.rounded.Assignment
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Grade
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Grade
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.School
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.unir.sigaa.app.notifications.SigaaNotificationCenter
import br.unir.sigaa.app.ui.components.AuthenticatedWebViewSheet
import br.unir.sigaa.app.ui.components.InternalImageViewerSheet
import br.unir.sigaa.app.ui.components.InternalPdfViewerSheet
import br.unir.sigaa.app.ui.screens.*
import br.unir.sigaa.app.ui.theme.SigaaUnirTheme

private enum class BottomTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
) {
    TURMAS("Turmas", Icons.Rounded.School, Icons.Outlined.School),
    NOTAS("Notas", Icons.Rounded.Grade, Icons.Outlined.Grade),
    ATIVIDADES("Atividades", Icons.AutoMirrored.Rounded.Assignment, Icons.AutoMirrored.Outlined.Assignment),
    PORTAL("Portal", Icons.Rounded.Explore, Icons.Outlined.Explore),
    PERFIL("Perfil", Icons.Rounded.Person, Icons.Outlined.Person),
}

private enum class RootDestination {
    AUTO_LOGIN,
    LOGIN,
    MAIN_SHELL,
    COURSE_DETAIL,
}

class MainActivity : FragmentActivity() {
    private val viewModel: SigaaAppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        dispatchDeepLinkIfPresent(intent)

        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()

            SigaaUnirTheme(
                themeMode = state.themeMode,
                useDynamicColor = state.useDynamicColor,
                sigaaColorTheme = br.unir.sigaa.app.ui.theme.SigaaColorTheme.fromSigaaId(state.sigaaThemeId),
            ) {
                SigaaRootApp(
                    state = state,
                    viewModel = viewModel,
                )
            }
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) {
            br.unir.sigaa.app.data.AppIconManager.applyPendingOnBackground(this)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        dispatchDeepLinkIfPresent(intent)
    }

    private fun dispatchDeepLinkIfPresent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND) {
            val sharedUri: android.net.Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, android.net.Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }
            if (sharedUri != null) {
                viewModel.handleIncomingSharedUri(sharedUri, intent.type)
                return
            }
        }
        val courseId = intent?.getStringExtra(SigaaNotificationCenter.EXTRA_COURSE_ID)
        val section = intent?.getStringExtra(SigaaNotificationCenter.EXTRA_SECTION)
        val tab = intent?.getStringExtra(SigaaNotificationCenter.EXTRA_TAB)
        val portalModule = intent?.getStringExtra(SigaaNotificationCenter.EXTRA_PORTAL_MODULE)
        val shortcutAction = intent?.getStringExtra(SigaaNotificationCenter.EXTRA_SHORTCUT_ACTION)
        if (!courseId.isNullOrBlank() || !tab.isNullOrBlank() || !portalModule.isNullOrBlank() || !shortcutAction.isNullOrBlank()) {
            viewModel.handleDeepLink(
                DeepLinkEvent(
                    courseId = courseId,
                    sectionName = section,
                    tabName = tab,
                    portalModuleName = portalModule,
                    shortcutAction = shortcutAction,
                )
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SigaaRootApp(
    state: MainUiState,
    viewModel: SigaaAppViewModel,
) {
    val haptics = br.unir.sigaa.app.ui.components.rememberSigaaHaptics()
    val snackbarHostState = remember { SnackbarHostState() }
    var currentTab by rememberSaveable { mutableStateOf(BottomTab.TURMAS) }

    var showScheduleSheet by rememberSaveable { mutableStateOf(false) }
    var showDocumentsSheet by rememberSaveable { mutableStateOf(false) }
    var showIndicesSheet by rememberSaveable { mutableStateOf(false) }
    var showNotificationsSheet by rememberSaveable { mutableStateOf(false) }
    var showStudentIdSheet by rememberSaveable { mutableStateOf(false) }
    var showGlobalSearchSheet by rememberSaveable { mutableStateOf(false) }
    var showOfflineStudySheet by rememberSaveable { mutableStateOf(false) }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { /* handled gracefully */ }

    LaunchedEffect(state.isLoggedIn) {
        if (state.isLoggedIn) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            viewModel.flushPendingDeepLinkIfLoggedIn()
        }
    }

    LaunchedEffect(state.pendingTabNavigation) {
        val target = state.pendingTabNavigation ?: return@LaunchedEffect
        BottomTab.entries.firstOrNull { it.name == target }?.let { currentTab = it }
        viewModel.consumePendingTabNavigation()
    }

    LaunchedEffect(state.pendingShortcutAction) {
        val action = state.pendingShortcutAction ?: return@LaunchedEffect
        when (action) {
            "STUDENT_ID" -> showStudentIdSheet = true
            "SCHEDULE" -> showScheduleSheet = true
        }
        viewModel.consumePendingShortcutAction()
    }

    LaunchedEffect(state.snackbarMessage, state.snackbarUndoActionLabel) {
        val msg = state.snackbarMessage
        if (!msg.isNullOrBlank()) {
            val undoLabel = state.snackbarUndoActionLabel
            val offerOpen = undoLabel == null && state.lastDownloadedFile != null && msg.contains("Downloads", ignoreCase = true)
            val actionLabel = undoLabel ?: if (offerOpen) "Abrir" else null
            val result = snackbarHostState.showSnackbar(
                message = msg,
                actionLabel = actionLabel,
                duration = if (actionLabel != null) SnackbarDuration.Long else SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) {
                if (undoLabel != null) {
                    haptics.confirm()
                    viewModel.performSnackbarUndo()
                } else if (offerOpen) {
                    viewModel.openLastDownloadedExternally()
                    viewModel.clearSnackbar()
                }
            } else {
                viewModel.clearSnackbar()
            }
        }
    }

    val spatialIntOffset = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
    val spatialFloat = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    val effectsFloat = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isExpandedScreen = maxWidth >= 600.dp
        val isCompactHeight = maxHeight < 480.dp
        val isImmersivePortalForm = currentTab == BottomTab.PORTAL &&
            (state.portalServices.openedEvaluationForm != null || state.portalServices.openedChatThread != null)

        val destination = when {
            state.isAutoLoggingIn && !state.isLoggedIn -> RootDestination.AUTO_LOGIN
            !state.isLoggedIn -> RootDestination.LOGIN
            state.activeCourseDetail != null && !isExpandedScreen -> RootDestination.COURSE_DETAIL
            else -> RootDestination.MAIN_SHELL
        }

        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (destination == RootDestination.MAIN_SHELL && !isExpandedScreen && !isImmersivePortalForm) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                        BottomTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    if (!selected) haptics.select()
                                    currentTab = tab
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label,
                                    )
                                },
                                label = {
                                    Text(
                                        text = tab.label,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    )
                                },
                            )
                        }
                    }
                }
            },
            containerColor = MaterialTheme.colorScheme.surface,
        ) { outerPadding ->
            AnimatedContent(
                targetState = destination,
                transitionSpec = {
                    when {
                        targetState == RootDestination.COURSE_DETAIL -> {
                            (fadeIn(effectsFloat) + slideInHorizontally(spatialIntOffset) { it / 4 }) togetherWith
                                (fadeOut(effectsFloat) + scaleOut(spatialFloat, targetScale = 0.94f))
                        }
                        initialState == RootDestination.COURSE_DETAIL -> {
                            (fadeIn(effectsFloat) + scaleIn(spatialFloat, initialScale = 0.94f)) togetherWith
                                (fadeOut(effectsFloat) + slideOutHorizontally(spatialIntOffset) { it / 4 })
                        }
                        else -> {
                            (fadeIn(effectsFloat) + scaleIn(spatialFloat, initialScale = 0.96f)) togetherWith
                                fadeOut(effectsFloat)
                        }
                    }
                },
                label = "RootScreenTransition",
            ) { screen ->
                when (screen) {
                    RootDestination.AUTO_LOGIN -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = androidx.compose.ui.Alignment.Center,
                        ) {
                            br.unir.sigaa.app.ui.components.ExpressiveLoadingState(
                                message = "Conectando ao SIGAA UNIR...",
                            )
                        }
                    }

                    RootDestination.LOGIN -> {
                        LoginScreen(
                            state = state,
                            onLogin = viewModel::login,
                            onToggleTelemetryEnabled = viewModel::setTelemetryEnabled,
                            onDisableAndDeleteTelemetry = viewModel::disableAndDeleteTelemetryData,
                        )
                    }

                    RootDestination.COURSE_DETAIL -> {
                        val detail = state.activeCourseDetail
                        if (detail != null) {
                            CourseDetailScreen(
                                detail = detail,
                                busyFileKeys = state.busyFileKeys,
                                snackbarMessage = state.snackbarMessage,
                                showBackButton = true,
                                onBack = viewModel::closeCourse,
                                onSelectSection = viewModel::selectCourseSection,
                                onOpenNews = viewModel::openNewsDetail,
                                onDismissNews = viewModel::dismissNewsDetail,
                                onOpenContent = viewModel::openContentDetail,
                                onDismissContent = viewModel::dismissContentDetail,
                                onOpenReferenceDetail = viewModel::openCourseReferenceDetail,
                                onDismissReferenceDetail = viewModel::dismissCourseReferenceDetail,
                                onOpenPoll = viewModel::openPollDetail,
                                onDismissPoll = viewModel::dismissPollDetail,
                                onVotePoll = viewModel::votePoll,
                                onDownloadFile = viewModel::downloadCourseFile,
                                onDownloadAllZip = viewModel::downloadAllCourseFilesZip,
                                onDownloadAllOfflineMaterials = viewModel::downloadAllCurrentCourseMaterials,
                                onDownloadAuthenticatedUrl = { url, name -> viewModel.downloadAuthenticatedUrl(url, name, previewOnly = false) },
                                onPreviewAuthenticatedUrl = { url, name -> viewModel.downloadAuthenticatedUrl(url, name, previewOnly = true) },
                                onPreviewLocalFile = viewModel::previewLocalUri,
                                onOpenImage = viewModel::openImageViewer,
                                onOpenTaskSubmission = viewModel::openTaskSubmissionDetail,
                                onDismissTaskSubmission = viewModel::dismissTaskSubmissionDetail,
                                onSubmitSigaaTask = viewModel::submitSigaaTask,
                                onSubmitTaskImagesPdf = { task, comment, uris ->
                                    viewModel.submitTaskWithImagesPdf(task.id, comment, uris)
                                },
                                onOpenQuiz = viewModel::openCourseQuiz,
                                onDismissQuiz = viewModel::closeCourseQuiz,
                                onSubmitQuiz = viewModel::submitCourseQuiz,
                                onImportExamToPlanner = { exam -> viewModel.importExamToPlanner(exam, detail.course) },
                                onFilterTimeline = viewModel::filterTimeline,
                                onSendDirectMessage = { to, subj, body -> viewModel.sendMailboxMessage(to, subj, body) },
                                onShowMessage = viewModel::showMessage,
                                loadImageBytes = viewModel::loadAuthenticatedImageBytes,
                            )
                        }
                    }

                    RootDestination.MAIN_SHELL -> {
                        val bottomBarPadding = PaddingValues(bottom = outerPadding.calculateBottomPadding())
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(bottomBarPadding)
                                .consumeWindowInsets(bottomBarPadding),
                        ) {
                            // Adaptive NavigationRail em tablets / dobráveis / paisagem (oculta em formulários imersivos)
                            if (isExpandedScreen && !isImmersivePortalForm) {
                                val isLargeTablet = this@BoxWithConstraints.maxWidth >= 840.dp && !isCompactHeight
                                NavigationRail(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier.statusBarsPadding(),
                                    header = if (!isCompactHeight) {
                                        {
                                            Surface(
                                                shape = MaterialTheme.shapes.medium,
                                                color = MaterialTheme.colorScheme.primaryContainer,
                                                modifier = Modifier.padding(top = 8.dp, bottom = 10.dp),
                                            ) {
                                                Text(
                                                    text = "UNIR",
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                                )
                                            }
                                        }
                                    } else null,
                                ) {
                                    BottomTab.entries.forEach { tab ->
                                        val selected = currentTab == tab
                                        NavigationRailItem(
                                            selected = selected,
                                            onClick = { currentTab = tab },
                                            icon = {
                                                Icon(
                                                    imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                    contentDescription = tab.label,
                                                )
                                            },
                                            label = if (!isCompactHeight) {
                                                { Text(tab.label, maxLines = 1) }
                                            } else null,
                                            alwaysShowLabel = isLargeTablet,
                                        )
                                    }
                                }
                            }

                            // Layout em 2 painéis para Turmas em telas largas!
                            if (isExpandedScreen && currentTab == BottomTab.TURMAS && state.activeCourseDetail != null) {
                                val listPaneWidth = if (this@BoxWithConstraints.maxWidth >= 960.dp) 400.dp else 320.dp
                                Box(modifier = Modifier.width(listPaneWidth).fillMaxHeight()) {
                                    CoursesScreen(
                                        state = state,
                                        selectedCourseId = state.activeCourseDetail.course.frontEndIdTurma,
                                        onRefresh = viewModel::loadCourses,
                                        onReconnectOnline = viewModel::reconnectOnline,
                                        onOpenCourse = viewModel::openCourse,
                                        onOpenCourseSection = { course, section -> viewModel.openCourse(course, section) },
                                        onOpenSchedule = { showScheduleSheet = true },
                                        onOpenNotifications = {
                                            viewModel.refreshNotificationsInbox()
                                            showNotificationsSheet = true
                                        },
                                        onOpenActivitiesTab = { currentTab = BottomTab.ATIVIDADES },
                                        onOpenGlobalSearch = { showGlobalSearchSheet = true },
                                        onOpenStudentIdCard = { showStudentIdSheet = true },
                                        onToggleShowIntegralization = viewModel::setHomeShowIntegralization,
                                        onToggleShowClassNow = viewModel::setHomeShowClassNow,
                                        onToggleShowScheduleCard = viewModel::setHomeShowScheduleCard,
                                        onToggleShowHighlightsCard = viewModel::setHomeShowHighlightsCard,
                                        onOpenUpdate = viewModel::openUpdatePage,
                                        onDismissUpdate = viewModel::dismissUpdateBanner,
                                        loadImageBytes = viewModel::loadAuthenticatedImageBytes,
                                    )
                                }
                                VerticalDivider()
                                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                    val detail = state.activeCourseDetail
                                    CourseDetailScreen(
                                        detail = detail,
                                        busyFileKeys = state.busyFileKeys,
                                        snackbarMessage = state.snackbarMessage,
                                        showBackButton = false,
                                        onBack = viewModel::closeCourse,
                                        onSelectSection = viewModel::selectCourseSection,
                                        onOpenNews = viewModel::openNewsDetail,
                                        onDismissNews = viewModel::dismissNewsDetail,
                                        onOpenContent = viewModel::openContentDetail,
                                        onDismissContent = viewModel::dismissContentDetail,
                                        onOpenReferenceDetail = viewModel::openCourseReferenceDetail,
                                        onDismissReferenceDetail = viewModel::dismissCourseReferenceDetail,
                                        onOpenPoll = viewModel::openPollDetail,
                                        onDismissPoll = viewModel::dismissPollDetail,
                                        onVotePoll = viewModel::votePoll,
                                        onDownloadFile = viewModel::downloadCourseFile,
                                        onDownloadAllZip = viewModel::downloadAllCourseFilesZip,
                                        onDownloadAllOfflineMaterials = viewModel::downloadAllCurrentCourseMaterials,
                                        onDownloadAuthenticatedUrl = { url, name -> viewModel.downloadAuthenticatedUrl(url, name, previewOnly = false) },
                                        onPreviewAuthenticatedUrl = { url, name -> viewModel.downloadAuthenticatedUrl(url, name, previewOnly = true) },
                                        onPreviewLocalFile = viewModel::previewLocalUri,
                                        onOpenImage = viewModel::openImageViewer,
                                        onOpenTaskSubmission = viewModel::openTaskSubmissionDetail,
                                        onDismissTaskSubmission = viewModel::dismissTaskSubmissionDetail,
                                        onSubmitSigaaTask = viewModel::submitSigaaTask,
                                        onSubmitTaskImagesPdf = { task, comment, uris ->
                                            viewModel.submitTaskWithImagesPdf(task.id, comment, uris)
                                        },
                                        onOpenQuiz = viewModel::openCourseQuiz,
                                        onDismissQuiz = viewModel::closeCourseQuiz,
                                        onSubmitQuiz = viewModel::submitCourseQuiz,
                                        onImportExamToPlanner = { exam -> viewModel.importExamToPlanner(exam, detail.course) },
                                        onFilterTimeline = viewModel::filterTimeline,
                                        onSendDirectMessage = { to, subj, body -> viewModel.sendMailboxMessage(to, subj, body) },
                                        onShowMessage = viewModel::showMessage,
                                        loadImageBytes = viewModel::loadAuthenticatedImageBytes,
                                    )
                                }
                            } else {
                                Box(
                                    modifier = Modifier.weight(1f).fillMaxHeight(),
                                    contentAlignment = Alignment.TopCenter,
                                ) {
                                    AnimatedContent(
                                        targetState = currentTab,
                                        transitionSpec = {
                                            val dir = if (targetState.ordinal >= initialState.ordinal) 1 else -1
                                            (fadeIn(effectsFloat) + slideInHorizontally(spatialIntOffset) { it / 12 * dir }) togetherWith
                                                (fadeOut(effectsFloat) + slideOutHorizontally(spatialIntOffset) { -it / 16 * dir })
                                        },
                                        label = "MainTabTransition",
                                    ) { tab ->
                                        val constrainWidth = isExpandedScreen &&
                                            (tab == BottomTab.NOTAS || tab == BottomTab.ATIVIDADES || tab == BottomTab.PERFIL)
                                        Box(
                                            modifier = if (constrainWidth) {
                                                Modifier.fillMaxHeight().widthIn(max = 1200.dp).fillMaxWidth()
                                            } else {
                                                Modifier.fillMaxSize()
                                            },
                                        ) {
                                            when (tab) {
                                                BottomTab.TURMAS -> CoursesScreen(
                                                    state = state,
                                                    selectedCourseId = state.activeCourseDetail?.course?.frontEndIdTurma,
                                                    onRefresh = viewModel::loadCourses,
                                                    onReconnectOnline = viewModel::reconnectOnline,
                                                    onOpenCourse = viewModel::openCourse,
                                                    onOpenCourseSection = { course, section -> viewModel.openCourse(course, section) },
                                                    onOpenSchedule = { showScheduleSheet = true },
                                                    onOpenNotifications = {
                                                        viewModel.refreshNotificationsInbox()
                                                        showNotificationsSheet = true
                                                    },
                                                    onOpenActivitiesTab = { currentTab = BottomTab.ATIVIDADES },
                                                    onOpenGlobalSearch = { showGlobalSearchSheet = true },
                                                    onOpenStudentIdCard = { showStudentIdSheet = true },
                                                    onToggleShowIntegralization = viewModel::setHomeShowIntegralization,
                                                    onToggleShowClassNow = viewModel::setHomeShowClassNow,
                                                    onToggleShowScheduleCard = viewModel::setHomeShowScheduleCard,
                                                    onToggleShowHighlightsCard = viewModel::setHomeShowHighlightsCard,
                                                    onOpenUpdate = viewModel::openUpdatePage,
                                                    onDismissUpdate = viewModel::dismissUpdateBanner,
                                                    loadImageBytes = viewModel::loadAuthenticatedImageBytes,
                                                )
                                                BottomTab.NOTAS -> GradesScreen(
                                                    state = state,
                                                    onRefresh = viewModel::loadGradesReport,
                                                    onOpenIndices = {
                                                        viewModel.loadDetailedIndices()
                                                        showIndicesSheet = true
                                                    },
                                                    onOpenCourseByCode = viewModel::openCourseByCode,
                                                )
                                                BottomTab.ATIVIDADES -> ActivitiesHubScreen(
                                                    state = state,
                                                    onRefreshSigaaFeed = { viewModel.syncCurrentCoursesFeed() },
                                                    onOpenCourseActivity = { course ->
                                                        viewModel.openCourse(course, CourseSection.ATIVIDADES)
                                                    },
                                                    onOpenCourseByCode = viewModel::openCourseByCode,
                                                    onToggleCompleted = viewModel::togglePostCompleted,
                                                    onDeletePost = viewModel::deletePost,
                                                    onShowMessage = viewModel::showMessage,
                                                )
                                            BottomTab.PORTAL -> PortalModulesScreen(
                                                state = state,
                                                sessionCookieHeader = viewModel.getSessionCookieHeader(),
                                                onLoadMailboxPage = viewModel::loadMailboxPage,
                                                onOpenMail = viewModel::openMailboxMessage,
                                                onDismissMail = viewModel::dismissMailboxMessage,
                                                onSendMail = viewModel::sendMailboxMessage,
                                                onMarkAllMailRead = viewModel::markAllMailboxRead,
                                                onDeleteMail = viewModel::deleteMailboxMessage,
                                                onDeleteMailSelection = viewModel::deleteMailboxMessages,
                                                onEmptyTrash = viewModel::emptyMailboxTrash,
                                                onPreviewMailAttachment = { msg -> viewModel.downloadMailboxAttachment(msg, previewOnly = true) },
                                                onDownloadMailAttachment = { msg -> viewModel.downloadMailboxAttachment(msg, previewOnly = false) },
                                                onLoadInstitutionalEvaluations = viewModel::loadInstitutionalEvaluations,
                                                onPreloadInstitutionalEvaluations = viewModel::preloadInstitutionalEvaluationsSilently,
                                                onOpenInstitutionalEvaluation = viewModel::openInstitutionalEvaluation,
                                                onDismissEvaluationForm = viewModel::dismissInstitutionalEvaluationForm,
                                                onSubmitEvaluationForm = viewModel::submitInstitutionalEvaluation,
                                                onLoadRuSipacSummary = viewModel::loadRuSipacSummary,
                                                onLoadCalendars = viewModel::loadAcademicCalendars,
                                                onSelectCalendar = viewModel::selectAcademicCalendar,
                                                onImportCalendarEvent = viewModel::importCalendarEventToPlanner,
                                                onLoadLibraryLoans = viewModel::loadLibraryLoans,
                                                onRenewLibraryLoans = viewModel::renewLibraryLoans,
                                                onSearchLibrary = viewModel::searchLibraryCatalog,
                                                onOpenLibraryBookCopies = viewModel::openLibraryBookCopies,
                                                onDismissLibraryBookCopies = viewModel::dismissLibraryBookCopies,
                                                onPreviewLocalFile = viewModel::previewLocalUri,
                                                onLoadEnrollmentAndMatrix = viewModel::loadEnrollmentOnlineAndMatrix,
                                                onSubmitEnrollmentOnline = viewModel::submitEnrollmentOnline,
                                                onSearchComponents = viewModel::searchCurricularComponents,
                                                onLoadComplementaryActivities = viewModel::loadComplementaryActivities,
                                                onChangeComplementaryGoalHours = viewModel::setComplementaryGoalHours,
                                                onLoadComplementaryFormSpec = viewModel::loadComplementaryActivityFormSpec,
                                                onOpenComplementaryDetail = viewModel::openComplementaryActivityDetail,
                                                onDismissComplementaryDetail = viewModel::dismissComplementaryActivityDetail,
                                                onPreviewComplementaryCert = { id -> viewModel.downloadComplementaryActivityCertificate(id, previewOnly = true) },
                                                onDownloadComplementaryCert = { id -> viewModel.downloadComplementaryActivityCertificate(id, previewOnly = false) },
                                                onRegisterComplementaryActivity = viewModel::registerComplementaryActivity,
                                                onLoadOpportunitiesAndExtras = viewModel::loadOpportunitiesAndExtras,
                                                onLoadBonds = viewModel::loadAvailableBonds,
                                                onSwitchBond = viewModel::switchBond,
                                                onOpenCourseByCode = viewModel::openCourseByCode,
                                                onOpenWebView = viewModel::openWebView,
                                                onOpenDocuments = { showDocumentsSheet = true },
                                                onOpenIndices = {
                                                    viewModel.loadDetailedIndices()
                                                    showIndicesSheet = true
                                                },
                                                onCacheRuCard = viewModel::saveRuCardCache,
                                                onCacheRuMenu = viewModel::saveRuMenuCache,
                                                onLoadSaeReport = viewModel::loadSaeAssistanceReport,
                                                onLoadResearchReport = viewModel::loadResearchReport,
                                                onLoadExtensionReport = viewModel::loadExtensionReport,
                                                onLoadMonitoringReport = viewModel::loadMonitoringReport,
                                                onLoadAssociatedActionsReport = viewModel::loadAssociatedActionsReport,
                                                onLoadInternshipsReport = viewModel::loadInternshipsReport,
                                                onLoadLibraryExtraReport = viewModel::loadLibraryExtraReport,
                                                onDownloadLibraryClearancePdf = viewModel::downloadLibraryClearancePdf,
                                                onDownloadPriorityStudentCertificatePdf = viewModel::downloadPriorityStudentCertificatePdf,
                                                onConsumePendingPortalModule = viewModel::consumePendingPortalModule,
                                            )
                                            BottomTab.PERFIL -> ProfileScreen(
                                                state = state,
                                                onToggleDynamicColor = viewModel::setDynamicColor,
                                                onSelectSigaaColor = viewModel::selectSigaaThemeColor,
                                                onSelectThemeMode = viewModel::setThemeMode,
                                                onStartQuickPhotoUpdate = viewModel::startQuickPhotoUpdate,
                                                onDismissQuickPhotoUpdate = viewModel::dismissQuickPhotoUpdate,
                                                onConfirmQuickPhotoUpload = viewModel::confirmQuickPhotoUpload,
                                                onOpenEditProfile = { viewModel.openEditProfile() },
                                                onDismissEditProfile = viewModel::dismissEditProfile,
                                                onSaveEditProfile = viewModel::saveStudentProfile,
                                                onOpenPersonalData = viewModel::openPersonalData,
                                                onDismissPersonalData = viewModel::dismissPersonalData,
                                                onSavePersonalData = viewModel::savePersonalData,
                                                onOpenChangePassword = {
                                                    viewModel.openWebView("Alterar Senha no SIGAA", "/sigaa/alterar_dados.jsf")
                                                },
                                                onToggleNotifications = viewModel::setNotificationsEnabled,
                                                onSelectSyncInterval = viewModel::setSyncIntervalMinutes,
                                                onToggleNotifyTasks = viewModel::setNotifyTasks,
                                                onToggleNotifyGrades = viewModel::setNotifyGrades,
                                                onToggleNotifyNews = viewModel::setNotifyNewsAndFiles,
                                                onToggleNotifyNextClass = viewModel::setNotifyNextClass,
                                                onToggleNotifyMessages = viewModel::setNotifyMessages,
                                                onToggleQuietHours = { viewModel.setQuietHours(it) },
                                                onToggleSyncWifiOnly = viewModel::setSyncOnlyOnWifi,
                                                onToggleSyncBatterySaver = viewModel::setSyncRespectBatterySaver,
                                                onToggleAdaptiveSync = viewModel::setAdaptiveSyncEnabled,
                                                onSelectDeadlineLeadHours = viewModel::setDeadlineLeadHours,
                                                onCheckNow = viewModel::triggerInstantSyncCheck,
                                                onSendTestNotification = viewModel::sendTestNotification,
                                                onOpenStudentIdCard = { showStudentIdSheet = true },
                                                onOpenOfflineDownloads = { showOfflineStudySheet = true },
                                                onOpenDocuments = { showDocumentsSheet = true },
                                                onOpenIndices = {
                                                    viewModel.loadDetailedIndices()
                                                    showIndicesSheet = true
                                                },
                                                onOpenNotifications = {
                                                    viewModel.refreshNotificationsInbox()
                                                    showNotificationsSheet = true
                                                },
                                                onClearOfflineCache = viewModel::clearOfflineCache,
                                                onRefreshStorageUsage = viewModel::refreshStorageUsage,
                                                onClearOfflinePdfsOnly = viewModel::clearOfflinePdfsOnly,
                                                onClearAvatarCacheOnly = viewModel::clearAvatarCacheOnly,
                                                onClearJsonCacheOnly = viewModel::clearJsonCacheOnly,
                                                onCheckServicesHealth = viewModel::checkServicesHealth,
                                                onExportPreferencesBackup = viewModel::exportPreferencesBackup,
                                                onImportPreferencesBackup = viewModel::importPreferencesBackup,
                                                onToggleTelemetryEnabled = viewModel::setTelemetryEnabled,
                                                onDisableAndDeleteTelemetry = viewModel::disableAndDeleteTelemetryData,
                                                onLogout = viewModel::logout,
                                                loadImageBytes = viewModel::loadAuthenticatedImageBytes,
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

    // Modal de envio rápido de arquivo compartilhado via ACTION_SEND (WhatsApp, Galeria, Drive)
    if (state.isLoggedIn) {
        state.incomingSharedFile?.let { shared ->
            IncomingSharedFileSheet(
                sharedFile = shared,
                currentCourses = state.courses.filter { it.isCurrent },
                complementaryFormSpec = state.portalServices.complementaryFormSpec,
                isLoadingComplementaryForm = state.portalServices.isLoadingComplementaryForm,
                onLoadComplementaryFormSpec = viewModel::loadComplementaryActivityFormSpec,
                onLoadTasks = viewModel::loadTasksForSharedPicker,
                onSubmitToTask = viewModel::submitSharedFileToCourseTask,
                onSubmitAsComplementary = viewModel::submitSharedFileAsComplementary,
                onDismiss = viewModel::dismissIncomingSharedFile,
            )
        }
    }

    // Visualizador Interno Nativo de PDF (com Zoom + Botão Baixar explícito)
    state.openedPdf?.let { pdf ->
        InternalPdfViewerSheet(
            file = pdf.file,
            title = pdf.title,
            isSaving = "pdf_save" in state.busyFileKeys,
            onSaveToDownloads = viewModel::saveOpenedPdfToPublicDownloads,
            onOpenExternal = viewModel::openOpenedPdfExternally,
            onDismiss = viewModel::dismissInternalPdfViewer,
        )
    }

    // Visualizador Interno Nativo de Imagens / Gráficos (com Zoom por pinça + Botão Baixar)
    state.openedImage?.let { img ->
        InternalImageViewerSheet(
            title = img.title,
            imageBytes = img.bytes,
            isSaving = "img_save" in state.busyFileKeys,
            onSaveToDownloads = viewModel::saveOpenedImageToDownloads,
            onDismiss = viewModel::dismissImageViewer,
        )
    }

    // WebView Autenticada (Matrícula Oficial, RU/SIPAC, Biblioteca Digital, Alterar Senha)
    state.openedWebView?.let { web ->
        AuthenticatedWebViewSheet(
            title = web.title,
            url = web.url,
            sessionCookieHeader = web.cookieHeader,
            onDismiss = viewModel::dismissWebView,
        )
    }

    if (showScheduleSheet) {
        WeeklyScheduleSheet(
            courses = state.courses,
            onOpenCourse = viewModel::openCourse,
            onExportIcs = viewModel::exportScheduleToCalendarIcs,
            onSharePng = viewModel::shareScheduleAsPng,
            onDismiss = { showScheduleSheet = false },
        )
    }

    if (showStudentIdSheet) {
        StudentIdCardSheet(
            state = state,
            sessionCookieHeader = viewModel.getSessionCookieHeader(),
            loadAuthenticatedImage = viewModel::loadAuthenticatedImageBytes,
            onCacheRuCard = viewModel::saveRuCardCache,
            onOpenRuModule = {
                viewModel.handleDeepLink(DeepLinkEvent(tabName = "PORTAL", portalModuleName = "RU_UNIR"))
            },
            onDismiss = { showStudentIdSheet = false },
        )
    }

    if (showGlobalSearchSheet) {
        GlobalSearchSheet(
            search = viewModel::searchGlobal,
            recentSearches = state.recentGlobalSearches,
            onRecordSearch = viewModel::recordRecentGlobalSearch,
            onRemoveRecentSearch = viewModel::removeRecentGlobalSearch,
            onClearRecentSearches = viewModel::clearRecentGlobalSearches,
            onSelectResult = { res ->
                when {
                    res.offlineFilePath != null -> {
                        state.offlineDownloads.firstOrNull { it.localPath == res.offlineFilePath }?.let {
                            viewModel.openOfflineDownload(it)
                        }
                    }
                    res.openMailbox -> {
                        viewModel.handleDeepLink(DeepLinkEvent(tabName = "PORTAL", portalModuleName = "CAIXA_POSTAL"))
                    }
                    !res.courseId.isNullOrBlank() -> {
                        viewModel.handleDeepLink(
                            DeepLinkEvent(
                                courseId = res.courseId,
                                sectionName = res.courseSection?.name ?: CourseSection.PRINCIPAL.name,
                            )
                        )
                    }
                }
            },
            onDismiss = { showGlobalSearchSheet = false },
        )
    }

    if (showOfflineStudySheet) {
        OfflineStudyManagerSheet(
            downloads = state.offlineDownloads,
            onOpenFile = viewModel::openOfflineDownload,
            onShareFile = viewModel::shareOfflineDownload,
            onDeleteFile = viewModel::deleteOfflineDownload,
            onClearAll = viewModel::clearAllOfflineDownloads,
            onDismiss = { showOfflineStudySheet = false },
        )
    }

    if (showDocumentsSheet) {
        OfficialDocumentsSheet(
            isDownloading = state.isDownloadingDocument,
            isOfflineMode = state.isOfflineMode,
            cachedDocs = state.cachedOfficialDocs,
            onOpenCachedDocument = viewModel::openCachedOfficialDocument,
            onDownloadHistory = viewModel::downloadAcademicTranscriptPdf,
            onDownloadEnrollmentCert = viewModel::downloadEnrollmentCertificatePdf,
            onDownloadEnrollmentProof = viewModel::downloadEnrollmentProof,
            onDismiss = { showDocumentsSheet = false },
        )
    }

    if (showIndicesSheet) {
        DetailedIndicesSheet(
            report = state.detailedIndices,
            isLoading = state.isLoadingIndices,
            onRefresh = { viewModel.loadDetailedIndices(forceRefresh = true) },
            onOpenImage = viewModel::openImageViewer,
            onDismiss = { showIndicesSheet = false },
        )
    }

    if (showNotificationsSheet) {
        NotificationsInboxSheet(
            notifications = state.notifications,
            onCheckNow = viewModel::triggerInstantSyncCheck,
            onSendTest = viewModel::sendTestNotification,
            onMarkAllRead = viewModel::markAllNotificationsRead,
            onClearAll = viewModel::clearNotifications,
            onClickNotification = { notif ->
                if (notif.category == br.unir.sigaa.app.notifications.SigaaAlertCategory.ATUALIZACAO) {
                    viewModel.openUpdatePage(state.availableUpdate?.targetOpenUrl.orEmpty())
                } else {
                    viewModel.handleDeepLink(
                        DeepLinkEvent(
                            courseId = notif.deepLinkCourseId,
                            sectionName = notif.deepLinkSection,
                            tabName = notif.deepLinkTab,
                            portalModuleName = notif.deepLinkPortalModule,
                        )
                    )
                }
            },
            onDismiss = { showNotificationsSheet = false },
        )
    }
}

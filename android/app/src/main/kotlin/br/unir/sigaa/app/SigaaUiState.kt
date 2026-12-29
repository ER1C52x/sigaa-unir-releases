package br.unir.sigaa.app

import br.unir.sigaa.app.data.AcademicPost
import br.unir.sigaa.app.data.ThemeMode
import br.unir.sigaa.app.notifications.SigaaNotificationItem
import br.unir.sigaa.sdk.*
import java.io.File

enum class CourseSection(val label: String) {
    PRINCIPAL("Principal"),
    NOTICIAS("Notícias"),
    NOTAS("Notas"),
    FREQUENCIA("Frequência"),
    MATERIAIS("Materiais"),
    ATIVIDADES("Atividades"),
    FORUNS("Fóruns"),
    PLANO_CURSO("Plano de Curso"),
    PROGRAMA("Programa"),
    GRUPO("Grupo"),
    PARTICIPANTES("Participantes"),
    ESTATISTICAS("Estatísticas"),
}

data class CourseDetailUiState(
    val course: CourseSummary,
    val selectedSection: CourseSection = CourseSection.PRINCIPAL,
    val isLoading: Boolean = false,
    val error: String? = null,
    val home: CourseHome? = null,
    val participants: CourseParticipants? = null,
    val news: List<CourseNewsItem>? = null,
    val openedNews: CourseNewsDetail? = null,
    val attendance: CourseAttendance? = null,
    val grades: CourseGrades? = null,
    val syllabus: CourseSyllabus? = null,
    val program: CourseProgramInfo? = null,
    val group: CourseGroupInfo? = null,
    val forums: List<CourseForum>? = null,
    val contents: List<CourseContentItem>? = null,
    val openedContent: CourseContentDetail? = null,
    val references: List<CourseReference>? = null,
    val openedReferenceDetail: CourseReferenceDetail? = null,
    val isLoadingReferenceDetail: Boolean = false,
    val videos: List<CourseVideo>? = null,
    val files: CourseFilesResult? = null,
    val exams: List<CourseExam>? = null,
    val polls: List<CoursePoll>? = null,
    val openedPoll: PollDetail? = null,
    val tasks: List<CourseTask>? = null,
    val quizzes: List<CourseQuiz>? = null,
    val openedQuiz: CourseQuizDetail? = null,
    val isLoadingQuiz: Boolean = false,
    val isSubmittingQuiz: Boolean = false,
    val openedTaskSubmission: TaskSubmissionDetail? = null,
    val statistics: CourseStatistics? = null,
    val timeline: List<TimelineEvent>? = null,
    val timelineStartDate: String = "01/08/2026",
    val timelineEndDate: String = "31/12/2026",
    val actionStatusMessage: String? = null,
    val isSubmittingTask: Boolean = false,
    val isDownloadingAllMaterials: Boolean = false,
    val liveFetchedSections: Set<CourseSection> = emptySet(),
)

data class MailboxChatBubble(
    val summary: MailboxMessageSummary,
    val subject: String,
    val body: String?,
    val senderDisplayName: String,
    val date: String,
    val isFromMe: Boolean,
    val attachmentName: String? = null,
    val isLoadingBody: Boolean = false,
)

data class MailboxChatThread(
    val threadKey: String = "",
    val peerLogin: String,
    val peerDisplayName: String,
    val messages: List<MailboxChatBubble>,
    val isLoading: Boolean = false,
    val isSending: Boolean = false,
)

data class PortalServicesUiState(
    val isLoading: Boolean = false,
    val isActionBusy: Boolean = false,
    val error: String? = null,
    val mailbox: List<MailboxMessageSummary> = emptyList(),
    val mailboxSent: List<MailboxMessageSummary> = emptyList(),
    val mailboxFolder: MailboxFolder = MailboxFolder.INBOX,
    val mailboxPage: Int = 0,
    val mailboxTotalPages: Int = 1,
    val openedMail: MailboxMessageDetail? = null,
    val openedMailSummary: MailboxMessageSummary? = null,
    val openedChatThread: MailboxChatThread? = null,
    val calendars: List<CalendarSummary> = emptyList(),
    val activeCalendar: AcademicCalendarDetail? = null,
    val libraryLoans: List<LibraryLoanItem> = emptyList(),
    val libraryBranches: List<LibraryBranchOption> = emptyList(),
    val librarySearchResults: List<LibrarySearchResult> = emptyList(),
    val hasSearchedLibrary: Boolean = false,
    val isSearchingLibrary: Boolean = false,
    val openedLibraryBook: LibrarySearchResult? = null,
    val openedLibraryBookCopies: List<LibraryBookCopy> = emptyList(),
    val isLoadingLibraryBookCopies: Boolean = false,
    val enrollmentReceipt: EnrollmentReceipt? = null,
    val enrollmentOnline: EnrollmentOnlineState? = null,
    val isLoadingEnrollment: Boolean = false,
    val curriculumStructure: CurriculumStructureReport? = null,
    val complementaryActivities: ComplementaryActivitySummary? = null,
    val complementaryFormSpec: ComplementaryActivityFormSpec? = null,
    val isLoadingComplementaryForm: Boolean = false,
    val openedComplementaryDetail: ComplementaryActivityDetail? = null,
    val isLoadingComplementaryDetail: Boolean = false,
    val complementarySubmitSuccessNonce: Int = 0,
    val saeReport: SaeAssistanceReport? = null,
    val researchReport: PortalSectionReport? = null,
    val extensionReport: PortalSectionReport? = null,
    val monitoringReport: PortalSectionReport? = null,
    val associatedActionsReport: PortalSectionReport? = null,
    val internshipsReport: PortalSectionReport? = null,
    val libraryExtraReport: PortalSectionReport? = null,
    val opportunities: List<PortalOpportunityItem> = emptyList(),
    val componentResults: List<ComponentSearchResult> = emptyList(),
    val portalForumTopics: List<ForumTopicItem> = emptyList(),
    val institutionalEvalStatus: String = "",
    val evaluationHub: InstitutionalEvaluationHub? = null,
    val openedEvaluationForm: InstitutionalEvaluationFormDetail? = null,
    val isOpeningEvaluation: Boolean = false,
    val isSubmittingEvaluation: Boolean = false,
    val ruSipacStatus: String = "",
    val ruCardBalance: RuCardBalanceReport? = null,
    val isLoadingRuSipac: Boolean = false,
    val bonds: List<StudentBond> = emptyList(),
)

data class OpenedPdfState(
    val file: File,
    val title: String,
    val mimeType: String = "application/pdf",
)

data class OpenedImageState(
    val title: String,
    val fileName: String,
    val bytes: ByteArray,
    val mimeType: String = "image/png",
)

data class OpenedWebViewState(
    val title: String,
    val url: String,
    val cookieHeader: String,
)

data class SigaaActivityFeedItem(
    val id: String,
    val course: CourseSummary,
    val title: String,
    val kind: String, // "Tarefa", "Prova", "Questionário"
    val dateLabel: String,
    val countdownLabel: String,
    val isUrgent: Boolean = false,
    val isCompleted: Boolean = false,
    val canSubmitDirectly: Boolean = false,
)

data class RecentCourseNewsItem(
    val course: CourseSummary,
    val news: CourseNewsItem,
)

data class DeepLinkEvent(
    val courseId: String? = null,
    val sectionName: String? = null,
    val tabName: String? = null,
    val portalModuleName: String? = null,
    val shortcutAction: String? = null,
)

data class StorageUsageSummary(
    val offlinePdfsBytes: Long = 0L,
    val avatarsBytes: Long = 0L,
    val cacheJsonBytes: Long = 0L,
) {
    val totalBytes: Long get() = offlinePdfsBytes + avatarsBytes + cacheJsonBytes
}

data class ServiceHealthStatus(
    val isChecking: Boolean = false,
    val hasDeviceInternet: Boolean = true,
    val sigaaOnline: Boolean? = null,
    val sigaaLatencyMs: Long = -1L,
    val ruOnline: Boolean? = null,
    val ruLatencyMs: Long = -1L,
    val checkedAtMillis: Long = 0L,
)

data class IncomingSharedFile(
    val uriString: String,
    val displayName: String,
    val mimeType: String,
)

data class MainUiState(
    val isLoggedIn: Boolean = false,
    val isOfflineMode: Boolean = false,
    val isServerSlowOrDown: Boolean = false,
    val lastSyncedMillis: Long = 0L,
    val isLoggingIn: Boolean = false,
    val isAutoLoggingIn: Boolean = false,
    val isSyncingBackground: Boolean = false,
    val sessionExpiringMinutes: Int? = null,
    val isRenewingSession: Boolean = false,
    val loginError: String? = null,
    val savedUsername: String = "",
    val savedPassword: String = "",
    val rememberCredentials: Boolean = true,
    val useDynamicColor: Boolean = false,
    val sigaaThemeId: Int = 9,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val photoReloadNonce: Int = 0,

    // Personalização da Tela Inicial (Turmas)
    val homeShowIntegralization: Boolean = true,
    val homeShowClassNow: Boolean = true,
    val homeShowScheduleCard: Boolean = true,
    val homeShowHighlightsCard: Boolean = true,

    // Notificações e Sincronização WorkManager
    val notificationsEnabled: Boolean = true,
    val syncIntervalMinutes: Long = 60L,
    val notifyTasks: Boolean = true,
    val notifyGrades: Boolean = true,
    val notifyNewsAndFiles: Boolean = true,
    val notifyNextClass: Boolean = true,
    val notifyMessages: Boolean = true,
    val deadlineLeadHours: Int = 24,
    val quietHoursEnabled: Boolean = true,
    val quietStartHour: Int = 22,
    val quietEndHour: Int = 7,
    val syncOnlyOnWifi: Boolean = false,
    val syncRespectBatterySaver: Boolean = true,
    val adaptiveSyncEnabled: Boolean = true,
    val telemetryEnabled: Boolean = true,
    val isDeletingTelemetry: Boolean = false,
    val notifications: List<SigaaNotificationItem> = emptyList(),

    val profile: StudentProfile? = null,
    val editProfileForm: StudentProfileForm? = null,
    val pendingProfilePhotoUri: String? = null,
    val isLoadingProfileForm: Boolean = false,
    val isSavingProfile: Boolean = false,
    val quickPhotoBytes: ByteArray? = null,
    val quickPhotoForm: StudentProfileForm? = null,
    val suggestedChallengeValue: String = "",
    val isLoadingQuickPhotoForm: Boolean = false,
    val isSavingQuickPhoto: Boolean = false,
    val personalDataForm: PersonalDataForm? = null,
    val isLoadingPersonalData: Boolean = false,
    val isSavingPersonalData: Boolean = false,

    val storageUsage: StorageUsageSummary = StorageUsageSummary(),
    val serviceHealth: ServiceHealthStatus = ServiceHealthStatus(),
    val incomingSharedFile: IncomingSharedFile? = null,
    val availableUpdate: br.unir.sigaa.app.data.AppUpdateInfo? = null,
    val complementaryGoalHours: Int = 200,
    val recentGlobalSearches: List<String> = emptyList(),
    val cachedOfficialDocs: Map<String, br.unir.sigaa.app.data.CachedOfficialDocumentInfo> = emptyMap(),
    val dismissedUpdateVersionCode: Int = 0,

    val courses: List<CourseSummary> = emptyList(),
    val isLoadingCourses: Boolean = false,
    val coursesError: String? = null,

    // Feed real sincronizado das disciplinas atuais (Itens 1.2 & 2.3)
    val sigaaActivitiesFeed: List<SigaaActivityFeedItem> = emptyList(),
    val recentCourseNews: List<RecentCourseNewsItem> = emptyList(),
    val isSyncingActivitiesFeed: Boolean = false,

    val gradesReport: GradesReport? = null,
    val isLoadingGrades: Boolean = false,
    val gradesError: String? = null,

    val detailedIndices: DetailedIndicesReport? = null,
    val isLoadingIndices: Boolean = false,
    val isDownloadingDocument: Boolean = false,
    val isUploadingPhoto: Boolean = false,
    val busyFileKeys: Set<String> = emptySet(),

    val offlineDownloads: List<br.unir.sigaa.app.data.OfflineDownloadedEntry> = emptyList(),
    val cachedRuQrDataUrl: String = "",
    val cachedRuCardMeta: String = "",
    val cachedRuMenuJson: String = "",
    val cachedRuMenuSavedAtMillis: Long = 0L,

    val portalServices: PortalServicesUiState = PortalServicesUiState(),
    val customPosts: List<AcademicPost> = emptyList(),
    val activeCourseDetail: CourseDetailUiState? = null,
    val openedPdf: OpenedPdfState? = null,
    val openedImage: OpenedImageState? = null,
    val openedWebView: OpenedWebViewState? = null,
    val lastDownloadedFile: OpenedPdfState? = null,
    val pendingTabNavigation: String? = null,
    val pendingPortalModule: String? = null,
    val pendingShortcutAction: String? = null,
    val snackbarMessage: String? = null,
    val snackbarUndoActionLabel: String? = null,
) {
    val unreadNotificationsCount: Int
        get() = notifications.count { !it.isRead }
    val hasOfflineSnapshot: Boolean
        get() = profile != null && courses.isNotEmpty()
}


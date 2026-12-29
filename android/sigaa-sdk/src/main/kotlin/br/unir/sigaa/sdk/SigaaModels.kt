package br.unir.sigaa.sdk

import kotlinx.serialization.Serializable

@Serializable
data class StudentProfile(
    val name: String,
    val registration: String,
    val course: String,
    val currentSemester: String,
    val photoUrl: String? = null,
    val sigaaThemeId: Int? = null,
    val indices: Map<String, String> = emptyMap(),
    val pendingMandatoryHours: Int? = null,
    val pendingElectiveHours: Int? = null,
    val totalCurriculumHours: Int? = null,
    val completionPercent: Int? = null,
)

@Serializable
data class StudentProfileForm(
    val photoUrl: String? = null,
    val personalDescription: String = "",
    val areasOfInterest: String = "",
    val lattesUrl: String = "",
    val signature: String = "",
    val challengeType: String = "",
    val challengeLabel: String = "",
    val challengeFieldName: String = "",
)

@Serializable
data class CourseSummary(
    val code: String,
    val name: String,
    val period: String,
    val classNumber: String = "01",
    val workloadHours: String = "",
    val location: String = "",
    val schedule: String = "",
    val frontEndIdTurma: String,
    val isCurrent: Boolean = false,
)

@Serializable
data class SemesterGrades(
    val period: String,
    val entries: List<GradeReportEntry>,
)

@Serializable
data class GradeReportEntry(
    val code: String,
    val discipline: String,
    val unit1: String,
    val unit2: String,
    val unit3: String,
    val recovery: String,
    val result: String,
    val absences: Int,
    val status: String,
)

@Serializable
data class GradesReport(
    val studentLabel: String,
    val course: String,
    val issuedAt: String,
    val semesters: List<SemesterGrades>,
)

@Serializable
data class LessonItem(
    val title: String,
    val type: LessonItemType,
    val fileId: String? = null,
    val actionKey: String? = null,
    val externalUrl: String? = null,
)

@Serializable
enum class LessonItemType {
    FILE,
    TASK,
    LINK,
    VIDEO,
    QUIZ,
    CONTENT,
    OTHER,
}

@Serializable
data class LessonTopic(
    val title: String,
    val periodLabel: String,
    val description: String,
    val items: List<LessonItem>,
)

@Serializable
data class CourseHome(
    val courseTitle: String,
    val topics: List<LessonTopic>,
    val latestNewsTitle: String? = null,
    val latestNewsDate: String? = null,
    val upcomingActivities: List<String> = emptyList(),
    val upcomingExams: List<String> = emptyList(),
)

@Serializable
data class ParticipantTeacher(
    val name: String,
    val department: String,
    val educationLevel: String,
    val photoUrl: String? = null,
    val isOnline: Boolean = false,
    val publicProfileUrl: String? = null,
    val login: String? = null,
)

@Serializable
data class ParticipantStudent(
    val name: String,
    val course: String,
    val registration: String,
    val username: String? = null,
    val email: String? = null,
    val photoUrl: String? = null,
    val isOnline: Boolean = false,
)

@Serializable
data class CourseParticipants(
    val teachers: List<ParticipantTeacher>,
    val students: List<ParticipantStudent>,
)

@Serializable
data class CourseNewsItem(
    val id: String,
    val title: String,
    val date: String,
    val actionKey: String,
)

@Serializable
data class CourseNewsDetail(
    val id: String,
    val title: String,
    val dateTime: String,
    val contentText: String,
    val contentHtml: String,
)

@Serializable
data class AttendanceRecord(
    val date: String,
    val status: String,
    val absences: Int,
    val isExtraClass: Boolean = false,
)

@Serializable
data class CourseAttendance(
    val records: List<AttendanceRecord>,
    val registeredPresences: Int,
    val classesWithAttendance: Int,
    val percentByRegisteredClasses: Int,
    val classesDefinedByWorkload: Int,
    val percentByWorkload: Int,
    val rulesText: String = "",
)

@Serializable
data class SubEvaluation(
    val id: String,
    val abbreviation: String,
    val denomination: String,
    val weight: String,
    val maxGrade: String,
    val grade: String,
)

@Serializable
data class CourseGrades(
    val courseHeader: String,
    val registration: String,
    val studentName: String,
    val unitLabels: List<String>,
    val unitGrades: List<String>,
    val unitCalculationTypes: Map<Int, String> = emptyMap(),
    val subEvaluations: List<SubEvaluation> = emptyList(),
    val recovery: String,
    val result: String,
    val absences: Int,
    val status: String,
)

@Serializable
data class CourseContentItem(
    val id: String,
    val title: String,
    val date: String,
    val topic: String,
    val actionKey: String,
)

@Serializable
data class CourseReference(
    val id: String,
    val name: String,
    val type: String,
    val url: String?,
    val topic: String,
    val actionKey: String,
)

@Serializable
data class CourseReferenceDetail(
    val id: String,
    val description: String,
    val type: String,
    val url: String? = null,
    val details: String = "",
    val bookAuthor: String = "",
    val bookTitle: String = "",
    val bookEdition: String = "",
    val bookYear: String = "",
    val bookQuantity: String = "",
    val copies: List<LibraryBookCopy> = emptyList(),
)

@Serializable
data class CourseVideo(
    val id: String,
    val title: String,
    val description: String,
    val topic: String,
    val url: String? = null,
)

@Serializable
data class CourseFile(
    val id: String,
    val title: String,
    val description: String,
    val topic: String,
    val actionKey: String,
)

@Serializable
data class CourseFilesResult(
    val files: List<CourseFile>,
    val downloadAllActionKey: String? = null,
)

@Serializable
data class DownloadedFile(
    val fileName: String,
    val mimeType: String,
    val bytes: ByteArray,
)

@Serializable
data class CourseExam(
    val id: String,
    val date: String,
    val time: String,
    val description: String,
    val actionKey: String,
)

@Serializable
data class CoursePoll(
    val id: String,
    val question: String,
    val deadline: String,
    val isOpen: Boolean,
    val actionKey: String? = null,
)

@Serializable
data class CourseTask(
    val id: String,
    val title: String,
    val description: String,
    val deliveryPeriod: String,
    val hasGrade: Boolean,
    val submissionsCount: Int,
    val isGraded: Boolean,
    val canSubmit: Boolean,
    val submitActionKey: String? = null,
    val canViewSubmission: Boolean,
    val viewActionKey: String? = null,
    val isGroupTask: Boolean = false,
)

@Serializable
data class TaskSubmissionDetail(
    val taskId: String,
    val submittedFileName: String? = null,
    val submittedFileUrl: String? = null,
    val studentComment: String = "",
    val correctionGrade: String? = null,
    val correctionComment: String = "",
)

@Serializable
data class TaskSubmitResult(
    val success: Boolean,
    val message: String,
)

@Serializable
data class CourseQuiz(
    val id: String,
    val title: String,
    val period: String,
    val status: String,
    val actionKey: String? = null,
)

@Serializable
data class CourseForum(
    val id: String,
    val title: String,
    val description: String,
    val topicsCount: Int,
    val actionKey: String? = null,
)

@Serializable
data class CourseStatistics(
    val chartImageUrl: String?,
    val chartPngBytes: ByteArray? = null,
)

@Serializable
data class TimelineEvent(
    val author: String,
    val authorPhotoUrl: String? = null,
    val actionLabel: String,
    val title: String,
    val dateTime: String,
    val content: String,
)

@Serializable
data class ForumPostResult(
    val success: Boolean,
    val message: String,
)

@Serializable
data class AcademicIndexDetail(
    val acronym: String,
    val name: String,
    val value: String,
    val description: String = "",
)

@Serializable
data class DetailedIndicesReport(
    val indices: List<AcademicIndexDetail>,
    val chartImagesPng: List<ByteArray> = emptyList(),
)

@Serializable
data class SyllabusScheduleRow(
    val startDate: String,
    val endDate: String,
    val description: String,
)

@Serializable
data class SyllabusExamRow(
    val date: String,
    val description: String,
)

@Serializable
data class CourseSyllabus(
    val methodology: String,
    val program: String,
    val schedule: List<SyllabusScheduleRow>,
    val exams: List<SyllabusExamRow>,
)

@Serializable
data class ScheduleSlot(
    val dayOfWeek: Int,
    val dayName: String,
    val shift: String,
    val rawCode: String,
    val timeRange: String,
    val courseCode: String,
    val courseName: String,
    val location: String = "",
    val frontEndIdTurma: String = "",
)

@Serializable
data class CourseGroupInfo(
    val groupName: String,
    val members: List<String>,
    val emptyMessage: String = "",
)

@Serializable
data class CourseProgramInfo(
    val componentName: String,
    val workload: String,
    val responsibleUnit: String,
    val componentType: String,
    val syllabusEmenta: String,
    val objectives: String = "",
    val content: String = "",
    val references: String = "",
)

@Serializable
data class CourseContentDetail(
    val id: String,
    val title: String,
    val bodyText: String,
    val bodyHtml: String = "",
)

@Serializable
data class ForumTopicItem(
    val id: String,
    val title: String,
    val author: String,
    val date: String,
    val repliesCount: Int = 0,
    val bodyPreview: String = "",
)

@Serializable
data class PollOptionItem(
    val id: String,
    val label: String,
    val votes: Int = 0,
    val percent: String = "",
)

@Serializable
data class PollDetail(
    val pollId: String,
    val question: String,
    val options: List<PollOptionItem>,
    val canVote: Boolean,
)

@Serializable
data class MailboxMessageSummary(
    val id: String,
    val subject: String,
    val sender: String,
    val date: String,
    val isUnread: Boolean = false,
    val hasAttachment: Boolean = false,
    val isInstitutional: Boolean = false,
    val actionKey: String = "",
    val senderLogin: String = "",
    val senderDisplayName: String = "",
    val isSentByMe: Boolean = false,
)

@Serializable
data class MailboxMessageDetail(
    val id: String,
    val subject: String,
    val sender: String,
    val unit: String = "",
    val recipient: String = "",
    val date: String,
    val body: String,
    val attachmentName: String? = null,
)

@Serializable
data class CalendarSummary(
    val id: String,
    val label: String,
    val actionKey: String,
)

@Serializable
data class AcademicCalendarEvent(
    val category: String,
    val label: String,
    val dateRange: String,
)

@Serializable
data class AcademicCalendarDetail(
    val periodLabel: String,
    val isCurrent: Boolean,
    val events: List<AcademicCalendarEvent>,
)

@Serializable
data class LibraryLoanItem(
    val title: String,
    val barcode: String,
    val loanDate: String,
    val dueDate: String,
    val canRenew: Boolean = false,
    val status: String = "",
)

@Serializable
data class LibraryBookCopy(
    val library: String,
    val barcode: String = "",
    val callNumber: String = "",
    val materialType: String = "",
    val collection: String = "",
    val status: String = "",
    val situation: String = "",
)

@Serializable
data class LibraryBranchOption(
    val id: String,
    val name: String,
)

@Serializable
data class LibrarySearchResult(
    val title: String,
    val author: String,
    val year: String,
    val callNumber: String = "",
    val availability: String = "",
    val idTitulo: String = "",
    val edition: String = "",
    val quantity: String = "",
)

@Serializable
data class EnrollmentReceipt(
    val number: String,
    val period: String,
    val issuedAt: String,
    val items: List<String>,
    val rawSummary: String,
)

@Serializable
data class PortalOpportunityItem(
    val category: String,
    val title: String,
    val subtitle: String,
    val status: String = "",
    val extraInfo: String = "",
    val actionUrl: String = "",
)

@Serializable
data class ComponentSearchResult(
    val code: String,
    val name: String,
    val workload: String,
    val type: String,
    val unit: String = "",
)

@Serializable
data class StudentBond(
    val index: String,
    val type: String,
    val identifier: String,
    val description: String,
    val switchHref: String,
)

@Serializable
data class ActionResult(
    val success: Boolean,
    val message: String,
)

@Serializable
data class PersonalDataForm(
    val cep: String = "",
    val logradouro: String = "",
    val numero: String = "",
    val complemento: String = "",
    val bairro: String = "",
    val ufLabel: String = "",
    val municipioLabel: String = "",
    val telFixoDdd: String = "",
    val telFixo: String = "",
    val telCelDdd: String = "",
    val telCel: String = "",
    val email: String = "",
    val banco: String = "",
    val agencia: String = "",
    val dvAgencia: String = "",
    val contaCorrente: String = "",
    val dvContaCorrente: String = "",
)

@Serializable
enum class MailboxFolder(val label: String) {
    INBOX("Entrada"),
    SENT("Enviadas"),
    TRASH("Lixeira"),
}

@Serializable
data class MailboxPageResult(
    val folder: MailboxFolder = MailboxFolder.INBOX,
    val currentPage: Int = 0,
    val totalPages: Int = 1,
    val messages: List<MailboxMessageSummary> = emptyList(),
)

@Serializable
data class OfferedCourseClass(
    val checkboxName: String,
    val checkboxValue: String,
    val code: String,
    val name: String,
    val classNumber: String = "",
    val teacher: String = "",
    val schedule: String = "",
    val location: String = "",
    val vacancies: String = "",
    val selected: Boolean = false,
)

@Serializable
data class EnrollmentPeriodWindow(
    val title: String,
    val dateRange: String,
    val source: String = "SIGAA",
)

@Serializable
data class EnrollmentOnlineState(
    val isOpen: Boolean,
    val statusMessage: String,
    val periodLabel: String = "",
    val offeredClasses: List<OfferedCourseClass> = emptyList(),
    val orientationsSummary: String = "",
    val detailLines: List<String> = emptyList(),
    val scheduleWindows: List<EnrollmentPeriodWindow> = emptyList(),
    val processingResultSummary: String = "",
)

@Serializable
data class CurriculumComponentItem(
    val code: String,
    val name: String,
    val workload: String = "",
    val semester: String = "",
    val nature: String = "",
    val status: String = "",
)

@Serializable
data class CurriculumStructureReport(
    val courseTitle: String,
    val matrixLabel: String = "",
    val totalHours: String = "",
    val items: List<CurriculumComponentItem> = emptyList(),
)

@Serializable
data class ComplementaryActivityEntry(
    val id: String = "",
    val description: String,
    val category: String = "",
    val groupLabel: String = "",
    val hours: String = "",
    val status: String = "",
    val date: String = "",
    val certificateUrl: String = "",
    val canViewDetail: Boolean = false,
    val canEdit: Boolean = false,
)

@Serializable
data class ComplementaryActivitySummary(
    val approvedHours: String = "",
    val pendingHours: String = "",
    val canRegisterNew: Boolean = true,
    val entries: List<ComplementaryActivityEntry> = emptyList(),
    val infoMessage: String = "",
)

@Serializable
data class ComplementaryActivityTypeOption(
    val value: String,
    val fullLabel: String,
    val group: String = "",
    val title: String = "",
    val hoursLabel: String = "",
)

@Serializable
data class ComplementaryActivityFormSpec(
    val studentRegistration: String = "",
    val studentName: String = "",
    val course: String = "",
    val curriculum: String = "",
    val instructions: String = "",
    val typeOptions: List<ComplementaryActivityTypeOption> = emptyList(),
)

@Serializable
data class ComplementaryActivityDetail(
    val id: String = "",
    val typeLabel: String = "",
    val hours: String = "",
    val description: String = "",
    val status: String = "",
    val feedback: String = "",
    val certificateFileName: String = "",
    val hasCertificate: Boolean = false,
    val extraFields: Map<String, String> = emptyMap(),
)

@Serializable
data class InstitutionalEvaluationItem(
    val id: String,
    val period: String,
    val title: String,
    val profile: String = "",
    val isEad: Boolean = false,
    val responsePeriod: String = "",
    val actionKey: String = "",
    val isCompleted: Boolean = false,
    val canReview: Boolean = true,
)

@Serializable
data class InstitutionalEvaluationHub(
    val pending: List<InstitutionalEvaluationItem> = emptyList(),
    val currentCompleted: List<InstitutionalEvaluationItem> = emptyList(),
    val previous: List<InstitutionalEvaluationItem> = emptyList(),
    val resultSummary: String = "",
)

@Serializable
data class RuTransactionItem(
    val date: String,
    val operation: String,
    val value: String,
    val balanceAfter: String = "",
)

@Serializable
data class RuCardBalanceReport(
    val hasCard: Boolean = false,
    val balanceLabel: String = "",
    val statusMessage: String = "",
    val transactions: List<RuTransactionItem> = emptyList(),
    val gruInfoMessage: String = "",
)

@Serializable
data class EvaluationScaleOption(
    val value: String,
    val label: String,
    val textFieldName: String = "",
    val textFieldValue: String = "",
    val textFieldMaxLength: Int = 60,
)

@Serializable
data class EvaluationClassColumn(
    val index: Int,
    val codeAndClass: String,
    val teacherName: String,
)

@Serializable
data class EvaluationQuestionField(
    val fieldName: String,
    val columnLabel: String = "",
    val teacherName: String = "",
    val selectedValue: String = "",
)

@Serializable
data class EvaluationQuestion(
    val number: String,
    val text: String,
    val isMultipleChoice: Boolean = false,
    val options: List<EvaluationScaleOption> = emptyList(),
    val fields: List<EvaluationQuestionField> = emptyList(),
    val multiFieldName: String = "",
    val selectedMultiValues: List<String> = emptyList(),
)

@Serializable
data class EvaluationDimension(
    val id: String,
    val title: String,
    val subtitle: String = "",
    val classColumns: List<EvaluationClassColumn> = emptyList(),
    val questions: List<EvaluationQuestion> = emptyList(),
)

@Serializable
data class EvaluationCommentField(
    val fieldName: String,
    val label: String,
    val value: String = "",
    val maxLength: Int = 600,
)

@Serializable
data class InstitutionalEvaluationFormDetail(
    val item: InstitutionalEvaluationItem,
    val formAction: String = "",
    val isReadOnly: Boolean = false,
    val alreadyCompleted: Boolean = false,
    val bannerMessage: String = "",
    val dimensions: List<EvaluationDimension> = emptyList(),
    val commentFields: List<EvaluationCommentField> = emptyList(),
    val saveActionKey: String? = null,
    val finalizeActionKey: String? = null,
)

@Serializable
enum class QuizQuestionType {
    SINGLE_CHOICE,
    MULTIPLE_CHOICE,
    ESSAY,
    NUMERIC,
}

@Serializable
data class QuizOption(
    val fieldName: String,
    val value: String,
    val label: String,
    val isSelected: Boolean = false,
)

@Serializable
data class QuizQuestion(
    val index: Int,
    val prompt: String,
    val type: QuizQuestionType,
    val fieldName: String,
    val options: List<QuizOption> = emptyList(),
    val currentTextValue: String = "",
)

@Serializable
data class CourseQuizDetail(
    val quizId: String,
    val title: String,
    val description: String = "",
    val deadline: String = "",
    val attemptsInfo: String = "",
    val canSubmit: Boolean = false,
    val alreadySubmitted: Boolean = false,
    val feedbackSummary: String = "",
    val formAction: String = "",
    val submitFieldName: String = "",
    val submitFieldValue: String = "",
    val hiddenFields: Map<String, String> = emptyMap(),
    val questions: List<QuizQuestion> = emptyList(),
)

@Serializable
data class SaeAssistanceReport(
    val cadastroUnicoStatus: String = "",
    val activeScholarships: List<PortalOpportunityItem> = emptyList(),
    val assistanceRequests: List<PortalOpportunityItem> = emptyList(),
    val openCalls: List<PortalOpportunityItem> = emptyList(),
    val internships: List<PortalOpportunityItem> = emptyList(),
    val pendingReports: List<PortalOpportunityItem> = emptyList(),
    val sipacSummaryNote: String = "",
)

@Serializable
data class PortalSectionGroup(
    val heading: String,
    val statusMessage: String = "",
    val items: List<PortalOpportunityItem> = emptyList(),
)

@Serializable
data class PortalSectionReport(
    val title: String,
    val statusNotice: String = "",
    val sections: List<PortalSectionGroup> = emptyList(),
)





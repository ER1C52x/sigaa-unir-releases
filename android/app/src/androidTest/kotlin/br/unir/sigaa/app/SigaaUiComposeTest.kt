package br.unir.sigaa.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import br.unir.sigaa.app.ui.screens.ActivitiesHubScreen
import br.unir.sigaa.app.ui.screens.CoursesScreen
import br.unir.sigaa.app.ui.screens.GradesScreen
import br.unir.sigaa.app.ui.screens.LoginScreen
import br.unir.sigaa.app.ui.screens.PortalModulesScreen
import br.unir.sigaa.app.ui.theme.SigaaUnirTheme
import br.unir.sigaa.sdk.CourseSummary
import br.unir.sigaa.sdk.GradeReportEntry
import br.unir.sigaa.sdk.GradesReport
import br.unir.sigaa.sdk.InstitutionalEvaluationHub
import br.unir.sigaa.sdk.InstitutionalEvaluationItem
import br.unir.sigaa.sdk.MailboxMessageSummary
import br.unir.sigaa.sdk.SemesterGrades
import br.unir.sigaa.sdk.StudentProfile
import org.junit.Rule
import org.junit.Test

class SigaaUiComposeTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun loginScreen_rendersCredentialsFormAndButton() {
        composeRule.setContent {
            SigaaUnirTheme {
                LoginScreen(
                    state = MainUiState(),
                    canUseBiometrics = false,
                    onLogin = { _, _, _ -> },
                    onBiometricUnlock = {},
                )
            }
        }
        composeRule.onNodeWithText("SIGAA UNIR", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Manter conectado").assertIsDisplayed()
        composeRule.onNodeWithText("Entrar").assertIsDisplayed()
    }

    @Test
    fun coursesScreen_displaysSessionExpiringPillAndCurrentCourses() {
        val sampleCourse = CourseSummary(
            code = "AGR001",
            name = "Fertilidade do Solo",
            period = "2026.2",
            classNumber = "01",
            schedule = "24M34",
            location = "Sala 10",
            frontEndIdTurma = "123",
            isCurrent = true,
        )
        composeRule.setContent {
            SigaaUnirTheme {
                CoursesScreen(
                    state = MainUiState(
                        isLoggedIn = true,
                        sessionExpiringMinutes = 4,
                        profile = StudentProfile(
                            name = "Maria Teste",
                            registration = "20230001",
                            course = "Agronomia",
                            currentSemester = "2026.2",
                        ),
                        courses = listOf(sampleCourse),
                    ),
                    onRefresh = {},
                    onOpenCourse = {},
                    onOpenSchedule = {},
                    loadImageBytes = { null },
                )
            }
        }
        composeRule.onNodeWithText("4 min").assertIsDisplayed()
        composeRule.onNodeWithText("Fertilidade do Solo").assertIsDisplayed()
    }

    @Test
    fun activitiesHub_showsSigaaSyncedFeedWithoutPostFab() {
        val sampleCourse = CourseSummary(
            code = "AGR001",
            name = "Solos",
            period = "2026.2",
            classNumber = "01",
            frontEndIdTurma = "123",
            isCurrent = true,
        )
        composeRule.setContent {
            SigaaUnirTheme {
                ActivitiesHubScreen(
                    state = MainUiState(
                        courses = listOf(sampleCourse),
                        sigaaActivitiesFeed = listOf(
                            SigaaActivityFeedItem(
                                id = "t1",
                                course = sampleCourse,
                                title = "Relatório de Laboratório",
                                kind = "Tarefa",
                                dateLabel = "Até 20/05/2026",
                                countdownLabel = "Faltam 2 dias",
                                isUrgent = true,
                                canSubmitDirectly = true,
                            )
                        ),
                    ),
                    onRefreshSigaaFeed = {},
                    onOpenCourseActivity = {},
                    onToggleCompleted = {},
                    onDeletePost = {},
                )
            }
        }
        composeRule.onNodeWithText("Relatório de Laboratório").assertIsDisplayed()
        composeRule.onNodeWithText("Postar").assertDoesNotExist()
    }

    @Test
    fun gradesScreen_opensSimulatorWithUnirTarget6WithoutMeta7() {
        composeRule.setContent {
            SigaaUnirTheme {
                GradesScreen(
                    state = MainUiState(
                        gradesReport = GradesReport(
                            studentLabel = "Maria Teste",
                            course = "Agronomia",
                            issuedAt = "Hoje",
                            semesters = listOf(
                                SemesterGrades(
                                    period = "2026.2",
                                    entries = listOf(
                                        GradeReportEntry(
                                            code = "AGR001",
                                            discipline = "Solos II",
                                            unit1 = "5,0",
                                            unit2 = "",
                                            unit3 = "",
                                            recovery = "",
                                            result = "--",
                                            absences = 2,
                                            status = "MATRICULADO",
                                        )
                                    ),
                                )
                            ),
                        )
                    ),
                    onRefresh = {},
                    onOpenIndices = {},
                )
            }
        }
        composeRule.onNodeWithText("Simulador de Notas & Exame Final").performClick()
        composeRule.onNodeWithText("Média UNIR: 6,0").assertIsDisplayed()
        composeRule.onNodeWithText("Meta 7,0").assertDoesNotExist()
    }

    @Test
    fun portalHub_displaysDedicatedRuEvaluationsBadgeAndCleanMailboxFilterWithRealName() {
        composeRule.setContent {
            SigaaUnirTheme {
                PortalModulesScreen(
                    state = MainUiState(
                        portalServices = PortalServicesUiState(
                            evaluationHub = InstitutionalEvaluationHub(
                                pending = listOf(
                                    InstitutionalEvaluationItem(
                                        id = "15047",
                                        period = "2026.2",
                                        title = "AVALIAÇÃO DO PROFESSOR PELO ALUNO",
                                    ),
                                    InstitutionalEvaluationItem(
                                        id = "14993",
                                        period = "2026.2",
                                        title = "AVALIAÇÃO INSTITUCIONAL DISCENTE - 2 ETA",
                                    ),
                                )
                            ),
                            mailbox = listOf(
                                MailboxMessageSummary(
                                    id = "1",
                                    subject = "Mensagem enviada pela Coordenação do curso AGRONOMIA",
                                    sender = "04784635610 / DAARM (11.41.01.10)",
                                    date = "01/03/2026",
                                    isUnread = true,
                                ),
                                MailboxMessageSummary(
                                    id = "2",
                                    subject = "Resumo de aula",
                                    sender = "09876543210 / DAARM (11.41.01.10)",
                                    senderLogin = "09876543210",
                                    senderDisplayName = "Lucas Pereira",
                                    date = "02/03/2026",
                                    isUnread = true,
                                ),
                            )
                        )
                    ),
                    onLoadMailboxPage = { _, _ -> },
                    onOpenChatThread = { _, _, _, _ -> },
                    onDismissChatThread = {},
                    onSendChatMessage = { _, _, _ -> },
                    onSendMail = { _, _, _ -> },
                    onMarkAllMailRead = {},
                    onDeleteMail = {},
                    onDeleteConversation = {},
                    onEmptyTrash = {},
                    onDownloadMailAttachment = {},
                    onLoadInstitutionalEvaluations = {},
                    onOpenInstitutionalEvaluation = {},
                    onLoadRuSipacSummary = {},
                    onLoadCalendars = {},
                    onSelectCalendar = {},
                    onImportCalendarEvent = { _, _ -> },
                    onLoadLibraryLoans = {},
                    onRenewLibraryLoans = {},
                    onSearchLibrary = {},
                    onLoadEnrollmentAndMatrix = {},
                    onSubmitEnrollmentOnline = {},
                    onSearchComponents = {},
                    onLoadComplementaryActivities = {},
                    onRegisterComplementaryActivity = { _, _, _ -> },
                    onLoadOpportunitiesAndExtras = {},
                    onLoadBonds = {},
                    onSwitchBond = {},
                    onOpenWebView = { _, _ -> },
                    onOpenDocuments = {},
                    onOpenIndices = {},
                )
            }
        }
        composeRule.onNodeWithText("Restaurante Universitário").assertIsDisplayed()
        composeRule.onNodeWithText("Avaliação Institucional").assertIsDisplayed()
        composeRule.onNodeWithText("2 abertas").assertIsDisplayed()
        composeRule.onNodeWithText("Caixa Postal").performClick()
        composeRule.onNodeWithText("Lucas Pereira").assertIsDisplayed()
        composeRule.onNodeWithText("Mensagem enviada pela Coordenação do curso AGRONOMIA").assertDoesNotExist()
    }
}

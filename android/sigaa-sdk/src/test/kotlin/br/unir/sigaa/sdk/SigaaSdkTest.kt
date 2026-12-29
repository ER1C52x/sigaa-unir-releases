package br.unir.sigaa.sdk

import br.unir.sigaa.sdk.internal.JsfFormHelper
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test

class SigaaSdkTest {

    @Test
    fun `parseJsfcljs extracts formId, params and target accurately`() {
        val onclick =
            "if(typeof jsfcljs == 'function'){jsfcljs(document.getElementById('formMenu'),{'formMenu:j_id_jsp_1220730176_97':'formMenu:j_id_jsp_1220730176_97','id':'8581083'},'_blank');}return false"
        val parsed = JsfFormHelper.parseJsfcljs(onclick)
        assertNotNull(parsed)
        assertEquals("formMenu", parsed!!.formId)
        assertEquals("formMenu:j_id_jsp_1220730176_97", parsed.params["formMenu:j_id_jsp_1220730176_97"])
        assertEquals("8581083", parsed.params["id"])
        assertEquals("_blank", parsed.target)
    }

    @Test
    fun `live end-to-end SDK verification when credentials are provided via env`() = runBlocking {
        val user = System.getenv("SIGAA_USER")
        val pass = System.getenv("SIGAA_PASS")
        assumeTrue(!user.isNullOrBlank() && !pass.isNullOrBlank(), "Skipping live test without SIGAA_USER/SIGAA_PASS")

        val client = SigaaClient()
        val profile = client.login(user!!, pass!!)
        assertTrue(profile.name.isNotBlank(), "Student name should not be blank")
        assertTrue(profile.registration.isNotBlank(), "Registration should not be blank")

        val report = client.getGradesReport()
        assertTrue(report.semesters.isNotEmpty(), "Grades report should contain semesters")

        val courses = client.getAllCourses()
        assertTrue(courses.isNotEmpty(), "Courses list should not be empty")

        val soilCourse = courses.firstOrNull { "FERTILIDADE" in it.name.uppercase() } ?: courses.first()
        val home = client.enterCourse(soilCourse.frontEndIdTurma)
        assertTrue(home.topics.isNotEmpty(), "Principal should have lesson topics")

        val participants = client.getCourseParticipants(soilCourse.frontEndIdTurma)
        assertTrue(participants.teachers.isNotEmpty(), "Participants should have at least 1 teacher")
        assertTrue(participants.students.isNotEmpty(), "Participants should have students")

        val news = client.getCourseNews(soilCourse.frontEndIdTurma)
        assertTrue(news.isNotEmpty(), "News should not be empty for Fertilidade do Solo")
        val newsDetail = client.getNewsDetail(soilCourse.frontEndIdTurma, news.first().id)
        assertTrue(newsDetail.title.isNotBlank(), "News detail title should not be blank")

        val attendance = client.getCourseAttendance(soilCourse.frontEndIdTurma)
        assertTrue(attendance.records.isNotEmpty(), "Attendance records should not be empty")
        assertTrue(attendance.percentByWorkload > 0, "Attendance percent should be positive")

        val courseGrades = client.getCourseGrades(soilCourse.frontEndIdTurma)
        assertTrue(courseGrades.unitGrades.isNotEmpty(), "Course grades should have units")

        val refs = client.getCourseReferences(soilCourse.frontEndIdTurma)
        assertTrue(refs.isNotEmpty(), "References should not be empty")

        val exams = client.getCourseExams(soilCourse.frontEndIdTurma)
        assertTrue(exams.isNotEmpty(), "Exams should not be empty")

        val stats = client.getCourseStatistics(soilCourse.frontEndIdTurma)
        assertNotNull(stats.chartImageUrl, "Statistics chart URL should be present")
        assertTrue((stats.chartPngBytes?.size ?: 0) > 500, "Statistics PNG bytes should be downloaded")

        val timeline = client.getCourseTimeline(soilCourse.frontEndIdTurma, "01/08/2026", "20/12/2026")
        assertTrue(timeline.isNotEmpty(), "Filtered timeline should have events")

        // Check tasks in Construções Rurais if present
        val construcoes = courses.firstOrNull { "CONSTRU" in it.name.uppercase() }
        if (construcoes != null) {
            val tasks = client.getCourseTasks(construcoes.frontEndIdTurma)
            assertTrue(tasks.isNotEmpty(), "Tasks should be parsed for Construções Rurais")
            val viewable = tasks.firstOrNull { it.canViewSubmission }
            if (viewable != null) {
                val detail = client.getTaskSubmissionDetail(construcoes.frontEndIdTurma, viewable.id)
                assertTrue(detail.submittedFileName != null || detail.correctionComment.isNotBlank())
            }
        }

        // Check files in Biotecnologia if present
        val biotec = courses.firstOrNull { "BIOTECNOLOGIA" in it.name.uppercase() }
        if (biotec != null) {
            val filesRes = client.getCourseFiles(biotec.frontEndIdTurma)
            assertTrue(filesRes.files.isNotEmpty(), "Files should be parsed for Biotecnologia")
        }

        // New features: Syllabus, Detailed Indices, Official PDF Documents, Schedule Decoder
        val syllabus = client.getCourseSyllabus(soilCourse.frontEndIdTurma)
        assertTrue(syllabus.schedule.isNotEmpty() || syllabus.methodology.isNotBlank(), "Syllabus should have content")

        val detailedIndices = client.getDetailedIndices()
        assertTrue(detailedIndices.indices.size >= 4, "Detailed indices should contain MC, IRA, IEPL, IEA, etc.")
        assertTrue(detailedIndices.chartImagesPng.isNotEmpty(), "Detailed indices should download Cewolf charts")

        val declaracaoPdf = client.downloadEnrollmentCertificatePdf()
        assertTrue(declaracaoPdf.mimeType.contains("pdf", ignoreCase = true), "Declaração should be PDF")
        assertTrue(declaracaoPdf.bytes.size > 5_000, "Declaração PDF should have valid size")

        val historicoPdf = client.downloadAcademicTranscriptPdf()
        assertTrue(historicoPdf.mimeType.contains("pdf", ignoreCase = true), "Histórico should be PDF")
        assertTrue(historicoPdf.bytes.size > 5_000, "Histórico PDF should have valid size")

        val decodedSlots = SigaaScheduleDecoder.decodeAll(courses.take(5))
        assertTrue(decodedSlots.isNotEmpty(), "Schedule decoder should decode SIGAA timetable codes")

        // v2.0 & v2.1 endpoints verification
        assertNotNull(profile.sigaaThemeId, "SIGAA theme ID (1..12) should be detected from portal")

        val profileForm = client.getStudentProfileForm()
        assertTrue(profileForm.personalDescription.isNotBlank() || profileForm.lattesUrl.isNotBlank(), "Profile form fields should be parsed")

        val samplePhotoUrl = participants.students.firstOrNull { !it.photoUrl.isNullOrBlank() }?.photoUrl
            ?: participants.teachers.firstOrNull { !it.photoUrl.isNullOrBlank() }?.photoUrl
        if (samplePhotoUrl != null) {
            val photoBytes = client.downloadAuthenticatedBytes(samplePhotoUrl)
            assertTrue(photoBytes.size > 1_000, "verFoto image bytes should download cleanly without HTML error")
        }

        val program = client.getCourseProgram(soilCourse.frontEndIdTurma)
        assertTrue(program.componentName.isNotBlank() || program.syllabusEmenta.isNotBlank(), "Course program should be parsed")

        val group = client.getCourseGroup(soilCourse.frontEndIdTurma)
        assertNotNull(group, "Course group info should be returned")

        val mailbox = client.getMailboxInbox()
        assertNotNull(mailbox, "Mailbox inbox should load without error")
        if (mailbox.isNotEmpty()) {
            val firstDetail = client.readMailboxMessage(mailbox.first())
            assertTrue(firstDetail.body.length > 40, "Mailbox message body should open completely (got ${firstDetail.body.length} chars)")
        }

        val (calendars, initialCalDetail) = client.getAcademicCalendars()
        assertTrue(calendars.isNotEmpty() || initialCalDetail != null, "Academic calendars should not be empty")
        val calDetail = initialCalDetail ?: client.getAcademicCalendarDetail(calendars.first())
        assertTrue(calDetail.events.isNotEmpty(), "Academic calendar detail should have events")

        val loans = client.getLibraryLoans()
        assertNotNull(loans, "Library loans query should succeed")

        val receipt = client.getEnrollmentReceipt()
        assertNotNull(receipt, "Enrollment receipt query should succeed")

        val bonds = client.getAvailableBonds()
        assertNotNull(bonds, "Available bonds query should succeed")

        // v3.0 endpoints verification
        val personalData = client.getPersonalDataForm()
        assertTrue(
            personalData.email.isNotBlank() || personalData.cep.isNotBlank() || personalData.logradouro.isNotBlank(),
            "Personal data form should parse contact or address fields"
        )

        val mailboxPage = client.getMailboxPage(MailboxFolder.INBOX, 0)
        assertEquals(MailboxFolder.INBOX, mailboxPage.folder)
        assertTrue(mailboxPage.totalPages >= 1)

        val enrollmentOnline = client.getEnrollmentOnlineState()
        assertTrue(
            enrollmentOnline.statusMessage.isNotBlank() || enrollmentOnline.offeredClasses.isNotEmpty(),
            "Online enrollment state should return status or offered classes"
        )

        val curriculum = client.getCurriculumStructure(profile.course)
        assertNotNull(curriculum, "Curriculum structure query should succeed")

        val complementary = client.getComplementaryActivities()
        assertNotNull(complementary, "Complementary activities query should succeed")

        // v3.2 & v3.3 endpoints verification: Native Institutional Evaluations (editable + previous) & RU SIPAC
        val evalHub = client.getInstitutionalEvaluations()
        assertTrue(
            evalHub.pending.isNotEmpty() || evalHub.previous.isNotEmpty() || evalHub.resultSummary.isNotBlank(),
            "Institutional evaluations hub should parse open/previous surveys or status"
        )
        evalHub.pending.firstOrNull()?.let { openEval ->
            val nativeForm = client.loadInstitutionalEvaluationForm(openEval)
            assertFalse(nativeForm.isReadOnly, "Open institutional evaluation should be editable")
            assertTrue(nativeForm.dimensions.isNotEmpty(), "Open evaluation should parse native dimensions")
            assertTrue(
                nativeForm.dimensions.sumOf { it.questions.size } > 0,
                "Open evaluation should parse native questions"
            )
            assertNotNull(nativeForm.finalizeActionKey, "Open evaluation should parse Finalizar action key")
        }
        evalHub.previous.firstOrNull { it.canReview }?.let { prevEval ->
            val prevForm = client.loadInstitutionalEvaluationForm(prevEval)
            assertTrue(prevForm.isReadOnly, "Previous institutional evaluation should be read-only")
            assertTrue(prevForm.dimensions.isNotEmpty(), "Previous evaluation should parse native dimensions")
        }

        // Verify JSESSIONID restoration into a fresh SigaaClient instance (before cross-system SIPAC SSO jump)
        val currentSessionId = client.getCurrentJSessionId()
        assertFalse(currentSessionId.isNullOrBlank(), "Active JSESSIONID should be present")
        val restoredClient = SigaaClient()
        val restoredProfile = restoredClient.tryRestoreSession(
            username = user,
            password = pass,
            jsessionId = currentSessionId!!,
        )
        assertNotNull(restoredProfile, "Fresh client should restore active session via JSESSIONID")
        assertEquals(profile.registration, restoredProfile!!.registration)

        val ruBalance = client.getRuSipacSummary()
        assertTrue(
            ruBalance.statusMessage.isNotBlank() && ruBalance.balanceLabel.isNotBlank(),
            "RU SIPAC native balance report should parse card status"
        )

        client.logout()
    }
}

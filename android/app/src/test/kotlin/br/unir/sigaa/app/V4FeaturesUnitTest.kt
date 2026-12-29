package br.unir.sigaa.app

import br.unir.sigaa.app.data.*
import br.unir.sigaa.sdk.AttendanceRecord
import br.unir.sigaa.sdk.CourseAttendance
import br.unir.sigaa.sdk.CourseSummary
import org.junit.Assert.*
import org.junit.Test

class V4FeaturesUnitTest {

    @Test
    fun attendanceCalculator_computesRemainingAbsencesAccurately() {
        val att = CourseAttendance(
            records = listOf(
                AttendanceRecord("01/04/2026", "2 faltas", absences = 2),
                AttendanceRecord("08/04/2026", "Presente", absences = 0),
                AttendanceRecord("15/04/2026", "4 faltas", absences = 4),
            ),
            registeredPresences = 20,
            classesWithAttendance = 26,
            percentByRegisteredClasses = 77,
            classesDefinedByWorkload = 60,
            percentByWorkload = 90,
        )
        val report = AttendanceCalculator.analyze(att)
        assertEquals(60, report.totalClasses)
        assertEquals(15, report.maxAllowedAbsences)
        assertEquals(6, report.currentAbsences)
        assertEquals(9, report.remainingAbsences)
        assertEquals(AttendanceRiskLevel.SAFE, report.riskLevel)
    }

    @Test
    fun attendanceCalculator_detectsFailedWhenOver25Percent() {
        val att = CourseAttendance(
            records = listOf(AttendanceRecord("10/05/2026", "16 faltas", absences = 16)),
            registeredPresences = 10,
            classesWithAttendance = 26,
            percentByRegisteredClasses = 38,
            classesDefinedByWorkload = 60,
            percentByWorkload = 73,
        )
        val report = AttendanceCalculator.analyze(att)
        assertEquals(0, report.remainingAbsences)
        assertEquals(AttendanceRiskLevel.FAILED, report.riskLevel)
    }

    @Test
    fun exportIcs_generatesValidRecurringCalendarEvents() {
        val course = CourseSummary(
            frontEndIdTurma = "12345",
            code = "AGR001",
            name = "Fertilidade do Solo",
            period = "2026.2",
            schedule = "24M34",
            location = "Sala B12",
            isCurrent = true,
        )
        val ics = SigaaExportUtils.buildSemesterIcsContent(courses = listOf(course))
        assertTrue(ics.contains("BEGIN:VCALENDAR"))
        assertTrue(ics.contains("END:VCALENDAR"))
        assertTrue(ics.contains("Fertilidade do Solo"))
        assertTrue(ics.contains("RRULE:FREQ=WEEKLY"))
        assertTrue(ics.contains("LOCATION:Sala B12"))
    }

    @Test
    fun globalSearchEngine_findsCoursesCaseAndAccentInsensitive() {
        val state = MainUiState(
            courses = listOf(
                CourseSummary(
                    frontEndIdTurma = "99",
                    code = "BIO101",
                    name = "Biotecnologia Agrícola",
                    period = "2026.2",
                    schedule = "35T12",
                    location = "Lab 03",
                    isCurrent = true,
                )
            )
        )
        val results = GlobalSearchEngine.search(
            query = "agricola",
            state = state,
            offlineSnapshot = OfflineAppSnapshot(),
            offlineDownloads = emptyList(),
        )
        assertEquals(1, results.size)
        assertEquals(GlobalSearchCategory.COURSE, results.first().category)
        assertEquals("99", results.first().courseId)
    }

    @Test
    fun `detectEnrollmentScheduleConflicts flags overlapping SIGAA time codes and ignores disjoint ones`() {
        val c1 = br.unir.sigaa.sdk.OfferedCourseClass(
            code = "AGR001",
            name = "Fitopatologia",
            schedule = "24M12",
            checkboxName = "cb1",
            checkboxValue = "1",
        )
        val c2 = br.unir.sigaa.sdk.OfferedCourseClass(
            code = "AGR002",
            name = "Solos II",
            schedule = "46M23",
            checkboxName = "cb2",
            checkboxValue = "2",
        )
        val c3 = br.unir.sigaa.sdk.OfferedCourseClass(
            code = "AGR003",
            name = "Extensão Rural",
            schedule = "35T12",
            checkboxName = "cb3",
            checkboxValue = "3",
        )
        val conflicts = br.unir.sigaa.app.ui.screens.detectEnrollmentScheduleConflicts(listOf(c1, c2, c3))
        assertEquals(1, conflicts.size)
        assertTrue(conflicts.first().contains("AGR001"))
        assertTrue(conflicts.first().contains("AGR002"))
        assertTrue(conflicts.first().contains("Qua M2"))

        val noConflicts = br.unir.sigaa.app.ui.screens.detectEnrollmentScheduleConflicts(listOf(c1, c3))
        assertTrue(noConflicts.isEmpty())
    }
}


package br.unir.sigaa.app.data

import android.content.Context
import br.unir.sigaa.sdk.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class OfflineCourseSnapshot(
    val home: CourseHome? = null,
    val grades: CourseGrades? = null,
    val attendance: CourseAttendance? = null,
    val news: List<CourseNewsItem>? = null,
    val files: CourseFilesResult? = null,
    val references: List<CourseReference>? = null,
    val tasks: List<CourseTask>? = null,
    val exams: List<CourseExam>? = null,
    val syllabus: CourseSyllabus? = null,
    val participants: CourseParticipants? = null,
    val updatedAtMillis: Long = System.currentTimeMillis(),
)

@Serializable
data class OfflineAppSnapshot(
    val profile: StudentProfile? = null,
    val courses: List<CourseSummary> = emptyList(),
    val gradesReport: GradesReport? = null,
    val mailbox: List<MailboxMessageSummary> = emptyList(),
    val calendarDetail: AcademicCalendarDetail? = null,
    val enrollmentOnline: EnrollmentOnlineState? = null,
    val courseDetails: Map<String, OfflineCourseSnapshot> = emptyMap(),
    val complementaryActivities: ComplementaryActivitySummary? = null,
    val saeReport: SaeAssistanceReport? = null,
    val researchReport: PortalSectionReport? = null,
    val extensionReport: PortalSectionReport? = null,
    val monitoringReport: PortalSectionReport? = null,
    val associatedActionsReport: PortalSectionReport? = null,
    val internshipsReport: PortalSectionReport? = null,
    val libraryExtraReport: PortalSectionReport? = null,
    val lastSyncedMillis: Long = 0L,
)

/**
 * Cache offline persistente em JSON no armazenamento privado do app, permitindo abertura
 * instantânea e consulta de turmas, notas, horários, frequência e tópicos sem internet.
 */
class SigaaOfflineCache(context: Context) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val cacheFile = File(context.filesDir, "sigaa_offline_cache.json")

    fun load(): OfflineAppSnapshot {
        if (!cacheFile.exists()) return OfflineAppSnapshot()
        return runCatching {
            json.decodeFromString<OfflineAppSnapshot>(cacheFile.readText())
        }.getOrDefault(OfflineAppSnapshot())
    }

    fun update(transform: (OfflineAppSnapshot) -> OfflineAppSnapshot) {
        runCatching {
            val next = transform(load()).copy(lastSyncedMillis = System.currentTimeMillis())
            cacheFile.writeText(json.encodeToString(next))
        }
    }

    fun updateCourse(courseId: String, transform: (OfflineCourseSnapshot) -> OfflineCourseSnapshot) {
        update { snap ->
            val curr = snap.courseDetails[courseId] ?: OfflineCourseSnapshot()
            val nextMap = snap.courseDetails.toMutableMap()
            nextMap[courseId] = transform(curr).copy(updatedAtMillis = System.currentTimeMillis())
            snap.copy(courseDetails = nextMap)
        }
    }

    fun clear() {
        runCatching { if (cacheFile.exists()) cacheFile.delete() }
    }

    fun sizeBytes(): Long = if (cacheFile.exists()) cacheFile.length() else 0L
}

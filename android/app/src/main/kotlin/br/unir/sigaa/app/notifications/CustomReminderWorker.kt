package br.unir.sigaa.app.notifications

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * Worker dedicado para lembretes personalizados agendados pelo estudante em qualquer
 * tarefa, prova ou atividade (item 2.3). Dispara uma notificação local com deep link direto.
 */
class CustomReminderWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val title = inputData.getString(KEY_TITLE).orEmpty().ifBlank { "Lembrete SIGAA" }
        val body = inputData.getString(KEY_BODY).orEmpty().ifBlank { "Hora de revisar sua atividade agendada." }
        val courseName = inputData.getString(KEY_COURSE_NAME).orEmpty()
        val courseId = inputData.getString(KEY_COURSE_ID)?.takeIf { it.isNotBlank() }
        val section = inputData.getString(KEY_SECTION)?.takeIf { it.isNotBlank() }
        val reminderId = inputData.getString(KEY_REMINDER_ID).orEmpty()

        val center = SigaaNotificationCenter(applicationContext)
        center.postNotification(
            category = SigaaAlertCategory.LEMBRETE,
            title = title,
            body = body,
            courseName = courseName,
            deepLinkCourseId = courseId,
            deepLinkSection = section ?: "ATIVIDADES",
            deepLinkTab = if (courseId == null) "ATIVIDADES" else null,
            dedupeKey = if (reminderId.isNotBlank()) "custom_rem_$reminderId" else null,
            allowRepeat = true,
        )
        return Result.success()
    }

    companion object {
        private const val KEY_TITLE = "title"
        private const val KEY_BODY = "body"
        private const val KEY_COURSE_NAME = "course_name"
        private const val KEY_COURSE_ID = "course_id"
        private const val KEY_SECTION = "section"
        private const val KEY_REMINDER_ID = "reminder_id"

        fun schedule(
            context: Context,
            reminderId: String,
            title: String,
            body: String,
            triggerAtMillis: Long,
            courseName: String = "",
            courseId: String? = null,
            section: String = "ATIVIDADES",
        ) {
            val delayMs = (triggerAtMillis - System.currentTimeMillis()).coerceAtLeast(10_000L)
            val data = Data.Builder()
                .putString(KEY_REMINDER_ID, reminderId)
                .putString(KEY_TITLE, title)
                .putString(KEY_BODY, body)
                .putString(KEY_COURSE_NAME, courseName)
                .putString(KEY_COURSE_ID, courseId.orEmpty())
                .putString(KEY_SECTION, section)
                .build()

            val request = OneTimeWorkRequestBuilder<CustomReminderWorker>()
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .setInputData(data)
                .addTag("sigaa_custom_reminder")
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                "sigaa_reminder_$reminderId",
                ExistingWorkPolicy.REPLACE,
                request,
            )
        }
    }
}

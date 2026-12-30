package br.unir.sigaa.app.notifications

import android.content.Context
import androidx.work.*
import br.unir.sigaa.app.CourseSection
import br.unir.sigaa.app.data.ActivityPlannerRepository
import br.unir.sigaa.app.data.SessionPreferences
import br.unir.sigaa.app.data.SigaaOfflineCache
import br.unir.sigaa.app.widget.SigaaTodayWidgetProvider
import br.unir.sigaa.sdk.SigaaClient
import br.unir.sigaa.sdk.SigaaScheduleDecoder
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.TimeUnit

@Serializable
data class SyncSnapshot(
    val initialized: Boolean = false,
    val gradeSignatures: Map<String, String> = emptyMap(),
    val baselinedCourseCodes: Set<String> = emptySet(),
    val courseHomeHashes: Map<String, String> = emptyMap(),
    val seenTaskIds: Set<String> = emptySet(),
    val seenNewsIds: Set<String> = emptySet(),
    val seenFileIds: Set<String> = emptySet(),
    val seenExamIds: Set<String> = emptySet(),
    val seenMessageIds: Set<String> = emptySet(),
    val lastClassAlertDayKey: String = "",
    val lastSyncMillis: Long = 0L,
)

class SigaaSyncWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }
    private val snapshotFile = File(applicationContext.filesDir, "sigaa_sync_snapshot.json")

    override suspend fun doWork(): Result {
        val prefs = SessionPreferences(applicationContext)
        if (!prefs.notificationsEnabled) return Result.success()

        // Respeita o modo de economia de bateria do Android se configurado
        if (prefs.syncRespectBatterySaver) {
            val pm = applicationContext.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
            if (pm?.isPowerSaveMode == true) return Result.success()
        }

        val notifCenter = SigaaNotificationCenter(applicationContext)
        notifCenter.ensureChannels()
        notifCenter.seedExistingInboxIntoDedupe()

        val previous = loadSnapshot()

        // Sincronização adaptativa: economiza bateria/dados na madrugada (00h–05h) ou sem turmas ativas
        if (prefs.adaptiveSyncEnabled) {
            val nowCal = Calendar.getInstance()
            val hour = nowCal.get(Calendar.HOUR_OF_DAY)
            val cache = SigaaOfflineCache(applicationContext).load()
            val elapsedHours = (System.currentTimeMillis() - previous.lastSyncMillis) / 3_600_000L
            val isLateNight = hour in 0..5
            val isVacationMode = cache.courses.isNotEmpty() && cache.courses.none { SigaaScheduleDecoder.isCourseOngoingNow(it) }
            if ((isLateNight && elapsedHours < 4L) || (isVacationMode && elapsedHours < 6L)) {
                return Result.success()
            }
        }

        // 1. Verifica lembretes de prazos da agenda (deduplicados de forma persistente no notifCenter)
        checkLocalPlannerDeadlines(notifCenter, prefs.deadlineLeadHours)

        // 1.2 Verifica se há nova versão do aplicativo publicada em latest.json
        runCatching {
            val update = br.unir.sigaa.app.data.AppUpdateChecker.checkForUpdate()
            if (update != null) {
                notifCenter.postAppUpdateNotification(update)
            }
        }

        // 1.5 Verifica alertas de limite de faltas (70% e 85% do teto de 25%) a partir do boletim/frequência em cache
        checkAbsenceThresholdAlerts(notifCenter)

        // 2. Verifica alerta de "Próxima Aula do Dia" a partir do cache de horários
        var updatedClassDayKey = previous.lastClassAlertDayKey
        if (prefs.notifyNextClass) {
            updatedClassDayKey = checkTodayClassAlert(notifCenter, previous.lastClassAlertDayKey)
        }

        val user = prefs.savedUsername
        val pass = prefs.savedPassword
        if (!prefs.rememberCredentials || user.isBlank() || pass.isBlank()) {
            saveSnapshot(previous.copy(lastClassAlertDayKey = updatedClassDayKey))
            return Result.success()
        }

        val client = SigaaClient()

        val newGradesMap = LinkedHashMap(previous.gradeSignatures)
        val baselinedCourses = previous.baselinedCourseCodes.toMutableSet()
        val newCourseHashes = LinkedHashMap(previous.courseHomeHashes)
        val newTaskIds = previous.seenTaskIds.toMutableSet()
        val newNewsIds = previous.seenNewsIds.toMutableSet()
        val newFileIds = previous.seenFileIds.toMutableSet()
        val newExamIds = previous.seenExamIds.toMutableSet()
        val newMessageIds = previous.seenMessageIds.toMutableSet()
        var syncedSuccessfully = false

        fun persistProgress(markInitialized: Boolean = previous.initialized || syncedSuccessfully) {
            saveSnapshot(
                SyncSnapshot(
                    initialized = markInitialized,
                    gradeSignatures = newGradesMap,
                    baselinedCourseCodes = baselinedCourses,
                    courseHomeHashes = newCourseHashes,
                    seenTaskIds = newTaskIds,
                    seenNewsIds = newNewsIds,
                    seenFileIds = newFileIds,
                    seenExamIds = newExamIds,
                    seenMessageIds = newMessageIds,
                    lastClassAlertDayKey = updatedClassDayKey,
                    lastSyncMillis = System.currentTimeMillis(),
                )
            )
        }

        return try {
            client.login(user, pass)

            // 3. Notas do Boletim Global
            if (prefs.notifyGrades) {
                runCatching {
                    val report = client.getGradesReport()
                    SigaaOfflineCache(applicationContext).update { it.copy(gradesReport = report) }
                    report.semesters.take(2).forEach { sem ->
                        sem.entries.forEach { entry ->
                            val key = "${sem.period}_${entry.code}"
                            val sig = "${entry.unit1}|${entry.unit2}|${entry.unit3}|${entry.recovery}|${entry.result}|${entry.status}"
                            val oldSig = previous.gradeSignatures[key]
                            newGradesMap[key] = sig
                            if (previous.initialized && oldSig != null && oldSig != sig) {
                                notifCenter.postNotification(
                                    category = SigaaAlertCategory.NOTA,
                                    title = "Nota atualizada em ${entry.discipline}",
                                    body = "U1: ${entry.unit1.ifBlank { "-" }} • U2: ${entry.unit2.ifBlank { "-" }} • Resultado: ${entry.result.ifBlank { "--" }} (${entry.status})",
                                    courseName = "${entry.code} (${sem.period})",
                                    deepLinkTab = "NOTAS",
                                    dedupeKey = "grade:$key:$sig",
                                )
                            }
                        }
                    }
                    persistProgress()
                }
            }

            // 3.5 Atualiza cache silencioso da Caixa Postal (apenas para badge no Portal — sem notificações push)
            runCatching {
                val inbox = client.getMailboxInbox()
                if (inbox.isNotEmpty()) {
                    SigaaOfflineCache(applicationContext).update { it.copy(mailbox = inbox) }
                }
            }

            // 4. Novas tarefas, notícias, arquivos e provas nas turmas atuais com delta/hash econômico
            val courses = client.getAllCourses()
            SigaaOfflineCache(applicationContext).update { it.copy(courses = courses) }
            val targetCourses = courses.filter { SigaaScheduleDecoder.isCourseOngoingNow(it) }.take(6)

            for (course in targetCourses) {
                runCatching {
                    val prefix = "${course.code}_"
                    val hadLegacyBaseline = previous.initialized && (
                        previous.seenTaskIds.any { it.startsWith(prefix) } ||
                            previous.seenNewsIds.any { it.startsWith(prefix) } ||
                            previous.seenFileIds.any { it.startsWith(prefix) } ||
                            previous.seenExamIds.any { it.startsWith(prefix) }
                        )
                    val canNotifyCourse = previous.initialized &&
                        (course.code in baselinedCourses || hadLegacyBaseline)

                    val home = client.enterCourse(course.frontEndIdTurma)
                    val homeFingerprint = (
                        home.latestNewsTitle + "|" +
                            home.topics.size + "|" +
                            home.topics.joinToString(",") { "${it.title}:${it.items.size}" }
                        ).hashCode().toString()
                    val prevHash = previous.courseHomeHashes[course.code]
                    newCourseHashes[course.code] = homeFingerprint

                    // Delta econômico: se a turma já teve baseline e o hash da Home não mudou nas últimas 3h,
                    // pula requisições redundantes de arquivos/notícias para economizar dados e bateria.
                    val recentlySynced = (System.currentTimeMillis() - previous.lastSyncMillis) < TimeUnit.HOURS.toMillis(3)
                    val skipUnchangedSubqueries = canNotifyCourse && prevHash == homeFingerprint && recentlySynced

                    if (prefs.notifyTasks && !skipUnchangedSubqueries) {
                        val tasks = client.getCourseTasks(course.frontEndIdTurma)
                        tasks.forEach { task ->
                            val uid = "${course.code}_T_${task.id}_${task.isGraded}"
                            if (newTaskIds.add(uid) && canNotifyCourse) {
                                val title = if (task.isGraded) {
                                    "Tarefa corrigida: ${task.title}"
                                } else {
                                    "Nova tarefa: ${task.title}"
                                }
                                notifCenter.postNotification(
                                    category = SigaaAlertCategory.TAREFA,
                                    title = title,
                                    body = "Prazo: ${task.deliveryPeriod}",
                                    courseName = course.name,
                                    deepLinkCourseId = course.frontEndIdTurma,
                                    deepLinkSection = CourseSection.ATIVIDADES.name,
                                    dedupeKey = "task:$uid",
                                )
                            }
                        }

                        val exams = client.getCourseExams(course.frontEndIdTurma)
                        exams.forEach { exam ->
                            val uid = "${course.code}_E_${exam.id}_${exam.date}"
                            if (newExamIds.add(uid) && canNotifyCourse) {
                                notifCenter.postNotification(
                                    category = SigaaAlertCategory.NOTA,
                                    title = "Avaliação agendada: ${exam.description}",
                                    body = "Data: ${exam.date} às ${exam.time}",
                                    courseName = course.name,
                                    deepLinkCourseId = course.frontEndIdTurma,
                                    deepLinkSection = CourseSection.ATIVIDADES.name,
                                    dedupeKey = "exam:$uid",
                                )
                            }
                        }
                    }

                    if (prefs.notifyNewsAndFiles && !skipUnchangedSubqueries) {
                        val news = client.getCourseNews(course.frontEndIdTurma)
                        news.forEach { n ->
                            val uid = "${course.code}_N_${n.id}"
                            if (newNewsIds.add(uid) && canNotifyCourse) {
                                notifCenter.postNotification(
                                    category = SigaaAlertCategory.NOTICIA,
                                    title = "Nova notícia: ${n.title}",
                                    body = "Publicada em ${n.date}",
                                    courseName = course.name,
                                    deepLinkCourseId = course.frontEndIdTurma,
                                    deepLinkSection = CourseSection.NOTICIAS.name,
                                    dedupeKey = "news:$uid",
                                )
                            }
                        }

                        val files = client.getCourseFiles(course.frontEndIdTurma).files
                        files.forEach { f ->
                            val uid = "${course.code}_F_${f.id}"
                            if (newFileIds.add(uid) && canNotifyCourse) {
                                notifCenter.postNotification(
                                    category = SigaaAlertCategory.NOTICIA,
                                    title = "Novo material disponível",
                                    body = "${f.title}${if (f.topic.isNotBlank()) " (${f.topic})" else ""}",
                                    courseName = course.name,
                                    deepLinkCourseId = course.frontEndIdTurma,
                                    deepLinkSection = CourseSection.MATERIAIS.name,
                                    dedupeKey = "file:$uid",
                                )
                            }
                        }
                    }

                    baselinedCourses.add(course.code)
                    persistProgress()
                }
            }

            checkEnrollmentOpeningAlert(prefs, notifCenter)

            syncedSuccessfully = true
            runCatching { client.logout() }
            SigaaTodayWidgetProvider.refreshAll(applicationContext)
            persistProgress(markInitialized = true)
            Result.success()
        } catch (_: Exception) {
            persistProgress()
            Result.retry()
        }
    }

    private fun checkEnrollmentOpeningAlert(prefs: SessionPreferences, notifCenter: SigaaNotificationCenter) {
        val startMs = prefs.nextEnrollmentStartMillis
        if (startMs <= 0L) return
        val label = prefs.nextEnrollmentWindowLabel.ifBlank { "Matrícula Online" }
        val nowMs = System.currentTimeMillis()
        val remainingMs = startMs - nowMs
        when {
            remainingMs in 1L..(90L * 60_000L) -> notifCenter.postNotification(
                category = SigaaAlertCategory.LEMBRETE,
                title = "Falta 1 hora para a Matrícula Online!",
                body = "$label • Prepare suas turmas para realizar a matrícula assim que abrir.",
                deepLinkTab = "PORTAL",
                deepLinkPortalModule = "MATRICULA_MATRIZ",
                dedupeKey = "enrollment_1hour_$startMs",
            )
            remainingMs in (90L * 60_000L + 1L)..(26L * 3_600_000L) -> notifCenter.postNotification(
                category = SigaaAlertCategory.LEMBRETE,
                title = "Falta 1 dia para a Matrícula Online!",
                body = "$label • Abertura amanhã. Verifique suas pesquisas institucionais pendentes.",
                deepLinkTab = "PORTAL",
                deepLinkPortalModule = "MATRICULA_MATRIZ",
                dedupeKey = "enrollment_1day_$startMs",
            )
        }
    }

    private fun checkTodayClassAlert(notifCenter: SigaaNotificationCenter, lastAlertDayKey: String): String {
        val now = Calendar.getInstance()
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.forLanguageTag("pt-BR"))
        val todayKey = fmt.format(now.time)
        if (todayKey == lastAlertDayKey) return lastAlertDayKey

        val cache = SigaaOfflineCache(applicationContext).load()
        val targetCourses = cache.courses.filter { SigaaScheduleDecoder.isCourseOngoingNow(it) }
        if (targetCourses.isEmpty()) return lastAlertDayKey
        val todaySlots = SigaaScheduleDecoder.decodeAllActiveOn(targetCourses)
            .filter { it.dayOfWeek == now.get(Calendar.DAY_OF_WEEK) }

        val first = todaySlots.firstOrNull() ?: return lastAlertDayKey
        val summary = todaySlots.take(3).joinToString(" • ") { "${it.timeRange} ${it.courseName}" }
        notifCenter.postNotification(
            category = SigaaAlertCategory.LEMBRETE,
            title = "Aulas de hoje (${todaySlots.size})",
            body = summary,
            courseName = first.location.ifBlank { "Grade SIGAA UNIR" },
            deepLinkCourseId = first.frontEndIdTurma.takeIf { it.isNotBlank() },
            deepLinkSection = CourseSection.PRINCIPAL.name,
            dedupeKey = "class_alert:$todayKey",
        )
        return todayKey
    }

    private fun checkLocalPlannerDeadlines(notifCenter: SigaaNotificationCenter, leadHours: Int) {
        val repo = ActivityPlannerRepository(applicationContext)
        val fmt = SimpleDateFormat("dd/MM/yyyy", Locale.forLanguageTag("pt-BR"))
        val todayStr = fmt.format(Calendar.getInstance().time)
        val tomorrowCal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1) }
        val tomorrowStr = fmt.format(tomorrowCal.time)

        val checkTomorrow = leadHours >= 12
        repo.loadAll().filter { !it.completed }.forEach { post ->
            val matchToday = post.dueDate == todayStr
            val matchTomorrow = checkTomorrow && post.dueDate == tomorrowStr
            if (matchToday || matchTomorrow) {
                val whenLabel = if (matchToday) {
                    if (leadHours <= 6) "EM BREVE (${leadHours}h)" else "HOJE"
                } else {
                    "AMANHÃ"
                }
                val notifTitle = "Prazo $whenLabel: ${post.title}"
                notifCenter.postNotification(
                    category = SigaaAlertCategory.LEMBRETE,
                    title = notifTitle,
                    body = "${post.type.label} de ${post.courseName}${if (post.dueTime.isNotBlank()) " às ${post.dueTime}" else ""}",
                    courseName = post.courseCode,
                    deepLinkTab = "ATIVIDADES",
                    dedupeKey = "planner_deadline:$whenLabel:${post.id}:${post.dueDate}",
                )
            }
        }

        // Resumo semanal automático aos domingos à noite (18h+)
        val nowCal = Calendar.getInstance()
        if (nowCal.get(Calendar.DAY_OF_WEEK) == Calendar.SUNDAY && nowCal.get(Calendar.HOUR_OF_DAY) >= 18) {
            val yearWeek = "${nowCal.get(Calendar.YEAR)}-W${nowCal.get(Calendar.WEEK_OF_YEAR)}"
            val cache = SigaaOfflineCache(applicationContext).load()
            val pendingSigaaTasks = cache.courseDetails.values
                .flatMap { it.tasks.orEmpty() }
                .count { !it.canViewSubmission && it.canSubmit }
            val pendingPlanner = ActivityPlannerRepository(applicationContext).loadAll().count { !it.completed }
            val totalUpcoming = pendingSigaaTasks + pendingPlanner
            if (totalUpcoming > 0) {
                notifCenter.postNotification(
                    category = SigaaAlertCategory.LEMBRETE,
                    title = "Resumo da semana na UNIR",
                    body = "Você tem $totalUpcoming atividade(s) pendente(s) para acompanhar nesta semana. Toque para revisar sua agenda.",
                    courseName = "Planejamento Semanal",
                    deepLinkTab = "ATIVIDADES",
                    dedupeKey = "weekly_digest:$yearWeek",
                )
            }
        }
    }

    private fun checkAbsenceThresholdAlerts(notifCenter: SigaaNotificationCenter) {
        val cache = SigaaOfflineCache(applicationContext).load()
        val currentCourses = cache.courses.filter { SigaaScheduleDecoder.isCourseOngoingNow(it) }
        currentCourses.forEach { course ->
            val att = cache.courseDetails[course.frontEndIdTurma]?.attendance ?: return@forEach
            val maxAllowed = (att.classesDefinedByWorkload * 0.25).toInt()
            val currentAbsences = (att.classesWithAttendance - att.registeredPresences).coerceAtLeast(0)
            if (maxAllowed > 0 && currentAbsences > 0) {
                val pct = (currentAbsences.toDouble() / maxAllowed.toDouble()) * 100.0
                val remaining = (maxAllowed - currentAbsences).coerceAtLeast(0)
                when {
                    pct >= 85.0 -> notifCenter.postNotification(
                        category = SigaaAlertCategory.LEMBRETE,
                        title = "Alerta crítico de faltas: ${course.code}",
                        body = "Você atingiu ${pct.toInt()}% do limite (${currentAbsences}/${maxAllowed} faltas) em ${course.name}. Restam $remaining falta(s).",
                        courseName = course.name,
                        deepLinkCourseId = course.frontEndIdTurma,
                        deepLinkSection = "FREQUENCIA",
                        dedupeKey = "absence_85:${course.frontEndIdTurma}:$currentAbsences",
                    )
                    pct >= 70.0 -> notifCenter.postNotification(
                        category = SigaaAlertCategory.LEMBRETE,
                        title = "Atenção às faltas em ${course.code}",
                        body = "Você já usou ${pct.toInt()}% do limite (${currentAbsences}/${maxAllowed} faltas) em ${course.name}. Restam $remaining falta(s).",
                        courseName = course.name,
                        deepLinkCourseId = course.frontEndIdTurma,
                        deepLinkSection = "FREQUENCIA",
                        dedupeKey = "absence_70:${course.frontEndIdTurma}:$currentAbsences",
                    )
                }
            }
        }
    }

    private fun loadSnapshot(): SyncSnapshot {
        if (!snapshotFile.exists()) return SyncSnapshot()
        return runCatching {
            json.decodeFromString<SyncSnapshot>(snapshotFile.readText())
        }.getOrDefault(SyncSnapshot())
    }

    private fun saveSnapshot(snapshot: SyncSnapshot) {
        runCatching {
            val tmp = File(snapshotFile.parentFile, "${snapshotFile.name}.tmp")
            tmp.writeText(json.encodeToString(snapshot))
            if (!tmp.renameTo(snapshotFile)) {
                snapshotFile.writeText(json.encodeToString(snapshot))
                tmp.delete()
            }
        }
    }
}

object SigaaSyncScheduler {
    private const val PERIODIC_WORK_NAME = "sigaa_unir_periodic_sync"
    private const val ONETIME_WORK_NAME = "sigaa_unir_instant_sync"

    fun schedulePeriodic(context: Context, intervalMinutes: Long) {
        val prefs = SessionPreferences(context)
        val safeMinutes = intervalMinutes.coerceAtLeast(15L)
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (prefs.syncOnlyOnWifi) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(prefs.syncRespectBatterySaver)
            .build()
        val request = PeriodicWorkRequestBuilder<SigaaSyncWorker>(safeMinutes, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }

    fun runNow(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = OneTimeWorkRequestBuilder<SigaaSyncWorker>()
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            ONETIME_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC_WORK_NAME)
    }

    /**
     * Agenda notificações exatas para 1 dia antes e 1 hora antes da abertura da Matrícula Online.
     */
    fun scheduleEnrollmentOpeningAlerts(context: Context, startMs: Long, windowLabel: String) {
        val nowMs = System.currentTimeMillis()
        val wm = WorkManager.getInstance(context)
        val label = windowLabel.ifBlank { "Matrícula Online" }

        val delay1Day = (startMs - 24L * 3_600_000L) - nowMs
        if (delay1Day > 60_000L) {
            val data1d = workDataOf(
                EnrollmentOpeningAlertWorker.KEY_TITLE to "Falta 1 dia para a Matrícula Online!",
                EnrollmentOpeningAlertWorker.KEY_BODY to "$label • Abertura amanhã. Verifique suas pesquisas institucionais pendentes.",
                EnrollmentOpeningAlertWorker.KEY_DEDUPE to "enrollment_1day_$startMs",
            )
            val req1d = OneTimeWorkRequestBuilder<EnrollmentOpeningAlertWorker>()
                .setInitialDelay(delay1Day, TimeUnit.MILLISECONDS)
                .setInputData(data1d)
                .build()
            wm.enqueueUniqueWork("sigaa_enrollment_alert_1d", ExistingWorkPolicy.REPLACE, req1d)
        }

        val delay1Hour = (startMs - 3_600_000L) - nowMs
        if (delay1Hour > 60_000L) {
            val data1h = workDataOf(
                EnrollmentOpeningAlertWorker.KEY_TITLE to "Falta 1 hora para a Matrícula Online!",
                EnrollmentOpeningAlertWorker.KEY_BODY to "$label • Prepare suas turmas para realizar a matrícula assim que abrir.",
                EnrollmentOpeningAlertWorker.KEY_DEDUPE to "enrollment_1hour_$startMs",
            )
            val req1h = OneTimeWorkRequestBuilder<EnrollmentOpeningAlertWorker>()
                .setInitialDelay(delay1Hour, TimeUnit.MILLISECONDS)
                .setInputData(data1h)
                .build()
            wm.enqueueUniqueWork("sigaa_enrollment_alert_1h", ExistingWorkPolicy.REPLACE, req1h)
        }
    }
}

/**
 * Dispara o lembrete programado de 1 dia antes ou 1 hora antes da abertura da Matrícula Online.
 */
class EnrollmentOpeningAlertWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val prefs = SessionPreferences(applicationContext)
        if (!prefs.notificationsEnabled) return Result.success()
        val title = inputData.getString(KEY_TITLE).orEmpty().ifBlank { "Matrícula Online UNIR" }
        val body = inputData.getString(KEY_BODY).orEmpty().ifBlank { "A janela de matrícula está prestes a abrir." }
        val dedupe = inputData.getString(KEY_DEDUPE).orEmpty().ifBlank { "enrollment_alert_$title" }
        SigaaNotificationCenter(applicationContext).postNotification(
            category = SigaaAlertCategory.LEMBRETE,
            title = title,
            body = body,
            deepLinkTab = "PORTAL",
            deepLinkPortalModule = "MATRICULA_MATRIZ",
            dedupeKey = dedupe,
        )
        return Result.success()
    }

    companion object {
        const val KEY_TITLE = "enrollment_alert_title"
        const val KEY_BODY = "enrollment_alert_body"
        const val KEY_DEDUPE = "enrollment_alert_dedupe"
    }
}

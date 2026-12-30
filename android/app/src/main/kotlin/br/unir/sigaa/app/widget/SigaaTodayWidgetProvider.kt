package br.unir.sigaa.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import br.unir.sigaa.app.MainActivity
import br.unir.sigaa.app.R
import br.unir.sigaa.app.data.ActivityPlannerRepository
import br.unir.sigaa.app.data.SessionPreferences
import br.unir.sigaa.app.data.SigaaOfflineCache
import br.unir.sigaa.app.data.ThemeMode
import br.unir.sigaa.app.notifications.SigaaNotificationCenter
import br.unir.sigaa.app.notifications.SigaaSyncScheduler
import br.unir.sigaa.app.ui.theme.SigaaColorTheme
import br.unir.sigaa.sdk.SigaaScheduleDecoder
import java.util.Calendar

/**
 * Widget da Tela Inicial Android v4.1 (Material 3 Expressive):
 * - Aplica em tempo real a cor do tema escolhido no app (ou Material You) + claro/escuro
 * - Mostra aulas de hoje com status AO VIVO / contagem regressiva ou, em dias livres,
 *   automaticamente as próximas aulas do próximo dia letivo
 * - Barra inferior de atalhos rápidos: QR RU, Horários e Atividades
 */
class SigaaTodayWidgetProvider : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH_WIDGET) {
            SigaaSyncScheduler.runNow(context)
            refreshAll(context)
        }
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        for (appWidgetId in appWidgetIds) {
            updateWidget(context, appWidgetManager, appWidgetId)
        }
    }

    companion object {
        const val ACTION_REFRESH_WIDGET = "br.unir.sigaa.app.ACTION_REFRESH_WIDGET"

        fun refreshAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, SigaaTodayWidgetProvider::class.java))
            for (id in ids) {
                updateWidget(context, manager, id)
            }
            SigaaDeadlinesWidgetProvider.refreshAll(context)
        }

        private fun resolveAccentColor(context: Context, prefs: SessionPreferences, isDark: Boolean): Int {
            if (prefs.useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val resId = if (isDark) android.R.color.system_accent1_200 else android.R.color.system_accent1_600
                return runCatching { context.getColor(resId) }
                    .getOrDefault(SigaaColorTheme.fromSigaaId(prefs.sigaaThemeId).primaryHex.toArgb())
            }
            return SigaaColorTheme.fromSigaaId(prefs.sigaaThemeId).primaryHex.toArgb()
        }

        private fun dayNamePt(calDay: Int): String = when (calDay) {
            Calendar.MONDAY -> "Segunda"
            Calendar.TUESDAY -> "Terça"
            Calendar.WEDNESDAY -> "Quarta"
            Calendar.THURSDAY -> "Quinta"
            Calendar.FRIDAY -> "Sexta"
            Calendar.SATURDAY -> "Sábado"
            else -> "Domingo"
        }

        private fun updateWidget(context: Context, manager: AppWidgetManager, appWidgetId: Int) {
            val views = RemoteViews(context.packageName, R.layout.widget_sigaa_today)
            val cache = SigaaOfflineCache(context).load()
            val prefs = SessionPreferences(context)

            val systemDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
            val isDark = when (prefs.themeMode) {
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
                ThemeMode.SYSTEM -> systemDark
            }

            val seedAccent = resolveAccentColor(context, prefs, isDark)
            val surfaceBg = if (isDark) {
                ColorUtils.blendARGB(Color.parseColor("#16181D"), seedAccent, 0.14f)
            } else {
                ColorUtils.blendARGB(Color.parseColor("#FDFDFE"), seedAccent, 0.08f)
            }
            val innerCardBg = if (isDark) {
                ColorUtils.blendARGB(Color.parseColor("#21252D"), seedAccent, 0.18f)
            } else {
                ColorUtils.blendARGB(Color.WHITE, seedAccent, 0.04f)
            }
            val pillBg = if (isDark) {
                ColorUtils.blendARGB(Color.parseColor("#2A2F3A"), seedAccent, 0.34f)
            } else {
                ColorUtils.blendARGB(Color.WHITE, seedAccent, 0.16f)
            }
            val titleColor = if (isDark) {
                ColorUtils.blendARGB(Color.WHITE, seedAccent, 0.35f)
            } else {
                ColorUtils.blendARGB(Color.BLACK, seedAccent, 0.85f)
            }
            val primaryTextColor = if (isDark) Color.parseColor("#F1F4F8") else Color.parseColor("#191C20")
            val secondaryTextColor = if (isDark) Color.parseColor("#B5BFCC") else Color.parseColor("#546070")

            // Aplica tintes temáticos em todos os elementos do widget
            views.setInt(R.id.widget_bg_image, "setColorFilter", surfaceBg)
            views.setInt(R.id.widget_badge_bg, "setColorFilter", pillBg)
            views.setInt(R.id.widget_refresh_bg, "setColorFilter", pillBg)
            views.setInt(R.id.widget_slot_1_bg, "setColorFilter", innerCardBg)
            views.setInt(R.id.widget_slot_2_bg, "setColorFilter", innerCardBg)
            views.setInt(R.id.widget_slot_3_bg, "setColorFilter", innerCardBg)
            views.setInt(R.id.widget_btn_ru_bg, "setColorFilter", pillBg)
            views.setInt(R.id.widget_btn_schedule_bg, "setColorFilter", pillBg)
            views.setInt(R.id.widget_btn_activities_bg, "setColorFilter", pillBg)

            views.setTextColor(R.id.widget_title, titleColor)
            views.setTextColor(R.id.widget_subtitle, secondaryTextColor)
            views.setTextColor(R.id.widget_badge, titleColor)
            views.setTextColor(R.id.widget_refresh_icon, titleColor)
            views.setTextColor(R.id.widget_footer, secondaryTextColor)
            views.setTextColor(R.id.widget_btn_ru_txt, titleColor)
            views.setTextColor(R.id.widget_btn_schedule_txt, titleColor)
            views.setTextColor(R.id.widget_btn_activities_txt, titleColor)

            val pendingPosts = ActivityPlannerRepository(context).loadAll().filter { !it.completed }
            val now = Calendar.getInstance()
            val todayCalDay = now.get(Calendar.DAY_OF_WEEK)
            val nowMinutes = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
            val currentCourses = cache.courses.filter { SigaaScheduleDecoder.isCourseOngoingNow(it) }
            val allCurrentSlots = SigaaScheduleDecoder.decodeAllActiveOn(currentCourses)
            val todaySlots = allCurrentSlots.filter { it.dayOfWeek == todayCalDay }.sortedBy { it.timeRange }

            // Se hoje não houver aula, mostra automaticamente o próximo dia letivo com aulas!
            var displaySlots = todaySlots
            var isShowingToday = true
            var displayDayLabel = dayNamePt(todayCalDay)
            if (todaySlots.isEmpty() && allCurrentSlots.isNotEmpty()) {
                val orderedDays = (1..7).map { offset -> ((todayCalDay - 1 + offset) % 7) + 1 }
                val nextDay = orderedDays.firstOrNull { d -> allCurrentSlots.any { it.dayOfWeek == d } }
                if (nextDay != null) {
                    displaySlots = allCurrentSlots.filter { it.dayOfWeek == nextDay }.sortedBy { it.timeRange }
                    isShowingToday = false
                    displayDayLabel = dayNamePt(nextDay)
                }
            }

            fun slotCountdownPrefix(timeRange: String): String {
                if (!isShowingToday) return "▸"
                val m = Regex("""(\d{2}):(\d{2})\s*[-–]\s*(\d{2}):(\d{2})""").find(timeRange) ?: return "▸"
                val sh = m.groupValues[1].toIntOrNull() ?: return "▸"
                val sm = m.groupValues[2].toIntOrNull() ?: 0
                val eh = m.groupValues[3].toIntOrNull() ?: return "▸"
                val em = m.groupValues[4].toIntOrNull() ?: 0
                val startMin = sh * 60 + sm
                val endMin = eh * 60 + em
                return when {
                    nowMinutes in startMin..endMin -> "● AGORA"
                    startMin > nowMinutes -> {
                        val diff = startMin - nowMinutes
                        val h = diff / 60
                        val min = diff % 60
                        if (h > 0) "⏱ Em ${h}h${if (min > 0) "${min}m" else ""}" else "⏱ Em ${min}m"
                    }
                    else -> "✓"
                }
            }

            views.setTextViewText(
                R.id.widget_title,
                if (isShowingToday) "SIGAA UNIR • Hoje ($displayDayLabel)" else "Próximas aulas • $displayDayLabel",
            )
            views.setTextViewText(
                R.id.widget_subtitle,
                cache.profile?.let { "${it.course.take(28)} • ${currentCourses.size} turma(s)" }
                    ?: "${currentCourses.size} disciplina(s) em andamento",
            )
            views.setTextViewText(R.id.widget_badge, "${pendingPosts.size} pend.")

            val slotPairs = listOf(
                R.id.widget_slot_1_box to R.id.widget_slot_1,
                R.id.widget_slot_2_box to R.id.widget_slot_2,
                R.id.widget_slot_3_box to R.id.widget_slot_3,
            )

            if (displaySlots.isNotEmpty()) {
                slotPairs.forEachIndexed { idx, (boxId, textId) ->
                    val slot = displaySlots.getOrNull(idx)
                    if (slot != null) {
                        views.setViewVisibility(boxId, View.VISIBLE)
                        views.setTextColor(textId, primaryTextColor)
                        val prefix = slotCountdownPrefix(slot.timeRange)
                        views.setTextViewText(
                            textId,
                            "$prefix ${slot.timeRange} • ${slot.courseName.take(28)}${if (slot.location.isNotBlank()) "\n${slot.location}" else ""}",
                        )
                        val courseIntent = Intent(context, MainActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                            putExtra(SigaaNotificationCenter.EXTRA_COURSE_ID, slot.frontEndIdTurma)
                            putExtra(SigaaNotificationCenter.EXTRA_SECTION, "PRINCIPAL")
                        }
                        val slotPi = PendingIntent.getActivity(
                            context,
                            appWidgetId * 100 + idx + 1,
                            courseIntent,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                        )
                        views.setOnClickPendingIntent(boxId, slotPi)
                    } else {
                        views.setViewVisibility(boxId, View.GONE)
                    }
                }
            } else {
                views.setViewVisibility(R.id.widget_slot_1_box, View.VISIBLE)
                views.setViewVisibility(R.id.widget_slot_2_box, View.GONE)
                views.setViewVisibility(R.id.widget_slot_3_box, View.GONE)
                views.setTextColor(R.id.widget_slot_1, primaryTextColor)
                val emptyText = if (currentCourses.isNotEmpty()) {
                    "${currentCourses.size} disciplina(s) ativa(s) sem horário fixo cadastrado."
                } else {
                    "Abra o app para sincronizar suas turmas e horários."
                }
                views.setTextViewText(R.id.widget_slot_1, emptyText)
            }

            val nextSigaaTask = cache.courseDetails.values
                .flatMap { it.tasks.orEmpty() }
                .firstOrNull { !it.canViewSubmission && it.canSubmit && it.deliveryPeriod.isNotBlank() }
            val nextSigaaExam = cache.courseDetails.values
                .flatMap { it.exams.orEmpty() }
                .firstOrNull { it.date.isNotBlank() }
            val footer = pendingPosts.firstOrNull()?.let {
                "Próxima entrega: ${it.title} (${it.dueDate})"
            } ?: nextSigaaTask?.let {
                "Próxima tarefa: ${it.title.take(28)} (${it.deliveryPeriod.take(18)})"
            } ?: nextSigaaExam?.let {
                "Próxima prova: ${it.description.take(28)} (${it.date})"
            } ?: "Toque em uma aula ou use os atalhos abaixo"
            views.setTextViewText(R.id.widget_footer, footer)

            // Botão Atualizar
            val refreshIntent = Intent(context, SigaaTodayWidgetProvider::class.java).apply {
                action = ACTION_REFRESH_WIDGET
            }
            val refreshPi = PendingIntent.getBroadcast(
                context,
                appWidgetId * 100 + 9,
                refreshIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_refresh_btn, refreshPi)

            // Atalhos rápidos inferiores
            fun shortcutPendingIntent(reqOffset: Int, configure: Intent.() -> Unit): PendingIntent {
                val i = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    configure()
                }
                return PendingIntent.getActivity(
                    context,
                    appWidgetId * 100 + reqOffset,
                    i,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            }

            views.setOnClickPendingIntent(
                R.id.widget_btn_ru,
                shortcutPendingIntent(21) { putExtra(SigaaNotificationCenter.EXTRA_SHORTCUT_ACTION, "STUDENT_ID") },
            )
            views.setOnClickPendingIntent(
                R.id.widget_btn_schedule,
                shortcutPendingIntent(22) { putExtra(SigaaNotificationCenter.EXTRA_SHORTCUT_ACTION, "SCHEDULE") },
            )
            views.setOnClickPendingIntent(
                R.id.widget_btn_activities,
                shortcutPendingIntent(23) { putExtra(SigaaNotificationCenter.EXTRA_TAB, "ATIVIDADES") },
            )

            // Toque geral abre o app
            val openIntent = Intent(context, MainActivity::class.java)
            val pi = PendingIntent.getActivity(
                context,
                appWidgetId,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_root, pi)
            manager.updateAppWidget(appWidgetId, views)
        }
    }
}

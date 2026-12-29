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
import br.unir.sigaa.app.ui.theme.SigaaColorTheme

/**
 * Segundo Widget Compacto (3×2) focado exclusivamente em Próximas Entregas, Tarefas e Provas.
 * Acompanha automaticamente a cor do tema escolhido no app e o modo claro/escuro.
 */
class SigaaDeadlinesWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        for (id in appWidgetIds) {
            updateWidget(context, appWidgetManager, id)
        }
    }

    companion object {
        fun refreshAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, SigaaDeadlinesWidgetProvider::class.java))
            for (id in ids) {
                updateWidget(context, manager, id)
            }
        }

        private fun updateWidget(context: Context, manager: AppWidgetManager, appWidgetId: Int) {
            val views = RemoteViews(context.packageName, R.layout.widget_sigaa_deadlines)
            val prefs = SessionPreferences(context)
            val cache = SigaaOfflineCache(context).load()
            val planner = ActivityPlannerRepository(context).loadAll().filter { !it.completed }

            val systemDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
            val isDark = when (prefs.themeMode) {
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
                ThemeMode.SYSTEM -> systemDark
            }

            val seedAccent = if (prefs.useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val resId = if (isDark) android.R.color.system_accent1_200 else android.R.color.system_accent1_600
                runCatching { context.getColor(resId) }
                    .getOrDefault(SigaaColorTheme.fromSigaaId(prefs.sigaaThemeId).primaryHex.toArgb())
            } else {
                SigaaColorTheme.fromSigaaId(prefs.sigaaThemeId).primaryHex.toArgb()
            }

            val surfaceBg = if (isDark) {
                ColorUtils.blendARGB(Color.parseColor("#16181D"), seedAccent, 0.14f)
            } else {
                ColorUtils.blendARGB(Color.parseColor("#FDFDFE"), seedAccent, 0.08f)
            }
            val itemBg = if (isDark) {
                ColorUtils.blendARGB(Color.parseColor("#21252D"), seedAccent, 0.18f)
            } else {
                ColorUtils.blendARGB(Color.WHITE, seedAccent, 0.05f)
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
            val primaryText = if (isDark) Color.parseColor("#F1F4F8") else Color.parseColor("#191C20")

            views.setInt(R.id.dl_widget_bg, "setColorFilter", surfaceBg)
            views.setInt(R.id.dl_widget_badge_bg, "setColorFilter", pillBg)
            views.setInt(R.id.dl_item_1_bg, "setColorFilter", itemBg)
            views.setInt(R.id.dl_item_2_bg, "setColorFilter", itemBg)
            views.setInt(R.id.dl_item_3_bg, "setColorFilter", itemBg)
            views.setTextColor(R.id.dl_widget_title, titleColor)
            views.setTextColor(R.id.dl_widget_badge, titleColor)
            views.setTextColor(R.id.dl_item_1_txt, primaryText)
            views.setTextColor(R.id.dl_item_2_txt, primaryText)
            views.setTextColor(R.id.dl_item_3_txt, primaryText)

            val entries = buildList {
                planner.forEach { p ->
                    add("📌 ${p.title} • ${p.dueDate.ifBlank { p.courseCode }}")
                }
                cache.courseDetails.values.forEach { detail ->
                    detail.tasks.orEmpty()
                        .filter { !it.canViewSubmission && it.canSubmit }
                        .forEach { t -> add("📝 ${t.title} (${t.deliveryPeriod.take(16)})") }
                    detail.exams.orEmpty()
                        .filter { it.date.isNotBlank() }
                        .forEach { e -> add("📅 ${e.description} (${e.date})") }
                }
            }.distinct()

            views.setTextViewText(R.id.dl_widget_badge, "${entries.size}")

            val rows = listOf(
                R.id.dl_item_1_box to R.id.dl_item_1_txt,
                R.id.dl_item_2_box to R.id.dl_item_2_txt,
                R.id.dl_item_3_box to R.id.dl_item_3_txt,
            )
            if (entries.isEmpty()) {
                views.setViewVisibility(R.id.dl_item_1_box, View.VISIBLE)
                views.setViewVisibility(R.id.dl_item_2_box, View.GONE)
                views.setViewVisibility(R.id.dl_item_3_box, View.GONE)
                views.setTextViewText(R.id.dl_item_1_txt, "Tudo em dia! Nenhuma entrega pendente.")
            } else {
                rows.forEachIndexed { idx, (boxId, txtId) ->
                    val text = entries.getOrNull(idx)
                    if (text != null) {
                        views.setViewVisibility(boxId, View.VISIBLE)
                        views.setTextViewText(txtId, text)
                    } else {
                        views.setViewVisibility(boxId, View.GONE)
                    }
                }
            }

            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(SigaaNotificationCenter.EXTRA_TAB, "ATIVIDADES")
            }
            val openPi = PendingIntent.getActivity(
                context,
                appWidgetId * 100 + 50,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.dl_widget_root, openPi)

            manager.updateAppWidget(appWidgetId, views)
        }
    }
}

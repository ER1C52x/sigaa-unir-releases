package br.unir.sigaa.app.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import br.unir.sigaa.app.MainActivity
import br.unir.sigaa.app.R
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale
import java.util.UUID

@Serializable
enum class SigaaAlertCategory(val channelId: String, val label: String) {
    TAREFA("sigaa_tasks", "Tarefas & Trabalhos"),
    NOTA("sigaa_grades", "Notas & Avaliações"),
    NOTICIA("sigaa_news", "Notícias & Materiais"),
    MENSAGEM("sigaa_messages", "Caixa Postal"),
    LEMBRETE("sigaa_reminders", "Aulas & Lembretes"),
    ATUALIZACAO("sigaa_updates", "Atualizações do App"),
}

@Serializable
data class SigaaNotificationItem(
    val id: String = UUID.randomUUID().toString(),
    val category: SigaaAlertCategory,
    val title: String,
    val body: String,
    val courseName: String = "",
    val deepLinkCourseId: String? = null,
    val deepLinkSection: String? = null,
    val deepLinkTab: String? = null,
    val deepLinkPortalModule: String? = null,
    val timestampMillis: Long = System.currentTimeMillis(),
    val isRead: Boolean = false,
)

/**
 * Registro persistente de chaves de notificações já disparadas.
 *
 * Mantido separado da caixa de entrada (`notifications_inbox.json`) para que:
 * - Limpar o histórico visual de notificações NÃO faça avisos antigos reaparecerem;
 * - Atualizar o app ou reconectar a internet nunca reenvie notificações já entregues.
 */
class NotificationDedupeStore(
    private val storageFile: File,
    private val maxEntries: Int = 2000,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Any()

    companion object {
        private val WHITESPACE_REGEX = Regex("\\s+")

        private fun norm(text: String): String =
            text.trim().replace(WHITESPACE_REGEX, " ").lowercase(Locale.ROOT)

        fun buildContentKey(
            category: SigaaAlertCategory,
            title: String,
            body: String,
            courseName: String = "",
        ): String = "content:${category.name}|${norm(courseName)}|${norm(title)}|${norm(body)}"

        fun buildCanonicalKey(
            category: SigaaAlertCategory,
            title: String,
            body: String,
            courseName: String = "",
            explicitKey: String? = null,
        ): String {
            val clean = explicitKey?.trim().orEmpty()
            return if (clean.isNotEmpty()) {
                "key:${clean.lowercase(Locale.ROOT)}"
            } else {
                buildContentKey(category, title, body, courseName)
            }
        }
    }

    fun loadAll(): LinkedHashSet<String> = synchronized(lock) {
        loadAllLocked()
    }

    fun containsAny(vararg keys: String): Boolean = synchronized(lock) {
        val existing = loadAllLocked()
        keys.any { it.isNotBlank() && it in existing }
    }

    /**
     * Registra todas as chaves fornecidas caso nenhuma delas já exista.
     * Retorna `true` se era uma notificação inédita (agora salva em disco) ou `false` se duplicada.
     */
    fun markIfAllNew(vararg keys: String): Boolean = synchronized(lock) {
        val validKeys = keys.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (validKeys.isEmpty()) return false
        val existing = loadAllLocked()
        if (validKeys.any { it in existing }) {
            return false
        }
        existing.addAll(validKeys)
        saveLocked(existing)
        true
    }

    fun seedKeys(keys: Collection<String>) = synchronized(lock) {
        if (keys.isEmpty()) return
        val existing = loadAllLocked()
        var changed = false
        keys.forEach { k ->
            val trimmed = k.trim()
            if (trimmed.isNotEmpty() && existing.add(trimmed)) {
                changed = true
            }
        }
        if (changed) saveLocked(existing)
    }

    private fun loadAllLocked(): LinkedHashSet<String> {
        if (!storageFile.exists()) return LinkedHashSet()
        val parsed = runCatching {
            json.decodeFromString<List<String>>(storageFile.readText())
        }.getOrDefault(emptyList())
        return LinkedHashSet(parsed)
    }

    private fun saveLocked(keys: LinkedHashSet<String>) {
        val trimmed = if (keys.size > maxEntries) {
            keys.toList().takeLast(maxEntries)
        } else {
            keys.toList()
        }
        runCatching {
            storageFile.parentFile?.mkdirs()
            val tmp = File(storageFile.parentFile, "${storageFile.name}.tmp")
            tmp.writeText(json.encodeToString(trimmed))
            if (!tmp.renameTo(storageFile)) {
                storageFile.writeText(json.encodeToString(trimmed))
                tmp.delete()
            }
        }
    }
}

class SigaaNotificationCenter(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }
    private val inboxFile = File(context.filesDir, "notifications_inbox.json")
    private val dedupeStore = NotificationDedupeStore(File(context.filesDir, "sent_notification_keys.json"))

    companion object {
        const val EXTRA_COURSE_ID = "extra_course_id"
        const val EXTRA_SECTION = "extra_section"
        const val EXTRA_TAB = "extra_tab"
        const val EXTRA_PORTAL_MODULE = "extra_portal_module"
        const val EXTRA_SHORTCUT_ACTION = "extra_shortcut_action"
    }

    fun isInsideQuietHours(nowHour: Int = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)): Boolean {
        val prefs = br.unir.sigaa.app.data.SessionPreferences(context)
        if (!prefs.quietHoursEnabled) return false
        val start = prefs.quietStartHour
        val end = prefs.quietEndHour
        return if (start < end) {
            nowHour in start until end
        } else {
            nowHour >= start || nowHour < end
        }
    }

    fun ensureChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channels = listOf(
            NotificationChannel(
                SigaaAlertCategory.TAREFA.channelId,
                "Tarefas e Trabalhos",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Alertas de novas tarefas, trabalhos abertos e correções no SIGAA."
            },
            NotificationChannel(
                SigaaAlertCategory.NOTA.channelId,
                "Notas e Avaliações",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Alertas de notas lançadas, médias atualizadas e novas provas agendadas."
            },
            NotificationChannel(
                SigaaAlertCategory.NOTICIA.channelId,
                "Notícias e Materiais",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Avisos de notícias publicadas e novos arquivos/slides das disciplinas."
            },
            NotificationChannel(
                SigaaAlertCategory.MENSAGEM.channelId,
                "Caixa Postal",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Alertas de novas mensagens recebidas na Caixa Postal do SIGAA."
            },
            NotificationChannel(
                SigaaAlertCategory.LEMBRETE.channelId,
                "Aulas e Lembretes de Prazo",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Alertas de próxima aula do dia e lembretes de prazos cadastrados no app."
            },
            NotificationChannel(
                SigaaAlertCategory.ATUALIZACAO.channelId,
                "Atualizações do Aplicativo",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Avisos quando uma nova versão do aplicativo SIGAA UNIR está disponível."
            },
        )
        channels.forEach { manager.createNotificationChannel(it) }
    }

    fun loadInbox(): List<SigaaNotificationItem> {
        if (!inboxFile.exists()) return emptyList()
        return runCatching {
            json.decodeFromString<List<SigaaNotificationItem>>(inboxFile.readText())
        }.getOrDefault(emptyList())
            .sortedByDescending { it.timestampMillis }
    }

    fun markAllRead(): List<SigaaNotificationItem> {
        val updated = loadInbox().map { it.copy(isRead = true) }
        saveInbox(updated)
        return updated
    }

    fun clearInbox(): List<SigaaNotificationItem> {
        // Garante que itens existentes já estejam salvos no registro permanente antes de limpar o histórico visual
        seedExistingInboxIntoDedupe()
        saveInbox(emptyList())
        return emptyList()
    }

    fun seedExistingInboxIntoDedupe() {
        val inbox = loadInbox()
        if (inbox.isEmpty()) return
        val keys = inbox.map { item ->
            NotificationDedupeStore.buildContentKey(
                category = item.category,
                title = item.title,
                body = item.body,
                courseName = item.courseName,
            )
        }
        dedupeStore.seedKeys(keys)
    }

    fun postNotification(
        category: SigaaAlertCategory,
        title: String,
        body: String,
        courseName: String = "",
        deepLinkCourseId: String? = null,
        deepLinkSection: String? = null,
        deepLinkTab: String? = null,
        deepLinkPortalModule: String? = null,
        dedupeKey: String? = null,
        allowRepeat: Boolean = false,
    ): SigaaNotificationItem? {
        ensureChannels()

        val canonicalKey = NotificationDedupeStore.buildCanonicalKey(
            category = category,
            title = title,
            body = body,
            courseName = courseName,
            explicitKey = dedupeKey,
        )
        val contentKey = NotificationDedupeStore.buildContentKey(
            category = category,
            title = title,
            body = body,
            courseName = courseName,
        )

        if (!allowRepeat) {
            seedExistingInboxIntoDedupe()
            if (!dedupeStore.markIfAllNew(canonicalKey, contentKey)) {
                return null
            }
        }

        val item = SigaaNotificationItem(
            category = category,
            title = title,
            body = body,
            courseName = courseName,
            deepLinkCourseId = deepLinkCourseId,
            deepLinkSection = deepLinkSection,
            deepLinkTab = deepLinkTab,
            deepLinkPortalModule = deepLinkPortalModule,
        )
        val updated = (listOf(item) + loadInbox()).take(80)
        saveInbox(updated)

        // Salva no histórico interno, mas não acorda o usuário no sistema durante o horário silencioso
        if (canPostSystemNotification() && (!isInsideQuietHours() || allowRepeat)) {
            val notificationId = if (allowRepeat) item.id.hashCode() else canonicalKey.hashCode()
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                deepLinkCourseId?.let { putExtra(EXTRA_COURSE_ID, it) }
                deepLinkSection?.let { putExtra(EXTRA_SECTION, it) }
                deepLinkTab?.let { putExtra(EXTRA_TAB, it) }
                deepLinkPortalModule?.let { putExtra(EXTRA_PORTAL_MODULE, it) }
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                notificationId,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val accentColorInt = runCatching {
                val prefs = br.unir.sigaa.app.data.SessionPreferences(context)
                val themeColor = br.unir.sigaa.app.ui.theme.SigaaColorTheme.fromSigaaId(prefs.sigaaThemeId).primaryHex
                android.graphics.Color.argb(
                    (themeColor.alpha * 255).toInt(),
                    (themeColor.red * 255).toInt(),
                    (themeColor.green * 255).toInt(),
                    (themeColor.blue * 255).toInt(),
                )
            }.getOrDefault(0xFF00579B.toInt())

            val notification = NotificationCompat.Builder(context, category.channelId)
                .setSmallIcon(R.drawable.ic_stat_sigaa)
                .setColor(accentColorInt)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setSubText(courseName.ifBlank { category.label })
                .setPriority(
                    if (category == SigaaAlertCategory.TAREFA || category == SigaaAlertCategory.NOTA || category == SigaaAlertCategory.MENSAGEM) {
                        NotificationCompat.PRIORITY_HIGH
                    } else {
                        NotificationCompat.PRIORITY_DEFAULT
                    }
                )
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .build()

            runCatching {
                NotificationManagerCompat.from(context).notify(notificationId, notification)
            }
        }
        return item
    }

    /**
     * Dispara uma notificação única por versão (`versionCode`) quando há atualização disponível
     * em `latest.json`, abrindo diretamente a página de download ao tocar.
     */
    fun postAppUpdateNotification(update: br.unir.sigaa.app.data.AppUpdateInfo): SigaaNotificationItem? {
        ensureChannels()
        val dedupeKey = "app_update_v${update.versionCode}"
        val title = "Nova atualização disponível • v${update.versionName}"
        val body = update.summary.ifBlank {
            "Uma nova versão do SIGAA UNIR está pronta para baixar."
        }
        val canonicalKey = NotificationDedupeStore.buildCanonicalKey(
            category = SigaaAlertCategory.ATUALIZACAO,
            title = title,
            body = body,
            courseName = "Atualização do App",
            explicitKey = dedupeKey,
        )
        val contentKey = NotificationDedupeStore.buildContentKey(
            category = SigaaAlertCategory.ATUALIZACAO,
            title = title,
            body = body,
            courseName = "Atualização do App",
        )
        seedExistingInboxIntoDedupe()
        if (!dedupeStore.markIfAllNew(canonicalKey, contentKey)) {
            return null
        }

        val item = SigaaNotificationItem(
            category = SigaaAlertCategory.ATUALIZACAO,
            title = title,
            body = body,
            courseName = "SIGAA UNIR v${update.versionName}",
        )
        saveInbox((listOf(item) + loadInbox()).take(80))

        if (canPostSystemNotification() && !isInsideQuietHours()) {
            val notificationId = canonicalKey.hashCode()
            val openIntent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(update.targetOpenUrl)).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                notificationId,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val accentColorInt = runCatching {
                val prefs = br.unir.sigaa.app.data.SessionPreferences(context)
                val themeColor = br.unir.sigaa.app.ui.theme.SigaaColorTheme.fromSigaaId(prefs.sigaaThemeId).primaryHex
                android.graphics.Color.argb(
                    (themeColor.alpha * 255).toInt(),
                    (themeColor.red * 255).toInt(),
                    (themeColor.green * 255).toInt(),
                    (themeColor.blue * 255).toInt(),
                )
            }.getOrDefault(0xFF404E82.toInt())

            val notification = NotificationCompat.Builder(context, SigaaAlertCategory.ATUALIZACAO.channelId)
                .setSmallIcon(R.drawable.ic_stat_sigaa)
                .setColor(accentColorInt)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setSubText("Atualização do App")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .build()

            runCatching {
                NotificationManagerCompat.from(context).notify(notificationId, notification)
            }
        }
        return item
    }

    private fun canPostSystemNotification(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        }
        return true
    }

    private fun saveInbox(items: List<SigaaNotificationItem>) {
        runCatching {
            val tmp = File(inboxFile.parentFile, "${inboxFile.name}.tmp")
            tmp.writeText(json.encodeToString(items))
            if (!tmp.renameTo(inboxFile)) {
                inboxFile.writeText(json.encodeToString(items))
                tmp.delete()
            }
        }
    }
}

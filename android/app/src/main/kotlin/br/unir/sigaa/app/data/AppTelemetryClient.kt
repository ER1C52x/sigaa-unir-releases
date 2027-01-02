package br.unir.sigaa.app.data

import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Cliente leve de telemetria técnica 100% anônima via Cloud Firestore REST API (projeto sigaa-8ee0a).
 *
 * Política estrita de privacidade (LGPD / minimização de dados):
 * - NUNCA coleta, armazena ou envia nome, curso, senha, CPF, matrícula, notas, frequência,
 *   mensagens ou arquivos.
 * - Envia exclusivamente metadados técnicos anônimos (UUID aleatório da instalação, versão do app,
 *   tipo Celular/Tablet, modelo do aparelho, versão do Android, contagem de acessos e datas)
 *   para suporte técnico e otimização de interface/compatibilidade.
 * - Todo registro inclui `expiresAt` (Timestamp de 30 dias a partir do último acesso) para
 *   exclusão automática após 30 dias de inatividade, restando apenas contagem numérica agregada.
 * - O usuário pode desativar e apagar imediatamente seus dados no menu Aviso de Privacidade.
 */
object AppTelemetryClient {
    private const val PROJECT_ID = "sigaa-8ee0a"
    private const val COLLECTION = "app_telemetry"
    private const val TIMEOUT_MS = 8_000
    private const val RETENTION_DAYS_MS = 30L * 24L * 60L * 60L * 1000L

    private fun formatUtcIso(millis: Long): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return fmt.format(Date(millis))
    }

    private fun detectDeviceType(context: Context): String {
        val swDp = context.resources.configuration.smallestScreenWidthDp
        return if (swDp >= 600) "Tablet" else "Celular"
    }

    private fun deviceModelLabel(): String {
        val manufacturer = Build.MANUFACTURER.orEmpty().trim()
        val model = Build.MODEL.orEmpty().trim()
        val combined = when {
            manufacturer.isBlank() -> model
            model.startsWith(manufacturer, ignoreCase = true) -> model
            else -> "${manufacturer.replaceFirstChar { it.uppercase(Locale.ROOT) }} $model"
        }
        return combined.take(80)
    }

    private fun androidVersionLabel(): String =
        "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})".take(32)

    /**
     * Registra um acesso técnico 100% anônimo (respeitando [SessionPreferences.telemetryEnabled]).
     */
    suspend fun recordAnonymousSession(
        context: Context,
        prefs: SessionPreferences,
        appVersion: String,
        versionCode: Int,
    ): Boolean = withContext(Dispatchers.IO) {
        if (!prefs.telemetryEnabled) return@withContext false
        runCatching {
            val installId = prefs.installId
            val nowMs = System.currentTimeMillis()
            val nowIso = formatUtcIso(nowMs)
            val expiresIso = formatUtcIso(nowMs + RETENTION_DAYS_MS)
            val firstSeen = prefs.telemetryFirstSeenIso.takeIf { it.length in 10..40 } ?: nowIso.also {
                prefs.telemetryFirstSeenIso = it
            }
            val newCount = (prefs.telemetryLoginCount + 1).coerceIn(1, 1_000_000)
            prefs.telemetryLoginCount = newCount

            val safeVersion = appVersion.trim().ifBlank { "4.12.2" }.take(24)
            val safeVersionCode = versionCode.coerceIn(1, 99_999)
            val deviceType = detectDeviceType(context)

            val fields = JSONObject().apply {
                put("installId", JSONObject().put("stringValue", installId))
                put("appVersion", JSONObject().put("stringValue", safeVersion))
                put("versionCode", JSONObject().put("integerValue", safeVersionCode.toString()))
                put("deviceType", JSONObject().put("stringValue", deviceType))
                put("deviceModel", JSONObject().put("stringValue", deviceModelLabel()))
                put("androidVersion", JSONObject().put("stringValue", androidVersionLabel()))
                put("loginCount", JSONObject().put("integerValue", newCount.toString()))
                put("firstSeenAt", JSONObject().put("stringValue", firstSeen))
                put("lastSeenAt", JSONObject().put("stringValue", nowIso))
                put("expiresAt", JSONObject().put("timestampValue", expiresIso))
            }
            val payload = JSONObject().put("fields", fields).toString()

            val endpoint = "https://firestore.googleapis.com/v1/projects/$PROJECT_ID/databases/(default)/documents/$COLLECTION/$installId"
            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "PATCH"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("Accept", "application/json")
            }
            try {
                conn.outputStream.use { os ->
                    os.write(payload.toByteArray(Charsets.UTF_8))
                }
                conn.responseCode in 200..299
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(false)
    }

    /**
     * Desativa a coleta e apaga imediatamente o documento técnico desta instalação no Firestore.
     * Retorna true se o documento foi removido (ou já não existia).
     */
    suspend fun disableAndDeleteMyData(prefs: SessionPreferences): Boolean = withContext(Dispatchers.IO) {
        val existingId = prefs.getExistingInstallIdOrNull()
        prefs.resetTelemetryState()
        if (existingId.isNullOrBlank()) return@withContext true

        runCatching {
            val endpoint = "https://firestore.googleapis.com/v1/projects/$PROJECT_ID/databases/(default)/documents/$COLLECTION/$existingId"
            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "DELETE"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("Accept", "application/json")
            }
            try {
                val code = conn.responseCode
                code in 200..299 || code == 404
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(false)
    }
}

package br.unir.sigaa.app.data

import br.unir.sigaa.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.HttpURLConnection
import java.net.URL

@Serializable
data class AppUpdateInfo(
    val versionCode: Int = 0,
    val versionName: String = "",
    val releaseDate: String = "",
    val apkSize: String = "",
    val downloadUrl: String = "",
    val pageUrl: String = AppUpdateChecker.DOWNLOAD_PAGE_URL,
    val mandatory: Boolean = false,
    val title: String = "",
    val summary: String = "",
    val changelog: List<String> = emptyList(),
) {
    val targetOpenUrl: String
        get() = pageUrl.ifBlank { downloadUrl }.ifBlank { AppUpdateChecker.DOWNLOAD_PAGE_URL }
}

/**
 * Consulta o manifesto `latest.json` hospedado no Firebase Hosting (`sigaa-8ee0a.web.app`)
 * para detectar novas versões do aplicativo Android.
 */
object AppUpdateChecker {
    const val DOWNLOAD_PAGE_URL = "https://sigaa-8ee0a.web.app"
    const val LATEST_JSON_URL = "https://sigaa-8ee0a.web.app/latest.json"

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun checkForUpdate(
        currentVersionCode: Int = BuildConfig.VERSION_CODE,
    ): AppUpdateInfo? = withContext(Dispatchers.IO) {
        runCatching {
            val url = URL("$LATEST_JSON_URL?t=${System.currentTimeMillis()}")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 8_000
                useCaches = false
                setRequestProperty("Cache-Control", "no-cache")
                setRequestProperty("Accept", "application/json")
            }
            try {
                if (conn.responseCode !in 200..299) return@runCatching null
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                if (body.isBlank()) return@runCatching null
                val info = json.decodeFromString<AppUpdateInfo>(body)
                if (info.versionCode > currentVersionCode && info.versionName.isNotBlank()) {
                    info
                } else {
                    null
                }
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }
}

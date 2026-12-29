package br.unir.sigaa.app.data

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class OfflineDownloadedEntry(
    val id: String,
    val courseCode: String,
    val courseName: String,
    val fileName: String,
    val mimeType: String,
    val localPath: String,
    val sizeBytes: Long,
    val downloadedAtMillis: Long = System.currentTimeMillis(),
)

/**
 * Gerenciador persistente de arquivos baixados para Modo Estudo Offline.
 * Organiza os arquivos salvos por disciplina para leitura instantânea sem internet.
 */
class OfflineDownloadsRepository(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }
    private val indexFile = File(context.filesDir, "offline_downloads_index.json")
    private val studyDir = File(context.filesDir, "offline_study").apply { mkdirs() }

    fun loadAll(): List<OfflineDownloadedEntry> {
        if (!indexFile.exists()) return emptyList()
        val parsed = runCatching {
            json.decodeFromString<List<OfflineDownloadedEntry>>(indexFile.readText())
        }.getOrDefault(emptyList())
        return parsed.filter { File(it.localPath).exists() }
            .sortedByDescending { it.downloadedAtMillis }
    }

    fun registerFile(
        courseCode: String,
        courseName: String,
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
    ): OfflineDownloadedEntry {
        val safeCourse = courseCode.ifBlank { "GERAL" }.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val safeFile = fileName.replace(Regex("[^a-zA-Z0-9._\\- ]"), "_").take(120).ifBlank { "arquivo.bin" }
        val courseDir = File(studyDir, safeCourse).apply { mkdirs() }
        val target = File(courseDir, safeFile)
        target.writeBytes(bytes)

        val id = "${safeCourse}_${safeFile}"
        val entry = OfflineDownloadedEntry(
            id = id,
            courseCode = courseCode.ifBlank { "GERAL" },
            courseName = courseName.ifBlank { "Documentos & Anexos" },
            fileName = fileName,
            mimeType = mimeType,
            localPath = target.absolutePath,
            sizeBytes = bytes.size.toLong(),
            downloadedAtMillis = System.currentTimeMillis(),
        )
        val current = loadAll().filterNot { it.id == id }
        saveAll(listOf(entry) + current)
        return entry
    }

    fun deleteEntry(id: String): List<OfflineDownloadedEntry> {
        val current = loadAll()
        current.firstOrNull { it.id == id }?.let { entry ->
            runCatching { File(entry.localPath).delete() }
        }
        val next = current.filterNot { it.id == id }
        saveAll(next)
        return next
    }

    fun clearAll(): List<OfflineDownloadedEntry> {
        loadAll().forEach { entry -> runCatching { File(entry.localPath).delete() } }
        saveAll(emptyList())
        return emptyList()
    }

    fun totalSizeBytes(): Long = loadAll().sumOf { it.sizeBytes }

    private fun saveAll(entries: List<OfflineDownloadedEntry>) {
        runCatching {
            indexFile.writeText(json.encodeToString(entries))
        }
    }
}

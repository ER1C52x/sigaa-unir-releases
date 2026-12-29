package br.unir.sigaa.app.data

import android.content.Context
import org.json.JSONObject
import java.io.File

enum class OfficialDocumentKey(
    val key: String,
    val defaultTitle: String,
    val defaultFileName: String,
) {
    TRANSCRIPT("transcript", "Histórico Acadêmico", "historico_academico_unir.pdf"),
    ENROLLMENT_CERT("enrollment_cert", "Declaração de Vínculo", "declaracao_vinculo_unir.pdf"),
    ENROLLMENT_PROOF("enrollment_proof", "Atestado de Matrícula", "atestado_matricula_unir.pdf"),
    LIBRARY_CLEARANCE("library_clearance", "Declaração de Quitação da Biblioteca", "quitacao_biblioteca_unir.pdf"),
    PRIORITY_CERT("priority_cert", "Atestado de Aluno Prioritário", "atestado_prioritario_unir.pdf"),
}

data class CachedOfficialDocumentInfo(
    val key: String,
    val title: String,
    val fileName: String,
    val mimeType: String,
    val filePath: String,
    val sizeBytes: Long,
    val savedAtMillis: Long,
) {
    fun file(): File = File(filePath)
    fun exists(): Boolean = file().let { it.exists() && it.length() > 0L }
}

/**
 * Cache persistente em disco dos Documentos Oficiais em PDF (Histórico, Declaração de Vínculo,
 * Atestado de Matrícula, etc.) para abertura instantânea mesmo sem internet.
 */
class OfficialDocumentsCache(context: Context) {
    private val docsDir = File(context.filesDir, "official_docs_cache").apply { mkdirs() }
    private val indexFile = File(docsDir, "index.json")

    @Synchronized
    fun save(
        docKey: OfficialDocumentKey,
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
    ): CachedOfficialDocumentInfo {
        val safeExt = when {
            fileName.contains('.') -> fileName.substringAfterLast('.').lowercase().take(8)
            mimeType.contains("pdf", true) -> "pdf"
            mimeType.contains("html", true) -> "html"
            else -> "pdf"
        }
        val target = File(docsDir, "${docKey.key}.$safeExt")
        target.writeBytes(bytes)
        val now = System.currentTimeMillis()
        val info = CachedOfficialDocumentInfo(
            key = docKey.key,
            title = docKey.defaultTitle,
            fileName = fileName.ifBlank { docKey.defaultFileName },
            mimeType = mimeType.ifBlank { "application/pdf" },
            filePath = target.absolutePath,
            sizeBytes = target.length(),
            savedAtMillis = now,
        )
        val map = loadAll().toMutableMap()
        map[docKey.key] = info
        persistIndex(map)
        return info
    }

    @Synchronized
    fun loadAll(): Map<String, CachedOfficialDocumentInfo> {
        if (!indexFile.exists()) return emptyMap()
        return runCatching {
            val root = JSONObject(indexFile.readText())
            val out = LinkedHashMap<String, CachedOfficialDocumentInfo>()
            val keys = root.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val obj = root.optJSONObject(k) ?: continue
                val info = CachedOfficialDocumentInfo(
                    key = k,
                    title = obj.optString("title"),
                    fileName = obj.optString("fileName"),
                    mimeType = obj.optString("mimeType", "application/pdf"),
                    filePath = obj.optString("filePath"),
                    sizeBytes = obj.optLong("sizeBytes", 0L),
                    savedAtMillis = obj.optLong("savedAtMillis", 0L),
                )
                if (info.exists()) out[k] = info
            }
            out
        }.getOrDefault(emptyMap())
    }

    fun get(docKey: OfficialDocumentKey): CachedOfficialDocumentInfo? = loadAll()[docKey.key]

    @Synchronized
    fun clear() {
        runCatching {
            docsDir.listFiles()?.forEach { it.delete() }
        }
    }

    fun totalSizeBytes(): Long =
        docsDir.listFiles()?.filter { it.isFile && it.name != "index.json" }?.sumOf { it.length() } ?: 0L

    private fun persistIndex(map: Map<String, CachedOfficialDocumentInfo>) {
        runCatching {
            val root = JSONObject()
            map.forEach { (k, v) ->
                root.put(
                    k,
                    JSONObject().apply {
                        put("title", v.title)
                        put("fileName", v.fileName)
                        put("mimeType", v.mimeType)
                        put("filePath", v.filePath)
                        put("sizeBytes", v.sizeBytes)
                        put("savedAtMillis", v.savedAtMillis)
                    }
                )
            }
            indexFile.writeText(root.toString())
        }
    }
}

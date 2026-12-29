package br.unir.sigaa.app.data

import android.content.Context
import java.io.File
import java.security.MessageDigest

/**
 * Cache persistente em disco (`cacheDir/avatars/`) para fotos de perfil e participantes,
 * garantindo exibição imediata em 0ms (inclusive em Modo Offline).
 */
class DiskAvatarCache(context: Context) {
    private val dir = File(context.cacheDir, "avatars").apply { mkdirs() }

    private fun keyFor(url: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(url.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }.take(28) + ".img"
    }

    fun get(url: String): ByteArray? {
        if (url.isBlank()) return null
        val f = File(dir, keyFor(url))
        if (!f.exists() || f.length() < 64L) return null
        return runCatching { f.readBytes() }.getOrNull()
    }

    fun put(url: String, bytes: ByteArray) {
        if (url.isBlank() || bytes.size < 64) return
        runCatching {
            File(dir, keyFor(url)).writeBytes(bytes)
        }
    }

    fun clear() {
        runCatching {
            dir.listFiles()?.forEach { it.delete() }
        }
    }

    fun totalSizeBytes(): Long = runCatching {
        dir.listFiles()?.sumOf { it.length() } ?: 0L
    }.getOrDefault(0L)
}

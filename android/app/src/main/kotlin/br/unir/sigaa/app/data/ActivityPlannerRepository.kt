package br.unir.sigaa.app.data

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

@Serializable
enum class AcademicPostType(val label: String) {
    ATIVIDADE("Atividade"),
    TRABALHO("Trabalho"),
    AVALIACAO("Avaliação"),
}

@Serializable
data class AcademicPost(
    val id: String = UUID.randomUUID().toString(),
    val type: AcademicPostType,
    val title: String,
    val courseCode: String,
    val courseName: String,
    val dueDate: String,
    val dueTime: String = "",
    val weightOrScore: String = "",
    val description: String = "",
    val attachmentName: String? = null,
    val attachmentUri: String? = null,
    val completed: Boolean = false,
    val submittedToSigaa: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis(),
)

/**
 * Repositório local persistente em JSON para postagem e acompanhamento de
 * Atividades, Trabalhos e Avaliações do aluno no celular (além do envio direto ao SIGAA).
 */
class ActivityPlannerRepository(context: Context) {
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
    }
    private val storeFile = File(context.filesDir, "academic_posts.json")

    fun loadAll(): List<AcademicPost> {
        if (!storeFile.exists()) return emptyList()
        val raw = runCatching {
            json.decodeFromString<List<AcademicPost>>(storeFile.readText())
        }.getOrDefault(emptyList())
        val cleaned = raw.filterNot { post ->
            (post.courseCode.equals("UNIR", ignoreCase = true) &&
                post.courseName.contains("Calendário Acadêmico", ignoreCase = true)) ||
                post.description.startsWith("Datas Gerais:", ignoreCase = true)
        }
        if (cleaned.size != raw.size) {
            save(cleaned)
        }
        return cleaned
            .sortedWith(compareBy<AcademicPost> { it.completed }.thenByDescending { it.createdAtMillis })
    }

    fun upsert(post: AcademicPost): List<AcademicPost> {
        val current = loadAll().toMutableList()
        val idx = current.indexOfFirst { it.id == post.id }
        if (idx >= 0) current[idx] = post else current.add(0, post)
        save(current)
        return loadAll()
    }

    fun toggleCompleted(postId: String): List<AcademicPost> {
        val current = loadAll().map {
            if (it.id == postId) it.copy(completed = !it.completed) else it
        }
        save(current)
        return loadAll()
    }

    fun delete(postId: String): List<AcademicPost> {
        val current = loadAll().filterNot { it.id == postId }
        save(current)
        return loadAll()
    }

    private fun save(posts: List<AcademicPost>) {
        runCatching {
            storeFile.writeText(json.encodeToString(posts))
        }
    }
}

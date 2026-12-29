package br.unir.sigaa.app.data

import br.unir.sigaa.app.CourseSection
import br.unir.sigaa.app.MainUiState
import java.text.Normalizer
import java.util.Locale

enum class GlobalSearchCategory(val label: String) {
    COURSE("Disciplina"),
    ACTIVITY("Atividade"),
    NEWS("Notícia"),
    MATERIAL("Material"),
    OFFLINE_FILE("Baixado Offline"),
    MAIL("Caixa Postal"),
    PARTICIPANT("Participante"),
}

data class GlobalSearchResult(
    val id: String,
    val category: GlobalSearchCategory,
    val title: String,
    val subtitle: String,
    val badge: String = "",
    val courseId: String? = null,
    val courseSection: CourseSection? = null,
    val offlineFilePath: String? = null,
    val offlineMimeType: String? = null,
    val openMailbox: Boolean = false,
)

/**
 * Motor flexível de correspondência textual para buscas no app:
 * - Ignora acentos, cedilha, maiúsculas/minúsculas e pontuação (ex.: "botanica" acha "Botânica", "estatistica" acha "Estatística").
 * - Suporta múltiplos termos em qualquer ordem (ex.: "2026 solo" acha "Ciência do Solo • 2026.1").
 * - Suporta equivalência entre numerais arábicos e romanos (ex.: "calculo 2" acha "Cálculo II", "fisica 1" acha "Física I").
 * - Suporta códigos sem espaços/hífens (ex.: "agro101" acha "AGRO-101" ou "AGRO 101").
 * - Suporta iniciais/siglas (ex.: "fga" acha "Física Geral Aplicada").
 * - Tolera pequenos erros de digitação (distância de edição Levenshtein 1–2 em palavras maiores).
 */
object FlexibleSearchMatcher {
    private val DIACRITICS = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val NON_ALNUM_SPACE = Regex("[^a-z0-9]+")
    private val ARABIC_TO_ROMAN = mapOf(
        "1" to "i", "2" to "ii", "3" to "iii", "4" to "iv", "5" to "v", "6" to "vi", "7" to "vii", "8" to "viii",
    )
    private val ROMAN_TO_ARABIC = ARABIC_TO_ROMAN.entries.associate { (k, v) -> v to k }

    fun normalize(text: String): String {
        if (text.isBlank()) return ""
        val nfd = Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        val noAccents = DIACRITICS.replace(nfd, "")
        return NON_ALNUM_SPACE.replace(noAccents, " ").trim()
    }

    fun compact(text: String): String = normalize(text).replace(" ", "")

    fun matches(query: String, primary: String, vararg secondary: String): Boolean {
        if (query.isBlank()) return true
        return scoreMatch(query, primary, *secondary) > 0
    }

    fun scoreMatch(query: String, primary: String, vararg secondary: String): Int {
        val normQuery = normalize(query)
        if (normQuery.isEmpty()) return 0

        val normPrimary = normalize(primary)
        val normSecondaryList = secondary.map { normalize(it) }.filter { it.isNotEmpty() }
        val combinedNorm = (listOf(normPrimary) + normSecondaryList).filter { it.isNotEmpty() }.joinToString(" ")
        if (combinedNorm.isEmpty()) return 0

        val compactQuery = normQuery.replace(" ", "")
        val combinedCompact = combinedNorm.replace(" ", "")
        val primaryCompact = normPrimary.replace(" ", "")

        val queryTokens = normQuery.split(" ").filter { it.isNotEmpty() }
        val primaryWords = normPrimary.split(" ").filter { it.isNotEmpty() }
        val allWords = combinedNorm.split(" ").filter { it.isNotEmpty() }
        val primaryInitials = primaryWords.mapNotNull { it.firstOrNull() }.joinToString("")

        // Atalho de alta relevância: frase exata ou sigla exata
        var bonus = 0
        if (normPrimary == normQuery || primaryCompact == compactQuery) bonus += 120
        else if (normPrimary.startsWith(normQuery) || primaryCompact.startsWith(compactQuery)) bonus += 75
        else if (normQuery in normPrimary) bonus += 55
        else if (compactQuery.length >= 2 && compactQuery in primaryCompact) bonus += 48
        else if (normQuery in combinedNorm) bonus += 32
        else if (compactQuery.length >= 2 && compactQuery in combinedCompact) bonus += 28

        if (compactQuery.length in 2..6 && primaryInitials.startsWith(compactQuery)) {
            bonus += 36
        }

        // Se consulta tiver apenas 1 caractere, exige início de palavra/código no campo principal ou secundário
        if (compactQuery.length == 1) {
            return if (primaryWords.any { it.startsWith(compactQuery) }) 40 + bonus
            else if (allWords.any { it.startsWith(compactQuery) }) 20 + bonus
            else 0
        }

        var tokenScoreSum = 0
        for (token in queryTokens) {
            val tokenScore = scoreSingleToken(
                token = token,
                normPrimary = normPrimary,
                primaryWords = primaryWords,
                primaryCompact = primaryCompact,
                combinedNorm = combinedNorm,
                allWords = allWords,
                combinedCompact = combinedCompact,
                primaryInitials = primaryInitials,
            )
            if (tokenScore <= 0) return 0
            tokenScoreSum += tokenScore
        }
        return tokenScoreSum + bonus
    }

    private fun scoreSingleToken(
        token: String,
        normPrimary: String,
        primaryWords: List<String>,
        primaryCompact: String,
        combinedNorm: String,
        allWords: List<String>,
        combinedCompact: String,
        primaryInitials: String,
    ): Int {
        // 1. Início de palavra no título principal
        if (primaryWords.any { it.startsWith(token) }) return 42
        // 2. Substring direta no título principal
        if (token in normPrimary) return 32
        // 3. Compacto sem espaços no título principal
        if (token.length >= 2 && token in primaryCompact) return 28
        // 4. Equivalência arábico <-> romano (ex.: "2" <-> "ii") como palavra inteira
        val altNumeral = ARABIC_TO_ROMAN[token] ?: ROMAN_TO_ARABIC[token]
        if (altNumeral != null) {
            if (primaryWords.any { it == altNumeral }) return 36
            if (allWords.any { it == altNumeral }) return 24
        }
        // 5. Início de palavra em campos secundários (código, semestre, sala, docente)
        if (allWords.any { it.startsWith(token) }) return 24
        // 6. Substring em campos secundários
        if (token in combinedNorm || (token.length >= 2 && token in combinedCompact)) return 18
        // 7. Sigla das palavras principais (ex.: "fga")
        if (token.length in 2..6 && token in primaryInitials) return 20
        // 8. Tolerância a erro de digitação (Levenshtein) em palavras >= 4 letras
        if (token.length >= 4) {
            val maxDist = if (token.length >= 7) 2 else 1
            val fuzzyPrimary = primaryWords.any { word ->
                word.length >= 3 && kotlin.math.abs(word.length - token.length) <= maxDist &&
                    levenshteinAtMost(token, word, maxDist)
            }
            if (fuzzyPrimary) return 15
            val fuzzyAny = allWords.any { word ->
                word.length >= 3 && kotlin.math.abs(word.length - token.length) <= maxDist &&
                    levenshteinAtMost(token, word, maxDist)
            }
            if (fuzzyAny) return 10
        }
        return 0
    }

    private fun levenshteinAtMost(a: String, b: String, maxDist: Int): Boolean {
        val m = a.length
        val n = b.length
        if (kotlin.math.abs(m - n) > maxDist) return false
        var prev = IntArray(n + 1) { it }
        var curr = IntArray(n + 1)
        for (i in 1..m) {
            curr[0] = i
            var rowMin = i
            val ca = a[i - 1]
            for (j in 1..n) {
                val cost = if (ca == b[j - 1]) 0 else 1
                val v = minOf(prev[j] + 1, curr[j - 1] + 1, prev[j - 1] + cost)
                curr[j] = v
                if (v < rowMin) rowMin = v
            }
            if (rowMin > maxDist) return false
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[n] <= maxDist
    }
}

object GlobalSearchEngine {

    fun search(
        query: String,
        state: MainUiState,
        offlineSnapshot: OfflineAppSnapshot,
        offlineDownloads: List<OfflineDownloadedEntry>,
    ): List<GlobalSearchResult> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()

        val scored = mutableListOf<Pair<Int, GlobalSearchResult>>()

        // 1. Disciplinas (Atuais recebem leve bônus para aparecer primeiro)
        state.courses.forEach { c ->
            val score = FlexibleSearchMatcher.scoreMatch(
                query = trimmed,
                primary = c.name,
                c.code,
                c.period,
                c.location,
                c.schedule,
            )
            if (score > 0) {
                val boosted = score + if (c.isCurrent) 25 else 0
                scored.add(
                    boosted to GlobalSearchResult(
                        id = "course_${c.frontEndIdTurma}",
                        category = GlobalSearchCategory.COURSE,
                        title = c.name,
                        subtitle = listOf(c.code, c.period, c.location).filter { it.isNotBlank() }.joinToString(" • "),
                        badge = if (c.isCurrent) "Atual" else c.period,
                        courseId = c.frontEndIdTurma,
                        courseSection = CourseSection.PRINCIPAL,
                    )
                )
            }
        }

        // 2. Feed de Atividades (Tarefas, Provas, Questionários)
        state.sigaaActivitiesFeed.forEach { act ->
            val score = FlexibleSearchMatcher.scoreMatch(
                query = trimmed,
                primary = act.title,
                act.course.name,
                act.course.code,
                act.kind,
                act.dateLabel,
            )
            if (score > 0) {
                scored.add(
                    score to GlobalSearchResult(
                        id = "act_${act.id}",
                        category = GlobalSearchCategory.ACTIVITY,
                        title = act.title,
                        subtitle = "${act.course.name} • ${act.dateLabel}",
                        badge = act.kind,
                        courseId = act.course.frontEndIdTurma,
                        courseSection = CourseSection.ATIVIDADES,
                    )
                )
            }
        }

        // 3. Notícias recentes
        state.recentCourseNews.forEach { item ->
            val score = FlexibleSearchMatcher.scoreMatch(
                query = trimmed,
                primary = item.news.title,
                item.course.name,
                item.course.code,
                item.news.date,
            )
            if (score > 0) {
                scored.add(
                    score to GlobalSearchResult(
                        id = "news_${item.course.frontEndIdTurma}_${item.news.id}",
                        category = GlobalSearchCategory.NEWS,
                        title = item.news.title,
                        subtitle = "${item.course.name} • ${item.news.date}",
                        badge = "Notícia",
                        courseId = item.course.frontEndIdTurma,
                        courseSection = CourseSection.NOTICIAS,
                    )
                )
            }
        }

        // 4. Materiais (Arquivos, Conteúdos, Referências, Vídeos) e Participantes em cache por disciplina
        val courseMap = state.courses.associateBy { it.frontEndIdTurma }
        offlineSnapshot.courseDetails.forEach { (courseId, detail) ->
            val courseObj = courseMap[courseId]
            val courseName = courseObj?.name ?: "Disciplina"
            val courseCode = courseObj?.code.orEmpty()

            detail.files?.files.orEmpty().forEach { f ->
                val score = FlexibleSearchMatcher.scoreMatch(
                    query = trimmed,
                    primary = f.title,
                    f.topic,
                    f.description,
                    courseName,
                    courseCode,
                )
                if (score > 0) {
                    scored.add(
                        score to GlobalSearchResult(
                            id = "file_${courseId}_${f.id}",
                            category = GlobalSearchCategory.MATERIAL,
                            title = f.title,
                            subtitle = listOf(courseName, f.topic).filter { it.isNotBlank() }.joinToString(" • "),
                            badge = "Arquivo",
                            courseId = courseId,
                            courseSection = CourseSection.MATERIAIS,
                        )
                    )
                }
            }
            detail.references.orEmpty().forEach { ref ->
                val score = FlexibleSearchMatcher.scoreMatch(
                    query = trimmed,
                    primary = ref.name,
                    ref.type,
                    ref.topic,
                    courseName,
                    courseCode,
                )
                if (score > 0) {
                    scored.add(
                        score to GlobalSearchResult(
                            id = "ref_${courseId}_${ref.id}",
                            category = GlobalSearchCategory.MATERIAL,
                            title = ref.name,
                            subtitle = listOf(courseName, ref.type).filter { it.isNotBlank() }.joinToString(" • "),
                            badge = "Referência",
                            courseId = courseId,
                            courseSection = CourseSection.MATERIAIS,
                        )
                    )
                }
            }
            detail.tasks.orEmpty().forEach { task ->
                val score = FlexibleSearchMatcher.scoreMatch(
                    query = trimmed,
                    primary = task.title,
                    task.description,
                    task.deliveryPeriod,
                    courseName,
                    courseCode,
                )
                if (score > 0) {
                    scored.add(
                        score to GlobalSearchResult(
                            id = "cached_task_${courseId}_${task.id}",
                            category = GlobalSearchCategory.ACTIVITY,
                            title = task.title,
                            subtitle = listOf(courseName, task.deliveryPeriod).filter { it.isNotBlank() }.joinToString(" • "),
                            badge = "Tarefa",
                            courseId = courseId,
                            courseSection = CourseSection.ATIVIDADES,
                        )
                    )
                }
            }
            detail.participants?.teachers.orEmpty().forEach { t ->
                val dept = t.department.orEmpty()
                val score = FlexibleSearchMatcher.scoreMatch(
                    query = trimmed,
                    primary = t.name,
                    dept,
                    t.login.orEmpty(),
                    courseName,
                    courseCode,
                )
                if (score > 0) {
                    scored.add(
                        score to GlobalSearchResult(
                            id = "teacher_${courseId}_${t.name}",
                            category = GlobalSearchCategory.PARTICIPANT,
                            title = t.name,
                            subtitle = "Docente em $courseName${if (dept.isNotBlank()) " • $dept" else ""}",
                            badge = "Docente",
                            courseId = courseId,
                            courseSection = CourseSection.PARTICIPANTES,
                        )
                    )
                }
            }
            detail.participants?.students.orEmpty().forEach { s ->
                val userStr = s.username.orEmpty()
                val score = FlexibleSearchMatcher.scoreMatch(
                    query = trimmed,
                    primary = s.name,
                    userStr,
                    s.registration.orEmpty(),
                    courseName,
                )
                if (score > 0) {
                    scored.add(
                        score to GlobalSearchResult(
                            id = "student_${courseId}_${s.registration.orEmpty().ifBlank { s.name }}",
                            category = GlobalSearchCategory.PARTICIPANT,
                            title = s.name,
                            subtitle = "Colega em $courseName",
                            badge = "Discente",
                            courseId = courseId,
                            courseSection = CourseSection.PARTICIPANTES,
                        )
                    )
                }
            }
        }

        // 5. Arquivos baixados offline
        offlineDownloads.forEach { dl ->
            val score = FlexibleSearchMatcher.scoreMatch(
                query = trimmed,
                primary = dl.fileName,
                dl.courseName,
                dl.courseCode,
            )
            if (score > 0) {
                scored.add(
                    score to GlobalSearchResult(
                        id = "offline_${dl.id}",
                        category = GlobalSearchCategory.OFFLINE_FILE,
                        title = dl.fileName,
                        subtitle = "${dl.courseName} (${dl.courseCode})",
                        badge = "Offline",
                        offlineFilePath = dl.localPath,
                        offlineMimeType = dl.mimeType,
                    )
                )
            }
        }

        // 6. Mensagens da Caixa Postal
        (state.portalServices.mailbox + state.portalServices.mailboxSent)
            .distinctBy { "${it.id}_${it.date}" }
            .forEach { msg ->
                val score = FlexibleSearchMatcher.scoreMatch(
                    query = trimmed,
                    primary = msg.subject.ifBlank { msg.senderDisplayName.ifBlank { msg.sender } },
                    msg.sender,
                    msg.senderDisplayName,
                    msg.senderLogin,
                    msg.date,
                )
                if (score > 0) {
                    scored.add(
                        score to GlobalSearchResult(
                            id = "mail_${msg.id}_${msg.date}",
                            category = GlobalSearchCategory.MAIL,
                            title = msg.subject.ifBlank { "(Sem assunto)" },
                            subtitle = "${msg.sender} • ${msg.date}",
                            badge = "Mensagem",
                            openMailbox = true,
                        )
                    )
                }
            }

        return scored
            .sortedByDescending { it.first }
            .map { it.second }
            .distinctBy { it.id }
            .take(65)
    }
}

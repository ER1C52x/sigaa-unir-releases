package br.unir.sigaa.sdk

import br.unir.sigaa.sdk.internal.FormState
import br.unir.sigaa.sdk.internal.InMemoryCookieJar
import br.unir.sigaa.sdk.internal.JsfFormHelper
import br.unir.sigaa.sdk.internal.SigaaHtmlParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.IOException
import java.nio.charset.Charset
import java.util.concurrent.TimeUnit

/**
 * SDK oficial (não-oficial/engenharia reversa) para acesso programático ao SIGAA UNIR.
 *
 * Gerencia automaticamente:
 * - Cookie de sessão `JSESSIONID` (afinidade SigBoss1/SigBoss2)
 * - Decodificação `ISO-8859-1`
 * - Estado JSF 1.2 (`javax.faces.ViewState`) e forwards sem redirect
 * - Serialização segura via [Mutex] (evitando race condition no `TurmaVirtualMBean`)
 * - Re-autenticação transparente em caso de expiração de sessão (35 min)
 */
class SigaaClient(
    val baseUrl: String = DEFAULT_BASE_URL,
    connectTimeoutSeconds: Long = 25,
    readTimeoutSeconds: Long = 35,
) {
    companion object {
        const val DEFAULT_BASE_URL = "https://sigaa.unir.br"
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36"
        private val LATIN1: Charset = Charset.forName("ISO-8859-1")

        fun isTaskDeadlineExpired(
            deliveryPeriod: String,
            nowMillis: Long = System.currentTimeMillis(),
        ): Boolean = SigaaHtmlParser.isTaskDeadlineExpired(deliveryPeriod, nowMillis)

        fun extractPlainTextFromHtml(htmlBytes: ByteArray): List<String> =
            SigaaHtmlParser.extractPlainTextFromHtml(htmlBytes)
    }

    private val cookieJar = InMemoryCookieJar()
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .connectionPool(okhttp3.ConnectionPool(8, 5, TimeUnit.MINUTES))
        .dispatcher(okhttp3.Dispatcher().apply {
            maxRequests = 32
            maxRequestsPerHost = 12
        })
        .retryOnConnectionFailure(true)
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(connectTimeoutSeconds, TimeUnit.SECONDS)
        .readTimeout(readTimeoutSeconds, TimeUnit.SECONDS)
        .writeTimeout(readTimeoutSeconds, TimeUnit.SECONDS)
        .build()

    private val mutex = Mutex()

    @Volatile
    private var savedUsername: String? = null

    @Volatile
    private var savedPassword: String? = null

    @Volatile
    private var cachedPortalDoc: Document? = null

    @Volatile
    private var cachedPortalDocAtMillis: Long = 0L

    @Volatile
    private var cachedTurmasDoc: Document? = null

    @Volatile
    private var cachedTurmasDocAtMillis: Long = 0L

    @Volatile
    private var activeCourseId: String? = null

    @Volatile
    private var activeMenuState: FormState? = null

    @Volatile
    private var activePageDoc: Document? = null

    @Volatile
    private var activeAccListDoc: Document? = null

    @Volatile
    private var activeAccFormDoc: Document? = null

    @Volatile
    private var activeAccDetailDoc: Document? = null

    @Volatile
    private var activeAccDetailEntryId: String? = null

    @Volatile
    var lastSessionActivityMillis: Long = 0L
        private set

    val isAuthenticated: Boolean
        get() = cookieJar.getJSessionId(baseUrl.toHttpUrl().host) != null && savedUsername != null

    fun getCurrentJSessionId(): String? = cookieJar.getJSessionId(baseUrl.toHttpUrl().host)

    /**
     * Retorna o cabeçalho `Cookie` atual para bibliotecas de imagem e WebViews autenticadas.
     */
    fun getSessionCookieHeader(): String = cookieJar.getCookieHeader(baseUrl.toHttpUrl().host)

    /**
     * Tenta restaurar um `JSESSIONID` salvo recentemente (< 25 min) para evitar novo login completo
     * ao reabrir o app. Retorna o [StudentProfile] atualizado se a sessão ainda estiver ativa, ou `null`.
     */
    suspend fun tryRestoreSession(
        username: String,
        password: String,
        jsessionId: String,
    ): StudentProfile? = mutex.withLock {
        if (jsessionId.isBlank()) return@withLock null
        withContext(Dispatchers.IO) {
            cookieJar.restoreJSessionId(baseUrl.toHttpUrl().host, jsessionId)
            savedUsername = username.trim()
            savedPassword = password
            runCatching {
                val doc = getHtmlDocument("/sigaa/verPortalDiscente.do")
                if (isSessionExpiredDocument(doc)) return@runCatching null
                val now = System.currentTimeMillis()
                cachedPortalDoc = doc
                cachedPortalDocAtMillis = now
                lastSessionActivityMillis = now
                var profile = SigaaHtmlParser.parseStudentProfile(doc, baseUrl)
                if (profile.registration.isBlank() || profile.name.isBlank()) return@runCatching null
                if (profile.photoUrl == null) {
                    runCatching {
                        val perfilDoc = getHtmlDocument("/sigaa/portais/discente/perfil.jsf")
                        val best = SigaaHtmlParser.extractBestPhotoUrl(perfilDoc, baseUrl)
                        if (!best.isNullOrBlank()) profile = profile.copy(photoUrl = best)
                    }
                }
                profile
            }.getOrNull()
        }
    }

    /**
     * Renova silenciosamente a sessão do SIGAA antes dos 35 min de expiração usando as credenciais ativas.
     */
    suspend fun renewSessionSilently(): StudentProfile = mutex.withLock {
        val u = savedUsername ?: throw SigaaSessionExpiredException("Credenciais indisponíveis para renovação.")
        val p = savedPassword ?: throw SigaaSessionExpiredException("Credenciais indisponíveis para renovação.")
        loginInternal(u, p)
    }

    /**
     * Realiza autenticação no SIGAA UNIR e retorna o perfil resumido do discente.
     */
    suspend fun login(username: String, password: String): StudentProfile = mutex.withLock {
        loginInternal(username, password)
    }

    private suspend fun loginInternal(username: String, password: String): StudentProfile =
        withContext(Dispatchers.IO) {
            cookieJar.clear()
            activeCourseId = null
            activeMenuState = null
            activePageDoc = null
            cachedPortalDoc = null
            cachedPortalDocAtMillis = 0L
            cachedTurmasDoc = null
            cachedTurmasDocAtMillis = 0L
            activeAccListDoc = null
            activeAccFormDoc = null
            activeAccDetailDoc = null
            activeAccDetailEntryId = null

            val loginPageDoc = getHtmlDocument("/sigaa/verTelaLogin.do")
            val loginForm = loginPageDoc.selectFirst("form[name=loginForm]")
                ?: throw SigaaParseException("Formulário de login não encontrado em verTelaLogin.do")
            val action = loginForm.attr("action").ifBlank { "/sigaa/logar.do?dispatch=logOn" }

            val payload = linkedMapOf(
                "width" to "1080",
                "height" to "2400",
                "urlRedirect" to "",
                "subsistemaRedirect" to "",
                "acao" to "",
                "acessibilidade" to "",
                "user.login" to username.trim(),
                "user.senha" to password,
            )

            val afterLoginDoc = postFormDocument(action, payload)
            val bodyText = afterLoginDoc.text()
            if (afterLoginDoc.selectFirst("form[name=loginForm]") != null ||
                "Usuário e/ou senha inválidos" in bodyText
            ) {
                val errMsg = afterLoginDoc.selectFirst("center[style*=color]")?.text()?.trim()
                    ?.takeIf { it.isNotBlank() }
                    ?: "Usuário e/ou senha inválidos."
                throw SigaaAuthException(errMsg)
            }

            // Se a conta tiver múltiplos vínculos, escolhe o primeiro vínculo discente ativo
            val portalDoc = if (afterLoginDoc.selectFirst("ul#main-menu") == null &&
                afterLoginDoc.select("a[href*=escolherVinculo]").isNotEmpty()
            ) {
                val discenteLink = afterLoginDoc.select("a[href*=escolherVinculo]")
                    .firstOrNull { "discente" in it.text().lowercase() || "aluno" in it.text().lowercase() }
                    ?: afterLoginDoc.selectFirst("a[href*=escolherVinculo]")!!
                getHtmlDocument(discenteLink.attr("href"))
            } else {
                afterLoginDoc
            }

            val now = System.currentTimeMillis()
            savedUsername = username.trim()
            savedPassword = password
            cachedPortalDoc = portalDoc
            cachedPortalDocAtMillis = now
            lastSessionActivityMillis = now

            var profile = SigaaHtmlParser.parseStudentProfile(portalDoc, baseUrl)
            if (profile.photoUrl == null) {
                runCatching {
                    val perfilDoc = getHtmlDocument("/sigaa/portais/discente/perfil.jsf")
                    val best = SigaaHtmlParser.extractBestPhotoUrl(perfilDoc, baseUrl)
                    if (!best.isNullOrBlank()) {
                        profile = profile.copy(photoUrl = best)
                    }
                }
            }
            profile
        }

    suspend fun logout() = mutex.withLock {
        withContext(Dispatchers.IO) {
            runCatching { getHtmlDocument("/sigaa/logar.do?dispatch=logOff") }
            cookieJar.clear()
            savedUsername = null
            savedPassword = null
            cachedPortalDoc = null
            cachedPortalDocAtMillis = 0L
            cachedTurmasDoc = null
            cachedTurmasDocAtMillis = 0L
            activeCourseId = null
            activeMenuState = null
            activePageDoc = null
            activeAccListDoc = null
            activeAccFormDoc = null
            activeAccDetailDoc = null
            activeAccDetailEntryId = null
        }
    }

    /**
     * Consulta o boletim global ("Ensino -> Consultar Minhas Notas") de todos os semestres.
     */
    suspend fun getGradesReport(): GradesReport = mutex.withLock {
        withAutoRelogin {
            val reportDoc = navigatePortalMenu("Consultar Minhas Notas")
            SigaaHtmlParser.parseGradesReport(reportDoc)
        }
    }

    /**
     * Retorna todas as turmas (atuais marcadas com `isCurrent = true` + anteriores via `turmas.jsf`).
     */
    suspend fun getAllCourses(): List<CourseSummary> = mutex.withLock {
        withAutoRelogin {
            val portalDoc = getFreshPortalDoc(maxAgeMs = 120_000L)
            val currentCourses = SigaaHtmlParser.parseCurrentCoursesFromPortal(portalDoc)
            val currentMap = currentCourses.associateBy { it.frontEndIdTurma }

            val turmasDoc = getHtmlDocument("/sigaa/portais/discente/turmas.jsf").also {
                cachedTurmasDoc = it
                cachedTurmasDocAtMillis = System.currentTimeMillis()
            }
            val allCourses = SigaaHtmlParser.parseAllCoursesFromTurmasPage(turmasDoc, currentMap.keys)

            // Enriquece turmas atuais com o local (sala) obtido do portal
            allCourses.map { course ->
                val curr = currentMap[course.frontEndIdTurma]
                if (curr != null && course.location.isBlank()) {
                    course.copy(location = curr.location, isCurrent = true)
                } else {
                    course
                }
            }
        }
    }

    /**
     * Entra na Turma Virtual da disciplina selecionada e retorna a tela Principal (Tópicos de Aula).
     */
    suspend fun enterCourse(frontEndIdTurma: String): CourseHome = mutex.withLock {
        withAutoRelogin {
            enterCourseInternal(frontEndIdTurma)
        }
    }

    private suspend fun enterCourseInternal(frontEndIdTurma: String): CourseHome {
        suspend fun tryEnterWithDoc(turmasDoc: Document): CourseHome? {
            val form = turmasDoc.selectFirst("form[action*=turmas.jsf]") ?: return null
            val targetAnchor = form.select("a[onclick]").firstOrNull { anchor ->
                anchor.attr("onclick").contains(frontEndIdTurma)
            } ?: return null

            val expectedRowText = targetAnchor.closest("tr")?.selectFirst("td")?.text()?.trim().orEmpty()
            val expectedCode = expectedRowText.substringBefore(" - ", "").trim()
                .takeIf { it.length in 4..16 && !it.contains(' ') }
                .orEmpty()

            val jsfCall = JsfFormHelper.parseJsfcljs(targetAnchor.attr("onclick")) ?: return null
            val payload = JsfFormHelper.buildFormPayload(form, jsfCall.params)
            val principalDoc = postFormDocument(form.attr("action"), payload)
            val menuState = JsfFormHelper.extractMenuState(principalDoc) ?: return null
            val parsedHome = SigaaHtmlParser.parseCourseHome(principalDoc)

            // Garante que o SIGAA realmente trocou o bean de sessão TurmaVirtualMBean para a disciplina pedida
            if (expectedCode.isNotBlank() &&
                parsedHome.courseTitle.isNotBlank() &&
                !parsedHome.courseTitle.contains(expectedCode, ignoreCase = true)
            ) {
                return null
            }

            activeCourseId = frontEndIdTurma
            activeMenuState = menuState
            activePageDoc = principalDoc
            return parsedHome
        }

        // Só reaproveita turmas.jsf em cache se ainda não entramos/navegamos em nenhuma turma desde a carga,
        // e invalida imediatamente após consumir o ViewState de uso único do JSF.
        val cached = cachedTurmasDoc
        cachedTurmasDoc = null
        cachedTurmasDocAtMillis = 0L
        if (cached != null && activeCourseId == null) {
            tryEnterWithDoc(cached)?.let { return it }
        }

        val freshTurmasDoc = getHtmlDocument("/sigaa/portais/discente/turmas.jsf")
        return tryEnterWithDoc(freshTurmasDoc)
            ?: throw SigaaNavigationException("Falha ao carregar Turma Virtual $frontEndIdTurma (formMenu ausente ou turma divergente).")
    }

    private suspend fun ensureInCourse(frontEndIdTurma: String) {
        if (activeCourseId != frontEndIdTurma || activeMenuState == null) {
            enterCourseInternal(frontEndIdTurma)
        }
    }

    private suspend fun navigateCourseMenu(frontEndIdTurma: String, menuLabel: String): Document {
        suspend fun executeMenuPost(targetLabel: String): Document {
            ensureInCourse(frontEndIdTurma)
            val state = activeMenuState
                ?: throw SigaaNavigationException("Estado de menu da Turma Virtual indisponível.")
            val call = state.menuLinks.entries.firstOrNull { (k, _) ->
                k.equals(targetLabel, ignoreCase = true)
            }?.value ?: state.menuLinks.entries.firstOrNull { (k, _) ->
                k.contains(targetLabel, ignoreCase = true)
            }?.value ?: throw SigaaNavigationException("Item de menu '$targetLabel' não encontrado no AVA.")

            val payload = LinkedHashMap<String, String>()
            payload.putAll(state.hiddenInputs)
            payload.putAll(call.params)

            val nextDoc = postFormDocument(state.action, payload)
            if (isSessionExpiredDocument(nextDoc)) {
                throw SigaaSessionExpiredException()
            }
            return nextDoc
        }

        var nextDoc = executeMenuPost(menuLabel)
        val isGradesPage = menuLabel.contains("nota", ignoreCase = true)
        val stayedInAva = nextDoc.selectFirst("#scroll-wrapper, form#formAva, #barraEsquerda") != null
        val looksUnexpectedError = "comportamento inesperado" in nextDoc.text().lowercase() ||
            nextDoc.selectFirst("form#form[action*=discente.jsf]") != null

        if ((!stayedInAva && !isGradesPage) || looksUnexpectedError) {
            activeCourseId = null
            activeMenuState = null
            enterCourseInternal(frontEndIdTurma)
            nextDoc = executeMenuPost(menuLabel)
        }

        // Atualiza menuState se a página continuar dentro do shell AVA (Ver Notas sai do shell,
        // mas a ViewState anterior continua válida no cache LRU do JSF!)
        val nextMenuState = JsfFormHelper.extractMenuState(nextDoc)
        if (nextMenuState != null) {
            activeMenuState = nextMenuState
        }
        activePageDoc = nextDoc
        return nextDoc
    }

    suspend fun getCourseHome(frontEndIdTurma: String): CourseHome = mutex.withLock {
        withAutoRelogin {
            val doc = navigateCourseMenu(frontEndIdTurma, "Principal")
            SigaaHtmlParser.parseCourseHome(doc)
        }
    }

    suspend fun getCourseParticipants(frontEndIdTurma: String): CourseParticipants = mutex.withLock {
        withAutoRelogin {
            val doc = navigateCourseMenu(frontEndIdTurma, "Participantes")
            SigaaHtmlParser.parseParticipants(doc, baseUrl)
        }
    }

    suspend fun getCourseNews(frontEndIdTurma: String): List<CourseNewsItem> = mutex.withLock {
        withAutoRelogin {
            val doc = navigateCourseMenu(frontEndIdTurma, "Notícias")
            SigaaHtmlParser.parseNewsList(doc)
        }
    }

    suspend fun getNewsDetail(frontEndIdTurma: String, newsId: String): CourseNewsDetail = mutex.withLock {
        withAutoRelogin {
            val listDoc = navigateCourseMenu(frontEndIdTurma, "Notícias")
            val form = listDoc.selectFirst("#scroll-wrapper form")
                ?: throw SigaaNavigationException("Formulário de notícias não encontrado.")
            val link = form.select("a[onclick]").firstOrNull { it.attr("onclick").contains("'$newsId'") }
                ?: throw SigaaNavigationException("Notícia $newsId não encontrada.")
            val call = JsfFormHelper.parseJsfcljs(link.attr("onclick"))
                ?: throw SigaaParseException("jsfcljs inválido na notícia $newsId.")
            val payload = JsfFormHelper.buildFormPayload(form, call.params)
            val detailDoc = postFormDocument(form.attr("action"), payload)
            JsfFormHelper.extractMenuState(detailDoc)?.let { activeMenuState = it }
            activePageDoc = detailDoc
            SigaaHtmlParser.parseNewsDetail(detailDoc, newsId)
        }
    }

    suspend fun getCourseAttendance(frontEndIdTurma: String): CourseAttendance = mutex.withLock {
        withAutoRelogin {
            val doc = navigateCourseMenu(frontEndIdTurma, "Frequência")
            SigaaHtmlParser.parseAttendance(doc)
        }
    }

    suspend fun getCourseGrades(frontEndIdTurma: String): CourseGrades = mutex.withLock {
        withAutoRelogin {
            val doc = navigateCourseMenu(frontEndIdTurma, "Ver Notas")
            SigaaHtmlParser.parseCourseGrades(doc)
        }
    }

    suspend fun getCourseContents(frontEndIdTurma: String): List<CourseContentItem> = mutex.withLock {
        withAutoRelogin {
            val doc = navigateCourseMenu(frontEndIdTurma, "Conteúdo/Página web")
            SigaaHtmlParser.parseContents(doc)
        }
    }

    suspend fun getCourseReferences(frontEndIdTurma: String): List<CourseReference> = mutex.withLock {
        withAutoRelogin {
            val doc = navigateCourseMenu(frontEndIdTurma, "Referências")
            SigaaHtmlParser.parseReferences(doc)
        }
    }

    /**
     * Abre a tela oficial "Visualização de Referência" do SIGAA (com informações bibliográficas
     * e a tabela "EXEMPLARES DISPONÍVEIS" por campus/biblioteca).
     */
    suspend fun getCourseReferenceDetail(
        frontEndIdTurma: String,
        referenceId: String,
    ): CourseReferenceDetail = mutex.withLock {
        withAutoRelogin {
            val listDoc = navigateCourseMenu(frontEndIdTurma, "Referências")
            val link = listDoc.select("#scroll-wrapper a[onclick]").firstOrNull { a ->
                val oc = a.attr("onclick")
                oc.contains("'$referenceId'") && ("visualizar" in a.attr("title").lowercase() || "jsfcljs" in oc)
            } ?: throw SigaaNavigationException("Visualização detalhada da referência $referenceId não disponível.")
            val form = link.closest("form") ?: listDoc.selectFirst("#scroll-wrapper form")
                ?: throw SigaaNavigationException("Formulário de referências não encontrado.")
            val call = JsfFormHelper.parseJsfcljs(link.attr("onclick"))
                ?: throw SigaaParseException("Ação jsfcljs inválida na referência $referenceId.")
            val payload = JsfFormHelper.buildFormPayload(form, call.params)
            val detailDoc = postFormDocument(form.attr("action"), payload)
            JsfFormHelper.extractMenuState(detailDoc)?.let { activeMenuState = it }
            activePageDoc = detailDoc
            SigaaHtmlParser.parseCourseReferenceDetail(detailDoc, referenceId)
        }
    }

    suspend fun getCourseVideos(frontEndIdTurma: String): List<CourseVideo> = mutex.withLock {
        withAutoRelogin {
            val doc = navigateCourseMenu(frontEndIdTurma, "Vídeos")
            SigaaHtmlParser.parseVideos(doc)
        }
    }

    suspend fun getCourseFiles(frontEndIdTurma: String): CourseFilesResult = mutex.withLock {
        withAutoRelogin {
            val doc = navigateCourseMenu(frontEndIdTurma, "Arquivos")
            SigaaHtmlParser.parseFiles(doc)
        }
    }

    /**
     * Baixa um arquivo individual da aba Materiais -> Arquivos (ou da tela Principal via hash SHA-1).
     */
    suspend fun downloadCourseFile(
        frontEndIdTurma: String,
        fileId: String,
        fromPrincipal: Boolean = false,
    ): DownloadedFile = mutex.withLock {
        withAutoRelogin {
            val doc = navigateCourseMenu(frontEndIdTurma, if (fromPrincipal) "Principal" else "Arquivos")
            val form = doc.selectFirst("form#formAva")
                ?: throw SigaaNavigationException("Formulário formAva não encontrado.")
            val link = form.select("a[onclick]").firstOrNull { it.attr("onclick").contains("'$fileId'") }
                ?: throw SigaaNavigationException("Arquivo $fileId não encontrado na turma.")
            val call = JsfFormHelper.parseJsfcljs(link.attr("onclick"))
                ?: throw SigaaParseException("jsfcljs inválido para download do arquivo.")
            val payload = JsfFormHelper.buildFormPayload(form, call.params)
            postFormBinary(form.attr("action"), payload, fallbackName = "arquivo_$fileId")
        }
    }

    /**
     * Baixa todos os arquivos da turma em um único ZIP ("Baixar todos os arquivos").
     */
    suspend fun downloadAllCourseFilesZip(frontEndIdTurma: String): DownloadedFile = mutex.withLock {
        withAutoRelogin {
            val doc = navigateCourseMenu(frontEndIdTurma, "Arquivos")
            val form = doc.selectFirst("form#formAva")
                ?: throw SigaaNavigationException("Formulário formAva não encontrado.")
            val link = doc.select("#scroll-wrapper .infoAltRem a[onclick]")
                .firstOrNull { "baixar todos" in it.text().lowercase() }
                ?: throw SigaaNavigationException("Ação 'Baixar todos os arquivos' não disponível nesta turma.")
            val call = JsfFormHelper.parseJsfcljs(link.attr("onclick"))
                ?: throw SigaaParseException("jsfcljs inválido para download em lote.")
            val payload = JsfFormHelper.buildFormPayload(form, call.params)
            postFormBinary(form.attr("action"), payload, fallbackName = "arquivos_turma.zip")
        }
    }

    suspend fun getCourseExams(frontEndIdTurma: String): List<CourseExam> = mutex.withLock {
        withAutoRelogin {
            val doc = navigateCourseMenu(frontEndIdTurma, "Avaliações")
            SigaaHtmlParser.parseExams(doc)
        }
    }

    suspend fun getCoursePolls(frontEndIdTurma: String): List<CoursePoll> = mutex.withLock {
        withAutoRelogin {
            val doc = navigateCourseMenu(frontEndIdTurma, "Enquetes")
            SigaaHtmlParser.parsePolls(doc)
        }
    }

    suspend fun getCourseTasks(frontEndIdTurma: String): List<CourseTask> = mutex.withLock {
        withAutoRelogin {
            var doc = navigateCourseMenu(frontEndIdTurma, "Tarefas")
            var tasks = SigaaHtmlParser.parseTasks(doc)
            if (tasks.isEmpty()) {
                val wrapperText = doc.selectFirst("#scroll-wrapper")?.text()?.lowercase().orEmpty()
                val looksLikeTasksPage = doc.selectFirst("#scroll-wrapper table.tarefas") != null ||
                    "nenhuma tarefa" in wrapperText ||
                    "tarefas cadastradas" in wrapperText ||
                    "não existem tarefas" in wrapperText ||
                    "nao existem tarefas" in wrapperText
                if (!looksLikeTasksPage) {
                    activeCourseId = null
                    activeMenuState = null
                    enterCourseInternal(frontEndIdTurma)
                    doc = navigateCourseMenu(frontEndIdTurma, "Tarefas")
                    tasks = SigaaHtmlParser.parseTasks(doc)
                }
            }
            tasks
        }
    }

    suspend fun getTaskSubmissionDetail(
        frontEndIdTurma: String,
        taskId: String,
    ): TaskSubmissionDetail = mutex.withLock {
        withAutoRelogin {
            val listDoc = navigateCourseMenu(frontEndIdTurma, "Tarefas")
            val form = listDoc.selectFirst("#scroll-wrapper form")
                ?: throw SigaaNavigationException("Formulário de tarefas não encontrado.")
            val link = form.select("a[onclick]").firstOrNull { a ->
                val oc = a.attr("onclick")
                val title = a.attr("title").lowercase()
                oc.contains("'$taskId'") && ("visualizar" in title || a.selectFirst("img[src*=note.png]") != null)
            } ?: throw SigaaNavigationException("Visualização da tarefa $taskId não encontrada.")
            val call = JsfFormHelper.parseJsfcljs(link.attr("onclick"))
                ?: throw SigaaParseException("jsfcljs inválido para tarefa $taskId.")
            val payload = JsfFormHelper.buildFormPayload(form, call.params)
            val detailDoc = postFormDocument(form.attr("action"), payload)
            JsfFormHelper.extractMenuState(detailDoc)?.let { activeMenuState = it }
            activePageDoc = detailDoc
            SigaaHtmlParser.parseTaskSubmissionDetail(detailDoc, taskId, baseUrl)
        }
    }

    /**
     * Envia/submete uma Tarefa (trabalho/atividade aberta) diretamente para o SIGAA UNIR
     * com suporte a texto/comentários e upload de arquivo via `multipart/form-data`.
     */
    suspend fun submitTask(
        frontEndIdTurma: String,
        taskId: String,
        commentText: String,
        fileName: String? = null,
        fileBytes: ByteArray? = null,
        mimeType: String = "application/octet-stream",
    ): TaskSubmitResult = mutex.withLock {
        withAutoRelogin {
            val listDoc = navigateCourseMenu(frontEndIdTurma, "Tarefas")
            val listForm = listDoc.selectFirst("#scroll-wrapper form")
                ?: throw SigaaNavigationException("Formulário de tarefas não encontrado.")
            val sendLink = listForm.select("a[onclick]").firstOrNull { a ->
                val oc = a.attr("onclick")
                val title = a.attr("title").lowercase()
                oc.contains("'$taskId'") && ("enviar" in title || a.selectFirst("img[src*=enviar_tarefa]") != null)
            } ?: return@withAutoRelogin TaskSubmitResult(
                success = false,
                message = "Esta tarefa não está aberta para envio no momento."
            )

            val call = JsfFormHelper.parseJsfcljs(sendLink.attr("onclick"))
                ?: throw SigaaParseException("jsfcljs inválido para envio de tarefa.")
            val openPayload = JsfFormHelper.buildFormPayload(listForm, call.params)
            val submitFormDoc = postFormDocument(listForm.attr("action"), openPayload)
            JsfFormHelper.extractMenuState(submitFormDoc)?.let { activeMenuState = it }

            val uploadForm = submitFormDoc.selectFirst("#scroll-wrapper form")
                ?: throw SigaaNavigationException("Formulário de submissão de tarefa não encontrado.")

            val hiddenInputs = JsfFormHelper.extractHiddenInputs(uploadForm)
            val textareaName = uploadForm.selectFirst("textarea[name]")?.attr("name")
            val fileInputName = uploadForm.selectFirst("input[type=file][name]")?.attr("name")
            val submitBtn = uploadForm.select("input[type=submit]").firstOrNull { btn ->
                val v = btn.attr("value").lowercase()
                "enviar" in v || "salvar" in v || "confirmar" in v
            } ?: uploadForm.selectFirst("input[type=submit]")

            val isMultipart = uploadForm.attr("enctype").contains("multipart", ignoreCase = true) ||
                (fileInputName != null && fileBytes != null && fileName != null)

            val responseDoc = if (isMultipart) {
                val multipart = MultipartBody.Builder().setType(MultipartBody.FORM)
                hiddenInputs.forEach { (k, v) -> multipart.addLatin1FormDataPart(k, v) }
                if (textareaName != null) {
                    multipart.addLatin1FormDataPart(textareaName, commentText)
                }
                if (fileInputName != null) {
                    if (fileBytes != null && !fileName.isNullOrBlank()) {
                        multipart.addFormDataPart(
                            fileInputName,
                            fileName,
                            fileBytes.toRequestBody(mimeType.toMediaTypeOrNull())
                        )
                    } else {
                        multipart.addFormDataPart(
                            fileInputName,
                            "",
                            ByteArray(0).toRequestBody("application/octet-stream".toMediaTypeOrNull())
                        )
                    }
                }
                if (submitBtn != null && submitBtn.attr("name").isNotBlank()) {
                    multipart.addLatin1FormDataPart(submitBtn.attr("name"), submitBtn.attr("value"))
                }
                postMultipartDocument(uploadForm.attr("action"), multipart.build())
            } else {
                val formPayload = LinkedHashMap<String, String>()
                formPayload.putAll(hiddenInputs)
                if (textareaName != null) formPayload[textareaName] = commentText
                if (submitBtn != null && submitBtn.attr("name").isNotBlank()) {
                    formPayload[submitBtn.attr("name")] = submitBtn.attr("value")
                }
                postFormDocument(uploadForm.attr("action"), formPayload)
            }

            JsfFormHelper.extractMenuState(responseDoc)?.let { activeMenuState = it }
            activePageDoc = responseDoc

            val errorMsg = responseDoc.select("#painel-erros li, .erros li").text().trim()
            val infoMsg = responseDoc.select("#painel-erros .info, .info li, .sucesso").text().trim()
            if (errorMsg.isNotBlank() && "sucesso" !in errorMsg.lowercase()) {
                TaskSubmitResult(success = false, message = errorMsg)
            } else {
                TaskSubmitResult(
                    success = true,
                    message = infoMsg.ifBlank { "Atividade enviada com sucesso para o SIGAA!" }
                )
            }
        }
    }

    suspend fun getCourseQuizzes(frontEndIdTurma: String): List<CourseQuiz> = mutex.withLock {
        withAutoRelogin {
            val doc = navigateCourseMenu(frontEndIdTurma, "Questionários")
            SigaaHtmlParser.parseQuizzes(doc)
        }
    }

    suspend fun getCourseForums(frontEndIdTurma: String): List<CourseForum> = mutex.withLock {
        withAutoRelogin {
            val doc = navigateCourseMenu(frontEndIdTurma, "Fóruns")
            SigaaHtmlParser.parseForums(doc)
        }
    }

    suspend fun getCourseStatistics(frontEndIdTurma: String): CourseStatistics = mutex.withLock {
        withAutoRelogin {
            val doc = navigateCourseMenu(frontEndIdTurma, "Situação dos Discentes")
            val chartUrl = SigaaHtmlParser.parseStatisticsChartUrl(doc, baseUrl)
            val bytes = chartUrl?.let { runCatching { downloadAuthenticatedBytesInternal(it) }.getOrNull() }
            CourseStatistics(chartImageUrl = chartUrl, chartPngBytes = bytes)
        }
    }

    /**
     * Consulta a Linha do Tempo da Turma Virtual filtrando por datas (`dd/MM/yyyy`).
     */
    suspend fun getCourseTimeline(
        frontEndIdTurma: String,
        startDate: String = "",
        endDate: String = "",
    ): List<TimelineEvent> = mutex.withLock {
        withAutoRelogin {
            val doc = navigateCourseMenu(frontEndIdTurma, "Linha do Tempo")
            if (startDate.isBlank() && endDate.isBlank()) {
                return@withAutoRelogin SigaaHtmlParser.parseTimeline(doc, baseUrl)
            }
            val form = doc.selectFirst("form#formAva")
                ?: return@withAutoRelogin SigaaHtmlParser.parseTimeline(doc, baseUrl)
            val payload = JsfFormHelper.extractHiddenInputs(form).toMutableMap()
            if (startDate.isNotBlank()) payload["formAva:Inicio"] = startDate
            if (endDate.isNotBlank()) payload["formAva:Fim"] = endDate
            val submit = form.selectFirst("input[type=submit]")
            if (submit != null && submit.attr("name").isNotBlank()) {
                payload[submit.attr("name")] = submit.attr("value").ifBlank { "Buscar" }
            }
            val filteredDoc = postFormDocument(form.attr("action"), payload)
            JsfFormHelper.extractMenuState(filteredDoc)?.let { activeMenuState = it }
            activePageDoc = filteredDoc
            SigaaHtmlParser.parseTimeline(filteredDoc, baseUrl)
        }
    }

    /**
     * Consulta os 8 índices acadêmicos detalhados (MC, IRA, MCN, IECH, IEPL, IEA, IEAN, IECHP)
     * junto com os gráficos comparativos PNG gerados pelo servidor.
     */
    suspend fun getDetailedIndices(): DetailedIndicesReport = mutex.withLock {
        withAutoRelogin {
            val doc = getHtmlDocument("/sigaa/portal/discente/detalhar_indices")
            val (indices, chartUrls) = SigaaHtmlParser.parseDetailedIndices(doc, baseUrl)
            val charts = chartUrls.mapNotNull { url ->
                runCatching { downloadAuthenticatedBytesInternal(url) }.getOrNull()
                    ?.takeIf { it.size > 200 }
            }
            DetailedIndicesReport(indices = indices, chartImagesPng = charts)
        }
    }

    /**
     * Emite e baixa o PDF oficial da Declaração de Vínculo do aluno.
     */
    suspend fun downloadEnrollmentCertificatePdf(): DownloadedFile =
        downloadPortalDocument("Emitir Declaração de Vínculo", "declaracao_vinculo.pdf")

    /**
     * Emite e baixa o PDF oficial do Histórico Acadêmico do aluno.
     */
    suspend fun downloadAcademicTranscriptPdf(): DownloadedFile =
        downloadPortalDocument("Emitir Histórico", "historico_academico.pdf")

    /**
     * Emite o Atestado de Matrícula (retorna PDF ou HTML se não houver matrículas ativas).
     */
    suspend fun downloadEnrollmentProof(): DownloadedFile =
        downloadPortalDocument("Emitir Atestado de Matrícula", "atestado_matricula.pdf")

    private suspend fun downloadPortalDocument(menuLabel: String, fallbackName: String): DownloadedFile =
        mutex.withLock {
            withAutoRelogin {
                val portalDoc = getHtmlDocument("/sigaa/verPortalDiscente.do")
                cachedPortalDoc = portalDoc
                val form = portalDoc.selectFirst("form#form")
                    ?: throw SigaaNavigationException("Formulário do Portal do Discente não encontrado.")
                val anchor = JsfFormHelper.findAnchorByText(form, menuLabel)
                    ?: throw SigaaNavigationException("Opção '$menuLabel' não encontrada no portal.")
                val call = JsfFormHelper.parseJsfcljs(anchor.attr("onclick"))
                    ?: throw SigaaParseException("Não foi possível extrair jsfcljs para '$menuLabel'.")
                val payload = JsfFormHelper.buildFormPayload(form, call.params).toMutableMap()
                payload["subsistema"] = "12100"
                val file = postFormBinary(form.attr("action"), payload, fallbackName = fallbackName)
                if (file.mimeType.startsWith("text/html", ignoreCase = true)) {
                    val html = String(file.bytes, LATIN1)
                    val doc = Jsoup.parse(html)
                    val err = doc.select(".erros li, #painel-erros li, .alert, .alert-danger, .alert-warning, .alert-info")
                        .map { el ->
                            el.text()
                                .replace("×", "")
                                .replace("Fechar", "", ignoreCase = true)
                                .replace("Ops!", "", ignoreCase = true)
                                .replace(Regex("""\s+"""), " ")
                                .trim()
                        }
                        .firstOrNull { it.length > 8 }
                        .orEmpty()
                    if (err.isNotBlank()) {
                        throw SigaaNavigationException(err)
                    }
                    // Se o SIGAA devolveu o próprio portal sem documento (ex.: sem matrícula ativa no semestre)
                    if (doc.selectFirst("ul#main-menu, #menu-dropdown, form#form") != null &&
                        !html.contains("ATESTADO DE MATR", ignoreCase = true)
                    ) {
                        throw SigaaNavigationException(
                            "Documento indisponível no SIGAA neste momento (verifique se há matrícula regular ativa no período)."
                        )
                    }
                }
                file
            }
        }

    /**
     * Consulta o Plano de Curso completo da disciplina (Metodologia, Programa, Cronograma e Avaliações).
     */
    suspend fun getCourseSyllabus(frontEndIdTurma: String): CourseSyllabus = mutex.withLock {
        withAutoRelogin {
            val doc = navigateCourseMenu(frontEndIdTurma, "Plano de Curso")
            SigaaHtmlParser.parseCourseSyllabus(doc)
        }
    }

    /**
     * Consulta o grupo de trabalho do aluno dentro da turma (`Alunos -> Ver Grupo`).
     */
    suspend fun getCourseGroup(frontEndIdTurma: String): CourseGroupInfo = mutex.withLock {
        withAutoRelogin {
            val doc = navigateCourseMenu(frontEndIdTurma, "Ver Grupo")
            SigaaHtmlParser.parseCourseGroup(doc)
        }
    }

    /**
     * Consulta o programa oficial / ementa do componente curricular (`Turma -> Visualizar Programa`).
     */
    suspend fun getCourseProgram(frontEndIdTurma: String): CourseProgramInfo = mutex.withLock {
        withAutoRelogin {
            val doc = navigateCourseMenu(frontEndIdTurma, "Visualizar Programa")
            SigaaHtmlParser.parseCourseProgram(doc)
        }
    }

    /**
     * Abre uma página HTML publicada em `Materiais -> Conteúdo/Página web`.
     */
    suspend fun getCourseContentDetail(frontEndIdTurma: String, contentId: String): CourseContentDetail =
        mutex.withLock {
            withAutoRelogin {
                val listDoc = navigateCourseMenu(frontEndIdTurma, "Conteúdo/Página web")
                val form = listDoc.selectFirst("#scroll-wrapper form")
                    ?: throw SigaaNavigationException("Formulário de conteúdos não encontrado.")
                val link = form.select("a[onclick]").firstOrNull { it.attr("onclick").contains("'$contentId'") }
                    ?: throw SigaaNavigationException("Conteúdo $contentId não encontrado.")
                val call = JsfFormHelper.parseJsfcljs(link.attr("onclick"))
                    ?: throw SigaaParseException("jsfcljs inválido no conteúdo.")
                val payload = JsfFormHelper.buildFormPayload(form, call.params)
                val detailDoc = postFormDocument(form.attr("action"), payload)
                JsfFormHelper.extractMenuState(detailDoc)?.let { activeMenuState = it }
                SigaaHtmlParser.parseCourseContentDetail(detailDoc, contentId)
            }
        }

    /**
     * Abre detalhes/opções de uma enquete da turma e permite votação.
     */
    suspend fun getPollDetail(frontEndIdTurma: String, pollId: String): PollDetail = mutex.withLock {
        withAutoRelogin {
            val listDoc = navigateCourseMenu(frontEndIdTurma, "Enquetes")
            val form = listDoc.selectFirst("#scroll-wrapper form")
                ?: throw SigaaNavigationException("Formulário de enquetes não encontrado.")
            val link = form.select("a[onclick]").firstOrNull { it.attr("onclick").contains("'$pollId'") }
                ?: throw SigaaNavigationException("Enquete $pollId não encontrada.")
            val call = JsfFormHelper.parseJsfcljs(link.attr("onclick"))
                ?: throw SigaaParseException("jsfcljs inválido na enquete.")
            val detailDoc = postFormDocument(form.attr("action"), JsfFormHelper.buildFormPayload(form, call.params))
            JsfFormHelper.extractMenuState(detailDoc)?.let { activeMenuState = it }
            SigaaHtmlParser.parsePollDetail(detailDoc, pollId)
        }
    }

    suspend fun votePoll(frontEndIdTurma: String, pollId: String, optionValue: String): ActionResult =
        mutex.withLock {
            withAutoRelogin {
                val listDoc = navigateCourseMenu(frontEndIdTurma, "Enquetes")
                val listForm = listDoc.selectFirst("#scroll-wrapper form")
                    ?: return@withAutoRelogin ActionResult(false, "Formulário de enquetes não encontrado.")
                val link = listForm.select("a[onclick]").firstOrNull { it.attr("onclick").contains("'$pollId'") }
                    ?: return@withAutoRelogin ActionResult(false, "Enquete não encontrada.")
                val call = JsfFormHelper.parseJsfcljs(link.attr("onclick"))
                    ?: return@withAutoRelogin ActionResult(false, "Link inválido na enquete.")
                val voteDoc = postFormDocument(listForm.attr("action"), JsfFormHelper.buildFormPayload(listForm, call.params))
                val voteForm = voteDoc.selectFirst("#scroll-wrapper form")
                    ?: return@withAutoRelogin ActionResult(false, "Enquete encerrada ou sem formulário de voto.")
                val radio = voteForm.selectFirst("input[type=radio]")
                    ?: return@withAutoRelogin ActionResult(false, "Votação não disponível nesta enquete.")
                val payload = JsfFormHelper.extractHiddenInputs(voteForm).toMutableMap()
                payload[radio.attr("name")] = optionValue
                val submit = voteForm.selectFirst("input[type=submit]")
                if (submit != null && submit.attr("name").isNotBlank()) {
                    payload[submit.attr("name")] = submit.attr("value").ifBlank { "Votar" }
                }
                val resDoc = postFormDocument(voteForm.attr("action"), payload)
                JsfFormHelper.extractMenuState(resDoc)?.let { activeMenuState = it }
                val err = resDoc.select(".erros li, #painel-erros li").text().trim()
                if (err.isNotBlank()) ActionResult(false, err) else ActionResult(true, "Voto registrado com sucesso!")
            }
        }

    /**
     * Lista tópicos do Fórum do Curso (Portal do Discente) e permite criar novos tópicos.
     */
    suspend fun getCoursePortalForumTopics(): List<ForumTopicItem> = mutex.withLock {
        withAutoRelogin {
            val doc = navigatePortalMenu("Ver todos os tópicos", fallbackId = "form:listarTopicosForum")
            SigaaHtmlParser.parseForumTopics(doc)
        }
    }

    suspend fun postCoursePortalForumTopic(title: String, body: String): ActionResult = mutex.withLock {
        withAutoRelogin {
            val formDoc = navigatePortalMenu("Cadastrar novo tópico", fallbackId = "form:novoTopicoForum")
            val form = formDoc.select("form").firstOrNull { it.selectFirst("textarea") != null }
                ?: return@withAutoRelogin ActionResult(false, "Formulário do fórum não encontrado.")
            val payload = JsfFormHelper.extractHiddenInputs(form).toMutableMap()
            val titleInput = form.selectFirst("input[type=text][name]")?.attr("name")
            val bodyInput = form.selectFirst("textarea[name]")?.attr("name")
            if (titleInput != null) payload[titleInput] = title
            if (bodyInput != null) payload[bodyInput] = body
            val submit = form.select("input[type=submit]").firstOrNull {
                val v = it.attr("value").lowercase()
                "cadastr" in v || "enviar" in v || "salvar" in v
            } ?: form.selectFirst("input[type=submit]")
            if (submit != null && submit.attr("name").isNotBlank()) {
                payload[submit.attr("name")] = submit.attr("value")
            }
            val res = postFormDocument(form.attr("action"), payload)
            val err = res.select(".erros li, #painel-erros li").text().trim()
            if (err.isNotBlank()) ActionResult(false, err) else ActionResult(true, "Tópico publicado no Fórum do Curso!")
        }
    }

    /**
     * Atualiza foto de perfil (e/ou descrição/Lattes) via `/sigaa/portais/discente/perfil.jsf`.
     */
    suspend fun updateProfilePhoto(
        fileName: String,
        imageBytes: ByteArray,
        mimeType: String = "image/jpeg",
    ): ActionResult = mutex.withLock {
        withAutoRelogin {
            val doc = getHtmlDocument("/sigaa/portais/discente/perfil.jsf")
            val form = doc.select("form").firstOrNull { it.selectFirst("input[type=file]") != null }
                ?: return@withAutoRelogin ActionResult(false, "Formulário de foto não encontrado em perfil.jsf.")
            val hidden = JsfFormHelper.extractHiddenInputs(form)
            val fileInputName = form.selectFirst("input[type=file][name]")?.attr("name") ?: "alterarFoto"
            val submitBtn = form.select("input[type=submit]").firstOrNull {
                val v = it.attr("value").lowercase()
                "enviar" in v || "alterar" in v || "atualiz" in v || "salvar" in v
            } ?: form.selectFirst("input[type=submit]")

            val multipart = MultipartBody.Builder().setType(MultipartBody.FORM)
            hidden.forEach { (k, v) -> multipart.addLatin1FormDataPart(k, v) }
            multipart.addFormDataPart(
                fileInputName,
                fileName,
                imageBytes.toRequestBody(mimeType.toMediaTypeOrNull()),
            )
            if (submitBtn != null && submitBtn.attr("name").isNotBlank()) {
                multipart.addLatin1FormDataPart(submitBtn.attr("name"), submitBtn.attr("value"))
            }
            val res = postMultipartDocument(form.attr("action"), multipart.build())
            cachedPortalDoc = null // força recarregar foto no perfil
            val err = res.select(".erros li, #painel-erros li").text().trim()
            if (err.isNotBlank() && "sucesso" !in err.lowercase()) {
                ActionResult(false, err)
            } else {
                ActionResult(true, "Foto de perfil enviada ao SIGAA com sucesso!")
            }
        }
    }

    /**
     * Atualiza a cor/tema oficial do SIGAA Beta no servidor (`/sigaa/portal/discente/beta/theme/<1..12>`).
     */
    suspend fun setSigaaThemeColor(themeId: Int): ActionResult = mutex.withLock {
        withAutoRelogin {
            val safeId = themeId.coerceIn(1, 12)
            withContext(Dispatchers.IO) {
                val url = SigaaHtmlParser.resolveUrl(baseUrl, "/sigaa/portal/discente/beta/theme/$safeId")!!
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", USER_AGENT)
                    .header("X-Requested-With", "XMLHttpRequest")
                    .header("Referer", "$baseUrl/sigaa/portais/discente/beta/discente.jsf")
                    .get()
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        cachedPortalDoc = null
                        ActionResult(true, "Cor do SIGAA sincronizada com o site (Tema $safeId)!")
                    } else {
                        ActionResult(false, "Não foi possível sincronizar o tema no site (HTTP ${resp.code}).")
                    }
                }
            }
        }
    }

    private var activeProfileFormDoc: Document? = null

    /**
     * Carrega os dados editáveis do perfil do discente (`/sigaa/portais/discente/perfil.jsf`).
     * Mantém o HTML/ViewState em memória para preservar o desafio aleatório de confirmação
     * (Data de Nascimento, CPF, RG, E-mail ou Usuário) até o envio.
     */
    suspend fun getStudentProfileForm(): StudentProfileForm = mutex.withLock {
        withAutoRelogin {
            val doc = getHtmlDocument("/sigaa/portais/discente/perfil.jsf")
            activeProfileFormDoc = doc
            SigaaHtmlParser.parseStudentProfileForm(doc, baseUrl)
        }
    }

    /**
     * Atualiza as informações do perfil do discente (`/sigaa/portais/discente/perfil.jsf`),
     * incluindo descrição pessoal, áreas de interesse, Lattes, assinatura, foto opcional e
     * confirmação de segurança (senha + desafio aleatório exigido pelo SIGAA).
     */
    suspend fun updateStudentProfile(
        personalDescription: String,
        areasOfInterest: String,
        lattesUrl: String,
        signature: String,
        challengeValue: String = "",
        confirmPassword: String? = null,
        photoFileName: String? = null,
        photoBytes: ByteArray? = null,
        photoMimeType: String = "image/jpeg",
    ): ActionResult = mutex.withLock {
        withAutoRelogin {
            val doc = activeProfileFormDoc ?: getHtmlDocument("/sigaa/portais/discente/perfil.jsf")
            val form = doc.select("form").firstOrNull {
                it.selectFirst("textarea#descricaoPessoal, textarea[name=descricaoPessoal], input[type=file]") != null
            } ?: return@withAutoRelogin ActionResult(false, "Formulário de perfil não encontrado em perfil.jsf.")

            val hidden = LinkedHashMap<String, String>()
            form.select("input[type=hidden][name]").forEach { inp ->
                val name = inp.attr("name").trim()
                if (name.isNotBlank()) hidden[name] = inp.attr("value")
            }
            hidden["descricaoPessoal"] = personalDescription
            hidden["areasInteresse"] = areasOfInterest
            hidden["curriculoLattes"] = lattesUrl
            val sigName = form.selectFirst("textarea[title*=Assinatura]")?.attr("name")
                ?: form.select("textarea[name]").getOrNull(2)?.attr("name")
            if (!sigName.isNullOrBlank()) {
                hidden[sigName] = signature
            }
            val effectivePassword = confirmPassword?.takeIf { it.isNotBlank() } ?: savedPassword.orEmpty()
            val passwordInputName = form.selectFirst("input[type=password][name]")?.attr("name")?.ifBlank { "senha" } ?: "senha"
            hidden[passwordInputName] = effectivePassword

            val parsedForm = SigaaHtmlParser.parseStudentProfileForm(doc, baseUrl)
            if (parsedForm.challengeFieldName.isNotBlank()) {
                val cleanChallenge = challengeValue.ifBlank {
                    when (parsedForm.challengeType) {
                        "cpf", "login" -> savedUsername.orEmpty()
                        else -> ""
                    }
                }
                hidden[parsedForm.challengeFieldName] = cleanChallenge
            }

            val fileInputName = form.selectFirst("input[type=file][name]")?.attr("name") ?: "alterarFoto"
            val submitBtn = form.select("input[type=submit]").firstOrNull {
                val v = it.attr("value").lowercase()
                "gravar" in v || "salvar" in v || "atualiz" in v || "alterar" in v
            } ?: form.selectFirst("input[type=submit]")

            val multipart = MultipartBody.Builder().setType(MultipartBody.FORM)
            hidden.forEach { (k, v) -> multipart.addLatin1FormDataPart(k, v) }
            if (photoBytes != null && photoBytes.isNotEmpty() && !photoFileName.isNullOrBlank()) {
                multipart.addFormDataPart(
                    fileInputName,
                    photoFileName,
                    photoBytes.toRequestBody(photoMimeType.toMediaTypeOrNull()),
                )
            } else {
                multipart.addFormDataPart(
                    fileInputName,
                    "",
                    ByteArray(0).toRequestBody("application/octet-stream".toMediaTypeOrNull()),
                )
            }
            if (submitBtn != null && submitBtn.attr("name").isNotBlank()) {
                multipart.addLatin1FormDataPart(submitBtn.attr("name"), submitBtn.attr("value"))
            }

            val res = postMultipartDocument(form.attr("action"), multipart.build())
            cachedPortalDoc = null
            val err = res.select(".erros li, #painel-erros li, .alert-danger, ul.erros li")
                .map { it.text().replace("×", "").replace("Fechar", "", ignoreCase = true).trim() }
                .filter { it.isNotBlank() }
                .distinct()
                .joinToString("\n")
                .ifBlank {
                    res.selectFirst("#painel-erros")?.text()?.trim().orEmpty()
                }
            if (err.isNotBlank() && "sucesso" !in err.lowercase()) {
                // Atualiza o doc ativo caso o SIGAA tenha gerado um novo desafio após erro
                if (res.selectFirst("form input[type=file]") != null) {
                    activeProfileFormDoc = res
                }
                ActionResult(false, err)
            } else {
                activeProfileFormDoc = null
                val info = res.select(".info li, .sucesso, .alert-success")
                    .map { it.text().replace("×", "").trim() }
                    .firstOrNull { it.isNotBlank() }
                ActionResult(
                    true,
                    info ?: if (photoBytes != null && photoBytes.isNotEmpty()) {
                        "Foto e perfil atualizados no SIGAA com sucesso!"
                    } else {
                        "Perfil atualizado no SIGAA com sucesso!"
                    },
                )
            }
        }
    }

    /**
     * Recarrega os dados atualizados do perfil do aluno (útil após trocar foto ou vínculo).
     */
    suspend fun refreshStudentProfile(): StudentProfile = mutex.withLock {
        withAutoRelogin {
            val portalDoc = getHtmlDocument("/sigaa/verPortalDiscente.do")
            cachedPortalDoc = portalDoc
            var profile = SigaaHtmlParser.parseStudentProfile(portalDoc, baseUrl)
            if (profile.photoUrl == null) {
                runCatching {
                    val perfilDoc = getHtmlDocument("/sigaa/portais/discente/perfil.jsf")
                    val best = SigaaHtmlParser.extractBestPhotoUrl(perfilDoc, baseUrl)
                    if (!best.isNullOrBlank()) {
                        profile = profile.copy(photoUrl = best)
                    }
                }
            }
            profile
        }
    }

    // =========================================================================
    // CAIXA POSTAL (Mensagens Internas /cxpostal/caixa_postal.jsf)
    // =========================================================================

    suspend fun getMailboxInbox(): List<MailboxMessageSummary> = mutex.withLock {
        withAutoRelogin {
            val doc = getHtmlDocument("/sigaa/abrirCaixaPostal.jsf?sistema=2")
            SigaaHtmlParser.parseMailboxList(doc)
        }
    }

    private fun findExactMailboxMessageLink(
        form: org.jsoup.nodes.Element,
        summary: MailboxMessageSummary,
    ): org.jsoup.nodes.Element? {
        val hasNumericId = summary.id.isNotBlank() && summary.id.all { it.isDigit() }
        if (hasNumericId) {
            return form.select("a[onclick]").firstOrNull { a ->
                val oc = a.attr("onclick")
                oc.contains("'${summary.id}'")
            }
        }
        return form.select("a[onclick]").firstOrNull { a ->
            val oc = a.attr("onclick")
            (summary.id.isNotBlank() && !summary.id.startsWith("msg_") && oc.contains("'${summary.id}'")) ||
                (summary.actionKey.isNotBlank() && oc.contains("'${summary.actionKey}'"))
        }
    }

    suspend fun readMailboxMessage(summary: MailboxMessageSummary): MailboxMessageDetail = mutex.withLock {
        withAutoRelogin {
            val doc = getHtmlDocument("/sigaa/abrirCaixaPostal.jsf?sistema=2")
            val form = doc.selectFirst("form#form") ?: doc.selectFirst("form")
            if (form != null) {
                val link = findExactMailboxMessageLink(form, summary)
                val call = JsfFormHelper.parseJsfcljs(link?.attr("onclick"))
                if (call != null) {
                    val payload = JsfFormHelper.buildFullFormPayload(form, call.params)
                    val detailDoc = postFormDocument(form.attr("action"), payload)
                    return@withAutoRelogin SigaaHtmlParser.parseMailboxDetail(detailDoc, summary)
                }
            }
            MailboxMessageDetail(
                id = summary.id,
                subject = summary.subject,
                sender = summary.senderDisplayName.ifBlank { summary.sender },
                date = summary.date,
                body = "Mensagem recebida de ${summary.senderDisplayName.ifBlank { summary.sender }} em ${summary.date}.\n\nAssunto: ${summary.subject}",
            )
        }
    }

    suspend fun sendMailboxMessage(
        recipientLogin: String,
        subject: String,
        body: String,
        attachmentFileName: String? = null,
        attachmentBytes: ByteArray? = null,
        attachmentMimeType: String = "application/octet-stream",
    ): ActionResult = mutex.withLock {
        withAutoRelogin {
            val inboxDoc = getHtmlDocument("/sigaa/abrirCaixaPostal.jsf?sistema=2")
            val form = inboxDoc.selectFirst("form#form") ?: inboxDoc.selectFirst("form")
                ?: return@withAutoRelogin ActionResult(false, "Caixa Postal indisponível.")
            val composeLink = form.select("a[onclick]").firstOrNull {
                val t = it.text().lowercase()
                "enviar" in t || "nova" in t || "escrever" in t
            }
            val composeDoc = if (composeLink != null) {
                val call = JsfFormHelper.parseJsfcljs(composeLink.attr("onclick"))
                if (call != null) postFormDocument(form.attr("action"), JsfFormHelper.buildFormPayload(form, call.params)) else inboxDoc
            } else {
                getHtmlDocument("/cxpostal/envia_mensagem.jsf")
            }
            val sendForm = composeDoc.select("form").firstOrNull { it.selectFirst("textarea") != null }
                ?: return@withAutoRelogin ActionResult(false, "Formulário de envio de mensagem não disponível nesta sessão.")
            val payload = JsfFormHelper.extractHiddenInputs(sendForm).toMutableMap()
            val textInputs = sendForm.select("input[type=text][name]")
            textInputs.firstOrNull { "dest" in it.attr("name").lowercase() || "usu" in it.attr("name").lowercase() }
                ?.let { payload[it.attr("name")] = recipientLogin }
                ?: textInputs.getOrNull(0)?.let { payload[it.attr("name")] = recipientLogin }
            textInputs.firstOrNull { "assunto" in it.attr("name").lowercase() || "titulo" in it.attr("name").lowercase() }
                ?.let { payload[it.attr("name")] = subject }
                ?: textInputs.getOrNull(1)?.let { payload[it.attr("name")] = subject }
            sendForm.selectFirst("textarea[name]")?.let { payload[it.attr("name")] = body }
            val submit = sendForm.select("input[type=submit]").firstOrNull {
                "enviar" in it.attr("value").lowercase()
            } ?: sendForm.selectFirst("input[type=submit]")
            if (submit != null && submit.attr("name").isNotBlank()) {
                payload[submit.attr("name")] = submit.attr("value")
            }
            val fileInput = sendForm.selectFirst("input[type=file][name]")
            val res = if (attachmentBytes != null && attachmentBytes.isNotEmpty() && !attachmentFileName.isNullOrBlank() && fileInput != null) {
                val multipart = MultipartBody.Builder().setType(MultipartBody.FORM)
                payload.forEach { (k, v) -> multipart.addLatin1FormDataPart(k, v) }
                multipart.addFormDataPart(
                    fileInput.attr("name"),
                    attachmentFileName,
                    attachmentBytes.toRequestBody(attachmentMimeType.toMediaTypeOrNull()),
                )
                postMultipartDocument(sendForm.attr("action"), multipart.build())
            } else {
                postFormDocument(sendForm.attr("action"), payload)
            }
            val err = res.select(".erros li, #painel-erros li").text().trim()
            if (err.isNotBlank()) {
                ActionResult(false, err)
            } else {
                ActionResult(
                    true,
                    if (attachmentBytes != null && attachmentBytes.isNotEmpty()) {
                        "Mensagem com anexo enviada via Caixa Postal!"
                    } else {
                        "Mensagem enviada via Caixa Postal!"
                    },
                )
            }
        }
    }

    /**
     * Verifica disponibilidade e latência de um serviço oficial da UNIR (SIGAA ou RU).
     */
    suspend fun pingServiceStatus(url: String): Pair<Boolean, Long> = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                Pair(resp.code in 200..399, elapsed)
            }
        }.getOrElse {
            Pair(false, -1L)
        }
    }

    // =========================================================================
    // PORTAL DO DISCENTE: Calendário, Biblioteca, Matrícula, Bolsas, Estágio,
    // Atividades Complementares, Consultas Gerais, Avaliação, RU/SIPAC e Vínculos
    // =========================================================================

    suspend fun getAcademicCalendars(): Pair<List<CalendarSummary>, AcademicCalendarDetail?> = mutex.withLock {
        withAutoRelogin {
            val listDoc = navigatePortalMenu("Calendário Acadêmico")
            val calendars = SigaaHtmlParser.parseCalendarList(listDoc)
            val firstCal = calendars.firstOrNull()
            val detail = if (firstCal != null) {
                val form = listDoc.selectFirst("form[action*=calendario]")
                    ?: listDoc.select("form").firstOrNull { it.selectFirst("table.listagem") != null }
                if (form != null) {
                    val payload = JsfFormHelper.buildFormPayload(
                        form,
                        mapOf(firstCal.actionKey to firstCal.actionKey, "id" to firstCal.id),
                    )
                    val detailDoc = postFormDocument(form.attr("action"), payload)
                    SigaaHtmlParser.parseAcademicCalendarDetail(detailDoc)
                } else null
            } else null
            calendars to detail
        }
    }

    suspend fun getAcademicCalendarDetail(calendar: CalendarSummary): AcademicCalendarDetail = mutex.withLock {
        withAutoRelogin {
            val listDoc = navigatePortalMenu("Calendário Acadêmico")
            val form = listDoc.selectFirst("form[action*=calendario]")
                ?: listDoc.select("form").firstOrNull { it.selectFirst("table.listagem") != null }
                ?: throw SigaaNavigationException("Formulário de calendário não encontrado.")
            val payload = JsfFormHelper.buildFormPayload(
                form,
                mapOf(calendar.actionKey to calendar.actionKey, "id" to calendar.id),
            )
            val detailDoc = postFormDocument(form.attr("action"), payload)
            SigaaHtmlParser.parseAcademicCalendarDetail(detailDoc)
        }
    }

    suspend fun getLibraryLoans(): List<LibraryLoanItem> = mutex.withLock {
        withAutoRelogin {
            val doc = navigatePortalMenu("Visualizar Empréstimos Ativos")
            SigaaHtmlParser.parseLibraryLoans(doc)
        }
    }

    suspend fun renewLibraryLoans(): ActionResult = mutex.withLock {
        withAutoRelogin {
            val doc = navigatePortalMenu("Renovar Meus Empréstimos")
            val form = doc.selectFirst("form[id*=Renov]") ?: doc.selectFirst("form[action*=renova]")
            if (form == null) {
                return@withAutoRelogin ActionResult(false, "Nenhum empréstimo renovável encontrado na Biblioteca.")
            }
            val checkboxes = form.select("input[type=checkbox][name]")
            if (checkboxes.isEmpty()) {
                return@withAutoRelogin ActionResult(true, "Não há empréstimos ativos pendentes de renovação.")
            }
            val payload = JsfFormHelper.extractHiddenInputs(form).toMutableMap()
            checkboxes.forEach { cb -> payload[cb.attr("name")] = cb.attr("value").ifBlank { "on" } }
            val submit = form.select("input[type=submit]").firstOrNull { "renov" in it.attr("value").lowercase() }
                ?: form.selectFirst("input[type=submit]")
            if (submit != null && submit.attr("name").isNotBlank()) {
                payload[submit.attr("name")] = submit.attr("value")
            }
            val res = postFormDocument(form.attr("action"), payload)
            val msg = res.select(".info li, .sucesso, .erros li, #painel-erros li").text().trim()
            ActionResult(true, msg.ifBlank { "Solicitação de renovação processada na Biblioteca." })
        }
    }

    private var activeLibrarySearchDoc: Document? = null
    private var cachedLibraryBranches: List<LibraryBranchOption> = emptyList()

    /**
     * Retorna as bibliotecas/campi oficiais da UNIR disponíveis no filtro do acervo
     * (`buscaInternaAcervo.jsf`).
     */
    suspend fun getLibraryBranches(): List<LibraryBranchOption> = mutex.withLock {
        withAutoRelogin {
            if (cachedLibraryBranches.isNotEmpty()) return@withAutoRelogin cachedLibraryBranches
            val doc = getHtmlDocument("/sigaa/biblioteca/processos_tecnicos/pesquisas_acervo/pesquisa_interna/buscaInternaAcervo.jsf")
            val branches = SigaaHtmlParser.parseLibraryBranches(doc)
            if (branches.isNotEmpty()) cachedLibraryBranches = branches
            branches
        }
    }

    /**
     * Pesquisa livros e materiais no acervo físico/digital da Biblioteca UNIR
     * (`/sigaa/biblioteca/processos_tecnicos/pesquisas_acervo/pesquisa_interna/buscaInternaAcervo.jsf`),
     * marcando obrigatoriamente `checkDadosPesquisa=on` (e opcionalmente filtrando por campus/biblioteca).
     */
    suspend fun searchLibraryCatalog(
        query: String,
        libraryId: String = "",
    ): List<LibrarySearchResult> = mutex.withLock {
        withAutoRelogin {
            val cleanQuery = query.trim()
            if (cleanQuery.isBlank()) return@withAutoRelogin emptyList()
            val doc = getHtmlDocument("/sigaa/biblioteca/processos_tecnicos/pesquisas_acervo/pesquisa_interna/buscaInternaAcervo.jsf")
            val branches = SigaaHtmlParser.parseLibraryBranches(doc)
            if (branches.isNotEmpty()) cachedLibraryBranches = branches

            val form = doc.selectFirst("form#formBuscaInternaSimples")
                ?: doc.selectFirst("form[action*=buscaInternaAcervo]")
                ?: throw SigaaNavigationException("Formulário de pesquisa da biblioteca não encontrado.")

            val payload = LinkedHashMap<String, String>()
            form.select("input[type=hidden][name]").forEach { h ->
                val name = h.attr("name").trim()
                if (name.isNotBlank()) payload[name] = h.attr("value")
            }

            // Checkbox obrigatório para ativar o campo de pesquisa simples no SIGAA
            val chkDados = form.selectFirst("input[type=checkbox][id$=checkDadosPesquisa]")
                ?: form.selectFirst("input[type=checkbox][name*=checkDadosPesquisa]")
            if (chkDados != null && chkDados.attr("name").isNotBlank()) {
                payload[chkDados.attr("name")] = "on"
            }

            val textInput = form.selectFirst("input[type=text][name]")
            if (textInput != null) {
                payload[textInput.attr("name")] = cleanQuery
            }

            // Inclui valores padrão dos selects (ordenação, registros por página, biblioteca, coleção, tipo)
            val libSelect = form.select("select[name]").firstOrNull { sel ->
                sel.select("option").any { "biblioteca" in it.text().lowercase() }
            }
            form.select("select[name]").forEach { sel ->
                val name = sel.attr("name").trim()
                if (name.isBlank()) return@forEach
                if (sel == libSelect && libraryId.isNotBlank()) {
                    payload[name] = libraryId
                } else {
                    val opt = sel.selectFirst("option[selected]") ?: sel.selectFirst("option")
                    if (opt != null) payload[name] = opt.attr("value")
                }
            }

            if (libraryId.isNotBlank()) {
                val chkLib = form.selectFirst("input[type=checkbox][id$=checkBiblioteca]")
                    ?: form.selectFirst("input[type=checkbox][name*=checkBiblioteca]")
                if (chkLib != null && chkLib.attr("name").isNotBlank()) {
                    payload[chkLib.attr("name")] = "on"
                }
            }

            val submit = form.selectFirst("input[id$=cmdPesquisaInternaSimples]")
                ?: form.select("input[type=submit]").firstOrNull {
                    val v = it.attr("value").lowercase()
                    "pesquis" in v || "buscar" in v
                }
                ?: form.selectFirst("input[type=submit]")
            if (submit != null && submit.attr("name").isNotBlank()) {
                payload[submit.attr("name")] = submit.attr("value")
            }

            val res = postFormDocument(form.attr("action"), payload)
            activeLibrarySearchDoc = res
            SigaaHtmlParser.parseLibrarySearchResults(res)
        }
    }

    /**
     * Consulta os exemplares disponíveis por biblioteca/campus de um título retornado por `searchLibraryCatalog`.
     */
    suspend fun getLibraryBookCopies(
        idTitulo: String,
        fallbackQuery: String = "",
    ): List<LibraryBookCopy> = mutex.withLock {
        withAutoRelogin {
            var doc = activeLibrarySearchDoc
            var link = doc?.selectFirst("form#formBuscaInternaAcervoBibliotecaResultado a[onclick*=\"'idTitulo':'$idTitulo'\"]")
            if (link == null && fallbackQuery.isNotBlank()) {
                // Reexecuta a busca se a página em memória não contiver este título
                val searchDoc = getHtmlDocument("/sigaa/biblioteca/processos_tecnicos/pesquisas_acervo/pesquisa_interna/buscaInternaAcervo.jsf")
                val sf = searchDoc.selectFirst("form#formBuscaInternaSimples")
                if (sf != null) {
                    val p = LinkedHashMap<String, String>()
                    sf.select("input[type=hidden][name]").forEach { if (it.attr("name").isNotBlank()) p[it.attr("name")] = it.attr("value") }
                    sf.selectFirst("input[id$=checkDadosPesquisa]")?.attr("name")?.let { p[it] = "on" }
                    sf.selectFirst("input[type=text][name]")?.attr("name")?.let { p[it] = fallbackQuery.trim() }
                    sf.select("select[name]").forEach { sel ->
                        val opt = sel.selectFirst("option[selected]") ?: sel.selectFirst("option")
                        if (opt != null && sel.attr("name").isNotBlank()) p[sel.attr("name")] = opt.attr("value")
                    }
                    sf.selectFirst("input[id$=cmdPesquisaInternaSimples]")?.let { p[it.attr("name")] = it.attr("value") }
                    doc = postFormDocument(sf.attr("action"), p)
                    activeLibrarySearchDoc = doc
                    link = doc?.selectFirst("form#formBuscaInternaAcervoBibliotecaResultado a[onclick*=\"'idTitulo':'$idTitulo'\"]")
                        ?: doc?.selectFirst("form#formBuscaInternaAcervoBibliotecaResultado a[onclick*=idTitulo]")
                }
            }
            val form = doc?.selectFirst("form#formBuscaInternaAcervoBibliotecaResultado")
                ?: return@withAutoRelogin emptyList()
            val targetLink = link ?: return@withAutoRelogin emptyList()
            val call = JsfFormHelper.parseJsfcljs(targetLink.attr("onclick")) ?: return@withAutoRelogin emptyList()
            val payload = JsfFormHelper.buildFormPayload(form, call.params)
            val detailDoc = postFormDocument(form.attr("action"), payload)
            SigaaHtmlParser.parseLibraryBookCopies(detailDoc)
        }
    }

    suspend fun getEnrollmentReceipt(): EnrollmentReceipt = mutex.withLock {
        withAutoRelogin {
            val primary = runCatching {
                SigaaHtmlParser.parseEnrollmentReceipt(navigatePortalMenu("Ver Comprovante de Matrícula"))
            }.getOrNull()
            if (primary != null && primary.items.isNotEmpty()) {
                return@withAutoRelogin primary
            }
            val processed = runCatching {
                SigaaHtmlParser.parseEnrollmentReceipt(navigatePortalMenu("Ver Resultado do Processamento"))
            }.getOrNull()
            processed?.takeIf { it.items.isNotEmpty() || it.rawSummary.isNotBlank() }
                ?: primary
                ?: EnrollmentReceipt(
                    number = "",
                    period = "",
                    issuedAt = "",
                    items = emptyList(),
                    rawSummary = "Comprovante de matrícula indisponível neste período.",
                )
        }
    }

    suspend fun getPortalOpportunities(): List<PortalOpportunityItem> = mutex.withLock {
        withAutoRelogin {
            val all = mutableListOf<PortalOpportunityItem>()
            runCatching {
                val estagioDoc = navigatePortalMenu("Mural de Vagas")
                all.addAll(SigaaHtmlParser.parsePortalOpportunities(estagioDoc, "Estágio"))
            }
            runCatching {
                val bolsaDoc = navigatePortalMenu("Oportunidades de Bolsa")
                all.addAll(SigaaHtmlParser.parsePortalOpportunities(bolsaDoc, "Bolsa"))
            }
            runCatching {
                val minhasBolsasDoc = navigatePortalMenu("Minhas Bolsas na Instituição")
                all.addAll(SigaaHtmlParser.parsePortalOpportunities(minhasBolsasDoc, "Minhas Bolsas"))
            }
            runCatching {
                val compDoc = navigatePortalMenu("Registro de Atividades Curriculares Complementares")
                all.addAll(SigaaHtmlParser.parsePortalOpportunities(compDoc, "Atividades Complementares"))
            }
            all
        }
    }

    suspend fun searchCurricularComponents(query: String): List<ComponentSearchResult> = mutex.withLock {
        withAutoRelogin {
            val doc = navigatePortalMenu("Consultar Componente Curricular")
            val form = doc.selectFirst("form#formBusca")
                ?: doc.selectFirst("form[action*=busca_geral]")
                ?: throw SigaaNavigationException("Formulário de consulta de componentes não encontrado.")
            val payload = JsfFormHelper.extractHiddenInputs(form).toMutableMap()
            val checkNome = form.selectFirst("input[type=checkbox][id*=Nome], input[type=checkbox][name*=Nome]")
            if (checkNome != null) payload[checkNome.attr("name")] = "on"
            val nameInput = form.selectFirst("input[type=text][id*=nome], input[type=text][name*=nome]")
                ?: form.selectFirst("input[type=text][name]")
            if (nameInput != null) payload[nameInput.attr("name")] = query.trim()
            val submit = form.select("input[type=submit]").firstOrNull { "buscar" in it.attr("value").lowercase() }
                ?: form.selectFirst("input[type=submit]")
            if (submit != null && submit.attr("name").isNotBlank()) {
                payload[submit.attr("name")] = submit.attr("value")
            }
            val res = postFormDocument(form.attr("action"), payload)
            SigaaHtmlParser.parseComponentSearchResults(res)
        }
    }

    suspend fun getInstitutionalEvaluationStatus(): String = mutex.withLock {
        withAutoRelogin {
            val doc = navigatePortalMenu("Consultar o Resultado da Avaliação")
            val msg = doc.select(".erros li, .info li, #painel-erros li, .descricaoOperacao").text().trim()
            val tableSummary = doc.select("table.listagem tbody tr").take(5).joinToString("\n") { it.text().trim() }
            listOf(msg, tableSummary).filter { it.isNotBlank() }.joinToString("\n\n")
                .ifBlank { "Nenhum resultado consolidado de avaliação institucional publicado ainda." }
        }
    }

    private fun findEvaluationLink(listDoc: Document, item: InstitutionalEvaluationItem): org.jsoup.nodes.Element? {
        return listDoc.select("a[onclick]").firstOrNull { a ->
            val oc = a.attr("onclick")
            (item.id.isNotBlank() && !item.id.startsWith("eval_") && oc.contains("'${item.id}'")) ||
                (item.actionKey.isNotBlank() && oc.contains("'${item.actionKey}'"))
        } ?: listDoc.select("table.formulario tbody tr, table.listagem tbody tr").firstOrNull { tr ->
            val tds = tr.select("td")
            tds.size >= 4 &&
                tds[0].text().trim().equals(item.period.trim(), ignoreCase = true) &&
                tds[1].text().trim().equals(item.title.trim(), ignoreCase = true)
        }?.selectFirst("a[onclick]")
    }

    private suspend fun probePendingEvaluationRowUnlocked(
        listDoc: Document,
        item: InstitutionalEvaluationItem,
    ): Pair<Boolean, Document?> {
        val link = findEvaluationLink(listDoc, item) ?: return Pair(false, null)
        val call = JsfFormHelper.parseJsfcljs(link.attr("onclick")) ?: return Pair(false, null)
        val listForm = listDoc.selectFirst("form#${call.formId}")
            ?: listDoc.selectFirst("form#form")
            ?: listDoc.selectFirst("form")
            ?: return Pair(false, null)

        val step1Doc = postFormDocument(
            listForm.attr("action"),
            JsfFormHelper.buildFullFormPayload(listForm, call.params),
        )
        val alreadyDone = SigaaHtmlParser.isEvaluationAlreadyCompleted(step1Doc)
        val stillOnList = step1Doc.selectFirst("table.formulario, table.listagem") != null &&
            step1Doc.select("a[onclick]").any { it.attr("onclick").contains("jsfcljs") }
        return Pair(alreadyDone, if (stillOnList) step1Doc else null)
    }

    /**
     * Consulta todas as Pesquisas / Avaliações Institucionais (abertas para preenchimento obrigatório
     * antes da rematrícula, avaliações respondidas/anteriores e resumo dos resultados).
     *
     * O SIGAA mantém avaliações já respondidas na lista "Preencher" enquanto o prazo não expira,
     * retornando "Avaliação Institucional já realizada." somente ao selecioná-las. Por isso, o SDK
     * cruza a lista com "Rever a Avaliação Anterior" e verifica no servidor quais itens ainda estão
     * realmente pendentes, movendo os já respondidos para `previous` (`isCompleted = true`).
     */
    suspend fun getInstitutionalEvaluations(): InstitutionalEvaluationHub = mutex.withLock {
        withAutoRelogin {
            val previous = runCatching {
                val doc = navigatePortalMenu("Rever a Avaliação Anterior")
                SigaaHtmlParser.parseInstitutionalEvaluationsList(doc, isCompletedList = true)
            }.getOrDefault(emptyList())

            fun normKey(item: InstitutionalEvaluationItem): String =
                "${item.period.trim().lowercase()}|${item.title.trim().lowercase()}"

            var currentListDoc: Document? = runCatching {
                navigatePortalMenu("Preencher a Avaliação Institucional")
            }.getOrNull()
            val rawPending = currentListDoc?.let {
                SigaaHtmlParser.parseInstitutionalEvaluationsList(it, isCompletedList = false)
            }.orEmpty()

            val verifiedPending = mutableListOf<InstitutionalEvaluationItem>()
            val completedInActiveWindow = mutableListOf<InstitutionalEvaluationItem>()
            val activeKeys = mutableSetOf<String>()

            rawPending.forEachIndexed { idx, item ->
                val key = normKey(item)
                activeKeys.add(key)
                if (idx >= 6) {
                    verifiedPending.add(item)
                    return@forEachIndexed
                }
                val docToUse = currentListDoc ?: runCatching {
                    navigatePortalMenu("Preencher a Avaliação Institucional")
                }.getOrNull()
                if (docToUse == null) {
                    verifiedPending.add(item)
                    return@forEachIndexed
                }
                val (alreadyDone, reusableListDoc) = runCatching {
                    probePendingEvaluationRowUnlocked(docToUse, item)
                }.getOrDefault(Pair(false, null))
                currentListDoc = reusableListDoc

                if (alreadyDone) {
                    completedInActiveWindow.add(item.copy(isCompleted = true, canReview = false))
                } else {
                    verifiedPending.add(item)
                }
            }

            // Avaliações do semestre atual (janela aberta) não ficam em "Anteriores" nem oferecem "Ver Respostas"
            val strictlyPrevious = previous.filterNot { prev ->
                normKey(prev) in activeKeys ||
                    completedInActiveWindow.any { normKey(it) == normKey(prev) }
            }

            val resultSummary = runCatching {
                val doc = navigatePortalMenu("Consultar o Resultado da Avaliação")
                val msg = doc.select(".erros li, .info li, #painel-erros li, .descricaoOperacao").text().trim()
                val tableSummary = doc.select("table.listagem tbody tr").take(5).joinToString("\n") { it.text().trim() }
                listOf(msg, tableSummary).filter { it.isNotBlank() }.joinToString("\n\n")
            }.getOrDefault("")

            lastSessionActivityMillis = System.currentTimeMillis()
            InstitutionalEvaluationHub(
                pending = verifiedPending,
                currentCompleted = completedInActiveWindow,
                previous = strictlyPrevious,
                resultSummary = resultSummary.ifBlank {
                    if (verifiedPending.isNotEmpty()) {
                        "Existem ${verifiedPending.size} pesquisa(s) institucional(is) aberta(s). O preenchimento costuma ser obrigatório antes de liberar a rematrícula."
                    } else {
                        "Nenhuma pesquisa institucional pendente neste momento."
                    }
                },
            )
        }
    }

    /**
     * Prepara a sessão JSF no servidor clicando exatamente na Avaliação Institucional escolhida
     * e devolve a URL autenticada pronta para resposta (`/sigaa/avaliacao/introDiscente.jsf`).
     */
    suspend fun openInstitutionalEvaluationSession(item: InstitutionalEvaluationItem): String = mutex.withLock {
        withAutoRelogin {
            val menuLabel = if (item.isCompleted) {
                "Rever a Avaliação Anterior"
            } else {
                "Preencher a Avaliação Institucional"
            }
            val listDoc = navigatePortalMenu(menuLabel)
            val link = findEvaluationLink(listDoc, item)
            val call = JsfFormHelper.parseJsfcljs(link?.attr("onclick"))
            if (call != null) {
                val form = listDoc.selectFirst("form#${call.formId}")
                    ?: listDoc.selectFirst("form#form")
                    ?: listDoc.selectFirst("form")
                if (form != null) {
                    val res = postFormDocument(form.attr("action"), JsfFormHelper.buildFullFormPayload(form, call.params))
                    lastSessionActivityMillis = System.currentTimeMillis()
                    val loc = res.location().orEmpty()
                    if (loc.startsWith("http", ignoreCase = true)) {
                        return@withAutoRelogin loc
                    }
                }
            }
            "$baseUrl/sigaa/avaliacao/introDiscente.jsf"
        }
    }

    private var activeEvaluationDoc: Document? = null

    private suspend fun postFormDocumentPairs(
        pathOrUrl: String,
        params: List<Pair<String, String>>,
    ): Document = withContext(Dispatchers.IO) {
        val fullUrl = SigaaHtmlParser.resolveUrl(baseUrl, pathOrUrl)
            ?: throw SigaaNetworkException("URL inválida: $pathOrUrl")
        val bodyBuilder = FormBody.Builder(LATIN1)
        params.forEach { (k, v) -> bodyBuilder.add(k, v) }
        val request = Request.Builder()
            .url(fullUrl)
            .header("User-Agent", USER_AGENT)
            .post(bodyBuilder.build())
            .build()
        try {
            httpClient.newCall(request).execute().use { response ->
                val bytes = response.body?.bytes() ?: ByteArray(0)
                val html = String(bytes, LATIN1)
                val doc = Jsoup.parse(html, response.request.url.toString())
                if (isSessionExpiredDocument(doc) && !pathOrUrl.contains("logar.do")) {
                    throw SigaaSessionExpiredException()
                }
                doc
            }
        } catch (e: IOException) {
            throw SigaaNetworkException("Falha na requisição POST $pathOrUrl", e)
        }
    }

    private suspend fun fetchInstitutionalEvaluationDocUnlocked(item: InstitutionalEvaluationItem): Document {
        val menuLabel = if (item.isCompleted) {
            "Rever a Avaliação Anterior"
        } else {
            "Preencher a Avaliação Institucional"
        }
        val listDoc = navigatePortalMenu(menuLabel)
        val link = findEvaluationLink(listDoc, item)
            ?: throw SigaaNavigationException("Avaliação institucional '${item.title}' não localizada.")
        val call = JsfFormHelper.parseJsfcljs(link.attr("onclick"))
            ?: throw SigaaParseException("Link inválido na lista de avaliações.")
        val listForm = listDoc.selectFirst("form#${call.formId}")
            ?: listDoc.selectFirst("form#form")
            ?: listDoc.selectFirst("form")
            ?: throw SigaaNavigationException("Formulário da avaliação não encontrado.")

        val step1Doc = postFormDocument(listForm.attr("action"), JsfFormHelper.buildFullFormPayload(listForm, call.params))
        if (item.isCompleted || SigaaHtmlParser.isEvaluationAlreadyCompleted(step1Doc)) {
            return step1Doc
        }

        // Na tela de introdução (`introDiscente.jsf`), clica automaticamente em "Preencher Avaliação"
        val startLink = step1Doc.select("a[onclick]").firstOrNull { a ->
            val txt = a.text().lowercase()
            "preencher" in txt || "iniciar" in txt || "avaliar" in txt
        }
        val startCall = JsfFormHelper.parseJsfcljs(startLink?.attr("onclick"))
        if (startCall != null) {
            val introForm = step1Doc.selectFirst("form#${startCall.formId}")
                ?: step1Doc.select("form").firstOrNull { it.attr("action").contains("introDiscente") }
                ?: step1Doc.selectFirst("form")
            if (introForm != null) {
                return postFormDocument(
                    introForm.attr("action"),
                    JsfFormHelper.buildFullFormPayload(introForm, startCall.params),
                )
            }
        }
        return step1Doc
    }

    /**
     * Carrega nativamente todo o questionário da Avaliação Institucional (aberta para resposta ou
     * anterior somente-leitura), sem precisar abrir WebView.
     */
    suspend fun loadInstitutionalEvaluationForm(
        item: InstitutionalEvaluationItem,
    ): InstitutionalEvaluationFormDetail = mutex.withLock {
        withAutoRelogin {
            val formDoc = fetchInstitutionalEvaluationDocUnlocked(item)
            if (!item.isCompleted) {
                activeEvaluationDoc = formDoc
            }
            lastSessionActivityMillis = System.currentTimeMillis()
            SigaaHtmlParser.parseInstitutionalEvaluationForm(
                doc = formDoc,
                item = item,
                isReadOnly = item.isCompleted,
            )
        }
    }

    /**
     * Salva rascunho (`finalize = false`) ou finaliza oficialmente (`finalize = true`)
     * a Avaliação Institucional diretamente no servidor JSF do SIGAA (`/sigaa/avaliacao/discente.jsf`).
     */
    suspend fun submitInstitutionalEvaluationForm(
        item: InstitutionalEvaluationItem,
        selectAnswers: Map<String, String>,
        multiAnswers: Map<String, Set<String>>,
        commentAnswers: Map<String, String>,
        finalize: Boolean,
    ): ActionResult = mutex.withLock {
        withAutoRelogin {
            val formDoc = activeEvaluationDoc ?: fetchInstitutionalEvaluationDocUnlocked(item)
            val form = formDoc.selectFirst("form#form")
                ?: formDoc.select("form").firstOrNull { it.selectFirst("div.aba, select[name^=p_]") != null }
                ?: return@withAutoRelogin ActionResult(false, "Sessão do formulário de avaliação expirou. Reabra o questionário.")

            val targetLinkText = if (finalize) "Finalizar" else "Salvar"
            val actionLink = form.select("a[onclick]").firstOrNull { a ->
                a.text().trim().equals(targetLinkText, ignoreCase = true)
            }
            val actionCall = JsfFormHelper.parseJsfcljs(actionLink?.attr("onclick"))
                ?: return@withAutoRelogin ActionResult(false, "Botão '$targetLinkText' não encontrado no formulário do SIGAA.")

            val pairs = mutableListOf<Pair<String, String>>()
            // IMPORTANTE: extrai APENAS input[type=hidden] para não incluir checkboxes p_* desmarcados nem c_* duplicados!
            val hiddenOnly = LinkedHashMap<String, String>()
            form.select("input[type=hidden][name]").forEach { inp ->
                val name = inp.attr("name").trim()
                if (name.isNotBlank()) hiddenOnly[name] = inp.attr("value")
            }
            // Sobrescreve/adiciona parâmetros do botão oficial Salvar ou Finalizar
            actionCall.params.forEach { (k, v) -> hiddenOnly[k] = v }
            hiddenOnly.forEach { (k, v) -> pairs.add(k to v) }

            // Adiciona todas as seleções de escala (<select>)
            form.select("select[name]").forEach { sel ->
                val name = sel.attr("name")
                val value = selectAnswers[name] ?: sel.selectFirst("option[selected]")?.attr("value").orEmpty()
                pairs.add(name to value)
            }

            // Adiciona apenas as caixas de múltipla escolha marcadas pelo usuário (<input type="checkbox" name="p_*">)
            multiAnswers.forEach { (fieldName, chosenSet) ->
                chosenSet.distinct().forEach { value ->
                    if (value.isNotBlank()) pairs.add(fieldName to value)
                }
            }

            // Adiciona campos de texto condicionais das alternativas (<input type="text" name="c_*">) sem duplicar
            val addedTextFields = mutableSetOf<String>()
            form.select("input[type=text][name]").forEach { inp ->
                val name = inp.attr("name").trim()
                if (name.isNotBlank() && !inp.hasAttr("readonly") && addedTextFields.add(name)) {
                    val maxLen = inp.attr("maxlength").toIntOrNull()?.coerceIn(20, 600) ?: 60
                    val textVal = commentAnswers[name] ?: inp.attr("value").trim()
                    pairs.add(name to textVal.take(maxLen))
                }
            }

            // Adiciona comentários opcionais (<textarea>)
            form.select("textarea[name]").forEach { ta ->
                val name = ta.attr("name")
                val textVal = commentAnswers[name] ?: ta.text().trim()
                pairs.add(name to textVal.take(600))
            }

            val resDoc = postFormDocumentPairs(form.attr("action"), pairs)
            lastSessionActivityMillis = System.currentTimeMillis()
            val err = resDoc.select(".erros li, #painel-erros li, .alert-danger")
                .map { it.text().replace("×", "").replace("Fechar", "", ignoreCase = true).trim() }
                .filter { it.isNotBlank() }
                .joinToString("\n")

            if (err.isNotBlank() && "sucesso" !in err.lowercase()) {
                // Mantém o ViewState atualizado caso o SIGAA peça alguma resposta obrigatória faltante
                if (resDoc.selectFirst("form#form div.aba") != null) {
                    activeEvaluationDoc = resDoc
                }
                ActionResult(false, err)
            } else {
                activeEvaluationDoc = if (finalize) null else resDoc
                val info = resDoc.select(".info li, .sucesso, .alert-success")
                    .map { it.text().replace("×", "").replace("Fechar", "", ignoreCase = true).trim() }
                    .firstOrNull { it.isNotBlank() }
                ActionResult(
                    true,
                    info ?: if (finalize) {
                        "Avaliação Institucional finalizada e enviada ao SIGAA com sucesso!"
                    } else {
                        "Rascunho da Avaliação Institucional salvo no SIGAA!"
                    },
                )
            }
        }
    }

    suspend fun getRuSipacStatus(): String = mutex.withLock {
        withAutoRelogin {
            val res = runCatching {
                getHtmlDocument("/sigaa/entrarSistema.do?sistema=sipac&url=restaurante/vendas/saldo_cartao.jsf?voltar=/sigaa/verPortalDiscente")
            }.getOrNull()
            val text = res?.select("#conteudo, .ufrn-container, table.visualizacao, .erros, .info")?.text()?.trim().orEmpty()
            if (text.isNotBlank()) text.take(400) else "Integração RU/SIPAC requer sessão ativa no SIPAC (https://sipac.unir.br)."
        }
    }

    /**
     * Consulta nativamente o Saldo do Cartão do RU, extrato de transações e orientações de recarga GRU
     * diretamente via SSO SIGAA -> SIPAC (`saldo_cartao.jsf` e `form_compra_credito_gru.jsf`).
     */
    suspend fun getRuSipacSummary(): RuCardBalanceReport = mutex.withLock {
        withAutoRelogin {
            val saldoDoc = runCatching {
                getHtmlDocument("/sigaa/entrarSistema.do?sistema=sipac&url=restaurante/vendas/saldo_cartao.jsf?voltar=/sigaa/verPortalDiscente")
            }.getOrNull()
            if (saldoDoc == null) {
                return@withAutoRelogin RuCardBalanceReport(
                    hasCard = false,
                    balanceLabel = "SIPAC lento",
                    statusMessage = "O servidor do SIPAC (sipac.unir.br) demorou para responder. Toque em Atualizar ou use o botão Comprar Créditos (GRU).",
                    gruInfoMessage = "A compensação da GRU acontece em até 72h após o pagamento.",
                )
            }
            val gruDoc = runCatching {
                getHtmlDocument("/sigaa/entrarSistema.do?sistema=sipac&url=restaurante/vendas/form_compra_credito_gru.jsf?voltar=/sigaa/verPortalDiscente")
            }.getOrNull()
            lastSessionActivityMillis = System.currentTimeMillis()
            SigaaHtmlParser.parseRuSipacBalance(saldoDoc, gruDoc)
        }
    }

    suspend fun getAvailableBonds(): List<StudentBond> = mutex.withLock {
        withAutoRelogin {
            val doc = getHtmlDocument("/sigaa/vinculos.jsf")
            SigaaHtmlParser.parseStudentBonds(doc)
        }
    }

    suspend fun switchBond(bond: StudentBond): StudentProfile = mutex.withLock {
        withAutoRelogin {
            getHtmlDocument(bond.switchHref)
            activeCourseId = null
            activeMenuState = null
            activePageDoc = null
            cachedPortalDoc = null
            cachedPortalDocAtMillis = 0L
            cachedTurmasDoc = null
            cachedTurmasDocAtMillis = 0L
            val portalDoc = getFreshPortalDoc(maxAgeMs = 0L)
            SigaaHtmlParser.parseStudentProfile(portalDoc, baseUrl)
        }
    }

    private suspend fun getFreshPortalDoc(maxAgeMs: Long = 180_000L): Document {
        val cached = cachedPortalDoc
        if (cached != null && maxAgeMs > 0L && (System.currentTimeMillis() - cachedPortalDocAtMillis) < maxAgeMs) {
            return cached
        }
        return getHtmlDocument("/sigaa/verPortalDiscente.do").also {
            cachedPortalDoc = it
            cachedPortalDocAtMillis = System.currentTimeMillis()
        }
    }

    private suspend fun navigatePortalMenu(label: String, fallbackId: String? = null): Document {
        // Navegar pelo Portal do Discente desloca o contexto da sessão JSF fora do AVA;
        // invalidar activeCourseId evita ViewState obsoleto ao abrir Tarefas/Turma depois.
        activeCourseId = null
        activeMenuState = null

        suspend fun tryPost(portalDoc: Document): Document? {
            val form = portalDoc.selectFirst("form#form") ?: return null
            val anchor = JsfFormHelper.findAnchorByText(form, label)
                ?: fallbackId?.let { form.selectFirst("a[id='$it']") }
                ?: return null
            val call = JsfFormHelper.parseJsfcljs(anchor.attr("onclick")) ?: return null
            val payload = JsfFormHelper.buildFormPayload(form, call.params).toMutableMap()
            payload["subsistema"] = "12100"
            val result = postFormDocument(form.attr("action"), payload)
            // Se o SIGAA devolveu erro de ViewState expirado ou caiu de volta no portal sem navegar, tenta fresco!
            val bodyText = result.text()
            if (isSessionExpiredDocument(result) ||
                "comportamento inesperado" in bodyText.lowercase() ||
                "viewstate" in bodyText.lowercase()
            ) {
                return null
            }
            return result
        }

        // Fast path: reutiliza Portal do Discente em cache (< 3 min), eliminando 1 GET inteiro por clique!
        val cached = cachedPortalDoc
        if (cached != null && (System.currentTimeMillis() - cachedPortalDocAtMillis) < 180_000L) {
            tryPost(cached)?.let { return it }
        }

        val freshPortal = getFreshPortalDoc(maxAgeMs = 0L)
        val form = freshPortal.selectFirst("form#form")
            ?: throw SigaaNavigationException("Formulário do Portal do Discente não encontrado.")
        val anchor = JsfFormHelper.findAnchorByText(form, label)
            ?: fallbackId?.let { form.selectFirst("a[id='$it']") }
            ?: throw SigaaNavigationException("Menu '$label' não encontrado no Portal do Discente.")
        val call = JsfFormHelper.parseJsfcljs(anchor.attr("onclick"))
            ?: throw SigaaParseException("jsfcljs inválido para '$label'.")
        val payload = JsfFormHelper.buildFormPayload(form, call.params).toMutableMap()
        payload["subsistema"] = "12100"
        return postFormDocument(form.attr("action"), payload)
    }

    /**
     * Baixa recursos autenticados via GET (ex.: `/shared/verFoto`, `/sigaa/verProducao`, `/sigaa/cewolf`)
     * sem bloquear no mutex do TurmaVirtualMBean, permitindo carregamento paralelo e imediato de fotos.
     */
    suspend fun downloadAuthenticatedBytes(absoluteOrRelativeUrl: String): ByteArray {
        return try {
            downloadAuthenticatedBytesInternal(absoluteOrRelativeUrl)
        } catch (e: SigaaSessionExpiredException) {
            mutex.withLock {
                val u = savedUsername
                val p = savedPassword
                if (u != null && p != null) {
                    loginInternal(u, p)
                } else {
                    throw e
                }
            }
            downloadAuthenticatedBytesInternal(absoluteOrRelativeUrl)
        }
    }

    private suspend fun downloadAuthenticatedBytesInternal(url: String): ByteArray =
        withContext(Dispatchers.IO) {
            val fullUrl = SigaaHtmlParser.resolveUrl(baseUrl, url)
                ?: throw SigaaNetworkException("URL inválida: $url")
            val request = Request.Builder()
                .url(fullUrl)
                .header("User-Agent", USER_AGENT)
                .header("Referer", "$baseUrl/sigaa/portais/discente/beta/discente.jsf")
                .header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
                .get()
                .build()
            try {
                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw SigaaNetworkException("HTTP ${response.code} ao baixar recurso.")
                    }
                    val contentType = response.header("Content-Type").orEmpty().lowercase()
                    val bytes = response.body?.bytes() ?: ByteArray(0)
                    if ("text/html" in contentType) {
                        val preview = String(bytes, 0, minOf(bytes.size, 600), LATIN1)
                        if ("loginForm" in preview || "sessão expirou" in preview.lowercase()) {
                            throw SigaaSessionExpiredException()
                        }
                        throw SigaaNetworkException("Resposta inesperada (HTML) ao baixar imagem.")
                    }
                    bytes
                }
            } catch (e: IOException) {
                throw SigaaNetworkException("Erro de rede ao baixar recurso.", e)
            }
        }

    private suspend fun <T> withAutoRelogin(block: suspend () -> T): T {
        return try {
            block()
        } catch (e: SigaaSessionExpiredException) {
            val u = savedUsername
            val p = savedPassword
            if (u != null && p != null) {
                loginInternal(u, p)
                block()
            } else {
                throw e
            }
        }
    }

    private suspend fun getHtmlDocument(pathOrUrl: String): Document = withContext(Dispatchers.IO) {
        val fullUrl = SigaaHtmlParser.resolveUrl(baseUrl, pathOrUrl)
            ?: throw SigaaNetworkException("URL inválida: $pathOrUrl")
        val request = Request.Builder()
            .url(fullUrl)
            .header("User-Agent", USER_AGENT)
            .get()
            .build()
        try {
            httpClient.newCall(request).execute().use { response ->
                val bytes = response.body?.bytes() ?: ByteArray(0)
                val html = String(bytes, LATIN1)
                val doc = Jsoup.parse(html, response.request.url.toString())
                if (isSessionExpiredDocument(doc) && !pathOrUrl.contains("verTelaLogin")) {
                    throw SigaaSessionExpiredException()
                }
                doc
            }
        } catch (e: IOException) {
            throw SigaaNetworkException("Falha na requisição GET $pathOrUrl", e)
        }
    }

    private suspend fun postFormDocument(
        pathOrUrl: String,
        params: Map<String, String>,
    ): Document = withContext(Dispatchers.IO) {
        val fullUrl = SigaaHtmlParser.resolveUrl(baseUrl, pathOrUrl)
            ?: throw SigaaNetworkException("URL inválida: $pathOrUrl")
        val bodyBuilder = FormBody.Builder(LATIN1)
        params.forEach { (k, v) -> bodyBuilder.add(k, v) }
        val request = Request.Builder()
            .url(fullUrl)
            .header("User-Agent", USER_AGENT)
            .post(bodyBuilder.build())
            .build()
        try {
            httpClient.newCall(request).execute().use { response ->
                val bytes = response.body?.bytes() ?: ByteArray(0)
                val html = String(bytes, LATIN1)
                val doc = Jsoup.parse(html, response.request.url.toString())
                if (isSessionExpiredDocument(doc) && !pathOrUrl.contains("logar.do")) {
                    throw SigaaSessionExpiredException()
                }
                doc
            }
        } catch (e: IOException) {
            throw SigaaNetworkException("Falha na requisição POST $pathOrUrl", e)
        }
    }

    /**
     * O SIGAA UNIR (JSF 1.2 / JBoss) interpreta campos de texto em `multipart/form-data`
     * usando ISO-8859-1 (Latin-1). OkHttp `addFormDataPart(name, value)` envia UTF-8 por padrão,
     * corrompendo acentos (`SEMINÁRIO` -> `SEMINÃ RIO`). Este helper grava os bytes em ISO-8859-1.
     */
    private fun MultipartBody.Builder.addLatin1FormDataPart(
        name: String,
        value: String,
    ): MultipartBody.Builder {
        val bytes = value.toByteArray(LATIN1)
        return addFormDataPart(name, null, bytes.toRequestBody(null))
    }

    private suspend fun postMultipartDocument(
        pathOrUrl: String,
        body: MultipartBody,
    ): Document = withContext(Dispatchers.IO) {
        val fullUrl = SigaaHtmlParser.resolveUrl(baseUrl, pathOrUrl)
            ?: throw SigaaNetworkException("URL inválida: $pathOrUrl")
        val request = Request.Builder()
            .url(fullUrl)
            .header("User-Agent", USER_AGENT)
            .post(body)
            .build()
        try {
            httpClient.newCall(request).execute().use { response ->
                val bytes = response.body?.bytes() ?: ByteArray(0)
                val html = String(bytes, LATIN1)
                Jsoup.parse(html, response.request.url.toString())
            }
        } catch (e: IOException) {
            throw SigaaNetworkException("Falha no envio multipart $pathOrUrl", e)
        }
    }

    private suspend fun postFormBinary(
        pathOrUrl: String,
        params: Map<String, String>,
        fallbackName: String,
    ): DownloadedFile = withContext(Dispatchers.IO) {
        val fullUrl = SigaaHtmlParser.resolveUrl(baseUrl, pathOrUrl)
            ?: throw SigaaNetworkException("URL inválida: $pathOrUrl")
        val bodyBuilder = FormBody.Builder(LATIN1)
        params.forEach { (k, v) -> bodyBuilder.add(k, v) }
        val request = Request.Builder()
            .url(fullUrl)
            .header("User-Agent", USER_AGENT)
            .post(bodyBuilder.build())
            .build()
        try {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw SigaaNetworkException("Erro HTTP ${response.code} ao baixar arquivo.")
                }
                val contentType = response.header("Content-Type") ?: "application/octet-stream"
                val fileName = SigaaHtmlParser.extractContentDispositionFileName(
                    response.header("Content-Disposition")
                ) ?: fallbackName
                val bytes = response.body?.bytes() ?: ByteArray(0)
                if (contentType.startsWith("text/html") && bytes.size < 25_000) {
                    val html = String(bytes, LATIN1)
                    if ("loginForm" in html || "expirada" in html.lowercase()) {
                        throw SigaaSessionExpiredException()
                    }
                }
                DownloadedFile(fileName = fileName, mimeType = contentType, bytes = bytes)
            }
        } catch (e: IOException) {
            throw SigaaNetworkException("Erro de rede ao baixar arquivo.", e)
        }
    }

    // =========================================================================
    // v3.0: DADOS PESSOAIS, CAIXA POSTAL COMPLETA, MATRÍCULA/MATRIZ E COMPLEMENTARES
    // =========================================================================

    suspend fun getPersonalDataForm(): PersonalDataForm = mutex.withLock {
        withAutoRelogin {
            val doc = getHtmlDocument("/sigaa/portal/discente/dados_pessoais")
            lastSessionActivityMillis = System.currentTimeMillis()
            SigaaHtmlParser.parsePersonalDataForm(doc)
        }
    }

    /**
     * Extrai CPF, Data de Nascimento, RG, E-mail e Login do próprio discente na página
     * oficial `/sigaa/portal/discente/dados_pessoais` para pré-preencher automaticamente
     * o desafio aleatório de segurança do SIGAA ao trocar foto ou editar o perfil.
     */
    suspend fun getStudentSecurityHints(): Map<String, String> = mutex.withLock {
        withAutoRelogin {
            val out = mutableMapOf<String, String>()
            savedUsername?.trim()?.takeIf { it.isNotBlank() }?.let { user ->
                out["login"] = user
                val digits = user.filter { it.isDigit() }
                if (digits.length == 11) {
                    out["cpf"] = "${digits.substring(0, 3)}.${digits.substring(3, 6)}.${digits.substring(6, 9)}-${digits.substring(9, 11)}"
                }
            }
            runCatching {
                val doc = getHtmlDocument("/sigaa/portal/discente/dados_pessoais")
                val personal = SigaaHtmlParser.parsePersonalDataForm(doc)
                if (personal.email.isNotBlank()) out["email"] = personal.email.trim()

                doc.select("tr").forEach { tr ->
                    val label = tr.selectFirst("th, td.rotulo")?.text()?.lowercase()?.trim().orEmpty()
                    val value = tr.select("td").lastOrNull()?.let { td ->
                        td.selectFirst("input[value]")?.attr("value")?.trim()?.takeIf { it.isNotBlank() }
                            ?: td.text().trim()
                    }.orEmpty()
                    if (label.isBlank() || value.isBlank()) return@forEach
                    when {
                        "cpf" in label -> {
                            Regex("""\d{3}\.?\d{3}\.?\d{3}-?\d{2}""").find(value)?.value?.let { out["cpf"] = it }
                        }
                        "nascimento" in label -> {
                            Regex("""\d{2}/\d{2}/\d{4}""").find(value)?.value?.let { out["data"] = it }
                        }
                        ("identidade" in label || label == "rg" || label.startsWith("rg ") || "registro geral" in label) &&
                            "órgão" !in label && "orgao" !in label && "expedi" !in label -> {
                            val rgToken = value.split(" ", "/", "-").firstOrNull { it.count { c -> c.isDigit() } >= 4 } ?: value
                            if (rgToken.length in 4..20) out["rg"] = rgToken.trim()
                        }
                        "e-mail" in label || "email" in label -> {
                            if ("@" in value) out["email"] = value.trim()
                        }
                    }
                }
            }
            out
        }
    }

    suspend fun updatePersonalData(formData: PersonalDataForm): ActionResult = mutex.withLock {
        withAutoRelogin {
            val doc = getHtmlDocument("/sigaa/portal/discente/dados_pessoais")
            val form = doc.selectFirst("form#formDiscente") ?: doc.selectFirst("form")
                ?: return@withAutoRelogin ActionResult(false, "Formulário de dados pessoais não encontrado.")
            val payload = JsfFormHelper.buildFullFormPayload(form, emptyMap()).toMutableMap()
            payload["formDiscente:endCEP"] = formData.cep
            payload["formDiscente:txtLogradouro"] = formData.logradouro
            payload["formDiscente:txtNumero"] = formData.numero
            payload["formDiscente:txtComplemento"] = formData.complemento
            payload["formDiscente:txtBairro"] = formData.bairro
            payload["formDiscente:telFixoDDD"] = formData.telFixoDdd
            payload["formDiscente:txtTelefone"] = formData.telFixo
            payload["formDiscente:telCelDDD"] = formData.telCelDdd
            payload["formDiscente:txtCelular"] = formData.telCel
            payload["formDiscente:txtEmail"] = formData.email
            payload["formDiscente:banco"] = formData.banco
            payload["formDiscente:agencia"] = formData.agencia
            payload["formDiscente:dvAgencia"] = formData.dvAgencia
            payload["formDiscente:contacorrente"] = formData.contaCorrente
            payload["formDiscente:dvContaCorrente"] = formData.dvContaCorrente
            val confirmBtn = form.selectFirst("input[name$=btnConfirmar], input[value=Confirmar]")
            if (confirmBtn != null && confirmBtn.attr("name").isNotBlank()) {
                payload[confirmBtn.attr("name")] = confirmBtn.attr("value").ifBlank { "Confirmar" }
            }
            val res = postFormDocument(form.attr("action"), payload)
            lastSessionActivityMillis = System.currentTimeMillis()
            val err = res.select(".erros li, #painel-erros li").text().trim()
            if (err.isNotBlank() && "sucesso" !in err.lowercase()) {
                ActionResult(false, err)
            } else {
                ActionResult(true, "Dados pessoais e contato atualizados no SIGAA!")
            }
        }
    }

    private suspend fun openMailboxFolderDoc(folder: MailboxFolder, page: Int = 0): Document {
        var doc = getHtmlDocument("/sigaa/abrirCaixaPostal.jsf?sistema=2")
        if (doc.selectFirst("form#form, table.rich-table") == null) {
            doc = getHtmlDocument("/cxpostal/caixa_postal.jsf")
        }
        lastSessionActivityMillis = System.currentTimeMillis()
        val form = doc.selectFirst("form#form") ?: doc.selectFirst("form")
        if (form != null) {
            val targetId = when (folder) {
                MailboxFolder.SENT -> "form:cxSaida"
                MailboxFolder.TRASH -> "form:cmdLixeira"
                MailboxFolder.INBOX -> "form:cxEntrada"
            }
            val folderLink = doc.select("a[onclick]").firstOrNull { a ->
                val oc = a.attr("onclick")
                val id = a.attr("id")
                id == targetId || oc.contains(targetId)
            } ?: doc.select("a[onclick]").firstOrNull { a ->
                val t = (a.text() + " " + a.attr("title")).lowercase()
                when (folder) {
                    MailboxFolder.SENT -> "saída" in t || "saida" in t || "enviada" in t
                    MailboxFolder.TRASH -> "lixeira" in t || "exclu" in t
                    MailboxFolder.INBOX -> "entrada" in t
                }
            }
            val call = JsfFormHelper.parseJsfcljs(folderLink?.attr("onclick"))
            if (call != null) {
                val fForm = doc.selectFirst("form#${call.formId}") ?: form
                doc = postFormDocument(fForm.attr("action"), JsfFormHelper.buildFullFormPayload(fForm, call.params))
            } else {
                val submitBtn = form.select("input[type=submit], button").firstOrNull { btn ->
                    val id = btn.attr("id")
                    val name = btn.attr("name")
                    val v = (btn.attr("value") + " " + btn.text()).lowercase()
                    id == targetId || name == targetId || when (folder) {
                        MailboxFolder.SENT -> "saída" in v || "saida" in v
                        MailboxFolder.TRASH -> "lixeira" in v
                        MailboxFolder.INBOX -> "entrada" in v
                    }
                }
                if (submitBtn != null && submitBtn.attr("name").isNotBlank()) {
                    doc = postFormDocument(
                        form.attr("action"),
                        JsfFormHelper.buildFullFormPayload(form, mapOf(submitBtn.attr("name") to submitBtn.attr("value"))),
                    )
                }
            }
        }
        if (page > 0) {
            val pForm = doc.selectFirst("form#form") ?: doc.selectFirst("form")
            val pagSelect = pForm?.selectFirst("select[name*=Paginacao]")
            if (pForm != null && pagSelect != null) {
                val payload = JsfFormHelper.buildFullFormPayload(pForm, emptyMap()).toMutableMap()
                payload[pagSelect.attr("name")] = page.toString()
                doc = postFormDocument(pForm.attr("action"), payload)
            } else if (pForm != null) {
                repeat(page.coerceAtMost(5)) {
                    val curForm = doc.selectFirst("form#form") ?: doc.selectFirst("form") ?: return@repeat
                    val payload = JsfFormHelper.buildFullFormPayload(curForm, emptyMap()).toMutableMap()
                    payload["form:next.x"] = "5"
                    payload["form:next.y"] = "5"
                    doc = postFormDocument(curForm.attr("action"), payload)
                }
            }
        }
        return doc
    }

    suspend fun getMailboxPage(
        folder: MailboxFolder = MailboxFolder.INBOX,
        page: Int = 0,
    ): MailboxPageResult = mutex.withLock {
        withAutoRelogin {
            val doc = openMailboxFolderDoc(folder, page)
            SigaaHtmlParser.parseMailboxPage(doc, folder, page)
        }
    }

    /**
     * Carrega a Caixa de Entrada e a Caixa de Saída (Enviadas) e resolve os nomes reais
     * dos remetentes pessoais que aparecem só como CPF/login na listagem do SIGAA.
     */
    suspend fun getMailboxConversationMessages(
        knownNames: Map<String, String> = emptyMap(),
        maxPersonalNameLookups: Int = 6,
    ): Pair<List<MailboxMessageSummary>, Map<String, String>> = mutex.withLock {
        withAutoRelogin {
            val resolvedNames = knownNames.toMutableMap()
            val inboxDoc = openMailboxFolderDoc(MailboxFolder.INBOX, 0)
            val inboxList = SigaaHtmlParser.parseMailboxList(inboxDoc, isSentFolder = false)

            // Resolve nomes reais de remetentes pessoais cujo login é numérico/CPF
            val unresolvedPersonal = inboxList
                .filter { !it.isInstitutional && it.senderLogin.isNotBlank() && !resolvedNames.containsKey(it.senderLogin) }
                .distinctBy { it.senderLogin }
                .take(maxPersonalNameLookups)

            var currentDoc = inboxDoc
            for (msg in unresolvedPersonal) {
                runCatching {
                    val form = currentDoc.selectFirst("form#form") ?: currentDoc.selectFirst("form") ?: return@runCatching
                    val link = findExactMailboxMessageLink(form, msg) ?: return@runCatching
                    val call = JsfFormHelper.parseJsfcljs(link.attr("onclick")) ?: return@runCatching
                    val detailDoc = postFormDocument(form.attr("action"), JsfFormHelper.buildFullFormPayload(form, call.params))
                    val detail = SigaaHtmlParser.parseMailboxDetail(detailDoc, msg)
                    if (detail.sender.isNotBlank() && detail.sender != msg.sender) {
                        resolvedNames[msg.senderLogin] = detail.sender
                    }
                    // Volta para entrada para o próximo lookup se necessário
                    currentDoc = openMailboxFolderDoc(MailboxFolder.INBOX, 0)
                }
            }

            val sentDoc = runCatching { openMailboxFolderDoc(MailboxFolder.SENT, 0) }.getOrNull()
            val sentList = sentDoc?.let { SigaaHtmlParser.parseMailboxList(it, isSentFolder = true) }.orEmpty()

            val enriched = (inboxList + sentList).map { msg ->
                val resolved = resolvedNames[msg.senderLogin]
                if (!resolved.isNullOrBlank()) msg.copy(senderDisplayName = resolved) else msg
            }
            enriched to resolvedNames
        }
    }

    suspend fun readMailboxMessageFromFolder(
        summary: MailboxMessageSummary,
        folder: MailboxFolder = if (summary.isSentByMe) MailboxFolder.SENT else MailboxFolder.INBOX,
        page: Int = 0,
    ): MailboxMessageDetail = mutex.withLock {
        withAutoRelogin {
            val targetPage = if (summary.isSentByMe) 0 else page
            val listDoc = openMailboxFolderDoc(folder, targetPage)
            val form = listDoc.selectFirst("form#form") ?: listDoc.selectFirst("form")
                ?: return@withAutoRelogin MailboxMessageDetail(
                    id = summary.id,
                    subject = summary.subject,
                    sender = summary.senderDisplayName.ifBlank { summary.sender },
                    date = summary.date,
                    body = summary.subject,
                )
            val link = findExactMailboxMessageLink(form, summary)
            val call = JsfFormHelper.parseJsfcljs(link?.attr("onclick"))
                ?: return@withAutoRelogin MailboxMessageDetail(
                    id = summary.id,
                    subject = summary.subject,
                    sender = summary.senderDisplayName.ifBlank { summary.sender },
                    date = summary.date,
                    body = summary.subject,
                )
            val detailDoc = postFormDocument(form.attr("action"), JsfFormHelper.buildFullFormPayload(form, call.params))
            lastSessionActivityMillis = System.currentTimeMillis()
            SigaaHtmlParser.parseMailboxDetail(detailDoc, summary)
        }
    }

    suspend fun markAllMailboxRead(): ActionResult = mutex.withLock {
        withAutoRelogin {
            val doc = getHtmlDocument("/sigaa/abrirCaixaPostal.jsf?sistema=2")
            val form = doc.selectFirst("form#form") ?: doc.selectFirst("form")
                ?: return@withAutoRelogin ActionResult(false, "Caixa Postal indisponível.")
            val payload = JsfFormHelper.buildFullFormPayload(form, emptyMap()).toMutableMap()
            payload["form:selectOpMarcarMsg"] = "11" // Marcar todas como lidas
            postFormDocument(form.attr("action"), payload)
            lastSessionActivityMillis = System.currentTimeMillis()
            ActionResult(true, "Todas as mensagens foram marcadas como lidas!")
        }
    }

    private suspend fun deleteSingleMessageUnlocked(
        summary: MailboxMessageSummary,
        folder: MailboxFolder,
        page: Int,
    ): Boolean {
        if (summary.id.startsWith("local_")) return true
        val targetFolder = if (summary.isSentByMe) MailboxFolder.SENT else folder
        val targetPage = if (summary.isSentByMe) 0 else page
        val doc = openMailboxFolderDoc(targetFolder, targetPage)
        val form = doc.selectFirst("form#form") ?: doc.selectFirst("form") ?: return false
        val link = findExactMailboxMessageLink(form, summary) ?: return false
        val call = JsfFormHelper.parseJsfcljs(link.attr("onclick")) ?: return false
        val detailDoc = postFormDocument(form.attr("action"), JsfFormHelper.buildFullFormPayload(form, call.params))
        val delForm = detailDoc.selectFirst("form#form") ?: detailDoc.selectFirst("form") ?: return false
        val delLink = delForm.selectFirst("a#form\\:remover, a[id*=remover]")
        val delCall = JsfFormHelper.parseJsfcljs(delLink?.attr("onclick")) ?: return false
        postFormDocument(delForm.attr("action"), JsfFormHelper.buildFullFormPayload(delForm, delCall.params))
        lastSessionActivityMillis = System.currentTimeMillis()
        return true
    }

    suspend fun deleteMailboxMessage(
        summary: MailboxMessageSummary,
        folder: MailboxFolder = if (summary.isSentByMe) MailboxFolder.SENT else MailboxFolder.INBOX,
        page: Int = 0,
    ): ActionResult = mutex.withLock {
        withAutoRelogin {
            val ok = deleteSingleMessageUnlocked(summary, folder, page)
            if (ok) {
                ActionResult(
                    true,
                    if (folder == MailboxFolder.TRASH) "Mensagem excluída definitivamente!" else "Mensagem movida para a Lixeira!",
                )
            } else {
                ActionResult(false, "Mensagem não localizada na pasta ${folder.label}.")
            }
        }
    }

    /**
     * Exclui todas as mensagens de uma conversa (recebidas e enviadas) usando correspondência exata por `idMensagem`.
     */
    suspend fun deleteMailboxConversation(
        summaries: List<MailboxMessageSummary>,
        fallbackFolder: MailboxFolder = MailboxFolder.INBOX,
        page: Int = 0,
    ): ActionResult = mutex.withLock {
        withAutoRelogin {
            val realMessages = summaries.filterNot { it.id.startsWith("local_") }.distinctBy { it.id }
            if (realMessages.isEmpty()) {
                return@withAutoRelogin ActionResult(true, "Conversa removida.")
            }
            var deletedCount = 0
            for (msg in realMessages) {
                val ok = runCatching { deleteSingleMessageUnlocked(msg, fallbackFolder, page) }.getOrDefault(false)
                if (ok) deletedCount++
            }
            if (deletedCount > 0) {
                val suffix = if (fallbackFolder == MailboxFolder.TRASH) "excluída(s) definitivamente" else "movida(s) para a Lixeira"
                ActionResult(true, "Conversa excluída ($deletedCount mensagem(ns) $suffix)!")
            } else {
                ActionResult(false, "Não foi possível excluir as mensagens desta conversa.")
            }
        }
    }

    /**
     * Esvazia toda a Lixeira da Caixa Postal acionando o botão oficial `form:cmdClear` ("Limpar Lixeira").
     */
    suspend fun emptyMailboxTrash(): ActionResult = mutex.withLock {
        withAutoRelogin {
            val doc = openMailboxFolderDoc(MailboxFolder.TRASH, 0)
            val form = doc.selectFirst("form#form") ?: doc.selectFirst("form")
                ?: return@withAutoRelogin ActionResult(false, "Lixeira da Caixa Postal indisponível.")
            val clearLink = form.selectFirst("a#form\\:cmdClear, a[onclick*=cmdClear], a[title*=Limpar]")
                ?: return@withAutoRelogin ActionResult(false, "Ação Limpar Lixeira não encontrada.")
            val params = JsfFormHelper.parseJsfcljs(clearLink.attr("onclick"))?.params
                ?: mapOf("form:cmdClear" to "form:cmdClear")
            postFormDocument(form.attr("action"), JsfFormHelper.buildFullFormPayload(form, params))
            lastSessionActivityMillis = System.currentTimeMillis()
            ActionResult(true, "Lixeira esvaziada com sucesso!")
        }
    }

    suspend fun downloadMailboxAttachment(
        summary: MailboxMessageSummary,
        folder: MailboxFolder = if (summary.isSentByMe) MailboxFolder.SENT else MailboxFolder.INBOX,
        page: Int = 0,
    ): DownloadedFile? = mutex.withLock {
        withAutoRelogin {
            val targetPage = if (summary.isSentByMe) 0 else page
            val doc = openMailboxFolderDoc(folder, targetPage)
            val form = doc.selectFirst("form#form") ?: doc.selectFirst("form") ?: return@withAutoRelogin null
            val link = findExactMailboxMessageLink(form, summary) ?: return@withAutoRelogin null
            val call = JsfFormHelper.parseJsfcljs(link.attr("onclick")) ?: return@withAutoRelogin null
            val detailDoc = postFormDocument(form.attr("action"), JsfFormHelper.buildFullFormPayload(form, call.params))
            val attachLink = detailDoc.selectFirst("table.lerMsg tbody a[href*=verArquivo], table.lerMsg tbody a[onclick]")
                ?: return@withAutoRelogin null
            val href = attachLink.attr("href")
            val fallbackName = attachLink.text().trim().ifBlank { "anexo_caixa_postal.pdf" }
            if (href.isNotBlank() && href != "#") {
                val bytes = downloadAuthenticatedBytesInternal(href)
                return@withAutoRelogin DownloadedFile(fallbackName, "application/octet-stream", bytes)
            }
            val aCall = JsfFormHelper.parseJsfcljs(attachLink.attr("onclick")) ?: return@withAutoRelogin null
            val aForm = detailDoc.selectFirst("form#${aCall.formId}") ?: detailDoc.selectFirst("form") ?: return@withAutoRelogin null
            postFormBinary(aForm.attr("action"), JsfFormHelper.buildFullFormPayload(aForm, aCall.params), fallbackName)
        }
    }

    private var activeEnrollmentDoc: Document? = null

    private suspend fun openEnrollmentSelectionPageUnlocked(): Document {
        var doc = navigatePortalMenu("Realizar Matrícula")
        // Se o SIGAA exibir primeiro a página de Instruções de Matrícula, avança automaticamente para a seleção de turmas
        val advanceSubmit = doc.select("input[type=submit]").firstOrNull { inp ->
            val v = inp.attr("value").lowercase()
            "iniciar" in v || "continuar" in v || "selecionar turma" in v || "turmas da estrutura" in v
        }
        val advanceLink = doc.select("a[onclick]").firstOrNull { a ->
            val t = a.text().lowercase()
            "iniciar" in t || "selecionar turma" in t || "turmas da estrutura" in t
        }
        if (doc.select("table.listagem input[type=checkbox], table.subFormulario input[type=checkbox]").isEmpty()) {
            if (advanceSubmit != null) {
                val form = advanceSubmit.parents().firstOrNull { it.tagName().equals("form", true) }
                if (form != null) {
                    val payload = JsfFormHelper.buildFullFormPayload(form, emptyMap()).toMutableMap()
                    if (advanceSubmit.attr("name").isNotBlank()) {
                        payload[advanceSubmit.attr("name")] = advanceSubmit.attr("value")
                    }
                    doc = postFormDocument(form.attr("action"), payload)
                }
            } else if (advanceLink != null) {
                val call = JsfFormHelper.parseJsfcljs(advanceLink.attr("onclick"))
                val form = call?.let { doc.selectFirst("form#${it.formId}") } ?: doc.selectFirst("form")
                if (call != null && form != null) {
                    doc = postFormDocument(form.attr("action"), JsfFormHelper.buildFullFormPayload(form, call.params))
                }
            }
        }
        activeEnrollmentDoc = doc
        return doc
    }

    suspend fun getEnrollmentOnlineState(): EnrollmentOnlineState = mutex.withLock {
        withAutoRelogin {
            val doc = openEnrollmentSelectionPageUnlocked()
            lastSessionActivityMillis = System.currentTimeMillis()
            var state = SigaaHtmlParser.parseEnrollmentOnlineState(doc)
            if (!state.isOpen) {
                val orientText = if (state.orientationsSummary.isBlank()) {
                    runCatching {
                        val orientDoc = navigatePortalMenu("Ver Orientações de Matrícula")
                        val blocks = orientDoc.select(".descricaoOperacao, #conteudo p, .visualizacao td")
                            .map { it.text().trim() }
                            .filter {
                                it.length >= 25 &&
                                    !it.contains("Universidade Federal de Rondônia", ignoreCase = true) &&
                                    !it.contains("trancamento", ignoreCase = true)
                            }
                            .distinct()
                            .take(6)
                        blocks.joinToString("\n\n")
                    }.getOrDefault("")
                } else state.orientationsSummary

                val procText = runCatching {
                    val procDoc = navigatePortalMenu("Ver Resultado do Processamento")
                    val msgs = procDoc.select(".alert, .erros li, #painel-erros li, .warning, table.listagem tbody tr")
                        .map { it.text().trim() }
                        .filter { it.length >= 8 && !it.contains("trancamento", ignoreCase = true) }
                        .distinct()
                        .take(5)
                    msgs.joinToString("\n")
                }.getOrDefault("")

                state = state.copy(
                    orientationsSummary = orientText,
                    processingResultSummary = procText,
                )
            }
            state
        }
    }

    suspend fun submitEnrollmentSelection(
        selectedCheckboxes: Map<String, String>,
        confirmPassword: String? = null,
    ): ActionResult = mutex.withLock {
        withAutoRelogin {
            if (selectedCheckboxes.isEmpty()) {
                return@withAutoRelogin ActionResult(false, "Selecione ao menos uma turma para solicitar matrícula.")
            }
            val doc = activeEnrollmentDoc?.takeIf {
                it.select("input[type=checkbox][name]").isNotEmpty()
            } ?: openEnrollmentSelectionPageUnlocked()

            val form = doc.select("form").firstOrNull { it.selectFirst("input[type=checkbox]") != null }
                ?: return@withAutoRelogin ActionResult(false, "Janela de matrícula online não está aberta no momento.")

            val payload = JsfFormHelper.buildFullFormPayload(form, selectedCheckboxes).toMutableMap()
            val submit = form.select("input[type=submit]").firstOrNull {
                val v = it.attr("value").lowercase()
                "adicionar" in v || "confirmar" in v || "matricular" in v
            } ?: form.selectFirst("input[type=submit]")
            if (submit != null && submit.attr("name").isNotBlank()) {
                payload[submit.attr("name")] = submit.attr("value")
            }
            var res = postFormDocument(form.attr("action"), payload)

            // Se o SIGAA avançar para tela de confirmação final (ex.: Confirmar Matrículas / senha), conclui nativamente!
            val confirmBtn = res.select("input[type=submit]").firstOrNull {
                val v = it.attr("value").lowercase()
                "confirmar matr" in v || "finalizar matr" in v || "submeter" in v
            }
            if (confirmBtn != null) {
                val confForm = confirmBtn.parents().firstOrNull { it.tagName().equals("form", true) }
                if (confForm != null) {
                    val confPayload = JsfFormHelper.buildFullFormPayload(confForm, emptyMap()).toMutableMap()
                    val passInput = confForm.selectFirst("input[type=password][name]")
                    if (passInput != null) {
                        val pwd = confirmPassword?.takeIf { it.isNotBlank() } ?: savedPassword.orEmpty()
                        confPayload[passInput.attr("name")] = pwd
                    }
                    if (confirmBtn.attr("name").isNotBlank()) {
                        confPayload[confirmBtn.attr("name")] = confirmBtn.attr("value")
                    }
                    res = postFormDocument(confForm.attr("action"), confPayload)
                }
            }

            activeEnrollmentDoc = null
            lastSessionActivityMillis = System.currentTimeMillis()
            val err = res.select(".erros li, #painel-erros li, .alert-danger")
                .map { it.text().replace("×", "").replace("Fechar", "", ignoreCase = true).trim() }
                .filter { it.isNotBlank() }
                .joinToString("\n")
            if (err.isNotBlank() && "sucesso" !in err.lowercase()) {
                ActionResult(false, err)
            } else {
                ActionResult(true, "Solicitação de matrícula enviada e confirmada no SIGAA! Confira seu comprovante.")
            }
        }
    }

    suspend fun getCurriculumStructure(courseNameFallback: String = ""): CurriculumStructureReport = mutex.withLock {
        withAutoRelogin {
            val doc = navigatePortalMenu("Consultar Estrutura Curricular")
            lastSessionActivityMillis = System.currentTimeMillis()
            val form = doc.selectFirst("form#busca")
            if (form != null) {
                val courseSelect = form.selectFirst("select[name=busca:curso]")
                val courseOpt = courseSelect?.select("option")?.firstOrNull { opt ->
                    courseNameFallback.isNotBlank() &&
                        opt.text().contains(courseNameFallback.substringBefore(" -").trim(), ignoreCase = true)
                }
                val payload = JsfFormHelper.buildFullFormPayload(form, emptyMap()).toMutableMap()
                if (courseOpt != null) {
                    payload["busca:checkCurso"] = "on"
                    payload["busca:curso"] = courseOpt.attr("value")
                }
                payload["busca:somenteAtivas"] = "on"
                val searchBtn = form.selectFirst("input[type=submit][value=Buscar]")
                if (searchBtn != null && searchBtn.attr("name").isNotBlank()) {
                    payload[searchBtn.attr("name")] = searchBtn.attr("value")
                }
                val listDoc = postFormDocument(form.attr("action"), payload)
                val viewLink = listDoc.selectFirst("table.listagem a[onclick][title*=Visualizar], table.listagem a[onclick]")
                val call = JsfFormHelper.parseJsfcljs(viewLink?.attr("onclick"))
                if (call != null) {
                    val lForm = listDoc.selectFirst("form#${call.formId}") ?: listDoc.selectFirst("form")
                    if (lForm != null) {
                        val matrixDoc = postFormDocument(lForm.attr("action"), JsfFormHelper.buildFullFormPayload(lForm, call.params))
                        return@withAutoRelogin SigaaHtmlParser.parseCurriculumMatrix(matrixDoc, courseNameFallback)
                    }
                }
            }
            SigaaHtmlParser.parseCurriculumMatrix(doc, courseNameFallback)
        }
    }

    suspend fun getComplementaryActivities(): ComplementaryActivitySummary = mutex.withLock {
        withAutoRelogin {
            val doc = navigatePortalMenu("Registro de Atividades Curriculares Complementares")
            activeAccListDoc = doc
            lastSessionActivityMillis = System.currentTimeMillis()
            SigaaHtmlParser.parseComplementaryActivities(doc)
        }
    }

    /**
     * Abre o formulário oficial de "Cadastrar Novo Registro" e retorna a lista dinâmica
     * de Tipos de Atividades Curriculares Complementares do currículo do estudante.
     */
    suspend fun getComplementaryActivityFormSpec(): ComplementaryActivityFormSpec = mutex.withLock {
        withAutoRelogin {
            val listDoc = activeAccListDoc?.takeIf {
                it.select("a[onclick]").any { a ->
                    val t = a.text().lowercase()
                    "cadastrar" in t || "novo registro" in t
                }
            } ?: navigatePortalMenu("Registro de Atividades Curriculares Complementares").also {
                activeAccListDoc = it
            }
            val regLink = listDoc.select("a[onclick]").firstOrNull {
                val t = it.text().lowercase()
                "cadastrar" in t || "novo registro" in t
            } ?: throw SigaaNavigationException("Opção 'Cadastrar Novo Registro' indisponível no SIGAA.")
            val call = JsfFormHelper.parseJsfcljs(regLink.attr("onclick"))
                ?: throw SigaaParseException("Ação de cadastro de atividade complementar inválida.")
            val listForm = listDoc.selectFirst("form#${call.formId}") ?: listDoc.selectFirst("form")
                ?: throw SigaaNavigationException("Formulário base de atividades complementares não encontrado.")
            val formDoc = postFormDocument(listForm.attr("action"), JsfFormHelper.buildFullFormPayload(listForm, call.params))
            activeAccFormDoc = formDoc
            lastSessionActivityMillis = System.currentTimeMillis()
            SigaaHtmlParser.parseComplementaryActivityFormSpec(formDoc)
        }
    }

    /**
     * Abre a tela de Detalhes de um registro de Atividade Complementar (incluindo parecer e nome do comprovante).
     */
    suspend fun getComplementaryActivityDetail(entryId: String): ComplementaryActivityDetail = mutex.withLock {
        withAutoRelogin {
            val detailDoc = openAccDetailDocUnlocked(entryId)
            SigaaHtmlParser.parseComplementaryActivityDetail(detailDoc, entryId)
        }
    }

    private suspend fun openAccDetailDocUnlocked(entryId: String): Document {
        val listDoc = activeAccListDoc?.takeIf {
            it.select("a[onclick]").any { a -> a.attr("onclick").contains("'$entryId'") }
        } ?: navigatePortalMenu("Registro de Atividades Curriculares Complementares").also {
            activeAccListDoc = it
        }
        val detailLink = listDoc.select("table.listagem a[onclick], #conteudo a[onclick]").firstOrNull { a ->
            val oc = a.attr("onclick")
            val t = (a.attr("title") + " " + a.text()).lowercase()
            oc.contains("'$entryId'") && ("detalh" in t || "visualiz" in t || "detalh" in oc.lowercase())
        } ?: listDoc.select("table.listagem a[onclick]").firstOrNull { it.attr("onclick").contains("'$entryId'") }
            ?: throw SigaaNavigationException("Registro #$entryId não encontrado na lista do SIGAA.")

        val call = JsfFormHelper.parseJsfcljs(detailLink.attr("onclick"))
            ?: throw SigaaParseException("Ação de detalhamento inválida.")
        val form = listDoc.selectFirst("form#${call.formId}") ?: listDoc.selectFirst("form")
            ?: throw SigaaNavigationException("Formulário da lista de ACC não encontrado.")
        val detailDoc = postFormDocument(form.attr("action"), JsfFormHelper.buildFullFormPayload(form, call.params))
        activeAccDetailDoc = detailDoc
        activeAccDetailEntryId = entryId
        lastSessionActivityMillis = System.currentTimeMillis()
        return detailDoc
    }

    /**
     * Baixa o comprovante oficial (PDF/imagem) anexado a um registro de Atividade Complementar.
     */
    suspend fun downloadComplementaryActivityCertificate(entryId: String): DownloadedFile = mutex.withLock {
        withAutoRelogin {
            val detailDoc = if (activeAccDetailEntryId == entryId && activeAccDetailDoc != null) {
                activeAccDetailDoc!!
            } else {
                openAccDetailDocUnlocked(entryId)
            }
            val fileLink = detailDoc.selectFirst("a[title*=Baixar arquivo], a[title*=Baixar], table.visualizacao a[onclick], table.formulario a[onclick]")
                ?: throw SigaaNavigationException("Nenhum comprovante anexado a este registro.")
            val fallbackName = fileLink.text().trim().ifBlank { "comprovante_acc_$entryId.pdf" }
            val onclick = fileLink.attr("onclick")
            val call = JsfFormHelper.parseJsfcljs(onclick)
            if (call != null) {
                val form = detailDoc.selectFirst("form#${call.formId}") ?: detailDoc.selectFirst("form")
                    ?: throw SigaaNavigationException("Formulário de download do comprovante não encontrado.")
                val payload = JsfFormHelper.buildFullFormPayload(form, call.params)
                return@withAutoRelogin postFormBinary(form.attr("action"), payload, fallbackName)
            }
            val href = fileLink.attr("href").trim()
            if (href.isNotBlank() && href != "#") {
                val bytes = downloadAuthenticatedBytesInternal(href)
                val mime = if (fallbackName.endsWith(".pdf", true)) "application/pdf" else "application/octet-stream"
                return@withAutoRelogin DownloadedFile(fallbackName, mime, bytes)
            }
            throw SigaaNavigationException("Link do comprovante não reconhecido.")
        }
    }

    /**
     * Envia um novo registro de Atividade Curricular Complementar pelo fluxo oficial em 2 passos do SIGAA:
     * Passo 1 (`form.jsf`): upload multipart de `form:arquivo`, `form:tipoAtividadeAutonoma` e `form:observacoes` -> `Próximo Passo >>`
     * Passo 2 (confirmação): submete confirmação final (com senha se exigido pelo SIGAA).
     */
    suspend fun registerComplementaryActivity(
        typeId: String,
        description: String,
        certFileName: String? = null,
        certBytes: ByteArray? = null,
        certMime: String = "application/pdf",
    ): ActionResult = mutex.withLock {
        withAutoRelogin {
            if (typeId.isBlank() || typeId == "0") {
                return@withAutoRelogin ActionResult(false, "Selecione o Tipo da Atividade Curricular Complementar.")
            }
            if (description.isBlank()) {
                return@withAutoRelogin ActionResult(false, "Informe a Observação / Descrição da atividade.")
            }
            if (certBytes == null || certBytes.isEmpty() || certFileName.isNullOrBlank()) {
                return@withAutoRelogin ActionResult(false, "Anexe o Comprovante da Atividade (PDF ou imagem).")
            }

            // Garante Step 1 fresco
            val formDoc = activeAccFormDoc?.takeIf {
                it.selectFirst("select[name*=tipoAtividadeAutonoma]") != null &&
                    it.selectFirst("input[type=file]") != null
            } ?: run {
                val listDoc = navigatePortalMenu("Registro de Atividades Curriculares Complementares")
                activeAccListDoc = listDoc
                val regLink = listDoc.select("a[onclick]").firstOrNull {
                    val t = it.text().lowercase()
                    "cadastrar" in t || "novo registro" in t
                } ?: return@withAutoRelogin ActionResult(false, "Cadastro de atividades complementares indisponível nesta sessão.")
                val call = JsfFormHelper.parseJsfcljs(regLink.attr("onclick"))
                    ?: return@withAutoRelogin ActionResult(false, "Ação de cadastro inválida.")
                val listForm = listDoc.selectFirst("form#${call.formId}") ?: listDoc.selectFirst("form")
                    ?: return@withAutoRelogin ActionResult(false, "Formulário base não encontrado.")
                postFormDocument(listForm.attr("action"), JsfFormHelper.buildFullFormPayload(listForm, call.params))
            }

            val regForm = formDoc.select("form").firstOrNull {
                it.selectFirst("input[type=file], select[name*=tipoAtividadeAutonoma]") != null
            } ?: return@withAutoRelogin ActionResult(false, "Formulário de registro não disponível.")

            val fields = JsfFormHelper.buildFullFormPayload(regForm, emptyMap()).toMutableMap()
            val typeSelectName = regForm.selectFirst("select[name*=tipoAtividadeAutonoma]")?.attr("name")
                ?: regForm.selectFirst("select[name]")?.attr("name")
            if (!typeSelectName.isNullOrBlank()) {
                fields[typeSelectName] = typeId
            }
            val obsInput = regForm.selectFirst("input[name*=observa], textarea[name*=observa], input[type=text][name], textarea[name]")
            if (obsInput != null && obsInput.attr("name").isNotBlank()) {
                fields[obsInput.attr("name")] = description.trim()
            }

            val step1Submit = regForm.select("input[type=submit]").firstOrNull {
                val v = it.attr("value").lowercase()
                "próximo" in v || "proximo" in v || "submet" in v || "cadastr" in v || "avanç" in v
            } ?: regForm.selectFirst("input[type=submit]:not([value*=Cancelar])")

            val multipart = MultipartBody.Builder().setType(MultipartBody.FORM)
            fields.forEach { (k, v) -> multipart.addLatin1FormDataPart(k, v) }
            val fileInputName = regForm.selectFirst("input[type=file][name]")?.attr("name") ?: "form:arquivo"
            multipart.addFormDataPart(fileInputName, certFileName, certBytes.toRequestBody(certMime.toMediaTypeOrNull()))
            if (step1Submit != null && step1Submit.attr("name").isNotBlank()) {
                multipart.addLatin1FormDataPart(step1Submit.attr("name"), step1Submit.attr("value"))
            }

            var res = postMultipartDocument(regForm.attr("action"), multipart.build())
            lastSessionActivityMillis = System.currentTimeMillis()

            val step1Err = res.select(".erros li, #painel-erros li, .alert-danger")
                .map { it.text().trim() }
                .filter { it.isNotBlank() && "sucesso" !in it.lowercase() }
                .joinToString("\n")
            if (step1Err.isNotBlank()) {
                activeAccFormDoc = res
                return@withAutoRelogin ActionResult(false, step1Err)
            }

            // Passo 2: se o SIGAA exibiu tela de confirmação ("Cadastrar" / "Confirmar" / "Submeter"), conclui automaticamente!
            val step2Submit = res.select("input[type=submit]").firstOrNull {
                val v = it.attr("value").lowercase()
                ("cadastr" in v || "confirmar" in v || "submeter" in v || "enviar" in v || "finalizar" in v) &&
                    "cancelar" !in v && "voltar" !in v
            }
            if (step2Submit != null) {
                val step2Form = step2Submit.parents().firstOrNull { it.tagName().equals("form", true) }
                    ?: res.selectFirst("form")
                if (step2Form != null) {
                    val step2Payload = JsfFormHelper.buildFullFormPayload(step2Form, emptyMap()).toMutableMap()
                    val passInput = step2Form.selectFirst("input[type=password][name]")
                    if (passInput != null && !savedPassword.isNullOrBlank()) {
                        step2Payload[passInput.attr("name")] = savedPassword!!
                    }
                    if (step2Submit.attr("name").isNotBlank()) {
                        step2Payload[step2Submit.attr("name")] = step2Submit.attr("value")
                    }
                    res = postFormDocument(step2Form.attr("action"), step2Payload)
                    lastSessionActivityMillis = System.currentTimeMillis()
                }
            }

            activeAccFormDoc = null
            activeAccListDoc = null
            val finalErr = res.select(".erros li, #painel-erros li, .alert-danger")
                .map { it.text().trim() }
                .filter { it.isNotBlank() && "sucesso" !in it.lowercase() }
                .joinToString("\n")
            if (finalErr.isNotBlank()) {
                ActionResult(false, finalErr)
            } else {
                val successMsg = res.select(".info li, #painel-mensagens li, .alert-success")
                    .map { it.text().trim() }
                    .firstOrNull { it.isNotBlank() }
                    ?: "Atividade Curricular Complementar enviada para validação da coordenação!"
                ActionResult(true, successMsg)
            }
        }
    }

    /**
     * Abre um Questionário na Turma Virtual para responder ou visualizar feedback nativamente.
     */
    suspend fun getCourseQuizDetail(frontEndIdTurma: String, quiz: CourseQuiz): CourseQuizDetail = mutex.withLock {
        withAutoRelogin {
            val listDoc = navigateCourseMenu(frontEndIdTurma, "Questionários")
            val link = listDoc.select("#scroll-wrapper table.listing a[onclick]").firstOrNull { a ->
                val oc = a.attr("onclick")
                (quiz.id.isNotBlank() && oc.contains("'${quiz.id}'")) ||
                    (!quiz.actionKey.isNullOrBlank() && oc.contains("'${quiz.actionKey}'"))
            } ?: return@withAutoRelogin CourseQuizDetail(
                quizId = quiz.id,
                title = quiz.title,
                deadline = quiz.period,
                alreadySubmitted = "respond" in quiz.status.lowercase() || "finaliz" in quiz.status.lowercase(),
                feedbackSummary = "Este questionário não possui botão de resposta ativa no momento (${quiz.status.ifBlank { "indisponível" }}).",
            )
            val call = JsfFormHelper.parseJsfcljs(link.attr("onclick"))
                ?: throw SigaaNavigationException("Ação do questionário não reconhecida.")
            val form = listDoc.selectFirst("form#${call.formId}")
                ?: listDoc.selectFirst("#scroll-wrapper form")
                ?: throw SigaaNavigationException("Formulário da lista de questionários não encontrado.")
            val payload = JsfFormHelper.buildFullFormPayload(form, call.params)
            var detailDoc = postFormDocument(form.attr("action"), payload)

            // Se o SIGAA abrir uma tela intermediária de "Iniciar Questionário", avança automaticamente
            val startBtn = detailDoc.select("#scroll-wrapper input[type=submit]").firstOrNull { btn ->
                val v = btn.attr("value").lowercase()
                "iniciar" in v || "responder question" in v
            }
            if (startBtn != null) {
                val startForm = startBtn.parents().firstOrNull { it.tagName() == "form" }
                if (startForm != null) {
                    val startPayload = JsfFormHelper.buildFullFormPayload(
                        startForm,
                        mapOf(startBtn.attr("name") to startBtn.attr("value")),
                    )
                    detailDoc = postFormDocument(startForm.attr("action"), startPayload)
                }
            }
            lastSessionActivityMillis = System.currentTimeMillis()
            SigaaHtmlParser.parseQuizDetail(detailDoc, quiz.id, quiz.title)
        }
    }

    /**
     * Envia as respostas de um Questionário da Turma Virtual via POST JSF.
     */
    suspend fun submitCourseQuiz(
        detail: CourseQuizDetail,
        singleAnswers: Map<String, String>,
        multiAnswers: Map<String, Set<String>>,
        textAnswers: Map<String, String>,
    ): ActionResult = mutex.withLock {
        withAutoRelogin {
            if (detail.formAction.isBlank() || detail.submitFieldName.isBlank()) {
                return@withAutoRelogin ActionResult(false, "Formulário de envio do questionário indisponível.")
            }
            val pairs = mutableListOf<Pair<String, String>>()
            detail.hiddenFields.forEach { (k, v) -> pairs.add(k to v) }
            singleAnswers.forEach { (k, v) -> if (v.isNotBlank()) pairs.add(k to v) }
            multiAnswers.forEach { (k, values) -> values.forEach { v -> pairs.add(k to v) } }
            textAnswers.forEach { (k, v) -> pairs.add(k to v) }
            pairs.add(detail.submitFieldName to detail.submitFieldValue)

            val res = postFormDocumentPairs(detail.formAction, pairs)
            lastSessionActivityMillis = System.currentTimeMillis()
            val err = res.select(".erros li, #painel-erros li").text().trim()
            val info = res.select(".info li").text().trim()
            if (err.isNotBlank() && "sucesso" !in err.lowercase()) {
                ActionResult(false, err)
            } else {
                ActionResult(true, info.ifBlank { "Respostas do questionário enviadas com sucesso!" })
            }
        }
    }

    /**
     * Consulta completa de Bolsas, Auxílios, Assistência Estudantil (SAE) e Estágios no SIGAA.
     */
    suspend fun getSaeAssistanceReport(): SaeAssistanceReport = mutex.withLock {
        withAutoRelogin {
            var cadastroUnicoStatus = ""
            val activeScholarships = mutableListOf<PortalOpportunityItem>()
            val assistanceRequests = mutableListOf<PortalOpportunityItem>()
            val openCalls = mutableListOf<PortalOpportunityItem>()
            val internships = mutableListOf<PortalOpportunityItem>()
            val pendingReports = mutableListOf<PortalOpportunityItem>()

            // 1) Cadastro Único / Assistência Estudantil (SAE)
            for (menuLabel in listOf("Acompanhar Solicitação de Bolsa Auxílio", "Consultar Solicitações de Bolsa Auxílio", "Solicitar Bolsa Auxílio")) {
                runCatching {
                    val doc = navigatePortalMenu(menuLabel)
                    val items = SigaaHtmlParser.parsePortalOpportunities(doc, "Auxílio SAE")
                    if (items.isNotEmpty()) assistanceRequests.addAll(items)
                    if (cadastroUnicoStatus.isBlank()) {
                        val notice = doc.select(".descricaoOperacao, .info li, .erros li, .warning li")
                            .joinToString(" ") { it.text().trim() }.trim()
                        if (notice.isNotBlank()) cadastroUnicoStatus = notice.take(260)
                    }
                }
            }
            if (cadastroUnicoStatus.isBlank()) {
                runCatching {
                    val doc = navigatePortalMenu("Adesão ao Cadastro Único")
                    val notice = doc.select(".descricaoOperacao, .info li, .erros li")
                        .joinToString(" ") { it.text().trim() }.trim()
                    if (notice.isNotBlank()) cadastroUnicoStatus = notice.take(260)
                }
            }

            // 2) Bolsas ativas (IC, Extensão, Monitoria, Apoio Técnico)
            runCatching {
                val doc = navigatePortalMenu("Minhas Bolsas na Instituição")
                activeScholarships.addAll(SigaaHtmlParser.parsePortalOpportunities(doc, "Bolsa Ativa"))
            }

            // 3) Editais / Oportunidades de Bolsa abertas
            runCatching {
                val doc = navigatePortalMenu("Oportunidades de Bolsa")
                openCalls.addAll(SigaaHtmlParser.parsePortalOpportunities(doc, "Edital / Bolsa"))
            }

            // 4) Estágios (Mural + Meus Estágios)
            for (menuLabel in listOf("Mural de Vagas", "Gerenciar Estágios", "Meus Estágios")) {
                runCatching {
                    val doc = navigatePortalMenu(menuLabel)
                    internships.addAll(SigaaHtmlParser.parsePortalOpportunities(doc, if ("Mural" in menuLabel) "Vaga Estágio" else "Meu Estágio"))
                }
            }

            // 5) Relatórios pendentes de bolsista/estágio/monitoria
            for (menuLabel in listOf("Relatórios de Atividades", "Relatórios de Bolsista", "Planos de Trabalho")) {
                runCatching {
                    val doc = navigatePortalMenu(menuLabel)
                    pendingReports.addAll(SigaaHtmlParser.parsePortalOpportunities(doc, "Relatório"))
                }
            }

            val sipacNote = runCatching {
                val doc = navigatePortalMenu("Minhas Bolsas na Instituição")
                doc.select(".descricaoOperacao, .info li").text().trim().take(220)
            }.getOrDefault("")

            SaeAssistanceReport(
                cadastroUnicoStatus = cadastroUnicoStatus.ifBlank {
                    "Nenhuma solicitação de auxílio SAE pendente localizada para este vínculo."
                },
                activeScholarships = activeScholarships.distinctBy { "${it.title}|${it.subtitle}" },
                assistanceRequests = assistanceRequests.distinctBy { "${it.title}|${it.subtitle}" },
                openCalls = openCalls.distinctBy { "${it.title}|${it.subtitle}" },
                internships = internships.distinctBy { "${it.title}|${it.subtitle}" },
                pendingReports = pendingReports.distinctBy { "${it.title}|${it.subtitle}" },
                sipacSummaryNote = sipacNote,
            )
        }
    }

    private suspend fun collectPortalSectionReportUnlocked(
        title: String,
        defaultEmptyNotice: String,
        groupsSpec: List<Pair<String, List<String>>>,
    ): PortalSectionReport {
        val notices = mutableListOf<String>()
        val groups = mutableListOf<PortalSectionGroup>()
        for ((heading, menuCandidates) in groupsSpec) {
            val collected = mutableListOf<PortalOpportunityItem>()
            var groupStatus = ""
            for (menuLabel in menuCandidates) {
                runCatching {
                    val doc = navigatePortalMenu(menuLabel)
                    val parsed = SigaaHtmlParser.parsePortalOpportunities(doc, heading)
                    if (parsed.isNotEmpty()) collected.addAll(parsed)
                    val msg = doc.select(".erros li, .info li, .warning li, .descricaoOperacao")
                        .map { it.text().replace("×", "").trim() }
                        .firstOrNull { it.isNotBlank() }
                        .orEmpty()
                    if (msg.isNotBlank()) {
                        if (groupStatus.isBlank()) groupStatus = msg.take(220)
                        if (notices.size < 2) notices.add(msg.take(220))
                    }
                }
            }
            val unique = collected.distinctBy { "${it.title}|${it.subtitle}" }
            groups.add(
                PortalSectionGroup(
                    heading = heading,
                    statusMessage = groupStatus.ifBlank {
                        if (unique.isEmpty()) "Nenhum registro encontrado nesta seção no SIGAA." else "${unique.size} registro(s) encontrado(s)."
                    },
                    items = unique,
                )
            )
        }
        return PortalSectionReport(
            title = title,
            statusNotice = notices.firstOrNull().orEmpty().ifBlank { defaultEmptyNotice },
            sections = groups,
        )
    }

    suspend fun getResearchPortalReport(): PortalSectionReport = mutex.withLock {
        withAutoRelogin {
            collectPortalSectionReportUnlocked(
                title = "Pesquisa",
                defaultEmptyNotice = "Acompanhe seus projetos de pesquisa, planos de trabalho de IC, relatórios parciais/finais, certificados e Congresso de IC.",
                groupsSpec = listOf(
                    "Projetos de Pesquisa" to listOf("Projetos que Participo", "Consultar Projetos"),
                    "Plano de Trabalho" to listOf("Meus Planos de Trabalho"),
                    "Relatórios de Iniciação Científica" to listOf("Consultar"),
                    "Certificados e Declarações" to listOf("Iniciação Científica", "Certificados"),
                    "Congresso de Iniciação Científica" to listOf("Meus Trabalhos", "Submeter Trabalho Completo"),
                ),
            )
        }
    }

    suspend fun getExtensionPortalReport(): PortalSectionReport = mutex.withLock {
        withAutoRelogin {
            collectPortalSectionReportUnlocked(
                title = "Extensão",
                defaultEmptyNotice = "Consulte ações de extensão, inscrições on-line, resultados, planos de trabalho, relatórios e certificados.",
                groupsSpec = listOf(
                    "Inscrição On-line & Ações" to listOf("Inscrição On-line em Ações de Extensão", "Consultar Ações"),
                    "Resultados das Inscrições" to listOf("Visualizar Resultados das Inscrições"),
                    "Minhas Ações & Planos" to listOf("Minhas Ações como Membro da Equipe", "Meus Planos de Trabalho"),
                    "Relatórios & Certificados" to listOf("Meus Relatórios", "Certificados e Declarações"),
                ),
            )
        }
    }

    suspend fun getMonitoringPortalReport(): PortalSectionReport = mutex.withLock {
        withAutoRelogin {
            collectPortalSectionReportUnlocked(
                title = "Monitoria",
                defaultEmptyNotice = "Consulte projetos de monitoria, inscrições em processos seletivos, resultados, relatórios e certificados.",
                groupsSpec = listOf(
                    "Seleção & Resultados" to listOf("Inscrever-se em Seleção de Monitoria", "Visualizar Resultado da Seleção"),
                    "Projetos de Monitoria" to listOf("Meus Projetos de Monitoria", "Consultar Projetos"),
                    "Relatórios" to listOf("Meus Relatórios"),
                    "Certificados" to listOf("Certificados de Projetos", "Certificados do SID"),
                ),
            )
        }
    }

    suspend fun getAssociatedActionsPortalReport(): PortalSectionReport = mutex.withLock {
        withAutoRelogin {
            collectPortalSectionReportUnlocked(
                title = "Ações Associadas",
                defaultEmptyNotice = "Consulte Ações Associadas integradas (Ensino, Pesquisa e Extensão), seus planos de trabalho e certificados.",
                groupsSpec = listOf(
                    "Ações Associadas" to listOf("Consultar Ações Associadas"),
                    "Meus Planos de Trabalho" to listOf("Meus Planos de Trabalho"),
                    "Certificados e Declarações" to listOf("Certificados e Declaracões", "Certificados e Declarações"),
                ),
            )
        }
    }

    suspend fun getInternshipsPortalReport(): PortalSectionReport = mutex.withLock {
        withAutoRelogin {
            collectPortalSectionReportUnlocked(
                title = "Estágios",
                defaultEmptyNotice = "Consulte o Mural de Vagas, Pré-cadastro de Estágio e gerencie seus estágios ativos no SIGAA.",
                groupsSpec = listOf(
                    "Mural de Vagas" to listOf("Mural de Vagas"),
                    "Gerenciar Estágios" to listOf("Gerenciar Estágios"),
                    "Pré-cadastro de Estágio" to listOf("Pré-cadastro de Estágio"),
                ),
            )
        }
    }

    suspend fun getLibraryExtraReport(): PortalSectionReport = mutex.withLock {
        withAutoRelogin {
            collectPortalSectionReportUnlocked(
                title = "Biblioteca UNIR — Serviços",
                defaultEmptyNotice = "Consulte histórico de empréstimos, reservas, situação de quitação e vínculos na biblioteca.",
                groupsSpec = listOf(
                    "Histórico de Empréstimos" to listOf("Meu Histórico de Empréstimos"),
                    "Minhas Reservas" to listOf("Visualizar Minhas Reservas"),
                    "Situação & Quitação" to listOf("Verificar minha Situação / Emitir Documento de Quitação"),
                    "Vínculos & Políticas" to listOf("Visualizar meus Vínculos no Sistema", "Visualizar as Políticas de Empréstimo"),
                ),
            )
        }
    }

    suspend fun downloadLibraryClearancePdf(): DownloadedFile =
        downloadPortalDocument("Verificar minha Situação / Emitir Documento de Quitação", "Quitacao_Biblioteca_UNIR.pdf")

    suspend fun downloadPriorityStudentCertificatePdf(): DownloadedFile =
        downloadPortalDocument("Declaração de Discente Prioritário", "Declaracao_Discente_Prioritario_UNIR.pdf")

    private fun isSessionExpiredDocument(doc: Document): Boolean {
        if (doc.selectFirst("form[name=loginForm]") != null) return true
        val title = doc.title().lowercase()
        return "sessão expirada" in title || "sessao expirada" in title
    }
}

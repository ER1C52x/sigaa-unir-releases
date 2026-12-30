package br.unir.sigaa.sdk.internal

import br.unir.sigaa.sdk.*
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.util.Locale

internal object SigaaHtmlParser {

    private val intRegex = Regex("""\d+""")

    private val themeIdRegex = Regex("""tema(\d+)\.css""", RegexOption.IGNORE_CASE)

    fun resolveUrl(baseUrl: String, path: String?): String? {
        val raw = path?.replace("&amp;", "&")?.trim()?.takeIf { it.isNotBlank() } ?: return null
        if (raw.startsWith("http://") || raw.startsWith("https://")) return raw
        if (raw.startsWith("/")) return baseUrl.trimEnd('/') + raw
        return baseUrl.trimEnd('/') + "/" + raw
    }

    fun extractBestPhotoUrl(doc: Document, baseUrl: String): String? {
        val candidates = listOfNotNull(
            doc.selectFirst("#painel-usuario img[src*=verFoto]")?.attr("src"),
            doc.selectFirst("#fotoUsuario img")?.attr("src"),
            doc.selectFirst("#detalhes-usuario img.detalhes-usuario-foto")?.attr("src"),
            doc.selectFirst(".foto-perfil img")?.attr("src"),
            doc.selectFirst("#perfil-docente img")?.attr("src"),
            doc.selectFirst(".foto img")?.attr("src"),
            doc.selectFirst("img#fotoPerfil")?.attr("src"),
            doc.selectFirst("img.fotoPerfil")?.attr("src"),
            doc.selectFirst("img[src*=verFoto]")?.attr("src"),
            doc.selectFirst("img[src*=verArquivo][src*=idArquivo]")?.attr("src"),
        )
        val valid = candidates.firstOrNull { src ->
            src.isNotBlank() &&
                !src.contains("avatar_no_picture", ignoreCase = true) &&
                !src.contains("no_picture", ignoreCase = true) &&
                !src.contains("sigaa_beta", ignoreCase = true)
        }
        if (valid != null) return resolveUrl(baseUrl, valid)

        // Fallback: alguns templates do SIGAA Beta usam background-image: url(/shared/verFoto...)
        val bgRegex = Regex("""url\(['"]?([^'")\s]*verFoto[^'")\s]*)['"]?\)""", RegexOption.IGNORE_CASE)
        val bgMatch = doc.select("[style*=verFoto]").firstNotNullOfOrNull { el ->
            bgRegex.find(el.attr("style"))?.groupValues?.getOrNull(1)
        }
        return resolveUrl(baseUrl, bgMatch)
    }

    fun parseSigaaThemeId(doc: Document): Int? {
        val href = doc.selectFirst("link#temaLayout")?.attr("href")
            ?: doc.selectFirst("link[href*=tema][href$=.css]")?.attr("href")
            ?: return null
        return themeIdRegex.find(href)?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it in 1..12 }
    }

    fun parseStudentProfile(doc: Document, baseUrl: String): StudentProfile {
        val name = doc.selectFirst(".detalhes-usuario-nome")?.text()?.trim()
            ?: doc.selectFirst(".painel-usuario-identificacao span")?.text()?.trim()
            ?: doc.selectFirst("#perfil-docente p.info-docente span.nome")?.text()?.trim()
            ?: "Discente"
        val registration = doc.selectFirst(".detalhes-usuario-matricula")?.text()?.trim() ?: ""
        val course = doc.select(".painel-usuario-identificacao > div").getOrNull(1)?.text()?.trim() ?: ""
        val currentSemester = doc.selectFirst(".painel-usuario-identificacao .matricula span")?.text()?.trim() ?: ""

        val photoUrl = extractBestPhotoUrl(doc, baseUrl)
        val sigaaThemeId = parseSigaaThemeId(doc)

        val indices = LinkedHashMap<String, String>()
        doc.select("ul.detalhes-usuario-indices li").forEach { li ->
            val parts = li.text().split(":", limit = 2)
            if (parts.size == 2) {
                indices[parts[0].trim()] = parts[1].trim()
            }
        }

        var pendingMandatory: Int? = null
        var pendingElective: Int? = null
        var totalCurriculum: Int? = null
        doc.select("li.detalhes-usuario-ch table tr").forEach { tr ->
            val tds = tr.select("td")
            if (tds.size >= 2) {
                val label = tds[0].text().lowercase()
                val value = intRegex.find(tds[1].text())?.value?.toIntOrNull()
                when {
                    "obrigat" in label -> pendingMandatory = value
                    "optativa" in label -> pendingElective = value
                    "total" in label -> totalCurriculum = value
                }
            }
        }

        val completionPercent = doc.selectFirst(".progress-bar")?.text()
            ?.let { intRegex.find(it)?.value?.toIntOrNull() }

        return StudentProfile(
            name = name,
            registration = registration,
            course = course,
            currentSemester = currentSemester,
            photoUrl = photoUrl,
            sigaaThemeId = sigaaThemeId,
            indices = indices,
            pendingMandatoryHours = pendingMandatory,
            pendingElectiveHours = pendingElective,
            totalCurriculumHours = totalCurriculum,
            completionPercent = completionPercent,
        )
    }

    fun parseStudentProfileForm(doc: Document, baseUrl: String): StudentProfileForm {
        val photoUrl = extractBestPhotoUrl(doc, baseUrl)
        val desc = doc.selectFirst("textarea#descricaoPessoal, textarea[name=descricaoPessoal]")?.text().orEmpty()
        val areas = doc.selectFirst("textarea#areasInteresse, textarea[name=areasInteresse]")?.text().orEmpty()
        val lattes = doc.selectFirst("input#curriculoLattes, input[name=curriculoLattes]")?.attr("value").orEmpty()
        val signature = doc.selectFirst("textarea[title*=Assinatura]")?.text()
            ?: doc.select("table.formulario textarea").getOrNull(2)?.text().orEmpty()

        val cpfInput = doc.selectFirst("input#cpf, input[name=cpf], input[name*=cpf i]")
        val dataInput = doc.selectFirst("input#Data, input[name=Data], input[name*=dataNascimento i], input[name*=nascimento i]")
        val rgInput = doc.selectFirst("input#rg, input[name=rg], input[name*=identidade i]")
        val emailInput = doc.selectFirst("input#email, input[name=email], input[name*=email i]")
        val loginInput = doc.selectFirst("input#login, input[name=login], input#usuario, input[name=usuario]")

        // Fallback genérico: qualquer input[type=text] extra na seção de confirmação que não seja curriculoLattes
        val knownNonChallenge = setOf("curriculolattes", "alterarfoto")
        val fallbackInput = doc.select("form input[type=text][name]").firstOrNull { inp ->
            val n = inp.attr("name").lowercase()
            n.isNotBlank() && n !in knownNonChallenge && !inp.hasAttr("readonly")
        }

        fun extractRowLabel(el: Element?): String {
            if (el == null) return ""
            val tr = el.closest("tr") ?: return ""
            return tr.selectFirst("th, label")?.text()
                ?.replace(":", "")
                ?.replace("*", "")
                ?.trim()
                .orEmpty()
        }

        val (challengeType, challengeLabel, challengeField) = when {
            cpfInput != null -> Triple(
                "cpf",
                extractRowLabel(cpfInput).ifBlank { "Confirme seu CPF (ex.: 000.000.000-00)" },
                cpfInput.attr("name").ifBlank { "cpf" },
            )
            dataInput != null -> Triple(
                "data",
                extractRowLabel(dataInput).ifBlank { "Confirme sua Data de Nascimento (dd/mm/aaaa)" },
                dataInput.attr("name").ifBlank { "Data" },
            )
            rgInput != null -> Triple(
                "rg",
                extractRowLabel(rgInput).ifBlank { "Confirme seu RG" },
                rgInput.attr("name").ifBlank { "rg" },
            )
            emailInput != null -> Triple(
                "email",
                extractRowLabel(emailInput).ifBlank { "Confirme seu E-mail cadastrado" },
                emailInput.attr("name").ifBlank { "email" },
            )
            loginInput != null -> Triple(
                "login",
                extractRowLabel(loginInput).ifBlank { "Confirme seu Usuário do SIGAA" },
                loginInput.attr("name").ifBlank { "login" },
            )
            fallbackInput != null -> Triple(
                "custom",
                extractRowLabel(fallbackInput).ifBlank { "Confirmação de segurança (${fallbackInput.attr("name")})" },
                fallbackInput.attr("name"),
            )
            else -> Triple("", "", "")
        }

        return StudentProfileForm(
            photoUrl = photoUrl,
            personalDescription = desc,
            areasOfInterest = areas,
            lattesUrl = lattes,
            signature = signature,
            challengeType = challengeType,
            challengeLabel = challengeLabel,
            challengeFieldName = challengeField,
        )
    }

    fun parseCurrentCoursesFromPortal(doc: Document): List<CourseSummary> {
        val table = doc.selectFirst("table.minhas-turmas") ?: return emptyList()
        val courses = mutableListOf<CourseSummary>()
        var currentPeriod = ""
        table.select("tbody > tr").forEach { tr ->
            val periodoTd = tr.selectFirst("td.periodo")
            if (periodoTd != null) {
                currentPeriod = periodoTd.text().trim()
                return@forEach
            }
            val tds = tr.select("td")
            val link = tr.selectFirst("a[onclick]") ?: return@forEach
            val call = JsfFormHelper.parseJsfcljs(link.attr("onclick")) ?: return@forEach
            val frontEndId = call.params["frontEndIdTurma"] ?: return@forEach
            val code = tds.getOrNull(0)?.text()?.trim().orEmpty()
            val name = link.text().trim()
            val location = tds.getOrNull(2)?.text()?.trim().orEmpty()
            val schedule = tds.getOrNull(3)?.text()?.trim().orEmpty()
            courses.add(
                CourseSummary(
                    code = code,
                    name = name,
                    period = currentPeriod,
                    location = location,
                    schedule = schedule,
                    frontEndIdTurma = frontEndId,
                    isCurrent = true,
                )
            )
        }
        return courses
    }

    fun parseAllCoursesFromTurmasPage(doc: Document, currentIds: Set<String>): List<CourseSummary> {
        val table = doc.selectFirst("table.listagem") ?: return emptyList()
        val courses = mutableListOf<CourseSummary>()
        var currentPeriod = ""
        table.select("tr").forEach { tr ->
            val periodoTd = tr.selectFirst("td.periodo")
            if (periodoTd != null) {
                currentPeriod = periodoTd.text().trim()
                return@forEach
            }
            val link = tr.selectFirst("a[onclick]") ?: return@forEach
            val call = JsfFormHelper.parseJsfcljs(link.attr("onclick")) ?: return@forEach
            val frontEndId = call.params["frontEndIdTurma"] ?: return@forEach
            val tds = tr.select("td")
            if (tds.size < 4) return@forEach
            val fullName = tds[0].text().trim()
            val split = fullName.split(" - ", limit = 2)
            val code = if (split.size == 2) split[0].trim() else ""
            val name = if (split.size == 2) split[1].trim() else fullName
            val classNumber = tds[1].text().trim()
            val workload = tds[2].text().trim()
            val schedule = tds[3].text().trim()
            courses.add(
                CourseSummary(
                    code = code,
                    name = name,
                    period = currentPeriod,
                    classNumber = classNumber,
                    workloadHours = workload,
                    schedule = schedule,
                    frontEndIdTurma = frontEndId,
                    isCurrent = frontEndId in currentIds,
                )
            )
        }
        return courses
    }

    fun parseGradesReport(doc: Document): GradesReport {
        val issuedAt = doc.selectFirst("#relatorio-cabecalho .dataAtual")?.text()?.trim().orEmpty()
        var studentLabel = ""
        var course = ""
        doc.select("#identificacao tr").forEach { tr ->
            val th = tr.selectFirst("th")?.text()?.trim().orEmpty()
            val td = tr.selectFirst("td")?.text()?.trim().orEmpty()
            when {
                th.startsWith("Aluno", ignoreCase = true) -> studentLabel = td
                th.startsWith("Curso", ignoreCase = true) -> course = td
            }
        }

        val semesters = mutableListOf<SemesterGrades>()
        doc.select("table.tabelaRelatorio").forEach { table ->
            val period = table.selectFirst("caption")?.text()?.trim().orEmpty()
            if (period.isBlank()) return@forEach
            val entries = mutableListOf<GradeReportEntry>()
            table.select("tbody > tr").forEach { tr ->
                val tds = tr.select("td")
                if (tds.size >= 9) {
                    entries.add(
                        GradeReportEntry(
                            code = tds[0].text().trim(),
                            discipline = tds[1].text().trim(),
                            unit1 = tds[2].text().trim(),
                            unit2 = tds[3].text().trim(),
                            unit3 = tds[4].text().trim(),
                            recovery = tds[5].text().trim(),
                            result = tds[6].text().trim(),
                            absences = tds[7].text().trim().toIntOrNull() ?: 0,
                            status = tds[8].text().trim(),
                        )
                    )
                }
            }
            if (entries.isNotEmpty()) {
                semesters.add(SemesterGrades(period = period, entries = entries))
            }
        }

        return GradesReport(
            studentLabel = studentLabel,
            course = course,
            issuedAt = issuedAt,
            semesters = semesters,
        )
    }

    fun parseCourseHome(doc: Document): CourseHome {
        val courseTitle = doc.selectFirst("#nomeTurma")?.text()?.trim()
            ?: doc.selectFirst("#linkCodigoTurma")?.text()?.trim()
            ?: doc.selectFirst("a.linkTurma")?.text()?.trim()
            ?: "Turma Virtual"

        val topics = mutableListOf<LessonTopic>()
        doc.select("div.topico-aula").forEach { topicDiv ->
            val rawTitle = topicDiv.selectFirst("div.titulo")?.text()?.trim().orEmpty()
            val dateMatch = Regex("""\(([^)]*\d{2}/\d{2}/\d{4}[^)]*)\)\s*$""").find(rawTitle)
            val periodLabel = dateMatch?.groupValues?.get(1)?.trim().orEmpty()
            val cleanTitle = if (dateMatch != null) {
                rawTitle.removeRange(dateMatch.range).trim()
            } else {
                rawTitle
            }

            val contentDiv = topicDiv.selectFirst("div.conteudotopico")
            val items = mutableListOf<LessonItem>()
            contentDiv?.select("div.item")?.forEach { itemDiv ->
                val anchor = itemDiv.selectFirst("a") ?: return@forEach
                val itemTitle = anchor.text().trim().ifBlank { itemDiv.text().trim() }
                val onclick = anchor.attr("onclick")
                val href = anchor.attr("href")
                val iconSrc = itemDiv.selectFirst("img")?.attr("src")?.lowercase().orEmpty()
                val jsfCall = JsfFormHelper.parseJsfcljs(onclick)
                val actionKey = jsfCall?.params?.keys?.firstOrNull { it.contains("formAva:") || it.contains(":") }
                val fileId = jsfCall?.params?.get("id")
                val type = when {
                    "tarefa" in iconSrc || "task" in iconSrc -> LessonItemType.TASK
                    "video" in iconSrc || "film" in iconSrc -> LessonItemType.VIDEO
                    "quiz" in iconSrc || "questionario" in iconSrc -> LessonItemType.QUIZ
                    "world" in iconSrc || "link" in iconSrc || (href.startsWith("http") && jsfCall == null) -> LessonItemType.LINK
                    "page" in iconSrc || "pdf" in iconSrc || "doc" in iconSrc || "ppt" in iconSrc || "xls" in iconSrc || fileId != null -> LessonItemType.FILE
                    else -> LessonItemType.OTHER
                }
                items.add(
                    LessonItem(
                        title = itemTitle,
                        type = type,
                        fileId = fileId,
                        actionKey = actionKey,
                        externalUrl = href.takeIf { it.startsWith("http") },
                    )
                )
            }

            val descriptionBuilder = StringBuilder()
            contentDiv?.children()?.forEach { child ->
                if (!child.hasClass("item") && !child.hasClass("drag_indicator") && child.selectFirst("div.item") == null) {
                    val text = child.text().trim()
                    if (text.isNotBlank()) {
                        if (descriptionBuilder.isNotEmpty()) descriptionBuilder.append("\n")
                        descriptionBuilder.append(text)
                    }
                }
            }

            if (cleanTitle.isNotBlank() || items.isNotEmpty()) {
                topics.add(
                    LessonTopic(
                        title = cleanTitle.ifBlank { "Tópico de Aula" },
                        periodLabel = periodLabel,
                        description = descriptionBuilder.toString(),
                        items = items,
                    )
                )
            }
        }

        // Right sidebar quick highlights
        var latestNewsTitle: String? = null
        var latestNewsDate: String? = null
        val upcomingActivities = mutableListOf<String>()
        val upcomingExams = mutableListOf<String>()
        doc.select("#barraDireita .rich-panel").forEach { panel ->
            val header = panel.selectFirst(".rich-panel-header")?.text()?.trim()?.lowercase().orEmpty()
            val bodyText = panel.selectFirst(".rich-panel-body")?.text()?.trim().orEmpty()
            when {
                "notíc" in header && bodyText.isNotBlank() && "nenhuma" !in bodyText.lowercase() -> {
                    latestNewsTitle = panel.selectFirst(".rich-panel-body strong, .rich-panel-body b")?.text()?.trim()
                        ?: bodyText.take(80)
                    latestNewsDate = Regex("""\d{2}/\d{2}/\d{4}""").find(bodyText)?.value
                }
                "atividad" in header && "nenhuma" !in bodyText.lowercase() -> {
                    panel.select(".rich-panel-body li, .rich-panel-body tr").forEach { el ->
                        val t = el.text().trim()
                        if (t.isNotBlank()) upcomingActivities.add(t)
                    }
                }
                "avalia" in header && "nenhuma" !in bodyText.lowercase() -> {
                    panel.select(".rich-panel-body li, .rich-panel-body tr").forEach { el ->
                        val t = el.text().trim()
                        if (t.isNotBlank()) upcomingExams.add(t)
                    }
                }
            }
        }

        return CourseHome(
            courseTitle = courseTitle,
            topics = topics,
            latestNewsTitle = latestNewsTitle,
            latestNewsDate = latestNewsDate,
            upcomingActivities = upcomingActivities,
            upcomingExams = upcomingExams,
        )
    }

    fun parseParticipants(doc: Document, baseUrl: String): CourseParticipants {
        val tables = doc.select("#scroll-wrapper table.participantes")
        val teachers = mutableListOf<ParticipantTeacher>()
        val students = mutableListOf<ParticipantStudent>()

        // Table 0: Docentes
        tables.getOrNull(0)?.select("tr")?.forEach { tr ->
            val tds = tr.select("td")
            if (tds.size < 2) return@forEach
            val photoSrc = tds[0].selectFirst("img")?.attr("src")
            val infoTd = tds[1]
            val isOnline = infoTd.selectFirst("img[src*=online.png]") != null
            val profileLink = infoTd.selectFirst("strong a")
            val name = profileLink?.text()?.trim() ?: infoTd.selectFirst("strong")?.text()?.trim() ?: return@forEach
            val ems = infoTd.select("em").map { it.text().trim() }
            val department = ems.getOrNull(0).orEmpty()
            val education = ems.getOrNull(1).orEmpty()
            val msgOnclick = tr.selectFirst("a[onclick*=Mensagem.show]")?.attr("onclick")
            val login = Regex("""Mensagem\.show\(\d+,\s*'([^']+)'""").find(msgOnclick.orEmpty())?.groupValues?.get(1)
            teachers.add(
                ParticipantTeacher(
                    name = name,
                    department = department,
                    educationLevel = education,
                    photoUrl = resolveUrl(baseUrl, photoSrc),
                    isOnline = isOnline,
                    publicProfileUrl = resolveUrl(baseUrl, profileLink?.attr("href")),
                    login = login,
                )
            )
        }

        // Table 1: Discentes (2 students side-by-side per row)
        tables.getOrNull(1)?.select("tr")?.forEach { tr ->
            val tds = tr.select("> td")
            var i = 0
            while (i + 1 < tds.size) {
                val cell = tds[i]
                if (cell.hasClass("subFormulario")) {
                    i++
                    continue
                }
                val photoImg = cell.selectFirst("img")
                val infoTd = tds.getOrNull(i + 1)
                if (photoImg != null && infoTd != null && infoTd.selectFirst("strong") != null) {
                    val name = infoTd.selectFirst("strong")?.text()?.trim().orEmpty()
                    val isOnline = infoTd.selectFirst("img[src*=online.png]") != null
                    val rawHtml = infoTd.html()
                    val course = extractLabeledValue(rawHtml, "Curso:")
                    val registration = extractLabeledValue(rawHtml, "Matrícula:")
                    val username = extractLabeledValue(rawHtml, "Usuário:").takeIf { it.isNotBlank() }
                    val email = extractLabeledValue(rawHtml, "E-mail:").takeIf { it.isNotBlank() }
                    val photoSrc = photoImg.attr("src").takeIf { !it.contains("no_picture") }
                    if (name.isNotBlank()) {
                        students.add(
                            ParticipantStudent(
                                name = name,
                                course = course,
                                registration = registration,
                                username = username,
                                email = email,
                                photoUrl = resolveUrl(baseUrl, photoSrc),
                                isOnline = isOnline,
                            )
                        )
                    }
                    i += 3 // photo + info + message icon (plus possible spacer)
                } else {
                    i++
                }
            }
        }

        return CourseParticipants(teachers = teachers, students = students)
    }

    private fun extractLabeledValue(html: String, label: String): String {
        val pattern = Regex("""${Regex.escape(label)}\s*<em>([^<]*)</em>""", RegexOption.IGNORE_CASE)
        return pattern.find(html)?.groupValues?.get(1)?.trim().orEmpty()
    }

    fun parseNewsList(doc: Document): List<CourseNewsItem> {
        val result = mutableListOf<CourseNewsItem>()
        doc.select("#scroll-wrapper table.listing tbody tr").forEach { tr ->
            val tds = tr.select("td")
            if (tds.size < 3) return@forEach
            val link = tds[2].selectFirst("a[onclick]") ?: return@forEach
            val call = JsfFormHelper.parseJsfcljs(link.attr("onclick")) ?: return@forEach
            val id = call.params["id"] ?: return@forEach
            val actionKey = call.params.keys.firstOrNull { it != "id" } ?: return@forEach
            result.add(
                CourseNewsItem(
                    id = id,
                    title = tds[0].text().trim(),
                    date = tds[1].text().trim(),
                    actionKey = actionKey,
                )
            )
        }
        return result
    }

    fun parseNewsDetail(doc: Document, newsId: String): CourseNewsDetail {
        val items = doc.select("#scroll-wrapper ul.form > li")
        var title = ""
        var dateTime = ""
        items.forEach { li ->
            val label = li.selectFirst("label")?.text()?.trim()?.lowercase().orEmpty()
            val value = li.selectFirst("span")?.text()?.trim().orEmpty()
            when {
                label.startsWith("título") || label.startsWith("titulo") -> title = value
                label.startsWith("data") -> dateTime = value
            }
        }
        val contentEl = doc.selectFirst("#scroll-wrapper td.conteudoNoticia")
            ?: doc.selectFirst("#scroll-wrapper ul.form")
        return CourseNewsDetail(
            id = newsId,
            title = title,
            dateTime = dateTime,
            contentText = contentEl?.text()?.trim().orEmpty(),
            contentHtml = contentEl?.html().orEmpty(),
        )
    }

    fun parseAttendance(doc: Document): CourseAttendance {
        val rulesText = doc.selectFirst("#scroll-wrapper .descricaoOperacao")?.text()?.trim().orEmpty()
        val records = mutableListOf<AttendanceRecord>()
        doc.select("#scroll-wrapper table.listing tbody tr").forEach { tr ->
            val tds = tr.select("td")
            if (tds.size >= 2) {
                val dateTd = tds[0]
                val statusText = tds[1].text().trim()
                val absences = if ("falta" in statusText.lowercase()) {
                    intRegex.find(statusText)?.value?.toIntOrNull() ?: 0
                } else {
                    0
                }
                val isExtra = dateTd.attr("title").contains("extra", ignoreCase = true) ||
                    dateTd.attr("style").contains("darkblue", ignoreCase = true)
                records.add(
                    AttendanceRecord(
                        date = dateTd.text().trim(),
                        status = statusText,
                        absences = absences,
                        isExtraClass = isExtra,
                    )
                )
            }
        }

        val summaryText = doc.selectFirst("#scroll-wrapper .botoes-show")?.text().orEmpty()
        fun extractInt(pattern: String): Int =
            Regex(pattern, RegexOption.IGNORE_CASE).find(summaryText)?.groupValues?.get(1)?.toIntOrNull() ?: 0

        return CourseAttendance(
            records = records,
            registeredPresences = extractInt("""Presen[çc]as Registradas:\s*(\d+)"""),
            classesWithAttendance = extractInt("""Aulas com Registro de Frequ[êe]ncia:\s*(\d+)"""),
            percentByRegisteredClasses = extractInt("""Frequ[êe]ncia em rela[çc][ãa]o as Aulas com Registro de Frequ[êe]ncia:\s*(\d+)%"""),
            classesDefinedByWorkload = extractInt("""Aulas definidas pela CH do Componente:\s*(\d+)"""),
            percentByWorkload = extractInt("""Frequ[êe]ncia em rela[çc][ãa]o a CH:\s*(\d+)%"""),
            rulesText = rulesText,
        )
    }

    fun parseCourseGrades(doc: Document): CourseGrades {
        val header = doc.selectFirst("#relatorio h3")?.text()?.trim().orEmpty()
        val unitCalcTypes = LinkedHashMap<Int, String>()
        for (u in 1..3) {
            val v = doc.selectFirst("#tipoUnid$u")?.attr("value")?.trim()
            if (!v.isNullOrBlank()) unitCalcTypes[u] = v
        }

        val table = doc.selectFirst("#relatorio table.tabelaRelatorio")
        val headerRow = table?.select("thead tr")?.firstOrNull()
        val ths = headerRow?.select("th")?.map { it.text().trim() }.orEmpty()

        val row = table?.selectFirst("tbody tr")
        val tds = row?.select("td")?.map { it.text().trim() }.orEmpty()

        val registration = tds.getOrNull(0).orEmpty()
        val studentName = tds.getOrNull(1).orEmpty()

        // Sub-evaluations (if #trAval exists)
        val subEvaluations = mutableListOf<SubEvaluation>()
        val trAval = doc.selectFirst("#trAval")
        val subEvalIds = trAval?.select("th[id^=aval_]")?.map { it.id().removePrefix("aval_") }.orEmpty()
        subEvalIds.forEach { id ->
            subEvaluations.add(
                SubEvaluation(
                    id = id,
                    abbreviation = doc.selectFirst("#abrevAval_$id")?.attr("value").orEmpty(),
                    denomination = doc.selectFirst("#denAval_$id")?.attr("value").orEmpty(),
                    weight = doc.selectFirst("#pesoAval_$id")?.attr("value").orEmpty(),
                    maxGrade = doc.selectFirst("#notaAval_$id")?.attr("value").orEmpty(),
                    grade = "",
                )
            )
        }

        // Map trailing fixed columns from the right: Reposição/Recuperação, Resultado, Faltas, Sit.
        val status = tds.lastOrNull().orEmpty()
        val absences = tds.getOrNull(tds.size - 2)?.toIntOrNull() ?: 0
        val result = tds.getOrNull(tds.size - 3).orEmpty()
        val hasRecoveryCol = ths.any { "repos" in it.lowercase() || "recup" in it.lowercase() }
        val recovery = if (hasRecoveryCol) tds.getOrNull(tds.size - 4).orEmpty() else ""

        val trailingCount = if (hasRecoveryCol) 4 else 3
        val unitLabels = mutableListOf<String>()
        val unitGrades = mutableListOf<String>()
        val midEnd = (tds.size - trailingCount).coerceAtLeast(2)
        for (idx in 2 until midEnd) {
            val label = ths.getOrNull(idx) ?: "Unid. ${idx - 1}"
            unitLabels.add(label)
            unitGrades.add(tds[idx])
        }

        return CourseGrades(
            courseHeader = header,
            registration = registration,
            studentName = studentName,
            unitLabels = unitLabels,
            unitGrades = unitGrades,
            unitCalculationTypes = unitCalcTypes,
            subEvaluations = subEvaluations,
            recovery = recovery,
            result = result,
            absences = absences,
            status = status,
        )
    }

    fun parseContents(doc: Document): List<CourseContentItem> {
        val items = mutableListOf<CourseContentItem>()
        doc.select("#scroll-wrapper table.listing tbody tr").forEach { tr ->
            val tds = tr.select("td")
            if (tds.size < 2) return@forEach
            val link = tr.selectFirst("a[onclick]")
            val call = JsfFormHelper.parseJsfcljs(link?.attr("onclick"))
            val id = call?.params?.get("id").orEmpty()
            val actionKey = call?.params?.keys?.firstOrNull { it != "id" }.orEmpty()
            items.add(
                CourseContentItem(
                    id = id,
                    title = tds[0].text().trim(),
                    date = tds.getOrNull(1)?.text()?.trim().orEmpty(),
                    topic = tds.getOrNull(2)?.text()?.trim().orEmpty(),
                    actionKey = actionKey,
                )
            )
        }
        return items
    }

    fun parseReferences(doc: Document): List<CourseReference> {
        val items = mutableListOf<CourseReference>()
        doc.select("#scroll-wrapper table.listing tbody tr").forEach { tr ->
            val tds = tr.select("td")
            if (tds.size < 4) return@forEach
            val rawUrl = tds[2].selectFirst("a")?.attr("href")?.trim()
            val cleanUrl = rawUrl?.takeIf { it.length > 8 && it != "http://" && it != "https://" }
            val link = tr.select("a[onclick]").lastOrNull()
            val call = JsfFormHelper.parseJsfcljs(link?.attr("onclick"))
            items.add(
                CourseReference(
                    id = call?.params?.get("id").orEmpty(),
                    name = tds[0].text().trim(),
                    type = tds[1].text().trim(),
                    url = cleanUrl,
                    topic = tds[3].text().trim(),
                    actionKey = call?.params?.keys?.firstOrNull { it != "id" }.orEmpty(),
                )
            )
        }
        return items
    }

    fun parseCourseReferenceDetail(doc: Document, refId: String): CourseReferenceDetail {
        val root = doc.selectFirst("#scroll-wrapper") ?: doc.body()
        var description = ""
        var type = ""
        var url: String? = null
        var details = ""
        var bookAuthor = ""
        var bookTitle = ""
        var bookEdition = ""
        var bookYear = ""
        var bookQuantity = ""
        val copies = mutableListOf<LibraryBookCopy>()

        root.select("tr").forEach { tr ->
            val cells = tr.select("> td, > th")
            if (cells.size == 2) {
                val label = cells[0].text().replace(":", "").trim().lowercase(Locale.ROOT)
                val value = cells[1].text().trim()
                when {
                    label == "descrição" || label == "descricao" -> if (description.isBlank()) description = value
                    label == "tipo" -> if (type.isBlank()) type = value
                    label == "url" -> {
                        val href = cells[1].selectFirst("a[href]")?.attr("href")?.trim() ?: value
                        if (href.length > 8 && href != "http://" && href != "https://") url = href
                    }
                    label == "detalhes" -> if (details.isBlank()) details = value
                }
            } else if (cells.size == 5) {
                val c0 = cells[0].text().trim()
                if (!c0.equals("Autor", ignoreCase = true) && c0.isNotBlank() && bookTitle.isBlank()) {
                    bookAuthor = c0
                    bookTitle = cells[1].text().trim()
                    bookEdition = cells[2].text().trim()
                    bookYear = cells[3].text().trim()
                    bookQuantity = cells[4].text().trim()
                }
            } else if (cells.size >= 6) {
                val c0 = cells[0].text().trim()
                if (!c0.equals("Biblioteca", ignoreCase = true) && c0.isNotBlank()) {
                    copies.add(
                        LibraryBookCopy(
                            library = c0,
                            barcode = cells[1].text().trim(),
                            materialType = cells[2].text().trim(),
                            collection = cells[3].text().trim(),
                            status = cells[4].text().trim(),
                            situation = cells[5].text().trim(),
                        )
                    )
                }
            }
        }

        return CourseReferenceDetail(
            id = refId,
            description = description.ifBlank { bookTitle },
            type = type,
            url = url,
            details = details,
            bookAuthor = bookAuthor,
            bookTitle = bookTitle,
            bookEdition = bookEdition,
            bookYear = bookYear,
            bookQuantity = bookQuantity,
            copies = copies.distinctBy { "${it.library}|${it.barcode}|${it.callNumber}|${it.situation}" },
        )
    }

    fun parseVideos(doc: Document): List<CourseVideo> {
        val items = mutableListOf<CourseVideo>()
        doc.select("#scroll-wrapper table.listing tbody tr").forEach { tr ->
            val tds = tr.select("td")
            if (tds.size < 2) return@forEach
            val link = tr.selectFirst("a[href^=http]")
            items.add(
                CourseVideo(
                    id = tr.selectFirst("a[onclick]")?.let { JsfFormHelper.parseJsfcljs(it.attr("onclick"))?.params?.get("id") }.orEmpty(),
                    title = tds[0].text().trim(),
                    description = tds.getOrNull(1)?.text()?.trim().orEmpty(),
                    topic = tds.getOrNull(2)?.text()?.trim().orEmpty(),
                    url = link?.attr("href"),
                )
            )
        }
        return items
    }

    fun parseFiles(doc: Document): CourseFilesResult {
        val downloadAllLink = doc.select("#scroll-wrapper .infoAltRem a[onclick]")
            .firstOrNull { "baixar todos" in it.text().lowercase() }
        val downloadAllKey = downloadAllLink?.let { anchor ->
            JsfFormHelper.parseJsfcljs(anchor.attr("onclick"))?.params?.keys?.firstOrNull()
        }

        val files = mutableListOf<CourseFile>()
        doc.select("#scroll-wrapper table.listing tbody tr").forEach { tr ->
            val tds = tr.select("td")
            if (tds.size < 4) return@forEach
            val link = tds[3].selectFirst("a[onclick]") ?: return@forEach
            val call = JsfFormHelper.parseJsfcljs(link.attr("onclick")) ?: return@forEach
            val id = call.params["id"] ?: return@forEach
            val actionKey = call.params.keys.firstOrNull { it != "id" } ?: return@forEach
            files.add(
                CourseFile(
                    id = id,
                    title = tds[0].text().trim(),
                    description = tds[1].text().trim(),
                    topic = tds[2].text().trim(),
                    actionKey = actionKey,
                )
            )
        }
        return CourseFilesResult(files = files, downloadAllActionKey = downloadAllKey)
    }

    fun parseExams(doc: Document): List<CourseExam> {
        val items = mutableListOf<CourseExam>()
        doc.select("#scroll-wrapper table.listing tbody tr").forEach { tr ->
            val tds = tr.select("td")
            if (tds.size < 3) return@forEach
            val link = tds.lastOrNull()?.selectFirst("a[onclick]")
            val call = JsfFormHelper.parseJsfcljs(link?.attr("onclick"))
            items.add(
                CourseExam(
                    id = call?.params?.get("id").orEmpty(),
                    date = tds[0].text().trim(),
                    time = tds[1].text().trim(),
                    description = tds[2].text().trim(),
                    actionKey = call?.params?.keys?.firstOrNull { it != "id" }.orEmpty(),
                )
            )
        }
        return items
    }

    fun parsePolls(doc: Document): List<CoursePoll> {
        val items = mutableListOf<CoursePoll>()
        doc.select("#scroll-wrapper table.listing tbody tr").forEach { tr ->
            val tds = tr.select("td")
            if (tds.size < 2) return@forEach
            val link = tr.selectFirst("a[onclick]")
            val call = JsfFormHelper.parseJsfcljs(link?.attr("onclick"))
            val deadline = tds.getOrNull(1)?.text()?.trim().orEmpty()
            items.add(
                CoursePoll(
                    id = call?.params?.get("id").orEmpty(),
                    question = tds[0].text().trim(),
                    deadline = deadline,
                    isOpen = tr.selectFirst("a[title*=Votar], a[title*=Responder]") != null,
                    actionKey = call?.params?.keys?.firstOrNull { it != "id" },
                )
            )
        }
        return items
    }

    /**
     * Verifica se o prazo final de entrega (`deliveryPeriod`, ex.: `"de 10/11/2026 00:00 até 20/11/2026 23:59"`)
     * já expirou em relação a `nowMillis`. Usa sempre a ÚLTIMA data encontrada no texto (data limite).
     */
    fun isTaskDeadlineExpired(
        deliveryPeriod: String,
        nowMillis: Long = System.currentTimeMillis(),
    ): Boolean {
        if (deliveryPeriod.isBlank()) return false
        val matches = Regex("""(\d{2}/\d{2}/\d{4})(?:\s*(?:[àa]s\s*)?(\d{2})[:h](\d{2}))?""", RegexOption.IGNORE_CASE)
            .findAll(deliveryPeriod)
            .toList()
        val last = matches.lastOrNull() ?: return false
        val datePart = last.groupValues[1]
        val hourPart = last.groupValues.getOrNull(2).orEmpty()
        val minPart = last.groupValues.getOrNull(3).orEmpty()
        val sdf = java.text.SimpleDateFormat("dd/MM/yyyy HH:mm:ss", java.util.Locale.US).apply {
            isLenient = false
        }
        val effectiveTime = if (hourPart.isNotBlank() && minPart.isNotBlank()) {
            "$hourPart:$minPart:59"
        } else {
            "23:59:59"
        }
        val deadlineMillis = runCatching { sdf.parse("$datePart $effectiveTime")?.time }.getOrNull() ?: return false
        return deadlineMillis < nowMillis
    }

    fun parseTasks(doc: Document): List<CourseTask> {
        val tasks = mutableListOf<CourseTask>()
        val fieldsets = doc.select("#scroll-wrapper table.tarefas fieldset").ifEmpty {
            doc.select("#scroll-wrapper fieldset").filter { it.selectFirst("table.listing") != null }
        }
        fieldsets.forEach { fieldset ->
            val legend = fieldset.selectFirst("legend")?.text()?.lowercase().orEmpty()
            val isGroup = "grupo" in legend
            val rows = fieldset.select("table.listing tbody > tr")
            var i = 0
            while (i < rows.size) {
                val tr = rows[i]
                val tds = tr.select("> td")
                if (tds.size >= 5) {
                    val isGraded = tds[0].selectFirst("img[src*=accept.png]") != null
                    val title = tds[1].text().trim()
                    val deliveryPeriod = tds[2].text().replace(Regex("""\s+"""), " ").trim()
                    val hasGrade = tds[3].text().trim().equals("Sim", ignoreCase = true)
                    val submissions = tds[4].text().trim().toIntOrNull() ?: 0

                    var submitKey: String? = null
                    var viewKey: String? = null
                    var taskId = ""

                    tr.select("a[onclick]").forEach { a ->
                        val aTitle = a.attr("title").lowercase()
                        val imgSrc = a.selectFirst("img")?.attr("src")?.lowercase().orEmpty()
                        val call = JsfFormHelper.parseJsfcljs(a.attr("onclick")) ?: return@forEach
                        val id = call.params["id"].orEmpty()
                        val key = call.params.keys.firstOrNull { it != "id" }
                        if (id.isNotBlank()) taskId = id
                        when {
                            "enviar" in aTitle || "enviar_tarefa" in imgSrc -> submitKey = key
                            "visualizar" in aTitle || "note.png" in imgSrc -> viewKey = key
                        }
                    }

                    // Description is typically on the immediately following <tr> (with rowspan="2" on sibling cols)
                    var description = ""
                    val nextRow = rows.getOrNull(i + 1)
                    if (nextRow != null && nextRow.select("> td").size == 1) {
                        description = nextRow.selectFirst("td")?.text()?.trim().orEmpty()
                        i += 2
                    } else {
                        i += 1
                    }

                    val expired = isTaskDeadlineExpired(deliveryPeriod)
                    tasks.add(
                        CourseTask(
                            id = taskId,
                            title = title,
                            description = description,
                            deliveryPeriod = deliveryPeriod,
                            hasGrade = hasGrade,
                            submissionsCount = submissions,
                            isGraded = isGraded,
                            canSubmit = submitKey != null && !expired,
                            submitActionKey = if (expired) null else submitKey,
                            canViewSubmission = viewKey != null,
                            viewActionKey = viewKey,
                            isGroupTask = isGroup,
                        )
                    )
                } else {
                    i++
                }
            }
        }
        return tasks
    }

    fun parseTaskSubmissionDetail(doc: Document, taskId: String, baseUrl: String): TaskSubmissionDetail {
        var fileName: String? = null
        var fileUrl: String? = null
        var studentComment = ""
        var correctionGrade: String? = null
        var correctionComment = ""

        doc.select("#scroll-wrapper fieldset").forEach { fs ->
            val legend = fs.selectFirst("legend")?.text()?.trim()?.lowercase().orEmpty()
            if ("resposta" in legend) {
                val fileAnchor = fs.selectFirst("a[href*=verProducao]")
                if (fileAnchor != null) {
                    fileName = fileAnchor.text().trim()
                    fileUrl = resolveUrl(baseUrl, fileAnchor.attr("href"))
                }
                fs.select("ul.form > li").forEach { li ->
                    val label = li.selectFirst("label")?.text()?.lowercase().orEmpty()
                    if ("coment" in label) {
                        studentComment = li.selectFirst(".campo")?.text()?.trim().orEmpty()
                    }
                }
            } else if ("corre" in legend) {
                fs.select("ul.form > li").forEach { li ->
                    val label = li.selectFirst("label")?.text()?.lowercase().orEmpty()
                    val value = li.selectFirst(".campo")?.text()?.trim().orEmpty()
                    when {
                        "nota" in label && value.isNotBlank() -> correctionGrade = value
                        "coment" in label -> correctionComment = value
                    }
                }
            }
        }

        return TaskSubmissionDetail(
            taskId = taskId,
            submittedFileName = fileName,
            submittedFileUrl = fileUrl,
            studentComment = studentComment,
            correctionGrade = correctionGrade,
            correctionComment = correctionComment,
        )
    }

    fun parseQuizzes(doc: Document): List<CourseQuiz> {
        val items = mutableListOf<CourseQuiz>()
        doc.select("#scroll-wrapper table.listing tbody tr").forEach { tr ->
            val tds = tr.select("td")
            if (tds.size < 2) return@forEach
            val link = tr.selectFirst("a[onclick]")
            val call = JsfFormHelper.parseJsfcljs(link?.attr("onclick"))
            items.add(
                CourseQuiz(
                    id = call?.params?.get("id").orEmpty(),
                    title = tds[0].text().trim(),
                    period = tds.getOrNull(1)?.text()?.trim().orEmpty(),
                    status = tds.getOrNull(2)?.text()?.trim().orEmpty(),
                    actionKey = call?.params?.keys?.firstOrNull { it != "id" },
                )
            )
        }
        return items
    }

    fun parseForums(doc: Document): List<CourseForum> {
        val items = mutableListOf<CourseForum>()
        doc.select("#scroll-wrapper table.listing tbody tr").forEach { tr ->
            val tds = tr.select("td")
            if (tds.size < 2) return@forEach
            val link = tr.selectFirst("a[onclick]")
            val call = JsfFormHelper.parseJsfcljs(link?.attr("onclick"))
            items.add(
                CourseForum(
                    id = call?.params?.get("id").orEmpty(),
                    title = tds[0].text().trim(),
                    description = tds.getOrNull(1)?.text()?.trim().orEmpty(),
                    topicsCount = tds.getOrNull(2)?.text()?.trim()?.toIntOrNull() ?: 0,
                    actionKey = call?.params?.keys?.firstOrNull { it != "id" },
                )
            )
        }
        return items
    }

    fun parseStatisticsChartUrl(doc: Document, baseUrl: String): String? {
        val img = doc.selectFirst("#scroll-wrapper img[src*=cewolf]") ?: return null
        return resolveUrl(baseUrl, img.attr("src"))
    }

    fun parseTimeline(doc: Document, baseUrl: String): List<TimelineEvent> {
        val events = mutableListOf<TimelineEvent>()
        doc.select("#timeline .box-conversation").forEach { card ->
            val photoSrc = card.selectFirst(".img-student img")?.attr("src")
            val author = card.selectFirst(".description-student strong")?.text()?.trim().orEmpty()
            val actionSpan = card.selectFirst(".description-student p span[style*=font-weight]")
            val actionLabel = actionSpan?.text()?.trim()?.trimEnd(':').orEmpty()
            val fullP = actionSpan?.parent()?.text()?.trim().orEmpty()
            val title = fullP.removePrefix(actionSpan?.text().orEmpty()).trim()
            val dateTime = card.selectFirst("span.dataEsq")?.text()?.trim().orEmpty()
            val content = card.selectFirst("div.content")?.text()?.trim().orEmpty()
            if (author.isNotBlank() || title.isNotBlank()) {
                events.add(
                    TimelineEvent(
                        author = author,
                        authorPhotoUrl = resolveUrl(baseUrl, photoSrc),
                        actionLabel = actionLabel,
                        title = title,
                        dateTime = dateTime,
                        content = content,
                    )
                )
            }
        }
        return events
    }

    fun extractContentDispositionFileName(header: String?): String? {
        if (header.isNullOrBlank()) return null
        val quoted = Regex("""filename="([^"]+)"""").find(header)?.groupValues?.get(1)
        if (!quoted.isNullOrBlank()) return quoted
        val bare = Regex("""filename=([^;\s]+)""").find(header)?.groupValues?.get(1)
        return bare?.trim()
    }

    fun parseDetailedIndices(doc: Document, baseUrl: String): Pair<List<AcademicIndexDetail>, List<String>> {
        val values = mutableListOf<Triple<String, String, String>>()
        val descriptions = LinkedHashMap<String, String>()

        doc.select("table.tabelaRelatorio").forEach { table ->
            val rows = table.select("tr")
            val firstRowCells = rows.firstOrNull()?.select("th, td")?.map { it.text().trim() }.orEmpty()
            if (firstRowCells.size >= 3 && firstRowCells[0].equals("Sigla", ignoreCase = true)) {
                rows.drop(1).forEach { tr ->
                    val cols = tr.select("td, th").map { it.text().trim() }
                    if (cols.size >= 3 && cols[0].isNotBlank()) {
                        values.add(Triple(cols[0], cols[1], cols[2]))
                    }
                }
            } else {
                rows.forEach { tr ->
                    val cols = tr.select("td, th").map { it.text().trim() }
                    if (cols.size == 2 && cols[0].length in 2..8 && cols[1].length > 25) {
                        descriptions[cols[0].uppercase()] = cols[1]
                    }
                }
            }
        }

        val indices = values.map { (acr, name, value) ->
            AcademicIndexDetail(
                acronym = acr,
                name = name,
                value = value,
                description = descriptions[acr.uppercase()].orEmpty(),
            )
        }
        val chartUrls = doc.select("img[src*=cewolf]")
            .mapNotNull { resolveUrl(baseUrl, it.attr("src")) }
            .distinct()

        return indices to chartUrls
    }

    fun parseCourseSyllabus(doc: Document): CourseSyllabus {
        var methodology = ""
        var program = ""
        val schedule = mutableListOf<SyllabusScheduleRow>()
        val exams = mutableListOf<SyllabusExamRow>()

        doc.select("#scroll-wrapper table.listagem").forEach { table ->
            val caption = table.selectFirst("caption")?.text()?.trim()?.lowercase().orEmpty()
            when {
                "metodologia" in caption -> {
                    methodology = table.select("tbody").text().trim()
                        .ifBlank { table.text().removePrefix(table.selectFirst("caption")?.text().orEmpty()).trim() }
                }
                "programa" in caption -> {
                    program = table.select("tbody").text().trim()
                        .ifBlank { table.text().removePrefix(table.selectFirst("caption")?.text().orEmpty()).trim() }
                }
                "cronograma" in caption -> {
                    table.select("tbody tr").forEach { tr ->
                        val tds = tr.select("td")
                        if (tds.size >= 3) {
                            schedule.add(
                                SyllabusScheduleRow(
                                    startDate = tds[0].text().trim(),
                                    endDate = tds[1].text().trim(),
                                    description = tds[2].text().trim(),
                                )
                            )
                        }
                    }
                }
                "avalia" in caption -> {
                    table.select("tbody tr").forEach { tr ->
                        val tds = tr.select("td")
                        if (tds.size >= 2) {
                            exams.add(
                                SyllabusExamRow(
                                    date = tds[0].text().trim(),
                                    description = tds[1].text().trim(),
                                )
                            )
                        }
                    }
                }
            }
        }

        return CourseSyllabus(
            methodology = methodology,
            program = program,
            schedule = schedule,
            exams = exams,
        )
    }

    fun parseCourseGroup(doc: Document): CourseGroupInfo {
        val sw = doc.selectFirst("#scroll-wrapper") ?: doc.body()
        val text = sw.text().trim()
        val groupName = sw.selectFirst("fieldset legend, h3, .subFormulario")?.text()?.trim()
            ?.takeIf { !it.equals("Grupo", ignoreCase = true) }
            ?: "Meu Grupo"
        val members = sw.select("table.listing tbody tr, ul li")
            .map { it.text().trim() }
            .filter { it.isNotBlank() && "nenhum grupo" !in it.lowercase() }
        val emptyMsg = if (members.isEmpty()) {
            sw.selectFirst(".empty-listing, p")?.text()?.trim()
                ?: text.takeIf { "nenhum" in it.lowercase() }
                ?: "Você ainda não está cadastrado em nenhum grupo nesta turma."
        } else ""
        return CourseGroupInfo(groupName = groupName, members = members, emptyMessage = emptyMsg)
    }

    fun parseCourseProgram(doc: Document): CourseProgramInfo {
        val root = doc.selectFirst("#relatorio") ?: doc.selectFirst("#scroll-wrapper") ?: doc.body()
        val pairs = LinkedHashMap<String, String>()
        root.select("tr").forEach { tr ->
            val th = tr.selectFirst("th")?.text()?.trim()?.trimEnd(':')?.lowercase().orEmpty()
            val td = tr.selectFirst("td")?.text()?.trim().orEmpty()
            if (th.isNotBlank() && td.isNotBlank()) {
                pairs[th] = td
            }
        }
        fun findField(vararg keys: String): String =
            pairs.entries.firstOrNull { (k, _) -> keys.any { it in k } }?.value.orEmpty()

        return CourseProgramInfo(
            componentName = findField("componente curricular", "disciplina").ifBlank { root.selectFirst("h3")?.text()?.trim().orEmpty() },
            workload = findField("carga hor"),
            responsibleUnit = findField("unidade respons"),
            componentType = findField("tipo do componente"),
            syllabusEmenta = findField("ementa"),
            objectives = findField("objetivo"),
            content = findField("conteúdo", "conteudo"),
            references = findField("refer", "bibliograf"),
        )
    }

    fun parseCourseContentDetail(doc: Document, contentId: String): CourseContentDetail {
        val sw = doc.selectFirst("#scroll-wrapper") ?: doc.body()
        val title = sw.selectFirst("fieldset legend, h3, ul.form li span")?.text()?.trim() ?: "Conteúdo"
        val bodyEl = sw.selectFirst("td.conteudoNoticia, .conteudo, .campo, fieldset") ?: sw
        return CourseContentDetail(
            id = contentId,
            title = title,
            bodyText = bodyEl.text().trim(),
            bodyHtml = bodyEl.html(),
        )
    }

    fun parseForumTopics(doc: Document): List<ForumTopicItem> {
        val items = mutableListOf<ForumTopicItem>()
        doc.select("table.listing tbody tr, table.listagem tbody tr").forEach { tr ->
            val tds = tr.select("td")
            if (tds.size < 2) return@forEach
            val link = tr.selectFirst("a[onclick]")
            val call = JsfFormHelper.parseJsfcljs(link?.attr("onclick"))
            val title = tds[0].text().trim()
            if (title.isBlank() || "nenhum" in title.lowercase()) return@forEach
            items.add(
                ForumTopicItem(
                    id = call?.params?.get("id") ?: title.hashCode().toString(),
                    title = title,
                    author = tds.getOrNull(1)?.text()?.trim().orEmpty(),
                    date = tds.getOrNull(2)?.text()?.trim().orEmpty(),
                    repliesCount = tds.getOrNull(3)?.text()?.trim()?.toIntOrNull() ?: 0,
                )
            )
        }
        return items
    }

    fun parsePollDetail(doc: Document, pollId: String): PollDetail {
        val sw = doc.selectFirst("#scroll-wrapper") ?: doc.body()
        val question = sw.selectFirst("fieldset h3, fieldset strong, fieldset p")?.text()?.trim() ?: "Enquete"
        val options = mutableListOf<PollOptionItem>()
        sw.select("input[type=radio]").forEach { radio ->
            val value = radio.attr("value")
            val label = radio.parent()?.text()?.trim().orEmpty().ifBlank { value }
            options.add(PollOptionItem(id = value, label = label))
        }
        if (options.isEmpty()) {
            sw.select("table.listing tbody tr").forEach { tr ->
                val tds = tr.select("td")
                if (tds.size >= 2) {
                    options.add(
                        PollOptionItem(
                            id = tds[0].text().trim(),
                            label = tds[0].text().trim(),
                            votes = intRegex.find(tds[1].text())?.value?.toIntOrNull() ?: 0,
                            percent = tds.getOrNull(2)?.text()?.trim().orEmpty(),
                        )
                    )
                }
            }
        }
        val canVote = sw.selectFirst("input[type=radio]") != null
        return PollDetail(pollId = pollId, question = question, options = options, canVote = canVote)
    }

    private val leadingPersonIdRegex = Regex("""^\d{2,10}\s*-\s*""")
    private val lowercaseParticles = setOf("de", "da", "do", "dos", "das", "e")

    fun formatSigaaPersonName(raw: String): String {
        val cleaned = raw.replace('\u00A0', ' ').trim()
            .replace(leadingPersonIdRegex, "")
            .trim()
        if (cleaned.isBlank()) return ""
        val lettersOnly = cleaned.filter { it.isLetter() }
        if (lettersOnly.isEmpty()) return cleaned
        val isMostlyUpper = lettersOnly.count { it.isUpperCase() } > lettersOnly.length * 0.7
        if (!isMostlyUpper) return cleaned
        return cleaned.split(Regex("""\s+""")).mapIndexed { idx, word ->
            val low = word.lowercase()
            if (idx > 0 && low in lowercaseParticles) low
            else low.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        }.joinToString(" ")
    }

    fun isInstitutionalNotice(subject: String, sender: String): Boolean {
        val lowerSubj = subject.trim().lowercase()
        val lowerSender = sender.trim().lowercase()
        val institutionalSubject =
            lowerSubj.startsWith("mensagem enviada pela coordenação") ||
                lowerSubj.startsWith("mensagem enviada pela coordenacao") ||
                lowerSubj.contains("mensagem enviada pela coordenação") ||
                lowerSubj.contains("mensagem enviada pela coordenacao") ||
                lowerSubj.startsWith("comunicado sobre") ||
                lowerSubj.startsWith("aviso institucional") ||
                lowerSubj.startsWith("comunicado institucional") ||
                lowerSubj.startsWith("boletim informativo") ||
                lowerSubj.startsWith("notificação automática") ||
                lowerSubj.startsWith("notificacao automatica")
        val centralAdminUnit =
            lowerSender.contains("cppibic") ||
                lowerSender.contains("prograd") ||
                lowerSender.contains("procea") ||
                lowerSender.contains("propesq") ||
                lowerSender.contains("reitoria") ||
                lowerSender.contains("nao-responda") ||
                lowerSender.contains("biblioteca central") ||
                lowerSender.contains("sistema")
        return institutionalSubject || centralAdminUnit
    }

    fun parseMailboxList(doc: Document, isSentFolder: Boolean = false): List<MailboxMessageSummary> {
        val list = mutableListOf<MailboxMessageSummary>()
        val table = doc.selectFirst("table.rich-table") ?: return emptyList()
        table.select("tbody tr").forEachIndexed { idx, tr ->
            val tds = tr.select("td")
            if (tds.size < 4) return@forEachIndexed
            val subjectCell = tds.getOrNull(1) ?: return@forEachIndexed
            val senderCell = tds.getOrNull(2)
            val attachCell = tds.getOrNull(3)
            val dateCell = tds.getOrNull(4) ?: tds.lastOrNull()
            val subject = subjectCell.text().replace('\u00A0', ' ').trim()
            if (subject.isBlank()) return@forEachIndexed
            val sender = senderCell?.text()?.replace('\u00A0', ' ')?.trim().orEmpty()
            val senderLogin = sender.substringBefore("/").substringBefore("(").trim()
            val link = tr.selectFirst("a[onclick]")
            val call = JsfFormHelper.parseJsfcljs(link?.attr("onclick"))
            val id = call?.params?.get("idMensagem")
                ?: call?.params?.get("id")
                ?: call?.params?.values?.firstOrNull()
                ?: "msg_$idx"
            val actionKey = call?.params?.keys?.firstOrNull { it != "idMensagem" && it != "id" }.orEmpty()
            val isUnread = !isSentFolder && (
                tr.attr("style").contains("bold", ignoreCase = true) ||
                    subjectCell.selectFirst("b, strong") != null ||
                    tr.hasClass("naoLida") ||
                    tr.html().contains("red", ignoreCase = true)
                )
            val hasAttach = attachCell?.selectFirst("img") != null
            val isInstitutional = !isSentFolder && isInstitutionalNotice(subject, sender)
            val initialDisplay = if (senderLogin.any { it.isLetter() } && !senderLogin.all { it.isDigit() }) {
                formatSigaaPersonName(senderLogin)
            } else {
                ""
            }
            list.add(
                MailboxMessageSummary(
                    id = id,
                    subject = subject,
                    sender = sender,
                    date = dateCell?.text()?.trim().orEmpty(),
                    isUnread = isUnread,
                    hasAttachment = hasAttach,
                    isInstitutional = isInstitutional,
                    actionKey = actionKey,
                    senderLogin = senderLogin,
                    senderDisplayName = initialDisplay,
                    isSentByMe = isSentFolder,
                )
            )
        }
        return list
    }

    fun parseMailboxDetail(doc: Document, fallback: MailboxMessageSummary): MailboxMessageDetail {
        val lerMsg = doc.selectFirst("table.lerMsg")
        if (lerMsg != null) {
            var subject = fallback.subject
            var sender = fallback.sender
            var unit = ""
            var recipient = ""
            var date = fallback.date
            lerMsg.select("thead > tr").forEach { tr ->
                val tds = tr.select("> td")
                if (tds.size >= 2) {
                    val label = tds[0].text().trim().lowercase()
                    val value = tds[1].text().replace('\u00A0', ' ').trim()
                    when {
                        "assunto" in label -> if (value.isNotBlank()) subject = value
                        "remetente" in label -> if (value.isNotBlank()) sender = formatSigaaPersonName(value)
                        "unidade" in label -> unit = value
                        "destinat" in label -> recipient = formatSigaaPersonName(value)
                        "data" in label -> if (value.isNotBlank()) date = value
                    }
                }
            }
            val attachmentName = lerMsg.selectFirst("tbody a[href*=verArquivo], tbody a[onclick*=baixar], tbody a[onclick*=anexo]")
                ?.text()?.trim()?.takeIf { it.isNotBlank() }

            val bodyParagraphs = lerMsg.select("tbody tr td").mapNotNull { td ->
                val rawText = td.text().replace('\u00A0', ' ').trim()
                if (rawText.isBlank()) return@mapNotNull null
                val lower = rawText.lowercase()
                // Ignora a barra de ações do SIGAA ("Responder Encaminhar Imprimir Remover") e links de navegação
                if (
                    rawText.startsWith("<< Voltar") ||
                    rawText.equals("Voltar ao Sistema", ignoreCase = true) ||
                    (attachmentName != null && rawText == attachmentName) ||
                    (("responder" in lower && "encaminhar" in lower && "remover" in lower) && rawText.length < 80) ||
                    td.selectFirst("a#form\\:remover, a[id*=responder], a[id*=encaminhar], a[id*=imprimir]") != null && rawText.length < 80
                ) {
                    return@mapNotNull null
                }
                val clone = td.clone()
                clone.select("script, style, a#form\\:remover, a[id*=responder], a[id*=encaminhar], a[id*=imprimir]").remove()
                clone.select("br").after("\\n")
                clone.select("p, div").forEach { it.appendText("\\n") }
                clone.text()
                    .replace('\u00A0', ' ')
                    .replace("\\n", "\n")
                    .lines()
                    .map { it.trimEnd() }
                    .joinToString("\n")
                    .replace(Regex("\n{3,}"), "\n\n")
                    .trim()
                    .takeIf { it.isNotBlank() }
            }
            val body = bodyParagraphs
                .distinct()
                .joinToString("\n\n")
                .ifBlank { fallback.subject }

            return MailboxMessageDetail(
                id = fallback.id,
                subject = subject,
                sender = sender,
                unit = unit,
                recipient = recipient,
                date = date,
                body = body,
                attachmentName = attachmentName,
            )
        }

        val body = doc.selectFirst("#mensagem, .mensagem, td.conteudo, textarea, table.visualizacao")?.text()?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: doc.select("table.formulario td, table.visualizacao td").maxByOrNull { it.text().length }?.text()?.trim()
            ?: fallback.subject
        return MailboxMessageDetail(
            id = fallback.id,
            subject = fallback.subject,
            sender = formatSigaaPersonName(fallback.sender),
            date = fallback.date,
            body = body,
        )
    }

    fun parseCalendarList(doc: Document): List<CalendarSummary> {
        val list = mutableListOf<CalendarSummary>()
        val table = doc.selectFirst("table.listagem") ?: return emptyList()
        var currentLabel = ""
        table.select("tr").forEach { tr ->
            val link = tr.selectFirst("a[onclick]")
            if (link == null) {
                val txt = tr.text().trim()
                if (txt.isNotBlank()) currentLabel = txt
            } else {
                val call = JsfFormHelper.parseJsfcljs(link.attr("onclick")) ?: return@forEach
                val id = call.params["id"] ?: return@forEach
                val key = call.params.keys.firstOrNull { it != "id" } ?: return@forEach
                val rowText = tr.text().trim()
                val label = listOf(currentLabel, rowText).filter { it.isNotBlank() }.distinct().joinToString(" • ")
                list.add(CalendarSummary(id = id, label = label.ifBlank { "Calendário $id" }, actionKey = key))
            }
        }
        return list
    }

    fun parseAcademicCalendarDetail(doc: Document): AcademicCalendarDetail {
        val events = mutableListOf<AcademicCalendarEvent>()
        var periodLabel = ""
        var isCurrent = false
        var currentCategory = "Datas Gerais"

        doc.select("table.visualizacao tr").forEach { tr ->
            val ths = tr.select("th")
            val tds = tr.select("td")
            if (tds.isEmpty() && ths.size == 1) {
                currentCategory = ths[0].text().trim()
                return@forEach
            }
            if (ths.isEmpty() && tds.size == 1 && tds[0].hasClass("subFormulario")) {
                currentCategory = tds[0].text().trim()
                return@forEach
            }
            val label = ths.firstOrNull()?.text()?.trim()?.trimEnd(':').orEmpty()
            val value = tds.firstOrNull()?.text()?.replace(Regex("""\s+"""), " ")?.trim().orEmpty()
            if (label.isBlank() || value.isBlank()) return@forEach
            when {
                "ano/semestre" in label.lowercase() -> periodLabel = value
                label.equals("vigente", ignoreCase = true) -> isCurrent = value.equals("sim", ignoreCase = true)
                "de " in value.lowercase() || Regex("""\d{2}/\d{2}/\d{4}""").containsMatchIn(value) -> {
                    events.add(AcademicCalendarEvent(category = currentCategory, label = label, dateRange = value))
                }
            }
        }
        return AcademicCalendarDetail(periodLabel = periodLabel, isCurrent = isCurrent, events = events)
    }

    fun parseLibraryLoans(doc: Document): List<LibraryLoanItem> {
        val loans = mutableListOf<LibraryLoanItem>()
        doc.select("table.listagem tbody tr").forEach { tr ->
            val tds = tr.select("td")
            if (tds.size >= 3) {
                val title = tds[0].text().trim()
                if (title.isBlank() || "nenhum" in title.lowercase()) return@forEach
                loans.add(
                    LibraryLoanItem(
                        title = title,
                        barcode = tds.getOrNull(1)?.text()?.trim().orEmpty(),
                        loanDate = tds.getOrNull(2)?.text()?.trim().orEmpty(),
                        dueDate = tds.getOrNull(3)?.text()?.trim().orEmpty(),
                        canRenew = tr.selectFirst("input[type=checkbox], a[title*=Renovar]") != null,
                        status = tds.lastOrNull()?.text()?.trim().orEmpty(),
                    )
                )
            }
        }
        return loans
    }

    fun parseLibraryBranches(doc: Document): List<LibraryBranchOption> {
        val select = doc.selectFirst("form#formBuscaInternaSimples select[name]:has(option:contains(Biblioteca))")
            ?: doc.select("select").firstOrNull { sel ->
                sel.select("option").any { "biblioteca" in it.text().lowercase(Locale.ROOT) }
            } ?: return emptyList()
        return select.select("option").mapNotNull { opt ->
            val id = opt.attr("value").trim()
            val name = opt.text().trim()
            if (id.isBlank() || id == "-1" || id == "0" || name.startsWith("--")) null
            else LibraryBranchOption(id = id, name = name)
        }.distinctBy { it.id }
    }

    fun parseLibrarySearchResults(doc: Document): List<LibrarySearchResult> {
        val results = mutableListOf<LibrarySearchResult>()
        val resultForm = doc.selectFirst("form#formBuscaInternaAcervoBibliotecaResultado")
        val table = resultForm?.selectFirst("table.listagem") ?: doc.selectFirst("table.listagem")
        if (table != null) {
            // SIGAA buscaInternaAcervo.jsf columns:
            // [Autor, Título, Edição, Ano, Qtd., ações...]
            table.select("tr.linhaPar, tr.linhaImpar, tbody > tr").forEach { tr ->
                val tds = tr.select("> td")
                if (tds.size < 4) return@forEach
                val idTituloLink = tr.selectFirst("a[onclick*=idTitulo]")
                val call = JsfFormHelper.parseJsfcljs(idTituloLink?.attr("onclick"))
                val idTitulo = call?.params?.get("idTitulo").orEmpty()

                val col0 = tds[0].text().trim()
                val col1 = tds[1].text().trim()
                val col2 = tds.getOrNull(2)?.text()?.trim().orEmpty()
                val col3 = tds.getOrNull(3)?.text()?.trim().orEmpty()
                val col4 = tds.getOrNull(4)?.text()?.trim().orEmpty()

                // Se veio do formato oficial (Autor | Título | Edição | Ano | Qtd.)
                val (title, author, edition, year, qty) = if (idTitulo.isNotBlank() || tds.size >= 5) {
                    val t = col1.ifBlank { col0 }
                    val a = if (col1.isNotBlank()) col0 else ""
                    val yr = Regex("""\b(19|20)\d{2}\b""").find("$col3 $col2")?.value ?: col3
                    val ed = if (col2 != yr) col2 else ""
                    val q = Regex("""\d+""").find(col4)?.value ?: col4
                    arrayOf(t, a, ed, yr, q)
                } else {
                    arrayOf(col0, col1, "", col2, col3)
                }

                if (title.isBlank() || "nenhum" in title.lowercase(Locale.ROOT) || title.equals("Título", ignoreCase = true)) {
                    return@forEach
                }
                results.add(
                    LibrarySearchResult(
                        title = title,
                        author = author,
                        year = year,
                        callNumber = if (edition.isNotBlank()) "Ed. $edition" else "",
                        availability = if (qty.isNotBlank()) "$qty exemplar(es)" else "",
                        idTitulo = idTitulo,
                        edition = edition,
                        quantity = qty,
                    )
                )
            }
        }
        return results.distinctBy { "${it.idTitulo}|${it.title}|${it.author}" }
    }

    fun parseLibraryBookCopies(doc: Document): List<LibraryBookCopy> {
        val copies = mutableListOf<LibraryBookCopy>()
        // Na tela de exemplares de buscaInternaAcervo.jsf:
        // table.subFormulario contém linhas de cabeçalho de biblioteca ("Biblioteca de Rolim de Moura")
        // seguidas de linhas de exemplar: Localização | Tipo de Material | Coleção | Status | Situação
        var currentLibrary = ""
        val targetTables = doc.select("table.subFormulario, table.visualizacao table, table.listagem")
        targetTables.forEach { tbl ->
            val tblText = tbl.text()
            if ("Localização" !in tblText && "Código de Barras" !in tblText && "Situação" !in tblText) return@forEach
            tbl.select("> tbody > tr, > tr").forEach { tr ->
                val cells = tr.select("> td, > th")
                val rowText = tr.text().replace(Regex("""\s+"""), " ").trim()
                if (rowText.isBlank()) return@forEach
                if (cells.size == 1) {
                    val lower = rowText.lowercase(Locale.ROOT)
                    if (("biblioteca" in lower || "campus" in lower || "unir" in lower || "pólo" in lower || "polo" in lower) &&
                        "escolha a biblioteca" !in lower &&
                        "mostrar detalhes" !in lower &&
                        rowText.length <= 120
                    ) {
                        currentLibrary = rowText
                    }
                    return@forEach
                }
                val firstText = cells[0].text().trim()
                if (firstText.equals("Localização", ignoreCase = true) ||
                    firstText.equals("Biblioteca", ignoreCase = true) ||
                    firstText.startsWith("Escolha a Biblioteca", ignoreCase = true) ||
                    firstText.startsWith("Situação do Material", ignoreCase = true) ||
                    firstText.startsWith("Número do Volume", ignoreCase = true)
                ) {
                    return@forEach
                }

                if (cells.size >= 6 && "biblioteca" in firstText.lowercase(Locale.ROOT)) {
                    // Formato: Biblioteca | Código de Barras | Tipo Material | Coleção | Status | Situação
                    copies.add(
                        LibraryBookCopy(
                            library = firstText,
                            barcode = cells[1].text().trim(),
                            materialType = cells[2].text().trim(),
                            collection = cells[3].text().trim(),
                            status = cells[4].text().trim(),
                            situation = cells[5].text().trim(),
                        )
                    )
                } else if (cells.size >= 5) {
                    // Formato buscaInternaAcervo: Localização | Tipo de Material | Coleção | Status | Situação
                    val sit = cells[4].text().trim()
                    if (sit.isNotBlank() && "mostrar detalhes" !in firstText.lowercase(Locale.ROOT)) {
                        copies.add(
                            LibraryBookCopy(
                                library = currentLibrary.ifBlank { "Acervo UNIR" },
                                callNumber = firstText,
                                materialType = cells[1].text().trim(),
                                collection = cells[2].text().trim(),
                                status = cells[3].text().trim(),
                                situation = sit,
                            )
                        )
                    }
                }
            }
        }
        return copies.distinctBy { "${it.library}|${it.barcode}|${it.callNumber}|${it.situation}" }
    }

    fun parseEnrollmentReceipt(doc: Document): EnrollmentReceipt {
        val root = doc.selectFirst("#relatorio") ?: doc.body()
        val fullText = root.text().replace(Regex("""\s+"""), " ").trim()
        val number = Regex("""N[°º]\s*(\d+)""").find(fullText)?.groupValues?.get(1).orEmpty()
        val period = Regex("""Per[íi]odo\s*([\d.]+)""").find(fullText)?.groupValues?.get(1).orEmpty()
        val issuedAt = doc.selectFirst(".dataAtual")?.text()?.trim().orEmpty()
        val items = root.select("table.tabelaRelatorio tbody tr, table.listagem tbody tr")
            .map { tr -> tr.select("td").joinToString(" • ") { it.text().trim() } }
            .filter { it.isNotBlank() }
        return EnrollmentReceipt(
            number = number,
            period = period,
            issuedAt = issuedAt,
            items = items,
            rawSummary = fullText.take(600),
        )
    }

    fun parsePortalOpportunities(doc: Document, category: String): List<PortalOpportunityItem> {
        val items = mutableListOf<PortalOpportunityItem>()
        val ignoredProfileLabels = setOf(
            "matrícula", "matricula", "cpf", "nome", "vínculo do usuário", "vinculo do usuario",
            "curso", "centro", "telefone", "e-mail", "email", "endereço", "endereco",
            "discente", "situação", "situacao", "nível", "nivel", "ingresso", "polo",
            "período", "periodo", "data inicial", "data final", "usuário", "usuario",
            "identificador", "categoria", "unidade", "status",
        )
        doc.select("table.listagem, table.table").forEach { table ->
            // Pula tabelas de cabeçalho/dados pessoais do discente (comuns na Biblioteca e módulos do Portal)
            val tableClass = table.className().lowercase(Locale.ROOT)
            if ("visualizacao" in tableClass || "formulario" in tableClass) return@forEach
            val firstRowCells = table.selectFirst("tbody > tr, tr")?.select("> td, > th").orEmpty()
            if (firstRowCells.size == 2 && firstRowCells[0].tagName().equals("th", ignoreCase = true)) {
                val lbl = firstRowCells[0].text().replace(":", "").trim().lowercase(Locale.ROOT)
                if (lbl in ignoredProfileLabels) return@forEach
            }

            table.select("tbody > tr").forEach { tr ->
                val tds = tr.select("> td, > th")
                if (tds.size >= 2) {
                    val rawTitle = tds[0].text().trim()
                    val cleanLabel = rawTitle.replace(":", "").trim().lowercase(Locale.ROOT)
                    if (rawTitle.isBlank() || "nenhum" in cleanLabel) return@forEach
                    // Evita vazar linhas de dados pessoais (ex.: "MATRÍCULA:", "Nome:", "CPF:", "Endereço:")
                    if (tds.size == 2 && (rawTitle.endsWith(":") || tds[0].tagName().equals("th", ignoreCase = true)) && cleanLabel in ignoredProfileLabels) {
                        return@forEach
                    }
                    // Evita linhas que sejam apenas cabeçalho repetido
                    if (tds.all { it.tagName().equals("th", ignoreCase = true) }) return@forEach
                    val directHref = tr.select("a[href]")
                        .map { it.attr("href").trim() }
                        .firstOrNull { href ->
                            href.isNotBlank() && !href.startsWith("#") && !href.startsWith("javascript:", ignoreCase = true)
                        }.orEmpty()
                    items.add(
                        PortalOpportunityItem(
                            category = category,
                            title = rawTitle,
                            subtitle = tds.getOrNull(1)?.text()?.trim().orEmpty(),
                            status = tds.getOrNull(2)?.text()?.trim().orEmpty(),
                            extraInfo = tds.drop(3).joinToString(" • ") { it.text().trim() },
                            actionUrl = directHref,
                        )
                    )
                }
            }
        }
        return items
    }

    fun parseComponentSearchResults(doc: Document): List<ComponentSearchResult> {
        val items = mutableListOf<ComponentSearchResult>()
        doc.select("table.listagem tbody tr").forEach { tr ->
            val tds = tr.select("td")
            if (tds.size >= 3) {
                val code = tds[0].text().trim()
                val name = tds[1].text().trim()
                if (code.isBlank() || name.isBlank()) return@forEach
                items.add(
                    ComponentSearchResult(
                        code = code,
                        name = name,
                        workload = tds.getOrNull(2)?.text()?.trim().orEmpty(),
                        type = tds.getOrNull(3)?.text()?.trim().orEmpty(),
                        unit = tds.getOrNull(4)?.text()?.trim().orEmpty(),
                    )
                )
            }
        }
        return items
    }

    fun parseStudentBonds(doc: Document): List<StudentBond> {
        val byHref = LinkedHashMap<String, MutableList<String>>()
        doc.select("a[href*=escolhaVinculo.do]").forEach { a ->
            val href = a.attr("href")
            val txt = a.text().trim()
            val bucket = byHref.computeIfAbsent(href) { mutableListOf() }
            if (txt.isNotBlank() && txt !in bucket) bucket.add(txt)
        }
        return byHref.entries.map { (href, labels) ->
            val idx = Regex("""vinculo=(\d+)""").find(href)?.groupValues?.get(1) ?: "1"
            StudentBond(
                index = idx,
                type = labels.getOrNull(0) ?: "Vínculo $idx",
                identifier = labels.getOrNull(1).orEmpty(),
                description = labels.drop(2).joinToString(" • "),
                switchHref = href,
            )
        }
    }

    fun parsePersonalDataForm(doc: Document): PersonalDataForm {
        fun inp(nameSuffix: String): String =
            doc.selectFirst("input[name=$nameSuffix], input[name$=$nameSuffix]")?.attr("value")?.trim().orEmpty()
        fun selText(nameSuffix: String): String =
            doc.selectFirst("select[name=$nameSuffix] option[selected], select[name$=$nameSuffix] option[selected]")?.text()?.trim().orEmpty()

        return PersonalDataForm(
            cep = inp("formDiscente:endCEP"),
            logradouro = inp("formDiscente:txtLogradouro"),
            numero = inp("formDiscente:txtNumero"),
            complemento = inp("formDiscente:txtComplemento"),
            bairro = inp("formDiscente:txtBairro"),
            ufLabel = selText("formDiscente:selectUF"),
            municipioLabel = selText("formDiscente:selectMunicipio"),
            telFixoDdd = inp("formDiscente:telFixoDDD"),
            telFixo = inp("formDiscente:txtTelefone"),
            telCelDdd = inp("formDiscente:telCelDDD"),
            telCel = inp("formDiscente:txtCelular"),
            email = inp("formDiscente:txtEmail"),
            banco = inp("formDiscente:banco"),
            agencia = inp("formDiscente:agencia"),
            dvAgencia = inp("formDiscente:dvAgencia"),
            contaCorrente = inp("formDiscente:contacorrente"),
            dvContaCorrente = inp("formDiscente:dvContaCorrente"),
        )
    }

    fun parseMailboxPage(doc: Document, folder: MailboxFolder, currentPage: Int): MailboxPageResult {
        val messages = parseMailboxList(doc, isSentFolder = (folder == MailboxFolder.SENT))
        val totalPages = doc.select("select[name*=Paginacao] option").size.coerceAtLeast(1)
        return MailboxPageResult(
            folder = folder,
            currentPage = currentPage.coerceIn(0, (totalPages - 1).coerceAtLeast(0)),
            totalPages = totalPages,
            messages = messages,
        )
    }

    fun parseEnrollmentOnlineState(doc: Document): EnrollmentOnlineState {
        // SIGAA Beta usa .alert-danger / .alert-warning / .alert-info com <br> entre linhas
        // (ex.: "Período de Renovação de Matrícula: das 00:01 do dia ... até ...")
        val rawLines = mutableListOf<String>()
        val alertSelectors = ".alert-danger, .alert-warning, .alert-info, #painel-erros, .painel-erros, .erros, .warning, .infoAltRem"
        doc.select(alertSelectors).forEach { box ->
            val clone = box.clone()
            clone.select("button, .close, script, style").remove()
            clone.select("br").after("\\n")
            clone.select("li, p, div").forEach { it.appendText("\\n") }
            val text = clone.text().replace("\\n", "\n")
            text.lines()
                .map { it.replace(Regex("^[•\\-*]+\\s*"), "").trim() }
                .filter { line ->
                    line.length >= 4 &&
                        !line.equals("Ops!", ignoreCase = true) &&
                        !line.equals("Atenção!", ignoreCase = true) &&
                        !line.equals("Aviso", ignoreCase = true) &&
                        !line.equals("×", ignoreCase = true) &&
                        !line.contains("trancamento", ignoreCase = true)
                }
                .forEach { rawLines.add(it) }
        }
        val detailLines = rawLines.distinct()

        // Extrai janelas oficiais de matrícula (Matrícula Online, Rematrícula, Renovação, Redimensionamento)
        val scheduleWindows = mutableListOf<EnrollmentPeriodWindow>()
        val dateRegex = Regex("""\d{2}/\d{2}/\d{4}""")
        detailLines.forEach { line ->
            val colonIdx = line.indexOf(':')
            if (colonIdx in 5..80 && dateRegex.containsMatchIn(line.substring(colonIdx + 1))) {
                val title = line.substring(0, colonIdx).trim()
                val datePart = line.substring(colonIdx + 1).trim()
                if (title.isNotBlank() && datePart.isNotBlank() && !title.contains("trancamento", ignoreCase = true)) {
                    scheduleWindows.add(
                        EnrollmentPeriodWindow(
                            title = title,
                            dateRange = datePart,
                            source = "Matrícula On-Line",
                        )
                    )
                }
            }
        }

        val offered = mutableListOf<OfferedCourseClass>()

        doc.select("table.listagem tr, table.subFormulario tr").forEach { tr ->
            val cb = tr.selectFirst("input[type=checkbox][name]") ?: return@forEach
            val tds = tr.select("td")
            if (tds.size >= 3) {
                val rawTitle = tds.getOrNull(1)?.text()?.trim().orEmpty()
                val code = Regex("""^[A-Z]{2,5}\d{3,5}""").find(rawTitle)?.value
                    ?: tds.getOrNull(1)?.text()?.trim()?.take(10).orEmpty()
                offered.add(
                    OfferedCourseClass(
                        checkboxName = cb.attr("name"),
                        checkboxValue = cb.attr("value").ifBlank { "on" },
                        code = code,
                        name = rawTitle.ifBlank { "Turma ofertada" },
                        classNumber = tds.getOrNull(2)?.text()?.trim().orEmpty(),
                        teacher = tds.getOrNull(3)?.text()?.trim().orEmpty(),
                        schedule = tds.getOrNull(4)?.text()?.trim().orEmpty(),
                        location = tds.getOrNull(5)?.text()?.trim().orEmpty(),
                        vacancies = tds.getOrNull(6)?.text()?.trim().orEmpty(),
                        selected = cb.hasAttr("checked"),
                    )
                )
            }
        }

        val isOpen = offered.isNotEmpty() ||
            doc.selectFirst("input[value*=Adicionar], input[value*=Confirmar Matrícula]") != null
        val period = Regex("""20\d{2}\.[12]""").find(doc.text())?.value.orEmpty()
        val orientations = doc.select(".descricaoOperacao")
            .map { it.text().trim() }
            .filter { it.length >= 20 && !it.contains("trancamento", ignoreCase = true) }
            .distinct()
            .joinToString("\n\n")

        val primarySummary = detailLines.firstOrNull { line ->
            scheduleWindows.none { line.startsWith(it.title, ignoreCase = true) }
        }
        val msg = when {
            isOpen && offered.isNotEmpty() -> "Período de matrícula aberto! Selecione as turmas desejadas abaixo."
            !primarySummary.isNullOrBlank() -> primarySummary
            detailLines.isNotEmpty() -> detailLines.first()
            else -> "Não está no período oficial de matrículas on-line no momento."
        }
        return EnrollmentOnlineState(
            isOpen = isOpen,
            statusMessage = msg,
            periodLabel = period,
            offeredClasses = offered,
            orientationsSummary = orientations,
            detailLines = detailLines,
            scheduleWindows = scheduleWindows,
        )
    }

    fun parseCurriculumMatrix(doc: Document, fallbackCourse: String): CurriculumStructureReport {
        val items = mutableListOf<CurriculumComponentItem>()
        var currentSem = "Estrutura Curricular"
        doc.select("table.listagem tr, table.subFormulario tr, table.visualizacao tr").forEach { tr ->
            val header = tr.selectFirst("td.subFormulario, th.subFormulario")
            if (header != null && header.text().isNotBlank()) {
                currentSem = header.text().trim()
                return@forEach
            }
            val tds = tr.select("td")
            if (tds.size >= 2) {
                val first = tds[0].text().trim()
                val second = tds[1].text().trim()
                if (Regex("""^[A-Z]{2,5}\d{3,5}""").containsMatchIn(first) && second.isNotBlank()) {
                    items.add(
                        CurriculumComponentItem(
                            code = first,
                            name = second,
                            workload = tds.getOrNull(2)?.text()?.trim().orEmpty(),
                            semester = currentSem,
                            nature = tds.getOrNull(3)?.text()?.trim().orEmpty(),
                            status = tds.getOrNull(4)?.text()?.trim().orEmpty(),
                        )
                    )
                }
            }
        }
        val title = doc.selectFirst("table.visualizacao td")?.text()?.trim()?.takeIf { it.isNotBlank() } ?: fallbackCourse
        return CurriculumStructureReport(
            courseTitle = title,
            items = items,
        )
    }

    fun parseComplementaryActivities(doc: Document): ComplementaryActivitySummary {
        val entries = mutableListOf<ComplementaryActivityEntry>()
        var approvedHours = ""
        var currentGroup = ""
        var pendingSum = 0.0

        doc.select("table.listagem tbody tr, table.listagem tr").forEach { tr ->
            if (tr.parent()?.tagName().equals("thead", ignoreCase = true)) return@forEach
            val subForm = tr.selectFirst("td.subFormulario, th.subFormulario")
            if (subForm != null) {
                val g = subForm.text().trim()
                if (g.isNotBlank()) currentGroup = g
                return@forEach
            }
            val rowText = tr.text().trim()
            val rowLow = rowText.lowercase()
            if (tr.hasClass("caixaCinza") || "carga horária total aprovada" in rowLow || "carga horaria total aprovada" in rowLow) {
                val m = Regex("""(\d+(?:[.,]\d+)?\s*h?)""", RegexOption.IGNORE_CASE).find(rowText)
                if (m != null) approvedHours = m.groupValues[1].trim()
                return@forEach
            }
            // Ignora linha de cabeçalho (Data | Tipo | Observação / Descrição | CH | Status)
            val cells = tr.select("> th, > td").map { it.text().trim() }
            if (cells.size >= 5) {
                val col0 = cells[0]
                val col1 = cells[1]
                val col2 = cells[2]
                val col3 = cells[3]
                val col4 = cells[4]
                if (col0.equals("Data", true) && col1.equals("Tipo", true)) return@forEach
                if (col0.isBlank() && col1.isBlank() && col2.isBlank()) return@forEach
                if ("nenhum" in rowLow) return@forEach

                // Extrai ID da ação "Detalhar Anotação" / "Visualizar Registro" e verifica se há "Alterar"
                var entryId = ""
                var canViewDetail = false
                var canEdit = false
                tr.select("a[onclick]").forEach { a ->
                    val titleLow = (a.attr("title") + " " + a.text()).lowercase()
                    val call = JsfFormHelper.parseJsfcljs(a.attr("onclick"))
                    val idParam = call?.params?.get("id").orEmpty()
                    if (idParam.isNotBlank() && entryId.isBlank()) entryId = idParam
                    if ("detalh" in titleLow || "visualiz" in titleLow || call?.params?.keys?.any { "detalh" in it.lowercase() } == true) {
                        canViewDetail = true
                        if (idParam.isNotBlank()) entryId = idParam
                    }
                    if ("alter" in titleLow || "edit" in titleLow) {
                        canEdit = true
                    }
                }

                val certHref = tr.select("a[href]")
                    .map { it.attr("href").trim() }
                    .firstOrNull { href ->
                        href.isNotBlank() && !href.startsWith("#") && !href.startsWith("javascript:", ignoreCase = true)
                    }.orEmpty()

                val looksLikeDateFirst = Regex("""^\d{2}/\d{2}/\d{4}$""").matches(col0)
                val entry = if (looksLikeDateFirst) {
                    ComplementaryActivityEntry(
                        id = entryId,
                        date = col0,
                        category = col1,
                        groupLabel = currentGroup,
                        description = col2.ifBlank { col1 },
                        hours = col3.removeSuffix("h").removeSuffix("H").trim(),
                        status = col4,
                        certificateUrl = certHref,
                        canViewDetail = canViewDetail || entryId.isNotBlank(),
                        canEdit = canEdit,
                    )
                } else {
                    ComplementaryActivityEntry(
                        id = entryId,
                        description = col0,
                        category = col1,
                        groupLabel = currentGroup,
                        hours = col2.removeSuffix("h").removeSuffix("H").trim(),
                        status = col3,
                        date = col4,
                        certificateUrl = certHref,
                        canViewDetail = canViewDetail || entryId.isNotBlank(),
                        canEdit = canEdit,
                    )
                }
                val stLow = entry.status.lowercase()
                if ("submet" in stLow || "anális" in stLow || "analis" in stLow || "aguard" in stLow) {
                    entry.hours.replace(',', '.').toDoubleOrNull()?.let { pendingSum += it }
                }
                entries.add(entry)
            }
        }

        val canRegister = doc.select("a[onclick]").any {
            val t = it.text().lowercase()
            "cadastrar" in t || "novo registro" in t
        }
        val text = doc.selectFirst(".descricaoOperacao, #conteudo p")?.text()?.trim().orEmpty()
        val pendingStr = if (pendingSum > 0.0) {
            if (pendingSum % 1.0 == 0.0) "${pendingSum.toInt()}h" else String.format(Locale.ROOT, "%.1fh", pendingSum)
        } else ""

        return ComplementaryActivitySummary(
            approvedHours = approvedHours,
            pendingHours = pendingStr,
            canRegisterNew = canRegister,
            entries = entries.distinctBy { "${it.id}|${it.date}|${it.description}|${it.hours}" },
            infoMessage = text.take(280),
        )
    }

    fun parseComplementaryActivityFormSpec(doc: Document): ComplementaryActivityFormSpec {
        var registration = ""
        var studentName = ""
        var course = ""
        var curriculum = ""

        doc.select("table.formulario tr, table.visualizacao tr").forEach { tr ->
            val th = tr.selectFirst("th")?.text()?.trim().orEmpty().lowercase()
            val td = tr.selectFirst("td")?.text()?.trim().orEmpty()
            if (th.isBlank() || td.isBlank()) return@forEach
            when {
                "matrícula" in th || "matricula" in th -> if (registration.isBlank()) registration = td
                th.startsWith("nome") -> if (studentName.isBlank()) studentName = td
                th.startsWith("curso") -> if (course.isBlank()) course = td
                "currículo" in th || "curriculo" in th -> if (curriculum.isBlank()) curriculum = td
            }
        }

        val options = mutableListOf<ComplementaryActivityTypeOption>()
        val select = doc.selectFirst("select[name*=tipoAtividadeAutonoma], select[id*=tipoAtividadeAutonoma], form select")
        select?.select("option")?.forEach { opt ->
            val value = opt.attr("value").trim()
            val rawLabel = opt.text().trim()
            if (value.isBlank() || value == "0" || rawLabel.startsWith("--")) return@forEach

            val hoursMatch = Regex("""\(\s*(\d+(?:[.,]\d+)?\s*h)\s*\)\s*$""", RegexOption.IGNORE_CASE).find(rawLabel)
            val hoursLabel = hoursMatch?.groupValues?.get(1)?.replace(" ", "").orEmpty()
            val withoutHours = if (hoursMatch != null) rawLabel.removeRange(hoursMatch.range).trim() else rawLabel

            // Separa prefixo de componente (ex.: "ATIVIDADES COMPLEMENTARES - AC/GRUPO 2 - ...")
            val afterSlash = withoutHours.substringAfter("/", withoutHours).trim()
            val groupMatch = Regex("""^(GRUPO\s+\d+)\s*[-–:]\s*(.+)$""", RegexOption.IGNORE_CASE).find(afterSlash)
            val group = groupMatch?.groupValues?.get(1)?.uppercase(Locale.ROOT)
                ?: withoutHours.substringBefore("/", "Geral").trim().take(36)
            val title = groupMatch?.groupValues?.get(2)?.trim() ?: afterSlash

            options.add(
                ComplementaryActivityTypeOption(
                    value = value,
                    fullLabel = rawLabel,
                    group = group,
                    title = title,
                    hoursLabel = hoursLabel,
                )
            )
        }

        val instructions = doc.selectFirst(".descricaoOperacao")?.text()?.trim().orEmpty()
        return ComplementaryActivityFormSpec(
            studentRegistration = registration,
            studentName = studentName,
            course = course,
            curriculum = curriculum,
            instructions = instructions.take(420),
            typeOptions = options,
        )
    }

    fun parseComplementaryActivityDetail(doc: Document, entryId: String): ComplementaryActivityDetail {
        var typeLabel = ""
        var hours = ""
        var description = ""
        var status = ""
        var feedback = ""
        var certName = ""
        var hasCert = false
        val extras = LinkedHashMap<String, String>()

        doc.select("table.visualizacao tr, table.formulario tr").forEach { tr ->
            val th = tr.selectFirst("th")?.text()?.trim()?.removeSuffix(":")?.trim().orEmpty()
            val tdEl = tr.selectFirst("td") ?: return@forEach
            val td = tdEl.text().trim()
            if (th.isBlank()) return@forEach
            val thLow = th.lowercase()
            when {
                "tipo da atividade" in thLow -> typeLabel = td
                "carga horária" in thLow || "carga horaria" in thLow -> hours = td
                "observa" in thLow || "descri" in thLow -> description = td
                "status" in thLow || "situa" in thLow -> status = td
                "parecer" in thLow || "justificativa" in thLow || "motivo" in thLow -> feedback = td
                "comprovante" in thLow || "arquivo" in thLow -> {
                    val fileLink = tdEl.selectFirst("a[onclick], a[href]")
                    certName = fileLink?.text()?.trim()?.ifBlank { td } ?: td
                    hasCert = fileLink != null
                }
                td.isNotBlank() && "matrícula" !in thLow && "matricula" !in thLow && !thLow.startsWith("nome") -> {
                    extras[th] = td
                }
            }
        }

        return ComplementaryActivityDetail(
            id = entryId,
            typeLabel = typeLabel,
            hours = hours,
            description = description,
            status = status,
            feedback = feedback,
            certificateFileName = certName,
            hasCertificate = hasCert,
            extraFields = extras,
        )
    }

    fun parseInstitutionalEvaluationsList(
        doc: Document,
        isCompletedList: Boolean = false,
    ): List<InstitutionalEvaluationItem> {
        val items = mutableListOf<InstitutionalEvaluationItem>()
        val table = doc.selectFirst("table.formulario, table.listagem") ?: return emptyList()
        table.select("tbody tr").forEachIndexed { idx, tr ->
            val tds = tr.select("td")
            if (tds.size < 4) return@forEachIndexed
            val period = tds[0].text().trim()
            val title = tds[1].text().trim()
            if (title.isBlank() || "nenhum" in title.lowercase()) return@forEachIndexed

            // Na lista "Preencher" existem 6 colunas (Ano, Formulário, Perfil, EaD, Período, Ação);
            // na lista "Rever" existem 5 colunas (Ano, Formulário, EaD, Período, Ação).
            val hasProfileCol = tds.size >= 6
            val profile = if (hasProfileCol) tds[2].text().trim() else ""
            val eadText = if (hasProfileCol) tds[3].text().trim() else tds[2].text().trim()
            val responsePeriod = if (hasProfileCol) tds[4].text().trim() else tds[3].text().trim()

            val link = tr.selectFirst("a[onclick]")
            val call = JsfFormHelper.parseJsfcljs(link?.attr("onclick"))
            val id = call?.params?.get("id") ?: "eval_$idx"
            val actionKey = call?.params?.keys?.firstOrNull { it != "id" }.orEmpty()

            items.add(
                InstitutionalEvaluationItem(
                    id = id,
                    period = period,
                    title = title,
                    profile = profile,
                    isEad = eadText.equals("sim", ignoreCase = true),
                    responsePeriod = responsePeriod,
                    actionKey = actionKey,
                    isCompleted = isCompletedList,
                )
            )
        }
        return items
    }

    fun parseRuSipacBalance(saldoDoc: Document, gruDoc: Document?): RuCardBalanceReport {
        val fullText = saldoDoc.text().replace('\u00A0', ' ')
        val noCard = fullText.contains("não possui um cartão", ignoreCase = true) ||
            fullText.contains("nao possui um cartao", ignoreCase = true)

        val balanceMatch = Regex("""Saldo\s*(?:atual|do\s*cart[aã]o)?\s*:?\s*(R\$\s*[\d.,]+|\d+\s*(?:cr[eé]dito|refei[çc]))""", RegexOption.IGNORE_CASE)
            .find(fullText)
        val balanceLabel = balanceMatch?.groupValues?.getOrNull(1)?.trim().orEmpty()

        val transactions = mutableListOf<RuTransactionItem>()
        saldoDoc.select("table.listagem tbody tr").forEach { tr ->
            val tds = tr.select("td")
            if (tds.size >= 3) {
                val c0 = tds[0].text().trim()
                val c1 = tds[1].text().trim()
                val c2 = tds[2].text().trim()
                if (c0.isNotBlank() && "nenhum" !in c0.lowercase()) {
                    transactions.add(
                        RuTransactionItem(
                            date = c0,
                            operation = c1,
                            value = c2,
                            balanceAfter = tds.getOrNull(3)?.text()?.trim().orEmpty(),
                        )
                    )
                }
            }
        }

        val statusMessage = when {
            noCard -> "Você ainda não possui um cartão físico/SIPAC vinculado ao Restaurante Universitário. Use seu QR Code do RU UNIR abaixo."
            balanceLabel.isNotBlank() -> "Saldo disponível no cartão do RU: $balanceLabel"
            else -> "Consulta ao SIPAC concluída."
        }

        val gruText = gruDoc?.selectFirst(".descricaoOperacao, #conteudo .infoAltRem, #conteudo p")?.text()?.trim()
            ?.take(320)
            .orEmpty()
            .ifBlank { "A compensação da GRU acontece em até 72h após o pagamento." }

        return RuCardBalanceReport(
            hasCard = !noCard,
            balanceLabel = balanceLabel.ifBlank { if (noCard) "Sem cartão SIPAC" else "—" },
            statusMessage = statusMessage,
            transactions = transactions,
            gruInfoMessage = gruText,
        )
    }

    fun extractPlainTextFromHtml(htmlBytes: ByteArray): List<String> {
        val rawHtml = String(htmlBytes, Charsets.ISO_8859_1)
        return org.jsoup.Jsoup.parse(rawHtml).body()?.wholeText()
            ?.lines()
            ?.map { it.replace('\u00A0', ' ').trim() }
            ?.filter { it.isNotBlank() }
            .orEmpty()
    }

    fun isEvaluationAlreadyCompleted(doc: Document): Boolean {
        // Se o SIGAA abriu o formulário editável com perguntas (select/checkbox p_*), NÃO está finalizada!
        val hasEditableForm = doc.selectFirst("form#form div.aba") != null &&
            doc.selectFirst("select[name^=p_], input[type=checkbox][name^=p_]") != null
        if (hasEditableForm) return false

        val alertText = doc.select(".alert-danger, .alert, .erros, #painel-erros, ul.erros, .msg").text()
        val combined = "$alertText ${doc.body()?.text().orEmpty()}"
        val normalized = java.text.Normalizer.normalize(combined, java.text.Normalizer.Form.NFD)
            .replace(Regex("""\p{InCombiningDiacriticalMarks}+"""), "")
            .lowercase()
        val markers = listOf(
            "avaliacao institucional ja realizada",
            "avaliacao ja realizada",
            "ja foi realizada",
            "ja foi preenchida",
            "ja preenchida",
            "ja respondeu",
            "ja finalizada",
            "voce ja preencheu",
            "voce ja respondeu",
            "ja realizou esta avaliacao",
            "ja realizou a avaliacao",
        )
        return markers.any { it in normalized }
    }

    /**
     * Faz o parsing nativo completo de um questionário de Avaliação Institucional do SIGAA
     * (tanto editável `/sigaa/avaliacao/discente.jsf` quanto anterior somente-leitura `/sigaa/avaliacao/view_discente.jsf`).
     * Suporta matrizes por turma/docente (`table.turma` + `<select name="p_*_*">`),
     * perguntas individuais de escala (`<select name="p_*">`), perguntas de múltipla escolha
     * (`<input type="checkbox" name="p_*">`) e comentários opcionais (`#comentario`).
     */
    fun parseInstitutionalEvaluationForm(
        doc: Document,
        item: InstitutionalEvaluationItem,
        isReadOnly: Boolean,
    ): InstitutionalEvaluationFormDetail {
        if (!isReadOnly && isEvaluationAlreadyCompleted(doc)) {
            return InstitutionalEvaluationFormDetail(
                item = item.copy(isCompleted = true, canReview = false),
                isReadOnly = true,
                alreadyCompleted = true,
                bannerMessage = "Avaliação Institucional já realizada.",
            )
        }

        val form = doc.selectFirst("form#form")
            ?: doc.select("form").firstOrNull { it.selectFirst("div.aba, select[name^=p_]") != null }
            ?: doc.body()

        val formAction = form.attr("action").ifBlank { "/sigaa/avaliacao/discente.jsf" }
        val bannerMessage = doc.select(".descricaoOperacao, .infoAltRem, .alert")
            .map { it.text().replace("×", "").replace("Fechar", "", ignoreCase = true).trim() }
            .firstOrNull { it.length > 15 }
            .orEmpty()

        val dimensions = mutableListOf<EvaluationDimension>()
        val dimDivs = form.select("div.aba").filter { div ->
            div.id().startsWith("dim", ignoreCase = true) ||
                (!div.id().equals("comentario", ignoreCase = true) &&
                    div.selectFirst("select[name^=p_], input[type=checkbox][name^=p_]") != null)
        }

        dimDivs.forEachIndexed { dIdx, div ->
            val dimTitle = div.selectFirst("h3")?.text()?.replace('\u00A0', ' ')?.trim()
                ?.ifBlank { "Dimensão ${dIdx + 1}" } ?: "Dimensão ${dIdx + 1}"
            val subtitles = mutableListOf<String>()
            var currentColumns = emptyList<EvaluationClassColumn>()
            val allClassColumns = mutableListOf<EvaluationClassColumn>()
            val questions = mutableListOf<EvaluationQuestion>()

            div.select("table").forEach { tbl ->
                // 1. Subtítulo de grupo (linha amarela #FFFFE4)
                val headerRow = tbl.selectFirst("tr[style*=FFFFE4], tr[style*=ffffe4]")
                if (headerRow != null) {
                    val txt = headerRow.text().replace('\u00A0', ' ').trim()
                    if (txt.isNotBlank() && txt !in subtitles) subtitles.add(txt)
                    return@forEach
                }

                // 2. Cabeçalho de turmas/docentes (table.turma)
                if (tbl.hasClass("turma")) {
                    val cols = mutableListOf<EvaluationClassColumn>()
                    tbl.select("td").forEach { td ->
                        val a = td.selectFirst("a[title]") ?: return@forEach
                        val codeAndClass = a.text().replace('\u00A0', ' ').trim()
                        val teacherName = formatSigaaPersonName(a.attr("title"))
                        if (codeAndClass.isNotBlank()) {
                            cols.add(
                                EvaluationClassColumn(
                                    index = cols.size,
                                    codeAndClass = codeAndClass,
                                    teacherName = teacherName,
                                )
                            )
                        }
                    }
                    if (cols.isNotEmpty()) {
                        currentColumns = cols
                        if (allClassColumns.isEmpty()) allClassColumns.addAll(cols)
                    }
                    return@forEach
                }

                // 3. Tabela de múltipla escolha (checkboxes com name="p_*")
                val cbs = tbl.select("input[type=checkbox][name^=p_]")
                if (cbs.isNotEmpty()) {
                    val fieldName = cbs.first()!!.attr("name")
                    val promptRow = tbl.select("tr").firstOrNull { it.selectFirst("input[type=checkbox]") == null && it.text().isNotBlank() }
                    val rawPrompt = promptRow?.text()?.replace('\u00A0', ' ')?.trim().orEmpty()
                    val numMatch = Regex("""^(\d+(?:\.\d+)*\.?)\s+(.*)$""").find(rawPrompt)
                    val qNum = numMatch?.groupValues?.get(1).orEmpty()
                    val qText = numMatch?.groupValues?.get(2)?.trim().orEmpty().ifBlank { rawPrompt }

                    val options = mutableListOf<EvaluationScaleOption>()
                    val selectedVals = mutableListOf<String>()
                    tbl.select("tr").forEach { tr ->
                        val cb = tr.selectFirst("input[type=checkbox][name=$fieldName]") ?: return@forEach
                        val valAttr = cb.attr("value").trim()
                        val tds = tr.select("td")
                        val label = tds.drop(1).joinToString(" ") { it.text().replace('\u00A0', ' ').trim() }.trim()
                        val textInput = tr.selectFirst("input[type=text][name]")
                        val textName = textInput?.attr("name")?.trim().orEmpty()
                        val textVal = textInput?.attr("value")?.trim().orEmpty()
                        val textMax = textInput?.attr("maxlength")?.toIntOrNull()?.coerceIn(20, 600) ?: 60
                        if (valAttr.isNotBlank() && label.isNotBlank()) {
                            options.add(
                                EvaluationScaleOption(
                                    value = valAttr,
                                    label = label,
                                    textFieldName = textName,
                                    textFieldValue = textVal,
                                    textFieldMaxLength = textMax,
                                )
                            )
                            if (cb.hasAttr("checked")) selectedVals.add(valAttr)
                        }
                    }
                    if (options.isNotEmpty()) {
                        questions.add(
                            EvaluationQuestion(
                                number = qNum,
                                text = qText.ifBlank { "Selecione as opções aplicáveis" },
                                isMultipleChoice = true,
                                options = options,
                                multiFieldName = fieldName,
                                selectedMultiValues = selectedVals,
                            )
                        )
                    }
                    return@forEach
                }

                // 4. Tabela de perguntas de escala (<select name="p_*">) — individual ou matriz por turma
                tbl.select("tr.pergunta").forEach { tr ->
                    val selects = tr.select("select[name]")
                    if (selects.isEmpty()) return@forEach
                    val rawPrompt = tr.selectFirst("td")?.text()?.replace('\u00A0', ' ')?.trim().orEmpty()
                    if (rawPrompt.isBlank()) return@forEach
                    val numMatch = Regex("""^(\d+(?:\.\d+)*\.?)\s+(.*)$""").find(rawPrompt)
                    val qNum = numMatch?.groupValues?.get(1).orEmpty()
                    val qText = numMatch?.groupValues?.get(2)?.trim().orEmpty().ifBlank { rawPrompt }

                    val firstSel = selects.first()!!
                    val scaleOptions = firstSel.select("option")
                        .map { opt ->
                            EvaluationScaleOption(
                                value = opt.attr("value").trim(),
                                label = opt.text().replace('\u00A0', ' ').trim(),
                            )
                        }
                        .filter { it.value.isNotBlank() && it.label.isNotBlank() }

                    val fields = selects.mapIndexed { sIdx, sel ->
                        val col = if (selects.size > 1) currentColumns.getOrNull(sIdx) else null
                        val selectedOpt = sel.selectFirst("option[selected]")?.attr("value")?.trim().orEmpty()
                        EvaluationQuestionField(
                            fieldName = sel.attr("name"),
                            columnLabel = col?.codeAndClass.orEmpty(),
                            teacherName = col?.teacherName.orEmpty(),
                            selectedValue = selectedOpt,
                        )
                    }
                    questions.add(
                        EvaluationQuestion(
                            number = qNum,
                            text = qText,
                            isMultipleChoice = false,
                            options = scaleOptions,
                            fields = fields,
                        )
                    )
                }
            }

            if (questions.isNotEmpty()) {
                dimensions.add(
                    EvaluationDimension(
                        id = div.id().ifBlank { "dim_$dIdx" },
                        title = dimTitle,
                        subtitle = subtitles.joinToString("\n"),
                        classColumns = allClassColumns,
                        questions = questions,
                    )
                )
            }
        }

        // 5. Comentários opcionais (`#comentario`)
        val commentFields = mutableListOf<EvaluationCommentField>()
        val commentDiv = form.selectFirst("div#comentario") ?: form
        commentDiv.select("textarea[name]").forEachIndexed { idx, ta ->
            val name = ta.attr("name").trim()
            if (name.isBlank()) return@forEachIndexed
            val parentTd = ta.parents().firstOrNull { it.tagName().equals("td", ignoreCase = true) }
            val rawLabel = parentTd?.ownText()?.replace('\u00A0', ' ')?.trim()
                ?.ifBlank {
                    parentTd.selectFirst("label, h5, strong, b")?.text()?.trim().orEmpty()
                }
                .orEmpty()
                .ifBlank {
                    if (name.startsWith("obs_")) "Comentário sobre disciplina ${idx + 1}"
                    else "Comentários Gerais (Opcional)"
                }
            commentFields.add(
                EvaluationCommentField(
                    fieldName = name,
                    label = formatSigaaPersonName(rawLabel).ifBlank { rawLabel },
                    value = ta.text().trim(),
                )
            )
        }

        val saveLink = form.select("a[onclick]").firstOrNull { a ->
            a.text().trim().equals("Salvar", ignoreCase = true)
        }
        val finalizeLink = form.select("a[onclick]").firstOrNull { a ->
            a.text().trim().equals("Finalizar", ignoreCase = true)
        }
        val saveKey = JsfFormHelper.parseJsfcljs(saveLink?.attr("onclick"))?.params?.keys?.firstOrNull()
        val finalizeKey = JsfFormHelper.parseJsfcljs(finalizeLink?.attr("onclick"))?.params?.keys?.firstOrNull()

        val detectedReadOnly = isReadOnly ||
            (saveKey == null && finalizeKey == null) ||
            form.select("select[name]").let { it.isNotEmpty() && it.all { s -> s.hasAttr("disabled") } }

        return InstitutionalEvaluationFormDetail(
            item = item,
            formAction = formAction,
            isReadOnly = detectedReadOnly,
            bannerMessage = bannerMessage,
            dimensions = dimensions,
            commentFields = commentFields,
            saveActionKey = saveKey,
            finalizeActionKey = finalizeKey,
        )
    }

    /**
     * Interpreta a página de responder/visualizar um Questionário da Turma Virtual do SIGAA.
     * Suporta perguntas objetivas (radio), múltipla escolha (checkbox), numéricas e dissertativas.
     */
    fun parseQuizDetail(doc: Document, quizId: String, fallbackTitle: String): CourseQuizDetail {
        val form = doc.selectFirst("#scroll-wrapper form[id*=form], #scroll-wrapper form[action*=questionario], form[id*=formQuestionario], form[id*=form]")
            ?: doc.selectFirst("#scroll-wrapper form")
        val title = doc.selectFirst("#scroll-wrapper h3, #scroll-wrapper h4, #scroll-wrapper .titulo")?.text()?.trim()
            ?.takeIf { it.isNotBlank() } ?: fallbackTitle
        val description = doc.selectFirst("#scroll-wrapper .descricaoOperacao, #scroll-wrapper .descricao")?.text()?.trim().orEmpty()
        val feedbackBanner = doc.select(".info li, .erros li, #painel-erros li, .warning li")
            .joinToString(" ") { it.text().trim() }.trim()

        val fullTextLower = doc.text().lowercase()
        val alreadySubmitted = "já respondeu" in fullTextLower ||
            "ja respondeu" in fullTextLower ||
            "questionário finalizado" in fullTextLower ||
            "questionario finalizado" in fullTextLower ||
            "respostas enviadas" in fullTextLower

        val deadline = Regex("""(?:Prazo|Fim|Encerramento)[:\s]+(\d{2}/\d{2}/\d{4}(?:\s+\d{2}:\d{2})?)""", RegexOption.IGNORE_CASE)
            .find(doc.text())?.groupValues?.getOrNull(1).orEmpty()
        val attemptsInfo = Regex("""(?:Tentativas?|Restantes?)[:\s]+([^\n•|]{1,40})""", RegexOption.IGNORE_CASE)
            .find(doc.text())?.groupValues?.getOrNull(1)?.trim().orEmpty()

        val questions = mutableListOf<QuizQuestion>()
        if (form != null) {
            val seenFields = LinkedHashSet<String>()
            var qIndex = 1

            // 1) Agrupa inputs radio por name
            val radiosByName = LinkedHashMap<String, MutableList<org.jsoup.nodes.Element>>()
            form.select("input[type=radio][name]").forEach { inp ->
                val name = inp.attr("name").trim()
                if (name.isNotBlank()) {
                    radiosByName.computeIfAbsent(name) { mutableListOf() }.add(inp)
                }
            }
            radiosByName.forEach { (fieldName, inputs) ->
                seenFields.add(fieldName)
                val container = inputs.first().parents().firstOrNull { p ->
                    p.tagName() in setOf("fieldset", "tr", "div") && p.text().trim().length > 12
                }
                val prompt = container?.selectFirst("legend, th, .pergunta, .enunciado, strong, b, p")?.text()?.trim()
                    ?.takeIf { it.isNotBlank() }
                    ?: "Questão $qIndex"
                val options = inputs.mapIndexed { idx, inp ->
                    val id = inp.attr("id")
                    val lbl = (if (id.isNotBlank()) form.selectFirst("label[for=$id]")?.text()?.trim() else null)
                        ?: inp.parent()?.text()?.trim()?.takeIf { it.isNotBlank() }
                        ?: inp.attr("value").ifBlank { "Opção ${idx + 1}" }
                    QuizOption(
                        fieldName = fieldName,
                        value = inp.attr("value"),
                        label = lbl,
                        isSelected = inp.hasAttr("checked"),
                    )
                }
                questions.add(
                    QuizQuestion(
                        index = qIndex++,
                        prompt = prompt,
                        type = QuizQuestionType.SINGLE_CHOICE,
                        fieldName = fieldName,
                        options = options,
                    )
                )
            }

            // 2) Agrupa checkboxes por name
            val checksByName = LinkedHashMap<String, MutableList<org.jsoup.nodes.Element>>()
            form.select("input[type=checkbox][name]").forEach { inp ->
                val name = inp.attr("name").trim()
                if (name.isNotBlank() && name !in seenFields) {
                    checksByName.computeIfAbsent(name) { mutableListOf() }.add(inp)
                }
            }
            checksByName.forEach { (fieldName, inputs) ->
                seenFields.add(fieldName)
                val container = inputs.first().parents().firstOrNull { p ->
                    p.tagName() in setOf("fieldset", "tr", "div") && p.text().trim().length > 12
                }
                val prompt = container?.selectFirst("legend, th, .pergunta, .enunciado, strong, b, p")?.text()?.trim()
                    ?.takeIf { it.isNotBlank() }
                    ?: "Questão $qIndex"
                val options = inputs.mapIndexed { idx, inp ->
                    val id = inp.attr("id")
                    val lbl = (if (id.isNotBlank()) form.selectFirst("label[for=$id]")?.text()?.trim() else null)
                        ?: inp.parent()?.text()?.trim()?.takeIf { it.isNotBlank() }
                        ?: inp.attr("value").ifBlank { "Opção ${idx + 1}" }
                    QuizOption(
                        fieldName = fieldName,
                        value = inp.attr("value").ifBlank { "on" },
                        label = lbl,
                        isSelected = inp.hasAttr("checked"),
                    )
                }
                questions.add(
                    QuizQuestion(
                        index = qIndex++,
                        prompt = prompt,
                        type = QuizQuestionType.MULTIPLE_CHOICE,
                        fieldName = fieldName,
                        options = options,
                    )
                )
            }

            // 3) Dissertativas (textarea)
            form.select("textarea[name]").forEach { ta ->
                val fieldName = ta.attr("name").trim()
                if (fieldName.isBlank() || fieldName in seenFields) return@forEach
                seenFields.add(fieldName)
                val container = ta.parents().firstOrNull { p -> p.tagName() in setOf("fieldset", "tr", "div") && p.text().trim().length > 8 }
                val prompt = container?.selectFirst("legend, th, .pergunta, .enunciado, label, strong, p")?.text()?.trim()
                    ?.takeIf { it.isNotBlank() }
                    ?: "Questão dissertativa $qIndex"
                questions.add(
                    QuizQuestion(
                        index = qIndex++,
                        prompt = prompt,
                        type = QuizQuestionType.ESSAY,
                        fieldName = fieldName,
                        currentTextValue = ta.text().trim(),
                    )
                )
            }

            // 4) Numéricas / resposta curta (input[type=text|number])
            form.select("input[type=text][name], input[type=number][name]").forEach { inp ->
                val fieldName = inp.attr("name").trim()
                if (fieldName.isBlank() || fieldName in seenFields || "busca" in fieldName.lowercase()) return@forEach
                seenFields.add(fieldName)
                val container = inp.parents().firstOrNull { p -> p.tagName() in setOf("fieldset", "tr", "div") && p.text().trim().length > 6 }
                val prompt = container?.selectFirst("legend, th, .pergunta, .enunciado, label, strong")?.text()?.trim()
                    ?.takeIf { it.isNotBlank() }
                    ?: "Questão numérica $qIndex"
                questions.add(
                    QuizQuestion(
                        index = qIndex++,
                        prompt = prompt,
                        type = QuizQuestionType.NUMERIC,
                        fieldName = fieldName,
                        currentTextValue = inp.attr("value").trim(),
                    )
                )
            }
        }

        val submitBtn = form?.select("input[type=submit]")?.firstOrNull { btn ->
            val v = btn.attr("value").lowercase()
            "enviar" in v || "finalizar" in v || "responder" in v || "salvar" in v || "confirmar" in v
        } ?: form?.selectFirst("input[type=submit]")

        val hidden = form?.let { JsfFormHelper.extractHiddenInputs(it) }.orEmpty()
        val canSubmit = !alreadySubmitted && form != null && questions.isNotEmpty() && submitBtn != null

        return CourseQuizDetail(
            quizId = quizId,
            title = title,
            description = description,
            deadline = deadline,
            attemptsInfo = attemptsInfo,
            canSubmit = canSubmit,
            alreadySubmitted = alreadySubmitted,
            feedbackSummary = feedbackBanner,
            formAction = form?.attr("action").orEmpty(),
            submitFieldName = submitBtn?.attr("name").orEmpty(),
            submitFieldValue = submitBtn?.attr("value").orEmpty(),
            hiddenFields = hidden,
            questions = questions,
        )
    }
}


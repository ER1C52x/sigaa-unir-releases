package br.unir.sigaa.sdk

import br.unir.sigaa.sdk.internal.SigaaHtmlParser
import org.jsoup.Jsoup
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

/**
 * Testes unitários 100% offline com fixtures HTML anonimizadas garantindo integridade
 * de todos os parsers do SIGAA UNIR sem depender de rede ou credenciais.
 */
class SigaaHtmlParserUnitTest {

    @Test
    fun `parseStudentProfile detects verFoto photoUrl and ignores avatar_no_picture`() {
        val htmlWithPhoto = """
            <html><body>
              <div id="painel-usuario">
                <div class="painel-usuario-identificacao">
                  <div>Olá, <span>ALUNO TESTE</span></div>
                  <div>Engenharia de Software</div>
                  <div class="matricula"><small>Semestre atual: <span>2026.2</span></small></div>
                </div>
                <a id="fotoUsuario"><img src="/shared/verFoto?idFoto=9999&amp;key=abc123def456"/></a>
                <ul id="detalhes-usuario">
                  <li><table><tr><td class="detalhes-usuario-matricula"><small>20260001</small></td></tr>
                  <tr><td class="detalhes-usuario-nome">ALUNO TESTE</td></tr></table></li>
                  <ul class="detalhes-usuario-indices"><li>IEPL: 0.95</li><li>IEA: 8.10</li></ul>
                  <div class="progress-bar">72%</div>
                </ul>
              </div>
            </body></html>
        """.trimIndent()
        val profile = SigaaHtmlParser.parseStudentProfile(Jsoup.parse(htmlWithPhoto), "https://sigaa.unir.br")
        assertEquals("ALUNO TESTE", profile.name)
        assertEquals("20260001", profile.registration)
        assertEquals("https://sigaa.unir.br/shared/verFoto?idFoto=9999&key=abc123def456", profile.photoUrl)
        assertEquals(72, profile.completionPercent)
        assertEquals("0.95", profile.indices["IEPL"])

        val htmlNoPhoto = """<html><body><div id="painel-usuario"><img src="/shared/beta/img/avatar_no_picture.gif"/></div></body></html>"""
        val profileNoPhoto = SigaaHtmlParser.parseStudentProfile(Jsoup.parse(htmlNoPhoto), "https://sigaa.unir.br")
        assertNull(profileNoPhoto.photoUrl)
    }

    @Test
    fun `parseGradesReport parses multiple semesters cleanly`() {
        val html = """
            <html><body>
              <div id="relatorio-cabecalho"><span class="dataAtual">Emitido em 27/12/2026</span></div>
              <table id="identificacao"><tr><th>Aluno(a):</th><td>TESTE - 123</td></tr><tr><th>Curso:</th><td>AGRONOMIA</td></tr></table>
              <table class="tabelaRelatorio">
                <caption>2026.2</caption>
                <tbody>
                  <tr>
                    <td>DAA01</td><td>SOLOS</td><td>8,0</td><td>9,0</td><td></td><td></td><td>8,5</td><td>2</td><td>APROVADO</td>
                  </tr>
                </tbody>
              </table>
            </body></html>
        """.trimIndent()
        val report = SigaaHtmlParser.parseGradesReport(Jsoup.parse(html))
        assertEquals(1, report.semesters.size)
        assertEquals("2026.2", report.semesters[0].period)
        assertEquals("8,5", report.semesters[0].entries[0].result)
        assertEquals(2, report.semesters[0].entries[0].absences)
        assertEquals("APROVADO", report.semesters[0].entries[0].status)
    }

    @Test
    fun `parseAttendance extracts daily records, extra classes and summary metrics`() {
        val html = """
            <html><body><div id="scroll-wrapper">
              <div class="descricaoOperacao">Mínimo 75%</div>
              <table class="listing"><tbody>
                <tr><td>17/08/2026</td><td>Presente</td></tr>
                <tr><td title="Aula extra adicional" style="color:darkblue;">28/09/2026</td><td>Presente</td></tr>
                <tr><td>19/10/2026</td><td>4 Falta(s)</td></tr>
              </tbody></table>
              <div class="botoes-show">
                <b>Presenças Registradas:</b> 94
                <b>Número de Aulas com Registro de Frequência:</b> 98
                <b>Porcentagem de Frequência em relação as Aulas com Registro de Frequência:</b> 97%
                <b>Número de Aulas definidas pela CH do Componente:</b> 96
                <b>Porcentagem de Frequência em relação a CH:</b> 97%
              </div>
            </div></body></html>
        """.trimIndent()
        val att = SigaaHtmlParser.parseAttendance(Jsoup.parse(html))
        assertEquals(3, att.records.size)
        assertTrue(att.records[1].isExtraClass)
        assertEquals(4, att.records[2].absences)
        assertEquals(94, att.registeredPresences)
        assertEquals(97, att.percentByWorkload)
    }

    @Test
    fun `parseMailboxList and parseAcademicCalendarDetail and parseStudentBonds work offline`() {
        val mailboxHtml = """
            <html><body><table class="rich-table"><tbody>
              <tr style="font-weight:bold;">
                <td><input type="checkbox"/></td>
                <td><a onclick="jsfcljs(document.getElementById('form'),{'form:ler':'form:ler','id':'42'},'');">Aviso Coordenação</a></td>
                <td>COORDENACAO</td><td></td><td>09/12/2026 14:27</td>
              </tr>
            </tbody></table></body></html>
        """.trimIndent()
        val msgs = SigaaHtmlParser.parseMailboxList(Jsoup.parse(mailboxHtml))
        assertEquals(1, msgs.size)
        assertEquals("Aviso Coordenação", msgs[0].subject)
        assertTrue(msgs[0].isUnread)

        val calHtml = """
            <html><body><table class="visualizacao">
              <tr><th>Ano/Semestre:</th><td>2027/1</td></tr>
              <tr><th>Vigente:</th><td>Sim</td></tr>
              <tr><th colspan="2">Datas Gerais</th></tr>
              <tr><th>Período Letivo:</th><td>De 08/03/2027 até 28/07/2027</td></tr>
            </table></body></html>
        """.trimIndent()
        val cal = SigaaHtmlParser.parseAcademicCalendarDetail(Jsoup.parse(calHtml))
        assertEquals("2027/1", cal.periodLabel)
        assertTrue(cal.isCurrent)
        assertEquals(1, cal.events.size)

        val bondsHtml = """
            <html><body>
              <a href="/sigaa/escolhaVinculo.do?dispatch=escolher&amp;vinculo=1">Discente</a>
              <a href="/sigaa/escolhaVinculo.do?dispatch=escolher&amp;vinculo=1">20241012376</a>
              <a href="/sigaa/escolhaVinculo.do?dispatch=escolher&amp;vinculo=1">AGRONOMIA</a>
            </body></html>
        """.trimIndent()
        val bonds = SigaaHtmlParser.parseStudentBonds(Jsoup.parse(bondsHtml))
        assertEquals(1, bonds.size)
        assertEquals("Discente", bonds[0].type)
        assertEquals("20241012376", bonds[0].identifier)
    }

    @Test
    fun `SigaaScheduleDecoder decodes multi-day and multi-shift schedules`() {
        val course = CourseSummary(
            code = "DAA10047",
            name = "IRRIGAÇÃO E DRENAGEM",
            period = "2026.2",
            schedule = "3T12 5T34 (05/08/2026 - 16/12/2026)",
            frontEndIdTurma = "ABC",
        )
        val slots = SigaaScheduleDecoder.decodeCourse(course)
        assertEquals(2, slots.size)
        assertEquals("Ter", slots[0].dayName)
        assertEquals("13:30 – 15:10", slots[0].timeRange)
        assertEquals("Qui", slots[1].dayName)
        assertEquals("15:20 – 17:00", slots[1].timeRange)
    }

    @Test
    fun `isEvaluationAlreadyCompleted detects SIGAA already-answered alert and marks form alreadyCompleted`() {
        val html = """
            <html><body>
              <div class="alert alert-danger">
                <strong>Ops!</strong>
                <ul><li>Avaliação Institucional já realizada.</li></ul>
              </div>
              <table class="formulario">
                <tbody>
                  <tr>
                    <td>2026.2</td>
                    <td>AVALIAÇÃO DO PROFESSOR PELO ALUNO</td>
                    <td>DISCENTE DE GRADUAÇÃO</td>
                    <td>Não</td>
                    <td>17/12/2026 a 31/01/2027</td>
                    <td><a href="#">Preencher</a></td>
                  </tr>
                </tbody>
              </table>
            </body></html>
        """.trimIndent()
        val doc = Jsoup.parse(html)
        assertTrue(SigaaHtmlParser.isEvaluationAlreadyCompleted(doc))

        val item = InstitutionalEvaluationItem(
            id = "999",
            period = "2026.2",
            title = "AVALIAÇÃO DO PROFESSOR PELO ALUNO",
            responsePeriod = "17/12/2026 a 31/01/2027",
            isCompleted = false,
        )
        val parsed = SigaaHtmlParser.parseInstitutionalEvaluationForm(doc, item, isReadOnly = false)
        assertTrue(parsed.alreadyCompleted)
        assertTrue(parsed.isReadOnly)
        assertTrue(parsed.item.isCompleted)
        assertFalse(parsed.item.canReview)
    }

    @Test
    fun `parseQuizDetail extracts single choice, multiple choice and essay questions accurately`() {
        val html = """
            <html><body>
              <div id="scroll-wrapper">
                <h3>Questionário Unidade 1</h3>
                <form id="formQuestionario" action="/sigaa/ava/QuestionarioTurma/responder.jsf">
                  <input type="hidden" name="javax.faces.ViewState" value="j_id42" />
                  <fieldset>
                    <legend>Qual é o pH neutro da água?</legend>
                    <input type="radio" id="r1" name="form:q1" value="A" /><label for="r1">5.0</label>
                    <input type="radio" id="r2" name="form:q1" value="B" checked /><label for="r2">7.0</label>
                  </fieldset>
                  <fieldset>
                    <legend>Marque os macronutrientes primários:</legend>
                    <input type="checkbox" id="c1" name="form:q2" value="N" checked /><label for="c1">Nitrogênio</label>
                    <input type="checkbox" id="c2" name="form:q2" value="P" /><label for="c2">Fósforo</label>
                  </fieldset>
                  <fieldset>
                    <legend>Explique a importância da calagem:</legend>
                    <textarea name="form:q3">Corrige a acidez do solo.</textarea>
                  </fieldset>
                  <input type="submit" name="form:btnEnviar" value="Enviar Respostas" />
                </form>
              </div>
            </body></html>
        """.trimIndent()
        val detail = SigaaHtmlParser.parseQuizDetail(Jsoup.parse(html), "q99", "Fallback")
        assertEquals("Questionário Unidade 1", detail.title)
        assertTrue(detail.canSubmit)
        assertFalse(detail.alreadySubmitted)
        assertEquals(3, detail.questions.size)
        assertEquals(QuizQuestionType.SINGLE_CHOICE, detail.questions[0].type)
        assertEquals(2, detail.questions[0].options.size)
        assertTrue(detail.questions[0].options[1].isSelected)
        assertEquals(QuizQuestionType.MULTIPLE_CHOICE, detail.questions[1].type)
        assertEquals(QuizQuestionType.ESSAY, detail.questions[2].type)
        assertEquals("Corrige a acidez do solo.", detail.questions[2].currentTextValue)
        assertEquals("form:btnEnviar", detail.submitFieldName)
    }

    @Test
    fun `parseComplementaryActivities extracts th data rows and approved hours from caixaCinza`() {
        val html = """
            <html><body>
              <form name="form" action="/sigaa/graduacao/registro_atividade_autonoma/lista.jsf">
                <table class="listagem">
                  <thead>
                    <tr>
                      <th>Data</th>
                      <th>Tipo</th>
                      <th>Observação / Descrição</th>
                      <th>CH</th>
                      <th>Status</th>
                      <th></th>
                    </tr>
                  </thead>
                  <tbody>
                    <tr class="linhaPar">
                      <th>03/03/2025</th>
                      <th>GRUPO 2 - CURSOS E EVENTOS</th>
                      <th>Curso EAD de Fitopatologia 1 feito pela BookPlay (80h)</th>
                      <th>20.0h</th>
                      <th>ACEITO</th>
                      <th><a href="#">Visualizar</a></th>
                    </tr>
                    <tr class="caixaCinza">
                      <td colspan="6">Carga Horária Total Aprovada: 20.0h</td>
                    </tr>
                  </tbody>
                </table>
              </form>
            </body></html>
        """.trimIndent()
        val summary = SigaaHtmlParser.parseComplementaryActivities(Jsoup.parse(html))
        assertEquals(1, summary.entries.size)
        val entry = summary.entries.first()
        assertEquals("03/03/2025", entry.date)
        assertEquals("GRUPO 2 - CURSOS E EVENTOS", entry.category)
        assertEquals("Curso EAD de Fitopatologia 1 feito pela BookPlay (80h)", entry.description)
        assertEquals("20.0", entry.hours)
        assertEquals("ACEITO", entry.status)
        assertEquals("20.0h", summary.approvedHours)
    }

    @Test
    fun `parseInstitutionalEvaluationForm extracts conditional text field on checkbox options`() {
        val html = """
            <html><body>
              <form id="form" action="/sigaa/avaliacao/formulario.jsf">
                <input type="hidden" name="javax.faces.ViewState" value="vs1" />
                <div id="dim1" class="aba">
                  <h3>Dimensão 1 - Infraestrutura</h3>
                  <table class="formulario">
                    <tr class="pergunta">
                      <td colspan="2">1. Você utiliza o laboratório de informática?</td>
                    </tr>
                    <tr class="pergunta">
                      <td><input type="checkbox" name="p_14986" value="8172918" /></td>
                      <td>a) Não</td>
                    </tr>
                    <tr class="pergunta">
                      <td><input type="checkbox" name="p_14986" value="8172919" checked /></td>
                      <td>b) Sim. Qual? <input type="text" name="c_14986" maxlength="60" size="30" value="Lab 2" /></td>
                    </tr>
                  </table>
                </div>
                <input type="submit" name="form:finalizar" value="Finalizar" />
              </form>
            </body></html>
        """.trimIndent()
        val item = InstitutionalEvaluationItem(
            id = "2eta",
            period = "2026.2",
            title = "AVALIAÇÃO INSTITUCIONAL DISCENTE - 2 ETA",
            responsePeriod = "17/12/2026 a 31/01/2027",
            isCompleted = false,
        )
        val parsed = SigaaHtmlParser.parseInstitutionalEvaluationForm(Jsoup.parse(html), item, isReadOnly = false)
        assertEquals(1, parsed.dimensions.size)
        val question = parsed.dimensions.first().questions.first()
        assertTrue(question.isMultipleChoice)
        assertEquals(2, question.options.size)
        val simOption = question.options[1]
        assertEquals("c_14986", simOption.textFieldName)
        assertEquals("Lab 2", simOption.textFieldValue)
        assertEquals(60, simOption.textFieldMaxLength)
        assertFalse(parsed.alreadyCompleted)
        assertFalse(SigaaHtmlParser.isEvaluationAlreadyCompleted(Jsoup.parse(html)))
    }
}


package br.unir.sigaa.sdk

import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * Intervalo de datas letivas extraído do horário oficial da turma em `turmas.jsf`
 * (ex.: `(01/02/2027 - 06/02/2027)`).
 */
data class CourseDateBounds(
    val startDate: LocalDate,
    val endDate: LocalDate,
    val startDateFormatted: String,
    val endDateFormatted: String,
)

/**
 * Decodificador nativo dos códigos de horário do SIGAA (ex.: "3T12 5T34", "234567M12345", "24N12").
 *
 * Convenção SIGAA/UFRN/UNIR:
 * - Dias: 2=Segunda, 3=Terça, 4=Quarta, 5=Quinta, 6=Sexta, 7=Sábado
 * - Turnos: M=Manhã, T=Tarde, N=Noite
 * - Horários: 1..6 (Manhã/Tarde), 1..4 (Noite)
 * - Datas letivas por segmento: `(dd/MM/yyyy - dd/MM/yyyy)`
 */
object SigaaScheduleDecoder {

    private val blockRegex = Regex("""([2-7]+)([MTN])([1-6]+)""")
    private val dateRangeRegex = Regex("""\(\s*(\d{2}/\d{2}/\d{4})\s*-\s*(\d{2}/\d{2}/\d{4})\s*\)""")
    private val brDateFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")

    private val dayNames = mapOf(
        2 to "Seg",
        3 to "Ter",
        4 to "Qua",
        5 to "Qui",
        6 to "Sex",
        7 to "Sáb",
    )

    private val morningTimes = mapOf(
        1 to ("07:30" to "08:20"),
        2 to ("08:20" to "09:10"),
        3 to ("09:20" to "10:10"),
        4 to ("10:10" to "11:00"),
        5 to ("11:10" to "12:00"),
        6 to ("12:00" to "12:50"),
    )

    private val afternoonTimes = mapOf(
        1 to ("13:30" to "14:20"),
        2 to ("14:20" to "15:10"),
        3 to ("15:20" to "16:10"),
        4 to ("16:10" to "17:00"),
        5 to ("17:10" to "18:00"),
        6 to ("18:00" to "18:50"),
    )

    private val nightTimes = mapOf(
        1 to ("19:00" to "19:50"),
        2 to ("19:50" to "20:40"),
        3 to ("20:50" to "21:40"),
        4 to ("21:40" to "22:30"),
    )

    private fun parseBrDate(raw: String): LocalDate? =
        runCatching { LocalDate.parse(raw.trim(), brDateFmt) }.getOrNull()

    /**
     * Extrai a menor data de início e a maior data de término presentes em `schedule`
     * (suporta múltiplos segmentos como turmas de férias com 2 semanas distintas).
     */
    fun extractDateBounds(schedule: String): CourseDateBounds? {
        if (schedule.isBlank()) return null
        val ranges = dateRangeRegex.findAll(schedule).mapNotNull { m ->
            val start = parseBrDate(m.groupValues[1]) ?: return@mapNotNull null
            val end = parseBrDate(m.groupValues[2]) ?: return@mapNotNull null
            start to end
        }.toList()
        if (ranges.isEmpty()) return null
        val minStart = ranges.minOf { it.first }
        val maxEnd = ranges.maxOf { it.second }
        return CourseDateBounds(
            startDate = minStart,
            endDate = maxEnd,
            startDateFormatted = minStart.format(brDateFmt),
            endDateFormatted = maxEnd.format(brDateFmt),
        )
    }

    /**
     * Retorna `true` se a turma possui datas letivas no horário e a data de início ainda está no futuro
     * (ex.: turmas de férias listadas no SIGAA semanas antes das aulas começarem).
     */
    fun isCourseNotStartedYet(schedule: String, today: LocalDate = LocalDate.now()): Boolean {
        val bounds = extractDateBounds(schedule) ?: return false
        return today.isBefore(bounds.startDate)
    }

    /**
     * Retorna `true` se a turma possui datas letivas no horário e o período já encerrou.
     */
    fun hasCourseEnded(schedule: String, today: LocalDate = LocalDate.now()): Boolean {
        val bounds = extractDateBounds(schedule) ?: return false
        return today.isAfter(bounds.endDate)
    }

    /**
     * Retorna `true` se a turma está em andamento na data informada (ou não possui datas no horário).
     */
    fun isCourseActiveOn(schedule: String, today: LocalDate = LocalDate.now()): Boolean {
        val bounds = extractDateBounds(schedule) ?: return true
        return !today.isBefore(bounds.startDate) && !today.isAfter(bounds.endDate)
    }

    /**
     * Retorna `true` se a disciplina está marcada como atual no SIGAA E suas aulas já iniciaram e não encerraram.
     */
    fun isCourseOngoingNow(course: CourseSummary, today: LocalDate = LocalDate.now()): Boolean =
        course.isCurrent && isCourseActiveOn(course.schedule, today)

    /**
     * Retorna `true` se a disciplina está marcada como atual no SIGAA, mas suas aulas ainda não começaram.
     */
    fun isCourseUpcoming(course: CourseSummary, today: LocalDate = LocalDate.now()): Boolean =
        course.isCurrent && isCourseNotStartedYet(course.schedule, today)

    private fun decodeBlocksFromText(
        course: CourseSummary,
        text: String,
        seen: MutableSet<String>,
        out: MutableList<ScheduleSlot>,
    ) {
        blockRegex.findAll(text.uppercase()).forEach { match ->
            val daysStr = match.groupValues[1]
            val shiftChar = match.groupValues[2]
            val periodsStr = match.groupValues[3]
            val periodNums = periodsStr.mapNotNull { it.digitToIntOrNull() }.sorted()
            if (periodNums.isEmpty()) return@forEach

            val shiftLabel = when (shiftChar) {
                "M" -> "Manhã"
                "T" -> "Tarde"
                "N" -> "Noite"
                else -> shiftChar
            }
            val table = when (shiftChar) {
                "M" -> morningTimes
                "T" -> afternoonTimes
                else -> nightTimes
            }
            val start = table[periodNums.first()]?.first ?: ""
            val end = table[periodNums.last()]?.second ?: ""
            val range = if (start.isNotBlank() && end.isNotBlank()) "$start – $end" else "$shiftChar$periodsStr"

            daysStr.forEach { dChar ->
                val dayNum = dChar.digitToIntOrNull() ?: return@forEach
                val dedupKey = "${course.code}_${dayNum}_${shiftChar}_${periodsStr}"
                if (seen.add(dedupKey)) {
                    out.add(
                        ScheduleSlot(
                            dayOfWeek = dayNum,
                            dayName = dayNames[dayNum] ?: "Dia $dayNum",
                            shift = shiftLabel,
                            rawCode = "$dayNum$shiftChar$periodsStr",
                            timeRange = range,
                            courseCode = course.code,
                            courseName = course.name,
                            location = course.location,
                            frontEndIdTurma = course.frontEndIdTurma,
                        )
                    )
                }
            }
        }
    }

    fun decodeCourse(course: CourseSummary): List<ScheduleSlot> {
        val slots = mutableListOf<ScheduleSlot>()
        val seen = mutableSetOf<String>()
        decodeBlocksFromText(course, course.schedule, seen, slots)
        return slots
    }

    /**
     * Decodifica apenas os blocos de horário vigentes na data informada (`date`).
     * Para turmas com múltiplos períodos separados por vírgula (ex.: férias em 2 semanas diferentes),
     * ignora automaticamente os segmentos fora da data.
     */
    fun decodeCourseOnDate(course: CourseSummary, date: LocalDate = LocalDate.now()): List<ScheduleSlot> {
        if (!isCourseActiveOn(course.schedule, date)) return emptyList()
        val segments = course.schedule.split(',').map { it.trim() }.filter { it.isNotBlank() }
        if (segments.isEmpty()) return emptyList()
        val slots = mutableListOf<ScheduleSlot>()
        val seen = mutableSetOf<String>()
        segments.forEach { seg ->
            val segBounds = extractDateBounds(seg)
            if (segBounds == null || (!date.isBefore(segBounds.startDate) && !date.isAfter(segBounds.endDate))) {
                decodeBlocksFromText(course, seg, seen, slots)
            }
        }
        return slots
    }

    fun decodeAll(courses: List<CourseSummary>): List<ScheduleSlot> {
        return courses.flatMap { decodeCourse(it) }
            .sortedWith(compareBy<ScheduleSlot> { it.dayOfWeek }.thenBy { it.timeRange })
    }

    fun decodeAllActiveOn(courses: List<CourseSummary>, date: LocalDate = LocalDate.now()): List<ScheduleSlot> {
        return courses.flatMap { decodeCourseOnDate(it, date) }
            .sortedWith(compareBy<ScheduleSlot> { it.dayOfWeek }.thenBy { it.timeRange })
    }
}

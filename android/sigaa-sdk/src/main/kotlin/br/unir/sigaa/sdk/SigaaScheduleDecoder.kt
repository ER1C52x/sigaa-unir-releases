package br.unir.sigaa.sdk

/**
 * Decodificador nativo dos códigos de horário do SIGAA (ex.: "3T12 5T34", "234567M12345", "24N12").
 *
 * Convenção SIGAA/UFRN/UNIR:
 * - Dias: 2=Segunda, 3=Terça, 4=Quarta, 5=Quinta, 6=Sexta, 7=Sábado
 * - Turnos: M=Manhã, T=Tarde, N=Noite
 * - Horários: 1..6 (Manhã/Tarde), 1..4 (Noite)
 */
object SigaaScheduleDecoder {

    private val blockRegex = Regex("""([2-7]+)([MTN])([1-6]+)""")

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

    fun decodeCourse(course: CourseSummary): List<ScheduleSlot> {
        val slots = mutableListOf<ScheduleSlot>()
        val seen = mutableSetOf<String>()
        blockRegex.findAll(course.schedule.uppercase()).forEach { match ->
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
                    slots.add(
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
        return slots
    }

    fun decodeAll(courses: List<CourseSummary>): List<ScheduleSlot> {
        return courses.flatMap { decodeCourse(it) }
            .sortedWith(compareBy<ScheduleSlot> { it.dayOfWeek }.thenBy { it.timeRange })
    }
}

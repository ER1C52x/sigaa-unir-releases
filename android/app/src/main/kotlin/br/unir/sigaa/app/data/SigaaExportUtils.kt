package br.unir.sigaa.app.data

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.content.FileProvider
import br.unir.sigaa.app.SigaaActivityFeedItem
import br.unir.sigaa.sdk.CourseSummary
import br.unir.sigaa.sdk.GradesReport
import br.unir.sigaa.sdk.ScheduleSlot
import br.unir.sigaa.sdk.SigaaScheduleDecoder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

/**
 * Utilitários de exportação, geração de calendário (.ics), imagem da grade semanal (PNG),
 * boletim formatado (PDF) e compilação de fotos da câmera em PDF para envio de tarefas.
 */
object SigaaExportUtils {

    private fun escapeIcs(text: String): String =
        text.replace("\\", "\\\\")
            .replace(";", "\\;")
            .replace(",", "\\,")
            .replace("\r\n", "\\n")
            .replace("\n", "\\n")

    private fun calendarDayToIcsByDay(dayOfWeek: Int): String = when (dayOfWeek) {
        Calendar.MONDAY -> "MO"
        Calendar.TUESDAY -> "TU"
        Calendar.WEDNESDAY -> "WE"
        Calendar.THURSDAY -> "TH"
        Calendar.FRIDAY -> "FR"
        Calendar.SATURDAY -> "SA"
        else -> "SU"
    }

    /**
     * Gera conteúdo RFC 5545 (.ics) contendo:
     * - Todas as aulas das disciplinas atuais com recorrência semanal (18 semanas)
     * - Eventos pontuais para tarefas/provas com datas detectadas
     */
    fun buildSemesterIcsContent(
        courses: List<CourseSummary>,
        activities: List<SigaaActivityFeedItem> = emptyList(),
        plannerPosts: List<AcademicPost> = emptyList(),
    ): String {
        val currentCourses = courses.filter { it.isCurrent }.ifEmpty { courses.take(8) }
        val slots = SigaaScheduleDecoder.decodeAll(currentCourses)
        val utcStampFmt = SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val localDateTimeFmt = SimpleDateFormat("yyyyMMdd'T'HHmmss", Locale.US)
        val localDateFmt = SimpleDateFormat("yyyyMMdd", Locale.US)
        val nowStamp = utcStampFmt.format(Calendar.getInstance().time)

        val sb = StringBuilder()
        sb.appendLine("BEGIN:VCALENDAR")
        sb.appendLine("VERSION:2.0")
        sb.appendLine("PRODID:-//SIGAA UNIR App//Grade e Atividades//PT")
        sb.appendLine("CALSCALE:GREGORIAN")
        sb.appendLine("METHOD:PUBLISH")
        sb.appendLine("X-WR-CALNAME:SIGAA UNIR - Grade e Prazos")

        val today = Calendar.getInstance()
        val timeRangeRegex = Regex("""(\d{2}):(\d{2})\s*[-–]\s*(\d{2}):(\d{2})""")

        for (slot in slots) {
            val match = timeRangeRegex.find(slot.timeRange) ?: continue
            val startH = match.groupValues[1].toIntOrNull() ?: continue
            val startM = match.groupValues[2].toIntOrNull() ?: 0
            val endH = match.groupValues[3].toIntOrNull() ?: (startH + 1)
            val endM = match.groupValues[4].toIntOrNull() ?: 50

            val startCal = (today.clone() as Calendar).apply {
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                var diff = slot.dayOfWeek - get(Calendar.DAY_OF_WEEK)
                if (diff < 0) diff += 7
                add(Calendar.DAY_OF_YEAR, diff)
                set(Calendar.HOUR_OF_DAY, startH)
                set(Calendar.MINUTE, startM)
            }
            val endCal = (startCal.clone() as Calendar).apply {
                set(Calendar.HOUR_OF_DAY, endH)
                set(Calendar.MINUTE, endM)
            }

            sb.appendLine("BEGIN:VEVENT")
            sb.appendLine("UID:sigaa-class-${slot.courseCode}-${slot.dayOfWeek}-${startH}${startM}@unir.br")
            sb.appendLine("DTSTAMP:$nowStamp")
            sb.appendLine("DTSTART:${localDateTimeFmt.format(startCal.time)}")
            sb.appendLine("DTEND:${localDateTimeFmt.format(endCal.time)}")
            sb.appendLine("RRULE:FREQ=WEEKLY;COUNT=18;BYDAY=${calendarDayToIcsByDay(slot.dayOfWeek)}")
            sb.appendLine("SUMMARY:${escapeIcs("${slot.courseName} (${slot.courseCode})")}")
            if (slot.location.isNotBlank()) {
                sb.appendLine("LOCATION:${escapeIcs(slot.location)}")
            }
            sb.appendLine("DESCRIPTION:${escapeIcs("Aula SIGAA UNIR • Horário ${slot.rawCode} (${slot.timeRange})")}")
            sb.appendLine("END:VEVENT")
        }

        val dateRegex = Regex("""(\d{2})/(\d{2})/(\d{4})""")
        fun appendAllDayEvent(uidPrefix: String, title: String, desc: String, rawDate: String) {
            val matches = dateRegex.findAll(rawDate).toList()
            val lastMatch = matches.lastOrNull() ?: return
            val d = lastMatch.groupValues[1].toIntOrNull() ?: return
            val m = lastMatch.groupValues[2].toIntOrNull() ?: return
            val y = lastMatch.groupValues[3].toIntOrNull() ?: return
            val cal = Calendar.getInstance().apply {
                set(y, m - 1, d, 9, 0, 0)
            }
            val nextDay = (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 1) }
            sb.appendLine("BEGIN:VEVENT")
            sb.appendLine("UID:$uidPrefix-${UUID.randomUUID().toString().take(8)}@unir.br")
            sb.appendLine("DTSTAMP:$nowStamp")
            sb.appendLine("DTSTART;VALUE=DATE:${localDateFmt.format(cal.time)}")
            sb.appendLine("DTEND;VALUE=DATE:${localDateFmt.format(nextDay.time)}")
            sb.appendLine("SUMMARY:${escapeIcs(title)}")
            sb.appendLine("DESCRIPTION:${escapeIcs(desc)}")
            sb.appendLine("END:VEVENT")
        }

        activities.filter { !it.isCompleted }.forEach { act ->
            appendAllDayEvent(
                uidPrefix = "sigaa-act",
                title = "[${act.kind}] ${act.title} - ${act.course.code}",
                desc = "${act.course.name} • ${act.dateLabel}",
                rawDate = act.dateLabel,
            )
        }
        plannerPosts.filter { !it.completed }.forEach { post ->
            appendAllDayEvent(
                uidPrefix = "sigaa-plan",
                title = "[${post.type.label}] ${post.title}",
                desc = "${post.courseName} ${post.dueTime}".trim(),
                rawDate = post.dueDate,
            )
        }

        sb.appendLine("END:VCALENDAR")
        return sb.toString()
    }

    fun exportAndShareIcs(
        context: Context,
        courses: List<CourseSummary>,
        activities: List<SigaaActivityFeedItem>,
        plannerPosts: List<AcademicPost>,
    ): File {
        val icsText = buildSemesterIcsContent(courses, activities, plannerPosts)
        val outDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(outDir, "SIGAA_UNIR_Grade_Horarios.ics")
        file.writeText(icsText, Charsets.UTF_8)

        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/calendar"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Grade de Horários e Prazos - SIGAA UNIR")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(shareIntent, "Exportar para Agenda / Compartilhar .ics").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
        return file
    }

    /**
     * Renderiza uma imagem PNG em alta resolução da grade semanal (ideal para WhatsApp ou wallpaper).
     */
    fun renderScheduleToPngFile(
        context: Context,
        courses: List<CourseSummary>,
        studentName: String,
        accentColorInt: Int,
    ): File {
        val currentCourses = courses.filter { it.isCurrent }.ifEmpty { courses.take(8) }
        val slots = SigaaScheduleDecoder.decodeAll(currentCourses)
        val days = listOf(
            Calendar.MONDAY to "SEG",
            Calendar.TUESDAY to "TER",
            Calendar.WEDNESDAY to "QUA",
            Calendar.THURSDAY to "QUI",
            Calendar.FRIDAY to "SEX",
            Calendar.SATURDAY to "SÁB",
        )
        val activeDays = days.filter { (d, _) -> slots.any { it.dayOfWeek == d } }
            .ifEmpty { days.take(5) }

        val width = 1440
        val headerHeight = 200
        val rowHeight = 230
        val height = (headerHeight + activeDays.size * rowHeight + 120).coerceAtLeast(900)

        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.parseColor("#F7F9FC"))

        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColorInt }
        canvas.drawRect(0f, 0f, width.toFloat(), headerHeight.toFloat(), headerPaint)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 54f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(220, 255, 255, 255)
            textSize = 32f
        }
        canvas.drawText("Grade de Horários • SIGAA UNIR", 64f, 92f, titlePaint)
        val period = currentCourses.firstOrNull()?.period.orEmpty()
        canvas.drawText(
            listOf(studentName.take(36), period).filter { it.isNotBlank() }.joinToString("  •  "),
            64f,
            148f,
            subtitlePaint,
        )

        val dayPillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColorInt }
        val dayTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 34f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val cardBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        val cardBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#DCE3EE")
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        val timePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColorInt
            textSize = 30f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val coursePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#18202C")
            textSize = 30f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val roomPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#546175")
            textSize = 26f
        }

        var y = headerHeight + 40f
        activeDays.forEach { (dayInt, dayShort) ->
            val daySlots = slots.filter { it.dayOfWeek == dayInt }.sortedBy { it.timeRange }
            val pillRect = RectF(56f, y, 196f, y + 170f)
            canvas.drawRoundRect(pillRect, 28f, 28f, dayPillPaint)
            canvas.drawText(dayShort, pillRect.centerX(), pillRect.centerY() + 12f, dayTextPaint)

            if (daySlots.isEmpty()) {
                val emptyRect = RectF(220f, y, width - 56f, y + 170f)
                canvas.drawRoundRect(emptyRect, 28f, 28f, cardBgPaint)
                canvas.drawRoundRect(emptyRect, 28f, 28f, cardBorderPaint)
                canvas.drawText("Sem aulas agendadas", 256f, y + 96f, roomPaint)
            } else {
                val cardGap = 20f
                val totalAvail = (width - 56f) - 220f - cardGap * (daySlots.size - 1)
                val cardW = totalAvail / daySlots.size
                daySlots.forEachIndexed { idx, slot ->
                    val left = 220f + idx * (cardW + cardGap)
                    val rect = RectF(left, y, left + cardW, y + 170f)
                    canvas.drawRoundRect(rect, 28f, 28f, cardBgPaint)
                    canvas.drawRoundRect(rect, 28f, 28f, cardBorderPaint)
                    val maxChars = (cardW / 18f).toInt().coerceAtLeast(14)
                    canvas.drawText(slot.timeRange, left + 26f, y + 52f, timePaint)
                    canvas.drawText(slot.courseName.take(maxChars), left + 26f, y + 100f, coursePaint)
                    val meta = listOf(slot.courseCode, slot.location).filter { it.isNotBlank() }.joinToString(" • ")
                    canvas.drawText(meta.take(maxChars + 4), left + 26f, y + 142f, roomPaint)
                }
            }
            y += rowHeight
        }

        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#6B778C")
            textSize = 24f
        }
        canvas.drawText("Gerado pelo app SIGAA UNIR", 64f, height - 38f, footerPaint)

        val outDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val pngFile = File(outDir, "SIGAA_UNIR_Grade_Semanal.png")
        FileOutputStream(pngFile).use { fos ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 95, fos)
        }
        bitmap.recycle()
        return pngFile
    }

    fun shareFile(context: Context, file: File, mimeType: String, chooserTitle: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, chooserTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    /**
     * Gera PDF formatado do Boletim de Notas para backup local / compartilhamento.
     */
    fun exportGradesReportPdf(context: Context, report: GradesReport, studentName: String): File {
        val doc = PdfDocument()
        val pageWidth = 595
        val pageHeight = 842
        var pageNum = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
        var canvas = page.canvas
        var y = 52f

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0044CA")
            textSize = 18f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val h2Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1A2332")
            textSize = 13f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#2B3445")
            textSize = 10.5f
        }
        val mutedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#637085")
            textSize = 9.5f
        }

        canvas.drawText("Boletim Acadêmico • SIGAA UNIR", 36f, y, titlePaint)
        y += 20f
        canvas.drawText("Discente: ${studentName.ifBlank { "Estudante UNIR" }}", 36f, y, mutedPaint)
        y += 24f

        report.semesters.forEach { sem ->
            if (y > pageHeight - 90) {
                doc.finishPage(page)
                pageNum++
                page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
                canvas = page.canvas
                y = 48f
            }
            canvas.drawText("Período ${sem.period}", 36f, y, h2Paint)
            y += 16f
            sem.entries.forEach { entry ->
                if (y > pageHeight - 60) {
                    doc.finishPage(page)
                    pageNum++
                    page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
                    canvas = page.canvas
                    y = 48f
                }
                val line1 = "${entry.code} - ${entry.discipline.take(46)}"
                val line2 = "U1: ${entry.unit1.ifBlank { "-" }}  |  U2: ${entry.unit2.ifBlank { "-" }}  |  U3: ${entry.unit3.ifBlank { "-" }}  |  Rec: ${entry.recovery.ifBlank { "-" }}  |  Média: ${entry.result.ifBlank { "--" }}  |  Faltas: ${entry.absences}  |  ${entry.status}"
                canvas.drawText(line1, 40f, y, bodyPaint)
                y += 13f
                canvas.drawText(line2, 46f, y, mutedPaint)
                y += 17f
            }
            y += 8f
        }

        doc.finishPage(page)
        val outDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val pdfFile = File(outDir, "SIGAA_UNIR_Boletim.pdf")
        FileOutputStream(pdfFile).use { doc.writeTo(it) }
        doc.close()
        return pdfFile
    }

    /**
     * Combina uma ou mais fotos (câmera ou galeria) em um único arquivo PDF otimizado para envio de tarefa.
     */
    fun combineImagesToPdfBytes(context: Context, imageUris: List<Uri>): ByteArray {
        val doc = PdfDocument()
        val pageWidth = 1240
        val pageHeight = 1754
        var pageIndex = 1

        imageUris.forEach { uri ->
            val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@forEach
            val bmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size) ?: return@forEach
            val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageIndex++).create()
            val page = doc.startPage(pageInfo)
            val canvas = page.canvas
            canvas.drawColor(Color.WHITE)

            val margin = 48f
            val availW = pageWidth - margin * 2
            val availH = pageHeight - margin * 2
            val scale = minOf(availW / bmp.width.toFloat(), availH / bmp.height.toFloat())
            val drawW = bmp.width * scale
            val drawH = bmp.height * scale
            val left = (pageWidth - drawW) / 2f
            val top = (pageHeight - drawH) / 2f

            canvas.drawBitmap(bmp, null, RectF(left, top, left + drawW, top + drawH), Paint(Paint.FILTER_BITMAP_FLAG))
            bmp.recycle()
            doc.finishPage(page)
        }

        val out = ByteArrayOutputStream()
        doc.writeTo(out)
        doc.close()
        return out.toByteArray()
    }
}

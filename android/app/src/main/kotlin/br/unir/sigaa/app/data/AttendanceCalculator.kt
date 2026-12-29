package br.unir.sigaa.app.data

import br.unir.sigaa.sdk.CourseAttendance
import kotlin.math.floor

enum class AttendanceRiskLevel {
    SAFE,
    WARNING,
    CRITICAL,
    FAILED,
}

data class AttendanceAllowanceReport(
    val totalClasses: Int,
    val maxAllowedAbsences: Int,
    val currentAbsences: Int,
    val remainingAbsences: Int,
    val usedAbsenceFraction: Float,
    val riskLevel: AttendanceRiskLevel,
    val headline: String,
    val detail: String,
)

/**
 * Calcula o limite de faltas (regra dos 25% de faltas / 75% de presença mínima da UNIR)
 * a partir da carga horária real da disciplina no SIGAA.
 */
object AttendanceCalculator {
    fun analyze(attendance: CourseAttendance, fallbackWorkloadHours: Int = 60): AttendanceAllowanceReport {
        val totalClasses = when {
            attendance.classesDefinedByWorkload > 0 -> attendance.classesDefinedByWorkload
            attendance.classesWithAttendance > 0 -> attendance.classesWithAttendance
            else -> fallbackWorkloadHours.coerceAtLeast(30)
        }
        val maxAllowed = floor(totalClasses * 0.25).toInt().coerceAtLeast(1)
        val currentAbsences = attendance.records.sumOf { it.absences }
        val remaining = (maxAllowed - currentAbsences).coerceAtLeast(0)
        val usedFraction = (currentAbsences.toFloat() / maxAllowed.toFloat()).coerceIn(0f, 1f)

        val risk = when {
            currentAbsences > maxAllowed -> AttendanceRiskLevel.FAILED
            remaining == 0 || usedFraction >= 0.85f -> AttendanceRiskLevel.CRITICAL
            usedFraction >= 0.55f -> AttendanceRiskLevel.WARNING
            else -> AttendanceRiskLevel.SAFE
        }

        val headline = when (risk) {
            AttendanceRiskLevel.FAILED -> "Limite de faltas excedido ($currentAbsences/$maxAllowed)"
            AttendanceRiskLevel.CRITICAL -> if (remaining == 0) "Nenhuma falta restante! ($currentAbsences/$maxAllowed)" else "Atenção: resta apenas $remaining falta(s)"
            AttendanceRiskLevel.WARNING -> "Você ainda pode faltar $remaining aula(s)"
            AttendanceRiskLevel.SAFE -> "Folga confortável: pode faltar até $remaining aula(s)"
        }

        val detail = "Limite de 25% sobre $totalClasses aulas = máximo de $maxAllowed faltas. Registradas até agora: $currentAbsences falta(s)."

        return AttendanceAllowanceReport(
            totalClasses = totalClasses,
            maxAllowedAbsences = maxAllowed,
            currentAbsences = currentAbsences,
            remainingAbsences = remaining,
            usedAbsenceFraction = usedFraction,
            riskLevel = risk,
            headline = headline,
            detail = detail,
        )
    }
}

package br.unir.sigaa.app.data

import kotlin.math.floor

enum class AbsenceRiskLevel(val label: String) {
    SEGURO("Frequência segura"),
    ATENCAO("Atenção às faltas"),
    CRITICO("Perto do limite!"),
    REPROVADO("Limite de faltas excedido"),
}

data class AbsenceBudgetResult(
    val recordedAbsences: Int,
    val maxAllowedAbsences: Int,
    val remainingAbsences: Int,
    val classesPerMeeting: Int,
    val remainingDays: Int,
    val usedPercentOfLimit: Float,
    val riskLevel: AbsenceRiskLevel,
    val summaryMessage: String,
    val plainBalanceHeadline: String,
)

/**
 * Calculadora acadêmica de saldo de faltas seguindo as normas de graduação da UNIR:
 * - Frequência mínima: 75% (limite de 25% de faltas sobre a carga horária/aulas).
 */
object AcademicCalculators {

    fun calculateAbsenceBudget(
        recordedAbsences: Int,
        maxAllowedAbsences: Int,
        workloadHours: Int = 0,
        classesPerMeeting: Int = 2,
    ): AbsenceBudgetResult {
        val effectiveMax = when {
            maxAllowedAbsences > 0 -> maxAllowedAbsences
            workloadHours > 0 -> floor(workloadHours * 0.25).toInt()
            else -> 15
        }.coerceAtLeast(1)

        val safePerMeeting = classesPerMeeting.coerceIn(1, 6)
        val remaining = (effectiveMax - recordedAbsences).coerceAtLeast(0)
        val remainingDays = remaining / safePerMeeting
        val usedFraction = (recordedAbsences.toFloat() / effectiveMax.toFloat()).coerceIn(0f, 1.5f)
        val risk = when {
            recordedAbsences > effectiveMax -> AbsenceRiskLevel.REPROVADO
            usedFraction >= 0.80f -> AbsenceRiskLevel.CRITICO
            usedFraction >= 0.55f -> AbsenceRiskLevel.ATENCAO
            else -> AbsenceRiskLevel.SEGURO
        }
        val daysText = when (remainingDays) {
            0 -> "menos de 1 dia de aula"
            1 -> "1 dia de aula"
            else -> "$remainingDays dias de aula"
        }
        val headline = when {
            recordedAbsences > effectiveMax -> "Limite de faltas excedido"
            remaining == 0 -> "Você não pode mais faltar nenhuma aula"
            else -> "Você ainda pode faltar $remaining aula(s) (≈ $daysText)"
        }
        val msg = when (risk) {
            AbsenceRiskLevel.REPROVADO ->
                "Você ultrapassou o limite de $effectiveMax falta(s) ($recordedAbsences registradas)."
            AbsenceRiskLevel.CRITICO ->
                if (remaining == 0) "Você está no limite exato de 25%! Não pode mais faltar nenhuma aula."
                else "Cuidado: margem curta de $remaining aula(s) ($daysText) considerando ~$safePerMeeting aula(s)/encontro."
            AbsenceRiskLevel.ATENCAO ->
                "Restam $remaining aula(s) ($daysText) dentro do limite de 25% ($effectiveMax faltas no total)."
            AbsenceRiskLevel.SEGURO ->
                "Margem tranquila: restam $remaining aula(s) ($daysText) do limite de $effectiveMax faltas."
        }

        return AbsenceBudgetResult(
            recordedAbsences = recordedAbsences,
            maxAllowedAbsences = effectiveMax,
            remainingAbsences = remaining,
            classesPerMeeting = safePerMeeting,
            remainingDays = remainingDays,
            usedPercentOfLimit = usedFraction.coerceAtMost(1f),
            riskLevel = risk,
            summaryMessage = msg,
            plainBalanceHeadline = headline,
        )
    }
}

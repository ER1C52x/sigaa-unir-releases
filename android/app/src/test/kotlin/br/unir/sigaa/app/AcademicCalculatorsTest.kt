package br.unir.sigaa.app

import br.unir.sigaa.app.data.AbsenceRiskLevel
import br.unir.sigaa.app.data.AcademicCalculators
import br.unir.sigaa.sdk.CourseSummary
import br.unir.sigaa.sdk.SigaaScheduleDecoder
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class AcademicCalculatorsTest {

    @Test
    fun absenceBudget_calculates25PercentLimitAndRemainingDays() {
        val result = AcademicCalculators.calculateAbsenceBudget(
            recordedAbsences = 4,
            maxAllowedAbsences = 0,
            workloadHours = 60,
            classesPerMeeting = 2,
        )
        assertEquals(15, result.maxAllowedAbsences)
        assertEquals(11, result.remainingAbsences)
        assertEquals(5, result.remainingDays)
        assertEquals(AbsenceRiskLevel.SEGURO, result.riskLevel)
        assertTrue(result.plainBalanceHeadline.contains("11"))
        assertTrue(result.plainBalanceHeadline.contains("5 dias"))
    }

    @Test
    fun absenceBudget_flagsCriticalAndFailedAppropriately() {
        val critical = AcademicCalculators.calculateAbsenceBudget(
            recordedAbsences = 13,
            maxAllowedAbsences = 15,
            classesPerMeeting = 2,
        )
        assertEquals(AbsenceRiskLevel.CRITICO, critical.riskLevel)
        assertEquals(2, critical.remainingAbsences)
        assertEquals(1, critical.remainingDays)

        val failed = AcademicCalculators.calculateAbsenceBudget(
            recordedAbsences = 16,
            maxAllowedAbsences = 15,
        )
        assertEquals(AbsenceRiskLevel.REPROVADO, failed.riskLevel)
        assertEquals(0, failed.remainingAbsences)
        assertEquals(0, failed.remainingDays)
    }

    @Test
    fun scheduleDateBounds_hidesUpcomingVacationCoursesAndDecodesActiveSegmentOnly() {
        val vacationCourse = CourseSummary(
            code = "DAM00276",
            name = "FORRAGICULTURA",
            period = "2026.4",
            schedule = "234567M12345 234567T12345 (01/02/2027 - 06/02/2027), 23M12345 2T12 (08/02/2027 - 09/02/2027)",
            frontEndIdTurma = "id_vac",
            isCurrent = true,
        )
        val dec30 = LocalDate.of(2026, 12, 30)
        val feb02 = LocalDate.of(2027, 2, 2)
        val feb08 = LocalDate.of(2027, 2, 8)
        val feb15 = LocalDate.of(2027, 2, 15)

        assertTrue(SigaaScheduleDecoder.isCourseUpcoming(vacationCourse, dec30))
        assertFalse(SigaaScheduleDecoder.isCourseOngoingNow(vacationCourse, dec30))
        assertTrue(SigaaScheduleDecoder.decodeCourseOnDate(vacationCourse, dec30).isEmpty())

        assertFalse(SigaaScheduleDecoder.isCourseUpcoming(vacationCourse, feb02))
        assertTrue(SigaaScheduleDecoder.isCourseOngoingNow(vacationCourse, feb02))
        assertEquals(12, SigaaScheduleDecoder.decodeCourseOnDate(vacationCourse, feb02).size)

        assertTrue(SigaaScheduleDecoder.isCourseOngoingNow(vacationCourse, feb08))
        assertEquals(3, SigaaScheduleDecoder.decodeCourseOnDate(vacationCourse, feb08).size)

        assertTrue(SigaaScheduleDecoder.hasCourseEnded(vacationCourse.schedule, feb15))
        assertFalse(SigaaScheduleDecoder.isCourseOngoingNow(vacationCourse, feb15))
    }

    @Test
    fun taskDeadlineExpiration_detectsExpiredAndFutureDeadlines() {
        val refNow = java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", java.util.Locale.US)
            .parse("27/12/2026 12:00")!!.time
        assertTrue(
            br.unir.sigaa.sdk.SigaaClient.isTaskDeadlineExpired(
                "de 10/11/2026 00:00 até 20/11/2026 23:59",
                nowMillis = refNow,
            )
        )
        assertTrue(
            br.unir.sigaa.sdk.SigaaClient.isTaskDeadlineExpired(
                "de 27/12/2026 08:00 até 27/12/2026 11:30",
                nowMillis = refNow,
            )
        )
        assertFalse(
            br.unir.sigaa.sdk.SigaaClient.isTaskDeadlineExpired(
                "de 20/12/2026 00:00 até 31/12/2026 23:59",
                nowMillis = refNow,
            )
        )
    }

    @Test
    fun notificationDedupeStore_blocksDuplicatesAcrossRestartsAndWhitespaceVariants() {
        val tempFile = kotlin.io.path.createTempFile("sigaa_dedupe_test", ".json").toFile()
        tempFile.delete()
        try {
            val store1 = br.unir.sigaa.app.notifications.NotificationDedupeStore(tempFile, maxEntries = 50)
            val key1 = br.unir.sigaa.app.notifications.NotificationDedupeStore.buildCanonicalKey(
                category = br.unir.sigaa.app.notifications.SigaaAlertCategory.TAREFA,
                title = "Nova tarefa: Relatório 1",
                body = "Prazo: 30/12/2026",
                courseName = "SOLOS I",
                explicitKey = "task:AGR01_T_42_false",
            )
            val content1 = br.unir.sigaa.app.notifications.NotificationDedupeStore.buildContentKey(
                category = br.unir.sigaa.app.notifications.SigaaAlertCategory.TAREFA,
                title = "Nova tarefa: Relatório 1",
                body = "Prazo: 30/12/2026",
                courseName = "SOLOS I",
            )

            // First time must be accepted and persisted
            assertTrue(store1.markIfAllNew(key1, content1))
            // Exact duplicate on same instance must be rejected
            assertFalse(store1.markIfAllNew(key1, content1))

            // Simulate app restart / update / reconnect with a brand new store instance reading disk
            val store2 = br.unir.sigaa.app.notifications.NotificationDedupeStore(tempFile, maxEntries = 50)
            assertFalse(store2.markIfAllNew(key1, content1))

            // Same content with extra spaces/casing and a different explicit key must STILL be rejected
            val contentVariant = br.unir.sigaa.app.notifications.NotificationDedupeStore.buildContentKey(
                category = br.unir.sigaa.app.notifications.SigaaAlertCategory.TAREFA,
                title = "  nova   tarefa: relatório 1 ",
                body = "PRAZO:  30/12/2026",
                courseName = "solos i",
            )
            assertFalse(store2.markIfAllNew("key:different_key", contentVariant))

            // Genuinely new notification must be accepted
            val newKey = br.unir.sigaa.app.notifications.NotificationDedupeStore.buildCanonicalKey(
                category = br.unir.sigaa.app.notifications.SigaaAlertCategory.NOTA,
                title = "Nota atualizada em Solos I",
                body = "U1: 9.0",
                courseName = "AGR01",
                explicitKey = "grade:2026.2_AGR01:9.0|||||",
            )
            assertTrue(store2.markIfAllNew(newKey))
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun ruWeeklyMenuParser_parsesNestedWeeklyDaysMealsAndCategories() {
        // Exact nested structure matching ru.unir.br/#/cardapio API response
        val sampleJson = """
            {
              "message": "Cardápio fixo ativo encontrado com sucesso.",
              "data": {
                "titulo": "Cardápio da Semana 14 a 18",
                "data_inicio": "2026-12-14",
                "data_fim": "2026-12-18",
                "observacoes": "CARDÁPIO SUJEITO A ALTERAÇÕES",
                "dias": [
                  {
                    "data_ref": "2025-11-10",
                    "dia_label": "SEGUNDA-FEIRA",
                    "refeicoes": [
                      {
                        "refeicao": "ALMOCO",
                        "itens": [
                          { "categoria": "Acompanhamento", "nome": "Feijão Carioca" },
                          { "categoria": "Acompanhamento", "nome": "Arroz Branco" },
                          { "categoria": "Acompanhamento", "nome": "Arroz Integral" },
                          { "categoria": "Proteína", "nome": "Galinha Picante" },
                          { "categoria": "Proteína Vegetariana", "nome": "Soja C/ Legumes" },
                          { "categoria": "Guarnição", "nome": "Farofa" },
                          { "categoria": "Salada", "nome": "Salada Crua" },
                          { "categoria": "Salada", "nome": "Salada Cozida" },
                          { "categoria": "Suco", "nome": "Suco de Fruta" },
                          { "categoria": "Sobremesa", "nome": "Fruta" }
                        ]
                      },
                      {
                        "refeicao": "JANTAR",
                        "categorias": [
                          { "nome": "Salada", "pratos": ["Salada Cozida"] },
                          { "nome": "Café C/ Leite", "pratos": ["Café com Leite"] }
                        ]
                      }
                    ]
                  }
                ]
              }
            }
        """.trimIndent()

        val menu = br.unir.sigaa.app.ui.components.parseRuWeeklyMenuJson(sampleJson)
        assertNotNull(menu)
        assertEquals("Cardápio da Semana 14 a 18", menu!!.title)
        assertEquals("14/12/2026 a 18/12/2026", menu.dateRange)
        assertEquals("CARDÁPIO SUJEITO A ALTERAÇÕES", menu.notes)
        assertEquals(1, menu.days.size)

        val monday = menu.days.first()
        assertEquals("SEGUNDA-FEIRA", monday.dayLabel)
        assertEquals(2, monday.meals.size)

        val lunch = monday.meals[0]
        assertEquals("Almoço", lunch.mealName)
        val sides = lunch.categories.first { it.name == "Acompanhamento" }
        assertEquals(listOf("Feijão Carioca", "Arroz Branco", "Arroz Integral"), sides.dishes)
        val protein = lunch.categories.first { it.name == "Proteína" }
        assertEquals(listOf("Galinha Picante"), protein.dishes)

        val dinner = monday.meals[1]
        assertEquals("Jantar", dinner.mealName)
        assertTrue(dinner.categories.any { it.name == "Salada" && "Salada Cozida" in it.dishes })
    }
}

package br.unir.sigaa.app.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class CustomReminderTarget(
    val id: String,
    val title: String,
    val courseName: String,
    val courseId: String? = null,
    val deadlineHint: String = "",
)

/**
 * Bottom Sheet Material 3 Expressive para o estudante agendar um lembrete personalizado
 * ("Me lembrar") em qualquer tarefa, prova ou atividade (item 2.3).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CustomReminderSheet(
    target: CustomReminderTarget,
    onSchedule: (triggerAtMillis: Long, friendlyTime: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val haptics = rememberSigaaHaptics()
    val localeBr = remember { Locale.forLanguageTag("pt-BR") }
    val fmtFull = remember { SimpleDateFormat("dd/MM 'às' HH:mm", localeBr) }

    // Tenta detectar a data limite (dd/MM/yyyy [HH:mm]) se houver
    val parsedDeadlineMillis = remember(target.deadlineHint) {
        parseLastDateTimeMillis(target.deadlineHint)
    }

    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }
    val customCal = remember {
        Calendar.getInstance().apply {
            add(Calendar.HOUR_OF_DAY, 2)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
        }
    }
    var selectedCustomMillis by remember { mutableLongStateOf(customCal.timeInMillis) }

    val now = System.currentTimeMillis()
    val presets = remember(parsedDeadlineMillis, now) {
        buildList {
            // Em 1 hora
            add("Em 1 hora" to (now + 3_600_000L))
            // Hoje às 19h (se ainda futuro)
            val today19 = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 19)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
            }.timeInMillis
            if (today19 > now + 15 * 60_000L) {
                add("Hoje às 19h" to today19)
            }
            // Amanhã às 08h
            val tomorrow8 = Calendar.getInstance().apply {
                add(Calendar.DAY_OF_YEAR, 1)
                set(Calendar.HOUR_OF_DAY, 8)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
            }.timeInMillis
            add("Amanhã às 08h" to tomorrow8)

            // Presets relativos ao prazo real da atividade
            if (parsedDeadlineMillis != null) {
                val twoHoursBefore = parsedDeadlineMillis - 2 * 3_600_000L
                if (twoHoursBefore > now + 60_000L) {
                    add("2h antes do prazo" to twoHoursBefore)
                }
                val oneDayBefore = parsedDeadlineMillis - 24 * 3_600_000L
                if (oneDayBefore > now + 60_000L) {
                    add("1 dia antes do prazo" to oneDayBefore)
                }
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = { BottomSheetDefaults.DragHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(42.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Rounded.AlarmAdd,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Agendar Lembrete",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = target.title,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                    )
                }
            }

            Text(
                text = "Atalhos rápidos",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                presets.forEach { (label, millis) ->
                    AssistChip(
                        onClick = {
                            haptics.confirm()
                            onSchedule(millis, fmtFull.format(Date(millis)))
                        },
                        label = { Text(label, fontWeight = FontWeight.SemiBold) },
                        leadingIcon = { Icon(Icons.Rounded.NotificationsActive, null, Modifier.size(16.dp)) },
                        shape = CircleShape,
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            Text(
                text = "Ou escolha data e hora exatas",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { haptics.tap(); showDatePicker = true },
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.CalendarToday, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(SimpleDateFormat("dd/MM/yyyy", localeBr).format(Date(selectedCustomMillis)))
                }
                OutlinedButton(
                    onClick = { haptics.tap(); showTimePicker = true },
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.Schedule, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(SimpleDateFormat("HH:mm", localeBr).format(Date(selectedCustomMillis)))
                }
            }

            Button(
                onClick = {
                    val safeMillis = selectedCustomMillis.coerceAtLeast(System.currentTimeMillis() + 30_000L)
                    haptics.confirm()
                    onSchedule(safeMillis, fmtFull.format(Date(safeMillis)))
                },
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth().height(50.dp),
            ) {
                Icon(Icons.Rounded.AlarmOn, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Lembrar em ${fmtFull.format(Date(selectedCustomMillis))}")
            }
        }
    }

    if (showDatePicker) {
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = selectedCustomMillis)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        haptics.select()
                        datePickerState.selectedDateMillis?.let { pickedUtc ->
                            val utcCal = Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
                                timeInMillis = pickedUtc
                            }
                            val merged = Calendar.getInstance().apply {
                                timeInMillis = selectedCustomMillis
                                set(Calendar.YEAR, utcCal.get(Calendar.YEAR))
                                set(Calendar.MONTH, utcCal.get(Calendar.MONTH))
                                set(Calendar.DAY_OF_MONTH, utcCal.get(Calendar.DAY_OF_MONTH))
                            }
                            selectedCustomMillis = merged.timeInMillis
                        }
                        showDatePicker = false
                    },
                ) { Text("Confirmar") }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("Cancelar") }
            },
        ) {
            DatePicker(state = datePickerState)
        }
    }

    if (showTimePicker) {
        val curCal = Calendar.getInstance().apply { timeInMillis = selectedCustomMillis }
        val timePickerState = rememberTimePickerState(
            initialHour = curCal.get(Calendar.HOUR_OF_DAY),
            initialMinute = curCal.get(Calendar.MINUTE),
            is24Hour = true,
        )
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            title = { Text("Escolher horário", fontWeight = FontWeight.Bold) },
            text = { TimePicker(state = timePickerState) },
            confirmButton = {
                TextButton(
                    onClick = {
                        haptics.select()
                        val merged = Calendar.getInstance().apply {
                            timeInMillis = selectedCustomMillis
                            set(Calendar.HOUR_OF_DAY, timePickerState.hour)
                            set(Calendar.MINUTE, timePickerState.minute)
                            set(Calendar.SECOND, 0)
                        }
                        selectedCustomMillis = merged.timeInMillis
                        showTimePicker = false
                    },
                ) { Text("Confirmar") }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) { Text("Cancelar") }
            },
        )
    }
}

private fun parseLastDateTimeMillis(raw: String): Long? {
    val matches = Regex("""(\d{2})/(\d{2})/(\d{4})(?:\s*(?:às|as)?\s*(\d{2}):(\d{2}))?""").findAll(raw).toList()
    val last = matches.lastOrNull() ?: return null
    return runCatching {
        val cal = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_MONTH, last.groupValues[1].toInt())
            set(Calendar.MONTH, last.groupValues[2].toInt() - 1)
            set(Calendar.YEAR, last.groupValues[3].toInt())
            set(Calendar.HOUR_OF_DAY, last.groupValues[4].toIntOrNull() ?: 23)
            set(Calendar.MINUTE, last.groupValues[5].toIntOrNull() ?: 59)
            set(Calendar.SECOND, 0)
        }
        cal.timeInMillis
    }.getOrNull()
}

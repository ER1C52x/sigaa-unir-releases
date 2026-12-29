package br.unir.sigaa.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import br.unir.sigaa.app.IncomingSharedFile
import br.unir.sigaa.app.ui.components.rememberSigaaHaptics
import br.unir.sigaa.sdk.CourseSummary
import br.unir.sigaa.sdk.CourseTask

/**
 * Sheet exibido quando o usuário compartilha um PDF ou imagem de outro app (WhatsApp, Galeria,
 * Drive) diretamente para o SIGAA UNIR via ACTION_SEND.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun IncomingSharedFileSheet(
    sharedFile: IncomingSharedFile,
    currentCourses: List<CourseSummary>,
    onLoadTasks: suspend (CourseSummary) -> List<CourseTask>,
    onSubmitToTask: (CourseSummary, taskId: String, comment: String) -> Unit,
    onSubmitAsComplementary: (description: String, hours: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val haptics = rememberSigaaHaptics()
    var mode by remember { mutableIntStateOf(0) } // 0 = Tarefa, 1 = Atividade Complementar
    var selectedCourse by remember(currentCourses) { mutableStateOf(currentCourses.firstOrNull()) }
    var tasks by remember { mutableStateOf<List<CourseTask>>(emptyList()) }
    var loadingTasks by remember { mutableStateOf(false) }
    var selectedTask by remember { mutableStateOf<CourseTask?>(null) }
    var comment by remember { mutableStateOf("") }
    var compDescription by remember { mutableStateOf(sharedFile.displayName.substringBeforeLast('.')) }
    var compHours by remember { mutableStateOf("") }

    LaunchedEffect(selectedCourse, mode) {
        if (mode == 0 && selectedCourse != null) {
            loadingTasks = true
            tasks = onLoadTasks(selectedCourse!!).filter { it.canSubmit }
            selectedTask = tasks.firstOrNull()
            loadingTasks = false
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Rounded.UploadFile, null, tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f)) {
                    Text("Arquivo recebido", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(
                        text = sharedFile.displayName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                listOf("Enviar como Tarefa", "Ativ. Complementar").forEachIndexed { idx, label ->
                    SegmentedButton(
                        selected = mode == idx,
                        onClick = {
                            haptics.select()
                            mode = idx
                        },
                        shape = SegmentedButtonDefaults.itemShape(idx, 2),
                    ) {
                        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            if (mode == 0) {
                if (currentCourses.isEmpty()) {
                    Text(
                        "Você não possui disciplinas ativas no momento para enviar tarefas.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text("1. Escolha a disciplina", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        currentCourses.forEach { course ->
                            val isSel = selectedCourse?.frontEndIdTurma == course.frontEndIdTurma
                            FilterChip(
                                selected = isSel,
                                onClick = {
                                    haptics.select()
                                    selectedCourse = course
                                },
                                label = {
                                    Text(
                                        "${course.code} • ${course.name}",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }

                    Text("2. Escolha a tarefa aberta", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    if (loadingTasks) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            LoadingIndicator(modifier = Modifier.size(20.dp))
                            Text("Consultando tarefas abertas no SIGAA...", style = MaterialTheme.typography.bodySmall)
                        }
                    } else if (tasks.isEmpty()) {
                        Text(
                            "Nenhuma tarefa aberta para envio encontrada nesta disciplina.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            tasks.forEach { task ->
                                val isSel = selectedTask?.id == task.id
                                FilterChip(
                                    selected = isSel,
                                    onClick = {
                                        haptics.select()
                                        selectedTask = task
                                    },
                                    label = {
                                        Text(
                                            "${task.title} (${task.deliveryPeriod.take(18)})",
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = comment,
                        onValueChange = { comment = it },
                        label = { Text("Comentário para o docente (opcional)") },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Button(
                        onClick = {
                            val c = selectedCourse
                            val t = selectedTask
                            if (c != null && t != null) {
                                haptics.confirm()
                                onSubmitToTask(c, t.id, comment)
                            }
                        },
                        enabled = selectedCourse != null && selectedTask != null && !loadingTasks,
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                    ) {
                        Icon(Icons.Rounded.CloudUpload, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Enviar Tarefa ao SIGAA")
                    }
                }
            } else {
                OutlinedTextField(
                    value = compDescription,
                    onValueChange = { compDescription = it },
                    label = { Text("Descrição da Atividade Complementar") },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = compHours,
                    onValueChange = { compHours = it },
                    label = { Text("Carga Horária (horas)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = {
                        haptics.confirm()
                        onSubmitAsComplementary(compDescription.trim(), compHours.trim())
                    },
                    enabled = compDescription.isNotBlank() && compHours.isNotBlank(),
                    shape = CircleShape,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) {
                    Icon(Icons.Rounded.WorkspacePremium, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Registrar Atividade Complementar")
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

package br.unir.sigaa.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import br.unir.sigaa.app.IncomingSharedFile
import br.unir.sigaa.app.ui.components.SegmentedSurfaceCard
import br.unir.sigaa.app.ui.components.StatusPill
import br.unir.sigaa.app.ui.components.rememberSigaaHaptics
import br.unir.sigaa.sdk.ComplementaryActivityFormSpec
import br.unir.sigaa.sdk.ComplementaryActivityTypeOption
import br.unir.sigaa.sdk.CourseSummary
import br.unir.sigaa.sdk.CourseTask
import java.text.Normalizer
import java.util.Locale

/**
 * Sheet exibido quando o usuário compartilha um PDF ou imagem de outro app (WhatsApp, Galeria,
 * Drive) diretamente para o SIGAA UNIR via ACTION_SEND.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun IncomingSharedFileSheet(
    sharedFile: IncomingSharedFile,
    currentCourses: List<CourseSummary>,
    complementaryFormSpec: ComplementaryActivityFormSpec? = null,
    isLoadingComplementaryForm: Boolean = false,
    onLoadComplementaryFormSpec: () -> Unit = {},
    onLoadTasks: suspend (CourseSummary) -> List<CourseTask>,
    onSubmitToTask: (CourseSummary, taskId: String, comment: String) -> Unit,
    onSubmitAsComplementary: (typeId: String, description: String) -> Unit,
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
    var selectedCompType by remember { mutableStateOf<ComplementaryActivityTypeOption?>(null) }
    var showTypePicker by remember { mutableStateOf(false) }
    var typeSearchQuery by remember { mutableStateOf("") }

    LaunchedEffect(selectedCourse, mode) {
        if (mode == 0 && selectedCourse != null) {
            loadingTasks = true
            tasks = onLoadTasks(selectedCourse!!).filter { it.canSubmit }
            selectedTask = tasks.firstOrNull()
            loadingTasks = false
        } else if (mode == 1 && complementaryFormSpec == null) {
            onLoadComplementaryFormSpec()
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
                Text("1. Tipo da Atividade Curricular Complementar *", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                if (isLoadingComplementaryForm) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        LoadingIndicator(modifier = Modifier.size(20.dp))
                        Text("Carregando tipos oficiais do seu currículo...", style = MaterialTheme.typography.bodySmall)
                    }
                } else if (complementaryFormSpec == null || complementaryFormSpec.typeOptions.isEmpty()) {
                    OutlinedButton(
                        onClick = { haptics.tap(); onLoadComplementaryFormSpec() },
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Rounded.Refresh, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Carregar tipos oficiais do SIGAA")
                    }
                } else {
                    Surface(
                        onClick = { haptics.tap(); showTypePicker = true },
                        shape = RoundedCornerShape(16.dp),
                        color = if (selectedCompType != null) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                        else MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(
                            1.dp,
                            if (selectedCompType != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                if (selectedCompType == null) {
                                    Text(
                                        "Toque para escolher o tipo (${complementaryFormSpec.typeOptions.size} opções)",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                } else {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        if (selectedCompType!!.group.isNotBlank()) {
                                            StatusPill(selectedCompType!!.group, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary)
                                        }
                                        if (selectedCompType!!.hoursLabel.isNotBlank()) {
                                            StatusPill("CH: ${selectedCompType!!.hoursLabel}", MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
                                        }
                                    }
                                    Text(
                                        selectedCompType!!.title.ifBlank { selectedCompType!!.fullLabel },
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                            Icon(Icons.Rounded.ArrowDropDown, contentDescription = null)
                        }
                    }
                }

                OutlinedTextField(
                    value = compDescription,
                    onValueChange = { compDescription = it },
                    label = { Text("2. Observação / Descrição *") },
                    minLines = 2,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = {
                        val chosen = selectedCompType ?: return@Button
                        haptics.confirm()
                        onSubmitAsComplementary(chosen.value, compDescription.trim())
                    },
                    enabled = selectedCompType != null && compDescription.isNotBlank(),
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

    if (showTypePicker && complementaryFormSpec != null) {
        val filtered = remember(complementaryFormSpec.typeOptions, typeSearchQuery) {
            val q = Normalizer.normalize(typeSearchQuery.trim(), Normalizer.Form.NFD)
                .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
                .lowercase(Locale.ROOT)
            if (q.isBlank()) complementaryFormSpec.typeOptions
            else complementaryFormSpec.typeOptions.filter { opt ->
                val norm = Normalizer.normalize(opt.fullLabel, Normalizer.Form.NFD)
                    .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
                    .lowercase(Locale.ROOT)
                q.split(" ").filter { it.isNotBlank() }.all { it in norm }
            }
        }
        ModalBottomSheet(
            onDismissRequest = { showTypePicker = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.8f)
                    .padding(horizontal = 16.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Tipo da Atividade", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = typeSearchQuery,
                    onValueChange = { typeSearchQuery = it },
                    placeholder = { Text("Filtrar tipo ou grupo...") },
                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(bottom = 20.dp),
                ) {
                    itemsIndexed(filtered, key = { _, o -> o.value }) { idx, opt ->
                        val isSel = selectedCompType?.value == opt.value
                        SegmentedSurfaceCard(
                            index = idx,
                            totalCount = filtered.size,
                            onClick = {
                                haptics.select()
                                selectedCompType = opt
                                showTypePicker = false
                            },
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (opt.group.isNotBlank()) {
                                    StatusPill(opt.group, MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
                                }
                                if (opt.hoursLabel.isNotBlank()) {
                                    StatusPill(opt.hoursLabel, MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(opt.title.ifBlank { opt.fullLabel }, style = MaterialTheme.typography.bodySmall, fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium)
                        }
                    }
                }
            }
        }
    }
}

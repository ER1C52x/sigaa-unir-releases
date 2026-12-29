package br.unir.sigaa.app.ui.screens

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Assignment
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import br.unir.sigaa.app.ui.components.ExpressiveEmptyState
import br.unir.sigaa.app.ui.components.ExpressiveSectionTitle
import br.unir.sigaa.app.ui.components.StatusPill
import br.unir.sigaa.app.ui.components.rememberSigaaHaptics
import br.unir.sigaa.sdk.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
private data class EvaluationLocalDraft(
    val selects: Map<String, String> = emptyMap(),
    val multis: Map<String, List<String>> = emptyMap(),
    val comments: Map<String, String> = emptyMap(),
)

private val evalDraftJson = Json { ignoreUnknownKeys = true }

private fun loadEvalDraft(context: Context, evalId: String): EvaluationLocalDraft? {
    val raw = context.getSharedPreferences("sigaa_eval_drafts", Context.MODE_PRIVATE)
        .getString("draft_$evalId", null) ?: return null
    return runCatching { evalDraftJson.decodeFromString<EvaluationLocalDraft>(raw) }.getOrNull()
}

private fun saveEvalDraft(context: Context, evalId: String, draft: EvaluationLocalDraft) {
    runCatching {
        context.getSharedPreferences("sigaa_eval_drafts", Context.MODE_PRIVATE)
            .edit()
            .putString("draft_$evalId", evalDraftJson.encodeToString(draft))
            .apply()
    }
}

private fun clearEvalDraft(context: Context, evalId: String) {
    context.getSharedPreferences("sigaa_eval_drafts", Context.MODE_PRIVATE)
        .edit()
        .remove("draft_$evalId")
        .apply()
}

/**
 * Tela 100% Nativa (Material 3 Expressive) para responder ou rever Pesquisas / Avaliações
 * Institucionais do SIGAA UNIR — com rascunho local automático e validação visual!
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun InstitutionalEvaluationFormScreen(
    form: InstitutionalEvaluationFormDetail,
    isSubmitting: Boolean,
    onBack: () -> Unit,
    onSubmit: (
        selectAnswers: Map<String, String>,
        multiAnswers: Map<String, Set<String>>,
        commentAnswers: Map<String, String>,
        finalize: Boolean,
    ) -> Unit,
) {
    val context = LocalContext.current
    val restoredDraft = remember(form.item.id, form.isReadOnly) {
        if (form.isReadOnly) null else loadEvalDraft(context, form.item.id)
    }
    var hasRestoredDraftBanner by remember(form.item.id) { mutableStateOf(restoredDraft != null) }

    // Estado inicial preenchido com valores já salvos no SIGAA + rascunho local se houver
    val selectAnswers = remember(form) {
        mutableStateMapOf<String, String>().apply {
            form.dimensions.forEach { dim ->
                dim.questions.forEach { q ->
                    q.fields.forEach { f ->
                        if (f.selectedValue.isNotBlank()) put(f.fieldName, f.selectedValue)
                    }
                }
            }
            restoredDraft?.selects?.forEach { (k, v) -> if (v.isNotBlank()) put(k, v) }
        }
    }
    val multiAnswers = remember(form) {
        mutableStateMapOf<String, Set<String>>().apply {
            form.dimensions.forEach { dim ->
                dim.questions.filter { it.isMultipleChoice && it.multiFieldName.isNotBlank() }.forEach { q ->
                    put(q.multiFieldName, q.selectedMultiValues.toSet())
                }
            }
            restoredDraft?.multis?.forEach { (k, v) -> put(k, v.toSet()) }
        }
    }
    val commentAnswers = remember(form) {
        mutableStateMapOf<String, String>().apply {
            form.commentFields.forEach { c ->
                put(c.fieldName, c.value)
            }
            form.dimensions.forEach { dim ->
                dim.questions.forEach { q ->
                    q.options.filter { it.textFieldName.isNotBlank() }.forEach { opt ->
                        put(opt.textFieldName, opt.textFieldValue)
                    }
                }
            }
            restoredDraft?.comments?.forEach { (k, v) -> put(k, v) }
        }
    }

    // Auto-save do rascunho local enquanto o aluno responde
    val draftSnapshot by remember {
        derivedStateOf {
            EvaluationLocalDraft(
                selects = selectAnswers.toMap(),
                multis = multiAnswers.mapValues { it.value.toList() },
                comments = commentAnswers.toMap(),
            )
        }
    }
    LaunchedEffect(draftSnapshot, form.isReadOnly) {
        if (!form.isReadOnly) {
            delay(450)
            saveEvalDraft(context, form.item.id, draftSnapshot)
        }
    }

    val totalFields = remember(form) {
        form.dimensions.sumOf { dim ->
            dim.questions.sumOf { q -> if (q.isMultipleChoice) 1 else q.fields.size }
        }
    }
    val answeredFields by remember {
        derivedStateOf {
            var count = 0
            form.dimensions.forEach { dim ->
                dim.questions.forEach { q ->
                    if (q.isMultipleChoice) {
                        if (!multiAnswers[q.multiFieldName].isNullOrEmpty()) count++
                    } else {
                        q.fields.forEach { f ->
                            if (!selectAnswers[f.fieldName].isNullOrBlank()) count++
                        }
                    }
                }
            }
            count
        }
    }
    val missingConditionalTexts by remember {
        derivedStateOf {
            var missing = 0
            form.dimensions.forEach { dim ->
                dim.questions.filter { it.isMultipleChoice && it.multiFieldName.isNotBlank() }.forEach { q ->
                    val selected = multiAnswers[q.multiFieldName].orEmpty()
                    q.options.filter { it.textFieldName.isNotBlank() && it.value in selected }.forEach { opt ->
                        if (commentAnswers[opt.textFieldName].isNullOrBlank()) missing++
                    }
                }
            }
            missing
        }
    }

    var selectedTabIndex by rememberSaveable(form.item.id) { mutableIntStateOf(0) }
    var showFinalizeDialog by remember { mutableStateOf(false) }
    var highlightMissing by remember { mutableStateOf(false) }

    val hasCommentsTab = form.commentFields.isNotEmpty()
    val tabLabels = remember(form) {
        buildList {
            form.dimensions.forEachIndexed { idx, dim ->
                add(dim.title.take(26).ifBlank { "Dimensão ${idx + 1}" })
            }
            if (hasCommentsTab) add("Comentários")
        }
    }

    if (showFinalizeDialog) {
        val pendingCount = (totalFields - answeredFields).coerceAtLeast(0)
        AlertDialog(
            onDismissRequest = { showFinalizeDialog = false },
            icon = { Icon(Icons.Rounded.Verified, null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text("Finalizar Avaliação?") },
            text = {
                Text(
                    buildString {
                        if (pendingCount > 0 || missingConditionalTexts > 0) {
                            append("Você respondeu $answeredFields de $totalFields item(ns)")
                            if (pendingCount > 0) append(" ($pendingCount ainda em branco)")
                            if (missingConditionalTexts > 0) {
                                append(" e há $missingConditionalTexts campo(s) de justificativa/especificação sem texto")
                            }
                            append(". Após finalizar, o SIGAA registra a avaliação oficialmente e não permite novas alterações. Deseja enviar mesmo assim?")
                        } else {
                            append("Todas as $totalFields respostas foram preenchidas! Deseja finalizar e enviar sua Avaliação Institucional ao SIGAA agora?")
                        }
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showFinalizeDialog = false
                        clearEvalDraft(context, form.item.id)
                        onSubmit(
                            selectAnswers.toMap(),
                            multiAnswers.toMap(),
                            commentAnswers.toMap(),
                            true,
                        )
                    },
                ) {
                    Text("Confirmar Envio")
                }
            },
            dismissButton = {
                TextButton(onClick = { showFinalizeDialog = false }) {
                    Text("Revisar")
                }
            },
        )
    }

    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val isWideOrLandscape = configuration.screenWidthDp >= 560 || configuration.screenHeightDp < 520
    val showActionLabels = configuration.screenWidthDp >= 640
    val isCompactHeight = configuration.screenHeightDp < 520

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Voltar")
                    }
                },
                title = {
                    Column {
                        Text(
                            text = form.item.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = if (form.isReadOnly) {
                                "${form.item.period} • Avaliação Anterior (Somente Leitura)"
                            } else {
                                "${form.item.period} • $answeredFields de $totalFields respondidos"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    if (!form.isReadOnly && isWideOrLandscape) {
                        if (form.saveActionKey != null) {
                            if (showActionLabels) {
                                OutlinedButton(
                                    onClick = {
                                        onSubmit(
                                            selectAnswers.toMap(),
                                            multiAnswers.toMap(),
                                            commentAnswers.toMap(),
                                            false,
                                        )
                                    },
                                    enabled = !isSubmitting,
                                    shape = CircleShape,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                    modifier = Modifier.height(36.dp),
                                ) {
                                    Icon(Icons.Rounded.Save, contentDescription = "Salvar rascunho", modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Rascunho", style = MaterialTheme.typography.labelMedium)
                                }
                            } else {
                                FilledTonalIconButton(
                                    onClick = {
                                        onSubmit(
                                            selectAnswers.toMap(),
                                            multiAnswers.toMap(),
                                            commentAnswers.toMap(),
                                            false,
                                        )
                                    },
                                    enabled = !isSubmitting,
                                ) {
                                    Icon(Icons.Rounded.Save, contentDescription = "Salvar rascunho")
                                }
                            }
                            Spacer(Modifier.width(6.dp))
                        }
                        Button(
                            onClick = { showFinalizeDialog = true },
                            enabled = !isSubmitting,
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                            modifier = Modifier.padding(end = 8.dp).height(36.dp),
                        ) {
                            if (isSubmitting) {
                                LoadingIndicator(modifier = Modifier.size(16.dp), color = MaterialTheme.colorScheme.onPrimary)
                            } else {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = "Finalizar avaliação", modifier = Modifier.size(16.dp))
                                if (showActionLabels) {
                                    Spacer(Modifier.width(6.dp))
                                    Text("Finalizar", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
            )
        },
        bottomBar = {
            if (!form.isReadOnly && !isWideOrLandscape) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    tonalElevation = 4.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (form.saveActionKey != null) {
                            OutlinedButton(
                                onClick = {
                                    onSubmit(
                                        selectAnswers.toMap(),
                                        multiAnswers.toMap(),
                                        commentAnswers.toMap(),
                                        false,
                                    )
                                },
                                enabled = !isSubmitting,
                                shape = CircleShape,
                                modifier = Modifier.weight(1f).height(46.dp),
                            ) {
                                Icon(Icons.Rounded.Save, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Rascunho")
                            }
                        }
                        Button(
                            onClick = { showFinalizeDialog = true },
                            enabled = !isSubmitting,
                            shape = CircleShape,
                            modifier = Modifier.weight(1.3f).height(46.dp),
                        ) {
                            if (isSubmitting) {
                                LoadingIndicator(modifier = Modifier.size(18.dp), color = MaterialTheme.colorScheme.onPrimary)
                                Spacer(Modifier.width(8.dp))
                                Text("Enviando...")
                            } else {
                                Icon(Icons.Rounded.CheckCircle, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Finalizar Avaliação")
                            }
                        }
                    }
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.surface,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (!form.isReadOnly && totalFields > 0) {
                LinearProgressIndicator(
                    progress = { (answeredFields.toFloat() / totalFields.toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(3.dp),
                )
            }

            val haptics = rememberSigaaHaptics()
            val listState = rememberLazyListState()
            val scope = rememberCoroutineScope()

            fun jumpToNextPending() {
                haptics.select()
                highlightMissing = true
                form.dimensions.forEachIndexed { dimIdx, dim ->
                    dim.questions.forEachIndexed { qIdx, q ->
                        val missing = if (q.isMultipleChoice && q.multiFieldName.isNotBlank()) {
                            val selected = multiAnswers[q.multiFieldName].orEmpty()
                            selected.isEmpty() || q.options.any { opt ->
                                opt.textFieldName.isNotBlank() && opt.value in selected && commentAnswers[opt.textFieldName].isNullOrBlank()
                            }
                        } else {
                            q.fields.any { f -> selectAnswers[f.fieldName].isNullOrBlank() }
                        }
                        if (missing) {
                            selectedTabIndex = dimIdx
                            scope.launch {
                                delay(80)
                                listState.animateScrollToItem((qIdx + 1).coerceAtLeast(0))
                            }
                            return
                        }
                    }
                }
            }

            if (tabLabels.size > 1 || (!form.isReadOnly && (totalFields - answeredFields > 0 || missingConditionalTexts > 0))) {
                val pendingTotal = (totalFields - answeredFields).coerceAtLeast(0) + missingConditionalTexts
                LazyRow(
                    contentPadding = PaddingValues(
                        horizontal = 16.dp,
                        vertical = if (isCompactHeight) 4.dp else 8.dp,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.widthIn(max = 1140.dp).fillMaxWidth(),
                ) {
                    if (!form.isReadOnly && pendingTotal > 0) {
                        item(key = "highlight_missing") {
                            FilterChip(
                                selected = highlightMissing,
                                onClick = { jumpToNextPending() },
                                label = { Text("Ir p/ pendente ($pendingTotal)") },
                                leadingIcon = {
                                    Icon(
                                        Icons.Rounded.WarningAmber,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                                shape = CircleShape,
                            )
                        }
                    }
                    itemsIndexed(tabLabels) { idx, label ->
                        FilterChip(
                            selected = selectedTabIndex == idx,
                            onClick = {
                                haptics.select()
                                selectedTabIndex = idx
                            },
                            label = { Text(label) },
                            shape = CircleShape,
                        )
                    }
                }
            }

            if (form.dimensions.isEmpty() && form.commentFields.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    ExpressiveEmptyState(
                        icon = Icons.AutoMirrored.Rounded.Assignment,
                        title = "Questionário indisponível",
                        subtitle = form.bannerMessage.ifBlank {
                            "O SIGAA não retornou perguntas para esta avaliação nesta sessão."
                        },
                        actionLabel = "Voltar",
                        onAction = onBack,
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .widthIn(max = 1140.dp)
                        .fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = if (isCompactHeight) 4.dp else 8.dp,
                        bottom = 24.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (hasRestoredDraftBanner && !form.isReadOnly) {
                        item(key = "draft_banner") {
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(Icons.Rounded.History, null, Modifier.size(20.dp))
                                    Text(
                                        text = "Rascunho local restaurado automaticamente.",
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(
                                        onClick = {
                                            clearEvalDraft(context, form.item.id)
                                            hasRestoredDraftBanner = false
                                        },
                                    ) {
                                        Text("Limpar")
                                    }
                                }
                            }
                        }
                    }

                    if (form.bannerMessage.isNotBlank()) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = form.bannerMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(14.dp),
                                )
                            }
                        }
                    }

                    val showingComments = hasCommentsTab && selectedTabIndex == form.dimensions.size
                    if (showingComments) {
                        item {
                            ExpressiveSectionTitle("Comentários Opcionais", "${form.commentFields.size} campo(s)")
                        }
                        items(form.commentFields, key = { it.fieldName }) { field ->
                            val currentVal = commentAnswers[field.fieldName].orEmpty()
                            Surface(
                                shape = RoundedCornerShape(22.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = field.label,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    if (form.isReadOnly) {
                                        Text(
                                            text = currentVal.ifBlank { "Sem comentário registrado." },
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    } else {
                                        OutlinedTextField(
                                            value = currentVal,
                                            onValueChange = { next ->
                                                if (next.length <= field.maxLength) {
                                                    commentAnswers[field.fieldName] = next
                                                }
                                            },
                                            placeholder = { Text("Escreva seu comentário (opcional)...") },
                                            supportingText = { Text("${currentVal.length}/${field.maxLength} caracteres") },
                                            minLines = 2,
                                            maxLines = 5,
                                            shape = RoundedCornerShape(16.dp),
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        val activeDim = form.dimensions.getOrNull(selectedTabIndex) ?: form.dimensions.first()
                        if (activeDim.subtitle.isNotBlank()) {
                            item {
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = activeDim.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.padding(14.dp),
                                    )
                                }
                            }
                        }

                        itemsIndexed(activeDim.questions, key = { idx, q -> "${activeDim.id}_q_$idx" }) { idx, question ->
                            EvaluationQuestionCard(
                                index = idx + 1,
                                question = question,
                                isReadOnly = form.isReadOnly,
                                highlightMissing = highlightMissing,
                                selectAnswers = selectAnswers,
                                multiAnswers = multiAnswers,
                                commentAnswers = commentAnswers,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EvaluationQuestionCard(
    index: Int,
    question: EvaluationQuestion,
    isReadOnly: Boolean,
    highlightMissing: Boolean,
    selectAnswers: MutableMap<String, String>,
    multiAnswers: MutableMap<String, Set<String>>,
    commentAnswers: MutableMap<String, String>,
) {
    val isMissingAnswer = if (isReadOnly) {
        false
    } else if (question.isMultipleChoice && question.multiFieldName.isNotBlank()) {
        val selected = multiAnswers[question.multiFieldName].orEmpty()
        selected.isEmpty() || question.options.any { opt ->
            opt.textFieldName.isNotBlank() && opt.value in selected && commentAnswers[opt.textFieldName].isNullOrBlank()
        }
    } else {
        question.fields.any { f -> selectAnswers[f.fieldName].isNullOrBlank() }
    }
    val showErrorState = highlightMissing && isMissingAnswer

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = if (showErrorState) BorderStroke(1.5.dp, MaterialTheme.colorScheme.error) else null,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (showErrorState) {
                    StatusPill(
                        text = "Pendente",
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
                StatusPill(
                    text = question.number.ifBlank { "$index." },
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Text(
                    text = question.text,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
            }

            if (question.isMultipleChoice && question.multiFieldName.isNotBlank()) {
                val selectedSet = multiAnswers[question.multiFieldName].orEmpty()
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    question.options.forEach { opt ->
                        val checked = opt.value in selectedSet
                        val hasTextField = opt.textFieldName.isNotBlank()
                        val textVal = if (hasTextField) commentAnswers[opt.textFieldName].orEmpty() else ""

                        Surface(
                            onClick = {
                                if (!isReadOnly) {
                                    val next = selectedSet.toMutableSet()
                                    if (checked) {
                                        next.remove(opt.value)
                                        if (hasTextField) commentAnswers[opt.textFieldName] = ""
                                    } else {
                                        next.add(opt.value)
                                    }
                                    multiAnswers[question.multiFieldName] = next
                                }
                            },
                            enabled = !isReadOnly,
                            shape = RoundedCornerShape(14.dp),
                            color = if (checked) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Checkbox(
                                        checked = checked,
                                        onCheckedChange = if (isReadOnly) null else { isChecked ->
                                            val next = selectedSet.toMutableSet()
                                            if (isChecked) {
                                                next.add(opt.value)
                                            } else {
                                                next.remove(opt.value)
                                                if (hasTextField) commentAnswers[opt.textFieldName] = ""
                                            }
                                            multiAnswers[question.multiFieldName] = next
                                        },
                                    )
                                    Text(
                                        text = opt.label,
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                if (hasTextField && (checked || textVal.isNotBlank())) {
                                    OutlinedTextField(
                                        value = textVal,
                                        onValueChange = { next ->
                                            if (!isReadOnly && next.length <= opt.textFieldMaxLength) {
                                                commentAnswers[opt.textFieldName] = next
                                                if (next.isNotBlank() && opt.value !in selectedSet) {
                                                    multiAnswers[question.multiFieldName] = selectedSet + opt.value
                                                }
                                            }
                                        },
                                        enabled = !isReadOnly,
                                        singleLine = true,
                                        placeholder = { Text("Descreva sua resposta / sugestão...") },
                                        supportingText = { Text("${textVal.length}/${opt.textFieldMaxLength} caracteres") },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 14.dp, end = 14.dp, bottom = 10.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            } else if (question.fields.size == 1) {
                val field = question.fields.first()
                val currentVal = selectAnswers[field.fieldName].orEmpty()
                if (isReadOnly) {
                    val label = question.options.firstOrNull { it.value == currentVal }?.label
                        ?: currentVal.ifBlank { "Não respondida" }
                    StatusPill(
                        text = "Resposta: $label",
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                } else {
                    ScaleOptionChipRow(
                        options = question.options,
                        selectedValue = currentVal,
                        onSelect = { selectAnswers[field.fieldName] = it },
                    )
                }
            } else {
                // Matriz por turma/docente (ex.: Avaliação do Professor pelo Aluno)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    question.fields.forEach { field ->
                        val currentVal = selectAnswers[field.fieldName].orEmpty()
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        if (field.columnLabel.isNotBlank()) {
                                            Text(
                                                text = field.columnLabel,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                        if (field.teacherName.isNotBlank()) {
                                            Text(
                                                text = field.teacherName,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    if (currentVal.isNotBlank()) {
                                        val lbl = question.options.firstOrNull { it.value == currentVal }?.label ?: currentVal
                                        StatusPill(
                                            text = "Nota: $lbl",
                                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                        )
                                    }
                                }
                                if (!isReadOnly) {
                                    ScaleOptionChipRow(
                                        options = question.options,
                                        selectedValue = currentVal,
                                        onSelect = { selectAnswers[field.fieldName] = it },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScaleOptionChipRow(
    options: List<EvaluationScaleOption>,
    selectedValue: String,
    onSelect: (String) -> Unit,
) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(options, key = { it.value }) { opt ->
            val selected = opt.value == selectedValue
            FilterChip(
                selected = selected,
                onClick = { onSelect(opt.value) },
                label = {
                    Text(
                        text = opt.label,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    )
                },
                shape = CircleShape,
            )
        }
    }
}

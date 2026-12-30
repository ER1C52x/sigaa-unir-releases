package br.unir.sigaa.app.ui.screens

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import br.unir.sigaa.app.ui.components.ExpressiveEmptyState
import br.unir.sigaa.app.ui.components.ExpressiveRefreshIconButton
import br.unir.sigaa.app.ui.components.LinkifiedText
import br.unir.sigaa.app.ui.components.SegmentedSurfaceCard
import br.unir.sigaa.app.ui.components.StatusPill
import br.unir.sigaa.app.ui.components.rememberSigaaHaptics
import br.unir.sigaa.sdk.MailboxFolder
import br.unir.sigaa.sdk.MailboxMessageDetail
import br.unir.sigaa.sdk.MailboxMessageSummary
import java.text.Normalizer
import java.util.Locale

internal data class ComposeMailPreset(
    val recipient: String = "",
    val subject: String = "",
    val body: String = "",
)

private fun normalizeMailboxSearch(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFD)
        .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
        .lowercase(Locale.ROOT)
        .trim()

/**
 * Caixa Postal 100% reescrita na mesma estrutura oficial do SIGAA (`/cxpostal/caixa_postal.jsf`):
 * - Pastas: Caixa de entrada, Caixa de saída e Lixeira
 * - Busca de mensagens por assunto, remetente/destinatário ou data
 * - Seleção múltipla (Todos / Remover seleção), Marcar todas lidas e Limpar lixeira
 * - Paginação real e leitura completa da mensagem com anexos e resposta
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun MailboxModuleView(
    messages: List<MailboxMessageSummary>,
    folder: MailboxFolder,
    currentPage: Int,
    totalPages: Int,
    isLoading: Boolean,
    isActionBusy: Boolean,
    onChangeFolder: (MailboxFolder) -> Unit,
    onChangePage: (Int) -> Unit,
    onOpenMessage: (MailboxMessageSummary) -> Unit,
    onMarkAllRead: () -> Unit,
    onDeleteSelected: (List<MailboxMessageSummary>) -> Unit,
    onEmptyTrash: () -> Unit,
    onRefresh: () -> Unit,
) {
    val haptics = rememberSigaaHaptics()
    var searchQuery by remember { mutableStateOf("") }
    var selectionMode by remember(folder, currentPage) { mutableStateOf(false) }
    var selectedIds by remember(folder, currentPage) { mutableStateOf<Set<String>>(emptySet()) }
    var showConfirmDeleteSelected by remember { mutableStateOf(false) }
    var showConfirmEmptyTrash by remember { mutableStateOf(false) }

    val filteredMessages = remember(messages, searchQuery) {
        val q = normalizeMailboxSearch(searchQuery)
        if (q.isBlank()) {
            messages
        } else {
            messages.filter { msg ->
                normalizeMailboxSearch(msg.subject).contains(q) ||
                    normalizeMailboxSearch(msg.sender).contains(q) ||
                    normalizeMailboxSearch(msg.senderDisplayName).contains(q) ||
                    normalizeMailboxSearch(msg.date).contains(q)
            }
        }
    }

    val unreadCount = remember(messages, folder) {
        if (folder == MailboxFolder.INBOX) messages.count { it.isUnread } else 0
    }

    val selectedMessages = remember(filteredMessages, selectedIds) {
        filteredMessages.filter { it.id in selectedIds }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 1. Pastas oficiais do SIGAA: Caixa de entrada | Caixa de saída | Lixeira
        item(key = "mailbox_folders") {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                val folderLabels = listOf(
                    MailboxFolder.INBOX to "Entrada",
                    MailboxFolder.SENT to "Saída",
                    MailboxFolder.TRASH to "Lixeira",
                )
                folderLabels.forEachIndexed { idx, (f, label) ->
                    SegmentedButton(
                        selected = folder == f,
                        onClick = {
                            if (folder != f) {
                                haptics.select()
                                selectionMode = false
                                selectedIds = emptySet()
                                onChangeFolder(f)
                            }
                        },
                        shape = SegmentedButtonDefaults.itemShape(idx, folderLabels.size),
                    ) {
                        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        // 2. Campo de busca ("Buscar Mensagem")
        item(key = "mailbox_search") {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Buscar mensagem por assunto ou remetente...") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotBlank()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Limpar busca")
                        }
                    }
                },
                singleLine = true,
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        // 3. Barra de ações (Seleção múltipla / Marcar todas lidas / Limpar lixeira)
        item(key = "mailbox_toolbar") {
            if (selectionMode) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            val allSelected = filteredMessages.isNotEmpty() &&
                                filteredMessages.all { it.id in selectedIds }
                            Checkbox(
                                checked = allSelected,
                                onCheckedChange = { checked ->
                                    haptics.select()
                                    selectedIds = if (checked) {
                                        filteredMessages.map { it.id }.toSet()
                                    } else {
                                        emptySet()
                                    }
                                },
                            )
                            Text(
                                text = "${selectedMessages.size} selecionada(s)",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            FilledTonalButton(
                                onClick = { showConfirmDeleteSelected = true },
                                enabled = selectedMessages.isNotEmpty() && !isActionBusy,
                                shape = CircleShape,
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = MaterialTheme.colorScheme.errorContainer,
                                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                if (isActionBusy) {
                                    LoadingIndicator(modifier = Modifier.size(16.dp))
                                } else {
                                    Icon(Icons.Rounded.DeleteOutline, null, Modifier.size(16.dp))
                                }
                                Spacer(Modifier.width(4.dp))
                                Text("Remover")
                            }
                            IconButton(
                                onClick = {
                                    selectionMode = false
                                    selectedIds = emptySet()
                                },
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = "Cancelar seleção")
                            }
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = buildString {
                            append(
                                when (folder) {
                                    MailboxFolder.INBOX -> "Caixa de entrada"
                                    MailboxFolder.SENT -> "Caixa de saída"
                                    MailboxFolder.TRASH -> "Lixeira"
                                }
                            )
                            append(" (${filteredMessages.size})")
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (folder == MailboxFolder.INBOX && unreadCount > 0) {
                            TextButton(
                                onClick = {
                                    haptics.tap()
                                    onMarkAllRead()
                                },
                                enabled = !isActionBusy,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Icon(Icons.Rounded.DoneAll, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Ler todas", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                        if (folder == MailboxFolder.TRASH && messages.isNotEmpty()) {
                            TextButton(
                                onClick = {
                                    haptics.tap()
                                    showConfirmEmptyTrash = true
                                },
                                enabled = !isActionBusy,
                                colors = ButtonDefaults.textButtonColors(
                                    contentColor = MaterialTheme.colorScheme.error,
                                ),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Icon(Icons.Rounded.DeleteSweep, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Limpar lixeira", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                        if (filteredMessages.isNotEmpty()) {
                            TextButton(
                                onClick = {
                                    haptics.select()
                                    selectionMode = true
                                    selectedIds = emptySet()
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Icon(Icons.Rounded.CheckBox, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Selecionar", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        }

        // 4. Estado de carregamento / vazio / lista fiel às mensagens do SIGAA
        if (isLoading && messages.isEmpty()) {
            item(key = "mailbox_loading") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        LoadingIndicator()
                        Text(
                            text = "Carregando Caixa Postal do SIGAA...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else if (filteredMessages.isEmpty()) {
            item(key = "mailbox_empty") {
                ExpressiveEmptyState(
                    icon = when (folder) {
                        MailboxFolder.INBOX -> Icons.Rounded.Inbox
                        MailboxFolder.SENT -> Icons.AutoMirrored.Rounded.Send
                        MailboxFolder.TRASH -> Icons.Rounded.DeleteOutline
                    },
                    title = if (searchQuery.isNotBlank()) {
                        "Nenhuma mensagem encontrada"
                    } else {
                        when (folder) {
                            MailboxFolder.INBOX -> "Caixa de entrada vazia"
                            MailboxFolder.SENT -> "Nenhuma mensagem enviada"
                            MailboxFolder.TRASH -> "Lixeira vazia"
                        }
                    },
                    subtitle = if (searchQuery.isNotBlank()) {
                        "Tente buscar por outra palavra no assunto ou remetente."
                    } else {
                        "Toque em atualizar para sincronizar com o SIGAA."
                    },
                    actionLabel = if (searchQuery.isNotBlank()) "Limpar busca" else "Atualizar",
                    onAction = {
                        if (searchQuery.isNotBlank()) searchQuery = "" else onRefresh()
                    },
                )
            }
        } else {
            itemsIndexed(
                items = filteredMessages,
                key = { idx, m -> "${folder.name}_${currentPage}_${m.id}_$idx" },
            ) { index, msg ->
                val isSelected = msg.id in selectedIds
                val displayPerson = msg.senderDisplayName.ifBlank { msg.sender }
                val personPrefix = if (folder == MailboxFolder.SENT) "Para: " else ""

                SegmentedSurfaceCard(
                    index = index,
                    totalCount = filteredMessages.size,
                    containerColor = when {
                        isSelected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                        msg.isUnread -> MaterialTheme.colorScheme.surfaceContainerHigh
                        else -> MaterialTheme.colorScheme.surfaceContainerLow
                    },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .combinedClickable(
                                onClick = {
                                    if (selectionMode) {
                                        haptics.select()
                                        selectedIds = if (isSelected) selectedIds - msg.id else selectedIds + msg.id
                                    } else {
                                        haptics.tap()
                                        onOpenMessage(msg)
                                    }
                                },
                                onLongClick = {
                                    haptics.confirm()
                                    selectionMode = true
                                    selectedIds = selectedIds + msg.id
                                },
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (selectionMode) {
                            Checkbox(
                                checked = isSelected,
                                onCheckedChange = { checked ->
                                    haptics.select()
                                    selectedIds = if (checked) selectedIds + msg.id else selectedIds - msg.id
                                },
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (msg.isUnread) MaterialTheme.colorScheme.primaryContainer
                                        else MaterialTheme.colorScheme.surfaceContainerHighest
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = if (msg.isUnread) Icons.Rounded.MarkEmailUnread else Icons.Rounded.Drafts,
                                    contentDescription = if (msg.isUnread) "Não lida" else "Lida",
                                    tint = if (msg.isUnread) MaterialTheme.colorScheme.onPrimaryContainer
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = msg.subject,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = if (msg.isUnread) FontWeight.ExtraBold else FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (msg.hasAttachment) {
                                    Icon(
                                        imageVector = Icons.Rounded.AttachFile,
                                        contentDescription = "Possui anexo",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }

                            Text(
                                text = "$personPrefix$displayPerson",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = if (msg.isUnread) FontWeight.SemiBold else FontWeight.Normal,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = msg.date,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                                )
                                if (msg.isUnread) {
                                    StatusPill(
                                        text = "Nova",
                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                }
                            }
                        }

                        if (!selectionMode) {
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }

        // 5. Paginação real do SIGAA (quando há mais de 1 página)
        if (totalPages > 1) {
            item(key = "mailbox_pagination") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = {
                            haptics.tap()
                            onChangePage((currentPage - 1).coerceAtLeast(0))
                        },
                        enabled = currentPage > 0 && !isLoading,
                        shape = CircleShape,
                    ) {
                        Icon(Icons.Rounded.ChevronLeft, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Anterior")
                    }
                    Text(
                        text = "Página ${currentPage + 1} de $totalPages",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = {
                            haptics.tap()
                            onChangePage((currentPage + 1).coerceAtMost(totalPages - 1))
                        },
                        enabled = currentPage + 1 < totalPages && !isLoading,
                        shape = CircleShape,
                    ) {
                        Text("Próxima")
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Rounded.ChevronRight, null, Modifier.size(18.dp))
                    }
                }
            }
        }
    }

    if (showConfirmDeleteSelected) {
        AlertDialog(
            onDismissRequest = { showConfirmDeleteSelected = false },
            icon = { Icon(Icons.Rounded.DeleteOutline, null, tint = MaterialTheme.colorScheme.error) },
            title = {
                Text(
                    if (folder == MailboxFolder.TRASH) "Excluir definitivamente?"
                    else "Remover seleção?"
                )
            },
            text = {
                Text(
                    if (folder == MailboxFolder.TRASH) {
                        "As ${selectedMessages.size} mensagem(ns) selecionada(s) serão apagadas permanentemente da Lixeira do SIGAA."
                    } else {
                        "As ${selectedMessages.size} mensagem(ns) selecionada(s) serão movidas para a Lixeira."
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showConfirmDeleteSelected = false
                        val toDelete = selectedMessages.toList()
                        selectionMode = false
                        selectedIds = emptySet()
                        onDeleteSelected(toDelete)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text("Confirmar")
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmDeleteSelected = false }) { Text("Cancelar") }
            },
        )
    }

    if (showConfirmEmptyTrash) {
        AlertDialog(
            onDismissRequest = { showConfirmEmptyTrash = false },
            icon = { Icon(Icons.Rounded.DeleteSweep, null, tint = MaterialTheme.colorScheme.error) },
            title = { Text("Esvaziar Lixeira?") },
            text = { Text("Todas as mensagens da Lixeira serão excluídas permanentemente no SIGAA.") },
            confirmButton = {
                Button(
                    onClick = {
                        showConfirmEmptyTrash = false
                        onEmptyTrash()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text("Esvaziar")
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmEmptyTrash = false }) { Text("Cancelar") }
            },
        )
    }
}

/**
 * Leitura completa da mensagem da Caixa Postal (estrutura fiel a `lerMsg` do SIGAA).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MailboxMessageDetailSheet(
    summary: MailboxMessageSummary,
    detail: MailboxMessageDetail?,
    folder: MailboxFolder,
    isLoading: Boolean,
    isActionBusy: Boolean,
    busyFileKeys: Set<String>,
    onReply: (recipientLogin: String, replySubject: String) -> Unit,
    onDelete: (MailboxMessageSummary) -> Unit,
    onPreviewAttachment: (MailboxMessageSummary) -> Unit,
    onDownloadAttachment: (MailboxMessageSummary) -> Unit,
    onDismiss: () -> Unit,
) {
    val haptics = rememberSigaaHaptics()
    var showConfirmDelete by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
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
            Text(
                text = detail?.subject?.ifBlank { summary.subject } ?: summary.subject,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.ExtraBold,
            )

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "De: ${detail?.sender?.ifBlank { null } ?: summary.senderDisplayName.ifBlank { summary.sender }}",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (!detail?.unit.isNullOrBlank()) {
                        Text(
                            text = "Unidade: ${detail!!.unit}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!detail?.recipient.isNullOrBlank()) {
                        Text(
                            text = "Para: ${detail!!.recipient}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = "Data: ${detail?.date?.ifBlank { summary.date } ?: summary.date}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (isLoading && detail == null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        LoadingIndicator()
                        Text(
                            "Carregando conteúdo completo da mensagem...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    LinkifiedText(
                        text = detail?.body?.ifBlank { summary.subject } ?: summary.subject,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(16.dp),
                    )
                }

                val attName = detail?.attachmentName?.takeIf { it.isNotBlank() }
                    ?: if (summary.hasAttachment) "Anexo da mensagem" else null
                if (attName != null) {
                    val isPreviewBusy = "mail_attach:${summary.id}:true" in busyFileKeys
                    val isDownloadBusy = "mail_attach:${summary.id}:false" in busyFileKeys
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Icons.Rounded.AttachFile, null, tint = MaterialTheme.colorScheme.primary)
                                Text(
                                    text = attName,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilledTonalButton(
                                    onClick = { haptics.tap(); onPreviewAttachment(summary) },
                                    enabled = !isPreviewBusy && !isDownloadBusy,
                                    shape = CircleShape,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    if (isPreviewBusy) {
                                        LoadingIndicator(modifier = Modifier.size(16.dp))
                                    } else {
                                        Icon(Icons.Rounded.Visibility, null, Modifier.size(16.dp))
                                    }
                                    Spacer(Modifier.width(6.dp))
                                    Text("Visualizar")
                                }
                                OutlinedButton(
                                    onClick = { haptics.tap(); onDownloadAttachment(summary) },
                                    enabled = !isPreviewBusy && !isDownloadBusy,
                                    shape = CircleShape,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    if (isDownloadBusy) {
                                        LoadingIndicator(modifier = Modifier.size(16.dp))
                                    } else {
                                        Icon(Icons.Rounded.Download, null, Modifier.size(16.dp))
                                    }
                                    Spacer(Modifier.width(6.dp))
                                    Text("Baixar")
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (folder != MailboxFolder.TRASH) {
                    val replyLogin = summary.senderLogin
                        .ifBlank { summary.sender.substringBefore("/").substringBefore("(").trim() }
                    val baseSubject = (detail?.subject ?: summary.subject).trim()
                    val replySubject = if (baseSubject.startsWith("RES:", ignoreCase = true)) {
                        baseSubject
                    } else {
                        "RES: $baseSubject"
                    }
                    Button(
                        onClick = {
                            haptics.tap()
                            onReply(replyLogin, replySubject)
                        },
                        enabled = !isActionBusy,
                        shape = CircleShape,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Reply, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Responder")
                    }
                }
                OutlinedButton(
                    onClick = {
                        haptics.tap()
                        showConfirmDelete = true
                    },
                    enabled = !isActionBusy,
                    shape = CircleShape,
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                    modifier = Modifier.weight(1f),
                ) {
                    if (isActionBusy) {
                        LoadingIndicator(modifier = Modifier.size(16.dp))
                    } else {
                        Icon(Icons.Rounded.DeleteOutline, null, Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(if (folder == MailboxFolder.TRASH) "Apagar" else "Remover")
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }

    if (showConfirmDelete) {
        AlertDialog(
            onDismissRequest = { showConfirmDelete = false },
            icon = { Icon(Icons.Rounded.DeleteOutline, null, tint = MaterialTheme.colorScheme.error) },
            title = {
                Text(if (folder == MailboxFolder.TRASH) "Excluir definitivamente?" else "Remover mensagem?")
            },
            text = {
                Text(
                    if (folder == MailboxFolder.TRASH) {
                        "Esta mensagem será apagada permanentemente da Lixeira."
                    } else {
                        "A mensagem será movida para a Lixeira do SIGAA."
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showConfirmDelete = false
                        onDelete(summary)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text("Confirmar")
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmDelete = false }) { Text("Cancelar") }
            },
        )
    }
}

/**
 * Formulário de envio / resposta de mensagem da Caixa Postal (com anexo opcional e pré-visualização).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ComposeMailboxSheet(
    initialRecipient: String = "",
    initialSubject: String = "",
    isSending: Boolean,
    onPreviewLocalFile: (Uri, String) -> Unit = { _, _ -> },
    onSend: (recipient: String, subject: String, body: String, attachmentUri: Uri?) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = rememberSigaaHaptics()
    var recipient by remember(initialRecipient) { mutableStateOf(initialRecipient) }
    var subject by remember(initialSubject) { mutableStateOf(initialSubject) }
    var body by remember { mutableStateOf("") }
    var attachmentUri by remember { mutableStateOf<Uri?>(null) }
    var attachmentName by remember { mutableStateOf<String?>(null) }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            attachmentUri = uri
            attachmentName = runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "anexo"
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!isSending) onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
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
            Text(
                text = if (initialRecipient.isNotBlank()) "Responder Mensagem" else "Enviar Mensagem",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            OutlinedTextField(
                value = recipient,
                onValueChange = { recipient = it },
                label = { Text("Destinatário (login/usuário SIGAA)") },
                placeholder = { Text("Ex.: login ou CPF do destinatário") },
                singleLine = true,
                enabled = !isSending,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = subject,
                onValueChange = { subject = it },
                label = { Text("Assunto") },
                singleLine = true,
                enabled = !isSending,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = body,
                onValueChange = { body = it },
                label = { Text("Mensagem") },
                minLines = 4,
                maxLines = 8,
                enabled = !isSending,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            // Anexo opcional com pré-visualização antes do envio
            if (attachmentUri != null) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Rounded.AttachFile, null, tint = MaterialTheme.colorScheme.primary)
                        Text(
                            text = attachmentName ?: "Arquivo anexado",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = { onPreviewLocalFile(attachmentUri!!, attachmentName ?: "Anexo") },
                            contentPadding = PaddingValues(horizontal = 8.dp),
                        ) {
                            Text("Ver")
                        }
                        IconButton(
                            onClick = {
                                attachmentUri = null
                                attachmentName = null
                            },
                            enabled = !isSending,
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Remover anexo")
                        }
                    }
                }
            } else {
                OutlinedButton(
                    onClick = {
                        haptics.tap()
                        filePicker.launch(arrayOf("*/*"))
                    },
                    enabled = !isSending,
                    shape = CircleShape,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.AttachFile, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Anexar arquivo (opcional)")
                }
            }

            Button(
                onClick = {
                    haptics.confirm()
                    onSend(recipient.trim(), subject.trim(), body.trim(), attachmentUri)
                },
                enabled = !isSending && recipient.isNotBlank() && subject.isNotBlank() && body.isNotBlank(),
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
            ) {
                if (isSending) {
                    LoadingIndicator(
                        modifier = Modifier.size(20.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Enviando mensagem...")
                } else {
                    Icon(Icons.AutoMirrored.Rounded.Send, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Enviar via SIGAA")
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

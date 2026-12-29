package br.unir.sigaa.app.ui.screens

import android.app.Activity
import android.graphics.BitmapFactory
import android.net.Uri
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.FactCheck
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import br.unir.sigaa.app.MailboxChatThread
import br.unir.sigaa.app.MainUiState
import br.unir.sigaa.app.data.SessionPreferences
import br.unir.sigaa.app.ui.components.*
import br.unir.sigaa.sdk.*
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Locale


internal data class ComposeMailPreset(
    val recipient: String = "",
    val subject: String = "",
    val body: String = "",
)

internal data class ConversationGroup(
    val threadKey: String,
    val peerLogin: String,
    val peerDisplayName: String,
    val latestMessage: MailboxMessageSummary,
    val messages: List<MailboxMessageSummary>,
    val unreadCount: Int,
)

/**
 * Filtro preciso da Caixa Postal (v3.1+):
 * Filtra avisos automáticos/institucionais da UNIR pelo padrão de assunto
 * ("Mensagem enviada pela Coordenação...", "Comunicado sobre...") e órgãos centrais
 * (CPPIBIC, PROGRAD, PROCEA, PROPESQ, REITORIA, SISTEMA) — NUNCA bloqueando colegas/amigos
 * que usam CPF como login ou pertencem ao departamento do curso (ex.: DAARM/DCRM)!
 */
internal fun isInstitutionalMailboxMessage(msg: MailboxMessageSummary): Boolean {
    if (msg.isSentByMe) return false
    val lowerSubj = msg.subject.trim().lowercase()
    val lowerSender = msg.sender.trim().lowercase()
    val institutionalSubject =
        lowerSubj.startsWith("mensagem enviada pela coordenação") ||
            lowerSubj.startsWith("mensagem enviada pela coordenacao") ||
            lowerSubj.contains("mensagem enviada pela coordenação") ||
            lowerSubj.contains("mensagem enviada pela coordenacao") ||
            lowerSubj.startsWith("comunicado sobre") ||
            lowerSubj.startsWith("aviso institucional") ||
            lowerSubj.startsWith("comunicado institucional") ||
            lowerSubj.startsWith("boletim informativo") ||
            lowerSubj.startsWith("notificação automática") ||
            lowerSubj.startsWith("notificacao automatica")
    val centralAdminUnit =
        lowerSender.contains("cppibic") ||
            lowerSender.contains("prograd") ||
            lowerSender.contains("procea") ||
            lowerSender.contains("propesq") ||
            lowerSender.contains("reitoria") ||
            lowerSender.contains("nao-responda") ||
            lowerSender.contains("biblioteca central") ||
            lowerSender.contains("sistema")
    return institutionalSubject || centralAdminUnit
}

private fun resolveDisplaySender(msg: MailboxMessageSummary): Pair<String, String> {
    val login = msg.senderLogin.ifBlank { msg.sender.substringBefore("/").substringBefore("(").trim() }.trim()
    val display = msg.senderDisplayName.ifBlank {
        if (login.any { it.isLetter() } && !login.all { it.isDigit() }) {
            login
        } else {
            msg.sender.ifBlank { "Contato SIGAA" }
        }
    }
    return login to display
}

/**
 * Agrupamento seguro e estrito de conversas (v3.2):
 * - Nunca agrupa mensagens com `peerLogin` vazio, múltiplos destinatários (`,` / `;`) ou avisos
 *   institucionais/lixeira no mesmo chat, eliminando mistura entre conversas diferentes.
 * - Agrupa em formato de Chat apenas mensagens pessoais com o mesmo `peerLogin` válido e único.
 */
internal fun buildConversationGroups(
    displayed: List<MailboxMessageSummary>,
    sentMessages: List<MailboxMessageSummary>,
    folder: MailboxFolder,
    hideInstitutional: Boolean,
): List<ConversationGroup> {
    val pool = if (folder == MailboxFolder.INBOX && hideInstitutional) {
        (displayed + sentMessages).distinctBy { it.id }
    } else {
        displayed.distinctBy { it.id }
    }

    return pool.groupBy { msg ->
        val (login, _) = resolveDisplaySender(msg)
        val cleanLogin = login.trim().lowercase()
        val isSinglePersonalPeer = cleanLogin.isNotBlank() &&
            !cleanLogin.contains(",") &&
            !cleanLogin.contains(";") &&
            !cleanLogin.contains(" ") &&
            folder != MailboxFolder.TRASH &&
            !isInstitutionalMailboxMessage(msg)

        if (isSinglePersonalPeer) {
            "peer_$cleanLogin"
        } else {
            "msg_${msg.id}"
        }
    }.map { (threadKey, grpMsgs) ->
        val deduped = grpMsgs.distinctBy { it.id }
        val latest = deduped.first()
        val (login, display) = deduped
            .map { resolveDisplaySender(it) }
            .firstOrNull { (_, d) -> d.any { c -> c.isLetter() } && !d.contains("/") }
            ?: resolveDisplaySender(latest)
        ConversationGroup(
            threadKey = threadKey,
            peerLogin = login,
            peerDisplayName = display,
            latestMessage = latest,
            messages = deduped,
            unreadCount = deduped.count { it.isUnread && !it.isSentByMe },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MailboxModuleView(
    messages: List<MailboxMessageSummary>,
    sentMessages: List<MailboxMessageSummary>,
    folder: MailboxFolder,
    currentPage: Int,
    totalPages: Int,
    isActionBusy: Boolean,
    onChangeFolder: (MailboxFolder) -> Unit,
    onChangePage: (Int) -> Unit,
    onMarkAllRead: () -> Unit,
    onEmptyTrash: () -> Unit,
    onDeleteMessageQuick: (MailboxMessageSummary) -> Unit = {},
    onRefresh: () -> Unit,
    onOpenConversation: (threadKey: String, peerLogin: String, peerDisplayName: String, messages: List<MailboxMessageSummary>) -> Unit,
) {
    val haptics = rememberSigaaHaptics()
    var hideInstitutional by remember { mutableStateOf(true) }
    var showEmptyTrashConfirm by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    val personalMessages = remember(messages) { messages.filterNot { isInstitutionalMailboxMessage(it) } }
    val institutionalCount = remember(messages, personalMessages) { messages.size - personalMessages.size }
    val displayed = if (hideInstitutional && folder == MailboxFolder.INBOX) personalMessages else messages

    val allConversations = remember(displayed, sentMessages, folder, hideInstitutional) {
        buildConversationGroups(displayed, sentMessages, folder, hideInstitutional)
    }
    val conversations = remember(allConversations, searchQuery) {
        if (searchQuery.isBlank()) {
            allConversations
        } else {
            allConversations.mapNotNull { conv ->
                val subjects = conv.messages.joinToString(" ") { it.subject }
                val senders = conv.messages.joinToString(" ") { it.sender }
                val score = br.unir.sigaa.app.data.FlexibleSearchMatcher.scoreMatch(
                    query = searchQuery,
                    primary = conv.peerDisplayName,
                    conv.peerLogin,
                    subjects,
                    senders,
                )
                if (score > 0) score to conv else null
            }.sortedByDescending { it.first }.map { it.second }
        }
    }

    if (showEmptyTrashConfirm) {
        AlertDialog(
            onDismissRequest = { showEmptyTrashConfirm = false },
            icon = { Icon(Icons.Rounded.DeleteForever, null, tint = MaterialTheme.colorScheme.error) },
            title = { Text("Esvaziar Lixeira?") },
            text = {
                Text("Todas as mensagens da Lixeira da Caixa Postal do SIGAA serão excluídas permanentemente. Esta ação não pode ser desfeita.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showEmptyTrashConfirm = false
                        onEmptyTrash()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text("Esvaziar tudo")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEmptyTrashConfirm = false }) {
                    Text("Cancelar")
                }
            },
        )
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "mailbox_search") {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Buscar por pessoa ou assunto...") },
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
        item {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                MailboxFolder.entries.forEachIndexed { idx, f ->
                    SegmentedButton(
                        selected = folder == f,
                        onClick = { onChangeFolder(f) },
                        shape = SegmentedButtonDefaults.itemShape(idx, MailboxFolder.entries.size),
                    ) {
                        Text(f.label)
                    }
                }
            }
        }

        if (folder == MailboxFolder.INBOX) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilterChip(
                        selected = hideInstitutional,
                        onClick = { hideInstitutional = true },
                        label = { Text("Pessoais (${personalMessages.size})") },
                        leadingIcon = if (hideInstitutional) {
                            { Icon(Icons.Rounded.Check, null, Modifier.size(16.dp)) }
                        } else null,
                        shape = CircleShape,
                    )
                    FilterChip(
                        selected = !hideInstitutional,
                        onClick = { hideInstitutional = false },
                        label = { Text("Todas incl. UNIR (${messages.size})") },
                        leadingIcon = if (!hideInstitutional) {
                            { Icon(Icons.Rounded.Check, null, Modifier.size(16.dp)) }
                        } else null,
                        shape = CircleShape,
                    )
                }
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${conversations.size} conversa(s)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(
                        onClick = onMarkAllRead,
                        enabled = !isActionBusy && messages.isNotEmpty(),
                    ) {
                        if (isActionBusy) {
                            LoadingIndicator(modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                        } else {
                            Icon(Icons.Rounded.DoneAll, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                        }
                        Text("Marcar todas lidas")
                    }
                }
            }
        } else if (folder == MailboxFolder.TRASH) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${messages.size} item(ns) na Lixeira",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FilledTonalButton(
                        onClick = { showEmptyTrashConfirm = true },
                        enabled = !isActionBusy && messages.isNotEmpty(),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        ),
                        shape = CircleShape,
                    ) {
                        if (isActionBusy) {
                            LoadingIndicator(modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                        } else {
                            Icon(Icons.Rounded.DeleteForever, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                        }
                        Text("Esvaziar Lixeira")
                    }
                }
            }
        }

        if (conversations.isEmpty()) {
            item {
                ExpressiveEmptyState(
                    icon = Icons.Rounded.MarkEmailRead,
                    title = if (hideInstitutional && folder == MailboxFolder.INBOX && institutionalCount > 0) {
                        "Nenhuma conversa pessoal"
                    } else {
                        "Pasta ${folder.label} vazia"
                    },
                    subtitle = if (hideInstitutional && folder == MailboxFolder.INBOX && institutionalCount > 0) {
                        "$institutionalCount comunicado(s) da Coordenação/UNIR ocultados. Toque em \"Todas incl. UNIR\" acima se quiser consultá-los."
                    } else {
                        "Toque em \"Nova Conversa\" para enviar uma mensagem para um colega ou docente."
                    },
                    actionLabel = if (hideInstitutional && folder == MailboxFolder.INBOX && institutionalCount > 0) "Ver avisos da UNIR" else "Atualizar",
                    onAction = if (hideInstitutional && folder == MailboxFolder.INBOX && institutionalCount > 0) {
                        { hideInstitutional = false }
                    } else onRefresh,
                )
            }
        } else {
            itemsIndexed(conversations, key = { idx, c -> "${folder.name}_${c.threadKey}_$idx" }) { idx, conv ->
                val initials = remember(conv.peerDisplayName) {
                    conv.peerDisplayName.split(" ")
                        .filter { it.any { c -> c.isLetter() } }
                        .take(2)
                        .joinToString("") { it.first().uppercase() }
                        .ifBlank { conv.peerDisplayName.take(2).uppercase() }
                }
                val dismissState = rememberSwipeToDismissBoxState()
                LaunchedEffect(dismissState.currentValue) {
                    if (dismissState.currentValue == SwipeToDismissBoxValue.EndToStart) {
                        if (!isActionBusy) {
                            haptics.gestureThreshold()
                            onDeleteMessageQuick(conv.latestMessage)
                        } else {
                            dismissState.snapTo(SwipeToDismissBoxValue.Settled)
                        }
                    }
                }
                SwipeToDismissBox(
                    state = dismissState,
                    enableDismissFromStartToEnd = false,
                    backgroundContent = {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(segmentedItemShape(idx, conversations.size))
                                .background(MaterialTheme.colorScheme.errorContainer)
                                .padding(horizontal = 20.dp),
                            contentAlignment = Alignment.CenterEnd,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = if (folder == MailboxFolder.TRASH) "Excluir" else "Lixeira",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                                Icon(
                                    Icons.Rounded.DeleteOutline,
                                    contentDescription = "Mover para lixeira",
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                )
                            }
                        }
                    },
                ) {
                    SegmentedSurfaceCard(
                        index = idx,
                        totalCount = conversations.size,
                        onClick = {
                            haptics.tap()
                            onOpenConversation(conv.threadKey, conv.peerLogin, conv.peerDisplayName, conv.messages)
                        },
                        containerColor = if (conv.unreadCount > 0) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                    ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(46.dp)
                                .clip(CircleShape)
                                .background(
                                    if (conv.unreadCount > 0) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.secondaryContainer
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = initials,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (conv.unreadCount > 0) MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = conv.peerDisplayName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = conv.latestMessage.date,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = buildString {
                                        if (conv.latestMessage.isSentByMe) append("Você: ")
                                        append(conv.latestMessage.subject)
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = if (conv.unreadCount > 0) FontWeight.SemiBold else FontWeight.Normal,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (conv.unreadCount > 0) {
                                    Spacer(Modifier.width(8.dp))
                                    Badge { Text("${conv.unreadCount}") }
                                } else if (conv.messages.size > 1) {
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "${conv.messages.size} msgs",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                    }
                }
                }
            }
        }

        if (totalPages > 1) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilledTonalButton(
                        onClick = { onChangePage((currentPage - 1).coerceAtLeast(0)) },
                        enabled = currentPage > 0,
                        shape = CircleShape,
                    ) {
                        Icon(Icons.Rounded.ChevronLeft, null, Modifier.size(18.dp))
                        Text("Anterior")
                    }
                    Text(
                        text = "Página ${currentPage + 1} de $totalPages",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    FilledTonalButton(
                        onClick = { onChangePage((currentPage + 1).coerceAtMost(totalPages - 1)) },
                        enabled = currentPage + 1 < totalPages,
                        shape = CircleShape,
                    ) {
                        Text("Próxima")
                        Icon(Icons.Rounded.ChevronRight, null, Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

/**
 * Visualização de conversa da Caixa Postal em formato de Chat:
 * - Balões recebidos à esquerda, balões enviados por você à direita
 * - Opção no topo para excluir a conversa inteira com confirmação
 * - Barra inferior fixa de digitação + envio real usando `sendMailboxMessage` por baixo dos panos
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MailboxChatScreen(
    thread: MailboxChatThread,
    isTrashFolder: Boolean,
    isActionBusy: Boolean,
    busyFileKeys: Set<String> = emptySet(),
    onBack: () -> Unit,
    onSend: (subject: String, body: String, attachmentUri: Uri?) -> Unit,
    onDownloadAttachment: (MailboxMessageSummary) -> Unit,
    onDeleteMessage: (MailboxMessageSummary) -> Unit,
    onDeleteConversation: () -> Unit,
) {
    val haptics = rememberSigaaHaptics()
    var messageInput by remember { mutableStateOf("") }
    var attachedUri by remember { mutableStateOf<Uri?>(null) }
    var showDeleteConversationDialog by remember { mutableStateOf(false) }
    var showInChatSearch by remember { mutableStateOf(false) }
    var inChatQuery by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    val attachPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            haptics.confirm()
            attachedUri = uri
        }
    }

    val visibleMessages = remember(thread.messages, inChatQuery) {
        val q = inChatQuery.trim().lowercase()
        if (q.isBlank()) thread.messages
        else thread.messages.filter {
            it.body.orEmpty().lowercase().contains(q) || it.subject.lowercase().contains(q)
        }
    }

    LaunchedEffect(visibleMessages.size) {
        if (visibleMessages.isNotEmpty() && inChatQuery.isBlank()) {
            listState.animateScrollToItem(visibleMessages.lastIndex)
        }
    }

    val lastSubject = thread.messages.lastOrNull()?.subject.orEmpty()
    val replySubject = remember(lastSubject) {
        when {
            lastSubject.isBlank() -> "Mensagem via SIGAA UNIR"
            lastSubject.startsWith("Re:", ignoreCase = true) -> lastSubject
            else -> "Re: $lastSubject"
        }
    }

    if (showDeleteConversationDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteConversationDialog = false },
            icon = { Icon(Icons.Rounded.DeleteSweep, null, tint = MaterialTheme.colorScheme.error) },
            title = { Text("Excluir conversa inteira?") },
            text = {
                Text(
                    if (isTrashFolder) {
                        "As ${thread.messages.size} mensagem(ns) desta conversa serão excluídas definitivamente da Lixeira."
                    } else {
                        "Todas as ${thread.messages.size} mensagem(ns) desta conversa com ${thread.peerDisplayName} serão movidas para a Lixeira do SIGAA."
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        haptics.reject()
                        showDeleteConversationDialog = false
                        onDeleteConversation()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text("Excluir conversa")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConversationDialog = false }) {
                    Text("Cancelar")
                }
            },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = { haptics.tap(); onBack() }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Voltar")
                    }
                },
                title = {
                    Column {
                        Text(
                            text = thread.peerDisplayName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (thread.peerLogin.isNotBlank() && thread.peerLogin != thread.peerDisplayName) {
                            Text(
                                text = "Usuário SIGAA: ${thread.peerLogin}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            haptics.tap()
                            showInChatSearch = !showInChatSearch
                            if (!showInChatSearch) inChatQuery = ""
                        },
                    ) {
                        Icon(
                            if (showInChatSearch) Icons.Rounded.Close else Icons.Rounded.Search,
                            contentDescription = "Buscar na conversa",
                        )
                    }
                    IconButton(
                        onClick = { haptics.tap(); showDeleteConversationDialog = true },
                        enabled = !isActionBusy && thread.messages.isNotEmpty(),
                    ) {
                        Icon(
                            Icons.Rounded.DeleteSweep,
                            contentDescription = "Excluir conversa inteira",
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
            )
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                tonalElevation = 4.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding(),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (attachedUri != null) {
                        Row(
                            modifier = Modifier
                                .widthIn(max = 860.dp)
                                .fillMaxWidth()
                                .padding(start = 14.dp, end = 14.dp, top = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            InputChip(
                                selected = true,
                                onClick = {
                                    haptics.tap()
                                    attachedUri = null
                                },
                                label = {
                                    Text(
                                        text = attachedUri?.lastPathSegment?.takeLast(28) ?: "Arquivo anexado",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                leadingIcon = { Icon(Icons.Rounded.AttachFile, null, Modifier.size(16.dp)) },
                                trailingIcon = { Icon(Icons.Rounded.Close, "Remover anexo", Modifier.size(16.dp)) },
                            )
                        }
                    }
                    Row(
                        modifier = Modifier
                            .widthIn(max = 860.dp)
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilledTonalIconButton(
                            onClick = {
                                haptics.tap()
                                attachPicker.launch(arrayOf("*/*"))
                            },
                            enabled = !thread.isSending,
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(Icons.Rounded.AttachFile, contentDescription = "Anexar arquivo")
                        }
                        OutlinedTextField(
                            value = messageInput,
                            onValueChange = { messageInput = it },
                            placeholder = { Text("Escrever mensagem...") },
                            maxLines = 4,
                            shape = RoundedCornerShape(24.dp),
                            modifier = Modifier.weight(1f),
                        )
                        FilledIconButton(
                            onClick = {
                                val text = messageInput.trim()
                                val att = attachedUri
                                if (text.isNotBlank() || att != null) {
                                    haptics.confirm()
                                    messageInput = ""
                                    attachedUri = null
                                    onSend(replySubject, text, att)
                                }
                            },
                            enabled = !thread.isSending && (messageInput.isNotBlank() || attachedUri != null),
                            modifier = Modifier.size(50.dp),
                        ) {
                            if (thread.isSending) {
                                LoadingIndicator(modifier = Modifier.size(20.dp), color = MaterialTheme.colorScheme.onPrimary)
                            } else {
                                Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Enviar")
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
            if (showInChatSearch) {
                OutlinedTextField(
                    value = inChatQuery,
                    onValueChange = { inChatQuery = it },
                    placeholder = { Text("Filtrar mensagens desta conversa...") },
                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    singleLine = true,
                    shape = CircleShape,
                    modifier = Modifier
                        .widthIn(max = 860.dp)
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .widthIn(max = 860.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (thread.isLoading) {
                    item {
                        LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
                itemsIndexed(visibleMessages, key = { idx, b -> "${b.summary.id}_$idx" }) { _, bubble ->
                val isMe = bubble.isFromMe
                val bubbleShape = RoundedCornerShape(
                    topStart = 20.dp,
                    topEnd = 20.dp,
                    bottomStart = if (isMe) 20.dp else 6.dp,
                    bottomEnd = if (isMe) 6.dp else 20.dp,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = if (isMe) Arrangement.End else Arrangement.Start,
                ) {
                    Surface(
                        shape = bubbleShape,
                        color = if (isMe) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        contentColor = if (isMe) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        modifier = Modifier.widthIn(min = 120.dp, max = 310.dp),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (!isMe) {
                                Text(
                                    text = bubble.senderDisplayName,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            if (bubble.subject.isNotBlank() && bubble.body != bubble.subject) {
                                Text(
                                    text = bubble.subject,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isMe) {
                                        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                            if (bubble.isLoadingBody && bubble.body == null) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    LoadingIndicator(modifier = Modifier.size(14.dp))
                                    Text("Carregando mensagem...", style = MaterialTheme.typography.bodySmall)
                                }
                            } else {
                                Text(
                                    text = bubble.body?.ifBlank { bubble.subject } ?: bubble.subject,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }

                            if (!bubble.attachmentName.isNullOrBlank()) {
                                val isAttachBusy = "mail_attach:${bubble.summary.id}" in busyFileKeys
                                Surface(
                                    onClick = { onDownloadAttachment(bubble.summary) },
                                    enabled = !isAttachBusy,
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(top = 4.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(Icons.Rounded.AttachFile, null, Modifier.size(16.dp))
                                        Text(
                                            text = if (isAttachBusy) "Baixando ${bubble.attachmentName}..." else bubble.attachmentName,
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        if (isAttachBusy) {
                                            LoadingIndicator(modifier = Modifier.size(16.dp))
                                        } else {
                                            Icon(Icons.Rounded.Download, contentDescription = "Baixar anexo", modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = bubble.date,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isMe) {
                                        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f)
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                                if (!bubble.summary.id.startsWith("local_") && !isActionBusy) {
                                    IconButton(
                                        onClick = { onDeleteMessage(bubble.summary) },
                                        modifier = Modifier.size(24.dp),
                                    ) {
                                        Icon(
                                            Icons.Rounded.DeleteOutline,
                                            contentDescription = "Excluir mensagem",
                                            modifier = Modifier.size(15.dp),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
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
    }
}


@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ComposeMailboxSheet(
    initialRecipient: String,
    initialSubject: String = "",
    initialBody: String = "",
    isSending: Boolean = false,
    onDismiss: () -> Unit,
    onSend: (recipient: String, subject: String, body: String) -> Unit,
) {
    var recipient by remember(initialRecipient) { mutableStateOf(initialRecipient) }
    var subject by remember(initialSubject) { mutableStateOf(initialSubject) }
    var body by remember(initialBody) { mutableStateOf(initialBody) }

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
            Text("Nova Conversa (Caixa Postal)", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            OutlinedTextField(
                value = recipient,
                onValueChange = { recipient = it },
                label = { Text("Destinatário (login ou usuário SIGAA)") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = subject,
                onValueChange = { subject = it },
                label = { Text("Assunto") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = body,
                onValueChange = { body = it },
                label = { Text("Mensagem") },
                minLines = 4,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = { onSend(recipient, subject, body) },
                enabled = !isSending && recipient.isNotBlank() && subject.isNotBlank() && body.isNotBlank(),
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth().height(54.dp),
            ) {
                if (isSending) {
                    LoadingIndicator(modifier = Modifier.size(20.dp), color = MaterialTheme.colorScheme.onPrimary)
                    Spacer(Modifier.width(8.dp))
                    Text("Enviando...")
                } else {
                    Icon(Icons.AutoMirrored.Rounded.Send, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Enviar Mensagem")
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

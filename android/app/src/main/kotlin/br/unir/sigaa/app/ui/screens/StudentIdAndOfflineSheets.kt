package br.unir.sigaa.app.ui.screens

import android.app.Activity
import android.graphics.BitmapFactory
import android.util.Base64
import android.view.WindowManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Assignment
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.ManageSearch
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import br.unir.sigaa.app.MainUiState
import br.unir.sigaa.app.data.GlobalSearchCategory
import br.unir.sigaa.app.data.GlobalSearchResult
import br.unir.sigaa.app.data.OfflineDownloadedEntry
import br.unir.sigaa.app.ui.components.AuthenticatedAvatar
import br.unir.sigaa.app.ui.components.ExpressiveRefreshIconButton
import br.unir.sigaa.app.ui.components.ExpressiveSectionTitle
import br.unir.sigaa.sdk.CourseQuizDetail
import br.unir.sigaa.sdk.QuizQuestionType
import br.unir.sigaa.sdk.SigaaClient
import java.util.Locale

/**
 * #3 — Carteirinha / Identidade Estudantil rápida (funciona 100% offline com perfil + QR do RU em cache).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun StudentIdCardSheet(
    state: MainUiState,
    sessionCookieHeader: String = "",
    loadAuthenticatedImage: suspend (String) -> ByteArray?,
    onCacheRuCard: (qrBase64: String, metaText: String) -> Unit = { _, _ -> },
    onOpenRuModule: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    // Aumenta o brilho da tela para facilitar leitura do QR Code na fila do RU/Biblioteca
    DisposableEffect(Unit) {
        val window = (context as? Activity)?.window
        val prevBrightness = window?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        window?.let {
            it.attributes = it.attributes.apply { screenBrightness = 0.92f }
        }
        onDispose {
            window?.let {
                it.attributes = it.attributes.apply { screenBrightness = prevBrightness }
            }
        }
    }

    var extracted by remember { mutableStateOf(br.unir.sigaa.app.ui.components.RuExtractedData()) }
    var reloadNonce by remember { mutableIntStateOf(0) }
    val profile = state.profile

    // Salva automaticamente em cache offline assim que um QR Code válido for extraído do ru.unir.br
    LaunchedEffect(extracted.qrImageBytes) {
        val bytes = extracted.qrImageBytes
        if (bytes != null && bytes.isNotEmpty() && br.unir.sigaa.app.ui.components.isLikelyRealQrCodeBitmap(bytes)) {
            val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
            val meta = listOf(
                extracted.studentName.ifBlank { profile?.name.orEmpty() },
                profile?.registration.orEmpty(),
            ).filter { it.isNotBlank() }.joinToString(" • ")
            onCacheRuCard("data:image/png;base64,$b64", meta)
        }
    }

    val liveQrBitmap = remember(extracted.qrImageBytes) {
        extracted.qrImageBytes?.takeIf { br.unir.sigaa.app.ui.components.isLikelyRealQrCodeBitmap(it) }?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
        }
    }
    val cachedQrBitmap = remember(state.cachedRuQrDataUrl) {
        br.unir.sigaa.app.ui.components.decodeValidQrDataUrlBitmap(state.cachedRuQrDataUrl)
    }
    val qrBitmap = liveQrBitmap ?: cachedQrBitmap
    val shouldAutoFetch = !state.isOfflineMode && state.savedUsername.isNotBlank() && state.savedPassword.isNotBlank()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            // Extrator em viewport real por trás da superfície opaca do sheet: busca o QR automaticamente ao abrir!
            if (shouldAutoFetch) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(Color.Transparent)
                ) {
                    br.unir.sigaa.app.ui.components.RuNativeDataExtractor(
                        sigaaUsername = state.savedUsername,
                        sigaaPassword = state.savedPassword,
                        sessionCookieHeader = sessionCookieHeader,
                        reloadNonce = reloadNonce,
                        menuReloadNonce = 0,
                        modifier = Modifier.fillMaxSize(),
                        onDataUpdated = { extracted = it },
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(horizontal = 20.dp, vertical = 8.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Carteirinha Estudantil UNIR",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (shouldAutoFetch) {
                            ExpressiveRefreshIconButton(
                                isRefreshing = extracted.isExtracting,
                                onClick = { reloadNonce++ },
                                contentDescription = "Atualizar QR Code",
                            )
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Rounded.Close, contentDescription = "Fechar")
                        }
                    }
                }

                // Cartão visual estilo identidade universitária
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(28.dp),
                    tonalElevation = 4.dp,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(
                                        MaterialTheme.colorScheme.primary,
                                        MaterialTheme.colorScheme.primaryContainer,
                                    )
                                )
                            )
                            .padding(20.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column {
                                    Text(
                                        text = "UNIVERSIDADE FEDERAL DE RONDÔNIA",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.9f),
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(
                                        text = "Identidade Discente • Offline Ready",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.78f),
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.18f),
                                ) {
                                    Text(
                                        text = profile?.currentSemester?.ifBlank { "ATIVO" } ?: "ATIVO",
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                AuthenticatedAvatar(
                                    photoUrl = profile?.photoUrl,
                                    fallbackInitials = profile?.name.orEmpty().take(2).uppercase(),
                                    loadBytes = loadAuthenticatedImage,
                                    size = 72.dp,
                                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.25f),
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                    reloadNonce = state.photoReloadNonce,
                                )
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(
                                        text = profile?.name?.ifBlank { "Estudante UNIR" } ?: "Estudante UNIR",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "Matrícula: ${profile?.registration.orEmpty().ifBlank { "--" }}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.92f),
                                    )
                                    Text(
                                        text = profile?.course.orEmpty().ifBlank { "Graduação UNIR" },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }

                // Bloco do QR Code do RU (puxado automaticamente ao abrir + salvo para uso offline)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "QR Code do Restaurante Universitário",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (qrBitmap != null) {
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = Color.White,
                                tonalElevation = 1.dp,
                            ) {
                                Image(
                                    bitmap = qrBitmap.asImageBitmap(),
                                    contentDescription = "QR Code do RU",
                                    modifier = Modifier
                                        .size(210.dp)
                                        .padding(12.dp),
                                )
                            }
                            if (state.cachedRuCardMeta.isNotBlank()) {
                                Text(
                                    text = state.cachedRuCardMeta,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                text = when {
                                    liveQrBitmap != null -> "QR Code atualizado agora • salvo para uso offline"
                                    !shouldAutoFetch -> "Modo offline • QR Code salvo em cache pronto para uso"
                                    else -> "QR Code em cache offline • sincronizando em segundo plano..."
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        } else if (shouldAutoFetch && extracted.errorMessage == null) {
                            LoadingIndicator(modifier = Modifier.size(44.dp))
                            Text(
                                text = "Conectando ao RU UNIR para gerar seu QR Code...",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.QrCode2,
                                contentDescription = null,
                                modifier = Modifier.size(54.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = extracted.errorMessage ?: "Conecte-se à internet para gerar e salvar seu QR Code do RU.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        val haptics = br.unir.sigaa.app.ui.components.rememberSigaaHaptics()
                        FilledTonalButton(
                            onClick = {
                                haptics.tap()
                                onDismiss()
                                onOpenRuModule()
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Rounded.Restaurant, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Abrir Cardápio e Saldo do RU")
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

private fun decodeDataUrlBitmap(dataUrl: String): android.graphics.Bitmap? {
    if (dataUrl.isBlank()) return null
    return runCatching {
        val base64Part = dataUrl.substringAfter("base64,", dataUrl)
        val bytes = Base64.decode(base64Part, Base64.DEFAULT)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }.getOrNull()
}

/**
 * #5 — Busca Global no App (Disciplinas, Materiais, Atividades, Notícias, Participantes, Offline, Caixa Postal).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlobalSearchSheet(
    search: (String) -> List<GlobalSearchResult>,
    recentSearches: List<String> = emptyList(),
    onRecordSearch: (String) -> Unit = {},
    onRemoveRecentSearch: (String) -> Unit = {},
    onClearRecentSearches: () -> Unit = {},
    onSelectResult: (GlobalSearchResult) -> Unit,
    onDismiss: () -> Unit,
) {
    val haptics = br.unir.sigaa.app.ui.components.rememberSigaaHaptics()
    var query by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<GlobalSearchCategory?>(null) }

    val allResults = remember(query) { search(query) }
    val filtered = remember(allResults, selectedCategory) {
        if (selectedCategory == null) allResults else allResults.filter { it.category == selectedCategory }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.88f)
                .padding(horizontal = 16.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Busca Global",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                IconButton(onClick = { haptics.tap(); onDismiss() }) {
                    Icon(Icons.Rounded.Close, contentDescription = "Fechar")
                }
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text("Ex.: calculo 2, solos, pdf, prof, 2026...") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { haptics.tap(); query = "" }) {
                            Icon(Icons.Rounded.Clear, contentDescription = "Limpar")
                        }
                    }
                },
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    imeAction = androidx.compose.ui.text.input.ImeAction.Search
                ),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                    onSearch = {
                        if (query.trim().length >= 2) onRecordSearch(query.trim())
                    }
                ),
                shape = RoundedCornerShape(18.dp),
            )

            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = selectedCategory == null,
                        onClick = { haptics.select(); selectedCategory = null },
                        label = { Text("Tudo (${allResults.size})") },
                    )
                }
                items(GlobalSearchCategory.entries) { cat ->
                    val count = allResults.count { it.category == cat }
                    if (count > 0 || selectedCategory == cat) {
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = {
                                haptics.select()
                                selectedCategory = if (selectedCategory == cat) null else cat
                            },
                            label = { Text("${cat.label} ($count)") },
                        )
                    }
                }
            }

            if (query.trim().isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (recentSearches.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Buscas recentes",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            TextButton(
                                onClick = { haptics.reject(); onClearRecentSearches() },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text("Limpar", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                        LazyColumn(
                            modifier = Modifier.weight(1f, fill = false),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            items(recentSearches, key = { "recent_$it" }) { term ->
                                Surface(
                                    onClick = {
                                        haptics.select()
                                        query = term
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Icon(
                                            Icons.Rounded.History,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Text(
                                            text = term,
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        IconButton(
                                            onClick = { haptics.tap(); onRemoveRecentSearch(term) },
                                            modifier = Modifier.size(28.dp),
                                        ) {
                                            Icon(
                                                Icons.Rounded.Close,
                                                contentDescription = "Remover busca",
                                                modifier = Modifier.size(16.dp),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(horizontal = 24.dp),
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Rounded.ManageSearch,
                                    contentDescription = null,
                                    modifier = Modifier.size(48.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = "Busca inteligente em todo o app",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "Sem precisar de acentos, aceita várias palavras fora de ordem, siglas, números (ex.: \"calculo 2\" acha \"Cálculo II\") e pequenos erros de digitação.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                )
                            }
                        }
                    }
                }
            } else if (filtered.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Nenhum resultado encontrado para \"$query\".",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 16.dp),
                ) {
                    items(filtered, key = { it.id }) { item ->
                        val icon = when (item.category) {
                            GlobalSearchCategory.COURSE -> Icons.Rounded.School
                            GlobalSearchCategory.ACTIVITY -> Icons.AutoMirrored.Rounded.Assignment
                            GlobalSearchCategory.NEWS -> Icons.Rounded.Campaign
                            GlobalSearchCategory.MATERIAL -> Icons.Rounded.Description
                            GlobalSearchCategory.OFFLINE_FILE -> Icons.Rounded.OfflinePin
                            GlobalSearchCategory.MAIL -> Icons.AutoMirrored.Rounded.Chat
                            GlobalSearchCategory.PARTICIPANT -> Icons.Rounded.Person
                        }
                        Surface(
                            onClick = {
                                haptics.tap()
                                if (query.trim().length >= 2) onRecordSearch(query.trim())
                                onDismiss()
                                onSelectResult(item)
                            },
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(10.dp).size(20.dp),
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = item.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (item.badge.isNotBlank()) {
                                    AssistChip(onClick = {}, label = { Text(item.badge, maxLines = 1) })
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * #6 — Gerenciador de Arquivos Baixados / Modo Estudo Offline organizado por disciplina.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfflineStudyManagerSheet(
    downloads: List<OfflineDownloadedEntry>,
    onOpenFile: (OfflineDownloadedEntry) -> Unit,
    onShareFile: (OfflineDownloadedEntry) -> Unit,
    onDeleteFile: (String) -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit,
) {
    val grouped = remember(downloads) { downloads.groupBy { "${it.courseCode} • ${it.courseName}" } }
    val totalMb = remember(downloads) {
        val totalBytes = downloads.sumOf { it.sizeBytes }
        String.format(Locale.US, "%.2f MB", totalBytes / (1024.0 * 1024.0))
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.85f)
                .padding(horizontal = 16.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = "Modo Estudo Offline",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "${downloads.size} arquivo(s) salvos • $totalMb",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row {
                    if (downloads.isNotEmpty()) {
                        TextButton(onClick = onClearAll) {
                            Text("Limpar tudo")
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Fechar")
                    }
                }
            }

            if (downloads.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(24.dp),
                    ) {
                        Icon(
                            Icons.Rounded.OfflinePin,
                            contentDescription = null,
                            modifier = Modifier.size(52.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "Nenhum material salvo offline ainda",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Baixe arquivos nas disciplinas ou use \"Baixar todos os materiais\" na aba Materiais para estudar sem internet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 16.dp),
                ) {
                    grouped.forEach { (courseHeader, files) ->
                        item(key = "hdr_$courseHeader") {
                            ExpressiveSectionTitle(courseHeader, "${files.size} arquivo(s)")
                        }
                        items(files, key = { it.id }) { entry ->
                            val sizeLabel = if (entry.sizeBytes >= 1024 * 1024) {
                                String.format(Locale.US, "%.1f MB", entry.sizeBytes / (1024.0 * 1024.0))
                            } else {
                                "${(entry.sizeBytes / 1024).coerceAtLeast(1)} KB"
                            }
                            Surface(
                                onClick = { onOpenFile(entry) },
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        imageVector = if (entry.fileName.endsWith(".pdf", true)) Icons.Rounded.PictureAsPdf else Icons.Rounded.Description,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = entry.fileName,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = sizeLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    IconButton(onClick = { onShareFile(entry) }) {
                                        Icon(Icons.Rounded.Share, contentDescription = "Compartilhar")
                                    }
                                    IconButton(onClick = { onDeleteFile(entry.id) }) {
                                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Excluir")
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

/**
 * #2 — Tela nativa para responder Questionários (Quizzes) da Turma Virtual do SIGAA.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun QuizAnswerSheet(
    quizDetail: CourseQuizDetail,
    isSubmitting: Boolean,
    onSubmit: (
        singleAnswers: Map<String, String>,
        multiAnswers: Map<String, Set<String>>,
        textAnswers: Map<String, String>,
    ) -> Unit,
    onDismiss: () -> Unit,
) {
    val singleAnswers = remember(quizDetail) {
        mutableStateMapOf<String, String>().apply {
            quizDetail.questions
                .filter { it.type == QuizQuestionType.SINGLE_CHOICE }
                .forEach { q ->
                    q.options.firstOrNull { it.isSelected }?.let { put(q.fieldName, it.value) }
                }
        }
    }
    val multiAnswers = remember(quizDetail) {
        mutableStateMapOf<String, Set<String>>().apply {
            quizDetail.questions
                .filter { it.type == QuizQuestionType.MULTIPLE_CHOICE }
                .forEach { q ->
                    put(q.fieldName, q.options.filter { it.isSelected }.map { it.value }.toSet())
                }
        }
    }
    val textAnswers = remember(quizDetail) {
        mutableStateMapOf<String, String>().apply {
            quizDetail.questions
                .filter { it.type == QuizQuestionType.ESSAY || it.type == QuizQuestionType.NUMERIC }
                .forEach { q -> put(q.fieldName, q.currentTextValue) }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.90f)
                .padding(horizontal = 16.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = quizDetail.title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (quizDetail.deadline.isNotBlank() || quizDetail.attemptsInfo.isNotBlank()) {
                        Text(
                            text = listOf(
                                quizDetail.deadline.takeIf { it.isNotBlank() }?.let { "Prazo: $it" },
                                quizDetail.attemptsInfo.takeIf { it.isNotBlank() }?.let { "Tentativas: $it" },
                            ).filterNotNull().joinToString(" • "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Fechar")
                }
            }

            if (quizDetail.feedbackSummary.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (quizDetail.alreadySubmitted) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.tertiaryContainer
                    },
                ) {
                    Text(
                        text = quizDetail.feedbackSummary,
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            if (quizDetail.questions.isEmpty()) {
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = quizDetail.description.ifBlank {
                            "Nenhuma questão editável encontrada neste questionário."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 12.dp),
                ) {
                    items(quizDetail.questions, key = { "${it.index}_${it.fieldName}" }) { q ->
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "${q.index}. ${q.prompt}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                when (q.type) {
                                    QuizQuestionType.SINGLE_CHOICE -> {
                                        q.options.forEach { opt ->
                                            val selected = singleAnswers[q.fieldName] == opt.value
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                RadioButton(
                                                    selected = selected,
                                                    onClick = { if (quizDetail.canSubmit) singleAnswers[q.fieldName] = opt.value },
                                                    enabled = quizDetail.canSubmit,
                                                )
                                                Text(
                                                    text = opt.label,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    modifier = Modifier.weight(1f),
                                                )
                                            }
                                        }
                                    }
                                    QuizQuestionType.MULTIPLE_CHOICE -> {
                                        val currentSet = multiAnswers[q.fieldName].orEmpty()
                                        q.options.forEach { opt ->
                                            val checked = opt.value in currentSet
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Checkbox(
                                                    checked = checked,
                                                    onCheckedChange = { isChecked ->
                                                        if (quizDetail.canSubmit) {
                                                            multiAnswers[q.fieldName] = if (isChecked) {
                                                                currentSet + opt.value
                                                            } else {
                                                                currentSet - opt.value
                                                            }
                                                        }
                                                    },
                                                    enabled = quizDetail.canSubmit,
                                                )
                                                Text(
                                                    text = opt.label,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    modifier = Modifier.weight(1f),
                                                )
                                            }
                                        }
                                    }
                                    QuizQuestionType.ESSAY -> {
                                        OutlinedTextField(
                                            value = textAnswers[q.fieldName].orEmpty(),
                                            onValueChange = { if (quizDetail.canSubmit) textAnswers[q.fieldName] = it },
                                            modifier = Modifier.fillMaxWidth(),
                                            minLines = 3,
                                            enabled = quizDetail.canSubmit,
                                            placeholder = { Text("Digite sua resposta dissertativa...") },
                                        )
                                    }
                                    QuizQuestionType.NUMERIC -> {
                                        OutlinedTextField(
                                            value = textAnswers[q.fieldName].orEmpty(),
                                            onValueChange = { if (quizDetail.canSubmit) textAnswers[q.fieldName] = it },
                                            modifier = Modifier.fillMaxWidth(),
                                            singleLine = true,
                                            enabled = quizDetail.canSubmit,
                                            placeholder = { Text("Digite o valor / resposta curta...") },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (quizDetail.canSubmit) {
                Button(
                    onClick = { onSubmit(singleAnswers.toMap(), multiAnswers.toMap(), textAnswers.toMap()) },
                    enabled = !isSubmitting,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (isSubmitting) {
                        LoadingIndicator(modifier = Modifier.size(20.dp), color = MaterialTheme.colorScheme.onPrimary)
                        Spacer(Modifier.width(8.dp))
                        Text("Enviando respostas...")
                    } else {
                        Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Enviar tentativa ao SIGAA")
                    }
                }
            }
        }
    }
}

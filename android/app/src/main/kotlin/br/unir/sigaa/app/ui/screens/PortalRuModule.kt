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


/**
 * Aba 100% Nativa em Material 3 Expressive do Restaurante Universitário (RU UNIR):
 * - Extrai dados de `https://ru.unir.br/` em segundo plano invisível (`RuNativeDataExtractor`),
 *   renderizando a Carteirinha Digital com QR Code de alto contraste e o Cardápio em cards nativos.
 * - Consulta nativamente o Saldo do Cartão e extrato no SIPAC via SDK (`getRuSipacSummary`).
 * - Oferece botão de Brilho Máximo para leitura instantânea do QR Code na catraca.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun RuDedicatedModuleView(
    profile: StudentProfile?,
    sigaaUsername: String,
    sigaaPassword: String,
    sessionCookieHeader: String,
    cachedRuQrDataUrl: String = "",
    cachedRuMenuJson: String = "",
    cachedRuMenuSavedAtMillis: Long = 0L,
    isOfflineMode: Boolean = false,
    sipacBalance: RuCardBalanceReport?,
    isLoadingSipac: Boolean,
    onRefreshSipac: () -> Unit,
    onOpenGruWebView: () -> Unit,
    onOpenRuSiteFallback: () -> Unit,
    onOpenMenuSiteFallback: () -> Unit,
    onCacheRuCard: (qrBase64: String, metaText: String) -> Unit = { _, _ -> },
    onCacheRuMenu: (menuJson: String) -> Unit = {},
) {
    val haptics = rememberSigaaHaptics()
    var selectedSubTab by remember { mutableIntStateOf(0) }
    var maxBrightness by remember { mutableStateOf(false) }
    var reloadNonce by remember { mutableIntStateOf(0) }
    var menuReloadNonce by remember { mutableIntStateOf(0) }
    var extracted by remember { mutableStateOf(RuExtractedData(isExtracting = !isOfflineMode, isExtractingMenu = !isOfflineMode)) }

    val cachedWeeklyMenu = remember(cachedRuMenuJson) {
        decodeRuWeeklyMenuJson(cachedRuMenuJson)
    }

    LaunchedEffect(extracted.qrImageBytes) {
        val bytes = extracted.qrImageBytes
        if (bytes != null && bytes.isNotEmpty() && isLikelyRealQrCodeBitmap(bytes)) {
            val b64 = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
            val meta = listOf(
                extracted.studentName.ifBlank { profile?.name.orEmpty() },
                profile?.registration.orEmpty(),
            ).filter { it.isNotBlank() }.joinToString(" • ")
            onCacheRuCard("data:image/png;base64,$b64", meta)
        }
    }

    LaunchedEffect(extracted.weeklyMenu) {
        val menu = extracted.weeklyMenu
        if (menu != null && menu.hasContent) {
            val encoded = encodeRuWeeklyMenuJson(menu)
            if (encoded.isNotBlank()) onCacheRuMenu(encoded)
        }
    }

    val context = LocalContext.current
    DisposableEffect(maxBrightness) {
        val window = (context as? Activity)?.window
        val original = window?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        if (window != null && maxBrightness) {
            window.attributes = window.attributes.apply { screenBrightness = 1.0f }
        }
        onDispose {
            if (window != null && maxBrightness) {
                window.attributes = window.attributes.apply { screenBrightness = original }
            }
        }
    }

    val liveQrBitmap = remember(extracted.qrImageBytes) {
        extracted.qrImageBytes?.takeIf { isLikelyRealQrCodeBitmap(it) }?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()
        }
    }
    val cachedQrBitmap = remember(cachedRuQrDataUrl) {
        decodeValidQrDataUrlBitmap(cachedRuQrDataUrl)?.asImageBitmap()
    }
    val qrBitmap = liveQrBitmap ?: cachedQrBitmap

    val menuBitmaps = remember(extracted.menuImages) {
        extracted.menuImages.mapNotNull { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // Só ativa o extrator WebView quando online (nunca sobrescreve cache offline com página de erro)
        if (!isOfflineMode) {
            RuNativeDataExtractor(
                sigaaUsername = sigaaUsername,
                sigaaPassword = sigaaPassword,
                sessionCookieHeader = sessionCookieHeader,
                reloadNonce = reloadNonce,
                menuReloadNonce = menuReloadNonce,
                modifier = Modifier.fillMaxSize(),
                onDataUpdated = { extracted = it },
            )
        }

        // Camada superior 100% opaca e nativa em Material 3 Expressive (usuário nunca vê a página web crua!)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    listOf("Carteirinha QR", "Cardápio", "Saldo & GRU").forEachIndexed { idx, label ->
                        SegmentedButton(
                            selected = selectedSubTab == idx,
                            onClick = {
                                haptics.select()
                                selectedSubTab = idx
                                if (idx == 1 && !isOfflineMode && !extracted.hasMenuContent && !extracted.isExtractingMenu) {
                                    menuReloadNonce++
                                }
                            },
                            shape = SegmentedButtonDefaults.itemShape(idx, 3),
                        ) {
                            Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (selectedSubTab) {
                    0 -> {
                        item {
                            Surface(
                                shape = RoundedCornerShape(28.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(20.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Icon(Icons.Rounded.Restaurant, null, Modifier.size(22.dp))
                                            Text(
                                                "Carteirinha Digital RU UNIR",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                            )
                                        }
                                        StatusPill(
                                            text = when {
                                                liveQrBitmap != null -> "Ativo"
                                                cachedQrBitmap != null && isOfflineMode -> "Offline OK"
                                                cachedQrBitmap != null -> "Em Cache"
                                                extracted.isExtracting && !isOfflineMode -> "Sincronizando"
                                                else -> "RU"
                                            },
                                            containerColor = MaterialTheme.colorScheme.primary,
                                            contentColor = MaterialTheme.colorScheme.onPrimary,
                                        )
                                    }

                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Text(
                                            text = extracted.studentName.ifBlank { profile?.name ?: "Estudante UNIR" },
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            textAlign = TextAlign.Center,
                                        )
                                        val metaLine = extracted.studentMeta.ifBlank {
                                            listOfNotNull(
                                                profile?.registration?.takeIf { it.isNotBlank() }?.let { "Matrícula $it" },
                                                profile?.course?.takeIf { it.isNotBlank() },
                                            ).joinToString(" • ")
                                        }
                                        if (metaLine.isNotBlank()) {
                                            Text(
                                                text = metaLine,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                                                textAlign = TextAlign.Center,
                                            )
                                        }
                                    }

                                    // Container branco de alto contraste para leitura do QR Code na catraca
                                    Surface(
                                        shape = RoundedCornerShape(24.dp),
                                        color = Color.White,
                                        tonalElevation = 0.dp,
                                        modifier = Modifier.size(236.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier.fillMaxSize().padding(16.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            when {
                                                qrBitmap != null -> {
                                                    Image(
                                                        bitmap = qrBitmap,
                                                        contentDescription = "QR Code do Restaurante Universitário UNIR",
                                                        contentScale = ContentScale.Fit,
                                                        modifier = Modifier.fillMaxSize(),
                                                    )
                                                }
                                                extracted.isExtracting && !isOfflineMode -> {
                                                    Column(
                                                        horizontalAlignment = Alignment.CenterHorizontally,
                                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                                    ) {
                                                        LoadingIndicator(modifier = Modifier.size(44.dp))
                                                        Text(
                                                            text = extracted.statusText,
                                                            style = MaterialTheme.typography.labelMedium,
                                                            color = Color(0xFF333333),
                                                            textAlign = TextAlign.Center,
                                                        )
                                                    }
                                                }
                                                else -> {
                                                    Column(
                                                        horizontalAlignment = Alignment.CenterHorizontally,
                                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                                    ) {
                                                        Icon(
                                                            Icons.Rounded.QrCode2,
                                                            contentDescription = null,
                                                            tint = Color(0xFF444444),
                                                            modifier = Modifier.size(56.dp),
                                                        )
                                                        Text(
                                                            text = if (isOfflineMode) {
                                                                "Modo offline. Conecte-se uma vez à internet para salvar seu QR Code."
                                                            } else {
                                                                extracted.errorMessage ?: "QR Code ainda não obtido de ru.unir.br."
                                                            },
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = Color(0xFF444444),
                                                            textAlign = TextAlign.Center,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        FilterChip(
                                            selected = maxBrightness,
                                            onClick = {
                                                maxBrightness = !maxBrightness
                                                haptics.toggle(maxBrightness)
                                            },
                                            label = { Text(if (maxBrightness) "Brilho Máximo ON" else "Brilho Máximo") },
                                            leadingIcon = {
                                                Icon(
                                                    if (maxBrightness) Icons.Rounded.BrightnessHigh else Icons.Rounded.BrightnessMedium,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            },
                                            shape = CircleShape,
                                            modifier = Modifier.weight(1f),
                                        )
                                        FilledTonalButton(
                                            onClick = {
                                                haptics.tap()
                                                if (!isOfflineMode) {
                                                    reloadNonce++
                                                    onRefreshSipac()
                                                }
                                            },
                                            enabled = !isOfflineMode && !extracted.isExtracting && !isLoadingSipac,
                                            shape = CircleShape,
                                        ) {
                                            if ((!isOfflineMode && extracted.isExtracting) || isLoadingSipac) {
                                                LoadingIndicator(modifier = Modifier.size(16.dp))
                                            } else {
                                                Icon(Icons.Rounded.Refresh, null, Modifier.size(16.dp))
                                            }
                                            Spacer(Modifier.width(6.dp))
                                            Text(if ((!isOfflineMode && extracted.isExtracting) || isLoadingSipac) "Atualizando..." else "Atualizar")
                                        }
                                    }
                                }
                            }
                        }

                        // Resumo rápido do saldo SIPAC logo abaixo do QR Code
                        item {
                            Surface(
                                shape = RoundedCornerShape(22.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            "Saldo no Cartão RU (SIPAC)",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Text(
                                            text = if (isLoadingSipac) "Consultando SIPAC..." else (sipacBalance?.balanceLabel ?: "Consultar saldo"),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                    FilledTonalButton(
                                        onClick = { selectedSubTab = 2 },
                                        shape = CircleShape,
                                    ) {
                                        Text("Créditos")
                                    }
                                }
                            }
                        }
                    }

                    1 -> {
                        val liveWeekly = extracted.weeklyMenu?.takeIf { it.hasContent }
                        val weekly = liveWeekly ?: cachedWeeklyMenu
                        val hasAnyMenu = weekly != null || extracted.hasMenuContent
                        if (extracted.isExtractingMenu && !hasAnyMenu && !isOfflineMode) {
                            item {
                                ExpressiveLoadingState(extracted.menuStatusText)
                            }
                        } else if (!hasAnyMenu) {
                            item {
                                ExpressiveEmptyState(
                                    icon = Icons.Rounded.RestaurantMenu,
                                    title = "Cardápio do RU indisponível",
                                    subtitle = if (isOfflineMode) {
                                        "Modo offline e nenhum cardápio salvo ainda. Abra esta aba uma vez com internet para salvar o cardápio da semana."
                                    } else {
                                        extracted.menuErrorMessage
                                            ?: "O portal ru.unir.br/#/cardapio não exibiu itens de cardápio no momento."
                                    },
                                    actionLabel = if (!isOfflineMode) "Atualizar Cardápio" else null,
                                    onAction = if (!isOfflineMode) ({ menuReloadNonce++ }) else null,
                                )
                            }
                            if (!isOfflineMode) {
                                item {
                                    OutlinedButton(
                                        onClick = { haptics.tap(); onOpenMenuSiteFallback() },
                                        shape = CircleShape,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(16.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("Abrir ru.unir.br/#/cardapio no navegador interno")
                                    }
                                }
                            }
                        } else if (weekly != null && weekly.hasContent) {
                            if (liveWeekly == null && cachedRuMenuSavedAtMillis > 0L) {
                                item(key = "ru_menu_offline_badge") {
                                    val savedFmt = remember(cachedRuMenuSavedAtMillis) {
                                        java.text.SimpleDateFormat("dd/MM 'às' HH:mm", Locale.forLanguageTag("pt-BR"))
                                            .format(java.util.Date(cachedRuMenuSavedAtMillis))
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Icon(Icons.Rounded.OfflinePin, null, Modifier.size(18.dp))
                                            Text(
                                                text = if (isOfflineMode) {
                                                    "Cardápio salvo offline (atualizado em $savedFmt)"
                                                } else {
                                                    "Exibindo cardápio em cache ($savedFmt) • atualizando..."
                                                },
                                                style = MaterialTheme.typography.labelMedium,
                                            )
                                        }
                                    }
                                }
                            }
                            val todayWeekdayKeyword = when (Calendar.getInstance().get(Calendar.DAY_OF_WEEK)) {
                                Calendar.MONDAY -> "SEGUNDA"
                                Calendar.TUESDAY -> "TER"
                                Calendar.WEDNESDAY -> "QUARTA"
                                Calendar.THURSDAY -> "QUINTA"
                                Calendar.FRIDAY -> "SEXTA"
                                Calendar.SATURDAY -> "SÁB"
                                else -> "DOMINGO"
                            }
                            val defaultExpandedIdx = weekly.days.indexOfFirst {
                                it.dayLabel.uppercase(Locale.forLanguageTag("pt-BR")).contains(todayWeekdayKeyword)
                            }.takeIf { it >= 0 } ?: 0

                            item {
                                Surface(
                                    shape = RoundedCornerShape(24.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(18.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Text(
                                                text = weekly.title.ifBlank { "Cardápio Oficial RU UNIR" },
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.ExtraBold,
                                            )
                                            if (weekly.dateRange.isNotBlank()) {
                                                Text(
                                                    text = "Vigência: ${weekly.dateRange}",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                )
                                            }
                                            if (weekly.notes.isNotBlank()) {
                                                Text(
                                                    text = weekly.notes.lowercase(Locale.forLanguageTag("pt-BR"))
                                                        .replaceFirstChar { it.titlecase(Locale.forLanguageTag("pt-BR")) },
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                                                )
                                            }
                                        }
                                        ExpressiveRefreshIconButton(
                                            isRefreshing = !isOfflineMode && extracted.isExtractingMenu,
                                            onClick = { menuReloadNonce++ },
                                            contentDescription = "Atualizar cardápio",
                                        )
                                    }
                                }
                            }

                            itemsIndexed(weekly.days, key = { idx, d -> "${d.dayLabel}_$idx" }) { idx, day ->
                                val isToday = day.dayLabel.uppercase(Locale.forLanguageTag("pt-BR")).contains(todayWeekdayKeyword)
                                var expanded by remember(weekly.title, idx) { mutableStateOf(idx == defaultExpandedIdx) }

                                Surface(
                                    shape = RoundedCornerShape(24.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        Surface(
                                            onClick = { expanded = !expanded },
                                            color = Color.Transparent,
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 18.dp, vertical = 16.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                    ) {
                                                        Text(
                                                            text = day.dayLabel,
                                                            style = MaterialTheme.typography.titleSmall,
                                                            fontWeight = FontWeight.ExtraBold,
                                                            color = MaterialTheme.colorScheme.onSurface,
                                                        )
                                                        if (isToday) {
                                                            StatusPill(
                                                                text = "Hoje",
                                                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                                            )
                                                        }
                                                    }
                                                    Text(
                                                        text = "${day.meals.size} refeiç${if (day.meals.size == 1) "ão" else "ões"}",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                                Icon(
                                                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                                    contentDescription = if (expanded) "Recolher dia" else "Expandir dia",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }

                                        AnimatedVisibility(visible = expanded) {
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                            ) {
                                                day.meals.forEach { meal ->
                                                    val mealIcon = when {
                                                        meal.mealName.contains("Desjejum", true) || meal.mealName.contains("Café", true) -> Icons.Rounded.FreeBreakfast
                                                        meal.mealName.contains("Jantar", true) -> Icons.Rounded.DinnerDining
                                                        else -> Icons.Rounded.LunchDining
                                                    }
                                                    Surface(
                                                        shape = RoundedCornerShape(18.dp),
                                                        color = MaterialTheme.colorScheme.surfaceContainer,
                                                        modifier = Modifier.fillMaxWidth(),
                                                    ) {
                                                        Column(
                                                            modifier = Modifier.padding(14.dp),
                                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                                        ) {
                                                            Row(
                                                                verticalAlignment = Alignment.CenterVertically,
                                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                            ) {
                                                                Icon(
                                                                    imageVector = mealIcon,
                                                                    contentDescription = null,
                                                                    tint = MaterialTheme.colorScheme.primary,
                                                                    modifier = Modifier.size(20.dp),
                                                                )
                                                                Text(
                                                                    text = meal.mealName,
                                                                    style = MaterialTheme.typography.titleMedium,
                                                                    fontWeight = FontWeight.Bold,
                                                                    color = MaterialTheme.colorScheme.onSurface,
                                                                )
                                                            }
                                                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                                            meal.categories.forEach { cat ->
                                                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                                    Text(
                                                                        text = cat.name,
                                                                        style = MaterialTheme.typography.labelLarge,
                                                                        fontWeight = FontWeight.Bold,
                                                                        color = MaterialTheme.colorScheme.primary,
                                                                    )
                                                                    cat.dishes.forEach { dish ->
                                                                        Text(
                                                                            text = "• $dish",
                                                                            style = MaterialTheme.typography.bodyMedium,
                                                                            color = MaterialTheme.colorScheme.onSurface,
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
                        } else {
                            item {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    ExpressiveSectionTitle(
                                        title = "Cardápio Oficial RU UNIR",
                                        trailing = "ru.unir.br/#/cardapio",
                                        modifier = Modifier.weight(1f),
                                    )
                                    ExpressiveRefreshIconButton(
                                        isRefreshing = !isOfflineMode && extracted.isExtractingMenu,
                                        onClick = { menuReloadNonce++ },
                                        contentDescription = "Atualizar cardápio",
                                    )
                                }
                            }
                            if (extracted.menuPdfUrl.isNotBlank()) {
                                item {
                                    FilledTonalButton(
                                        onClick = onOpenMenuSiteFallback,
                                        shape = CircleShape,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Icon(Icons.Rounded.PictureAsPdf, null, Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("Abrir PDF oficial do cardápio")
                                    }
                                }
                            }
                            if (menuBitmaps.isNotEmpty()) {
                                itemsIndexed(menuBitmaps) { idx, bmp ->
                                    Surface(
                                        shape = RoundedCornerShape(22.dp),
                                        color = Color.White,
                                        tonalElevation = 2.dp,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Image(
                                            bitmap = bmp,
                                            contentDescription = "Cardápio RU UNIR ${idx + 1}",
                                            contentScale = ContentScale.FillWidth,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(22.dp)),
                                        )
                                    }
                                }
                            }
                            itemsIndexed(extracted.menuSections) { idx, section ->
                                SegmentedSurfaceCard(idx, extracted.menuSections.size) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            Icons.Rounded.RestaurantMenu,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp),
                                        )
                                        Text(
                                            text = section.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    section.items.forEach { itemLine ->
                                        Text(
                                            text = "• $itemLine",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(vertical = 2.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    2 -> {
                        item {
                            Surface(
                                shape = RoundedCornerShape(24.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text("Saldo do Cartão RU", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                        StatusPill(
                                            text = if (sipacBalance?.hasCard == true) "Ativo" else "SIPAC",
                                            containerColor = MaterialTheme.colorScheme.secondary,
                                            contentColor = MaterialTheme.colorScheme.onSecondary,
                                        )
                                    }
                                    if (isLoadingSipac) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            LoadingIndicator(modifier = Modifier.size(18.dp))
                                            Text("Consultando saldo oficial no SIPAC...", style = MaterialTheme.typography.bodySmall)
                                        }
                                    } else {
                                        Text(
                                            text = sipacBalance?.balanceLabel?.ifBlank { "—" } ?: "—",
                                            style = MaterialTheme.typography.headlineSmall,
                                            fontWeight = FontWeight.ExtraBold,
                                        )
                                        Text(
                                            text = sipacBalance?.statusMessage?.ifBlank { "Toque em atualizar para consultar seu cartão no SIPAC." }
                                                ?: "Toque em atualizar para consultar seu cartão no SIPAC.",
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(
                                            onClick = onOpenGruWebView,
                                            shape = CircleShape,
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Icon(Icons.Rounded.Payments, null, Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Comprar Créditos (GRU)")
                                        }
                                        ExpressiveRefreshIconButton(
                                            isRefreshing = isLoadingSipac,
                                            onClick = onRefreshSipac,
                                            contentDescription = "Atualizar saldo",
                                        )
                                    }
                                }
                            }
                        }

                        if (!sipacBalance?.gruInfoMessage.isNullOrBlank()) {
                            item {
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(14.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.Top,
                                    ) {
                                        Icon(Icons.Rounded.Info, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                        Text(
                                            text = sipacBalance!!.gruInfoMessage,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }

                        val txs = sipacBalance?.transactions.orEmpty()
                        if (txs.isNotEmpty()) {
                            item { ExpressiveSectionTitle("Extrato de Utilização", "${txs.size} registro(s)") }
                            itemsIndexed(txs) { idx, tx ->
                                SegmentedSurfaceCard(idx, txs.size) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(tx.operation, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                            Text(tx.date, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        Column(horizontalAlignment = Alignment.End) {
                                            Text(tx.value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                            if (tx.balanceAfter.isNotBlank()) {
                                                Text("Saldo: ${tx.balanceAfter}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
}


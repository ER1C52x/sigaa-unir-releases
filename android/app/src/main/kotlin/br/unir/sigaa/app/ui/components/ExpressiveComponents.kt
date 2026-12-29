package br.unir.sigaa.app.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import kotlin.coroutines.cancellation.CancellationException
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Forma segmentada Material 3 Expressive para listas agrupadas em containers arredondados.
 */
fun segmentedItemShape(index: Int, totalCount: Int): Shape {
    if (totalCount <= 1) return RoundedCornerShape(24.dp)
    return when (index) {
        0 -> RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp, bottomStart = 8.dp, bottomEnd = 8.dp)
        totalCount - 1 -> RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp, bottomStart = 24.dp, bottomEnd = 24.dp)
        else -> RoundedCornerShape(8.dp)
    }
}

/**
 * Efeito tátil de escala em mola (Material 3 Expressive fastSpatialSpec) ao pressionar cartões/botões.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
fun Modifier.expressivePressScale(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.97f,
): Modifier = composed {
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) pressedScale else 1f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "expressivePressScale",
    )
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Animação de entrada escalonada (staggered) usando física de molas do Material 3 Expressive.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveEntrance(
    index: Int = 0,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val spatialSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    val effectsSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val progress = remember { Animatable(0f) }
    val alphaAnim = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        val staggerDelay = (index.coerceAtMost(8) * 32L)
        if (staggerDelay > 0) delay(staggerDelay)
        launch { progress.animateTo(1f, animationSpec = spatialSpec) }
        launch { alphaAnim.animateTo(1f, animationSpec = effectsSpec) }
    }

    Box(
        modifier = modifier.graphicsLayer {
            alpha = alphaAnim.value
            translationY = (1f - progress.value) * 28f
            val s = 0.96f + (0.04f * progress.value)
            scaleX = s
            scaleY = s
        }
    ) {
        content()
    }
}

/**
 * PullToRefreshBox com o indicador morfante do Material 3 Expressive (`PullToRefreshDefaults.LoadingIndicator`).
 * Anima automaticamente o indicador para baixo quando `isRefreshing` vira `true` mesmo sem gesto de arrastar
 * (ex.: ao tocar no botão Atualizar no cabeçalho).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressivePullToRefresh(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val state = rememberPullToRefreshState()
    LaunchedEffect(isRefreshing) {
        if (isRefreshing) {
            state.animateToThreshold()
        } else {
            state.animateToHidden()
        }
    }
    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        state = state,
        modifier = modifier,
        indicator = {
            PullToRefreshDefaults.LoadingIndicator(
                state = state,
                isRefreshing = isRefreshing,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        },
        content = content,
    )
}

/**
 * Botão de Atualizar no cabeçalho com o indicador morfante M3 Expressive enquanto `isRefreshing` estiver ativo.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveRefreshIconButton(
    isRefreshing: Boolean,
    onClick: () -> Unit,
    contentDescription: String = "Atualizar",
) {
    FilledTonalIconButton(onClick = onClick, enabled = !isRefreshing) {
        AnimatedContent(
            targetState = isRefreshing,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "refreshBtnMorph",
        ) { loading ->
            if (loading) {
                LoadingIndicator(modifier = Modifier.size(22.dp))
            } else {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = contentDescription,
                )
            }
        }
    }
}

private val LINK_URL_REGEX = Regex(
    """(?i)\b((?:https?://|www\.)[^\s<>()\[\]"'{}]+)"""
)

/**
 * Texto com detecção automática de links (`https://`, `http://`, `www.`) clicáveis
 * usando `LinkAnnotation.Url` nativo do Compose Material 3.
 */
@Composable
fun LinkifiedText(
    text: String,
    modifier: Modifier = Modifier,
    style: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.bodyMedium,
    color: Color = Color.Unspecified,
    maxLines: Int = Int.MAX_VALUE,
    overflow: androidx.compose.ui.text.style.TextOverflow = androidx.compose.ui.text.style.TextOverflow.Clip,
    fontWeight: FontWeight? = null,
) {
    val linkColor = MaterialTheme.colorScheme.primary
    val annotated = remember(text, linkColor) {
        androidx.compose.ui.text.buildAnnotatedString {
            var cursor = 0
            for (match in LINK_URL_REGEX.findAll(text)) {
                val start = match.range.first
                var end = match.range.last + 1
                var rawUrl = text.substring(start, end)
                // Remove pontuação final que normalmente não faz parte da URL (.,;:!?)
                while (rawUrl.isNotEmpty() && rawUrl.last() in listOf('.', ',', ';', ':', '!', '?', ')')) {
                    rawUrl = rawUrl.dropLast(1)
                    end--
                }
                if (start > cursor) {
                    append(text.substring(cursor, start))
                }
                val targetUrl = if (rawUrl.startsWith("http://", ignoreCase = true) || rawUrl.startsWith("https://", ignoreCase = true)) {
                    rawUrl
                } else {
                    "https://$rawUrl"
                }
                pushLink(
                    androidx.compose.ui.text.LinkAnnotation.Url(
                        url = targetUrl,
                        styles = androidx.compose.ui.text.TextLinkStyles(
                            style = androidx.compose.ui.text.SpanStyle(
                                color = linkColor,
                                textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline,
                                fontWeight = FontWeight.Medium,
                            ),
                        ),
                    )
                )
                append(rawUrl)
                pop()
                cursor = end
            }
            if (cursor < text.length) {
                append(text.substring(cursor))
            }
        }
    }
    Text(
        text = annotated,
        modifier = modifier,
        style = style,
        color = color,
        maxLines = maxLines,
        overflow = overflow,
        fontWeight = fontWeight,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveLoadingState(
    message: String = "Sincronizando com o SIGAA...",
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        ContainedLoadingIndicator(modifier = Modifier.size(64.dp))
        Spacer(Modifier.height(16.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveEmptyState(
    icon: ImageVector,
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val infinite = rememberInfiniteTransition(label = "emptyShapeSpin")
    val angle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 26000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "shapeRotation",
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 28.dp, vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.size(80.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { rotationZ = angle }
                    .clip(MaterialShapes.Cookie9Sided.toShape())
                    .background(MaterialTheme.colorScheme.secondaryContainer),
            )
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(34.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(16.dp))
            FilledTonalButton(onClick = onAction, shape = CircleShape) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(actionLabel)
            }
        }
    }
}

@Composable
fun StatusPill(
    text: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
        )
    }
}

@Composable
fun gradeStatusColors(status: String): Pair<Color, Color> {
    val s = status.uppercase()
    return when {
        "APR" in s -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        "REP" in s -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        "TRANC" in s || "CANCEL" in s -> MaterialTheme.colorScheme.surfaceContainerHighest to MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveShapeBadge(
    text: String,
    shape: Shape = MaterialShapes.Cookie9Sided.toShape(),
    containerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    size: Dp = 64.dp,
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(shape)
            .background(containerColor),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = contentColor,
        )
    }
}

/**
 * Decodifica com segurança imagens de alta resolução do `/shared/verFoto` sem estouro de memória.
 */
internal fun decodeSampledBitmap(bytes: ByteArray, targetSizePx: Int = 320): Bitmap? {
    if (bytes.isEmpty()) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    var sampleSize = 1
    while ((bounds.outWidth / sampleSize) > targetSizePx * 2 &&
        (bounds.outHeight / sampleSize) > targetSizePx * 2
    ) {
        sampleSize *= 2
    }
    val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
}

@Composable
fun AuthenticatedAvatar(
    photoUrl: String?,
    fallbackInitials: String,
    loadBytes: suspend (String) -> ByteArray?,
    size: Dp = 48.dp,
    shape: Shape = CircleShape,
    containerColor: Color = MaterialTheme.colorScheme.secondaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onSecondaryContainer,
    reloadNonce: Int = 0,
) {
    var bitmap by remember(photoUrl, reloadNonce) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(photoUrl, reloadNonce) {
        if (!photoUrl.isNullOrBlank()) {
            val bytes = loadBytes(photoUrl)
            if (bytes != null && bytes.isNotEmpty()) {
                val decoded = withContext(Dispatchers.Default) {
                    decodeSampledBitmap(bytes, targetSizePx = 360)
                }
                if (decoded != null) {
                    bitmap = decoded
                }
            }
        } else {
            bitmap = null
        }
    }

    val initials = remember(fallbackInitials) {
        fallbackInitials.split(" ")
            .filter { it.isNotBlank() }
            .take(2)
            .joinToString("") { it.first().toString() }
            .uppercase()
            .ifBlank { fallbackInitials.take(2).uppercase() }
    }

    Box(
        modifier = Modifier
            .size(size)
            .clip(shape)
            .background(containerColor),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = bitmap,
            transitionSpec = { fadeIn(tween(320)) togetherWith fadeOut(tween(180)) },
            label = "AvatarPhotoFade",
        ) { bmp ->
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = fallbackInitials,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else if (initials.isNotBlank()) {
                Text(
                    text = initials,
                    style = if (size >= 70.dp) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = contentColor,
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Person,
                    contentDescription = null,
                    tint = contentColor,
                )
            }
        }
    }
}

@Composable
fun ExpressiveSectionTitle(
    title: String,
    trailing: String? = null,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (!trailing.isNullOrBlank()) {
            Text(
                text = trailing,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SegmentedSurfaceCard(
    index: Int,
    totalCount: Int,
    onClick: (() -> Unit)? = null,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = segmentedItemShape(index, totalCount)
    val interactionSource = remember { MutableInteractionSource() }
    val haptics = rememberSigaaHaptics()
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) {
                    Modifier.expressivePressScale(interactionSource)
                } else {
                    Modifier
                }
            )
            .clip(shape)
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = interactionSource,
                        indication = ripple(),
                        onClick = {
                            haptics.tap()
                            onClick()
                        },
                    )
                } else {
                    Modifier
                }
            )
            .animateContentSize(animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec()),
        shape = shape,
        color = containerColor,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            content = content,
        )
    }
}

/**
 * Chip clicável de código de disciplina (ex.: `AGR001`) usado em todo o app:
 * tocar em cima navega diretamente para o menu da Turma Virtual daquela disciplina.
 */
@Composable
fun ClickableCourseCodeChip(
    code: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val clean = code.trim()
    if (clean.isBlank()) return
    val haptics = rememberSigaaHaptics()
    Surface(
        onClick = {
            haptics.tap()
            onClick()
        },
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = clean,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
            )
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = "Abrir disciplina $clean",
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

/**
 * Container com suporte real a Gestos Preditivos de Voltar (Android 13+/14+/15+/16):
 * acompanha o gesto do dedo em tempo real com escala, deslocamento direcional, sombra e cantos arredondados.
 */
@Composable
fun PredictiveBackContainer(
    enabled: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    var backProgress by remember { mutableFloatStateOf(0f) }
    var swipeEdge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }

    PredictiveBackHandler(enabled = enabled) { progressFlow ->
        try {
            progressFlow.collect { event ->
                swipeEdge = event.swipeEdge
                backProgress = event.progress.coerceIn(0f, 1f)
            }
            backProgress = 0f
            onBack()
        } catch (_: CancellationException) {
            backProgress = 0f
        }
    }

    val animatedProgress by animateFloatAsState(
        targetValue = backProgress,
        animationSpec = tween(durationMillis = if (backProgress > 0f) 16 else 180),
        label = "PredictiveBackProgress",
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                val p = animatedProgress
                val scale = 1f - (p * 0.10f)
                scaleX = scale
                scaleY = scale
                val dir = if (swipeEdge == BackEventCompat.EDGE_LEFT) 1f else -1f
                translationX = dir * p * 44.dp.toPx()
                if (p > 0.002f) {
                    clip = true
                    shape = RoundedCornerShape((p * 28f).dp)
                    shadowElevation = p * 18.dp.toPx()
                }
            },
        content = content,
    )
}


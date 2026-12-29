package br.unir.sigaa.app.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import br.unir.sigaa.sdk.StudentProfileForm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/**
 * Tela modal Material 3 Expressive para ajustar tamanho (zoom), posição e rotação da nova foto de perfil
 * antes da confirmação rápida de segurança do SIGAA.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ProfilePhotoCropDialog(
    sourceUri: Uri,
    onDismiss: () -> Unit,
    onCropConfirmed: (ByteArray) -> Unit,
) {
    val context = LocalContext.current
    val haptics = rememberSigaaHaptics()
    val scope = rememberCoroutineScope()

    var sourceBitmap by remember(sourceUri) { mutableStateOf<Bitmap?>(null) }
    var isLoadingBitmap by remember(sourceUri) { mutableStateOf(true) }
    var isCropping by remember { mutableStateOf(false) }
    var zoom by remember(sourceUri) { mutableFloatStateOf(1f) }
    var offset by remember(sourceUri) { mutableStateOf(Offset.Zero) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }

    LaunchedEffect(sourceUri) {
        isLoadingBitmap = true
        sourceBitmap = decodeSampledBitmapFromUri(context, sourceUri, maxDimension = 1600)
        isLoadingBitmap = false
    }

    fun clampOffset(raw: Offset, currentZoom: Float, bmp: Bitmap?, vp: IntSize): Offset {
        if (bmp == null || vp.width <= 0 || vp.height <= 0) return Offset.Zero
        val box = minOf(vp.width, vp.height).toFloat()
        val baseScale = maxOf(box / bmp.width.toFloat(), box / bmp.height.toFloat())
        val dispW = bmp.width * baseScale * currentZoom
        val dispH = bmp.height * baseScale * currentZoom
        val maxX = ((dispW - box) / 2f).coerceAtLeast(0f)
        val maxY = ((dispH - box) / 2f).coerceAtLeast(0f)
        return Offset(
            x = raw.x.coerceIn(-maxX, maxX),
            y = raw.y.coerceIn(-maxY, maxY),
        )
    }

    Dialog(
        onDismissRequest = { if (!isCropping) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = { Text("Ajustar foto", fontWeight = FontWeight.Bold) },
                        navigationIcon = {
                            IconButton(
                                onClick = { haptics.tap(); onDismiss() },
                                enabled = !isCropping,
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = "Cancelar")
                            }
                        },
                        actions = {
                            Button(
                                onClick = {
                                    val bmp = sourceBitmap ?: return@Button
                                    val vp = viewportSize
                                    if (vp.width <= 0 || vp.height <= 0) return@Button
                                    haptics.confirm()
                                    isCropping = true
                                    scope.launch {
                                        val bytes = withContext(Dispatchers.IO) {
                                            renderCroppedJpeg(
                                                bitmap = bmp,
                                                viewportPx = minOf(vp.width, vp.height).toFloat(),
                                                zoom = zoom,
                                                offset = offset,
                                                outputSizePx = 640,
                                            )
                                        }
                                        isCropping = false
                                        if (bytes != null && bytes.isNotEmpty()) {
                                            onCropConfirmed(bytes)
                                        } else {
                                            haptics.reject()
                                            onDismiss()
                                        }
                                    }
                                },
                                enabled = sourceBitmap != null && !isLoadingBitmap && !isCropping,
                                shape = CircleShape,
                                modifier = Modifier.padding(end = 12.dp),
                            ) {
                                if (isCropping) {
                                    LoadingIndicator(
                                        modifier = Modifier.size(18.dp),
                                        color = MaterialTheme.colorScheme.onPrimary,
                                    )
                                } else {
                                    Text("Avançar")
                                    Spacer(Modifier.width(4.dp))
                                    Icon(Icons.Rounded.Check, null, Modifier.size(18.dp))
                                }
                            }
                        },
                    )
                },
            ) { innerPadding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    Text(
                        text = "Arraste e faça pinça para enquadrar seu rosto dentro do círculo.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )

                    // Área interativa de recorte 1:1
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(28.dp))
                            .background(Color(0xFF101214))
                            .clipToBounds()
                            .onSizeChanged { newSize ->
                                viewportSize = newSize
                                offset = clampOffset(offset, zoom, sourceBitmap, newSize)
                            }
                            .pointerInput(sourceBitmap, viewportSize) {
                                detectTransformGestures { _, pan, gestureZoom, _ ->
                                    val nextZoom = (zoom * gestureZoom).coerceIn(1f, 4f)
                                    zoom = nextZoom
                                    offset = clampOffset(offset + pan, nextZoom, sourceBitmap, viewportSize)
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        val bmp = sourceBitmap
                        when {
                            isLoadingBitmap -> {
                                LoadingIndicator(modifier = Modifier.size(44.dp))
                            }
                            bmp == null -> {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(Icons.Rounded.BrokenImage, null, tint = Color.White, modifier = Modifier.size(44.dp))
                                    Text("Não foi possível abrir esta imagem.", color = Color.White)
                                }
                            }
                            else -> {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "Prévia da foto de perfil",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            scaleX = zoom
                                            scaleY = zoom
                                            translationX = offset.x
                                            translationY = offset.y
                                        },
                                )
                                // Máscara circular com contorno nítido M3
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val pad = size.minDimension * 0.04f
                                    val ovalRect = Rect(pad, pad, size.width - pad, size.height - pad)
                                    val scrimPath = Path().apply {
                                        fillType = PathFillType.EvenOdd
                                        addRect(Rect(0f, 0f, size.width, size.height))
                                        addOval(ovalRect)
                                    }
                                    drawPath(scrimPath, color = Color.Black.copy(alpha = 0.56f))
                                    drawOval(
                                        color = Color.White.copy(alpha = 0.92f),
                                        topLeft = ovalRect.topLeft,
                                        size = ovalRect.size,
                                        style = Stroke(width = 2.5.dp.toPx()),
                                    )
                                }
                            }
                        }
                    }

                    // Controle fino de Zoom + Botões Girar / Centralizar
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(Icons.Rounded.ZoomOut, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                                Slider(
                                    value = zoom,
                                    onValueChange = { next ->
                                        zoom = next
                                        offset = clampOffset(offset, next, sourceBitmap, viewportSize)
                                    },
                                    valueRange = 1f..4f,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(Icons.Rounded.ZoomIn, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                FilledTonalButton(
                                    onClick = {
                                        val current = sourceBitmap ?: return@FilledTonalButton
                                        haptics.tap()
                                        val rotated = rotateBitmap90(current)
                                        sourceBitmap = rotated
                                        zoom = 1f
                                        offset = Offset.Zero
                                    },
                                    shape = CircleShape,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.RotateRight, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Girar 90°")
                                }
                                OutlinedButton(
                                    onClick = {
                                        haptics.tap()
                                        zoom = 1f
                                        offset = Offset.Zero
                                    },
                                    shape = CircleShape,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Rounded.CenterFocusStrong, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Centralizar")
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
 * Bottom Sheet compacto Material 3 Expressive (com alça no topo) para confirmar APENAS
 * a troca de foto de perfil — já trazendo o desafio de segurança pré-preenchido automaticamente
 * quando disponível e senha opcional (em branco usa a da sessão).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun QuickProfilePhotoConfirmDialog(
    photoBytes: ByteArray,
    form: StudentProfileForm?,
    suggestedChallengeValue: String = "",
    isLoadingForm: Boolean,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onConfirmUpload: (challengeValue: String, confirmPassword: String) -> Unit,
) {
    val haptics = rememberSigaaHaptics()
    var challengeValue by remember(form?.challengeFieldName, suggestedChallengeValue) {
        mutableStateOf(suggestedChallengeValue)
    }
    var confirmPassword by remember { mutableStateOf("") }
    val wasAutoFilled = suggestedChallengeValue.isNotBlank() && challengeValue == suggestedChallengeValue

    val previewBitmap = remember(photoBytes) {
        runCatching { BitmapFactory.decodeByteArray(photoBytes, 0, photoBytes.size)?.asImageBitmap() }.getOrNull()
    }

    ModalBottomSheet(
        onDismissRequest = { if (!isSaving) onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = { BottomSheetDefaults.DragHandle() },
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp)
                .navigationBarsPadding()
                .imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = "Confirmar nova foto",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )

            if (previewBitmap != null) {
                Box(contentAlignment = Alignment.BottomEnd) {
                    Image(
                        bitmap = previewBitmap,
                        contentDescription = "Nova foto de perfil",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(120.dp)
                            .clip(CircleShape)
                            .border(3.dp, MaterialTheme.colorScheme.primary, CircleShape),
                    )
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(32.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(16.dp))
                        }
                    }
                }
            }

            when {
                isLoadingForm && form == null -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(vertical = 12.dp),
                    ) {
                        LoadingIndicator(modifier = Modifier.size(22.dp))
                        Text(
                            text = "Preparando verificação do SIGAA...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                form != null -> {
                    Text(
                        text = if (wasAutoFilled) {
                            "Verificação do SIGAA preenchida automaticamente! Basta revisar e tocar em Salvar Foto."
                        } else {
                            "O SIGAA exige a confirmação abaixo para salvar sua foto (os demais dados do perfil permanecem intactos)."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    if (form.challengeLabel.isNotBlank()) {
                        OutlinedTextField(
                            value = challengeValue,
                            onValueChange = { challengeValue = it },
                            label = { Text(form.challengeLabel) },
                            supportingText = if (wasAutoFilled) {
                                { Text("Preenchido automaticamente com seus dados do SIGAA") }
                            } else null,
                            leadingIcon = { Icon(Icons.Rounded.VerifiedUser, null) },
                            trailingIcon = if (wasAutoFilled) {
                                { Icon(Icons.Rounded.CheckCircle, null, tint = MaterialTheme.colorScheme.primary) }
                            } else null,
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    OutlinedTextField(
                        value = confirmPassword,
                        onValueChange = { confirmPassword = it },
                        label = { Text("Senha do SIGAA (opcional)") },
                        supportingText = { Text("Deixe em branco para usar automaticamente a senha salva.") },
                        leadingIcon = { Icon(Icons.Rounded.Lock, null) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                else -> {
                    Text(
                        text = "Não foi possível obter o desafio de segurança do SIGAA. Tente novamente.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = { haptics.tap(); onDismiss() },
                    enabled = !isSaving,
                    shape = CircleShape,
                    modifier = Modifier.weight(1f).height(50.dp),
                ) {
                    Text("Cancelar")
                }
                Button(
                    onClick = {
                        haptics.confirm()
                        onConfirmUpload(challengeValue, confirmPassword)
                    },
                    enabled = form != null && !isLoadingForm && !isSaving &&
                        (form.challengeFieldName.isBlank() || challengeValue.isNotBlank()),
                    shape = CircleShape,
                    modifier = Modifier.weight(1.4f).height(50.dp),
                ) {
                    if (isSaving) {
                        LoadingIndicator(
                            modifier = Modifier.size(18.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Enviando...")
                    } else {
                        Icon(Icons.Rounded.CloudUpload, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Salvar Foto")
                    }
                }
            }
        }
    }
}

private suspend fun decodeSampledBitmapFromUri(
    context: Context,
    uri: Uri,
    maxDimension: Int,
): Bitmap? = withContext(Dispatchers.IO) {
    runCatching {
        val raw = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@runCatching null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
        var sample = 1
        while (bounds.outWidth / sample > maxDimension * 2 || bounds.outHeight / sample > maxDimension * 2) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = BitmapFactory.decodeByteArray(raw, 0, raw.size, opts) ?: return@runCatching null
        val scale = minOf(1f, maxDimension.toFloat() / maxOf(bmp.width, bmp.height).toFloat())
        if (scale < 1f) {
            Bitmap.createScaledBitmap(
                bmp,
                (bmp.width * scale).toInt().coerceAtLeast(1),
                (bmp.height * scale).toInt().coerceAtLeast(1),
                true,
            ).also { if (it !== bmp) bmp.recycle() }
        } else {
            bmp
        }
    }.getOrNull()
}

private fun rotateBitmap90(src: Bitmap): Bitmap {
    val matrix = Matrix().apply { postRotate(90f) }
    return Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
}

private fun renderCroppedJpeg(
    bitmap: Bitmap,
    viewportPx: Float,
    zoom: Float,
    offset: Offset,
    outputSizePx: Int,
): ByteArray? = runCatching {
    val out = Bitmap.createBitmap(outputSizePx, outputSizePx, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(out)
    canvas.drawColor(android.graphics.Color.WHITE)

    val baseScale = maxOf(viewportPx / bitmap.width.toFloat(), viewportPx / bitmap.height.toFloat())
    val outScale = outputSizePx.toFloat() / viewportPx
    val totalScale = baseScale * zoom * outScale

    val matrix = Matrix().apply {
        postTranslate(-bitmap.width / 2f, -bitmap.height / 2f)
        postScale(totalScale, totalScale)
        postTranslate(outputSizePx / 2f + offset.x * outScale, outputSizePx / 2f + offset.y * outScale)
    }
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    canvas.drawBitmap(bitmap, matrix, paint)

    val baos = ByteArrayOutputStream()
    out.compress(Bitmap.CompressFormat.JPEG, 90, baos)
    out.recycle()
    baos.toByteArray()
}.getOrNull()

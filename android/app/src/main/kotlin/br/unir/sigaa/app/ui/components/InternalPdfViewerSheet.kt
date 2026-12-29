package br.unir.sigaa.app.ui.components

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Visualizador interno nativo de PDF (`PdfRenderer`) com:
 * - Gesto de pinça para zoom (1x–4x) + arraste + duplo toque
 * - Controles rápidos de zoom (+ / - / 100%) e indicador de página atual
 * - Botão explícito "Baixar" que salva direto em Downloads/SIGAA_UNIR sem forçar abrir em app externo
 * - Botão opcional "Abrir em outro app" caso o usuário queira compartilhar/imprimir
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun InternalPdfViewerSheet(
    file: File,
    title: String,
    isSaving: Boolean = false,
    onSaveToDownloads: () -> Unit,
    onOpenExternal: () -> Unit,
    onDismiss: () -> Unit,
) {
    var pages by remember(file.absolutePath) { mutableStateOf<List<Bitmap>>(emptyList()) }
    var isRendering by remember(file.absolutePath) { mutableStateOf(true) }
    var renderError by remember(file.absolutePath) { mutableStateOf<String?>(null) }

    var scale by remember(file.absolutePath) { mutableFloatStateOf(1f) }
    var offset by remember(file.absolutePath) { mutableStateOf(Offset.Zero) }
    val listState = rememberLazyListState()
    val currentPage by remember {
        derivedStateOf { (listState.firstVisibleItemIndex + 1).coerceAtLeast(1) }
    }

    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        val nextScale = (scale * zoomChange).coerceIn(1f, 4f)
        scale = nextScale
        offset = if (nextScale > 1.05f) {
            Offset(
                x = (offset.x + panChange.x).coerceIn(-650f * (nextScale - 1f), 650f * (nextScale - 1f)),
                y = (offset.y + panChange.y).coerceIn(-400f * (nextScale - 1f), 400f * (nextScale - 1f)),
            )
        } else {
            Offset.Zero
        }
    }

    LaunchedEffect(file.absolutePath) {
        isRendering = true
        renderError = null
        val rendered = withContext(Dispatchers.IO) {
            runCatching {
                val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                val renderer = PdfRenderer(pfd)
                val list = mutableListOf<Bitmap>()
                try {
                    val count = renderer.pageCount.coerceAtMost(30)
                    for (i in 0 until count) {
                        renderer.openPage(i).use { page ->
                            val renderScale = 2
                            val bmp = Bitmap.createBitmap(
                                (page.width * renderScale).coerceAtMost(1800),
                                (page.height * renderScale).coerceAtMost(2400),
                                Bitmap.Config.ARGB_8888,
                            )
                            bmp.eraseColor(android.graphics.Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            list.add(bmp)
                        }
                    }
                } finally {
                    renderer.close()
                    pfd.close()
                }
                list
            }
        }
        rendered.onSuccess {
            pages = it
            isRendering = false
        }.onFailure {
            renderError = it.message ?: "Não foi possível renderizar o PDF internamente."
            isRendering = false
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 720.dp)
                .padding(horizontal = 16.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (pages.isNotEmpty()) {
                        Text(
                            text = "Página $currentPage de ${pages.size} • Zoom ${(scale * 100).toInt()}%",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                var requestedSave by remember(file.absolutePath) { mutableStateOf(false) }
                val savedFeedback = requestedSave && !isSaving
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilledTonalButton(
                        onClick = {
                            requestedSave = true
                            onSaveToDownloads()
                        },
                        enabled = !isSaving,
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        if (isSaving) {
                            LoadingIndicator(modifier = Modifier.size(18.dp))
                        } else {
                            Icon(
                                if (savedFeedback) Icons.Rounded.CheckCircle else Icons.Rounded.Download,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                        Text(
                            when {
                                isSaving -> "Baixando..."
                                savedFeedback -> "Salvo"
                                else -> "Baixar"
                            },
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                    FilledTonalIconButton(onClick = onOpenExternal) {
                        Icon(Icons.Rounded.Share, contentDescription = "Compartilhar / Abrir externo")
                    }
                }
            }

            if (pages.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilledTonalIconButton(
                        onClick = {
                            scale = (scale - 0.5f).coerceAtLeast(1f)
                            if (scale <= 1.05f) offset = Offset.Zero
                        },
                        enabled = scale > 1f,
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(Icons.Rounded.ZoomOut, contentDescription = "Diminuir zoom", modifier = Modifier.size(18.dp))
                    }
                    FilledTonalIconButton(
                        onClick = { scale = (scale + 0.5f).coerceAtMost(4f) },
                        enabled = scale < 4f,
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(Icons.Rounded.ZoomIn, contentDescription = "Aumentar zoom", modifier = Modifier.size(18.dp))
                    }
                    if (scale > 1.05f) {
                        AssistChip(
                            onClick = {
                                scale = 1f
                                offset = Offset.Zero
                            },
                            label = { Text("Resetar zoom") },
                            shape = CircleShape,
                        )
                    } else {
                        Text(
                            text = "Use pinça ou duplo toque para dar zoom",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            when {
                isRendering -> {
                    ExpressiveLoadingState("Renderizando PDF...")
                }
                renderError != null -> {
                    ExpressiveEmptyState(
                        icon = Icons.Rounded.PictureAsPdf,
                        title = "Não foi possível visualizar aqui",
                        subtitle = renderError.orEmpty(),
                        actionLabel = "Baixar no armazenamento",
                        onAction = onSaveToDownloads,
                    )
                }
                else -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clip(RoundedCornerShape(18.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                            .pointerInput(Unit) {
                                detectTapGestures(
                                    onDoubleTap = {
                                        if (scale > 1.1f) {
                                            scale = 1f
                                            offset = Offset.Zero
                                        } else {
                                            scale = 2.2f
                                        }
                                    }
                                )
                            }
                            .transformable(state = transformState, enabled = scale > 1.01f),
                    ) {
                        LazyColumn(
                            state = listState,
                            userScrollEnabled = scale <= 1.05f,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            contentPadding = PaddingValues(10.dp),
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                    translationX = offset.x
                                    translationY = offset.y
                                },
                        ) {
                            items(pages.size) { index ->
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    tonalElevation = 2.dp,
                                    color = Color.White,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column {
                                        Image(
                                            bitmap = pages[index].asImageBitmap(),
                                            contentDescription = "Página ${index + 1}",
                                            contentScale = ContentScale.FillWidth,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(14.dp)),
                                        )
                                        Text(
                                            text = "Página ${index + 1} de ${pages.size}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.DarkGray,
                                            modifier = Modifier
                                                .align(Alignment.CenterHorizontally)
                                                .padding(vertical = 4.dp),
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

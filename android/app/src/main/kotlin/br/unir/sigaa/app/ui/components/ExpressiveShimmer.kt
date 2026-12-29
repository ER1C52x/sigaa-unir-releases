package br.unir.sigaa.app.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Efeito shimmer suave em Material 3 Expressive para placeholders de carregamento
 * (Turmas, Notas e Portal — item 4.2).
 */
@Composable
fun rememberExpressiveShimmerBrush(): Brush {
    val base = MaterialTheme.colorScheme.surfaceContainerHigh
    val highlight = MaterialTheme.colorScheme.surfaceContainerLowest
    val transition = rememberInfiniteTransition(label = "ExpressiveShimmer")
    val translateAnim by transition.animateFloat(
        initialValue = -400f,
        targetValue = 1200f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1250, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "ShimmerOffset",
    )
    return Brush.linearGradient(
        colors = listOf(base, highlight, base),
        start = Offset(translateAnim, 0f),
        end = Offset(translateAnim + 420f, 180f),
    )
}

@Composable
fun ShimmerBox(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(14.dp),
    brush: Brush = rememberExpressiveShimmerBrush(),
) {
    Box(
        modifier = modifier
            .clip(shape)
            .background(brush),
    )
}

@Composable
fun CoursesSkeletonPlaceholder(
    modifier: Modifier = Modifier,
) {
    val brush = rememberExpressiveShimmerBrush()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        repeat(3) { idx ->
            Surface(
                shape = segmentedItemShape(idx, 3),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ShimmerBox(modifier = Modifier.size(46.dp), shape = CircleShape, brush = brush)
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ShimmerBox(modifier = Modifier.fillMaxWidth(0.32f).height(14.dp), shape = CircleShape, brush = brush)
                        ShimmerBox(modifier = Modifier.fillMaxWidth(0.84f).height(18.dp), brush = brush)
                        ShimmerBox(modifier = Modifier.fillMaxWidth(0.56f).height(12.dp), brush = brush)
                    }
                }
            }
        }
    }
}

@Composable
fun GradesSkeletonPlaceholder(
    modifier: Modifier = Modifier,
) {
    val brush = rememberExpressiveShimmerBrush()
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(3) {
                ShimmerBox(modifier = Modifier.width(86.dp).height(34.dp), shape = CircleShape, brush = brush)
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            repeat(3) {
                Surface(
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ShimmerBox(modifier = Modifier.fillMaxWidth(0.6f).height(12.dp), brush = brush)
                        ShimmerBox(modifier = Modifier.fillMaxWidth(0.8f).height(26.dp), brush = brush)
                    }
                }
            }
        }
        repeat(4) { idx ->
            Surface(
                shape = segmentedItemShape(idx, 4),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ShimmerBox(modifier = Modifier.size(54.dp), shape = RoundedCornerShape(18.dp), brush = brush)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ShimmerBox(modifier = Modifier.fillMaxWidth(0.45f).height(14.dp), shape = CircleShape, brush = brush)
                        ShimmerBox(modifier = Modifier.fillMaxWidth(0.88f).height(16.dp), brush = brush)
                        ShimmerBox(modifier = Modifier.fillMaxWidth(0.68f).height(12.dp), brush = brush)
                    }
                }
            }
        }
    }
}

@Composable
fun PortalSectionSkeletonPlaceholder(
    modifier: Modifier = Modifier,
    itemCount: Int = 4,
    cardHeight: Dp = 96.dp,
) {
    val brush = rememberExpressiveShimmerBrush()
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ShimmerBox(modifier = Modifier.fillMaxWidth().height(110.dp), shape = RoundedCornerShape(24.dp), brush = brush)
        repeat(itemCount) { idx ->
            Surface(
                shape = segmentedItemShape(idx, itemCount),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth().height(cardHeight),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ShimmerBox(modifier = Modifier.fillMaxWidth(0.42f).height(14.dp), shape = CircleShape, brush = brush)
                    ShimmerBox(modifier = Modifier.fillMaxWidth(0.85f).height(16.dp), brush = brush)
                    ShimmerBox(modifier = Modifier.fillMaxWidth(0.62f).height(12.dp), brush = brush)
                }
            }
        }
    }
}

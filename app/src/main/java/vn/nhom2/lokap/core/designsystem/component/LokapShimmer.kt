package vn.nhom2.lokap.core.designsystem.component

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import vn.nhom2.lokap.core.designsystem.theme.LokapTheme

fun Modifier.lokapShimmer(shape: Shape = RoundedCornerShape(8.dp)): Modifier = composed {
    val colors = LokapTheme.colors
    val shimmerColors = remember(colors.isDark, colors.surfaceHigh, colors.surface) {
        if (colors.isDark) {
            listOf(
                colors.surfaceHigh,
                colors.surfaceHigh.copy(alpha = 0.5f),
                colors.surfaceHigh
            )
        } else {
            listOf(
                colors.surfaceHigh.copy(alpha = 0.85f),
                colors.surface.copy(alpha = 0.35f),
                colors.surfaceHigh.copy(alpha = 0.85f)
            )
        }
    }

    val transition = rememberInfiniteTransition(label = "ShimmerTransition")
    val translateAnim = transition.animateFloat(
        initialValue = -500f,
        targetValue = 1200f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1300, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ShimmerTranslation"
    )

    this
        .clip(shape)
        .drawBehind {
            val offset = translateAnim.value
            drawRect(
                brush = Brush.linearGradient(
                    colors = shimmerColors,
                    start = Offset(offset, offset),
                    end = Offset(offset + 300f, offset + 300f)
                )
            )
        }
}

@Composable
fun LokapShimmerBox(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(8.dp)
) {
    Box(modifier = modifier.lokapShimmer(shape))
}

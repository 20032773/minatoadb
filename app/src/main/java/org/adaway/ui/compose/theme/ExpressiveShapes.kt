package org.adaway.ui.compose.theme

import android.graphics.Matrix
import android.graphics.Path as AndroidPath
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.circle
import androidx.graphics.shapes.star
import androidx.graphics.shapes.toPath
import kotlin.math.PI
import kotlin.math.sin

/**
 * Material 3 Expressive shapes built with AndroidX graphics-shapes,
 * matching the original MinatoADB M3E visual language.
 */
object ExpressiveShapes {
    val CIRCLE: RoundedPolygon = RoundedPolygon.circle(numVertices = 12).normalized()
    val COOKIE_9: RoundedPolygon = starPolygon(vertices = 9, innerRadius = 0.8f, rounding = 0.5f)
    val COOKIE_12: RoundedPolygon = starPolygon(vertices = 12, innerRadius = 0.82f, rounding = 0.45f)
    val SOFT_BURST: RoundedPolygon = starPolygon(vertices = 10, innerRadius = 0.68f, rounding = 0.12f)

    private fun starPolygon(vertices: Int, innerRadius: Float, rounding: Float): RoundedPolygon {
        val corner = CornerRounding(rounding)
        return RoundedPolygon.star(
            numVerticesPerRadius = vertices,
            radius = 1f,
            innerRadius = innerRadius,
            rounding = corner,
            innerRounding = corner
        ).normalized()
    }
}

private val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)

/**
 * Animated Material 3 Expressive shape-morphing badge (500ms morph + color transition).
 */
@Composable
fun MorphingExpressiveBadge(
    targetShape: RoundedPolygon,
    containerColor: Color,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    var previousShape by remember { mutableStateOf(targetShape) }
    var currentShape by remember { mutableStateOf(targetShape) }
    val morphProgress = remember { Animatable(1f) }
    val animatedColor by animateColorAsState(
        targetValue = containerColor,
        animationSpec = tween(durationMillis = 500, easing = EmphasizedDecelerate),
        label = "badgeColor"
    )

    LaunchedEffect(targetShape) {
        if (targetShape !== currentShape) {
            previousShape = currentShape
            currentShape = targetShape
            morphProgress.snapTo(0f)
            morphProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 500, easing = EmphasizedDecelerate)
            )
        }
    }

    val morph = remember(previousShape, currentShape) {
        if (previousShape === currentShape) null else Morph(previousShape, currentShape)
    }
    val androidPath = remember { AndroidPath() }
    val matrix = remember { Matrix() }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            androidPath.reset()
            if (morph != null && morphProgress.value < 1f) {
                morph.toPath(morphProgress.value, androidPath)
            } else {
                currentShape.toPath(androidPath)
            }
            matrix.reset()
            matrix.setScale(size.width, size.height)
            androidPath.transform(matrix)
            drawPath(path = androidPath.asComposePath(), color = animatedColor)
        }
        content()
    }
}

/**
 * Material 3 Expressive wavy linear progress indicator (determinate or indeterminate).
 */
@Composable
fun WavyLinearProgressIndicator(
    indicatorColor: Color,
    trackColor: Color,
    modifier: Modifier = Modifier,
    progress: Float? = null,
    height: Dp = 10.dp
) {
    val infiniteTransition = rememberInfiniteTransition(label = "wavyProgress")
    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1100, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wavePhase"
    )
    val indeterminateOffset by infiniteTransition.animateFloat(
        initialValue = -0.35f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = EmphasizedDecelerate),
            repeatMode = RepeatMode.Restart
        ),
        label = "indeterminateOffset"
    )

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
    ) {
        val strokeWidth = 4.dp.toPx()
        val midY = size.height / 2f
        val amplitude = (size.height - strokeWidth) / 2.2f
        val wavelength = 28.dp.toPx()

        // Track
        drawLine(
            color = trackColor,
            start = androidx.compose.ui.geometry.Offset(strokeWidth / 2f, midY),
            end = androidx.compose.ui.geometry.Offset(size.width - strokeWidth / 2f, midY),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )

        val startX = if (progress != null) {
            strokeWidth / 2f
        } else {
            (indeterminateOffset * size.width).coerceIn(strokeWidth / 2f, size.width - strokeWidth / 2f)
        }
        val endX = if (progress != null) {
            (progress.coerceIn(0f, 1f) * (size.width - strokeWidth) + strokeWidth / 2f)
        } else {
            ((indeterminateOffset + 0.38f) * size.width).coerceIn(startX, size.width - strokeWidth / 2f)
        }

        if (endX > startX + 1f) {
            val wavePath = Path()
            val step = 3f
            var x = startX
            var first = true
            while (x <= endX) {
                val y = midY + amplitude * sin((x / wavelength) * (2.0 * PI) - phase).toFloat()
                if (first) {
                    wavePath.moveTo(x, y)
                    first = false
                } else {
                    wavePath.lineTo(x, y)
                }
                x += step
            }
            drawPath(
                path = wavePath,
                color = indicatorColor,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )
        }
    }
}

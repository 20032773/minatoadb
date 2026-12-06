package org.adaway.ui.compose.theme

import android.graphics.Matrix
import android.graphics.Path as AndroidPath
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.toPath

/**
 * Official Material 3 Expressive shapes from `androidx.compose.material3.MaterialShapes`.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
object ExpressiveShapes {
    val CIRCLE: RoundedPolygon = MaterialShapes.Circle
    val COOKIE_9: RoundedPolygon = MaterialShapes.Cookie9Sided
    val COOKIE_12: RoundedPolygon = MaterialShapes.Cookie12Sided
    val SOFT_BURST: RoundedPolygon = MaterialShapes.SoftBurst
    val HEART: RoundedPolygon = MaterialShapes.Heart
    val SUNNY: RoundedPolygon = MaterialShapes.Sunny

    /**
     * Radially symmetric M3E polygon sequence for active status badges so a stationary
     * center icon (e.g., the dove) stays comfortably framed while the polygon rotates & morphs.
     */
    val ACTIVE_BADGE_POLYGONS: List<RoundedPolygon> = listOf(
        MaterialShapes.Cookie12Sided,
        MaterialShapes.Sunny,
        MaterialShapes.Cookie9Sided,
        MaterialShapes.SoftBurst,
        MaterialShapes.Flower,
        MaterialShapes.Cookie7Sided,
        MaterialShapes.VerySunny
    )
}

/**
 * Material 3 Expressive shape-morphing badge driven by the active [MaterialTheme.motionScheme]
 * spring physics (`slowSpatialSpec` for morph, `defaultEffectsSpec` for color).
 *
 * When [activeLoading] is `true`, renders the official M3E multi-polygon rotating/morphing
 * [LoadingIndicator] behind the stationary [content] overlay.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MorphingExpressiveBadge(
    targetShape: RoundedPolygon,
    containerColor: Color,
    modifier: Modifier = Modifier,
    activeLoading: Boolean = false,
    loadingIndicatorSize: Dp = 108.dp,
    content: @Composable BoxScope.() -> Unit
) {
    var previousShape by remember { mutableStateOf(targetShape) }
    var currentShape by remember { mutableStateOf(targetShape) }
    val morphProgress = remember { Animatable(1f) }
    val spatialSpec = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
    val effectsSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Color>()
    val animatedColor by animateColorAsState(
        targetValue = containerColor,
        animationSpec = effectsSpec,
        label = "badgeColor"
    )

    LaunchedEffect(targetShape) {
        if (targetShape !== currentShape) {
            previousShape = currentShape
            currentShape = targetShape
            morphProgress.snapTo(0f)
            morphProgress.animateTo(
                targetValue = 1f,
                animationSpec = spatialSpec
            )
        }
    }

    val morph = remember(previousShape, currentShape) {
        if (previousShape === currentShape) null else Morph(previousShape, currentShape)
    }
    val androidPath = remember { AndroidPath() }
    val matrix = remember { Matrix() }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Crossfade(
            targetState = activeLoading,
            animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
            label = "badgeMode"
        ) { isSpinning ->
            if (isSpinning) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    LoadingIndicator(
                        modifier = Modifier.requiredSize(loadingIndicatorSize),
                        color = animatedColor,
                        polygons = ExpressiveShapes.ACTIVE_BADGE_POLYGONS
                    )
                }
            } else {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    androidPath.reset()
                    val clamped = morphProgress.value.coerceIn(0f, 1f)
                    if (morph != null && clamped < 1f) {
                        morph.toPath(clamped, androidPath)
                    } else {
                        currentShape.toPath(androidPath)
                    }
                    matrix.reset()
                    matrix.setScale(size.width, size.height)
                    androidPath.transform(matrix)
                    drawPath(path = androidPath.asComposePath(), color = animatedColor)
                }
            }
        }
        // Stationary foreground icon/content (never rotates)
        content()
    }
}

/**
 * Official Material 3 Expressive wavy linear progress indicator (determinate or indeterminate).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun WavyLinearProgressIndicator(
    indicatorColor: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    modifier: Modifier = Modifier,
    progress: Float? = null,
    @Suppress("UNUSED_PARAMETER") height: Dp = 10.dp
) {
    if (progress != null) {
        val clamped = progress.coerceIn(0f, 1f)
        LinearWavyProgressIndicator(
            progress = { clamped },
            modifier = modifier.fillMaxWidth(),
            color = indicatorColor,
            trackColor = trackColor
        )
    } else {
        LinearWavyProgressIndicator(
            modifier = modifier.fillMaxWidth(),
            color = indicatorColor,
            trackColor = trackColor
        )
    }
}

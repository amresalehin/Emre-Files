package com.amresalehin.emregallery.core.ui

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Propagates whether the enclosing persistent screen host is currently eligible to
 * intercept back gestures (false when retained off-screen behind another destination).
 */
internal val LocalScreenBackActive = compositionLocalOf { true }

internal data class PredictiveBackTransform(
    val scale: Float,
    val translationX: Float,
    val cornerRadiusDp: Float,
    val shadowElevationDp: Float
)

internal fun computePredictiveBackTransform(
    progress: Float,
    swipeEdge: Int,
    maxShiftPx: Float
): PredictiveBackTransform {
    val p = progress.coerceIn(0f, 1f)
    val scale = 1f - (p * 0.12f)
    val shift = if (swipeEdge == BackEventCompat.EDGE_LEFT) {
        p * maxShiftPx
    } else {
        -p * maxShiftPx
    }
    return PredictiveBackTransform(
        scale = scale,
        translationX = shift,
        cornerRadiusDp = p * 28f,
        shadowElevationDp = p * 20f
    )
}

private val PredictiveCornerShapeCache: Array<RoundedCornerShape> = Array(29) { dpVal ->
    RoundedCornerShape(dpVal.dp)
}

internal fun predictiveRoundedShapeForDp(cornerRadiusDp: Float): RoundedCornerShape {
    val idx = cornerRadiusDp.roundToInt().coerceIn(0, PredictiveCornerShapeCache.lastIndex)
    return PredictiveCornerShapeCache[idx]
}

internal fun Modifier.predictiveBackForegroundLayer(
    active: Boolean,
    progressProvider: () -> Float,
    edgeProvider: () -> Int
): Modifier = this.graphicsLayer {
    if (!active) return@graphicsLayer
    val p = progressProvider().coerceIn(0f, 1f)
    if (p <= 0.001f) return@graphicsLayer
    val t = computePredictiveBackTransform(
        progress = p,
        swipeEdge = edgeProvider(),
        maxShiftPx = 48.dp.toPx()
    )
    scaleX = t.scale
    scaleY = t.scale
    translationX = t.translationX
    shape = predictiveRoundedShapeForDp(t.cornerRadiusDp)
    clip = true
    shadowElevation = t.shadowElevationDp.dp.toPx()
}

@Composable
internal fun PredictiveBackSubScreenContainer(
    enabled: Boolean = true,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val scope = rememberCoroutineScope()
    val isBackActive = LocalScreenBackActive.current && enabled
    var isPredictiveBackActive by remember { mutableStateOf(false) }
    val predictiveBackProgress = remember { Animatable(0f) }
    var predictiveBackEdge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }

    PredictiveBackHandler(enabled = isBackActive) { progress: Flow<BackEventCompat> ->
        var cancelled = false
        try {
            isPredictiveBackActive = true
            progress.collect { backEvent ->
                predictiveBackEdge = backEvent.swipeEdge
                predictiveBackProgress.snapTo(backEvent.progress)
            }
            onBack()
        } catch (e: CancellationException) {
            cancelled = true
            scope.launch {
                try {
                    predictiveBackProgress.animateTo(
                        targetValue = 0f,
                        animationSpec = spring(dampingRatio = 0.85f, stiffness = 500f)
                    )
                } finally {
                    isPredictiveBackActive = false
                }
            }
            throw e
        } finally {
            if (!cancelled) {
                isPredictiveBackActive = false
                scope.launch { predictiveBackProgress.snapTo(0f) }
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .predictiveBackForegroundLayer(
                active = isPredictiveBackActive,
                progressProvider = { predictiveBackProgress.value },
                edgeProvider = { predictiveBackEdge }
            )
    ) {
        content()
    }
}

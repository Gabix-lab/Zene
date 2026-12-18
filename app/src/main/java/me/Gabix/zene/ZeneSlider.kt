package me.Gabix.zene

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * A Zene saját csúszkája.
 *
 * Kapszula alakú sáv: a kitöltött rész a téma elsődleges → harmadleges színű
 * átmenetét viseli, a háttér finom áttetsző szín. A fogantyú egy kis „lemez"
 * (elsődleges színű korong középen háttérszínű ponttal), nyomásra felnő és
 * halvány fénygyűrű jelenik meg körülötte. Koppintással bárhová ugortható,
 * húzással folyamatosan állítható.
 */
@Composable
fun ZeneSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    onValueChangeFinished: (() -> Unit)? = null,
    enabled: Boolean = true,
    trackHeight: Dp = 10.dp,
    thumbSize: Dp = 22.dp
) {
    val scheme = MaterialTheme.colorScheme
    val trackColor = scheme.onSurface.copy(alpha = 0.10f)
    val startColor = scheme.primary
    val endColor = scheme.tertiary
    val thumbColor = scheme.primary
    val dotColor = scheme.surface

    // A gesztuskezelő csak az `enabled` változásra indul újra; a legfrissebb
    // visszahívásokat és tartományt a State wrapper biztosítja (különben a
    // húzás közbeni újraszámolás megszakítaná a drag gesztust).
    val currentRange by rememberUpdatedState(valueRange)
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val currentOnFinished by rememberUpdatedState(onValueChangeFinished)

    var dragging by remember { mutableStateOf(false) }
    val press by animateFloatAsState(
        targetValue = if (dragging) 1f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "ZeneSliderPress"
    )

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(40.dp)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                val knobPx = thumbSize.toPx()

                fun valueAt(x: Float): Float {
                    val travel = (size.width - knobPx).coerceAtLeast(1f)
                    val fraction = ((x - knobPx / 2f) / travel).coerceIn(0f, 1f)
                    val range = currentRange
                    return range.start +
                        fraction * (range.endInclusive - range.start)
                }

                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    dragging = true
                    currentOnValueChange(valueAt(down.position.x))

                    var pointerId = down.id
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == pointerId }
                            ?: event.changes.firstOrNull()
                            ?: break
                        pointerId = change.id
                        if (!change.pressed) {
                            change.consume()
                            break
                        }
                        currentOnValueChange(valueAt(change.position.x))
                        change.consume()
                    }
                    dragging = false
                    currentOnFinished?.invoke()
                }
            }
    ) {
        val alpha = if (enabled) 1f else 0.4f
        val trackPx = trackHeight.toPx().coerceAtLeast(2f)
        val knobPx = thumbSize.toPx()
        val centerY = size.height / 2f
        val corner = CornerRadius(trackPx / 2f, trackPx / 2f)

        val range = valueRange.endInclusive - valueRange.start
        val fraction = if (range > 0f) {
            ((value - valueRange.start) / range).coerceIn(0f, 1f)
        } else {
            0f
        }
        val travel = (size.width - knobPx).coerceAtLeast(0f)
        val knobX = knobPx / 2f + fraction * travel

        // Sáv háttér
        drawRoundRect(
            color = trackColor.copy(alpha = trackColor.alpha * alpha),
            topLeft = Offset(0f, centerY - trackPx / 2f),
            size = Size(size.width, trackPx),
            cornerRadius = corner
        )

        // Kitöltött rész átmenettel
        if (fraction > 0f) {
            val fillWidth = knobX.coerceAtLeast(trackPx)
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        startColor.copy(alpha = alpha),
                        endColor.copy(alpha = alpha)
                    ),
                    startX = 0f,
                    endX = size.width.coerceAtLeast(1f)
                ),
                topLeft = Offset(0f, centerY - trackPx / 2f),
                size = Size(fillWidth, trackPx),
                cornerRadius = corner
            )
        }

        // Nyomásra halvány fénygyűrű a fogantyú körül
        if (press > 0.01f) {
            drawCircle(
                color = thumbColor.copy(alpha = 0.16f * press * alpha),
                radius = knobPx * 0.85f * (1f + 0.25f * press),
                center = Offset(knobX, centerY)
            )
        }

        // Fogantyú: korong kis középponti ponttal
        val thumbRadius = (knobPx / 2f) * (1f + 0.18f * press)
        drawCircle(
            color = thumbColor.copy(alpha = alpha),
            radius = thumbRadius,
            center = Offset(knobX, centerY)
        )
        drawCircle(
            color = dotColor.copy(alpha = alpha),
            radius = thumbRadius * 0.32f,
            center = Offset(knobX, centerY)
        )
    }
}

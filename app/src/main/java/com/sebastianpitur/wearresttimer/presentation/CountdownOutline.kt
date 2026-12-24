package com.sebastianpitur.wearresttimer.presentation

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import java.util.Locale

// Shared by the watch (TimerScreen) and phone (PhoneTimerScreen) layouts.

/**
 * Countdown outline: a rounded-rectangle track with the remaining fraction drawn
 * over it, starting at top centre and running clockwise (like the old ring).
 */
@Composable
internal fun RoundedRectProgress(
    progress: Float,
    modifier: Modifier = Modifier,
    cornerRadius: Dp,
    strokeWidth: Dp,
    indicatorColor: Color,
    trackColor: Color,
    /** 0..1 while a hold is in progress: drawn over the outline in [holdColor]. */
    holdProgress: Float = 0f,
    holdColor: Color = Color.Red,
) {
    Canvas(modifier) {
        val stroke = strokeWidth.toPx()
        // Inset by half the stroke so the outline isn't clipped at the bounds.
        val inset = stroke / 2f
        val radius = cornerRadius.toPx().coerceAtMost(minOf(size.width, size.height) / 2f - inset)
        val outline = roundedRectFromTopCenter(
            left = inset,
            top = inset,
            right = size.width - inset,
            bottom = size.height - inset,
            radius = radius,
        )
        drawPath(outline, trackColor, style = Stroke(width = stroke))

        val fraction = progress.coerceIn(0f, 1f)
        if (fraction > 0f) {
            val measure = PathMeasure().apply { setPath(outline, forceClosed = false) }
            val remaining = Path()
            measure.getSegment(0f, measure.length * fraction, remaining, startWithMoveTo = true)
            drawPath(remaining, indicatorColor, style = Stroke(width = stroke, cap = StrokeCap.Round))
        }

        val hold = holdProgress.coerceIn(0f, 1f)
        if (hold > 0f) {
            val measure = PathMeasure().apply { setPath(outline, forceClosed = false) }
            val held = Path()
            measure.getSegment(0f, measure.length * hold, held, startWithMoveTo = true)
            drawPath(held, holdColor, style = Stroke(width = stroke * 1.4f, cap = StrokeCap.Round))
        }
    }
}

/** A closed rounded-rect contour that starts at top centre and goes clockwise. */
private fun roundedRectFromTopCenter(
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    radius: Float,
): Path = Path().apply {
    val d = radius * 2f
    moveTo((left + right) / 2f, top)
    lineTo(right - radius, top)
    arcTo(Rect(right - d, top, right, top + d), -90f, 90f, forceMoveTo = false)
    lineTo(right, bottom - radius)
    arcTo(Rect(right - d, bottom - d, right, bottom), 0f, 90f, forceMoveTo = false)
    lineTo(left + radius, bottom)
    arcTo(Rect(left, bottom - d, left + d, bottom), 90f, 90f, forceMoveTo = false)
    lineTo(left, top + radius)
    arcTo(Rect(left, top, left + d, top + d), 180f, 90f, forceMoveTo = false)
    close()
}

internal fun formatTime(totalSeconds: Int): String {
    val clamped = totalSeconds.coerceAtLeast(0)
    val minutes = clamped / 60
    val seconds = clamped % 60
    return String.format(Locale.US, "%d:%02d", minutes, seconds)
}

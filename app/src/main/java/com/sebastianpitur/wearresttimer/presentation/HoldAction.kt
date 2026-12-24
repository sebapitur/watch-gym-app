package com.sebastianpitur.wearresttimer.presentation

import android.os.SystemClock
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Shared by the watch (TimerScreen) and phone (PhoneTimerScreen) layouts.

/** How long every hold action (skip, soft reset, Quit) must be held. */
internal const val HOLD_MS = 2_000L

/** Hold colours: skip finishes the rest early, soft reset starts over, Quit ends the workout. */
internal val SkipColor = Color(0xFF2EC4B6)
internal val SoftResetColor = Color(0xFFFFB300)
internal val QuitColor = Color(0xFFE53935)

/**
 * A press that must be held for [HOLD_MS]. [onProgress] gets 0..1 while held and 0 when let
 * go; [onComplete] runs once when the hold is full. Releasing early does nothing. A change of
 * [key] (e.g. the rest finishing by itself mid-hold) cancels the hold in progress.
 */
@Composable
internal fun Modifier.holdAction(
    key: Any?,
    onProgress: (Float) -> Unit,
    onComplete: () -> Unit,
): Modifier {
    val progress by rememberUpdatedState(onProgress)
    val complete by rememberUpdatedState(onComplete)
    return this.pointerInput(key) {
        coroutineScope {
            val scope = this
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                val start = SystemClock.uptimeMillis()
                var done = false
                val timer = scope.launch {
                    while (true) {
                        val p = ((SystemClock.uptimeMillis() - start) / HOLD_MS.toFloat()).coerceAtMost(1f)
                        progress(p)
                        if (p >= 1f) {
                            done = true
                            complete()
                            progress(0f)
                            break
                        }
                        delay(16)
                    }
                }
                val up = waitForUpOrCancellation()
                timer.cancel()
                // Let go after the full time but before the timer noticed (a busy frame): it counts.
                if (!done && up != null && SystemClock.uptimeMillis() - start >= HOLD_MS) complete()
                progress(0f)
            }
        }
    }
}

/** Test hook: a "holdProgress" node, present only while a hold is in progress. */
@Composable
internal fun BoxScope.HoldProgressMarker(progress: Float, tag: String = "holdProgress") {
    if (progress <= 0f) return
    Box(
        Modifier
            .matchParentSize()
            .testTag(tag)
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f) },
    )
}

/**
 * The top or bottom band of the round watch screen: the band's rectangle cut by the screen
 * circle (as wide as the band), so the button follows the bezel.
 */
internal class CircleBandShape(private val top: Boolean) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val radius = size.width / 2f
        val cx = size.width / 2f
        val cy = if (top) radius else size.height - radius
        val circle = Path().apply { addOval(Rect(cx - radius, cy - radius, cx + radius, cy + radius)) }
        val rect = Path().apply { addRect(Rect(0f, 0f, size.width, size.height)) }
        return Outline.Generic(Path().apply { op(rect, circle, PathOperation.Intersect) })
    }
}

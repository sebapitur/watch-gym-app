package com.sebastianpitur.wearresttimer.presentation

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.CompactButton
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import java.util.Locale

@Composable
fun TimerScreen(viewModel: TimerViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    val total = state.selectedDurationSec.coerceAtLeast(1)
    val remaining = state.remainingSec.coerceIn(0, total)
    val progress = remaining.toFloat() / total.toFloat()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .padding(horizontal = 12.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            CounterRow(
                counter = state.counter,
                onMinus = viewModel::decrementCounter,
                onReset = viewModel::resetCounter,
            )

            Spacer(modifier = Modifier.height(3.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                // Fills all the width left of the presets. The corner radius keeps
                // the corners inside the round display at this width.
                Box(
                    modifier = Modifier.weight(1f).height(110.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    RoundedRectProgress(
                        progress = progress,
                        modifier = Modifier.fillMaxSize(),
                        cornerRadius = 26.dp,
                        strokeWidth = 5.dp,
                        indicatorColor = MaterialTheme.colors.primary,
                        trackColor = Color(0xFF2A2A2A),
                    )
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = formatTime(remaining),
                            fontSize = 48.sp,
                            color = Color.White,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.testTag("timeText"),
                        )
                        Text(
                            text = if (state.isRunning) "resting" else "ready",
                            fontSize = 9.sp,
                            color = Color(0xFFB0B0B0),
                            modifier = Modifier.testTag("statusText"),
                        )
                    }
                }

                PresetsColumn(
                    selected = state.selectedDurationSec,
                    running = state.isRunning,
                    onSelect = viewModel::selectDuration,
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = {
                        if (state.isRunning) viewModel.pause() else viewModel.startOrResume()
                    },
                    modifier = Modifier.size(44.dp).testTag("toggleButton"),
                    colors = ButtonDefaults.primaryButtonColors(),
                ) {
                    Text(text = if (state.isRunning) "||" else "▶", fontSize = 14.sp)
                }

                CompactButton(
                    onClick = viewModel::resetTimer,
                    colors = ButtonDefaults.secondaryButtonColors(),
                    backgroundPadding = 8.dp,
                    modifier = Modifier.testTag("resetTimerButton"),
                ) {
                    Text("Reset", fontSize = 10.sp)
                }
            }
        }
    }
}

@Composable
private fun CounterRow(
    counter: Int,
    onMinus: () -> Unit,
    onReset: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
    ) {
        CompactButton(
            onClick = onMinus,
            colors = ButtonDefaults.secondaryButtonColors(),
            backgroundPadding = 3.dp,
            modifier = Modifier.testTag("counterMinus"),
        ) {
            Text("-1", fontSize = 9.sp)
        }

        Text(
            text = "Sets: $counter",
            fontSize = 12.sp,
            color = Color(0xFFB7F7C0),
            modifier = Modifier.testTag("counterText"),
        )

        CompactButton(
            onClick = onReset,
            colors = ButtonDefaults.secondaryButtonColors(),
            backgroundPadding = 3.dp,
            modifier = Modifier.testTag("counterReset"),
        ) {
            Text("↺", fontSize = 14.sp)
        }
    }
}

@Composable
private fun PresetsColumn(
    selected: Int,
    running: Boolean,
    onSelect: (Int) -> Unit,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        listOf(60, 90, 120).forEach { seconds ->
            val isSelected = selected == seconds
            CompactButton(
                onClick = { onSelect(seconds) },
                enabled = !running,
                colors = if (isSelected) {
                    ButtonDefaults.primaryButtonColors()
                } else {
                    ButtonDefaults.secondaryButtonColors()
                },
                backgroundPadding = 4.dp,
                modifier = Modifier.testTag("preset_${seconds}s"),
            ) {
                Text(
                    text = "${seconds}s",
                    fontSize = 9.sp,
                    color = if (isSelected) Color.Black else Color.White,
                )
            }
        }
    }
}

/**
 * Countdown outline: a rounded-rectangle track with the remaining fraction drawn
 * over it, starting at top centre and running clockwise (like the old ring).
 */
@Composable
private fun RoundedRectProgress(
    progress: Float,
    modifier: Modifier = Modifier,
    cornerRadius: Dp,
    strokeWidth: Dp,
    indicatorColor: Color,
    trackColor: Color,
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

private fun formatTime(totalSeconds: Int): String {
    val clamped = totalSeconds.coerceAtLeast(0)
    val minutes = clamped / 60
    val seconds = clamped % 60
    return String.format(Locale.US, "%d:%02d", minutes, seconds)
}

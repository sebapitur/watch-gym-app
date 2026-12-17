package com.sebastianpitur.wearresttimer.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sebastianpitur.wearresttimer.data.shownSets

// Same accent as the Wear Compose default primary, so both layouts look alike.
private val Accent = Color(0xFFAECBFA)

private val PhoneColors = darkColorScheme(
    primary = Accent,
    onPrimary = Color.Black,
    background = Color.Black,
    surface = Color.Black,
)

/**
 * Phone layout: the watch screen's controls, stacked vertically at phone size.
 * Test tags and texts match [TimerScreen], so the E2E suite runs on both.
 */
@Composable
fun PhoneTimerScreen(viewModel: TimerViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    val total = state.selectedDurationSec.coerceAtLeast(1)
    val remaining = state.remainingSec.coerceIn(0, total)
    val progress = remaining.toFloat() / total.toFloat()

    MaterialTheme(colorScheme = PhoneColors) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier.widthIn(max = 560.dp).fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                CounterRow(
                    counter = shownSets(state.counter),
                    onMinus = viewModel::decrementCounter,
                    onReset = viewModel::resetCounter,
                )

                BoxWithConstraints(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    // Scale the digits with the box so landscape still fits.
                    val timeSize = minOf(maxWidth.value * 0.28f, maxHeight.value * 0.4f, 120f).sp
                    RoundedRectProgress(
                        progress = progress,
                        modifier = Modifier.fillMaxSize(),
                        cornerRadius = 36.dp,
                        strokeWidth = 8.dp,
                        indicatorColor = Accent,
                        trackColor = Color(0xFF2A2A2A),
                    )
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = formatTime(remaining),
                            fontSize = timeSize,
                            color = Color.White,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.testTag("timeText"),
                        )
                        Text(
                            text = if (state.isRunning) "resting" else "ready",
                            fontSize = 16.sp,
                            color = Color(0xFFB0B0B0),
                            modifier = Modifier.testTag("statusText"),
                        )
                    }
                }

                PresetsRow(
                    selected = state.selectedDurationSec,
                    running = state.isRunning,
                    onSelect = viewModel::selectDuration,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = {
                            if (state.isRunning) viewModel.pause() else viewModel.startOrResume()
                        },
                        modifier = Modifier.weight(2f).height(72.dp).testTag("toggleButton"),
                    ) {
                        Text(text = if (state.isRunning) "||" else "▶", fontSize = 28.sp)
                    }
                    OutlinedButton(
                        onClick = viewModel::resetTimer,
                        modifier = Modifier.weight(1f).height(72.dp).testTag("resetTimerButton"),
                    ) {
                        Text("Reset", fontSize = 18.sp)
                    }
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
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        OutlinedButton(onClick = onMinus, modifier = Modifier.testTag("counterMinus")) {
            Text("-1", fontSize = 18.sp)
        }
        Text(
            text = "Sets: $counter",
            fontSize = 26.sp,
            color = Color(0xFFB7F7C0),
            modifier = Modifier.testTag("counterText"),
        )
        OutlinedButton(onClick = onReset, modifier = Modifier.testTag("counterReset")) {
            Text("↺", fontSize = 20.sp)
        }
    }
}

@Composable
private fun PresetsRow(
    selected: Int,
    running: Boolean,
    onSelect: (Int) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        listOf(60, 90, 120).forEach { seconds ->
            val isSelected = selected == seconds
            Button(
                onClick = { onSelect(seconds) },
                enabled = !running,
                colors = if (isSelected) {
                    // Stays tinted while running (disabled) so the choice is still visible.
                    ButtonDefaults.buttonColors(
                        disabledContainerColor = Accent.copy(alpha = 0.35f),
                        disabledContentColor = Color.Black,
                    )
                } else {
                    ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF2A2A2A),
                        contentColor = Color.White,
                    )
                },
                modifier = Modifier.weight(1f).height(56.dp).testTag("preset_${seconds}s"),
            ) {
                Text(text = "${seconds}s", fontSize = 18.sp)
            }
        }
    }
}

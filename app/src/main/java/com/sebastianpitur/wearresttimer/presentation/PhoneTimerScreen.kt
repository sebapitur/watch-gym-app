package com.sebastianpitur.wearresttimer.presentation

import android.app.Activity
import androidx.compose.ui.platform.LocalContext

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sebastianpitur.wearresttimer.data.TimerStore
import com.sebastianpitur.wearresttimer.data.shownSets
import kotlin.math.roundToInt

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
 * Test tags and texts match [TimerScreen], so the E2E suite runs on both. The bell
 * settings exist only here: the watch has no bell.
 */
@Composable
fun PhoneTimerScreen(viewModel: TimerViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    // Quit also closes the app (on the watch, back to the watch face).
    val activity = LocalContext.current as? Activity
    val quit = { viewModel.resetTimer { activity?.finish() } }

    val total = state.selectedDurationSec.coerceAtLeast(1)
    val remaining = state.remainingSec.coerceIn(0, total)
    val progress = remaining.toFloat() / total.toFloat()
    var countdownHold by remember { mutableFloatStateOf(0f) }

    MaterialTheme(colorScheme = PhoneColors) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            // Landscape: one more row would leave no height for the countdown, so the bell
            // settings share the set number's row.
            val bellOnTop = maxHeight < 480.dp && maxWidth >= 480.dp
            val bellRow: @Composable (Modifier) -> Unit = { modifier ->
                BellRow(
                    volumePercent = state.bellVolumePercent,
                    vibrateOnly = state.vibrateOnly,
                    onVolume = viewModel::setBellVolume,
                    onVibrateOnly = viewModel::setVibrateOnly,
                    modifier = modifier,
                )
            }
            Column(
                modifier = Modifier.widthIn(max = 560.dp).fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    QuitButton(onQuit = quit)
                    if (bellOnTop) bellRow(Modifier.weight(1f))
                }

                // Holding the countdown skips the rest while resting, and starts over at
                // set 1 otherwise.
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .testTag("countdownBox")
                        .holdAction(
                            key = state.isRunning,
                            onProgress = { countdownHold = it },
                            onComplete = {
                                if (state.isRunning) viewModel.skipRest() else viewModel.softReset()
                            },
                        ),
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
                        holdProgress = countdownHold,
                        holdColor = if (state.isRunning) SkipColor else SoftResetColor,
                    )
                    HoldProgressMarker(countdownHold)
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = formatTime(remaining),
                            fontSize = timeSize,
                            color = Color.White,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.testTag("timeText"),
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = if (state.isRunning) "resting" else "ready",
                                fontSize = 22.sp,
                                color = Color(0xFFB0B0B0),
                                modifier = Modifier.testTag("statusText"),
                            )
                            Text(
                                text = "Set: ${shownSets(state.counter)}",
                                fontSize = 22.sp,
                                color = Color(0xFFB7F7C0),
                                modifier = Modifier.testTag("counterText"),
                            )
                        }
                    }
                }

                PresetsRow(
                    selected = state.selectedDurationSec,
                    running = state.isRunning,
                    onSelect = viewModel::selectDuration,
                )

                if (!bellOnTop) bellRow(Modifier.fillMaxWidth())

                Button(
                    onClick = {
                        if (state.isRunning) viewModel.pause() else viewModel.startOrResume()
                    },
                    modifier = Modifier.fillMaxWidth().height(72.dp).testTag("toggleButton"),
                ) {
                    Text(text = if (state.isRunning) "||" else "▶", fontSize = 28.sp)
                }
            }
        }
    }
}

/** Quit ends the workout, so it needs a 2 s hold; it fills red meanwhile. */
@Composable
private fun QuitButton(onQuit: () -> Unit) {
    var quitHold by remember { mutableFloatStateOf(0f) }
    Row {
        val shape = RoundedCornerShape(50)
        Box(
            modifier = Modifier
                .height(40.dp)
                .widthIn(min = 88.dp)
                .clip(shape)
                .border(1.dp, QuitColor, shape)
                .drawBehind {
                    drawRect(QuitColor, size = Size(size.width * quitHold, size.height))
                }
                .holdAction(key = Unit, onProgress = { quitHold = it }, onComplete = onQuit)
                .testTag("quitButton"),
            contentAlignment = Alignment.Center,
        ) {
            HoldProgressMarker(quitHold, tag = "quitHoldProgress")
            Text("Hold to quit", fontSize = 14.sp, color = Color.White, modifier = Modifier.padding(horizontal = 14.dp))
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

/** How the end of a rest sounds: the bell's volume, or no bell at all. */
@Composable
private fun BellRow(
    volumePercent: Int,
    vibrateOnly: Boolean,
    onVolume: (Int) -> Unit,
    onVibrateOnly: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    // While dragging, only the slider moves: the volume is stored and played on release.
    var dragged by remember { mutableStateOf<Float?>(null) }
    val shown = dragged?.roundToInt() ?: volumePercent

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Fixed minimum width, so the slider doesn't shift between "40%" and "100%".
        Column(modifier = Modifier.widthIn(min = 44.dp)) {
            Text(text = "Bell", fontSize = 14.sp, color = Color(0xFFB0B0B0))
            Text(
                text = if (vibrateOnly) "off" else "$shown%",
                fontSize = 16.sp,
                color = Color.White,
                modifier = Modifier.testTag("bellVolumeText"),
            )
        }
        Slider(
            value = shown.toFloat(),
            onValueChange = { dragged = it },
            onValueChangeFinished = {
                // Not `shown`: a tap gets here before the recomposition that updates it.
                onVolume(dragged?.roundToInt() ?: volumePercent)
                dragged = null
            },
            enabled = !vibrateOnly,
            valueRange = TimerStore.MIN_BELL_VOLUME_PERCENT.toFloat()..TimerStore.MAX_BELL_VOLUME_PERCENT.toFloat(),
            steps = 8, // every 10%
            colors = SliderDefaults.colors(inactiveTrackColor = Color(0xFF2A2A2A)),
            modifier = Modifier
                .weight(1f)
                .semantics { contentDescription = "Bell volume" }
                .testTag("bellVolume"),
        )
        FilterChip(
            selected = vibrateOnly,
            onClick = { onVibrateOnly(!vibrateOnly) },
            label = { Text("Vibrate only") },
            colors = FilterChipDefaults.filterChipColors(
                labelColor = Color.White,
                selectedContainerColor = Accent,
                selectedLabelColor = Color.Black,
            ),
            modifier = Modifier.testTag("vibrateOnly"),
        )
    }
}

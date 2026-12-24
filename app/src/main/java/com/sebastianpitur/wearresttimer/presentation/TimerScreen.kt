package com.sebastianpitur.wearresttimer.presentation

import android.app.Activity
import androidx.compose.ui.platform.LocalContext

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.CompactButton
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import com.sebastianpitur.wearresttimer.data.shownSets

/** @param ambientNowMillis the time to show on the dimmed screen, or null when fully on. */
@Composable
fun TimerScreen(viewModel: TimerViewModel, ambientNowMillis: Long? = null) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    // Quit also closes the app (on the watch, back to the watch face).
    val activity = LocalContext.current as? Activity
    val quit = { viewModel.resetTimer { activity?.finish() } }

    if (ambientNowMillis != null) {
        AmbientTimerScreen(state = state, nowMillis = ambientNowMillis)
        return
    }

    val total = state.selectedDurationSec.coerceAtLeast(1)
    val remaining = state.remainingSec.coerceIn(0, total)
    val progress = remaining.toFloat() / total.toFloat()
    var countdownHold by remember { mutableFloatStateOf(0f) }
    var quitHold by remember { mutableFloatStateOf(0f) }

    Box(
        modifier = Modifier.fillMaxSize().background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Room for the Quit band drawn over the top of the screen.
            Spacer(modifier = Modifier.height(TopBandHeight))
            Spacer(modifier = Modifier.weight(1f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                // Fills all the width left of the presets. The corner radius keeps
                // the corners inside the round display at this width. Holding it skips
                // the rest while resting, and starts over at set 1 otherwise.
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(108.dp)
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
                    RoundedRectProgress(
                        progress = progress,
                        modifier = Modifier.fillMaxSize(),
                        cornerRadius = 26.dp,
                        strokeWidth = 5.dp,
                        indicatorColor = MaterialTheme.colors.primary,
                        trackColor = Color(0xFF2A2A2A),
                        holdProgress = countdownHold,
                        holdColor = if (state.isRunning) SkipColor else SoftResetColor,
                    )
                    HoldProgressMarker(countdownHold)
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = formatTime(remaining),
                            fontSize = 40.sp,
                            color = Color.White,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.testTag("timeText"),
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = if (state.isRunning) "resting" else "ready",
                                fontSize = 12.sp,
                                color = Color(0xFFB0B0B0),
                                modifier = Modifier.testTag("statusText"),
                            )
                            Text(
                                text = "Set: ${shownSets(state.counter)}",
                                fontSize = 12.sp,
                                color = Color(0xFFB7F7C0),
                                modifier = Modifier.testTag("counterText"),
                            )
                        }
                    }
                }

                PresetsColumn(
                    selected = state.selectedDurationSec,
                    running = state.isRunning,
                    onSelect = viewModel::selectDuration,
                )
            }

            Spacer(modifier = Modifier.weight(1f))
            // Room for the arc buttons drawn over the bottom of the screen.
            Spacer(modifier = Modifier.height(ArcBandHeight))
        }

        // Quit ends the workout: the top of the round screen, held for 2 s (fills red).
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(TopBandHeight)
                .clip(CircleBandShape(top = true))
                .background(Color(0xFF3A3A3A))
                .drawBehind {
                    drawRect(QuitColor, size = Size(size.width * quitHold, size.height))
                }
                .holdAction(key = Unit, onProgress = { quitHold = it }, onComplete = quit)
                .testTag("quitButton"),
            contentAlignment = Alignment.BottomCenter,
        ) {
            HoldProgressMarker(quitHold, tag = "quitHoldProgress")
            Text(
                text = "Quit",
                fontSize = 11.sp,
                color = Color.White,
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }

        // Start/pause: the whole bottom of the round screen.
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(ArcBandHeight)
                .clip(CircleBandShape(top = false))
                .background(MaterialTheme.colors.primary)
                .clickable(role = Role.Button) {
                    if (state.isRunning) viewModel.pause() else viewModel.startOrResume()
                }
                .testTag("toggleButton"),
            contentAlignment = Alignment.TopCenter,
        ) {
            Text(
                text = if (state.isRunning) "||" else "▶",
                fontSize = 16.sp,
                color = Color.Black,
                modifier = Modifier.padding(top = 10.dp),
            )
        }
    }
}

private val TopBandHeight = 34.dp
private val ArcBandHeight = 44.dp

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

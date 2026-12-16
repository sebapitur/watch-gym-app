package com.sebastianpitur.wearresttimer.presentation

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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.CompactChip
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
            .padding(horizontal = 10.dp, vertical = 8.dp),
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

            Spacer(modifier = Modifier.height(4.dp))

            Box(
                modifier = Modifier.size(132.dp),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    progress = progress,
                    modifier = Modifier.fillMaxSize(),
                    startAngle = 295f,
                    endAngle = 245f,
                    strokeWidth = 6.dp,
                    indicatorColor = MaterialTheme.colors.primary,
                    trackColor = Color(0xFF2A2A2A),
                )
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = formatTime(remaining),
                        fontSize = 30.sp,
                        color = Color.White,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = if (state.isRunning) "resting" else "ready",
                        fontSize = 10.sp,
                        color = Color(0xFFB0B0B0),
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            PresetsRow(
                selected = state.selectedDurationSec,
                running = state.isRunning,
                onSelect = viewModel::selectDuration,
            )

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = {
                        if (state.isRunning) viewModel.pause() else viewModel.startOrResume()
                    },
                    modifier = Modifier.size(48.dp),
                    colors = ButtonDefaults.primaryButtonColors(),
                ) {
                    Text(text = if (state.isRunning) "||" else "▶", fontSize = 16.sp)
                }

                Chip(
                    onClick = viewModel::resetTimer,
                    label = { Text("Reset", fontSize = 11.sp) },
                    colors = ChipDefaults.secondaryChipColors(),
                    modifier = Modifier.height(40.dp),
                )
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
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        CompactChip(
            onClick = onMinus,
            label = { Text("-1", fontSize = 10.sp) },
            colors = ChipDefaults.secondaryChipColors(),
        )
        Text(
            text = "Sets: $counter",
            fontSize = 13.sp,
            color = Color(0xFFB7F7C0),
        )
        CompactChip(
            onClick = onReset,
            label = { Text("R", fontSize = 10.sp) },
            colors = ChipDefaults.secondaryChipColors(),
        )
    }
}

@Composable
private fun PresetsRow(
    selected: Int,
    running: Boolean,
    onSelect: (Int) -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf(60, 90, 120).forEach { seconds ->
            val isSelected = selected == seconds
            CompactChip(
                onClick = { onSelect(seconds) },
                label = {
                    Text(
                        text = "${seconds}s",
                        fontSize = 10.sp,
                        color = if (isSelected) Color.Black else Color.White,
                    )
                },
                colors = if (isSelected) {
                    ChipDefaults.primaryChipColors()
                } else {
                    ChipDefaults.secondaryChipColors()
                },
                enabled = !running,
            )
        }
    }
}

private fun formatTime(totalSeconds: Int): String {
    val clamped = totalSeconds.coerceAtLeast(0)
    val minutes = clamped / 60
    val seconds = clamped % 60
    return String.format(Locale.US, "%d:%02d", minutes, seconds)
}

package com.sebastianpitur.wearresttimer.presentation

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material.Text
import com.sebastianpitur.wearresttimer.data.shownSets

/**
 * The watch's dimmed (ambient) screen. Wear OS may redraw it only about once a minute, so
 * it shows the time the rest ends instead of a countdown that would be wrong most of the
 * time. Mostly black, with no outline, buttons or fills, to save power and avoid burn-in.
 */
@Composable
internal fun AmbientTimerScreen(state: TimerUiState, nowMillis: Long) {
    // No AM/PM, like a watch face: the rest ends within minutes, and the text stays short
    // enough for the round screen with a larger system font.
    val hour = if (DateFormat.is24HourFormat(LocalContext.current)) "HH" else "h"

    val restEnd = state.endTimeMillis?.takeIf { state.isRunning }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = DateFormat.format("$hour:mm", nowMillis).toString(),
            fontSize = 18.sp,
            color = AmbientGrey,
            modifier = Modifier.testTag("ambientClock"),
        )
        Text(
            text = "Sets: ${shownSets(state.counter)}",
            fontSize = 14.sp,
            color = AmbientGrey,
            modifier = Modifier.testTag("ambientCounter"),
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = if (restEnd != null) "resting until" else "ready",
            fontSize = 12.sp,
            color = AmbientGrey,
            modifier = Modifier.testTag("ambientStatus"),
        )
        Text(
            text = if (restEnd != null) {
                DateFormat.format("$hour:mm:ss", restEnd).toString()
            } else {
                formatTime(state.remainingSec)
            },
            fontSize = 30.sp,
            color = Color.White,
            maxLines = 1,
            modifier = Modifier.testTag("ambientTime"),
        )
    }
}

private val AmbientGrey = Color(0xFFB0B0B0)

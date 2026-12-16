package com.sebastianpitur.wearresttimer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import com.sebastianpitur.wearresttimer.presentation.TimerScreen
import com.sebastianpitur.wearresttimer.presentation.TimerViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: TimerViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            TimerScreen(viewModel = viewModel)
        }
    }

    override fun onResume() {
        super.onResume()
        // Recompute from endTimeMillis when returning to the app.
        viewModel.onAppVisible()
    }
}

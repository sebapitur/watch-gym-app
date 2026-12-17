package com.sebastianpitur.wearresttimer

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.wear.ambient.AmbientLifecycleObserver
import com.sebastianpitur.wearresttimer.presentation.PhoneTimerScreen
import com.sebastianpitur.wearresttimer.presentation.TimerScreen
import com.sebastianpitur.wearresttimer.presentation.TimerViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: TimerViewModel by viewModels()

    // Once granted, post the ongoing timer notification right away.
    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) viewModel.onAppVisible()
        }

    // Watch only: the time to draw on the dimmed (ambient) screen, or null while the
    // screen is fully on.
    private var ambientNowMillis by mutableStateOf<Long?>(null)

    private val ambientCallback = object : AmbientLifecycleObserver.AmbientLifecycleCallback {
        override fun onEnterAmbient(ambientDetails: AmbientLifecycleObserver.AmbientDetails) {
            ambientNowMillis = System.currentTimeMillis()
        }

        // About once a minute.
        override fun onUpdateAmbient() {
            ambientNowMillis = System.currentTimeMillis()
        }

        override fun onExitAmbient() {
            ambientNowMillis = null
            // The ticker can lag while the watch dozes: resync from endTimeMillis.
            viewModel.onAppVisible()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyTestDuration(intent)
        // One APK for both: the round watch layout on Wear OS, a larger one on phones.
        val isWatch = packageManager.hasSystemFeature(PackageManager.FEATURE_WATCH)
        if (isWatch) {
            // Keeps the app on the dimmed screen after the screen times out. Needs the
            // wearable library, so creating it on a phone would throw.
            lifecycle.addObserver(AmbientLifecycleObserver(this, ambientCallback))
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent {
            if (isWatch) {
                TimerScreen(viewModel = viewModel, ambientNowMillis = ambientNowMillis)
            } else {
                PhoneTimerScreen(viewModel = viewModel)
            }
        }
    }

    // singleTask: a launch while the app is open reuses this instance instead of
    // stacking another one (which took several swipes back to leave the app).
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyTestDuration(intent)
    }

    private fun applyTestDuration(intent: Intent) {
        val testDurationSec = intent.getIntExtra(EXTRA_TEST_DURATION_SEC, -1)
        if (testDurationSec > 0) {
            viewModel.setDurationForTest(testDurationSec)
        }
    }

    override fun onResume() {
        super.onResume()
        // Recompute from endTimeMillis when returning to the app.
        viewModel.onAppVisible()
    }

    override fun onStop() {
        super.onStop()
        // If the app is left while dimmed there may be no onExitAmbient: don't come back dimmed.
        ambientNowMillis = null
    }

    companion object {
        const val EXTRA_TEST_DURATION_SEC = "test_duration_sec"
    }
}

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
import com.sebastianpitur.wearresttimer.presentation.PhoneTimerScreen
import com.sebastianpitur.wearresttimer.presentation.TimerScreen
import com.sebastianpitur.wearresttimer.presentation.TimerViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: TimerViewModel by viewModels()

    // Once granted, post the lock-screen timer notification right away.
    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) viewModel.onAppVisible()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyTestDuration(intent)
        // One APK for both: the round watch layout on Wear OS, a larger one on phones.
        val isWatch = packageManager.hasSystemFeature(PackageManager.FEATURE_WATCH)
        if (!isWatch && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent {
            if (isWatch) {
                TimerScreen(viewModel = viewModel)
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

    companion object {
        const val EXTRA_TEST_DURATION_SEC = "test_duration_sec"
    }
}

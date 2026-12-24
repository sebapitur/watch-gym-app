package com.sebastianpitur.wearresttimer

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sebastianpitur.wearresttimer.data.TimerStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TimerE2ETest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val device = InstrumentationRegistry.getInstrumentation().uiAutomation

    @Before
    fun setUp() {
        runBlocking { context.clearTimerStore() }
        // Phones ask for this on launch; grant it so the dialog can't cover the UI.
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            device.grantRuntimePermission(context.packageName, "android.permission.POST_NOTIFICATIONS")
        }
    }

    @Test
    fun coldLaunch_showsDefaultState() {
        launch().use {
            waitForText("timeText", "2:00")
            waitForText("statusText", "ready")
            waitForText("counterText", "Set: 1")
        }
    }

    @Test
    fun presets_selectWhileIdle() {
        launch().use {
            node("preset_60s").performClick()
            waitForText("timeText", "1:00")

            node("preset_90s").performClick()
            waitForText("timeText", "1:30")

            node("preset_120s").performClick()
            waitForText("timeText", "2:00")
            waitForText("statusText", "ready")
        }
    }

    @Test
    fun start_pause_resume_and_quit() {
        runBlocking { TimerStore(context).setCounter(3) }
        launch(testDurationSec = 20).use { scenario ->
            waitForText("timeText", "0:20")

            // Real UI click only (start)
            node("toggleButton").performClick()
            waitForText("statusText", "resting")
            node("preset_60s").assertIsNotEnabled()
            waitUntil(timeoutMs = 10_000) { secondsOf(readText("timeText")) in 0..19 }

            // Real UI click only (pause)
            node("toggleButton").performClick()
            waitForText("statusText", "ready")
            val pausedAt = readText("timeText")
            Thread.sleep(2_500)
            assertEquals("Timer should not tick while paused", pausedAt, readText("timeText"))

            // Real UI click only (resume)
            node("toggleButton").performClick()
            waitForText("statusText", "resting")
            waitUntil(timeoutMs = 10_000) { readText("timeText") != pausedAt }

            // A short press on Quit does nothing...
            node("quitButton").performTouchInput { down(center); up() }
            Thread.sleep(500)
            assertEquals("resting", readText("statusText"))

            // ...a 2 s hold quits, also while resting, and closes the app.
            waitForText("counterText", "Set: 4")
            // The hold fires during the press or on release; either way the screen then closes,
            // so a release after it has gone is fine to fail.
            node("quitButton").performTouchInput { down(center) }
            Thread.sleep(2_600)
            runCatching { node("quitButton").performTouchInput { up() } }
            val deadline = System.currentTimeMillis() + 10_000
            while (scenario.state != Lifecycle.State.DESTROYED) {
                assertTrue("Quit should close the app", System.currentTimeMillis() < deadline)
                Thread.sleep(100)
            }
            val persisted = runBlocking { TimerStore(context).current() }
            assertEquals(0, persisted.counter)
            assertNull(persisted.endTimeMillis)
            assertNull(persisted.remainingSecAtPause)
            assertNull(persisted.lastActivityMillis)
            assertEquals(20, persisted.selectedDurationSec)
        }
    }

    @Test
    fun pause_changePreset_resume_usesNewDuration() {
        launch(testDurationSec = 20).use {
            waitForText("timeText", "0:20")

            // Start via real UI click
            node("toggleButton").performClick()
            waitForText("statusText", "resting")
            waitUntil(timeoutMs = 10_000) { secondsOf(readText("timeText")) in 0..19 }

            // Pause via real UI click
            node("toggleButton").performClick()
            waitForText("statusText", "ready")
            val pausedAt = secondsOf(readText("timeText"))
            assertTrue("Expected timer to have ticked down before pause", pausedAt in 0..19)

            // Change preset via real UI click while paused
            node("preset_60s").performClick()
            waitForText("timeText", "1:00")

            // Resume via real UI click
            node("toggleButton").performClick()
            waitForText("statusText", "resting")

            // Countdown should be based on newly selected duration (60s), not old remaining.
            waitUntil(timeoutMs = 10_000) {
                val sec = secondsOf(readText("timeText"))
                sec in 55..60
            }
            val afterResume = secondsOf(readText("timeText"))
            assertTrue(
                "Expected countdown based on newly selected 60s duration after resume, got ${readText("timeText")}",
                afterResume in 55..60
            )

            // And it should actually decrease.
            waitUntil(timeoutMs = 10_000) { secondsOf(readText("timeText")) < afterResume }
        }
    }

    @Test
    fun finish_incrementsOnce_and_resetsToReady() {
        launch(testDurationSec = 5).use {
            waitForText("timeText", "0:05")
            node("toggleButton").performClick()
            waitForText("statusText", "resting")

            waitUntil(timeoutMs = 15_000) { readText("statusText") == "ready" && readText("timeText") == "0:05" }
            waitForText("counterText", "Set: 2")

            Thread.sleep(1_500)
            waitForText("counterText", "Set: 2")
            val persisted = runBlocking { TimerStore(context).current() }
            assertEquals(1, persisted.counter)
            assertNull(persisted.endTimeMillis)
            assertNull(persisted.remainingSecAtPause)
        }
    }

    @Test
    fun reopenWhileRunning_restoresRemaining() {
        // 60s, not 15s: on the slow CI watch emulator the recreate and idle waits
        // alone can take longer than a short rest, which then finished before the
        // "resting" check and timed out.
        launch(testDurationSec = 60).use { scenario ->
            node("toggleButton").performClick()
            waitForText("statusText", "resting")
            waitUntil(timeoutMs = 10_000) { secondsOf(readText("timeText")) <= 58 }
            val before = secondsOf(readText("timeText"))
            val recreateStartedAt = System.currentTimeMillis()

            scenario.recreate()
            device.waitForIdle(1_000, 5_000)
            composeRule.waitForIdle()
            wakeDevice()

            waitForText("statusText", "resting")
            val after = secondsOf(readText("timeText"))
            // Restored from the stored end time: it kept counting down during the
            // recreate (however long that took) and did not reset to the full 60s.
            val elapsedSec = ((System.currentTimeMillis() - recreateStartedAt) / 1000).toInt()
            assertTrue(
                "expected restored remaining to follow the end time ($before -> $after after ${elapsedSec}s)",
                after in (before - elapsedSec - 2)..before,
            )
            waitUntil(timeoutMs = 10_000) { secondsOf(readText("timeText")) < after }
        }
    }

    @Test
    fun finishWhileAway_reopenIsIdempotent() {
        val endTime = System.currentTimeMillis() + 3_000L
        runBlocking {
            val store = TimerStore(context)
            store.setSelectedDuration(5)
            store.setCounter(2)
            store.start(endTime)
        }

        Thread.sleep(4_500) // finish happens while app is not launched

        launch(testDurationSec = 5).use {
            waitForText("statusText", "ready")
            waitForText("timeText", "0:05")
            waitForText("counterText", "Set: 4")

            Thread.sleep(1_500)
            waitForText("counterText", "Set: 4")
            val persisted = runBlocking { TimerStore(context).current() }
            assertEquals(3, persisted.counter)
            assertNull(persisted.endTimeMillis)
        }
    }

    @Test
    fun holdCountdown_whileResting_skipsTheRest() {
        runBlocking { TimerStore(context).setCounter(1) }
        launch(testDurationSec = 60).use {
            waitForText("counterText", "Set: 2")
            node("toggleButton").performClick()
            waitForText("statusText", "resting")

            // Letting go early does nothing, and the hold indicator goes away.
            node("countdownBox").performTouchInput { down(center) }
            Thread.sleep(1_000)
            val progress = node("holdProgress").fetchSemanticsNode()
                .config[SemanticsProperties.ProgressBarRangeInfo].current
            assertTrue("hold progress $progress", progress > 0f && progress < 1f)
            node("countdownBox").performTouchInput { up() }
            composeRule.waitUntil(2_000) {
                composeRule.onAllNodesWithTag("holdProgress", useUnmergedTree = true).fetchSemanticsNodes().isEmpty()
            }
            assertEquals("resting", readText("statusText"))
            assertEquals("Set: 2", readText("counterText"))

            hold("countdownBox")
            waitForText("statusText", "ready")
            waitForText("counterText", "Set: 3")
            waitForText("timeText", "1:00")
            Thread.sleep(1_500)
            assertEquals(2, runBlocking { TimerStore(context).current().counter })
            assertTrue(runBlocking { TimerStore(context).current().isSessionActive(System.currentTimeMillis()) })
        }
    }

    @Test
    fun holdCountdown_whilePaused_startsOverAtSetOne() {
        runBlocking { TimerStore(context).setCounter(4) }
        launch(testDurationSec = 30).use {
            waitForText("counterText", "Set: 5")
            node("toggleButton").performClick()
            waitForText("statusText", "resting")
            waitUntil(timeoutMs = 10_000) { secondsOf(readText("timeText")) < 30 }
            node("toggleButton").performClick()
            waitForText("statusText", "ready")

            hold("countdownBox")
            waitForText("counterText", "Set: 1")
            waitForText("timeText", "0:30")
            waitForText("statusText", "ready")
            waitUntil(timeoutMs = 5_000) { runBlocking { TimerStore(context).current().counter } == 0 }
            val persisted = runBlocking { TimerStore(context).current() }
            assertNull(persisted.remainingSecAtPause)
            assertTrue(persisted.isSessionActive(System.currentTimeMillis()))
        }
    }

    @Test
    fun phone_bellSettings_areRemembered() {
        assumeFalse(
            "The watch has no bell",
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_WATCH),
        )
        launch().use { scenario ->
            waitForText("bellVolumeText", "40%")

            node("bellVolume").performSemanticsAction(SemanticsActions.SetProgress) { it(70f) }
            waitForText("bellVolumeText", "70%")
            waitUntil(timeoutMs = 5_000) { runBlocking { TimerStore(context).current().bellVolumePercent } == 70 }

            node("vibrateOnly").performClick()
            waitForText("bellVolumeText", "off")
            node("bellVolume").assertIsNotEnabled()
            waitUntil(timeoutMs = 5_000) { runBlocking { TimerStore(context).current().vibrateOnly } }

            scenario.recreate()
            waitForText("bellVolumeText", "off")
            node("vibrateOnly").assertIsSelected()

            // Turning the bell back on keeps the volume picked before.
            node("vibrateOnly").performClick()
            waitForText("bellVolumeText", "70%")
            node("bellVolume").assertIsEnabled()
        }
    }

    private fun launch(testDurationSec: Int? = null): ActivityScenario<MainActivity> {
        val intent = Intent(context, MainActivity::class.java).apply {
            if (testDurationSec != null) {
                putExtra(MainActivity.EXTRA_TEST_DURATION_SEC, testDurationSec)
            }
        }
        val scenario = ActivityScenario.launch<MainActivity>(intent)
        wakeDevice()
        device.waitForIdle(1_000, 5_000)
        composeRule.waitForIdle()
        // On a freshly booted emulator the Compose UI can attach after the activity
        // resumes; wait for it so a test's first click doesn't find no hierarchy.
        waitUntil(timeoutMs = 15_000) {
            composeRule.onAllNodesWithTag("toggleButton", useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        return scenario
    }

    /** Holds [tag] past the 2 s hold time, then lets go. */
    private fun hold(tag: String) {
        node(tag).performTouchInput { down(center) }
        Thread.sleep(2_600)
        node(tag).performTouchInput { up() }
    }

    private fun node(tag: String) = composeRule.onNodeWithTag(tag, useUnmergedTree = true)

    private fun readText(tag: String): String {
        val node = composeRule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
        val text = node.config.getOrNull(SemanticsProperties.Text)
        return text?.joinToString("") { it.text } ?: ""
    }

    private fun waitForText(tag: String, expected: String, timeoutMs: Long = 10_000) {
        waitUntil(timeoutMs) { runCatching { readText(tag) == expected }.getOrDefault(false) }
        node(tag).assertTextContains(expected)
    }

    private fun waitUntil(timeoutMs: Long, condition: () -> Boolean) {
        composeRule.waitUntil(timeoutMillis = timeoutMs) {
            runCatching { condition() }.getOrDefault(false)
        }
    }

    private fun secondsOf(mmss: String): Int {
        val parts = mmss.trim().split(":")
        if (parts.size != 2) return Int.MAX_VALUE
        return parts[0].toInt() * 60 + parts[1].toInt()
    }

    private fun wakeDevice() {
        runCatching {
            val pfd = device.executeShellCommand("input keyevent 224")
            android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes() }
        }
        runCatching {
            val pfd = device.executeShellCommand("wm dismiss-keyguard")
            android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes() }
        }
    }
}

private suspend fun Context.clearTimerStore() {
    val store = TimerStore(this)
    store.reset()
    store.setSelectedDuration(TimerStore.DEFAULT_DURATION_SEC)
    store.setBellVolume(TimerStore.DEFAULT_BELL_VOLUME_PERCENT)
    store.setVibrateOnly(false)
}

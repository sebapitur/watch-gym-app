package com.sebastianpitur.wearresttimer.presentation

import android.app.AlarmManager
import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import com.sebastianpitur.wearresttimer.data.TimerState
import com.sebastianpitur.wearresttimer.data.TimerStore
import com.sebastianpitur.wearresttimer.data.resetForTest
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * The E2E scenarios from androidTest, driven through the ViewModel on the JVM.
 * viewModelScope runs on Robolectric's main looper and DataStore on its own IO
 * thread, so assertions poll with [eventually] instead of sleeping.
 */
@RunWith(RobolectricTestRunner::class)
class TimerViewModelTest {

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val store = TimerStore(app)
    private val viewModelStore = ViewModelStore()
    private val alarms = shadowOf(app.getSystemService(Context.ALARM_SERVICE) as AlarmManager)

    @Before
    fun setUp() = runBlocking { store.resetForTest() }

    @After
    fun tearDown() {
        viewModelStore.clear()
        idleMain()
    }

    @Test
    fun coldLaunch_showsDefaultState() {
        val vm = newViewModel()
        eventually { vm.uiState.value == TimerUiState() }
    }

    @Test
    fun presets_selectWhileIdle() {
        val vm = newViewModel()
        vm.selectDuration(60)
        eventually { vm.uiState.value.remainingSec == 60 }
        vm.selectDuration(90)
        eventually { vm.uiState.value.selectedDurationSec == 90 && vm.uiState.value.remainingSec == 90 }
        assertEquals(90, persisted().selectedDurationSec)
    }

    @Test
    fun presets_ignoredWhileRunning() {
        val vm = newViewModel()
        vm.startOrResume()
        eventually { vm.uiState.value.isRunning }
        vm.selectDuration(60)
        idleMain()
        assertEquals(TimerStore.DEFAULT_DURATION_SEC, vm.uiState.value.selectedDurationSec)
        assertEquals(TimerStore.DEFAULT_DURATION_SEC, persisted().selectedDurationSec)
    }

    @Test
    fun start_persistsEndTimeAndSchedulesAlarm() {
        val vm = newViewModel()
        val before = System.currentTimeMillis()
        vm.startOrResume()
        eventually { vm.uiState.value.isRunning && persisted().endTimeMillis != null }

        val end = persisted().endTimeMillis!!
        assertTrue(end >= before + TimerStore.DEFAULT_DURATION_SEC * 1000L)
        assertEquals(end, alarms.peekNextScheduledAlarm()?.triggerAtMs)
        // The set is counted when the rest finishes, not when it starts.
        assertEquals(0, vm.uiState.value.counter)
    }

    @Test
    fun start_twiceQuickly_startsOnce() {
        val vm = newViewModel()
        vm.startOrResume()
        vm.startOrResume()
        eventually { vm.uiState.value.isRunning }
        assertEquals(1, alarms.scheduledAlarms.size)
    }

    @Test
    fun pause_storesRemainderAndCancelsAlarm() {
        val vm = newViewModel()
        vm.startOrResume()
        eventually { vm.uiState.value.isRunning }

        vm.pause()
        eventually { persisted().remainingSecAtPause != null }
        assertFalse(vm.uiState.value.isRunning)
        assertNull(persisted().endTimeMillis)
        assertEquals(vm.uiState.value.remainingSec, persisted().remainingSecAtPause)
        assertNull(alarms.peekNextScheduledAlarm())
    }

    @Test
    fun resume_continuesFromPausedRemainder() = runBlocking {
        store.pause(remainingSec = 45)
        val vm = newViewModel()
        eventually { vm.uiState.value.remainingSec == 45 && !vm.uiState.value.isRunning }

        val before = System.currentTimeMillis()
        vm.startOrResume()
        eventually { vm.uiState.value.isRunning && persisted().endTimeMillis != null }
        val end = persisted().endTimeMillis!!
        assertTrue(end - before in 44_000L..46_000L)
    }

    @Test
    fun pause_changePreset_resume_usesNewDuration() {
        val vm = newViewModel()
        vm.startOrResume()
        eventually { vm.uiState.value.isRunning }
        vm.pause()
        eventually { persisted().remainingSecAtPause != null }

        vm.selectDuration(60)
        eventually { vm.uiState.value.remainingSec == 60 && persisted().remainingSecAtPause == null }

        val before = System.currentTimeMillis()
        vm.startOrResume()
        eventually { persisted().endTimeMillis != null }
        assertTrue(persisted().endTimeMillis!! - before in 59_000L..61_000L)
    }

    @Test
    fun reset_returnsToSelectedDurationAndToSetOne() = runBlocking {
        store.selectDuration(90)
        store.setCounter(3)
        val vm = newViewModel()
        vm.startOrResume()
        eventually { vm.uiState.value.isRunning }

        vm.resetTimer()
        eventually { !vm.uiState.value.isRunning && persisted().endTimeMillis == null }
        assertEquals(TimerUiState(selectedDurationSec = 90, remainingSec = 90, counter = 0), vm.uiState.value)
        assertEquals(0, persisted().counter)
        assertNull(alarms.peekNextScheduledAlarm())
    }

    @Test
    fun reopenWhileRunning_restoresRemaining() = runBlocking {
        store.start(endTimeMillis = System.currentTimeMillis() + 30_000L)
        val vm = newViewModel()
        eventually { vm.uiState.value.isRunning }
        assertTrue(vm.uiState.value.remainingSec in 29..30)
        // The alarm is re-armed after a process restart.
        assertNotNull(alarms.peekNextScheduledAlarm())
    }

    @Test
    fun finishWhileAway_reopenCountsOnce() = runBlocking {
        store.selectDuration(60)
        store.start(endTimeMillis = System.currentTimeMillis() - 1_000L)

        val vm = newViewModel()
        eventually { persisted().endTimeMillis == null && vm.uiState.value.counter == 1 }
        vm.onAppVisible()
        idleMain()
        eventually { vm.uiState.value == TimerUiState(selectedDurationSec = 60, remainingSec = 60, counter = 1) }
        assertEquals(1, persisted().counter)
    }

    @Test
    fun finishWhileAway_alreadyCountedByAlarm_isNotCountedAgain() = runBlocking {
        val end = System.currentTimeMillis() - 1_000L
        store.start(endTimeMillis = end)
        assertTrue(store.finishIfActive(end)) // the alarm receiver got there first

        val vm = newViewModel()
        eventually { vm.uiState.value.counter == 1 }
        idleMain()
        assertEquals(1, persisted().counter)
    }

    @Test
    fun skip_whileResting_countsTheSetOnce_andKeepsTheSession() = runBlocking {
        store.selectDuration(90)
        store.setCounter(2)
        val vm = newViewModel()
        vm.startOrResume()
        eventually { vm.uiState.value.endTimeMillis != null }

        vm.skipRest()
        vm.skipRest() // a second hold right after must not count again
        eventually { persisted().endTimeMillis == null && vm.uiState.value.counter == 3 }
        idleMain()
        assertEquals(TimerUiState(selectedDurationSec = 90, remainingSec = 90, counter = 3), vm.uiState.value)
        assertEquals(3, persisted().counter)
        assertTrue(persisted().isSessionActive(System.currentTimeMillis()))
        assertNull(alarms.peekNextScheduledAlarm())
    }

    @Test
    fun skip_whilePausedOrIdle_doesNothing() = runBlocking {
        val vm = newViewModel()
        vm.skipRest()
        idleMain()
        assertEquals(0, persisted().counter)

        vm.startOrResume()
        eventually { vm.uiState.value.endTimeMillis != null }
        vm.pause()
        eventually { persisted().remainingSecAtPause != null }
        vm.skipRest()
        idleMain()
        Thread.sleep(100)
        idleMain()
        assertEquals(0, persisted().counter)
        assertNotNull(persisted().remainingSecAtPause)
    }

    @Test
    fun softReset_whilePaused_goesBackToSetOne_andKeepsTheSession() = runBlocking {
        store.selectDuration(60)
        store.setCounter(4)
        val vm = newViewModel()
        vm.startOrResume()
        eventually { vm.uiState.value.isRunning }
        vm.pause()
        eventually { persisted().remainingSecAtPause != null }

        vm.softReset()
        eventually { persisted().remainingSecAtPause == null && persisted().counter == 0 }
        assertEquals(TimerUiState(selectedDurationSec = 60, remainingSec = 60, counter = 0), vm.uiState.value)
        assertTrue(persisted().isSessionActive(System.currentTimeMillis()))
        assertNull(alarms.peekNextScheduledAlarm())
    }

    @Test
    fun softReset_whileResting_doesNothing() = runBlocking {
        store.setCounter(2)
        val vm = newViewModel()
        vm.startOrResume()
        eventually { vm.uiState.value.isRunning }
        vm.softReset()
        idleMain()
        assertEquals(2, persisted().counter)
        assertNotNull(persisted().endTimeMillis)
    }

    @Test
    fun endTime_isKnownOnlyWhileRunning() {
        val vm = newViewModel()
        vm.startOrResume()
        eventually { vm.uiState.value.isRunning && vm.uiState.value.endTimeMillis != null }
        assertEquals(persisted().endTimeMillis, vm.uiState.value.endTimeMillis)

        vm.pause()
        assertNull(vm.uiState.value.endTimeMillis)
    }

    @Test
    fun setDurationForTest_doesNotTouchARunningTimer() = runBlocking {
        val end = System.currentTimeMillis() + 30_000L
        store.start(endTimeMillis = end)
        val vm = newViewModel()
        eventually { vm.uiState.value.isRunning }
        vm.setDurationForTest(5)
        idleMain()
        Thread.sleep(50)
        idleMain()
        assertEquals(end, persisted().endTimeMillis)
        assertEquals(TimerStore.DEFAULT_DURATION_SEC, persisted().selectedDurationSec)
    }

    @Test
    fun bellSettings_areRemembered() {
        val vm = newViewModel()
        vm.setBellVolume(70)
        vm.setVibrateOnly(true)
        eventually { persisted().bellVolumePercent == 70 && persisted().vibrateOnly }
        // The first write's store update can briefly bring back the old vibrateOnly.
        eventually { vm.uiState.value.bellVolumePercent == 70 && vm.uiState.value.vibrateOnly }

        viewModelStore.clear()
        val reopened = newViewModel()
        eventually { reopened.uiState.value.bellVolumePercent == 70 && reopened.uiState.value.vibrateOnly }
    }

    private fun newViewModel(): TimerViewModel {
        // Not AndroidViewModelFactory.getInstance(): it caches the first test's Application.
        val factory = ViewModelProvider.AndroidViewModelFactory(app)
        return ViewModelProvider(viewModelStore, factory)[TimerViewModel::class.java]
    }

    private fun persisted(): TimerState = runBlocking { store.current() }

    private fun idleMain() = shadowOf(Looper.getMainLooper()).idle()

    /** Runs main-looper work until [condition] holds, failing after [timeoutMs]. */
    private fun eventually(timeoutMs: Long = 5_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (true) {
            idleMain()
            if (condition()) return
            if (System.currentTimeMillis() > deadline) {
                throw AssertionError("Condition not met within ${timeoutMs}ms; state=${persisted()}")
            }
            Thread.sleep(10)
        }
    }
}

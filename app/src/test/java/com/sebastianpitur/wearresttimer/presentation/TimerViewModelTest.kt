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
    }

    @Test
    fun sets_startAtOneWithTheFirstRest_andGoUpWithEachNewRest() {
        val vm = newViewModel()
        eventually { vm.uiState.value == TimerUiState() }

        // The first ▶ shows set 1 right away, while the rest is still running.
        vm.startOrResume()
        eventually { vm.uiState.value.isRunning && vm.uiState.value.counter == 1 }
        assertEquals(1, persisted().counter)

        // Pausing and resuming is still the same set.
        vm.pause()
        eventually { persisted().remainingSecAtPause != null }
        vm.startOrResume()
        eventually { persisted().endTimeMillis != null && vm.uiState.value.isRunning }
        assertEquals(1, persisted().counter)

        // The next rest is the next set, also counted as it starts.
        vm.pause()
        eventually { persisted().remainingSecAtPause != null }
        vm.selectDuration(60)
        eventually { persisted().remainingSecAtPause == null }
        assertEquals(1, persisted().counter)
        vm.startOrResume()
        eventually { vm.uiState.value.isRunning && vm.uiState.value.counter == 2 }
        assertEquals(2, persisted().counter)
    }

    @Test
    fun sets_startAtOneAgain_afterACounterReset() = runBlocking {
        store.setCounter(5)
        val vm = newViewModel()
        eventually { vm.uiState.value.counter == 5 }
        vm.resetCounter()
        eventually { persisted().counter == 0 }

        vm.startOrResume()
        eventually { vm.uiState.value.isRunning && vm.uiState.value.counter == 1 }
    }

    @Test
    fun start_twiceQuickly_startsOnce() {
        val vm = newViewModel()
        vm.startOrResume()
        vm.startOrResume()
        eventually { vm.uiState.value.isRunning }
        assertEquals(1, alarms.scheduledAlarms.size)
        eventually { vm.uiState.value.counter == 1 && persisted().counter == 1 }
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
    fun finishWhileAway_reopenDoesNotCountAgain() = runBlocking {
        store.selectDuration(60)
        store.start(endTimeMillis = System.currentTimeMillis() - 1_000L, countSet = true)

        val vm = newViewModel()
        eventually { persisted().endTimeMillis == null && vm.uiState.value.counter == 1 }
        vm.onAppVisible()
        idleMain()
        eventually { vm.uiState.value == TimerUiState(selectedDurationSec = 60, remainingSec = 60, counter = 1) }
        assertEquals(1, persisted().counter)
    }

    @Test
    fun finishWhileAway_alreadyHandledByAlarm_isNotCountedAgain() = runBlocking {
        val end = System.currentTimeMillis() - 1_000L
        store.start(endTimeMillis = end, countSet = true)
        assertTrue(store.finishIfActive(end)) // the alarm receiver got there first

        val vm = newViewModel()
        eventually { vm.uiState.value.counter == 1 }
        idleMain()
        assertEquals(1, persisted().counter)
    }

    @Test
    fun counterControls_work() {
        val vm = newViewModel()
        vm.decrementCounter()
        eventually { persisted().counter == 0 && vm.uiState.value.counter == 0 }

        vm.incrementCounter()
        vm.incrementCounter()
        eventually { persisted().counter == 2 && vm.uiState.value.counter == 2 }

        vm.decrementCounter()
        eventually { persisted().counter == 1 && vm.uiState.value.counter == 1 }
    }

    @Test
    fun counterReset_resetsNonZeroCounterToZero() = runBlocking {
        store.setCounter(5)
        val vm = newViewModel()
        eventually { vm.uiState.value.counter == 5 }
        vm.resetCounter()
        eventually { vm.uiState.value.counter == 0 && persisted().counter == 0 }
    }

    @Test
    fun counterReset_whenIdle_endsTheWorkoutSession() = runBlocking {
        store.start(endTimeMillis = System.currentTimeMillis() + 30_000L)
        store.clearRunning()
        assertNotNull(persisted().lastActivityMillis)

        val vm = newViewModel()
        vm.resetCounter()
        eventually { persisted().lastActivityMillis == null }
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

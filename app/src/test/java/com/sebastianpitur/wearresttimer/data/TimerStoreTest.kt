package com.sebastianpitur.wearresttimer.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TimerStoreTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var store: TimerStore

    @Before
    fun setUp() = runBlocking {
        store = TimerStore(context)
        store.resetForTest()
    }

    @Test
    fun defaults() = runBlocking {
        assertEquals(TimerState(), store.current())
        assertEquals(TimerStore.DEFAULT_DURATION_SEC, store.current().selectedDurationSec)
    }

    @Test
    fun selectDuration_clearsRunningAndPausedState() = runBlocking {
        store.start(endTimeMillis = 123L)
        store.selectDuration(60)
        assertEquals(TimerState(selectedDurationSec = 60), timerState())

        store.pause(remainingSec = 30)
        store.selectDuration(90)
        assertEquals(TimerState(selectedDurationSec = 90), timerState())
    }

    @Test
    fun selectDuration_isAtLeastOneSecond() = runBlocking {
        store.selectDuration(0)
        assertEquals(1, store.current().selectedDurationSec)
    }

    @Test
    fun start_clearsPausedRemainder() = runBlocking {
        store.pause(remainingSec = 42)
        store.start(endTimeMillis = 5_000L)
        val state = store.current()
        assertEquals(5_000L, state.endTimeMillis)
        assertNull(state.remainingSecAtPause)
    }

    @Test
    fun pause_storesRemainderAndClearsEndTime() = runBlocking {
        store.start(endTimeMillis = 5_000L)
        store.pause(remainingSec = 17)
        val state = store.current()
        assertNull(state.endTimeMillis)
        assertEquals(17, state.remainingSecAtPause)
    }

    @Test
    fun pause_negativeRemainderBecomesZero() = runBlocking {
        store.pause(remainingSec = -3)
        assertEquals(0, store.current().remainingSecAtPause)
    }

    @Test
    fun clearRunning_keepsCounterAndPreset() = runBlocking {
        store.selectDuration(60)
        store.setCounter(4)
        store.start(endTimeMillis = 5_000L)
        store.clearRunning()
        assertEquals(TimerState(selectedDurationSec = 60, counter = 4), timerState())
    }

    @Test
    fun clearRunning_canAlsoResetTheCounter() = runBlocking {
        store.selectDuration(60)
        store.setCounter(4)
        store.start(endTimeMillis = 5_000L)
        store.clearRunning(resetCounter = true)
        assertEquals(TimerState(selectedDurationSec = 60), timerState())
    }

    @Test
    fun shownSets_startAtOne() {
        assertEquals("before the first rest", 1, shownSets(0))
        assertEquals("during the first rest", 1, shownSets(1))
        assertEquals("second rest", 2, shownSets(2))
    }

    @Test
    fun counter_neverGoesNegative() = runBlocking {
        store.setCounter(-5)
        assertEquals(0, store.current().counter)
        store.incrementCounter()
        store.incrementCounter()
        assertEquals(2, store.current().counter)
    }

    @Test
    fun start_countsOnlyWhenAskedTo() = runBlocking {
        assertEquals(1, store.start(endTimeMillis = 5_000L, countSet = true))
        assertEquals(1, store.current().counter)

        store.pause(remainingSec = 3)
        assertEquals("a resumed rest is the same set", 1, store.start(endTimeMillis = 9_000L))
        assertEquals(1, store.current().counter)
    }

    @Test
    fun finishIfActive_finishesOnce_withoutCounting() = runBlocking {
        store.selectDuration(90)
        store.start(endTimeMillis = 5_000L, countSet = true)

        assertTrue(store.finishIfActive(5_000L))
        assertFalse(store.finishIfActive(5_000L))
        assertFalse(store.finishIfActive())

        assertEquals(TimerState(selectedDurationSec = 90, counter = 1), timerState())
    }

    @Test
    fun finishIfActive_ignoresAStaleEndTime() = runBlocking {
        // An alarm from an earlier run must not finish the current one.
        store.start(endTimeMillis = 9_000L)
        assertFalse(store.finishIfActive(5_000L))
        assertEquals(9_000L, store.current().endTimeMillis)
        assertEquals(0, store.current().counter)
    }

    @Test
    fun finishIfActive_withoutARunningTimerDoesNothing() = runBlocking {
        store.pause(remainingSec = 10)
        assertFalse(store.finishIfActive())
        assertEquals(0, store.current().counter)
    }

    /** The stored state without the session timestamp, which WorkoutSessionTest covers. */
    private suspend fun timerState() = store.current().copy(lastActivityMillis = null)
}

/** Puts the (process-wide) DataStore back to its defaults between tests. */
suspend fun TimerStore.resetForTest() {
    clearRunning()
    resetCounter() // also ends the workout session
    setSelectedDuration(TimerStore.DEFAULT_DURATION_SEC)
}

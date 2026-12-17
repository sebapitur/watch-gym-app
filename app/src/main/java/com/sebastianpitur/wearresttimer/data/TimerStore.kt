package com.sebastianpitur.wearresttimer.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.timerDataStore: DataStore<Preferences> by preferencesDataStore(name = "timer_state")

/**
 * The set number to show. The stored counter is the number of rests started, but a workout
 * begins at set 1: it shows 1 before and during the first rest, 2 from the second rest on.
 */
fun shownSets(counter: Int): Int = counter.coerceAtLeast(1)

data class TimerState(
    val selectedDurationSec: Int = TimerStore.DEFAULT_DURATION_SEC,
    val counter: Int = 0,
    val endTimeMillis: Long? = null,
    val remainingSecAtPause: Int? = null,
)

class TimerStore(private val context: Context) {

    val state: Flow<TimerState> = context.timerDataStore.data.map { prefs ->
        TimerState(
            selectedDurationSec = prefs[SELECTED_DURATION_SEC] ?: DEFAULT_DURATION_SEC,
            counter = prefs[COUNTER] ?: 0,
            endTimeMillis = prefs[END_TIME_MILLIS],
            remainingSecAtPause = prefs[REMAINING_SEC_AT_PAUSE],
        )
    }

    suspend fun current(): TimerState = state.first()

    suspend fun setSelectedDuration(seconds: Int) {
        context.timerDataStore.edit { prefs ->
            prefs[SELECTED_DURATION_SEC] = seconds
        }
    }

    /**
     * Selects a preset from an idle/paused state in one transaction.
     * Clearing [REMAINING_SEC_AT_PAUSE] is essential: otherwise a later resume
     * would reuse the remainder from the previous (now replaced) duration.
     */
    suspend fun selectDuration(seconds: Int) {
        val value = seconds.coerceAtLeast(1)
        context.timerDataStore.edit { prefs ->
            prefs[SELECTED_DURATION_SEC] = value
            prefs.remove(END_TIME_MILLIS)
            prefs.remove(REMAINING_SEC_AT_PAUSE)
        }
    }

    suspend fun setCounter(value: Int) {
        context.timerDataStore.edit { prefs ->
            prefs[COUNTER] = value.coerceAtLeast(0)
        }
    }

    suspend fun incrementCounter() {
        context.timerDataStore.edit { prefs ->
            val current = prefs[COUNTER] ?: 0
            prefs[COUNTER] = current + 1
        }
    }

    /**
     * Starts (or resumes) the countdown. With [countSet], a fresh rest also counts
     * the set in the same edit, so the counter and the running state never diverge.
     * Returns the counter after the edit.
     */
    suspend fun start(endTimeMillis: Long, countSet: Boolean = false): Int {
        var counter = 0
        context.timerDataStore.edit { prefs ->
            prefs[END_TIME_MILLIS] = endTimeMillis
            prefs.remove(REMAINING_SEC_AT_PAUSE)
            counter = (prefs[COUNTER] ?: 0) + if (countSet) 1 else 0
            prefs[COUNTER] = counter
        }
        return counter
    }

    suspend fun pause(remainingSec: Int) {
        context.timerDataStore.edit { prefs ->
            prefs.remove(END_TIME_MILLIS)
            prefs[REMAINING_SEC_AT_PAUSE] = remainingSec.coerceAtLeast(0)
        }
    }

    /** Stops the current rest. With [resetCounter] the sets start over in the same edit. */
    suspend fun clearRunning(resetCounter: Boolean = false) {
        context.timerDataStore.edit { prefs ->
            prefs.remove(END_TIME_MILLIS)
            prefs.remove(REMAINING_SEC_AT_PAUSE)
            if (resetCounter) prefs[COUNTER] = 0
        }
    }

    /**
     * Marks the active timer as finished once. The set was already counted when
     * the rest started, so this only clears the running state.
     * Returns true only for the first caller that observes an active endTime.
     */
    suspend fun finishIfActive(expectedEndTimeMillis: Long? = null): Boolean {
        var finished = false
        context.timerDataStore.edit { prefs ->
            val activeEnd = prefs[END_TIME_MILLIS]
            val canFinish = activeEnd != null && (expectedEndTimeMillis == null || activeEnd == expectedEndTimeMillis)
            if (canFinish) {
                val selected = prefs[SELECTED_DURATION_SEC] ?: DEFAULT_DURATION_SEC
                prefs[SELECTED_DURATION_SEC] = selected
                prefs.remove(END_TIME_MILLIS)
                prefs.remove(REMAINING_SEC_AT_PAUSE)
                finished = true
            }
        }
        return finished
    }

    companion object {
        const val DEFAULT_DURATION_SEC = 120

        private val SELECTED_DURATION_SEC = intPreferencesKey("selected_duration_sec")
        private val COUNTER = intPreferencesKey("counter")
        private val END_TIME_MILLIS = longPreferencesKey("end_time_millis")
        private val REMAINING_SEC_AT_PAUSE = intPreferencesKey("remaining_sec_at_pause")
    }
}

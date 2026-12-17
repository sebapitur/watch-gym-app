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
 * The set number to show: the set you are on. The stored counter is the number of finished
 * rests, so it shows 1 until the first rest ends, then 2, and so on.
 */
fun shownSets(counter: Int): Int = counter + 1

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

    suspend fun start(endTimeMillis: Long) {
        context.timerDataStore.edit { prefs ->
            prefs[END_TIME_MILLIS] = endTimeMillis
            prefs.remove(REMAINING_SEC_AT_PAUSE)
        }
    }

    suspend fun pause(remainingSec: Int) {
        context.timerDataStore.edit { prefs ->
            prefs.remove(END_TIME_MILLIS)
            prefs[REMAINING_SEC_AT_PAUSE] = remainingSec.coerceAtLeast(0)
        }
    }

    /** The Reset button: stops the current rest, without counting it, and goes back to set 1. */
    suspend fun reset() {
        context.timerDataStore.edit { prefs ->
            prefs.remove(END_TIME_MILLIS)
            prefs.remove(REMAINING_SEC_AT_PAUSE)
            prefs[COUNTER] = 0
        }
    }

    /**
     * Marks the active timer as finished once.
     * Returns true only for the first caller that observes an active endTime.
     */
    suspend fun finishIfActive(expectedEndTimeMillis: Long? = null): Boolean {
        var finished = false
        context.timerDataStore.edit { prefs ->
            val activeEnd = prefs[END_TIME_MILLIS]
            val canFinish = activeEnd != null && (expectedEndTimeMillis == null || activeEnd == expectedEndTimeMillis)
            if (canFinish) {
                val current = prefs[COUNTER] ?: 0
                val selected = prefs[SELECTED_DURATION_SEC] ?: DEFAULT_DURATION_SEC
                prefs[COUNTER] = current + 1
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

package com.sebastianpitur.wearresttimer.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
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
    /** Last start, pause or finish of the current workout; null when there is none. */
    val lastActivityMillis: Long? = null,
    /** Phone only: how loud the finish bell is, as a share of the phone's alarm volume. */
    val bellVolumePercent: Int = TimerStore.DEFAULT_BELL_VOLUME_PERCENT,
    /** Phone only: no bell on finish, just the vibration. */
    val vibrateOnly: Boolean = false,
) {
    /**
     * When the current workout session ends if nothing else happens, or null without one.
     * A session starts with the first rest and also covers the time between rests; the
     * watch keeps the app open for as long as it lasts.
     */
    fun sessionEndMillis(): Long? =
        (endTimeMillis ?: lastActivityMillis)?.plus(TimerStore.SESSION_IDLE_MS)

    fun isSessionActive(nowMillis: Long): Boolean =
        sessionEndMillis()?.let { nowMillis < it } ?: false
}

class TimerStore(private val context: Context) {

    val state: Flow<TimerState> = context.timerDataStore.data.map { prefs ->
        TimerState(
            selectedDurationSec = prefs[SELECTED_DURATION_SEC] ?: DEFAULT_DURATION_SEC,
            counter = prefs[COUNTER] ?: 0,
            endTimeMillis = prefs[END_TIME_MILLIS],
            remainingSecAtPause = prefs[REMAINING_SEC_AT_PAUSE],
            lastActivityMillis = prefs[LAST_ACTIVITY_MILLIS],
            bellVolumePercent = prefs[BELL_VOLUME_PERCENT] ?: DEFAULT_BELL_VOLUME_PERCENT,
            vibrateOnly = prefs[VIBRATE_ONLY] ?: false,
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

    suspend fun setBellVolume(percent: Int) {
        context.timerDataStore.edit { prefs ->
            prefs[BELL_VOLUME_PERCENT] = percent.coerceIn(MIN_BELL_VOLUME_PERCENT, MAX_BELL_VOLUME_PERCENT)
        }
    }

    suspend fun setVibrateOnly(value: Boolean) {
        context.timerDataStore.edit { prefs ->
            prefs[VIBRATE_ONLY] = value
        }
    }

    /**
     * Soft reset (holding the countdown while no rest runs), for the next exercise: back to
     * the selected duration and to set 1, without counting anything. Unlike [reset] the
     * workout session goes on.
     */
    suspend fun softReset() {
        context.timerDataStore.edit { prefs ->
            prefs.remove(END_TIME_MILLIS)
            prefs.remove(REMAINING_SEC_AT_PAUSE)
            prefs[COUNTER] = 0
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
            prefs[LAST_ACTIVITY_MILLIS] = System.currentTimeMillis()
        }
    }

    suspend fun pause(remainingSec: Int) {
        context.timerDataStore.edit { prefs ->
            prefs.remove(END_TIME_MILLIS)
            prefs[REMAINING_SEC_AT_PAUSE] = remainingSec.coerceAtLeast(0)
            prefs[LAST_ACTIVITY_MILLIS] = System.currentTimeMillis()
        }
    }

    /**
     * Quit (holding the top button): stops the current rest, without counting it, goes back to set 1 and
     * ends the workout session. The preset and the bell settings stay.
     */
    suspend fun reset() {
        context.timerDataStore.edit { prefs ->
            prefs.remove(END_TIME_MILLIS)
            prefs.remove(REMAINING_SEC_AT_PAUSE)
            prefs[COUNTER] = 0
            prefs.remove(LAST_ACTIVITY_MILLIS)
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
                // The deadline, not now: a finish handled much later (e.g. on reopening
                // the next day) must not look like a workout in progress. Now when a rest is
                // skipped before its deadline.
                prefs[LAST_ACTIVITY_MILLIS] = minOf(activeEnd, System.currentTimeMillis())
                finished = true
            }
        }
        return finished
    }

    companion object {
        const val DEFAULT_DURATION_SEC = 120

        /** A workout session ends by itself this long after the last timer activity. */
        const val SESSION_IDLE_MS = 15 * 60_000L

        const val DEFAULT_BELL_VOLUME_PERCENT = 40
        // Never silent: that is what "Vibrate only" is for.
        const val MIN_BELL_VOLUME_PERCENT = 10
        const val MAX_BELL_VOLUME_PERCENT = 100

        private val SELECTED_DURATION_SEC = intPreferencesKey("selected_duration_sec")
        private val COUNTER = intPreferencesKey("counter")
        private val END_TIME_MILLIS = longPreferencesKey("end_time_millis")
        private val REMAINING_SEC_AT_PAUSE = intPreferencesKey("remaining_sec_at_pause")
        private val LAST_ACTIVITY_MILLIS = longPreferencesKey("last_activity_millis")
        private val BELL_VOLUME_PERCENT = intPreferencesKey("bell_volume_percent")
        private val VIBRATE_ONLY = booleanPreferencesKey("vibrate_only")
    }
}

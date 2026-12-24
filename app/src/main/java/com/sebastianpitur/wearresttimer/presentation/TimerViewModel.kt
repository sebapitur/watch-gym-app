package com.sebastianpitur.wearresttimer.presentation

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sebastianpitur.wearresttimer.alarm.Bell
import com.sebastianpitur.wearresttimer.alarm.RestAlarmReceiver
import com.sebastianpitur.wearresttimer.data.TimerState
import com.sebastianpitur.wearresttimer.data.TimerStore
import com.sebastianpitur.wearresttimer.notification.TimerNotification
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.ceil
import kotlin.math.max

data class TimerUiState(
    val selectedDurationSec: Int = TimerStore.DEFAULT_DURATION_SEC,
    val remainingSec: Int = TimerStore.DEFAULT_DURATION_SEC,
    val counter: Int = 0,
    val isRunning: Boolean = false,
    /** Deadline of the current rest; null unless [isRunning]. */
    val endTimeMillis: Long? = null,
    /** The finish bell's settings (phone only). */
    val bellVolumePercent: Int = TimerStore.DEFAULT_BELL_VOLUME_PERCENT,
    val vibrateOnly: Boolean = false,
)

class TimerViewModel(application: Application) : AndroidViewModel(application) {

    private val store = TimerStore(application.applicationContext)
    private val appContext = application.applicationContext

    private val _uiState = MutableStateFlow(TimerUiState())
    val uiState: StateFlow<TimerUiState> = _uiState.asStateFlow()

    private var tickerJob: Job? = null
    // Guards against two rapid taps both passing the isRunning check before the
    // first coroutine has written the new endTime.
    private var startPending = false

    init {
        viewModelScope.launch {
            store.state.collect { persisted ->
                applyPersistedState(persisted)
                // Mirror every change: the phone's lock-screen timer, and on the watch the
                // Ongoing Activity that keeps the app open during a workout.
                TimerNotification.update(appContext, persisted)
            }
        }
    }

    fun selectDuration(seconds: Int) {
        val value = seconds.coerceAtLeast(1)
        // Gate on the UI state, not the store: right after pause() the store write
        // may still be in flight, and a quick preset tap must not be dropped.
        if (_uiState.value.isRunning || startPending) return
        viewModelScope.launch {
            tickerJob?.cancel()
            RestAlarmReceiver.cancel(appContext)
            // Persist the new preset and clear any paused remainder in one edit,
            // then mirror exactly that state into the UI.
            store.selectDuration(value)
            _uiState.update {
                it.copy(selectedDurationSec = value, remainingSec = value, isRunning = false)
            }
        }
    }

    /**
     * Test/debug hook used by instrumentation and adb launches to shorten e2e scenarios.
     * Only applies when no timer is running (an expired endTime is left to the
     * idempotent finish path so reopening after a finish still counts once).
     */
    fun setDurationForTest(seconds: Int) {
        val value = seconds.coerceAtLeast(1)
        viewModelScope.launch {
            val state = store.current()
            if (state.endTimeMillis != null) return@launch
            store.selectDuration(value)
            _uiState.update {
                it.copy(selectedDurationSec = value, remainingSec = value, isRunning = false)
            }
        }
    }

    fun startOrResume() {
        if (startPending || _uiState.value.isRunning) return
        startPending = true
        viewModelScope.launch {
            try {
                val state = store.current()
                val persistedEnd = state.endTimeMillis
                if (persistedEnd != null) {
                    // Already running according to persistence (e.g. collector won the
                    // race): reconcile from the authoritative deadline.
                    applyPersistedState(state)
                    return@launch
                }
                // Derive the countdown from persisted state, never from a possibly
                // stale UI value. A changed preset clears remainingSecAtPause, so a
                // resume after selecting a different preset starts a fresh countdown.
                val remaining = (state.remainingSecAtPause
                    ?.takeIf { it > 0 }
                    ?: state.selectedDurationSec).coerceAtLeast(1)
                val endTime = System.currentTimeMillis() + remaining * 1000L
                RestAlarmReceiver.schedule(appContext, endTime)
                store.start(endTime)
                _uiState.update {
                    it.copy(
                        selectedDurationSec = state.selectedDurationSec,
                        remainingSec = remaining,
                        isRunning = true,
                    )
                }
                startTicker(endTime)
            } finally {
                startPending = false
            }
        }
    }

    fun pause() {
        if (!_uiState.value.isRunning) return
        val remaining = _uiState.value.remainingSec.coerceAtLeast(0)
        tickerJob?.cancel()
        RestAlarmReceiver.cancel(appContext)
        _uiState.update { it.copy(isRunning = false, remainingSec = remaining, endTimeMillis = null) }
        viewModelScope.launch { store.pause(remaining) }
    }

    /**
     * Quit (holding the top button): back to the selected duration and set 1, ends the
     * workout. [onDone] runs once that is stored, e.g. to close the app.
     */
    fun resetTimer(onDone: () -> Unit = {}) {
        tickerJob?.cancel()
        RestAlarmReceiver.cancel(appContext)
        viewModelScope.launch {
            store.reset()
            val state = store.current()
            // Now, not from the collector: closing the app may cancel it first.
            TimerNotification.update(appContext, state)
            _uiState.update {
                it.copy(
                    selectedDurationSec = state.selectedDurationSec,
                    remainingSec = state.selectedDurationSec,
                    counter = state.counter,
                    isRunning = false,
                    endTimeMillis = null,
                )
            }
            onDone()
        }
    }

    /**
     * Holding the countdown while resting: ends the rest now as a normal finish (set + 1,
     * vibration/bell). The receiver does the finish; the screen follows the store.
     */
    fun skipRest() {
        val state = _uiState.value
        if (!state.isRunning) return
        val endTime = state.endTimeMillis ?: return
        RestAlarmReceiver.finishNow(appContext, endTime)
    }

    /**
     * Holding the countdown while no rest runs: back to the selected duration and set 1 for
     * the next exercise. The workout session goes on.
     */
    fun softReset() {
        if (_uiState.value.isRunning || startPending) return
        tickerJob?.cancel()
        RestAlarmReceiver.cancel(appContext)
        _uiState.update { it.copy(remainingSec = it.selectedDurationSec, counter = 0, endTimeMillis = null) }
        viewModelScope.launch { store.softReset() }
    }

    /** Phone only. Also plays the bell once, so the new volume can be heard. */
    fun setBellVolume(percent: Int) {
        _uiState.update { it.copy(bellVolumePercent = percent) }
        Bell.preview(appContext, percent)
        viewModelScope.launch { store.setBellVolume(percent) }
    }

    /** Phone only. */
    fun setVibrateOnly(value: Boolean) {
        _uiState.update { it.copy(vibrateOnly = value) }
        viewModelScope.launch { store.setVibrateOnly(value) }
    }

    fun onAppVisible() {
        viewModelScope.launch {
            syncFromStore()
            // Covers the first launch after the notification permission is granted.
            TimerNotification.update(appContext, store.current())
        }
    }

    private suspend fun syncFromStore() {
        applyPersistedState(store.current())
    }

    private fun applyPersistedState(state: TimerState) {
        val now = System.currentTimeMillis()
        val endTime = state.endTimeMillis
        _uiState.update {
            it.copy(bellVolumePercent = state.bellVolumePercent, vibrateOnly = state.vibrateOnly)
        }
        when {
            endTime != null && endTime > now -> {
                val remaining = remainingFromEnd(endTime, now)
                _uiState.update {
                    it.copy(
                        selectedDurationSec = state.selectedDurationSec,
                        remainingSec = remaining,
                        counter = state.counter,
                        isRunning = true,
                    )
                }
                // Ensure alarm exists after app relaunch/process restore.
                RestAlarmReceiver.schedule(appContext, endTime)
                startTicker(endTime)
            }

            endTime != null && endTime <= now -> {
                // Finished while away: handle once (idempotent). Receiver may also handle it.
                tickerJob?.cancel()
                _uiState.update {
                    it.copy(
                        selectedDurationSec = state.selectedDurationSec,
                        remainingSec = state.selectedDurationSec,
                        counter = state.counter,
                        isRunning = false,
                        endTimeMillis = null,
                    )
                }
                viewModelScope.launch {
                    store.finishIfActive(endTime)
                    // Read after finishIfActive so the counter reflects either this
                    // call or the receiver's earlier (idempotent) one.
                    val fresh = store.current()
                    _uiState.update {
                        it.copy(
                            selectedDurationSec = fresh.selectedDurationSec,
                            remainingSec = fresh.selectedDurationSec,
                            counter = fresh.counter,
                            isRunning = false,
                            endTimeMillis = null,
                        )
                    }
                }
            }

            state.remainingSecAtPause != null -> {
                tickerJob?.cancel()
                _uiState.update {
                    it.copy(
                        selectedDurationSec = state.selectedDurationSec,
                        remainingSec = state.remainingSecAtPause.coerceAtLeast(0),
                        counter = state.counter,
                        isRunning = false,
                        endTimeMillis = null,
                    )
                }
            }

            else -> {
                tickerJob?.cancel()
                _uiState.update {
                    it.copy(
                        selectedDurationSec = state.selectedDurationSec,
                        remainingSec = state.selectedDurationSec,
                        counter = state.counter,
                        isRunning = false,
                        endTimeMillis = null,
                    )
                }
            }
        }
    }

    private fun startTicker(endTimeMillis: Long) {
        tickerJob?.cancel()
        tickerJob = viewModelScope.launch {
            while (true) {
                val now = System.currentTimeMillis()
                val remaining = remainingFromEnd(endTimeMillis, now)
                _uiState.update {
                    it.copy(
                        remainingSec = remaining,
                        isRunning = remaining > 0,
                        endTimeMillis = endTimeMillis.takeIf { remaining > 0 },
                    )
                }
                if (remaining <= 0) {
                    // Alarm/receiver is source of truth for finish+count+haptics.
                    // On reopen/active path we finalize idempotently if needed.
                    store.finishIfActive(endTimeMillis)
                    val fresh = store.current()
                    _uiState.update {
                        it.copy(
                            selectedDurationSec = fresh.selectedDurationSec,
                            remainingSec = fresh.selectedDurationSec,
                            counter = fresh.counter,
                            isRunning = false,
                            endTimeMillis = null,
                        )
                    }
                    break
                }
                val delayMs = ((endTimeMillis - now) % 1000L).let { if (it <= 0L) 1000L else it }
                delay(delayMs)
            }
        }
    }

    private fun remainingFromEnd(endTimeMillis: Long, nowMillis: Long): Int {
        val msLeft = endTimeMillis - nowMillis
        return max(0, ceil(msLeft / 1000.0).toInt())
    }

    override fun onCleared() {
        tickerJob?.cancel()
        super.onCleared()
    }
}

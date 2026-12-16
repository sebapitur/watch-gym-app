package com.sebastianpitur.wearresttimer.presentation

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sebastianpitur.wearresttimer.alarm.RestAlarmReceiver
import com.sebastianpitur.wearresttimer.data.TimerState
import com.sebastianpitur.wearresttimer.data.TimerStore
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
)

class TimerViewModel(application: Application) : AndroidViewModel(application) {

    private val store = TimerStore(application.applicationContext)
    private val appContext = application.applicationContext

    private val _uiState = MutableStateFlow(TimerUiState())
    val uiState: StateFlow<TimerUiState> = _uiState.asStateFlow()

    private var tickerJob: Job? = null

    init {
        viewModelScope.launch {
            store.state.collect { persisted ->
                applyPersistedState(persisted)
            }
        }
    }

    fun selectDuration(seconds: Int) {
        val value = seconds.coerceAtLeast(1)
        viewModelScope.launch {
            val state = store.current()
            if (state.endTimeMillis != null) return@launch
            store.setSelectedDuration(value)
            if (state.remainingSecAtPause == null) {
                _uiState.update { it.copy(selectedDurationSec = value, remainingSec = value, isRunning = false) }
            } else {
                _uiState.update { it.copy(selectedDurationSec = value) }
            }
        }
    }

    fun startOrResume() {
        val current = _uiState.value
        if (current.isRunning) return
        val remaining = current.remainingSec.coerceAtLeast(1)
        val endTime = System.currentTimeMillis() + remaining * 1000L
        RestAlarmReceiver.schedule(appContext, endTime)
        viewModelScope.launch {
            store.start(endTime)
        }
        _uiState.update { it.copy(isRunning = true) }
        startTicker(endTime)
    }

    fun pause() {
        val current = _uiState.value
        if (!current.isRunning) return
        RestAlarmReceiver.cancel(appContext)
        val remaining = current.remainingSec
        tickerJob?.cancel()
        viewModelScope.launch {
            store.pause(remaining)
        }
        _uiState.update { it.copy(isRunning = false, remainingSec = remaining) }
    }

    fun resetTimer() {
        RestAlarmReceiver.cancel(appContext)
        tickerJob?.cancel()
        val selected = _uiState.value.selectedDurationSec
        viewModelScope.launch {
            store.clearRunning()
        }
        _uiState.update { it.copy(remainingSec = selected, isRunning = false) }
    }

    fun incrementCounter() {
        viewModelScope.launch { store.setCounter(_uiState.value.counter + 1) }
    }

    fun decrementCounter() {
        viewModelScope.launch { store.setCounter((_uiState.value.counter - 1).coerceAtLeast(0)) }
    }

    fun resetCounter() {
        viewModelScope.launch { store.setCounter(0) }
    }

    fun onAppVisible() {
        viewModelScope.launch {
            syncFromStore()
        }
    }

    private suspend fun syncFromStore() {
        applyPersistedState(store.current())
    }

    private fun applyPersistedState(state: TimerState) {
        val now = System.currentTimeMillis()
        val endTime = state.endTimeMillis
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
                viewModelScope.launch {
                    val finished = store.finishIfActive(endTime)
                    if (!finished) {
                        // Already handled elsewhere; just reflect persisted ready state.
                        val fresh = store.current()
                        _uiState.update {
                            it.copy(
                                selectedDurationSec = fresh.selectedDurationSec,
                                remainingSec = fresh.selectedDurationSec,
                                counter = fresh.counter,
                                isRunning = false,
                            )
                        }
                    }
                }
                tickerJob?.cancel()
                _uiState.update {
                    it.copy(
                        selectedDurationSec = state.selectedDurationSec,
                        remainingSec = state.selectedDurationSec,
                        counter = state.counter,
                        isRunning = false,
                    )
                }
            }

            state.remainingSecAtPause != null -> {
                tickerJob?.cancel()
                _uiState.update {
                    it.copy(
                        selectedDurationSec = state.selectedDurationSec,
                        remainingSec = state.remainingSecAtPause,
                        counter = state.counter,
                        isRunning = false,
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
                _uiState.update { it.copy(remainingSec = remaining, isRunning = remaining > 0) }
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

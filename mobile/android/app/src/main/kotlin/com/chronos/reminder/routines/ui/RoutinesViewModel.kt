package com.chronos.reminder.routines.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.chronos.reminder.core.network.ApiResult
import com.chronos.reminder.routines.data.OccurrenceDto
import com.chronos.reminder.routines.data.RoutineDayDto
import com.chronos.reminder.routines.data.RoutineDto
import com.chronos.reminder.routines.data.RoutineProgressDto
import com.chronos.reminder.routines.data.RoutineSettingsDto
import com.chronos.reminder.routines.data.RoutinesRepository
import com.chronos.reminder.routines.domain.CalendarMode
import com.chronos.reminder.routines.domain.periodDays
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface RoutineError {
    data object Network : RoutineError
    data class Server(val message: String) : RoutineError
}

fun ApiResult<*>.toRoutineError(): RoutineError? = when (this) {
    is ApiResult.Success -> null
    is ApiResult.Error -> RoutineError.Server(message)
    is ApiResult.NetworkError -> RoutineError.Network
}

data class RoutinesUiState(
    val loading: Boolean = true,
    // True while an answer is on its way: prevents double taps
    val busy: Boolean = false,
    // null follows the server's current routine day
    val selectedDay: String? = null,
    // The selection dayData answers, which lags behind while loading
    val loadedDay: String? = null,
    val dayData: RoutineDayDto? = null,
    val routines: List<RoutineDto> = emptyList(),
    val archived: List<RoutineDto> = emptyList(),
    val error: RoutineError? = null,
    val mode: CalendarMode = CalendarMode.DAY,
    // The last week or month loaded, which may not be the one asked for yet
    val calendar: CalendarRange? = null,
    val calendarLoading: Boolean = false,
    // null when gamification is off, or offline
    val progress: RoutineProgressDto? = null,
    // Set when an answer given here completes the day, until shown
    val celebrate: Boolean = false,
    // Loaded each time the settings are opened
    val settings: RoutineSettingsDto? = null,
    val settingsOpen: Boolean = false,
) {
    // The day the week and month views are centred on
    val anchorDay: String? get() = selectedDay ?: dayData?.today

    // Only the range matching what is asked for may be displayed
    val visibleCalendar: CalendarRange?
        get() {
            val days = periodDays(mode, anchorDay ?: return null)
            return calendar?.takeIf { it.from == days.first() && it.to == days.last() }
        }

    val shownDay: String? get() = loadedDay ?: dayData?.today
}

data class CalendarRange(
    val from: String,
    val to: String,
    val occurrences: List<OccurrenceDto>,
    val offline: Boolean = false,
)

@HiltViewModel
class RoutinesViewModel @Inject constructor(
    private val repository: RoutinesRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(RoutinesUiState())
    val state: StateFlow<RoutinesUiState> = _state.asStateFlow()

    private var loadJob: Job? = null

    fun load() {
        // A slower, older answer must never overwrite a newer one
        loadJob?.cancel()
        loadJob = viewModelScope.launch { fetch() }
    }

    private suspend fun fetch() {
        fetchDay()
        // Independent from the day: a cached week can be shown offline even if
        // its selected day never was
        fetchCalendar()
    }

    private suspend fun fetchCalendar() {
        val current = _state.value
        val anchor = current.anchorDay ?: return
        if (current.mode == CalendarMode.DAY) return
        val days = periodDays(current.mode, anchor)
        _state.update { it.copy(calendarLoading = true) }
        val result = repository.getRange(days.first(), days.last())
        _state.update {
            if (result is ApiResult.Success) {
                it.copy(
                    calendarLoading = false,
                    calendar = CalendarRange(days.first(), days.last(), result.data.occurrences, result.data.offline),
                )
            } else {
                // What was loaded before may be outdated by now
                it.copy(calendarLoading = false, calendar = null, error = result.toRoutineError())
            }
        }
    }

    private suspend fun fetchDay() = coroutineScope {
        val selected = _state.value.selectedDay
        val dayCall = async { repository.getDay(selected) }
        val activeCall = async { repository.list() }
        val archivedCall = async { repository.list(archived = true) }
        // A bonus: the screen must work without it
        val progressCall = async { repository.getProgress() }
        val progress = (progressCall.await() as? ApiResult.Success)?.data?.takeIf { it.enabled }
        _state.update { it.copy(progress = progress) }
        val day = dayCall.await()
        val active = activeCall.await()
        val archived = archivedCall.await()

        _state.update { current ->
            val failure = day.toRoutineError() ?: active.toRoutineError() ?: archived.toRoutineError()
            if (day is ApiResult.Success && active is ApiResult.Success && archived is ApiResult.Success) {
                current.copy(
                    loading = false,
                    loadedDay = selected,
                    dayData = day.data,
                    routines = active.data,
                    archived = archived.data,
                )
            } else {
                current.copy(loading = false, error = failure)
            }
        }
    }

    fun selectDay(day: String) {
        _state.update { it.copy(selectedDay = day.takeIf { d -> d != it.dayData?.today }) }
        load()
    }

    fun setMode(mode: CalendarMode) {
        _state.update { it.copy(mode = mode) }
        load()
    }

    // From a week or month cell to that day
    fun openDay(day: String) {
        _state.update { it.copy(mode = CalendarMode.DAY) }
        selectDay(day)
    }

    // Runs a change then reloads, even after a failure: the server may know
    // better than the screen.
    private fun change(onSuccess: () -> Unit = {}, action: suspend () -> ApiResult<*>) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null) }
        // Unknown progress must not look like a day that was incomplete
        val wasIncomplete = _state.value.progress?.dayComplete == false
        viewModelScope.launch {
            val failure = action().toRoutineError()
            if (failure == null) onSuccess()
            loadJob?.cancel()
            fetch()
            _state.update {
                it.copy(
                    busy = false,
                    error = failure ?: it.error,
                    celebrate = failure == null && wasIncomplete && it.progress?.dayComplete == true,
                )
            }
        }
    }

    fun celebrationShown() = _state.update { it.copy(celebrate = false) }

    fun openSettings() {
        _state.update { it.copy(settingsOpen = true, settings = null, error = null) }
        viewModelScope.launch {
            val result = repository.getSettings()
            _state.update {
                if (result is ApiResult.Success) it.copy(settings = result.data)
                else it.copy(settingsOpen = false, error = result.toRoutineError())
            }
        }
    }

    fun editSettings(change: (RoutineSettingsDto) -> RoutineSettingsDto) =
        _state.update { it.copy(settings = it.settings?.let(change)) }

    fun closeSettings() = _state.update { it.copy(settingsOpen = false) }

    fun saveSettings() {
        val settings = _state.value.settings ?: return
        change(::closeSettings) { repository.saveSettings(settings) }
    }

    fun answer(occurrence: OccurrenceDto, status: String) =
        change { repository.answer(occurrence.slotId, occurrence.day, status) }

    fun snooze(occurrence: OccurrenceDto, option: String) =
        change { repository.snooze(occurrence.slotId, occurrence.day, option) }

    fun excuse(day: String, slotIds: List<String>, reason: String, onSuccess: () -> Unit) =
        change(onSuccess) { repository.excuse(day, slotIds, reason.trim()) }

    fun setGlobalPause(resumeDay: String?) = change { repository.setGlobalPause(resumeDay) }

    fun resumeGlobalPause() = change { repository.resumeGlobalPause() }

    fun setRoutineState(routine: RoutineDto, action: String) =
        change { repository.setState(routine.id, action) }

    fun delete(routine: RoutineDto) = change { repository.delete(routine.id) }

    fun clearError() = _state.update { it.copy(error = null) }
}

package com.chronos.reminder.routines.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.chronos.reminder.core.network.ApiResult
import com.chronos.reminder.routines.data.RoutinesRepository
import com.chronos.reminder.routines.domain.RoutineDraft
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class RoutineFormUiState(
    val isEdit: Boolean = false,
    val loading: Boolean = false,
    // An edit form that failed to load must not be saved over the routine
    val loadFailed: Boolean = false,
    val saving: Boolean = false,
    val saved: Boolean = false,
    val draft: RoutineDraft = RoutineDraft(),
    val error: RoutineError? = null,
)

@HiltViewModel
class RoutineFormViewModel @Inject constructor(
    private val repository: RoutinesRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    // Matches the property name of Screen.RoutineForm
    private val routineId: String? = savedStateHandle["routineId"]

    private val _state = MutableStateFlow(RoutineFormUiState(isEdit = routineId != null))
    val state: StateFlow<RoutineFormUiState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        val id = routineId ?: return
        _state.update { it.copy(loading = true, loadFailed = false, error = null) }
        viewModelScope.launch {
            val result = repository.get(id)
            _state.update {
                if (result is ApiResult.Success) {
                    it.copy(loading = false, draft = RoutineDraft.from(result.data))
                } else {
                    it.copy(loading = false, loadFailed = true, error = result.toRoutineError())
                }
            }
        }
    }

    fun edit(change: (RoutineDraft) -> RoutineDraft) = _state.update { it.copy(draft = change(it.draft)) }

    fun save() {
        val current = _state.value
        if (current.saving || current.loading || current.loadFailed || !current.draft.canSave) return
        _state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            val result = repository.save(routineId, current.draft.toRequest())
            _state.update {
                it.copy(saving = false, saved = result is ApiResult.Success, error = result.toRoutineError())
            }
        }
    }

    fun clearError() = _state.update { it.copy(error = null) }
}

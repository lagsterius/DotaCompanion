package com.dotacompanion.ui.tournaments

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dotacompanion.domain.model.Tournament
import com.dotacompanion.domain.model.TournamentDetails
import com.dotacompanion.domain.model.TournamentStatus
import com.dotacompanion.domain.repository.TournamentRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TournamentsUiState(
    val loading: Boolean = true,
    val items: List<Tournament> = emptyList(),
    val error: Throwable? = null,
    val usingLiquipedia: Boolean = false,
)

@HiltViewModel
class TournamentsViewModel @Inject constructor(
    private val repository: TournamentRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(TournamentsUiState(usingLiquipedia = repository.isUsingLiquipedia()))
    val state: StateFlow<TournamentsUiState> = _state.asStateFlow()

    fun load(status: TournamentStatus) {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null, usingLiquipedia = repository.isUsingLiquipedia()) }
            repository.getTournaments(status)
                .onSuccess { list -> _state.update { it.copy(loading = false, items = list, error = null) } }
                .onFailure { e -> _state.update { it.copy(loading = false, error = e) } }
        }
    }
}

data class TournamentDetailUiState(
    val loading: Boolean = true,
    val details: TournamentDetails? = null,
    val error: Throwable? = null,
)

@HiltViewModel
class TournamentDetailViewModel @Inject constructor(
    private val repository: TournamentRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {
    private val id: String = checkNotNull(savedStateHandle["id"])
    private val _state = MutableStateFlow(TournamentDetailUiState())
    val state: StateFlow<TournamentDetailUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            repository.getTournamentDetails(id)
                .onSuccess { d -> _state.update { it.copy(loading = false, details = d) } }
                .onFailure { e -> _state.update { it.copy(loading = false, error = e) } }
        }
    }
}

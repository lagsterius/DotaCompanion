package com.dotacompanion.ui.more

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.dotacompanion.R
import com.dotacompanion.domain.model.PlayerSummary
import com.dotacompanion.domain.model.TeamSummary
import com.dotacompanion.domain.repository.PlayerRepository
import com.dotacompanion.domain.repository.TeamRepository
import com.dotacompanion.ui.components.DotaPanel
import com.dotacompanion.ui.components.SectionTitle
import com.dotacompanion.ui.theme.DotaCream
import com.dotacompanion.ui.theme.DotaCrimson
import com.dotacompanion.ui.theme.DotaGold
import com.dotacompanion.ui.theme.DotaMuted
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MoreUiState(
    val query: String = "",
    val teams: List<TeamSummary> = emptyList(),
    val players: List<PlayerSummary> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
class MoreViewModel @Inject constructor(
    private val teamRepository: TeamRepository,
    private val playerRepository: PlayerRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(MoreUiState())
    val state: StateFlow<MoreUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            teamRepository.getProTeams()
                .onSuccess { teams -> _state.update { it.copy(teams = teams.take(30)) } }
        }
    }

    fun onQueryChange(value: String) {
        _state.update { it.copy(query = value) }
    }

    fun search() {
        val q = _state.value.query.trim()
        if (q.isEmpty()) return
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            val teams = teamRepository.searchTeams(q).getOrDefault(emptyList())
            val players = playerRepository.searchPlayers(q).getOrDefault(emptyList())
            _state.update {
                it.copy(loading = false, teams = teams, players = players)
            }
        }
    }
}

@Composable
fun MoreScreen(
    onOpenTeam: (Long) -> Unit,
    onOpenPlayer: (Long) -> Unit,
    onOpenSettings: () -> Unit,
    viewModel: MoreViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text(
            text = stringResource(R.string.nav_more),
            style = MaterialTheme.typography.headlineMedium,
            color = DotaGold,
        )
        OutlinedTextField(
            value = state.query,
            onValueChange = viewModel::onQueryChange,
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            placeholder = { Text(stringResource(R.string.search_teams_players)) },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = DotaGold,
                unfocusedBorderColor = DotaMuted,
                focusedTextColor = DotaCream,
                unfocusedTextColor = DotaCream,
            ),
        )
        Button(
            onClick = viewModel::search,
            colors = ButtonDefaults.buttonColors(containerColor = DotaCrimson),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.search))
        }
        Button(
            onClick = onOpenSettings,
            colors = ButtonDefaults.buttonColors(containerColor = DotaGold, contentColor = DotaCrimson),
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        ) {
            Text(stringResource(R.string.settings))
        }

        LazyColumn(
            contentPadding = PaddingValues(top = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (state.teams.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.teams)) }
                items(state.teams, key = { "t-${it.id}" }) { team ->
                    DotaPanel(onClick = { onOpenTeam(team.id) }) {
                        Text(team.name, color = DotaCream, style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Rating ${team.rating?.toInt() ?: "—"} · ${team.wins ?: 0}W ${team.losses ?: 0}L",
                            color = DotaMuted,
                        )
                    }
                }
            }
            if (state.players.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.players)) }
                items(state.players, key = { "p-${it.accountId}" }) { player ->
                    DotaPanel(onClick = { onOpenPlayer(player.accountId) }) {
                        Text(player.name, color = DotaCream, style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}

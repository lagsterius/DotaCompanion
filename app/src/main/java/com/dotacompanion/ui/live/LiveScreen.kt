package com.dotacompanion.ui.live

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.dotacompanion.R
import com.dotacompanion.domain.model.LiveGame
import com.dotacompanion.domain.repository.MatchRepository
import com.dotacompanion.ui.components.DotaPanel
import com.dotacompanion.ui.components.EmptyBox
import com.dotacompanion.ui.components.ErrorBox
import com.dotacompanion.ui.components.LoadingBox
import com.dotacompanion.ui.components.formatDuration
import com.dotacompanion.ui.theme.DotaCream
import com.dotacompanion.ui.theme.DotaDire
import com.dotacompanion.ui.theme.DotaGold
import com.dotacompanion.ui.theme.DotaMuted
import com.dotacompanion.ui.theme.DotaRadiant
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class LiveUiState(
    val loading: Boolean = true,
    val games: List<LiveGame> = emptyList(),
    val error: Throwable? = null,
)

@HiltViewModel
class LiveViewModel @Inject constructor(
    private val matchRepository: MatchRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(LiveUiState())
    val state: StateFlow<LiveUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            while (isActive) {
                refresh(silent = _state.value.games.isNotEmpty())
                delay(30_000)
            }
        }
    }

    fun refresh(silent: Boolean = false) {
        viewModelScope.launch {
            if (!silent) _state.update { it.copy(loading = true, error = null) }
            matchRepository.getLiveGames()
                .onSuccess { games -> _state.update { it.copy(loading = false, games = games, error = null) } }
                .onFailure { e -> _state.update { it.copy(loading = false, error = e) } }
        }
    }
}

@Composable
fun LiveScreen(
    onOpenMatch: (Long?) -> Unit,
    onOpenTeam: (Long) -> Unit,
    viewModel: LiveViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.refresh() }

    Column(Modifier.fillMaxSize()) {
        Text(
            text = stringResource(R.string.nav_live),
            style = MaterialTheme.typography.headlineMedium,
            color = DotaGold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )
        when {
            state.loading && state.games.isEmpty() -> LoadingBox()
            state.error != null && state.games.isEmpty() -> ErrorBox(state.error) { viewModel.refresh() }
            state.games.isEmpty() -> EmptyBox()
            else -> LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(state.games, key = { it.matchId ?: it.hashCode().toLong() }) { game ->
                    LiveGameRow(
                        game = game,
                        onClick = { onOpenMatch(game.matchId) },
                        onOpenTeam = onOpenTeam,
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveGameRow(
    game: LiveGame,
    onClick: () -> Unit,
    onOpenTeam: (Long) -> Unit,
) {
    DotaPanel(onClick = onClick) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                game.radiantTeamName ?: stringResource(R.string.radiant),
                color = DotaRadiant,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            Text(
                "${game.radiantScore} : ${game.direScore}",
                color = DotaGold,
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                game.direTeamName ?: stringResource(R.string.dire),
                color = DotaDire,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "${stringResource(R.string.duration)}: ${formatDuration(game.gameTime)}  ·  spectators ${game.spectators ?: 0}",
            color = DotaMuted,
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(top = 6.dp),
        ) {
            game.radiantTeamId?.let { id ->
                Text(
                    game.radiantTeamName ?: stringResource(R.string.radiant),
                    color = DotaRadiant,
                    modifier = Modifier.clickable { onOpenTeam(id) },
                )
            }
            game.direTeamId?.let { id ->
                Text(
                    game.direTeamName ?: stringResource(R.string.dire),
                    color = DotaDire,
                    modifier = Modifier.clickable { onOpenTeam(id) },
                )
            }
        }
    }
}

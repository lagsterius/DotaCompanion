package com.dotacompanion.ui.players

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import com.dotacompanion.R
import com.dotacompanion.domain.model.PlayerDetails
import com.dotacompanion.domain.repository.PlayerRepository
import com.dotacompanion.ui.components.DotaPanel
import com.dotacompanion.ui.components.EmptyBox
import com.dotacompanion.ui.components.ErrorBox
import com.dotacompanion.ui.components.LoadingBox
import com.dotacompanion.ui.components.MetaRow
import com.dotacompanion.ui.components.SectionTitle
import com.dotacompanion.ui.components.formatDuration
import com.dotacompanion.ui.components.formatWinRate
import com.dotacompanion.ui.theme.DotaCream
import com.dotacompanion.ui.theme.DotaMuted
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PlayerUiState(
    val loading: Boolean = true,
    val details: PlayerDetails? = null,
    val error: Throwable? = null,
)

@HiltViewModel
class PlayerDetailViewModel @Inject constructor(
    private val playerRepository: PlayerRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {
    private val accountId: Long = checkNotNull(savedStateHandle["id"])
    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            playerRepository.getPlayer(accountId)
                .onSuccess { d -> _state.update { it.copy(loading = false, details = d) } }
                .onFailure { e -> _state.update { it.copy(loading = false, error = e) } }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerDetailScreen(
    onBack: () -> Unit,
    onOpenMatch: (Long) -> Unit,
    onOpenPlayer: (Long) -> Unit,
    viewModel: PlayerDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(state.details?.summary?.name ?: stringResource(R.string.players)) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = DotaCream)
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
        )
        when {
            state.loading -> LoadingBox()
            state.error != null -> ErrorBox(state.error, onRetry = viewModel::refresh)
            state.details == null -> EmptyBox()
            else -> {
                val d = state.details!!
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item {
                        DotaPanel {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                AsyncImage(
                                    model = d.summary.avatarUrl,
                                    contentDescription = null,
                                    modifier = Modifier.size(64.dp).clip(CircleShape),
                                )
                                Column(Modifier.padding(start = 12.dp)) {
                                    Text(d.summary.name, color = DotaCream, style = MaterialTheme.typography.titleLarge)
                                    d.summary.countryCode?.let { Text(it, color = DotaMuted) }
                                }
                            }
                            MetaRow(stringResource(R.string.wins), "${d.wins ?: 0}")
                            MetaRow(stringResource(R.string.losses), "${d.losses ?: 0}")
                            MetaRow(stringResource(R.string.win_rate), formatWinRate(d.wins, d.losses))
                            MetaRow(stringResource(R.string.rating), d.rankTier?.toString() ?: "—")
                        }
                    }
                    if (d.heroes.isNotEmpty()) {
                        item { SectionTitle(stringResource(R.string.heroes)) }
                        items(d.heroes) { hero ->
                            DotaPanel {
                                Text(
                                    "Hero #${hero.heroId}: ${hero.wins}/${hero.games}",
                                    color = DotaCream,
                                )
                            }
                        }
                    }
                    if (d.peers.isNotEmpty()) {
                        item { SectionTitle(stringResource(R.string.peers)) }
                        items(d.peers) { peer ->
                            DotaPanel(onClick = { onOpenPlayer(peer.accountId) }) {
                                Text(peer.name, color = DotaCream)
                                Text(
                                    "${peer.withWin}/${peer.withGames} (${formatWinRate(peer.withWin, peer.withGames - peer.withWin)})",
                                    color = DotaMuted,
                                )
                            }
                        }
                    }
                    if (d.recentMatches.isNotEmpty()) {
                        item { SectionTitle(stringResource(R.string.recent_matches)) }
                        items(d.recentMatches) { match ->
                            DotaPanel(onClick = { onOpenMatch(match.matchId) }) {
                                Text(
                                    "Hero #${match.heroId}  ${match.kills}/${match.deaths}/${match.assists}  ${formatDuration(match.duration)}",
                                    color = DotaCream,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

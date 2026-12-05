package com.dotacompanion.ui.matches

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.dotacompanion.R
import com.dotacompanion.domain.model.MatchDetails
import com.dotacompanion.domain.repository.MatchRepository
import com.dotacompanion.ui.components.DotaPanel
import com.dotacompanion.ui.components.EmptyBox
import com.dotacompanion.ui.components.ErrorBox
import com.dotacompanion.ui.components.LoadingBox
import com.dotacompanion.ui.components.SectionTitle
import com.dotacompanion.ui.components.formatDuration
import com.dotacompanion.ui.theme.DotaCream
import com.dotacompanion.ui.theme.DotaDire
import com.dotacompanion.ui.theme.DotaGold
import com.dotacompanion.ui.theme.DotaMuted
import com.dotacompanion.ui.theme.DotaRadiant
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MatchUiState(
    val loading: Boolean = true,
    val details: MatchDetails? = null,
    val error: Throwable? = null,
)

@HiltViewModel
class MatchDetailViewModel @Inject constructor(
    private val matchRepository: MatchRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {
    private val matchId: Long = checkNotNull(savedStateHandle["id"])
    private val _state = MutableStateFlow(MatchUiState())
    val state: StateFlow<MatchUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            matchRepository.getMatch(matchId)
                .onSuccess { d -> _state.update { it.copy(loading = false, details = d) } }
                .onFailure { e -> _state.update { it.copy(loading = false, error = e) } }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MatchDetailScreen(
    onBack: () -> Unit,
    onOpenPlayer: (Long) -> Unit,
    onOpenTeam: (Long) -> Unit,
    viewModel: MatchDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Match ${state.details?.summary?.matchId ?: ""}") },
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
                val s = d.summary
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item {
                        DotaPanel {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(
                                    s.radiantName ?: stringResource(R.string.radiant),
                                    color = DotaRadiant,
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    "${s.radiantScore ?: 0} : ${s.direScore ?: 0}",
                                    color = DotaGold,
                                    style = MaterialTheme.typography.titleLarge,
                                )
                                Text(
                                    s.direName ?: stringResource(R.string.dire),
                                    color = DotaDire,
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Text(
                                "${stringResource(R.string.duration)}: ${formatDuration(s.duration)}",
                                color = DotaMuted,
                            )
                            val winner = when (s.radiantWin) {
                                true -> stringResource(R.string.radiant)
                                false -> stringResource(R.string.dire)
                                null -> "—"
                            }
                            Text("Winner: $winner", color = DotaCream)
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                d.radiantTeamId?.let {
                                    Text(
                                        stringResource(R.string.radiant),
                                        color = DotaRadiant,
                                        modifier = Modifier,
                                    )
                                }
                            }
                        }
                    }
                    item { SectionTitle(stringResource(R.string.radiant)) }
                    items(d.players.filter { it.isRadiant }) { p ->
                        PlayerRow(p, onOpenPlayer)
                    }
                    item { SectionTitle(stringResource(R.string.dire)) }
                    items(d.players.filter { !it.isRadiant }) { p ->
                        PlayerRow(p, onOpenPlayer)
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerRow(
    p: com.dotacompanion.domain.model.MatchPlayer,
    onOpenPlayer: (Long) -> Unit,
) {
    DotaPanel(onClick = { p.accountId?.let(onOpenPlayer) }) {
        Text(
            "${p.personaname ?: "Anonymous"} · Hero #${p.heroId}",
            color = DotaCream,
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            "KDA ${p.kills}/${p.deaths}/${p.assists} · GPM ${p.goldPerMin ?: "—"} · XPM ${p.xpPerMin ?: "—"}",
            color = DotaMuted,
        )
        Text(
            "Items: ${listOfNotNull(p.item0, p.item1, p.item2, p.item3, p.item4, p.item5).joinToString()}",
            color = DotaMuted,
        )
    }
}

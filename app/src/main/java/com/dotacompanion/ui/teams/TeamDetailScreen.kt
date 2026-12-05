package com.dotacompanion.ui.teams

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarOutline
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import com.dotacompanion.R
import com.dotacompanion.domain.model.Hero
import com.dotacompanion.domain.model.PlayerSummary
import com.dotacompanion.domain.model.TeamDetails
import com.dotacompanion.domain.repository.PreferencesRepository
import com.dotacompanion.domain.repository.TeamRepository
import com.dotacompanion.domain.repository.WikiRepository
import com.dotacompanion.ui.components.DotaPanel
import com.dotacompanion.ui.components.EmptyBox
import com.dotacompanion.ui.components.ErrorBox
import com.dotacompanion.ui.components.LoadingBox
import com.dotacompanion.ui.components.MetaRow
import com.dotacompanion.ui.components.SectionTitle
import com.dotacompanion.ui.components.formatWinRate
import com.dotacompanion.ui.theme.DotaCream
import com.dotacompanion.ui.theme.DotaGold
import com.dotacompanion.ui.theme.DotaMuted
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TeamUiState(
    val loading: Boolean = true,
    val details: TeamDetails? = null,
    val heroesById: Map<Int, Hero> = emptyMap(),
    val error: Throwable? = null,
)

@HiltViewModel
class TeamDetailViewModel @Inject constructor(
    private val teamRepository: TeamRepository,
    private val wikiRepository: WikiRepository,
    private val preferencesRepository: PreferencesRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {
    private val teamId: Long = checkNotNull(savedStateHandle["id"])
    private val _state = MutableStateFlow(TeamUiState())
    val state: StateFlow<TeamUiState> = _state.asStateFlow()

    val isFavorite = preferencesRepository.favoriteTeamIds
        .map { teamId in it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            val heroes = wikiRepository.getHeroes().getOrDefault(emptyList()).associateBy { it.id }
            teamRepository.getTeam(teamId)
                .onSuccess { d ->
                    _state.update {
                        it.copy(loading = false, details = d, heroesById = heroes)
                    }
                }
                .onFailure { e -> _state.update { it.copy(loading = false, error = e) } }
        }
    }

    fun toggleFavorite() {
        viewModelScope.launch { preferencesRepository.toggleFavoriteTeam(teamId) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TeamDetailScreen(
    onBack: () -> Unit,
    onOpenPlayer: (Long) -> Unit,
    onOpenMatch: (Long) -> Unit,
    onOpenHero: (Int) -> Unit,
    viewModel: TeamDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val favorite by viewModel.isFavorite.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(state.details?.summary?.name ?: stringResource(R.string.teams)) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = DotaCream)
                }
            },
            actions = {
                IconButton(onClick = viewModel::toggleFavorite) {
                    Icon(
                        if (favorite) Icons.Filled.Star else Icons.Outlined.StarOutline,
                        contentDescription = null,
                        tint = DotaGold,
                    )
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
                                    model = d.summary.logoUrl,
                                    contentDescription = null,
                                    modifier = Modifier.size(64.dp).clip(RoundedCornerShape(4.dp)),
                                )
                                Column(Modifier.padding(start = 12.dp)) {
                                    Text(d.summary.name, color = DotaCream, style = MaterialTheme.typography.titleLarge)
                                    d.summary.tag?.let { Text(it, color = DotaMuted) }
                                }
                            }
                            MetaRow(stringResource(R.string.rating), d.summary.rating?.toInt()?.toString() ?: "—")
                            MetaRow(stringResource(R.string.wins), "${d.summary.wins ?: 0}")
                            MetaRow(stringResource(R.string.losses), "${d.summary.losses ?: 0}")
                            MetaRow(
                                stringResource(R.string.win_rate),
                                formatWinRate(d.summary.wins, d.summary.losses),
                            )
                        }
                    }
                    val current = d.players.filter { it.isCurrent }
                    val former = d.players.filter { !it.isCurrent }
                    if (current.isNotEmpty()) {
                        item { SectionTitle(stringResource(R.string.roster_current)) }
                        items(current, key = { "cur-${it.accountId}" }) { player ->
                            RosterPlayerRow(player = player, onOpenPlayer = onOpenPlayer)
                        }
                    }
                    if (former.isNotEmpty()) {
                        item { SectionTitle(stringResource(R.string.roster_former)) }
                        items(former, key = { "ex-${it.accountId}" }) { player ->
                            RosterPlayerRow(player = player, onOpenPlayer = onOpenPlayer)
                        }
                    }
                    if (d.heroes.isNotEmpty()) {
                        item { SectionTitle(stringResource(R.string.heroes)) }
                        items(d.heroes) { heroStat ->
                            val hero = state.heroesById[heroStat.heroId]
                            DotaPanel(onClick = { onOpenHero(heroStat.heroId) }) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    AsyncImage(
                                        model = hero?.img ?: hero?.icon,
                                        contentDescription = hero?.localizedName,
                                        modifier = Modifier.size(44.dp).clip(RoundedCornerShape(4.dp)),
                                        contentScale = ContentScale.Crop,
                                    )
                                    Column(Modifier.padding(start = 12.dp)) {
                                        Text(
                                            hero?.localizedName ?: "Hero #${heroStat.heroId}",
                                            color = DotaCream,
                                            style = MaterialTheme.typography.titleMedium,
                                        )
                                        Text(
                                            "${heroStat.wins}/${heroStat.games} (${formatWinRate(heroStat.wins, heroStat.games - heroStat.wins)})",
                                            color = DotaMuted,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (d.recentMatches.isNotEmpty()) {
                        item { SectionTitle(stringResource(R.string.recent_matches)) }
                        items(d.recentMatches) { match ->
                            DotaPanel(onClick = { onOpenMatch(match.matchId) }) {
                                Text(
                                    "${match.radiantName ?: "R"} ${match.radiantScore ?: "-"} : ${match.direScore ?: "-"} ${match.direName ?: "D"}",
                                    color = DotaCream,
                                )
                                match.leagueName?.let { Text(it, color = DotaMuted) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RosterPlayerRow(
    player: PlayerSummary,
    onOpenPlayer: (Long) -> Unit,
) {
    DotaPanel(onClick = { if (player.accountId > 0L) onOpenPlayer(player.accountId) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(
                model = player.avatarUrl,
                contentDescription = player.name,
                modifier = Modifier.size(48.dp).clip(CircleShape),
                contentScale = ContentScale.Crop,
            )
            Column(Modifier.padding(start = 12.dp)) {
                Text(player.name, color = DotaCream, style = MaterialTheme.typography.titleMedium)
                val subtitle = listOfNotNull(
                    player.role,
                    player.personaname?.takeIf { it.isNotBlank() && !it.equals(player.name, ignoreCase = true) },
                    player.gamesPlayed?.let { games ->
                        val wins = player.wins ?: 0
                        "$wins/$games"
                    },
                ).joinToString(" · ")
                if (subtitle.isNotBlank()) {
                    Text(subtitle, color = DotaMuted)
                }
            }
        }
    }
}

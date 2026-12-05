package com.dotacompanion.ui.favorites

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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import com.dotacompanion.R
import com.dotacompanion.data.opendota.teamLogoUrl
import com.dotacompanion.domain.model.FavoriteRef
import com.dotacompanion.domain.model.FavoriteType
import com.dotacompanion.domain.model.Hero
import com.dotacompanion.domain.model.PlayerSummary
import com.dotacompanion.domain.model.TeamSummary
import com.dotacompanion.domain.repository.PlayerRepository
import com.dotacompanion.domain.repository.PreferencesRepository
import com.dotacompanion.domain.repository.TeamRepository
import com.dotacompanion.domain.repository.TournamentRepository
import com.dotacompanion.domain.repository.WikiRepository
import com.dotacompanion.ui.components.DotaPanel
import com.dotacompanion.ui.components.DotaPullRefresh
import com.dotacompanion.ui.components.EmptyBox
import com.dotacompanion.ui.components.LoadingBox
import com.dotacompanion.ui.components.SectionTitle
import com.dotacompanion.ui.theme.DotaCream
import com.dotacompanion.ui.theme.DotaGold
import com.dotacompanion.ui.theme.DotaMuted
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class FavoriteTeamItem(val summary: TeamSummary)
data class FavoritePlayerItem(val summary: PlayerSummary)
data class FavoriteTournamentItem(val id: String, val name: String)
data class FavoriteHeroItem(val hero: Hero)

data class FavoritesUiState(
    val loading: Boolean = true,
    val teams: List<FavoriteTeamItem> = emptyList(),
    val players: List<FavoritePlayerItem> = emptyList(),
    val tournaments: List<FavoriteTournamentItem> = emptyList(),
    val heroes: List<FavoriteHeroItem> = emptyList(),
)

@HiltViewModel
class FavoritesViewModel @Inject constructor(
    private val preferencesRepository: PreferencesRepository,
    private val teamRepository: TeamRepository,
    private val playerRepository: PlayerRepository,
    private val tournamentRepository: TournamentRepository,
    private val wikiRepository: WikiRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(FavoritesUiState())
    val state: StateFlow<FavoritesUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            preferencesRepository.favorites.collect { refs ->
                load(refs)
            }
        }
    }

    fun refresh() {
        viewModelScope.launch {
            load(preferencesRepository.favorites.first())
        }
    }

    private fun load(refs: Set<FavoriteRef>) {
        viewModelScope.launch {
            _state.update { it.copy(loading = true) }
            val teams = refs.filter { it.type == FavoriteType.TEAM }.mapNotNull { ref ->
                val id = ref.id.toLongOrNull() ?: return@mapNotNull null
                teamRepository.getTeam(id).getOrNull()?.summary?.let { FavoriteTeamItem(it) }
                    ?: FavoriteTeamItem(TeamSummary(id = id, name = "Team $id", logoUrl = teamLogoUrl(id, null)))
            }
            val players = refs.filter { it.type == FavoriteType.PLAYER }.mapNotNull { ref ->
                val id = ref.id.toLongOrNull() ?: return@mapNotNull null
                playerRepository.getPlayer(id).getOrNull()?.summary?.let { FavoritePlayerItem(it) }
                    ?: FavoritePlayerItem(PlayerSummary(accountId = id, name = "Player $id"))
            }
            val tournaments = refs.filter { it.type == FavoriteType.TOURNAMENT }.map { ref ->
                val name = tournamentRepository.getTournamentDetails(ref.id)
                    .getOrNull()?.tournament?.name ?: ref.id
                FavoriteTournamentItem(ref.id, name)
            }
            val heroesMap = wikiRepository.getHeroes().getOrDefault(emptyList()).associateBy { it.id }
            val heroes = refs.filter { it.type == FavoriteType.HERO }.mapNotNull { ref ->
                val id = ref.id.toIntOrNull() ?: return@mapNotNull null
                heroesMap[id]?.let { FavoriteHeroItem(it) }
            }
            _state.update {
                it.copy(
                    loading = false,
                    teams = teams,
                    players = players,
                    tournaments = tournaments,
                    heroes = heroes,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FavoritesScreen(
    onBack: (() -> Unit)? = null,
    onOpenTeam: (Long) -> Unit,
    onOpenPlayer: (Long) -> Unit,
    onOpenTournament: (String) -> Unit,
    onOpenHero: (Int) -> Unit,
    viewModel: FavoritesViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var pullRefreshing by remember { mutableStateOf(false) }
    val hasContent = state.teams.isNotEmpty() || state.players.isNotEmpty() ||
        state.tournaments.isNotEmpty() || state.heroes.isNotEmpty()
    LaunchedEffect(state.loading) {
        if (!state.loading) pullRefreshing = false
    }
    Column(Modifier.fillMaxSize()) {
        if (onBack != null) {
            TopAppBar(
                title = { Text(stringResource(R.string.nav_favorites)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = DotaCream)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
            )
        }
        DotaPullRefresh(
            refreshing = pullRefreshing || (state.loading && hasContent),
            onRefresh = {
                pullRefreshing = true
                viewModel.refresh()
            },
            modifier = Modifier.weight(1f),
        ) {
        when {
            state.loading && !hasContent -> LoadingBox()
            !hasContent -> EmptyBox()
            else -> LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                if (state.tournaments.isNotEmpty()) {
                    item { SectionTitle(stringResource(R.string.nav_tournaments)) }
                    items(state.tournaments, key = { "t-${it.id}" }) { item ->
                        DotaPanel(onClick = { onOpenTournament(item.id) }) {
                            Text(item.name, color = DotaCream, style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
                if (state.teams.isNotEmpty()) {
                    item { SectionTitle(stringResource(R.string.teams)) }
                    items(state.teams, key = { "tm-${it.summary.id}" }) { item ->
                        DotaPanel(onClick = { onOpenTeam(item.summary.id) }) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                AsyncImage(
                                    model = item.summary.logoUrl,
                                    contentDescription = null,
                                    modifier = Modifier.size(40.dp).clip(RoundedCornerShape(4.dp)),
                                    contentScale = ContentScale.Fit,
                                )
                                Text(
                                    item.summary.name,
                                    color = DotaCream,
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.padding(start = 12.dp),
                                )
                            }
                        }
                    }
                }
                if (state.players.isNotEmpty()) {
                    item { SectionTitle(stringResource(R.string.players)) }
                    items(state.players, key = { "p-${it.summary.accountId}" }) { item ->
                        DotaPanel(onClick = { onOpenPlayer(item.summary.accountId) }) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                AsyncImage(
                                    model = item.summary.avatarUrl,
                                    contentDescription = null,
                                    modifier = Modifier.size(40.dp).clip(CircleShape),
                                )
                                Text(
                                    item.summary.name,
                                    color = DotaCream,
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.padding(start = 12.dp),
                                )
                            }
                        }
                    }
                }
                if (state.heroes.isNotEmpty()) {
                    item { SectionTitle(stringResource(R.string.heroes)) }
                    items(state.heroes, key = { "h-${it.hero.id}" }) { item ->
                        DotaPanel(onClick = { onOpenHero(item.hero.id) }) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                AsyncImage(
                                    model = item.hero.img,
                                    contentDescription = null,
                                    modifier = Modifier.size(44.dp).clip(RoundedCornerShape(4.dp)),
                                    contentScale = ContentScale.Crop,
                                )
                                Column(Modifier.padding(start = 12.dp)) {
                                    Text(item.hero.localizedName, color = DotaCream, style = MaterialTheme.typography.titleMedium)
                                    Text(item.hero.roles.joinToString(", "), color = DotaMuted)
                                }
                            }
                        }
                    }
                }
            }
        }
        }
    }
}

package com.dotacompanion.ui.teams

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import com.dotacompanion.R
import com.dotacompanion.domain.model.Hero
import com.dotacompanion.domain.model.MatchSummary
import com.dotacompanion.domain.model.PlayerSummary
import com.dotacompanion.domain.model.TeamDetails
import com.dotacompanion.domain.repository.PreferencesRepository
import com.dotacompanion.domain.repository.TeamRepository
import com.dotacompanion.domain.repository.WikiRepository
import com.dotacompanion.ui.components.DotaPanel
import com.dotacompanion.ui.components.EmptyBox
import com.dotacompanion.ui.components.ErrorBox
import com.dotacompanion.ui.components.LoadingBox
import com.dotacompanion.ui.components.MatchTeamScoreLine
import com.dotacompanion.ui.components.MetaRow
import com.dotacompanion.ui.components.SectionTitle
import com.dotacompanion.ui.components.ThumbAsyncImage
import com.dotacompanion.ui.components.formatDuration
import com.dotacompanion.ui.components.formatWinRate
import com.dotacompanion.ui.theme.DotaCream
import com.dotacompanion.ui.theme.DotaGold
import com.dotacompanion.ui.theme.DotaMuted
import dagger.hilt.android.lifecycle.HiltViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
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
    val matches: List<MatchSummary> = emptyList(),
    val matchesLoadingMore: Boolean = false,
    val canLoadMoreMatches: Boolean = false,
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
                        it.copy(
                            loading = false,
                            details = d,
                            matches = d.recentMatches,
                            canLoadMoreMatches = d.recentMatches.size >= 20,
                            heroesById = heroes,
                        )
                    }
                }
                .onFailure { e -> _state.update { it.copy(loading = false, error = e) } }
        }
    }

    fun loadMoreMatches() {
        if (_state.value.matchesLoadingMore || !_state.value.canLoadMoreMatches) return
        viewModelScope.launch {
            val offset = _state.value.matches.size
            _state.update { it.copy(matchesLoadingMore = true) }
            teamRepository.getTeamMatches(teamId, offset = offset, limit = 20)
                .onSuccess { more ->
                    _state.update {
                        it.copy(
                            matches = it.matches + more,
                            matchesLoadingMore = false,
                            canLoadMoreMatches = more.size >= 20,
                        )
                    }
                }
                .onFailure {
                    _state.update { it.copy(matchesLoadingMore = false) }
                }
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
                var formerExpanded by rememberSaveable { mutableStateOf(false) }
                val current = remember(d.players) { d.players.filter { it.isCurrent } }
                val former = remember(d.players) { d.players.filter { !it.isCurrent } }
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item {
                        DotaPanel {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                ThumbAsyncImage(
                                    model = d.summary.logoUrl,
                                    contentDescription = null,
                                    modifier = Modifier.clip(RoundedCornerShape(4.dp)),
                                    size = 64.dp,
                                    contentScale = ContentScale.Fit,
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
                    if (current.isNotEmpty()) {
                        item { SectionTitle(stringResource(R.string.roster_current)) }
                        items(current, key = { "cur-${it.accountId}" }) { player ->
                            RosterPlayerRow(player = player, onOpenPlayer = onOpenPlayer)
                        }
                    }
                    if (former.isNotEmpty()) {
                        item {
                            DotaPanel(onClick = { formerExpanded = !formerExpanded }) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        stringResource(R.string.roster_former),
                                        color = DotaGold,
                                        style = MaterialTheme.typography.titleMedium,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        "${former.size}",
                                        color = DotaMuted,
                                        modifier = Modifier.padding(end = 6.dp),
                                    )
                                    Icon(
                                        imageVector = if (formerExpanded) {
                                            Icons.Filled.ExpandLess
                                        } else {
                                            Icons.Filled.ExpandMore
                                        },
                                        contentDescription = null,
                                        tint = DotaMuted,
                                    )
                                }
                            }
                        }
                        if (formerExpanded) {
                            items(former, key = { "ex-${it.accountId}" }) { player ->
                                RosterPlayerRow(player = player, onOpenPlayer = onOpenPlayer)
                            }
                        }
                    }
                    if (d.heroes.isNotEmpty()) {
                        item { SectionTitle(stringResource(R.string.heroes)) }
                        items(d.heroes, contentType = { "hero" }) { heroStat ->
                            val hero = state.heroesById[heroStat.heroId]
                            DotaPanel(onClick = { onOpenHero(heroStat.heroId) }) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    ThumbAsyncImage(
                                        model = hero?.img ?: hero?.icon,
                                        contentDescription = hero?.localizedName,
                                        modifier = Modifier.clip(RoundedCornerShape(4.dp)),
                                        size = 44.dp,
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
                    if (state.matches.isNotEmpty()) {
                        item { SectionTitle(stringResource(R.string.recent_matches)) }
                        items(
                            state.matches,
                            key = { "m-${it.matchId}-${it.startTime}" },
                            contentType = { "match" },
                        ) { match ->
                            TeamMatchRow(match = match, onOpenMatch = onOpenMatch)
                        }
                        if (state.canLoadMoreMatches || state.matchesLoadingMore) {
                            item {
                                DotaPanel(
                                    onClick = {
                                        if (!state.matchesLoadingMore) viewModel.loadMoreMatches()
                                    },
                                ) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        if (state.matchesLoadingMore) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(22.dp),
                                                color = DotaGold,
                                                strokeWidth = 2.dp,
                                            )
                                        } else {
                                            Text(
                                                stringResource(R.string.load_more_matches),
                                                color = DotaGold,
                                            )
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
}

private val TeamMatchDateFormat = ThreadLocal.withInitial {
    SimpleDateFormat("dd MMM yyyy", Locale.getDefault())
}

@Composable
private fun TeamMatchRow(
    match: MatchSummary,
    onOpenMatch: (Long) -> Unit,
) {
    val radiant = match.radiantName ?: stringResource(R.string.radiant)
    val dire = match.direName ?: stringResource(R.string.dire)
    val dateFmt = TeamMatchDateFormat.get()!!
    DotaPanel(onClick = { if (match.matchId > 0) onOpenMatch(match.matchId) }) {
        match.leagueName?.let {
            Text(it, color = DotaMuted, style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(6.dp))
        }
        MatchTeamScoreLine(
            name = radiant,
            logoUrl = match.radiantLogoUrl,
            score = match.radiantScore,
            highlight = match.radiantWin == true,
        )
        Spacer(Modifier.height(6.dp))
        MatchTeamScoreLine(
            name = dire,
            logoUrl = match.direLogoUrl,
            score = match.direScore,
            highlight = match.radiantWin == false,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            buildString {
                match.startTime?.let { append(dateFmt.format(Date(it * 1000))) }
                match.duration?.let {
                    if (isNotEmpty()) append("  ·  ")
                    append(formatDuration(it))
                }
            },
            color = DotaMuted,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun RosterPlayerRow(
    player: PlayerSummary,
    onOpenPlayer: (Long) -> Unit,
) {
    DotaPanel(onClick = { if (player.accountId > 0L) onOpenPlayer(player.accountId) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ThumbAsyncImage(
                model = player.avatarUrl,
                contentDescription = player.name,
                modifier = Modifier.clip(CircleShape),
                size = 48.dp,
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

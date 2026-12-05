package com.dotacompanion.ui.players

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.dotacompanion.R
import com.dotacompanion.domain.model.FavoriteRef
import com.dotacompanion.domain.model.FavoriteType
import com.dotacompanion.domain.model.Hero
import com.dotacompanion.domain.model.MatchSummary
import com.dotacompanion.domain.model.PlayerDetails
import com.dotacompanion.domain.repository.PlayerRepository
import com.dotacompanion.domain.repository.PreferencesRepository
import com.dotacompanion.domain.repository.WikiRepository
import com.dotacompanion.ui.components.DotaButton
import com.dotacompanion.ui.components.DotaPanel
import com.dotacompanion.ui.components.EmptyBox
import com.dotacompanion.ui.components.ErrorBox
import com.dotacompanion.ui.components.LoadingBox
import com.dotacompanion.ui.components.MetaRow
import com.dotacompanion.ui.components.SectionTitle
import com.dotacompanion.ui.components.ThumbAsyncImage
import com.dotacompanion.ui.components.formatDuration
import com.dotacompanion.ui.components.formatPlayerRank
import com.dotacompanion.ui.components.formatWinRate
import com.dotacompanion.ui.theme.DotaCream
import com.dotacompanion.ui.theme.DotaDire
import com.dotacompanion.ui.theme.DotaGold
import com.dotacompanion.ui.theme.DotaMuted
import com.dotacompanion.ui.theme.DotaRadiant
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

/** Whether this match was a win for the player, based on [MatchSummary.playerSlot]. */
private fun MatchSummary.playerWon(): Boolean? {
    val slot = playerSlot ?: return null
    val radiantVictory = radiantWin ?: return null
    val isRadiant = slot < 128
    return if (isRadiant) radiantVictory else !radiantVictory
}

private val MatchDateFormat = ThreadLocal.withInitial {
    SimpleDateFormat("dd.MM.yy", Locale.getDefault())
}

private fun formatMatchDate(epochSec: Long?): String? {
    if (epochSec == null || epochSec <= 0L) return null
    return MatchDateFormat.get()!!.format(Date(epochSec * 1000))
}

data class PlayerUiState(
    val loading: Boolean = true,
    val details: PlayerDetails? = null,
    val matches: List<MatchSummary> = emptyList(),
    val matchesLoadingMore: Boolean = false,
    val canLoadMoreMatches: Boolean = false,
    val heroesById: Map<Int, Hero> = emptyMap(),
    val error: Throwable? = null,
)

@HiltViewModel
class PlayerDetailViewModel @Inject constructor(
    private val playerRepository: PlayerRepository,
    private val wikiRepository: WikiRepository,
    private val preferencesRepository: PreferencesRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {
    private val accountId: Long = checkNotNull(savedStateHandle["id"])
    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    val isFavorite = preferencesRepository.favorites
        .map { refs -> refs.any { it.type == FavoriteType.PLAYER && it.id == accountId.toString() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            val heroes = wikiRepository.getHeroes().getOrDefault(emptyList()).associateBy { it.id }
            playerRepository.getPlayer(accountId)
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
            playerRepository.getPlayerMatches(accountId, offset = offset, limit = 20)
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
        viewModelScope.launch {
            preferencesRepository.toggleFavorite(FavoriteRef.player(accountId))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerDetailScreen(
    onBack: () -> Unit,
    onOpenMatch: (Long) -> Unit,
    onOpenPlayer: (Long) -> Unit,
    onOpenHero: (Int) -> Unit,
    viewModel: PlayerDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val favorite by viewModel.isFavorite.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(state.details?.summary?.name ?: stringResource(R.string.players)) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = DotaCream)
                }
            },
            actions = {
                IconButton(onClick = viewModel::toggleFavorite) {
                    Icon(
                        if (favorite) Icons.Filled.Star else Icons.Outlined.StarOutline,
                        null,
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
                                ThumbAsyncImage(
                                    model = d.summary.avatarUrl,
                                    contentDescription = null,
                                    modifier = Modifier.clip(CircleShape),
                                    size = 64.dp,
                                    contentScale = ContentScale.Crop,
                                )
                                Column(Modifier.padding(start = 12.dp)) {
                                    Text(d.summary.name, color = DotaCream, style = MaterialTheme.typography.titleLarge)
                                    d.summary.countryCode?.let { Text(it, color = DotaMuted) }
                                }
                            }
                            MetaRow(stringResource(R.string.wins), "${d.wins ?: 0}")
                            MetaRow(stringResource(R.string.losses), "${d.losses ?: 0}")
                            MetaRow(stringResource(R.string.win_rate), formatWinRate(d.wins, d.losses))
                            MetaRow(
                                stringResource(R.string.rating),
                                formatPlayerRank(d.rankTier, d.leaderboardRank),
                            )
                        }
                    }
                    if (state.matches.isNotEmpty()) {
                        item { SectionTitle(stringResource(R.string.recent_matches)) }
                        items(
                            state.matches,
                            key = { it.matchId },
                            contentType = { "match" },
                        ) { match ->
                            val hero = match.heroId?.let { state.heroesById[it] }
                            val won = match.playerWon()
                            val dateLabel = formatMatchDate(match.startTime)
                            DotaPanel(onClick = { onOpenMatch(match.matchId) }) {
                                Box(Modifier.fillMaxWidth()) {
                                    if (dateLabel != null) {
                                        Text(
                                            dateLabel,
                                            color = DotaMuted,
                                            fontSize = 11.sp,
                                            modifier = Modifier.align(Alignment.TopEnd),
                                        )
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(end = if (dateLabel != null) 56.dp else 0.dp),
                                    ) {
                                        ThumbAsyncImage(
                                            model = hero?.img ?: hero?.icon,
                                            contentDescription = hero?.localizedName,
                                            modifier = Modifier.clip(RoundedCornerShape(4.dp)),
                                            size = 36.dp,
                                            contentScale = ContentScale.Crop,
                                        )
                                        Column(Modifier.padding(start = 10.dp).weight(1f)) {
                                            Text(
                                                hero?.localizedName ?: "Hero #${match.heroId}",
                                                color = DotaCream,
                                                style = MaterialTheme.typography.titleMedium,
                                            )
                                            Text(
                                                "${match.kills}/${match.deaths}/${match.assists}  ·  ${formatDuration(match.duration)}",
                                                color = DotaMuted,
                                            )
                                        }
                                        when (won) {
                                            true -> Text(
                                                stringResource(R.string.match_result_win),
                                                color = DotaRadiant,
                                                style = MaterialTheme.typography.labelLarge,
                                            )
                                            false -> Text(
                                                stringResource(R.string.match_result_loss),
                                                color = DotaDire,
                                                style = MaterialTheme.typography.labelLarge,
                                            )
                                            null -> Unit
                                        }
                                    }
                                }
                            }
                        }
                        if (state.canLoadMoreMatches || state.matchesLoadingMore) {
                            item {
                                DotaButton(
                                    onClick = viewModel::loadMoreMatches,
                                    enabled = !state.matchesLoadingMore,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    if (state.matchesLoadingMore) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            color = DotaMuted,
                                            strokeWidth = 2.dp,
                                        )
                                    } else {
                                        Text(
                                            stringResource(R.string.load_more_matches),
                                            color = DotaCream,
                                        )
                                    }
                                }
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
                }
            }
        }
    }
}

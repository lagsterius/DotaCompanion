package com.dotacompanion.ui.live

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.dotacompanion.R
import com.dotacompanion.domain.model.LiveGame
import com.dotacompanion.domain.model.MatchLifecycle
import com.dotacompanion.domain.model.MatchSummary
import com.dotacompanion.domain.repository.MatchRepository
import com.dotacompanion.ui.components.DotaPullRefresh
import com.dotacompanion.ui.components.EmptyBox
import com.dotacompanion.ui.components.ErrorBox
import com.dotacompanion.ui.components.LoadingBox
import com.dotacompanion.ui.components.SwipeableTabs
import com.dotacompanion.ui.components.ThumbAsyncImage
import com.dotacompanion.ui.theme.DotaCream
import com.dotacompanion.ui.theme.DotaGold
import com.dotacompanion.ui.theme.DotaMuted
import dagger.hilt.android.lifecycle.HiltViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private val LiveCardBg = Color(0xFF2E2F36)
private val LiveCardSide = Color(0xFF3A3B44)
private val LiveOrange = Color(0xFFFF8A3D)

enum class MatchesTab { PAST, LIVE, UPCOMING }

data class MatchesUiState(
    val loading: Boolean = true,
    val live: List<LiveGame> = emptyList(),
    val upcoming: List<MatchSummary> = emptyList(),
    val past: List<MatchSummary> = emptyList(),
    val error: Throwable? = null,
)

@HiltViewModel
class LiveViewModel @Inject constructor(
    private val matchRepository: MatchRepository,
    private val idleDataPrefetcher: com.dotacompanion.data.IdleDataPrefetcher,
) : ViewModel() {
    private val _state = MutableStateFlow(MatchesUiState())
    val state: StateFlow<MatchesUiState> = _state.asStateFlow()
    private var lastUpcomingAt = 0L
    private var lastPastAt = 0L

    init {
        viewModelScope.launch {
            while (isActive) {
                refresh(
                    silent = _state.value.live.isNotEmpty() || _state.value.past.isNotEmpty(),
                    includeUpcoming = true,
                    includePast = true,
                )
                delay(30_000)
            }
        }
    }

    fun refresh(
        silent: Boolean = false,
        includeUpcoming: Boolean = true,
        includePast: Boolean = true,
    ) {
        viewModelScope.launch {
            idleDataPrefetcher.trackBusy(true)
            try {
                if (!silent) _state.update { it.copy(loading = true, error = null) }
                val now = System.currentTimeMillis()
                val liveResult = matchRepository.getLiveGames()
                val forceLists = !silent
                val pastResult = if (includePast && (forceLists || now - lastPastAt > 60_000L)) {
                    matchRepository.getRecentProMatches().also {
                        if (it.isSuccess) lastPastAt = now
                    }
                } else {
                    Result.success(_state.value.past)
                }
                val upcomingResult = if (includeUpcoming && (forceLists || now - lastUpcomingAt > 120_000L)) {
                    matchRepository.getUpcomingProMatches().also {
                        if (it.isSuccess) lastUpcomingAt = now
                    }
                } else {
                    Result.success(_state.value.upcoming)
                }
                val live = liveResult.getOrDefault(_state.value.live)
                val past = pastResult.getOrDefault(_state.value.past)
                val upcoming = upcomingResult.getOrDefault(_state.value.upcoming)
                val error = liveResult.exceptionOrNull()
                    ?: pastResult.exceptionOrNull()?.takeIf { live.isEmpty() && past.isEmpty() }
                _state.update {
                    it.copy(
                        loading = false,
                        live = live,
                        past = past,
                        upcoming = upcoming,
                        error = error,
                    )
                }
            } finally {
                idleDataPrefetcher.trackBusy(false)
            }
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
    val tabs = MatchesTab.entries
    val defaultLiveIndex = MatchesTab.LIVE.ordinal
    var tab by rememberSaveable { mutableIntStateOf(defaultLiveIndex) }
    var visualTab by rememberSaveable { mutableIntStateOf(defaultLiveIndex) }
    var pullRefreshing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { viewModel.refresh() }
    LaunchedEffect(state.loading) {
        if (!state.loading) pullRefreshing = false
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TabRow(
            selectedTabIndex = visualTab.coerceIn(0, tabs.lastIndex),
            containerColor = Color.Transparent,
            contentColor = DotaGold,
            indicator = { positions ->
                val i = visualTab.coerceIn(0, positions.lastIndex)
                if (i in positions.indices) {
                    TabRowDefaults.SecondaryIndicator(
                        modifier = Modifier.tabIndicatorOffset(positions[i]),
                        color = DotaGold,
                    )
                }
            },
            divider = {},
        ) {
            tabs.forEachIndexed { i, matchesTab ->
                Tab(
                    selected = visualTab == i,
                    onClick = {
                        visualTab = i
                        tab = i
                    },
                    modifier = Modifier.weight(1f),
                    text = {
                        Text(
                            stringResource(
                                when (matchesTab) {
                                    MatchesTab.LIVE -> R.string.tab_running
                                    MatchesTab.UPCOMING -> R.string.tab_upcoming
                                    MatchesTab.PAST -> R.string.tab_past
                                },
                            ),
                        )
                    },
                    selectedContentColor = DotaGold,
                    unselectedContentColor = DotaMuted,
                )
            }
        }

        DotaPullRefresh(
            refreshing = pullRefreshing || (state.loading && hasAny(state)),
            onRefresh = {
                pullRefreshing = true
                viewModel.refresh()
            },
            modifier = Modifier.weight(1f),
        ) {
            when {
                state.loading && !hasAny(state) -> LoadingBox()
                state.error != null && !hasAny(state) ->
                    ErrorBox(state.error) { viewModel.refresh() }
                else -> SwipeableTabs(
                    pageCount = tabs.size,
                    selectedPage = tab,
                    onPageChange = { tab = it },
                    onVisualPageChange = { visualTab = it },
                    modifier = Modifier.fillMaxSize(),
                ) { page ->
                    when (tabs[page]) {
                        MatchesTab.PAST -> SummaryMatchesList(
                            matches = state.past,
                            onOpenMatch = onOpenMatch,
                            onOpenTeam = onOpenTeam,
                        )
                        MatchesTab.LIVE -> LiveGamesList(
                            games = state.live,
                            onOpenMatch = onOpenMatch,
                            onOpenTeam = onOpenTeam,
                        )
                        MatchesTab.UPCOMING -> SummaryMatchesList(
                            matches = state.upcoming,
                            onOpenMatch = onOpenMatch,
                            onOpenTeam = onOpenTeam,
                        )
                    }
                }
            }
        }
    }
}

private fun hasAny(state: MatchesUiState): Boolean =
    state.live.isNotEmpty() || state.upcoming.isNotEmpty() || state.past.isNotEmpty()

@Composable
private fun LiveGamesList(
    games: List<LiveGame>,
    onOpenMatch: (Long?) -> Unit,
    onOpenTeam: (Long) -> Unit,
) {
    if (games.isEmpty()) {
        EmptyBox()
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(games, key = { it.matchId ?: it.hashCode().toLong() }) { game ->
            LiveMatchCard(
                game = game,
                onClick = { onOpenMatch(game.matchId) },
                onOpenTeam = onOpenTeam,
            )
        }
    }
}

@Composable
private fun SummaryMatchesList(
    matches: List<MatchSummary>,
    onOpenMatch: (Long?) -> Unit,
    onOpenTeam: (Long) -> Unit,
) {
    if (matches.isEmpty()) {
        EmptyBox()
        return
    }
    val timeFmt = remember {
        SimpleDateFormat("dd MMM · HH:mm", Locale.getDefault())
    }
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(
            matches,
            key = {
                if (it.matchId > 0) it.matchId
                else listOfNotNull(it.radiantName, it.direName, it.startTime).joinToString().hashCode().toLong()
            },
        ) { match ->
            SummaryMatchCard(
                match = match,
                timeLabel = match.startTime?.let { timeFmt.format(Date(it * 1000)) },
                onClick = { if (match.matchId > 0) onOpenMatch(match.matchId) },
                onOpenTeam = onOpenTeam,
            )
        }
    }
}

@Composable
private fun LiveMatchCard(
    game: LiveGame,
    onClick: () -> Unit,
    onOpenTeam: (Long) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(132.dp)
            .clip(RectangleShape)
            .background(LiveCardBg)
            .border(1.dp, com.dotacompanion.ui.theme.DotaHairline, RectangleShape)
            .clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = game.leagueName?.take(36)
                        ?: stringResource(R.string.live_match_untitled),
                    color = DotaCream,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                game.startedAt?.let { started ->
                    Text(
                        text = formatWallClock(started),
                        color = LiveOrange,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            TeamScoreRow(
                name = game.radiantTeamName ?: stringResource(R.string.radiant),
                logoUrl = game.radiantLogoUrl,
                score = game.seriesRadiantWins ?: game.radiantScore,
                onClick = { game.radiantTeamId?.let(onOpenTeam) },
            )
            Spacer(Modifier.height(8.dp))
            TeamScoreRow(
                name = game.direTeamName ?: stringResource(R.string.dire),
                logoUrl = game.direLogoUrl,
                score = game.seriesDireWins ?: game.direScore,
                onClick = { game.direTeamId?.let(onOpenTeam) },
            )
        }

        Box(
            modifier = Modifier
                .width(44.dp)
                .fillMaxHeight()
                .background(LiveCardSide),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = DotaMuted,
                modifier = Modifier.size(28.dp),
            )
        }
    }
}

@Composable
private fun SummaryMatchCard(
    match: MatchSummary,
    timeLabel: String?,
    onClick: () -> Unit,
    onOpenTeam: (Long) -> Unit,
) {
    val clickable = match.matchId > 0
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RectangleShape)
            .background(LiveCardBg)
            .border(1.dp, com.dotacompanion.ui.theme.DotaHairline, RectangleShape)
            .then(if (clickable) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = match.leagueName?.take(36)
                        ?: stringResource(R.string.live_match_untitled),
                    color = DotaCream,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                when (match.lifecycle) {
                    MatchLifecycle.UPCOMING ->
                        Text(
                            timeLabel ?: stringResource(R.string.tab_upcoming),
                            color = DotaGold,
                            fontSize = 12.sp,
                        )
                    MatchLifecycle.PAST ->
                        Text(
                            timeLabel.orEmpty(),
                            color = DotaMuted,
                            fontSize = 12.sp,
                        )
                    MatchLifecycle.LIVE ->
                        Text("LIVE", color = LiveOrange, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }
            Spacer(Modifier.height(10.dp))
            TeamScoreRow(
                name = match.radiantName ?: stringResource(R.string.radiant),
                logoUrl = match.radiantLogoUrl,
                score = match.seriesRadiantWins ?: match.radiantScore ?: 0,
                onClick = { match.radiantTeamId?.let(onOpenTeam) },
            )
            Spacer(Modifier.height(8.dp))
            TeamScoreRow(
                name = match.direName ?: stringResource(R.string.dire),
                logoUrl = match.direLogoUrl,
                score = match.seriesDireWins ?: match.direScore ?: 0,
                onClick = { match.direTeamId?.let(onOpenTeam) },
            )
        }
    }
}

private fun formatWallClock(epochSec: Long): String {
    val fmt = SimpleDateFormat("dd MMM · HH:mm", Locale.getDefault())
    return fmt.format(Date(epochSec * 1000))
}

@Composable
private fun TeamScoreRow(
    name: String,
    logoUrl: String?,
    score: Int,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val logoModifier = Modifier
            .size(28.dp)
            .clip(RoundedCornerShape(4.dp))
        if (!logoUrl.isNullOrBlank()) {
            ThumbAsyncImage(
                model = logoUrl,
                contentDescription = name,
                modifier = logoModifier,
                size = 28.dp,
                contentScale = ContentScale.Fit,
            )
        } else {
            Box(logoModifier, contentAlignment = Alignment.Center) {
                Text(
                    text = name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?",
                    color = DotaMuted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = name,
            color = Color.White,
            fontWeight = FontWeight.Bold,
            fontSize = 16.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = score.toString(),
            color = Color.White,
            fontWeight = FontWeight.Bold,
            fontSize = 18.sp,
        )
    }
}

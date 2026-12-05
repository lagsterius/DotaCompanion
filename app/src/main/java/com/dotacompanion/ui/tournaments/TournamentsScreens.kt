package com.dotacompanion.ui.tournaments

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dotacompanion.R
import com.dotacompanion.domain.model.BracketMatch
import com.dotacompanion.domain.model.BracketRound
import com.dotacompanion.domain.model.DataSource
import com.dotacompanion.domain.model.MatchLifecycle
import com.dotacompanion.domain.model.MatchSummary
import com.dotacompanion.domain.model.Tournament
import com.dotacompanion.domain.model.TournamentStatus
import com.dotacompanion.ui.components.DotaPanel
import com.dotacompanion.ui.components.DotaPullRefresh
import com.dotacompanion.ui.components.EmptyBox
import com.dotacompanion.ui.components.ErrorBox
import com.dotacompanion.ui.components.LoadingBox
import com.dotacompanion.ui.components.MetaRow
import com.dotacompanion.ui.components.SectionTitle
import com.dotacompanion.ui.components.SourceBadge
import com.dotacompanion.ui.components.SwipeableTabs
import com.dotacompanion.ui.components.ThumbAsyncImage
import com.dotacompanion.ui.components.formatDuration
import com.dotacompanion.ui.theme.DotaCream
import com.dotacompanion.ui.theme.DotaGold
import com.dotacompanion.ui.theme.DotaMuted
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val MatchScheduleFormat = ThreadLocal.withInitial {
    SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault())
}

@Composable
fun TournamentsScreen(
    onOpenTournament: (String) -> Unit,
    viewModel: TournamentsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(1) }
    var visualTab by rememberSaveable { mutableIntStateOf(1) }
    val statuses = listOf(
        TournamentStatus.PAST to R.string.tab_past,
        TournamentStatus.RUNNING to R.string.tab_running,
        TournamentStatus.UPCOMING to R.string.tab_upcoming,
    )
    val indicatorTab = visualTab.coerceIn(0, statuses.lastIndex)

    LaunchedEffect(tab) {
        viewModel.load(statuses[tab].first)
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TabRow(
            selectedTabIndex = indicatorTab,
            containerColor = Color.Transparent,
            contentColor = DotaGold,
            modifier = Modifier.fillMaxWidth(),
            indicator = { tabPositions ->
                TabRowDefaults.SecondaryIndicator(
                    modifier = Modifier.tabIndicatorOffset(tabPositions[indicatorTab]),
                    color = DotaGold,
                )
            },
            divider = {},
        ) {
            statuses.forEachIndexed { index, pair ->
                Tab(
                    selected = indicatorTab == index,
                    onClick = {
                        visualTab = index
                        tab = index
                    },
                    text = { Text(stringResource(pair.second)) },
                    selectedContentColor = DotaGold,
                    unselectedContentColor = DotaMuted,
                )
            }
        }
        SwipeableTabs(
            pageCount = statuses.size,
            selectedPage = tab,
            onPageChange = { tab = it },
            onVisualPageChange = { visualTab = it },
            modifier = Modifier.weight(1f),
        ) { page ->
            val status = statuses[page].first
            val loading = state.loadingByStatus[status] == true
            val error = state.errorByStatus[status]
            val items = state.itemsByStatus[status].orEmpty()
            var pullRefreshing by remember(status) { mutableStateOf(false) }
            LaunchedEffect(loading) {
                if (!loading) pullRefreshing = false
            }
            DotaPullRefresh(
                refreshing = pullRefreshing || (loading && items.isNotEmpty()),
                onRefresh = {
                    pullRefreshing = true
                    viewModel.load(status, force = true)
                },
            ) {
                when {
                    loading && items.isEmpty() -> LoadingBox()
                    error != null && items.isEmpty() ->
                        ErrorBox(error) { viewModel.load(status, force = true) }
                    items.isEmpty() -> EmptyBox()
                    else -> LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(items, key = { it.id }) { item ->
                            TournamentRow(item) { onOpenTournament(item.id) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TournamentRow(item: Tournament, onClick: () -> Unit) {
    DotaPanel(onClick = onClick) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                item.name,
                style = MaterialTheme.typography.titleMedium,
                color = DotaCream,
                modifier = Modifier.weight(1f),
            )
            if (item.source == DataSource.LIQUIPEDIA) {
                SourceBadge(
                    label = stringResource(R.string.source_liquipedia),
                    color = Color(0xFF0E7490),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        if (!item.tier.isNullOrBlank()) {
            Text("Tier ${item.tier}", color = DotaGold, style = MaterialTheme.typography.labelLarge)
        }
        val dates = listOfNotNull(item.startDate, item.endDate).joinToString(" — ")
        if (dates.isNotBlank()) {
            Text(dates, color = DotaMuted, style = MaterialTheme.typography.bodyMedium)
        }
        if (!item.prizePool.isNullOrBlank()) {
            Text(item.prizePool, color = DotaCream, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TournamentDetailScreen(
    onBack: () -> Unit,
    onOpenTeam: (Long) -> Unit,
    onOpenMatch: (Long) -> Unit,
    viewModel: TournamentDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val favorite by viewModel.isFavorite.collectAsStateWithLifecycle()
    var pullRefreshing by remember { mutableStateOf(false) }
    LaunchedEffect(state.loading) {
        if (!state.loading) pullRefreshing = false
    }
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(state.details?.tournament?.name ?: stringResource(R.string.nav_tournaments)) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = DotaCream)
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
        DotaPullRefresh(
            refreshing = pullRefreshing || (state.loading && state.details != null),
            onRefresh = {
                pullRefreshing = true
                viewModel.refresh()
            },
            modifier = Modifier.weight(1f),
        ) {
        when {
            state.loading && state.details == null -> LoadingBox()
            state.error != null && state.details == null ->
                ErrorBox(state.error, onRetry = viewModel::refresh)
            state.details == null -> EmptyBox()
            else -> {
                val d = state.details!!
                val live = remember(d.matches) {
                    d.matches.filter { it.lifecycle == MatchLifecycle.LIVE }
                }
                val upcoming = remember(d.matches) {
                    d.matches.filter { it.lifecycle == MatchLifecycle.UPCOMING }
                }
                val past = remember(d.matches) {
                    d.matches.filter { it.lifecycle == MatchLifecycle.PAST }
                }
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    item {
                        DotaPanel {
                            d.tournament.tier?.let { MetaRow(stringResource(R.string.tier), it) }
                            val dates = listOfNotNull(d.tournament.startDate, d.tournament.endDate)
                                .joinToString(" — ")
                            if (dates.isNotBlank()) MetaRow(stringResource(R.string.dates), dates)
                            d.tournament.prizePool?.let { MetaRow(stringResource(R.string.prize_pool), it) }
                            d.tournament.organizer?.let { MetaRow(stringResource(R.string.organizer), it) }
                            d.tournament.location?.let { MetaRow(stringResource(R.string.location), it) }
                            d.tournament.series?.let { MetaRow(stringResource(R.string.series), it) }
                            d.tournament.format?.let { MetaRow(stringResource(R.string.format), it) }
                            d.bracketNote?.let { Text(it, color = DotaMuted) }
                            if (d.tournament.source == DataSource.LIQUIPEDIA ||
                                !d.tournament.liquipediaUrl.isNullOrBlank()
                            ) {
                                Text(
                                    stringResource(R.string.attribution_liquipedia),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = DotaMuted,
                                )
                            }
                        }
                    }
                    if (d.standings.isNotEmpty()) {
                        item { SectionTitle(stringResource(R.string.standings)) }
                        items(d.standings, contentType = { "standing" }) { row ->
                            DotaPanel {
                                Text("${row.place}. ${row.teamName}", color = DotaCream)
                                row.points?.let { Text(it, color = DotaGold) }
                                row.prize?.let { Text(it, color = DotaGold) }
                            }
                        }
                    }
                    if (d.bracket.isNotEmpty()) {
                        item { SectionTitle(stringResource(R.string.bracket)) }
                        item {
                            TournamentBracketView(
                                rounds = d.bracket,
                                onOpenMatch = onOpenMatch,
                            )
                        }
                    }
                    if (d.teams.isNotEmpty()) {
                        item { SectionTitle(stringResource(R.string.teams)) }
                        items(
                            d.teams,
                            key = { it.id },
                            contentType = { "team" },
                        ) { team ->
                            DotaPanel(onClick = { if (team.id != 0L) onOpenTeam(team.id) }) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    ThumbAsyncImage(
                                        model = team.logoUrl,
                                        contentDescription = team.name,
                                        modifier = Modifier.clip(RoundedCornerShape(4.dp)),
                                        size = 40.dp,
                                        contentScale = ContentScale.Fit,
                                    )
                                    Column(Modifier.padding(start = 12.dp)) {
                                        Text(team.name, color = DotaCream, style = MaterialTheme.typography.titleMedium)
                                        team.tag?.let { Text(it, color = DotaMuted) }
                                    }
                                }
                            }
                        }
                    }
                    if (live.isNotEmpty()) {
                        item { SectionTitle(stringResource(R.string.matches_live)) }
                        items(
                            live,
                            key = { "live-${it.matchId}-${it.radiantName}" },
                            contentType = { "match" },
                        ) { match ->
                            TournamentMatchRow(match, onOpenMatch)
                        }
                    }
                    if (upcoming.isNotEmpty()) {
                        item { SectionTitle(stringResource(R.string.matches_upcoming)) }
                        items(
                            upcoming,
                            key = { "up-${it.matchId}-${it.radiantName}-${it.startTime}" },
                            contentType = { "match" },
                        ) { match ->
                            TournamentMatchRow(match, onOpenMatch)
                        }
                    }
                    if (past.isNotEmpty()) {
                        item { SectionTitle(stringResource(R.string.matches_past)) }
                        items(
                            past,
                            key = { "past-${it.matchId}-${it.startTime}" },
                            contentType = { "match" },
                        ) { match ->
                            TournamentMatchRow(match, onOpenMatch)
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun TournamentMatchRow(
    match: MatchSummary,
    onOpenMatch: (Long) -> Unit,
) {
    val radiant = match.radiantName ?: stringResource(R.string.radiant)
    val dire = match.direName ?: stringResource(R.string.dire)
    val radiantLogo = match.radiantLogoUrl
        ?: com.dotacompanion.data.opendota.teamLogoUrl(match.radiantTeamId, null)
    val direLogo = match.direLogoUrl
        ?: com.dotacompanion.data.opendota.teamLogoUrl(match.direTeamId, null)
    DotaPanel(
        onClick = { if (match.matchId > 0) onOpenMatch(match.matchId) },
    ) {
        when (match.lifecycle) {
            MatchLifecycle.LIVE -> {
                Text("LIVE", color = DotaGold, style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(8.dp))
            }
            MatchLifecycle.UPCOMING -> {
                Text(
                    formatMatchSchedule(match.startTime),
                    color = DotaMuted,
                    style = MaterialTheme.typography.labelLarge,
                )
                Spacer(Modifier.height(8.dp))
            }
            MatchLifecycle.PAST -> Unit
        }
        com.dotacompanion.ui.components.MatchTeamScoreLine(
            name = radiant,
            logoUrl = radiantLogo,
            score = match.radiantScore,
            highlight = match.lifecycle == MatchLifecycle.PAST && match.radiantWin == true,
        )
        Spacer(Modifier.height(6.dp))
        com.dotacompanion.ui.components.MatchTeamScoreLine(
            name = dire,
            logoUrl = direLogo,
            score = match.direScore,
            highlight = match.lifecycle == MatchLifecycle.PAST && match.radiantWin == false,
        )
        when (match.lifecycle) {
            MatchLifecycle.LIVE -> {
                Spacer(Modifier.height(6.dp))
                Text(
                    formatDuration(match.duration),
                    color = DotaMuted,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            MatchLifecycle.PAST -> {
                Spacer(Modifier.height(6.dp))
                Text(
                    buildString {
                        match.duration?.let { append(formatDuration(it)) }
                        match.startTime?.let { ts ->
                            if (isNotEmpty()) append("  ·  ")
                            append(formatMatchSchedule(ts))
                        }
                    },
                    color = DotaMuted,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            MatchLifecycle.UPCOMING -> Unit
        }
    }
}

private fun formatMatchSchedule(epochSec: Long?): String {
    if (epochSec == null || epochSec <= 0L) return "TBD"
    return MatchScheduleFormat.get()!!.format(Date(epochSec * 1000))
}

@Composable
private fun TournamentBracketView(
    rounds: List<BracketRound>,
    onOpenMatch: (Long) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        rounds.forEach { round ->
            Column(
                modifier = Modifier.width(168.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    round.name,
                    color = DotaGold,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                round.matches.forEach { match ->
                    BracketMatchCard(match = match, onOpenMatch = onOpenMatch)
                }
            }
        }
    }
}

@Composable
private fun BracketMatchCard(
    match: BracketMatch,
    onOpenMatch: (Long) -> Unit,
) {
    val tbd = stringResource(R.string.tbd)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RectangleShape)
            .background(Color(0xFF1A191C))
            .border(1.dp, com.dotacompanion.ui.theme.DotaHairline, RectangleShape)
            .then(
                if (match.matchId != null && match.matchId > 0) {
                    Modifier.clickable { onOpenMatch(match.matchId) }
                } else {
                    Modifier
                },
            )
            .padding(10.dp),
    ) {
        BracketTeamLine(
            name = match.team1Name ?: tbd,
            score = match.team1Score,
            won = match.winner == 1,
        )
        Spacer(Modifier.height(6.dp))
        BracketTeamLine(
            name = match.team2Name ?: tbd,
            score = match.team2Score,
            won = match.winner == 2,
        )
    }
}

@Composable
private fun BracketTeamLine(name: String, score: Int?, won: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = name,
            color = if (won) DotaGold else DotaCream,
            fontWeight = if (won) FontWeight.Bold else FontWeight.Normal,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = score?.toString() ?: "—",
            color = if (won) DotaGold else DotaMuted,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp,
        )
    }
}

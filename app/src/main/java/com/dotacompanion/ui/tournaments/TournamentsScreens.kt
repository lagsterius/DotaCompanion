package com.dotacompanion.ui.tournaments

import androidx.compose.foundation.background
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.dotacompanion.R
import com.dotacompanion.domain.model.BracketMatch
import com.dotacompanion.domain.model.BracketRound
import com.dotacompanion.domain.model.DataSource
import com.dotacompanion.domain.model.MatchLifecycle
import com.dotacompanion.domain.model.MatchSummary
import com.dotacompanion.domain.model.Tournament
import com.dotacompanion.domain.model.TournamentStatus
import com.dotacompanion.ui.components.DotaPanel
import com.dotacompanion.ui.components.EmptyBox
import com.dotacompanion.ui.components.ErrorBox
import com.dotacompanion.ui.components.LoadingBox
import com.dotacompanion.ui.components.MetaRow
import com.dotacompanion.ui.components.SectionTitle
import com.dotacompanion.ui.components.SourceBadge
import com.dotacompanion.ui.components.SwipeableTabs
import com.dotacompanion.ui.components.formatDuration
import com.dotacompanion.ui.theme.DotaCream
import com.dotacompanion.ui.theme.DotaGold
import com.dotacompanion.ui.theme.DotaMuted
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun TournamentsScreen(
    onOpenTournament: (String) -> Unit,
    viewModel: TournamentsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(1) }
    val statuses = listOf(
        TournamentStatus.PAST to R.string.tab_past,
        TournamentStatus.RUNNING to R.string.tab_running,
        TournamentStatus.UPCOMING to R.string.tab_upcoming,
    )

    LaunchedEffect(tab) {
        viewModel.load(statuses[tab].first)
    }

    Column(Modifier.fillMaxSize()) {
        TabRow(
            selectedTabIndex = tab,
            containerColor = Color.Transparent,
            contentColor = DotaGold,
            modifier = Modifier.fillMaxWidth(),
            indicator = { tabPositions ->
                TabRowDefaults.SecondaryIndicator(
                    modifier = Modifier.tabIndicatorOffset(tabPositions[tab]),
                    color = DotaGold,
                )
            },
            divider = {},
        ) {
            statuses.forEachIndexed { index, pair ->
                Tab(
                    selected = tab == index,
                    onClick = { tab = index },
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
            modifier = Modifier.weight(1f),
        ) { page ->
            val status = statuses[page].first
            val loading = state.loadingByStatus[status] == true
            val error = state.errorByStatus[status]
            val items = state.itemsByStatus[status].orEmpty()
            when {
                loading && items.isEmpty() -> LoadingBox()
                error != null && items.isEmpty() -> ErrorBox(error) { viewModel.load(status, force = true) }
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
            SourceBadge(
                label = stringResource(
                    if (item.source == DataSource.LIQUIPEDIA) R.string.source_liquipedia
                    else R.string.source_opendota,
                ),
                color = if (item.source == DataSource.LIQUIPEDIA) Color(0xFF0E7490) else Color(0xFF7C2D12),
            )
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
                        items(d.standings) { row ->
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
                        items(d.teams) { team ->
                            DotaPanel(onClick = { if (team.id != 0L) onOpenTeam(team.id) }) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    AsyncImage(
                                        model = team.logoUrl,
                                        contentDescription = team.name,
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(RoundedCornerShape(4.dp)),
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
                    val live = d.matches.filter { it.lifecycle == MatchLifecycle.LIVE }
                    val upcoming = d.matches.filter { it.lifecycle == MatchLifecycle.UPCOMING }
                    val past = d.matches.filter { it.lifecycle == MatchLifecycle.PAST }
                    if (live.isNotEmpty()) {
                        item { SectionTitle(stringResource(R.string.matches_live)) }
                        items(live, key = { "live-${it.matchId}-${it.radiantName}" }) { match ->
                            TournamentMatchRow(match, onOpenMatch)
                        }
                    }
                    if (upcoming.isNotEmpty()) {
                        item { SectionTitle(stringResource(R.string.matches_upcoming)) }
                        items(upcoming, key = { "up-${it.matchId}-${it.radiantName}-${it.startTime}" }) { match ->
                            TournamentMatchRow(match, onOpenMatch)
                        }
                    }
                    if (past.isNotEmpty()) {
                        item { SectionTitle(stringResource(R.string.matches_past)) }
                        items(past, key = { "past-${it.matchId}-${it.startTime}" }) { match ->
                            TournamentMatchRow(match, onOpenMatch)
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
    DotaPanel(
        onClick = { if (match.matchId > 0) onOpenMatch(match.matchId) },
    ) {
        Text(
            text = "$radiant  vs  $dire",
            color = DotaCream,
            style = MaterialTheme.typography.titleMedium,
        )
        when (match.lifecycle) {
            MatchLifecycle.LIVE -> {
                Text(
                    text = "${match.radiantScore ?: 0} : ${match.direScore ?: 0}  ·  LIVE  ·  ${formatDuration(match.duration)}",
                    color = DotaGold,
                )
            }
            MatchLifecycle.UPCOMING -> {
                Text(
                    text = formatMatchSchedule(match.startTime),
                    color = DotaMuted,
                )
            }
            MatchLifecycle.PAST -> {
                val score = "${match.radiantScore ?: "-"} : ${match.direScore ?: "-"}"
                val winner = when (match.radiantWin) {
                    true -> radiant
                    false -> dire
                    null -> null
                }
                Text(
                    text = buildString {
                        append(score)
                        match.duration?.let { append("  ·  "); append(formatDuration(it)) }
                        winner?.let { append("  ·  "); append(it) }
                    },
                    color = DotaMuted,
                )
            }
        }
    }
}

private fun formatMatchSchedule(epochSec: Long?): String {
    if (epochSec == null || epochSec <= 0L) return "TBD"
    val fmt = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault())
    return fmt.format(Date(epochSec * 1000))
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
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF1E1E22))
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

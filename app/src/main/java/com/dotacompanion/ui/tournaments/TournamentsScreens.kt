package com.dotacompanion.ui.tournaments

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dotacompanion.R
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
    val statuses = remember(state.usingLiquipedia) {
        buildList {
            add(TournamentStatus.PAST to R.string.tab_past)
            add(TournamentStatus.RUNNING to R.string.tab_running)
            if (state.usingLiquipedia) {
                add(TournamentStatus.UPCOMING to R.string.tab_upcoming)
            }
        }
    }
    val safeTab = tab.coerceIn(0, statuses.lastIndex)
    val indicatorTab = visualTab.coerceIn(0, statuses.lastIndex)

    LaunchedEffect(safeTab, statuses) {
        viewModel.load(statuses[safeTab].first)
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
            selectedPage = safeTab,
            onPageChange = { tab = it },
            onVisualPageChange = { visualTab = it },
            modifier = Modifier.weight(1f),
        ) { page ->
            val status = statuses[page.coerceIn(0, statuses.lastIndex)].first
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
    val details = state.details
    var scoresVisible by rememberSaveable(details?.tournament?.id) {
        mutableStateOf(false)
    }
    LaunchedEffect(state.loading) {
        if (!state.loading) pullRefreshing = false
    }
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Text(
                    details?.tournament?.name ?: stringResource(R.string.nav_tournaments),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = DotaCream)
                }
            },
            actions = {
                IconButton(onClick = { scoresVisible = !scoresVisible }) {
                    Icon(
                        imageVector = if (scoresVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = stringResource(
                            if (scoresVisible) R.string.hide_scores else R.string.show_scores,
                        ),
                        tint = DotaGold,
                    )
                }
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
            refreshing = pullRefreshing || (state.loading && details != null),
            onRefresh = {
                pullRefreshing = true
                viewModel.refresh()
            },
            modifier = Modifier.weight(1f),
        ) {
            when {
                state.loading && details == null -> LoadingBox()
                state.error != null && details == null ->
                    ErrorBox(state.error, onRetry = viewModel::refresh)
                details == null -> EmptyBox()
                else -> TournamentDetailContent(
                    d = details,
                    scoresVisible = scoresVisible,
                    onOpenTeam = onOpenTeam,
                    onOpenMatch = onOpenMatch,
                )
            }
        }
    }
}

@Composable
private fun TournamentDetailContent(
    d: com.dotacompanion.domain.model.TournamentDetails,
    scoresVisible: Boolean,
    onOpenTeam: (Long) -> Unit,
    onOpenMatch: (Long) -> Unit,
) {
    val showGroup = d.standings.isNotEmpty()
    val showPlayoff = d.bracket.isNotEmpty()
    var detailTab by rememberSaveable(d.tournament.id) { mutableIntStateOf(0) }
    var visualDetailTab by rememberSaveable(d.tournament.id) { mutableIntStateOf(0) }
    var stageOrdinal by rememberSaveable(d.tournament.id) {
        mutableIntStateOf(
            when {
                showPlayoff && !showGroup -> TournamentStageTab.PLAYOFF.ordinal
                else -> TournamentStageTab.GROUP.ordinal
            },
        )
    }
    val stageTab = TournamentStageTab.entries.getOrElse(stageOrdinal) { TournamentStageTab.GROUP }
    var revealedMatchIds by remember(d.tournament.id) { mutableStateOf(emptySet<String>()) }
    val toggleMatchSpoiler: (String) -> Unit = { id ->
        revealedMatchIds = if (id in revealedMatchIds) revealedMatchIds - id else revealedMatchIds + id
    }
    val live = remember(d.matches) { d.matches.filter { it.lifecycle == MatchLifecycle.LIVE } }
    val upcoming = remember(d.matches) { d.matches.filter { it.lifecycle == MatchLifecycle.UPCOMING } }
    val past = remember(d.matches) { d.matches.filter { it.lifecycle == MatchLifecycle.PAST } }
    val standingByTeamId = remember(d.standings) {
        d.standings.mapNotNull { row ->
            row.teamId?.toLongOrNull()?.let { it to row }
        }.toMap()
    }
    val tabLabels = listOf(
        R.string.bracket,
        R.string.matches,
        R.string.teams,
    )
    val safeTab = detailTab.coerceIn(0, tabLabels.lastIndex)
    val indicatorTab = visualDetailTab.coerceIn(0, tabLabels.lastIndex)

    Column(Modifier.fillMaxSize()) {
        TournamentSummaryHeader(d = d, scoresVisible = scoresVisible)
        TabRow(
            selectedTabIndex = indicatorTab,
            containerColor = Color.Transparent,
            contentColor = DotaGold,
            modifier = Modifier.fillMaxWidth(),
            indicator = { positions ->
                if (indicatorTab in positions.indices) {
                    TabRowDefaults.SecondaryIndicator(
                        modifier = Modifier.tabIndicatorOffset(positions[indicatorTab]),
                        color = DotaGold,
                    )
                }
            },
            divider = {},
        ) {
            tabLabels.forEachIndexed { index, labelRes ->
                val countSuffix = when (index) {
                    1 -> if (scoresVisible) d.matches.size.takeIf { it > 0 }?.let { " ($it)" }.orEmpty() else ""
                    2 -> d.teams.size.takeIf { it > 0 }?.let { " ($it)" }.orEmpty()
                    else -> ""
                }
                Tab(
                    selected = indicatorTab == index,
                    onClick = {
                        visualDetailTab = index
                        detailTab = index
                    },
                    text = { Text("${stringResource(labelRes)}$countSuffix", maxLines = 1) },
                    selectedContentColor = DotaGold,
                    unselectedContentColor = DotaMuted,
                )
            }
        }
        SwipeableTabs(
            pageCount = tabLabels.size,
            selectedPage = safeTab,
            onPageChange = { detailTab = it },
            onVisualPageChange = { visualDetailTab = it },
            modifier = Modifier.weight(1f),
        ) { page ->
            when (page) {
                0 -> LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    val hasMeta = !d.tournament.organizer.isNullOrBlank() ||
                        !d.tournament.location.isNullOrBlank() ||
                        !d.tournament.series.isNullOrBlank() ||
                        !d.tournament.description.isNullOrBlank() ||
                        !d.bracketNote.isNullOrBlank()
                    if (hasMeta) {
                        item {
                            DotaPanel {
                                d.tournament.organizer?.let { MetaRow(stringResource(R.string.organizer), it) }
                                d.tournament.location?.let { MetaRow(stringResource(R.string.location), it) }
                                d.tournament.series?.let { MetaRow(stringResource(R.string.series), it) }
                                d.tournament.description?.takeIf { it.isNotBlank() }?.let {
                                    Spacer(Modifier.height(4.dp))
                                    Text(it, color = DotaMuted, style = MaterialTheme.typography.bodyMedium)
                                }
                                d.bracketNote?.let { Text(it, color = DotaMuted) }
                            }
                        }
                    }
                    if (!showGroup && !showPlayoff) {
                        item { EmptyBox() }
                    } else {
                        if (showGroup && showPlayoff) {
                            item {
                                TournamentStageTabs(
                                    selected = stageTab,
                                    showGroup = showGroup,
                                    showPlayoff = showPlayoff,
                                    onSelect = { stageOrdinal = it.ordinal },
                                )
                            }
                        }
                        if (showGroup && (stageTab == TournamentStageTab.GROUP || !showPlayoff)) {
                            item {
                                SectionTitle(stringResource(R.string.tournament_stage_group))
                            }
                            item {
                                GroupStageTable(
                                    standings = d.standings,
                                    scoresVisible = scoresVisible,
                                    onOpenTeam = onOpenTeam,
                                )
                            }
                        }
                        if (showPlayoff && (stageTab == TournamentStageTab.PLAYOFF || !showGroup)) {
                            item {
                                SectionTitle(
                                    stringResource(
                                        if (showGroup) R.string.tournament_stage_playoff else R.string.tournament_bracket_title,
                                    ),
                                )
                            }
                            item {
                                PlayoffBracketBoard(
                                    rounds = d.bracket,
                                    scoresVisible = scoresVisible,
                                    revealedMatchIds = revealedMatchIds,
                                    onToggleMatchSpoiler = toggleMatchSpoiler,
                                    onOpenMatch = onOpenMatch,
                                )
                            }
                        }
                    }
                }
                1 -> if (d.matches.isEmpty()) {
                    EmptyBox()
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        if (live.isNotEmpty()) {
                            item { SectionTitle(stringResource(R.string.matches_live)) }
                            items(
                                live,
                                key = { "live-${it.matchId}-${it.radiantName}" },
                                contentType = { "match" },
                            ) { match ->
                                val mKey = "m-${match.matchId}"
                                TournamentMatchRow(
                                    match = match,
                                    scoresVisible = scoresVisible || mKey in revealedMatchIds,
                                    showSpoilerToggle = !scoresVisible,
                                    onToggleSpoiler = { toggleMatchSpoiler(mKey) },
                                    onOpenMatch = onOpenMatch,
                                )
                            }
                        }
                        if (upcoming.isNotEmpty()) {
                            item { SectionTitle(stringResource(R.string.matches_upcoming)) }
                            items(
                                upcoming,
                                key = { "up-${it.matchId}-${it.radiantName}-${it.startTime}" },
                                contentType = { "match" },
                            ) { match ->
                                TournamentMatchRow(
                                    match = match,
                                    scoresVisible = false,
                                    showSpoilerToggle = false,
                                    onToggleSpoiler = {},
                                    onOpenMatch = onOpenMatch,
                                )
                            }
                        }
                        if (past.isNotEmpty()) {
                            item { SectionTitle(stringResource(R.string.matches_past)) }
                            items(
                                past,
                                key = { "past-${it.matchId}-${it.startTime}" },
                                contentType = { "match" },
                            ) { match ->
                                val mKey = "m-${match.matchId}"
                                TournamentMatchRow(
                                    match = match,
                                    scoresVisible = scoresVisible || mKey in revealedMatchIds,
                                    showSpoilerToggle = !scoresVisible,
                                    onToggleSpoiler = { toggleMatchSpoiler(mKey) },
                                    onOpenMatch = onOpenMatch,
                                )
                            }
                        }
                    }
                }
                else -> if (d.teams.isEmpty()) {
                    EmptyBox()
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(
                            d.teams,
                            key = { it.id },
                            contentType = { "team" },
                        ) { team ->
                            val standing = standingByTeamId[team.id]
                            DotaPanel(onClick = { if (team.id != 0L) onOpenTeam(team.id) }) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    ThumbAsyncImage(
                                        model = team.logoUrl,
                                        contentDescription = team.name,
                                        modifier = Modifier.clip(RoundedCornerShape(4.dp)),
                                        size = 40.dp,
                                        contentScale = ContentScale.Fit,
                                    )
                                    Column(
                                        Modifier
                                            .weight(1f)
                                            .padding(start = 12.dp),
                                    ) {
                                        Text(
                                            team.name,
                                            color = DotaCream,
                                            style = MaterialTheme.typography.titleMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        team.tag?.takeIf { it.isNotBlank() }?.let {
                                            Text(it, color = DotaMuted, style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                    if (standing != null && scoresVisible) {
                                        Text(
                                            "${standing.wins ?: 0}–${standing.losses ?: 0}",
                                            color = DotaGold,
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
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

@Composable
private fun TournamentSummaryHeader(
    d: com.dotacompanion.domain.model.TournamentDetails,
    scoresVisible: Boolean,
) {
    val statusLabel = when (d.tournament.status) {
        TournamentStatus.RUNNING -> stringResource(R.string.tournament_status_running)
        TournamentStatus.UPCOMING -> stringResource(R.string.tournament_status_upcoming)
        TournamentStatus.PAST, TournamentStatus.UNKNOWN -> stringResource(R.string.tournament_status_past)
    }
    val isLive = d.tournament.status == TournamentStatus.RUNNING
    val dates = listOfNotNull(d.tournament.startDate, d.tournament.endDate).distinct().joinToString(" — ")
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(if (isLive) DotaGold.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f))
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text(
                    statusLabel,
                    color = if (isLive) DotaGold else DotaMuted,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                )
            }
            if (dates.isNotBlank()) {
                Text(dates, color = DotaMuted, style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
            d.tournament.prizePool?.takeIf { it.isNotBlank() }?.let { prize ->
                Text("· $prize", color = DotaGold, style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
        }
        val subtitle = buildList {
            d.tournament.tier?.takeIf { it.isNotBlank() }?.let { add("${stringResource(R.string.tier)}: $it") }
            if (d.teams.isNotEmpty()) add("${stringResource(R.string.teams)}: ${d.teams.size}")
            if (scoresVisible && d.matches.isNotEmpty()) add("${stringResource(R.string.matches)}: ${d.matches.size}")
        }.joinToString("  ·  ")
        if (subtitle.isNotBlank()) {
            Text(
                subtitle,
                color = DotaMuted,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun TournamentMatchRow(
    match: MatchSummary,
    scoresVisible: Boolean,
    showSpoilerToggle: Boolean = false,
    onToggleSpoiler: () -> Unit = {},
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
        if (match.lifecycle == MatchLifecycle.LIVE || match.lifecycle == MatchLifecycle.UPCOMING || showSpoilerToggle) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when (match.lifecycle) {
                    MatchLifecycle.LIVE -> {
                        Text("LIVE", color = DotaGold, style = MaterialTheme.typography.labelLarge)
                    }
                    MatchLifecycle.UPCOMING -> {
                        Text(
                            formatMatchSchedule(match.startTime),
                            color = DotaMuted,
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                    MatchLifecycle.PAST -> {
                        val isSeries = match.seriesRadiantWins != null && match.seriesDireWins != null
                        Text(
                            buildString {
                                if (!isSeries) {
                                    match.duration?.let { append(formatDuration(it)) }
                                }
                                match.startTime?.let { ts ->
                                    if (isNotEmpty()) append("  ·  ")
                                    append(formatMatchSchedule(ts))
                                }
                            },
                            color = DotaMuted,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                if (showSpoilerToggle) {
                    Icon(
                        imageVector = if (scoresVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = stringResource(
                            if (scoresVisible) R.string.hide_scores else R.string.show_scores,
                        ),
                        tint = DotaGold.copy(alpha = if (scoresVisible) 0.9f else 0.7f),
                        modifier = Modifier
                            .size(18.dp)
                            .clickable(onClick = onToggleSpoiler),
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
        }
        com.dotacompanion.ui.components.MatchTeamScoreLine(
            name = radiant,
            logoUrl = radiantLogo,
            score = if (scoresVisible) match.radiantScore else null,
            highlight = scoresVisible && match.lifecycle == MatchLifecycle.PAST && match.radiantWin == true,
        )
        Spacer(Modifier.height(6.dp))
        com.dotacompanion.ui.components.MatchTeamScoreLine(
            name = dire,
            logoUrl = direLogo,
            score = if (scoresVisible) match.direScore else null,
            highlight = scoresVisible && match.lifecycle == MatchLifecycle.PAST && match.radiantWin == false,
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
                if (!showSpoilerToggle) {
                    val isSeries = match.seriesRadiantWins != null && match.seriesDireWins != null
                    Spacer(Modifier.height(6.dp))
                    Text(
                        buildString {
                            if (!isSeries) {
                                match.duration?.let { append(formatDuration(it)) }
                            }
                            match.startTime?.let { ts ->
                                if (isNotEmpty()) append("  ·  ")
                                append(formatMatchSchedule(ts))
                            }
                        },
                        color = DotaMuted,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            MatchLifecycle.UPCOMING -> Unit
        }
    }
}

private fun formatMatchSchedule(epochSec: Long?): String {
    if (epochSec == null || epochSec <= 0L) return "TBD"
    return MatchScheduleFormat.get()!!.format(Date(epochSec * 1000))
}

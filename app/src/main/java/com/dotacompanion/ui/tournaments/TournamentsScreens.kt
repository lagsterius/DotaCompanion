package com.dotacompanion.ui.tournaments

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.dotacompanion.R
import com.dotacompanion.domain.model.DataSource
import com.dotacompanion.domain.model.Tournament
import com.dotacompanion.domain.model.TournamentStatus
import com.dotacompanion.ui.components.DotaPanel
import com.dotacompanion.ui.components.EmptyBox
import com.dotacompanion.ui.components.ErrorBox
import com.dotacompanion.ui.components.LoadingBox
import com.dotacompanion.ui.components.MetaRow
import com.dotacompanion.ui.components.SectionTitle
import com.dotacompanion.ui.components.SourceBadge
import com.dotacompanion.ui.theme.DotaCream
import com.dotacompanion.ui.theme.DotaGold
import com.dotacompanion.ui.theme.DotaMuted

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
        Text(
            text = stringResource(R.string.nav_tournaments),
            style = MaterialTheme.typography.headlineMedium,
            color = DotaGold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )
        if (!state.usingLiquipedia) {
            Text(
                text = stringResource(R.string.using_opendota_fallback),
                style = MaterialTheme.typography.bodyMedium,
                color = DotaMuted,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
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
        when {
            state.loading -> LoadingBox()
            state.error != null -> ErrorBox(state.error) { viewModel.load(statuses[tab].first) }
            state.items.isEmpty() -> EmptyBox()
            else -> LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(state.items, key = { it.id }) { item ->
                    TournamentRow(item) { onOpenTournament(item.id) }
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
                label = if (item.source == DataSource.LIQUIPEDIA) "LP" else "OD",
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
                            d.tournament.format?.let { MetaRow(stringResource(R.string.format), it) }
                            d.bracketNote?.let { Text(it, color = DotaMuted) }
                            Text(
                                stringResource(R.string.attribution_liquipedia),
                                style = MaterialTheme.typography.bodyMedium,
                                color = DotaMuted,
                            )
                        }
                    }
                    if (d.standings.isNotEmpty()) {
                        item { SectionTitle(stringResource(R.string.standings)) }
                        items(d.standings) { row ->
                            DotaPanel {
                                Text("${row.place}. ${row.teamName}", color = DotaCream)
                                row.prize?.let { Text(it, color = DotaGold) }
                            }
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
                    if (d.matches.isNotEmpty()) {
                        item { SectionTitle(stringResource(R.string.matches)) }
                        items(d.matches) { match ->
                            DotaPanel(onClick = {
                                if (match.matchId > 0) onOpenMatch(match.matchId)
                            }) {
                                Text(
                                    "${match.radiantName ?: "Radiant"} ${match.radiantScore ?: "-"} : ${match.direScore ?: "-"} ${match.direName ?: "Dire"}",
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

package com.dotacompanion.ui.matches

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.NumberFormat
import java.util.Locale
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import com.dotacompanion.R
import com.dotacompanion.domain.model.Hero
import com.dotacompanion.domain.model.MatchDetails
import com.dotacompanion.domain.model.MatchPlayer
import com.dotacompanion.domain.model.MatchSummary
import com.dotacompanion.domain.repository.MatchRepository
import com.dotacompanion.domain.repository.WikiRepository
import com.dotacompanion.ui.components.EmptyBox
import com.dotacompanion.ui.components.ErrorBox
import com.dotacompanion.ui.components.LoadingBox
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
import androidx.compose.foundation.border

private val CardBg = Color(0xFF1E1E22)
private val AccentOrange = Color(0xFFFF6B00)

data class MatchUiState(
    val loading: Boolean = true,
    val details: MatchDetails? = null,
    val seriesGames: List<MatchSummary> = emptyList(),
    val selectedMatchId: Long = 0L,
    val heroesById: Map<Int, Hero> = emptyMap(),
    val error: Throwable? = null,
)

@HiltViewModel
class MatchDetailViewModel @Inject constructor(
    private val matchRepository: MatchRepository,
    private val wikiRepository: WikiRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {
    private val initialMatchId: Long = checkNotNull(savedStateHandle["id"])
    private val _state = MutableStateFlow(MatchUiState(selectedMatchId = initialMatchId))
    val state: StateFlow<MatchUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    fun selectSeriesGame(matchId: Long) {
        if (matchId <= 0L || matchId == _state.value.selectedMatchId) return
        loadMatch(matchId, keepSeries = true)
    }

    fun refresh() {
        loadMatch(_state.value.selectedMatchId.takeIf { it > 0 } ?: initialMatchId, keepSeries = false)
    }

    private fun loadMatch(matchId: Long, keepSeries: Boolean) {
        viewModelScope.launch {
            if (matchId <= 0L) {
                _state.update {
                    it.copy(
                        loading = false,
                        error = com.dotacompanion.data.opendota.MatchUnavailableException(),
                    )
                }
                return@launch
            }
            _state.update {
                it.copy(
                    loading = true,
                    error = null,
                    selectedMatchId = matchId,
                    seriesGames = if (keepSeries) it.seriesGames else emptyList(),
                )
            }
            val heroes = _state.value.heroesById.ifEmpty {
                wikiRepository.getHeroes().getOrDefault(emptyList()).associateBy { it.id }
            }
            matchRepository.getMatch(matchId)
                .onSuccess { d ->
                    val seriesId = d.seriesId
                    val series = when {
                        keepSeries && _state.value.seriesGames.isNotEmpty() -> _state.value.seriesGames
                        seriesId != null && seriesId > 0 -> {
                            val fromApi = matchRepository.getSeriesMatches(seriesId, leagueId = d.leagueId)
                                .getOrDefault(emptyList())
                            mergeSeriesGames(fromApi, d.summary)
                        }
                        else -> emptyList()
                    }
                    _state.update {
                        it.copy(
                            loading = false,
                            details = d,
                            seriesGames = series,
                            heroesById = heroes,
                        )
                    }
                }
                .onFailure { e -> _state.update { it.copy(loading = false, error = e) } }
        }
    }

    private fun mergeSeriesGames(
        fromApi: List<MatchSummary>,
        current: MatchSummary,
    ): List<MatchSummary> {
        val byId = LinkedHashMap<Long, MatchSummary>()
        fromApi.forEach { if (it.matchId > 0) byId[it.matchId] = it }
        if (current.matchId > 0) {
            byId[current.matchId] = byId[current.matchId]?.let { existing ->
                existing.copy(
                    radiantScore = current.radiantScore ?: existing.radiantScore,
                    direScore = current.direScore ?: existing.direScore,
                    radiantWin = current.radiantWin ?: existing.radiantWin,
                    duration = current.duration ?: existing.duration,
                )
            } ?: current
        }
        return byId.values.sortedBy { it.startTime ?: Long.MAX_VALUE }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MatchDetailScreen(
    onBack: () -> Unit,
    onOpenPlayer: (Long) -> Unit,
    onOpenTeam: (Long) -> Unit,
    onOpenHero: (Int) -> Unit,
    viewModel: MatchDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var teamTab by rememberSaveable { mutableIntStateOf(0) }
    var scoresVisible by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(stringResource(R.string.match_stats_title)) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = DotaCream)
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
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (state.seriesGames.size > 1) {
                        item {
                            SeriesGamePicker(
                                games = state.seriesGames,
                                selectedMatchId = state.selectedMatchId,
                                showScores = scoresVisible,
                                onSelect = viewModel::selectSeriesGame,
                            )
                        }
                    }
                    item {
                        MatchScoreCard(
                            details = d,
                            showScores = scoresVisible,
                            onOpenTeam = onOpenTeam,
                        )
                    }
                    if (d.bans.isNotEmpty()) {
                        item {
                            Text(stringResource(R.string.bans), color = DotaMuted, style = MaterialTheme.typography.labelLarge)
                            Spacer(Modifier.height(8.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                itemsIndexed(d.bans) { index, heroId ->
                                    BanHeroChip(
                                        order = index + 1,
                                        hero = state.heroesById[heroId],
                                        onClick = { onOpenHero(heroId) },
                                    )
                                }
                            }
                        }
                    }
                    item {
                        TeamTabs(
                            radiantName = s.radiantName ?: stringResource(R.string.radiant),
                            direName = s.direName ?: stringResource(R.string.dire),
                            selected = teamTab,
                            onSelect = { teamTab = it },
                        )
                    }
                    item {
                        com.dotacompanion.ui.components.SwipeableTabs(
                            pageCount = 2,
                            selectedPage = teamTab,
                            onPageChange = { teamTab = it },
                            modifier = Modifier.height(420.dp),
                        ) { page ->
                            val players = remember(d.players, page) {
                                d.players.filter { if (page == 0) it.isRadiant else !it.isRadiant }
                            }
                            Column(Modifier.fillMaxWidth()) {
                                StatsHeader()
                                players.forEach { p ->
                                    PlayerStatRow(
                                        player = p,
                                        hero = state.heroesById[p.heroId],
                                        onOpenPlayer = onOpenPlayer,
                                        onOpenHero = onOpenHero,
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

@Composable
private fun SeriesGamePicker(
    games: List<MatchSummary>,
    selectedMatchId: Long,
    showScores: Boolean,
    onSelect: (Long) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.series), color = DotaMuted, style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.height(8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(games) { index, game ->
                val selected = game.matchId == selectedMatchId
                val label = buildString {
                    append(stringResource(R.string.series_game, index + 1))
                    if (showScores && game.radiantWin != null) {
                        append(" · ")
                        append("${game.radiantScore ?: 0}:${game.direScore ?: 0}")
                    }
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (selected) AccentOrange.copy(alpha = 0.25f) else CardBg)
                        .border(
                            width = 1.dp,
                            color = if (selected) AccentOrange else Color(0xFF3A3B44),
                            shape = RoundedCornerShape(8.dp),
                        )
                        .clickable(enabled = game.matchId > 0) { onSelect(game.matchId) }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text(
                        label,
                        color = if (selected) DotaCream else DotaMuted,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 13.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun MatchScoreCard(
    details: MatchDetails,
    showScores: Boolean,
    onOpenTeam: (Long) -> Unit,
) {
    val s = details.summary
    val radiantName = s.radiantName ?: stringResource(R.string.radiant)
    val direName = s.direName ?: stringResource(R.string.dire)
    val radiantNw = details.radiantNetWorth ?: 0
    val direNw = details.direNetWorth ?: 0
    val hasNw = (details.radiantNetWorth ?: 0) > 0 || (details.direNetWorth ?: 0) > 0
    val goldLead = radiantNw - direNw

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CardBg)
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            formatDurationRu(s.duration),
            color = DotaMuted,
            fontSize = 13.sp,
        )
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TeamBlock(
                name = radiantName,
                logo = details.radiantLogoUrl,
                gold = if (showScores) details.radiantNetWorth else null,
                modifier = Modifier.weight(1f),
                onClick = { details.radiantTeamId?.let(onOpenTeam) },
            )
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(horizontal = 8.dp),
            ) {
                Text(
                    text = when {
                        !showScores -> "• : •"
                        s.radiantWin == true -> "1 : 0"
                        s.radiantWin == false -> "0 : 1"
                        else -> "—"
                    },
                    color = Color.White,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (showScores) "${s.radiantScore ?: 0}" else "•",
                        color = if (showScores) DotaRadiant else DotaMuted,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(" : ", color = DotaMuted, fontSize = 14.sp)
                    Text(
                        text = if (showScores) "${s.direScore ?: 0}" else "•",
                        color = if (showScores) DotaDire else DotaMuted,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                if (showScores && hasNw && goldLead != 0) {
                    Spacer(Modifier.height(8.dp))
                    val leadTeam = if (goldLead > 0) radiantName else direName
                    val leadColor = if (goldLead > 0) DotaRadiant else DotaDire
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        GoldCoinIcon(size = 14.dp)
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = stringResource(
                                R.string.gold_advantage_value,
                                leadTeam.take(12),
                                formatGold(kotlin.math.abs(goldLead)),
                            ),
                            color = leadColor,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else if (showScores && hasNw) {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        GoldCoinIcon(size = 14.dp)
                        Spacer(Modifier.width(4.dp))
                        Text("0", color = DotaMuted, fontSize = 12.sp)
                    }
                }
            }
            TeamBlock(
                name = direName,
                logo = details.direLogoUrl,
                gold = details.direNetWorth,
                modifier = Modifier.weight(1f),
                alignEnd = true,
                onClick = { details.direTeamId?.let(onOpenTeam) },
            )
        }
        details.leagueName?.let {
            Spacer(Modifier.height(10.dp))
            Text(it, color = DotaGold, fontSize = 13.sp)
        }
    }
}

@Composable
private fun TeamBlock(
    name: String,
    logo: String?,
    gold: Int?,
    modifier: Modifier = Modifier,
    alignEnd: Boolean = false,
    onClick: () -> Unit,
) {
    Column(
        modifier = modifier.clickable(onClick = onClick),
        horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start,
    ) {
        val logoMod = Modifier
            .size(48.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(Color(0xFF121216))
        if (!logo.isNullOrBlank()) {
            AsyncImage(
                model = logo,
                contentDescription = name,
                modifier = logoMod,
                contentScale = ContentScale.Fit,
            )
        } else {
            Box(logoMod, contentAlignment = Alignment.Center) {
                Text(
                    name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?",
                    color = DotaMuted,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            name,
            color = Color.White,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            GoldCoinIcon(size = 12.dp)
            Spacer(Modifier.width(4.dp))
            Text(
                text = gold?.let { formatGold(it) } ?: "—",
                color = DotaGold,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun GoldCoinIcon(size: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val r = this.size.minDimension / 2f
        val center = Offset(this.size.width / 2f, this.size.height / 2f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFFFFE08A), Color(0xFFC9A227), Color(0xFF8A6A12)),
                center = center - Offset(r * 0.25f, r * 0.25f),
                radius = r * 1.4f,
            ),
            radius = r,
            center = center,
        )
        drawCircle(
            color = Color(0xFFFFF3C4),
            radius = r * 0.72f,
            center = center,
            style = Stroke(width = r * 0.14f),
        )
        drawCircle(
            color = Color(0xFF8A6A12).copy(alpha = 0.55f),
            radius = r * 0.28f,
            center = center,
        )
    }
}

@Composable
private fun BanHeroChip(order: Int, hero: Hero?, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick),
    ) {
        AsyncImage(
            model = hero?.img ?: hero?.icon,
            contentDescription = hero?.localizedName,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f)),
        )
        Text(
            "✕",
            color = Color.White,
            modifier = Modifier.align(Alignment.Center),
            fontWeight = FontWeight.Bold,
        )
        Text(
            order.toString(),
            color = Color.White,
            fontSize = 10.sp,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(2.dp)
                .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(2.dp))
                .padding(horizontal = 3.dp),
        )
    }
}

@Composable
private fun TeamTabs(
    radiantName: String,
    direName: String,
    selected: Int,
    onSelect: (Int) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        listOf(radiantName, direName).forEachIndexed { index, name ->
            val active = selected == index
            Text(
                text = stringResource(R.string.players_of, name),
                color = if (active) Color.White else DotaMuted,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(20.dp))
                    .background(if (active) AccentOrange else CardBg)
                    .clickable { onSelect(index) }
                    .padding(vertical = 10.dp, horizontal = 8.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun StatsHeader() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(CardBg)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Text(stringResource(R.string.col_hero), color = DotaMuted, modifier = Modifier.width(54.dp), fontSize = 11.sp)
        Text(stringResource(R.string.col_player), color = DotaMuted, modifier = Modifier.weight(1f), fontSize = 11.sp)
        Text(stringResource(R.string.col_kda), color = DotaMuted, modifier = Modifier.width(64.dp), fontSize = 11.sp, textAlign = TextAlign.Center)
        Text(stringResource(R.string.col_nw), color = DotaMuted, modifier = Modifier.width(56.dp), fontSize = 11.sp, textAlign = TextAlign.End)
        Text(stringResource(R.string.col_lh_dn), color = DotaMuted, modifier = Modifier.width(52.dp), fontSize = 11.sp, textAlign = TextAlign.End)
    }
}

@Composable
private fun PlayerStatRow(
    player: MatchPlayer,
    hero: Hero?,
    onOpenPlayer: (Long) -> Unit,
    onOpenHero: (Int) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(CardBg.copy(alpha = 0.7f))
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(48.dp)
                .height(56.dp)
                .clip(RoundedCornerShape(6.dp))
                .clickable { onOpenHero(player.heroId) },
        ) {
            AsyncImage(
                model = hero?.img,
                contentDescription = hero?.localizedName,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
            Text(
                text = "${player.level ?: "?"}",
                color = Color.White,
                fontSize = 10.sp,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .background(Color.Black.copy(alpha = 0.7f))
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            )
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 8.dp)
                .clickable { player.accountId?.let(onOpenPlayer) },
        ) {
            Text(
                player.name,
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                hero?.localizedName ?: "Hero #${player.heroId}",
                color = DotaMuted,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            "${player.kills}/${player.deaths}/${player.assists}",
            color = DotaCream,
            fontSize = 12.sp,
            modifier = Modifier.width(64.dp),
            textAlign = TextAlign.Center,
        )
        Row(
            modifier = Modifier.width(56.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (player.netWorth != null) {
                GoldCoinIcon(size = 10.dp)
                Spacer(Modifier.width(2.dp))
            }
            Text(
                player.netWorth?.let { formatGold(it) } ?: "—",
                color = DotaGold,
                fontSize = 12.sp,
                textAlign = TextAlign.End,
                maxLines = 1,
            )
        }
        Text(
            "${player.lastHits ?: 0}/${player.denies ?: 0}",
            color = DotaMuted,
            fontSize = 12.sp,
            modifier = Modifier.width(52.dp),
            textAlign = TextAlign.End,
        )
    }
}

private fun formatDurationRu(seconds: Int?): String {
    if (seconds == null) return "—"
    val m = seconds / 60
    val s = seconds % 60
    return "${m}m ${s}s"
}

private fun formatGold(value: Int): String =
    NumberFormat.getIntegerInstance(Locale.getDefault()).format(value)

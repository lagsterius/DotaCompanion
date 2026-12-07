package com.dotacompanion.ui.wiki

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.dotacompanion.R
import com.dotacompanion.domain.model.GameItem
import com.dotacompanion.domain.model.Hero
import com.dotacompanion.domain.model.ItemShopGroup
import com.dotacompanion.domain.model.LeaderboardEntry
import com.dotacompanion.domain.model.LeaderboardRegion
import com.dotacompanion.domain.model.PatchAbilityChange
import com.dotacompanion.domain.model.PatchEntityChange
import com.dotacompanion.domain.model.PatchHeroChange
import com.dotacompanion.domain.model.PatchIndexEntry
import com.dotacompanion.domain.model.PatchNoteLine
import com.dotacompanion.domain.model.PatchNotes
import com.dotacompanion.domain.model.FavoriteType
import com.dotacompanion.domain.model.PlayerSummary
import com.dotacompanion.domain.model.RegionLeaderboard
import com.dotacompanion.domain.model.TeamSummary
import com.dotacompanion.domain.repository.PlayerRepository
import com.dotacompanion.domain.repository.PreferencesRepository
import com.dotacompanion.domain.repository.TeamRepository
import com.dotacompanion.domain.repository.WikiRepository
import com.dotacompanion.ui.components.DotaPanel
import com.dotacompanion.ui.components.DotaPullRefresh
import com.dotacompanion.ui.components.EmptyBox
import com.dotacompanion.ui.components.ErrorBox
import com.dotacompanion.ui.components.LoadingBox
import com.dotacompanion.ui.components.SectionTitle
import com.dotacompanion.ui.components.SwipeableTabs
import com.dotacompanion.ui.components.ThumbAsyncImage
import com.dotacompanion.ui.theme.DotaButtonBorder
import com.dotacompanion.ui.theme.DotaCream
import com.dotacompanion.ui.theme.DotaDire
import com.dotacompanion.ui.theme.DotaGold
import com.dotacompanion.ui.theme.DotaMuted
import com.dotacompanion.ui.theme.DotaPanelElevated
import com.dotacompanion.ui.theme.DotaRadiant
import dagger.hilt.android.lifecycle.HiltViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class WikiSection { PLAYERS, TEAMS, HEROES, ITEMS, PATCHES, RANKINGS }

data class WikiUiState(
    val query: String = "",
    val loadingPlayers: Boolean = false,
    val loadingMorePlayers: Boolean = false,
    val loadingTeams: Boolean = false,
    val loadingHeroes: Boolean = false,
    val loadingItems: Boolean = false,
    val loadingPatches: Boolean = false,
    val loadingRankings: Boolean = false,
    val players: List<PlayerSummary> = emptyList(),
    val playersLimit: Int = 200,
    val playersHasMore: Boolean = false,
    val teams: List<TeamSummary> = emptyList(),
    val heroes: List<Hero> = emptyList(),
    val items: List<GameItem> = emptyList(),
    val patches: List<PatchIndexEntry> = emptyList(),
    val rankingsRegion: LeaderboardRegion = LeaderboardRegion.EUROPE,
    val rankings: RegionLeaderboard? = null,
    val selectedPatch: PatchNotes? = null,
    val loadingPatchDetail: Boolean = false,
    val resolvingPlayerName: String? = null,
    val errorPlayers: Throwable? = null,
    val errorTeams: Throwable? = null,
    val errorHeroes: Throwable? = null,
    val errorItems: Throwable? = null,
    val errorPatches: Throwable? = null,
    val errorRankings: Throwable? = null,
)

@HiltViewModel
class WikiViewModel @Inject constructor(
    private val wikiRepository: WikiRepository,
    private val teamRepository: TeamRepository,
    private val playerRepository: PlayerRepository,
    private val preferencesRepository: PreferencesRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(WikiUiState())
    val state: StateFlow<WikiUiState> = _state.asStateFlow()
    private var searchJob: Job? = null
    private var cachedLeaderboard: RegionLeaderboard? = null

    fun ensureSection(section: WikiSection) {
        when (section) {
            WikiSection.PLAYERS -> loadPlayers()
            WikiSection.TEAMS -> loadTeams()
            WikiSection.HEROES -> loadHeroes()
            WikiSection.ITEMS -> loadItems()
            WikiSection.PATCHES -> loadPatches()
            WikiSection.RANKINGS -> loadRankings()
        }
    }

    fun onQueryChange(value: String, section: WikiSection) {
        _state.update { it.copy(query = value) }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            delay(350)
            when (section) {
                WikiSection.PLAYERS -> searchPlayers(value)
                WikiSection.TEAMS -> searchTeams(value)
                WikiSection.HEROES, WikiSection.ITEMS, WikiSection.PATCHES, WikiSection.RANKINGS -> Unit
            }
        }
    }

    fun loadPlayers(force: Boolean = false) {
        val q = _state.value.query.trim()
        if (q.isNotEmpty()) {
            searchPlayers(q)
            return
        }
        if (!force && (_state.value.players.isNotEmpty() || _state.value.loadingPlayers)) return
        viewModelScope.launch {
            _state.update {
                it.copy(loadingPlayers = true, errorPlayers = null, playersLimit = 200)
            }
            runCatching { buildDefaultPlayers(limit = 200) }
                .onSuccess { (players, hasMore) ->
                    _state.update {
                        it.copy(
                            loadingPlayers = false,
                            players = players,
                            playersHasMore = hasMore,
                            errorPlayers = null,
                        )
                    }
                }
                .onFailure { e ->
                    _state.update { it.copy(loadingPlayers = false, errorPlayers = e) }
                }
        }
    }

    fun loadMorePlayers() {
        if (_state.value.loadingMorePlayers || !_state.value.playersHasMore) return
        if (_state.value.query.isNotBlank()) return
        viewModelScope.launch {
            val nextLimit = _state.value.playersLimit + 100
            _state.update { it.copy(loadingMorePlayers = true) }
            runCatching { buildDefaultPlayers(limit = nextLimit) }
                .onSuccess { (players, hasMore) ->
                    _state.update {
                        it.copy(
                            loadingMorePlayers = false,
                            players = players,
                            playersLimit = nextLimit,
                            playersHasMore = hasMore,
                        )
                    }
                }
                .onFailure {
                    _state.update { it.copy(loadingMorePlayers = false) }
                }
        }
    }

    private suspend fun buildDefaultPlayers(limit: Int): Pair<List<PlayerSummary>, Boolean> {
        val favoriteIds = preferencesRepository.favorites.first()
            .filter { it.type == FavoriteType.PLAYER }
            .mapNotNull { it.id.toLongOrNull() }
            .distinct()
        val resolvedFavorites = coroutineScope {
            favoriteIds.map { accountId ->
                async {
                    val details = playerRepository.getPlayer(accountId).getOrNull()
                    details?.summary?.copy(
                        favorite = true,
                        leaderboardRank = details.leaderboardRank,
                    ) ?: PlayerSummary(
                        accountId = accountId,
                        name = "Player $accountId",
                        favorite = true,
                    )
                }
            }.awaitAll()
        }

        val board = cachedLeaderboard
            ?: wikiRepository.getLeaderboard(LeaderboardRegion.EUROPE).getOrNull()?.also {
                cachedLeaderboard = it
            }
        val entries = board?.entries.orEmpty()
        val slice = entries.take(limit)
        val favoriteNames = resolvedFavorites.map { it.name.lowercase(Locale.US) }.toSet()
        val rankingPlayers = slice.mapNotNull { entry ->
            if (entry.name.lowercase(Locale.US) in favoriteNames) return@mapNotNull null
            val accountId = entry.accountId?.takeIf { it > 0 }
                ?: (-1L - (entry.name.lowercase(Locale.US).hashCode().toLong() and 0x7fffffff))
            PlayerSummary(
                accountId = accountId,
                name = entry.name,
                avatarUrl = entry.avatarUrl,
                countryCode = entry.countryCode,
                leaderboardRank = entry.rank,
                personaname = entry.teamTag,
            )
        }
        val hasMore = entries.size > limit
        return (resolvedFavorites + rankingPlayers) to hasMore
    }

    private fun searchPlayers(query: String) {
        val q = query.trim()
        if (q.isEmpty()) {
            _state.update { it.copy(players = emptyList(), playersHasMore = false) }
            loadPlayers(force = true)
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(loadingPlayers = true, errorPlayers = null, playersHasMore = false) }
            playerRepository.searchPlayers(q)
                .onSuccess { list ->
                    val exact = list.filter {
                        it.name.equals(q, ignoreCase = true) ||
                            it.personaname.equals(q, ignoreCase = true)
                    }
                    val others = list.filter { player ->
                        exact.none { it.accountId == player.accountId }
                    }
                    val rankedExact = coroutineScope {
                        exact.map { player ->
                            async {
                                val rank = playerRepository.getPlayer(player.accountId)
                                    .getOrNull()?.leaderboardRank
                                player.copy(leaderboardRank = rank)
                            }
                        }.awaitAll()
                            .sortedWith(
                                compareBy<PlayerSummary> { it.leaderboardRank ?: Int.MAX_VALUE }
                                    .thenBy { it.name.lowercase(Locale.US) },
                            )
                    }
                    _state.update {
                        it.copy(loadingPlayers = false, players = rankedExact + others)
                    }
                }
                .onFailure { e ->
                    _state.update { it.copy(loadingPlayers = false, errorPlayers = e) }
                }
        }
    }

    fun openPlayerRow(player: PlayerSummary, onOpenPlayer: (Long) -> Unit) {
        if (player.accountId > 0L) {
            onOpenPlayer(player.accountId)
            return
        }
        openLeaderboardPlayer(
            LeaderboardEntry(
                rank = player.leaderboardRank ?: 0,
                name = player.name,
                teamTag = player.personaname,
                countryCode = player.countryCode,
            ),
            onOpenPlayer,
        )
    }

    fun loadTeams(force: Boolean = false) {
        val q = _state.value.query.trim()
        if (q.isNotEmpty()) {
            searchTeams(q)
            return
        }
        if (!force && (_state.value.teams.isNotEmpty() || _state.value.loadingTeams)) return
        viewModelScope.launch {
            _state.update { it.copy(loadingTeams = true, errorTeams = null) }
            runCatching {
                val favoriteIds = preferencesRepository.favorites.first()
                    .filter { it.type == FavoriteType.TEAM }
                    .mapNotNull { it.id.toLongOrNull() }
                    .distinct()
                val favoriteTeams = coroutineScope {
                    favoriteIds.map { id ->
                        async {
                            val summary = teamRepository.getTeam(id).getOrNull()?.summary
                                ?: TeamSummary(id = id, name = "Team $id")
                            summary.copy(favorite = true)
                        }
                    }.awaitAll()
                }
                val pro = teamRepository.getProTeams().getOrDefault(emptyList())
                val favSet = favoriteIds.toSet()
                favoriteTeams + pro.filter { it.id !in favSet }.take(60)
            }.onSuccess { teams ->
                _state.update { it.copy(loadingTeams = false, teams = teams) }
            }.onFailure { e ->
                _state.update { it.copy(loadingTeams = false, errorTeams = e) }
            }
        }
    }

    private fun searchTeams(query: String) {
        val q = query.trim()
        if (q.isEmpty()) {
            loadTeams(force = true)
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(loadingTeams = true, errorTeams = null) }
            teamRepository.searchTeams(q)
                .onSuccess { teams ->
                    _state.update { it.copy(loadingTeams = false, teams = teams) }
                }
                .onFailure { e ->
                    _state.update { it.copy(loadingTeams = false, errorTeams = e) }
                }
        }
    }

    fun loadHeroes(force: Boolean = false) {
        if (!force && (_state.value.heroes.isNotEmpty() || _state.value.loadingHeroes)) return
        viewModelScope.launch {
            _state.update { it.copy(loadingHeroes = true, errorHeroes = null) }
            wikiRepository.getHeroes()
                .onSuccess { heroes ->
                    _state.update { it.copy(loadingHeroes = false, heroes = heroes) }
                }
                .onFailure { e ->
                    _state.update { it.copy(loadingHeroes = false, errorHeroes = e) }
                }
        }
    }

    fun loadItems(force: Boolean = false) {
        if (!force && (_state.value.items.isNotEmpty() || _state.value.loadingItems)) return
        viewModelScope.launch {
            _state.update { it.copy(loadingItems = true, errorItems = null) }
            wikiRepository.getItems()
                .onSuccess { items ->
                    _state.update { it.copy(loadingItems = false, items = items) }
                }
                .onFailure { e ->
                    _state.update { it.copy(loadingItems = false, errorItems = e) }
                }
        }
    }

    fun loadPatches(force: Boolean = false) {
        if (!force && (_state.value.patches.isNotEmpty() || _state.value.loadingPatches)) return
        viewModelScope.launch {
            _state.update { it.copy(loadingPatches = true, errorPatches = null, selectedPatch = null) }
            wikiRepository.getPatchIndex()
                .onSuccess { patches ->
                    _state.update { it.copy(loadingPatches = false, patches = patches) }
                }
                .onFailure { e ->
                    _state.update { it.copy(loadingPatches = false, errorPatches = e) }
                }
        }
    }

    fun openPatch(patch: String) {
        viewModelScope.launch {
            _state.update { it.copy(loadingPatchDetail = true) }
            wikiRepository.getPatchNotes(patch)
                .onSuccess { notes ->
                    _state.update { it.copy(loadingPatchDetail = false, selectedPatch = notes) }
                }
                .onFailure {
                    _state.update { it.copy(loadingPatchDetail = false) }
                }
        }
    }

    fun clearPatch() {
        _state.update { it.copy(selectedPatch = null) }
    }

    fun clearQueryOnSectionChange() {
        searchJob?.cancel()
        _state.update { it.copy(query = "") }
    }

    fun refreshSection(section: WikiSection) {
        when (section) {
            WikiSection.PLAYERS -> loadPlayers(force = true)
            WikiSection.TEAMS -> loadTeams(force = true)
            WikiSection.HEROES -> loadHeroes(force = true)
            WikiSection.ITEMS -> loadItems(force = true)
            WikiSection.PATCHES -> loadPatches(force = true)
            WikiSection.RANKINGS -> loadRankings(force = true)
        }
    }

    fun setRankingsRegion(region: LeaderboardRegion) {
        val current = _state.value
        if (region == current.rankingsRegion && current.rankings?.region == region) return
        _state.update {
            it.copy(
                rankingsRegion = region,
                rankings = it.rankings?.takeIf { board -> board.region == region },
            )
        }
        loadRankings(force = false)
    }

    fun loadRankings(force: Boolean = false) {
        val region = _state.value.rankingsRegion
        if (!force && _state.value.loadingRankings) return
        if (!force &&
            _state.value.rankings?.region == region &&
            _state.value.rankings?.entries?.isNotEmpty() == true
        ) {
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(loadingRankings = true, errorRankings = null) }
            wikiRepository.getLeaderboard(region, forceRefresh = force)
                .onSuccess { board ->
                    _state.update {
                        it.copy(loadingRankings = false, rankings = board, errorRankings = null)
                    }
                }
                .onFailure { e ->
                    _state.update { it.copy(loadingRankings = false, errorRankings = e) }
                }
        }
    }

    fun openLeaderboardPlayer(entry: LeaderboardEntry, onOpenPlayer: (Long) -> Unit) {
        if (_state.value.resolvingPlayerName != null) return
        entry.accountId?.takeIf { it > 0 }?.let {
            onOpenPlayer(it)
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(resolvingPlayerName = entry.name) }
            playerRepository.searchPlayers(entry.name)
                .onSuccess { list ->
                    val match = list.firstOrNull {
                        it.name.equals(entry.name, ignoreCase = true) ||
                            it.personaname.equals(entry.name, ignoreCase = true)
                    } ?: list.firstOrNull()
                    match?.let { onOpenPlayer(it.accountId) }
                }
            _state.update { it.copy(resolvingPlayerName = null) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WikiScreen(
    onOpenHero: (Int) -> Unit,
    onOpenTeam: (Long) -> Unit,
    onOpenPlayer: (Long) -> Unit,
    viewModel: WikiViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var visualTab by rememberSaveable { mutableIntStateOf(0) }
    val sections = WikiSection.entries
    val tabLabels = listOf(
        R.string.players,
        R.string.teams,
        R.string.tab_heroes,
        R.string.tab_items,
        R.string.tab_patches,
        R.string.tab_rankings,
    )
    val section = sections[tab.coerceIn(0, sections.lastIndex)]
    val placeholders = listOf(
        R.string.search_players,
        R.string.search_teams,
        R.string.search_heroes,
        R.string.search_items,
        R.string.search_patches,
        R.string.search_rankings,
    )
    val indicatorTab = visualTab.coerceIn(0, sections.lastIndex)

    LaunchedEffect(tab) {
        viewModel.ensureSection(section)
    }

    BackHandler(enabled = state.selectedPatch != null) {
        viewModel.clearPatch()
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        ScrollableTabRow(
            selectedTabIndex = indicatorTab,
            containerColor = Color.Transparent,
            contentColor = DotaGold,
            edgePadding = 12.dp,
            indicator = { tabPositions ->
                if (indicatorTab in tabPositions.indices) {
                    TabRowDefaults.SecondaryIndicator(
                        modifier = Modifier.tabIndicatorOffset(tabPositions[indicatorTab]),
                        color = DotaGold,
                    )
                }
            },
            divider = {},
        ) {
            tabLabels.forEachIndexed { i, res ->
                Tab(
                    selected = indicatorTab == i,
                    onClick = {
                        if (tab != i) {
                            viewModel.clearQueryOnSectionChange()
                            viewModel.clearPatch()
                        }
                        visualTab = i
                        tab = i
                    },
                    text = { Text(stringResource(res)) },
                    selectedContentColor = DotaGold,
                    unselectedContentColor = DotaMuted,
                )
            }
        }

        if (state.selectedPatch == null) {
            OutlinedTextField(
                value = state.query,
                onValueChange = { viewModel.onQueryChange(it, section) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                placeholder = { Text(stringResource(placeholders[tab])) },
                singleLine = true,
                shape = RectangleShape,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = DotaButtonBorder,
                    unfocusedBorderColor = DotaButtonBorder.copy(alpha = 0.7f),
                    focusedTextColor = DotaCream,
                    unfocusedTextColor = DotaCream,
                    cursorColor = DotaGold,
                ),
            )
        }

        if (state.selectedPatch != null) {
            if (state.loadingPatchDetail) LoadingBox()
            else PatchDetail(state.selectedPatch!!) { viewModel.clearPatch() }
        } else {
            SwipeableTabs(
                pageCount = sections.size,
                selectedPage = tab,
                onPageChange = {
                    if (tab != it) {
                        viewModel.clearQueryOnSectionChange()
                        viewModel.clearPatch()
                    }
                    tab = it
                },
                onVisualPageChange = { visualTab = it },
                modifier = Modifier.weight(1f),
            ) { page ->
                val pageSection = sections[page]
                var pullRefreshing by remember(pageSection) { mutableStateOf(false) }
                val loading = when (pageSection) {
                    WikiSection.PLAYERS -> state.loadingPlayers
                    WikiSection.TEAMS -> state.loadingTeams
                    WikiSection.HEROES -> state.loadingHeroes
                    WikiSection.ITEMS -> state.loadingItems
                    WikiSection.PATCHES -> state.loadingPatches
                    WikiSection.RANKINGS -> state.loadingRankings
                }
                val hasContent = when (pageSection) {
                    WikiSection.PLAYERS -> state.players.isNotEmpty()
                    WikiSection.TEAMS -> state.teams.isNotEmpty()
                    WikiSection.HEROES -> state.heroes.isNotEmpty()
                    WikiSection.ITEMS -> state.items.isNotEmpty()
                    WikiSection.PATCHES -> state.patches.isNotEmpty()
                    WikiSection.RANKINGS -> state.rankings?.entries?.isNotEmpty() == true
                }
                LaunchedEffect(loading) {
                    if (!loading) pullRefreshing = false
                }
                DotaPullRefresh(
                    refreshing = pullRefreshing || (loading && hasContent),
                    onRefresh = {
                        pullRefreshing = true
                        viewModel.refreshSection(pageSection)
                    },
                ) {
                    when (pageSection) {
                        WikiSection.PLAYERS -> PlayersPage(
                            state = state,
                            onRetry = { viewModel.loadPlayers(force = true) },
                            onOpenPlayer = { player -> viewModel.openPlayerRow(player, onOpenPlayer) },
                            onLoadMore = viewModel::loadMorePlayers,
                        )
                        WikiSection.TEAMS -> TeamsPage(
                            state = state,
                            onRetry = { viewModel.loadTeams(force = true) },
                            onOpenTeam = onOpenTeam,
                        )
                        WikiSection.HEROES -> HeroesPage(
                            state = state,
                            query = state.query,
                            onRetry = { viewModel.loadHeroes(force = true) },
                            onOpenHero = onOpenHero,
                        )
                        WikiSection.ITEMS -> ItemsPage(
                            state = state,
                            query = state.query,
                            onRetry = { viewModel.loadItems(force = true) },
                        )
                        WikiSection.PATCHES -> PatchesPage(
                            state = state,
                            query = state.query,
                            onRetry = { viewModel.loadPatches(force = true) },
                            onOpenPatch = viewModel::openPatch,
                        )
                        WikiSection.RANKINGS -> RankingsPage(
                            state = state,
                            query = state.query,
                            onRetry = { viewModel.loadRankings(force = true) },
                            onSelectRegion = viewModel::setRankingsRegion,
                            onOpenEntry = { entry ->
                                viewModel.openLeaderboardPlayer(entry, onOpenPlayer)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RankingsPage(
    state: WikiUiState,
    query: String,
    onRetry: () -> Unit,
    onSelectRegion: (LeaderboardRegion) -> Unit,
    onOpenEntry: (LeaderboardEntry) -> Unit,
) {
    val regionLabels = mapOf(
        LeaderboardRegion.AMERICAS to R.string.region_americas,
        LeaderboardRegion.EUROPE to R.string.region_europe,
        LeaderboardRegion.SE_ASIA to R.string.region_se_asia,
        LeaderboardRegion.CHINA to R.string.region_china,
    )
    val allEntries = state.rankings?.entries.orEmpty()
    val entries = remember(allEntries, query) {
        allEntries.filterByQuery(query) {
            listOfNotNull(it.name, it.teamTag, it.countryCode)
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LeaderboardRegion.entries.forEach { region ->
                val selected = state.rankingsRegion == region
                DotaPanel(onClick = { onSelectRegion(region) }) {
                    Text(
                        stringResource(regionLabels.getValue(region)),
                        color = if (selected) DotaGold else DotaCream,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
        when {
            state.loadingRankings && entries.isEmpty() -> LoadingBox()
            state.errorRankings != null && entries.isEmpty() ->
                ErrorBox(state.errorRankings, onRetry = onRetry)
            entries.isEmpty() -> EmptyBox()
            else -> LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(
                    entries,
                    key = { "${it.rank}|${it.name}|${it.teamId ?: 0}" },
                    contentType = { "rank" },
                ) { entry ->
                    val resolving = state.resolvingPlayerName == entry.name
                    DotaPanel(onClick = { if (!resolving) onOpenEntry(entry) }) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "#${entry.rank}",
                                color = if (entry.rank <= 10) DotaGold else DotaMuted,
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.width(48.dp),
                            )
                            ThumbAsyncImage(
                                model = entry.avatarUrl,
                                contentDescription = entry.name,
                                modifier = Modifier.clip(CircleShape),
                                size = 36.dp,
                                contentScale = ContentScale.Crop,
                            )
                            Column(Modifier.padding(start = 10.dp).weight(1f)) {
                                Text(
                                    entry.name,
                                    color = DotaCream,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val meta = listOfNotNull(
                                    entry.teamTag?.let { "[$it]" },
                                    entry.countryCode,
                                ).joinToString(" · ")
                                if (meta.isNotBlank()) {
                                    Text(meta, color = DotaMuted)
                                }
                            }
                            if (resolving) {
                                Text("…", color = DotaMuted)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayersPage(
    state: WikiUiState,
    onRetry: () -> Unit,
    onOpenPlayer: (PlayerSummary) -> Unit,
    onLoadMore: () -> Unit,
) {
    when {
        state.loadingPlayers && state.players.isEmpty() -> LoadingBox()
        state.errorPlayers != null && state.players.isEmpty() ->
            ErrorBox(state.errorPlayers, onRetry = onRetry)
        state.players.isEmpty() -> EmptyBox()
        else -> {
            val favorites = state.players.filter { it.favorite }
            val rest = state.players.filterNot { it.favorite }
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                if (favorites.isNotEmpty() && state.query.isBlank()) {
                    item { SectionTitle(stringResource(R.string.section_favorites)) }
                    items(
                        favorites,
                        key = { "fav-${it.accountId}" },
                        contentType = { "player" },
                    ) { player ->
                        PlayerRow(
                            player = player,
                            resolving = state.resolvingPlayerName == player.name,
                            onClick = { onOpenPlayer(player) },
                        )
                    }
                }
                if (rest.isNotEmpty() && state.query.isBlank()) {
                    item { SectionTitle(stringResource(R.string.section_top_players)) }
                }
                items(
                    if (state.query.isBlank()) rest else state.players,
                    key = { "p-${it.accountId}-${it.name}" },
                    contentType = { "player" },
                ) { player ->
                    PlayerRow(
                        player = player,
                        resolving = state.resolvingPlayerName == player.name,
                        onClick = { onOpenPlayer(player) },
                    )
                }
                if (state.playersHasMore && state.query.isBlank()) {
                    item {
                        DotaPanel(onClick = onLoadMore) {
                            Text(
                                if (state.loadingMorePlayers) {
                                    stringResource(R.string.loading)
                                } else {
                                    stringResource(R.string.load_more_players)
                                },
                                color = DotaGold,
                                modifier = Modifier.fillMaxWidth(),
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerRow(
    player: PlayerSummary,
    resolving: Boolean = false,
    onClick: () -> Unit,
) {
    DotaPanel(onClick = { if (!resolving) onClick() }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ThumbAsyncImage(
                model = player.avatarUrl,
                contentDescription = null,
                modifier = Modifier.clip(CircleShape),
                size = 40.dp,
                contentScale = ContentScale.Crop,
            )
            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                Text(
                    player.name,
                    color = DotaCream,
                    style = MaterialTheme.typography.titleMedium,
                )
                val meta = listOfNotNull(
                    player.leaderboardRank?.let { "#$it" },
                    player.personaname?.takeIf { player.accountId <= 0 }?.let { "[$it]" },
                    player.countryCode,
                ).joinToString(" · ")
                if (meta.isNotBlank()) {
                    Text(meta, color = DotaMuted)
                }
            }
            if (resolving) {
                Text("…", color = DotaMuted)
            }
        }
    }
}

@Composable
private fun TeamsPage(
    state: WikiUiState,
    onRetry: () -> Unit,
    onOpenTeam: (Long) -> Unit,
) {
    when {
        state.loadingTeams && state.teams.isEmpty() -> LoadingBox()
        state.errorTeams != null && state.teams.isEmpty() ->
            ErrorBox(state.errorTeams, onRetry = onRetry)
        state.teams.isEmpty() -> EmptyBox()
        else -> {
            val favorites = state.teams.filter { it.favorite }
            val rest = state.teams.filterNot { it.favorite }
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                if (favorites.isNotEmpty() && state.query.isBlank()) {
                    item { SectionTitle(stringResource(R.string.section_favorites)) }
                    items(favorites, key = { "fav-team-${it.id}" }, contentType = { "team" }) { team ->
                        TeamRow(team = team, onClick = { onOpenTeam(team.id) })
                    }
                }
                if (rest.isNotEmpty() && state.query.isBlank() && favorites.isNotEmpty()) {
                    item { SectionTitle(stringResource(R.string.teams)) }
                }
                items(
                    if (state.query.isBlank()) rest else state.teams,
                    key = { "team-${it.id}" },
                    contentType = { "team" },
                ) { team ->
                    TeamRow(team = team, onClick = { onOpenTeam(team.id) })
                }
            }
        }
    }
}

@Composable
private fun TeamRow(
    team: TeamSummary,
    onClick: () -> Unit,
) {
    DotaPanel(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ThumbAsyncImage(
                model = team.logoUrl
                    ?: "https://steamcdn-a.akamaihd.net/apps/dota2/images/team_logos/${team.id}.png",
                contentDescription = null,
                modifier = Modifier.clip(RoundedCornerShape(4.dp)),
                size = 40.dp,
                contentScale = ContentScale.Fit,
            )
            Column(Modifier.padding(start = 12.dp)) {
                Text(team.name, color = DotaCream, style = MaterialTheme.typography.titleMedium)
                Text(
                    "Rating ${team.rating?.toInt() ?: "—"} · ${team.wins ?: 0}W ${team.losses ?: 0}L",
                    color = DotaMuted,
                )
            }
        }
    }
}

@Composable
private fun HeroesPage(
    state: WikiUiState,
    query: String,
    onRetry: () -> Unit,
    onOpenHero: (Int) -> Unit,
) {
    val filtered = remember(state.heroes, query) {
        state.heroes.filterByQuery(query) {
            listOfNotNull(it.localizedName, it.name, it.primaryAttr)
        }
    }
    when {
        state.loadingHeroes && state.heroes.isEmpty() -> LoadingBox()
        state.errorHeroes != null && state.heroes.isEmpty() ->
            ErrorBox(state.errorHeroes, onRetry = onRetry)
        filtered.isEmpty() -> EmptyBox()
        else -> LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(
                filtered,
                key = { it.id },
                contentType = { "hero" },
            ) { hero ->
                DotaPanel(onClick = { onOpenHero(hero.id) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ThumbAsyncImage(
                            model = hero.img,
                            contentDescription = hero.localizedName,
                            modifier = Modifier.clip(RoundedCornerShape(4.dp)),
                            size = 48.dp,
                            contentScale = ContentScale.Crop,
                        )
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(
                                hero.localizedName,
                                color = DotaCream,
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                listOfNotNull(hero.primaryAttr, hero.attackType).joinToString(" · "),
                                color = DotaMuted,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ItemsPage(
    state: WikiUiState,
    query: String,
    onRetry: () -> Unit,
) {
    val filtered = remember(state.items, query) {
        state.items
            .filter { !it.key.startsWith("recipe_") && !it.name.startsWith("Recipe:", ignoreCase = true) }
            .filterByQuery(query) {
                listOfNotNull(it.name, it.hint.firstOrNull(), it.lore) + it.attributes
            }
    }
    val grouped = remember(filtered) {
        ItemShopGroup.entries.mapNotNull { group ->
            val rows = filtered.filter { it.shopGroup == group }
            if (rows.isEmpty()) null else group to rows
        }
    }
    when {
        state.loadingItems && state.items.isEmpty() -> LoadingBox()
        state.errorItems != null && state.items.isEmpty() ->
            ErrorBox(state.errorItems, onRetry = onRetry)
        filtered.isEmpty() -> EmptyBox()
        else -> LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            grouped.forEach { (group, rows) ->
                item(key = "hdr-$group") {
                    SectionTitle(stringResource(itemGroupTitle(group)))
                }
                items(
                    rows,
                    key = { it.id },
                    contentType = { "item" },
                ) { item ->
                    ExpandableItemRow(item = item)
                }
            }
        }
    }
}

private fun itemGroupTitle(group: ItemShopGroup): Int = when (group) {
    ItemShopGroup.BASIC -> R.string.item_group_basic
    ItemShopGroup.UPGRADES -> R.string.item_group_upgrades
    ItemShopGroup.SECRET_SHOP -> R.string.item_group_secret
    ItemShopGroup.CONSUMABLES -> R.string.item_group_consumables
    ItemShopGroup.NEUTRAL -> R.string.item_group_neutral
    ItemShopGroup.ROSHAN -> R.string.item_group_roshan
    ItemShopGroup.OTHER -> R.string.item_group_other
}

@Composable
private fun ExpandableItemRow(item: GameItem) {
    var expanded by rememberSaveable(item.id) { mutableStateOf(false) }
    val hasDetails = item.attributes.isNotEmpty() ||
        item.abilities.isNotEmpty() ||
        !item.notes.isNullOrBlank() ||
        !item.lore.isNullOrBlank() ||
        item.hint.isNotEmpty() ||
        item.cooldown != null ||
        item.manaCost != null

    DotaPanel(onClick = { if (hasDetails) expanded = !expanded }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ThumbAsyncImage(
                model = item.img,
                contentDescription = item.name,
                size = 44.dp,
                contentScale = ContentScale.Fit,
            )
            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                Text(item.name, color = DotaCream, style = MaterialTheme.typography.titleMedium)
                item.hint.firstOrNull()?.let {
                    Text(it, color = DotaMuted, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                }
            }
            Text(
                if (item.shopGroup == ItemShopGroup.NEUTRAL || item.shopGroup == ItemShopGroup.ROSHAN) {
                    "—"
                } else {
                    "${item.cost ?: "—"}"
                },
                color = DotaGold,
            )
            if (hasDetails) {
                Icon(
                    imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = null,
                    tint = DotaMuted,
                    modifier = Modifier.padding(start = 6.dp),
                )
            }
        }

        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            Column(Modifier.padding(top = 12.dp)) {
                if (item.attributes.isNotEmpty()) {
                    Text(
                        stringResource(R.string.attributes),
                        color = DotaGold,
                        style = MaterialTheme.typography.labelLarge,
                    )
                    item.attributes.forEach { attr ->
                        Text(attr, color = DotaCream, style = MaterialTheme.typography.bodyMedium)
                    }
                    Spacer(Modifier.height(8.dp))
                }
                if (item.abilities.isNotEmpty()) {
                    Text(
                        stringResource(R.string.abilities),
                        color = DotaGold,
                        style = MaterialTheme.typography.labelLarge,
                    )
                    item.abilities.forEach { ability ->
                        val typeLabel = ability.type?.replaceFirstChar { it.titlecase(Locale.getDefault()) }
                        Text(
                            if (typeLabel.isNullOrBlank()) ability.title else "$typeLabel · ${ability.title}",
                            color = DotaCream,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        ability.description?.let {
                            Text(it, color = DotaMuted, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    item.manaCost?.let {
                        Text(stringResource(R.string.item_mana, it), color = DotaMuted)
                    }
                    item.cooldown?.let {
                        val cd = if (it % 1.0 == 0.0) it.toInt().toString() else it.toString()
                        Text(stringResource(R.string.item_cooldown, cd), color = DotaMuted)
                    }
                }
                if (!item.notes.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(item.notes, color = DotaMuted, style = MaterialTheme.typography.bodyMedium)
                }
                if (!item.lore.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.item_lore),
                        color = DotaGold,
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Text(
                        item.lore,
                        color = DotaMuted,
                        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Serif),
                    )
                }
            }
        }
    }
}

@Composable
private fun PatchesPage(
    state: WikiUiState,
    query: String,
    onRetry: () -> Unit,
    onOpenPatch: (String) -> Unit,
) {
    val filtered = remember(state.patches, query) {
        state.patches.filterByQuery(query) {
            listOfNotNull(it.patch, it.version)
        }
    }
    val dateFmt = remember {
        SimpleDateFormat("dd MMM yyyy", Locale.getDefault())
    }
    when {
        state.loadingPatches && state.patches.isEmpty() -> LoadingBox()
        state.errorPatches != null && state.patches.isEmpty() ->
            ErrorBox(state.errorPatches, onRetry = onRetry)
        filtered.isEmpty() -> EmptyBox()
        else -> LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(
                filtered,
                key = { it.patch },
                contentType = { "patch" },
            ) { patch ->
                DotaPanel(onClick = { onOpenPatch(patch.patch) }) {
                    Text(
                        patch.version ?: patch.patch,
                        color = DotaCream,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    val date = patch.timestamp?.let { dateFmt.format(Date(it * 1000)) }
                    if (date != null) {
                        Text(date, color = DotaMuted)
                    }
                }
            }
        }
    }
}

@Composable
private fun PatchDetail(notes: PatchNotes, onBack: () -> Unit) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xFF1A1520), Color(0xFF0E0C12)),
                        ),
                    )
                    .padding(16.dp),
            ) {
                Text(
                    "← ${stringResource(R.string.tab_patches)}",
                    color = DotaGold,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier
                        .padding(bottom = 12.dp)
                        .clickable(onClick = onBack)
                        .padding(vertical = 2.dp),
                )
                Text(
                    stringResource(R.string.patch_gameplay_update),
                    color = DotaMuted,
                    style = MaterialTheme.typography.labelLarge.copy(letterSpacing = 1.sp),
                )
                Text(
                    notes.version ?: notes.patch,
                    color = DotaCream,
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 28.sp,
                    ),
                )
            }
        }

        notes.generalSections.forEach { section ->
            item {
                OfficialPatchSectionTitle(
                    section.title.ifBlank { stringResource(R.string.patch_general_updates) },
                )
            }
            item {
                OfficialNotesBlock(section.notes)
            }
        }

        if (notes.items.isNotEmpty()) {
            item { OfficialPatchSectionTitle(stringResource(R.string.patch_item_updates)) }
            items(notes.items, key = { "item-${it.id}-${it.key}" }) { entity ->
                OfficialEntityCard(entity)
            }
        }
        if (notes.neutralItems.isNotEmpty()) {
            item { OfficialPatchSectionTitle(stringResource(R.string.patch_neutral_item_updates)) }
            items(notes.neutralItems, key = { "nitem-${it.id}-${it.key}" }) { entity ->
                OfficialEntityCard(entity)
            }
        }
        if (notes.neutralCreeps.isNotEmpty()) {
            item { OfficialPatchSectionTitle(stringResource(R.string.patch_neutral_creep_updates)) }
            items(notes.neutralCreeps, key = { "creep-${it.key}" }) { entity ->
                OfficialEntityCard(entity)
            }
        }
        if (notes.heroes.isNotEmpty()) {
            item { OfficialPatchSectionTitle(stringResource(R.string.patch_hero_updates)) }
            items(notes.heroes, key = { "hero-${it.heroId}-${it.key}" }) { hero ->
                OfficialHeroCard(hero)
            }
        }
    }
}

@Composable
private fun OfficialPatchSectionTitle(title: String) {
    Column(Modifier.padding(top = 8.dp, bottom = 4.dp)) {
        Text(
            title.uppercase(Locale.getDefault()),
            color = DotaGold,
            style = MaterialTheme.typography.titleMedium.copy(
                fontFamily = FontFamily.Serif,
                letterSpacing = 1.2.sp,
                fontWeight = FontWeight.SemiBold,
            ),
        )
        Box(
            Modifier
                .padding(top = 6.dp)
                .fillMaxWidth()
                .height(1.dp)
                .background(DotaGold.copy(alpha = 0.35f)),
        )
    }
}

@Composable
private fun OfficialEntityCard(entity: PatchEntityChange) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(DotaPanelElevated.copy(alpha = 0.55f))
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!entity.imageUrl.isNullOrBlank()) {
                ThumbAsyncImage(
                    model = entity.imageUrl,
                    contentDescription = entity.name,
                    modifier = Modifier.clip(RoundedCornerShape(4.dp)),
                    size = 40.dp,
                    contentScale = ContentScale.Fit,
                )
                Spacer(Modifier.width(10.dp))
            }
            Text(
                entity.name,
                color = DotaCream,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            )
        }
        if (entity.notes.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            OfficialNotesBlock(entity.notes)
        }
        entity.abilities.forEach { ability ->
            OfficialAbilityBlock(ability)
        }
    }
}

@Composable
private fun OfficialHeroCard(hero: PatchHeroChange) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(DotaPanelElevated.copy(alpha = 0.55f))
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!hero.imageUrl.isNullOrBlank()) {
                ThumbAsyncImage(
                    model = hero.imageUrl,
                    contentDescription = hero.name,
                    modifier = Modifier.clip(RoundedCornerShape(4.dp)),
                    size = 48.dp,
                    contentScale = ContentScale.Crop,
                )
                Spacer(Modifier.width(10.dp))
            }
            Text(
                hero.name ?: hero.key,
                color = DotaCream,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.SemiBold,
                ),
            )
        }
        if (hero.general.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            OfficialNotesBlock(hero.general)
        }
        hero.abilities.forEach { ability ->
            OfficialAbilityBlock(ability)
        }
        if (hero.talents.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.patch_talents).uppercase(Locale.getDefault()),
                color = DotaGold,
                style = MaterialTheme.typography.labelLarge,
            )
            OfficialNotesBlock(hero.talents)
        }
    }
}

@Composable
private fun OfficialAbilityBlock(ability: PatchAbilityChange) {
    if (ability.notes.isEmpty() && ability.name.isNullOrBlank()) return
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (!ability.imageUrl.isNullOrBlank()) {
            ThumbAsyncImage(
                model = ability.imageUrl,
                contentDescription = ability.name,
                modifier = Modifier.clip(RoundedCornerShape(4.dp)),
                size = 28.dp,
                contentScale = ContentScale.Fit,
            )
            Spacer(Modifier.width(8.dp))
        }
        ability.name?.let {
            Text(
                it,
                color = DotaGold,
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
    OfficialNotesBlock(ability.notes)
}

@Composable
private fun OfficialNotesBlock(notes: List<PatchNoteLine>) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        notes.forEach { line ->
            val indent = ((line.indent - 1).coerceAtLeast(0) * 14).dp
            Column(Modifier.padding(start = indent, top = 2.dp)) {
                Row(verticalAlignment = Alignment.Top) {
                    Text("•  ", color = DotaMuted)
                    Text(
                        buildString {
                            when (line.aghanims?.lowercase(Locale.US)) {
                                "scepter" -> append("Aghanim's Scepter: ")
                                "shard" -> append("Aghanim's Shard: ")
                            }
                            append(line.text)
                        },
                        color = patchNoteColor(line.text),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                line.info?.takeIf { it.isNotBlank() }?.let { info ->
                    Text(
                        info,
                        color = DotaMuted,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(start = 16.dp, top = 2.dp),
                    )
                }
            }
        }
    }
}

private fun patchNoteColor(text: String): Color {
    val lower = text.lowercase(Locale.US)
    val buff = listOf("increased", "improved", "restored", "now", "added", "увеличен", "улучшен")
    val nerf = listOf("decreased", "reduced", "removed", "nerfed", "уменьшен", "снижен")
    return when {
        nerf.any { lower.contains(it) } && !buff.any { lower.contains(it) } -> DotaDire.copy(alpha = 0.92f)
        buff.any { lower.contains(it) } && lower.contains("from") -> DotaRadiant.copy(alpha = 0.92f)
        else -> DotaCream
    }
}

private fun <T> List<T>.filterByQuery(query: String, fields: (T) -> List<String>): List<T> {
    val q = query.trim()
    if (q.isEmpty()) return this
    return filter { item ->
        fields(item).any { it.contains(q, ignoreCase = true) }
    }
}

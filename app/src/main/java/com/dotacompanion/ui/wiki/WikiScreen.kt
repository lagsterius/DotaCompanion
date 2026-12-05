package com.dotacompanion.ui.wiki

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import com.dotacompanion.R
import com.dotacompanion.domain.model.GameItem
import com.dotacompanion.domain.model.Hero
import com.dotacompanion.domain.model.PatchIndexEntry
import com.dotacompanion.domain.model.PatchNotes
import com.dotacompanion.domain.repository.WikiRepository
import com.dotacompanion.ui.components.DotaPanel
import com.dotacompanion.ui.components.EmptyBox
import com.dotacompanion.ui.components.ErrorBox
import com.dotacompanion.ui.components.LoadingBox
import com.dotacompanion.ui.components.SectionTitle
import com.dotacompanion.ui.components.SwipeableTabs
import com.dotacompanion.ui.theme.DotaCream
import com.dotacompanion.ui.theme.DotaGold
import com.dotacompanion.ui.theme.DotaMuted
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class WikiUiState(
    val loadingHeroes: Boolean = false,
    val loadingItems: Boolean = false,
    val loadingPatches: Boolean = false,
    val heroes: List<Hero> = emptyList(),
    val items: List<GameItem> = emptyList(),
    val patches: List<PatchIndexEntry> = emptyList(),
    val selectedPatch: PatchNotes? = null,
    val loadingPatchDetail: Boolean = false,
    val errorHeroes: Throwable? = null,
    val errorItems: Throwable? = null,
    val errorPatches: Throwable? = null,
)

@HiltViewModel
class WikiViewModel @Inject constructor(
    private val wikiRepository: WikiRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(WikiUiState())
    val state: StateFlow<WikiUiState> = _state.asStateFlow()

    fun ensureTab(tab: Int) {
        when (tab) {
            0 -> loadHeroes()
            1 -> loadItems()
            2 -> loadPatches()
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
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WikiScreen(
    onOpenHero: (Int) -> Unit,
    onBack: (() -> Unit)? = null,
    viewModel: WikiViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = listOf(R.string.tab_heroes, R.string.tab_items, R.string.tab_patches)

    LaunchedEffect(tab) {
        viewModel.ensureTab(tab)
    }

    Column(Modifier.fillMaxSize()) {
        if (onBack != null) {
            TopAppBar(
                title = { Text(stringResource(R.string.nav_wiki)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = DotaCream)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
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
            tabs.forEachIndexed { i, res ->
                Tab(
                    selected = tab == i,
                    onClick = {
                        tab = i
                        viewModel.clearPatch()
                    },
                    text = { Text(stringResource(res)) },
                    selectedContentColor = DotaGold,
                    unselectedContentColor = DotaMuted,
                )
            }
        }

        if (state.selectedPatch != null) {
            if (state.loadingPatchDetail) LoadingBox()
            else PatchDetail(state.selectedPatch!!) { viewModel.clearPatch() }
        } else {
            SwipeableTabs(
                pageCount = tabs.size,
                selectedPage = tab,
                onPageChange = { tab = it },
                modifier = Modifier.weight(1f),
            ) { page ->
                when (page) {
                    0 -> HeroesPage(
                        state = state,
                        onRetry = { viewModel.loadHeroes(force = true) },
                        onOpenHero = onOpenHero,
                    )
                    1 -> ItemsPage(
                        state = state,
                        onRetry = { viewModel.loadItems(force = true) },
                    )
                    else -> PatchesPage(
                        state = state,
                        onRetry = { viewModel.loadPatches(force = true) },
                        onOpenPatch = viewModel::openPatch,
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroesPage(
    state: WikiUiState,
    onRetry: () -> Unit,
    onOpenHero: (Int) -> Unit,
) {
    when {
        state.loadingHeroes && state.heroes.isEmpty() -> LoadingBox()
        state.errorHeroes != null && state.heroes.isEmpty() -> ErrorBox(state.errorHeroes, onRetry = onRetry)
        state.heroes.isEmpty() -> EmptyBox()
        else -> LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(state.heroes, key = { it.id }) { hero ->
                DotaPanel(onClick = { onOpenHero(hero.id) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AsyncImage(
                            model = hero.img,
                            contentDescription = hero.localizedName,
                            modifier = Modifier.size(48.dp).clip(RoundedCornerShape(4.dp)),
                            contentScale = ContentScale.Crop,
                        )
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(hero.localizedName, color = DotaCream, style = MaterialTheme.typography.titleMedium)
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
    onRetry: () -> Unit,
) {
    when {
        state.loadingItems && state.items.isEmpty() -> LoadingBox()
        state.errorItems != null && state.items.isEmpty() -> ErrorBox(state.errorItems, onRetry = onRetry)
        state.items.isEmpty() -> EmptyBox()
        else -> LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(state.items, key = { it.id }) { item ->
                DotaPanel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AsyncImage(
                            model = item.img,
                            contentDescription = item.name,
                            modifier = Modifier.size(40.dp),
                        )
                        Column(Modifier.padding(start = 12.dp).weight(1f)) {
                            Text(item.name, color = DotaCream, style = MaterialTheme.typography.titleMedium)
                            item.hint.firstOrNull()?.let {
                                Text(it, color = DotaMuted, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        Text("${item.cost ?: "—"}", color = DotaGold)
                    }
                }
            }
        }
    }
}

@Composable
private fun PatchesPage(
    state: WikiUiState,
    onRetry: () -> Unit,
    onOpenPatch: (String) -> Unit,
) {
    when {
        state.loadingPatches && state.patches.isEmpty() -> LoadingBox()
        state.errorPatches != null && state.patches.isEmpty() -> ErrorBox(state.errorPatches, onRetry = onRetry)
        state.patches.isEmpty() -> EmptyBox()
        else -> LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(state.patches, key = { it.patch }) { patch ->
                DotaPanel(onClick = { onOpenPatch(patch.patch) }) {
                    Text(patch.version ?: patch.patch, color = DotaCream, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Heroes: ${patch.heroesChanged ?: "—"} · Items: ${patch.itemsChanged ?: "—"}",
                        color = DotaMuted,
                    )
                }
            }
        }
    }
}

@Composable
private fun PatchDetail(notes: PatchNotes, onBack: () -> Unit) {
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            DotaPanel(onClick = onBack) {
                Text("← ${notes.version ?: notes.patch}", color = DotaGold, style = MaterialTheme.typography.titleLarge)
            }
        }
        if (notes.general.isNotEmpty()) {
            item { SectionTitle(stringResource(R.string.general)) }
            items(notes.general) { line ->
                Text("• $line", color = DotaCream, modifier = Modifier.padding(horizontal = 8.dp))
            }
        }
        if (notes.heroes.isNotEmpty()) {
            item { SectionTitle(stringResource(R.string.heroes)) }
            items(notes.heroes) { change ->
                DotaPanel {
                    Text(change.name ?: change.key, color = DotaGold)
                    change.general.forEach { Text("• $it", color = DotaCream) }
                    change.talents.forEach { Text("• Talent: $it", color = DotaMuted) }
                }
            }
        }
        if (notes.items.isNotEmpty()) {
            item { SectionTitle(stringResource(R.string.tab_items)) }
            items(notes.items) { change ->
                DotaPanel {
                    Text(change.key, color = DotaGold)
                    change.notes.forEach { Text("• $it", color = DotaCream) }
                }
            }
        }
    }
}

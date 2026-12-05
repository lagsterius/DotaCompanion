package com.dotacompanion.ui.wiki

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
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
import com.dotacompanion.ui.components.MetaRow
import com.dotacompanion.ui.components.SectionTitle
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
    val loading: Boolean = true,
    val heroes: List<Hero> = emptyList(),
    val items: List<GameItem> = emptyList(),
    val patches: List<PatchIndexEntry> = emptyList(),
    val selectedPatch: PatchNotes? = null,
    val error: Throwable? = null,
)

@HiltViewModel
class WikiViewModel @Inject constructor(
    private val wikiRepository: WikiRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(WikiUiState())
    val state: StateFlow<WikiUiState> = _state.asStateFlow()

    fun loadHeroes() = loadSection {
        wikiRepository.getHeroes().getOrThrow().also { heroes ->
            _state.update { it.copy(heroes = heroes) }
        }
    }

    fun loadItems() = loadSection {
        wikiRepository.getItems().getOrThrow().also { items ->
            _state.update { it.copy(items = items) }
        }
    }

    fun loadPatches() = loadSection {
        wikiRepository.getPatchIndex().getOrThrow().also { patches ->
            _state.update { it.copy(patches = patches) }
        }
    }

    fun openPatch(patch: String) {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            wikiRepository.getPatchNotes(patch)
                .onSuccess { notes -> _state.update { it.copy(loading = false, selectedPatch = notes) } }
                .onFailure { e -> _state.update { it.copy(loading = false, error = e) } }
        }
    }

    fun clearPatch() {
        _state.update { it.copy(selectedPatch = null) }
    }

    private fun loadSection(block: suspend () -> Unit) {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null, selectedPatch = null) }
            runCatching { block() }
                .onSuccess { _state.update { it.copy(loading = false) } }
                .onFailure { e -> _state.update { it.copy(loading = false, error = e) } }
        }
    }
}

@Composable
fun WikiScreen(viewModel: WikiViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var selectedHero by rememberSaveable { mutableStateOf<Int?>(null) }

    LaunchedEffect(tab) {
        when (tab) {
            0 -> viewModel.loadHeroes()
            1 -> viewModel.loadItems()
            2 -> viewModel.loadPatches()
        }
    }

    Column(Modifier.fillMaxSize()) {
        Text(
            text = stringResource(R.string.nav_wiki),
            style = MaterialTheme.typography.headlineMedium,
            color = DotaGold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )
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
            listOf(R.string.tab_heroes, R.string.tab_items, R.string.tab_patches).forEachIndexed { i, res ->
                Tab(
                    selected = tab == i,
                    onClick = {
                        tab = i
                        selectedHero = null
                        viewModel.clearPatch()
                    },
                    text = { Text(stringResource(res)) },
                    selectedContentColor = DotaGold,
                    unselectedContentColor = DotaMuted,
                )
            }
        }

        when {
            state.loading -> LoadingBox()
            state.error != null -> ErrorBox(state.error) {
                when (tab) {
                    0 -> viewModel.loadHeroes()
                    1 -> viewModel.loadItems()
                    else -> viewModel.loadPatches()
                }
            }
            state.selectedPatch != null -> PatchDetail(state.selectedPatch!!) { viewModel.clearPatch() }
            selectedHero != null -> {
                val hero = state.heroes.find { it.id == selectedHero }
                if (hero != null) HeroDetail(hero) { selectedHero = null } else EmptyBox()
            }
            tab == 0 && state.heroes.isEmpty() -> EmptyBox()
            tab == 0 -> LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(state.heroes, key = { it.id }) { hero ->
                    DotaPanel(onClick = { selectedHero = hero.id }) {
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
            tab == 1 && state.items.isEmpty() -> EmptyBox()
            tab == 1 -> LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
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
            tab == 2 && state.patches.isEmpty() -> EmptyBox()
            else -> LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(state.patches, key = { it.patch }) { patch ->
                    DotaPanel(onClick = { viewModel.openPatch(patch.patch) }) {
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
}

@Composable
private fun HeroDetail(hero: Hero, onBack: () -> Unit) {
    LazyColumn(contentPadding = PaddingValues(16.dp)) {
        item {
            DotaPanel(onClick = onBack) {
                Text("← ${hero.localizedName}", color = DotaGold, style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(8.dp))
                AsyncImage(model = hero.img, contentDescription = null, modifier = Modifier.fillMaxWidth().height(140.dp))
                Spacer(Modifier.height(8.dp))
                MetaRow(stringResource(R.string.attributes), hero.primaryAttr ?: "—")
                MetaRow("STR / AGI / INT", "${hero.baseStr} / ${hero.baseAgi} / ${hero.baseInt}")
                MetaRow(stringResource(R.string.win_rate), hero.winRate?.let { "%.1f%%".format(it * 100) } ?: "—")
                Text(hero.roles.joinToString(", "), color = DotaMuted)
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

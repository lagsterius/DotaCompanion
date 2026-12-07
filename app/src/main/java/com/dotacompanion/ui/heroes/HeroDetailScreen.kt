package com.dotacompanion.ui.heroes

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarOutline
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
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import com.dotacompanion.R
import com.dotacompanion.domain.model.FavoriteRef
import com.dotacompanion.domain.model.FavoriteType
import com.dotacompanion.domain.model.Hero
import com.dotacompanion.domain.repository.PreferencesRepository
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
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HeroDetailUiState(
    val loading: Boolean = true,
    val hero: Hero? = null,
    val error: Throwable? = null,
)

@HiltViewModel
class HeroDetailViewModel @Inject constructor(
    private val wikiRepository: WikiRepository,
    private val preferencesRepository: PreferencesRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {
    private val heroId: Int = checkNotNull(savedStateHandle["id"])
    private val _state = MutableStateFlow(HeroDetailUiState())
    val state: StateFlow<HeroDetailUiState> = _state.asStateFlow()

    val isFavorite = preferencesRepository.favorites
        .map { refs -> refs.any { it.type == FavoriteType.HERO && it.id == heroId.toString() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            wikiRepository.getHero(heroId)
                .onSuccess { hero -> _state.update { it.copy(loading = false, hero = hero) } }
                .onFailure { e -> _state.update { it.copy(loading = false, error = e) } }
        }
    }

    fun toggleFavorite() {
        viewModelScope.launch {
            preferencesRepository.toggleFavorite(FavoriteRef.hero(heroId))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HeroDetailScreen(
    onBack: () -> Unit,
    viewModel: HeroDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val favorite by viewModel.isFavorite.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(state.hero?.localizedName ?: stringResource(R.string.heroes)) },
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
            state.hero == null -> EmptyBox()
            else -> {
                val hero = state.hero!!
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item {
                        DotaPanel {
                            AsyncImage(
                                model = hero.img,
                                contentDescription = hero.localizedName,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(160.dp)
                                    .clip(RoundedCornerShape(8.dp)),
                                contentScale = ContentScale.Crop,
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(hero.localizedName, color = DotaCream, style = MaterialTheme.typography.titleLarge)
                            MetaRow(stringResource(R.string.attributes), hero.primaryAttr ?: "—")
                            MetaRow("STR / AGI / INT", "${hero.baseStr} / ${hero.baseAgi} / ${hero.baseInt}")
                            MetaRow(
                                stringResource(R.string.win_rate_patch),
                                (hero.patchWinRate ?: hero.winRate)?.let { "%.1f%%".format(it * 100) } ?: "—",
                            )
                            MetaRow(
                                stringResource(R.string.win_rate_overall),
                                (hero.overallWinRate ?: hero.winRate)?.let { "%.1f%%".format(it * 100) } ?: "—",
                            )
                            Text(hero.roles.joinToString(", "), color = DotaMuted)
                        }
                    }
                    if (hero.abilities.isNotEmpty()) {
                        item { SectionTitle(stringResource(R.string.abilities)) }
                        items(hero.abilities) { ability ->
                            DotaPanel {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    AsyncImage(
                                        model = ability.img,
                                        contentDescription = ability.name,
                                        modifier = Modifier.size(48.dp).clip(RoundedCornerShape(6.dp)),
                                    )
                                    Column(Modifier.padding(start = 12.dp)) {
                                        Text(ability.name, color = DotaGold, style = MaterialTheme.typography.titleMedium)
                                        ability.description?.let {
                                            Text(it, color = DotaMuted, style = MaterialTheme.typography.bodyMedium)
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
}

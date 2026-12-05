package com.dotacompanion.ui.live

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import com.dotacompanion.R
import com.dotacompanion.domain.model.LiveGame
import com.dotacompanion.domain.repository.MatchRepository
import com.dotacompanion.ui.components.EmptyBox
import com.dotacompanion.ui.components.ErrorBox
import com.dotacompanion.ui.components.LoadingBox
import com.dotacompanion.ui.theme.DotaCream
import com.dotacompanion.ui.theme.DotaGold
import com.dotacompanion.ui.theme.DotaMuted
import dagger.hilt.android.lifecycle.HiltViewModel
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
private val DotaIconRed = Color(0xFFB91C1C)

data class LiveUiState(
    val loading: Boolean = true,
    val games: List<LiveGame> = emptyList(),
    val error: Throwable? = null,
)

@HiltViewModel
class LiveViewModel @Inject constructor(
    private val matchRepository: MatchRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(LiveUiState())
    val state: StateFlow<LiveUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            while (isActive) {
                refresh(silent = _state.value.games.isNotEmpty())
                delay(30_000)
            }
        }
    }

    fun refresh(silent: Boolean = false) {
        viewModelScope.launch {
            if (!silent) _state.update { it.copy(loading = true, error = null) }
            matchRepository.getLiveGames()
                .onSuccess { games -> _state.update { it.copy(loading = false, games = games, error = null) } }
                .onFailure { e -> _state.update { it.copy(loading = false, error = e) } }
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
    LaunchedEffect(Unit) { viewModel.refresh() }

    Column(Modifier.fillMaxSize()) {
        Text(
            text = stringResource(R.string.nav_live),
            style = MaterialTheme.typography.headlineMedium,
            color = DotaGold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )
        when {
            state.loading && state.games.isEmpty() -> LoadingBox()
            state.error != null && state.games.isEmpty() -> ErrorBox(state.error) { viewModel.refresh() }
            state.games.isEmpty() -> EmptyBox()
            else -> LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(state.games, key = { it.matchId ?: it.hashCode().toLong() }) { game ->
                    LiveMatchCard(
                        game = game,
                        onClick = { onOpenMatch(game.matchId) },
                        onOpenTeam = onOpenTeam,
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveMatchCard(
    game: LiveGame,
    onClick: () -> Unit,
    onOpenTeam: (Long) -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(132.dp)
            .clip(shape)
            .background(LiveCardBg)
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
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(DotaIconRed),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("D2", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = game.leagueName?.take(28) ?: stringResource(R.string.nav_live),
                    color = DotaCream,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "LIVE",
                    color = LiveOrange,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                )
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
        AsyncImage(
            model = logoUrl,
            contentDescription = name,
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Color(0xFF1A1B20)),
            contentScale = ContentScale.Fit,
        )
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

package com.dotacompanion.ui.tournaments

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dotacompanion.data.opendota.teamLogoUrl
import com.dotacompanion.data.translate.TournamentNameTranslator
import com.dotacompanion.domain.model.FavoriteRef
import com.dotacompanion.domain.model.Tournament
import com.dotacompanion.domain.model.TournamentDetails
import com.dotacompanion.domain.model.TournamentStatus
import com.dotacompanion.domain.repository.PreferencesRepository
import com.dotacompanion.domain.repository.TournamentRepository
import com.dotacompanion.ui.navigation.TournamentNavId
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TournamentsUiState(
    val loadingByStatus: Map<TournamentStatus, Boolean> = emptyMap(),
    val itemsByStatus: Map<TournamentStatus, List<Tournament>> = emptyMap(),
    val errorByStatus: Map<TournamentStatus, Throwable?> = emptyMap(),
    val usingLiquipedia: Boolean = false,
)

@HiltViewModel
class TournamentsViewModel @Inject constructor(
    private val repository: TournamentRepository,
    private val translator: TournamentNameTranslator,
    private val preferencesRepository: PreferencesRepository,
    @ApplicationContext private val context: Context,
) : ViewModel() {
    private val _state = MutableStateFlow(TournamentsUiState(usingLiquipedia = repository.isUsingLiquipedia()))
    val state: StateFlow<TournamentsUiState> = _state.asStateFlow()

    fun load(status: TournamentStatus, force: Boolean = false) {
        val current = _state.value
        if (!force && (current.itemsByStatus[status]?.isNotEmpty() == true || current.loadingByStatus[status] == true)) {
            return
        }
        viewModelScope.launch {
            _state.update {
                it.copy(
                    loadingByStatus = it.loadingByStatus + (status to true),
                    errorByStatus = it.errorByStatus + (status to null),
                )
            }
            val locale = when (preferencesRepository.languageTag.first()) {
                "ru" -> Locale.forLanguageTag("ru")
                "en" -> Locale.ENGLISH
                else -> context.resources.configuration.locales[0] ?: Locale.getDefault()
            }
            repository.getTournaments(status)
                .onSuccess { list ->
                    val localized = list.map { t ->
                        t.copy(name = translator.localize(t.name, locale))
                    }
                    _state.update {
                        it.copy(
                            loadingByStatus = it.loadingByStatus + (status to false),
                            itemsByStatus = it.itemsByStatus + (status to localized),
                            errorByStatus = it.errorByStatus + (status to null),
                            usingLiquipedia = repository.isUsingLiquipedia(),
                        )
                    }
                }
                .onFailure { e ->
                    _state.update {
                        it.copy(
                            loadingByStatus = it.loadingByStatus + (status to false),
                            errorByStatus = it.errorByStatus + (status to e),
                        )
                    }
                }
        }
    }
}

data class TournamentDetailUiState(
    val loading: Boolean = true,
    val details: TournamentDetails? = null,
    val error: Throwable? = null,
)

@HiltViewModel
class TournamentDetailViewModel @Inject constructor(
    private val repository: TournamentRepository,
    private val translator: TournamentNameTranslator,
    private val preferencesRepository: PreferencesRepository,
    @ApplicationContext private val context: Context,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {
    private val id: String = TournamentNavId.decode(checkNotNull(savedStateHandle["id"]))
    private val _state = MutableStateFlow(TournamentDetailUiState())
    val state: StateFlow<TournamentDetailUiState> = _state.asStateFlow()

    val isFavorite = preferencesRepository.favorites
        .map { refs -> refs.any { it.type == com.dotacompanion.domain.model.FavoriteType.TOURNAMENT && it.id == id } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            val locale = when (preferencesRepository.languageTag.first()) {
                "ru" -> Locale.forLanguageTag("ru")
                "en" -> Locale.ENGLISH
                else -> context.resources.configuration.locales[0] ?: Locale.getDefault()
            }
            try {
                val result = repository.getTournamentDetails(id)
                val d = result.getOrElse { throw it }
                val teams = d.teams.map { team ->
                    if (team.logoUrl.isNullOrBlank() && team.id != 0L) {
                        team.copy(logoUrl = teamLogoUrl(team.id, null))
                    } else {
                        team
                    }
                }
                val logosById = teams.associate { it.id to it.logoUrl }
                val logosByName = teams.associate {
                    it.name.trim().lowercase(Locale.US) to it.logoUrl
                }
                fun resolveLogo(teamId: Long?, name: String?, existing: String?): String? =
                    existing?.takeIf { it.isNotBlank() }
                        ?: teamId?.takeIf { it > 0 }?.let { logosById[it] ?: teamLogoUrl(it, null) }
                        ?: name?.trim()?.lowercase(Locale.US)?.let { logosByName[it] }
                val matches = d.matches.map { m ->
                    m.copy(
                        radiantLogoUrl = resolveLogo(m.radiantTeamId, m.radiantName, m.radiantLogoUrl),
                        direLogoUrl = resolveLogo(m.direTeamId, m.direName, m.direLogoUrl),
                    )
                }
                val standings = d.standings.map { row ->
                    row.copy(
                        logoUrl = row.logoUrl
                            ?: row.teamName.trim().lowercase(Locale.US).let { logosByName[it] },
                    )
                }
                val bracket = d.bracket.map { round ->
                    round.copy(
                        matches = round.matches.map { bm ->
                            bm.copy(
                                team1LogoUrl = bm.team1LogoUrl
                                    ?: bm.team1Name?.trim()?.lowercase(Locale.US)?.let { logosByName[it] },
                                team2LogoUrl = bm.team2LogoUrl
                                    ?: bm.team2Name?.trim()?.lowercase(Locale.US)?.let { logosByName[it] },
                            )
                        },
                    )
                }
                val localizedName = runCatching {
                    translator.localize(d.tournament.name, locale)
                }.getOrDefault(d.tournament.name)
                _state.update {
                    it.copy(
                        loading = false,
                        details = d.copy(
                            tournament = d.tournament.copy(name = localizedName),
                            teams = teams,
                            matches = matches,
                            standings = standings,
                            bracket = bracket,
                        ),
                        error = null,
                    )
                }
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e) }
            }
        }
    }

    fun toggleFavorite() {
        viewModelScope.launch {
            preferencesRepository.toggleFavorite(FavoriteRef.tournament(id))
        }
    }
}

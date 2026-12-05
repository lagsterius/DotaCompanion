package com.dotacompanion.domain.repository

import com.dotacompanion.domain.model.GameItem
import com.dotacompanion.domain.model.Hero
import com.dotacompanion.domain.model.LiveGame
import com.dotacompanion.domain.model.MatchDetails
import com.dotacompanion.domain.model.NewsArticle
import com.dotacompanion.domain.model.NewsSource
import com.dotacompanion.domain.model.PatchIndexEntry
import com.dotacompanion.domain.model.PatchNotes
import com.dotacompanion.domain.model.PlayerDetails
import com.dotacompanion.domain.model.TeamDetails
import com.dotacompanion.domain.model.TeamSummary
import com.dotacompanion.domain.model.Tournament
import com.dotacompanion.domain.model.TournamentDetails
import com.dotacompanion.domain.model.TournamentStatus
import kotlinx.coroutines.flow.Flow

interface TournamentRepository {
    suspend fun getTournaments(status: TournamentStatus): Result<List<Tournament>>
    suspend fun getTournamentDetails(id: String): Result<TournamentDetails>
    fun isUsingLiquipedia(): Boolean
}

interface TeamRepository {
    suspend fun searchTeams(query: String): Result<List<TeamSummary>>
    suspend fun getTeam(teamId: Long): Result<TeamDetails>
    suspend fun getProTeams(): Result<List<TeamSummary>>
}

interface PlayerRepository {
    suspend fun searchPlayers(query: String): Result<List<com.dotacompanion.domain.model.PlayerSummary>>
    suspend fun getPlayer(accountId: Long): Result<PlayerDetails>
    suspend fun getPlayerMatches(accountId: Long, offset: Int, limit: Int = 20): Result<List<com.dotacompanion.domain.model.MatchSummary>>
}

interface MatchRepository {
    suspend fun getMatch(matchId: Long): Result<MatchDetails>
    suspend fun getLiveGames(): Result<List<LiveGame>>
}

interface NewsRepository {
    suspend fun getNews(enabledSources: Set<NewsSource>): Result<List<NewsArticle>>
}

interface WikiRepository {
    suspend fun getHeroes(): Result<List<Hero>>
    suspend fun getHero(heroId: Int): Result<Hero>
    suspend fun getItems(): Result<List<GameItem>>
    suspend fun getPatchIndex(): Result<List<PatchIndexEntry>>
    suspend fun getPatchNotes(patch: String): Result<PatchNotes>
}

interface PreferencesRepository {
    val enabledNewsSources: Flow<Set<NewsSource>>
    val favoriteTeamIds: Flow<Set<Long>>
    val favorites: Flow<Set<com.dotacompanion.domain.model.FavoriteRef>>
    val notificationsEnabled: Flow<Boolean>
    val pollIntervalMinutes: Flow<Int>
    val languageTag: Flow<String>

    suspend fun setNewsSourceEnabled(source: NewsSource, enabled: Boolean)
    suspend fun toggleFavoriteTeam(teamId: Long)
    suspend fun toggleFavorite(ref: com.dotacompanion.domain.model.FavoriteRef)
    suspend fun setNotificationsEnabled(enabled: Boolean)
    suspend fun setPollIntervalMinutes(minutes: Int)
    suspend fun setLanguageTag(tag: String)
}

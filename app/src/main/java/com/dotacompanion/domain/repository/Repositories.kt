package com.dotacompanion.domain.repository

import com.dotacompanion.domain.model.GameItem
import com.dotacompanion.domain.model.Hero
import com.dotacompanion.domain.model.LeaderboardRegion
import com.dotacompanion.domain.model.LiveGame
import com.dotacompanion.domain.model.MatchDetails
import com.dotacompanion.domain.model.MatchSummary
import com.dotacompanion.domain.model.NewsArticle
import com.dotacompanion.domain.model.NewsSource
import com.dotacompanion.domain.model.PatchIndexEntry
import com.dotacompanion.domain.model.PatchNotes
import com.dotacompanion.domain.model.PlayerDetails
import com.dotacompanion.domain.model.RegionLeaderboard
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
    suspend fun getTeamMatches(teamId: Long, offset: Int, limit: Int = 20): Result<List<MatchSummary>>
    suspend fun getProTeams(): Result<List<TeamSummary>>
}

interface PlayerRepository {
    suspend fun searchPlayers(query: String): Result<List<com.dotacompanion.domain.model.PlayerSummary>>
    suspend fun getPlayer(accountId: Long): Result<PlayerDetails>
    suspend fun getPlayerMatches(accountId: Long, offset: Int, limit: Int = 20): Result<List<com.dotacompanion.domain.model.MatchSummary>>
}

interface MatchRepository {
    suspend fun getMatch(matchId: Long): Result<MatchDetails>
    suspend fun getLiveGames(forceRefresh: Boolean = false): Result<List<LiveGame>>
    suspend fun getRecentProMatches(): Result<List<com.dotacompanion.domain.model.MatchSummary>>
    /** Other maps in the same BoX series, oldest first. */
    suspend fun getSeriesMatches(seriesId: Long, leagueId: Int? = null): Result<List<com.dotacompanion.domain.model.MatchSummary>>
    /** Upcoming matches from currently running tournaments. */
    suspend fun getUpcomingProMatches(): Result<List<com.dotacompanion.domain.model.MatchSummary>>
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
    suspend fun getLeaderboard(
        region: LeaderboardRegion,
        forceRefresh: Boolean = false,
    ): Result<RegionLeaderboard>
}

interface PreferencesRepository {
    val enabledNewsSources: Flow<Set<NewsSource>>
    val favoriteTeamIds: Flow<Set<Long>>
    val favorites: Flow<Set<com.dotacompanion.domain.model.FavoriteRef>>
    val notificationsEnabled: Flow<Boolean>
    val notificationSettings: Flow<com.dotacompanion.domain.model.NotificationSettings>
    val pollIntervalMinutes: Flow<Int>
    val pastTournamentsDays: Flow<Int>
    val languageTag: Flow<String>

    suspend fun setNewsSourceEnabled(source: NewsSource, enabled: Boolean)
    suspend fun toggleFavoriteTeam(teamId: Long)
    suspend fun toggleFavorite(ref: com.dotacompanion.domain.model.FavoriteRef)
    suspend fun setNotificationsEnabled(enabled: Boolean)
    suspend fun setNotificationLiveEnabled(enabled: Boolean)
    suspend fun setNotificationUpcomingEnabled(enabled: Boolean)
    suspend fun setNotificationResultsEnabled(enabled: Boolean)
    suspend fun setNotificationFavoriteOnly(enabled: Boolean)
    suspend fun setPollIntervalMinutes(minutes: Int)
    suspend fun setPastTournamentsDays(days: Int)
    suspend fun setLanguageTag(tag: String)
    suspend fun getNotifiedAlertKeys(): Set<String>
    suspend fun addNotifiedAlertKeys(keys: Set<String>)
}

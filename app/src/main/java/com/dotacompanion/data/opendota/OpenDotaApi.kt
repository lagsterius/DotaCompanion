package com.dotacompanion.data.opendota

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

interface OpenDotaApi {
    @GET("leagues")
    suspend fun getLeagues(): List<LeagueDto>

    @GET("leagues/{id}")
    suspend fun getLeague(@Path("id") id: Int): LeagueDto

    @GET("leagues/{id}/matches")
    suspend fun getLeagueMatches(@Path("id") id: Int): List<LeagueMatchDto>

    @GET("leagues/{id}/teams")
    suspend fun getLeagueTeams(@Path("id") id: Int): List<TeamDto>

    @GET("teams")
    suspend fun getTeams(@Query("page") page: Int = 0): List<TeamDto>

    @GET("teams/{id}")
    suspend fun getTeam(@Path("id") id: Long): TeamDto

    @GET("teams/{id}/players")
    suspend fun getTeamPlayers(@Path("id") id: Long): List<TeamPlayerDto>

    @GET("teams/{id}/matches")
    suspend fun getTeamMatches(@Path("id") id: Long): List<TeamMatchDto>

    @GET("teams/{id}/heroes")
    suspend fun getTeamHeroes(@Path("id") id: Long): List<TeamHeroDto>

    @GET("players/{id}")
    suspend fun getPlayer(@Path("id") id: Long): PlayerDto

    @GET("players/{id}/wl")
    suspend fun getPlayerWl(@Path("id") id: Long): WlDto

    @GET("players/{id}/recentMatches")
    suspend fun getPlayerRecentMatches(@Path("id") id: Long): List<PlayerMatchDto>

    @GET("players/{id}/matches")
    suspend fun getPlayerMatches(
        @Path("id") id: Long,
        @Query("limit") limit: Int = 20,
        @Query("offset") offset: Int = 0,
    ): List<PlayerMatchDto>

    @GET("players/{id}/heroes")
    suspend fun getPlayerHeroes(@Path("id") id: Long): List<PlayerHeroDto>

    @GET("players/{id}/peers")
    suspend fun getPlayerPeers(@Path("id") id: Long): List<PeerDto>

    @GET("search")
    suspend fun search(@Query("q") query: String): List<SearchResultDto>

    @GET("matches/{id}")
    suspend fun getMatch(@Path("id") id: Long): MatchDto

    @GET("live")
    suspend fun getLive(): List<LiveGameDto>

    @GET("proMatches")
    suspend fun getProMatches(): List<ProMatchDto>

    @GET("proPlayers")
    suspend fun getProPlayers(): List<ProPlayerDto>

    @GET("heroStats")
    suspend fun getHeroStats(): List<HeroStatsDto>

    @GET("constants/heroes")
    suspend fun getHeroConstants(): JsonObject

    @GET("constants/items")
    suspend fun getItemConstants(): JsonObject

    @GET("constants/hero_abilities")
    suspend fun getHeroAbilities(): JsonObject

    @GET("constants/abilities")
    suspend fun getAbilities(): JsonObject

    @GET("constants/patchnotes")
    suspend fun getPatchNotesConstants(): JsonObject

    @GET("constants/patch")
    suspend fun getPatchConstants(): JsonElement
}

@Serializable
data class LeagueDto(
    val leagueid: Int? = null,
    val name: String? = null,
    val tier: String? = null,
    val ticket: String? = null,
    val banner: String? = null,
)

@Serializable
data class LeagueMatchDto(
    @SerialName("match_id") val matchId: Long? = null,
    val duration: Int? = null,
    @SerialName("start_time") val startTime: Long? = null,
    @SerialName("radiant_team_id") val radiantTeamId: Long? = null,
    @SerialName("radiant_name") val radiantName: String? = null,
    @SerialName("dire_team_id") val direTeamId: Long? = null,
    @SerialName("dire_name") val direName: String? = null,
    @SerialName("radiant_score") val radiantScore: Int? = null,
    @SerialName("dire_score") val direScore: Int? = null,
    @SerialName("radiant_win") val radiantWin: Boolean? = null,
    @SerialName("league_name") val leagueName: String? = null,
    @SerialName("series_id") val seriesId: Long? = null,
    @SerialName("series_type") val seriesType: Int? = null,
)

@Serializable
data class TeamDto(
    @SerialName("team_id") val teamId: Long? = null,
    val name: String? = null,
    val tag: String? = null,
    @SerialName("logo_url") val logoUrl: String? = null,
    val rating: Double? = null,
    val wins: Int? = null,
    val losses: Int? = null,
    @SerialName("last_match_time") val lastMatchTime: Long? = null,
)

@Serializable
data class TeamPlayerDto(
    @SerialName("account_id") val accountId: Long? = null,
    val name: String? = null,
    @SerialName("is_current_team_member") val isCurrent: Boolean? = null,
    @SerialName("games_played") val gamesPlayed: Int? = null,
    val wins: Int? = null,
)

@Serializable
data class ProPlayerDto(
    @SerialName("account_id") val accountId: Long? = null,
    val name: String? = null,
    val personaname: String? = null,
    val avatarfull: String? = null,
    val avatar: String? = null,
    @SerialName("loccountrycode") val countryCode: String? = null,
    @SerialName("fantasy_role") val fantasyRole: Int? = null,
    @SerialName("team_id") val teamId: Long? = null,
    @SerialName("team_name") val teamName: String? = null,
)

@Serializable
data class TeamMatchDto(
    @SerialName("match_id") val matchId: Long? = null,
    val duration: Int? = null,
    @SerialName("start_time") val startTime: Long? = null,
    @SerialName("opposing_team_id") val opposingTeamId: Long? = null,
    @SerialName("opposing_team_name") val opposingTeamName: String? = null,
    @SerialName("radiant") val radiant: Boolean? = null,
    @SerialName("radiant_win") val radiantWin: Boolean? = null,
    @SerialName("radiant_score") val radiantScore: Int? = null,
    @SerialName("dire_score") val direScore: Int? = null,
    @SerialName("league_name") val leagueName: String? = null,
)

@Serializable
data class TeamHeroDto(
    @SerialName("hero_id") val heroId: Int? = null,
    @SerialName("games_played") val gamesPlayed: Int? = null,
    val wins: Int? = null,
)

@Serializable
data class PlayerDto(
    @SerialName("profile") val profile: PlayerProfileDto? = null,
    @SerialName("rank_tier") val rankTier: Int? = null,
    @SerialName("leaderboard_rank") val leaderboardRank: Int? = null,
)

@Serializable
data class PlayerProfileDto(
    @SerialName("account_id") val accountId: Long? = null,
    val personaname: String? = null,
    val name: String? = null,
    val avatarfull: String? = null,
    @SerialName("loccountrycode") val countryCode: String? = null,
)

@Serializable
data class WlDto(val win: Int? = null, val lose: Int? = null)

@Serializable
data class PlayerMatchDto(
    @SerialName("match_id") val matchId: Long? = null,
    @SerialName("player_slot") val playerSlot: Int? = null,
    val radiant_win: Boolean? = null,
    val duration: Int? = null,
    @SerialName("game_mode") val gameMode: Int? = null,
    @SerialName("hero_id") val heroId: Int? = null,
    @SerialName("start_time") val startTime: Long? = null,
    val kills: Int? = null,
    val deaths: Int? = null,
    val assists: Int? = null,
)

@Serializable
data class PlayerHeroDto(
    @SerialName("hero_id") val heroId: Int? = null,
    @SerialName("games") val games: Int? = null,
    val win: Int? = null,
)

@Serializable
data class PeerDto(
    @SerialName("account_id") val accountId: Long? = null,
    val personaname: String? = null,
    val avatarfull: String? = null,
    @SerialName("with_games") val withGames: Int? = null,
    @SerialName("with_win") val withWin: Int? = null,
)

@Serializable
data class SearchResultDto(
    @SerialName("account_id") val accountId: Long? = null,
    val personaname: String? = null,
    val avatarfull: String? = null,
    val similarity: Double? = null,
)

@Serializable
data class MatchDto(
    @SerialName("match_id") val matchId: Long? = null,
    val duration: Int? = null,
    @SerialName("start_time") val startTime: Long? = null,
    @SerialName("radiant_win") val radiantWin: Boolean? = null,
    @SerialName("radiant_score") val radiantScore: Int? = null,
    @SerialName("dire_score") val direScore: Int? = null,
    @SerialName("radiant_team") val radiantTeam: NamedTeamDto? = null,
    @SerialName("dire_team") val direTeam: NamedTeamDto? = null,
    @SerialName("radiant_name") val radiantName: String? = null,
    @SerialName("dire_name") val direName: String? = null,
    @SerialName("radiant_team_id") val radiantTeamId: Long? = null,
    @SerialName("dire_team_id") val direTeamId: Long? = null,
    @SerialName("leagueid") val leagueId: Int? = null,
    @SerialName("league") val league: LeagueRefDto? = null,
    @SerialName("series_id") val seriesId: Long? = null,
    @SerialName("picks_bans") val picksBans: List<PickBanDto> = emptyList(),
    val players: List<MatchPlayerDto> = emptyList(),
)

@Serializable
data class LeagueRefDto(
    val name: String? = null,
    @SerialName("leagueid") val leagueId: Int? = null,
)

@Serializable
data class PickBanDto(
    @SerialName("is_pick") val isPick: Boolean? = null,
    @SerialName("hero_id") val heroId: Int? = null,
    val team: Int? = null,
    val order: Int? = null,
)

@Serializable
data class NamedTeamDto(
    @SerialName("team_id") val teamId: Long? = null,
    val name: String? = null,
)

@Serializable
data class MatchPlayerDto(
    @SerialName("account_id") val accountId: Long? = null,
    /** Official / pro nickname (same as profile header `name`). */
    val name: String? = null,
    val personaname: String? = null,
    @SerialName("hero_id") val heroId: Int? = null,
    val level: Int? = null,
    val kills: Int? = null,
    val deaths: Int? = null,
    val assists: Int? = null,
    @SerialName("last_hits") val lastHits: Int? = null,
    val denies: Int? = null,
    @SerialName("net_worth") val netWorth: Int? = null,
    val gold: Int? = null,
    @SerialName("gold_per_min") val goldPerMin: Int? = null,
    @SerialName("xp_per_min") val xpPerMin: Int? = null,
    @SerialName("item_0") val item0: Int? = null,
    @SerialName("item_1") val item1: Int? = null,
    @SerialName("item_2") val item2: Int? = null,
    @SerialName("item_3") val item3: Int? = null,
    @SerialName("item_4") val item4: Int? = null,
    @SerialName("item_5") val item5: Int? = null,
    @SerialName("isRadiant") val isRadiant: Boolean? = null,
    @SerialName("player_slot") val playerSlot: Int? = null,
)

@Serializable
data class ProMatchDto(
    @SerialName("match_id") val matchId: Long? = null,
    val duration: Int? = null,
    @SerialName("start_time") val startTime: Long? = null,
    @SerialName("radiant_team_id") val radiantTeamId: Long? = null,
    @SerialName("radiant_name") val radiantName: String? = null,
    @SerialName("dire_team_id") val direTeamId: Long? = null,
    @SerialName("dire_name") val direName: String? = null,
    val leagueid: Int? = null,
    @SerialName("league_name") val leagueName: String? = null,
    @SerialName("series_id") val seriesId: Long? = null,
    @SerialName("radiant_score") val radiantScore: Int? = null,
    @SerialName("dire_score") val direScore: Int? = null,
    @SerialName("radiant_win") val radiantWin: Boolean? = null,
)

@Serializable
data class LiveGameDto(
    @SerialName("match_id") val matchId: Long? = null,
    @SerialName("radiant_score") val radiantScore: Int? = null,
    @SerialName("dire_score") val direScore: Int? = null,
    @SerialName("radiant_lead") val radiantLead: Int? = null,
    @SerialName("game_time") val gameTime: Int? = null,
    @SerialName("team_name_radiant") val teamNameRadiant: String? = null,
    @SerialName("team_name_dire") val teamNameDire: String? = null,
    @SerialName("team_id_radiant") val teamIdRadiant: Long? = null,
    @SerialName("team_id_dire") val teamIdDire: Long? = null,
    @SerialName("team_logo_radiant")
    @Serializable(with = FlexibleStringSerializer::class)
    val teamLogoRadiant: String? = null,
    @SerialName("team_logo_dire")
    @Serializable(with = FlexibleStringSerializer::class)
    val teamLogoDire: String? = null,
    @SerialName("league_id") val leagueId: Int? = null,
    @SerialName("series_id") val seriesId: Long? = null,
    val spectators: Int? = null,
    val players: List<LivePlayerDto> = emptyList(),
)

@Serializable
data class LivePlayerDto(
    @SerialName("account_id") val accountId: Long? = null,
    val name: String? = null,
    @SerialName("hero_id") val heroId: Int? = null,
    val team: Int? = null,
)

@Serializable
data class HeroStatsDto(
    val id: Int? = null,
    val name: String? = null,
    @SerialName("localized_name") val localizedName: String? = null,
    @SerialName("primary_attr") val primaryAttr: String? = null,
    @SerialName("attack_type") val attackType: String? = null,
    val roles: List<String> = emptyList(),
    val img: String? = null,
    val icon: String? = null,
    @SerialName("base_health") val baseHealth: Int? = null,
    @SerialName("base_mana") val baseMana: Int? = null,
    @SerialName("base_str") val baseStr: Double? = null,
    @SerialName("base_agi") val baseAgi: Double? = null,
    @SerialName("base_int") val baseInt: Double? = null,
    @SerialName("move_speed") val moveSpeed: Int? = null,
    @SerialName("pro_pick") val proPick: Int? = null,
    @SerialName("pro_win") val proWin: Int? = null,
    @SerialName("1_pick") val pick1: Int? = null,
    @SerialName("1_win") val win1: Int? = null,
    @SerialName("2_pick") val pick2: Int? = null,
    @SerialName("2_win") val win2: Int? = null,
    @SerialName("3_pick") val pick3: Int? = null,
    @SerialName("3_win") val win3: Int? = null,
    @SerialName("4_pick") val pick4: Int? = null,
    @SerialName("4_win") val win4: Int? = null,
    @SerialName("5_pick") val pick5: Int? = null,
    @SerialName("5_win") val win5: Int? = null,
    @SerialName("6_pick") val pick6: Int? = null,
    @SerialName("6_win") val win6: Int? = null,
    @SerialName("7_pick") val pick7: Int? = null,
    @SerialName("7_win") val win7: Int? = null,
    @SerialName("8_pick") val pick8: Int? = null,
    @SerialName("8_win") val win8: Int? = null,
)

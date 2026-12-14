package com.dotacompanion.data.pandascore

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

interface PandaScoreApi {
    @GET("dota2/series/running")
    suspend fun getRunningSeries(
        @Query("per_page") perPage: Int = 30,
        @Query("sort") sort: String = "-begin_at",
    ): List<PsSerieDto>

    @GET("dota2/series/upcoming")
    suspend fun getUpcomingSeries(
        @Query("per_page") perPage: Int = 30,
        @Query("sort") sort: String = "begin_at",
    ): List<PsSerieDto>

    @GET("dota2/series/past")
    suspend fun getPastSeries(
        @Query("per_page") perPage: Int = 30,
        @Query("sort") sort: String = "-end_at",
    ): List<PsSerieDto>

    @GET("series/{id}")
    suspend fun getSerie(@Path("id") id: Long): PsSerieDto

    @GET("dota2/tournaments")
    suspend fun getSerieTournaments(
        @Query("filter[serie_id]") serieId: Long,
        @Query("per_page") perPage: Int = 50,
        @Query("sort") sort: String = "begin_at",
    ): List<PsTournamentDto>

    @GET("tournaments/{id}/standings")
    suspend fun getTournamentStandings(@Path("id") tournamentId: Long): List<PsStandingDto>

    @GET("dota2/matches")
    suspend fun getSerieMatches(
        @Query("filter[serie_id]") serieId: Long,
        @Query("per_page") perPage: Int = 100,
        @Query("sort") sort: String = "begin_at",
    ): List<PsMatchDto>

    @GET("dota2/matches/upcoming")
    suspend fun getUpcomingMatches(
        @Query("per_page") perPage: Int = 40,
        @Query("sort") sort: String = "begin_at",
    ): List<PsMatchDto>

    @GET("dota2/matches/running")
    suspend fun getRunningMatches(
        @Query("per_page") perPage: Int = 30,
    ): List<PsMatchDto>
}

@Serializable
data class PsSerieDto(
    val id: Long,
    val name: String? = null,
    @SerialName("full_name") val fullName: String? = null,
    @SerialName("begin_at") val beginAt: String? = null,
    @SerialName("end_at") val endAt: String? = null,
    val tier: String? = null,
    val league: PsLeagueDto? = null,
    val tournaments: List<PsTournamentRefDto> = emptyList(),
)

@Serializable
data class PsLeagueDto(
    val id: Long? = null,
    val name: String? = null,
    @SerialName("image_url") val imageUrl: String? = null,
)

@Serializable
data class PsTournamentRefDto(
    val id: Long,
    val name: String? = null,
    @SerialName("begin_at") val beginAt: String? = null,
    @SerialName("end_at") val endAt: String? = null,
    val prizepool: String? = null,
    val tier: String? = null,
    @SerialName("has_bracket") val hasBracket: Boolean? = null,
)

@Serializable
data class PsTournamentDto(
    val id: Long,
    val name: String? = null,
    @SerialName("begin_at") val beginAt: String? = null,
    @SerialName("end_at") val endAt: String? = null,
    val prizepool: String? = null,
    val tier: String? = null,
    @SerialName("has_bracket") val hasBracket: Boolean? = null,
    val teams: List<PsTeamDto> = emptyList(),
)

@Serializable
data class PsTeamDto(
    val id: Long,
    val name: String? = null,
    val acronym: String? = null,
    @SerialName("image_url") val imageUrl: String? = null,
)

@Serializable
data class PsStandingDto(
    val rank: Int? = null,
    val team: PsTeamDto? = null,
    val wins: Int? = null,
    val losses: Int? = null,
    val ties: Int? = null,
    val total: Int? = null,
)

@Serializable
data class PsMatchDto(
    val id: Long,
    val name: String? = null,
    val status: String? = null, // "not_started", "running", "finished", "canceled"
    @SerialName("begin_at") val beginAt: String? = null,
    @SerialName("scheduled_at") val scheduledAt: String? = null,
    @SerialName("number_of_games") val numberOfGames: Int? = null,
    @SerialName("tournament_id") val tournamentId: Long? = null,
    val tournament: PsTournamentRefDto? = null,
    val league: PsLeagueDto? = null,
    val serie: PsSerieRefDto? = null,
    val opponents: List<PsOpponentWrapperDto> = emptyList(),
    val results: List<PsResultDto> = emptyList(),
    @SerialName("winner_id") val winnerId: Long? = null,
)

@Serializable
data class PsSerieRefDto(
    val id: Long? = null,
    @SerialName("full_name") val fullName: String? = null,
)

@Serializable
data class PsOpponentWrapperDto(
    val type: String? = null,
    val opponent: PsTeamDto? = null,
)

@Serializable
data class PsResultDto(
    @SerialName("team_id") val teamId: Long? = null,
    val score: Int? = null,
)

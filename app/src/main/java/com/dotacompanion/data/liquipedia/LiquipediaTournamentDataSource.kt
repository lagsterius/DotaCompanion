package com.dotacompanion.data.liquipedia

import com.dotacompanion.BuildConfig
import com.dotacompanion.domain.model.DataSource
import com.dotacompanion.domain.model.MatchSummary
import com.dotacompanion.domain.model.StandingRow
import com.dotacompanion.domain.model.TeamSummary
import com.dotacompanion.domain.model.Tournament
import com.dotacompanion.domain.model.TournamentDetails
import com.dotacompanion.domain.model.TournamentStatus
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Liquipedia LPDB REST client. Requires LIQUIPEDIA_API_KEY in local.properties.
 * When the key is missing, [isAvailable] is false and OpenDota fallback is used.
 */
@Singleton
class LiquipediaTournamentDataSource @Inject constructor(
    private val client: OkHttpClient,
    private val json: Json,
) {
    fun isAvailable(): Boolean = BuildConfig.LIQUIPEDIA_API_KEY.isNotBlank()

    suspend fun getTournaments(
        status: TournamentStatus,
        pastLookbackDays: Int = 30,
    ): Result<List<Tournament>> =
        com.dotacompanion.data.opendota.runCatchingApi {
            val days = pastLookbackDays.coerceIn(7, 180)
            val cutoff = java.time.LocalDate.now().minusDays(days.toLong()).toString()
            val condition = when (status) {
                TournamentStatus.RUNNING -> "[[status::ongoing]]"
                TournamentStatus.UPCOMING -> "[[status::upcoming]]"
                TournamentStatus.PAST ->
                    "[[status::finished]] AND [[enddate::>$cutoff]]"
                TournamentStatus.UNKNOWN -> null
            }
            val order = when (status) {
                TournamentStatus.PAST -> "enddate DESC"
                TournamentStatus.UPCOMING -> "startdate ASC"
                else -> "startdate DESC"
            }
            val body = query(
                endpoint = "tournament",
                conditions = condition,
                order = order,
                limit = 50,
            )
            val parsed = json.decodeFromString(LpdbResponse.serializer(LpTournament.serializer()), body)
            parsed.result.orEmpty().map { it.toDomain(status) }
        }

    suspend fun getTournamentDetails(id: String): Result<TournamentDetails> =
        com.dotacompanion.data.opendota.runCatchingApi {
            val tournamentBody = query(
                endpoint = "tournament",
                conditions = "[[pageid::${id}]] OR [[name::${id}]]",
                limit = 1,
            )
            val tournament = json.decodeFromString(
                LpdbResponse.serializer(LpTournament.serializer()),
                tournamentBody,
            ).result.orEmpty().firstOrNull()
                ?: error("Tournament not found")

            val page = tournament.pagename ?: tournament.name
            val matchesBody = query(
                endpoint = "match",
                conditions = "[[parent::${page}]]",
                order = "date DESC",
                limit = 40,
            )
            val matches = json.decodeFromString(
                LpdbResponse.serializer(LpMatch.serializer()),
                matchesBody,
            ).result.orEmpty()

            val standingsBody = query(
                endpoint = "placement",
                conditions = "[[parent::${page}]]",
                order = "place ASC",
                limit = 32,
            )
            val placements = runCatching {
                json.decodeFromString(
                    LpdbResponse.serializer(LpPlacement.serializer()),
                    standingsBody,
                ).result.orEmpty()
            }.getOrDefault(emptyList())

            TournamentDetails(
                tournament = tournament.toDomain(TournamentStatus.UNKNOWN),
                teams = placements.mapNotNull { p ->
                    val name = p.participant ?: return@mapNotNull null
                    TeamSummary(id = name.hashCode().toLong(), name = name)
                }.distinctBy { it.name },
                matches = matches.map { it.toSummary() },
                standings = placements.map {
                    StandingRow(
                        place = it.place ?: "?",
                        teamName = it.participant ?: "—",
                        points = it.prizemoney,
                        prize = it.prizemoney,
                    )
                },
                bracketNote = tournament.liquipediatiertype,
            )
        }

    private fun query(
        endpoint: String,
        conditions: String?,
        order: String? = null,
        limit: Int = 50,
    ): String {
        val urlBuilder = "https://api.liquipedia.net/api/v3/$endpoint".toHttpUrl().newBuilder()
            .addQueryParameter("wiki", "dota2")
            .addQueryParameter("limit", limit.toString())
        if (!conditions.isNullOrBlank()) {
            urlBuilder.addQueryParameter("conditions", conditions)
        }
        if (!order.isNullOrBlank()) {
            urlBuilder.addQueryParameter("order", order)
        }
        val request = Request.Builder()
            .url(urlBuilder.build())
            .header("Authorization", "Bearer ${BuildConfig.LIQUIPEDIA_API_KEY}")
            .header("User-Agent", "DotaCompanion/1.0 (personal; non-commercial)")
            .header("Accept", "application/json")
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                error("Liquipedia HTTP ${response.code}")
            }
            return response.body?.string().orEmpty()
        }
    }
}

@Serializable
data class LpdbResponse<T>(
    val result: List<T>? = null,
)

@Serializable
data class LpTournament(
    val name: String? = null,
    val pagename: String? = null,
    val pageid: Long? = null,
    val status: String? = null,
    val startdate: String? = null,
    val enddate: String? = null,
    val prizepool: String? = null,
    val organizer: String? = null,
    val location: String? = null,
    val type: String? = null,
    val series: String? = null,
    val liquipediatier: String? = null,
    val liquipediatiertype: String? = null,
    val iconurl: String? = null,
)

fun LpTournament.toDomain(fallbackStatus: TournamentStatus): Tournament {
    val status = when (status?.lowercase()) {
        "ongoing", "running" -> TournamentStatus.RUNNING
        "upcoming" -> TournamentStatus.UPCOMING
        "finished", "completed" -> TournamentStatus.PAST
        else -> fallbackStatus
    }
    return Tournament(
        id = pageid?.toString() ?: pagename ?: name.orEmpty(),
        name = name ?: pagename ?: "Tournament",
        status = status,
        tier = liquipediatier,
        startDate = startdate,
        endDate = enddate,
        prizePool = prizepool,
        organizer = organizer,
        location = location,
        format = type,
        series = series,
        imageUrl = iconurl,
        liquipediaUrl = pagename?.let { "https://liquipedia.net/dota2/$it" },
        source = DataSource.LIQUIPEDIA,
    )
}

@Serializable
data class LpMatch(
    val date: String? = null,
    @SerialName("opponent1") val opponent1: String? = null,
    @SerialName("opponent2") val opponent2: String? = null,
    @SerialName("opponent1score") val opponent1score: String? = null,
    @SerialName("opponent2score") val opponent2score: String? = null,
    val winner: String? = null,
    val matchid: String? = null,
)

fun LpMatch.toSummary(): MatchSummary = MatchSummary(
    // Only real Steam/OpenDota match ids are navigable; never invent hash ids.
    matchId = matchid?.toLongOrNull()?.takeIf { it > 0L } ?: 0L,
    radiantName = opponent1,
    direName = opponent2,
    radiantScore = opponent1score?.toIntOrNull(),
    direScore = opponent2score?.toIntOrNull(),
    radiantWin = when (winner) {
        "1" -> true
        "2" -> false
        else -> null
    },
)

@Serializable
data class LpPlacement(
    val place: String? = null,
    val participant: String? = null,
    val prizemoney: String? = null,
)

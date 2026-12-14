package com.dotacompanion.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class Tournament(
    val id: String,
    val name: String,
    val status: TournamentStatus,
    val tier: String? = null,
    val startDate: String? = null,
    val endDate: String? = null,
    val prizePool: String? = null,
    val organizer: String? = null,
    val location: String? = null,
    val format: String? = null,
    val series: String? = null,
    /** Short event blurb from Liquipedia Event section. */
    val description: String? = null,
    val imageUrl: String? = null,
    val liquipediaUrl: String? = null,
    val source: DataSource = DataSource.OPENDOTA,
)

@Serializable
enum class TournamentStatus { PAST, RUNNING, UPCOMING, UNKNOWN }

@Serializable
enum class DataSource { LIQUIPEDIA, OPENDOTA, PANDASCORE }

@Serializable
data class TournamentDetails(
    val tournament: Tournament,
    val teams: List<TeamSummary> = emptyList(),
    val matches: List<MatchSummary> = emptyList(),
    val standings: List<StandingRow> = emptyList(),
    val bracket: List<BracketRound> = emptyList(),
    val bracketNote: String? = null,
)

@Serializable
enum class BracketLane { MAIN, UPPER, LOWER, GRAND_FINAL }

@Serializable
data class BracketRound(
    val name: String,
    val matches: List<BracketMatch> = emptyList(),
    val lane: BracketLane = BracketLane.MAIN,
)

@Serializable
data class BracketMatch(
    val id: String,
    val team1Id: Long? = null,
    val team2Id: Long? = null,
    val team1Name: String? = null,
    val team2Name: String? = null,
    val team1LogoUrl: String? = null,
    val team2LogoUrl: String? = null,
    val team1Score: Int? = null,
    val team2Score: Int? = null,
    val winner: Int? = null,
    val matchId: Long? = null,
    val startTime: Long? = null,
)

@Serializable
enum class StandingZone {
    ADVANCING_UPPER,
    ADVANCING_LOWER,
    ELIMINATED,
    UNDECIDED,
}

@Serializable
data class StandingRow(
    val place: String,
    val teamName: String,
    val teamId: String? = null,
    val logoUrl: String? = null,
    val matchesPlayed: Int? = null,
    val wins: Int? = null,
    val losses: Int? = null,
    val points: String? = null,
    val prize: String? = null,
    /** True = green qualify bar, false = red, null = none. */
    val advancing: Boolean? = null,
    val zone: StandingZone? = null,
)

@Serializable
data class TeamSummary(
    val id: Long,
    val name: String,
    val tag: String? = null,
    val logoUrl: String? = null,
    val rating: Double? = null,
    val wins: Int? = null,
    val losses: Int? = null,
    val favorite: Boolean = false,
)

@Serializable
data class TeamDetails(
    val summary: TeamSummary,
    val players: List<PlayerSummary> = emptyList(),
    val recentMatches: List<MatchSummary> = emptyList(),
    val heroes: List<HeroStat> = emptyList(),
)

@Serializable
data class PlayerSummary(
    val accountId: Long,
    val name: String,
    val avatarUrl: String? = null,
    val personaname: String? = null,
    val countryCode: String? = null,
    val isCurrent: Boolean = true,
    /** Position/role label when known (Carry, Mid, …). */
    val role: String? = null,
    val gamesPlayed: Int? = null,
    val wins: Int? = null,
    /** Immortal leaderboard place when known. */
    val leaderboardRank: Int? = null,
    val favorite: Boolean = false,
)

@Serializable
data class PlayerDetails(
    val summary: PlayerSummary,
    val wins: Int? = null,
    val losses: Int? = null,
    /** Steam medal code: tens = bracket (1–8), ones = stars (0–5). */
    val rankTier: Int? = null,
    /** Immortal leaderboard place when available. */
    val leaderboardRank: Int? = null,
    val recentMatches: List<MatchSummary> = emptyList(),
    val heroes: List<HeroStat> = emptyList(),
    val peers: List<PeerStat> = emptyList(),
)

@Serializable
data class PeerStat(
    val accountId: Long,
    val name: String,
    val withGames: Int,
    val withWin: Int,
    val avatarUrl: String? = null,
)

@Serializable
enum class LeaderboardRegion(val apiId: String) {
    AMERICAS("americas"),
    EUROPE("europe"),
    SE_ASIA("se_asia"),
    CHINA("china"),
}

@Serializable
data class LeaderboardEntry(
    val rank: Int,
    val name: String,
    val teamTag: String? = null,
    val teamId: Long? = null,
    val countryCode: String? = null,
    val accountId: Long? = null,
    val avatarUrl: String? = null,
)

@Serializable
data class RegionLeaderboard(
    val region: LeaderboardRegion,
    val updatedAt: Long? = null,
    val entries: List<LeaderboardEntry> = emptyList(),
)

@Serializable
enum class MatchLifecycle { PAST, LIVE, UPCOMING }

@Serializable
data class MatchSummary(
    val matchId: Long,
    val radiantName: String? = null,
    val direName: String? = null,
    val radiantTeamId: Long? = null,
    val direTeamId: Long? = null,
    val radiantLogoUrl: String? = null,
    val direLogoUrl: String? = null,
    val radiantScore: Int? = null,
    val direScore: Int? = null,
    val radiantWin: Boolean? = null,
    val duration: Int? = null,
    val startTime: Long? = null,
    val leagueName: String? = null,
    val seriesId: Long? = null,
    /** Aggregated series map wins when this row represents a BoX series. */
    val seriesRadiantWins: Int? = null,
    val seriesDireWins: Int? = null,
    val heroId: Int? = null,
    val kills: Int? = null,
    val deaths: Int? = null,
    val assists: Int? = null,
    val playerSlot: Int? = null,
    val lifecycle: MatchLifecycle = MatchLifecycle.PAST,
)

/** Granular push preferences; master switch is [notificationsMasterEnabled]. */
data class NotificationSettings(
    val masterEnabled: Boolean = true,
    val liveMatches: Boolean = true,
    val upcomingMatches: Boolean = true,
    val matchResults: Boolean = true,
    val favoriteOnly: Boolean = true,
    val pollIntervalMinutes: Int = 15,
)

@Serializable
data class MatchDetails(
    val summary: MatchSummary,
    val radiantTeamId: Long? = null,
    val direTeamId: Long? = null,
    val radiantLogoUrl: String? = null,
    val direLogoUrl: String? = null,
    val leagueId: Int? = null,
    val leagueName: String? = null,
    val seriesId: Long? = null,
    val radiantNetWorth: Int? = null,
    val direNetWorth: Int? = null,
    val bans: List<Int> = emptyList(),
    val players: List<MatchPlayer> = emptyList(),
)

@Serializable
data class MatchPlayer(
    val accountId: Long?,
    /** Official nick preferred; falls back to Steam persona. */
    val name: String,
    val personaname: String? = null,
    val heroId: Int,
    val level: Int? = null,
    val kills: Int,
    val deaths: Int,
    val assists: Int,
    val lastHits: Int? = null,
    val denies: Int? = null,
    val netWorth: Int?,
    val goldPerMin: Int?,
    val xpPerMin: Int?,
    val item0: Int?,
    val item1: Int?,
    val item2: Int?,
    val item3: Int?,
    val item4: Int?,
    val item5: Int?,
    val isRadiant: Boolean,
)

@Serializable
data class LiveGame(
    val matchId: Long?,
    val radiantScore: Int,
    val direScore: Int,
    val radiantLead: Int?,
    val gameTime: Int?,
    /** Epoch seconds when the series/map block started (wall-clock). */
    val startedAt: Long? = null,
    val radiantTeamName: String?,
    val direTeamName: String?,
    val radiantTeamId: Long?,
    val direTeamId: Long?,
    val radiantLogoUrl: String? = null,
    val direLogoUrl: String? = null,
    val leagueId: Int? = null,
    val leagueName: String? = null,
    val seriesId: Long? = null,
    val seriesRadiantWins: Int? = null,
    val seriesDireWins: Int? = null,
    val spectators: Int?,
    val buildingState: Int? = null,
    val players: List<LivePlayer> = emptyList(),
)

@Serializable
data class LivePlayer(
    val accountId: Long?,
    val name: String?,
    val heroId: Int?,
    val team: Int?,
)

@Serializable
data class NewsArticle(
    val id: String,
    val title: String,
    val summary: String?,
    val contentHtml: String? = null,
    val url: String,
    val publishedAt: Long,
    val source: NewsSource,
    val imageUrl: String? = null,
)

@Serializable
enum class NewsSource(
    val id: String,
    val displayName: String,
    val colorArgb: Long,
) {
    STEAM("steam", "Steam", 0xFF1B2838),
    DOTA_BLOG("dota_blog", "Dota Blog", 0xFFB91C1C),
    JOIN_DOTA("join_dota", "JoinDota", 0xFF059669),
    GOSU_GAMERS("gosu_gamers", "GosuGamers", 0xFFD97706);

    companion object {
        fun fromId(id: String): NewsSource? = entries.find { it.id == id }
    }
}

@Serializable
data class Hero(
    val id: Int,
    val name: String,
    val localizedName: String,
    val primaryAttr: String?,
    val attackType: String?,
    val roles: List<String> = emptyList(),
    val img: String? = null,
    val icon: String? = null,
    val baseHealth: Int? = null,
    val baseMana: Int? = null,
    val baseStr: Double? = null,
    val baseAgi: Double? = null,
    val baseInt: Double? = null,
    val moveSpeed: Int? = null,
    /** @deprecated Prefer [patchWinRate] / [overallWinRate]. */
    val winRate: Double? = null,
    /** Pub win rate across MMR brackets for the current patch. */
    val patchWinRate: Double? = null,
    /** Pro win rate when available, otherwise same as [patchWinRate]. */
    val overallWinRate: Double? = null,
    val pickRate: Double? = null,
    val abilities: List<HeroAbility> = emptyList(),
)

@Serializable
data class HeroAbility(
    val key: String,
    val name: String,
    val description: String?,
    val img: String?,
)

@Serializable
enum class ItemShopGroup {
    BASIC,
    UPGRADES,
    SECRET_SHOP,
    CONSUMABLES,
    NEUTRAL,
    ROSHAN,
    OTHER,
}

@Serializable
data class GameItem(
    val id: Int,
    val key: String,
    val name: String,
    val cost: Int?,
    val hint: List<String> = emptyList(),
    val img: String? = null,
    val notes: String? = null,
    val components: List<String>? = null,
    val attributes: List<String> = emptyList(),
    val abilities: List<ItemAbility> = emptyList(),
    val lore: String? = null,
    val cooldown: Double? = null,
    val manaCost: Int? = null,
    /** OpenDota "qual" (component, common, secret_shop, consumable, …). */
    val qual: String? = null,
    val shopGroup: ItemShopGroup = ItemShopGroup.OTHER,
)

@Serializable
data class ItemAbility(
    val type: String?,
    val title: String,
    val description: String?,
)

@Serializable
data class PatchNoteLine(
    val text: String,
    val indent: Int = 1,
    val info: String? = null,
    val aghanims: String? = null,
)

@Serializable
data class PatchSection(
    val title: String,
    val notes: List<PatchNoteLine> = emptyList(),
)

@Serializable
data class PatchAbilityChange(
    val abilityId: Int? = null,
    val name: String? = null,
    val imageUrl: String? = null,
    val notes: List<PatchNoteLine> = emptyList(),
)

@Serializable
data class PatchEntityChange(
    val id: Int? = null,
    val key: String,
    val name: String,
    val imageUrl: String? = null,
    val notes: List<PatchNoteLine> = emptyList(),
    val abilities: List<PatchAbilityChange> = emptyList(),
)

@Serializable
data class PatchNotes(
    val patch: String,
    val version: String?,
    val timestamp: Long? = null,
    val generalSections: List<PatchSection> = emptyList(),
    val heroes: List<PatchHeroChange> = emptyList(),
    val items: List<PatchEntityChange> = emptyList(),
    val neutralItems: List<PatchEntityChange> = emptyList(),
    val neutralCreeps: List<PatchEntityChange> = emptyList(),
)

@Serializable
data class PatchHeroChange(
    val key: String,
    val heroId: Int?,
    val name: String?,
    val imageUrl: String? = null,
    val general: List<PatchNoteLine> = emptyList(),
    val talents: List<PatchNoteLine> = emptyList(),
    val abilities: List<PatchAbilityChange> = emptyList(),
)

@Serializable
data class PatchIndexEntry(
    val patch: String,
    val version: String?,
    val timestamp: Long? = null,
    val heroesChanged: Int? = null,
    val itemsChanged: Int? = null,
)

@Serializable
data class HeroStat(
    val heroId: Int,
    val games: Int,
    val wins: Int,
)

sealed interface UiError {
    data object Network : UiError
    data object RateLimit : UiError
    data class Message(val text: String) : UiError
}

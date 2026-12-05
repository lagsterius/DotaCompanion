package com.dotacompanion.data.opendota

import com.dotacompanion.domain.model.DataSource
import com.dotacompanion.domain.model.GameItem
import com.dotacompanion.domain.model.Hero
import com.dotacompanion.domain.model.HeroStat
import com.dotacompanion.domain.model.LiveGame
import com.dotacompanion.domain.model.LivePlayer
import com.dotacompanion.domain.model.MatchDetails
import com.dotacompanion.domain.model.MatchPlayer
import com.dotacompanion.domain.model.MatchLifecycle
import com.dotacompanion.domain.model.MatchSummary
import com.dotacompanion.domain.model.PeerStat
import com.dotacompanion.domain.model.PlayerSummary
import com.dotacompanion.domain.model.TeamSummary
import com.dotacompanion.domain.model.Tournament
import com.dotacompanion.domain.model.TournamentStatus
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

private const val CDN = "https://cdn.cloudflare.steamstatic.com"

fun LeagueDto.toTournament(status: TournamentStatus): Tournament = Tournament(
    id = (leagueid ?: 0).toString(),
    name = name ?: "League ${leagueid}",
    status = status,
    tier = tier,
    source = DataSource.OPENDOTA,
)

fun TeamDto.toSummary(): TeamSummary = TeamSummary(
    id = teamId ?: 0L,
    name = name ?: "Team ${teamId}",
    tag = tag,
    logoUrl = logoUrl,
    rating = rating,
    wins = wins,
    losses = losses,
)

fun TeamPlayerDto.toSummary(): PlayerSummary = PlayerSummary(
    accountId = accountId ?: 0L,
    name = name?.takeIf { it.isNotBlank() } ?: "Player ${accountId}",
    isCurrent = isCurrent == true,
    gamesPlayed = gamesPlayed,
    wins = wins,
)

fun fantasyRoleLabel(role: Int?): String? = when (role) {
    1 -> "Carry"
    2 -> "Mid"
    3 -> "Offlane"
    4 -> "Support"
    5 -> "Hard Support"
    else -> null
}

/** Same display name rules as the player detail card. */
fun playerDisplayName(
    officialName: String?,
    personaname: String?,
    fallback: String,
): String = officialName?.takeIf { it.isNotBlank() }
    ?: personaname?.takeIf { it.isNotBlank() }
    ?: fallback

fun TeamMatchDto.toSummary(teamName: String): MatchSummary {
    val isRadiant = radiant == true
    return MatchSummary(
        matchId = matchId ?: 0L,
        radiantName = if (isRadiant) teamName else opposingTeamName,
        direName = if (isRadiant) opposingTeamName else teamName,
        radiantScore = radiantScore,
        direScore = direScore,
        radiantWin = radiantWin,
        duration = duration,
        startTime = startTime,
        leagueName = leagueName,
    )
}

fun LeagueMatchDto.toSummary(lifecycle: MatchLifecycle = MatchLifecycle.PAST): MatchSummary = MatchSummary(
    matchId = matchId ?: 0L,
    radiantName = radiantName,
    direName = direName,
    radiantScore = radiantScore,
    direScore = direScore,
    radiantWin = radiantWin,
    duration = duration,
    startTime = startTime,
    leagueName = leagueName,
    lifecycle = lifecycle,
)

fun TeamHeroDto.toStat(): HeroStat = HeroStat(
    heroId = heroId ?: 0,
    games = gamesPlayed ?: 0,
    wins = wins ?: 0,
)

fun PlayerDto.toSummary(): PlayerSummary {
    val p = profile
    return PlayerSummary(
        accountId = p?.accountId ?: 0L,
        name = playerDisplayName(p?.name, p?.personaname, "Player"),
        avatarUrl = p?.avatarfull,
        personaname = p?.personaname,
        countryCode = p?.countryCode,
    )
}

fun PlayerMatchDto.toSummary(): MatchSummary = MatchSummary(
    matchId = matchId ?: 0L,
    duration = duration,
    startTime = startTime,
    radiantWin = radiant_win,
    heroId = heroId,
    kills = kills,
    deaths = deaths,
    assists = assists,
    playerSlot = playerSlot,
)

fun PlayerHeroDto.toStat(): HeroStat = HeroStat(
    heroId = heroId ?: 0,
    games = games ?: 0,
    wins = win ?: 0,
)

fun PeerDto.toStat(): PeerStat = PeerStat(
    accountId = accountId ?: 0L,
    name = personaname ?: "Player",
    withGames = withGames ?: 0,
    withWin = withWin ?: 0,
    avatarUrl = avatarfull,
)

fun MatchDto.toDetails(): MatchDetails {
    val radiant = radiantName ?: radiantTeam?.name
    val dire = direName ?: direTeam?.name
    val radiantId = radiantTeamId ?: radiantTeam?.teamId
    val direId = direTeamId ?: direTeam?.teamId
    val mappedPlayers = players.map { it.toMatchPlayer() }
    return MatchDetails(
        summary = MatchSummary(
            matchId = matchId ?: 0L,
            radiantName = radiant,
            direName = dire,
            radiantScore = radiantScore,
            direScore = direScore,
            radiantWin = radiantWin,
            duration = duration,
            startTime = startTime,
            leagueName = league?.name,
        ),
        radiantTeamId = radiantId,
        direTeamId = direId,
        radiantLogoUrl = teamLogoUrl(radiantId, null),
        direLogoUrl = teamLogoUrl(direId, null),
        leagueName = league?.name,
        radiantNetWorth = mappedPlayers.filter { it.isRadiant }.sumOf { it.netWorth ?: 0 },
        direNetWorth = mappedPlayers.filter { !it.isRadiant }.sumOf { it.netWorth ?: 0 },
        bans = picksBans.filter { it.isPick == false }.mapNotNull { it.heroId },
        players = mappedPlayers,
    )
}

fun MatchPlayerDto.toMatchPlayer(): MatchPlayer {
    val radiant = isRadiant ?: ((playerSlot ?: 0) < 128)
    return MatchPlayer(
        accountId = accountId,
        personaname = personaname,
        heroId = heroId ?: 0,
        level = level,
        kills = kills ?: 0,
        deaths = deaths ?: 0,
        assists = assists ?: 0,
        lastHits = lastHits,
        denies = denies,
        netWorth = netWorth,
        goldPerMin = goldPerMin,
        xpPerMin = xpPerMin,
        item0 = item0,
        item1 = item1,
        item2 = item2,
        item3 = item3,
        item4 = item4,
        item5 = item5,
        isRadiant = radiant,
    )
}

fun teamLogoUrl(teamId: Long?, ugcId: String?): String? {
    if (teamId != null && teamId > 0L) {
        return "https://steamcdn-a.akamaihd.net/apps/dota2/images/team_logos/$teamId.png"
    }
    val ugc = ugcId?.takeIf { it.isNotBlank() && it != "0" } ?: return null
    return "https://cdn.steamusercontent.com/ugc/$ugc/"
}

fun LiveGameDto.toDomain(
    leagueName: String? = null,
    seriesRadiantWins: Int? = null,
    seriesDireWins: Int? = null,
): LiveGame = LiveGame(
    matchId = matchId,
    radiantScore = radiantScore ?: 0,
    direScore = direScore ?: 0,
    radiantLead = radiantLead,
    gameTime = gameTime,
    radiantTeamName = teamNameRadiant,
    direTeamName = teamNameDire,
    radiantTeamId = teamIdRadiant?.takeIf { it > 0 },
    direTeamId = teamIdDire?.takeIf { it > 0 },
    radiantLogoUrl = teamLogoUrl(teamIdRadiant, teamLogoRadiant),
    direLogoUrl = teamLogoUrl(teamIdDire, teamLogoDire),
    leagueId = leagueId?.takeIf { it > 0 },
    leagueName = leagueName,
    seriesId = seriesId?.takeIf { it > 0 },
    seriesRadiantWins = seriesRadiantWins,
    seriesDireWins = seriesDireWins,
    spectators = spectators,
    players = players.map {
        LivePlayer(it.accountId, it.name, it.heroId, it.team)
    },
)

fun HeroStatsDto.toHero(): Hero {
    val picks = (pick8 ?: 0) + (pick1 ?: 0)
    val wins = (win8 ?: 0) + (win1 ?: 0)
    val proPicks = proPick ?: 0
    val proWins = proWin ?: 0
    val winRate = when {
        proPicks > 0 -> proWins.toDouble() / proPicks
        picks > 0 -> wins.toDouble() / picks
        else -> null
    }
    return Hero(
        id = id ?: 0,
        name = name ?: "",
        localizedName = localizedName ?: name ?: "Hero",
        primaryAttr = primaryAttr,
        attackType = attackType,
        roles = roles,
        img = img?.let { if (it.startsWith("http")) it else CDN + it },
        icon = icon?.let { if (it.startsWith("http")) it else CDN + it },
        baseHealth = baseHealth,
        baseMana = baseMana,
        baseStr = baseStr,
        baseAgi = baseAgi,
        baseInt = baseInt,
        moveSpeed = moveSpeed,
        winRate = winRate,
    )
}

fun JsonObject.toGameItems(): List<GameItem> = entries.mapNotNull { (key, value) ->
    runCatching {
        val obj = value as? JsonObject ?: return@mapNotNull null
        val id = obj["id"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
        val name = obj["dname"]?.jsonPrimitive?.contentOrNull ?: key
        val cost = obj["cost"]?.jsonPrimitive?.intOrNull
        val img = obj["img"]?.jsonPrimitive?.contentOrNull?.let {
            if (it.startsWith("http")) it else CDN + it
        }
        val notesEl = obj["notes"]
        val notes = when (notesEl) {
            is kotlinx.serialization.json.JsonPrimitive -> notesEl.contentOrNull
            is kotlinx.serialization.json.JsonArray -> notesEl.mapNotNull { it.jsonPrimitive.contentOrNull }
                .joinToString("\n")
                .ifBlank { null }
            else -> null
        }
        val hints = (obj["hint"] as? kotlinx.serialization.json.JsonArray)
            ?.mapNotNull { it.jsonPrimitive.contentOrNull }
            .orEmpty()
        val components = (obj["components"] as? kotlinx.serialization.json.JsonArray)
            ?.mapNotNull { it.jsonPrimitive.contentOrNull }
        val created = obj["created"]?.jsonPrimitive?.booleanOrNull
        if (created == false && cost == null && name == key) return@mapNotNull null
        // Skip recipe/hidden stubs without a display name.
        if (name.isBlank() || name == key && cost == null) return@mapNotNull null
        GameItem(
            id = id,
            key = key,
            name = name,
            cost = cost,
            hint = hints,
            img = img,
            notes = notes,
            components = components,
        )
    }.getOrNull()
}.sortedBy { it.name }


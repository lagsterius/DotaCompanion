package com.dotacompanion.data.opendota

import com.dotacompanion.domain.model.DataSource
import com.dotacompanion.domain.model.GameItem
import com.dotacompanion.domain.model.Hero
import com.dotacompanion.domain.model.HeroStat
import com.dotacompanion.domain.model.ItemShopGroup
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
import kotlinx.serialization.json.doubleOrNull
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

fun TeamMatchDto.toSummary(teamId: Long, teamName: String): MatchSummary {
    val isRadiant = radiant == true
    val radiantId = if (isRadiant) teamId.takeIf { it > 0 } else opposingTeamId?.takeIf { it > 0 }
    val direId = if (isRadiant) opposingTeamId?.takeIf { it > 0 } else teamId.takeIf { it > 0 }
    return MatchSummary(
        matchId = matchId ?: 0L,
        radiantName = if (isRadiant) teamName else opposingTeamName,
        direName = if (isRadiant) opposingTeamName else teamName,
        radiantTeamId = radiantId,
        direTeamId = direId,
        radiantLogoUrl = teamLogoUrl(radiantId, null),
        direLogoUrl = teamLogoUrl(direId, null),
        radiantScore = radiantScore,
        direScore = direScore,
        radiantWin = radiantWin,
        duration = duration,
        startTime = startTime,
        leagueName = leagueName,
        lifecycle = MatchLifecycle.PAST,
    )
}

fun LeagueMatchDto.toSummary(lifecycle: MatchLifecycle = MatchLifecycle.PAST): MatchSummary {
    val radiantId = radiantTeamId?.takeIf { it > 0 }
    val direId = direTeamId?.takeIf { it > 0 }
    return MatchSummary(
        matchId = matchId ?: 0L,
        radiantName = radiantName,
        direName = direName,
        radiantTeamId = radiantId,
        direTeamId = direId,
        radiantLogoUrl = teamLogoUrl(radiantId, null),
        direLogoUrl = teamLogoUrl(direId, null),
        radiantScore = radiantScore,
        direScore = direScore,
        radiantWin = radiantWin,
        duration = duration,
        startTime = startTime,
        leagueName = leagueName,
        seriesId = seriesId?.takeIf { it > 0 },
        lifecycle = lifecycle,
    )
}

fun ProMatchDto.toSummary(): MatchSummary {
    val radiantId = radiantTeamId?.takeIf { it > 0 }
    val direId = direTeamId?.takeIf { it > 0 }
    return MatchSummary(
        matchId = matchId ?: 0L,
        radiantName = radiantName,
        direName = direName,
        radiantTeamId = radiantId,
        direTeamId = direId,
        radiantLogoUrl = teamLogoUrl(radiantId, null),
        direLogoUrl = teamLogoUrl(direId, null),
        radiantScore = radiantScore,
        direScore = direScore,
        radiantWin = radiantWin,
        duration = duration,
        startTime = startTime,
        leagueName = leagueName,
        seriesId = seriesId?.takeIf { it > 0 },
        lifecycle = MatchLifecycle.PAST,
    )
}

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

fun PeerDto.toStat(officialName: String? = null): PeerStat = PeerStat(
    accountId = accountId ?: 0L,
    name = playerDisplayName(officialName, personaname, "Player"),
    withGames = withGames ?: 0,
    withWin = withWin ?: 0,
    avatarUrl = avatarfull,
)

fun MatchDto.toDetails(
    proNameByAccount: Map<Long, String> = emptyMap(),
): MatchDetails {
    val radiant = radiantName ?: radiantTeam?.name
    val dire = direName ?: direTeam?.name
    val radiantId = radiantTeamId ?: radiantTeam?.teamId
    val direId = direTeamId ?: direTeam?.teamId
    val mappedPlayers = players.map { dto ->
        val fromPro = dto.accountId?.let { proNameByAccount[it] }
        dto.toMatchPlayer(officialNameOverride = fromPro)
    }
    val series = seriesId?.takeIf { it > 0 }
    return MatchDetails(
        summary = MatchSummary(
            matchId = matchId ?: 0L,
            radiantName = radiant,
            direName = dire,
            radiantTeamId = radiantId,
            direTeamId = direId,
            radiantScore = radiantScore,
            direScore = direScore,
            radiantWin = radiantWin,
            duration = duration,
            startTime = startTime,
            leagueName = league?.name,
            seriesId = series,
        ),
        radiantTeamId = radiantId,
        direTeamId = direId,
        radiantLogoUrl = teamLogoUrl(radiantId, null),
        direLogoUrl = teamLogoUrl(direId, null),
        leagueId = (leagueId ?: league?.leagueId)?.takeIf { it > 0 },
        leagueName = league?.name,
        seriesId = series,
        radiantNetWorth = mappedPlayers.filter { it.isRadiant }.sumOf { it.netWorth ?: 0 },
        direNetWorth = mappedPlayers.filter { !it.isRadiant }.sumOf { it.netWorth ?: 0 },
        bans = picksBans.filter { it.isPick == false }.mapNotNull { it.heroId },
        players = mappedPlayers,
    )
}

fun MatchPlayerDto.toMatchPlayer(
    officialNameOverride: String? = null,
): MatchPlayer {
    val radiant = isRadiant ?: ((playerSlot ?: 0) < 128)
    return MatchPlayer(
        accountId = accountId,
        name = playerDisplayName(
            officialName = officialNameOverride ?: name,
            personaname = personaname,
            fallback = "Anonymous",
        ),
        personaname = personaname,
        heroId = heroId ?: 0,
        level = level,
        kills = kills ?: 0,
        deaths = deaths ?: 0,
        assists = assists ?: 0,
        lastHits = lastHits,
        denies = denies,
        netWorth = netWorth ?: gold,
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

/**
 * Live Steam payloads expose `team_logo_*` as bare UGC file ids (no content hash).
 * Those cannot be loaded as `…/ugc/{id}/` — OpenDota `/teams/{id}.logo_url` has the full URL.
 * Valve CDN by team id works only for a subset of teams.
 */
fun teamLogoUrl(teamId: Long?, ugcOrUrl: String?): String? {
    val raw = ugcOrUrl?.trim()?.takeIf { it.isNotBlank() && it != "0" }
    if (raw != null && (raw.startsWith("http://", ignoreCase = true) ||
            raw.startsWith("https://", ignoreCase = true))
    ) {
        return raw
    }
    if (teamId != null && teamId > 0L) {
        return "https://steamcdn-a.akamaihd.net/apps/dota2/images/team_logos/$teamId.png"
    }
    return null
}

fun LiveGameDto.toDomain(
    leagueName: String? = null,
    seriesRadiantWins: Int? = null,
    seriesDireWins: Int? = null,
    radiantLogoOverride: String? = null,
    direLogoOverride: String? = null,
    startedAt: Long? = null,
): LiveGame = LiveGame(
    matchId = matchId,
    radiantScore = radiantScore ?: 0,
    direScore = direScore ?: 0,
    radiantLead = radiantLead,
    gameTime = gameTime,
    startedAt = startedAt,
    radiantTeamName = teamNameRadiant,
    direTeamName = teamNameDire,
    radiantTeamId = teamIdRadiant?.takeIf { it > 0 },
    direTeamId = teamIdDire?.takeIf { it > 0 },
    radiantLogoUrl = radiantLogoOverride
        ?: teamLogoUrl(teamIdRadiant, teamLogoRadiant),
    direLogoUrl = direLogoOverride
        ?: teamLogoUrl(teamIdDire, teamLogoDire),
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
    val pubPicks = listOfNotNull(pick1, pick2, pick3, pick4, pick5, pick6, pick7, pick8).sum()
    val pubWins = listOfNotNull(win1, win2, win3, win4, win5, win6, win7, win8).sum()
    val proPicks = proPick ?: 0
    val proWins = proWin ?: 0
    val patchWinRate = if (pubPicks > 0) pubWins.toDouble() / pubPicks else null
    val overallWinRate = when {
        proPicks > 0 -> proWins.toDouble() / proPicks
        else -> patchWinRate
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
        winRate = overallWinRate ?: patchWinRate,
        patchWinRate = patchWinRate,
        overallWinRate = overallWinRate,
    )
}

private val RoshanItemKeys = setOf(
    "aegis",
    "cheese",
    "refresher_shard",
    "aghanims_blessing",
    "aghanims_blessing_roshan",
    "ultimate_scepter_roshan",
    "ultimate_scepter_2",
)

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
        val attributes = (obj["attrib"] as? kotlinx.serialization.json.JsonArray)
            ?.mapNotNull { el ->
                val a = el as? JsonObject ?: return@mapNotNull null
                val display = a["display"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val attrValue = a["value"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                display.replace("{value}", attrValue)
            }
            .orEmpty()
        val abilities = (obj["abilities"] as? kotlinx.serialization.json.JsonArray)
            ?.mapNotNull { el ->
                val a = el as? JsonObject ?: return@mapNotNull null
                val title = a["title"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                com.dotacompanion.domain.model.ItemAbility(
                    type = a["type"]?.jsonPrimitive?.contentOrNull,
                    title = title,
                    description = a["description"]?.jsonPrimitive?.contentOrNull,
                )
            }
            .orEmpty()
        val lore = obj["lore"]?.jsonPrimitive?.contentOrNull
        val cooldown = obj["cd"]?.jsonPrimitive?.doubleOrNull
            ?: obj["cd"]?.jsonPrimitive?.intOrNull?.toDouble()
        val manaCost = obj["mc"]?.jsonPrimitive?.intOrNull
        val qual = obj["qual"]?.jsonPrimitive?.contentOrNull
        val recipeFlag = obj["recipe"]?.jsonPrimitive?.intOrNull == 1 ||
            obj["recipe"]?.jsonPrimitive?.booleanOrNull == true
        val created = obj["created"]?.jsonPrimitive?.booleanOrNull
        if (created == false && cost == null && name == key) return@mapNotNull null
        // Skip recipes and empty stubs.
        if (recipeFlag || key.startsWith("recipe_") || name.startsWith("Recipe:", ignoreCase = true)) {
            return@mapNotNull null
        }
        if (name.isBlank() || name == key && cost == null) return@mapNotNull null
        val group = classifyItemGroup(key = key, qual = qual, cost = cost)
        GameItem(
            id = id,
            key = key,
            name = name,
            cost = cost,
            hint = hints,
            img = img,
            notes = notes,
            components = components,
            attributes = attributes,
            abilities = abilities,
            lore = lore,
            cooldown = cooldown,
            manaCost = manaCost,
            qual = qual,
            shopGroup = group,
        )
    }.getOrNull()
}.sortedBy { it.name }

private fun classifyItemGroup(key: String, qual: String?, cost: Int?): ItemShopGroup {
    val q = qual?.lowercase().orEmpty()
    val k = key.lowercase()
    return when {
        k in RoshanItemKeys || k.contains("roshan") -> ItemShopGroup.ROSHAN
        q == "consumable" || k in setOf(
            "tango", "clarity", "faerie_fire", "enchanted_mango", "flask", "dust",
            "ward_observer", "ward_sentry", "smoke_of_deceit", "tome_of_knowledge", "blood_grenade",
        ) -> ItemShopGroup.CONSUMABLES
        q == "secret_shop" -> ItemShopGroup.SECRET_SHOP
        q == "component" -> ItemShopGroup.BASIC
        k.startsWith("neutral_") || q.contains("neutral") -> ItemShopGroup.NEUTRAL
        // Neutrals typically have no shop cost in constants.
        (cost == null || cost == 0) && q.isBlank() -> ItemShopGroup.NEUTRAL
        q in setOf("common", "rare", "epic", "artifact", "legendary") || (cost ?: 0) > 0 ->
            ItemShopGroup.UPGRADES
        else -> ItemShopGroup.OTHER
    }
}


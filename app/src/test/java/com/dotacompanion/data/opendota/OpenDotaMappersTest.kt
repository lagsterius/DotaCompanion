package com.dotacompanion.data.opendota

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OpenDotaMappersTest {

    @Test
    fun `teamLogoUrl prefers explicit http url and falls back to Valve CDN`() {
        assertEquals(
            "https://example.com/logo.png",
            teamLogoUrl(123L, "https://example.com/logo.png"),
        )
        assertEquals(
            "https://steamcdn-a.akamaihd.net/apps/dota2/images/team_logos/123.png",
            teamLogoUrl(123L, "987654321"),
        )
        assertNull(teamLogoUrl(null, null))
        assertNull(teamLogoUrl(0L, "0"))
    }

    @Test
    fun `playerDisplayName prefers official name over personaname and fallback`() {
        assertEquals("Yatoro", playerDisplayName("Yatoro", "pubnick", "Player"))
        assertEquals("pubnick", playerDisplayName("  ", "pubnick", "Player"))
        assertEquals("Player", playerDisplayName(null, "", "Player"))
    }

    @Test
    fun `MatchDto toDetails populates leagueId and pro names`() {
        val dto = MatchDto(
            matchId = 777L,
            leagueId = 15000,
            league = LeagueRefDto(name = "DreamLeague", leagueId = 15000),
            seriesId = 900L,
            radiantWin = true,
            players = listOf(
                MatchPlayerDto(
                    accountId = 42L,
                    personaname = "random_pub",
                    heroId = 1,
                    playerSlot = 0,
                    kills = 10,
                    deaths = 1,
                    assists = 5,
                ),
            ),
        )
        val details = dto.toDetails(proNameByAccount = mapOf(42L to "Collapse"))
        assertEquals(15000, details.leagueId)
        assertEquals("DreamLeague", details.leagueName)
        assertEquals("Collapse", details.players.first().name)
    }
}

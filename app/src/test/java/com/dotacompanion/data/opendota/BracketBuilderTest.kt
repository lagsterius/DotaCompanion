package com.dotacompanion.data.opendota

import com.dotacompanion.domain.model.BracketLane
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BracketBuilderTest {

    @Test
    fun `single elimination tree built when later series match winners`() {
        val matches = listOf(
            // Semi 1: Team A beats Team B (2-0)
            LeagueMatchDto(
                matchId = 1,
                seriesId = 101,
                startTime = 1000,
                duration = 2000,
                radiantTeamId = 1,
                radiantName = "Team A",
                direTeamId = 2,
                direName = "Team B",
                radiantWin = true,
            ),
            LeagueMatchDto(
                matchId = 2,
                seriesId = 101,
                startTime = 2000,
                duration = 2100,
                radiantTeamId = 2,
                radiantName = "Team B",
                direTeamId = 1,
                direName = "Team A",
                radiantWin = false,
            ),
            // Semi 2: Team C beats Team D (1-0)
            LeagueMatchDto(
                matchId = 3,
                seriesId = 102,
                startTime = 3000,
                duration = 2200,
                radiantTeamId = 3,
                radiantName = "Team C",
                direTeamId = 4,
                direName = "Team D",
                radiantWin = true,
            ),
            // Final: Team A vs Team C -> Team C wins
            LeagueMatchDto(
                matchId = 4,
                seriesId = 103,
                startTime = 4000,
                duration = 2500,
                radiantTeamId = 1,
                radiantName = "Team A",
                direTeamId = 3,
                direName = "Team C",
                radiantWin = false,
            ),
        )

        val rounds = BracketBuilder.fromLeagueMatches(matches)
        assertEquals(2, rounds.size)
        assertEquals("Semifinals", rounds[0].name)
        assertEquals(2, rounds[0].matches.size)
        assertEquals(2, rounds[0].matches[0].team1Score)
        assertEquals(0, rounds[0].matches[0].team2Score)
        assertEquals("Final", rounds[1].name)
        assertEquals(BracketLane.GRAND_FINAL, rounds[1].lane)
        assertEquals(1, rounds[1].matches.size)
        assertEquals(2, rounds[1].matches[0].winner)
    }

    @Test
    fun `non-tree group stage preserves all real series without dropping`() {
        // 3 round-robin series where 3rd series is between two losers/unrelated teams
        val matches = listOf(
            LeagueMatchDto(
                matchId = 10,
                seriesId = 201,
                startTime = 1000,
                duration = 1800,
                radiantTeamId = 1,
                radiantName = "Alpha",
                direTeamId = 2,
                direName = "Beta",
                radiantWin = true,
            ),
            LeagueMatchDto(
                matchId = 11,
                seriesId = 202,
                startTime = 2000,
                duration = 1800,
                radiantTeamId = 3,
                radiantName = "Gamma",
                direTeamId = 4,
                direName = "Delta",
                radiantWin = true,
            ),
            LeagueMatchDto(
                matchId = 12,
                seriesId = 203,
                startTime = 3000,
                duration = 1800,
                radiantTeamId = 2,
                radiantName = "Beta",
                direTeamId = 4,
                direName = "Delta",
                radiantWin = false,
            ),
        )

        val rounds = BracketBuilder.fromLeagueMatches(matches)
        val allMatches = rounds.flatMap { it.matches }
        assertEquals(3, allMatches.size)
        assertTrue(allMatches.any { it.id == "series-203" })
    }

    @Test
    fun `multi-stage tournament splits group stage and playoff tree by time gap`() {
        val day1 = 1_700_000_000L
        val day3 = day1 + 48 * 3600L // 48h gap -> separate stage
        val matches = listOf(
            // Group Stage (day 1)
            LeagueMatchDto(
                matchId = 1, seriesId = 301, startTime = day1, duration = 1800,
                radiantTeamId = 1, radiantName = "Team A", direTeamId = 2, direName = "Team B", radiantWin = true,
            ),
            LeagueMatchDto(
                matchId = 2, seriesId = 302, startTime = day1 + 3600, duration = 1800,
                radiantTeamId = 3, radiantName = "Team C", direTeamId = 4, direName = "Team D", radiantWin = true,
            ),
            // Playoffs (day 3): 2 semis + 1 final
            LeagueMatchDto(
                matchId = 3, seriesId = 303, startTime = day3, duration = 2000,
                radiantTeamId = 1, radiantName = "Team A", direTeamId = 4, direName = "Team D", radiantWin = true,
            ),
            LeagueMatchDto(
                matchId = 4, seriesId = 304, startTime = day3 + 3600, duration = 2000,
                radiantTeamId = 3, radiantName = "Team C", direTeamId = 2, direName = "Team B", radiantWin = true,
            ),
            LeagueMatchDto(
                matchId = 5, seriesId = 305, startTime = day3 + 7200, duration = 2200,
                radiantTeamId = 1, radiantName = "Team A", direTeamId = 3, direName = "Team C", radiantWin = false,
            ),
        )
        val logos = mapOf(1L to "https://cdn/a.png", 3L to "https://cdn/c.png")
        val rounds = BracketBuilder.fromLeagueMatches(matches, logos)
        assertEquals(3, rounds.size) // Group Stage, Semifinals, Final
        assertEquals("Group Stage", rounds[0].name)
        assertEquals("Semifinals", rounds[1].name)
        assertEquals("Final", rounds[2].name)
        assertEquals("https://cdn/a.png", rounds[2].matches.first().team1LogoUrl)
        assertEquals("https://cdn/c.png", rounds[2].matches.first().team2LogoUrl)
    }
}

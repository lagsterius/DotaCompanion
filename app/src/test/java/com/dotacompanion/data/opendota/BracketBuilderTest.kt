package com.dotacompanion.data.opendota

import com.dotacompanion.domain.model.BracketLane
import com.dotacompanion.domain.model.StandingRow
import com.dotacompanion.domain.model.StandingZone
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

    @Test
    fun `double elimination separates upper bracket, lower bracket, and grand final`() {
        val t0 = 1_700_000_000L
        val matches = listOf(
            // UB Semi 1: A beats B
            LeagueMatchDto(matchId = 1, seriesId = 401, startTime = t0, duration = 1800,
                radiantTeamId = 1, radiantName = "A", direTeamId = 2, direName = "B", radiantWin = true),
            // UB Semi 2: C beats D
            LeagueMatchDto(matchId = 2, seriesId = 402, startTime = t0 + 1000, duration = 1800,
                radiantTeamId = 3, radiantName = "C", direTeamId = 4, direName = "D", radiantWin = true),
            // LB Round 1: B beats D (D eliminated with 2 losses)
            LeagueMatchDto(matchId = 3, seriesId = 403, startTime = t0 + 2000, duration = 1800,
                radiantTeamId = 2, radiantName = "B", direTeamId = 4, direName = "D", radiantWin = true),
            // UB Final: A beats C (C drops to LB with 1 loss)
            LeagueMatchDto(matchId = 4, seriesId = 404, startTime = t0 + 3000, duration = 1800,
                radiantTeamId = 1, radiantName = "A", direTeamId = 3, direName = "C", radiantWin = true),
            // LB Final: C beats B (B eliminated with 2 losses)
            LeagueMatchDto(matchId = 5, seriesId = 405, startTime = t0 + 4000, duration = 1800,
                radiantTeamId = 3, radiantName = "C", direTeamId = 2, direName = "B", radiantWin = true),
            // Grand Final: A (0 losses) vs C (1 loss)
            LeagueMatchDto(matchId = 6, seriesId = 406, startTime = t0 + 5000, duration = 2200,
                radiantTeamId = 1, radiantName = "A", direTeamId = 3, direName = "C", radiantWin = true),
        )
        val rounds = BracketBuilder.fromLeagueMatches(matches)
        assertTrue(rounds.any { it.lane == BracketLane.UPPER })
        assertTrue(rounds.any { it.lane == BracketLane.LOWER })
        assertTrue(rounds.any { it.lane == BracketLane.GRAND_FINAL })
        assertEquals("series-406", rounds.first { it.lane == BracketLane.GRAND_FINAL }.matches.first().id)
    }

    @Test
    fun `assignStandingZones marks clinched, eliminated, and undecided teams in running group`() {
        // 4-team Bo2 group: expected 6 maps per team, top 2 qualify.
        val rows = listOf(
            StandingRow(place = "1", teamName = "Leader", teamId = "1", matchesPlayed = 5, wins = 5, losses = 0, points = "5"),
            StandingRow(place = "2", teamName = "ContenderA", teamId = "2", matchesPlayed = 4, wins = 2, losses = 2, points = "2"),
            StandingRow(place = "3", teamName = "ContenderB", teamId = "3", matchesPlayed = 4, wins = 2, losses = 2, points = "2"),
            StandingRow(place = "4", teamName = "Eliminated", teamId = "4", matchesPlayed = 5, wins = 0, losses = 5, points = "0"),
        )
        val zoned = OpenDotaTournamentRepository.assignStandingZones(
            rows = rows,
            isGroupFinished = false,
            gamesPerSeries = 2,
        )
        assertEquals(StandingZone.ADVANCING_UPPER, zoned[0].zone) // 5 wins, max of #3 is 4 -> clinched
        assertEquals(StandingZone.UNDECIDED, zoned[1].zone)
        assertEquals(StandingZone.UNDECIDED, zoned[2].zone)
        assertEquals(StandingZone.ELIMINATED, zoned[3].zone) // max 1 win, #2 already has 2 -> eliminated
    }

    @Test
    fun `assignStandingZones uses factual playoff and upper bracket teams when available`() {
        val rows = listOf(
            StandingRow(place = "1", teamName = "UBTeam", teamId = "10", matchesPlayed = 6, wins = 5, losses = 1, points = "5"),
            StandingRow(place = "2", teamName = "LBTeam", teamId = "20", matchesPlayed = 6, wins = 3, losses = 3, points = "3"),
            StandingRow(place = "3", teamName = "OutTeam", teamId = "30", matchesPlayed = 6, wins = 1, losses = 5, points = "1"),
        )
        val zoned = OpenDotaTournamentRepository.assignStandingZones(
            rows = rows,
            isGroupFinished = true,
            playoffTeamIds = setOf(10L, 20L),
            upperBracketTeamIds = setOf(10L),
        )
        assertEquals(StandingZone.ADVANCING_UPPER, zoned[0].zone)
        assertEquals(StandingZone.ADVANCING_LOWER, zoned[1].zone)
        assertEquals(StandingZone.ELIMINATED, zoned[2].zone)
    }
}

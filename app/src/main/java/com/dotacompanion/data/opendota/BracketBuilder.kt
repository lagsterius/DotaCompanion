package com.dotacompanion.data.opendota

import com.dotacompanion.domain.model.BracketLane
import com.dotacompanion.domain.model.BracketMatch
import com.dotacompanion.domain.model.BracketRound
import com.dotacompanion.domain.model.MatchLifecycle
import com.dotacompanion.domain.model.MatchSummary
import java.util.Locale

/**
 * Builds single-elimination, double-elimination, and multi-stage tournament brackets
 * from OpenDota league match data.
 */
object BracketBuilder {

    data class LeagueBracketAnalysis(
        val rounds: List<BracketRound>,
        val hasSeparatePlayoffs: Boolean,
        val groupStageMatchIds: Set<Long>,
        val playoffTeamIds: Set<Long>,
        val upperBracketTeamIds: Set<Long>,
    )

    fun analyzeLeagueMatches(
        matches: List<LeagueMatchDto>,
        teamLogosById: Map<Long, String> = emptyMap(),
    ): LeagueBracketAnalysis {
        val seriesWithMatchIds = buildSeriesEntries(matches, teamLogosById)
        if (seriesWithMatchIds.isEmpty()) {
            return LeagueBracketAnalysis(
                rounds = emptyList(),
                hasSeparatePlayoffs = false,
                groupStageMatchIds = emptySet(),
                playoffTeamIds = emptySet(),
                upperBracketTeamIds = emptySet(),
            )
        }

        val allSeries = seriesWithMatchIds.map { it.bracketMatch }
        val stages = splitIntoStagesByTimeGap(seriesWithMatchIds)

        if (stages.size >= 2) {
            val playoffStage = stages.last()
            val groupStages = stages.dropLast(1)
            val groupMatchIds = groupStages.flatten().flatMap { it.matchIds }.toSet()
            val playoffSeries = playoffStage.map { it.bracketMatch }
            val playoffTeams = playoffSeries.flatMap { listOfNotNull(it.team1Id, it.team2Id) }.toSet()

            val playoffRounds = buildPlayoffRounds(playoffSeries)
            val upperTeams = extractUpperBracketTeams(playoffRounds)

            return LeagueBracketAnalysis(
                rounds = playoffRounds,
                hasSeparatePlayoffs = playoffRounds.isNotEmpty(),
                groupStageMatchIds = groupMatchIds,
                playoffTeamIds = playoffTeams,
                upperBracketTeamIds = upperTeams,
            )
        }

        val rounds = arrangeSingleStage(allSeries)
        val hasPlayoffLanes = rounds.any {
            it.lane == BracketLane.UPPER || it.lane == BracketLane.LOWER || it.lane == BracketLane.GRAND_FINAL
        }
        return LeagueBracketAnalysis(
            rounds = rounds,
            hasSeparatePlayoffs = false,
            groupStageMatchIds = matches.mapNotNull { it.matchId }.toSet(),
            playoffTeamIds = if (hasPlayoffLanes) {
                allSeries.flatMap { listOfNotNull(it.team1Id, it.team2Id) }.toSet()
            } else {
                emptySet()
            },
            upperBracketTeamIds = extractUpperBracketTeams(rounds),
        )
    }

    fun fromLeagueMatches(
        matches: List<LeagueMatchDto>,
        teamLogosById: Map<Long, String> = emptyMap(),
    ): List<BracketRound> = analyzeLeagueMatches(matches, teamLogosById).rounds

    fun fromMatchSummaries(matches: List<MatchSummary>): List<BracketRound> {
        val finished = matches.filter {
            it.lifecycle == MatchLifecycle.PAST &&
                !it.radiantName.isNullOrBlank() &&
                !it.direName.isNullOrBlank()
        }
        if (finished.isEmpty()) return emptyList()
        val slots = finished
            .sortedBy { it.startTime ?: 0L }
            .map {
                BracketMatch(
                    id = "m-${it.matchId}",
                    team1Id = it.radiantTeamId,
                    team2Id = it.direTeamId,
                    team1Name = it.radiantName,
                    team2Name = it.direName,
                    team1LogoUrl = it.radiantLogoUrl,
                    team2LogoUrl = it.direLogoUrl,
                    team1Score = it.radiantScore,
                    team2Score = it.direScore,
                    winner = when (it.radiantWin) {
                        true -> 1
                        false -> 2
                        null -> null
                    },
                    matchId = it.matchId.takeIf { id -> id > 0 },
                    startTime = it.startTime,
                )
            }
        return arrangeSingleStage(slots)
    }

    private data class SeriesEntry(
        val bracketMatch: BracketMatch,
        val matchIds: List<Long>,
        val startTime: Long,
    )

    private fun buildSeriesEntries(
        matches: List<LeagueMatchDto>,
        teamLogosById: Map<Long, String>,
    ): List<SeriesEntry> {
        val valid = matches.filter {
            (it.duration ?: 0) > 0 &&
                (!it.radiantName.isNullOrBlank() || (it.radiantTeamId ?: 0L) > 0L) &&
                (!it.direName.isNullOrBlank() || (it.direTeamId ?: 0L) > 0L)
        }
        if (valid.isEmpty()) return emptyList()

        // Group by seriesId when present; keep matches without seriesId as individual entries.
        val grouped = valid.groupBy { dto ->
            val sid = dto.seriesId?.takeIf { it > 0L }
            if (sid != null) "s:$sid" else "m:${dto.matchId ?: dto.hashCode()}"
        }

        return grouped.map { (groupKey, games) ->
            val ordered = games.sortedBy { it.startTime ?: 0L }
            val first = ordered.first()
            val teamAId = first.radiantTeamId?.takeIf { it > 0 }
            val teamBId = first.direTeamId?.takeIf { it > 0 }
            val teamA = first.radiantName?.trim()?.takeIf { it.isNotBlank() }
                ?: teamAId?.let { "Team $it" }
            val teamB = first.direName?.trim()?.takeIf { it.isNotBlank() }
                ?: teamBId?.let { "Team $it" }
            var scoreA = 0
            var scoreB = 0
            ordered.forEach { g ->
                val gRadId = g.radiantTeamId?.takeIf { it > 0 }
                val radiantIsA = when {
                    teamAId != null && gRadId != null -> gRadId == teamAId
                    !teamA.isNullOrBlank() && !g.radiantName.isNullOrBlank() ->
                        g.radiantName.equals(teamA, ignoreCase = true)
                    else -> null
                } ?: return@forEach
                when (g.radiantWin) {
                    true -> if (radiantIsA) scoreA++ else scoreB++
                    false -> if (radiantIsA) scoreB++ else scoreA++
                    null -> Unit
                }
            }
            val id = if (groupKey.startsWith("s:")) {
                "series-${groupKey.removePrefix("s:")}"
            } else {
                "m-${first.matchId ?: groupKey}"
            }
            val bm = BracketMatch(
                id = id,
                team1Id = teamAId,
                team2Id = teamBId,
                team1Name = teamA,
                team2Name = teamB,
                team1LogoUrl = teamAId?.let { teamLogosById[it] } ?: teamLogoUrl(teamAId, null),
                team2LogoUrl = teamBId?.let { teamLogosById[it] } ?: teamLogoUrl(teamBId, null),
                team1Score = scoreA.takeIf { ordered.any { it.radiantWin != null } },
                team2Score = scoreB.takeIf { ordered.any { it.radiantWin != null } },
                winner = when {
                    scoreA > scoreB -> 1
                    scoreB > scoreA -> 2
                    else -> null
                },
                matchId = ordered.lastOrNull { (it.duration ?: 0) > 0 }?.matchId
                    ?: ordered.lastOrNull()?.matchId,
                startTime = first.startTime,
            )
            SeriesEntry(
                bracketMatch = bm,
                matchIds = ordered.mapNotNull { it.matchId },
                startTime = first.startTime ?: 0L,
            )
        }.sortedBy { it.startTime }
    }

    private fun arrangeSingleStage(matches: List<BracketMatch>): List<BracketRound> {
        if (matches.isEmpty()) return emptyList()
        if (matches.size == 1) {
            return listOf(BracketRound(name = "Final", matches = matches, lane = BracketLane.GRAND_FINAL))
        }
        // Try single-elimination tree (bottom-up from final, independent of broadcast order).
        if (matches.size <= 15) {
            tryBottomUpSingleElimination(matches)?.let { return it }
        }
        // Try double-elimination bracket (Upper + Lower + Grand Final).
        if (matches.size in 4..24) {
            tryDoubleElimination(matches)?.let { return it }
        }
        // Group-only / Swiss / Round-Robin stage without a playoff bracket yet:
        // do not dump all group matches into the Playoffs tab.
        return emptyList()
    }

    private fun buildPlayoffRounds(playoffSeries: List<BracketMatch>): List<BracketRound> {
        if (playoffSeries.isEmpty()) return emptyList()
        if (playoffSeries.size == 1) {
            return listOf(BracketRound(name = "Final", matches = playoffSeries, lane = BracketLane.GRAND_FINAL))
        }
        if (playoffSeries.size <= 15) {
            tryBottomUpSingleElimination(playoffSeries)?.let { return it }
        }
        if (playoffSeries.size in 4..24) {
            tryDoubleElimination(playoffSeries)?.let { return it }
        }
        // Only show playoff bracket if it is actually playoff-sized (not a huge group stage).
        if (playoffSeries.size > 16) return emptyList()
        return groupIntoProgressionRounds(playoffSeries, lane = BracketLane.MAIN, labelFinal = true)
    }

    /**
     * Groups chronologically ordered series into bracket rounds by team progression:
     * a series goes into round = max(lastRound(team1), lastRound(team2)) + 1.
     * Works for both complete and in-progress single/double-elimination brackets.
     */
    private fun groupIntoProgressionRounds(
        matches: List<BracketMatch>,
        lane: BracketLane,
        labelFinal: Boolean,
        roundPrefix: String? = null,
    ): List<BracketRound> {
        val sorted = matches.sortedBy { it.startTime ?: 0L }
        val lastRoundByTeam = mutableMapOf<String, Int>()
        val byRound = sortedMapOf<Int, MutableList<BracketMatch>>()

        for (m in sorted) {
            val k1 = teamKey(m.team1Id, m.team1Name)
            val k2 = teamKey(m.team2Id, m.team2Name)
            val r1 = k1?.let { lastRoundByTeam[it] } ?: -1
            val r2 = k2?.let { lastRoundByTeam[it] } ?: -1
            val r = maxOf(r1, r2) + 1
            byRound.getOrPut(r) { mutableListOf() }.add(m)
            if (k1 != null) lastRoundByTeam[k1] = r
            if (k2 != null) lastRoundByTeam[k2] = r
        }

        val roundsList = byRound.values.toList()
        val count = roundsList.size
        val labels = if (roundPrefix == null) roundLabels(count) else null

        return roundsList.mapIndexed { idx, list ->
            val isLast = idx == count - 1
            val name = when {
                roundPrefix != null && isLast && count > 1 && list.size == 1 -> "$roundPrefix Final"
                roundPrefix != null -> "$roundPrefix Round ${idx + 1}"
                else -> labels?.getOrElse(idx) { "Round ${idx + 1}" } ?: "Round ${idx + 1}"
            }
            val roundLane = if (labelFinal && isLast && count >= 2 && list.size == 1) {
                BracketLane.GRAND_FINAL
            } else {
                lane
            }
            BracketRound(name = name, matches = list, lane = roundLane)
        }
    }

    /**
     * Reconstructs a single-elimination tree bottom-up starting from the latest match (Final).
     * Unlike chronological pairing, this produces exact bracket order even when quarterfinals
     * or semifinals were played in arbitrary broadcast order.
     */
    private fun tryBottomUpSingleElimination(matches: List<BracketMatch>): List<BracketRound>? {
        val sorted = matches.sortedBy { it.startTime ?: 0L }
        val root = sorted.lastOrNull() ?: return null
        val used = mutableSetOf(root.id)
        val levelsFromFinal = mutableListOf(listOf(root))

        while (true) {
            val currentLevel = levelsFromFinal.last()
            val prevLevel = mutableListOf<BracketMatch>()
            var foundAny = false

            for (parent in currentLevel) {
                val t1 = teamKey(parent.team1Id, parent.team1Name)
                val t2 = teamKey(parent.team2Id, parent.team2Name)
                val child1 = t1?.let { findLatestWinningSeries(sorted, it, parent.startTime, used) }
                if (child1 != null) {
                    used += child1.id
                    prevLevel += child1
                    foundAny = true
                }
                val child2 = t2?.let { findLatestWinningSeries(sorted, it, parent.startTime, used) }
                if (child2 != null) {
                    used += child2.id
                    prevLevel += child2
                    foundAny = true
                }
            }
            if (!foundAny) break
            levelsFromFinal += prevLevel
        }

        // Accept only if ALL series in this stage belong to the elimination tree and it has >= 2 rounds.
        if (levelsFromFinal.size < 2 || used.size != sorted.size) return null

        val rounds = levelsFromFinal.asReversed()
        val labels = roundLabels(rounds.size)
        return rounds.mapIndexed { index, list ->
            val isFinal = index == rounds.lastIndex
            BracketRound(
                name = labels.getOrElse(index) { "Round ${index + 1}" },
                matches = list,
                lane = if (isFinal) BracketLane.GRAND_FINAL else BracketLane.MAIN,
            )
        }
    }

    /**
     * Reconstructs a double-elimination bracket (Upper Bracket + Lower Bracket + Grand Final)
     * by tracking playoff losses per team:
     * - Both teams at 0 losses -> Upper Bracket
     * - Either team at 1+ loss -> Lower Bracket
     * - Final match between UB winner (0 losses) and LB winner (1 loss) -> Grand Final
     */
    private fun tryDoubleElimination(matches: List<BracketMatch>): List<BracketRound>? {
        val sorted = matches.sortedBy { it.startTime ?: 0L }
        if (sorted.size < 4) return null

        val losses = mutableMapOf<String, Int>()
        val upper = mutableListOf<BracketMatch>()
        val lower = mutableListOf<BracketMatch>()
        var grandFinal: BracketMatch? = null

        sorted.forEachIndexed { idx, m ->
            val k1 = teamKey(m.team1Id, m.team1Name)
            val k2 = teamKey(m.team2Id, m.team2Name)
            val l1 = k1?.let { losses[it] ?: 0 } ?: 0
            val l2 = k2?.let { losses[it] ?: 0 } ?: 0

            val isLast = idx == sorted.lastIndex
            val isGrandFinalCandidate = isLast && ((l1 == 0 && l2 >= 1) || (l2 == 0 && l1 >= 1))

            when {
                isGrandFinalCandidate -> grandFinal = m
                l1 == 0 && l2 == 0 -> upper += m
                else -> lower += m
            }

            // Record loss for the loser of this series.
            when (m.winner) {
                1 -> k2?.let { losses[it] = (losses[it] ?: 0) + 1 }
                2 -> k1?.let { losses[it] = (losses[it] ?: 0) + 1 }
            }
        }

        // Valid double-elimination must have both Upper and Lower brackets, and no team with > 2 losses.
        if (upper.isEmpty() || lower.isEmpty()) return null
        if (losses.values.any { it > 2 }) return null

        val result = mutableListOf<BracketRound>()

        // Upper bracket rounds (try bottom-up tree, else progression rounds)
        val ubRounds = tryBottomUpSingleElimination(upper)?.mapIndexed { idx, r ->
            val name = if (r.lane == BracketLane.GRAND_FINAL) "Upper Final" else r.name
            r.copy(name = name, lane = BracketLane.UPPER)
        } ?: groupIntoProgressionRounds(upper, lane = BracketLane.UPPER, labelFinal = false, roundPrefix = "Upper")
        result += ubRounds

        // Lower bracket rounds (progression rounds preserve 4->4->2->2->1 structure cleanly)
        val lbRounds = tryBottomUpSingleElimination(lower)?.map { r ->
            val name = if (r.lane == BracketLane.GRAND_FINAL) "Lower Final" else r.name
            r.copy(name = name, lane = BracketLane.LOWER)
        } ?: groupIntoProgressionRounds(lower, lane = BracketLane.LOWER, labelFinal = false, roundPrefix = "Lower")
        result += lbRounds

        grandFinal?.let { gf ->
            result += BracketRound(name = "Grand Final", matches = listOf(gf), lane = BracketLane.GRAND_FINAL)
        }

        return result
    }

    private fun findLatestWinningSeries(
        sorted: List<BracketMatch>,
        winnerTeamKey: String,
        beforeStartTime: Long?,
        used: Set<String>,
    ): BracketMatch? {
        return sorted.lastOrNull { m ->
            m.id !in used &&
                (beforeStartTime == null || m.startTime == null || m.startTime <= beforeStartTime) &&
                winnerKey(m) == winnerTeamKey
        }
    }

    private fun splitIntoStagesByTimeGap(entries: List<SeriesEntry>): List<List<SeriesEntry>> {
        val gapSec = 20L * 3600
        val stages = mutableListOf<MutableList<SeriesEntry>>()
        var current = mutableListOf<SeriesEntry>()
        var lastTime: Long? = null
        for (entry in entries) {
            val ts = entry.startTime.takeIf { it > 0L }
            if (current.isNotEmpty() && ts != null && lastTime != null && (ts - lastTime) >= gapSec) {
                stages += current
                current = mutableListOf()
            }
            current += entry
            if (ts != null) lastTime = ts
        }
        if (current.isNotEmpty()) stages += current
        return if (stages.size >= 2 && stages.all { it.size >= 2 }) stages else listOf(entries)
    }

    private fun extractUpperBracketTeams(rounds: List<BracketRound>): Set<Long> =
        rounds
            .filter { it.lane == BracketLane.UPPER }
            .flatMap { it.matches }
            .flatMap { listOfNotNull(it.team1Id, it.team2Id) }
            .toSet()

    private fun teamKey(id: Long?, name: String?): String? {
        val cleanId = id?.takeIf { it > 0 }
        if (cleanId != null) return "id:$cleanId"
        return name?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotBlank() }?.let { "name:$it" }
    }

    private fun winnerKey(match: BracketMatch): String? = when (match.winner) {
        1 -> teamKey(match.team1Id, match.team1Name)
        2 -> teamKey(match.team2Id, match.team2Name)
        else -> null
    }

    private fun roundLabels(count: Int): List<String> {
        val fromFinal = listOf(
            if (count >= 3) "Grand Final" else "Final",
            "Semifinals",
            "Quarterfinals",
            "Round of 16",
            "Round of 32",
        )
        return (0 until count).map { i ->
            val fromEnd = count - 1 - i
            fromFinal.getOrElse(fromEnd) { "Round ${i + 1}" }
        }
    }
}

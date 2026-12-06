package com.dotacompanion.data.opendota

import com.dotacompanion.domain.model.BracketLane
import com.dotacompanion.domain.model.BracketMatch
import com.dotacompanion.domain.model.BracketRound
import com.dotacompanion.domain.model.MatchLifecycle
import com.dotacompanion.domain.model.MatchSummary
import kotlin.math.ceil
import kotlin.math.log2
import kotlin.math.pow

/**
 * Builds a playoff-style bracket from OpenDota series / match data.
 */
object BracketBuilder {

    fun fromLeagueMatches(matches: List<LeagueMatchDto>): List<BracketRound> {
        val seriesGroups = matches
            .filter { (it.seriesId ?: 0L) > 0L }
            .groupBy { it.seriesId!! }
        if (seriesGroups.isEmpty()) {
            return fromIndividualMatches(matches)
        }

        val seriesMatches = seriesGroups.map { (seriesId, games) ->
            val ordered = games.sortedBy { it.startTime ?: 0L }
            val first = ordered.first()
            val teamAId = first.radiantTeamId
            val teamBId = first.direTeamId
            val teamA = first.radiantName
            val teamB = first.direName
            var scoreA = 0
            var scoreB = 0
            ordered.forEach { g ->
                val radiantIsA = g.radiantTeamId == teamAId ||
                    (teamAId == null && g.radiantName == teamA)
                when (g.radiantWin) {
                    true -> if (radiantIsA) scoreA++ else scoreB++
                    false -> if (radiantIsA) scoreB++ else scoreA++
                    null -> Unit
                }
            }
            BracketMatch(
                id = "series-$seriesId",
                team1Name = teamA,
                team2Name = teamB,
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
            ) to (first.startTime ?: 0L)
        }.sortedBy { it.second }.map { it.first }

        return arrangeIntoRounds(seriesMatches)
    }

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
                    team1Name = it.radiantName,
                    team2Name = it.direName,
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
        return arrangeIntoRounds(slots)
    }

    private fun fromIndividualMatches(matches: List<LeagueMatchDto>): List<BracketRound> {
        val finished = matches
            .filter { (it.duration ?: 0) > 0 && !it.radiantName.isNullOrBlank() && !it.direName.isNullOrBlank() }
            .sortedBy { it.startTime ?: 0L }
        if (finished.size < 2) return emptyList()
        val slots = finished.map {
            BracketMatch(
                id = "m-${it.matchId}",
                team1Name = it.radiantName,
                team2Name = it.direName,
                team1Score = it.radiantScore,
                team2Score = it.direScore,
                winner = when (it.radiantWin) {
                    true -> 1
                    false -> 2
                    null -> null
                },
                matchId = it.matchId,
                startTime = it.startTime,
            )
        }
        return arrangeIntoRounds(slots)
    }

    private fun arrangeIntoRounds(matches: List<BracketMatch>): List<BracketRound> {
        if (matches.isEmpty()) return emptyList()
        val n = matches.size
        val roundsCount = ceil(log2(n.toDouble().coerceAtLeast(1.0))).toInt().coerceAtLeast(1)
        val leafCount = 2.0.pow(roundsCount).toInt()
        // Place chronologically into first round slots; later rounds filled by winners when possible.
        val rounds = MutableList(roundsCount) { mutableListOf<BracketMatch?>() }
        val firstRoundSize = leafCount / 2
        val first = MutableList<BracketMatch?>(firstRoundSize) { null }
        matches.take(firstRoundSize).forEachIndexed { i, m -> first[i] = m }
        rounds[0] = first

        for (r in 1 until roundsCount) {
            val prev = rounds[r - 1]
            val size = prev.size / 2
            val next = MutableList<BracketMatch?>(size) { null }
            for (i in 0 until size) {
                val a = prev.getOrNull(i * 2)
                val b = prev.getOrNull(i * 2 + 1)
                val winnerA = winnerName(a)
                val winnerB = winnerName(b)
                if (winnerA != null || winnerB != null) {
                    next[i] = BracketMatch(
                        id = "r${r + 1}-m${i + 1}",
                        team1Name = winnerA,
                        team2Name = winnerB,
                        winner = null,
                    )
                }
            }
            // Prefer real later-series matches that match these pairings
            matches.drop(firstRoundSize).forEach { real ->
                val idx = next.indexOfFirst { slot ->
                    slot != null && pairsMatch(slot, real)
                }
                if (idx >= 0) next[idx] = real
            }
            rounds[r] = next
        }

        val labels = roundLabels(roundsCount)
        return rounds.mapIndexed { index, slots ->
            val name = labels.getOrElse(index) { "Round ${index + 1}" }
            val isFinal = index == roundsCount - 1
            BracketRound(
                name = name,
                matches = slots.filterNotNull(),
                lane = if (isFinal && roundsCount >= 2) BracketLane.GRAND_FINAL else BracketLane.MAIN,
            )
        }.filter { it.matches.isNotEmpty() }
    }

    private fun winnerName(match: BracketMatch?): String? = when (match?.winner) {
        1 -> match.team1Name
        2 -> match.team2Name
        else -> null
    }

    private fun pairsMatch(slot: BracketMatch, real: BracketMatch): Boolean {
        val s = setOfNotNull(slot.team1Name?.lowercase(), slot.team2Name?.lowercase())
        val r = setOfNotNull(real.team1Name?.lowercase(), real.team2Name?.lowercase())
        return s.isNotEmpty() && s == r
    }

    private fun roundLabels(count: Int): List<String> {
        val fromFinal = listOf(
            if (count >= 3) "Grand Final" else "Final",
            "Semifinals",
            "Quarterfinals",
            "Round of 16",
            "Round of 32",
        )
        // index 0 = earliest round, last = Final
        return (0 until count).map { i ->
            val fromEnd = count - 1 - i
            fromFinal.getOrElse(fromEnd) { "Round ${i + 1}" }
        }
    }
}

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

    fun fromLeagueMatches(
        matches: List<LeagueMatchDto>,
        teamLogosById: Map<Long, String> = emptyMap(),
    ): List<BracketRound> {
        val seriesGroups = matches
            .filter { (it.seriesId ?: 0L) > 0L }
            .groupBy { it.seriesId!! }
        if (seriesGroups.isEmpty()) {
            return fromIndividualMatches(matches, teamLogosById)
        }

        val seriesMatches = seriesGroups.map { (seriesId, games) ->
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
            BracketMatch(
                id = "series-$seriesId",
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

    private fun fromIndividualMatches(
        matches: List<LeagueMatchDto>,
        teamLogosById: Map<Long, String> = emptyMap(),
    ): List<BracketRound> {
        val finished = matches
            .filter {
                (it.duration ?: 0) > 0 &&
                    (!it.radiantName.isNullOrBlank() || (it.radiantTeamId ?: 0L) > 0L) &&
                    (!it.direName.isNullOrBlank() || (it.direTeamId ?: 0L) > 0L)
            }
            .sortedBy { it.startTime ?: 0L }
        if (finished.size < 2) return emptyList()
        val slots = finished.map {
            val rId = it.radiantTeamId?.takeIf { id -> id > 0 }
            val dId = it.direTeamId?.takeIf { id -> id > 0 }
            BracketMatch(
                id = "m-${it.matchId}",
                team1Id = rId,
                team2Id = dId,
                team1Name = it.radiantName?.takeIf { n -> n.isNotBlank() } ?: rId?.let { id -> "Team $id" },
                team2Name = it.direName?.takeIf { n -> n.isNotBlank() } ?: dId?.let { id -> "Team $id" },
                team1LogoUrl = rId?.let { id -> teamLogosById[id] } ?: teamLogoUrl(rId, null),
                team2LogoUrl = dId?.let { id -> teamLogosById[id] } ?: teamLogoUrl(dId, null),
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
        if (matches.size == 1) {
            return listOf(
                BracketRound(
                    name = "Final",
                    matches = matches,
                    lane = BracketLane.GRAND_FINAL,
                ),
            )
        }
        // Try building a pure single-elimination tree first (playoff-only tournaments).
        if (matches.size <= 15) {
            val tree = trySingleEliminationTree(matches)
            if (tree != null) return tree
        }
        // Detect multi-stage tournaments by significant time breaks (>= 20h between stages).
        val stages = splitIntoStagesByTimeGap(matches)
        if (stages.size >= 2) {
            return stages.flatMapIndexed { idx, stageMatches ->
                val isLastStage = idx == stages.lastIndex
                if (isLastStage && stageMatches.size in 2..15) {
                    val playoffTree = trySingleEliminationTree(stageMatches)
                    if (playoffTree != null) return@flatMapIndexed playoffTree
                }
                val stageName = when {
                    isLastStage && stages.size == 2 -> "Playoffs"
                    idx == 0 && stages.size == 2 -> "Group Stage"
                    else -> "Stage ${idx + 1}"
                }
                listOf(
                    BracketRound(
                        name = stageName,
                        matches = stageMatches,
                        lane = BracketLane.MAIN,
                    ),
                )
            }
        }
        // Single continuous multi-series stage (e.g. group stage or double-elim without LP metadata).
        return if (matches.size <= 8) {
            listOf(BracketRound(name = "Series", matches = matches, lane = BracketLane.MAIN))
        } else {
            val chunkSize = 8
            matches.chunked(chunkSize).mapIndexed { index, group ->
                BracketRound(
                    name = "Stage ${index + 1}",
                    matches = group,
                    lane = BracketLane.MAIN,
                )
            }
        }
    }

    private fun splitIntoStagesByTimeGap(matches: List<BracketMatch>): List<List<BracketMatch>> {
        val gapSec = 20L * 3600
        val stages = mutableListOf<MutableList<BracketMatch>>()
        var current = mutableListOf<BracketMatch>()
        var lastTime: Long? = null
        for (m in matches) {
            val ts = m.startTime
            if (current.isNotEmpty() && ts != null && lastTime != null && (ts - lastTime) >= gapSec) {
                stages += current
                current = mutableListOf()
            }
            current += m
            if (ts != null) lastTime = ts
        }
        if (current.isNotEmpty()) stages += current
        // Avoid noisy splits if fragments are tiny singletons unless there are exactly 2 phases.
        return if (stages.size >= 2 && stages.all { it.size >= 2 }) stages else listOf(matches)
    }

    private fun trySingleEliminationTree(matches: List<BracketMatch>): List<BracketRound>? {
        val n = matches.size
        val roundsCount = ceil(log2((n + 1).toDouble().coerceAtLeast(2.0))).toInt().coerceAtLeast(1)
        val leafCount = 2.0.pow(roundsCount).toInt()
        val firstRoundSize = leafCount / 2
        if (firstRoundSize <= 0 || firstRoundSize > n) return null

        val rounds = MutableList(roundsCount) { mutableListOf<BracketMatch?>() }
        val first = MutableList<BracketMatch?>(firstRoundSize) { null }
        matches.take(firstRoundSize).forEachIndexed { i, m -> first[i] = m }
        rounds[0] = first

        val remaining = matches.drop(firstRoundSize).toMutableList()
        var matchedLater = 0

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
            val iter = remaining.iterator()
            while (iter.hasNext()) {
                val real = iter.next()
                val idx = next.indexOfFirst { slot ->
                    slot != null && pairsMatch(slot, real)
                }
                if (idx >= 0) {
                    next[idx] = real
                    iter.remove()
                    matchedLater++
                }
            }
            rounds[r] = next
        }

        // Reject synthetic tree if real later series didn't fit the tree (e.g. group stage / double elim).
        val expectedLater = n - firstRoundSize
        if (expectedLater > 0 && (remaining.isNotEmpty() || matchedLater < expectedLater)) {
            return null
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

package com.dotacompanion.ui.tournaments

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dotacompanion.R
import com.dotacompanion.domain.model.BracketLane
import com.dotacompanion.domain.model.BracketMatch
import com.dotacompanion.domain.model.BracketRound
import com.dotacompanion.domain.model.StandingRow
import com.dotacompanion.domain.model.StandingZone
import com.dotacompanion.ui.components.ThumbAsyncImage
import com.dotacompanion.ui.theme.DotaButtonBorder
import com.dotacompanion.ui.theme.DotaButtonFill
import com.dotacompanion.ui.theme.DotaCream
import com.dotacompanion.ui.theme.DotaDire
import com.dotacompanion.ui.theme.DotaGold
import com.dotacompanion.ui.theme.DotaHairline
import com.dotacompanion.ui.theme.DotaMuted
import com.dotacompanion.ui.theme.DotaPanel
import com.dotacompanion.ui.theme.DotaPanelElevated
import com.dotacompanion.ui.theme.DotaRadiant
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val BracketDateFormat = ThreadLocal.withInitial {
    SimpleDateFormat("dd.MM.yy 'в' HH:mm", Locale.getDefault())
}

enum class TournamentStageTab { GROUP, PLAYOFF }

@Composable
fun TournamentStageTabs(
    selected: TournamentStageTab,
    showGroup: Boolean,
    showPlayoff: Boolean,
    onSelect: (TournamentStageTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!showGroup || !showPlayoff) return
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            StageUnderlineTab(
                label = stringResource(R.string.tournament_stage_group),
                selected = selected == TournamentStageTab.GROUP,
                onClick = { onSelect(TournamentStageTab.GROUP) },
            )
            StageUnderlineTab(
                label = stringResource(R.string.tournament_stage_playoff),
                selected = selected == TournamentStageTab.PLAYOFF,
                onClick = { onSelect(TournamentStageTab.PLAYOFF) },
            )
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(DotaHairline),
        )
    }
}

@Composable
private fun StageUnderlineTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(top = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            label,
            color = if (selected) DotaCream else DotaMuted,
            style = MaterialTheme.typography.titleSmall.copy(
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        Box(
            Modifier
                .width(64.dp)
                .height(3.dp)
                .background(if (selected) DotaGold else Color.Transparent),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GroupStageTable(
    standings: List<StandingRow>,
    onOpenTeam: (Long) -> Unit,
    modifier: Modifier = Modifier,
    scoresVisible: Boolean = false,
) {
    val displayRows = remember(standings, scoresVisible) {
        if (scoresVisible) standings else standings.sortedBy { it.teamName.lowercase(Locale.US) }
    }
    val presentZones = remember(standings, scoresVisible) {
        if (!scoresVisible) {
            emptySet()
        } else {
            standings.mapNotNull { row ->
                row.zone ?: when (row.advancing) {
                    true -> StandingZone.ADVANCING_UPPER
                    false -> StandingZone.ELIMINATED
                    null -> null
                }
            }.toSet()
        }
    }
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("#", color = DotaMuted, modifier = Modifier.width(28.dp), style = MaterialTheme.typography.labelLarge)
            Text(
                stringResource(R.string.standings),
                color = DotaMuted,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge,
            )
            StatHeader(stringResource(R.string.stat_matches_short), 28.dp)
            StatHeader(stringResource(R.string.stat_wins_short), 28.dp)
            StatHeader(stringResource(R.string.stat_losses_short), 28.dp)
            StatHeader(stringResource(R.string.stat_points_short), 32.dp)
        }
        displayRows.forEach { row ->
            GroupStandingRow(row = row, scoresVisible = scoresVisible, onOpenTeam = onOpenTeam)
        }
        if (presentZones.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (StandingZone.ADVANCING_UPPER in presentZones) {
                    StandingLegendItem(
                        color = DotaRadiant,
                        label = stringResource(R.string.standing_zone_upper),
                    )
                }
                if (StandingZone.ADVANCING_LOWER in presentZones) {
                    StandingLegendItem(
                        color = DotaGold,
                        label = stringResource(R.string.standing_zone_lower),
                    )
                }
                if (StandingZone.UNDECIDED in presentZones) {
                    StandingLegendItem(
                        color = DotaMuted,
                        label = stringResource(R.string.standing_zone_undecided),
                    )
                }
                if (StandingZone.ELIMINATED in presentZones) {
                    StandingLegendItem(
                        color = DotaDire,
                        label = stringResource(R.string.standing_zone_eliminated),
                    )
                }
            }
        }
    }
}

@Composable
private fun StandingLegendItem(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(10.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(color),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            label,
            color = DotaMuted,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun StatHeader(text: String, width: Dp) {
    Text(
        text,
        color = DotaMuted,
        modifier = Modifier.width(width),
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.labelLarge,
    )
}

@Composable
private fun GroupStandingRow(
    row: StandingRow,
    scoresVisible: Boolean,
    onOpenTeam: (Long) -> Unit,
) {
    val resolvedZone = if (!scoresVisible) {
        null
    } else {
        row.zone ?: when (row.advancing) {
            true -> StandingZone.ADVANCING_UPPER
            false -> StandingZone.ELIMINATED
            null -> null
        }
    }
    val barColor = when (resolvedZone) {
        StandingZone.ADVANCING_UPPER -> DotaRadiant
        StandingZone.ADVANCING_LOWER -> DotaGold
        StandingZone.ELIMINATED -> DotaDire
        StandingZone.UNDECIDED -> DotaMuted.copy(alpha = 0.5f)
        null -> Color.Transparent
    }
    val rowGradient = when (resolvedZone) {
        StandingZone.ADVANCING_UPPER -> Brush.horizontalGradient(
            listOf(DotaRadiant.copy(alpha = 0.22f), DotaRadiant.copy(alpha = 0.04f), Color.Transparent),
        )
        StandingZone.ADVANCING_LOWER -> Brush.horizontalGradient(
            listOf(DotaGold.copy(alpha = 0.20f), DotaGold.copy(alpha = 0.04f), Color.Transparent),
        )
        StandingZone.ELIMINATED -> Brush.horizontalGradient(
            listOf(DotaDire.copy(alpha = 0.22f), DotaDire.copy(alpha = 0.04f), Color.Transparent),
        )
        else -> null
    }
    val nameColor = if (resolvedZone == StandingZone.ELIMINATED) DotaCream.copy(alpha = 0.65f) else DotaCream
    val teamId = row.teamId?.toLongOrNull()?.takeIf { it > 0 }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(RectangleShape)
            .background(DotaPanel)
            .then(if (rowGradient != null) Modifier.background(rowGradient) else Modifier)
            .then(
                if (teamId != null) Modifier.clickable { onOpenTeam(teamId) } else Modifier,
            )
            .padding(end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(4.dp)
                .height(44.dp)
                .background(barColor),
        )
        Text(
            if (scoresVisible) row.place else "•",
            color = nameColor,
            modifier = Modifier
                .width(28.dp)
                .padding(start = 6.dp),
            style = MaterialTheme.typography.bodyMedium,
        )
        ThumbAsyncImage(
            model = row.logoUrl,
            contentDescription = row.teamName,
            modifier = Modifier
                .clip(RoundedCornerShape(3.dp))
                .background(Color(0xFF1A1B20)),
            size = 28.dp,
            contentScale = ContentScale.Fit,
        )
        Text(
            row.teamName,
            color = nameColor,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 8.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyMedium,
        )
        StatCell(if (scoresVisible) row.matchesPlayed?.toString() ?: "—" else "•", 28.dp)
        StatCell(if (scoresVisible) row.wins?.toString() ?: "—" else "•", 28.dp)
        StatCell(if (scoresVisible) row.losses?.toString() ?: "—" else "•", 28.dp)
        StatCell(if (scoresVisible) row.points ?: "—" else "•", 32.dp)
    }
}

@Composable
private fun StatCell(text: String, width: Dp) {
    Text(
        text,
        color = DotaCream,
        modifier = Modifier.width(width),
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
fun PlayoffBracketBoard(
    rounds: List<BracketRound>,
    onOpenMatch: (Long) -> Unit,
    modifier: Modifier = Modifier,
    scoresVisible: Boolean = false,
    revealedMatchIds: Set<String> = emptySet(),
    onToggleMatchSpoiler: (String) -> Unit = {},
) {
    if (rounds.isEmpty()) return
    val upper = remember(rounds) { rounds.filter { it.lane == BracketLane.UPPER } }
    val lower = remember(rounds) { rounds.filter { it.lane == BracketLane.LOWER } }
    val grand = remember(rounds) { rounds.filter { it.lane == BracketLane.GRAND_FINAL } }

    if (upper.isNotEmpty() && lower.isNotEmpty()) {
        DoubleEliminationBracketCanvas(
            upperRounds = upper,
            lowerRounds = lower,
            grandFinalRound = grand.firstOrNull(),
            scoresVisible = scoresVisible,
            revealedMatchIds = revealedMatchIds,
            onToggleMatchSpoiler = onToggleMatchSpoiler,
            onOpenMatch = onOpenMatch,
            modifier = modifier,
        )
        return
    }

    val sections = remember(rounds) { groupBracketSections(rounds) }
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        sections.forEachIndexed { sectionIndex, section ->
            if (sectionIndex > 0) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(DotaHairline),
                )
            }
            if (!section.title.isNullOrBlank()) {
                Text(
                    localizeRoundName(section.title),
                    color = DotaGold,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            if (section.rounds.size >= 2 || section.rounds.firstOrNull()?.lane == BracketLane.GRAND_FINAL) {
                ConnectedBracketRow(
                    rounds = section.rounds,
                    scoresVisible = scoresVisible,
                    revealedMatchIds = revealedMatchIds,
                    onToggleMatchSpoiler = onToggleMatchSpoiler,
                    onOpenMatch = onOpenMatch,
                )
            } else {
                StagedBracketRow(
                    rounds = section.rounds,
                    scoresVisible = scoresVisible,
                    revealedMatchIds = revealedMatchIds,
                    onToggleMatchSpoiler = onToggleMatchSpoiler,
                    onOpenMatch = onOpenMatch,
                )
            }
        }
    }
}

/**
 * Unified Double-Elimination bracket canvas (Cybersport style):
 * - Single horizontal scroll with alternating vertical column stripes.
 * - Upper Bracket on top, horizontal divider, Lower Bracket below.
 * - Grand Final in the rightmost column connected from BOTH Upper Final and Lower Final.
 */
@Composable
private fun DoubleEliminationBracketCanvas(
    upperRounds: List<BracketRound>,
    lowerRounds: List<BracketRound>,
    grandFinalRound: BracketRound?,
    scoresVisible: Boolean,
    revealedMatchIds: Set<String>,
    onToggleMatchSpoiler: (String) -> Unit,
    onOpenMatch: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val preFinalCols = maxOf(upperRounds.size, lowerRounds.size).coerceAtLeast(1)
    val hasGrandFinal = grandFinalRound != null && grandFinalRound.matches.isNotEmpty()
    val totalCols = preFinalCols + if (hasGrandFinal) 1 else 0

    // Map Upper rounds to columns: pin Upper Final to (preFinalCols - 1) right above Lower Final.
    val upperColForRound = remember(upperRounds, preFinalCols) {
        upperRounds.indices.map { idx ->
            if (upperRounds.size < preFinalCols && idx == upperRounds.lastIndex) {
                preFinalCols - 1
            } else {
                idx
            }
        }
    }
    val upperRoundByCol = remember(upperRounds, upperColForRound) {
        upperColForRound.mapIndexed { rIdx, col -> col to rIdx }.toMap()
    }
    val lowerRoundByCol = remember(lowerRounds) {
        lowerRounds.indices.associateWith { it }
    }

    val ubMaxSlots = upperRounds.maxOf { it.matches.size }.coerceAtLeast(1)
    val lbMaxSlots = lowerRounds.maxOf { it.matches.size }.coerceAtLeast(1)
    val slotStep = MatchCardHeight + DateHeight + 12.dp
    val ubSlotsHeight = slotStep * ubMaxSlots
    val lbSlotsHeight = slotStep * lbMaxSlots
    val dividerGap = 24.dp
    val ubSectionHeight = HeaderHeight + ubSlotsHeight
    val lbSectionHeight = HeaderHeight + lbSlotsHeight
    val totalHeight = ubSectionHeight + dividerGap + lbSectionHeight + 8.dp
    val colWidth = MatchCardWidth + RoundGap
    val totalWidth = colWidth * totalCols

    val headerHPx = with(density) { HeaderHeight.toPx() }
    val dateHPx = with(density) { DateHeight.toPx() }
    val ubSlotsPx = with(density) { ubSlotsHeight.toPx() }
    val lbSlotsPx = with(density) { lbSlotsHeight.toPx() }
    val ubSectionPx = with(density) { ubSectionHeight.toPx() }
    val dividerGapPx = with(density) { dividerGap.toPx() }
    val lbOriginY = ubSectionPx + dividerGapPx
    val cardWPx = with(density) { MatchCardWidth.toPx() }
    val gapPx = with(density) { RoundGap.toPx() }
    val colWPx = cardWPx + gapPx

    fun colLeftX(col: Int): Float = col * colWPx + gapPx / 2f
    fun colRightX(col: Int): Float = colLeftX(col) + cardWPx

    fun ubCenterY(roundIdx: Int, matchIdx: Int): Float {
        val count = upperRounds[roundIdx].matches.size.coerceAtLeast(1)
        val step = ubSlotsPx / count
        return headerHPx + step * matchIdx + step / 2f + dateHPx / 2f
    }

    fun lbCenterY(roundIdx: Int, matchIdx: Int): Float {
        val count = lowerRounds[roundIdx].matches.size.coerceAtLeast(1)
        val step = lbSlotsPx / count
        return lbOriginY + headerHPx + step * matchIdx + step / 2f + dateHPx / 2f
    }

    val ubFinalY = ubCenterY(upperRounds.lastIndex, 0)
    val lbFinalY = lbCenterY(lowerRounds.lastIndex, 0)
    val grandFinalCenterY = (ubFinalY + lbFinalY) / 2f

    fun isRevealed(match: BracketMatch): Boolean =
        scoresVisible || match.id in revealedMatchIds

    val allUpperMatches = remember(upperRounds) { upperRounds.flatMap { it.matches } }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .width(totalWidth)
            .height(totalHeight),
    ) {
        // 1) Alternating vertical column stripes + horizontal divider + orthogonal connectors
        Canvas(Modifier.matchParentSize()) {
            // Alternating column backgrounds
            for (c in 0 until totalCols) {
                val bg = when {
                    hasGrandFinal && c == totalCols - 1 -> DotaPanelElevated.copy(alpha = 0.55f)
                    c % 2 == 0 -> DotaPanel.copy(alpha = 0.55f)
                    else -> Color.Transparent
                }
                if (bg != Color.Transparent) {
                    drawRect(
                        color = bg,
                        topLeft = androidx.compose.ui.geometry.Offset(c * colWPx, 0f),
                        size = androidx.compose.ui.geometry.Size(colWPx, size.height),
                    )
                }
            }

            // Horizontal divider between Upper and Lower brackets (stops before Grand Final)
            val dividerY = ubSectionPx + dividerGapPx / 2f
            drawLine(
                color = Color.White.copy(alpha = 0.25f),
                start = androidx.compose.ui.geometry.Offset(0f, dividerY),
                end = androidx.compose.ui.geometry.Offset(preFinalCols * colWPx, dividerY),
                strokeWidth = 2f,
            )

            val stroke = Stroke(width = 2f, cap = StrokeCap.Round)
            val lineColor = Color.White.copy(alpha = 0.55f)

            // Upper bracket connectors
            for (r in 0 until upperRounds.lastIndex) {
                val leftCol = upperColForRound[r]
                val rightCol = upperColForRound[r + 1]
                val left = upperRounds[r].matches
                val nextCount = upperRounds[r + 1].matches.size
                val x0 = colRightX(leftCol)
                val x1 = colLeftX(rightCol)
                val xMid = (x0 + x1) / 2f
                val isEqual = left.size == nextCount
                for (i in 0 until nextCount) {
                    val yMid = ubCenterY(r + 1, i)
                    if (isEqual) {
                        val yL = ubCenterY(r, i)
                        drawPath(Path().apply { moveTo(x0, yL); lineTo(x1, yMid) }, lineColor, style = stroke)
                    } else {
                        val topIdx = i * 2
                        val botIdx = i * 2 + 1
                        if (topIdx >= left.size) continue
                        val yTop = ubCenterY(r, topIdx)
                        val yBot = if (botIdx < left.size) ubCenterY(r, botIdx) else yTop
                        val p = Path().apply {
                            moveTo(x0, yTop); lineTo(xMid, yTop); lineTo(xMid, yMid); lineTo(x1, yMid)
                            if (botIdx < left.size) {
                                moveTo(x0, yBot); lineTo(xMid, yBot); lineTo(xMid, yMid)
                            }
                        }
                        drawPath(p, lineColor, style = stroke)
                    }
                }
            }

            // Lower bracket connectors
            for (r in 0 until lowerRounds.lastIndex) {
                val left = lowerRounds[r].matches
                val nextCount = lowerRounds[r + 1].matches.size
                val x0 = colRightX(r)
                val x1 = colLeftX(r + 1)
                val xMid = (x0 + x1) / 2f
                val isEqual = left.size == nextCount
                for (i in 0 until nextCount) {
                    val yMid = lbCenterY(r + 1, i)
                    if (isEqual) {
                        val yL = lbCenterY(r, i)
                        drawPath(Path().apply { moveTo(x0, yL); lineTo(x1, yMid) }, lineColor, style = stroke)
                    } else {
                        val topIdx = i * 2
                        val botIdx = i * 2 + 1
                        if (topIdx >= left.size) continue
                        val yTop = lbCenterY(r, topIdx)
                        val yBot = if (botIdx < left.size) lbCenterY(r, botIdx) else yTop
                        val p = Path().apply {
                            moveTo(x0, yTop); lineTo(xMid, yTop); lineTo(xMid, yMid); lineTo(x1, yMid)
                            if (botIdx < left.size) {
                                moveTo(x0, yBot); lineTo(xMid, yBot); lineTo(xMid, yMid)
                            }
                        }
                        drawPath(p, lineColor, style = stroke)
                    }
                }
            }

            // Connectors from Upper Final & Lower Final into Grand Final
            if (hasGrandFinal) {
                val gfCol = totalCols - 1
                val xUb = colRightX(upperColForRound.last())
                val xLb = colRightX(lowerRounds.lastIndex)
                val xGf = colLeftX(gfCol)
                val xMid = (maxOf(xUb, xLb) + xGf) / 2f
                val p = Path().apply {
                    moveTo(xUb, ubFinalY); lineTo(xMid, ubFinalY); lineTo(xMid, grandFinalCenterY); lineTo(xGf, grandFinalCenterY)
                    moveTo(xLb, lbFinalY); lineTo(xMid, lbFinalY); lineTo(xMid, grandFinalCenterY)
                }
                drawPath(p, lineColor, style = stroke)
            }
        }

        // 2) Columns content
        Row(Modifier.matchParentSize()) {
            for (c in 0 until preFinalCols) {
                val ubIdx = upperRoundByCol[c]
                val lbIdx = lowerRoundByCol[c]
                Column(
                    modifier = Modifier
                        .width(colWidth)
                        .fillMaxHeight()
                        .padding(horizontal = RoundGap / 2),
                ) {
                    // Upper Bracket half
                    Column(Modifier.height(ubSectionHeight)) {
                        if (ubIdx != null) {
                            val round = upperRounds[ubIdx]
                            val prevMatches = if (ubIdx > 0) upperRounds[ubIdx - 1].matches else emptyList()
                            val rowH = ubSlotsHeight / round.matches.size.coerceAtLeast(1)
                            Text(
                                localizeRoundName(round.name),
                                color = DotaGold,
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.height(HeaderHeight).padding(horizontal = 4.dp),
                            )
                            round.matches.forEachIndexed { mIdx, match ->
                                val revealed = isRevealed(match)
                                val p1 = if (ubIdx > 0) findParentForTeam(match.team1Id, match.team1Name, prevMatches) else null
                                val p2 = if (ubIdx > 0) findParentForTeam(match.team2Id, match.team2Name, prevMatches) else null
                                Box(Modifier.fillMaxWidth().height(rowH), contentAlignment = Alignment.Center) {
                                    Column {
                                        BracketMatchMetaRow(
                                            dateText = formatBracketDate(match.startTime),
                                            revealed = revealed,
                                            showToggle = !scoresVisible,
                                            onToggle = { onToggleMatchSpoiler(match.id) },
                                        )
                                        PlayoffMatchCard(
                                            match = match,
                                            scoresVisible = revealed,
                                            hideTeam1 = !revealed && p1 != null && !isRevealed(p1),
                                            hideTeam2 = !revealed && p2 != null && !isRevealed(p2),
                                            onOpenMatch = onOpenMatch,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(dividerGap))

                    // Lower Bracket half
                    Column(Modifier.height(lbSectionHeight)) {
                        if (lbIdx != null) {
                            val round = lowerRounds[lbIdx]
                            val prevLb = if (lbIdx > 0) lowerRounds[lbIdx - 1].matches else emptyList()
                            val parentPool = prevLb + allUpperMatches
                            val rowH = lbSlotsHeight / round.matches.size.coerceAtLeast(1)
                            Text(
                                localizeRoundName(round.name),
                                color = DotaGold,
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.height(HeaderHeight).padding(horizontal = 4.dp),
                            )
                            round.matches.forEach { match ->
                                val revealed = isRevealed(match)
                                val p1 = findParentForTeam(match.team1Id, match.team1Name, parentPool)
                                val p2 = findParentForTeam(match.team2Id, match.team2Name, parentPool)
                                Box(Modifier.fillMaxWidth().height(rowH), contentAlignment = Alignment.Center) {
                                    Column {
                                        BracketMatchMetaRow(
                                            dateText = formatBracketDate(match.startTime),
                                            revealed = revealed,
                                            showToggle = !scoresVisible,
                                            onToggle = { onToggleMatchSpoiler(match.id) },
                                        )
                                        PlayoffMatchCard(
                                            match = match,
                                            scoresVisible = revealed,
                                            hideTeam1 = !revealed && p1 != null && !isRevealed(p1),
                                            hideTeam2 = !revealed && p2 != null && !isRevealed(p2),
                                            onOpenMatch = onOpenMatch,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Grand Final column
            if (hasGrandFinal) {
                val gfMatch = grandFinalRound!!.matches.first()
                val revealed = isRevealed(gfMatch)
                val parentPool = upperRounds.last().matches + lowerRounds.last().matches
                val p1 = findParentForTeam(gfMatch.team1Id, gfMatch.team1Name, parentPool)
                val p2 = findParentForTeam(gfMatch.team2Id, gfMatch.team2Name, parentPool)
                val topOffsetDp = with(density) {
                    (grandFinalCenterY - headerHPx - (dateHPx + MatchCardHeight.toPx()) / 2f).coerceAtLeast(0f).toDp()
                }
                Column(
                    modifier = Modifier
                        .width(colWidth)
                        .fillMaxHeight()
                        .padding(horizontal = RoundGap / 2),
                ) {
                    Text(
                        localizeRoundName(grandFinalRound.name),
                        color = DotaGold,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.height(HeaderHeight).padding(horizontal = 4.dp),
                    )
                    Spacer(Modifier.height(topOffsetDp))
                    BracketMatchMetaRow(
                        dateText = formatBracketDate(gfMatch.startTime),
                        revealed = revealed,
                        showToggle = !scoresVisible,
                        onToggle = { onToggleMatchSpoiler(gfMatch.id) },
                    )
                    PlayoffMatchCard(
                        match = gfMatch,
                        scoresVisible = revealed,
                        hideTeam1 = !revealed && p1 != null && !isRevealed(p1),
                        hideTeam2 = !revealed && p2 != null && !isRevealed(p2),
                        isFinalRound = true,
                        onOpenMatch = onOpenMatch,
                    )
                }
            }
        }
    }
}

private data class BracketSectionUi(
    val title: String?,
    val rounds: List<BracketRound>,
)

private fun groupBracketSections(rounds: List<BracketRound>): List<BracketSectionUi> {
    val upper = rounds.filter { it.lane == BracketLane.UPPER }
    val lower = rounds.filter { it.lane == BracketLane.LOWER }
    val grand = rounds.filter { it.lane == BracketLane.GRAND_FINAL }
    val main = rounds.filter { it.lane == BracketLane.MAIN }
    return buildList {
        when {
            upper.isNotEmpty() || lower.isNotEmpty() -> {
                if (upper.isNotEmpty()) add(BracketSectionUi("Upper Bracket", upper))
                if (lower.isNotEmpty()) add(BracketSectionUi("Lower Bracket", lower))
                if (grand.isNotEmpty()) add(BracketSectionUi(null, grand))
                if (main.isNotEmpty()) add(BracketSectionUi(null, main))
            }
            else -> {
                // Separate non-tree preliminary stages (e.g., Group Stage / Stage 1)
                // from a trailing playoff elimination tree (e.g., Semifinals -> Final)
                // so both stages render cleanly with their proper layout.
                val splitIdx = rounds.indexOfFirst { it.lane == BracketLane.GRAND_FINAL }
                if (splitIdx > 0 && !isBinaryEliminationTree(rounds)) {
                    // Find where the trailing tree starts by walking backwards from Grand Final.
                    var treeStart = splitIdx
                    while (treeStart > 0) {
                        val candidate = rounds.subList(treeStart - 1, rounds.size)
                        if (isBinaryEliminationTree(candidate)) {
                            treeStart--
                        } else {
                            break
                        }
                    }
                    if (treeStart > 0) {
                        add(BracketSectionUi(null, rounds.subList(0, treeStart)))
                        add(BracketSectionUi("Playoffs", rounds.subList(treeStart, rounds.size)))
                    } else {
                        add(BracketSectionUi(null, rounds))
                    }
                } else {
                    add(BracketSectionUi(null, rounds))
                }
            }
        }
    }.filter { it.rounds.isNotEmpty() }
}

private fun isBinaryEliminationTree(rounds: List<BracketRound>): Boolean {
    if (rounds.size < 2) return false
    for (i in 0 until rounds.lastIndex) {
        val cur = rounds[i].matches.size
        val next = rounds[i + 1].matches.size
        if (cur <= next || next > (cur + 1) / 2) return false
    }
    return true
}

private val MatchCardHeight = 84.dp
private val MatchCardWidth = 204.dp
private val RoundGap = 32.dp
private val HeaderHeight = 28.dp
private val DateHeight = 18.dp

@Composable
private fun StagedBracketRow(
    rounds: List<BracketRound>,
    scoresVisible: Boolean,
    revealedMatchIds: Set<String>,
    onToggleMatchSpoiler: (String) -> Unit,
    onOpenMatch: (Long) -> Unit,
) {
    var selectedStage by rememberSaveable(rounds.size) { mutableIntStateOf(0) }
    val safeStage = selectedStage.coerceIn(0, (rounds.lastIndex).coerceAtLeast(0))
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (rounds.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                rounds.forEachIndexed { idx, round ->
                    StageFilterPill(
                        label = localizeRoundName(round.name),
                        selected = safeStage == idx,
                        onClick = { selectedStage = idx },
                    )
                }
            }
        }

        val visibleRounds = if (rounds.size > 1) listOf(rounds[safeStage]) else rounds

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.Top,
        ) {
            visibleRounds.forEach { round ->
                val cardWidth = if (visibleRounds.size == 1) 260.dp else MatchCardWidth
                Column(
                    modifier = Modifier.width(cardWidth),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        localizeRoundName(round.name),
                        color = DotaGold,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                    round.matches.forEach { match ->
                        val matchRevealed = scoresVisible || match.id in revealedMatchIds
                        Column {
                            BracketMatchMetaRow(
                                dateText = formatBracketDate(match.startTime),
                                revealed = matchRevealed,
                                showToggle = !scoresVisible,
                                onToggle = { onToggleMatchSpoiler(match.id) },
                            )
                            PlayoffMatchCard(
                                match = match,
                                scoresVisible = matchRevealed,
                                isFinalRound = round.lane == BracketLane.GRAND_FINAL,
                                onOpenMatch = onOpenMatch,
                                width = cardWidth,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StageFilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) DotaGold.copy(alpha = 0.85f) else DotaButtonFill)
            .border(
                1.dp,
                if (selected) DotaGold else DotaButtonBorder,
                RoundedCornerShape(16.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            label,
            color = if (selected) Color(0xFF1A1208) else DotaCream,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            ),
            maxLines = 1,
        )
    }
}

@Composable
private fun BracketMatchMetaRow(
    dateText: String,
    revealed: Boolean,
    showToggle: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(DateHeight)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.End,
    ) {
        if (dateText.isNotEmpty()) {
            Text(
                dateText,
                color = DotaMuted,
                fontSize = 11.sp,
                textAlign = TextAlign.End,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
        } else {
            Spacer(Modifier.weight(1f))
        }
        if (showToggle) {
            Spacer(Modifier.width(4.dp))
            Icon(
                imageVector = if (revealed) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                contentDescription = stringResource(
                    if (revealed) R.string.hide_scores else R.string.show_scores,
                ),
                tint = DotaGold.copy(alpha = if (revealed) 0.9f else 0.65f),
                modifier = Modifier
                    .size(15.dp)
                    .clickable(onClick = onToggle),
            )
        }
    }
}

@Composable
private fun ConnectedBracketRow(
    rounds: List<BracketRound>,
    scoresVisible: Boolean,
    revealedMatchIds: Set<String>,
    onToggleMatchSpoiler: (String) -> Unit,
    onOpenMatch: (Long) -> Unit,
) {
    if (rounds.isEmpty()) return
    val density = LocalDensity.current
    val maxSlots = rounds.maxOf { it.matches.size }.coerceAtLeast(1)
    val slotStep = MatchCardHeight + DateHeight + 12.dp
    val totalSlotsHeight = slotStep * maxSlots
    val boardHeight = HeaderHeight + totalSlotsHeight + 8.dp

    val cardH = with(density) { MatchCardHeight.toPx() }
    val dateH = with(density) { DateHeight.toPx() }
    val headerH = with(density) { HeaderHeight.toPx() }
    val totalSlotsPx = with(density) { totalSlotsHeight.toPx() }
    val cardW = with(density) { MatchCardWidth.toPx() }
    val gapPx = with(density) { RoundGap.toPx() }

    fun matchCenterY(roundIndex: Int, matchIndex: Int): Float {
        val count = rounds[roundIndex].matches.size.coerceAtLeast(1)
        val rowStep = totalSlotsPx / count
        return headerH + rowStep * matchIndex + rowStep / 2f + dateH / 2f
    }

    fun isRevealed(match: BracketMatch): Boolean =
        scoresVisible || match.id in revealedMatchIds

    Box(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .height(boardHeight),
    ) {
        Canvas(Modifier.matchParentSize()) {
            val stroke = Stroke(width = 2f, cap = StrokeCap.Round)
            val lineColor = Color.White.copy(alpha = 0.55f)
            for (r in 0 until rounds.lastIndex) {
                val left = rounds[r]
                val nextCount = rounds[r + 1].matches.size
                val isEqualRound = left.matches.size == nextCount
                for (i in 0 until nextCount) {
                    val x0 = (r + 1) * (cardW + gapPx) - gapPx
                    val x1 = (r + 1) * (cardW + gapPx)
                    val yMid = matchCenterY(r + 1, i)
                    if (isEqualRound) {
                        val yLeft = matchCenterY(r, i)
                        val path = Path().apply {
                            moveTo(x0, yLeft)
                            lineTo(x1, yMid)
                        }
                        drawPath(path, color = lineColor, style = stroke)
                    } else {
                        val topIdx = i * 2
                        val botIdx = i * 2 + 1
                        if (topIdx >= left.matches.size) continue
                        val yTop = matchCenterY(r, topIdx)
                        val yBot = if (botIdx < left.matches.size) matchCenterY(r, botIdx) else yTop
                        val path = Path().apply {
                            moveTo(x0, yTop)
                            lineTo(x0 + gapPx * 0.45f, yTop)
                            lineTo(x0 + gapPx * 0.45f, yMid)
                            lineTo(x1, yMid)
                            if (botIdx < left.matches.size) {
                                moveTo(x0, yBot)
                                lineTo(x0 + gapPx * 0.45f, yBot)
                                lineTo(x0 + gapPx * 0.45f, yMid)
                            }
                        }
                        drawPath(path, color = lineColor, style = stroke)
                    }
                }
            }
        }

        Row(verticalAlignment = Alignment.Top) {
            rounds.forEachIndexed { roundIndex, round ->
                val isGrandFinal = round.lane == BracketLane.GRAND_FINAL ||
                    round.name.contains("Grand", ignoreCase = true) ||
                    (roundIndex == rounds.lastIndex && rounds.size > 1)
                val columnBg = when {
                    isGrandFinal -> DotaPanelElevated.copy(alpha = 0.6f)
                    roundIndex % 2 == 1 -> DotaPanel.copy(alpha = 0.45f)
                    else -> Color.Transparent
                }
                val count = round.matches.size.coerceAtLeast(1)
                val rowHeightDp = totalSlotsHeight / count
                val prevMatches = if (roundIndex > 0) rounds[roundIndex - 1].matches else emptyList()
                val isEqualFromPrev = prevMatches.size == round.matches.size

                Column(
                    modifier = Modifier
                        .width(MatchCardWidth)
                        .fillMaxHeight()
                        .background(columnBg)
                        .padding(horizontal = 2.dp),
                ) {
                    Text(
                        localizeRoundName(round.name),
                        color = DotaGold,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .height(HeaderHeight)
                            .padding(horizontal = 4.dp),
                    )
                    round.matches.forEachIndexed { matchIndex, match ->
                        val matchRevealed = isRevealed(match)
                        val parent1 = when {
                            roundIndex == 0 -> null
                            isEqualFromPrev -> prevMatches.getOrNull(matchIndex)
                            else -> prevMatches.getOrNull(matchIndex * 2)
                        }
                        val parent2 = when {
                            roundIndex == 0 -> null
                            isEqualFromPrev -> null
                            else -> prevMatches.getOrNull(matchIndex * 2 + 1)
                        }
                        val team1Parent = if (roundIndex == 0) {
                            null
                        } else {
                            findParentForTeam(match.team1Id, match.team1Name, prevMatches) ?: parent1
                        }
                        val team2Parent = if (roundIndex == 0) {
                            null
                        } else {
                            findParentForTeam(match.team2Id, match.team2Name, prevMatches) ?: parent2
                        }
                        val hideTeam1 = !matchRevealed && team1Parent != null && !isRevealed(team1Parent)
                        val hideTeam2 = !matchRevealed && team2Parent != null && !isRevealed(team2Parent)

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(rowHeightDp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column {
                                BracketMatchMetaRow(
                                    dateText = formatBracketDate(match.startTime),
                                    revealed = matchRevealed,
                                    showToggle = !scoresVisible,
                                    onToggle = { onToggleMatchSpoiler(match.id) },
                                )
                                PlayoffMatchCard(
                                    match = match,
                                    scoresVisible = matchRevealed,
                                    hideTeam1 = hideTeam1,
                                    hideTeam2 = hideTeam2,
                                    isFinalRound = isGrandFinal,
                                    onOpenMatch = onOpenMatch,
                                )
                            }
                        }
                    }
                }
                if (roundIndex < rounds.lastIndex) {
                    Spacer(Modifier.width(RoundGap))
                }
            }
        }
    }
}

@Composable
private fun localizeRoundName(name: String): String {
    val trimmed = name.trim()
    val key = trimmed.lowercase(Locale.US)
    val stageMatch = Regex("""^stage\s+(\d+)$""").matchEntire(key)
    if (stageMatch != null) {
        return stringResource(R.string.tournament_stage_numbered, stageMatch.groupValues[1])
    }
    val lowerRoundMatch = Regex("""^lower\s+round\s+(\d+)$""").matchEntire(key)
    if (lowerRoundMatch != null) {
        return stringResource(R.string.round_lower_numbered, lowerRoundMatch.groupValues[1])
    }
    val res = when {
        key == "group stage" -> R.string.tournament_stage_group
        key == "playoffs" -> R.string.tournament_stage_playoff
        key == "series" -> R.string.series
        key == "upper bracket" -> R.string.round_upper_bracket
        key == "lower bracket" -> R.string.round_lower_bracket
        key.contains("grand") && key.contains("final") -> R.string.round_grand_final
        key == "final" || key.endsWith(" final") && !key.contains("upper") && !key.contains("lower") ->
            R.string.round_final
        key.contains("upper") && key.contains("final") -> R.string.round_upper_final
        key.contains("lower") && key.contains("semi") -> R.string.round_lower_semifinal
        key.contains("lower") && key.contains("final") -> R.string.round_lower_final
        key.contains("semi") -> R.string.round_semifinals
        key.contains("quarter") -> R.string.round_quarterfinals
        key.contains("round of 16") || key == "1/8" -> R.string.round_of_16
        else -> null
    }
    return if (res != null) stringResource(res) else trimmed
}

private fun findParentForTeam(
    teamId: Long?,
    teamName: String?,
    prevMatches: List<BracketMatch>,
): BracketMatch? {
    val cleanId = teamId?.takeIf { it > 0 }
    val cleanName = teamName?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotBlank() }
    if (cleanId == null && cleanName == null) return null
    return prevMatches.firstOrNull { p ->
        (cleanId != null && (p.team1Id == cleanId || p.team2Id == cleanId)) ||
            (cleanName != null && (
                p.team1Name?.trim()?.lowercase(Locale.US) == cleanName ||
                    p.team2Name?.trim()?.lowercase(Locale.US) == cleanName
                ))
    }
}

private fun formatBracketDate(epochSec: Long?): String {
    if (epochSec == null || epochSec <= 0L) return ""
    return BracketDateFormat.get()!!.format(Date(epochSec * 1000))
}

@Composable
private fun PlayoffMatchCard(
    match: BracketMatch,
    scoresVisible: Boolean,
    onOpenMatch: (Long) -> Unit,
    hideTeam1: Boolean = false,
    hideTeam2: Boolean = false,
    isFinalRound: Boolean = false,
    width: Dp = MatchCardWidth,
) {
    val tbd = stringResource(R.string.tbd)
    val hasWinner = scoresVisible && (match.winner == 1 || match.winner == 2)
    Column(
        modifier = Modifier
            .width(width)
            .height(MatchCardHeight)
            .clip(RoundedCornerShape(6.dp))
            .background(Color(0xFF1A1F2A))
            .border(1.dp, DotaHairline, RoundedCornerShape(6.dp))
            .then(
                if (match.matchId != null && match.matchId > 0) {
                    Modifier.clickable { onOpenMatch(match.matchId) }
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.SpaceEvenly,
    ) {
        PlayoffTeamLine(
            name = if (hideTeam1) tbd else (match.team1Name ?: tbd),
            logoUrl = if (hideTeam1) null else match.team1LogoUrl,
            score = if (scoresVisible) match.team1Score else null,
            won = scoresVisible && match.winner == 1,
            dimmed = hasWinner && match.winner != 1,
            showTrophy = isFinalRound && scoresVisible && match.winner == 1,
        )
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(DotaHairline.copy(alpha = 0.6f)),
        )
        PlayoffTeamLine(
            name = if (hideTeam2) tbd else (match.team2Name ?: tbd),
            logoUrl = if (hideTeam2) null else match.team2LogoUrl,
            score = if (scoresVisible) match.team2Score else null,
            won = scoresVisible && match.winner == 2,
            dimmed = hasWinner && match.winner != 2,
            showTrophy = isFinalRound && scoresVisible && match.winner == 2,
        )
    }
}

@Composable
private fun PlayoffTeamLine(
    name: String,
    logoUrl: String?,
    score: Int?,
    won: Boolean,
    dimmed: Boolean = false,
    showTrophy: Boolean = false,
) {
    val contentAlpha = if (dimmed) 0.45f else 1f
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ThumbAsyncImage(
            model = logoUrl,
            contentDescription = name,
            modifier = Modifier
                .alpha(contentAlpha)
                .clip(RoundedCornerShape(2.dp))
                .background(Color(0xFF12151C)),
            size = 22.dp,
            contentScale = ContentScale.Fit,
        )
        Text(
            name,
            color = when {
                won -> DotaCream
                dimmed -> DotaMuted
                else -> DotaCream
            },
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 6.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = if (won) FontWeight.Bold else FontWeight.Normal,
            ),
        )
        Box(
            Modifier
                .width(1.dp)
                .height(18.dp)
                .background(Color.White.copy(alpha = 0.35f)),
        )
        Spacer(Modifier.width(6.dp))
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .height(22.dp)
                .then(
                    if (showTrophy) {
                        Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(DotaGold.copy(alpha = 0.92f))
                            .padding(horizontal = 6.dp)
                    } else {
                        Modifier.padding(horizontal = 4.dp)
                    },
                ),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    score?.toString() ?: "—",
                    color = when {
                        showTrophy -> Color(0xFF1A1208)
                        won -> DotaGold
                        dimmed -> DotaMuted
                        else -> DotaCream
                    },
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                )
                if (showTrophy) {
                    Spacer(Modifier.width(3.dp))
                    Icon(
                        Icons.Filled.EmojiEvents,
                        contentDescription = null,
                        tint = Color(0xFF1A1208),
                        modifier = Modifier.size(12.dp),
                    )
                }
            }
        }
    }
}

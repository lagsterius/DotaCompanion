package com.dotacompanion.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults.Indicator
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.dotacompanion.R
import com.dotacompanion.data.opendota.MatchUnavailableException
import com.dotacompanion.data.opendota.RateLimitException
import com.dotacompanion.ui.theme.DotaBackgroundBrush
import com.dotacompanion.ui.theme.DotaButtonBorder
import com.dotacompanion.ui.theme.DotaButtonFill
import com.dotacompanion.ui.theme.DotaCream
import com.dotacompanion.ui.theme.DotaGold
import com.dotacompanion.ui.theme.DotaHairline
import com.dotacompanion.ui.theme.DotaMuted
import com.dotacompanion.ui.theme.DotaPanel
import com.dotacompanion.ui.theme.DotaPanelElevated
import java.io.IOException

@Composable
fun DotaScaffoldBackground(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(DotaBackgroundBrush),
    ) {
        content()
    }
}

/** Pull down (content moves down) to refresh the visible tab/page. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DotaPullRefresh(
    refreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val state = rememberPullToRefreshState()
    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = onRefresh,
        modifier = modifier.fillMaxSize(),
        state = state,
        indicator = {
            Indicator(
                modifier = Modifier.align(Alignment.TopCenter),
                isRefreshing = refreshing,
                containerColor = DotaPanelElevated,
                color = DotaGold,
                state = state,
            )
        },
        content = content,
    )
}

@Composable
fun DotaPanel(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RectangleShape)
            .background(DotaPanel)
            .border(1.dp, DotaHairline, RectangleShape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(14.dp),
        content = content,
    )
}

/**
 * Flat rectangular action control — muted fill, hairline border, no corner radius.
 */
@Composable
fun DotaButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .clip(RectangleShape)
            .background(if (enabled) DotaButtonFill else DotaButtonFill.copy(alpha = 0.45f))
            .border(
                1.dp,
                if (enabled) DotaButtonBorder else DotaButtonBorder.copy(alpha = 0.35f),
                RectangleShape,
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

@Composable
fun DotaButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    DotaButton(onClick = onClick, modifier = modifier, enabled = enabled) {
        Text(
            text = text,
            color = if (enabled) DotaCream else DotaMuted,
            style = MaterialTheme.typography.labelLarge.copy(color = DotaCream),
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
fun SourceBadge(label: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        text = label.uppercase(),
        style = MaterialTheme.typography.labelLarge,
        color = DotaCream,
        modifier = modifier
            .clip(RectangleShape)
            .background(color.copy(alpha = 0.75f))
            .border(1.dp, color.copy(alpha = 0.35f), RectangleShape)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleLarge,
        color = DotaGold,
        modifier = modifier.padding(vertical = 8.dp),
    )
}

@Composable
fun LoadingBox(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(color = DotaGold)
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.loading), color = DotaMuted)
        }
    }
}

@Composable
fun ErrorBox(
    error: Throwable?,
    modifier: Modifier = Modifier,
    onRetry: () -> Unit,
) {
    val message = when (error) {
        is RateLimitException -> stringResource(R.string.error_rate_limit)
        is MatchUnavailableException -> stringResource(R.string.error_match_unavailable)
        is IOException -> stringResource(R.string.error_network)
        else -> stringResource(R.string.error_generic)
    }
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(24.dp),
        ) {
            Text(message, color = DotaCream, style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(16.dp))
            DotaButton(
                text = stringResource(R.string.retry),
                onClick = onRetry,
            )
        }
    }
}

@Composable
fun EmptyBox(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(stringResource(R.string.empty_list), color = DotaMuted)
    }
}

@Composable
fun MetaRow(label: String, value: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, color = DotaMuted, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.width(12.dp))
        Text(
            value,
            color = DotaCream,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
    }
}

fun formatDuration(seconds: Int?): String {
    if (seconds == null) return "—"
    val m = seconds / 60
    val s = seconds % 60
    return "%d:%02d".format(m, s)
}

fun formatWinRate(wins: Int?, losses: Int?): String {
    val w = wins ?: return "—"
    val l = losses ?: 0
    val total = w + l
    if (total == 0) return "—"
    return "%.1f%%".format(w * 100.0 / total)
}

/**
 * Decodes OpenDota/Steam [rankTier] (e.g. 75 → Divine 5★, 80 + lb → Immortal #12).
 */
fun formatPlayerRank(rankTier: Int?, leaderboardRank: Int? = null): String {
    if (rankTier == null || rankTier <= 0) return "—"
    val medal = rankTier / 10
    val stars = rankTier % 10
    val medalName = when (medal) {
        1 -> "Herald"
        2 -> "Guardian"
        3 -> "Crusader"
        4 -> "Archon"
        5 -> "Legend"
        6 -> "Ancient"
        7 -> "Divine"
        8 -> "Immortal"
        else -> return rankTier.toString()
    }
    return when {
        medal == 8 && leaderboardRank != null && leaderboardRank > 0 ->
            "$medalName #$leaderboardRank"
        medal == 8 -> medalName
        stars in 1..5 -> "$medalName $stars★"
        else -> medalName
    }
}

/**
 * List/thumbnail image decoded at roughly [size]×density to avoid full-res decode jank while scrolling.
 */
@Composable
fun ThumbAsyncImage(
    model: Any?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    contentScale: ContentScale = ContentScale.Crop,
) {
    val context = LocalContext.current
    val px = with(LocalDensity.current) { size.roundToPx().coerceAtLeast(1) }
    val request = remember(model, px) {
        ImageRequest.Builder(context)
            .data(model)
            .size(px)
            .crossfade(false)
            .build()
    }
    AsyncImage(
        model = request,
        contentDescription = contentDescription,
        modifier = modifier.size(size),
        contentScale = contentScale,
    )
}

@Composable
fun MatchTeamScoreLine(
    name: String,
    logoUrl: String?,
    score: Int?,
    highlight: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val logoModifier = Modifier
            .clip(RectangleShape)
        if (!logoUrl.isNullOrBlank()) {
            ThumbAsyncImage(
                model = logoUrl,
                contentDescription = name,
                modifier = logoModifier,
                size = 28.dp,
                contentScale = ContentScale.Fit,
            )
        } else {
            Box(logoModifier.size(28.dp), contentAlignment = Alignment.Center) {
                Text(
                    text = name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?",
                    color = DotaMuted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = name,
            color = if (highlight) DotaGold else DotaCream,
            fontWeight = FontWeight.SemiBold,
            fontSize = 15.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = score?.toString() ?: "—",
            color = if (highlight) DotaGold else DotaCream,
            fontWeight = FontWeight.Bold,
            fontSize = 16.sp,
        )
    }
}

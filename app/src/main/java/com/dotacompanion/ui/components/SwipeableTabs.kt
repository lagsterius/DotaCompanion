package com.dotacompanion.ui.components

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Content pager synced with an external tab index (TabRow / custom chips).
 *
 * [onPageChange] fires only when a page has settled — keeps parents from
 * recomposing / loading data mid-swipe.
 * [onVisualPageChange] follows the indicator during a swipe (target/settled).
 */
@Composable
fun SwipeableTabs(
    pageCount: Int,
    selectedPage: Int,
    onPageChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    userScrollEnabled: Boolean = true,
    onVisualPageChange: ((Int) -> Unit)? = null,
    pageContent: @Composable (page: Int) -> Unit,
) {
    val lastIndex = (pageCount - 1).coerceAtLeast(0)
    val pagerState = rememberPagerState(
        initialPage = selectedPage.coerceIn(0, lastIndex),
        pageCount = { pageCount },
    )

    // Tab click / external selection → pager (do not fight an in-progress swipe).
    LaunchedEffect(selectedPage, pageCount) {
        val target = selectedPage.coerceIn(0, lastIndex)
        if (pagerState.settledPage != target && !pagerState.isScrollInProgress) {
            pagerState.animateScrollToPage(target)
        }
    }

    // Settled page → parent state / data loading (avoid mid-swipe recomposition).
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { page -> onPageChange(page) }
    }

    // Visual indicator follows target while the user is dragging.
    if (onVisualPageChange != null) {
        LaunchedEffect(pagerState, onVisualPageChange) {
            snapshotFlow {
                if (pagerState.isScrollInProgress) pagerState.targetPage
                else pagerState.settledPage
            }
                .distinctUntilChanged()
                .collect { page -> onVisualPageChange(page) }
        }
    }

    HorizontalPager(
        state = pagerState,
        modifier = modifier.fillMaxSize(),
        userScrollEnabled = userScrollEnabled,
        beyondViewportPageCount = 0,
        key = { it },
    ) { page ->
        pageContent(page)
    }
}

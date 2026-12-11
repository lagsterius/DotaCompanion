package com.dotacompanion.data

import com.dotacompanion.domain.model.LeaderboardRegion
import com.dotacompanion.domain.model.TournamentStatus
import com.dotacompanion.domain.repository.MatchRepository
import com.dotacompanion.domain.repository.NewsRepository
import com.dotacompanion.domain.repository.PreferencesRepository
import com.dotacompanion.domain.repository.TournamentRepository
import com.dotacompanion.domain.repository.WikiRepository
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * While the app is foregrounded and interactive loads are quiet, softly refresh
 * matches / rankings / tournaments / news so tabs open with warm data.
 */
@Singleton
class IdleDataPrefetcher @Inject constructor(
    private val matchRepository: MatchRepository,
    private val tournamentRepository: TournamentRepository,
    private val wikiRepository: WikiRepository,
    private val newsRepository: NewsRepository,
    private val preferencesRepository: PreferencesRepository,
) {
    private val busyCount = AtomicInteger(0)
    private val running = AtomicBoolean(false)
    private val mutex = Mutex()
    private var job: Job? = null

    fun trackBusy(block: Boolean) {
        if (block) busyCount.incrementAndGet() else busyCount.updateAndGet { (it - 1).coerceAtLeast(0) }
    }

    fun start(scope: CoroutineScope) {
        if (!running.compareAndSet(false, true)) return
        job = scope.launch {
            delay(20_000)
            while (isActive) {
                if (busyCount.get() == 0) {
                    runCatching { prefetchOnce() }
                }
                delay(PREFETCH_PERIOD_MS)
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        running.set(false)
    }

    private suspend fun prefetchOnce() = mutex.withLock {
        matchRepository.getLiveGames()
        matchRepository.getRecentProMatches()
        // Upcoming pulls Liquipedia tournament details — only warm when already idle/cached.
        runCatching { matchRepository.getUpcomingProMatches() }
        tournamentRepository.getTournaments(TournamentStatus.RUNNING)
        if (tournamentRepository.isUsingLiquipedia()) {
            tournamentRepository.getTournaments(TournamentStatus.UPCOMING)
        }
        wikiRepository.getLeaderboard(LeaderboardRegion.EUROPE, forceRefresh = false)
        wikiRepository.getHeroes()
        val sources = preferencesRepository.enabledNewsSources.first()
        newsRepository.getNews(sources)
    }

    companion object {
        private const val PREFETCH_PERIOD_MS = 3L * 60_000
    }
}

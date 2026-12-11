package com.dotacompanion.data

import com.dotacompanion.domain.model.FavoriteType
import com.dotacompanion.domain.model.LeaderboardRegion
import com.dotacompanion.domain.model.TournamentStatus
import com.dotacompanion.domain.repository.MatchRepository
import com.dotacompanion.domain.repository.NewsRepository
import com.dotacompanion.domain.repository.PlayerRepository
import com.dotacompanion.domain.repository.PreferencesRepository
import com.dotacompanion.domain.repository.TeamRepository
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
    private val teamRepository: TeamRepository,
    private val playerRepository: PlayerRepository,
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
        val running = tournamentRepository.getTournaments(TournamentStatus.RUNNING)
            .getOrDefault(emptyList())
        // Warm top-2 active tournament details (instant open on Tournaments tab).
        running.take(2).forEach { t ->
            runCatching { tournamentRepository.getTournamentDetails(t.id) }
        }
        // Warm up to 3 favorite teams/players in background.
        val favs = preferencesRepository.favorites.first()
        favs.filter { it.type == FavoriteType.TEAM }.take(3).forEach { ref ->
            ref.id.toLongOrNull()?.let { id -> runCatching { teamRepository.getTeam(id) } }
        }
        favs.filter { it.type == FavoriteType.PLAYER }.take(2).forEach { ref ->
            ref.id.toLongOrNull()?.let { id -> runCatching { playerRepository.getPlayer(id) } }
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

package com.dotacompanion.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.dotacompanion.data.local.ApiCacheStore
import com.dotacompanion.domain.model.TournamentStatus
import com.dotacompanion.domain.repository.NewsRepository
import com.dotacompanion.domain.repository.PreferencesRepository
import com.dotacompanion.domain.repository.TournamentRepository
import com.dotacompanion.domain.repository.WikiRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first

/**
 * Low-energy background refresh: Wi‑Fi preferred path via UNMETERED,
 * battery-not-low, long period + flex window so WorkManager batches with system jobs.
 */
@HiltWorker
class CacheRefreshWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val tournamentRepository: TournamentRepository,
    private val newsRepository: NewsRepository,
    private val wikiRepository: WikiRepository,
    private val preferencesRepository: PreferencesRepository,
    private val apiCacheStore: ApiCacheStore,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            tournamentRepository.getTournaments(TournamentStatus.RUNNING)
            if (tournamentRepository.isUsingLiquipedia()) {
                tournamentRepository.getTournaments(TournamentStatus.UPCOMING)
            }
            val sources = preferencesRepository.enabledNewsSources.first()
            newsRepository.getNews(sources)
            wikiRepository.getHeroes()
            apiCacheStore.prune()
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        private const val UNIQUE_NAME = "cache_refresh_low_power"
        /** Soft TTL companion; actual HTTP/Room TTLs are shorter for interactive use. */
        private const val PERIOD_HOURS = 6L
        private const val FLEX_HOURS = 2L

        fun enqueue(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.UNMETERED)
                .setRequiresBatteryNotLow(true)
                .setRequiresCharging(false)
                .build()
            val request = PeriodicWorkRequestBuilder<CacheRefreshWorker>(
                PERIOD_HOURS,
                TimeUnit.HOURS,
                FLEX_HOURS,
                TimeUnit.HOURS,
            )
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_NAME)
        }
    }
}

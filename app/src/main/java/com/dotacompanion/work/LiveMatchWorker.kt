package com.dotacompanion.work

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.dotacompanion.R
import com.dotacompanion.domain.repository.MatchRepository
import com.dotacompanion.domain.repository.PreferencesRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first

@HiltWorker
class LiveMatchWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val matchRepository: MatchRepository,
    private val preferencesRepository: PreferencesRepository,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val enabled = preferencesRepository.notificationsEnabled.first()
        if (!enabled) return Result.success()

        val favorites = preferencesRepository.favoriteTeamIds.first()
        if (favorites.isEmpty()) return Result.success()

        val games = matchRepository.getLiveGames().getOrElse { return Result.retry() }
        val interesting = games.filter {
            (it.radiantTeamId != null && it.radiantTeamId in favorites) ||
                (it.direTeamId != null && it.direTeamId in favorites)
        }
        if (interesting.isEmpty()) return Result.success()

        ensureChannel()
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        interesting.take(3).forEachIndexed { index, game ->
            val title = applicationContext.getString(R.string.notification_title_live)
            val text =
                "${game.radiantTeamName ?: "Radiant"} ${game.radiantScore} : ${game.direScore} ${game.direTeamName ?: "Dire"}"
            val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle(title)
                .setContentText(text)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setAutoCancel(true)
                .build()
            manager.notify(1000 + index, notification)
        }
        return Result.success()
    }

    private fun ensureChannel() {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            applicationContext.getString(R.string.notification_channel_live),
            NotificationManager.IMPORTANCE_DEFAULT,
        )
        manager.createNotificationChannel(channel)
    }

    companion object {
        private const val CHANNEL_ID = "live_matches"
        private const val UNIQUE_NAME = "live_match_poll"

        fun enqueue(context: Context, intervalMinutes: Int) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true)
                .build()
            val minutes = intervalMinutes.coerceIn(15, 60).toLong()
            val request = PeriodicWorkRequestBuilder<LiveMatchWorker>(
                minutes,
                TimeUnit.MINUTES,
                (minutes / 3).coerceAtLeast(5),
                TimeUnit.MINUTES,
            )
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request,
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_NAME)
        }
    }
}

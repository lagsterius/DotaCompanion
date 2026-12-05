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
import com.dotacompanion.domain.model.FavoriteType
import com.dotacompanion.domain.model.MatchLifecycle
import com.dotacompanion.domain.model.MatchSummary
import com.dotacompanion.domain.model.NotificationSettings
import com.dotacompanion.domain.repository.MatchRepository
import com.dotacompanion.domain.repository.PreferencesRepository
import com.dotacompanion.domain.repository.TournamentRepository
import com.dotacompanion.notifications.NotificationDeepLink
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first

@HiltWorker
class LiveMatchWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val matchRepository: MatchRepository,
    private val tournamentRepository: TournamentRepository,
    private val preferencesRepository: PreferencesRepository,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val settings = preferencesRepository.notificationSettings.first()
        if (!settings.masterEnabled) return Result.success()
        if (!settings.liveMatches && !settings.upcomingMatches && !settings.matchResults) {
            return Result.success()
        }

        val favorites = preferencesRepository.favorites.first()
        val favoriteTeams = favorites
            .filter { it.type == FavoriteType.TEAM }
            .mapNotNull { it.id.toLongOrNull() }
            .toSet()
        val favoriteTournaments = favorites
            .filter { it.type == FavoriteType.TOURNAMENT }
            .map { it.id }
            .toSet()

        if (settings.favoriteOnly && favoriteTeams.isEmpty() && favoriteTournaments.isEmpty()) {
            return Result.success()
        }

        ensureChannels()
        val already = preferencesRepository.getNotifiedAlertKeys().toMutableSet()

        if (settings.liveMatches) {
            val games = matchRepository.getLiveGames().getOrElse { emptyList() }
            val interesting = games.filter { game ->
                if (!settings.favoriteOnly) return@filter true
                (game.radiantTeamId != null && game.radiantTeamId in favoriteTeams) ||
                    (game.direTeamId != null && game.direTeamId in favoriteTeams)
            }
            interesting.take(3).forEach { game ->
                val matchId = game.matchId?.takeIf { it > 0 }
                val key = "live-${matchId ?: "t-${game.radiantTeamId}-${game.direTeamId}"}"
                if (!claimAndPersist(key, already)) return@forEach
                val text =
                    "${game.radiantTeamName ?: "Radiant"} ${game.radiantScore} : ${game.direScore} ${game.direTeamName ?: "Dire"}"
                val deepLink = when {
                    matchId != null -> NotificationDeepLink.Match(matchId)
                    game.radiantTeamId != null && game.radiantTeamId in favoriteTeams ->
                        NotificationDeepLink.Team(game.radiantTeamId)
                    game.direTeamId != null && game.direTeamId in favoriteTeams ->
                        NotificationDeepLink.Team(game.direTeamId!!)
                    else -> NotificationDeepLink.LiveTab
                }
                post(
                    alertKey = key,
                    channel = CHANNEL_LIVE,
                    title = applicationContext.getString(R.string.notification_title_live),
                    text = text,
                    deepLink = deepLink,
                )
            }
        }

        if (settings.matchResults) {
            val nowSec = System.currentTimeMillis() / 1000
            val windowSec = 6 * 60 * 60L
            val matches = matchRepository.getRecentProMatches().getOrElse { emptyList() }
            matches
                .filter { match ->
                    val start = match.startTime ?: return@filter false
                    val end = start + (match.duration ?: 0)
                    end in (nowSec - windowSec)..nowSec &&
                        involvesFavorites(match, favoriteTeams, settings, tournamentFavorite = false)
                }
                .take(5)
                .forEach { match ->
                    if (match.matchId <= 0L) return@forEach
                    val key = "result-${match.matchId}"
                    if (!claimAndPersist(key, already)) return@forEach
                    val winner = when (match.radiantWin) {
                        true -> match.radiantName ?: "Radiant"
                        false -> match.direName ?: "Dire"
                        null -> null
                    }
                    val score =
                        "${match.radiantName ?: "R"} ${match.radiantScore ?: "-"} : ${match.direScore ?: "-"} ${match.direName ?: "D"}"
                    val text = if (winner != null) {
                        applicationContext.getString(R.string.notification_text_result, winner, score)
                    } else {
                        score
                    }
                    post(
                        alertKey = key,
                        channel = CHANNEL_RESULTS,
                        title = applicationContext.getString(R.string.notification_title_result),
                        text = text,
                        deepLink = NotificationDeepLink.Match(match.matchId),
                    )
                }
        }

        if (settings.upcomingMatches) {
            val nowMs = System.currentTimeMillis()
            val horizonMs = 3 * 60 * 60 * 1000L
            val tournamentIds = linkedSetOf<String>().apply {
                addAll(favoriteTournaments)
                if (favoriteTeams.isNotEmpty() || !settings.favoriteOnly) {
                    tournamentRepository.getTournaments(
                        com.dotacompanion.domain.model.TournamentStatus.RUNNING,
                    ).getOrNull().orEmpty().take(6).forEach { add(it.id) }
                }
            }
            tournamentIds.take(10).forEach { tournamentId ->
                val tournamentFavorite = tournamentId in favoriteTournaments
                val details = tournamentRepository.getTournamentDetails(tournamentId).getOrNull()
                    ?: return@forEach
                details.matches
                    .filter { it.lifecycle == MatchLifecycle.UPCOMING }
                    .filter { match ->
                        val startMs = (match.startTime ?: return@filter false) * 1000
                        if (startMs !in nowMs..(nowMs + horizonMs)) return@filter false
                        involvesFavorites(match, favoriteTeams, settings, tournamentFavorite)
                    }
                    .take(3)
                    .forEach { match ->
                        val matchId = match.matchId.takeIf { it > 0 }
                        val key = "up-${matchId ?: "${tournamentId}-${match.radiantName}-${match.direName}-${match.startTime}"}"
                        if (!claimAndPersist(key, already)) return@forEach
                        val whenText = formatStartsIn(match.startTime)
                        val text =
                            "${match.radiantName ?: "TBD"} vs ${match.direName ?: "TBD"} · $whenText"
                        val deepLink = if (matchId != null) {
                            NotificationDeepLink.Match(matchId)
                        } else {
                            NotificationDeepLink.Tournament(tournamentId)
                        }
                        post(
                            alertKey = key,
                            channel = CHANNEL_UPCOMING,
                            title = applicationContext.getString(R.string.notification_title_upcoming),
                            text = text,
                            deepLink = deepLink,
                        )
                    }
            }
        }

        return Result.success()
    }

    /** Marks the alert as sent in prefs first so retries cannot duplicate it. */
    private suspend fun claimAndPersist(key: String, already: MutableSet<String>): Boolean {
        if (key in already) return false
        already += key
        preferencesRepository.addNotifiedAlertKeys(setOf(key))
        return true
    }

    private fun involvesFavorites(
        match: MatchSummary,
        favoriteTeams: Set<Long>,
        settings: NotificationSettings,
        tournamentFavorite: Boolean,
    ): Boolean {
        if (!settings.favoriteOnly) return true
        if (tournamentFavorite) return true
        return (match.radiantTeamId != null && match.radiantTeamId in favoriteTeams) ||
            (match.direTeamId != null && match.direTeamId in favoriteTeams)
    }

    private fun formatStartsIn(startTimeSec: Long?): String {
        if (startTimeSec == null) return applicationContext.getString(R.string.tab_upcoming)
        val deltaMin = ((startTimeSec * 1000 - System.currentTimeMillis()) / 60_000).toInt()
        return when {
            deltaMin <= 0 -> applicationContext.getString(R.string.notification_starts_soon)
            deltaMin < 60 -> applicationContext.getString(R.string.notification_starts_in_min, deltaMin)
            else -> applicationContext.getString(R.string.notification_starts_in_hours, deltaMin / 60)
        }
    }

    private fun post(
        alertKey: String,
        channel: String,
        title: String,
        text: String,
        deepLink: NotificationDeepLink,
    ) {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        val notifyId = NotificationDeepLink.notificationId(alertKey)
        val contentIntent = NotificationDeepLink.pendingIntent(
            context = applicationContext,
            deepLink = deepLink,
            requestCode = notifyId,
        )
        val notification = NotificationCompat.Builder(applicationContext, channel)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(contentIntent)
            .build()
        manager.notify(notifyId, notification)
    }

    private fun ensureChannels() {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        listOf(
            CHANNEL_LIVE to R.string.notification_channel_live,
            CHANNEL_UPCOMING to R.string.notification_channel_upcoming,
            CHANNEL_RESULTS to R.string.notification_channel_results,
        ).forEach { (id, nameRes) ->
            manager.createNotificationChannel(
                NotificationChannel(
                    id,
                    applicationContext.getString(nameRes),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ),
            )
        }
    }

    companion object {
        private const val CHANNEL_LIVE = "live_matches"
        private const val CHANNEL_UPCOMING = "upcoming_matches"
        private const val CHANNEL_RESULTS = "match_results"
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

        fun syncSchedule(context: Context, settings: NotificationSettings) {
            val anyType = settings.liveMatches || settings.upcomingMatches || settings.matchResults
            if (settings.masterEnabled && anyType) {
                enqueue(context, settings.pollIntervalMinutes)
            } else {
                cancel(context)
            }
        }
    }
}

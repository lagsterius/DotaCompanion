package com.dotacompanion.notifications

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.dotacompanion.MainActivity
import com.dotacompanion.ui.navigation.TournamentNavId

/**
 * Deep-link payload carried by notification taps into [MainActivity].
 */
sealed class NotificationDeepLink {
    data class Match(val matchId: Long) : NotificationDeepLink()
    data class Tournament(val tournamentId: String) : NotificationDeepLink()
    data class Team(val teamId: Long) : NotificationDeepLink()
    data object LiveTab : NotificationDeepLink()

    companion object {
        const val EXTRA_TYPE = "dc_notification_type"
        const val EXTRA_ID = "dc_notification_id"

        private const val TYPE_MATCH = "match"
        private const val TYPE_TOURNAMENT = "tournament"
        private const val TYPE_TEAM = "team"
        private const val TYPE_LIVE = "live"

        fun fromIntent(intent: Intent?): NotificationDeepLink? {
            if (intent == null) return null
            val type = intent.getStringExtra(EXTRA_TYPE) ?: return null
            val id = intent.getStringExtra(EXTRA_ID).orEmpty()
            return when (type) {
                TYPE_MATCH -> id.toLongOrNull()?.takeIf { it > 0 }?.let { Match(it) }
                TYPE_TOURNAMENT -> id.takeIf { it.isNotBlank() }?.let { Tournament(it) }
                TYPE_TEAM -> id.toLongOrNull()?.takeIf { it > 0 }?.let { Team(it) }
                TYPE_LIVE -> LiveTab
                else -> null
            }
        }

        fun clearFromIntent(intent: Intent?) {
            intent?.removeExtra(EXTRA_TYPE)
            intent?.removeExtra(EXTRA_ID)
        }

        fun pendingIntent(
            context: Context,
            deepLink: NotificationDeepLink,
            requestCode: Int,
        ): PendingIntent {
            val (type, id, path) = when (deepLink) {
                is Match -> Triple(TYPE_MATCH, deepLink.matchId.toString(), "match/${deepLink.matchId}")
                is Tournament -> Triple(
                    TYPE_TOURNAMENT,
                    deepLink.tournamentId,
                    "tournament/${TournamentNavId.encode(deepLink.tournamentId)}",
                )
                is Team -> Triple(TYPE_TEAM, deepLink.teamId.toString(), "team/${deepLink.teamId}")
                LiveTab -> Triple(TYPE_LIVE, "tab", "live")
            }
            val intent = Intent(context, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                data = Uri.parse("dotacompanion://notify/$path")
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_TYPE, type)
                putExtra(EXTRA_ID, id)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
            return PendingIntent.getActivity(context, requestCode, intent, flags)
        }

        /** Stable notification id so Android replaces the same alert instead of stacking. */
        fun notificationId(alertKey: String): Int =
            alertKey.hashCode() and 0x7fffffff
    }
}

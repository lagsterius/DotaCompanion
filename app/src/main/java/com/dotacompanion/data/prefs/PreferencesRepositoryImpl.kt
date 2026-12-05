package com.dotacompanion.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.dotacompanion.domain.model.FavoriteRef
import com.dotacompanion.domain.model.NewsSource
import com.dotacompanion.domain.model.NotificationSettings
import com.dotacompanion.domain.repository.PreferencesRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore("dota_companion_prefs")

@Singleton
class PreferencesRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
) : PreferencesRepository {

    private object Keys {
        val newsSources = stringSetPreferencesKey("news_sources")
        val favorites = stringSetPreferencesKey("favorite_teams") // legacy team ids
        val favoriteItems = stringSetPreferencesKey("favorite_items")
        val notifications = booleanPreferencesKey("notifications_enabled")
        val notifyLive = booleanPreferencesKey("notify_live")
        val notifyUpcoming = booleanPreferencesKey("notify_upcoming")
        val notifyResults = booleanPreferencesKey("notify_results")
        val notifyFavoriteOnly = booleanPreferencesKey("notify_favorite_only")
        val notifiedAlerts = stringSetPreferencesKey("notified_alert_keys")
        val pollInterval = intPreferencesKey("poll_interval_min")
        val pastTournamentsDays = intPreferencesKey("past_tournaments_days")
        val language = stringPreferencesKey("language_tag")
    }

    private val defaultSources = NewsSource.entries.map { it.id }.toSet()

    override val enabledNewsSources: Flow<Set<NewsSource>> =
        context.dataStore.data.map { prefs ->
            val raw = prefs[Keys.newsSources] ?: defaultSources
            raw.mapNotNull { NewsSource.fromId(it) }.toSet()
                .ifEmpty { NewsSource.entries.toSet() }
        }

    override val favorites: Flow<Set<FavoriteRef>> =
        context.dataStore.data.map { prefs ->
            val modern = prefs[Keys.favoriteItems].orEmpty().mapNotNull { FavoriteRef.parse(it) }
            val legacy = prefs[Keys.favorites].orEmpty().mapNotNull {
                it.toLongOrNull()?.let { id -> FavoriteRef.team(id) }
            }
            (modern + legacy).toSet()
        }

    override val favoriteTeamIds: Flow<Set<Long>> =
        favorites.map { refs ->
            refs.filter { it.type == com.dotacompanion.domain.model.FavoriteType.TEAM }
                .mapNotNull { it.id.toLongOrNull() }
                .toSet()
        }

    override val notificationsEnabled: Flow<Boolean> =
        context.dataStore.data.map { it[Keys.notifications] ?: true }

    override val notificationSettings: Flow<NotificationSettings> =
        context.dataStore.data.map { prefs ->
            NotificationSettings(
                masterEnabled = prefs[Keys.notifications] ?: true,
                liveMatches = prefs[Keys.notifyLive] ?: true,
                upcomingMatches = prefs[Keys.notifyUpcoming] ?: true,
                matchResults = prefs[Keys.notifyResults] ?: true,
                favoriteOnly = prefs[Keys.notifyFavoriteOnly] ?: true,
                pollIntervalMinutes = prefs[Keys.pollInterval] ?: 15,
            )
        }

    override val pollIntervalMinutes: Flow<Int> =
        context.dataStore.data.map { it[Keys.pollInterval] ?: 15 }

    override val pastTournamentsDays: Flow<Int> =
        context.dataStore.data.map { it[Keys.pastTournamentsDays] ?: 30 }

    override val languageTag: Flow<String> =
        context.dataStore.data.map { it[Keys.language] ?: "system" }

    override suspend fun setNewsSourceEnabled(source: NewsSource, enabled: Boolean) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.newsSources] ?: defaultSources
            prefs[Keys.newsSources] = if (enabled) current + source.id else current - source.id
        }
    }

    override suspend fun toggleFavoriteTeam(teamId: Long) {
        toggleFavorite(FavoriteRef.team(teamId))
    }

    override suspend fun toggleFavorite(ref: FavoriteRef) {
        context.dataStore.edit { prefs ->
            val modern = prefs[Keys.favoriteItems].orEmpty().toMutableSet()
            val legacyTeams = prefs[Keys.favorites].orEmpty().toMutableSet()
            val key = ref.storageKey
            val isTeam = ref.type == com.dotacompanion.domain.model.FavoriteType.TEAM
            val currentlyFavorite = key in modern || (isTeam && ref.id in legacyTeams)

            if (currentlyFavorite) {
                modern.remove(key)
                if (isTeam) legacyTeams.remove(ref.id)
            } else {
                modern.add(key)
                if (isTeam) legacyTeams.add(ref.id)
            }

            prefs[Keys.favoriteItems] = modern.toSet()
            if (isTeam) {
                prefs[Keys.favorites] = legacyTeams.toSet()
            }
        }
    }

    override suspend fun setNotificationsEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.notifications] = enabled }
    }

    override suspend fun setNotificationLiveEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.notifyLive] = enabled }
    }

    override suspend fun setNotificationUpcomingEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.notifyUpcoming] = enabled }
    }

    override suspend fun setNotificationResultsEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.notifyResults] = enabled }
    }

    override suspend fun setNotificationFavoriteOnly(enabled: Boolean) {
        context.dataStore.edit { it[Keys.notifyFavoriteOnly] = enabled }
    }

    override suspend fun setPollIntervalMinutes(minutes: Int) {
        context.dataStore.edit { it[Keys.pollInterval] = minutes.coerceIn(5, 60) }
    }

    override suspend fun setPastTournamentsDays(days: Int) {
        val allowed = listOf(14, 30, 60, 90)
        val nearest = allowed.minBy { kotlin.math.abs(it - days) }
        context.dataStore.edit { it[Keys.pastTournamentsDays] = nearest }
    }

    override suspend fun setLanguageTag(tag: String) {
        context.dataStore.edit { it[Keys.language] = tag }
    }

    override suspend fun getNotifiedAlertKeys(): Set<String> =
        context.dataStore.data.map { it[Keys.notifiedAlerts].orEmpty() }.first()

    override suspend fun addNotifiedAlertKeys(keys: Set<String>) {
        if (keys.isEmpty()) return
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.notifiedAlerts].orEmpty()
            // Keep newest keys; LinkedHashSet preserves insertion order for eviction.
            val merged = LinkedHashSet(current)
            merged.addAll(keys)
            while (merged.size > 500) {
                val first = merged.firstOrNull() ?: break
                merged.remove(first)
            }
            prefs[Keys.notifiedAlerts] = merged.toSet()
        }
    }
}

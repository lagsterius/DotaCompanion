package com.dotacompanion.ui.settings

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.dotacompanion.R
import com.dotacompanion.domain.model.NewsSource
import com.dotacompanion.domain.model.NotificationSettings
import com.dotacompanion.domain.repository.PreferencesRepository
import com.dotacompanion.ui.components.DotaPanel
import com.dotacompanion.ui.components.SectionTitle
import com.dotacompanion.ui.components.SourceBadge
import com.dotacompanion.ui.theme.DotaButtonBorder
import com.dotacompanion.ui.theme.DotaCream
import com.dotacompanion.ui.theme.DotaGold
import com.dotacompanion.ui.theme.DotaHairline
import com.dotacompanion.ui.theme.DotaMuted
import com.dotacompanion.work.LiveMatchWorker
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val preferencesRepository: PreferencesRepository,
) : ViewModel() {
    val enabledSources = preferencesRepository.enabledNewsSources
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NewsSource.entries.toSet())
    val notificationSettings = preferencesRepository.notificationSettings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NotificationSettings())
    val language = preferencesRepository.languageTag
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "system")
    val pastTournamentsDays = preferencesRepository.pastTournamentsDays
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 30)

    fun setSource(source: NewsSource, enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setNewsSourceEnabled(source, enabled) }
    }

    fun setNotifications(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setNotificationsEnabled(enabled) }
    }

    fun setNotifyLive(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setNotificationLiveEnabled(enabled) }
    }

    fun setNotifyUpcoming(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setNotificationUpcomingEnabled(enabled) }
    }

    fun setNotifyResults(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setNotificationResultsEnabled(enabled) }
    }

    fun setFavoriteOnly(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setNotificationFavoriteOnly(enabled) }
    }

    fun setInterval(minutes: Int) {
        viewModelScope.launch { preferencesRepository.setPollIntervalMinutes(minutes) }
    }

    fun setPastTournamentsDays(days: Int) {
        viewModelScope.launch { preferencesRepository.setPastTournamentsDays(days) }
    }

    fun setLanguage(tag: String) {
        viewModelScope.launch { preferencesRepository.setLanguageTag(tag) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: (() -> Unit)? = null,
    onOpenFavorites: (() -> Unit)? = null,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val sources by viewModel.enabledSources.collectAsStateWithLifecycle()
    val notif by viewModel.notificationSettings.collectAsStateWithLifecycle()
    val language by viewModel.language.collectAsStateWithLifecycle()
    val pastDays by viewModel.pastTournamentsDays.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(stringResource(R.string.settings)) },
            navigationIcon = {
                if (onBack != null) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = DotaCream)
                    }
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
        )
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            if (onOpenFavorites != null) {
                DotaPanel(onClick = onOpenFavorites, modifier = Modifier.padding(bottom = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Star, null, tint = DotaGold)
                        Text(
                            stringResource(R.string.nav_favorites),
                            color = DotaCream,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(start = 10.dp),
                        )
                    }
                    Text(
                        stringResource(R.string.settings_favorites_hint),
                        color = DotaMuted,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }

            SectionTitle(stringResource(R.string.notifications))
            Text(
                stringResource(R.string.notifications_hint),
                color = DotaMuted,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            DotaPanel {
                NotifySwitchRow(
                    label = stringResource(R.string.notifications_master),
                    checked = notif.masterEnabled,
                    onCheckedChange = {
                        viewModel.setNotifications(it)
                        scope.launch {
                            LiveMatchWorker.syncSchedule(
                                context,
                                notif.copy(masterEnabled = it),
                            )
                        }
                    },
                )
                if (notif.masterEnabled) {
                    Spacer(Modifier.height(8.dp))
                    NotifySwitchRow(
                        label = stringResource(R.string.notify_live),
                        subtitle = stringResource(R.string.notify_live_hint),
                        checked = notif.liveMatches,
                        onCheckedChange = {
                            viewModel.setNotifyLive(it)
                            scope.launch {
                                LiveMatchWorker.syncSchedule(context, notif.copy(liveMatches = it))
                            }
                        },
                    )
                    NotifySwitchRow(
                        label = stringResource(R.string.notify_upcoming),
                        subtitle = stringResource(R.string.notify_upcoming_hint),
                        checked = notif.upcomingMatches,
                        onCheckedChange = {
                            viewModel.setNotifyUpcoming(it)
                            scope.launch {
                                LiveMatchWorker.syncSchedule(
                                    context,
                                    notif.copy(upcomingMatches = it),
                                )
                            }
                        },
                    )
                    NotifySwitchRow(
                        label = stringResource(R.string.notify_results),
                        subtitle = stringResource(R.string.notify_results_hint),
                        checked = notif.matchResults,
                        onCheckedChange = {
                            viewModel.setNotifyResults(it)
                            scope.launch {
                                LiveMatchWorker.syncSchedule(
                                    context,
                                    notif.copy(matchResults = it),
                                )
                            }
                        },
                    )
                    NotifySwitchRow(
                        label = stringResource(R.string.notify_favorites_only),
                        subtitle = stringResource(R.string.notify_favorites_only_hint),
                        checked = notif.favoriteOnly,
                        onCheckedChange = viewModel::setFavoriteOnly,
                    )
                    Text(
                        "${stringResource(R.string.notification_interval)}: ${notif.pollIntervalMinutes}",
                        color = DotaMuted,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                    Slider(
                        value = notif.pollIntervalMinutes.toFloat(),
                        onValueChange = {
                            val minutes = it.toInt().coerceIn(15, 60)
                            viewModel.setInterval(minutes)
                            if (notif.masterEnabled) {
                                LiveMatchWorker.enqueue(context, minutes)
                            }
                        },
                        valueRange = 15f..60f,
                        steps = 8,
                    )
                }
            }

            SectionTitle(stringResource(R.string.past_tournaments_window))
            Text(
                stringResource(R.string.past_tournaments_window_hint),
                color = DotaMuted,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            DotaPanel(modifier = Modifier.padding(bottom = 12.dp)) {
                Text(
                    stringResource(R.string.past_tournaments_days, pastDays),
                    color = DotaCream,
                    style = MaterialTheme.typography.titleMedium,
                )
                val options = listOf(14, 30, 60, 90)
                Slider(
                    value = options.indexOf(pastDays).coerceAtLeast(0).toFloat(),
                    onValueChange = { idx ->
                        options.getOrNull(idx.toInt().coerceIn(0, options.lastIndex))
                            ?.let(viewModel::setPastTournamentsDays)
                    },
                    valueRange = 0f..(options.lastIndex.toFloat()),
                    steps = options.size - 2,
                )
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    options.forEach { days ->
                        Text(
                            "$days",
                            color = if (days == pastDays) DotaGold else DotaMuted,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            SectionTitle(stringResource(R.string.news_sources))
            NewsSource.entries.forEach { source ->
                DotaPanel(modifier = Modifier.padding(bottom = 8.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = source in sources,
                            onCheckedChange = { viewModel.setSource(source, it) },
                            colors = CheckboxDefaults.colors(
                                checkedColor = DotaButtonBorder,
                                checkmarkColor = DotaCream,
                                uncheckedColor = DotaMuted,
                            ),
                        )
                        SourceBadge(source.displayName, Color(source.colorArgb))
                    }
                }
            }

            SectionTitle(stringResource(R.string.language))
            listOf(
                "system" to R.string.language_system,
                "en" to R.string.language_en,
                "ru" to R.string.language_ru,
            ).forEach { (tag, res) ->
                DotaPanel(
                    modifier = Modifier.padding(bottom = 8.dp),
                    onClick = {
                        viewModel.setLanguage(tag)
                        applyLanguage(context, tag)
                        (context as? Activity)?.recreate()
                    },
                ) {
                    Text(
                        stringResource(res) + if (language == tag) " ✓" else "",
                        color = if (language == tag) DotaGold else DotaCream,
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }

            SectionTitle(stringResource(R.string.cache_background))
            Text(
                stringResource(R.string.cache_background_hint),
                color = DotaMuted,
                style = MaterialTheme.typography.bodyMedium,
            )

            Text(
                stringResource(R.string.about_keys),
                color = DotaMuted,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 16.dp),
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun NotifySwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(label, color = DotaCream)
            if (subtitle != null) {
                Text(subtitle, color = DotaMuted, style = MaterialTheme.typography.bodySmall)
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedTrackColor = DotaButtonBorder,
                checkedThumbColor = DotaCream,
                uncheckedTrackColor = DotaHairline,
                uncheckedThumbColor = DotaMuted,
            ),
        )
    }
}

fun applyLanguage(context: Context, tag: String) {
    val locale = when (tag) {
        "ru" -> Locale.forLanguageTag("ru")
        "en" -> Locale.ENGLISH
        else -> Locale.getDefault()
    }
    Locale.setDefault(locale)
    val config = Configuration(context.resources.configuration)
    config.setLocale(locale)
    context.createConfigurationContext(config)
}

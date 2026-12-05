package com.dotacompanion.ui.settings

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import com.dotacompanion.domain.repository.PreferencesRepository
import com.dotacompanion.ui.components.DotaPanel
import com.dotacompanion.ui.components.SectionTitle
import com.dotacompanion.ui.components.SourceBadge
import com.dotacompanion.ui.theme.DotaCream
import com.dotacompanion.ui.theme.DotaGold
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
    val notifications = preferencesRepository.notificationsEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)
    val interval = preferencesRepository.pollIntervalMinutes
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 15)
    val language = preferencesRepository.languageTag
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "system")

    fun setSource(source: NewsSource, enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setNewsSourceEnabled(source, enabled) }
    }

    fun setNotifications(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setNotificationsEnabled(enabled) }
    }

    fun setInterval(minutes: Int) {
        viewModelScope.launch { preferencesRepository.setPollIntervalMinutes(minutes) }
    }

    fun setLanguage(tag: String) {
        viewModelScope.launch { preferencesRepository.setLanguageTag(tag) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val sources by viewModel.enabledSources.collectAsStateWithLifecycle()
    val notifications by viewModel.notifications.collectAsStateWithLifecycle()
    val interval by viewModel.interval.collectAsStateWithLifecycle()
    val language by viewModel.language.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(stringResource(R.string.settings)) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = DotaCream)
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
                            colors = CheckboxDefaults.colors(checkedColor = DotaGold),
                        )
                        SourceBadge(source.displayName, Color(source.colorArgb))
                    }
                }
            }

            SectionTitle(stringResource(R.string.notifications))
            DotaPanel {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.notifications),
                        color = DotaCream,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = notifications,
                        onCheckedChange = {
                            viewModel.setNotifications(it)
                            scope.launch {
                                if (it) LiveMatchWorker.enqueue(context, interval)
                                else LiveMatchWorker.cancel(context)
                            }
                        },
                        colors = SwitchDefaults.colors(checkedTrackColor = DotaGold),
                    )
                }
                Text(
                    "${stringResource(R.string.notification_interval)}: $interval",
                    color = DotaMuted,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Slider(
                    value = interval.toFloat(),
                    onValueChange = {
                        val minutes = it.toInt().coerceIn(5, 60)
                        viewModel.setInterval(minutes)
                        if (notifications) {
                            LiveMatchWorker.enqueue(context, minutes)
                        }
                    },
                    valueRange = 5f..60f,
                    steps = 10,
                )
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

            Text(
                stringResource(R.string.about_keys),
                color = DotaMuted,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 16.dp),
            )
        }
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

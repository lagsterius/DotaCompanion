package com.dotacompanion.ui.news

import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.dotacompanion.domain.model.NewsArticle
import com.dotacompanion.domain.model.NewsSource
import com.dotacompanion.domain.repository.NewsRepository
import com.dotacompanion.domain.repository.PreferencesRepository
import com.dotacompanion.ui.components.DotaPanel
import com.dotacompanion.ui.components.EmptyBox
import com.dotacompanion.ui.components.ErrorBox
import com.dotacompanion.ui.components.LoadingBox
import com.dotacompanion.ui.components.SourceBadge
import com.dotacompanion.ui.theme.DotaCream
import com.dotacompanion.ui.theme.DotaGold
import com.dotacompanion.ui.theme.DotaMuted
import dagger.hilt.android.lifecycle.HiltViewModel
import java.text.DateFormat
import java.util.Date
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class NewsUiState(
    val loading: Boolean = true,
    val articles: List<NewsArticle> = emptyList(),
    val error: Throwable? = null,
)

@HiltViewModel
class NewsViewModel @Inject constructor(
    private val newsRepository: NewsRepository,
    private val preferencesRepository: PreferencesRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(NewsUiState())
    val state: StateFlow<NewsUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            preferencesRepository.enabledNewsSources.collect { sources ->
                load(sources)
            }
        }
    }

    private fun load(sources: Set<NewsSource>) {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            newsRepository.getNews(sources)
                .onSuccess { list -> _state.update { it.copy(loading = false, articles = list) } }
                .onFailure { e -> _state.update { it.copy(loading = false, error = e) } }
        }
    }

    fun refresh() {
        viewModelScope.launch {
            load(preferencesRepository.enabledNewsSources.first())
        }
    }
}

@Composable
fun NewsScreen(viewModel: NewsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val dateFormat = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)

    Column(Modifier.fillMaxSize()) {
        Text(
            text = stringResource(R.string.nav_news),
            style = MaterialTheme.typography.headlineMedium,
            color = DotaGold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )
        when {
            state.loading -> LoadingBox()
            state.error != null -> ErrorBox(state.error) { viewModel.refresh() }
            state.articles.isEmpty() -> EmptyBox()
            else -> LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(state.articles, key = { it.id }) { article ->
                    DotaPanel(onClick = {
                        CustomTabsIntent.Builder().build()
                            .launchUrl(context, Uri.parse(article.url))
                    }) {
                        SourceBadge(
                            label = article.source.displayName,
                            color = Color(article.source.colorArgb),
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(article.title, color = DotaCream, style = MaterialTheme.typography.titleMedium)
                        article.summary?.let {
                            Spacer(Modifier.height(4.dp))
                            Text(it, color = DotaMuted, style = MaterialTheme.typography.bodyMedium)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(dateFormat.format(Date(article.publishedAt)), color = DotaMuted)
                    }
                }
            }
        }
    }
}

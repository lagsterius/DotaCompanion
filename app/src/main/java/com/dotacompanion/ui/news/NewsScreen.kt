package com.dotacompanion.ui.news

import android.annotation.SuppressLint
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import com.dotacompanion.R
import com.dotacompanion.domain.model.NewsArticle
import com.dotacompanion.domain.model.NewsSource
import com.dotacompanion.domain.repository.NewsRepository
import com.dotacompanion.domain.repository.PreferencesRepository
import com.dotacompanion.ui.components.DotaPanel
import com.dotacompanion.ui.components.DotaPullRefresh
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewsScreen(viewModel: NewsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = state.articles.firstOrNull { it.id == selectedId }
    val dateFormat = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)

    if (selected != null) {
        BackHandler { selectedId = null }
        NewsDetailScreen(article = selected, onBack = { selectedId = null })
        return
    }

    var pullRefreshing by remember { mutableStateOf(false) }
    LaunchedEffect(state.loading) {
        if (!state.loading) pullRefreshing = false
    }

    DotaPullRefresh(
        refreshing = pullRefreshing || (state.loading && state.articles.isNotEmpty()),
        onRefresh = {
            pullRefreshing = true
            viewModel.refresh()
        },
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
    ) {
        when {
            state.loading && state.articles.isEmpty() -> LoadingBox()
            state.error != null && state.articles.isEmpty() ->
                ErrorBox(state.error) { viewModel.refresh() }
            state.articles.isEmpty() -> EmptyBox()
            else -> LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(state.articles, key = { it.id }) { article ->
                    DotaPanel(onClick = { selectedId = article.id }) {
                        SourceBadge(
                            label = article.source.displayName,
                            color = Color(article.source.colorArgb),
                        )
                        Spacer(Modifier.height(8.dp))
                        article.imageUrl?.let { image ->
                            AsyncImage(
                                model = image,
                                contentDescription = null,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(160.dp)
                                    .clip(RoundedCornerShape(6.dp)),
                                contentScale = ContentScale.Crop,
                            )
                            Spacer(Modifier.height(8.dp))
                        }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewsDetailScreen(article: NewsArticle, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(article.source.displayName) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = DotaCream)
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
        )
        val html = article.contentHtml?.takeIf { it.isNotBlank() }
        if (html != null) {
            NewsHtmlView(
                title = article.title,
                html = html,
                modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
            )
        } else {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
            ) {
                SourceBadge(article.source.displayName, Color(article.source.colorArgb))
                Spacer(Modifier.height(12.dp))
                Text(article.title, color = DotaCream, style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(12.dp))
                article.imageUrl?.let {
                    AsyncImage(
                        model = it,
                        contentDescription = null,
                        modifier = Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(8.dp)),
                        contentScale = ContentScale.Crop,
                    )
                    Spacer(Modifier.height(12.dp))
                }
                Text(
                    article.summary ?: article.url,
                    color = DotaMuted,
                    style = MaterialTheme.typography.bodyLarge,
                )
                Spacer(Modifier.height(16.dp))
                NewsHtmlView(
                    title = article.title,
                    html = "<p><a href=\"${article.url}\">${article.url}</a></p>",
                    modifier = Modifier.fillMaxWidth().height(120.dp),
                )
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun NewsHtmlView(title: String, html: String, modifier: Modifier = Modifier) {
    val safeTitle = title
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
    val wrapped = """
        <html>
        <head>
          <meta name="viewport" content="width=device-width, initial-scale=1"/>
          <style>
            body { background:#0B0B0D; color:#E8DCC8; font-family:sans-serif; padding:12px; line-height:1.45; }
            img { max-width:100%; height:auto; border-radius:6px; }
            a { color:#C9A227; }
            h1,h2,h3 { color:#C9A227; }
          </style>
        </head>
        <body>
          <h2>$safeTitle</h2>
          $html
        </body>
        </html>
    """.trimIndent()
    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                setBackgroundColor(0xFF0B0B0D.toInt())
                settings.javaScriptEnabled = false
                webViewClient = WebViewClient()
                loadDataWithBaseURL(null, wrapped, "text/html", "UTF-8", null)
            }
        },
        update = { it.loadDataWithBaseURL(null, wrapped, "text/html", "UTF-8", null) },
    )
}

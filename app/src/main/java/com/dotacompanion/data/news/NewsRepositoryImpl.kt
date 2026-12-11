package com.dotacompanion.data.news

import com.dotacompanion.BuildConfig
import com.dotacompanion.data.local.ApiCacheStore
import com.dotacompanion.data.local.CacheTtl
import com.dotacompanion.data.opendota.runCatchingApi
import com.dotacompanion.domain.model.NewsArticle
import com.dotacompanion.domain.model.NewsSource
import com.dotacompanion.domain.repository.NewsRepository
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

@Singleton
class NewsRepositoryImpl @Inject constructor(
    private val client: OkHttpClient,
    private val json: Json,
    private val cache: ApiCacheStore,
) : NewsRepository {

    override suspend fun getNews(enabledSources: Set<NewsSource>): Result<List<NewsArticle>> =
        runCatchingApi {
            if (enabledSources.isEmpty()) return@runCatchingApi emptyList()
            val key = "news:v2:${enabledSources.map { it.id }.sorted().joinToString(",")}"
            val ser = ListSerializer(NewsArticle.serializer())
            cache.getFresh(key, CacheTtl.NEWS_MS, ser)?.let { return@runCatchingApi it }
            val stale = cache.getStale(key, ser)
            coroutineScope {
                enabledSources.map { source ->
                    async {
                        runCatching { fetchSource(source) }.getOrDefault(emptyList())
                    }
                }.awaitAll()
                    .flatten()
                    .distinctBy { it.url.lowercase() }
                    .sortedByDescending { it.publishedAt }
                    .ifEmpty { stale.orEmpty() }
                    .also { if (it.isNotEmpty()) cache.put(key, it, ser) }
            }
        }

    private fun fetchSource(source: NewsSource): List<NewsArticle> = when (source) {
        NewsSource.STEAM -> fetchSteamNews().ifEmpty {
            parseRss("https://store.steampowered.com/feeds/news/app/570/", source)
        }
        NewsSource.DOTA_BLOG -> parseFirstWorking(
            source,
            "https://store.steampowered.com/feeds/news/app/570/",
            googleNewsQuery("dota2.com OR blog.dota2.com dota"),
        )
        NewsSource.JOIN_DOTA -> parseFirstWorking(
            source,
            "https://www.joindota.com/en/news?format=feed&type=rss",
            googleNewsQuery("site:joindota.com OR joindota dota"),
        )
        NewsSource.GOSU_GAMERS -> parseFirstWorking(
            source,
            "https://www.gosugamers.net/dota2/news/rss",
            "https://www.gosugamers.net/dota2/rss",
            googleNewsQuery("site:gosugamers.net dota2"),
        )
    }

    private fun googleNewsQuery(query: String): String =
        "https://news.google.com/rss/search?q=${java.net.URLEncoder.encode(query, Charsets.UTF_8)}&hl=en-US&gl=US&ceid=US:en"

    private fun parseFirstWorking(source: NewsSource, vararg urls: String): List<NewsArticle> {
        for (url in urls) {
            val articles = runCatching { parseRss(url, source) }.getOrDefault(emptyList())
            if (articles.isNotEmpty()) return articles
        }
        return emptyList()
    }

    private fun fetchSteamNews(): List<NewsArticle> {
        val keyParam = BuildConfig.STEAM_API_KEY.takeIf { it.isNotBlank() }?.let { "&key=$it" }.orEmpty()
        val url =
            "https://api.steampowered.com/ISteamNews/GetNewsForApp/v2/?appid=570&count=40&maxlength=0$keyParam"
        val body = httpGet(url)
        val parsed = json.decodeFromString(SteamNewsResponse.serializer(), body)
        return parsed.appnews?.newsitems.orEmpty().map {
            val raw = it.contents.orEmpty()
            val html = raw.takeIf { c -> c.isNotBlank() }?.normalizeNewsHtml()
            NewsArticle(
                id = "steam-${it.gid}",
                title = NewsContentSanitizer.toPlainText(it.title.orEmpty()).ifBlank { it.title.orEmpty() },
                summary = raw.stripHtml().take(280).ifBlank { null },
                contentHtml = html,
                url = it.url ?: "https://store.steampowered.com/news/app/570",
                publishedAt = (it.date ?: 0L) * 1000,
                source = NewsSource.STEAM,
                imageUrl = NewsContentSanitizer.extractFirstImageUrl(raw),
            )
        }
    }

    private fun parseRss(url: String, source: NewsSource): List<NewsArticle> {
        val xml = httpGet(url)
        if (xml.contains("<html", ignoreCase = true) && !xml.contains("<rss") && !xml.contains("<feed")) {
            return emptyList()
        }
        val factory = XmlPullParserFactory.newInstance()
        factory.isNamespaceAware = true
        val parser = factory.newPullParser()
        parser.setInput(xml.reader())

        val articles = mutableListOf<NewsArticle>()
        var event = parser.eventType
        var inItem = false
        var title: String? = null
        var link: String? = null
        var description: String? = null
        var content: String? = null
        var pubDate: String? = null
        var guid: String? = null
        var enclosureUrl: String? = null
        var mediaThumb: String? = null

        while (event != XmlPullParser.END_DOCUMENT) {
            val rawName = parser.name?.substringAfter(':') ?: parser.name
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (rawName?.lowercase(Locale.US)) {
                        "item", "entry" -> {
                            inItem = true
                            title = null
                            link = null
                            description = null
                            content = null
                            pubDate = null
                            guid = null
                            enclosureUrl = null
                            mediaThumb = null
                        }
                        "title" -> if (inItem) title = parser.nextText()
                        "link" -> if (inItem) {
                            val href = parser.getAttributeValue(null, "href")
                            link = href ?: runCatching { parser.nextText() }.getOrNull() ?: link
                        }
                        "description", "summary" -> if (inItem) {
                            description = parser.nextText()
                        }
                        "encoded", "content" -> if (inItem) {
                            content = parser.nextText()
                        }
                        "pubdate", "published", "updated", "date" -> if (inItem) {
                            pubDate = parser.nextText()
                        }
                        "guid", "id" -> if (inItem) guid = parser.nextText()
                        "enclosure" -> if (inItem) {
                            val type = parser.getAttributeValue(null, "type").orEmpty()
                            val href = parser.getAttributeValue(null, "url")
                            if (href != null && (type.startsWith("image") || href.isImageUrl())) {
                                enclosureUrl = href
                            }
                        }
                        "thumbnail", "content" -> if (inItem) {
                            val href = parser.getAttributeValue(null, "url")
                                ?: parser.getAttributeValue(null, "href")
                            if (href != null && href.isImageUrl()) mediaThumb = href
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if ((rawName.equals("item", true) || rawName.equals("entry", true)) && inItem) {
                        val articleUrl = link?.trim().orEmpty()
                        if (title != null && articleUrl.isNotBlank()) {
                            val raw = content ?: description
                            articles += NewsArticle(
                                id = guid ?: "${source.id}-$articleUrl",
                                title = NewsContentSanitizer.toPlainText(title!!.trim())
                                    .ifBlank { title!!.trim() },
                                summary = raw?.stripHtml()?.take(280)?.ifBlank { null },
                                contentHtml = raw?.takeIf { it.isNotBlank() }?.normalizeNewsHtml(),
                                url = articleUrl,
                                publishedAt = parseDate(pubDate),
                                source = source,
                                imageUrl = enclosureUrl
                                    ?: mediaThumb
                                    ?: NewsContentSanitizer.extractFirstImageUrl(raw),
                            )
                        }
                        inItem = false
                    }
                }
            }
            event = parser.next()
        }
        return articles
    }

    private fun httpGet(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36 DotaCompanion/1.0",
            )
            .header("Accept", "application/rss+xml, application/atom+xml, application/xml, text/xml, */*")
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("HTTP ${response.code} for $url")
            return response.body?.string().orEmpty()
        }
    }

    private fun parseDate(raw: String?): Long {
        if (raw.isNullOrBlank()) return System.currentTimeMillis()
        val patterns = listOf(
            DateTimeFormatter.RFC_1123_DATE_TIME,
            DateTimeFormatter.ISO_OFFSET_DATE_TIME,
            DateTimeFormatter.ISO_INSTANT,
        )
        for (fmt in patterns) {
            runCatching {
                return ZonedDateTime.parse(raw.trim(), fmt).toInstant().toEpochMilli()
            }
            runCatching {
                return Instant.parse(raw.trim()).toEpochMilli()
            }
        }
        return System.currentTimeMillis()
    }
}

private fun String.isImageUrl(): Boolean =
    lowercase(Locale.US).let {
        it.endsWith(".jpg") || it.endsWith(".jpeg") || it.endsWith(".png") ||
            it.endsWith(".webp") || it.endsWith(".gif") || it.contains("image")
    }

@Serializable
data class SteamNewsResponse(val appnews: SteamAppNews? = null)

@Serializable
data class SteamAppNews(val newsitems: List<SteamNewsItem> = emptyList())

@Serializable
data class SteamNewsItem(
    val gid: String? = null,
    val title: String? = null,
    val url: String? = null,
    @SerialName("is_external_url") val isExternalUrl: Boolean? = null,
    val author: String? = null,
    val contents: String? = null,
    val date: Long? = null,
)

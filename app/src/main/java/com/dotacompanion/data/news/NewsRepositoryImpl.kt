package com.dotacompanion.data.news

import com.dotacompanion.BuildConfig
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
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

@Singleton
class NewsRepositoryImpl @Inject constructor(
    private val client: OkHttpClient,
    private val json: Json,
) : NewsRepository {

    override suspend fun getNews(enabledSources: Set<NewsSource>): Result<List<NewsArticle>> =
        runCatchingApi {
            coroutineScope {
                enabledSources.map { source ->
                    async {
                        runCatching { fetchSource(source) }.getOrDefault(emptyList())
                    }
                }.awaitAll()
                    .flatten()
                    .distinctBy { it.url.lowercase() }
                    .sortedByDescending { it.publishedAt }
            }
        }

    private fun fetchSource(source: NewsSource): List<NewsArticle> = when (source) {
        NewsSource.STEAM -> fetchSteamNews()
        NewsSource.DOTA_BLOG -> parseRss(
            url = "https://blog.dota2.com/feed/",
            source = source,
        )
        NewsSource.DOT_ESPORTS -> parseRss(
            url = "https://dotesports.com/dota-2/feed",
            source = source,
        )
        NewsSource.JOIN_DOTA -> parseRss(
            url = "https://www.joindota.com/en/news?format=feed&type=rss",
            source = source,
        )
        NewsSource.GOSU_GAMERS -> parseRss(
            url = "https://www.gosugamers.net/dota2/news/rss",
            source = source,
        )
    }

    private fun fetchSteamNews(): List<NewsArticle> {
        val keyParam = BuildConfig.STEAM_API_KEY.takeIf { it.isNotBlank() }?.let { "&key=$it" }.orEmpty()
        val url =
            "https://api.steampowered.com/ISteamNews/GetNewsForApp/v2/?appid=570&count=30&maxlength=300$keyParam"
        val body = httpGet(url)
        val parsed = json.decodeFromString(SteamNewsResponse.serializer(), body)
        return parsed.appnews?.newsitems.orEmpty().map {
            NewsArticle(
                id = "steam-${it.gid}",
                title = it.title.orEmpty(),
                summary = it.contents?.stripHtml(),
                url = it.url ?: "https://store.steampowered.com/news/app/570",
                publishedAt = (it.date ?: 0L) * 1000,
                source = NewsSource.STEAM,
            )
        }
    }

    private fun parseRss(url: String, source: NewsSource): List<NewsArticle> {
        val xml = httpGet(url)
        val factory = XmlPullParserFactory.newInstance()
        factory.isNamespaceAware = false
        val parser = factory.newPullParser()
        parser.setInput(xml.reader())

        val articles = mutableListOf<NewsArticle>()
        var event = parser.eventType
        var inItem = false
        var title: String? = null
        var link: String? = null
        var description: String? = null
        var pubDate: String? = null
        var guid: String? = null

        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name.lowercase(Locale.US)) {
                        "item", "entry" -> {
                            inItem = true
                            title = null
                            link = null
                            description = null
                            pubDate = null
                            guid = null
                        }
                        "title" -> if (inItem) title = parser.nextText()
                        "link" -> if (inItem) {
                            val href = parser.getAttributeValue(null, "href")
                            link = href ?: parser.nextText()
                        }
                        "description", "summary", "content" -> if (inItem) {
                            description = parser.nextText()
                        }
                        "pubdate", "published", "updated" -> if (inItem) {
                            pubDate = parser.nextText()
                        }
                        "guid", "id" -> if (inItem) guid = parser.nextText()
                    }
                }
                XmlPullParser.END_TAG -> {
                    if ((parser.name.equals("item", true) || parser.name.equals("entry", true)) && inItem) {
                        val articleUrl = link?.trim().orEmpty()
                        if (title != null && articleUrl.isNotBlank()) {
                            articles += NewsArticle(
                                id = guid ?: "${source.id}-$articleUrl",
                                title = title!!.trim(),
                                summary = description?.stripHtml()?.take(280),
                                url = articleUrl,
                                publishedAt = parseDate(pubDate),
                                source = source,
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
            .header("User-Agent", "DotaCompanion/1.0")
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

private fun String.stripHtml(): String =
    replace(Regex("<[^>]*>"), " ")
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace(Regex("\\s+"), " ")
        .trim()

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

package com.dotacompanion.data.translate

import com.dotacompanion.data.local.ApiCacheStore
import com.dotacompanion.data.local.CacheTtl
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Translates tournament titles that are not EN/RU into the UI language.
 * Uses free MyMemory API; caches results in-memory.
 */
@Singleton
class TournamentNameTranslator @Inject constructor(
    private val client: OkHttpClient,
    private val json: Json,
    private val apiCache: ApiCacheStore,
) {
    private val cache = ConcurrentHashMap<String, String>()
    private val hydrated = AtomicBoolean(false)
    private val persistLock = Mutex()
    private val mapSerializer = MapSerializer(String.serializer(), String.serializer())

    private suspend fun ensureHydrated() {
        if (hydrated.get()) return
        persistLock.withLock {
            if (hydrated.get()) return@withLock
            val stored = runCatching {
                apiCache.getFresh(CACHE_KEY, CacheTtl.TRANSLATIONS_MS, mapSerializer)
                    ?: apiCache.getStale(CACHE_KEY, mapSerializer)
            }.getOrNull().orEmpty()
            stored.forEach { (k, v) -> cache.putIfAbsent(k, v) }
            hydrated.set(true)
        }
    }

    suspend fun localize(name: String, uiLocale: Locale): String = withContext(Dispatchers.IO) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return@withContext trimmed
        if (!needsTranslation(trimmed, uiLocale)) return@withContext trimmed
        ensureHydrated()

        val target = when {
            uiLocale.language.startsWith("ru") -> "ru"
            else -> "en"
        }
        val cacheKey = "$target::$trimmed"
        cache[cacheKey]?.let { return@withContext it }

        val source = detectSourceLang(trimmed)
        if (source == target) {
            cache[cacheKey] = trimmed
            return@withContext trimmed
        }

        val translated = runCatching { translateRemote(trimmed, source, target) }.getOrNull()
        val result = translated?.takeIf { it.isNotBlank() } ?: trimmed
        cache[cacheKey] = result
        if (translated != null && translated.isNotBlank()) {
            persistLock.withLock {
                runCatching { apiCache.put(CACHE_KEY, cache.toMap(), mapSerializer) }
            }
        }
        result
    }

    companion object {
        private const val CACHE_KEY = "ref:tournament_translations:v1"
    }

    fun needsTranslation(name: String, uiLocale: Locale): Boolean {
        val hasLatin = name.any { it in 'A'..'Z' || it in 'a'..'z' }
        val hasCyrillic = name.any { it in '\u0400'..'\u04FF' }
        val hasOtherScript = name.any { ch ->
            Character.UnicodeScript.of(ch.code).let { script ->
                script == Character.UnicodeScript.HAN ||
                    script == Character.UnicodeScript.HIRAGANA ||
                    script == Character.UnicodeScript.KATAKANA ||
                    script == Character.UnicodeScript.HANGUL ||
                    script == Character.UnicodeScript.THAI ||
                    script == Character.UnicodeScript.ARABIC
            }
        }
        if (!hasOtherScript) {
            // Already EN/RU-friendly
            if (uiLocale.language.startsWith("ru")) return false
            if (hasLatin && !hasCyrillic) return false
            if (hasCyrillic && uiLocale.language.startsWith("ru")) return false
            return false
        }
        return true
    }

    private fun detectSourceLang(name: String): String {
        val hasHan = name.any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN }
        val hasHangul = name.any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HANGUL }
        val hasKana = name.any {
            val s = Character.UnicodeScript.of(it.code)
            s == Character.UnicodeScript.HIRAGANA || s == Character.UnicodeScript.KATAKANA
        }
        return when {
            hasHangul -> "ko"
            hasKana -> "ja"
            hasHan -> "zh-CN"
            else -> "auto"
        }
    }

    private fun translateRemote(text: String, source: String, target: String): String? {
        val langpair = if (source == "auto") "autodetect|$target" else "$source|$target"
        val url = "https://api.mymemory.translated.net/get".toHttpUrl().newBuilder()
            .addQueryParameter("q", text.take(450))
            .addQueryParameter("langpair", langpair)
            .build()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "DotaCompanion/1.0")
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body?.string().orEmpty()
            val parsed = json.decodeFromString(MyMemoryResponse.serializer(), body)
            return parsed.responseData?.translatedText
        }
    }
}

@Serializable
private data class MyMemoryResponse(
    val responseData: MyMemoryData? = null,
)

@Serializable
private data class MyMemoryData(
    val translatedText: String? = null,
)

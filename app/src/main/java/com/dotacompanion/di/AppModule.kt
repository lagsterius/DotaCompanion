package com.dotacompanion.di

import android.content.Context
import androidx.room.Room
import com.dotacompanion.BuildConfig
import com.dotacompanion.data.local.AppDatabase
import com.dotacompanion.data.news.NewsRepositoryImpl
import com.dotacompanion.data.opendota.CompositeTournamentRepository
import com.dotacompanion.data.opendota.OpenDotaApi
import com.dotacompanion.data.opendota.OpenDotaMatchRepository
import com.dotacompanion.data.opendota.OpenDotaPlayerRepository
import com.dotacompanion.data.opendota.OpenDotaTeamRepository
import com.dotacompanion.data.pandascore.PandaScoreApi
import com.dotacompanion.data.prefs.PreferencesRepositoryImpl
import com.dotacompanion.data.valve.Dota2DatafeedApi
import com.dotacompanion.data.wiki.WikiRepositoryImpl
import com.dotacompanion.domain.repository.MatchRepository
import com.dotacompanion.domain.repository.NewsRepository
import com.dotacompanion.domain.repository.PlayerRepository
import com.dotacompanion.domain.repository.PreferencesRepository
import com.dotacompanion.domain.repository.TeamRepository
import com.dotacompanion.domain.repository.TournamentRepository
import com.dotacompanion.domain.repository.WikiRepository
import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit
import javax.inject.Singleton
import kotlinx.serialization.json.Json
import okhttp3.Cache
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    @Provides
    @Singleton
    fun provideOkHttp(@ApplicationContext context: Context): OkHttpClient {
        val cache = Cache(context.cacheDir.resolve("http_cache"), 20L * 1024 * 1024)
        val apiKeyInterceptor = Interceptor { chain ->
            val original = chain.request()
            val url = original.url
            val builder = original.newBuilder()
            if (url.host.contains("opendota") && BuildConfig.OPENDOTA_API_KEY.isNotBlank()) {
                val newUrl = url.newBuilder()
                    .addQueryParameter("api_key", BuildConfig.OPENDOTA_API_KEY)
                    .build()
                builder.url(newUrl)
            } else if (url.host.contains("pandascore") && BuildConfig.PANDASCORE_API_KEY.isNotBlank()) {
                builder.header("Authorization", "Bearer ${BuildConfig.PANDASCORE_API_KEY}")
            }
            chain.proceed(builder.build())
        }
        val logging = HttpLoggingInterceptor().apply {
            level = HttpLoggingInterceptor.Level.BASIC
        }
        // Soft HTTP cache for OpenDota GETs — cuts radio wakeups on repeat screens.
        val rewriteCacheControl = Interceptor { chain ->
            val request = chain.request()
            val response = chain.proceed(request)
            if (!request.url.host.contains("opendota")) return@Interceptor response
            response.newBuilder()
                .removeHeader("Pragma")
                .header("Cache-Control", "public, max-age=120")
                .build()
        }
        return OkHttpClient.Builder()
            .cache(cache)
            .addInterceptor(apiKeyInterceptor)
            .addNetworkInterceptor(rewriteCacheControl)
            .addInterceptor(logging)
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    @Provides
    @Singleton
    fun provideOpenDotaApi(client: OkHttpClient, json: Json): OpenDotaApi {
        val contentType = "application/json".toMediaType()
        return Retrofit.Builder()
            .baseUrl("https://api.opendota.com/api/")
            .client(client)
            .addConverterFactory(json.asConverterFactory(contentType))
            .build()
            .create(OpenDotaApi::class.java)
    }

    @Provides
    @Singleton
    fun provideDota2DatafeedApi(client: OkHttpClient, json: Json): Dota2DatafeedApi {
        val contentType = "application/json".toMediaType()
        return Retrofit.Builder()
            .baseUrl("https://www.dota2.com/")
            .client(client)
            .addConverterFactory(json.asConverterFactory(contentType))
            .build()
            .create(Dota2DatafeedApi::class.java)
    }

    @Provides
    @Singleton
    fun providePandaScoreApi(client: OkHttpClient, json: Json): PandaScoreApi {
        val contentType = "application/json".toMediaType()
        return Retrofit.Builder()
            .baseUrl("https://api.pandascore.co/")
            .client(client)
            .addConverterFactory(json.asConverterFactory(contentType))
            .build()
            .create(PandaScoreApi::class.java)
    }

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, "dota_companion.db")
            .fallbackToDestructiveMigration()
            .build()

    @Provides
    @Singleton
    fun provideApiCacheDao(db: AppDatabase): com.dotacompanion.data.local.ApiCacheDao = db.apiCacheDao()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {
    @Binds @Singleton
    abstract fun bindTournaments(impl: CompositeTournamentRepository): TournamentRepository

    @Binds @Singleton
    abstract fun bindTeams(impl: OpenDotaTeamRepository): TeamRepository

    @Binds @Singleton
    abstract fun bindPlayers(impl: OpenDotaPlayerRepository): PlayerRepository

    @Binds @Singleton
    abstract fun bindMatches(impl: OpenDotaMatchRepository): MatchRepository

    @Binds @Singleton
    abstract fun bindNews(impl: NewsRepositoryImpl): NewsRepository

    @Binds @Singleton
    abstract fun bindWiki(impl: WikiRepositoryImpl): WikiRepository

    @Binds @Singleton
    abstract fun bindPrefs(impl: PreferencesRepositoryImpl): PreferencesRepository
}

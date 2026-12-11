package com.ivor.openstream.di

import android.content.Context
import com.ivor.openstream.BuildConfig
import com.ivor.openstream.data.cache.CacheBudget
import com.ivor.openstream.data.cache.ForceRefreshInterceptor
import com.ivor.openstream.data.cache.MetadataCacheHeadersInterceptor
import com.ivor.openstream.data.cache.StaleIfErrorInterceptor
import com.ivor.openstream.data.remote.TmdbApi
import com.ivor.openstream.data.remote.TmdbApiKeyStore
import com.ivor.openstream.data.remote.TvMazeApi
import com.ivor.openstream.data.remote.GithubApi
import com.ivor.openstream.data.settings.AppDns
import com.ivor.openstream.data.settings.AppSettingsStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.Cache
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import javax.inject.Named
import javax.inject.Singleton

import java.io.File
import java.util.concurrent.TimeUnit

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    @Provides
    @Singleton
    fun provideAuthInterceptor(apiKeyStore: TmdbApiKeyStore): Interceptor = Interceptor { chain ->
        val original = chain.request()
        val originalHttpUrl = original.url
        // Never send a TMDB credential to another host.
        if (originalHttpUrl.host != "api.themoviedb.org") return@Interceptor chain.proceed(original)

        // An explicit key is used only by validation; normal calls use the encrypted user key.
        val hasExplicitKey = originalHttpUrl.queryParameter("api_key") != null
        val url = originalHttpUrl.newBuilder()
            .apply {
                if (!hasExplicitKey) addQueryParameter("api_key", apiKeyStore.currentKey())
                if (originalHttpUrl.queryParameter("include_adult") == null) {
                    addQueryParameter("include_adult", "false")
                }
            }
            .build()
        val response = chain.proceed(original.newBuilder().url(url).build())
        if (response.code in setOf(401, 403, 429) && !hasExplicitKey) apiKeyStore.markRejected()
        response
    }

    /** TMDB answers on disk, sized by the Cache size setting (read once, at start). */
    @Provides
    @Singleton
    fun provideMetadataCache(@ApplicationContext context: Context, settings: AppSettingsStore): Cache {
        val directory = File(context.cacheDir, CacheBudget.METADATA_DIR)
        return Cache(directory, CacheBudget.bytesFor(directory, settings.current.cacheSize.metadataBytes))
    }

    /**
     * The TMDB client. The auth interceptor runs first so cached answers are keyed by the final
     * URL; [StaleIfErrorInterceptor] then falls back to the cache when TMDB can't answer, and
     * [MetadataCacheHeadersInterceptor] decides how long each answer stays fresh.
     */
    @Provides
    @Singleton
    fun provideOkHttpClient(
        authInterceptor: Interceptor,
        dns: AppDns,
        cache: Cache,
        apiKeyStore: TmdbApiKeyStore
    ): OkHttpClient {
        return OkHttpClient.Builder()
            .dns(dns)
            .cache(cache)
            .addInterceptor(authInterceptor)
            .addInterceptor(StaleIfErrorInterceptor())
            .addInterceptor(createLoggingInterceptor(detailed = BuildConfig.DEBUG))
            // This network interceptor sees a real 401 before stale-if-error can serve cached
            // metadata, so an invalid key still opens the recovery dialog when cache exists.
            .addNetworkInterceptor(Interceptor { chain ->
                val response = chain.proceed(chain.request())
                val requestUrl = chain.request().url
                if (requestUrl.host == "api.themoviedb.org" &&
                    requestUrl.queryParameter("api_key") != null &&
                    response.code in setOf(401, 403, 429)
                ) {
                    apiKeyStore.markRejected()
                }
                response
            })
            .addNetworkInterceptor(MetadataCacheHeadersInterceptor())
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    @Provides
    @Singleton
    @Named("StreamingClient")
    fun provideStreamingOkHttpClient(dns: AppDns): OkHttpClient {
        return OkHttpClient.Builder()
            .dns(dns)
            .addInterceptor(createLoggingInterceptor(detailed = false))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    @Provides
    @Singleton
    @Named("Tmdb")
    fun provideTmdbRetrofit(okHttpClient: OkHttpClient, json: Json): Retrofit {
        val contentType = "application/json".toMediaType()
        return Retrofit.Builder()
            .baseUrl("https://api.themoviedb.org/3/")
            .client(okHttpClient)
            .addConverterFactory(json.asConverterFactory(contentType))
            .build()
    }

    @Provides
    @Singleton
    fun provideTmdbApi(@Named("Tmdb") retrofit: Retrofit): TmdbApi {
        return retrofit.create(TmdbApi::class.java)
    }

    /**
     * Same client and cache, but every answer is checked with TMDB first (pull to refresh). Still
     * falls back to the cache when offline, and what it fetches refreshes the cache for everyone.
     */
    @Provides
    @Singleton
    @Named(FRESH_TMDB)
    fun provideFreshTmdbApi(@Named("Tmdb") retrofit: Retrofit, okHttpClient: OkHttpClient): TmdbApi {
        val client = okHttpClient.newBuilder().addInterceptor(ForceRefreshInterceptor()).build()
        return retrofit.newBuilder().client(client).build().create(TmdbApi::class.java)
    }


    /** TVmaze is isolated from TMDB auth and has short timeouts so it cannot stall Home. */
    @Provides
    @Singleton
    fun provideTvMazeApi(json: Json, dns: AppDns): TvMazeApi {
        val contentType = "application/json".toMediaType()
        val client = OkHttpClient.Builder()
            .dns(dns)
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(12, TimeUnit.SECONDS)
            .build()
        return Retrofit.Builder()
            .baseUrl("https://api.tvmaze.com/")
            .client(client)
            .addConverterFactory(json.asConverterFactory(contentType))
            .build()
            .create(TvMazeApi::class.java)
    }

    const val FRESH_TMDB = "TmdbFresh"

    @Provides
    @Singleton
    fun provideGithubApi(json: Json, dns: AppDns): GithubApi {
        val contentType = "application/json".toMediaType()
        return Retrofit.Builder()
            .baseUrl("https://api.github.com/")
            .client(
                OkHttpClient.Builder()
                    .dns(dns)
                    .addInterceptor { chain ->
                        chain.proceed(
                            chain.request().newBuilder()
                                .header("Accept", "application/vnd.github+json")
                                .build()
                        )
                    }
                    .build()
            )
            .addConverterFactory(json.asConverterFactory(contentType))
            .build()
            .create(GithubApi::class.java)
    }
}

package com.ivor.openstream.di

import android.content.Context
import com.ivor.openstream.BuildConfig
import com.ivor.openstream.data.cache.CacheBudget
import com.ivor.openstream.data.cache.ForceRefreshInterceptor
import com.ivor.openstream.data.cache.MetadataCacheHeadersInterceptor
import com.ivor.openstream.data.cache.StaleIfErrorInterceptor
import com.ivor.openstream.data.remote.CinemetaApi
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
    fun provideMetadataCache(
        @ApplicationContext context: Context,
        settings: AppSettingsStore
    ): Cache {
        val directory = File(context.cacheDir, CacheBudget.METADATA_DIR)
        return Cache(directory, CacheBudget.bytesFor(directory, settings.current.cacheSize.metadataBytes))
    }

    @Provides
    @Singleton
    fun provideOkHttpClient(dns: AppDns, cache: Cache): OkHttpClient =
        OkHttpClient.Builder()
            .dns(dns)
            .cache(cache)
            .addInterceptor(StaleIfErrorInterceptor())
            .addInterceptor(createLoggingInterceptor(detailed = BuildConfig.DEBUG))
            .addNetworkInterceptor(MetadataCacheHeadersInterceptor())
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()

    @Provides
    @Singleton
    @Named("StreamingClient")
    fun provideStreamingOkHttpClient(dns: AppDns): OkHttpClient =
        OkHttpClient.Builder()
            .dns(dns)
            .addInterceptor(createLoggingInterceptor(detailed = false))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .build()

    @Provides
    @Singleton
    @Named("Cinemeta")
    fun provideCinemetaRetrofit(okHttpClient: OkHttpClient, json: Json): Retrofit {
        val contentType = "application/json".toMediaType()
        return Retrofit.Builder()
            .baseUrl("https://v3-cinemeta.strem.io/")
            .client(okHttpClient)
            .addConverterFactory(json.asConverterFactory(contentType))
            .build()
    }

    @Provides
    @Singleton
    fun provideCinemetaApi(@Named("Cinemeta") retrofit: Retrofit): CinemetaApi =
        retrofit.create(CinemetaApi::class.java)

    @Provides
    @Singleton
    @Named(FRESH_CINEMETA)
    fun provideFreshCinemetaApi(
        @Named("Cinemeta") retrofit: Retrofit,
        okHttpClient: OkHttpClient
    ): CinemetaApi {
        val client = okHttpClient.newBuilder().addInterceptor(ForceRefreshInterceptor()).build()
        return retrofit.newBuilder().client(client).build().create(CinemetaApi::class.java)
    }

    const val FRESH_CINEMETA = "CinemetaFresh"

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

package com.ivor.openstream.data.cache

import okhttp3.CacheControl
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Cache policy for the public Cinemeta catalog and metadata endpoints. */
object MetadataCachePolicy {
    private val CATALOG_HOSTS = setOf("v3-cinemeta.strem.io", "cinemeta-catalogs.strem.io")
    val MAX_STALE_SECONDS: Long = TimeUnit.DAYS.toSeconds(30)
    private val HOUR = TimeUnit.HOURS.toSeconds(1)
    private val DAY = TimeUnit.DAYS.toSeconds(1)

    fun isCinemeta(url: HttpUrl): Boolean = url.host in CATALOG_HOSTS

    fun freshSeconds(url: HttpUrl): Long {
        val path = url.encodedPath
        return when {
            path.contains("/catalog/") -> 3 * HOUR
            path.contains("/meta/") -> DAY
            else -> HOUR
        }
    }
}

class MetadataCacheHeadersInterceptor(
    private val appliesTo: (HttpUrl) -> Boolean = MetadataCachePolicy::isCinemeta
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        if (request.method != "GET" || !appliesTo(request.url)) return response
        if (response.code != 200 && response.code != 304) return response
        return response.newBuilder()
            .removeHeader("Pragma")
            .removeHeader("Expires")
            .apply { if (response.header("Vary")?.trim() == "*") removeHeader("Vary") }
            .header("Cache-Control", "public, max-age=${MetadataCachePolicy.freshSeconds(request.url)}")
            .build()
    }
}

class StaleIfErrorInterceptor(
    private val maxStaleSeconds: Long = MetadataCachePolicy.MAX_STALE_SECONDS,
    private val appliesTo: (HttpUrl) -> Boolean = MetadataCachePolicy::isCinemeta
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.method != "GET" || !appliesTo(request.url)) return chain.proceed(request)
        val response = try {
            chain.proceed(request)
        } catch (error: IOException) {
            if (chain.call().isCanceled()) throw error
            return cached(chain) ?: throw error
        }
        if (response.code < 500 && response.code != 429) return response
        val errorBody = response.body?.let { body -> body.bytes().toResponseBody(body.contentType()) }
        response.close()
        return cached(chain) ?: response.newBuilder().body(errorBody).build()
    }

    private fun cached(chain: Interceptor.Chain): Response? {
        val request = chain.request().newBuilder()
            .cacheControl(
                CacheControl.Builder()
                    .onlyIfCached()
                    .maxStale(maxStaleSeconds.toInt(), TimeUnit.SECONDS)
                    .build()
            )
            .build()
        val response = try {
            chain.proceed(request)
        } catch (_: IOException) {
            return null
        }
        if (!response.isSuccessful) {
            response.close()
            return null
        }
        return response
    }
}

class ForceRefreshInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.header("Cache-Control") != null) return chain.proceed(request)
        return chain.proceed(request.newBuilder().cacheControl(CacheControl.FORCE_NETWORK).build())
    }
}

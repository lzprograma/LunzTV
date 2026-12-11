package com.ivor.openstream.data.streaming

import com.ivor.openstream.data.local.dao.IdMappingDao
import com.ivor.openstream.data.local.entity.IdMappingEntity
import com.ivor.openstream.domain.model.MediaIdentity
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Cinemeta supplies IMDb identifiers directly. We remember the IMDb ID against the catalog's
 * Movie Database numeric ID when one is present, preserving existing local IDs and playback links.
 */
@Singleton
class IdMappingService @Inject constructor(
    private val mappingDao: IdMappingDao
) {
    private var sweptExpired = false

    suspend fun remember(mediaType: String, localId: Int, imdbId: String) {
        if (!imdbId.startsWith("tt") || imdbId.length < 3) return
        val key = cacheKey(mediaType, localId)
        mappingDao.insert(
            IdMappingEntity(
                cacheKey = key,
                providerId = "imdb",
                providerMediaId = imdbId,
                resolvedAt = now()
            )
        )
    }

    suspend fun resolveImdbId(localId: Int, mediaType: String): String? {
        if (!sweptExpired) {
            sweptExpired = true
            runCatching { mappingDao.deleteOlderThan(now() - SWEEP_AFTER_MS) }
        }
        val cached = mappingDao.get(cacheKey(mediaType, localId)) ?: return null
        return cached.providerMediaId.takeIf { it.startsWith("tt") }
    }

    suspend fun enrich(identity: MediaIdentity): MediaIdentity {
        if (!identity.imdbId.isNullOrBlank()) return identity
        val imdbId = resolveImdbId(identity.tmdbId, identity.tmdbType)
            ?: imdbIdFromNumericSuffix(identity.tmdbId)
        return identity.copy(imdbId = imdbId)
    }

    suspend fun clear() = mappingDao.clear()

    private fun cacheKey(mediaType: String, id: Int): String {
        val type = if (mediaType == "tv" || mediaType == "series") "series" else "movie"
        return "cinemeta-imdb:$type:$id"
    }

    private fun now(): Long = System.currentTimeMillis()

    internal companion object {
        internal const val TTL_MS = 30L * 24 * 60 * 60 * 1000
        private const val SWEEP_AFTER_MS = 6 * TTL_MS

        internal fun isFresh(resolvedAt: Long, now: Long): Boolean =
            now - resolvedAt in 0 until TTL_MS

        internal fun imdbIdFromNumericSuffix(id: Int): String =
            "tt" + id.toString().padStart(7, '0')
    }
}

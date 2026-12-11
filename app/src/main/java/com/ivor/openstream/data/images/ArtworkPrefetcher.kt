package com.ivor.openstream.data.images

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.os.PowerManager
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.size.Size
import com.ivor.openstream.data.settings.AppSettingsStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import javax.inject.Inject
import javax.inject.Singleton

/** Accepts absolute Cinemeta artwork URLs and legacy relative TMDB paths. */
object TmdbImages {
    private const val LEGACY_BASE = "https://image.tmdb.org/t/p/"

    fun url(size: String, path: String?): String? = path?.takeIf { it.isNotBlank() }?.let {
        if (it.startsWith("https://") || it.startsWith("http://")) it else "$LEGACY_BASE$size$it"
    }
}

@Singleton
class ArtworkPrefetcher @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: AppSettingsStore
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val permits = Semaphore(PARALLEL_DOWNLOADS)

    private val seen = object : LinkedHashMap<String, Unit>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Unit>?) = size > MAX_REMEMBERED
    }

    fun prefetch(urls: List<String?>) {
        if (!allowedNow()) return
        val batch = urls.asSequence().filterNotNull().distinct().take(MAX_BATCH).toList()
        if (batch.isEmpty()) return
        scope.launch {
            delay(HEAD_START_MS)
            for (url in batch) {
                if (!allowedNow()) return@launch
                if (!markSeen(url)) continue
                permits.withPermit { fetch(url) }
            }
        }
    }

    private suspend fun fetch(url: String) {
        try {
            val loader = SingletonImageLoader.get(context)
            val onDisk = loader.diskCache?.openSnapshot(url)?.use { true } ?: false
            if (onDisk) return
            loader.execute(
                ImageRequest.Builder(context)
                    .data(url)
                    .size(Size(1, 1))
                    .memoryCachePolicy(CachePolicy.DISABLED)
                    .diskCachePolicy(CachePolicy.ENABLED)
                    .build()
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            // Best effort only.
        }
    }

    @Synchronized
    private fun markSeen(url: String): Boolean {
        if (seen.containsKey(url)) return false
        seen[url] = Unit
        return true
    }

    private fun allowedNow(): Boolean {
        if (!settings.current.preloadArtwork) return false
        return runCatching {
            val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return false
            val power = context.getSystemService(PowerManager::class.java)
            val activity = context.getSystemService(ActivityManager::class.java)
            connectivity.activeNetwork != null &&
                !connectivity.isActiveNetworkMetered &&
                connectivity.restrictBackgroundStatus != ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED &&
                power?.isPowerSaveMode != true &&
                activity?.isLowRamDevice != true
        }.getOrDefault(false)
    }

    private companion object {
        const val PARALLEL_DOWNLOADS = 2
        const val HEAD_START_MS = 1_500L
        const val MAX_BATCH = 160
        const val MAX_REMEMBERED = 2_000
    }
}

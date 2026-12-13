package com.ivor.openstream

import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.ivor.openstream.data.cache.CacheBudget
import com.ivor.openstream.data.diagnostics.Diagnostics
import com.ivor.openstream.data.settings.AppDns
import com.ivor.openstream.data.settings.AppSettingsStore
import com.ivor.openstream.data.settings.CacheSize
import dagger.hilt.android.HiltAndroidApp
import okhttp3.Dns
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath
import java.io.File
import javax.inject.Inject

/**
 * Application entry point. It deliberately does not eagerly resolve download, playback,
 * Cast or notification graphs: Android TV boxes frequently ship reduced vendor services and
 * removable-storage implementations. Those features are resolved by the screen that uses them.
 */
@HiltAndroidApp
class OpenStreamApp : Application(), SingletonImageLoader.Factory {

    // Lazy avoids constructing the networking/settings graph during Application injection.
    @Inject lateinit var appDns: dagger.Lazy<AppDns>
    @Inject lateinit var appSettingsStore: dagger.Lazy<AppSettingsStore>

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(com.ivor.openstream.data.settings.AppLocale.wrap(
            base,
            com.ivor.openstream.data.settings.AppLocale.savedTag(base)
        ))
    }

    override fun onCreate() {
        super.onCreate()
        // Install after Hilt's generated Application injection, but before any Activity,
        // ViewModel or background task can run. Application injection contains only Lazy handles.
        Diagnostics.installCrashRecorder(this)
    }

    /**
     * Artwork uses the same DNS preference as API requests. A resolver failure must not prevent
     * the home screen from rendering; fall back to Android's system DNS for image requests.
     */
    override fun newImageLoader(context: PlatformContext): ImageLoader {
        val dns = runCatching { appDns.get() }.getOrElse { Dns.SYSTEM }
        val client = OkHttpClient.Builder().dns(dns).build()
        val directory = File(cacheDir, CacheBudget.IMAGE_DIR)
        val wanted = runCatching { appSettingsStore.get().current.cacheSize.imageBytes }
            .getOrDefault(CacheSize.STANDARD.imageBytes)

        return ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(client)) }
            .diskCache {
                DiskCache.Builder()
                    .directory(directory.toOkioPath())
                    .maxSizeBytes(CacheBudget.bytesFor(directory, wanted))
                    .build()
            }
            .build()
    }
}

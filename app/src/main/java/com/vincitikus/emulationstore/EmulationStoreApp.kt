package com.vincitikus.emulationstore

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.svg.SvgDecoder
import coil3.request.crossfade

class EmulationStoreApp : Application(), SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(DownloadChannel, "Downloads", NotificationManager.IMPORTANCE_LOW),
        )
        // Pick up a queue that was interrupted when the app was last closed.
        container.downloads.startWorker()
    }

    /** Covers load through the app's HTTP client, so RomM-hosted art gets the server's credentials. */
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { container.httpClient }))
                add(SvgDecoder.Factory())
            }
            .diskCache { DiskCache.Builder().directory(cacheDir.resolve("covers")).maxSizeBytes(256L * 1024 * 1024).build() }
            .crossfade(true)
            .build()

    companion object {
        const val DownloadChannel = "downloads"
    }
}

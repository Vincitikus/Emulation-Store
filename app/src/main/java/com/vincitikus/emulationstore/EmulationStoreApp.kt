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
import coil3.request.crossfade
import com.vincitikus.emulationstore.data.util.CrashLog

class EmulationStoreApp : Application(), SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        container = AppContainer(this)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(DownloadChannel, getString(R.string.downloads_title), NotificationManager.IMPORTANCE_LOW),
        )
        // Pick up a queue that was interrupted when the app was last closed.
        container.downloads.startWorker()
    }

    /** Covers load through the app's HTTP client, so art hosted on a signed-in server gets its credentials. */
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { container.httpClient })) }
            .diskCache { DiskCache.Builder().directory(cacheDir.resolve("covers")).maxSizeBytes(CoverCacheBytes).build() }
            .crossfade(true)
            .build()

    companion object {
        const val DownloadChannel = "downloads"
        const val CoverCacheBytes = 1024L * 1024 * 1024
    }
}

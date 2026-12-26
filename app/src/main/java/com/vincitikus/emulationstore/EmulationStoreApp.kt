package com.vincitikus.emulationstore

import android.app.Activity
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Bundle
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.vincitikus.emulationstore.data.library.LibrarySyncWorker
import com.vincitikus.emulationstore.data.util.AppLog
import com.vincitikus.emulationstore.data.util.CrashLog

class EmulationStoreApp : Application(), SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        AppLog.start(this)
        registerActivityLifecycleCallbacks(ScreenLog)
        container = AppContainer(this)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(DownloadChannel, getString(R.string.downloads_title), NotificationManager.IMPORTANCE_LOW),
        )
        // Pick up a queue that was interrupted when the app was last closed.
        container.downloads.startWorker()
        LibrarySyncWorker.schedule(this)
        AppLog.info("App", "App ready")
    }

    override fun onLowMemory() {
        super.onLowMemory()
        AppLog.warn("App", "The system reports low memory")
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Only the levels that say something: the screen went away, or the system is short of memory.
        when {
            level == TRIM_MEMORY_UI_HIDDEN -> AppLog.info("App", "App is no longer on screen")
            level >= TRIM_MEMORY_BACKGROUND -> AppLog.warn("App", "In the background and the system is short of memory (level $level): the app may be closed")
            else -> AppLog.warn("App", "The system is short of memory while the app is running (level $level)")
        }
    }

    /** Notes when the screen opens and closes, so the log shows what the app was doing when it stopped. */
    private object ScreenLog : ActivityLifecycleCallbacks {
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) =
            AppLog.info("App", "${activity.localClassName} created" + if (savedInstanceState != null) " (restored)" else "")

        override fun onActivityStarted(activity: Activity) = AppLog.info("App", "${activity.localClassName} shown")
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivityStopped(activity: Activity) = AppLog.info("App", "${activity.localClassName} hidden")
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) =
            AppLog.info("App", "${activity.localClassName} closed" + if (activity.isFinishing) " (finished)" else " (by the system or a configuration change)")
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

package com.vincitikus.emulationstore.data.library

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.vincitikus.emulationstore.EmulationStoreApp
import com.vincitikus.emulationstore.data.util.AppLog
import java.util.concurrent.TimeUnit

/** The weekly library sync, for a device where the app is rarely opened. */
class LibrarySyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as EmulationStoreApp).container
        val current = container.settings.current
        if (current.prefs.autoSyncMinutes <= 0 || current.enabledSources.isEmpty()) return Result.success()
        // Opening the app syncs too; a sync within the last day makes this one pointless.
        if (System.currentTimeMillis() - current.prefs.lastSyncAt < TimeUnit.DAYS.toMillis(1)) return Result.success()
        AppLog.info("Sync", "Weekly sync")
        container.sync.run()
        return Result.success()
    }

    companion object {
        private const val WorkName = "weekly-sync"

        /** Safe to call at every start: an existing schedule is kept. */
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<LibrarySyncWorker>(7, TimeUnit.DAYS)
                .setInitialDelay(7, TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(WorkName, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}

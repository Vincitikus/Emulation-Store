package com.vincitikus.emulationstore

import android.content.Context
import androidx.room.Room
import com.vincitikus.emulationstore.data.download.AppDatabase
import com.vincitikus.emulationstore.data.download.DownloadRepository
import com.vincitikus.emulationstore.data.library.LibraryRepository
import com.vincitikus.emulationstore.data.romm.RommApi
import com.vincitikus.emulationstore.data.romm.ServerAuthInterceptor
import com.vincitikus.emulationstore.data.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Builds the app's long-lived objects once. Screens get what they need from here. */
class AppContainer(context: Context) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val settings = SettingsRepository(context, appScope)

    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .addInterceptor(ServerAuthInterceptor { settings.currentServer })
        .build()

    val api = RommApi(httpClient)

    val database: AppDatabase = Room.databaseBuilder(context, AppDatabase::class.java, "emulation-store.db").build()

    val library = LibraryRepository(api, settings)

    val downloads = DownloadRepository(context, database.downloads(), api, settings)
}

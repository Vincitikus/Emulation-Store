package com.vincitikus.emulationstore.data.updates

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.vincitikus.emulationstore.data.emulators.EmulatorCatalog
import com.vincitikus.emulationstore.data.settings.SettingsRepository
import com.vincitikus.emulationstore.data.util.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException

/** An app this one can install and keep up to date: the app itself, an emulator it knows, or one the person added. */
@Serializable
data class Installable(
    val id: String,
    val name: String,
    val source: ReleaseSource,
    /** The packages it may be installed as; empty until an added app has been installed once. */
    val packages: List<String> = emptyList(),
    /** True for an entry the person added. */
    val added: Boolean = false,
)

/** Where an [Installable] stands on this device. */
data class InstallState(
    val app: Installable,
    val installed: String? = null,
    val latest: Release? = null,
    /** Between 0 and 1 while its installer is being fetched. */
    val progress: Float? = null,
    val error: String? = null,
) {
    val canUpdate: Boolean get() = latest != null && (installed == null || Versions.isNewer(latest.tag, installed))
}

/**
 * Finds new versions of this app and of emulators in their projects' releases, fetches the
 * installer and hands it to Android, which asks the person before it installs anything.
 */
class AppInstaller(
    private val context: Context,
    private val client: OkHttpClient,
    private val settings: SettingsRepository,
    /** Replaced by a stand-in in tests. */
    internal var feed: ReleaseFeed = ReleaseFeed(client),
) {
    private val _states = MutableStateFlow<Map<String, InstallState>>(emptyMap())
    val states: StateFlow<Map<String, InstallState>> = _states.asStateFlow()

    /** This app first, then the emulators the app knows a project for, then the ones the person added. */
    fun apps(): List<Installable> = listOf(Self) + Known + settings.current.prefs.addedApps

    private fun installedVersion(app: Installable): String? =
        (if (app.id == Self.id) listOf(context.packageName) else app.packages + settings.current.prefs.addedPackages[app.id].orEmpty()).firstNotNullOfOrNull { name ->
            runCatching { context.packageManager.getPackageInfo(name, 0).versionName }.getOrNull()
        }

    /** What is installed, without asking any site. */
    fun local(): List<InstallState> = apps().map { app -> (_states.value[app.id] ?: InstallState(app)).copy(app = app, installed = installedVersion(app)) }

    /** The app is in front again, perhaps from Android's installer: read the installed versions afresh. */
    fun cameBack() = _states.update { all -> all.mapValues { (_, state) -> state.copy(installed = installedVersion(state.app)) } }

    /** Asks every project for its newest release. One that cannot be reached keeps what was known and says so. */
    suspend fun refresh(only: String? = null) {
        val betas = settings.current.prefs.betaUpdates
        for (app in apps()) {
            if (only != null && app.id != only) continue
            val result = runCatching { feed.latest(app.source, betas) }
            _states.update { all ->
                val before = all[app.id] ?: InstallState(app)
                all + (app.id to before.copy(app = app, installed = installedVersion(app), latest = result.getOrNull() ?: before.latest, error = result.exceptionOrNull()?.message))
            }
        }
        settings.updatePrefs { it.copy(updatesCheckedAt = System.currentTimeMillis()) }
    }

    /** The newer version of this app, when one is out and the person has not waved it off. Asked at most once a day. */
    suspend fun selfUpdate(now: Long = System.currentTimeMillis()): Release? {
        val prefs = settings.current.prefs
        if (!prefs.updateChecks) return null
        if (now - prefs.updatesCheckedAt >= DayMs) runCatching { refresh(Self.id) }
        val state = _states.value[Self.id] ?: return null
        return state.latest?.takeIf { state.canUpdate && it.tag != prefs.updateSkipped }
    }

    /** Fetches [file] and opens Android's installer on it. Returns false when it could not be fetched. */
    suspend fun install(app: Installable, release: Release, file: ReleaseFile): Boolean = withContext(Dispatchers.IO) {
        fun set(change: (InstallState) -> InstallState) = _states.update { all -> all + (app.id to change(all[app.id] ?: InstallState(app))) }
        val folder = File(context.cacheDir, "installers").apply { mkdirs() }
        // Old installers are not kept: each one is as large as the app it installs.
        folder.listFiles()?.forEach { it.delete() }
        val target = File(folder, app.id + ".apk")
        try {
            set { it.copy(progress = 0f, error = null) }
            client.newCall(Request.Builder().url(file.url).build()).execute().use { response ->
                if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                val total = response.body.contentLength().takeIf { it > 0 } ?: file.size
                target.outputStream().use { out ->
                    val input = response.body.byteStream()
                    val buffer = ByteArray(128 * 1024)
                    var done = 0L
                    var shown = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        out.write(buffer, 0, read)
                        done += read
                        if (total > 0 && done - shown > total / 100) { shown = done; set { it.copy(progress = (done.toFloat() / total).coerceIn(0f, 1f)) } }
                    }
                }
            }
            // An added app is known by its package from here on, so its installed version can be shown.
            val packageName = runCatching { context.packageManager.getPackageArchiveInfo(target.path, 0)?.packageName }.getOrNull()
            if (packageName != null && packageName !in app.packages) settings.updatePrefs { it.copy(addedPackages = it.addedPackages + (app.id to listOf(packageName))) }
            settings.updatePrefs { it.copy(installerKinds = it.installerKinds + (app.id to Release.kindOf(file.name))) }
            AppLog.info("Updates", "Fetched ${file.name} (${release.tag}) for ${app.name}; handing it to Android's installer")
            val uri = FileProvider.getUriForFile(context, context.packageName + ".files", target)
            context.startActivity(
                Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            set { it.copy(progress = null) }
            true
        } catch (e: Exception) {
            AppLog.warn("Updates", "The installer of ${app.name} could not be fetched", e)
            target.delete()
            set { it.copy(progress = null, error = e.message) }
            false
        }
    }

    suspend fun add(source: ReleaseSource) = settings.updatePrefs { prefs ->
        val id = "added:${source.site}/${source.owner}/${source.project}".lowercase()
        if (prefs.addedApps.any { it.id == id }) prefs else prefs.copy(addedApps = prefs.addedApps + Installable(id, source.project, source, added = true))
    }

    suspend fun remove(app: Installable) {
        settings.updatePrefs { it.copy(addedApps = it.addedApps.filterNot { one -> one.id == app.id }) }
        _states.update { it - app.id }
    }

    companion object {
        const val DayMs = 24 * 60 * 60 * 1000L

        val Self = Installable("self", "Emulation Store", ReleaseSource("Vincitikus", "Emulation-Store"), )

        private fun known(id: String, owner: String, project: String, site: String = ReleaseSource.GitHub): Installable {
            val emulator = EmulatorCatalog.all.first { it.id == id }
            return Installable(id, emulator.name, ReleaseSource(owner, project, site), emulator.packages)
        }

        /** Emulators whose projects publish Android installers with their releases. */
        val Known: List<Installable> = listOf(
            known("eden", "eden-emu", "eden", "https://git.eden-emu.dev"),
            known("melonds", "rafaelvcaetano", "melonDS-android"),
            known("flycast", "flyinghead", "flycast"),
            known("azahar", "azahar-emu", "azahar"),
            known("cemu", "SSimco", "Cemu"),
            known("armsx3", "ARMSX2", "ARMSX3"),
            known("vita3k", "Vita3K", "Vita3K-Android"),
        )
    }
}

package com.vincitikus.emulationstore.data.settings

import android.content.Context
import android.os.Environment
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.vincitikus.emulationstore.data.model.Source
import com.vincitikus.emulationstore.data.model.SystemOptions
import com.vincitikus.emulationstore.data.systems.SystemCatalog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore("settings")

@Serializable enum class HomeLayout { Carousel, Grid }

/**
 * The pad's button layout. Android reports buttons by position, so on Nintendo pads, where A and
 * B (and X and Y) sit the other way round, the positions are swapped to follow the printed letters.
 */
@Serializable enum class ControllerStyle { Nintendo, Xbox, PlayStation }

@Serializable enum class LibrarySort { NameAsc, NameDesc, Newest, Largest, System }

/** Everything the user can choose that isn't a secret. */
@Serializable
data class UserPrefs(
    val onboarded: Boolean = false,
    val romRoot: String? = null,
    /** Folder for BIOS files; null means a "BIOS" folder beside the ROM folder. */
    val biosRoot: String? = null,
    val systems: Map<String, SystemOptions> = emptyMap(),
    /** Folder names learned from sources (RomM's folder for a platform, a share's folder name). */
    val suggestedFolders: Map<String, String> = emptyMap(),
    val homeLayout: HomeLayout = HomeLayout.Carousel,
    val hideEmptySystems: Boolean = true,
    /** 0 (largest covers) to 4 (smallest). */
    val gridZoom: Int = 2,
    /** Size of all text, in percent of the usual size. */
    val textPercent: Int = 100,
    val controllerStyle: ControllerStyle = ControllerStyle.Xbox,
    val haptics: Boolean = true,
    val soundEffects: Boolean = true,
    val music: Boolean = false,
    /** 0 to 100. */
    val effectsVolume: Int = 60,
    val musicVolume: Int = 30,
    val simultaneousDownloads: Int = 2,
    /** Hold downloads back while the device is hot. */
    val slowWhenHot: Boolean = true,
    /** How often the app was opened since it last synced because of an opening. */
    val opensSinceSync: Int = 0,
    /** Show Install in the Updates and DLC lists. Off until an emulator's install has been seen working on a device. */
    val installButtons: Boolean = false,
    val syncTimeoutSeconds: Int = 30,
    /** 0 turns automatic sync off; anything else means on. Older versions kept an interval in minutes here. */
    val autoSyncMinutes: Int = 60,
    val lastSyncAt: Long = 0,
    val allowHttp: Boolean = true,
    /**
     * The user's pick for games that several sources have: a group of copies (see
     * LibraryRepository.duplicateId) to the id of the source that wins it. Without a pick the
     * order of the sources decides.
     */
    val duplicateWinners: Map<String, String> = emptyMap(),
    /** RetroAchievements user name; empty when no account was added. */
    val raUser: String = "",
    /** The account's web API key, sealed so it is not readable in a backup of the app. */
    val raKeySealed: String = "",
    /** The setup page that offers a RetroAchievements account was answered. */
    val raAsked: Boolean = false,
    /** Show a RomM server's collections as shelves. */
    val rommCollections: Boolean = true,
    /** BCP-47 tag, or empty for the system language. */
    val language: String = "",
    val librarySort: LibrarySort = LibrarySort.NameAsc,
    /** Systems for which the user turned down downloading BIOS files along with a game. */
    val biosOfferDeclined: Set<String> = emptySet(),
    /** Consoles for which the user was asked, and answered, whether packed games are unpacked. */
    val unzipAsked: Set<String> = emptySet(),
    /** Look for a new version of the app once a day. */
    val updateChecks: Boolean = true,
    /** Count test versions as updates, for this app and for emulators. */
    val betaUpdates: Boolean = false,
    val updatesCheckedAt: Long = 0,
    /** The version the person said "not now" to; it is not offered again. */
    val updateSkipped: String? = null,
    /** Apps the person added to the Emulators page by their project's address. */
    val addedApps: List<com.vincitikus.emulationstore.data.updates.Installable> = emptyList(),
    /** The package each added app turned out to be, by its id. */
    val addedPackages: Map<String, List<String>> = emptyMap(),
    /** Which of a release's installers was picked for an app, by its id. */
    val installerKinds: Map<String, String> = emptyMap(),
    /** The emulator each console's games are started in, by console id and emulator id. */
    val emulators: Map<String, String> = emptyMap(),
)

data class AppSettings(
    val prefs: UserPrefs,
    val sources: List<Source>,
) {
    /** Folder that holds one sub-folder per system, e.g. /storage/emulated/0/ROMs. */
    val romRoot: File get() = File(prefs.romRoot ?: SettingsRepository.DefaultRomRoot.absolutePath)

    /** Folder that holds one sub-folder of BIOS files per system. */
    val biosRoot: File get() = prefs.biosRoot?.let(::File) ?: File(romRoot.absoluteFile.parentFile ?: romRoot, "BIOS")

    val enabledSources: List<Source> get() = sources.filter { it.enabled }.sortedBy { it.priority }

    fun source(id: String): Source? = sources.firstOrNull { it.id == id }

    fun options(system: String): SystemOptions = prefs.systems[system] ?: SystemOptions()

    /** Whether a system's zips are unpacked: the user's choice, else what its emulators need. */
    fun unzips(system: String): Boolean = options(system).autoExtract ?: SystemCatalog.unzipByDefault(system)
}

/**
 * Stores preferences as one JSON document and sources as a second, encrypted one (they hold
 * passwords and tokens).
 */
class SettingsRepository(context: Context, scope: CoroutineScope, private val secrets: SecretCodec = SecretBox()) {
    private val store = context.dataStore

    val settings: StateFlow<AppSettings> = store.data
        .map { it.toSettings() }
        .stateIn(scope, SharingStarted.Eagerly, runBlocking { store.data.first().toSettings() })

    val current: AppSettings get() = settings.value

    suspend fun updatePrefs(transform: (UserPrefs) -> UserPrefs) {
        store.edit { prefs ->
            prefs[Keys.Prefs] = Codec.encodeToString(UserPrefs.serializer(), transform(decodePrefs(prefs[Keys.Prefs])))
        }
    }

    suspend fun updateSources(transform: (List<Source>) -> List<Source>) {
        store.edit { prefs ->
            val next = transform(decodeSources(prefs[Keys.Sources]))
            prefs[Keys.Sources] = secrets.encrypt(Codec.encodeToString(SourceList, next))
        }
    }

    suspend fun saveSource(source: Source) = updateSources { list ->
        if (list.any { it.id == source.id }) list.map { if (it.id == source.id) source else it }
        else list + source.copy(priority = (list.maxOfOrNull { it.priority } ?: -1) + 1)
    }

    suspend fun deleteSource(id: String) = updateSources { list -> list.filterNot { it.id == id } }

    suspend fun setSystemOptions(system: String, transform: (SystemOptions) -> SystemOptions) = updatePrefs { p ->
        p.copy(systems = p.systems + (system to transform(p.systems[system] ?: SystemOptions())))
    }

    /** The RetroAchievements web API key, or null without an account. */
    val retroKey: String? get() = current.prefs.raKeySealed.takeIf { it.isNotEmpty() }?.let(secrets::decrypt)?.takeIf { it.isNotEmpty() }

    /** Saves the RetroAchievements account; blank values remove it. */
    suspend fun setRetroAccount(user: String, key: String) = updatePrefs {
        it.copy(raUser = user, raKeySealed = if (key.isEmpty()) "" else secrets.encrypt(key), raAsked = true)
    }

    /** Wipes every preference and source. */
    suspend fun clear() {
        store.edit { it.clear() }
    }

    private fun Preferences.toSettings() = AppSettings(decodePrefs(this[Keys.Prefs]), decodeSources(this[Keys.Sources]))

    private fun decodePrefs(raw: String?): UserPrefs =
        raw?.let { runCatching { Codec.decodeFromString(UserPrefs.serializer(), it) }.getOrNull() } ?: UserPrefs()

    private fun decodeSources(raw: String?): List<Source> =
        raw?.let(secrets::decrypt)?.let { runCatching { Codec.decodeFromString(SourceList, it) }.getOrNull() } ?: emptyList()

    private object Keys {
        val Prefs = stringPreferencesKey("prefs")
        val Sources = stringPreferencesKey("sources")
    }

    companion object {
        val Codec = Json { ignoreUnknownKeys = true; encodeDefaults = false }
        val SourceList = ListSerializer(Source.serializer())

        @Suppress("DEPRECATION")
        val DefaultRomRoot: File get() = File(Environment.getExternalStorageDirectory(), "ROMs")
    }
}

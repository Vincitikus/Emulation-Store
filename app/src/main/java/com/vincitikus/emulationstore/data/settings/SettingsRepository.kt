package com.vincitikus.emulationstore.data.settings

import android.content.Context
import android.os.Environment
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.vincitikus.emulationstore.data.romm.ServerAuth
import com.vincitikus.emulationstore.data.romm.ServerConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore("settings")

data class AppSettings(
    val server: ServerConfig?,
    /** Folder that holds one sub-folder per system, e.g. /storage/emulated/0/ROMs. */
    val romRoot: File,
    /** Platform slug -> folder name under [romRoot], where the user changed the default. */
    val folderOverrides: Map<String, String>,
    /** Rom ids the user starred. */
    val favorites: Set<Int> = emptySet(),
)

class SettingsRepository(context: Context, scope: CoroutineScope, private val secrets: SecretBox = SecretBox()) {
    private val store = context.dataStore

    val settings: StateFlow<AppSettings> = store.data
        .map { it.toSettings() }
        .stateIn(scope, SharingStarted.Eagerly, runBlocking { store.data.first().toSettings() })

    /** Read synchronously by the HTTP layer. */
    val currentServer: ServerConfig? get() = settings.value.server

    suspend fun saveServer(config: ServerConfig) {
        val stored = when (val auth = config.auth) {
            is ServerAuth.Token -> StoredAuth(kind = "token", token = auth.token)
            is ServerAuth.Basic -> StoredAuth(kind = "basic", username = auth.username, password = auth.password)
            ServerAuth.None -> StoredAuth(kind = "none")
        }
        store.edit {
            it[Keys.ServerUrl] = config.baseUrl.toString()
            it[Keys.Auth] = secrets.encrypt(Json.encodeToString(StoredAuth.serializer(), stored))
        }
    }

    suspend fun signOut() {
        store.edit {
            it.remove(Keys.ServerUrl)
            it.remove(Keys.Auth)
        }
    }

    suspend fun setRomRoot(dir: File) {
        store.edit { it[Keys.RomRoot] = dir.absolutePath }
    }

    suspend fun setFolderOverride(platformSlug: String, folder: String?) {
        store.edit { prefs ->
            val map = decodeOverrides(prefs[Keys.FolderOverrides]).toMutableMap()
            if (folder.isNullOrBlank()) map.remove(platformSlug) else map[platformSlug] = folder.trim()
            prefs[Keys.FolderOverrides] = Json.encodeToString(OverridesSerializer, map)
        }
    }

    suspend fun toggleFavorite(romId: Int) {
        store.edit { prefs ->
            val current = prefs[Keys.Favorites].orEmpty()
            val id = romId.toString()
            prefs[Keys.Favorites] = if (id in current) current - id else current + id
        }
    }

    private fun Preferences.toSettings(): AppSettings {
        val server = run {
            val url = this[Keys.ServerUrl]?.toHttpUrlOrNull() ?: return@run null
            val auth = this[Keys.Auth]?.let(secrets::decrypt)
                ?.let { runCatching { Json.decodeFromString(StoredAuth.serializer(), it) }.getOrNull() }
                ?: return@run null
            ServerConfig(url, auth.toServerAuth())
        }
        return AppSettings(
            server = server,
            romRoot = File(this[Keys.RomRoot] ?: DefaultRomRoot.absolutePath),
            folderOverrides = decodeOverrides(this[Keys.FolderOverrides]),
            favorites = this[Keys.Favorites].orEmpty().mapNotNull { it.toIntOrNull() }.toSet(),
        )
    }

    private fun decodeOverrides(raw: String?): Map<String, String> =
        raw?.let { runCatching { Json.decodeFromString(OverridesSerializer, it) }.getOrNull() } ?: emptyMap()

    @Serializable
    private data class StoredAuth(
        val kind: String,
        val token: String? = null,
        val username: String? = null,
        val password: String? = null,
    ) {
        fun toServerAuth(): ServerAuth = when (kind) {
            "token" -> ServerAuth.Token(token.orEmpty())
            "basic" -> ServerAuth.Basic(username.orEmpty(), password.orEmpty())
            else -> ServerAuth.None
        }
    }

    private object Keys {
        val ServerUrl = stringPreferencesKey("server_url")
        val Auth = stringPreferencesKey("server_auth")
        val RomRoot = stringPreferencesKey("rom_root")
        val FolderOverrides = stringPreferencesKey("folder_overrides")
        val Favorites = stringSetPreferencesKey("favorites")
    }

    companion object {
        private val OverridesSerializer = MapSerializer(String.serializer(), String.serializer())

        @Suppress("DEPRECATION")
        val DefaultRomRoot: File get() = File(Environment.getExternalStorageDirectory(), "ROMs")
    }
}

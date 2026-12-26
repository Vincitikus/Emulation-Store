package com.vincitikus.emulationstore.data.settings

import com.vincitikus.emulationstore.data.db.AppDatabase
import com.vincitikus.emulationstore.data.db.FavoriteEntity
import com.vincitikus.emulationstore.data.db.ShelfRule
import com.vincitikus.emulationstore.data.db.ShelfSort
import com.vincitikus.emulationstore.data.library.Shelf
import com.vincitikus.emulationstore.data.library.ShelfRepository
import com.vincitikus.emulationstore.data.model.Source
import com.vincitikus.emulationstore.data.model.SourceAuth
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The app's setup as one JSON document, for moving to another device. */
@Serializable
data class ConfigDocument(
    val app: String = "emulation-store",
    val version: Int = 1,
    val prefs: UserPrefs = UserPrefs(),
    val sources: List<Source> = emptyList(),
    val favorites: List<String> = emptyList(),
    val shelves: List<ShelfDocument> = emptyList(),
)

@Serializable
data class ShelfDocument(
    val id: String,
    val name: String,
    val position: Int = 0,
    val sort: ShelfSort = ShelfSort.Alphabetical,
    val rules: List<ShelfRule> = emptyList(),
    val manual: List<String> = emptyList(),
    val excluded: List<String> = emptyList(),
)

class ConfigBackup(
    private val settings: SettingsRepository,
    private val database: AppDatabase,
    private val shelves: ShelfRepository,
) {
    /** [withSecrets] false leaves passwords and tokens out, so the file is safe to share. */
    suspend fun export(withSecrets: Boolean): String {
        val current = settings.current
        val document = ConfigDocument(
            // The RetroAchievements key is sealed for this device only, so it never travels.
            prefs = current.prefs.copy(lastSyncAt = 0, raKeySealed = ""),
            sources = current.sources.map { if (withSecrets) it else it.copy(auth = SourceAuth(username = it.auth.username, domain = it.auth.domain)) },
            favorites = database.favorites().keys(),
            shelves = shelves.all().map { ShelfDocument(it.id, it.name, it.position, it.sort, it.rules, it.manual, it.excluded.toList()) },
        )
        return Codec.encodeToString(ConfigDocument.serializer(), document)
    }

    /** Replaces the current setup with [json]. Throws when the text isn't a config file. */
    suspend fun import(json: String) {
        val document = Codec.decodeFromString(ConfigDocument.serializer(), json)
        require(document.app == "emulation-store") { "Not an Emulation Store config file." }
        settings.updatePrefs { document.prefs.copy(onboarded = true, lastSyncAt = 0, raKeySealed = "") }
        settings.updateSources { document.sources }
        database.favorites().clear()
        document.favorites.forEach { database.favorites().add(FavoriteEntity(it)) }
        shelves.replaceAll(document.shelves.map { Shelf(it.id, it.name, it.position, it.sort, it.rules, it.manual, it.excluded.toSet()) })
        database.games().clear()
    }

    private companion object {
        val Codec = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }
    }
}

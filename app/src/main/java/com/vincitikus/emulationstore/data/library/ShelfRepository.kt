package com.vincitikus.emulationstore.data.library

import com.vincitikus.emulationstore.data.db.ShelfDao
import com.vincitikus.emulationstore.data.db.ShelfEntity
import com.vincitikus.emulationstore.data.db.ShelfRule
import com.vincitikus.emulationstore.data.db.ShelfSort
import com.vincitikus.emulationstore.data.systems.FileNameTags
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.util.UUID

/** A user-made collection: games added by hand plus games matching its rules. */
data class Shelf(
    val id: String,
    val name: String,
    val position: Int = 0,
    val sort: ShelfSort = ShelfSort.Alphabetical,
    val rules: List<ShelfRule> = emptyList(),
    /** Game keys added by hand, in the user's order. */
    val manual: List<String> = emptyList(),
    /** Game keys taken out by hand although a rule matches them. */
    val excluded: Set<String> = emptySet(),
) {
    /** The shelf's games in its sort order. */
    fun resolve(library: Library): List<LibraryGame> {
        val activeRules = rules.filter { it.text.isNotBlank() || it.systems.isNotEmpty() }
            .map { rule -> FileNameTags.searchKey(rule.text.trim()) to rule.systems.toSet() }
        val manualSet = manual.toSet()
        val matched = library.games.filter { game ->
            game.key !in excluded && game.key !in manualSet && activeRules.any { (text, systems) ->
                (text.isEmpty() || text in game.sortKey) && (systems.isEmpty() || game.system in systems)
            }
        }
        val picked = manual.mapNotNull { key -> library.byKey[key]?.takeIf { key !in excluded } }
        return when (sort) {
            ShelfSort.Manual -> picked + matched
            ShelfSort.Alphabetical -> (picked + matched).sortedBy { it.sortKey }
            ShelfSort.BySystem -> (picked + matched).sortedWith(compareBy({ it.systemName }, { it.sortKey }))
        }
    }

    fun contains(game: LibraryGame, library: Library): Boolean = resolve(library).any { it.key == game.key }
}

class ShelfRepository(private val dao: ShelfDao, scope: CoroutineScope) {
    val shelves: StateFlow<List<Shelf>> = dao.observeAll()
        .map { list -> list.map { it.toShelf() } }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    suspend fun get(id: String): Shelf? = dao.get(id)?.toShelf()

    suspend fun all(): List<Shelf> = dao.all().map { it.toShelf() }

    suspend fun save(shelf: Shelf) = dao.upsert(shelf.toEntity())

    suspend fun create(name: String): Shelf {
        val shelf = Shelf(UUID.randomUUID().toString(), name.trim(), position = (dao.all().maxOfOrNull { it.position } ?: -1) + 1)
        save(shelf)
        return shelf
    }

    suspend fun delete(id: String) = dao.delete(id)

    suspend fun replaceAll(shelves: List<Shelf>) {
        dao.clear()
        shelves.forEach { save(it) }
    }

    /**
     * Makes the shelves that mirror one server's collections match [collections] (name to game
     * keys, by the collection's id on the server). What the user changed on such a shelf, its
     * place, its order and the games taken out by hand, is kept. Mirrors of collections that are
     * gone from the server are removed.
     */
    suspend fun mirrorCollections(sourceId: String, collections: Map<String, Pair<String, List<String>>>) {
        val prefix = mirrorPrefix(sourceId)
        val existing = dao.all().map { it.toShelf() }
        var next = (existing.maxOfOrNull { it.position } ?: -1) + 1
        existing.filter { it.id.startsWith(prefix) && it.id.removePrefix(prefix) !in collections }.forEach { dao.delete(it.id) }
        for ((remoteId, collection) in collections) {
            val (name, keys) = collection
            val old = existing.firstOrNull { it.id == prefix + remoteId }
            save(old?.copy(name = name, manual = keys) ?: Shelf(prefix + remoteId, name, position = next++, manual = keys))
        }
    }

    /** Removes the mirrored shelves of every server that is not in [sourceIds]. */
    suspend fun retainMirrors(sourceIds: List<String>) {
        val keep = sourceIds.map(::mirrorPrefix)
        dao.all().filter { it.id.startsWith(MirrorTag) && keep.none(it.id::startsWith) }.forEach { dao.delete(it.id) }
    }

    /** Adds a game by hand, or takes it out again (also when a rule put it there). */
    suspend fun toggle(shelfId: String, gameKey: String, library: Library) {
        val shelf = get(shelfId) ?: return
        val game = library.byKey[gameKey] ?: return
        save(
            if (shelf.contains(game, library)) shelf.copy(manual = shelf.manual - gameKey, excluded = shelf.excluded + gameKey)
            else shelf.copy(manual = shelf.manual + gameKey, excluded = shelf.excluded - gameKey),
        )
    }

    /** Moves a hand-picked game one place up or down. */
    suspend fun move(shelfId: String, gameKey: String, delta: Int) {
        val shelf = get(shelfId) ?: return
        val from = shelf.manual.indexOf(gameKey)
        val to = from + delta
        if (from < 0 || to !in shelf.manual.indices) return
        val list = shelf.manual.toMutableList()
        list.add(to, list.removeAt(from))
        save(shelf.copy(manual = list))
    }

    private fun ShelfEntity.toShelf() = Shelf(
        id, name, position, sort,
        rules = decode(rulesJson, Rules),
        manual = decode(manualJson, Keys),
        excluded = decode(excludedJson, Keys).toSet(),
    )

    private fun Shelf.toEntity() = ShelfEntity(
        id, name, position, sort,
        rulesJson = Json.encodeToString(Rules, rules),
        manualJson = Json.encodeToString(Keys, manual),
        excludedJson = Json.encodeToString(Keys, excluded.toList()),
    )

    private fun <T> decode(json: String, serializer: kotlinx.serialization.KSerializer<List<T>>): List<T> =
        runCatching { Json.decodeFromString(serializer, json) }.getOrDefault(emptyList())

    companion object {
        private const val MirrorTag = "romm:"

        private fun mirrorPrefix(sourceId: String) = "$MirrorTag$sourceId:"

        /** True for a shelf that follows a collection on a server. */
        fun isMirror(shelfId: String): Boolean = shelfId.startsWith(MirrorTag)

        private val Rules = ListSerializer(ShelfRule.serializer())
        private val Keys = ListSerializer(String.serializer())
    }
}

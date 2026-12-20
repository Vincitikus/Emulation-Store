package com.vincitikus.emulationstore.ui.games

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vincitikus.emulationstore.AppContainer
import com.vincitikus.emulationstore.data.download.DownloadEntity
import com.vincitikus.emulationstore.data.download.DownloadStatus
import com.vincitikus.emulationstore.data.download.RomStorage
import com.vincitikus.emulationstore.data.romm.Rom
import com.vincitikus.emulationstore.data.romm.friendlyMessage
import com.vincitikus.emulationstore.ui.Loadable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class GameFilter(val label: String) { All("All"), Installed("Installed"), Favorites("Favorites") }

enum class GameSort(val label: String) { NameAsc("A–Z"), NameDesc("Z–A"), Newest("Newest"), Largest("Largest") }

data class GameEntry(
    val rom: Rom,
    val coverUrl: String?,
    val installed: Boolean,
    val favorite: Boolean,
    val download: DownloadEntity?,
)

data class GamesUi(
    val title: String,
    val showSystem: Boolean,
    val games: Loadable<List<GameEntry>>,
    val counts: Map<GameFilter, Int> = emptyMap(),
    val filter: GameFilter = GameFilter.All,
    val sort: GameSort = GameSort.NameAsc,
    val query: String = "",
)

/** One platform's games, or the whole library when [platformId] is null. */
class GamesViewModel(private val container: AppContainer, private val platformId: Int?) : ViewModel() {
    private val roms = MutableStateFlow<Loadable<List<Rom>>>(Loadable.Loading)
    private val installed = MutableStateFlow<Set<Int>>(emptySet())
    private val filter = MutableStateFlow(GameFilter.All)
    private val sort = MutableStateFlow(GameSort.NameAsc)
    private val query = MutableStateFlow("")
    private val title = MutableStateFlow(if (platformId == null) "Library" else "")

    private val downloads = container.downloads.all
        .map { list -> list.associateBy { it.romId } }

    private val options = combine(filter, sort, query, title) { f, s, q, t -> Options(f, s, q, t) }

    val ui: StateFlow<GamesUi> = combine(roms, installed, downloads, container.settings.settings, options) { r, inst, dl, settings, o ->
        val games = when (r) {
            is Loadable.Ready -> {
                val all = r.value.map { rom ->
                    GameEntry(
                        rom = rom,
                        coverUrl = container.library.coverUrl(rom),
                        installed = rom.id in inst,
                        favorite = rom.id in settings.favorites,
                        download = dl[rom.id],
                    )
                }
                val counts = mapOf(
                    GameFilter.All to all.size,
                    GameFilter.Installed to all.count { it.installed },
                    GameFilter.Favorites to all.count { it.favorite },
                )
                Loadable.Ready(all.filterAndSort(o)) to counts
            }
            is Loadable.Failed -> r to emptyMap()
            Loadable.Loading -> Loadable.Loading to emptyMap()
        }
        GamesUi(o.title, platformId == null, games.first, games.second, o.filter, o.sort, o.query)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GamesUi(title.value, platformId == null, Loadable.Loading))

    init {
        load()
        // Re-check what's on disk whenever a download finishes.
        viewModelScope.launch {
            container.downloads.all
                .map { list -> list.count { it.status == DownloadStatus.Completed } }
                .distinctUntilChanged()
                .collect { refreshInstalled() }
        }
    }

    fun load(refresh: Boolean = false) {
        if (refresh || roms.value !is Loadable.Ready) roms.value = Loadable.Loading
        viewModelScope.launch {
            roms.value = runCatching {
                if (platformId != null) {
                    container.library.platform(platformId)?.let { title.value = it.displayName }
                    container.library.roms(platformId, refresh)
                } else {
                    container.library.platforms(refresh).flatMap { container.library.roms(it.id, refresh) }
                }
            }.fold({ Loadable.Ready(it) }, { Loadable.Failed(it.friendlyMessage()) })
            refreshInstalled()
        }
    }

    fun setFilter(value: GameFilter) { filter.value = value }
    fun setSort(value: GameSort) { sort.value = value }
    fun setQuery(value: String) { query.value = value }

    fun cycleFilter(step: Int) {
        val all = GameFilter.entries
        filter.value = all[(all.indexOf(filter.value) + step).mod(all.size)]
    }

    fun cycleSort() {
        val all = GameSort.entries
        sort.value = all[(all.indexOf(sort.value) + 1) % all.size]
    }

    fun toggleFavorite(romId: Int) = viewModelScope.launch { container.settings.toggleFavorite(romId) }

    private suspend fun refreshInstalled() {
        val list = (roms.value as? Loadable.Ready)?.value ?: return
        val settings = container.settings.settings.value
        installed.value = withContext(Dispatchers.IO) {
            list.filter { RomStorage.isInstalled(settings, it) }.map { it.id }.toSet()
        }
    }

    private data class Options(val filter: GameFilter, val sort: GameSort, val query: String, val title: String)

    private fun List<GameEntry>.filterAndSort(o: Options): List<GameEntry> {
        val words = o.query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return asSequence()
            .filter {
                when (o.filter) {
                    GameFilter.All -> true
                    GameFilter.Installed -> it.installed
                    GameFilter.Favorites -> it.favorite
                }
            }
            .filter { entry -> words.all { w -> entry.rom.title.lowercase().contains(w) || entry.rom.fsName.lowercase().contains(w) } }
            .let { seq ->
                when (o.sort) {
                    GameSort.NameAsc -> seq.sortedBy { it.rom.title.lowercase() }
                    GameSort.NameDesc -> seq.sortedByDescending { it.rom.title.lowercase() }
                    GameSort.Newest -> seq.sortedByDescending { it.rom.metadatum?.firstReleaseDate ?: Long.MIN_VALUE }
                    GameSort.Largest -> seq.sortedByDescending { it.rom.sizeBytes }
                }
            }
            .toList()
    }
}

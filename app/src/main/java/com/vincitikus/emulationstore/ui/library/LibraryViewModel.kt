package com.vincitikus.emulationstore.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vincitikus.emulationstore.AppContainer
import com.vincitikus.emulationstore.data.bios.BiosFile
import com.vincitikus.emulationstore.data.bios.BiosStatus
import com.vincitikus.emulationstore.data.library.GameBadges
import com.vincitikus.emulationstore.data.library.Library
import com.vincitikus.emulationstore.data.library.LibraryGame
import com.vincitikus.emulationstore.data.library.Shelf
import com.vincitikus.emulationstore.data.settings.AppSettings
import com.vincitikus.emulationstore.data.settings.LibrarySort
import com.vincitikus.emulationstore.ui.bios.BiosOfferController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What narrows a games list besides its tab. Empty sets mean "any". */
data class LibraryFilter(
    val regions: Set<String> = emptySet(),
    val languages: Set<String> = emptySet(),
    val sources: Set<String> = emptySet(),
) {
    val isActive: Boolean get() = regions.isNotEmpty() || languages.isNotEmpty() || sources.isNotEmpty()

    fun matches(game: LibraryGame): Boolean =
        (regions.isEmpty() || game.regions.any { it in regions }) &&
            (languages.isEmpty() || game.languages.any { it in languages }) &&
            (sources.isEmpty() || game.sourceIds.any { it in sources })
}

data class LibraryUi(
    val loading: Boolean = true,
    val systemName: String? = null,
    /** The shelves that are tabs of this list: all of them in the whole library, none on a console's page. */
    val shelves: List<Shelf> = emptyList(),
    /** Every shelf the user has, for the Shelves popup. */
    val allShelves: List<Shelf> = emptyList(),
    /** [LibraryViewModel.TabAll], [LibraryViewModel.TabInstalled], [LibraryViewModel.TabFavorites] or a shelf id. */
    val tab: String = LibraryViewModel.TabAll,
    val games: List<LibraryGame> = emptyList(),
    val badges: GameBadges = GameBadges(),
    val sort: LibrarySort = LibrarySort.NameAsc,
    val filter: LibraryFilter = LibraryFilter(),
    val regions: List<String> = emptyList(),
    val languages: List<String> = emptyList(),
    /** Source id to name, for sources that have games in this list. */
    val sources: List<Pair<String, String>> = emptyList(),
    val zoom: Int = 2,
    val showSourceBadges: Boolean = false,
    val sourceNames: Map<String, String> = emptyMap(),
) {
    val tabs: List<String> get() = listOf(LibraryViewModel.TabAll, LibraryViewModel.TabInstalled, LibraryViewModel.TabFavorites) + shelves.map { it.id }
    val shelf: Shelf? get() = shelves.firstOrNull { it.id == tab }
}

/** Games of one system, or the whole library with its shelves when [system] is null. */
class LibraryViewModel(private val container: AppContainer, private val system: String?, initialTab: String?) : ViewModel() {
    private data class Local(val tab: String, val filter: LibraryFilter = LibraryFilter())

    private val local = MutableStateFlow(Local(initialTab ?: TabAll))

    private val base = combine(container.library.library, container.shelves.shelves, container.settings.settings, ::Triple)

    val ui: StateFlow<LibraryUi> = combine(base, container.badges, local) { (library, shelves, settings), badges, local ->
        if (library == null) LibraryUi() else build(library, shelves, settings, badges, local)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryUi())

    /** The console's BIOS files and their state; always empty for the whole library. */
    val bios: StateFlow<List<BiosStatus>> = (system?.let(container.biosInstaller::observe) ?: flowOf(emptyList()))
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val biosOffer = BiosOfferController(container.biosInstaller, viewModelScope)

    private fun build(library: Library, shelves: List<Shelf>, settings: AppSettings, badges: GameBadges, local: Local): LibraryUi {
        val scope = if (system == null) library.games else library.games.filter { it.system == system }
        val visibleShelves = if (system == null) shelves else emptyList()
        val shelf = visibleShelves.firstOrNull { it.id == local.tab }
        val tab = if (shelf != null || local.tab in FixedTabs) local.tab else TabAll
        val inTab = when {
            shelf != null -> shelf.resolve(library)
            tab == TabInstalled -> scope.filter(badges::isInstalled)
            tab == TabFavorites -> scope.filter(badges::isFavorite)
            else -> scope
        }
        val sort = settings.prefs.librarySort
        val filtered = if (local.filter.isActive) inTab.filter(local.filter::matches) else inTab
        // A shelf keeps the order its own sort setting gives it.
        val games = if (shelf != null) filtered else when (sort) {
            LibrarySort.NameAsc -> filtered
            LibrarySort.NameDesc -> filtered.asReversed()
            LibrarySort.Newest -> filtered.sortedByDescending { it.releaseDate ?: Long.MIN_VALUE }
            LibrarySort.Largest -> filtered.sortedByDescending { it.sizeBytes }
            LibrarySort.System -> filtered.sortedWith(compareBy({ it.systemName }, { it.sortKey }))
        }
        val sourceIds = scope.flatMapTo(LinkedHashSet()) { it.sourceIds }
        val names = settings.sources.associate { it.id to it.name }
        return LibraryUi(
            loading = false,
            systemName = system?.let { slug -> library.systems.firstOrNull { it.slug == slug }?.name ?: slug },
            shelves = visibleShelves,
            allShelves = shelves,
            tab = tab,
            games = games,
            badges = badges,
            sort = sort,
            filter = local.filter,
            regions = scope.flatMapTo(sortedSetOf()) { it.regions }.toList(),
            languages = scope.flatMapTo(sortedSetOf()) { it.languages }.toList(),
            sources = sourceIds.map { it to (names[it] ?: it) },
            zoom = settings.prefs.gridZoom,
            showSourceBadges = settings.enabledSources.size > 1,
            sourceNames = names,
        )
    }

    fun selectTab(tab: String) = local.update { it.copy(tab = tab) }

    /** Moves to the tab before or after the current one. */
    fun stepTab(delta: Int) {
        val tabs = ui.value.tabs
        val index = tabs.indexOf(ui.value.tab).coerceAtLeast(0)
        selectTab(tabs[(index + delta + tabs.size) % tabs.size])
    }

    fun setFilter(filter: LibraryFilter) = local.update { it.copy(filter = filter) }

    fun setSort(sort: LibrarySort) {
        viewModelScope.launch { container.settings.updatePrefs { it.copy(librarySort = sort) } }
    }

    /** Positive makes covers smaller (more columns). */
    fun zoom(delta: Int) {
        viewModelScope.launch { container.settings.updatePrefs { it.copy(gridZoom = (it.gridZoom + delta).coerceIn(0, 4)) } }
    }

    fun toggleFavorite(gameKey: String) {
        viewModelScope.launch { container.library.toggleFavorite(gameKey) }
    }

    fun createShelf(name: String, onCreated: (String) -> Unit) {
        if (name.isBlank()) return
        viewModelScope.launch {
            val shelf = container.shelves.create(name)
            selectTab(shelf.id)
            onCreated(shelf.id)
        }
    }

    fun refresh() = container.sync.start(onlySystem = system)

    fun downloadAll() {
        val state = ui.value
        viewModelScope.launch {
            val queued = state.games.filter { it.downloadable && !state.badges.isInstalled(it) }.count { container.downloads.enqueue(it) }
            // Only a console's own page asks: the whole library would mean one question per console.
            if (system != null && queued > 0) biosOffer.check(system, state.systemName ?: system)
        }
    }

    /** Queues the picked games; each is its own download, so each can be paused and continued. */
    fun download(keys: Set<String>) {
        val state = ui.value
        viewModelScope.launch {
            val queued = state.games.filter { it.key in keys && it.downloadable && !state.badges.isInstalled(it) }.count { container.downloads.enqueue(it) }
            if (system != null && queued > 0) biosOffer.check(system, state.systemName ?: system)
        }
    }

    fun downloadBios(files: List<BiosFile>) {
        viewModelScope.launch { container.biosInstaller.download(files) }
    }

    companion object {
        const val TabAll = "all"
        const val TabInstalled = "installed"
        const val TabFavorites = "favorites"
        private val FixedTabs = setOf(TabAll, TabInstalled, TabFavorites)
    }
}

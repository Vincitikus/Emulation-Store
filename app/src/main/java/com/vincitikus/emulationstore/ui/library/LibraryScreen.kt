package com.vincitikus.emulationstore.ui.library

import com.vincitikus.emulationstore.ui.components.PopupFocus
import com.vincitikus.emulationstore.ui.components.NeonPopup
import com.vincitikus.emulationstore.ui.components.PopupChoice
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import com.vincitikus.emulationstore.ui.components.systemBarHeight
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import com.vincitikus.emulationstore.ui.LocalContainer
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.unit.dp
import com.vincitikus.emulationstore.R
import com.vincitikus.emulationstore.data.settings.LibrarySort
import com.vincitikus.emulationstore.ui.appViewModel
import com.vincitikus.emulationstore.ui.bios.BiosFilesDialog
import com.vincitikus.emulationstore.ui.bios.BiosPlaceDialog
import com.vincitikus.emulationstore.ui.bios.BiosOfferDialog
import com.vincitikus.emulationstore.ui.components.ChoiceDialog
import com.vincitikus.emulationstore.ui.components.ConfirmDialog
import com.vincitikus.emulationstore.ui.components.ControllerHints
import com.vincitikus.emulationstore.ui.components.GameCard
import com.vincitikus.emulationstore.ui.components.Hint
import com.vincitikus.emulationstore.ui.components.LoadingState
import com.vincitikus.emulationstore.ui.components.MessageState
import com.vincitikus.emulationstore.ui.components.NeonTopBar
import com.vincitikus.emulationstore.ui.components.PadButton
import com.vincitikus.emulationstore.ui.components.PadHandler
import com.vincitikus.emulationstore.ui.components.SectionTitle
import com.vincitikus.emulationstore.ui.components.TextInputDialog
import com.vincitikus.emulationstore.ui.components.neonClickable
import com.vincitikus.emulationstore.ui.components.roomForGlow
import com.vincitikus.emulationstore.ui.shelves.ShelvesDialog
import com.vincitikus.emulationstore.ui.str
import com.vincitikus.emulationstore.ui.theme.Neon

/** Cover width for each zoom step, largest first. */
private val ZoomSizes = listOf(210.dp, 176.dp, 146.dp, 122.dp, 100.dp)

@Composable
fun sortLabel(sort: LibrarySort): String = str(
    when (sort) {
        LibrarySort.NameAsc -> R.string.sort_name_asc
        LibrarySort.NameDesc -> R.string.sort_name_desc
        LibrarySort.Newest -> R.string.sort_newest
        LibrarySort.Largest -> R.string.sort_largest
        LibrarySort.System -> R.string.sort_system
    },
)

@Composable
fun LibraryScreen(
    system: String?,
    initialTab: String?,
    onBack: () -> Unit,
    onOpenGame: (String) -> Unit,
    onSearch: () -> Unit,
    onEditShelf: (String) -> Unit,
    /** Opens a shelf picked on a console's page, where shelves are not tabs. */
    onOpenShelf: (String) -> Unit = {},
) {
    val vm = appViewModel(key = "library/$system") { LibraryViewModel(it, system, initialTab) }
    val ui by vm.ui.collectAsState()
    var focusedKey by remember { mutableStateOf<String?>(null) }
    var sortOpen by remember { mutableStateOf(false) }
    var filterOpen by remember { mutableStateOf(false) }
    var newShelf by remember { mutableStateOf(false) }
    var downloadAll by remember { mutableStateOf(false) }
    var shelvesOpen by remember { mutableStateOf(false) }
    val bios by vm.bios.collectAsState()
    val biosOffer by vm.biosOffer.offer.collectAsState()
    var biosOpen by remember { mutableStateOf(false) }
    var biosPlace by remember { mutableStateOf(false) }
    // Picking several games to download together: A ticks, X downloads what is ticked, B leaves.
    var picking by rememberSaveable { mutableStateOf(false) }
    var picked by remember { mutableStateOf(emptySet<String>()) }
    val pickable = remember(ui.games, ui.badges) { ui.games.filter { it.downloadable && !ui.badges.isInstalled(it) }.mapTo(LinkedHashSet()) { it.key } }
    fun stopPicking() { picking = false; picked = emptySet() }
    fun downloadPicked() { vm.download(picked); stopPicking() }
    BackHandler(enabled = picking) { stopPicking() }
    val dialogOpen = sortOpen || filterOpen || newShelf || downloadAll || shelvesOpen || biosOpen || biosOffer != null

    PadHandler(enabled = !dialogOpen) {
        when (it) {
            PadButton.Y -> if (picking) picked = if (picked.size == pickable.size) emptySet() else pickable else onSearch()
            PadButton.X -> if (picking) { if (picked.isNotEmpty()) downloadPicked() } else shelvesOpen = true
            PadButton.Select -> if (!picking) focusedKey?.let(vm::toggleFavorite)
            PadButton.L1 -> vm.stepTab(-1)
            PadButton.R1 -> vm.stepTab(1)
            PadButton.L2 -> vm.zoom(1)
            PadButton.R2 -> vm.zoom(-1)
            else -> Unit
        }
    }

    // The page opens with the All tab selected rather than the back arrow. Coming back from a game keeps its place.
    val allTab = remember { FocusRequester() }
    var opened by rememberSaveable { mutableStateOf(false) }
    var allTabFocused by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (opened) return@LaunchedEffect
        opened = true
        // When the page before this one leaves, the focus it held falls to the first item here, the back arrow.
        // That can happen a moment after this page appears, so the All tab takes the focus back for a short while.
        repeat(10) {
            if (focusedKey != null) return@LaunchedEffect
            if (!allTabFocused) runCatching { allTab.requestFocus() }
            kotlinx.coroutines.delay(100)
        }
    }

    Column(Modifier.fillMaxSize()) {
        NeonTopBar(
            title = ui.systemName ?: str(R.string.library),
            subtitle = if (picking) str(R.string.select_count, picked.size) else pluralStringResource(R.plurals.games_count, ui.games.size, ui.games.size),
            onBack = onBack,
            actions = {
                IconButton(onClick = { vm.zoom(1) }) { Icon(Icons.Filled.ZoomOut, str(R.string.zoom_out)) }
                IconButton(onClick = { vm.zoom(-1) }) { Icon(Icons.Filled.ZoomIn, str(R.string.zoom_in)) }
                IconButton(onClick = { shelvesOpen = true }) { Icon(Icons.Filled.Bookmarks, str(R.string.action_shelves)) }
                if (bios.isNotEmpty()) IconButton(onClick = { biosOpen = true }) { Icon(Icons.Filled.Memory, str(R.string.bios_files)) }
                IconButton(onClick = { sortOpen = true }) { Icon(Icons.AutoMirrored.Filled.Sort, str(R.string.sort)) }
                // A console's page has no filter: Y searches there. All Games and shelves keep the filter in the bar.
                if (system == null) IconButton(onClick = { filterOpen = true }) {
                    Icon(Icons.Filled.FilterList, str(R.string.filter), tint = if (ui.filter.isActive) Neon.Magenta else Neon.Text)
                }
                IconButton(onClick = { if (picking) stopPicking() else picking = true }) {
                    Icon(Icons.Filled.Checklist, str(R.string.select_games), tint = if (picking) Neon.Cyan else Neon.Text)
                }
                if (picking && picked.isNotEmpty()) IconButton(onClick = ::downloadPicked) { Icon(Icons.Filled.Download, str(R.string.select_download), tint = Neon.Cyan) }
                else IconButton(onClick = { downloadAll = true }) { Icon(Icons.Filled.Download, str(R.string.download_all)) }
                SyncButton(onClick = vm::refresh)
                IconButton(onClick = onSearch) { Icon(Icons.Filled.Search, str(R.string.search)) }
            },
        )
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 1.dp, bottom = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            TabChip(str(R.string.tab_all), ui.tab == LibraryViewModel.TabAll, Modifier.focusRequester(allTab).onFocusChanged { allTabFocused = it.hasFocus }) { vm.selectTab(LibraryViewModel.TabAll) }
            TabChip(str(R.string.tab_installed), ui.tab == LibraryViewModel.TabInstalled) { vm.selectTab(LibraryViewModel.TabInstalled) }
            TabChip(str(R.string.tab_favorites), ui.tab == LibraryViewModel.TabFavorites) { vm.selectTab(LibraryViewModel.TabFavorites) }
            ui.shelves.forEach { shelf -> TabChip(shelf.name, ui.tab == shelf.id) { vm.selectTab(shelf.id) } }
            if (system == null) {
                ui.shelf?.let { shelf ->
                    IconButton(onClick = { onEditShelf(shelf.id) }) { Icon(Icons.Filled.Edit, str(R.string.shelf_edit), tint = Neon.Cyan) }
                }
                IconButton(onClick = { newShelf = true }) { Icon(Icons.Filled.Add, str(R.string.shelf_new), tint = Neon.Cyan) }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                ui.loading -> LoadingState()
                ui.games.isEmpty() -> MessageState(
                    str(
                        when {
                            ui.filter.isActive -> R.string.empty_filter
                            ui.shelf != null -> R.string.empty_shelf
                            ui.tab == LibraryViewModel.TabInstalled -> R.string.empty_installed
                            ui.tab == LibraryViewModel.TabFavorites -> R.string.empty_favorites
                            else -> R.string.empty_games
                        },
                    ),
                    if (ui.shelf != null) str(R.string.shelf_edit) else null,
                    ui.shelf?.let { shelf -> { onEditShelf(shelf.id) } },
                )
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(ZoomSizes[ui.zoom.coerceIn(0, 4)]),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(ui.games, key = { it.key }) { game ->
                        GameCard(
                            game, ui.badges,
                            showSystem = system == null,
                            onClick = {
                                if (!picking) onOpenGame(game.key)
                                else if (game.key in pickable) picked = if (game.key in picked) picked - game.key else picked + game.key
                            },
                            picked = if (picking && game.key in pickable) game.key in picked else null,
                            modifier = Modifier.roomForGlow(),
                            sourceBadge = if (ui.showSourceBadges) sourceBadge(game.sourceIds, ui.sourceNames) else null,
                            onFocused = { focusedKey = game.key },
                        )
                    }
                }
            }
        }
        // The button hints have a thin strip of their own under the games, so they never cover a game. It sits low,
        // partly in the system bar's space: the hints are small enough to stay clear of the gesture handle.
        Box(Modifier.fillMaxWidth().padding(bottom = (systemBarHeight() - HintsDrop).coerceAtLeast(2.dp)), contentAlignment = Alignment.Center) {
            if (picking) ControllerHints(
                listOf(
                    Hint(PadButton.A, str(R.string.action_select)),
                    Hint(PadButton.Y, str(R.string.select_all)),
                    Hint(PadButton.X, str(R.string.select_download)),
                    Hint(PadButton.B, str(R.string.action_cancel)),
                ),
            ) else ControllerHints(
                listOf(
                    Hint(PadButton.A, str(R.string.hint_open)),
                    Hint(PadButton.Select, str(R.string.hint_favorite)),
                    Hint(PadButton.Y, str(R.string.search)),
                    Hint(PadButton.X, str(R.string.action_shelves)),
                    Hint(PadButton.L1, str(R.string.hint_tabs), PadButton.R1),
                    Hint(PadButton.L2, str(R.string.hint_zoom), PadButton.R2),
                    Hint(PadButton.B, str(R.string.action_back)),
                ),
            )
        }
    }

    if (sortOpen) ChoiceDialog(
        str(R.string.sort),
        LibrarySort.entries.filter { system == null || it != LibrarySort.System }.map { it to sortLabel(it) },
        ui.sort, { vm.setSort(it); sortOpen = false }, { sortOpen = false },
    )
    if (filterOpen) FilterDialog(ui, vm::setFilter) { filterOpen = false }
    if (shelvesOpen) ShelvesDialog(
        ui.allShelves,
        onPick = { shelf ->
            shelvesOpen = false
            if (system == null) vm.selectTab(shelf.id) else onOpenShelf(shelf.id)
        },
        onDismiss = { shelvesOpen = false },
        checked = setOfNotNull(ui.shelf?.id),
        emptyText = str(R.string.shelf_hint),
        onCreate = { shelvesOpen = false; newShelf = true },
    )
    if (newShelf) TextInputDialog(
        str(R.string.shelf_new), "", str(R.string.shelf_name),
        onSave = { name -> newShelf = false; vm.createShelf(name, onEditShelf) },
        onDismiss = { newShelf = false },
        hint = str(R.string.shelf_hint),
    )
    if (downloadAll) {
        val count = ui.games.count { it.downloadable && !ui.badges.isInstalled(it) }
        ConfirmDialog(
            str(R.string.download_all),
            pluralStringResource(R.plurals.download_all_confirm, count, count),
            str(R.string.action_download),
            onConfirm = { downloadAll = false; vm.downloadAll() },
            onDismiss = { downloadAll = false },
        )
    }
    if (biosPlace && system != null) BiosPlaceDialog(system) { biosPlace = false }
    else if (biosOpen) BiosFilesDialog(bios, vm::downloadBios, onPlace = { biosPlace = true }) { biosOpen = false }
    biosOffer?.let { BiosOfferDialog(it, vm.biosOffer::accept, vm.biosOffer::decline) }
}

/** The best source's name, plus how many other sources have the game. */
fun sourceBadge(sourceIds: List<String>, names: Map<String, String>): String? {
    val first = sourceIds.firstOrNull() ?: return null
    val name = names[first] ?: return null
    return if (sourceIds.size > 1) "$name +${sourceIds.size - 1}" else name
}

@Composable
fun TabChip(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Text(
        label,
        color = if (selected) Neon.Night else Neon.Text,
        style = MaterialTheme.typography.labelMedium,
        maxLines = 1,
        modifier = modifier
            .neonClickable(shape, onClick = onClick)
            .background(if (selected) Neon.Cyan else Neon.PanelHigh, shape)
            .padding(horizontal = 12.dp, vertical = 3.dp),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterDialog(ui: LibraryUi, onChange: (LibraryFilter) -> Unit, onDismiss: () -> Unit) {
    val filter = ui.filter
    val first = remember { FocusRequester() }
    val nothing = ui.regions.isEmpty() && ui.languages.isEmpty() && ui.sources.size < 2
    NeonPopup(
        str(R.string.filter), onDismiss,
        confirm = PopupChoice(PadButton.A, str(R.string.action_select)).takeIf { !nothing },
        extras = if (filter.isActive) listOf(PopupChoice(PadButton.Y, str(R.string.action_clear), Neon.Error) { onChange(LibraryFilter()) }) else emptyList(),
        maxWidth = 580.dp,
    ) {
        // The first chip takes the focus: a requester on a group goes to the first item inside it.
        PopupFocus(first)
        Column(Modifier.focusRequester(first).verticalScroll(rememberScrollState()).padding(4.dp)) {
            if (nothing) {
                Text(str(R.string.filter_nothing), color = Neon.TextDim, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            }
            if (ui.regions.isNotEmpty()) {
                SectionTitle(str(R.string.filter_region))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                    ui.regions.forEach { region ->
                        TabChip(region, region in filter.regions) { onChange(filter.copy(regions = filter.regions.toggle(region))) }
                    }
                }
            }
            if (ui.languages.isNotEmpty()) {
                SectionTitle(str(R.string.filter_language))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                    ui.languages.forEach { language ->
                        TabChip(language, language in filter.languages) { onChange(filter.copy(languages = filter.languages.toggle(language))) }
                    }
                }
            }
            if (ui.sources.size > 1) {
                SectionTitle(str(R.string.filter_source))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                    ui.sources.forEach { (id, name) ->
                        TabChip(name, id in filter.sources) { onChange(filter.copy(sources = filter.sources.toggle(id))) }
                    }
                }
            }
        }
    }
}

private fun Set<String>.toggle(value: String): Set<String> = if (value in this) this - value else this + value

/** How far the button hints of a console page reach down into the system bar's space. */
private val HintsDrop = 10.dp

/**
 * Fetches the list of games again. The arrow turns while that runs, and always at least one full
 * turn after a press, so a quick sync still shows that something happened.
 */
@Composable
private fun SyncButton(onClick: () -> Unit) {
    val running = LocalContainer.current.sync.state.collectAsState().value.running
    val turn = remember { androidx.compose.animation.core.Animatable(0f) }
    var presses by remember { mutableStateOf(0) }
    LaunchedEffect(running, presses) {
        if (!running && presses == 0) return@LaunchedEffect
        do {
            turn.snapTo(0f)
            turn.animateTo(360f, androidx.compose.animation.core.tween(700, easing = androidx.compose.animation.core.LinearEasing))
        } while (running)
        turn.snapTo(0f)
    }
    IconButton(onClick = { presses++; onClick() }) {
        Icon(
            Icons.Filled.Refresh, str(R.string.sync_now),
            tint = if (turn.value != 0f) Neon.Cyan else Neon.Text,
            modifier = Modifier.graphicsLayer { rotationZ = turn.value },
        )
    }
}

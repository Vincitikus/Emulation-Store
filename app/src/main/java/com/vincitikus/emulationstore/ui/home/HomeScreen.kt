package com.vincitikus.emulationstore.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vincitikus.emulationstore.R
import com.vincitikus.emulationstore.data.library.Library
import com.vincitikus.emulationstore.data.library.LibrarySystem
import com.vincitikus.emulationstore.data.library.SyncState
import com.vincitikus.emulationstore.data.settings.AppSettings
import com.vincitikus.emulationstore.data.settings.HomeLayout
import com.vincitikus.emulationstore.data.systems.SystemCatalog
import com.vincitikus.emulationstore.ui.LocalContainer
import com.vincitikus.emulationstore.ui.components.ControllerHints
import com.vincitikus.emulationstore.ui.components.Hint
import com.vincitikus.emulationstore.ui.components.LoadingState
import com.vincitikus.emulationstore.ui.components.MessageState
import com.vincitikus.emulationstore.ui.components.NeonTopBar
import com.vincitikus.emulationstore.ui.components.PadButton
import com.vincitikus.emulationstore.ui.components.PadHandler
import com.vincitikus.emulationstore.ui.components.SystemIcon
import com.vincitikus.emulationstore.ui.components.neonClickable
import com.vincitikus.emulationstore.ui.components.systemLook
import com.vincitikus.emulationstore.ui.components.rememberSystemLogo
import com.vincitikus.emulationstore.ui.components.Pill
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.height
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.vincitikus.emulationstore.ui.components.systemBarHeight
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.vincitikus.emulationstore.ui.components.TextInputDialog
import com.vincitikus.emulationstore.ui.shelves.ShelvesDialog
import kotlinx.coroutines.launch
import com.vincitikus.emulationstore.ui.str
import com.vincitikus.emulationstore.ui.theme.Neon

/** The systems the home screen shows: those with games, plus known empty ones when asked. */
fun homeSystems(library: Library, settings: AppSettings): List<LibrarySystem> {
    if (settings.prefs.hideEmptySystems) return library.systems
    val have = library.systems.map { it.slug }.toSet()
    val empty = (settings.prefs.suggestedFolders.keys + settings.prefs.systems.keys)
        .filter { it !in have }
        .mapNotNull { slug -> SystemCatalog.get(slug)?.let { LibrarySystem(slug, it.name, 0, it) } }
    return library.systems + empty.sortedBy { it.name }
}

@Composable
fun HomeScreen(
    onOpenSystem: (String) -> Unit,
    onOpenLibrary: () -> Unit,
    onSearch: () -> Unit,
    onDownloads: () -> Unit,
    onSettings: () -> Unit,
    onSources: () -> Unit,
    onOpenShelf: (String) -> Unit = {},
    onEditShelf: (String) -> Unit = {},
) {
    val container = LocalContainer.current
    val library by container.library.library.collectAsState()
    val settings by container.settings.settings.collectAsState()
    val sync by container.sync.state.collectAsState()
    val downloads by container.downloads.all.collectAsState()

    val shelves by container.shelves.shelves.collectAsState()
    val scope = rememberCoroutineScope()
    var shelvesOpen by remember { mutableStateOf(false) }
    var newShelf by remember { mutableStateOf(false) }
    PadHandler(enabled = !shelvesOpen && !newShelf) {
        when (it) {
            PadButton.Y -> onSearch()
            PadButton.X -> shelvesOpen = true
            PadButton.Select -> onDownloads()
            else -> Unit
        }
    }
    if (shelvesOpen) ShelvesDialog(
        shelves,
        onPick = { shelf -> shelvesOpen = false; onOpenShelf(shelf.id) },
        onDismiss = { shelvesOpen = false },
        emptyText = str(R.string.shelf_hint),
        onCreate = { shelvesOpen = false; newShelf = true },
    )
    if (newShelf) TextInputDialog(
        str(R.string.shelf_new), "", str(R.string.shelf_name),
        onSave = { name -> newShelf = false; scope.launch { onEditShelf(container.shelves.create(name).id) } },
        onDismiss = { newShelf = false },
        hint = str(R.string.shelf_hint),
    )

    Column(Modifier.fillMaxSize()) {
        NeonTopBar(
            title = str(R.string.app_name),
            subtitle = syncLine(sync),
            actions = {
                if (sync.running) CircularProgressIndicator(Modifier.size(20.dp), color = Neon.Cyan, strokeWidth = 2.dp)
                else if (sync.errors.isNotEmpty()) IconButton(onClick = onSources) {
                    Icon(Icons.Filled.Warning, str(R.string.sync_problems), tint = Neon.Error)
                }
                IconButton(onClick = onOpenLibrary) { Icon(Icons.Filled.LibraryBooks, str(R.string.library)) }
                IconButton(onClick = onSearch) { Icon(Icons.Filled.Search, str(R.string.search)) }
                Box {
                    IconButton(onClick = onDownloads) { Icon(Icons.Filled.Download, str(R.string.downloads_title)) }
                    // A small count at the icon's top right corner, clear of the arrow.
                    val active = downloads.count { it.status.isActive }
                    if (active > 0) Text(
                        "$active", color = Color.White, fontSize = 8.sp, lineHeight = 8.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                        modifier = Modifier.align(Alignment.TopEnd).offset(x = (-1).dp, y = 3.dp)
                            .defaultMinSize(minWidth = 12.dp).background(Neon.Magenta, RoundedCornerShape(50)).padding(horizontal = 3.dp, vertical = 2.dp),
                    )
                }
                IconButton(onClick = onSettings) { Icon(Icons.Filled.Settings, str(R.string.settings)) }
            },
        )
        val current = library
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                current == null -> LoadingState()
                settings.enabledSources.isEmpty() ->
                    MessageState(str(R.string.home_no_sources), str(R.string.sources), onSources)
                current.games.isEmpty() && sync.running -> LoadingState(label = sync.current ?: str(R.string.syncing))
                current.games.isEmpty() -> MessageState(
                    sync.errors.values.firstOrNull() ?: str(R.string.home_empty),
                    str(R.string.sync_now), { container.sync.start() },
                )
                else -> {
                    val systems = remember(current, settings.prefs) { homeSystems(current, settings) }
                    if (settings.prefs.homeLayout == HomeLayout.Carousel) HomeCarousel(systems, current.games.size, onOpenSystem, onOpenLibrary)
                    else SystemGrid(systems, current.games.size, onOpenSystem, onOpenLibrary)
                }
            }
            ControllerHints(
                listOf(
                    Hint(PadButton.A, str(R.string.hint_open)),
                    Hint(PadButton.Y, str(R.string.search)),
                    Hint(PadButton.X, str(R.string.action_shelves)),
                    Hint(PadButton.Select, str(R.string.downloads_title)),
                    Hint(PadButton.Start, str(R.string.hint_menu)),
                ),
                Modifier.align(Alignment.BottomCenter).padding(bottom = systemBarHeight() + 2.dp),
            )
        }
    }
}

@Composable
private fun syncLine(sync: SyncState): String? = when {
    sync.running -> sync.current?.let { str(R.string.syncing_what, it) } ?: str(R.string.syncing)
    sync.errors.isNotEmpty() -> str(R.string.sync_problems)
    else -> null
}

@Composable
internal fun gamesCount(count: Int): String = pluralStringResource(R.plurals.games_count, count, count)

@Composable
private fun SystemGrid(systems: List<LibrarySystem>, total: Int, onOpenSystem: (String) -> Unit, onOpenLibrary: () -> Unit) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(150.dp),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = systemBarHeight() + 44.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "library") {
            Tile(str(R.string.library), gamesCount(total), Neon.Magenta, onOpenLibrary) { GameShelf(Modifier.size(TileArt * 1.5f, TileArt)) }
        }
        items(systems, key = { it.slug }) { system ->
            val look = systemLook(system.slug, system.name)
            val logo = rememberSystemLogo(look, system.slug)
            Tile(system.name, gamesCount(system.count), look.color, { onOpenSystem(system.slug) }) {
                if (logo != 0) Image(
                    painterResource(logo), system.name, colorFilter = ColorFilter.tint(Color.White.copy(alpha = 0.94f)),
                    contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().height(TileArt),
                ) else SystemIcon(look, system.slug, TileArt)
            }
        }
    }
}

private val TileArt = 54.dp

/** One card of the grid, coloured like the same console's card in the carousel but without a glow. */
@Composable
private fun Tile(title: String, detail: String, color: Color, onClick: () -> Unit, art: @Composable () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier.fillMaxWidth().neonClickable(shape, glow = false, color = color, onClick = onClick)
            .background(Neon.Panel).background(Brush.verticalGradient(listOf(color.copy(alpha = 0.3f), Color.Transparent)))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Every card gives its picture the same room, so all cards come out the same size.
        Box(Modifier.fillMaxWidth().height(TileArt), contentAlignment = Alignment.Center) { art() }
        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
        Pill(detail, color, Modifier.padding(top = 6.dp))
    }
}

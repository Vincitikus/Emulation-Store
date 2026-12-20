package com.vincitikus.emulationstore.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import com.vincitikus.emulationstore.ui.components.SystemWordmark
import com.vincitikus.emulationstore.ui.components.neonClickable
import com.vincitikus.emulationstore.ui.components.systemLook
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
) {
    val container = LocalContainer.current
    val library by container.library.library.collectAsState()
    val settings by container.settings.settings.collectAsState()
    val sync by container.sync.state.collectAsState()
    val downloads by container.downloads.all.collectAsState()

    PadHandler {
        when (it) {
            PadButton.Y -> onSearch()
            PadButton.X -> onDownloads()
            else -> Unit
        }
    }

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
                IconButton(onClick = onDownloads) {
                    val active = downloads.count { it.status.isActive }
                    BadgedBox(badge = { if (active > 0) Badge(containerColor = Neon.Magenta) { Text("$active") } }) {
                        Icon(Icons.Filled.Download, str(R.string.downloads_title))
                    }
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
                    if (settings.prefs.homeLayout == HomeLayout.Carousel) Carousel(systems, current.games.size, onOpenSystem, onOpenLibrary)
                    else SystemGrid(systems, current.games.size, onOpenSystem, onOpenLibrary)
                }
            }
            ControllerHints(
                listOf(
                    Hint(PadButton.A, str(R.string.hint_open)),
                    Hint(PadButton.Y, str(R.string.search)),
                    Hint(PadButton.X, str(R.string.downloads_title)),
                    Hint(PadButton.Start, str(R.string.hint_menu)),
                ),
                Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp),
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
private fun gamesCount(count: Int): String = pluralStringResource(R.plurals.games_count, count, count)

@Composable
private fun Carousel(systems: List<LibrarySystem>, total: Int, onOpenSystem: (String) -> Unit, onOpenLibrary: () -> Unit) {
    var focused by remember { mutableStateOf<LibrarySystem?>(null) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    val accent = focused?.let { systemLook(it.slug, it.name).color } ?: Neon.Violet
    Column(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(accent.copy(alpha = 0.16f), Color.Transparent))),
        verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.fillMaxWidth().height(150.dp), contentAlignment = Alignment.Center) {
            val system = focused
            if (system != null) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(system.name, style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOfNotNull(system.info?.maker, system.info?.year?.toString(), gamesCount(system.count)).joinToString(" · "),
                        color = Neon.TextDim, style = MaterialTheme.typography.bodyMedium,
                    )
                }
            } else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(str(R.string.library), style = MaterialTheme.typography.headlineMedium)
                Text(gamesCount(total), color = Neon.TextDim, style = MaterialTheme.typography.bodyMedium)
            }
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 40.dp, vertical = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            item(key = "library") {
                val shape = RoundedCornerShape(24.dp)
                Column(
                    Modifier.size(210.dp, 200.dp)
                        .focusRequester(first)
                        .onFocusChanged { if (it.isFocused) focused = null }
                        .neonClickable(shape, zoom = 1.1f, onClick = onOpenLibrary)
                        .clip(shape)
                        .background(Brush.verticalGradient(listOf(Neon.Magenta.copy(alpha = 0.3f), Neon.Panel))),
                    verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(Icons.Filled.LibraryBooks, null, tint = Neon.Magenta, modifier = Modifier.size(72.dp))
                    Text(str(R.string.library).uppercase(), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp))
                }
            }
            items(systems, key = { it.slug }) { system ->
                val look = systemLook(system.slug, system.name)
                val shape = RoundedCornerShape(24.dp)
                Box(
                    Modifier.size(210.dp, 200.dp)
                        .onFocusChanged { if (it.isFocused) focused = system }
                        .neonClickable(shape, zoom = 1.1f) { onOpenSystem(system.slug) }
                        .clip(shape)
                        .background(Brush.verticalGradient(listOf(look.color.copy(alpha = 0.26f), Neon.Panel))),
                    contentAlignment = Alignment.Center,
                ) {
                    SystemWordmark(look, system.info?.short ?: look.short, system.slug, Modifier.padding(16.dp))
                }
            }
        }
        Box(Modifier.height(40.dp))
    }
}

@Composable
private fun SystemGrid(systems: List<LibrarySystem>, total: Int, onOpenSystem: (String) -> Unit, onOpenLibrary: () -> Unit) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(150.dp),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 70.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "library") {
            Tile(str(R.string.library), gamesCount(total), onOpenLibrary) {
                Box(Modifier.size(72.dp).background(Neon.Magenta.copy(alpha = 0.18f), RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.LibraryBooks, null, tint = Neon.Magenta, modifier = Modifier.size(40.dp))
                }
            }
        }
        items(systems, key = { it.slug }) { system ->
            Tile(system.name, gamesCount(system.count), { onOpenSystem(system.slug) }) {
                SystemIcon(systemLook(system.slug, system.name), system.slug, 72.dp)
            }
        }
    }
}

@Composable
private fun Tile(title: String, detail: String, onClick: () -> Unit, icon: @Composable () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier.fillMaxWidth().neonClickable(shape, onClick = onClick).clip(shape).background(Neon.Panel).padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        icon()
        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 10.dp))
        Text(detail, color = Neon.TextDim, style = MaterialTheme.typography.labelMedium)
    }
}

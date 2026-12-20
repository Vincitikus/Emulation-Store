package com.vincitikus.emulationstore.ui.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vincitikus.emulationstore.data.romm.Platform
import com.vincitikus.emulationstore.ui.Loadable
import com.vincitikus.emulationstore.ui.appViewModel
import com.vincitikus.emulationstore.ui.components.ControllerHints
import com.vincitikus.emulationstore.ui.components.Hint
import com.vincitikus.emulationstore.ui.components.LoadingState
import com.vincitikus.emulationstore.ui.components.MessageState
import com.vincitikus.emulationstore.ui.components.NeonTopBar
import com.vincitikus.emulationstore.ui.components.PadButton
import com.vincitikus.emulationstore.ui.components.Pill
import com.vincitikus.emulationstore.ui.components.SystemIcon
import com.vincitikus.emulationstore.ui.components.SystemLook
import com.vincitikus.emulationstore.ui.components.SystemWordmark
import com.vincitikus.emulationstore.ui.components.neonClickable
import com.vincitikus.emulationstore.ui.components.padButton
import com.vincitikus.emulationstore.ui.components.systemLook
import com.vincitikus.emulationstore.ui.theme.Neon
import kotlinx.coroutines.launch

/** The console shelf: one card per system on the server, plus the whole library. */
@Composable
fun HomeScreen(
    onOpenPlatform: (Int) -> Unit,
    onOpenLibrary: () -> Unit,
    onSearch: () -> Unit,
    onDownloads: () -> Unit,
    onSettings: () -> Unit,
) {
    val vm = appViewModel { c, _ -> HomeViewModel(c) }
    val platforms by vm.platforms.collectAsStateWithLifecycle()
    val active by vm.activeDownloads.collectAsStateWithLifecycle()

    Column(
        Modifier.fillMaxSize().background(Neon.Night).onPreviewKeyEvent { event ->
            when (event.padButton()) {
                PadButton.Y -> { onSearch(); true }
                PadButton.X -> { onDownloads(); true }
                PadButton.Start -> { onSettings(); true }
                PadButton.Select -> { onOpenLibrary(); true }
                else -> false
            }
        },
    ) {
        NeonTopBar("Emulation Store", subtitle = vm.serverName) {
            IconButton(onClick = onSearch) { Icon(Icons.Filled.Search, "Search") }
            IconButton(onClick = onDownloads) {
                BadgedBox(badge = { if (active > 0) Badge(containerColor = Neon.Magenta) { Text("$active") } }) {
                    Icon(Icons.Filled.Download, "Downloads")
                }
            }
            IconButton(onClick = { vm.load(refresh = true) }) { Icon(Icons.Filled.Refresh, "Refresh") }
            IconButton(onClick = onSettings) { Icon(Icons.Filled.Settings, "Settings") }
        }
        when (val state = platforms) {
            Loadable.Loading -> LoadingState()
            is Loadable.Failed -> MessageState(state.message, "Try again", { vm.load(refresh = true) })
            is Loadable.Ready ->
                if (state.value.isEmpty()) MessageState("Your RomM library has no games yet.", "Refresh", { vm.load(true) })
                else PlatformShelf(state.value, onOpenPlatform, onOpenLibrary)
        }
    }
}

private sealed interface ShelfEntry {
    data object Library : ShelfEntry
    data class System(val platform: Platform, val look: SystemLook) : ShelfEntry
}

@Composable
private fun PlatformShelf(platforms: List<Platform>, onOpenPlatform: (Int) -> Unit, onOpenLibrary: () -> Unit) {
    val entries = remember(platforms) {
        listOf<ShelfEntry>(ShelfEntry.Library) +
            platforms.map { ShelfEntry.System(it, systemLook(it.slug, it.fsSlug, it.displayName)) }
    }
    val totalGames = remember(platforms) { platforms.sumOf { it.romCount } }
    var focusedIndex by remember { mutableIntStateOf(1.coerceAtMost(entries.lastIndex)) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(entries) {
        listState.scrollToItem(focusedIndex)
        runCatching { firstFocus.requestFocus() }
    }

    val focused = entries.getOrNull(focusedIndex)
    val accent by animateColorAsState(
        (focused as? ShelfEntry.System)?.look?.color ?: Neon.Magenta, label = "shelf-accent",
    )

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val cardWidth = (maxWidth * 0.26f).coerceIn(150.dp, 260.dp)
        val sidePadding = (maxWidth - cardWidth) / 2
        Box(
            Modifier.fillMaxSize().background(
                Brush.radialGradient(listOf(accent.copy(alpha = 0.28f), Neon.Night), radius = 1400f),
            ),
        )
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.weight(0.6f))
            when (focused) {
                is ShelfEntry.System -> SystemWordmark(focused.look, focused.platform.displayName, focused.platform.slug)
                else -> SystemWordmark(SystemLook("ALL", Neon.Magenta, com.vincitikus.emulationstore.data.systems.DeviceKind.Other, null), "Library")
            }
            Spacer(Modifier.height(24.dp))
            LazyRow(
                state = listState,
                contentPadding = PaddingValues(horizontal = sidePadding),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                itemsIndexed(entries) { index, entry ->
                    val mod = Modifier
                        .width(cardWidth)
                        .onFocusChanged {
                            if (it.isFocused) {
                                focusedIndex = index
                                scope.launch { listState.animateScrollToItem(index) }
                            }
                        }
                        .then(if (index == focusedIndex) Modifier.focusRequester(firstFocus) else Modifier)
                    when (entry) {
                        ShelfEntry.Library -> ShelfCard(
                            title = "All games", subtitle = "$totalGames games",
                            icon = { SystemIcon(SystemLook("ALL", Neon.Magenta, com.vincitikus.emulationstore.data.systems.DeviceKind.Other, null), "library", cardWidth * 0.55f) },
                            onClick = onOpenLibrary, modifier = mod,
                        )
                        is ShelfEntry.System -> ShelfCard(
                            title = entry.platform.displayName,
                            subtitle = "${entry.platform.romCount} games",
                            icon = { SystemIcon(entry.look, entry.platform.slug, cardWidth * 0.55f) },
                            onClick = { onOpenPlatform(entry.platform.id) },
                            modifier = mod,
                        )
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            when (focused) {
                is ShelfEntry.System -> {
                    val info = focused.look.info
                    Pill("${focused.platform.romCount} games", focused.look.color)
                    if (info != null) Text(
                        "${info.maker} · ${info.year}",
                        color = Neon.TextDim, style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                }
                else -> Pill("$totalGames games on ${platforms.size} systems", Neon.Magenta)
            }
            Spacer(Modifier.weight(1f))
            ControllerHints(
                listOf(Hint("A", "Open"), Hint("Y", "Search"), Hint("X", "Downloads"), Hint("≡", "Settings")),
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}

@Composable
private fun ShelfCard(
    title: String,
    subtitle: String,
    icon: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .neonClickable(RoundedCornerShape(22.dp), zoom = 1.08f, onClick = onClick)
            .background(Neon.Panel.copy(alpha = 0.85f), RoundedCornerShape(22.dp))
            .padding(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        icon()
        Spacer(Modifier.height(12.dp))
        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
        Text(subtitle, color = Neon.TextDim, style = MaterialTheme.typography.labelMedium)
    }
}

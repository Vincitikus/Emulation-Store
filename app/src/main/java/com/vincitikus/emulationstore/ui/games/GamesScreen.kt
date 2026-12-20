package com.vincitikus.emulationstore.ui.games

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vincitikus.emulationstore.ui.Loadable
import com.vincitikus.emulationstore.ui.appViewModel
import com.vincitikus.emulationstore.ui.components.ControllerHints
import com.vincitikus.emulationstore.ui.components.GameCard
import com.vincitikus.emulationstore.ui.components.Hint
import com.vincitikus.emulationstore.ui.components.LoadingState
import com.vincitikus.emulationstore.ui.components.MessageState
import com.vincitikus.emulationstore.ui.components.NeonTopBar
import com.vincitikus.emulationstore.ui.components.PadButton
import com.vincitikus.emulationstore.ui.components.padButton
import com.vincitikus.emulationstore.ui.theme.Neon

@Composable
fun GamesScreen(platformId: Int?, onOpenGame: (Int) -> Unit, onBack: () -> Unit) {
    val vm = appViewModel(key = "games-$platformId") { c, _ -> GamesViewModel(c, platformId) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    var searching by remember { mutableStateOf(false) }
    val searchFocus = remember { FocusRequester() }
    val gridFocus = remember { FocusRequester() }
    val gridState = rememberLazyGridState()

    LaunchedEffect(searching) { if (searching) runCatching { searchFocus.requestFocus() } }
    LaunchedEffect(ui.games is Loadable.Ready) {
        if (ui.games is Loadable.Ready && !searching) runCatching { gridFocus.requestFocus() }
    }

    Box(
        Modifier.fillMaxSize().background(Neon.Night).onPreviewKeyEvent { event ->
            when (event.padButton()) {
                PadButton.L1 -> { vm.cycleFilter(-1); true }
                PadButton.R1 -> { vm.cycleFilter(1); true }
                PadButton.X -> { vm.cycleSort(); true }
                PadButton.Y -> { searching = true; true }
                else -> false
            }
        },
    ) {
        Column(Modifier.fillMaxSize()) {
            val count = (ui.games as? Loadable.Ready)?.value?.size
            NeonTopBar(ui.title, onBack = onBack, subtitle = count?.let { "$it games" }) {
                IconButton(onClick = { searching = !searching; if (!searching) vm.setQuery("") }) {
                    Icon(if (searching) Icons.Filled.Clear else Icons.Filled.Search, "Search")
                }
                IconButton(onClick = { vm.load(refresh = true) }) { Icon(Icons.Filled.Refresh, "Refresh") }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GameFilter.entries.forEach { f ->
                    FilterChip(
                        selected = ui.filter == f,
                        onClick = { vm.setFilter(f) },
                        label = { Text("${f.label}  ${ui.counts[f] ?: 0}") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Neon.Cyan.copy(alpha = 0.2f),
                            selectedLabelColor = Neon.Cyan,
                        ),
                    )
                }
                Box(Modifier.weight(1f))
                TextButton(onClick = vm::cycleSort) {
                    Icon(Icons.AutoMirrored.Filled.Sort, null)
                    Text(" ${ui.sort.label}")
                }
            }
            if (searching) {
                OutlinedTextField(
                    value = ui.query,
                    onValueChange = vm::setQuery,
                    placeholder = { Text("Filter by name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).focusRequester(searchFocus),
                )
            }
            when (val games = ui.games) {
                Loadable.Loading -> LoadingState()
                is Loadable.Failed -> MessageState(games.message, "Try again", { vm.load(refresh = true) })
                is Loadable.Ready ->
                    if (games.value.isEmpty()) MessageState(
                        when {
                            ui.query.isNotBlank() -> "No games match \"${ui.query}\"."
                            ui.filter == GameFilter.Installed -> "No installed games yet."
                            ui.filter == GameFilter.Favorites -> "No favorites yet. Open a game and tap the heart."
                            else -> "No games here."
                        },
                    )
                    else LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Adaptive(150.dp),
                        contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 80.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(games.value, key = { it.rom.id }) { entry ->
                            val first = entry === games.value.first()
                            GameCard(
                                entry, ui.showSystem, onClick = { onOpenGame(entry.rom.id) },
                                modifier = if (first) Modifier.focusRequester(gridFocus) else Modifier,
                            )
                        }
                    }
            }
        }
        ControllerHints(
            listOf(Hint("A", "Open"), Hint("B", "Back"), Hint("Y", "Search"), Hint("X", "Sort"), Hint("L/R", "Filter")),
            modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
        )
    }
}

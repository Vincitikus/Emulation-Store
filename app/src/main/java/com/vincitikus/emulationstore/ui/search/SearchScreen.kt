package com.vincitikus.emulationstore.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.vincitikus.emulationstore.AppContainer
import com.vincitikus.emulationstore.data.download.RomStorage
import com.vincitikus.emulationstore.data.romm.friendlyMessage
import com.vincitikus.emulationstore.ui.Loadable
import com.vincitikus.emulationstore.ui.appViewModel
import com.vincitikus.emulationstore.ui.components.GameCard
import com.vincitikus.emulationstore.ui.components.LoadingState
import com.vincitikus.emulationstore.ui.components.MessageState
import com.vincitikus.emulationstore.ui.components.NeonTopBar
import com.vincitikus.emulationstore.ui.games.GameEntry
import com.vincitikus.emulationstore.ui.theme.Neon
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

@OptIn(FlowPreview::class)
class SearchViewModel(private val container: AppContainer) : ViewModel() {
    val query = MutableStateFlow("")
    private val _results = MutableStateFlow<Loadable<List<GameEntry>>?>(null)
    val results: StateFlow<Loadable<List<GameEntry>>?> = _results.asStateFlow()

    init {
        viewModelScope.launch {
            query.debounce(350).distinctUntilChanged().collect { term ->
                if (term.trim().length < 2) { _results.value = null; return@collect }
                _results.value = Loadable.Loading
                _results.value = runCatching {
                    val settings = container.settings.settings.value
                    container.library.search(term.trim()).map { rom ->
                        GameEntry(rom, container.library.coverUrl(rom), RomStorage.isInstalled(settings, rom), rom.id in settings.favorites, null)
                    }
                }.fold({ Loadable.Ready(it) }, { Loadable.Failed(it.friendlyMessage()) })
            }
        }
    }
}

/** Searches the whole RomM library on the server. */
@Composable
fun SearchScreen(onOpenGame: (Int) -> Unit, onBack: () -> Unit) {
    val vm = appViewModel { c, _ -> SearchViewModel(c) }
    val query by vm.query.collectAsStateWithLifecycle()
    val results by vm.results.collectAsStateWithLifecycle()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    Column(Modifier.fillMaxSize().background(Neon.Night)) {
        NeonTopBar("Search", onBack = onBack)
        OutlinedTextField(
            value = query,
            onValueChange = { vm.query.value = it },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            placeholder = { Text("Search every system") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            modifier = Modifier.fillMaxWidth().padding(16.dp).focusRequester(focus),
        )
        when (val r = results) {
            null -> MessageState("Type at least two letters.")
            Loadable.Loading -> LoadingState()
            is Loadable.Failed -> MessageState(r.message)
            is Loadable.Ready ->
                if (r.value.isEmpty()) MessageState("No games found for \"$query\".")
                else LazyVerticalGrid(
                    columns = GridCells.Adaptive(150.dp),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items(r.value, key = { it.rom.id }) { GameCard(it, showSystem = true, onClick = { onOpenGame(it.rom.id) }) }
                }
        }
    }
}

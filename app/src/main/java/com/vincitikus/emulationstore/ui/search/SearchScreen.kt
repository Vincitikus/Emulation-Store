package com.vincitikus.emulationstore.ui.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.vincitikus.emulationstore.R
import com.vincitikus.emulationstore.data.systems.FileNameTags
import com.vincitikus.emulationstore.ui.LocalContainer
import com.vincitikus.emulationstore.ui.components.ControllerHints
import com.vincitikus.emulationstore.ui.components.GameCard
import com.vincitikus.emulationstore.ui.components.Hint
import com.vincitikus.emulationstore.ui.components.MessageState
import com.vincitikus.emulationstore.ui.components.NeonTopBar
import com.vincitikus.emulationstore.ui.components.PadButton
import com.vincitikus.emulationstore.ui.components.PadHandler
import com.vincitikus.emulationstore.ui.library.sourceBadge
import com.vincitikus.emulationstore.ui.str

/** Searches every system and source at once. Works offline, from the library cache. */
@Composable
fun SearchScreen(onBack: () -> Unit, onOpenGame: (String) -> Unit) {
    val container = LocalContainer.current
    val library by container.library.library.collectAsState()
    val badges by container.badges.collectAsState()
    val settings by container.settings.settings.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    PadHandler { if (it == PadButton.Y) runCatching { focus.requestFocus() } }

    val words = remember(query) { FileNameTags.searchKey(query).split(' ').filter { it.isNotBlank() } }
    val results = remember(words, library) {
        if (words.isEmpty()) emptyList()
        else library?.games.orEmpty().asSequence().filter { game -> words.all { it in game.sortKey } }.take(300).toList()
    }
    val names = remember(settings.sources) { settings.sources.associate { it.id to it.name } }

    Column(Modifier.fillMaxSize()) {
        NeonTopBar(title = str(R.string.search), onBack = onBack)
        OutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true,
            placeholder = { Text(str(R.string.search_hint)) },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, str(R.string.action_clear)) } },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).focusRequester(focus),
        )
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                words.isEmpty() -> MessageState(str(R.string.search_prompt))
                results.isEmpty() -> MessageState(str(R.string.search_none, query.trim()))
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(140.dp),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 70.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(results, key = { it.key }) { game ->
                        GameCard(
                            game, badges, showSystem = true, onClick = { onOpenGame(game.key) },
                            sourceBadge = if (settings.enabledSources.size > 1) sourceBadge(game.sourceIds, names) else null,
                        )
                    }
                }
            }
            ControllerHints(
                listOf(Hint(PadButton.A, str(R.string.hint_open)), Hint(PadButton.Y, str(R.string.search)), Hint(PadButton.B, str(R.string.action_back))),
                Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp),
            )
        }
    }
}

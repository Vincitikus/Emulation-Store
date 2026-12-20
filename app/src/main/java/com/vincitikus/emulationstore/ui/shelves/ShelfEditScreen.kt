package com.vincitikus.emulationstore.ui.shelves

import com.vincitikus.emulationstore.ui.components.PopupFocus
import com.vincitikus.emulationstore.ui.components.NeonPopup
import com.vincitikus.emulationstore.ui.components.PopupChoice
import com.vincitikus.emulationstore.ui.components.PadButton
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vincitikus.emulationstore.R
import com.vincitikus.emulationstore.data.db.ShelfRule
import com.vincitikus.emulationstore.data.db.ShelfSort
import com.vincitikus.emulationstore.data.library.Library
import com.vincitikus.emulationstore.data.library.Shelf
import com.vincitikus.emulationstore.data.systems.SystemCatalog
import com.vincitikus.emulationstore.ui.LocalContainer
import com.vincitikus.emulationstore.ui.components.ChoiceDialog
import com.vincitikus.emulationstore.ui.components.ConfirmDialog
import com.vincitikus.emulationstore.ui.components.MessageState
import com.vincitikus.emulationstore.ui.components.NeonTopBar
import com.vincitikus.emulationstore.ui.components.Pill
import com.vincitikus.emulationstore.ui.components.SectionTitle
import com.vincitikus.emulationstore.ui.components.SettingRow
import com.vincitikus.emulationstore.ui.components.TextInputDialog
import com.vincitikus.emulationstore.ui.components.systemLook
import com.vincitikus.emulationstore.ui.library.TabChip
import com.vincitikus.emulationstore.ui.str
import com.vincitikus.emulationstore.ui.theme.Neon
import kotlinx.coroutines.launch

@Composable
private fun shelfSortLabel(sort: ShelfSort): String = str(
    when (sort) {
        ShelfSort.Alphabetical -> R.string.shelf_sort_alpha
        ShelfSort.BySystem -> R.string.shelf_sort_system
        ShelfSort.Manual -> R.string.shelf_sort_manual
    },
)

@Composable
private fun ruleLabel(rule: ShelfRule): String {
    val systems = rule.systems.joinToString(", ") { SystemCatalog.get(it)?.short ?: it }
    return when {
        rule.text.isNotBlank() && systems.isNotEmpty() -> str(R.string.shelf_rule_text_on, rule.text, systems)
        rule.text.isNotBlank() -> str(R.string.shelf_rule_text, rule.text)
        else -> str(R.string.shelf_rule_systems, systems)
    }
}

/** Edits one shelf: its name, order, rules that fill it automatically, and its games. */
@Composable
fun ShelfEditScreen(shelfId: String, onBack: () -> Unit) {
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    val shelves by container.shelves.shelves.collectAsState()
    val library by container.library.library.collectAsState()
    val shelf = shelves.firstOrNull { it.id == shelfId }
    var dialog by remember { mutableStateOf<String?>(null) }
    var editingRule by remember { mutableStateOf<Int?>(null) }

    if (shelf == null) {
        Column(Modifier.fillMaxSize()) {
            NeonTopBar(title = str(R.string.shelf_edit), onBack = onBack)
            MessageState(str(R.string.empty_shelf), str(R.string.action_back), onBack)
        }
        return
    }
    fun save(next: Shelf) {
        scope.launch { container.shelves.save(next) }
    }
    /** Swaps this shelf's place with its neighbour in the tab row. */
    fun moveShelf(delta: Int) {
        val index = shelves.indexOfFirst { it.id == shelf.id }
        val other = shelves.getOrNull(index + delta) ?: return
        scope.launch {
            val ordered = shelves.toMutableList().also { it[index] = other; it[index + delta] = shelf }
            ordered.forEachIndexed { position, item -> if (item.position != position) container.shelves.save(item.copy(position = position)) }
        }
    }
    val games = remember(shelf, library) { shelf.resolve(library ?: Library.Empty) }

    Column(Modifier.fillMaxSize()) {
        NeonTopBar(
            title = shelf.name, subtitle = pluralStringResource(R.plurals.games_count, games.size, games.size), onBack = onBack,
            actions = {
                IconButton(onClick = { moveShelf(-1) }) { Icon(Icons.Filled.ChevronLeft, str(R.string.shelf_move_left)) }
                IconButton(onClick = { moveShelf(1) }) { Icon(Icons.Filled.ChevronRight, str(R.string.shelf_move_right)) }
                IconButton(onClick = { dialog = "delete" }) { Icon(Icons.Filled.Delete, str(R.string.action_delete), tint = Neon.Error) }
            },
        )
        LazyColumn(
            contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            item { SettingRow(Icons.Filled.Edit, str(R.string.shelf_name), shelf.name) { dialog = "name" } }
            item { SettingRow(Icons.AutoMirrored.Filled.Sort, str(R.string.sort), shelfSortLabel(shelf.sort)) { dialog = "sort" } }
            item {
                SectionTitle(str(R.string.shelf_rules))
                Text(str(R.string.shelf_rules_hint), color = Neon.TextDim, style = MaterialTheme.typography.bodySmall)
            }
            items(shelf.rules.size) { index ->
                SettingRow(
                    Icons.Filled.FilterAlt, ruleLabel(shelf.rules[index]), tint = Neon.Magenta,
                    trailing = {
                        IconButton(onClick = { save(shelf.copy(rules = shelf.rules.filterIndexed { i, _ -> i != index })) }) {
                            Icon(Icons.Filled.Close, str(R.string.action_remove))
                        }
                    },
                ) { editingRule = index }
            }
            item { SettingRow(Icons.Filled.Add, str(R.string.shelf_add_rule)) { editingRule = -1 } }
            item {
                SectionTitle(str(R.string.shelf_games))
                if (games.isEmpty()) Text(str(R.string.shelf_games_hint), color = Neon.TextDim, style = MaterialTheme.typography.bodySmall)
            }
            items(games, key = { it.key }) { game ->
                val manual = game.key in shelf.manual
                Row(
                    Modifier.fillMaxWidth().background(Neon.Panel, RoundedCornerShape(12.dp)).padding(start = 14.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Pill(systemLook(game.system, game.systemName).short, systemLook(game.system, game.systemName).color)
                    Text(game.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 12.dp))
                    if (shelf.sort == ShelfSort.Manual && manual) {
                        IconButton(onClick = { scope.launch { container.shelves.move(shelf.id, game.key, -1) } }) { Icon(Icons.Filled.ArrowUpward, str(R.string.move_up)) }
                        IconButton(onClick = { scope.launch { container.shelves.move(shelf.id, game.key, 1) } }) { Icon(Icons.Filled.ArrowDownward, str(R.string.move_down)) }
                    }
                    IconButton(onClick = { library?.let { lib -> scope.launch { container.shelves.toggle(shelf.id, game.key, lib) } } }) {
                        Icon(Icons.Filled.Close, str(R.string.action_remove))
                    }
                }
            }
        }
    }

    when (dialog) {
        "name" -> TextInputDialog(str(R.string.shelf_name), shelf.name, str(R.string.shelf_name), { name ->
            dialog = null
            if (name.isNotBlank()) save(shelf.copy(name = name))
        }, { dialog = null })
        "sort" -> ChoiceDialog(str(R.string.sort), ShelfSort.entries.map { it to shelfSortLabel(it) }, shelf.sort, { dialog = null; save(shelf.copy(sort = it)) }, { dialog = null })
        "delete" -> ConfirmDialog(
            str(R.string.shelf_delete_title), str(R.string.shelf_delete_text, shelf.name), str(R.string.action_delete),
            onConfirm = { dialog = null; scope.launch { container.shelves.delete(shelf.id) }; onBack() }, onDismiss = { dialog = null }, destructive = true,
        )
    }
    editingRule?.let { index ->
        RuleDialog(
            initial = shelf.rules.getOrNull(index) ?: ShelfRule(),
            systems = (library ?: Library.Empty).systems.map { it.slug to it.name },
            onSave = { rule ->
                editingRule = null
                if (rule.text.isBlank() && rule.systems.isEmpty()) return@RuleDialog
                save(shelf.copy(rules = if (index in shelf.rules.indices) shelf.rules.toMutableList().also { it[index] = rule } else shelf.rules + rule))
            },
            onDismiss = { editingRule = null },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RuleDialog(initial: ShelfRule, systems: List<Pair<String, String>>, onSave: (ShelfRule) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(initial.text) }
    var picked by remember { mutableStateOf(initial.systems.toSet()) }
    val focus = remember { FocusRequester() }
    fun save() = onSave(ShelfRule(text.trim(), picked.toList()))
    NeonPopup(
        str(R.string.shelf_add_rule), onDismiss,
        confirm = PopupChoice(PadButton.Start, str(R.string.action_save)) { save() },
        backLabel = str(R.string.action_cancel), maxWidth = 580.dp,
    ) {
        PopupFocus(focus)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                text, { text = it }, singleLine = true, label = { Text(str(R.string.shelf_rule_title_contains)) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { save() }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
            Text(str(R.string.shelf_rule_consoles), color = Neon.TextDim, style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                systems.forEach { (slug, name) ->
                    TabChip(name, slug in picked) { picked = if (slug in picked) picked - slug else picked + slug }
                }
            }
        }
    }
}

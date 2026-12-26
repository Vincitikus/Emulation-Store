package com.vincitikus.emulationstore.ui.settings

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.SettingsBackupRestore
import androidx.compose.material.icons.filled.Unarchive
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
import androidx.compose.material.icons.filled.SportsEsports
import com.vincitikus.emulationstore.data.emulators.EmulatorCatalog
import androidx.compose.ui.platform.LocalContext
import java.io.File
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.size
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.vector.ImageVector
import com.vincitikus.emulationstore.data.bios.BiosStorage
import com.vincitikus.emulationstore.data.extras.ExtraStorage
import androidx.compose.material.icons.filled.Extension
import com.vincitikus.emulationstore.data.download.RomStorage
import com.vincitikus.emulationstore.data.library.Library
import com.vincitikus.emulationstore.data.library.LibrarySystem
import com.vincitikus.emulationstore.data.settings.StorageAccess
import com.vincitikus.emulationstore.data.systems.SystemCatalog
import com.vincitikus.emulationstore.ui.LocalContainer
import com.vincitikus.emulationstore.ui.components.NeonTopBar
import com.vincitikus.emulationstore.ui.components.Pill
import com.vincitikus.emulationstore.ui.components.SettingRow
import com.vincitikus.emulationstore.ui.components.SwitchRow
import com.vincitikus.emulationstore.ui.components.SystemIcon
import com.vincitikus.emulationstore.ui.components.neonClickable
import com.vincitikus.emulationstore.ui.components.systemLook
import com.vincitikus.emulationstore.ui.str
import com.vincitikus.emulationstore.ui.theme.Neon
import kotlinx.coroutines.launch

/** Per-console choices: which folders its games and BIOS files go in, and whether zips are unpacked. */
@Composable
fun ConsolesScreen(onBack: () -> Unit) {
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    val settings by container.settings.settings.collectAsState()
    val library by container.library.library.collectAsState()
    var editing by remember { mutableStateOf<LibrarySystem?>(null) }

    // Consoles with games first, then every other console the app knows.
    val systems = remember(library) {
        val have = (library ?: Library.Empty).systems
        val slugs = have.map { it.slug }.toSet()
        have + SystemCatalog.systems.filter { it.slug !in slugs }.sortedBy { it.name }.map { LibrarySystem(it.slug, it.name, 0, it) }
    }

    Column(Modifier.fillMaxSize()) {
        NeonTopBar(title = str(R.string.consoles), subtitle = str(R.string.consoles_subtitle), onBack = onBack)
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
            items(systems, key = { it.slug }) { system ->
                val shape = RoundedCornerShape(14.dp)
                val options = settings.options(system.slug)
                Row(
                    Modifier.fillMaxWidth().neonClickable(shape, zoom = 1.01f) { editing = system }.background(Neon.Panel, shape).padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SystemIcon(systemLook(system.slug, system.name), system.slug, 44.dp)
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text(system.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            RomStorage.systemDir(settings, system.slug).path + " · " + pluralStringResource(R.plurals.games_count, system.count, system.count),
                            color = Neon.TextDim, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (container.downloads.unpacks(system.slug, "game.zip")) Pill(str(R.string.console_auto_extract_short), Neon.Magenta)
                }
            }
        }
    }

    editing?.let { system ->
        val options = settings.options(system.slug)
        var folder by remember(system.slug) { mutableStateOf(RomStorage.folderName(settings, system.slug)) }
        var extract by remember(system.slug) { mutableStateOf(container.downloads.unpacks(system.slug, "game.zip")) }
        var biosFolder by remember(system.slug) { mutableStateOf(options.biosFolder) }
        var gamesFolder by remember(system.slug) { mutableStateOf(options.gamesFolder) }
        var extrasFolder by remember(system.slug) { mutableStateOf(options.extrasFolder) }
        val context = LocalContext.current
        val emulators = remember(system.slug) { EmulatorCatalog.installed(context, system.slug) }
        var emulator by remember(system.slug) { mutableStateOf(settings.prefs.emulators[system.slug]) }
        val extrasPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            uri?.let(StorageAccess::treeUriToFile)?.let { extrasFolder = it.absolutePath }
        }
        val gamesPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            uri?.let(StorageAccess::treeUriToFile)?.let { gamesFolder = it.absolutePath }
        }
        val biosPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            uri?.let(StorageAccess::treeUriToFile)?.let { biosFolder = it.absolutePath }
        }
        val defaultBiosFolder = BiosStorage.defaultDir(settings, system.slug).path
        val focus = remember { FocusRequester() }
        fun save() {
            val name = folder.trim().trim('/')
            scope.launch {
                // Unpacking is left open while it is what the app would do anyway, so a newly installed emulator can still change it.
                val unpack = extract.takeIf { on -> on != container.downloads.advice(system.slug, "game.zip").unpack }
                container.settings.setSystemOptions(system.slug) {
                    it.copy(folder = name.ifEmpty { null }, autoExtract = unpack, biosFolder = biosFolder, gamesFolder = gamesFolder, extrasFolder = extrasFolder)
                }
                container.settings.updatePrefs { prefs -> prefs.copy(emulators = emulator?.let { prefs.emulators + (system.slug to it) } ?: (prefs.emulators - system.slug)) }
            }
            editing = null
        }
        NeonPopup(
            system.name, onDismiss = { editing = null },
            confirm = PopupChoice(PadButton.Start, str(R.string.action_save)) { save() },
            backLabel = str(R.string.action_cancel), maxWidth = 580.dp,
        ) {
            PopupFocus(focus, system.slug)
            Column(Modifier.verticalScroll(rememberScrollState()).padding(4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    folder, { folder = it }, singleLine = true, label = { Text(str(R.string.console_folder)) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { save() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
                // Shown where the folder would be with the games folder as it is picked in this popup.
                val extrasDefault = ExtraStorage.defaultDir(settings.copy(prefs = settings.prefs.copy(systems = settings.prefs.systems + (system.slug to options.copy(gamesFolder = gamesFolder)))), system.slug).path
                FolderRow(Icons.Filled.FolderOpen, str(R.string.console_games_folder), gamesFolder, File(settings.romRoot, RomStorage.safeName(folder.trim().ifEmpty { system.slug })).path, str(R.string.console_games_default), { runCatching { gamesPicker.launch(null) } }) { gamesFolder = null }
                FolderRow(Icons.Filled.Memory, str(R.string.bios_folder), biosFolder, defaultBiosFolder, str(R.string.console_bios_default), { runCatching { biosPicker.launch(null) } }) { biosFolder = null }
                FolderRow(Icons.Filled.Extension, str(R.string.console_extras_folder), extrasFolder, extrasDefault, str(R.string.console_extras_default), { runCatching { extrasPicker.launch(null) } }) { extrasFolder = null }
                if (emulators.isNotEmpty()) FolderRow(
                    Icons.Filled.SportsEsports, str(R.string.console_emulator), emulators.firstOrNull { it.emulator.id == emulator }?.emulator?.name,
                    str(R.string.emulator_ask), str(R.string.emulator_ask),
                    // Each press moves on to the next installed emulator.
                    { emulator = emulators[(emulators.indexOfFirst { it.emulator.id == emulator } + 1) % emulators.size].emulator.id },
                ) { emulator = null }
                SwitchRow(Icons.Filled.Unarchive, str(R.string.console_auto_extract), str(R.string.console_auto_extract_detail), extract) { extract = it }
            }
        }
    }
}

/**
 * One of a console's folders on a single line: what it is for and where it is. A press picks
 * another folder; once one is picked, a second line below puts it back where it was.
 */
@Composable
private fun FolderRow(icon: ImageVector, title: String, picked: String?, default: String, backLabel: String, onPick: () -> Unit, onBack: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier.fillMaxWidth().neonClickable(shape, zoom = 1.01f, onClick = onPick).background(Neon.Panel, shape).padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = Neon.Cyan, modifier = Modifier.size(18.dp))
        Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 12.dp, end = 12.dp))
        Text(
            picked ?: default, color = if (picked != null) Neon.Cyan else Neon.TextDim, style = MaterialTheme.typography.bodySmall,
            maxLines = 1, overflow = TextOverflow.StartEllipsis, textAlign = TextAlign.End, modifier = Modifier.weight(1f),
        )
    }
    if (picked != null) Row(
        Modifier.fillMaxWidth().neonClickable(shape, zoom = 1.01f, onClick = onBack).padding(horizontal = 14.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.SettingsBackupRestore, null, tint = Neon.TextDim, modifier = Modifier.size(16.dp))
        Text(backLabel, color = Neon.TextDim, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 12.dp))
    }
}

package com.vincitikus.emulationstore.ui.settings

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Warning
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.vincitikus.emulationstore.R
import com.vincitikus.emulationstore.data.settings.StorageAccess
import com.vincitikus.emulationstore.ui.LocalContainer
import com.vincitikus.emulationstore.ui.components.SettingRow
import com.vincitikus.emulationstore.ui.str
import com.vincitikus.emulationstore.ui.theme.Neon
import com.vincitikus.emulationstore.data.systems.SystemCatalog
import kotlinx.coroutines.launch

/** Whether the app may read and write shared storage, and how to ask for it. */
class FileAccess(val granted: Boolean, val request: () -> Unit)

/** Tracks the all-files permission, re-checking whenever the screen comes back to the front. */
@Composable
fun rememberFileAccess(): FileAccess {
    val container = LocalContainer.current
    val context = LocalContext.current
    var granted by remember { mutableStateOf(StorageAccess.granted(context)) }
    LifecycleResumeEffect(Unit) {
        granted = StorageAccess.granted(context)
        if (granted) container.installed.refresh()
        onPauseOrDispose { }
    }
    val settingsScreen = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        granted = StorageAccess.granted(context)
    }
    val legacyPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    return FileAccess(granted) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) runCatching { settingsScreen.launch(StorageAccess.settingsIntent(context)) }
        else runCatching { legacyPermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) }
    }
}

/** The "Change" button drawn at the end of a folder card. Pressing anywhere on the card does the same. */
@Composable
private fun ChangeLabel() {
    Text(
        str(R.string.action_change), color = Neon.Night, style = MaterialTheme.typography.labelLarge,
        modifier = Modifier.background(Neon.Cyan, RoundedCornerShape(50)).padding(horizontal = 18.dp, vertical = 8.dp),
    )
}

/** Shows the ROM folder and opens a folder picker to change it. */
@Composable
fun RomFolderRow() {
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    val settings by container.settings.settings.collectAsState()
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(StorageAccess::treeUriToFile)?.let { file ->
            scope.launch { container.settings.updatePrefs { it.copy(romRoot = file.absolutePath) } }
        }
    }
    SettingRow(Icons.Filled.FolderOpen, str(R.string.rom_folder), settings.romRoot.path, trailing = { ChangeLabel() }) {
        runCatching { folderPicker.launch(null) }
    }
    // A folder named like a console is most likely one level too deep: games would land in a folder inside it.
    SystemCatalog.find(settings.romRoot.name)?.let { console ->
        Text(
            str(R.string.rom_folder_is_console, console.name), color = Neon.Error, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp),
        )
    }
}

/** Shows the BIOS folder and opens a folder picker to change it. */
@Composable
fun BiosFolderRow() {
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    val settings by container.settings.settings.collectAsState()
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(StorageAccess::treeUriToFile)?.let { file ->
            scope.launch { container.settings.updatePrefs { it.copy(biosRoot = file.absolutePath) } }
        }
    }
    SettingRow(Icons.Filled.Memory, str(R.string.bios_folder), settings.biosRoot.path, trailing = { ChangeLabel() }) {
        runCatching { folderPicker.launch(null) }
    }
}

/** The ROM and BIOS folder choices and the all-files permission, as shown in Settings. */
@Composable
fun StorageRows() {
    val access = rememberFileAccess()
    RomFolderRow()
    BiosFolderRow()
    if (access.granted) SettingRow(Icons.Filled.CheckCircle, str(R.string.storage_granted), str(R.string.storage_granted_detail), tint = Neon.Success)
    else SettingRow(Icons.Filled.Warning, str(R.string.storage_needed), str(R.string.storage_needed_detail), tint = Neon.Error, onClick = access.request)
}

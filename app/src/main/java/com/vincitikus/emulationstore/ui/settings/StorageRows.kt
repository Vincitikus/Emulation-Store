package com.vincitikus.emulationstore.ui.settings

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Warning
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.vincitikus.emulationstore.R
import com.vincitikus.emulationstore.data.settings.StorageAccess
import com.vincitikus.emulationstore.ui.LocalContainer
import com.vincitikus.emulationstore.ui.components.SettingRow
import com.vincitikus.emulationstore.ui.str
import com.vincitikus.emulationstore.ui.theme.Neon
import kotlinx.coroutines.launch

/** The ROM folder choice and the all-files permission, shown on first run and in Settings. */
@Composable
fun StorageRows() {
    val container = LocalContainer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by container.settings.settings.collectAsState()
    var granted by remember { mutableStateOf(StorageAccess.granted(context)) }
    LifecycleResumeEffect(Unit) {
        granted = StorageAccess.granted(context)
        if (granted) container.installed.refresh()
        onPauseOrDispose { }
    }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(StorageAccess::treeUriToFile)?.let { file ->
            scope.launch { container.settings.updatePrefs { it.copy(romRoot = file.absolutePath) } }
        }
    }
    val settingsScreen = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        granted = StorageAccess.granted(context)
    }
    val legacyPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }

    SettingRow(Icons.Filled.FolderOpen, str(R.string.rom_folder), settings.romRoot.path) { runCatching { folderPicker.launch(null) } }
    if (granted) SettingRow(Icons.Filled.CheckCircle, str(R.string.storage_granted), str(R.string.storage_granted_detail), tint = Neon.Success)
    else SettingRow(Icons.Filled.Warning, str(R.string.storage_needed), str(R.string.storage_needed_detail), tint = Neon.Error) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) runCatching { settingsScreen.launch(StorageAccess.settingsIntent(context)) }
        else legacyPermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }
}

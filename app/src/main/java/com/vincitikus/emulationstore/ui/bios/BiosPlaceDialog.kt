package com.vincitikus.emulationstore.ui.bios

import android.content.Intent
import android.net.Uri
import android.os.Environment
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.vincitikus.emulationstore.R
import com.vincitikus.emulationstore.data.bios.BiosStorage
import com.vincitikus.emulationstore.data.emulators.DocumentTree
import com.vincitikus.emulationstore.data.emulators.EmulatorBios
import com.vincitikus.emulationstore.data.util.AppLog
import com.vincitikus.emulationstore.ui.LocalContainer
import com.vincitikus.emulationstore.ui.components.NeonPopup
import com.vincitikus.emulationstore.ui.components.PadButton
import com.vincitikus.emulationstore.ui.components.PopupChoice
import com.vincitikus.emulationstore.ui.components.PopupFocus
import com.vincitikus.emulationstore.ui.components.PopupOption
import com.vincitikus.emulationstore.ui.str
import com.vincitikus.emulationstore.ui.theme.Neon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Hands a console's BIOS files to its emulators: one press copies them into RetroArch, or into a
 * Switch or Wii U emulator's own folder once the user has opened that folder for the app. For
 * emulators the app cannot write to, a line says what to do inside the emulator.
 */
@Composable
fun BiosPlaceDialog(system: String, shared: File = Environment.getExternalStorageDirectory(), onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by LocalContainer.current.settings.settings.collectAsState()
    val dir = BiosStorage.systemDir(settings, system)
    val retroArch = remember(system) { EmulatorBios.retroArchFolder(system) != null && EmulatorBios.hasRetroArch(context, shared) }
    val folders = remember(system) { EmulatorBios.folders(context, system) }
    val hints = EmulatorBios.hints(system)
    var note by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var asked by remember { mutableStateOf<EmulatorBios.Folder?>(null) }
    val focus = remember { FocusRequester() }

    val done = context.getString(R.string.bios_place_done)
    val upToDate = context.getString(R.string.bios_place_up_to_date)
    val none = str(R.string.bios_place_none)
    val failed = str(R.string.bios_place_failed)
    val wrongFolder = str(R.string.bios_place_wrong_folder)

    fun copy(name: String, work: () -> Int) {
        scope.launch {
            note = runCatching {
                withContext(Dispatchers.IO) { if (EmulatorBios.files(dir).isEmpty()) null else work() }
            }.onFailure { AppLog.warn("Bios", "BIOS files could not be put in place for $name", it) }.fold(
                { count ->
                    AppLog.info("Bios", "Put in place for $name: ${count ?: "nothing to copy"}")
                    when (count) {
                        null -> none to true
                        0 -> upToDate.format(name) to false
                        else -> done.format(count, name) to false
                    }
                },
                { failed to true },
            )
        }
    }
    fun copyInto(folder: EmulatorBios.Folder, tree: Uri) =
        copy(folder.label) { EmulatorBios.copyToFolder(system, dir, DocumentTree(context.contentResolver, tree)) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        val folder = asked
        asked = null
        when {
            tree == null || folder == null -> Unit
            tree.authority != folder.authority -> note = wrongFolder to true
            else -> {
                runCatching {
                    context.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                }
                copyInto(folder, tree)
            }
        }
    }
    /** The folder the user opened for the app earlier, when the permission is still there. */
    fun opened(folder: EmulatorBios.Folder): Uri? =
        context.contentResolver.persistedUriPermissions.firstOrNull { it.isWritePermission && it.uri.authority == folder.authority }?.uri

    val rows = buildList<Pair<String, () -> Unit>> {
        if (retroArch) add(str(R.string.bios_place_copy, "RetroArch") to { copy("RetroArch") { EmulatorBios.copyToRetroArch(system, dir, shared) } })
        folders.forEach { folder ->
            val known = opened(folder)
            if (known != null) add(str(R.string.bios_place_copy, folder.label) to { copyInto(folder, known) })
            else add(str(R.string.bios_place_confirm_folder, folder.label) to { asked = folder; note = null; runCatching { picker.launch(folder.start) }; Unit })
        }
    }

    NeonPopup(
        str(R.string.bios_place), onDismiss,
        confirm = if (rows.isEmpty()) null else PopupChoice(PadButton.A, str(R.string.extras_install)),
        text = str(R.string.bios_place_explained),
        maxWidth = 600.dp,
    ) {
        if (rows.isNotEmpty()) PopupFocus(focus, rows.size)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            rows.forEachIndexed { index, (label, action) ->
                PopupOption(label, false, if (index == 0) Modifier.focusRequester(focus) else Modifier, action)
            }
            hints.forEach { hint ->
                val line = when (hint.advice) {
                    EmulatorBios.Advice.PickOurFolder -> R.string.bios_place_pick_ours
                    EmulatorBios.Advice.ImportInside -> R.string.bios_place_import
                }
                Text(str(line, hint.emulator, dir.path), color = Neon.TextDim, style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp))
            }
            note?.let { (text, bad) ->
                Text(text, color = if (bad) Neon.Error else Neon.Success, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
            }
        }
    }
}

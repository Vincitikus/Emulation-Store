package com.vincitikus.emulationstore.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vincitikus.emulationstore.R
import com.vincitikus.emulationstore.data.model.Source
import com.vincitikus.emulationstore.data.model.SourceType
import com.vincitikus.emulationstore.data.romm.friendlyMessage
import com.vincitikus.emulationstore.data.settings.ControllerStyle
import com.vincitikus.emulationstore.ui.LocalContainer
import com.vincitikus.emulationstore.ui.components.ConfirmBackLegend
import com.vincitikus.emulationstore.ui.components.SettingRow
import com.vincitikus.emulationstore.ui.components.neonClickable
import com.vincitikus.emulationstore.ui.library.TabChip
import com.vincitikus.emulationstore.ui.settings.BiosFolderRow
import com.vincitikus.emulationstore.ui.settings.RomFolderRow
import com.vincitikus.emulationstore.ui.settings.controllerStyleLabel
import com.vincitikus.emulationstore.ui.settings.rememberFileAccess
import com.vincitikus.emulationstore.ui.sources.SourceTypeRows
import com.vincitikus.emulationstore.ui.str
import com.vincitikus.emulationstore.ui.theme.Neon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/** Number of pages in the first-run wizard. */
const val OnboardingPages = 5

/**
 * First run, one page per step: file access, controller buttons, the ROM folder, the BIOS folder,
 * and where games come from. [startPage] is zero-based.
 */
@Composable
fun OnboardingScreen(onAddSource: (SourceType, scan: Boolean) -> Unit, onDone: () -> Unit, startPage: Int = 0) {
    val container = LocalContainer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var page by rememberSaveable { mutableIntStateOf(startPage.coerceIn(0, OnboardingPages - 1)) }
    var error by remember { mutableStateOf<String?>(null) }
    val thisDevice = str(R.string.source_this_device)
    val last = page == OnboardingPages - 1

    /** Ends setup. With no source yet (or when asked), the ROM folder itself becomes one. */
    fun finish(addLocal: Boolean) {
        scope.launch {
            if (addLocal || container.settings.current.sources.isEmpty()) {
                container.settings.saveSource(Source(UUID.randomUUID().toString(), thisDevice, SourceType.Local, path = container.settings.current.romRoot.path))
            }
            container.settings.updatePrefs { it.copy(onboarded = true) }
            container.sync.start()
            onDone()
        }
    }

    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            runCatching {
                val json = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() } }
                container.backup.import(json)
            }.onSuccess {
                container.sync.start()
                onDone()
            }.onFailure { error = context.getString(R.string.import_failed, it.friendlyMessage(context)) }
        }
    }

    // B (and the system back gesture) returns to the previous page; on the first page it is left alone.
    BackHandler(enabled = page > 0) { page-- }

    val nextFocus = remember { FocusRequester() }
    LaunchedEffect(page) { runCatching { nextFocus.requestFocus() } }

    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 680.dp).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Image(painterResource(R.drawable.app_logo), null, Modifier.size(if (page == 0) 56.dp else 36.dp).clip(RoundedCornerShape(12.dp)))
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    Text(str(R.string.welcome_title), style = if (page == 0) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium)
                    if (page == 0) Text(str(R.string.welcome_text), color = Neon.TextDim, style = MaterialTheme.typography.bodyMedium)
                }
                StepIndicator(page)
            }

            val title = when (page) {
                0 -> R.string.setup_file_access
                1 -> R.string.controller_buttons
                2 -> R.string.setup_games_saved
                3 -> R.string.setup_bios_saved
                else -> R.string.setup_sources
            }
            Text(
                "${page + 1}. ${str(title)}", color = Neon.Magenta, fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 18.dp, bottom = 10.dp),
            )

            key(page) {
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (page) {
                        0 -> FileAccessPage()
                        1 -> ControllerPage()
                        2 -> {
                            Text(str(R.string.setup_games_saved_text), color = Neon.TextDim, style = MaterialTheme.typography.bodyMedium)
                            RomFolderRow()
                        }
                        3 -> BiosPage()
                        else -> {
                            SourceTypeRows(onAddSource)
                            SettingRow(Icons.Filled.PhoneAndroid, str(R.string.add_local_only), str(R.string.add_local_only_detail)) { finish(addLocal = true) }
                            SettingRow(Icons.Filled.FileOpen, str(R.string.import_config), str(R.string.import_config_detail)) {
                                runCatching { importPicker.launch(arrayOf("application/json", "text/*", "application/octet-stream")) }
                            }
                            error?.let { Text(it, color = Neon.Error, modifier = Modifier.padding(top = 8.dp)) }
                        }
                    }
                    Spacer(Modifier.size(4.dp))
                }
            }

            Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                if (page > 0) WizardButton(str(R.string.action_back), primary = false) { page-- }
                Spacer(Modifier.weight(1f))
                WizardButton(str(if (last) R.string.action_complete else R.string.action_next), primary = true, modifier = Modifier.focusRequester(nextFocus)) {
                    if (last) finish(addLocal = false) else page++
                }
            }
        }
    }
}

/** Dots for every step and "2 / 5" beside them. */
@Composable
private fun StepIndicator(page: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(OnboardingPages) { index ->
            Box(Modifier.size(if (index == page) 10.dp else 8.dp).background(if (index <= page) Neon.Cyan else Neon.PanelHigh, CircleShape))
        }
        Text("${page + 1} / $OnboardingPages", color = Neon.TextDim, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 6.dp))
    }
}

@Composable
private fun WizardButton(label: String, primary: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier
            .neonClickable(shape, onClick = onClick)
            .background(if (primary) Neon.Cyan else Neon.PanelHigh, shape)
            .padding(horizontal = 30.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (primary) Neon.Night else Neon.Text, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall, maxLines = 1)
    }
}

/** Why file access is needed, and one big button to allow it. */
@Composable
private fun FileAccessPage() {
    val access = rememberFileAccess()
    val shape = RoundedCornerShape(14.dp)
    Column(Modifier.fillMaxWidth().background(Neon.Panel, RoundedCornerShape(18.dp)).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(str(R.string.setup_file_access_text), style = MaterialTheme.typography.bodyLarge)
        if (access.granted) {
            Row(
                Modifier.fillMaxWidth().background(Neon.Success.copy(alpha = 0.12f), shape).border(1.dp, Neon.Success.copy(alpha = 0.6f), shape).padding(vertical = 16.dp),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.CheckCircle, null, tint = Neon.Success)
                Text(str(R.string.setup_access_allowed), color = Neon.Success, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 10.dp))
            }
        } else {
            Row(
                Modifier.fillMaxWidth().neonClickable(shape, zoom = 1.02f, onClick = access.request).background(Neon.Cyan, shape).padding(vertical = 16.dp),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.FolderOpen, null, tint = Neon.Night)
                Text(str(R.string.setup_allow_access), color = Neon.Night, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 10.dp))
            }
        }
    }
}

@Composable
private fun ControllerPage() {
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    val settings by container.settings.settings.collectAsState()
    Text(str(R.string.controller_pick), color = Neon.TextDim, style = MaterialTheme.typography.bodySmall)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ControllerStyle.entries.forEach { style ->
            TabChip(controllerStyleLabel(style), settings.prefs.controllerStyle == style) {
                scope.launch { container.settings.updatePrefs { it.copy(controllerStyle = style) } }
            }
        }
    }
    ConfirmBackLegend(settings.prefs.controllerStyle)
}

/** The BIOS folder, and the layout folder-based sources are expected to have. */
@Composable
private fun BiosPage() {
    Text(str(R.string.setup_bios_text), color = Neon.TextDim, style = MaterialTheme.typography.bodyMedium)
    BiosFolderRow()
    Text(str(R.string.setup_layout_text), color = Neon.TextDim, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
    Text(
        "${str(R.string.setup_layout_root)}/\n" +
            "    roms/\n" +
            "        snes/\n" +
            "        psx/\n" +
            "    bios/\n" +
            "        psx/\n" +
            "        ps2/",
        fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 17.sp, color = Neon.Text,
        modifier = Modifier.fillMaxWidth().background(Neon.Panel, RoundedCornerShape(14.dp)).padding(horizontal = 18.dp, vertical = 12.dp),
    )
}

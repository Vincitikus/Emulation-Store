package com.vincitikus.emulationstore.ui.onboarding

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.vincitikus.emulationstore.R
import com.vincitikus.emulationstore.data.model.Source
import com.vincitikus.emulationstore.data.model.SourceType
import com.vincitikus.emulationstore.data.romm.friendlyMessage
import com.vincitikus.emulationstore.data.settings.ControllerStyle
import com.vincitikus.emulationstore.ui.LocalContainer
import com.vincitikus.emulationstore.ui.components.ConfirmBackLegend
import com.vincitikus.emulationstore.ui.components.SectionTitle
import com.vincitikus.emulationstore.ui.components.SettingRow
import com.vincitikus.emulationstore.ui.library.TabChip
import com.vincitikus.emulationstore.ui.settings.StorageRows
import com.vincitikus.emulationstore.ui.settings.controllerStyleLabel
import com.vincitikus.emulationstore.ui.sources.SourceTypeRows
import com.vincitikus.emulationstore.ui.str
import com.vincitikus.emulationstore.ui.theme.Neon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/** First run: where games are saved, which buttons the pad has, and where games come from. */
@Composable
fun OnboardingScreen(onAddSource: (SourceType, scan: Boolean) -> Unit, onDone: () -> Unit) {
    val container = LocalContainer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by container.settings.settings.collectAsState()
    var error by remember { mutableStateOf<String?>(null) }
    val thisDevice = str(R.string.source_this_device)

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

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(painterResource(R.drawable.app_logo), null, Modifier.size(72.dp).clip(RoundedCornerShape(16.dp)))
                Column(Modifier.padding(start = 16.dp)) {
                    Text(str(R.string.welcome_title), style = MaterialTheme.typography.headlineMedium)
                    Text(str(R.string.welcome_text), color = Neon.TextDim)
                }
            }

            SectionTitle(str(R.string.welcome_step_storage))
            StorageRows()

            SectionTitle(str(R.string.controller_buttons))
            Text(str(R.string.controller_pick), color = Neon.TextDim, style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ControllerStyle.entries.forEach { style ->
                    TabChip(controllerStyleLabel(style), settings.prefs.controllerStyle == style) {
                        scope.launch { container.settings.updatePrefs { it.copy(controllerStyle = style) } }
                    }
                }
            }
            ConfirmBackLegend(settings.prefs.controllerStyle)

            SectionTitle(str(R.string.welcome_step_sources))
            SourceTypeRows(onAddSource)
            SettingRow(Icons.Filled.PhoneAndroid, str(R.string.add_local_only), str(R.string.add_local_only_detail)) {
                scope.launch {
                    container.settings.saveSource(Source(UUID.randomUUID().toString(), thisDevice, SourceType.Local, path = container.settings.current.romRoot.path))
                    container.settings.updatePrefs { it.copy(onboarded = true) }
                    container.sync.start()
                    onDone()
                }
            }
            SettingRow(Icons.Filled.FileOpen, str(R.string.import_config), str(R.string.import_config_detail)) {
                runCatching { importPicker.launch(arrayOf("application/json", "text/*", "application/octet-stream")) }
            }
            error?.let { Text(it, color = Neon.Error, modifier = Modifier.padding(top = 8.dp)) }
        }
    }
}

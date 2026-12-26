package com.vincitikus.emulationstore.ui.sources

import com.vincitikus.emulationstore.ui.components.PopupFocus
import com.vincitikus.emulationstore.ui.components.NeonPopup
import com.vincitikus.emulationstore.ui.components.PopupChoice
import com.vincitikus.emulationstore.ui.components.PadButton
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vincitikus.emulationstore.R
import com.vincitikus.emulationstore.data.model.Source
import com.vincitikus.emulationstore.data.model.SourceType
import com.vincitikus.emulationstore.ui.LocalContainer
import com.vincitikus.emulationstore.ui.components.MessageState
import com.vincitikus.emulationstore.ui.components.NeonTopBar
import com.vincitikus.emulationstore.ui.components.Pill
import com.vincitikus.emulationstore.ui.components.SettingRow
import com.vincitikus.emulationstore.ui.components.neonClickable
import com.vincitikus.emulationstore.ui.str
import com.vincitikus.emulationstore.ui.theme.Neon
import kotlinx.coroutines.launch

fun sourceIcon(type: SourceType): ImageVector = when (type) {
    SourceType.RomM -> Icons.Filled.Cloud
    SourceType.Smb -> Icons.Filled.Lan
    SourceType.Ftp -> Icons.Filled.Storage
    SourceType.Web -> Icons.Filled.Language
    SourceType.Local -> Icons.Filled.Folder
}

/** The ways to add games, as rows. Used on first run and when adding a source later. */
@Composable
fun SourceTypeRows(onPick: (SourceType, scan: Boolean) -> Unit) {
    SettingRow(sourceIcon(SourceType.RomM), str(R.string.add_romm_login), str(R.string.add_romm_login_detail)) { onPick(SourceType.RomM, false) }
    SettingRow(sourceIcon(SourceType.Smb), str(R.string.source_type_smb), str(R.string.add_smb_detail)) { onPick(SourceType.Smb, false) }
    SettingRow(sourceIcon(SourceType.Ftp), str(R.string.source_type_ftp), str(R.string.add_ftp_detail)) { onPick(SourceType.Ftp, false) }
    SettingRow(sourceIcon(SourceType.Web), str(R.string.source_type_web), str(R.string.add_web_detail)) { onPick(SourceType.Web, false) }
}

@Composable
fun SourcesScreen(onBack: () -> Unit, onAdd: (SourceType, Boolean) -> Unit, onEdit: (String) -> Unit) {
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    val settings by container.settings.settings.collectAsState()
    val sync by container.sync.state.collectAsState()
    var adding by remember { mutableStateOf(false) }
    var duplicates by remember { mutableStateOf(false) }
    val sources = settings.sources.sortedBy { it.priority }

    fun move(source: Source, delta: Int) {
        scope.launch {
            container.settings.updateSources { list ->
                val ordered = list.sortedBy { it.priority }.toMutableList()
                val from = ordered.indexOfFirst { it.id == source.id }
                val to = from + delta
                if (from < 0 || to !in ordered.indices) return@updateSources list
                ordered.add(to, ordered.removeAt(from))
                ordered.mapIndexed { index, item -> item.copy(priority = index) }
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        NeonTopBar(
            title = str(R.string.sources),
            subtitle = if (sync.running) sync.current ?: str(R.string.syncing) else str(R.string.sources_subtitle),
            onBack = onBack,
            actions = {
                if (sources.count { it.enabled } > 1) IconButton(onClick = { duplicates = true }) { Icon(Icons.Filled.ContentCopy, str(R.string.find_duplicates)) }
                IconButton(onClick = { container.sync.start() }) { Icon(Icons.Filled.Refresh, str(R.string.sync_now)) }
                IconButton(onClick = { adding = true }) { Icon(Icons.Filled.Add, str(R.string.source_add), tint = Neon.Cyan) }
            },
        )
        if (sources.isEmpty()) {
            MessageState(str(R.string.home_no_sources), str(R.string.source_add), { adding = true })
            return@Column
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            sources.forEachIndexed { index, source ->
                val shape = RoundedCornerShape(14.dp)
                val error = sync.errors[source.id]
                Row(
                    Modifier.fillMaxWidth().neonClickable(shape, zoom = 1.01f) { onEdit(source.id) }.background(Neon.Panel, shape).padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Its place in the order, which decides whose copy of a game is used.
                    Text(
                        (index + 1).toString(), color = if (source.enabled) Neon.Magenta else Neon.TextDim,
                        style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(end = 14.dp),
                    )
                    Icon(sourceIcon(source.type), null, tint = if (source.enabled) Neon.Cyan else Neon.TextDim)
                    Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(source.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Pill(SourceEditViewModel.typeLabel(source.type), Neon.Violet)
                            if (source.endpoints.size > 1) Pill(str(R.string.source_fallbacks, source.endpoints.size - 1), Neon.Magenta)
                        }
                        Text(source.summary, color = Neon.TextDim, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (error != null) Text(error, color = Neon.Error, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = { move(source, -1) }, enabled = index > 0) { Icon(Icons.Filled.ArrowUpward, str(R.string.move_up)) }
                    IconButton(onClick = { move(source, 1) }, enabled = index < sources.lastIndex) { Icon(Icons.Filled.ArrowDownward, str(R.string.move_down)) }
                    Switch(
                        checked = source.enabled,
                        onCheckedChange = { on -> scope.launch { container.settings.saveSource(source.copy(enabled = on)) } },
                    )
                }
            }
            Text(str(R.string.sources_order_hint), color = Neon.TextDim, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
        }
    }

    if (duplicates) DuplicatesDialog { duplicates = false }
    if (adding) {
        val first = remember { FocusRequester() }
        NeonPopup(str(R.string.source_add), onDismiss = { adding = false }, confirm = PopupChoice(PadButton.A, str(R.string.action_select)), maxWidth = 560.dp) {
            // The first kind of source takes the focus: a requester on a group goes to the first item inside it.
            PopupFocus(first)
            Column(Modifier.focusRequester(first).verticalScroll(rememberScrollState()).padding(4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SourceTypeRows { type, scan -> adding = false; onAdd(type, scan) }
                SettingRow(sourceIcon(SourceType.Local), str(R.string.source_type_local), str(R.string.add_local_detail)) { adding = false; onAdd(SourceType.Local, false) }
            }
        }
    }
}

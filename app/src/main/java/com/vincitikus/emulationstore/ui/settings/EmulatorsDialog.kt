package com.vincitikus.emulationstore.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vincitikus.emulationstore.R
import com.vincitikus.emulationstore.data.updates.AppInstaller
import com.vincitikus.emulationstore.data.updates.InstallState
import com.vincitikus.emulationstore.data.updates.Release
import com.vincitikus.emulationstore.data.updates.ReleaseFile
import com.vincitikus.emulationstore.data.updates.ReleaseSource
import com.vincitikus.emulationstore.ui.LocalContainer
import com.vincitikus.emulationstore.ui.components.ConfirmDialog
import com.vincitikus.emulationstore.ui.components.NeonPopup
import com.vincitikus.emulationstore.ui.components.PadButton
import com.vincitikus.emulationstore.ui.components.Pill
import com.vincitikus.emulationstore.ui.components.PopupChoice
import com.vincitikus.emulationstore.ui.components.PopupFocus
import com.vincitikus.emulationstore.ui.components.PopupOption
import com.vincitikus.emulationstore.ui.components.TextInputDialog
import com.vincitikus.emulationstore.ui.components.neonClickable
import com.vincitikus.emulationstore.ui.str
import com.vincitikus.emulationstore.ui.theme.Neon
import kotlinx.coroutines.launch

/** Fetches and installs [state]'s newest version; asks which installer when the release has several and none stands out. */
@Composable
fun rememberInstall(): Pair<(InstallState) -> Unit, @Composable () -> Unit> {
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    var picking by remember { mutableStateOf<InstallState?>(null) }

    fun fetch(state: InstallState, release: Release, file: ReleaseFile) {
        scope.launch { container.installer.install(state.app, release, file) }
    }
    val start: (InstallState) -> Unit = { state ->
        val release = state.latest
        if (release != null && state.progress == null) {
            val file = release.installer(container.settings.current.prefs.installerKinds[state.app.id])
            if (file != null) fetch(state, release, file) else picking = state
        }
    }
    val popups: @Composable () -> Unit = {
        picking?.let { state ->
            val release = state.latest!!
            val focus = remember { FocusRequester() }
            NeonPopup(str(R.string.emulators_pick_file), { picking = null }, text = state.app.name + " " + release.tag, maxWidth = 620.dp) {
                PopupFocus(focus, release.files.size)
                Column(Modifier.heightIn(max = 200.dp).verticalScroll(rememberScrollState()).padding(4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    release.files.sortedByDescending(Release::score).forEachIndexed { index, file ->
                        PopupOption(file.name, false, if (index == 0) Modifier.focusRequester(focus) else Modifier) { picking = null; fetch(state, release, file) }
                    }
                }
            }
        }
    }
    return start to popups
}

/**
 * This app and the emulators it can install or update from their projects' releases. More can be
 * added by a project's address.
 */
@Composable
fun EmulatorsDialog(onDismiss: () -> Unit) {
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    val states by container.installer.states.collectAsState()
    val settings by container.settings.settings.collectAsState()
    var checking by remember { mutableStateOf(true) }
    var adding by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<InstallState?>(null) }
    var focused by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    val (install, installPopups) = rememberInstall()
    val notAProject = str(R.string.emulators_not_a_project)

    LaunchedEffect(settings.prefs.addedApps, settings.prefs.betaUpdates) {
        checking = true
        container.installer.refresh()
        checking = false
    }
    // Asked again on every draw, so a version installed a moment ago shows when the app is back in front.
    val rows = remember(states, settings.prefs.addedApps, settings.prefs.addedPackages) { container.installer.local() }
    val current = rows.firstOrNull { it.app.id == focused }

    when {
        adding -> TextInputDialog(
            str(R.string.emulators_add), "", str(R.string.emulators_address),
            onSave = { text ->
                adding = false
                val source = ReleaseSource.parse(text)
                if (source == null) note = notAProject else { note = null; scope.launch { container.installer.add(source) } }
            },
            onDismiss = { adding = false }, hint = str(R.string.emulators_address_hint),
        )
        removing != null -> {
            val target = removing!!
            ConfirmDialog(
                str(R.string.action_remove), target.app.source.label, str(R.string.action_remove),
                onConfirm = { removing = null; scope.launch { container.installer.remove(target.app) } }, onDismiss = { removing = null }, destructive = true,
            )
        }
        else -> NeonPopup(
            str(R.string.emulators_title), onDismiss,
            confirm = current?.takeIf { it.canUpdate && it.progress == null }?.let {
                PopupChoice(PadButton.A, str(if (it.installed == null) R.string.action_install else R.string.action_update))
            },
            extras = listOfNotNull(
                PopupChoice(PadButton.Y, str(R.string.emulators_add)) { adding = true },
                current?.takeIf { it.app.added }?.let { PopupChoice(PadButton.X, str(R.string.action_remove)) { removing = it } },
            ),
            fillScreen = true,
        ) {
            PopupFocus(focus, rows.size)
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).focusRequester(focus), contentPadding = PaddingValues(4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(rows, key = { _, row -> row.app.id }) { _, row ->
                    val shape = RoundedCornerShape(10.dp)
                    Row(
                        Modifier.fillMaxWidth().onFocusChanged { if (it.hasFocus) focused = row.app.id }
                            .neonClickable(shape, zoom = 1.01f) { if (row.canUpdate) install(row) }
                            .background(Neon.PanelHigh, shape).padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(row.app.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                            Text(
                                listOfNotNull(
                                    row.installed?.let { str(R.string.emulators_installed, it) } ?: str(R.string.emulators_not_installed),
                                    row.latest?.takeIf { row.canUpdate }?.let { str(R.string.emulators_latest, it.tag) },
                                ).joinToString(" · "),
                                color = Neon.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        val progress = row.progress
                        when {
                            progress != null -> Pill("${(progress * 100).toInt()}%", Neon.Cyan)
                            row.latest == null && checking -> Text(str(R.string.emulators_checking), color = Neon.TextDim, style = MaterialTheme.typography.bodySmall)
                            row.latest == null -> Text(str(R.string.emulators_no_release), color = Neon.TextDim, style = MaterialTheme.typography.bodySmall)
                            row.installed == null -> Pill(str(R.string.action_install), Neon.Cyan)
                            row.canUpdate -> Pill(str(R.string.action_update), Neon.Magenta)
                            else -> Pill(str(R.string.emulators_up_to_date), Neon.Success)
                        }
                    }
                }
            }
            note?.let { Text(it, color = Neon.Error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp)) }
        }
    }
    installPopups()
}

/** Offers a newer version of the app when it opens. "Not Now" leaves that version alone for good. */
@Composable
fun UpdatePrompt() {
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    var offer by remember { mutableStateOf<Release?>(null) }
    val (install, installPopups) = rememberInstall()
    LaunchedEffect(Unit) { offer = runCatching { container.installer.selfUpdate() }.getOrNull() }
    offer?.let { release ->
        ConfirmDialog(
            str(R.string.update_available), str(R.string.update_available_text, release.tag), str(R.string.action_update),
            onConfirm = {
                offer = null
                container.installer.states.value[AppInstaller.Self.id]?.let(install)
            },
            onDismiss = { offer = null; scope.launch { container.settings.updatePrefs { it.copy(updateSkipped = release.tag) } } },
            dismissLabel = str(R.string.update_not_now),
        )
    }
    installPopups()
}

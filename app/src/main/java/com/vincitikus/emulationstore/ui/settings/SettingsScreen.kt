package com.vincitikus.emulationstore.ui.settings

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.Update
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.ViewCarousel
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.work.WorkManager
import com.vincitikus.emulationstore.AppContainer
import com.vincitikus.emulationstore.R
import com.vincitikus.emulationstore.data.download.DownloadRepository
import com.vincitikus.emulationstore.data.romm.friendlyMessage
import com.vincitikus.emulationstore.data.settings.ControllerStyle
import com.vincitikus.emulationstore.data.settings.HomeLayout
import com.vincitikus.emulationstore.data.settings.UserPrefs
import com.vincitikus.emulationstore.data.util.AppLog
import com.vincitikus.emulationstore.ui.AppLocale
import com.vincitikus.emulationstore.ui.LocalContainer
import com.vincitikus.emulationstore.ui.onboarding.RetroAccountDialog
import com.vincitikus.emulationstore.ui.components.ChoiceDialog
import com.vincitikus.emulationstore.ui.components.ConfirmBackLegend
import com.vincitikus.emulationstore.ui.components.ConfirmDialog
import com.vincitikus.emulationstore.ui.components.NeonTopBar
import com.vincitikus.emulationstore.ui.components.PadButton
import com.vincitikus.emulationstore.ui.components.PadHandler
import com.vincitikus.emulationstore.ui.components.SectionTitle
import com.vincitikus.emulationstore.ui.components.SettingRow
import com.vincitikus.emulationstore.ui.components.SwitchRow
import com.vincitikus.emulationstore.ui.library.TabChip
import com.vincitikus.emulationstore.ui.str
import com.vincitikus.emulationstore.ui.theme.Neon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun controllerStyleLabel(style: ControllerStyle): String = when (style) {
    ControllerStyle.Nintendo -> "Nintendo"
    ControllerStyle.Xbox -> "Xbox"
    ControllerStyle.PlayStation -> "PlayStation"
}

/** Removes everything the app stored, back to first run. Downloaded games stay on the device. */
suspend fun resetApp(container: AppContainer) {
    WorkManager.getInstance(container.context).cancelUniqueWork(DownloadRepository.WorkName)
    withContext(Dispatchers.IO) {
        container.database.clearAllTables()
        AppLog.clear(container.context)
        container.context.cacheDir.resolve("covers").deleteRecursively()
        container.certificates.clear()
    }
    container.settings.clear()
    container.installed.refresh()
}

private fun appVersion(context: Context): String =
    runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()

@Composable
fun SettingsScreen(onBack: () -> Unit, onSources: () -> Unit, onConsoles: () -> Unit, onReset: () -> Unit) {
    val container = LocalContainer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by container.settings.settings.collectAsState()
    val prefs = settings.prefs
    val sync by container.sync.state.collectAsState()
    val covers by container.covers.progress.collectAsState()
    val certificates by container.certificates.state.collectAsState()
    var tab by rememberSaveable { mutableStateOf(0) }
    var dialog by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    var exportSecrets by remember { mutableStateOf(false) }

    fun update(transform: (UserPrefs) -> UserPrefs) {
        scope.launch { container.settings.updatePrefs(transform) }
    }

    val exported = str(R.string.export_done)
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            runCatching {
                val json = container.backup.export(exportSecrets)
                withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(uri)!!.use { it.write(json.encodeToByteArray()) } }
            }.onSuccess { note = exported }.onFailure { note = it.friendlyMessage(context) }
        }
    }
    val imported = str(R.string.import_done)
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            runCatching {
                val json = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() } }
                container.backup.import(json)
            }.onSuccess { note = imported; container.sync.start() }
                .onFailure { note = context.getString(R.string.import_failed, it.friendlyMessage(context)) }
        }
    }
    val noLog = str(R.string.error_log_empty)
    val logTitle = str(R.string.export_error_log)
    val logCleared = str(R.string.app_log_cleared)
    var logLines by remember { mutableStateOf<List<String>?>(null) }

    fun openLog() {
        scope.launch {
            logLines = withContext(Dispatchers.IO) { AppLog.flush(); AppLog.files(context).tail(AppLogViewLines) }
        }
    }

    // Both log files go out as one, so whoever reads it gets the whole story.
    fun shareLog() {
        scope.launch {
            val file = withContext(Dispatchers.IO) { runCatching { AppLog.export(context) }.getOrNull() }
            if (file == null) note = noLog
            else runCatching {
                val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
                context.startActivity(
                    Intent.createChooser(
                        Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                        logTitle,
                    ),
                )
            }
        }
    }

    fun clearLog() {
        scope.launch {
            withContext(Dispatchers.IO) { AppLog.clear(context) }
            if (logLines != null) logLines = emptyList()
            note = logCleared
        }
    }

    val tabs = listOf(R.string.settings_general, R.string.settings_audio, R.string.settings_advanced, R.string.settings_about)
    PadHandler(enabled = dialog == null && logLines == null) {
        when (it) {
            PadButton.L2, PadButton.L1 -> tab = (tab + tabs.size - 1) % tabs.size
            PadButton.R2, PadButton.R1 -> tab = (tab + 1) % tabs.size
            else -> Unit
        }
    }

    Column(Modifier.fillMaxSize()) {
        NeonTopBar(title = str(R.string.settings), onBack = onBack)
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            tabs.forEachIndexed { index, label -> TabChip(str(label), tab == index) { tab = index } }
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                note?.let { Text(it, color = Neon.Cyan, modifier = Modifier.padding(top = 4.dp)) }
                when (tab) {
                    0 -> {
                        SectionTitle(str(R.string.settings_games))
                        SettingRow(Icons.Filled.Dns, str(R.string.sources), str(R.string.sources_subtitle), onClick = onSources)
                        SettingRow(Icons.Filled.SportsEsports, str(R.string.consoles), str(R.string.consoles_subtitle), onClick = onConsoles)
                        StorageRows()
                        SectionTitle(str(R.string.settings_look))
                        SettingRow(
                            Icons.Filled.ViewCarousel, str(R.string.home_layout),
                            str(if (prefs.homeLayout == HomeLayout.Carousel) R.string.layout_carousel else R.string.layout_grid),
                        ) { update { it.copy(homeLayout = if (it.homeLayout == HomeLayout.Carousel) HomeLayout.Grid else HomeLayout.Carousel) } }
                        SwitchRow(Icons.Filled.VisibilityOff, str(R.string.hide_empty), str(R.string.hide_empty_detail), prefs.hideEmptySystems) { v -> update { it.copy(hideEmptySystems = v) } }
                        SettingRow(
                            Icons.Filled.Language, str(R.string.language),
                            AppLocale.Languages.firstOrNull { it.first == prefs.language }?.second ?: str(R.string.language_system),
                        ) { dialog = "language" }
                        SettingRow(Icons.Filled.FormatSize, str(R.string.text_size), textSizeLabel(prefs.textPercent)) { dialog = "textSize" }
                        SectionTitle(str(R.string.settings_controller))
                        SettingRow(
                            Icons.Filled.Gamepad, str(R.string.controller_buttons),
                            str(R.string.controller_pick) + " · " + controllerStyleLabel(prefs.controllerStyle),
                            trailing = { ConfirmBackLegend(prefs.controllerStyle) },
                        ) { dialog = "controller" }
                        SwitchRow(Icons.Filled.Vibration, str(R.string.vibration), str(R.string.vibration_detail), prefs.haptics) { v -> update { it.copy(haptics = v) } }
                    }
                    1 -> {
                        SectionTitle(str(R.string.settings_audio))
                        SwitchRow(Icons.AutoMirrored.Filled.VolumeUp, str(R.string.sound_effects), str(R.string.sound_effects_detail), prefs.soundEffects) { v -> update { it.copy(soundEffects = v) } }
                        SettingRow(Icons.AutoMirrored.Filled.VolumeUp, str(R.string.effects_volume), "${prefs.effectsVolume}%") { dialog = "effectsVolume" }
                        SwitchRow(Icons.Filled.MusicNote, str(R.string.music), str(R.string.music_detail), prefs.music) { v -> update { it.copy(music = v) } }
                        SettingRow(Icons.Filled.MusicNote, str(R.string.music_volume), "${prefs.musicVolume}%") { dialog = "musicVolume" }
                    }
                    2 -> {
                        SectionTitle(str(R.string.downloads_title))
                        SettingRow(Icons.Filled.Download, str(R.string.simultaneous_downloads), prefs.simultaneousDownloads.toString()) { dialog = "lanes" }
                        SwitchRow(Icons.Filled.Thermostat, str(R.string.slow_when_hot), str(R.string.slow_when_hot_detail), prefs.slowWhenHot) { v -> update { it.copy(slowWhenHot = v) } }
                        SwitchRow(Icons.Filled.InstallMobile, str(R.string.install_buttons), str(R.string.install_buttons_detail), prefs.installButtons) { v -> update { it.copy(installButtons = v) } }
                        SectionTitle(str(R.string.settings_sync))
                        SettingRow(
                            Icons.Filled.CloudSync, str(R.string.sync_now),
                            if (sync.running) sync.current ?: str(R.string.syncing) else sync.errors.values.firstOrNull(),
                        ) { container.sync.start() }
                        SwitchRow(Icons.Filled.Schedule, str(R.string.auto_sync), str(R.string.auto_sync_detail), prefs.autoSyncMinutes > 0) { v -> update { it.copy(autoSyncMinutes = if (v) 60 else 0) } }
                        SwitchRow(Icons.Filled.Bookmarks, str(R.string.romm_collections), str(R.string.romm_collections_detail), prefs.rommCollections) { v ->
                            update { it.copy(rommCollections = v) }
                        }
                        SettingRow(Icons.Filled.Timer, str(R.string.sync_timeout), str(R.string.seconds, prefs.syncTimeoutSeconds)) { dialog = "timeout" }
                        SwitchRow(Icons.Filled.LockOpen, str(R.string.allow_http), str(R.string.allow_http_detail), prefs.allowHttp) { v -> update { it.copy(allowHttp = v) } }
                        SettingRow(
                            Icons.Filled.VerifiedUser, str(R.string.certificates),
                            if (certificates.count > 0) str(R.string.certificates_count, certificates.count) else str(R.string.certificates_detail),
                        ) { dialog = "certificates" }
                        SettingRow(
                            Icons.Filled.Image, str(R.string.download_covers),
                            if (covers.running || covers.total > 0) str(R.string.download_covers_progress, covers.done + covers.failed, covers.total)
                            else str(R.string.download_covers_detail),
                        ) { if (covers.running) container.covers.cancel() else container.covers.start() }
                        SettingRow(Icons.Filled.EmojiEvents, str(R.string.retro_title), prefs.raUser.ifBlank { str(R.string.retro_not_set) }) { dialog = "retro" }
                        SectionTitle(str(R.string.settings_updates))
                        SettingRow(Icons.Filled.SystemUpdate, str(R.string.emulators_title), str(R.string.emulators_detail)) { dialog = "emulators" }
                        SwitchRow(Icons.Filled.Update, str(R.string.update_checks), str(R.string.update_checks_detail), prefs.updateChecks) { v -> update { it.copy(updateChecks = v) } }
                        SwitchRow(Icons.Filled.Science, str(R.string.beta_updates), str(R.string.beta_updates_detail), prefs.betaUpdates) { v ->
                            update { it.copy(betaUpdates = v, updatesCheckedAt = 0, updateSkipped = null) }
                        }
                        SectionTitle(str(R.string.settings_backup))
                        SettingRow(Icons.Filled.FileUpload, str(R.string.export_config), str(R.string.export_config_detail)) { dialog = "export" }
                        SettingRow(Icons.Filled.FileDownload, str(R.string.import_config), str(R.string.import_config_detail)) {
                            runCatching { importer.launch(arrayOf("application/json", "text/*", "application/octet-stream")) }
                        }
                        SectionTitle(str(R.string.settings_trouble))
                        SettingRow(Icons.AutoMirrored.Filled.Article, str(R.string.view_app_log), str(R.string.view_app_log_detail)) { openLog() }
                        SettingRow(Icons.Filled.BugReport, logTitle, str(R.string.export_error_log_detail)) { shareLog() }
                        SettingRow(Icons.Filled.DeleteSweep, str(R.string.clear_app_log), str(R.string.clear_app_log_detail)) { dialog = "clearLog" }
                        SettingRow(Icons.Filled.RestartAlt, str(R.string.reset_app), str(R.string.reset_app_detail), tint = Neon.Error) { dialog = "reset" }
                    }
                    else -> {
                        SectionTitle(str(R.string.settings_about))
                        SettingRow(Icons.Filled.Info, str(R.string.app_name), str(R.string.about_version, appVersion(context)))
                        SettingRow(Icons.Filled.Palette, str(R.string.about_logos), str(R.string.about_logos_detail))
                        SettingRow(Icons.Filled.Image, str(R.string.about_art), str(R.string.about_art_detail))
                    }
                }
            }
        }
    }

    fun close() {
        dialog = null
    }
    logLines?.let { lines ->
        if (dialog == null) AppLogDialog(lines, onExport = ::shareLog, onClear = { dialog = "clearLog" }, onDismiss = { logLines = null })
    }
    when (dialog) {
        "language" -> ChoiceDialog(
            str(R.string.language), listOf("" to str(R.string.language_system)) + AppLocale.Languages, prefs.language,
            { v -> close(); update { it.copy(language = v) } }, ::close,
        )
        "controller" -> ChoiceDialog(
            str(R.string.controller_buttons), ControllerStyle.entries.map { it to controllerStyleLabel(it) }, prefs.controllerStyle,
            { v -> close(); update { it.copy(controllerStyle = v) } }, ::close,
        )
        "effectsVolume" -> ChoiceDialog(
            str(R.string.effects_volume), listOf(0, 20, 40, 60, 80, 100).map { it to "$it%" }, prefs.effectsVolume,
            { v -> close(); update { it.copy(effectsVolume = v) } }, ::close,
        )
        "musicVolume" -> ChoiceDialog(
            str(R.string.music_volume), listOf(10, 20, 30, 50, 70, 100).map { it to "$it%" }, prefs.musicVolume,
            { v -> close(); update { it.copy(musicVolume = v) } }, ::close,
        )
        "lanes" -> ChoiceDialog(
            str(R.string.simultaneous_downloads), (1..4).map { it to it.toString() }, prefs.simultaneousDownloads,
            { v -> close(); update { it.copy(simultaneousDownloads = v) } }, ::close,
        )
        "timeout" -> ChoiceDialog(
            str(R.string.sync_timeout), listOf(15, 30, 60, 120, 300).map { it to str(R.string.seconds, it) }, prefs.syncTimeoutSeconds,
            { v -> close(); update { it.copy(syncTimeoutSeconds = v) } }, ::close,
        )
        "export" -> ChoiceDialog(
            str(R.string.export_config),
            listOf(false to str(R.string.export_without_passwords), true to str(R.string.export_with_passwords)), null,
            { v -> close(); exportSecrets = v; runCatching { exporter.launch("emulation-store-config.json") } }, ::close,
        )
        "textSize" -> ChoiceDialog(
            str(R.string.text_size), TextSizes.map { it to textSizeLabel(it) }, prefs.textPercent,
            { v -> close(); update { it.copy(textPercent = v) } }, ::close,
        )
        "retro" -> RetroAccountDialog(::close)
        "emulators" -> EmulatorsDialog(::close)
        "certificates" -> CertificatesDialog(container.certificates, ::close)
        "clearLog" -> ConfirmDialog(
            str(R.string.clear_app_log), str(R.string.clear_app_log_confirm), str(R.string.action_clear),
            onConfirm = { close(); clearLog() }, onDismiss = ::close, destructive = true,
        )
        "reset" -> ConfirmDialog(
            str(R.string.reset_app), str(R.string.reset_app_confirm), str(R.string.reset_app),
            onConfirm = { dialog = "resetSure" }, onDismiss = ::close, destructive = true,
        )
        // Resetting asks twice. The press that answered the first popup cannot answer this one.
        "resetSure" -> ConfirmDialog(
            str(R.string.reset_sure_title), str(R.string.reset_sure_text), str(R.string.reset_erase_everything),
            onConfirm = { close(); scope.launch { resetApp(container); onReset() } }, onDismiss = ::close, destructive = true,
        )
    }
}

private val TextSizes = listOf(85, 100, 115, 130)

@Composable
private fun textSizeLabel(percent: Int): String = when (percent) {
    85 -> str(R.string.text_size_small)
    100 -> str(R.string.text_size_normal)
    115 -> str(R.string.text_size_large)
    else -> str(R.string.text_size_largest)
}

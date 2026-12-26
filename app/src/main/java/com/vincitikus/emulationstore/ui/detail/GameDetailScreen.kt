package com.vincitikus.emulationstore.ui.detail

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import com.vincitikus.emulationstore.ui.LocalContainer
import androidx.compose.foundation.layout.size
import com.vincitikus.emulationstore.ui.components.NeonPopup
import com.vincitikus.emulationstore.data.ra.GameAchievements
import com.vincitikus.emulationstore.data.ra.Achievement
import com.vincitikus.emulationstore.data.download.Archives
import com.vincitikus.emulationstore.data.download.UnzipAdvice
import com.vincitikus.emulationstore.data.model.SystemOptions
import kotlinx.coroutines.flow.first
import com.vincitikus.emulationstore.data.extras.GamePage
import com.vincitikus.emulationstore.data.extras.ExtraKind
import com.vincitikus.emulationstore.data.util.AppLog
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vincitikus.emulationstore.ui.components.PadDialog
import com.vincitikus.emulationstore.AppContainer
import com.vincitikus.emulationstore.R
import com.vincitikus.emulationstore.ui.components.PopupOption
import com.vincitikus.emulationstore.ui.components.PopupFocus
import com.vincitikus.emulationstore.data.emulators.InstalledEmulator
import com.vincitikus.emulationstore.data.emulators.EmulatorCatalog
import com.vincitikus.emulationstore.ui.components.PopupChoice
import com.vincitikus.emulationstore.data.db.DownloadEntity
import com.vincitikus.emulationstore.data.db.DownloadStatus
import com.vincitikus.emulationstore.data.db.GameDetail
import com.vincitikus.emulationstore.data.download.RomStorage
import com.vincitikus.emulationstore.data.download.formatBytes
import com.vincitikus.emulationstore.data.library.GameBadges
import com.vincitikus.emulationstore.data.library.GameCopy
import com.vincitikus.emulationstore.data.library.Library
import com.vincitikus.emulationstore.data.library.LibraryGame
import com.vincitikus.emulationstore.data.library.Shelf
import com.vincitikus.emulationstore.feedback.Tones.Effect
import com.vincitikus.emulationstore.ui.appViewModel
import com.vincitikus.emulationstore.ui.bios.BiosOfferController
import com.vincitikus.emulationstore.ui.bios.BiosOfferDialog
import com.vincitikus.emulationstore.ui.components.ConfirmDialog
import com.vincitikus.emulationstore.ui.components.ControllerHints
import com.vincitikus.emulationstore.ui.components.CoverImage
import com.vincitikus.emulationstore.ui.components.GameCard
import com.vincitikus.emulationstore.ui.components.Hint
import com.vincitikus.emulationstore.ui.components.LoadingState
import com.vincitikus.emulationstore.ui.components.MessageState
import com.vincitikus.emulationstore.ui.components.NeonTopBar
import com.vincitikus.emulationstore.ui.components.PadButton
import com.vincitikus.emulationstore.ui.components.PadHandler
import com.vincitikus.emulationstore.ui.components.Pill
import com.vincitikus.emulationstore.ui.components.SectionTitle
import com.vincitikus.emulationstore.ui.components.neonClickable
import com.vincitikus.emulationstore.ui.components.systemLook
import com.vincitikus.emulationstore.ui.shelves.ShelvesDialog
import com.vincitikus.emulationstore.ui.str
import com.vincitikus.emulationstore.ui.theme.Neon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date

data class DetailUi(
    val loading: Boolean = true,
    val game: LibraryGame? = null,
    val copies: List<GameCopy> = emptyList(),
    val badges: GameBadges = GameBadges(),
    val shelves: List<Shelf> = emptyList(),
    /** Ids of the shelves this game is on. */
    val onShelves: Set<String> = emptySet(),
    /** The same title in other regions or revisions. */
    val otherVersions: List<LibraryGame> = emptyList(),
    val screenshots: List<String> = emptyList(),
    val message: String? = null,
)

class GameDetailViewModel(private val container: AppContainer, private val gameKey: String) : ViewModel() {
    private val message = MutableStateFlow<String?>(null)

    val biosOffer = BiosOfferController(container.biosInstaller, viewModelScope)

    val ui: StateFlow<DetailUi> = combine(
        container.library.library, container.library.observeCopies(gameKey), container.badges, container.shelves.shelves, message,
    ) { library, copies, badges, shelves, message ->
        if (library == null) return@combine DetailUi()
        val game = library.byKey[gameKey]
        DetailUi(
            loading = false,
            game = game,
            copies = copies,
            badges = badges,
            shelves = shelves,
            onShelves = if (game == null) emptySet() else shelves.filter { it.contains(game, library) }.mapTo(HashSet()) { it.id },
            otherVersions = if (game == null) emptyList() else otherVersions(game, library),
            screenshots = copies.firstOrNull { it.detail.screenshots.isNotEmpty() }
                ?.let { copy -> copy.detail.screenshots.mapNotNull { container.library.resolveUrl(copy.source, it) } }.orEmpty(),
            message = message,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DetailUi())

    private fun otherVersions(game: LibraryGame, library: Library): List<LibraryGame> =
        library.games.filter { it.system == game.system && it.sortKey == game.sortKey && it.key != game.key }

    /** The console's first packed game: asked once whether such games are unpacked, with what the app recommends. */
    val unzipQuestion = MutableStateFlow<UnzipAdvice.Advice?>(null)

    fun download(notOffered: String) {
        val game = ui.value.game ?: return
        val current = container.settings.current
        if (!game.isFolder && Archives.isArchive(game.fileName) && current.options(game.system).autoExtract == null && game.system !in current.prefs.unzipAsked) {
            // The question waits a moment for a look inside the archive on its source.
            viewModelScope.launch { unzipQuestion.value = container.downloads.advice(game.system, game.fileName, container.archivePeek.names(game)) }
            return
        }
        start(notOffered)
    }

    /** The answer to [unzipQuestion]: [unpack], or null to decide another time and go by the recommendation. */
    fun answerUnzip(unpack: Boolean?, notOffered: String) {
        val game = ui.value.game ?: return
        unzipQuestion.value = null
        viewModelScope.launch {
            if (unpack != null) {
                container.settings.updatePrefs {
                    it.copy(systems = it.systems + (game.system to (it.systems[game.system] ?: SystemOptions()).copy(autoExtract = unpack)), unzipAsked = it.unzipAsked + game.system)
                }
                // The queue reads the choice from the settings, which hear of it a moment later.
                container.settings.settings.first { it.options(game.system).autoExtract == unpack }
            }
            start(notOffered)
        }
    }

    private fun start(notOffered: String) {
        val game = ui.value.game ?: return
        viewModelScope.launch {
            if (container.downloads.enqueue(game)) {
                container.feedback.play(Effect.Success)
                biosOffer.check(game.system, game.systemName)
            } else {
                message.value = notOffered
                container.feedback.play(Effect.Error)
            }
        }
    }

    fun cancel() {
        viewModelScope.launch { container.downloads.cancel(gameKey) }
    }

    fun pause() {
        viewModelScope.launch { container.downloads.pause(gameKey) }
    }

    fun resume() {
        viewModelScope.launch { container.downloads.retry(gameKey) }
    }

    /** Gives up a paused download and deletes what it had. */
    fun remove() {
        viewModelScope.launch { container.downloads.remove(gameKey) }
    }

    fun toggleFavorite() {
        viewModelScope.launch { container.library.toggleFavorite(gameKey) }
    }

    fun toggleShelf(shelfId: String) {
        val library = container.library.library.value ?: return
        viewModelScope.launch { container.shelves.toggle(shelfId, gameKey, library) }
    }

    /** Removes the game's file or folder from this device. */
    fun delete() {
        val game = ui.value.game ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                RomStorage.findInstalled(container.settings.current, game.system, game.fileName)?.let(RomStorage::delete)
            }
            container.downloads.remove(gameKey)
            container.installed.refreshNow()
        }
    }

    /** The game's file on this device, when it is a single file that can be shared. */
    /** The emulators on this device that play this game's console. */
    fun emulators(context: android.content.Context): List<InstalledEmulator> =
        ui.value.game?.let { EmulatorCatalog.installed(context, it.system) }.orEmpty()

    /** The console's chosen emulator when it is still installed, else the only one there is. */
    fun defaultEmulator(found: List<InstalledEmulator>): InstalledEmulator? {
        val chosen = ui.value.game?.let { container.settings.current.prefs.emulators[it.system] }
        return found.firstOrNull { it.emulator.id == chosen } ?: found.singleOrNull()
    }

    /**
     * Starts the game in [with] and remembers it as the console's emulator. Nothing here waits
     * for a server. [failed] is shown when the emulator does not take the request.
     */
    fun play(context: android.content.Context, with: InstalledEmulator, failed: String) {
        val game = ui.value.game ?: return
        viewModelScope.launch {
            val file = withContext(Dispatchers.IO) {
                RomStorage.findInstalled(container.settings.current, game.system, game.fileName)?.let(EmulatorCatalog::playFile)
            }
            val started = file != null && runCatching { context.startActivity(with.emulator.intent(context, with.packageName, file, game.system)) }
                .onFailure { AppLog.warn("Play", "${with.emulator.name} did not start ${game.fileName}", it) }.isSuccess
            if (started) {
                AppLog.info("Play", "Started ${game.fileName} in ${with.emulator.name} (${with.packageName})")
                container.playTimes.started(game.key)
                container.settings.updatePrefs { it.copy(emulators = it.emulators + (game.system to with.emulator.id)) }
            } else {
                message.value = failed
                container.feedback.play(Effect.Error)
            }
        }
    }

    suspend fun installedFile(): File? = withContext(Dispatchers.IO) {
        val game = ui.value.game ?: return@withContext null
        RomStorage.findInstalled(container.settings.current, game.system, game.fileName)?.takeIf { it.isFile }
    }

    fun say(text: String) {
        message.value = text
        container.feedback.play(Effect.Error)
    }

    fun clearMessage() {
        message.value = null
    }
}

private fun shareFile(context: Context, file: File, chooserTitle: String) {
    val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
    val send = Intent(Intent.ACTION_SEND)
        .setType("application/octet-stream")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, chooserTitle))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GameDetailScreen(gameKey: String, onBack: () -> Unit, onOpenGame: (String) -> Unit, onDownloads: () -> Unit) {
    val vm = appViewModel(key = "detail/$gameKey") { GameDetailViewModel(it, gameKey) }
    val ui by vm.ui.collectAsState()
    val context = LocalContext.current
    var confirmDelete by remember { mutableStateOf(false) }
    var shelfPicker by remember { mutableStateOf(false) }
    var fullScreenshot by remember { mutableStateOf<String?>(null) }
    var achievement by remember { mutableStateOf<Achievement?>(null) }
    var extrasOpen by remember { mutableStateOf<ExtraKind?>(null) }
    var playWith by remember { mutableStateOf<List<InstalledEmulator>?>(null) }
    val played by LocalContainer.current.playTimes.played.collectAsState()
    val noEmulator = str(R.string.play_no_emulator)
    val manualFailed = str(R.string.manual_failed)
    val playFailed = context.getString(R.string.play_failed)
    val extras = LocalContainer.current.extras
    val settings by LocalContainer.current.settings.settings.collectAsState()
    val retro = LocalContainer.current.retro
    val biosOffer by vm.biosOffer.offer.collectAsState()
    val unzipQuestion by vm.unzipQuestion.collectAsState()
    val notOffered = str(R.string.detail_no_source)
    val shareTitle = str(R.string.action_share)
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    PadHandler(enabled = !confirmDelete && !shelfPicker && biosOffer == null && achievement == null && extrasOpen == null && unzipQuestion == null && playWith == null) {
        when (it) {
            PadButton.Select -> vm.toggleFavorite()
            PadButton.X -> onDownloads()
            else -> Unit
        }
    }

    val game = ui.game
    Column(Modifier.fillMaxSize()) {
        NeonTopBar(title = game?.title ?: "", subtitle = game?.systemName, onBack = onBack)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                ui.loading -> LoadingState()
                game == null -> MessageState(str(R.string.detail_gone), str(R.string.action_back), onBack)
                else -> {
                    val installed = ui.badges.isInstalled(game)
                    val favorite = ui.badges.isFavorite(game)
                    val download = ui.badges.download(game)
                    // The best source that knows anything about the game describes it.
                    val detail = (ui.copies.firstOrNull { it.detail != GameDetail() } ?: ui.copies.firstOrNull())?.detail
                    val primary = remember { FocusRequester() }
                    // Asked once per visit; a source without updates or DLC simply has none to show.
                    val page by produceState(GamePage(), game.key) {
                        value = runCatching { extras.page(game) }.onFailure { AppLog.warn("Extras", "The game's page on the server could not be read", it) }.getOrDefault(GamePage())
                    }
                    val extraFiles = page.extras
                    val extraStates by remember(extraFiles) { extras.observe(extraFiles) }.collectAsState(emptyList())
                    LaunchedEffect(Unit) { runCatching { primary.requestFocus() } }
                    Row(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
                        Column(Modifier.width(210.dp).padding(top = 16.dp)) {
                            CoverImage(
                                game.coverUrl, game.title,
                                Modifier.fillMaxWidth().aspectRatio(0.72f).clip(RoundedCornerShape(16.dp)).background(Neon.Panel),
                            )
                        }
                        Column(
                            Modifier.weight(1f).padding(start = 20.dp).verticalScroll(rememberScrollState()).padding(top = 16.dp, bottom = 40.dp),
                        ) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                val look = systemLook(game.system, game.systemName)
                                Pill(look.short, look.color)
                                if (installed) Pill(str(R.string.tab_installed), Neon.Success)
                                game.regions.forEach { Pill(it, Neon.Cyan) }
                                game.languages.forEach { Pill(it, Neon.Violet) }
                                detail?.tags?.forEach { Pill(it, Neon.TextDim) }
                                detail?.revision?.let { Pill(it, Neon.TextDim) }
                            }
                            Text(
                                listOfNotNull(
                                    game.fileName,
                                    game.sizeBytes.takeIf { it > 0 }?.let(::formatBytes),
                                ).joinToString(" · "),
                                color = Neon.TextDim, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 10.dp),
                            )
                            played[game.key]?.takeIf { it.lastPlayedAt > 0 }?.let { times ->
                                Text(
                                    str(R.string.played_line, playedFor(times.totalMs), DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(times.lastPlayedAt))),
                                    color = Neon.TextDim, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                            if (download != null && (download.status.isActive || download.status == DownloadStatus.Failed || download.status == DownloadStatus.Paused)) {
                                DownloadProgress(download)
                            }
                            FlowRow(
                                Modifier.padding(top = 14.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                when {
                                    download?.status?.isActive == true -> {
                                        ActionButton(Icons.Filled.Pause, str(R.string.action_pause), Modifier.focusRequester(primary), filled = true) { vm.pause() }
                                        ActionButton(Icons.Filled.Close, str(R.string.action_cancel)) { vm.cancel() }
                                    }
                                    download?.status == DownloadStatus.Paused -> {
                                        ActionButton(Icons.Filled.PlayArrow, str(R.string.action_resume), Modifier.focusRequester(primary), filled = true) { vm.resume() }
                                        ActionButton(Icons.Filled.Close, str(R.string.action_cancel)) { vm.remove() }
                                    }
                                    installed -> {
                                        ActionButton(Icons.Filled.PlayArrow, str(R.string.action_play), Modifier.focusRequester(primary), filled = true) {
                                            val found = vm.emulators(context)
                                            val one = vm.defaultEmulator(found)
                                            when {
                                                found.isEmpty() -> vm.say(noEmulator)
                                                one != null -> vm.play(context, one, playFailed.format(one.emulator.name))
                                                else -> playWith = found
                                            }
                                        }
                                        ActionButton(Icons.Filled.Delete, str(R.string.action_delete)) { confirmDelete = true }
                                    }
                                    game.downloadable -> ActionButton(
                                        if (download?.status == DownloadStatus.Failed) Icons.Filled.Refresh else Icons.Filled.Download,
                                        str(if (download?.status == DownloadStatus.Failed) R.string.action_retry else R.string.action_download),
                                        Modifier.focusRequester(primary), filled = true,
                                    ) { vm.download(notOffered) }
                                }
                                ActionButton(
                                    if (favorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                                    str(if (favorite) R.string.action_unfavorite else R.string.action_favorite),
                                    if (!installed && !game.downloadable && download?.status?.isActive != true && download?.status != DownloadStatus.Paused) Modifier.focusRequester(primary) else Modifier,
                                ) { vm.toggleFavorite() }
                                ActionButton(Icons.Filled.Bookmarks, str(R.string.action_shelves)) { shelfPicker = true }
                                ExtraKind.entries.forEach { kind ->
                                    val count = extraFiles.count { it.kind == kind }
                                    if (count > 0) ActionButton(
                                        if (kind == ExtraKind.Update) Icons.Filled.SystemUpdateAlt else Icons.Filled.Extension,
                                        str(R.string.extras_count, str(if (kind == ExtraKind.Update) R.string.extras_updates else R.string.extras_dlc), count),
                                    ) { extrasOpen = kind }
                                }
                                page.manualUrl?.let { url ->
                                    ActionButton(Icons.AutoMirrored.Filled.MenuBook, str(R.string.action_manual)) {
                                        scope.launch {
                                            val opened = runCatching {
                                                val file = extras.manual(game, url, java.io.File(context.cacheDir, "manuals"))
                                                val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".files", file)
                                                context.startActivity(
                                                    android.content.Intent(android.content.Intent.ACTION_VIEW).setDataAndType(uri, "application/pdf")
                                                        .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION),
                                                )
                                            }.onFailure { AppLog.warn("Manual", "The manual could not be opened", it) }
                                            if (opened.isFailure) vm.say(manualFailed)
                                        }
                                    }
                                }
                                if (installed && !game.isFolder) ActionButton(Icons.Filled.Share, shareTitle) {
                                    scope.launch { vm.installedFile()?.let { runCatching { shareFile(context, it, shareTitle) } } }
                                }
                            }
                            ui.message?.let { Text(it, color = Neon.Error, modifier = Modifier.padding(top = 8.dp)) }
                            extrasOpen?.let { kind ->
                                ExtrasDialog(kind, extraStates, settings, onDownload = { files -> scope.launch { extras.download(files) } }) { extrasOpen = null }
                            }

                            val raId = ui.copies.firstNotNullOfOrNull { it.detail.raId }
                            val achievements by produceState<GameAchievements?>(null, raId) {
                                value = raId?.let { id -> runCatching { retro.achievements(id) }.getOrNull() }
                            }
                            achievements?.takeIf { it.total > 0 }?.let { AchievementRow(it) { shown -> achievement = shown } }

                            detail?.summary?.let {
                                SectionTitle(str(R.string.detail_about))
                                Text(it, color = Neon.Text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
                            }
                            val facts = listOfNotNull(
                                game.releaseDate?.let { str(R.string.detail_released) to DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(it)) },
                                detail?.developer?.let { str(R.string.detail_developer) to it },
                                detail?.publisher?.let { str(R.string.detail_publisher) to it },
                                detail?.genres?.takeIf { it.isNotEmpty() }?.let { str(R.string.detail_genres) to it.joinToString(", ") },
                                detail?.franchises?.takeIf { it.isNotEmpty() }?.let { str(R.string.detail_franchise) to it.joinToString(", ") },
                                detail?.gameModes?.takeIf { it.isNotEmpty() }?.let { str(R.string.detail_modes) to it.joinToString(", ") },
                                detail?.players?.let { str(R.string.detail_players) to it },
                                detail?.rating?.let { str(R.string.detail_rating) to "%.0f / 100".format(it) },
                                detail?.ageRatings?.takeIf { it.isNotEmpty() }?.let { str(R.string.detail_age) to it.joinToString(", ") },
                            )
                            if (facts.isNotEmpty()) {
                                SectionTitle(str(R.string.detail_info))
                                facts.forEach { (label, value) ->
                                    Row(Modifier.padding(top = 4.dp)) {
                                        Text(label, color = Neon.TextDim, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(130.dp))
                                        Text(value, style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                            }
                            played[game.key]?.sessions?.takeIf { it.isNotEmpty() }?.let { sittings ->
                                SectionTitle(str(R.string.detail_play_calendar))
                                PlayCalendar(sittings, Modifier.padding(top = 8.dp))
                            }
                            if (page.notes.isNotEmpty()) {
                                SectionTitle(str(R.string.detail_reviews))
                                page.notes.take(5).forEach { note ->
                                    Text(
                                        listOf(note.title, note.author).filter { it.isNotBlank() }.joinToString(" · "),
                                        color = Neon.TextDim, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp),
                                    )
                                    if (note.text.isNotBlank()) Text(note.text, style = MaterialTheme.typography.bodyMedium, maxLines = 6, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            if (ui.screenshots.isNotEmpty()) {
                                SectionTitle(str(R.string.detail_screenshots))
                                Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    ui.screenshots.forEach { url ->
                                        CoverImage(
                                            url, "",
                                            Modifier.height(140.dp).aspectRatio(16f / 10f)
                                                .neonClickable(RoundedCornerShape(10.dp)) { fullScreenshot = url }
                                                .clip(RoundedCornerShape(10.dp)).background(Neon.Panel),
                                        )
                                    }
                                }
                            }
                            SectionTitle(str(R.string.sources))
                            ui.copies.forEach { copy ->
                                Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Pill(copy.source.type.name, Neon.Violet)
                                    Text(
                                        copy.source.name + (copy.row.sizeBytes.takeIf { it > 0 }?.let { " · " + formatBytes(it) } ?: ""),
                                        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 10.dp),
                                    )
                                }
                            }
                            if (ui.otherVersions.isNotEmpty()) {
                                SectionTitle(str(R.string.detail_other_versions))
                                Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    ui.otherVersions.forEach { other ->
                                        Column(Modifier.width(120.dp)) {
                                            GameCard(other, ui.badges, showSystem = false, onClick = { onOpenGame(other.key) })
                                            Text(
                                                (other.regions + other.languages).joinToString(", ").ifEmpty { other.fileName },
                                                color = Neon.TextDim, style = MaterialTheme.typography.labelSmall, maxLines = 1,
                                                modifier = Modifier.padding(top = 4.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            ControllerHints(
                listOf(
                    Hint(PadButton.A, str(R.string.hint_select)),
                    Hint(PadButton.Select, str(R.string.hint_favorite)),
                    Hint(PadButton.X, str(R.string.downloads_title)),
                    Hint(PadButton.B, str(R.string.action_back)),
                ),
                Modifier.align(Alignment.BottomCenter).padding(bottom = 2.dp),
            )
        }
    }

    if (confirmDelete && game != null) ConfirmDialog(
        str(R.string.delete_title), str(R.string.delete_text, game.title), str(R.string.action_delete),
        onConfirm = { confirmDelete = false; vm.delete() }, onDismiss = { confirmDelete = false }, destructive = true,
    )
    // One press puts the game on the shelf (or takes it off) and closes the popup.
    if (shelfPicker) ShelvesDialog(
        ui.shelves,
        onPick = { shelf -> vm.toggleShelf(shelf.id); shelfPicker = false },
        onDismiss = { shelfPicker = false },
        checked = ui.onShelves,
        emptyText = str(R.string.shelves_none),
    )
    biosOffer?.let { BiosOfferDialog(it, vm.biosOffer::accept, vm.biosOffer::decline) }
    playWith?.let { found ->
        val focus = remember { FocusRequester() }
        NeonPopup(str(R.string.play_with), onDismiss = { playWith = null }, confirm = PopupChoice(PadButton.A, str(R.string.action_play)), text = str(R.string.play_with_hint)) {
            PopupFocus(focus, found.size)
            Column(Modifier.padding(4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                found.forEachIndexed { index, one ->
                    PopupOption(one.emulator.name, false, if (index == 0) Modifier.focusRequester(focus) else Modifier) {
                        playWith = null
                        vm.play(context, one, playFailed.format(one.emulator.name))
                    }
                }
            }
        }
    }
    unzipQuestion?.let { advice -> UnzipQuestionDialog(ui.game?.systemName.orEmpty(), advice) { answer -> vm.answerUnzip(answer, notOffered) } }
    achievement?.let { one ->
        NeonPopup(
            one.title, onDismiss = { achievement = null },
            text = listOf(one.description, str(R.string.retro_points, one.points), str(if (one.earned) R.string.retro_earned else R.string.retro_locked))
                .filter { it.isNotBlank() }.joinToString("\n"),
        )
    }
    fullScreenshot?.let { url ->
        PadDialog(onDismissRequest = { fullScreenshot = null }) {
            CoverImage(
                url, "",
                Modifier.fillMaxWidth().aspectRatio(16f / 10f).neonClickable(RoundedCornerShape(12.dp)) { fullScreenshot = null }.clip(RoundedCornerShape(12.dp)),
                contentScale = ContentScale.Fit,
            )
        }
    }
}

/** "Achievements · 12 / 40" and the game's badges in a row: earned ones in colour first, the rest greyed. */
@Composable
private fun AchievementRow(achievements: GameAchievements, onOpen: (Achievement) -> Unit) {
    SectionTitle(str(R.string.retro_achievements, achievements.earned, achievements.total))
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        achievements.achievements.forEach { one ->
            val shape = RoundedCornerShape(8.dp)
            CoverImage(
                if (one.earned) one.badgeUrl else one.lockedBadgeUrl, "",
                Modifier.size(46.dp).neonClickable(shape) { onOpen(one) }.clip(shape).background(Neon.Panel),
            )
        }
    }
}

@Composable
private fun DownloadProgress(download: DownloadEntity) {
    Column(Modifier.padding(top = 12.dp).widthIn(max = 460.dp)) {
        if (download.status == DownloadStatus.Failed) {
            Text(download.error ?: str(R.string.status_failed), color = Neon.Error, style = MaterialTheme.typography.bodySmall)
            return
        }
        LinearProgressIndicator(
            progress = { download.progress },
            color = when (download.status) { DownloadStatus.Extracting -> Neon.Magenta; DownloadStatus.Paused -> Neon.TextDim; else -> Neon.Cyan }, trackColor = Neon.PanelHigh,
            modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
        )
        Text(downloadLine(download), color = Neon.TextDim, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
    }
}

/** "Downloading · 12 MB of 40 MB · 3 MB/s" for the current state of a queue item. */
@Composable
fun downloadLine(download: DownloadEntity): String {
    val status = str(
        when (download.status) {
            DownloadStatus.Queued -> R.string.status_queued
            DownloadStatus.Downloading -> R.string.status_downloading
            DownloadStatus.Extracting -> R.string.status_extracting
            DownloadStatus.Completed -> R.string.status_completed
            DownloadStatus.Failed -> R.string.status_failed
            DownloadStatus.Cancelled -> R.string.status_cancelled
            DownloadStatus.Paused -> R.string.status_paused
        },
    )
    // A finished download with something to tell (a zip kept packed) says that in place of "Completed".
    if (download.status == DownloadStatus.Completed && !download.error.isNullOrBlank()) return download.error
    return listOfNotNull(
        status,
        when {
            download.status == DownloadStatus.Failed -> download.error
            download.status == DownloadStatus.Completed -> download.bytesTotal.takeIf { it > 0 }?.let(::formatBytes)
            download.bytesTotal > 0 -> str(R.string.bytes_of, formatBytes(download.bytesDone), formatBytes(download.bytesTotal))
            download.bytesDone > 0 -> formatBytes(download.bytesDone)
            else -> null
        },
        download.bytesPerSecond.takeIf { it > 0 && download.status == DownloadStatus.Downloading }?.let { formatBytes(it) + "/s" },
    ).joinToString(" · ")
}

@Composable
private fun ActionButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, filled: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    val tint = if (filled) Neon.Night else Neon.Text
    Row(
        modifier.neonClickable(shape, onClick = onClick)
            .background(if (filled) Neon.Cyan else Neon.PanelHigh, shape)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.padding(end = 8.dp))
        Text(label, color = tint, style = MaterialTheme.typography.labelLarge)
    }
}

/**
 * Asked at a console's first packed download: unpack such games, or keep them packed? The
 * recommended answer is on the confirm button with the reason above it; Back decides another
 * time and goes by the recommendation for this one game.
 */
@Composable
fun UnzipQuestionDialog(systemName: String, advice: UnzipAdvice.Advice, onAnswer: (Boolean?) -> Unit) {
    val reason = when (advice.reason) {
        UnzipAdvice.Reason.ArcadeSet -> str(R.string.unzip_reason_arcade)
        UnzipAdvice.Reason.RarNeedsUnpacking -> str(R.string.unzip_reason_rar)
        UnzipAdvice.Reason.HoldsDiscFiles -> str(R.string.unzip_reason_disc_files)
        UnzipAdvice.Reason.EmulatorNeedsFiles -> str(R.string.unzip_reason_emulator_needs, advice.emulator.orEmpty())
        UnzipAdvice.Reason.ConsoleNeedsFiles -> str(R.string.unzip_reason_console_needs)
        UnzipAdvice.Reason.EmulatorOpensPacked -> str(R.string.unzip_reason_emulator_opens, advice.emulator.orEmpty())
        UnzipAdvice.Reason.ConsoleOpensPacked -> str(R.string.unzip_reason_console_opens)
    }
    val unpack = str(R.string.action_unpack)
    val keep = str(R.string.action_keep_packed)
    NeonPopup(
        str(R.string.unzip_ask_title, systemName), onDismiss = { onAnswer(null) },
        confirm = PopupChoice(PadButton.A, str(R.string.recommended, if (advice.unpack) unpack else keep)) { onAnswer(advice.unpack) },
        extras = listOf(PopupChoice(PadButton.X, if (advice.unpack) keep else unpack) { onAnswer(!advice.unpack) }),
        backLabel = str(R.string.action_not_now),
        text = reason + "\n" + str(R.string.unzip_ask_later),
        maxWidth = 600.dp,
    )
}

/** "3 h 20 min", or "45 min" under an hour. */
@Composable
private fun playedFor(ms: Long): String {
    val minutes = (ms / 60_000).toInt()
    return if (minutes >= 60) str(R.string.duration_hours, minutes / 60, minutes % 60) else str(R.string.duration_minutes, minutes)
}

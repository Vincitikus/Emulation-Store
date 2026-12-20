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
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.vincitikus.emulationstore.AppContainer
import com.vincitikus.emulationstore.R
import com.vincitikus.emulationstore.data.db.DownloadEntity
import com.vincitikus.emulationstore.data.db.DownloadStatus
import com.vincitikus.emulationstore.data.download.RomStorage
import com.vincitikus.emulationstore.data.download.formatBytes
import com.vincitikus.emulationstore.data.library.GameBadges
import com.vincitikus.emulationstore.data.library.GameCopy
import com.vincitikus.emulationstore.data.library.Library
import com.vincitikus.emulationstore.data.library.LibraryGame
import com.vincitikus.emulationstore.data.library.Shelf
import com.vincitikus.emulationstore.feedback.Tones.Effect
import com.vincitikus.emulationstore.ui.appViewModel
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

    fun download(notOffered: String) {
        val game = ui.value.game ?: return
        viewModelScope.launch {
            if (container.downloads.enqueue(game)) container.feedback.play(Effect.Success)
            else { message.value = notOffered; container.feedback.play(Effect.Error) }
        }
    }

    fun cancel() {
        viewModelScope.launch { container.downloads.cancel(gameKey) }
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
    suspend fun installedFile(): File? = withContext(Dispatchers.IO) {
        val game = ui.value.game ?: return@withContext null
        RomStorage.findInstalled(container.settings.current, game.system, game.fileName)?.takeIf { it.isFile }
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
    val notOffered = str(R.string.detail_no_source)
    val shareTitle = str(R.string.action_share)
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    PadHandler(enabled = !confirmDelete && !shelfPicker) {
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
                    val detail = ui.copies.firstOrNull()?.detail
                    val primary = remember { FocusRequester() }
                    LaunchedEffect(Unit) { runCatching { primary.requestFocus() } }
                    Row(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
                        Column(Modifier.width(210.dp).padding(top = 16.dp)) {
                            CoverImage(
                                game.coverUrl, game.title,
                                Modifier.fillMaxWidth().aspectRatio(0.72f).clip(RoundedCornerShape(16.dp)).background(Neon.Panel),
                            )
                        }
                        Column(
                            Modifier.weight(1f).padding(start = 20.dp).verticalScroll(rememberScrollState()).padding(top = 16.dp, bottom = 70.dp),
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
                            if (download != null && (download.status.isActive || download.status == DownloadStatus.Failed)) {
                                DownloadProgress(download)
                            }
                            FlowRow(
                                Modifier.padding(top = 14.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                when {
                                    download?.status?.isActive == true ->
                                        ActionButton(Icons.Filled.Close, str(R.string.action_cancel), Modifier.focusRequester(primary), filled = true) { vm.cancel() }
                                    installed ->
                                        ActionButton(Icons.Filled.Delete, str(R.string.action_delete), Modifier.focusRequester(primary)) { confirmDelete = true }
                                    game.downloadable -> ActionButton(
                                        if (download?.status == DownloadStatus.Failed) Icons.Filled.Refresh else Icons.Filled.Download,
                                        str(if (download?.status == DownloadStatus.Failed) R.string.action_retry else R.string.action_download),
                                        Modifier.focusRequester(primary), filled = true,
                                    ) { vm.download(notOffered) }
                                }
                                ActionButton(
                                    if (favorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                                    str(if (favorite) R.string.action_unfavorite else R.string.action_favorite),
                                    if (!installed && !game.downloadable && download?.status?.isActive != true) Modifier.focusRequester(primary) else Modifier,
                                ) { vm.toggleFavorite() }
                                ActionButton(Icons.Filled.Bookmarks, str(R.string.action_shelves)) { shelfPicker = true }
                                if (installed && !game.isFolder) ActionButton(Icons.Filled.Share, shareTitle) {
                                    scope.launch { vm.installedFile()?.let { runCatching { shareFile(context, it, shareTitle) } } }
                                }
                            }
                            ui.message?.let { Text(it, color = Neon.Error, modifier = Modifier.padding(top = 8.dp)) }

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
                Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp),
            )
        }
    }

    if (confirmDelete && game != null) ConfirmDialog(
        str(R.string.delete_title), str(R.string.delete_text, game.title), str(R.string.action_delete),
        onConfirm = { confirmDelete = false; vm.delete() }, onDismiss = { confirmDelete = false }, destructive = true,
    )
    if (shelfPicker) AlertDialog(
        onDismissRequest = { shelfPicker = false },
        title = { Text(str(R.string.action_shelves)) },
        text = {
            Column(Modifier.widthIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (ui.shelves.isEmpty()) Text(str(R.string.shelves_none), color = Neon.TextDim)
                ui.shelves.forEach { shelf ->
                    val on = shelf.id in ui.onShelves
                    Text(
                        (if (on) "✓  " else "") + shelf.name,
                        color = if (on) Neon.Cyan else Neon.Text,
                        modifier = Modifier.fillMaxWidth()
                            .neonClickable(RoundedCornerShape(10.dp), zoom = 1.01f) { vm.toggleShelf(shelf.id) }
                            .background(if (on) Neon.Cyan.copy(alpha = 0.14f) else Neon.PanelHigh, RoundedCornerShape(10.dp))
                            .padding(14.dp),
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { shelfPicker = false }) { Text(str(R.string.action_close)) } },
    )
    fullScreenshot?.let { url ->
        androidx.compose.ui.window.Dialog(onDismissRequest = { fullScreenshot = null }) {
            CoverImage(
                url, "",
                Modifier.fillMaxWidth().aspectRatio(16f / 10f).neonClickable(RoundedCornerShape(12.dp)) { fullScreenshot = null }.clip(RoundedCornerShape(12.dp)),
                contentScale = ContentScale.Fit,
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
            color = if (download.status == DownloadStatus.Extracting) Neon.Magenta else Neon.Cyan, trackColor = Neon.PanelHigh,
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
        },
    )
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

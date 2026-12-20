package com.vincitikus.emulationstore.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vincitikus.emulationstore.data.download.DownloadStatus
import com.vincitikus.emulationstore.data.download.formatBytes
import com.vincitikus.emulationstore.data.romm.Rom
import com.vincitikus.emulationstore.ui.Loadable
import com.vincitikus.emulationstore.ui.appViewModel
import com.vincitikus.emulationstore.ui.components.ControllerHints
import com.vincitikus.emulationstore.ui.components.CoverImage
import com.vincitikus.emulationstore.ui.components.Hint
import com.vincitikus.emulationstore.ui.components.LoadingState
import com.vincitikus.emulationstore.ui.components.MessageState
import com.vincitikus.emulationstore.ui.components.NeonTopBar
import com.vincitikus.emulationstore.ui.components.PadButton
import com.vincitikus.emulationstore.ui.components.Pill
import com.vincitikus.emulationstore.ui.components.neonClickable
import com.vincitikus.emulationstore.ui.components.padButton
import com.vincitikus.emulationstore.ui.components.systemLook
import com.vincitikus.emulationstore.ui.theme.Neon
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
fun GameDetailScreen(romId: Int, onOpenGame: (Int) -> Unit, onBack: () -> Unit) {
    val vm = appViewModel(key = "rom-$romId") { c, _ -> GameDetailViewModel(c, romId) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var confirmDelete by remember { mutableStateOf(false) }
    var viewing by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(ui.message) {
        ui.message?.let { snackbar.showSnackbar(it); vm.messageShown() }
    }

    Box(
        Modifier.fillMaxSize().background(Neon.Night).onPreviewKeyEvent { event ->
            when (event.padButton()) {
                PadButton.Y -> { vm.toggleFavorite(); true }
                else -> false
            }
        },
    ) {
        when (val state = ui.rom) {
            Loadable.Loading -> Column { NeonTopBar("", onBack = onBack); LoadingState() }
            is Loadable.Failed -> Column { NeonTopBar("", onBack = onBack); MessageState(state.message, "Try again", vm::load) }
            is Loadable.Ready -> {
                CoverImage(ui.coverUrl, "", Modifier.fillMaxSize().blur(40.dp))
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Neon.Night.copy(alpha = 0.75f), Neon.Night))))
                Column(Modifier.fillMaxSize()) {
                    NeonTopBar(state.value.title, onBack = onBack, subtitle = state.value.platformDisplayName)
                    DetailBody(
                        rom = state.value, ui = ui,
                        onDownload = vm::download, onCancel = { vm.cancel() }, onRetry = { vm.retry() },
                        onDelete = { confirmDelete = true }, onFavorite = { vm.toggleFavorite() },
                        onOpenGame = onOpenGame, onScreenshot = { viewing = it },
                    )
                }
            }
        }
        ControllerHints(
            listOf(Hint("A", "Select"), Hint("B", "Back"), Hint("Y", "Favorite")),
            modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
        )
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 64.dp))
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete from this device?") },
            text = { Text(ui.installedPath ?: "") },
            confirmButton = {
                Button(onClick = { confirmDelete = false; vm.delete() }, colors = ButtonDefaults.buttonColors(containerColor = Neon.Error)) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Keep") } },
        )
    }
    viewing?.let { url ->
        AlertDialog(
            onDismissRequest = { viewing = null },
            confirmButton = { TextButton(onClick = { viewing = null }) { Text("Close") } },
            text = { CoverImage(url, "Screenshot", Modifier.fillMaxWidth().aspectRatio(4f / 3f), androidx.compose.ui.layout.ContentScale.Fit) },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailBody(
    rom: Rom,
    ui: DetailUi,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onDelete: () -> Unit,
    onFavorite: () -> Unit,
    onOpenGame: (Int) -> Unit,
    onScreenshot: (String) -> Unit,
) {
    val primaryFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { primaryFocus.requestFocus() } }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth > 700.dp
        val coverWidth = if (wide) 260.dp else 180.dp
        val actions: @Composable () -> Unit = {
            Column(Modifier.width(coverWidth), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ActionButton(ui, onDownload, onCancel, onRetry, onDelete, Modifier.fillMaxWidth().focusRequester(primaryFocus))
                OutlinedButton(onClick = onFavorite, modifier = Modifier.fillMaxWidth()) {
                    Icon(if (ui.favorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, null, tint = Neon.Magenta)
                    Text(if (ui.favorite) "  Favorited" else "  Favorite")
                }
            }
        }
        val cover: @Composable () -> Unit = {
            CoverImage(
                ui.coverUrl, rom.title,
                Modifier.width(coverWidth).aspectRatio(0.72f).clip(RoundedCornerShape(16.dp)),
            )
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
            if (wide) {
                Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) { cover(); actions() }
                    Column(Modifier.weight(1f)) { Info(rom); Media(rom, ui, onOpenGame, onScreenshot) }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    cover()
                    Column(Modifier.weight(1f)) { Info(rom) }
                }
                Spacer(Modifier.height(16.dp))
                actions()
                Media(rom, ui, onOpenGame, onScreenshot)
            }
            Spacer(Modifier.height(80.dp))
        }
    }
}

@Composable
private fun ActionButton(
    ui: DetailUi,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier,
) {
    val dl = ui.download
    when {
        dl != null && dl.status.isActive -> Column(modifier) {
            Button(onClick = onCancel, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Neon.PanelHigh, contentColor = Neon.Text)) {
                Icon(Icons.Filled.Stop, null)
                Text(
                    when (dl.status) {
                        DownloadStatus.Queued -> "  Queued · Cancel"
                        DownloadStatus.Extracting -> "  Extracting…"
                        else -> "  ${(dl.progress * 100).toInt()}% · Cancel"
                    },
                )
            }
            LinearProgressIndicator(
                progress = { dl.progress }, color = Neon.Cyan, trackColor = Neon.PanelHigh,
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(5.dp).clip(CircleShape),
            )
        }
        ui.installed -> Button(onClick = onDelete, modifier = modifier, colors = ButtonDefaults.buttonColors(containerColor = Neon.Error.copy(alpha = 0.85f))) {
            Icon(Icons.Filled.Delete, null); Text("  Delete")
        }
        dl?.status == DownloadStatus.Failed -> Column(modifier) {
            Button(onClick = onRetry, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Filled.Refresh, null); Text("  Retry download") }
            Text(dl.error ?: "", color = Neon.Error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
        }
        else -> Button(onClick = onDownload, modifier = modifier) { Icon(Icons.Filled.Download, null); Text("  Download") }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Info(rom: Rom) {
    val look = systemLook(rom.platformSlug, rom.platformFsSlug, rom.platformDisplayName)
    val meta = rom.metadatum
    Text(rom.title, style = MaterialTheme.typography.headlineMedium)
    Spacer(Modifier.height(8.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Pill(rom.platformDisplayName.ifBlank { look.short }, look.color)
        meta?.genres?.take(4)?.forEach { Pill(it, Neon.Violet) }
        meta?.ageRatings?.take(2)?.forEach { Pill(it, Color(0xFFFFC857)) }
        meta?.playerCount?.takeIf { it.isNotBlank() }?.let { Pill("$it players", Neon.TextDim) }
        meta?.averageRating?.let { Pill("★ %.0f".format(it), Neon.Cyan) }
    }
    Spacer(Modifier.height(10.dp))
    val facts = buildList {
        meta?.firstReleaseDate?.let {
            add("Released " + DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC)))
        }
        rom.developer?.let { add(it) }
        rom.publisher?.let { add(it) }
        if (rom.regions.isNotEmpty()) add(rom.regions.joinToString(", "))
        if (rom.languages.isNotEmpty()) add(rom.languages.joinToString(", "))
        rom.revision?.takeIf { it.isNotBlank() }?.let { add("Rev $it") }
        if (rom.sizeBytes > 0) add(formatBytes(rom.sizeBytes))
        add(rom.fsName)
    }
    Text(facts.joinToString("  ·  "), color = Neon.TextDim, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun Media(rom: Rom, ui: DetailUi, onOpenGame: (Int) -> Unit, onScreenshot: (String) -> Unit) {
    rom.summary?.takeIf { it.isNotBlank() }?.let {
        Spacer(Modifier.height(16.dp))
        Text(it, style = MaterialTheme.typography.bodyLarge, color = Neon.Text)
    }
    if (ui.screenshots.isNotEmpty()) {
        SectionTitle("Screenshots")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ui.screenshots.forEach { url ->
                Box(
                    Modifier.height(130.dp).aspectRatio(4f / 3f)
                        .neonClickable(RoundedCornerShape(10.dp)) { onScreenshot(url) }
                        .clip(RoundedCornerShape(10.dp)),
                ) { CoverImage(url, "Screenshot", Modifier.fillMaxSize()) }
            }
        }
    }
    if (rom.siblings.isNotEmpty()) {
        SectionTitle("Other versions")
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            rom.siblings.forEach { sibling ->
                Text(
                    sibling.fsNameNoExt ?: sibling.name ?: "#${sibling.id}",
                    modifier = Modifier.fillMaxWidth()
                        .neonClickable(RoundedCornerShape(10.dp), zoom = 1.01f) { onOpenGame(sibling.id) }
                        .background(Neon.Panel, RoundedCornerShape(10.dp))
                        .padding(14.dp),
                )
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text.uppercase(), color = Neon.Magenta, style = MaterialTheme.typography.labelLarge,
        modifier = Modifier.padding(top = 24.dp, bottom = 10.dp),
    )
}

package com.vincitikus.emulationstore.ui.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vincitikus.emulationstore.R
import com.vincitikus.emulationstore.data.db.DownloadEntity
import com.vincitikus.emulationstore.data.db.DownloadStatus
import com.vincitikus.emulationstore.data.download.Heat
import com.vincitikus.emulationstore.ui.LocalContainer
import com.vincitikus.emulationstore.ui.components.ControllerHints
import com.vincitikus.emulationstore.ui.components.CoverImage
import com.vincitikus.emulationstore.ui.components.Hint
import com.vincitikus.emulationstore.ui.components.MessageState
import com.vincitikus.emulationstore.ui.components.NeonTopBar
import com.vincitikus.emulationstore.ui.components.PadButton
import com.vincitikus.emulationstore.ui.components.PadHandler
import com.vincitikus.emulationstore.ui.components.neonClickable
import com.vincitikus.emulationstore.ui.detail.downloadLine
import com.vincitikus.emulationstore.ui.str
import com.vincitikus.emulationstore.ui.theme.Neon
import kotlinx.coroutines.launch

@Composable
fun DownloadsScreen(onBack: () -> Unit, onOpenGame: (String) -> Unit) {
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    val items by container.downloads.all.collectAsState()
    // Running items first, then waiting ones, then the history.
    val sorted = items.sortedBy {
        when (it.status) {
            DownloadStatus.Downloading, DownloadStatus.Extracting -> 0
            DownloadStatus.Queued, DownloadStatus.Paused -> 1
            else -> 2
        }
    }
    val clear = { scope.launch { container.downloads.clearFinished() }; Unit }
    val heat by container.thermal.heat.collectAsState()
    val anyActive = items.any { it.status.isActive }
    val anyPaused = items.any { it.status == DownloadStatus.Paused }
    // One button for the whole list: it pauses while anything is running, and resumes otherwise.
    val pauseOrResume = {
        scope.launch { if (anyActive) container.downloads.pauseAll() else container.downloads.resumeAll() }
        Unit
    }
    PadHandler {
        if (it == PadButton.X) clear()
        if (it == PadButton.Y && (anyActive || anyPaused)) pauseOrResume()
    }

    Column(Modifier.fillMaxSize()) {
        NeonTopBar(
            title = str(R.string.downloads_title), onBack = onBack,
            actions = {
                if (anyActive) IconButton(onClick = pauseOrResume) { Icon(Icons.Filled.Pause, str(R.string.downloads_pause_all)) }
                else if (anyPaused) IconButton(onClick = pauseOrResume) { Icon(Icons.Filled.PlayArrow, str(R.string.downloads_resume_all), tint = Neon.Cyan) }
                if (items.any { !it.status.isActive && it.status != DownloadStatus.Paused }) IconButton(onClick = clear) { Icon(Icons.Filled.DeleteSweep, str(R.string.downloads_clear)) }
            },
        )
        if (heat != Heat.Fine && anyActive) {
            Text(
                str(if (heat == Heat.Waiting) R.string.downloads_too_hot else R.string.downloads_hot),
                color = Neon.Magenta, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 18.dp, top = 6.dp),
            )
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (sorted.isEmpty()) MessageState(str(R.string.downloads_empty))
            else LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 40.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(sorted, key = { it.gameKey }) { item ->
                    DownloadRow(
                        item,
                        // A BIOS file has no game page to open.
                        onOpen = { if (!item.isBios && !item.isExtra) onOpenGame(item.gameKey) },
                        onCancel = { scope.launch { container.downloads.cancel(item.gameKey) } },
                        onPause = { scope.launch { container.downloads.pause(item.gameKey) } },
                        onRetry = { scope.launch { container.downloads.retry(item.gameKey) } },
                        onRemove = { scope.launch { container.downloads.remove(item.gameKey) } },
                    )
                }
            }
            ControllerHints(
                listOfNotNull(
                    Hint(PadButton.A, str(R.string.hint_open)),
                    if (anyActive) Hint(PadButton.Y, str(R.string.downloads_pause_all)) else if (anyPaused) Hint(PadButton.Y, str(R.string.downloads_resume_all)) else null,
                    Hint(PadButton.X, str(R.string.downloads_clear)), Hint(PadButton.B, str(R.string.action_back)),
                ),
                Modifier.align(Alignment.BottomCenter).padding(bottom = 2.dp),
            )
        }
    }
}

@Composable
private fun DownloadRow(item: DownloadEntity, onOpen: () -> Unit, onCancel: () -> Unit, onPause: () -> Unit, onRetry: () -> Unit, onRemove: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier.fillMaxWidth().neonClickable(shape, zoom = 1.01f, onClick = onOpen).background(Neon.Panel, shape).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverImage(item.cover, "", Modifier.height(64.dp).aspectRatio(0.72f).clip(RoundedCornerShape(8.dp)).background(Neon.PanelHigh))
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
            Text(
                item.systemName + " · " + downloadLine(item), maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = if (item.status == DownloadStatus.Failed) Neon.Error else Neon.TextDim, style = MaterialTheme.typography.bodySmall,
            )
            if (item.status == DownloadStatus.Paused && item.bytesTotal > 0) {
                LinearProgressIndicator(
                    progress = { item.progress }, color = Neon.TextDim, trackColor = Neon.PanelHigh,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(4.dp).clip(CircleShape),
                )
            }
            if (item.status.isActive) {
                val color = if (item.status == DownloadStatus.Extracting) Neon.Magenta else Neon.Cyan
                val bar = Modifier.fillMaxWidth().padding(top = 6.dp).height(4.dp).clip(CircleShape)
                if (item.bytesTotal > 0) LinearProgressIndicator(progress = { item.progress }, color = color, trackColor = Neon.PanelHigh, modifier = bar)
                else LinearProgressIndicator(color = color, trackColor = Neon.PanelHigh, modifier = bar)
            }
        }
        when {
            item.status.isActive -> {
                IconButton(onClick = onPause) { Icon(Icons.Filled.Pause, str(R.string.action_pause)) }
                IconButton(onClick = onCancel) { Icon(Icons.Filled.Close, str(R.string.action_cancel)) }
            }
            item.status == DownloadStatus.Paused -> {
                IconButton(onClick = onRetry) { Icon(Icons.Filled.PlayArrow, str(R.string.action_resume), tint = Neon.Cyan) }
                IconButton(onClick = onRemove) { Icon(Icons.Filled.Close, str(R.string.action_remove)) }
            }
            item.status == DownloadStatus.Failed || item.status == DownloadStatus.Cancelled -> {
                IconButton(onClick = onRetry) { Icon(Icons.Filled.Refresh, str(R.string.action_retry), tint = Neon.Cyan) }
                IconButton(onClick = onRemove) { Icon(Icons.Filled.Close, str(R.string.action_remove)) }
            }
            else -> IconButton(onClick = onRemove) { Icon(Icons.Filled.Close, str(R.string.action_remove)) }
        }
    }
}

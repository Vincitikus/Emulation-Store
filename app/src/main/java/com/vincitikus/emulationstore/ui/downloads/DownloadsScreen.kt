package com.vincitikus.emulationstore.ui.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vincitikus.emulationstore.EmulationStoreApp
import com.vincitikus.emulationstore.data.download.DownloadEntity
import com.vincitikus.emulationstore.data.download.DownloadStatus
import com.vincitikus.emulationstore.data.download.formatBytes
import com.vincitikus.emulationstore.ui.components.ControllerHints
import com.vincitikus.emulationstore.ui.components.CoverImage
import com.vincitikus.emulationstore.ui.components.Hint
import com.vincitikus.emulationstore.ui.components.MessageState
import com.vincitikus.emulationstore.ui.components.NeonTopBar
import com.vincitikus.emulationstore.ui.components.neonClickable
import com.vincitikus.emulationstore.ui.theme.Neon
import kotlinx.coroutines.launch

/** The download queue: active items first, then finished ones. Tapping an item opens the game. */
@Composable
fun DownloadsScreen(onOpenGame: (Int) -> Unit, onBack: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val repo = (context.applicationContext as EmulationStoreApp).container.downloads
    val items by repo.all.collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()
    val sorted = items.sortedWith(compareByDescending<DownloadEntity> { it.status.isActive }.thenByDescending { it.updatedAt })
    val activeCount = items.count { it.status.isActive }

    Box(Modifier.fillMaxSize().background(Neon.Night)) {
        Column(Modifier.fillMaxSize()) {
            NeonTopBar("Downloads", onBack = onBack, subtitle = if (activeCount > 0) "$activeCount active" else null) {
                IconButton(onClick = { scope.launch { repo.clearFinished() } }) { Icon(Icons.Filled.DeleteSweep, "Clear finished") }
            }
            if (sorted.isEmpty()) {
                MessageState("Nothing downloading. Open a game and press Download.")
            } else LazyColumn(
                contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 80.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(sorted, key = { it.romId }) { item ->
                    DownloadRow(
                        item,
                        onOpen = { onOpenGame(item.romId) },
                        onCancel = { scope.launch { repo.cancel(item.romId) } },
                        onRetry = { scope.launch { repo.retry(item.romId) } },
                        onRemove = { scope.launch { repo.remove(item.romId) } },
                    )
                }
            }
        }
        ControllerHints(listOf(Hint("A", "Open"), Hint("B", "Back")), Modifier.align(Alignment.BottomCenter).padding(16.dp))
    }
}

@Composable
private fun DownloadRow(item: DownloadEntity, onOpen: () -> Unit, onCancel: () -> Unit, onRetry: () -> Unit, onRemove: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier.fillMaxWidth().neonClickable(shape, zoom = 1.01f, onClick = onOpen).background(Neon.Panel, shape).padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CoverImage(item.coverUrl, item.title, Modifier.size(56.dp).clip(RoundedCornerShape(10.dp)))
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                Text(
                    "${item.platformName}  ·  ${statusText(item)}",
                    color = statusColor(item.status), style = MaterialTheme.typography.bodySmall,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
            when {
                item.status.isActive -> IconButton(onClick = onCancel) { Icon(Icons.Filled.Stop, "Cancel", tint = Neon.Error) }
                item.status == DownloadStatus.Failed || item.status == DownloadStatus.Cancelled ->
                    IconButton(onClick = onRetry) { Icon(Icons.Filled.Refresh, "Retry", tint = Neon.Cyan) }
                else -> {}
            }
            if (!item.status.isActive) IconButton(onClick = onRemove) { Icon(Icons.Filled.Close, "Remove from list", tint = Neon.TextDim) }
        }
        if (item.status == DownloadStatus.Downloading || item.status == DownloadStatus.Extracting) {
            LinearProgressIndicator(
                progress = { item.progress },
                color = if (item.status == DownloadStatus.Extracting) Neon.Magenta else Neon.Cyan,
                trackColor = Neon.PanelHigh,
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp).height(5.dp).clip(CircleShape),
            )
        }
    }
}

private fun statusText(item: DownloadEntity): String = when (item.status) {
    DownloadStatus.Queued -> "Queued"
    DownloadStatus.Downloading ->
        if (item.bytesTotal > 0) "${formatBytes(item.bytesDone)} of ${formatBytes(item.bytesTotal)}" else "Downloading ${formatBytes(item.bytesDone)}"
    DownloadStatus.Extracting -> "Extracting"
    DownloadStatus.Completed -> "Done · ${item.targetPath}"
    DownloadStatus.Failed -> item.error ?: "Failed"
    DownloadStatus.Cancelled -> "Cancelled"
}

private fun statusColor(status: DownloadStatus) = when (status) {
    DownloadStatus.Completed -> Neon.Success
    DownloadStatus.Failed -> Neon.Error
    DownloadStatus.Cancelled -> Neon.TextDim
    else -> Neon.Cyan
}

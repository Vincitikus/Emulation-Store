package com.vincitikus.emulationstore.ui.bios

import com.vincitikus.emulationstore.ui.components.PopupFocus
import com.vincitikus.emulationstore.ui.components.NeonPopup
import com.vincitikus.emulationstore.ui.components.PopupChoice
import com.vincitikus.emulationstore.ui.components.PadButton
import com.vincitikus.emulationstore.ui.components.ConfirmDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Downloading
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vincitikus.emulationstore.R
import com.vincitikus.emulationstore.data.bios.BiosFile
import com.vincitikus.emulationstore.data.bios.BiosState
import com.vincitikus.emulationstore.data.bios.BiosStatus
import com.vincitikus.emulationstore.data.db.DownloadStatus
import com.vincitikus.emulationstore.data.download.formatBytes
import com.vincitikus.emulationstore.ui.components.neonClickable
import com.vincitikus.emulationstore.ui.str
import com.vincitikus.emulationstore.ui.theme.Neon

/**
 * A console's BIOS files in a popup, each with its size and whether it is on this device. One
 * press on a missing file calls [onDownload] with it; "Download All" on the X button passes every
 * missing one, and "Put In Place" on the Y button opens the emulators the files can be handed to.
 * The popup stays open so the states can be watched changing.
 */
@Composable
fun BiosFilesDialog(files: List<BiosStatus>, onDownload: (List<BiosFile>) -> Unit, onPlace: (() -> Unit)? = null, onDismiss: () -> Unit) {
    val first = remember { FocusRequester() }
    val missing = files.filter { it.state == BiosState.Missing }.map { it.file }
    NeonPopup(
        str(R.string.bios_files), onDismiss,
        confirm = PopupChoice(PadButton.A, str(R.string.action_download)),
        extras = listOfNotNull(
            if (missing.isEmpty()) null else PopupChoice(PadButton.X, str(R.string.download_all), Neon.Cyan) { onDownload(missing) },
            onPlace?.let { PopupChoice(PadButton.Y, str(R.string.extras_install), onClick = it) },
        ),
        text = if (missing.isEmpty()) null else pluralStringResource(R.plurals.bios_missing_count, missing.size, missing.size),
        maxWidth = 560.dp,
    ) {
        PopupFocus(first)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            files.forEachIndexed { index, status ->
                val look = stateLook(status)
                BiosEntry(
                    look.icon, status.file.fileName,
                    listOfNotNull(status.file.sizeBytes.takeIf { it > 0 }?.let(::formatBytes), look.label).joinToString(" · "),
                    tint = look.tint, detailColor = look.detailColor, fill = Neon.Text.copy(alpha = 0.07f),
                    modifier = if (index == 0) Modifier.focusRequester(first) else Modifier,
                ) { if (status.state == BiosState.Missing) onDownload(listOf(status.file)) }
            }
        }
    }
}

/**
 * Asks whether the console's missing BIOS files should be downloaded along with the game that
 * was just queued. Leaving the popup any other way counts as "Not Now".
 */
@Composable
fun BiosOfferDialog(offer: BiosOffer, onDownload: () -> Unit, onNotNow: () -> Unit) {
    ConfirmDialog(
        str(R.string.bios_offer_title),
        pluralStringResource(R.plurals.bios_offer_text, offer.files.size, offer.files.size, offer.systemName),
        str(R.string.action_download), onConfirm = onDownload, onDismiss = onNotNow,
        dismissLabel = str(R.string.action_not_now),
    )
}

private class StateLook(val icon: ImageVector, val tint: Color, val detailColor: Color, val label: String)

@Composable
private fun stateLook(status: BiosStatus): StateLook = when (status.state) {
    BiosState.Installed -> StateLook(Icons.Filled.CheckCircle, Neon.Success, Neon.Success, str(R.string.tab_installed))
    BiosState.Downloading -> StateLook(
        Icons.Filled.Downloading, Neon.Cyan, Neon.Cyan,
        if (status.download?.status == DownloadStatus.Queued) str(R.string.status_queued)
        else str(R.string.status_downloading) + " " + ((status.download?.progress ?: 0f) * 100).toInt() + "%",
    )
    // A failed download is still a missing file; its reason says what to fix before trying again.
    BiosState.Missing -> StateLook(
        Icons.Filled.Download, Neon.Text, if (status.failure != null) Neon.Error else Neon.TextDim,
        status.failure ?: str(R.string.bios_missing),
    )
}

/** Why the last download of this file failed, when it did. */
private val BiosStatus.failure: String? get() = download?.takeIf { it.status == DownloadStatus.Failed }?.error

@Composable
private fun BiosEntry(icon: ImageVector, label: String, detail: String, tint: Color, detailColor: Color, fill: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier.fillMaxWidth().neonClickable(shape, zoom = 1.01f, onClick = onClick).background(fill, shape).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
        Column(Modifier.padding(start = 12.dp)) {
            Text(label, color = Neon.Text, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, color = detailColor, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

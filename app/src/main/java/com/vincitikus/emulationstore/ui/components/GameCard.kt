package com.vincitikus.emulationstore.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vincitikus.emulationstore.data.download.DownloadStatus
import com.vincitikus.emulationstore.ui.games.GameEntry
import com.vincitikus.emulationstore.ui.theme.Neon

/** A cover tile in the games grid, with system tag, installed tick, favourite heart and live progress. */
@Composable
fun GameCard(entry: GameEntry, showSystem: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier
            .aspectRatio(0.72f)
            .neonClickable(shape, onClick = onClick)
            .clip(shape)
            .background(Neon.Panel),
    ) {
        CoverImage(entry.coverUrl, entry.rom.title, Modifier.fillMaxSize())
        Box(
            Modifier.fillMaxWidth().height(90.dp).align(Alignment.BottomCenter)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Neon.Night.copy(alpha = 0.95f)))),
        )
        Column(Modifier.align(Alignment.BottomStart).padding(10.dp)) {
            Text(
                entry.rom.title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelLarge, color = Neon.Text,
            )
            val dl = entry.download
            if (dl != null && dl.status.isActive) {
                LinearProgressIndicator(
                    progress = { dl.progress },
                    color = if (dl.status == DownloadStatus.Extracting) Neon.Magenta else Neon.Cyan,
                    trackColor = Neon.PanelHigh,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(4.dp).clip(CircleShape),
                )
            }
        }
        if (showSystem) {
            val look = systemLook(entry.rom.platformSlug, entry.rom.platformFsSlug, entry.rom.platformDisplayName)
            Pill(look.short, look.color, Modifier.align(Alignment.TopStart).padding(8.dp))
        }
        Column(Modifier.align(Alignment.TopEnd).padding(8.dp), horizontalAlignment = Alignment.End) {
            if (entry.installed) StatusDot { Icon(Icons.Filled.CheckCircle, "Installed", tint = Neon.Success, modifier = Modifier.size(18.dp)) }
            if (entry.favorite) StatusDot { Icon(Icons.Filled.Favorite, "Favorite", tint = Neon.Magenta, modifier = Modifier.size(18.dp)) }
        }
    }
}

@Composable
private fun StatusDot(content: @Composable () -> Unit) {
    Box(
        Modifier.padding(bottom = 4.dp).background(Neon.Night.copy(alpha = 0.75f), CircleShape).padding(4.dp),
    ) { content() }
}

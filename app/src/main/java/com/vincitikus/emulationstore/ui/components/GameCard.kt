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
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vincitikus.emulationstore.R
import com.vincitikus.emulationstore.data.db.DownloadStatus
import com.vincitikus.emulationstore.data.library.GameBadges
import com.vincitikus.emulationstore.data.library.LibraryGame
import com.vincitikus.emulationstore.ui.str
import com.vincitikus.emulationstore.ui.theme.Neon

/**
 * A cover tile in a games grid, with system tag, source badge, installed tick, favourite heart
 * and live download progress.
 */
@Composable
fun GameCard(
    game: LibraryGame,
    badges: GameBadges,
    showSystem: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    sourceBadge: String? = null,
    onFocused: () -> Unit = {},
    /** While games are being picked: whether this one is. Null outside of picking. */
    picked: Boolean? = null,
) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier
            .aspectRatio(0.72f)
            .onFocusChanged { if (it.isFocused) onFocused() }
            .neonClickable(shape, onClick = onClick)
            .clip(shape)
            .background(Neon.Panel),
    ) {
        CoverImage(game.coverUrl, "", Modifier.fillMaxSize())
        Box(
            Modifier.fillMaxWidth().height(90.dp).align(Alignment.BottomCenter)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Neon.Night.copy(alpha = 0.95f)))),
        )
        Column(Modifier.align(Alignment.BottomStart).padding(10.dp)) {
            if (sourceBadge != null) Pill(sourceBadge, Neon.Violet, Modifier.padding(bottom = 4.dp))
            Text(
                game.title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelLarge, color = Neon.Text,
            )
            val dl = badges.download(game)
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
            val look = systemLook(game.system, game.systemName)
            Pill(look.short, look.color, Modifier.align(Alignment.TopStart).padding(8.dp).background(Neon.Night.copy(alpha = 0.7f), RoundedCornerShape(50)))
        }
        if (picked != null) {
            Box(Modifier.align(Alignment.TopStart).padding(8.dp).background(Neon.Night.copy(alpha = 0.75f), CircleShape).padding(3.dp)) {
                Icon(
                    if (picked) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked, null,
                    tint = if (picked) Neon.Cyan else Neon.TextDim, modifier = Modifier.size(22.dp),
                )
            }
        }
        Column(Modifier.align(Alignment.TopEnd).padding(8.dp), horizontalAlignment = Alignment.End) {
            if (badges.isInstalled(game)) StatusDot { Icon(Icons.Filled.CheckCircle, str(R.string.tab_installed), tint = Neon.Success, modifier = Modifier.size(18.dp)) }
            if (badges.isFavorite(game)) StatusDot { Icon(Icons.Filled.Favorite, str(R.string.tab_favorites), tint = Neon.Magenta, modifier = Modifier.size(18.dp)) }
        }
    }
}

@Composable
private fun StatusDot(content: @Composable () -> Unit) {
    Box(
        Modifier.padding(bottom = 4.dp).background(Neon.Night.copy(alpha = 0.75f), CircleShape).padding(4.dp),
    ) { content() }
}

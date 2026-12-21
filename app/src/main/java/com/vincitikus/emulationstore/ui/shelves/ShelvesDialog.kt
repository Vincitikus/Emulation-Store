package com.vincitikus.emulationstore.ui.shelves

import com.vincitikus.emulationstore.ui.components.PopupFocus
import com.vincitikus.emulationstore.ui.components.NeonPopup
import com.vincitikus.emulationstore.ui.components.PopupChoice
import com.vincitikus.emulationstore.ui.components.PadButton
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
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Check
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vincitikus.emulationstore.R
import com.vincitikus.emulationstore.data.library.Shelf
import com.vincitikus.emulationstore.ui.components.neonClickable
import com.vincitikus.emulationstore.ui.str
import com.vincitikus.emulationstore.ui.theme.Neon

/**
 * The list of the user's shelves in a popup. One press on a shelf calls [onPick]; the caller acts
 * on it and closes the popup, so there is nothing to confirm afterwards. Shelves in [checked] are
 * ticked, and [onCreate] adds a "Create Shelf" choice on the X button.
 */
@Composable
fun ShelvesDialog(
    shelves: List<Shelf>,
    onPick: (Shelf) -> Unit,
    onDismiss: () -> Unit,
    checked: Set<String> = emptySet(),
    emptyText: String? = null,
    onCreate: (() -> Unit)? = null,
) {
    val first = remember { FocusRequester() }
    NeonPopup(
        str(R.string.action_shelves), onDismiss,
        confirm = PopupChoice(PadButton.A, str(R.string.action_select)).takeIf { shelves.isNotEmpty() },
        extras = listOfNotNull(onCreate?.let { PopupChoice(PadButton.X, str(R.string.shelf_create), Neon.Cyan, it) }),
        text = emptyText.takeIf { shelves.isEmpty() },
        maxWidth = 540.dp,
        content = if (shelves.isEmpty()) null else ({
            PopupFocus(first)
            Column(Modifier.verticalScroll(rememberScrollState()).padding(4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                shelves.forEachIndexed { index, shelf ->
                    val on = shelf.id in checked
                    ShelfEntry(
                        if (on) Icons.Filled.Check else Icons.Filled.Bookmarks, shelf.name,
                        tint = if (on) Neon.Cyan else Neon.Text,
                        fill = if (on) Neon.Cyan.copy(alpha = 0.14f) else Neon.Text.copy(alpha = 0.07f),
                        modifier = if (index == 0) Modifier.focusRequester(first) else Modifier,
                    ) { onPick(shelf) }
                }
            }
        }),
    )
}

@Composable
private fun ShelfEntry(icon: ImageVector, label: String, tint: Color, fill: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier.fillMaxWidth().neonClickable(shape, zoom = 1.01f, onClick = onClick).background(fill, shape).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
        Text(
            label, color = tint, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 12.dp),
        )
    }
}

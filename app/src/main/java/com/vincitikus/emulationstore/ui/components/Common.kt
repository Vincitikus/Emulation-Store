package com.vincitikus.emulationstore.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.input.ImeAction
import com.vincitikus.emulationstore.data.util.AppLog
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.SubcomposeAsyncImage
import com.vincitikus.emulationstore.R
import com.vincitikus.emulationstore.ui.str
import com.vincitikus.emulationstore.ui.theme.Neon

/** The slim bar at the top of a screen: back, a [leading] button or the app's logo, the title with a short detail beside it, then actions. */
@Composable
fun NeonTopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(Modifier.fillMaxWidth().height(TopBarHeight).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (leading != null) Box(Modifier.padding(start = 4.dp)) {
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 36.dp, content = leading)
        } else if (onBack != null) IconButton(onClick = onBack, modifier = Modifier.width(44.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = str(R.string.action_back), modifier = Modifier.size(20.dp))
        } else Image(
            painterResource(R.drawable.app_logo), contentDescription = null,
            modifier = Modifier.padding(start = 14.dp, end = 10.dp).size(22.dp).clip(RoundedCornerShape(5.dp)),
        )
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (subtitle != null) Text(
                subtitle, style = MaterialTheme.typography.labelMedium, color = Neon.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 10.dp),
            )
        }
        // Icons in the bar sit closer together than Material's own 48dp spacing.
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 36.dp) { actions() }
    }
}

private val TopBarHeight = 34.dp

@Composable
fun LoadingState(modifier: Modifier = Modifier, label: String? = null) {
    Column(modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator(color = Neon.Cyan)
        if (label != null) Text(label, color = Neon.TextDim, modifier = Modifier.padding(top = 16.dp), textAlign = TextAlign.Center)
    }
}

@Composable
fun MessageState(message: String, actionLabel: String? = null, onAction: (() -> Unit)? = null, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(message, textAlign = TextAlign.Center, color = Neon.TextDim, style = MaterialTheme.typography.bodyLarge)
        if (actionLabel != null && onAction != null) {
            Button(onClick = onAction, modifier = Modifier.padding(top = 16.dp)) { Text(actionLabel) }
        }
    }
}

/** Cover art with a neon placeholder for games that have none. */
@Composable
fun CoverImage(url: String?, title: String, modifier: Modifier = Modifier, contentScale: ContentScale = ContentScale.Crop) {
    SubcomposeAsyncImage(
        model = url,
        contentDescription = title.ifEmpty { null },
        contentScale = contentScale,
        modifier = modifier,
        loading = { CoverPlaceholder(title) },
        error = { CoverPlaceholder(title) },
    )
}

@Composable
private fun CoverPlaceholder(title: String) {
    Box(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Neon.PanelHigh, Neon.Panel))),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(8.dp)) {
            Icon(Icons.Filled.SportsEsports, contentDescription = null, tint = Neon.Magenta.copy(alpha = 0.7f), modifier = Modifier.size(28.dp))
            if (title.isNotEmpty()) Text(title, maxLines = 3, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelMedium, color = Neon.TextDim)
        }
    }
}

@Composable
fun Pill(text: String, color: Color = Neon.Cyan, modifier: Modifier = Modifier) {
    Row(
        modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.18f)).padding(horizontal = 10.dp, vertical = 4.dp),
    ) { Text(text, color = color, style = MaterialTheme.typography.labelSmall, maxLines = 1) }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), color = Neon.Magenta, style = MaterialTheme.typography.labelLarge, modifier = modifier.padding(top = 14.dp, bottom = 2.dp))
}

/** A settings-style row: icon, title, detail, and an optional control on the right. */
@Composable
fun SettingRow(
    icon: ImageVector,
    title: String,
    detail: String? = null,
    tint: Color = Neon.Cyan,
    modifier: Modifier = Modifier,
    trailing: @Composable (() -> Unit)? = null,
    onClick: () -> Unit = {},
) {
    Row(
        modifier.fillMaxWidth()
            .neonClickable(RoundedCornerShape(14.dp), zoom = 1.01f, onClick = onClick)
            .background(Neon.Panel, RoundedCornerShape(14.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = tint)
        Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (!detail.isNullOrEmpty()) Text(detail, color = Neon.TextDim, style = MaterialTheme.typography.bodySmall)
        }
        trailing?.invoke()
    }
}

@Composable
fun SwitchRow(icon: ImageVector, title: String, detail: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    SettingRow(icon, title, detail, trailing = { Switch(checked = checked, onCheckedChange = null) }) { onChange(!checked) }
}

/** A yes/no question: one press of the confirm button answers yes, one press of back answers no. */
@Composable
fun ConfirmDialog(
    title: String,
    text: String?,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = false,
    dismissLabel: String = str(R.string.action_back),
) {
    NeonPopup(
        title, onDismiss,
        confirm = PopupChoice(PadButton.A, confirmLabel, if (destructive) Neon.Error else Color.Unspecified, onConfirm),
        backLabel = dismissLabel, text = text,
    )
}

/** Asks for one line of text. Saved by the keyboard's Done key, by Start, or by a tap on Save. */
@Composable
fun TextInputDialog(
    title: String,
    initial: String,
    label: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
    hint: String? = null,
) {
    var text by remember { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    NeonPopup(
        title, onDismiss,
        confirm = PopupChoice(PadButton.Start, str(R.string.action_save)) { onSave(text.trim()) },
        backLabel = str(R.string.action_cancel),
    ) {
        PopupFocus(focus)
        OutlinedTextField(
            text, { text = it }, singleLine = true, label = { Text(label) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onSave(text.trim()) }),
            modifier = Modifier.fillMaxWidth().focusRequester(focus),
        )
        if (hint != null) Text(hint, color = Neon.TextDim, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
    }
}

/** Lets the user pick one of a few options: the D-pad moves, the confirm button picks. */
@Composable
fun <T> ChoiceDialog(title: String, options: List<Pair<T, String>>, selected: T?, onPick: (T) -> Unit, onDismiss: () -> Unit) {
    val focus = remember { FocusRequester() }
    val start = options.indexOfFirst { it.first == selected }.coerceAtLeast(0)
    NeonPopup(title, onDismiss, confirm = PopupChoice(PadButton.A, str(R.string.action_select))) {
        PopupFocus(focus)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            options.forEachIndexed { index, (value, label) ->
                PopupOption(label, value == selected, if (index == start) Modifier.focusRequester(focus) else Modifier) {
                    AppLog.info("Popup", "\"$title\": picked \"$label\"")
                    onPick(value)
                }
            }
        }
    }
}

package com.vincitikus.emulationstore.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.vincitikus.emulationstore.R
import com.vincitikus.emulationstore.data.ra.RetroAccountException
import com.vincitikus.emulationstore.data.util.AppLog
import com.vincitikus.emulationstore.ui.LocalContainer
import com.vincitikus.emulationstore.ui.components.NeonPopup
import com.vincitikus.emulationstore.ui.components.PadButton
import com.vincitikus.emulationstore.ui.components.PopupChoice
import com.vincitikus.emulationstore.ui.components.PopupFocus
import com.vincitikus.emulationstore.ui.components.neonClickable
import com.vincitikus.emulationstore.ui.str
import com.vincitikus.emulationstore.ui.theme.Neon
import kotlinx.coroutines.launch

/** What the user typed for a RetroAchievements account, and how saving it is going. */
private class RetroForm(user: String) {
    var user by mutableStateOf(user)
    var key by mutableStateOf("")
    var busy by mutableStateOf(false)
    var error by mutableStateOf<Int?>(null)
    val filled: Boolean get() = user.isNotBlank() && key.isNotBlank()
}

/** The two fields of the account, the line that says where the key is found, and what went wrong. */
@Composable
private fun RetroFields(form: RetroForm, first: FocusRequester, onDone: () -> Unit) {
    val second = remember { FocusRequester() }
    OutlinedTextField(
        form.user, { form.user = it; form.error = null }, singleLine = true, label = { Text(str(R.string.retro_user)) },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        keyboardActions = KeyboardActions(onNext = { runCatching { second.requestFocus() } }),
        modifier = Modifier.fillMaxWidth().focusRequester(first),
    )
    OutlinedTextField(
        form.key, { form.key = it.trim(); form.error = null }, singleLine = true, label = { Text(str(R.string.retro_key)) },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp).focusRequester(second),
    )
    Text(
        form.error?.let { str(it) } ?: str(R.string.retro_key_hint),
        color = if (form.error != null) Neon.Error else Neon.TextDim, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
private fun rememberRetroSave(form: RetroForm, onSaved: () -> Unit): () -> Unit {
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    return {
        if (form.filled && !form.busy) {
            form.busy = true
            scope.launch {
                runCatching { container.retro.signIn(form.user, form.key) }
                    .onSuccess { onSaved() }
                    .onFailure {
                        AppLog.warn("Retro", "The RetroAchievements account was not accepted", it)
                        form.error = if (it is RetroAccountException) R.string.retro_refused else R.string.retro_unreachable
                    }
                form.busy = false
            }
        }
    }
}

/**
 * The last page of setup: add a RetroAchievements account, or skip it. Either answer is
 * remembered, so the page is shown once.
 */
@Composable
fun RetroSetupScreen(onDone: () -> Unit) {
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    val form = remember { RetroForm(container.settings.current.prefs.raUser) }
    val skipFocus = remember { FocusRequester() }
    val userFocus = remember { FocusRequester() }
    val skip: () -> Unit = { scope.launch { container.settings.updatePrefs { it.copy(raAsked = true) }; onDone() } }
    val save = rememberRetroSave(form, onDone)
    BackHandler(onBack = skip)
    LaunchedEffect(Unit) { runCatching { userFocus.requestFocus() } }

    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 620.dp).fillMaxSize()) {
            Text(
                str(R.string.retro_title), color = Neon.Magenta, fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 14.dp, bottom = 4.dp),
            )
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                Text(str(R.string.retro_setup_text), color = Neon.TextDim, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 8.dp))
                RetroFields(form, userFocus, save)
            }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                SetupButton(str(R.string.action_skip), primary = false, modifier = Modifier.focusRequester(skipFocus), onClick = skip)
                Spacer(Modifier.weight(1f))
                SetupButton(str(if (form.busy) R.string.retro_checking else R.string.action_complete), primary = form.filled, onClick = save)
            }
        }
    }
}

@Composable
private fun SetupButton(label: String, primary: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier.neonClickable(shape, onClick = onClick).background(if (primary) Neon.Cyan else Neon.PanelHigh, shape).padding(horizontal = 26.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (primary) Neon.Night else Neon.Text, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall, maxLines = 1)
    }
}

/** The same account from Settings: change it, or remove it. */
@Composable
fun RetroAccountDialog(onDismiss: () -> Unit) {
    val container = LocalContainer.current
    val scope = rememberCoroutineScope()
    val current = container.settings.current.prefs.raUser
    val form = remember { RetroForm(current) }
    val focus = remember { FocusRequester() }
    val save = rememberRetroSave(form, onDismiss)
    NeonPopup(
        str(R.string.retro_title), onDismiss,
        confirm = PopupChoice(PadButton.Start, str(if (form.busy) R.string.retro_checking else R.string.action_save), onClick = save),
        extras = if (current.isBlank()) emptyList() else listOf(
            PopupChoice(PadButton.Y, str(R.string.retro_remove), Neon.Error) { scope.launch { container.retro.signOut(); onDismiss() } },
        ),
        backLabel = str(R.string.action_cancel),
        maxWidth = 520.dp,
    ) {
        PopupFocus(focus)
        Column(verticalArrangement = Arrangement.spacedBy(0.dp)) { RetroFields(form, focus, save) }
    }
}

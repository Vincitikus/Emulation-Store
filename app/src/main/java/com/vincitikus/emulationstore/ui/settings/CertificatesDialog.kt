package com.vincitikus.emulationstore.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.vincitikus.emulationstore.R
import com.vincitikus.emulationstore.data.net.AddedCertificate
import com.vincitikus.emulationstore.data.net.CertificateStore
import com.vincitikus.emulationstore.data.util.AppLog
import com.vincitikus.emulationstore.ui.components.ConfirmDialog
import com.vincitikus.emulationstore.ui.components.NeonPopup
import com.vincitikus.emulationstore.ui.components.PadButton
import com.vincitikus.emulationstore.ui.components.PopupChoice
import com.vincitikus.emulationstore.ui.components.PopupFocus
import com.vincitikus.emulationstore.ui.components.PopupOption
import com.vincitikus.emulationstore.ui.components.TextInputDialog
import com.vincitikus.emulationstore.ui.str
import com.vincitikus.emulationstore.ui.theme.Neon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/**
 * The HTTPS certificates the user added: the list, a button to add a server's certificate, a
 * button to set the certificate this device presents, and removal by picking one.
 */
@Composable
fun CertificatesDialog(store: CertificateStore, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val certificates by store.state.collectAsState()
    var note by remember { mutableStateOf<String?>(null) }
    var removing by remember { mutableStateOf<AddedCertificate?>(null) }
    var deviceFile by remember { mutableStateOf<ByteArray?>(null) }
    val focus = remember { FocusRequester() }
    val failed = str(R.string.certificate_not_read)
    val wrongPassword = str(R.string.certificate_wrong_password)

    suspend fun read(uri: android.net.Uri): ByteArray? = withContext(Dispatchers.IO) {
        runCatching { context.contentResolver.openInputStream(uri)!!.use { it.readBytes() } }.getOrNull()
    }
    val serverPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            note = runCatching { withContext(Dispatchers.IO) { store.addServer(read(uri)!!) } }
                .onFailure { AppLog.warn("Certificates", "A server certificate could not be added", it) }
                .fold({ null }, { failed })
        }
    }
    val devicePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { read(uri)?.let { deviceFile = it } ?: run { note = failed } }
    }

    when {
        removing != null -> {
            val target = removing!!
            ConfirmDialog(
                str(R.string.certificate_remove), target.name, str(R.string.action_remove),
                onConfirm = { removing = null; store.remove(target.id) }, onDismiss = { removing = null }, destructive = true,
            )
        }
        deviceFile != null -> TextInputDialog(
            str(R.string.certificate_device), "", str(R.string.certificate_password),
            onSave = { password ->
                val bytes = deviceFile!!
                deviceFile = null
                scope.launch {
                    note = runCatching { withContext(Dispatchers.IO) { store.setDevice(bytes, password) } }
                        .onFailure { AppLog.warn("Certificates", "The device certificate could not be set", it) }
                        .fold({ null }, { wrongPassword })
                }
            },
            onDismiss = { deviceFile = null },
        )
        else -> NeonPopup(
            str(R.string.certificates), onDismiss,
            confirm = if (certificates.count > 0) PopupChoice(PadButton.A, str(R.string.action_remove)) else null,
            extras = listOf(
                PopupChoice(PadButton.X, str(R.string.certificate_add_server)) { note = null; runCatching { serverPicker.launch(arrayOf("*/*")) } },
                PopupChoice(PadButton.Y, str(R.string.certificate_add_device)) { note = null; runCatching { devicePicker.launch(arrayOf("*/*")) } },
            ),
            maxWidth = 620.dp,
        ) {
            val rows = certificates.servers.map { it to R.string.certificate_kind_server } + listOfNotNull(certificates.device?.let { it to R.string.certificate_kind_device })
            if (rows.isEmpty()) {
                Text(
                    str(R.string.certificates_explained), color = Neon.TextDim, style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
                )
            } else {
                PopupFocus(focus, rows.size)
                Column(Modifier.heightIn(max = 190.dp).verticalScroll(rememberScrollState()).padding(4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    rows.forEachIndexed { index, (certificate, kind) ->
                        val until = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(certificate.expires))
                        PopupOption(
                            "${certificate.name} · ${str(kind)} · ${str(R.string.certificate_until, until)}", false,
                            if (index == 0) Modifier.focusRequester(focus) else Modifier,
                        ) { removing = certificate }
                    }
                }
            }
            note?.let { Text(it, color = Neon.Error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp)) }
        }
    }
}

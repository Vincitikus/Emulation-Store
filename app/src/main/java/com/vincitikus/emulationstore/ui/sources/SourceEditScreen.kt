package com.vincitikus.emulationstore.ui.sources

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NoPhotography
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.vincitikus.emulationstore.ui.components.PadDialog
import com.vincitikus.emulationstore.R
import com.vincitikus.emulationstore.data.model.SourceType
import com.vincitikus.emulationstore.data.settings.StorageAccess
import com.vincitikus.emulationstore.data.source.RemoteEntry
import com.vincitikus.emulationstore.data.systems.SystemCatalog
import com.vincitikus.emulationstore.ui.appViewModel
import com.vincitikus.emulationstore.ui.components.ChoiceDialog
import com.vincitikus.emulationstore.ui.components.ConfirmDialog
import com.vincitikus.emulationstore.ui.components.NeonTopBar
import com.vincitikus.emulationstore.ui.components.SectionTitle
import com.vincitikus.emulationstore.ui.components.SettingRow
import com.vincitikus.emulationstore.ui.components.SwitchRow
import com.vincitikus.emulationstore.ui.library.TabChip
import com.vincitikus.emulationstore.ui.setup.QrScanner
import com.vincitikus.emulationstore.ui.setup.LocalCameraCheck
import com.vincitikus.emulationstore.ui.setup.QrFailure
import com.vincitikus.emulationstore.ui.setup.hasCameraPermission
import com.vincitikus.emulationstore.ui.str
import com.vincitikus.emulationstore.ui.theme.Neon

@Composable
fun sourceTypeTitle(type: SourceType): String = str(
    when (type) {
        SourceType.RomM -> R.string.source_type_romm
        SourceType.Smb -> R.string.source_type_smb
        SourceType.Ftp -> R.string.source_type_ftp
        SourceType.Web -> R.string.source_type_web
        SourceType.Local -> R.string.source_type_local
    },
)

@Composable
fun SourceEditScreen(sourceId: String?, type: SourceType, startScanning: Boolean, onBack: () -> Unit, onSaved: () -> Unit) {
    val vm = appViewModel(key = "source/${sourceId ?: "new-$type"}") { SourceEditViewModel(it, sourceId, type) }
    val draft = vm.draft
    val kind = vm.type
    val context = LocalContext.current
    val cameraCheck = LocalCameraCheck.current
    val canScan = remember { runCatching { cameraCheck(context) }.getOrDefault(false) }
    var scanning by remember { mutableStateOf(false) }
    /** Why the last scan could not start or had to stop, as a string resource. */
    var scanError by remember { mutableStateOf<Int?>(null) }
    // The camera permission is asked for only here, when the user presses Scan QR Code.
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) scanning = true else scanError = R.string.qr_permission_denied
    }
    fun startScan() {
        scanError = null
        when {
            !canScan -> scanError = R.string.qr_camera_failed
            hasCameraPermission(context) -> scanning = true
            else -> runCatching { cameraPermission.launch(Manifest.permission.CAMERA) }.onFailure { scanError = R.string.qr_camera_failed }
        }
    }
    // Arriving through a "scan" link opens the QR Code method; the camera still waits for the button.
    LaunchedEffect(Unit) { if (startScanning && vm.isNew && vm.type == SourceType.RomM) vm.selectMethod(SignInMethod.QrCode) }
    var confirmDelete by remember { mutableStateOf(false) }
    var mapping by remember { mutableStateOf<RemoteEntry?>(null) }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(StorageAccess::treeUriToFile)?.let { file -> vm.edit { it.copy(path = file.path) } }
    }

    Column(Modifier.fillMaxSize()) {
        NeonTopBar(
            title = if (vm.isNew) str(R.string.source_add) else draft.name.ifBlank { sourceTypeTitle(kind) },
            subtitle = sourceTypeTitle(kind), onBack = onBack,
            actions = { if (!vm.isNew) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, str(R.string.action_delete), tint = Neon.Error) } },
        )
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Field(draft.name, str(R.string.source_name)) { v -> vm.edit { it.copy(name = v) } }

                if (kind.isRemote) {
                    SectionTitle(str(R.string.source_addresses))
                    Text(
                        str(if (kind.usesHttp) R.string.source_addresses_hint_url else R.string.source_addresses_hint_host),
                        color = Neon.TextDim, style = MaterialTheme.typography.bodySmall,
                    )
                    draft.addresses.forEachIndexed { index, address ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Field(
                                address,
                                str(if (index == 0) R.string.source_address else R.string.source_address_fallback),
                                Modifier.weight(1f), KeyboardType.Uri,
                            ) { v ->
                                // A pasted pairing link fills in the address and the code together.
                                if (kind != SourceType.RomM || !vm.applyPairingLink(v)) {
                                    vm.edit { it.copy(addresses = it.addresses.toMutableList().also { list -> list[index] = v }) }
                                }
                            }
                            if (draft.addresses.size > 1) IconButton(onClick = {
                                vm.edit { it.copy(addresses = it.addresses.filterIndexed { i, _ -> i != index }) }
                            }) { Icon(Icons.Filled.Close, str(R.string.action_remove)) }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = { vm.edit { it.copy(addresses = it.addresses + "") } }) {
                            Icon(Icons.Filled.Add, null, Modifier.padding(end = 6.dp)); Text(str(R.string.source_add_address))
                        }
                        if (kind != SourceType.RomM) OutlinedButton(onClick = vm::discover) {
                            if (vm.searching) CircularProgressIndicator(Modifier.padding(end = 8.dp).size(16.dp), strokeWidth = 2.dp)
                            else Icon(Icons.Filled.Router, null, Modifier.padding(end = 6.dp))
                            Text(str(R.string.source_discover))
                        }
                    }
                    vm.discovered.forEach { server ->
                        SettingRow(Icons.Filled.Router, server.name, "${server.host}:${server.port}", tint = Neon.Magenta) { vm.useDiscovered(server) }
                    }
                }

                when (kind) {
                    SourceType.RomM -> {
                        SectionTitle(str(R.string.source_sign_in))
                        Text(str(R.string.source_pair_hint), color = Neon.TextDim, style = MaterialTheme.typography.bodySmall)
                        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TabChip(str(R.string.sign_in_pair_code), vm.method == SignInMethod.PairCode) { vm.selectMethod(SignInMethod.PairCode) }
                            TabChip(str(R.string.sign_in_qr), vm.method == SignInMethod.QrCode) { vm.selectMethod(SignInMethod.QrCode) }
                            TabChip(str(R.string.sign_in_password), vm.method == SignInMethod.Password) { vm.selectMethod(SignInMethod.Password) }
                            TabChip(str(R.string.sign_in_token), vm.method == SignInMethod.Token) { vm.selectMethod(SignInMethod.Token) }
                        }
                        when (vm.method) {
                            SignInMethod.PairCode -> {
                                Field(draft.pairCode, str(R.string.source_pair_code)) { v -> vm.edit { it.copy(pairCode = v) } }
                                Text(str(R.string.sign_in_pair_code_hint_no_camera), color = Neon.TextDim, style = MaterialTheme.typography.bodySmall)
                            }
                            SignInMethod.QrCode -> {
                                Text(str(R.string.sign_in_qr_hint), color = Neon.TextDim, style = MaterialTheme.typography.bodySmall)
                                if (canScan && draft.pairCode.isNotBlank()) Text(
                                    str(R.string.qr_scanned, draft.pairCode, draft.addresses.firstOrNull().orEmpty()),
                                    color = Neon.Success,
                                    modifier = Modifier.fillMaxWidth().background(Neon.Success.copy(alpha = 0.12f), RoundedCornerShape(12.dp)).padding(14.dp),
                                )
                                if (canScan) {
                                    Button(onClick = ::startScan) {
                                        Icon(Icons.Filled.QrCodeScanner, null, Modifier.padding(end = 8.dp))
                                        Text(str(if (draft.pairCode.isBlank()) R.string.qr_scan_button else R.string.qr_scan_again))
                                    }
                                } else {
                                    Row(
                                        Modifier.fillMaxWidth().background(Neon.PanelHigh, RoundedCornerShape(12.dp)).padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(Icons.Filled.NoPhotography, null, Modifier.padding(end = 14.dp), tint = Neon.TextDim)
                                        Column {
                                            Text(str(R.string.qr_no_camera_title), color = Neon.Text, style = MaterialTheme.typography.titleSmall)
                                            Text(str(R.string.qr_use_pair_code), color = Neon.TextDim, style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                }
                                scanError?.let { Text(str(it), color = Neon.Error, style = MaterialTheme.typography.bodySmall) }
                            }
                            SignInMethod.Password -> {
                                Field(draft.username, str(R.string.source_username)) { v -> vm.edit { it.copy(username = v) } }
                                Field(draft.password, str(R.string.source_password), password = true) { v -> vm.edit { it.copy(password = v) } }
                            }
                            SignInMethod.Token -> {
                                Field(draft.token, str(R.string.source_token), password = true) { v -> vm.edit { it.copy(token = v) } }
                                if (draft.token.isNotEmpty() && draft.token == vm.storedToken) Text(str(R.string.source_paired), color = Neon.Success, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    SourceType.Smb -> {
                        Field(draft.share, str(R.string.source_share)) { v -> vm.edit { it.copy(share = v) } }
                        Field(draft.path, str(R.string.source_path)) { v -> vm.edit { it.copy(path = v) } }
                        Field(draft.username, str(R.string.source_username_optional)) { v -> vm.edit { it.copy(username = v) } }
                        Field(draft.password, str(R.string.source_password), password = true) { v -> vm.edit { it.copy(password = v) } }
                        Field(draft.domain, str(R.string.source_domain)) { v -> vm.edit { it.copy(domain = v) } }
                    }
                    SourceType.Ftp -> {
                        Field(draft.path, str(R.string.source_path)) { v -> vm.edit { it.copy(path = v) } }
                        Field(draft.username, str(R.string.source_username_optional)) { v -> vm.edit { it.copy(username = v) } }
                        Field(draft.password, str(R.string.source_password), password = true) { v -> vm.edit { it.copy(password = v) } }
                        SwitchRow(Icons.Filled.Lock, str(R.string.source_ftps), str(R.string.source_ftps_detail), draft.secure) { v -> vm.edit { it.copy(secure = v) } }
                    }
                    SourceType.Web -> {
                        Field(draft.username, str(R.string.source_username_optional)) { v -> vm.edit { it.copy(username = v) } }
                        Field(draft.password, str(R.string.source_password), password = true) { v -> vm.edit { it.copy(password = v) } }
                    }
                    SourceType.Local -> {
                        Field(draft.path, str(R.string.source_folder)) { v -> vm.edit { it.copy(path = v) } }
                        SettingRow(Icons.Filled.FolderOpen, str(R.string.choose_folder)) { runCatching { folderPicker.launch(null) } }
                    }
                }

                if (kind.isFolderBased) {
                    SectionTitle(str(R.string.source_console_folders))
                    Text(str(R.string.source_console_folders_hint), color = Neon.TextDim, style = MaterialTheme.typography.bodySmall)
                    SwitchRow(Icons.Filled.Tune, str(R.string.source_auto_map), str(R.string.source_auto_map_detail), draft.autoMap) { v -> vm.edit { it.copy(autoMap = v) } }
                    SettingRow(Icons.Filled.Folder, str(R.string.source_show_folders), str(R.string.source_show_folders_detail)) { vm.loadFolders() }
                    vm.folders?.let { folders ->
                        if (folders.isEmpty()) Text(str(R.string.source_no_folders), color = Neon.TextDim)
                        folders.forEach { folder ->
                            val system = vm.systemOf(folder)
                            SettingRow(
                                Icons.Filled.Folder, folder.name,
                                system?.let { SystemCatalog.get(it)?.name ?: it } ?: str(R.string.source_folder_unused),
                                tint = if (system != null) Neon.Success else Neon.TextDim,
                            ) { mapping = folder }
                        }
                    }
                }

                vm.notice?.let { notice ->
                    Text(
                        notice.text, color = if (notice.isError) Neon.Error else Neon.Success,
                        modifier = Modifier.fillMaxWidth().background((if (notice.isError) Neon.Error else Neon.Success).copy(alpha = 0.12f), RoundedCornerShape(12.dp)).padding(14.dp),
                    )
                }
                Row(Modifier.padding(top = 6.dp, bottom = 30.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { vm.save(onSaved) }, enabled = !vm.busy) { Text(str(R.string.action_save)) }
                    OutlinedButton(onClick = vm::test, enabled = !vm.busy) { Text(str(R.string.source_test)) }
                    if (vm.busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = Neon.Cyan)
                }
            }
        }
    }

    if (scanning) PadDialog(onDismissRequest = { scanning = false }) {
        Column(Modifier.clip(RoundedCornerShape(20.dp)).background(Neon.Panel).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(str(R.string.source_scan_qr_detail), color = Neon.TextDim, modifier = Modifier.padding(bottom = 12.dp))
            Box(Modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(14.dp))) {
                QrScanner(
                    onResult = { text -> vm.applyPairingLink(text, scanned = true).also { if (it) { scanning = false; scanError = null } } },
                    onFailure = { reason ->
                        // Whatever went wrong, the scanner closes and the sign-in section says why.
                        scanning = false
                        scanError = when (reason) {
                            QrFailure.NoCamera -> R.string.qr_camera_failed
                            QrFailure.NoPermission -> R.string.qr_permission_denied
                            QrFailure.CameraError -> R.string.qr_camera_failed
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            OutlinedButton(onClick = { scanning = false }, modifier = Modifier.padding(top = 12.dp)) { Text(str(R.string.action_cancel)) }
        }
    }
    if (confirmDelete) ConfirmDialog(
        str(R.string.source_delete_title), str(R.string.source_delete_text, draft.name), str(R.string.action_delete),
        onConfirm = { confirmDelete = false; vm.delete(onBack) }, onDismiss = { confirmDelete = false }, destructive = true,
    )
    mapping?.let { folder ->
        val none = str(R.string.source_folder_unused)
        ChoiceDialog<String?>(
            folder.name,
            listOf<Pair<String?, String>>(null to none) + SystemCatalog.systems.sortedBy { it.name }.map { it.slug to it.name },
            vm.systemOf(folder),
            onPick = { vm.mapFolder(folder, it); mapping = null },
            onDismiss = { mapping = null },
        )
    }
}

@Composable
private fun Field(
    value: String,
    label: String,
    modifier: Modifier = Modifier.fillMaxWidth(),
    keyboard: KeyboardType = KeyboardType.Text,
    password: Boolean = false,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true, modifier = modifier,
        visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else keyboard, autoCorrectEnabled = false),
    )
}

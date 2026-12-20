package com.vincitikus.emulationstore.ui.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vincitikus.emulationstore.BuildConfigInfo
import com.vincitikus.emulationstore.EmulationStoreApp
import com.vincitikus.emulationstore.data.download.RomStorage
import com.vincitikus.emulationstore.data.romm.Platform
import com.vincitikus.emulationstore.data.settings.StorageAccess
import com.vincitikus.emulationstore.ui.components.NeonTopBar
import com.vincitikus.emulationstore.ui.components.SystemIcon
import com.vincitikus.emulationstore.ui.components.neonClickable
import com.vincitikus.emulationstore.ui.components.systemLook
import com.vincitikus.emulationstore.ui.theme.Neon
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(onChangeServer: () -> Unit, onSignedOut: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val container = (context.applicationContext as EmulationStoreApp).container
    val settings by container.settings.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var resumeTick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumeTick++ }
    val storageOk = remember(resumeTick) { StorageAccess.granted(context) }
    val notificationsOk = remember(resumeTick) {
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { resumeTick++ }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(StorageAccess::treeUriToFile)?.let { scope.launch { container.settings.setRomRoot(it) } }
    }

    var platforms by remember { mutableStateOf<List<Platform>>(emptyList()) }
    LaunchedEffect(Unit) { platforms = runCatching { container.library.platforms() }.getOrDefault(emptyList()) }
    var editing by remember { mutableStateOf<Platform?>(null) }
    var confirmSignOut by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().background(Neon.Night)) {
        NeonTopBar("Settings", onBack = onBack)
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item { Section("Server") }
            item {
                SettingRow(Icons.Filled.Dns, "RomM server", settings.server?.baseUrl?.toString() ?: "Not connected", onClick = onChangeServer)
            }
            item {
                SettingRow(Icons.AutoMirrored.Filled.Logout, "Sign out", "Forget this server and its sign-in") { confirmSignOut = true }
            }

            item { Section("Storage") }
            item {
                SettingRow(
                    if (storageOk) Icons.Filled.CheckCircle else Icons.Filled.Warning,
                    "All-files access",
                    if (storageOk) "Allowed. Games are saved straight into your ROM folders."
                    else "Needed to save games into your ROM folders. Tap to allow.",
                    tint = if (storageOk) Neon.Success else Neon.Error,
                ) { if (Build.VERSION.SDK_INT >= 30) context.startActivity(StorageAccess.settingsIntent(context)) }
            }
            item {
                SettingRow(Icons.Filled.Folder, "ROM folder", settings.romRoot.absolutePath) { folderPicker.launch(null) }
            }
            item {
                SettingRow(
                    Icons.Filled.SdStorage, "Free space",
                    "${com.vincitikus.emulationstore.data.download.formatBytes(settings.romRoot.let { f -> generateSequence(f) { it.parentFile }.firstOrNull { it.exists() }?.usableSpace ?: 0 })} available",
                ) {}
            }
            if (Build.VERSION.SDK_INT >= 33) item {
                SettingRow(
                    Icons.Filled.Notifications, "Download notifications",
                    if (notificationsOk) "Allowed" else "Show download progress in the notification shade. Tap to allow.",
                    tint = if (notificationsOk) Neon.Success else Neon.TextDim,
                ) { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
            }

            if (platforms.isNotEmpty()) {
                item { Section("System folders") }
                item {
                    Text(
                        "Each system downloads into its own folder inside the ROM folder. Tap a system to rename its folder to match your emulator.",
                        color = Neon.TextDim, style = MaterialTheme.typography.bodySmall,
                    )
                }
                items(platforms, key = { it.id }) { p ->
                    val look = systemLook(p.slug, p.fsSlug, p.displayName)
                    val folder = RomStorage.platformDir(settings, p.slug, p.fsSlug).name
                    Row(
                        Modifier.fillMaxWidth()
                            .neonClickable(RoundedCornerShape(12.dp), zoom = 1.01f) { editing = p }
                            .background(Neon.Panel, RoundedCornerShape(12.dp))
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SystemIcon(look, p.slug, 40.dp)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(p.displayName, style = MaterialTheme.typography.titleSmall)
                            Text(
                                "/$folder" + if (settings.folderOverrides.containsKey(p.slug)) "  (custom)" else "",
                                color = Neon.TextDim, style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }

            item { Section("About") }
            item { SettingRow(Icons.Filled.Info, "Emulation Store", "Version ${BuildConfigInfo.versionName(context)}") {} }
            item {
                SettingRow(
                    Icons.Filled.Favorite, "Console logos",
                    "Monochrome Gaming Logos by HVR88 · github.com/HVR88/Monochrome-Gaming-Logos",
                    tint = Neon.Magenta,
                ) {
                    runCatching {
                        context.startActivity(
                            android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(LogosUrl)),
                        )
                    }
                }
            }
        }
    }

    editing?.let { p ->
        var text by remember(p.id) { mutableStateOf(settings.folderOverrides[p.slug] ?: p.fsSlug) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Folder for ${p.displayName}") },
            text = {
                Column {
                    OutlinedTextField(text, { text = it }, singleLine = true, label = { Text("Folder name") })
                    Text("Default: ${p.fsSlug}", color = Neon.TextDim, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val value = text.trim().takeIf { it.isNotEmpty() && it != p.fsSlug }
                    scope.launch { container.settings.setFolderOverride(p.slug, value) }
                    editing = null
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = {
                    scope.launch { container.settings.setFolderOverride(p.slug, null) }
                    editing = null
                }) { Text("Use default") }
            },
        )
    }

    if (confirmSignOut) {
        AlertDialog(
            onDismissRequest = { confirmSignOut = false },
            title = { Text("Sign out?") },
            text = { Text("Downloaded games stay on this device.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmSignOut = false
                    scope.launch {
                        container.settings.signOut()
                        container.library.clear()
                        onSignedOut()
                    }
                }) { Text("Sign out", color = Neon.Error) }
            },
            dismissButton = { TextButton(onClick = { confirmSignOut = false }) { Text("Cancel") } },
        )
    }
}

private const val LogosUrl = "https://github.com/HVR88/Monochrome-Gaming-Logos"

@Composable
private fun Section(title: String) {
    Text(title.uppercase(), color = Neon.Magenta, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 14.dp))
}

@Composable
private fun SettingRow(icon: ImageVector, title: String, detail: String, tint: androidx.compose.ui.graphics.Color = Neon.Cyan, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().widthIn(max = 900.dp)
            .neonClickable(RoundedCornerShape(14.dp), zoom = 1.01f, onClick = onClick)
            .background(Neon.Panel, RoundedCornerShape(14.dp))
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = tint)
        Column(Modifier.weight(1f).padding(start = 16.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(detail, color = Neon.TextDim, style = MaterialTheme.typography.bodySmall)
        }
    }
}

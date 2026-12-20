package com.vincitikus.emulationstore.ui.setup

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vincitikus.emulationstore.R
import com.vincitikus.emulationstore.ui.appViewModel
import com.vincitikus.emulationstore.ui.components.NeonTopBar
import com.vincitikus.emulationstore.ui.theme.CaptionStyle
import com.vincitikus.emulationstore.ui.theme.Neon

/** Connects the app to a RomM server: scan the pairing QR, type the code, or sign in another way. */
@Composable
fun SetupScreen(onConnected: () -> Unit, onBack: (() -> Unit)?) {
    val vm = appViewModel { c, _ -> SetupViewModel(c) }
    val state by vm.state.collectAsStateWithLifecycle()
    var scanning by remember { mutableStateOf(false) }

    LaunchedEffect(state.connected) { if (state.connected) onConnected() }

    if (scanning) {
        BackHandler { scanning = false }
        Column(Modifier.fillMaxSize().background(Neon.Night)) {
            NeonTopBar("Scan pairing QR", onBack = { scanning = false })
            QrScanner(
                onResult = { scanning = false; vm.onQrScanned(it) },
                modifier = Modifier.fillMaxSize(),
            )
        }
        return
    }

    Column(Modifier.fillMaxSize().background(Neon.Night)) {
        if (onBack != null) NeonTopBar("Server", onBack = onBack)
        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Image(
                    painterResource(R.drawable.app_logo), contentDescription = null,
                    modifier = Modifier.size(132.dp).clip(RoundedCornerShape(28.dp)),
                )
                Text("Emulation Store", style = MaterialTheme.typography.headlineLarge, color = Neon.Text)
                Text(
                    "Connect to your RomM server to browse and download your games.",
                    style = MaterialTheme.typography.bodyMedium, color = Neon.TextDim, textAlign = TextAlign.Center,
                )

                Button(
                    onClick = { scanning = true },
                    enabled = !state.busy,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) {
                    Icon(Icons.Filled.QrCodeScanner, contentDescription = null)
                    Spacer(Modifier.size(10.dp))
                    Text("Scan RomM pairing QR")
                }
                Text(
                    "In RomM, open Settings, Client API Tokens, create a token and choose Pair device.",
                    style = CaptionStyle, textAlign = TextAlign.Center,
                )

                Text("or enter it yourself", style = MaterialTheme.typography.labelLarge, color = Neon.Magenta,
                    modifier = Modifier.padding(top = 8.dp))

                OutlinedTextField(
                    value = state.serverUrl,
                    onValueChange = { v -> vm.update { copy(serverUrl = v) } },
                    label = { Text("Server address") },
                    placeholder = { Text("http://192.168.1.10:8080") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )

                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SignInMethod.entries.forEachIndexed { i, method ->
                        SegmentedButton(
                            selected = state.method == method,
                            onClick = { vm.update { copy(method = method) } },
                            shape = SegmentedButtonDefaults.itemShape(i, SignInMethod.entries.size),
                        ) { Text(method.label, maxLines = 1) }
                    }
                }

                val done = KeyboardActions(onDone = { vm.connect() })
                when (state.method) {
                    SignInMethod.PairCode -> OutlinedTextField(
                        value = state.pairCode,
                        onValueChange = { v -> vm.update { copy(pairCode = v.uppercase().take(9)) } },
                        label = { Text("Pairing code") },
                        placeholder = { Text("ABCD-1234") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Done),
                        keyboardActions = done,
                        textStyle = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = MaterialTheme.typography.titleLarge.letterSpacing),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    SignInMethod.Token -> OutlinedTextField(
                        value = state.token,
                        onValueChange = { v -> vm.update { copy(token = v) } },
                        label = { Text("API token") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                        keyboardActions = done,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    SignInMethod.Password -> {
                        OutlinedTextField(
                            value = state.username,
                            onValueChange = { v -> vm.update { copy(username = v) } },
                            label = { Text("Username") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = state.password,
                            onValueChange = { v -> vm.update { copy(password = v) } },
                            label = { Text("Password") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                            keyboardActions = done,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                state.error?.let { Text(it, color = Neon.Error, textAlign = TextAlign.Center) }

                OutlinedButton(
                    onClick = vm::connect,
                    enabled = !state.busy,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) {
                    if (state.busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    else Text("Connect")
                }
            }
        }
    }
}

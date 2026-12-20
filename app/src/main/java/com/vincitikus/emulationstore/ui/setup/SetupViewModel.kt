package com.vincitikus.emulationstore.ui.setup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vincitikus.emulationstore.AppContainer
import com.vincitikus.emulationstore.data.romm.PairingLink
import com.vincitikus.emulationstore.data.romm.ServerAuth
import com.vincitikus.emulationstore.data.romm.ServerConfig
import com.vincitikus.emulationstore.data.romm.friendlyMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class SignInMethod(val label: String) {
    PairCode("Pairing code"),
    Token("API token"),
    Password("Username"),
}

data class SetupState(
    val serverUrl: String = "",
    val method: SignInMethod = SignInMethod.PairCode,
    val pairCode: String = "",
    val token: String = "",
    val username: String = "",
    val password: String = "",
    val busy: Boolean = false,
    val error: String? = null,
    val connected: Boolean = false,
)

class SetupViewModel(private val container: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(
        SetupState(serverUrl = container.settings.currentServer?.baseUrl?.toString().orEmpty()),
    )
    val state: StateFlow<SetupState> = _state.asStateFlow()

    fun update(transform: SetupState.() -> SetupState) = _state.update { it.transform().copy(error = null) }

    /** Called with the text of a scanned QR code. */
    fun onQrScanned(text: String) {
        val link = PairingLink.parse(text)
        if (link == null) {
            _state.update { it.copy(error = "That QR code isn't a RomM pairing code.") }
            return
        }
        _state.update {
            it.copy(serverUrl = link.serverUrl.toString(), pairCode = link.code, method = SignInMethod.PairCode, error = null)
        }
        connect()
    }

    fun connect() {
        val s = _state.value
        if (s.busy) return
        val base = ServerConfig.normalizeUrl(s.serverUrl)
        if (base == null) {
            _state.update { it.copy(error = "Enter your RomM server address, like http://192.168.1.10:8080") }
            return
        }
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            runCatching {
                // Confirms the address really is a RomM server before sending any credentials.
                container.api.heartbeat(base)
                val auth = when (s.method) {
                    SignInMethod.PairCode -> {
                        require(s.pairCode.isNotBlank()) { "Enter the pairing code shown in RomM." }
                        ServerAuth.Token(container.api.exchangePairCode(base, s.pairCode).rawToken)
                    }
                    SignInMethod.Token -> {
                        require(s.token.isNotBlank()) { "Paste an API token." }
                        ServerAuth.Token(s.token.trim())
                    }
                    SignInMethod.Password -> {
                        require(s.username.isNotBlank()) { "Enter your username." }
                        ServerAuth.Basic(s.username.trim(), s.password)
                    }
                }
                val config = ServerConfig(base, auth)
                container.api.platforms(config) // Proves the credentials can read the library.
                container.settings.saveServer(config)
                container.library.clear()
            }.onSuccess {
                _state.update { it.copy(busy = false, connected = true) }
            }.onFailure { e ->
                _state.update { it.copy(busy = false, error = e.friendlyMessage()) }
            }
        }
    }
}

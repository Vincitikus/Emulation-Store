package com.vincitikus.emulationstore.ui.sources

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vincitikus.emulationstore.AppContainer
import com.vincitikus.emulationstore.R
import com.vincitikus.emulationstore.data.model.Source
import com.vincitikus.emulationstore.data.model.SourceAuth
import com.vincitikus.emulationstore.data.model.SourceType
import com.vincitikus.emulationstore.data.romm.PairingLink
import com.vincitikus.emulationstore.data.romm.ServerConfig
import com.vincitikus.emulationstore.data.romm.UserMessageException
import com.vincitikus.emulationstore.data.romm.friendlyMessage
import com.vincitikus.emulationstore.data.source.RemoteEntry
import com.vincitikus.emulationstore.data.systems.SystemCatalog
import com.vincitikus.emulationstore.data.util.DiscoveredServer
import com.vincitikus.emulationstore.feedback.Tones.Effect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

/** The form's fields, as typed. */
data class SourceDraft(
    val name: String = "",
    /** Always at least one entry; blank ones are dropped on save. */
    val addresses: List<String> = listOf(""),
    val share: String = "",
    val path: String = "",
    val username: String = "",
    val password: String = "",
    val domain: String = "",
    val token: String = "",
    val pairCode: String = "",
    val secure: Boolean = false,
    val autoMap: Boolean = true,
    val mappings: Map<String, String> = emptyMap(),
)

/** The ways to sign in to a RomM server; only the chosen one's fields are shown and used. */
enum class SignInMethod { PairCode, QrCode, Password, Token }

/** The draft with every sign-in value that doesn't belong to [method] blanked. */
fun SourceDraft.onlyFor(method: SignInMethod): SourceDraft = when (method) {
    // A scanned QR code is a pairing code plus the server address.
    SignInMethod.PairCode, SignInMethod.QrCode -> copy(username = "", password = "", token = "")
    SignInMethod.Password -> copy(pairCode = "", token = "")
    SignInMethod.Token -> copy(pairCode = "", username = "", password = "")
}

data class Notice(val text: String, val isError: Boolean)

class SourceEditViewModel(private val container: AppContainer, sourceId: String?, type: SourceType) : ViewModel() {
    private val existing: Source? = sourceId?.let(container.settings.current::source)
    val type: SourceType = existing?.type ?: type
    val isNew: Boolean = existing == null
    private val id: String = existing?.id ?: UUID.randomUUID().toString()
    private val context = container.context

    var draft by mutableStateOf(existing?.toDraft() ?: SourceDraft(path = if (type == SourceType.Local) container.settings.current.romRoot.path else ""))
        private set
    /** How to sign in to RomM: a pairing code for a new source, else whatever the source already has. */
    var method by mutableStateOf(
        when {
            existing == null -> SignInMethod.PairCode
            !existing.auth.token.isNullOrEmpty() -> SignInMethod.Token
            !existing.auth.username.isNullOrEmpty() -> SignInMethod.Password
            else -> SignInMethod.PairCode
        },
    )
        private set
    /** The token this device got by pairing (or already had), as opposed to one being typed. */
    var storedToken by mutableStateOf(existing?.auth?.token.orEmpty())
        private set
    var busy by mutableStateOf(false)
        private set
    var notice by mutableStateOf<Notice?>(null)
        private set
    /** Folders in the source's root, once loaded for the console-folder editor. */
    var folders by mutableStateOf<List<RemoteEntry>?>(null)
        private set
    var discovered by mutableStateOf<List<DiscoveredServer>>(emptyList())
        private set
    var searching by mutableStateOf(false)
        private set
    private var searchJob: Job? = null

    fun edit(transform: (SourceDraft) -> SourceDraft) {
        draft = transform(draft)
    }

    fun selectMethod(next: SignInMethod) {
        method = next
    }

    /** Fills the address and code from a scanned or pasted pairing link. False when it isn't one. */
    fun applyPairingLink(text: String, scanned: Boolean = false): Boolean {
        val link = PairingLink.parse(text) ?: return false
        draft = draft.copy(addresses = listOf(link.serverUrl.toString()) + draft.addresses.filter { it.isNotBlank() }.drop(1), pairCode = link.code, token = "")
        // A scan stays on the QR page, which shows what was read; a pasted link shows the code field.
        method = if (scanned) SignInMethod.QrCode else SignInMethod.PairCode
        notice = null
        return true
    }

    fun test() = run { source ->
        val count = container.gateway.test(source)
        notice = Notice(context.resources.getQuantityString(if (type == SourceType.RomM) R.plurals.test_ok_platforms else R.plurals.test_ok_items, count, count), false)
        container.feedback.play(Effect.Success)
    }

    fun save(onSaved: () -> Unit) = run { source ->
        if (isNew) container.gateway.test(source)
        container.settings.saveSource(source)
        container.settings.updatePrefs { it.copy(onboarded = true) }
        container.endpoints.forget(source.id)
        container.sync.start(onlySource = source.id)
        container.feedback.play(Effect.Success)
        onSaved()
    }

    fun delete(onDone: () -> Unit) {
        viewModelScope.launch {
            container.settings.deleteSource(id)
            container.database.games().deleteSource(id)
            container.bios.replace(id, emptyList())
            onDone()
        }
    }

    fun loadFolders() = run { source ->
        folders = container.gateway.withFiles(source) { files -> container.gateway.consoleFolders(files, container.gateway.layout(source, files)) }
            .sortedBy { it.name.lowercase() }
        notice = null
    }

    /**
     * The system a folder counts as right now: the user's choice, else a name match. Choices are
     * saved by folder name, which is the folder's path inside the folder that holds the consoles.
     */
    fun systemOf(folder: RemoteEntry): String? =
        draft.mappings.entries.firstOrNull { it.value.trim('/') == folder.name }?.key
            ?: if (draft.autoMap) SystemCatalog.find(folder.name)?.slug?.takeIf { it !in draft.mappings } else null

    fun mapFolder(folder: RemoteEntry, system: String?) {
        val without = draft.mappings.filterValues { it.trim('/') != folder.name }
        draft = draft.copy(mappings = if (system == null) without else without + (system to folder.name))
    }

    /** Listens for servers announcing themselves on the local network for a few seconds. */
    fun discover() {
        searchJob?.cancel()
        searching = true
        searchJob = viewModelScope.launch {
            val collector = launch { container.discovery.search().collect { found -> discovered = found.filter { it.type == type } } }
            delay(8_000)
            collector.cancel()
            searching = false
        }
    }

    fun useDiscovered(server: DiscoveredServer) {
        val address = when (type) {
            SourceType.Web -> "http://${server.host}:${server.port}"
            else -> if ((type == SourceType.Smb && server.port == 445) || (type == SourceType.Ftp && server.port == 21)) server.host else "${server.host}:${server.port}"
        }
        draft = draft.copy(
            addresses = listOf(address) + draft.addresses.filter { it.isNotBlank() && it != address },
            name = draft.name.ifBlank { server.name },
        )
    }

    private fun run(block: suspend (Source) -> Unit) {
        if (busy) return
        busy = true
        notice = null
        viewModelScope.launch {
            try {
                block(build())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                notice = Notice(e.friendlyMessage(context), true)
                container.feedback.play(Effect.Error)
            } finally {
                busy = false
            }
        }
    }

    /** Checks the form and turns it into a source, trading a pairing code for a token first. */
    private suspend fun build(): Source {
        // Values typed for a sign-in method that isn't selected are left out.
        val d = if (type == SourceType.RomM) draft.onlyFor(method) else draft
        val addresses = d.addresses.map { it.trim() }.filter { it.isNotEmpty() }
        fun fail(id: Int): Nothing = throw UserMessageException(context.getString(id))
        if (type.isRemote && addresses.isEmpty()) fail(R.string.source_need_address)
        if (type.usesHttp) {
            val bad = addresses.firstOrNull { ServerConfig.normalizeUrl(it) == null }
            if (bad != null) throw UserMessageException(context.getString(R.string.source_bad_address, bad))
        }
        if (type == SourceType.Smb && d.share.isBlank()) fail(R.string.source_need_share)
        if (type == SourceType.Local && d.path.isBlank()) fail(R.string.source_need_folder)

        var token = d.token.trim()
        if (type == SourceType.RomM && d.pairCode.isNotBlank()) {
            val base = ServerConfig.normalizeUrl(addresses.first())!!
            token = container.api.exchangePairCode(base, d.pairCode).rawToken
            // The code is spent; from here on the source signs in with the token it bought.
            draft = d.copy(token = token, pairCode = "")
            storedToken = token
            method = SignInMethod.Token
        }
        if (type == SourceType.RomM && token.isEmpty() && d.username.isBlank()) fail(
            when (method) {
                SignInMethod.PairCode -> R.string.source_need_pair_code
                SignInMethod.QrCode -> R.string.source_need_qr
                SignInMethod.Password -> R.string.source_need_username
                SignInMethod.Token -> R.string.source_need_token
            },
        )

        val host = addresses.firstOrNull()?.let { ServerConfig.normalizeUrl(it)?.host ?: it.substringBefore(':') }
        return Source(
            id = id,
            name = d.name.trim().ifEmpty { listOfNotNull(typeLabel(type), host).joinToString(" · ") },
            type = type,
            endpoints = if (type.usesHttp) addresses.map { ServerConfig.normalizeUrl(it).toString() } else addresses,
            share = d.share.trim().trim('/').takeIf { type == SourceType.Smb },
            path = if (type == SourceType.Local) d.path.trim() else d.path.trim().trim('/'),
            auth = SourceAuth(
                token = token.takeIf { it.isNotEmpty() },
                username = d.username.trim().takeIf { it.isNotEmpty() },
                password = d.password.takeIf { it.isNotEmpty() },
                domain = d.domain.trim().takeIf { it.isNotEmpty() },
            ),
            priority = existing?.priority ?: 0,
            enabled = existing?.enabled ?: true,
            autoMap = d.autoMap,
            mappings = d.mappings,
            secure = d.secure,
        )
    }

    private fun Source.toDraft() = SourceDraft(
        name = name,
        addresses = endpoints.ifEmpty { listOf("") },
        share = share.orEmpty(),
        path = path,
        username = auth.username.orEmpty(),
        password = auth.password.orEmpty(),
        domain = auth.domain.orEmpty(),
        token = auth.token.orEmpty(),
        secure = secure,
        autoMap = autoMap,
        mappings = mappings,
    )

    companion object {
        fun typeLabel(type: SourceType): String = when (type) {
            SourceType.RomM -> "RomM"
            SourceType.Smb -> "SMB"
            SourceType.Ftp -> "FTP"
            SourceType.Web -> "Web"
            SourceType.Local -> "Local"
        }
    }
}

package com.vincitikus.emulationstore.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vincitikus.emulationstore.AppContainer
import com.vincitikus.emulationstore.data.download.DownloadEntity
import com.vincitikus.emulationstore.data.download.DownloadStatus
import com.vincitikus.emulationstore.data.download.RomStorage
import com.vincitikus.emulationstore.data.romm.Rom
import com.vincitikus.emulationstore.data.romm.friendlyMessage
import com.vincitikus.emulationstore.ui.Loadable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class DetailUi(
    val rom: Loadable<Rom> = Loadable.Loading,
    val coverUrl: String? = null,
    val screenshots: List<String> = emptyList(),
    val installed: Boolean = false,
    val installedPath: String? = null,
    val favorite: Boolean = false,
    val download: DownloadEntity? = null,
    val message: String? = null,
)

class GameDetailViewModel(private val container: AppContainer, private val romId: Int) : ViewModel() {
    private val base = MutableStateFlow(DetailUi())

    val ui: StateFlow<DetailUi> = combine(
        base, container.downloads.observe(romId), container.settings.settings,
    ) { b, dl, settings ->
        b.copy(download = dl, favorite = romId in settings.favorites)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DetailUi())

    init {
        load()
        viewModelScope.launch {
            container.downloads.observe(romId).filterNotNull()
                .distinctUntilChangedBy { it.status }
                .collect { if (it.status == DownloadStatus.Completed) checkInstalled() }
        }
    }

    fun load() {
        viewModelScope.launch {
            base.value = base.value.copy(rom = Loadable.Loading)
            runCatching { container.library.rom(romId) }
                .onSuccess { rom ->
                    base.value = base.value.copy(
                        rom = Loadable.Ready(rom),
                        coverUrl = container.library.coverUrl(rom, large = true),
                        screenshots = container.library.screenshotUrls(rom),
                    )
                    checkInstalled()
                }
                .onFailure { base.value = base.value.copy(rom = Loadable.Failed(it.friendlyMessage())) }
        }
    }

    fun download() {
        val rom = (base.value.rom as? Loadable.Ready)?.value ?: return
        viewModelScope.launch {
            container.downloads.enqueue(rom, container.library.coverUrl(rom))
        }
    }

    fun cancel() = viewModelScope.launch { container.downloads.cancel(romId) }

    fun retry() = viewModelScope.launch { container.downloads.retry(romId) }

    fun toggleFavorite() = viewModelScope.launch { container.settings.toggleFavorite(romId) }

    fun delete() {
        val rom = (base.value.rom as? Loadable.Ready)?.value ?: return
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { RomStorage.delete(container.settings.settings.value, rom) }
            if (ok) container.downloads.remove(romId)
            base.value = base.value.copy(message = if (ok) "Deleted ${rom.title}" else "Couldn't delete the file.")
            checkInstalled()
        }
    }

    fun messageShown() { base.value = base.value.copy(message = null) }

    private suspend fun checkInstalled() {
        val rom = (base.value.rom as? Loadable.Ready)?.value ?: return
        val target: File = RomStorage.target(container.settings.settings.value, rom)
        val exists = withContext(Dispatchers.IO) { target.exists() }
        base.value = base.value.copy(installed = exists, installedPath = target.absolutePath)
    }
}

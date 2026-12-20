package com.vincitikus.emulationstore.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vincitikus.emulationstore.AppContainer
import com.vincitikus.emulationstore.data.romm.Platform
import com.vincitikus.emulationstore.data.romm.friendlyMessage
import com.vincitikus.emulationstore.ui.Loadable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class HomeViewModel(private val container: AppContainer) : ViewModel() {
    private val _platforms = MutableStateFlow<Loadable<List<Platform>>>(Loadable.Loading)
    val platforms: StateFlow<Loadable<List<Platform>>> = _platforms.asStateFlow()

    val activeDownloads: StateFlow<Int> = container.downloads.all
        .map { list -> list.count { it.status.isActive } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val serverName: String get() = container.settings.currentServer?.baseUrl?.host.orEmpty()

    init { load() }

    fun load(refresh: Boolean = false) {
        if (refresh || _platforms.value !is Loadable.Ready) _platforms.value = Loadable.Loading
        viewModelScope.launch {
            _platforms.value = runCatching { container.library.platforms(refresh) }
                .fold({ Loadable.Ready(it) }, { Loadable.Failed(it.friendlyMessage()) })
        }
    }

}

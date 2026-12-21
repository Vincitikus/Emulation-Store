package com.vincitikus.emulationstore.ui.bios

import com.vincitikus.emulationstore.data.bios.BiosFile
import com.vincitikus.emulationstore.data.bios.BiosInstaller
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.launch

/** A question waiting for the user: download the missing BIOS [files] of a console as well? */
data class BiosOffer(val system: String, val systemName: String, val files: List<BiosFile>)

/**
 * Asks whether a console's missing BIOS files should come along when one of its games is
 * downloaded. Saying no is remembered, so each console is asked about once.
 */
class BiosOfferController(private val installer: BiosInstaller, private val scope: CoroutineScope) {
    private val _offer = MutableStateFlow<BiosOffer?>(null)
    val offer: StateFlow<BiosOffer?> = _offer.asStateFlow()

    /** Call when a game of [system] was queued; raises the question if there is something to offer. */
    suspend fun check(system: String, systemName: String) {
        val files = installer.offer(system)
        if (files.isNotEmpty()) _offer.value = BiosOffer(system, systemName, files)
    }

    fun accept() {
        val offer = _offer.getAndUpdate { null } ?: return
        scope.launch { installer.download(offer.files) }
    }

    fun decline() {
        val offer = _offer.getAndUpdate { null } ?: return
        scope.launch { installer.declineOffer(offer.system) }
    }
}

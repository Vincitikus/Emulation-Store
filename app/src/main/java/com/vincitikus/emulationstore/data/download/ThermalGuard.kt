package com.vincitikus.emulationstore.data.download

import android.content.Context
import android.os.Build
import android.os.PowerManager
import com.vincitikus.emulationstore.data.util.AppLog
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** How hard downloads are held back because the device is hot. */
enum class Heat { Fine, Slowed, Waiting }

/**
 * Holds downloads back while the device is hot: slower when Android reports severe heat, stopped
 * until it cools when the heat is critical. Android reports heat from version 10 on.
 */
class ThermalGuard(
    /** Android's thermal status, 0 (none) to 6 (shutdown). */
    private val status: () -> Int,
    private val enabled: () -> Boolean,
) {
    private val _heat = MutableStateFlow(Heat.Fine)

    /** What the guard is doing to downloads right now, for the downloads screen. */
    val heat: StateFlow<Heat> = _heat.asStateFlow()

    fun level(): Heat = when {
        !enabled() -> Heat.Fine
        status() >= Critical -> Heat.Waiting
        status() >= Severe -> Heat.Slowed
        else -> Heat.Fine
    }.also {
        if (it != _heat.value) AppLog.info("Heat", "Device heat status ${status()}: downloads ${it.name.lowercase()}")
        _heat.value = it
    }

    /**
     * Called between pieces of a download. Returns at once when the device is fine, after a rest
     * when it is hot, and only after it has cooled when it is very hot. [stopped] ends the wait early.
     */
    suspend fun rest(stopped: suspend () -> Boolean = { false }) {
        when (level()) {
            Heat.Fine -> return
            Heat.Slowed -> delay(SlowRestMs)
            Heat.Waiting -> while (level() == Heat.Waiting && !stopped()) delay(CoolCheckMs)
        }
    }

    /** Downloads ended: nothing is held back any more. */
    fun idle() {
        _heat.value = Heat.Fine
    }

    companion object {
        const val Severe = 3
        const val Critical = 4

        /** Rest after every half second of downloading: about a third of the usual speed. */
        const val SlowRestMs = 1000L
        const val CoolCheckMs = 2000L

        fun of(context: Context, enabled: () -> Boolean): ThermalGuard {
            val power = context.getSystemService(PowerManager::class.java)
            return ThermalGuard(
                status = { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) power?.currentThermalStatus ?: 0 else 0 },
                enabled = enabled,
            )
        }
    }
}

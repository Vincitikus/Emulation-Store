package com.vincitikus.emulationstore.ui.components

import android.content.Context
import android.provider.Settings

/**
 * Some handhelds have a system setting that swaps A/B and X/Y before Android sees them, so the
 * keys arrive by their Nintendo positions (A on the right). The app has to know, or its own
 * Nintendo layout would swap them a second time.
 */
object DeviceButtons {
    /** What the device's own settings say, for the log. */
    fun describe(context: Context): String =
        "temp_abxy_layout_mode=${read(context, AbxyMode)} flip_button_layout=${read(context, FlipLayout)}"

    /** True when the device sends A and B by their Nintendo positions. False when it doesn't or doesn't say. */
    fun swapped(context: Context): Boolean = swapped(read(context, AbxyMode), read(context, FlipLayout))

    /** The AYN Odin's "Odin" button mode, as read from one device: mode 1 with the flip off. */
    fun swapped(abxyMode: Int?, flipLayout: Int?): Boolean = abxyMode == 1 && flipLayout != 1

    private fun read(context: Context, name: String): Int? =
        runCatching { Settings.System.getString(context.contentResolver, name)?.trim()?.toIntOrNull() }.getOrNull()

    private const val AbxyMode = "temp_abxy_layout_mode"
    private const val FlipLayout = "flip_button_layout"
}

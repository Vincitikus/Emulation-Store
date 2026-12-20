package com.vincitikus.emulationstore.data.source

/**
 * How a folder-based source is laid out. One organised like a RomM library has a `roms` and a
 * `bios` folder in its root, each holding one folder per console. One without a `roms` folder
 * has the console folders directly in its root and offers no BIOS files.
 */
data class SourceLayout(
    /** The folder that holds the console folders, from the source's root; empty for the root itself. */
    val romsPath: String = "",
    /** The folder that holds one BIOS folder per console, or null when the source has none. */
    val biosPath: String? = null,
) {
    companion object {
        /** Console folders directly in the root. */
        val Flat = SourceLayout()

        private const val RomsFolder = "roms"
        private const val BiosFolder = "bios"

        /** Reads the layout from the entries of a source's root folder. Names match in any case. */
        fun detect(root: List<RemoteEntry>): SourceLayout {
            fun folder(name: String) = root.firstOrNull { it.isDirectory && it.name.equals(name, ignoreCase = true) }
            val roms = folder(RomsFolder) ?: return Flat
            return SourceLayout(roms.path, folder(BiosFolder)?.path)
        }
    }
}

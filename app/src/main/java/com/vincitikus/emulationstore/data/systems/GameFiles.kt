package com.vincitikus.emulationstore.data.systems

/** Tells game files apart from the artwork, saves and notes that sit next to them. */
object GameFiles {
    private val Archives = setOf("zip", "7z", "rar")

    private val Roms = setOf(
        // Nintendo
        "nes", "unf", "unif", "fds", "sfc", "smc", "swc", "fig", "bs", "st", "z64", "n64", "v64", "ndd",
        "gb", "gbc", "sgb", "gba", "nds", "dsi", "3ds", "cia", "cci", "cxi", "3dsx", "vb", "vboy", "min",
        "iso", "gcm", "gcz", "rvz", "ciso", "wbfs", "wia", "wad", "wua", "wud", "wux", "rpx", "nsp", "xci", "nsz", "xcz",
        // Sega
        "sms", "gg", "sg", "sc", "md", "gen", "smd", "32x", "68k", "cdi", "gdi", "chd", "pco",
        // Sony
        "pbp", "cso", "ecm", "mds", "mdf", "pkg", "vpk", "psvita",
        // Microsoft
        "xbe", "xiso", "xex", "god",
        // NEC, SNK, Atari, others
        "pce", "sgx", "ngp", "ngc", "neo", "a26", "a52", "a78", "lnx", "lyx", "j64", "jag", "abs", "cof", "rom",
        "ws", "wsc", "col", "cv", "int", "vec", "o2", "chf", "sv", "tic", "p8", "wasm", "nx",
        // Computers
        "d64", "t64", "tap", "prg", "crt", "g64", "x64", "adf", "adz", "dms", "ipf", "hdf", "lha", "dsk", "cas", "mx1", "mx2",
        "tzx", "z80", "sna", "szx", "trd", "scl", "atr", "xex", "xfd", "car", "st", "msa", "stx", "d88", "fdi", "hdi", "hdm", "xdf", "dim",
        "exe", "com", "bat", "conf", "dosz", "scummvm", "woz", "do", "po", "nib", "2mg", "ssd", "dsd", "uef",
        // Arcade and disc images
        "cue", "bin", "img", "ccd", "sub", "mdx", "nrg", "m3u", "toc", "cdr", "dat",
    )

    private val All: Set<String> = Archives + Roms - setOf("dat", "bat", "conf")

    fun isGameFile(name: String): Boolean {
        if (name.startsWith(".")) return false
        return FileNameTags.extension(name) in All
    }
}

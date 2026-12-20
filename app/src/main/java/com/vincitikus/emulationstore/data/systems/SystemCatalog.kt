package com.vincitikus.emulationstore.data.systems

/** The kind of device, which picks the shape drawn in a system's icon. */
enum class DeviceKind { Console, Handheld, Disc, Computer, Arcade, Other }

/**
 * What the app knows about a system beyond what RomM reports: a short label for its icon,
 * maker, year, a neon accent colour and the device shape.
 */
data class SystemInfo(
    val slug: String,
    val name: String,
    val short: String,
    val maker: String,
    val year: Int,
    val kind: DeviceKind,
    val color: Long,
    /** Extra RomM slugs that mean the same system. */
    val aliases: List<String> = emptyList(),
)

object SystemCatalog {
    private val all = listOf(
        // Nintendo
        SystemInfo("nes", "Nintendo Entertainment System", "NES", "Nintendo", 1983, DeviceKind.Console, 0xFFFF4D6D, listOf("famicom")),
        SystemInfo("fds", "Famicom Disk System", "FDS", "Nintendo", 1986, DeviceKind.Console, 0xFFFFB020),
        SystemInfo("snes", "Super Nintendo", "SNES", "Nintendo", 1990, DeviceKind.Console, 0xFFA66BFF, listOf("sfam", "satellaview")),
        SystemInfo("n64", "Nintendo 64", "N64", "Nintendo", 1996, DeviceKind.Console, 0xFF3DDC97, listOf("64dd")),
        SystemInfo("ngc", "GameCube", "GCN", "Nintendo", 2001, DeviceKind.Disc, 0xFF8B7CFF),
        SystemInfo("wii", "Wii", "WII", "Nintendo", 2006, DeviceKind.Disc, 0xFF7FE7FF),
        SystemInfo("wiiu", "Wii U", "WII U", "Nintendo", 2012, DeviceKind.Disc, 0xFF22C9FF),
        SystemInfo("switch", "Switch", "NSW", "Nintendo", 2017, DeviceKind.Handheld, 0xFFFF3B5C),
        SystemInfo("switch-2", "Switch 2", "NS2", "Nintendo", 2025, DeviceKind.Handheld, 0xFFFF2BD6),
        SystemInfo("gb", "Game Boy", "GB", "Nintendo", 1989, DeviceKind.Handheld, 0xFF9BE15D),
        SystemInfo("gbc", "Game Boy Color", "GBC", "Nintendo", 1998, DeviceKind.Handheld, 0xFFFFD23F),
        SystemInfo("gba", "Game Boy Advance", "GBA", "Nintendo", 2001, DeviceKind.Handheld, 0xFF6C63FF),
        SystemInfo("nds", "Nintendo DS", "NDS", "Nintendo", 2004, DeviceKind.Handheld, 0xFFB8C4FF, listOf("nintendo-dsi")),
        SystemInfo("3ds", "Nintendo 3DS", "3DS", "Nintendo", 2011, DeviceKind.Handheld, 0xFFFF5A7A, listOf("new-nintendo-3ds")),
        SystemInfo("virtualboy", "Virtual Boy", "VB", "Nintendo", 1995, DeviceKind.Handheld, 0xFFFF2E2E),
        SystemInfo("g-and-w", "Game & Watch", "G&W", "Nintendo", 1980, DeviceKind.Handheld, 0xFFFFC857),
        SystemInfo("pokemon-mini", "Pokémon Mini", "PMINI", "Nintendo", 2001, DeviceKind.Handheld, 0xFFFFE066),
        // Sony
        SystemInfo("psx", "PlayStation", "PS1", "Sony", 1994, DeviceKind.Disc, 0xFFB0B8C8),
        SystemInfo("ps2", "PlayStation 2", "PS2", "Sony", 2000, DeviceKind.Disc, 0xFF4D7CFF),
        SystemInfo("ps3", "PlayStation 3", "PS3", "Sony", 2006, DeviceKind.Disc, 0xFF8AA4FF),
        SystemInfo("ps4", "PlayStation 4", "PS4", "Sony", 2013, DeviceKind.Disc, 0xFF3D6BFF),
        SystemInfo("psp", "PlayStation Portable", "PSP", "Sony", 2004, DeviceKind.Handheld, 0xFF9AA5B8, listOf("psp-minis")),
        SystemInfo("psvita", "PlayStation Vita", "VITA", "Sony", 2011, DeviceKind.Handheld, 0xFF4FA3FF),
        // Sega
        SystemInfo("sg1000", "SG-1000", "SG-1000", "Sega", 1983, DeviceKind.Console, 0xFFFF6B6B),
        SystemInfo("sms", "Master System", "SMS", "Sega", 1985, DeviceKind.Console, 0xFFFF4040),
        SystemInfo("genesis", "Mega Drive / Genesis", "MD", "Sega", 1988, DeviceKind.Console, 0xFF3B82F6, listOf("genesis-slash-megadrive", "megadrive")),
        SystemInfo("gamegear", "Game Gear", "GG", "Sega", 1990, DeviceKind.Handheld, 0xFF38BDF8),
        SystemInfo("segacd", "Mega-CD / Sega CD", "MCD", "Sega", 1991, DeviceKind.Disc, 0xFF60A5FA),
        SystemInfo("sega32", "32X", "32X", "Sega", 1994, DeviceKind.Console, 0xFFF59E0B, listOf("sega-32x")),
        SystemInfo("saturn", "Saturn", "SAT", "Sega", 1994, DeviceKind.Disc, 0xFF94A3B8),
        SystemInfo("dc", "Dreamcast", "DC", "Sega", 1998, DeviceKind.Disc, 0xFFFF7A1A, listOf("dreamcast")),
        SystemInfo("sega-pico", "Sega Pico", "PICO", "Sega", 1993, DeviceKind.Console, 0xFFFF8BD0, listOf("pico")),
        SystemInfo("naomi", "NAOMI", "NAOMI", "Sega", 1998, DeviceKind.Arcade, 0xFFFF9F43, listOf("naomi2", "naomigd")),
        // Microsoft
        SystemInfo("xbox", "Xbox", "XBOX", "Microsoft", 2001, DeviceKind.Disc, 0xFF22C55E),
        SystemInfo("xbox360", "Xbox 360", "X360", "Microsoft", 2005, DeviceKind.Disc, 0xFF84CC16),
        // Atari
        SystemInfo("atari2600", "Atari 2600", "2600", "Atari", 1977, DeviceKind.Console, 0xFFFF8A3D),
        SystemInfo("atari5200", "Atari 5200", "5200", "Atari", 1982, DeviceKind.Console, 0xFFFFA94D),
        SystemInfo("atari7800", "Atari 7800", "7800", "Atari", 1986, DeviceKind.Console, 0xFFFF6A3D),
        SystemInfo("lynx", "Lynx", "LYNX", "Atari", 1989, DeviceKind.Handheld, 0xFFFFC53D),
        SystemInfo("jaguar", "Jaguar", "JAG", "Atari", 1993, DeviceKind.Console, 0xFFFF3D3D),
        SystemInfo("atari-jaguar-cd", "Jaguar CD", "JAGCD", "Atari", 1995, DeviceKind.Disc, 0xFFFF5C5C),
        SystemInfo("atari-st", "Atari ST", "ST", "Atari", 1985, DeviceKind.Computer, 0xFFE5E7EB),
        SystemInfo("atari800", "Atari 8-bit", "A800", "Atari", 1979, DeviceKind.Computer, 0xFFFDBA74, listOf("atari8bit", "atari-xegs")),
        // NEC
        SystemInfo("tg16", "TurboGrafx-16 / PC Engine", "PCE", "NEC", 1987, DeviceKind.Console, 0xFFF97316, listOf("turbografx16--1", "pc-engine", "supergrafx")),
        SystemInfo("turbografx-cd", "TurboGrafx-CD / PC Engine CD", "PCECD", "NEC", 1988, DeviceKind.Disc, 0xFFFB923C, listOf("turbografx-16-slash-pc-engine-cd", "pc-engine-cd")),
        SystemInfo("pc-fx", "PC-FX", "PC-FX", "NEC", 1994, DeviceKind.Disc, 0xFFFDA4AF),
        SystemInfo("pc-9800-series", "PC-98", "PC-98", "NEC", 1982, DeviceKind.Computer, 0xFFCBD5E1),
        // SNK
        SystemInfo("neogeoaes", "Neo Geo AES", "AES", "SNK", 1990, DeviceKind.Console, 0xFFFFD700),
        SystemInfo("neogeomvs", "Neo Geo MVS", "MVS", "SNK", 1990, DeviceKind.Arcade, 0xFFFFC300),
        SystemInfo("neo-geo-cd", "Neo Geo CD", "NGCD", "SNK", 1994, DeviceKind.Disc, 0xFFFFE14D),
        SystemInfo("neo-geo-pocket", "Neo Geo Pocket", "NGP", "SNK", 1998, DeviceKind.Handheld, 0xFFE2E8F0),
        SystemInfo("neo-geo-pocket-color", "Neo Geo Pocket Color", "NGPC", "SNK", 1999, DeviceKind.Handheld, 0xFF7DD3FC),
        // Bandai
        SystemInfo("wonderswan", "WonderSwan", "WS", "Bandai", 1999, DeviceKind.Handheld, 0xFFA3E635),
        SystemInfo("wonderswan-color", "WonderSwan Color", "WSC", "Bandai", 2000, DeviceKind.Handheld, 0xFF34D399),
        // Others
        SystemInfo("3do", "3DO", "3DO", "Panasonic", 1993, DeviceKind.Disc, 0xFFFBBF24),
        SystemInfo("philips-cd-i", "CD-i", "CD-I", "Philips", 1990, DeviceKind.Disc, 0xFF60A5FA),
        SystemInfo("colecovision", "ColecoVision", "CV", "Coleco", 1982, DeviceKind.Console, 0xFF2DD4BF),
        SystemInfo("intellivision", "Intellivision", "INTV", "Mattel", 1979, DeviceKind.Console, 0xFFD4A373),
        SystemInfo("vectrex", "Vectrex", "VEC", "GCE", 1982, DeviceKind.Console, 0xFF22E5FF),
        SystemInfo("odyssey-2", "Odyssey 2", "O2", "Magnavox", 1978, DeviceKind.Console, 0xFFFF7849),
        SystemInfo("fairchild-channel-f", "Channel F", "CHF", "Fairchild", 1976, DeviceKind.Console, 0xFFE8A87C),
        SystemInfo("supervision", "Supervision", "SV", "Watara", 1992, DeviceKind.Handheld, 0xFFB5E48C),
        SystemInfo("mega-duck-slash-cougar-boy", "Mega Duck", "DUCK", "Welback", 1993, DeviceKind.Handheld, 0xFFFFE066),
        SystemInfo("arduboy", "Arduboy", "ARDU", "Arduboy", 2015, DeviceKind.Handheld, 0xFFC4F1F9),
        SystemInfo("playdate", "Playdate", "PD", "Panic", 2022, DeviceKind.Handheld, 0xFFFFE600),
        // Computers
        SystemInfo("msx", "MSX", "MSX", "ASCII", 1983, DeviceKind.Computer, 0xFF93C5FD),
        SystemInfo("msx2", "MSX2", "MSX2", "ASCII", 1985, DeviceKind.Computer, 0xFFA5B4FC, listOf("msx2plus", "msx-turbo")),
        SystemInfo("acpc", "Amstrad CPC", "CPC", "Amstrad", 1984, DeviceKind.Computer, 0xFF5EEAD4),
        SystemInfo("c64", "Commodore 64", "C64", "Commodore", 1982, DeviceKind.Computer, 0xFF818CF8, listOf("c128")),
        SystemInfo("vic-20", "VIC-20", "VIC20", "Commodore", 1980, DeviceKind.Computer, 0xFFA78BFA),
        SystemInfo("amiga", "Amiga", "AMIGA", "Commodore", 1985, DeviceKind.Computer, 0xFFF472B6),
        SystemInfo("amiga-cd32", "Amiga CD32", "CD32", "Commodore", 1993, DeviceKind.Disc, 0xFFF9A8D4),
        SystemInfo("zxs", "ZX Spectrum", "ZX", "Sinclair", 1982, DeviceKind.Computer, 0xFFFF5F5F, listOf("zx-spectrum")),
        SystemInfo("x68000", "X68000", "X68K", "Sharp", 1987, DeviceKind.Computer, 0xFFCBD5E1),
        SystemInfo("fm-towns", "FM Towns", "TOWNS", "Fujitsu", 1989, DeviceKind.Computer, 0xFFE2E8F0),
        SystemInfo("appleii", "Apple II", "APL2", "Apple", 1977, DeviceKind.Computer, 0xFF86EFAC),
        SystemInfo("dos", "MS-DOS", "DOS", "PC", 1981, DeviceKind.Computer, 0xFFD1D5DB, listOf("pc-booter")),
        SystemInfo("win", "Windows", "WIN", "PC", 1985, DeviceKind.Computer, 0xFF38BDF8, listOf("windows")),
        SystemInfo("scummvm", "ScummVM", "SCUMM", "Various", 2001, DeviceKind.Computer, 0xFF4ADE80),
        // Arcade
        SystemInfo("arcade", "Arcade", "ARC", "Various", 1971, DeviceKind.Arcade, 0xFFFF2BD6, listOf("mame", "fbneo", "fba")),
        SystemInfo("cps1", "CP System", "CPS1", "Capcom", 1988, DeviceKind.Arcade, 0xFFFFB4E6),
        SystemInfo("cps2", "CP System II", "CPS2", "Capcom", 1993, DeviceKind.Arcade, 0xFF67E8F9),
        SystemInfo("cps3", "CP System III", "CPS3", "Capcom", 1996, DeviceKind.Arcade, 0xFFC4B5FD),
        SystemInfo("atomiswave", "Atomiswave", "AW", "Sammy", 2003, DeviceKind.Arcade, 0xFFFDE047),
        SystemInfo("daphne", "Laserdisc", "LD", "Various", 1983, DeviceKind.Arcade, 0xFFFCA5A5),
        // Other
        SystemInfo("android", "Android", "APK", "Google", 2008, DeviceKind.Other, 0xFF3DDC84),
        SystemInfo("ports", "Ports", "PORTS", "Various", 1990, DeviceKind.Computer, 0xFFA3A3A3),
    )

    private val bySlug: Map<String, SystemInfo> = buildMap {
        all.forEach { info ->
            put(info.slug, info)
            info.aliases.forEach { putIfAbsent(it, info) }
        }
    }

    val systems: List<SystemInfo> get() = all

    /** Finds a system by RomM's slug or folder name, or null for systems the app doesn't know. */
    fun find(slug: String?, fsSlug: String? = null): SystemInfo? =
        slug?.lowercase()?.let(bySlug::get) ?: fsSlug?.lowercase()?.let(bySlug::get)

    /** A best-effort label for a system the catalog doesn't know: initials of its name. */
    fun fallbackShort(name: String): String {
        val words = name.split(' ', '-', '/').filter { it.isNotBlank() }
        val label = if (words.size == 1) words[0].take(5) else words.joinToString("") { it.take(1) }.take(5)
        return label.uppercase()
    }
}

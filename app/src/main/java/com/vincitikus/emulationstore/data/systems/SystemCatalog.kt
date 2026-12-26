package com.vincitikus.emulationstore.data.systems

/** The kind of device, which picks the shape drawn for systems without a logo. */
enum class DeviceKind { Console, Handheld, Disc, Computer, Arcade, Other }

/**
 * What the app knows about a system: names, maker, year, accent colour, the folder names people
 * use for it, and its name in the libretro thumbnail library (for cover art).
 */
data class SystemInfo(
    /** Canonical id; matches RomM's platform slug where RomM has one. */
    val slug: String,
    val name: String,
    val short: String,
    val maker: String,
    val year: Int,
    val kind: DeviceKind,
    val color: Long,
    /** Other RomM slugs and common folder names for the same system. */
    val aliases: List<String> = emptyList(),
    val libretro: String? = null,
)

object SystemCatalog {
    private fun s(
        slug: String, name: String, short: String, maker: String, year: Int, kind: DeviceKind, color: Long,
        libretro: String? = null, vararg aliases: String,
    ) = SystemInfo(slug, name, short, maker, year, kind, color, aliases.toList(), libretro)

    private val C = DeviceKind.Console
    private val H = DeviceKind.Handheld
    private val D = DeviceKind.Disc
    private val PC = DeviceKind.Computer
    private val A = DeviceKind.Arcade

    val systems: List<SystemInfo> = listOf(
        // Nintendo
        s("nes", "Nintendo Entertainment System", "NES", "Nintendo", 1983, C, 0xFFFF4D6D, "Nintendo - Nintendo Entertainment System", "famicom", "fc", "nintendo"),
        s("fds", "Famicom Disk System", "FDS", "Nintendo", 1986, C, 0xFFFFB020, "Nintendo - Family Computer Disk System", "famicomdisksystem", "disksystem"),
        s("snes", "Super Nintendo", "SNES", "Nintendo", 1990, C, 0xFFA66BFF, "Nintendo - Super Nintendo Entertainment System", "sfam", "sfc", "superfamicom", "supernintendo", "snesna", "satellaview"),
        s("n64", "Nintendo 64", "N64", "Nintendo", 1996, C, 0xFF3DDC97, "Nintendo - Nintendo 64", "nintendo64", "64dd", "n64dd"),
        s("ngc", "GameCube", "GCN", "Nintendo", 2001, D, 0xFF8B7CFF, "Nintendo - GameCube", "gc", "gamecube", "gcn"),
        s("wii", "Wii", "WII", "Nintendo", 2006, D, 0xFF7FE7FF, "Nintendo - Wii"),
        s("wiiu", "Wii U", "WII U", "Nintendo", 2012, D, 0xFF22C9FF, "Nintendo - Wii U"),
        s("switch", "Switch", "NSW", "Nintendo", 2017, H, 0xFFFF3B5C, null, "nintendoswitch", "ns", "nsw"),
        s("switch-2", "Switch 2", "NS2", "Nintendo", 2025, H, 0xFFFF2BD6, null, "switch2", "ns2"),
        s("gb", "Game Boy", "GB", "Nintendo", 1989, H, 0xFF9BE15D, "Nintendo - Game Boy", "gameboy"),
        s("gbc", "Game Boy Color", "GBC", "Nintendo", 1998, H, 0xFFFFD23F, "Nintendo - Game Boy Color", "gameboycolor"),
        s("gba", "Game Boy Advance", "GBA", "Nintendo", 2001, H, 0xFF6C63FF, "Nintendo - Game Boy Advance", "gameboyadvance"),
        s("nds", "Nintendo DS", "NDS", "Nintendo", 2004, H, 0xFFB8C4FF, "Nintendo - Nintendo DS", "ds", "nintendods", "nintendo-dsi", "dsi"),
        s("3ds", "Nintendo 3DS", "3DS", "Nintendo", 2011, H, 0xFFFF5A7A, "Nintendo - Nintendo 3DS", "n3ds", "nintendo3ds", "new-nintendo-3ds"),
        s("virtualboy", "Virtual Boy", "VB", "Nintendo", 1995, H, 0xFFFF2E2E, "Nintendo - Virtual Boy", "vb"),
        s("g-and-w", "Game & Watch", "G&W", "Nintendo", 1980, H, 0xFFFFC857, "Handheld Electronic Game", "gameandwatch", "gw"),
        s("pokemon-mini", "Pokémon Mini", "PMINI", "Nintendo", 2001, H, 0xFFFFE066, "Nintendo - Pokemon Mini", "pokemini"),
        // Sony
        s("psx", "PlayStation", "PS1", "Sony", 1994, D, 0xFFB0B8C8, "Sony - PlayStation", "ps1", "ps", "playstation", "playstation1"),
        s("ps2", "PlayStation 2", "PS2", "Sony", 2000, D, 0xFF4D7CFF, "Sony - PlayStation 2", "playstation2"),
        s("ps3", "PlayStation 3", "PS3", "Sony", 2006, D, 0xFF8AA4FF, "Sony - PlayStation 3", "playstation3"),
        s("ps4", "PlayStation 4", "PS4", "Sony", 2013, D, 0xFF3D6BFF, null, "playstation4"),
        s("psp", "PlayStation Portable", "PSP", "Sony", 2004, H, 0xFF9AA5B8, "Sony - PlayStation Portable", "playstationportable", "psp-minis"),
        s("psvita", "PlayStation Vita", "VITA", "Sony", 2011, H, 0xFF4FA3FF, "Sony - PlayStation Vita", "vita", "psv"),
        // Sega
        s("sg1000", "SG-1000", "SG-1000", "Sega", 1983, C, 0xFFFF6B6B, "Sega - SG-1000", "sg"),
        s("sms", "Master System", "SMS", "Sega", 1985, C, 0xFFFF4040, "Sega - Master System - Mark III", "mastersystem", "segamastersystem"),
        s("genesis", "Mega Drive / Genesis", "MD", "Sega", 1988, C, 0xFF3B82F6, "Sega - Mega Drive - Genesis", "genesis-slash-megadrive", "megadrive", "md", "segagenesis", "segamegadrive"),
        s("gamegear", "Game Gear", "GG", "Sega", 1990, H, 0xFF38BDF8, "Sega - Game Gear", "gg", "segagamegear"),
        s("segacd", "Mega-CD / Sega CD", "MCD", "Sega", 1991, D, 0xFF60A5FA, "Sega - Mega-CD - Sega CD", "megacd", "scd"),
        s("sega32", "32X", "32X", "Sega", 1994, C, 0xFFF59E0B, "Sega - 32X", "sega-32x", "32x", "sega32x"),
        s("saturn", "Saturn", "SAT", "Sega", 1994, D, 0xFF94A3B8, "Sega - Saturn", "segasaturn"),
        s("dc", "Dreamcast", "DC", "Sega", 1998, D, 0xFFFF7A1A, "Sega - Dreamcast", "dreamcast", "segadreamcast"),
        s("sega-pico", "Sega Pico", "PICO", "Sega", 1993, C, 0xFFFF8BD0, "Sega - PICO", "segapico"),
        s("naomi", "NAOMI", "NAOMI", "Sega", 1998, A, 0xFFFF9F43, "Sega - Naomi", "naomi2", "naomigd"),
        // Microsoft
        s("xbox", "Xbox", "XBOX", "Microsoft", 2001, D, 0xFF22C55E, "Microsoft - Xbox", "ogxbox", "originalxbox", "xboxoriginal"),
        s("xbox360", "Xbox 360", "X360", "Microsoft", 2005, D, 0xFF84CC16, "Microsoft - Xbox 360", "x360", "xb360"),
        // Atari
        s("atari2600", "Atari 2600", "2600", "Atari", 1977, C, 0xFFFF8A3D, "Atari - 2600", "2600", "vcs"),
        s("atari5200", "Atari 5200", "5200", "Atari", 1982, C, 0xFFFFA94D, "Atari - 5200", "5200"),
        s("atari7800", "Atari 7800", "7800", "Atari", 1986, C, 0xFFFF6A3D, "Atari - 7800", "7800"),
        s("lynx", "Lynx", "LYNX", "Atari", 1989, H, 0xFFFFC53D, "Atari - Lynx", "atarilynx"),
        s("jaguar", "Jaguar", "JAG", "Atari", 1993, C, 0xFFFF3D3D, "Atari - Jaguar", "atarijaguar", "jag"),
        s("atari-jaguar-cd", "Jaguar CD", "JAGCD", "Atari", 1995, D, 0xFFFF5C5C, null, "jaguarcd", "atarijaguarcd"),
        s("atari-st", "Atari ST", "ST", "Atari", 1985, PC, 0xFFE5E7EB, "Atari - ST", "atarist"),
        s("atari800", "Atari 8-bit", "A800", "Atari", 1979, PC, 0xFFFDBA74, "Atari - 8-bit", "atari8bit", "atari-xegs", "atarixe"),
        // NEC
        s("tg16", "TurboGrafx-16 / PC Engine", "PCE", "NEC", 1987, C, 0xFFF97316, "NEC - PC Engine - TurboGrafx 16", "turbografx16--1", "pcengine", "pce", "turbografx", "turbografx16", "supergrafx"),
        s("turbografx-cd", "TurboGrafx-CD / PC Engine CD", "PCECD", "NEC", 1988, D, 0xFFFB923C, "NEC - PC Engine CD - TurboGrafx-CD", "turbografx-16-slash-pc-engine-cd", "pcenginecd", "pcecd", "tgcd", "turbografxcd"),
        s("pc-fx", "PC-FX", "PC-FX", "NEC", 1994, D, 0xFFFDA4AF, "NEC - PC-FX", "pcfx"),
        s("pc-9800-series", "PC-98", "PC-98", "NEC", 1982, PC, 0xFFCBD5E1, "NEC - PC-98", "pc98"),
        // SNK
        s("neogeoaes", "Neo Geo AES", "AES", "SNK", 1990, C, 0xFFFFD700, "SNK - Neo Geo", "neogeo", "aes"),
        s("neogeomvs", "Neo Geo MVS", "MVS", "SNK", 1990, A, 0xFFFFC300, "SNK - Neo Geo", "mvs"),
        s("neo-geo-cd", "Neo Geo CD", "NGCD", "SNK", 1994, D, 0xFFFFE14D, "SNK - Neo Geo CD", "neogeocd", "neocd"),
        s("neo-geo-pocket", "Neo Geo Pocket", "NGP", "SNK", 1998, H, 0xFFE2E8F0, "SNK - Neo Geo Pocket", "ngp", "neogeopocket"),
        s("neo-geo-pocket-color", "Neo Geo Pocket Color", "NGPC", "SNK", 1999, H, 0xFF7DD3FC, "SNK - Neo Geo Pocket Color", "ngpc", "neogeopocketcolor"),
        // Bandai
        s("wonderswan", "WonderSwan", "WS", "Bandai", 1999, H, 0xFFA3E635, "Bandai - WonderSwan", "ws"),
        s("wonderswan-color", "WonderSwan Color", "WSC", "Bandai", 2000, H, 0xFF34D399, "Bandai - WonderSwan Color", "wsc", "wonderswancolor"),
        // Others
        s("3do", "3DO", "3DO", "Panasonic", 1993, D, 0xFFFBBF24, "The 3DO Company - 3DO", "panasonic3do"),
        s("philips-cd-i", "CD-i", "CD-I", "Philips", 1990, D, 0xFF60A5FA, "Philips - CD-i", "cdi", "cdimono1"),
        s("colecovision", "ColecoVision", "CV", "Coleco", 1982, C, 0xFF2DD4BF, "Coleco - ColecoVision", "coleco"),
        s("intellivision", "Intellivision", "INTV", "Mattel", 1979, C, 0xFFD4A373, "Mattel - Intellivision", "intv"),
        s("vectrex", "Vectrex", "VEC", "GCE", 1982, C, 0xFF22E5FF, "GCE - Vectrex"),
        s("odyssey-2", "Odyssey 2", "O2", "Magnavox", 1978, C, 0xFFFF7849, "Magnavox - Odyssey2", "odyssey2", "videopac", "o2em"),
        s("fairchild-channel-f", "Channel F", "CHF", "Fairchild", 1976, C, 0xFFE8A87C, "Fairchild - Channel F", "channelf"),
        s("supervision", "Supervision", "SV", "Watara", 1992, H, 0xFFB5E48C, "Watara - Supervision", "watara"),
        s("mega-duck-slash-cougar-boy", "Mega Duck", "DUCK", "Welback", 1993, H, 0xFFFFE066, null, "megaduck"),
        s("arduboy", "Arduboy", "ARDU", "Arduboy", 2015, H, 0xFFC4F1F9, "Arduboy Inc - Arduboy"),
        s("playdate", "Playdate", "PD", "Panic", 2022, H, 0xFFFFE600),
        // Computers
        s("msx", "MSX", "MSX", "ASCII", 1983, PC, 0xFF93C5FD, "Microsoft - MSX", "msx1"),
        s("msx2", "MSX2", "MSX2", "ASCII", 1985, PC, 0xFFA5B4FC, "Microsoft - MSX2", "msx2plus", "msx-turbo"),
        s("acpc", "Amstrad CPC", "CPC", "Amstrad", 1984, PC, 0xFF5EEAD4, "Amstrad - CPC", "amstradcpc", "cpc", "amstrad"),
        s("c64", "Commodore 64", "C64", "Commodore", 1982, PC, 0xFF818CF8, "Commodore - 64", "commodore64", "c128"),
        s("vic-20", "VIC-20", "VIC20", "Commodore", 1980, PC, 0xFFA78BFA, "Commodore - VIC-20", "vic20"),
        s("amiga", "Amiga", "AMIGA", "Commodore", 1985, PC, 0xFFF472B6, "Commodore - Amiga", "commodoreamiga", "amiga500", "amiga1200"),
        s("amiga-cd32", "Amiga CD32", "CD32", "Commodore", 1993, D, 0xFFF9A8D4, "Commodore - CD32", "amigacd32", "cd32"),
        s("zxs", "ZX Spectrum", "ZX", "Sinclair", 1982, PC, 0xFFFF5F5F, "Sinclair - ZX Spectrum", "zx-spectrum", "zxspectrum", "spectrum"),
        s("x68000", "X68000", "X68K", "Sharp", 1987, PC, 0xFFCBD5E1, "Sharp - X68000", "sharp-x68000"),
        s("fm-towns", "FM Towns", "TOWNS", "Fujitsu", 1989, PC, 0xFFE2E8F0, null, "fmtowns"),
        s("appleii", "Apple II", "APL2", "Apple", 1977, PC, 0xFF86EFAC, null, "apple2", "apple-ii"),
        s("dos", "MS-DOS", "DOS", "PC", 1981, PC, 0xFFD1D5DB, "DOS", "msdos", "pc", "pc-booter"),
        s("win", "Windows", "WIN", "PC", 1985, PC, 0xFF38BDF8, null, "windows"),
        s("scummvm", "ScummVM", "SCUMM", "Various", 2001, PC, 0xFF4ADE80, "ScummVM"),
        // Arcade
        s("arcade", "Arcade", "ARC", "Various", 1971, A, 0xFFFF2BD6, "MAME", "mame", "fbneo", "fba", "fbn", "mame2003", "mame2003plus"),
        s("cps1", "CP System", "CPS1", "Capcom", 1988, A, 0xFFFFB4E6, "FBNeo - Arcade Games"),
        s("cps2", "CP System II", "CPS2", "Capcom", 1993, A, 0xFF67E8F9, "FBNeo - Arcade Games"),
        s("cps3", "CP System III", "CPS3", "Capcom", 1996, A, 0xFFC4B5FD, "FBNeo - Arcade Games"),
        s("atomiswave", "Atomiswave", "AW", "Sammy", 2003, A, 0xFFFDE047, "Sammy - Atomiswave"),
        s("daphne", "Laserdisc", "LD", "Various", 1983, A, 0xFFFCA5A5, null, "laserdisc", "hypseus"),
        // Other
        s("android", "Android", "APK", "Google", 2008, DeviceKind.Other, 0xFF3DDC84),
        s("ports", "Ports", "PORTS", "Various", 1990, PC, 0xFFA3A3A3),
    )

    private val bySlug: Map<String, SystemInfo> = systems.associateBy { it.slug }

    /** Every slug, alias and name in a punctuation-free form, for forgiving folder matching. */
    private val byLooseName: Map<String, SystemInfo> = buildMap {
        systems.forEach { info ->
            (listOf(info.slug, info.name, info.short) + info.aliases).forEach { putIfAbsent(loose(it), info) }
        }
    }

    fun get(slug: String): SystemInfo? = bySlug[slug]

    /**
     * Whether a system's emulators need its games out of the zip. Disc and newer handheld games
     * do. Cartridge and arcade emulators read zips, and a Vita game is installed from its zip.
     */
    fun unzipByDefault(slug: String): Boolean = get(slug)?.kind == DeviceKind.Disc || slug in UnzippedHandhelds

    private val UnzippedHandhelds = setOf("3ds", "switch", "switch-2", "psp")

    /**
     * Finds a system from any of the given names (RomM slug, folder name, display name).
     * "Mega Drive", "megadrive" and "mega-drive" all match.
     */
    fun find(vararg names: String?): SystemInfo? =
        names.firstNotNullOfOrNull { name -> name?.takeIf { it.isNotBlank() }?.let { byLooseName[loose(it)] } }

    /** A best-effort label for a system the catalog doesn't know: initials of its name. */
    fun fallbackShort(name: String): String {
        val words = name.split(' ', '-', '/', '_').filter { it.isNotBlank() }
        val label = if (words.size == 1) words[0].take(5) else words.joinToString("") { it.take(1) }.take(5)
        return label.uppercase()
    }

    private fun loose(text: String): String = text.lowercase().filter { it.isLetterOrDigit() }
}

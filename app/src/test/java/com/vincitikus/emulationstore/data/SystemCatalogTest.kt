package com.vincitikus.emulationstore.data

import com.vincitikus.emulationstore.data.systems.SystemCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SystemCatalogTest {
    @Test fun findsBySlugAliasOrFolder() {
        assertEquals("SNES", SystemCatalog.find("snes")?.short)
        assertEquals("MD", SystemCatalog.find("genesis-slash-megadrive")?.short)
        assertEquals("PS1", SystemCatalog.find("unknown", "psx")?.short)
        assertNull(SystemCatalog.find("not-a-system"))
    }

    @Test fun slugsAreUnique() {
        val slugs = SystemCatalog.systems.flatMap { listOf(it.slug) + it.aliases }
        assertEquals(slugs.size, slugs.toSet().size)
    }

    @Test fun fallbackLabel() {
        assertEquals("CI", SystemCatalog.fallbackShort("Casio Imaginary"))
        assertEquals("PLAYD", SystemCatalog.fallbackShort("Playdate"))
    }
}

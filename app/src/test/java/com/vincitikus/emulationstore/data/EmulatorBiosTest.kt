package com.vincitikus.emulationstore.data

import android.content.Context
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsProvider
import androidx.test.core.app.ApplicationProvider
import com.vincitikus.emulationstore.data.emulators.DocumentTree
import com.vincitikus.emulationstore.data.emulators.EmulatorBios
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class EmulatorBiosTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var work: File
    private lateinit var bios: File

    @Before fun folders() {
        work = File(context.cacheDir, "emulator-bios").apply { deleteRecursively(); mkdirs() }
        bios = File(work, "bios").apply { mkdirs() }
        EmulatorFolder.base = File(work, "emulator").apply { mkdirs() }
    }

    private fun file(dir: File, path: String, text: String) = File(dir, path).apply { parentFile?.mkdirs(); writeText(text) }

    @Test fun retroArchGetsTheFilesWhereItsCoresLook() {
        file(bios, "scph5501.bin", "bios")
        file(bios, "@eaDir/thumb.jpg", "junk")
        val shared = File(work, "shared")

        assertEquals(1, EmulatorBios.copyToRetroArch("psx", bios, shared))
        assertEquals("bios", File(shared, "RetroArch/system/scph5501.bin").readText())
        assertFalse(File(shared, "RetroArch/system/@eaDir").exists())
        // A second run has nothing left to do.
        assertEquals(0, EmulatorBios.copyToRetroArch("psx", bios, shared))

        // Some cores look in a folder of their own.
        file(bios, "dc_boot.bin", "boot")
        EmulatorBios.copyToRetroArch("dreamcast", bios, shared)
        assertTrue(File(shared, "RetroArch/system/dc/dc_boot.bin").isFile)
        EmulatorBios.copyToRetroArch("ps2", bios, shared)
        assertTrue(File(shared, "RetroArch/system/pcsx2/bios/scph5501.bin").isFile)
        // RetroArch has no Switch core, so nothing is copied for it.
        assertNull(EmulatorBios.retroArchFolder("switch"))
        assertEquals(0, EmulatorBios.copyToRetroArch("switch", bios, shared))
    }

    @Test fun whatIsAlreadyInRetroArchIsLeftAlone() {
        val shared = File(work, "shared")
        val save = file(shared, "RetroArch/system/dc/vmu_save_A1.bin", "a save")
        file(bios, "dc_boot.bin", "boot")
        EmulatorBios.copyToRetroArch("dreamcast", bios, shared)
        assertEquals("a save", save.readText())
    }

    @Test fun switchKeysAndFirmwareGoIntoTheEmulatorsOwnFolder() {
        file(bios, "prod.keys", "keys")
        file(bios, "title.keys", "titles")
        file(bios, "firmware/aaaa.nca", "nca one")
        file(bios, "readme.txt", "not for the emulator")
        ZipOutputStream(File(bios, "Firmware 20.0.0.zip").outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("bbbb.nca")); zip.write("nca two".toByteArray()); zip.closeEntry()
            zip.putNextEntry(ZipEntry("notes.txt")); zip.write("x".toByteArray()); zip.closeEntry()
        }
        val base = EmulatorFolder.base
        val save = file(base, "nand/user/save/0001/game.sav", "a save")
        val tree = { DocumentTree(context.contentResolver, DocumentsContract.buildTreeDocumentUri(Authority, "root")) }

        assertEquals(4, EmulatorBios.copyToFolder("switch", bios, tree()))
        assertEquals("keys", File(base, "keys/prod.keys").readText())
        assertEquals("titles", File(base, "keys/title.keys").readText())
        assertEquals("nca one", File(base, "nand/system/Contents/registered/aaaa.nca").readText())
        assertEquals("nca two", File(base, "nand/system/Contents/registered/bbbb.nca").readText())
        assertFalse(File(base, "readme.txt").exists())
        assertEquals("a save", save.readText())

        // Nothing is written twice, and a changed file replaces the old one.
        assertEquals(0, EmulatorBios.copyToFolder("switch", bios, tree()))
        file(bios, "prod.keys", "newer keys")
        assertEquals(1, EmulatorBios.copyToFolder("switch", bios, tree()))
        assertEquals("newer keys", File(base, "keys/prod.keys").readText())
    }

    @Test fun wiiUKeysGoToTheTopOfCemusFolder() {
        file(bios, "keys.txt", "keys")
        file(bios, "other.bin", "x")
        val tree = DocumentTree(context.contentResolver, DocumentsContract.buildTreeDocumentUri(Authority, "root"))
        assertEquals(1, EmulatorBios.copyToFolder("wiiu", bios, tree))
        assertEquals("keys", File(EmulatorFolder.base, "keys.txt").readText())
    }

    @Before fun provider() {
        Robolectric.buildContentProvider(EmulatorFolder::class.java).create(
            ProviderInfo().apply {
                authority = Authority
                exported = true
                grantUriPermissions = true
                readPermission = android.Manifest.permission.MANAGE_DOCUMENTS
                writePermission = android.Manifest.permission.MANAGE_DOCUMENTS
            },
        )
    }

    /** An emulator's folder, offered the way Eden and Cemu offer theirs: ids are "root/<path>". */
    class EmulatorFolder : DocumentsProvider() {
        override fun onCreate() = true

        private fun file(id: String) = if (id == "root") base else File(base, id.removePrefix("root/"))
        private fun id(file: File) = if (file == base) "root" else "root/" + file.relativeTo(base).invariantSeparatorsPath

        private fun row(cursor: MatrixCursor, file: File) {
            cursor.newRow()
                .add(Document.COLUMN_DOCUMENT_ID, id(file))
                .add(Document.COLUMN_DISPLAY_NAME, file.name)
                .add(Document.COLUMN_SIZE, file.length())
                .add(Document.COLUMN_MIME_TYPE, if (file.isDirectory) Document.MIME_TYPE_DIR else "application/octet-stream")
        }

        override fun queryRoots(projection: Array<out String>?): Cursor = MatrixCursor(projection ?: emptyArray())
        override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor =
            MatrixCursor(projection ?: Columns).also { row(it, file(documentId)) }
        override fun queryChildDocuments(parentDocumentId: String, projection: Array<out String>?, sortOrder: String?): Cursor =
            MatrixCursor(projection ?: Columns).also { cursor -> file(parentDocumentId).listFiles().orEmpty().forEach { row(cursor, it) } }
        override fun isChildDocument(parentDocumentId: String, documentId: String) = documentId.startsWith(parentDocumentId)
        override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String {
            val made = File(file(parentDocumentId), displayName)
            if (mimeType == Document.MIME_TYPE_DIR) made.mkdirs() else made.createNewFile()
            return id(made)
        }
        override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor =
            ParcelFileDescriptor.open(file(documentId), ParcelFileDescriptor.parseMode(mode))

        companion object {
            lateinit var base: File
            val Columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_SIZE, Document.COLUMN_MIME_TYPE)
        }
    }

    private companion object {
        const val Authority = "org.example.emulator.user"
    }
}

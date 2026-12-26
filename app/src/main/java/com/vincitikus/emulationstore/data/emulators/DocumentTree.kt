package com.vincitikus.emulationstore.data.emulators

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.IOException
import java.io.InputStream

/**
 * A folder another app lets this one write to, after the user picked it in the system's folder
 * picker. Emulators keep their files where other apps cannot go; most of them offer their folder
 * this way.
 *
 * Files are only added or replaced. Nothing is deleted.
 */
class DocumentTree(private val resolver: ContentResolver, private val tree: Uri) {
    private class Child(val id: String, val size: Long, val isFolder: Boolean)

    private val children = HashMap<String, MutableMap<String, Child>>()

    /** The id of the folder at [path] below the picked one, made when it is missing. "" is the picked folder. */
    fun folder(path: String): String =
        path.split('/').filter { it.isNotBlank() }.fold(DocumentsContract.getTreeDocumentId(tree)) { parent, name ->
            val found = list(parent)[name]
            when {
                found == null -> create(parent, name, Document.MIME_TYPE_DIR)
                found.isFolder -> found.id
                else -> throw IOException("$name is a file, not a folder")
            }
        }

    /**
     * Writes [name] into the folder with id [folder]. A file that is already there with [size]
     * bytes is left alone.
     * @return true when the file was written
     */
    fun write(folder: String, name: String, size: Long, open: () -> InputStream): Boolean {
        val found = list(folder)[name]
        if (found != null && !found.isFolder && found.size == size) return false
        val id = found?.id ?: create(folder, name, "application/octet-stream")
        val output = resolver.openOutputStream(DocumentsContract.buildDocumentUriUsingTree(tree, id), "wt")
            ?: throw IOException("$name could not be opened for writing")
        output.use { out -> open().use { it.copyTo(out, BufferSize) } }
        list(folder)[name] = Child(id, size, false)
        return true
    }

    private fun create(parent: String, name: String, type: String): String {
        val made = DocumentsContract.createDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, parent), type, name)
            ?: throw IOException("$name could not be made")
        val id = DocumentsContract.getDocumentId(made)
        list(parent)[name] = Child(id, 0, type == Document.MIME_TYPE_DIR)
        return id
    }

    private fun list(parent: String): MutableMap<String, Child> = children.getOrPut(parent) {
        val found = HashMap<String, Child>()
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_SIZE, Document.COLUMN_MIME_TYPE)
        resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent), columns, null as android.os.Bundle?, null)?.use { rows ->
            while (rows.moveToNext()) {
                found[rows.getString(1) ?: continue] = Child(rows.getString(0), if (rows.isNull(2)) -1 else rows.getLong(2), rows.getString(3) == Document.MIME_TYPE_DIR)
            }
        } ?: throw IOException("The folder could not be read")
        found
    }

    private companion object {
        const val BufferSize = 256 * 1024
    }
}

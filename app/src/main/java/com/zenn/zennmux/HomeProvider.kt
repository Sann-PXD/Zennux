package com.zenn.zennmux

import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import android.webkit.MimeTypeMap
import java.io.File

// Menampilkan home terminal di file manager bawaan Android
class HomeProvider : DocumentsProvider() {
    private val home get() = File(context!!.filesDir, "home").apply { mkdirs() }

    private fun file(id: String): File {
        val base = home.path
        require((id == base || id.startsWith("$base/")) && ".." !in id.split("/")) { "di luar home" }
        return File(id)
    }

    private fun row(c: MatrixCursor, f: File) {
        val dir = f.isDirectory
        val mime = if (dir) Document.MIME_TYPE_DIR
        else MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension) ?: "application/octet-stream"
        var flags = Document.FLAG_SUPPORTS_DELETE or Document.FLAG_SUPPORTS_RENAME
        flags = flags or if (dir) Document.FLAG_DIR_SUPPORTS_CREATE else Document.FLAG_SUPPORTS_WRITE
        c.newRow()
            .add(Document.COLUMN_DOCUMENT_ID, f.path)
            .add(Document.COLUMN_DISPLAY_NAME, f.name)
            .add(Document.COLUMN_MIME_TYPE, mime)
            .add(Document.COLUMN_SIZE, f.length())
            .add(Document.COLUMN_LAST_MODIFIED, f.lastModified())
            .add(Document.COLUMN_FLAGS, flags)
    }

    private fun cursor(p: Array<out String>?) = MatrixCursor(
        p ?: arrayOf(
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS
        )
    )

    override fun onCreate() = true

    override fun queryRoots(projection: Array<out String>?): Cursor {
        val c = MatrixCursor(
            projection ?: arrayOf(
                Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_TITLE,
                Root.COLUMN_ICON, Root.COLUMN_FLAGS
            )
        )
        c.newRow()
            .add(Root.COLUMN_ROOT_ID, "home")
            .add(Root.COLUMN_DOCUMENT_ID, home.path)
            .add(Root.COLUMN_TITLE, "Zennmux")
            .add(Root.COLUMN_ICON, R.drawable.ic_zennmux_logo)
            .add(Root.COLUMN_FLAGS, Root.FLAG_SUPPORTS_CREATE or Root.FLAG_SUPPORTS_IS_CHILD)
        return c
    }

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor =
        cursor(projection).also { row(it, file(documentId)) }

    override fun queryChildDocuments(parentDocumentId: String, projection: Array<out String>?, sortOrder: String?): Cursor {
        val c = cursor(projection)
        file(parentDocumentId).listFiles()?.forEach { row(c, it) }
        return c
    }

    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor =
        ParcelFileDescriptor.open(file(documentId), ParcelFileDescriptor.parseMode(mode))

    override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String {
        val parent = file(parentDocumentId)
        val name = displayName.replace("/", "_")
        var f = File(parent, name)
        var n = 1
        while (f.exists()) f = File(parent, "${n++}_$name")
        check(if (mimeType == Document.MIME_TYPE_DIR) f.mkdir() else f.createNewFile())
        return file(f.path).path
    }

    override fun deleteDocument(documentId: String) {
        check(documentId != home.path)
        remove(file(documentId))
    }

    override fun renameDocument(documentId: String, displayName: String): String {
        val from = file(documentId)
        val to = File(from.parentFile, displayName.replace("/", "_"))
        check(!to.exists() && from.renameTo(to))
        return file(to.path).path
    }

    override fun isChildDocument(parentDocumentId: String, documentId: String) =
        documentId.startsWith("$parentDocumentId/")
}
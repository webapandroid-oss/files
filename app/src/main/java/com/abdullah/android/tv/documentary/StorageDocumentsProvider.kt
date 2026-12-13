package com.abdullah.android.tv.documentary

import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import java.io.File
import java.io.FileNotFoundException

class StorageDocumentsProvider : DocumentsProvider() {

    companion object {
        const val AUTHORITY = "com.abdullah.android.tv.documentary.documents"

        private val DEFAULT_ROOT_PROJECTION = arrayOf(
            Root.COLUMN_ROOT_ID,
            Root.COLUMN_MIME_TYPES,
            Root.COLUMN_FLAGS,
            Root.COLUMN_ICON,
            Root.COLUMN_TITLE,
            Root.COLUMN_SUMMARY,
            Root.COLUMN_DOCUMENT_ID,
            Root.COLUMN_AVAILABLE_BYTES
        )

        private val DEFAULT_DOCUMENT_PROJECTION = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_LAST_MODIFIED,
            Document.COLUMN_FLAGS,
            Document.COLUMN_SIZE
        )
    }

    override fun onCreate(): Boolean = true

    override fun queryRoots(projection: Array<out String>?): Cursor {
        val ctx = context ?: return MatrixCursor(projection ?: DEFAULT_ROOT_PROJECTION)
        val result = MatrixCursor(projection ?: DEFAULT_ROOT_PROJECTION)
        val volumes = StorageHelper.getStorageVolumes(ctx)

        for (volume in volumes) {
            result.newRow().apply {
                add(Root.COLUMN_ROOT_ID, volume.id)
                add(Root.COLUMN_DOCUMENT_ID, "${volume.id}:")
                add(Root.COLUMN_TITLE, volume.label)
                add(Root.COLUMN_SUMMARY, volume.directory.absolutePath)
                add(
                    Root.COLUMN_FLAGS,
                    Root.FLAG_SUPPORTS_CREATE or
                        Root.FLAG_SUPPORTS_IS_CHILD or
                        Root.FLAG_SUPPORTS_SEARCH or
                        Root.FLAG_LOCAL_ONLY
                )
                add(Root.COLUMN_MIME_TYPES, "*/*")
                add(Root.COLUMN_ICON, R.mipmap.ic_launcher)
                add(Root.COLUMN_AVAILABLE_BYTES, volume.directory.usableSpace)
            }
        }
        return result
    }

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        val ctx = context ?: throw FileNotFoundException("Provider context unavailable")
        val file = StorageHelper.fromDocumentId(ctx, documentId)
            ?: throw FileNotFoundException("Unknown documentId: $documentId")
        if (!file.exists()) {
            throw FileNotFoundException("Missing file for documentId: $documentId")
        }

        val result = MatrixCursor(projection ?: DEFAULT_DOCUMENT_PROJECTION)
        includeFile(result, documentId, file)
        return result
    }

    override fun queryChildDocuments(
        parentDocumentId: String,
        projection: Array<out String>?,
        sortOrder: String?
    ): Cursor {
        val ctx = context ?: throw FileNotFoundException("Provider context unavailable")
        val parent = StorageHelper.fromDocumentId(ctx, parentDocumentId)
            ?: throw FileNotFoundException("Unknown parentDocumentId: $parentDocumentId")
        if (!parent.exists() || !parent.isDirectory) {
            throw FileNotFoundException("Parent is not a directory: $parentDocumentId")
        }

        val result = MatrixCursor(projection ?: DEFAULT_DOCUMENT_PROJECTION)
        val children = parent.listFiles() ?: emptyArray()
        children
            .sortedWith(compareBy<File>({ !it.isDirectory }, { it.name.lowercase() }))
            .forEach { child ->
                val childDocId = StorageHelper.toDocumentId(ctx, child)
                includeFile(result, childDocId, child)
            }
        return result
    }

    override fun querySearchDocuments(
        rootId: String,
        query: String,
        projection: Array<out String>?
    ): Cursor {
        val ctx = context ?: throw FileNotFoundException("Provider context unavailable")
        val rootDir = StorageHelper.fromDocumentId(ctx, "$rootId:")
            ?: throw FileNotFoundException("Unknown rootId: $rootId")

        val result = MatrixCursor(projection ?: DEFAULT_DOCUMENT_PROJECTION)
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return result

        val queue = ArrayDeque<File>()
        queue.add(rootDir)
        var scanned = 0
        while (queue.isNotEmpty() && result.count < 100 && scanned < 2000) {
            val dir = queue.removeFirst()
            val children = dir.listFiles() ?: continue
            for (child in children) {
                scanned++
                if (child.name.lowercase().contains(needle)) {
                    includeFile(result, StorageHelper.toDocumentId(ctx, child), child)
                    if (result.count >= 100) break
                }
                if (child.isDirectory && !child.name.startsWith(".")) {
                    queue.add(child)
                }
            }
        }
        return result
    }

    override fun isChildDocument(parentDocumentId: String, documentId: String): Boolean {
        val ctx = context ?: return false
        val parent = StorageHelper.fromDocumentId(ctx, parentDocumentId) ?: return false
        val child = StorageHelper.fromDocumentId(ctx, documentId) ?: return false
        val parentPath = parent.path
        val childPath = child.path
        if (parentPath == childPath) return true
        val prefix = if (parentPath.endsWith(File.separator)) parentPath else "$parentPath${File.separator}"
        return childPath.startsWith(prefix)
    }

    override fun createDocument(
        parentDocumentId: String,
        mimeType: String,
        displayName: String
    ): String {
        val ctx = context ?: throw FileNotFoundException("Provider context unavailable")
        val parent = StorageHelper.fromDocumentId(ctx, parentDocumentId)
            ?: throw FileNotFoundException("Unknown parentDocumentId: $parentDocumentId")
        if (!parent.exists() || !parent.isDirectory) {
            throw FileNotFoundException("Parent is not a directory: $parentDocumentId")
        }

        val cleanName = sanitizeDisplayName(displayName)
        val target = uniqueFile(parent, cleanName, mimeType == Document.MIME_TYPE_DIR)

        val created = if (mimeType == Document.MIME_TYPE_DIR) {
            target.mkdir()
        } else {
            target.createNewFile()
        }
        if (!created) {
            throw FileNotFoundException("Failed to create document: ${target.absolutePath}")
        }
        return StorageHelper.toDocumentId(ctx, target)
    }

    override fun renameDocument(documentId: String, displayName: String): String {
        val ctx = context ?: throw FileNotFoundException("Provider context unavailable")
        val source = StorageHelper.fromDocumentId(ctx, documentId)
            ?: throw FileNotFoundException("Unknown documentId: $documentId")
        val parent = source.parentFile
            ?: throw FileNotFoundException("Cannot rename root document: $documentId")

        val cleanName = sanitizeDisplayName(displayName)
        val target = StorageHelper.safeCanonical(File(parent, cleanName))
        if (target.exists()) {
            throw FileNotFoundException("Destination already exists: ${target.name}")
        }
        if (!source.renameTo(target)) {
            throw FileNotFoundException("Failed to rename ${source.name} to $cleanName")
        }
        return StorageHelper.toDocumentId(ctx, target)
    }

    override fun deleteDocument(documentId: String) {
        val ctx = context ?: throw FileNotFoundException("Provider context unavailable")
        val target = StorageHelper.fromDocumentId(ctx, documentId)
            ?: throw FileNotFoundException("Unknown documentId: $documentId")
        if (!target.exists()) {
            throw FileNotFoundException("Document does not exist: $documentId")
        }
        val deleted = if (target.isDirectory) target.deleteRecursively() else target.delete()
        if (!deleted) {
            throw FileNotFoundException("Failed to delete: $documentId")
        }
    }

    override fun removeDocument(documentId: String, parentDocumentId: String) {
        deleteDocument(documentId)
    }

    override fun openDocument(
        documentId: String,
        mode: String,
        signal: CancellationSignal?
    ): ParcelFileDescriptor {
        val ctx = context ?: throw FileNotFoundException("Provider context unavailable")
        val file = StorageHelper.fromDocumentId(ctx, documentId)
            ?: throw FileNotFoundException("Unknown documentId: $documentId")
        val accessMode = ParcelFileDescriptor.parseMode(mode)
        return ParcelFileDescriptor.open(file, accessMode)
    }

    override fun getDocumentType(documentId: String): String {
        val ctx = context ?: throw FileNotFoundException("Provider context unavailable")
        val file = StorageHelper.fromDocumentId(ctx, documentId)
            ?: throw FileNotFoundException("Unknown documentId: $documentId")
        return StorageHelper.getMimeTypeForFile(file)
    }

    private fun includeFile(cursor: MatrixCursor, documentId: String, file: File) {
        val isDir = file.isDirectory
        val canWrite = file.canWrite()
        var flags = 0
        if (isDir) {
            if (canWrite) {
                flags = flags or Document.FLAG_DIR_SUPPORTS_CREATE or
                    Document.FLAG_SUPPORTS_DELETE or
                    Document.FLAG_SUPPORTS_RENAME
            }
        } else {
            if (canWrite) {
                flags = flags or Document.FLAG_SUPPORTS_WRITE or
                    Document.FLAG_SUPPORTS_DELETE or
                    Document.FLAG_SUPPORTS_RENAME
            }
        }

        cursor.newRow().apply {
            add(Document.COLUMN_DOCUMENT_ID, documentId)
            add(Document.COLUMN_DISPLAY_NAME, file.name.ifEmpty { documentId })
            add(Document.COLUMN_SIZE, if (isDir) 0L else file.length())
            add(Document.COLUMN_MIME_TYPE, StorageHelper.getMimeTypeForFile(file))
            add(Document.COLUMN_LAST_MODIFIED, file.lastModified())
            add(Document.COLUMN_FLAGS, flags)
        }
    }

    private fun sanitizeDisplayName(rawName: String): String {
        val trimmed = rawName.trim()
        if (trimmed.isEmpty() || trimmed == "." || trimmed == ".." || trimmed.contains('/')) {
            throw IllegalArgumentException("Invalid display name: $rawName")
        }
        return trimmed
    }

    private fun uniqueFile(parent: File, name: String, isDir: Boolean): File {
        var candidate = StorageHelper.safeCanonical(File(parent, name))
        if (!candidate.exists()) return candidate

        val dotIdx = if (isDir) -1 else name.lastIndexOf('.')
        val base = if (dotIdx > 0) name.substring(0, dotIdx) else name
        val ext = if (dotIdx > 0) name.substring(dotIdx) else ""
        var counter = 1
        while (candidate.exists()) {
            candidate = StorageHelper.safeCanonical(File(parent, "$base ($counter)$ext"))
            counter++
        }
        return candidate
    }
}

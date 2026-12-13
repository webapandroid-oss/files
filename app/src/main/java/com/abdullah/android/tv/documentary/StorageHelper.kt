package com.abdullah.android.tv.documentary

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.Locale

data class StorageVolumeInfo(
    val id: String,
    val label: String,
    val directory: File,
    val isPrimary: Boolean
)

enum class PickerMode {
    OPEN_DOCUMENT_TREE,
    OPEN_DOCUMENT,
    GET_CONTENT,
    CREATE_DOCUMENT,
    PICK_DIRECTORY
}

enum class RootKind {
    RECENT,
    IMAGES,
    VIDEOS,
    AUDIO,
    DOCUMENTS,
    DOWNLOADS,
    INTERNAL_STORAGE,
    EXTERNAL_STORAGE
}

data class RootItem(
    val id: String,
    val kind: RootKind,
    val label: String,
    val iconRes: Int,
    val directory: File? = null,
    val volume: StorageVolumeInfo? = null
)

data class DocumentEntry(
    val file: File,
    val name: String,
    val isDirectory: Boolean,
    val mimeType: String,
    val size: Long,
    val lastModified: Long,
    val selectable: Boolean
)

enum class SortOption {
    NAME_ASC,
    NAME_DESC,
    DATE_DESC,
    DATE_ASC,
    SIZE_DESC,
    SIZE_ASC,
    TYPE_ASC
}

object StorageHelper {

    private val DOCUMENT_EXTENSIONS = setOf(
        "pdf", "txt", "md", "csv", "json", "xml", "html", "htm", "rtf",
        "doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods", "odp",
        "epub", "zip", "rar", "7z", "tar", "gz", "apk"
    )

    fun hasStoragePermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)
        } else {
            val readGranted = context.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
            val writeGranted = context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
            readGranted && writeGranted
        }
    }

    fun hasAnyMediaPermission(context: Context): Boolean {
        if (hasStoragePermission(context)) return true
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED ||
                context.checkSelfPermission(Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED ||
                context.checkSelfPermission(Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED
        } else {
            context.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun extractMimeFilters(intent: Intent?): List<String> {
        if (intent == null) return listOf("*/*")
        val extraMimes = intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)
            ?.map { it.trim().lowercase(Locale.US) }
            ?.filter { it.isNotEmpty() }
        if (!extraMimes.isNullOrEmpty()) return extraMimes

        val single = intent.type?.trim()?.lowercase(Locale.US)
        return if (!single.isNullOrEmpty()) listOf(single) else listOf("*/*")
    }

    fun matchesMimeFilters(mimeType: String, filters: List<String>): Boolean {
        if (filters.isEmpty()) return true
        val normalized = mimeType.substringBefore(';').trim().lowercase(Locale.US)
        for (rawPattern in filters) {
            val pattern = rawPattern.substringBefore(';').trim().lowercase(Locale.US)
            if (pattern == "*/*" || pattern == "*") return true
            if (pattern.endsWith("/*")) {
                val prefix = pattern.removeSuffix("*")
                if (normalized.startsWith(prefix)) return true
            } else if (normalized == pattern) {
                return true
            }
        }
        return false
    }

    fun filtersSupportCategory(filters: List<String>, categoryPrefix: String): Boolean {
        for (raw in filters) {
            val pattern = raw.substringBefore(';').trim().lowercase(Locale.US)
            if (pattern == "*/*" || pattern == "*") return true
            if (pattern.startsWith("$categoryPrefix/")) return true
        }
        return false
    }

    fun filtersSupportDocuments(filters: List<String>): Boolean {
        for (raw in filters) {
            val pattern = raw.substringBefore(';').trim().lowercase(Locale.US)
            if (pattern == "*/*" || pattern == "*") return true
            if (pattern.startsWith("application/") || pattern.startsWith("text/")) return true
        }
        return false
    }

    fun getMimeTypeForFile(file: File): String {
        if (file.isDirectory) return DocumentsContract.Document.MIME_TYPE_DIR
        val ext = file.name.substringAfterLast('.', "").lowercase(Locale.US)
        if (ext.isNotEmpty()) {
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)?.let { return it }
            when (ext) {
                "mkv" -> return "video/x-matroska"
                "flac" -> return "audio/flac"
                "opus" -> return "audio/opus"
                "m4a" -> return "audio/mp4"
                "aac" -> return "audio/aac"
                "ogg" -> return "audio/ogg"
                "webp" -> return "image/webp"
                "md" -> return "text/markdown"
                "json" -> return "application/json"
                "apk" -> return "application/vnd.android.package-archive"
                "7z" -> return "application/x-7z-compressed"
                "rar" -> return "application/vnd.rar"
            }
        }
        return "application/octet-stream"
    }

    fun buildRoots(
        context: Context,
        mode: PickerMode,
        mimeFilters: List<String>,
        showInternalStorage: Boolean
    ): List<RootItem> {
        val roots = ArrayList<RootItem>()
        val volumes = getStorageVolumes(context)

        if (mode == PickerMode.OPEN_DOCUMENT || mode == PickerMode.GET_CONTENT) {
            roots.add(
                RootItem(
                    id = "recent",
                    kind = RootKind.RECENT,
                    label = context.getString(R.string.root_recent),
                    iconRes = R.drawable.ic_recent
                )
            )
            if (filtersSupportCategory(mimeFilters, "image")) {
                roots.add(
                    RootItem(
                        id = "images",
                        kind = RootKind.IMAGES,
                        label = context.getString(R.string.root_images),
                        iconRes = R.drawable.ic_image
                    )
                )
            }
            if (filtersSupportCategory(mimeFilters, "video")) {
                roots.add(
                    RootItem(
                        id = "videos",
                        kind = RootKind.VIDEOS,
                        label = context.getString(R.string.root_videos),
                        iconRes = R.drawable.ic_video
                    )
                )
            }
            if (filtersSupportCategory(mimeFilters, "audio")) {
                roots.add(
                    RootItem(
                        id = "audio",
                        kind = RootKind.AUDIO,
                        label = context.getString(R.string.root_audio),
                        iconRes = R.drawable.ic_audio
                    )
                )
            }
            if (filtersSupportDocuments(mimeFilters)) {
                roots.add(
                    RootItem(
                        id = "documents",
                        kind = RootKind.DOCUMENTS,
                        label = context.getString(R.string.root_documents),
                        iconRes = R.drawable.ic_document
                    )
                )
            }
        }

        val downloadsDir = safeCanonical(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        )
        roots.add(
            RootItem(
                id = "downloads",
                kind = RootKind.DOWNLOADS,
                label = context.getString(R.string.root_downloads),
                iconRes = R.drawable.ic_download,
                directory = downloadsDir,
                volume = volumes.firstOrNull { it.isPrimary }
            )
        )

        for (volume in volumes) {
            if (volume.isPrimary) {
                if (showInternalStorage || mode == PickerMode.OPEN_DOCUMENT_TREE || mode == PickerMode.PICK_DIRECTORY) {
                    roots.add(
                        RootItem(
                            id = volume.id,
                            kind = RootKind.INTERNAL_STORAGE,
                            label = volume.label,
                            iconRes = R.drawable.ic_storage,
                            directory = volume.directory,
                            volume = volume
                        )
                    )
                }
            } else {
                roots.add(
                    RootItem(
                        id = volume.id,
                        kind = RootKind.EXTERNAL_STORAGE,
                        label = volume.label,
                        iconRes = R.drawable.ic_usb,
                        directory = volume.directory,
                        volume = volume
                    )
                )
            }
        }

        return roots
    }

    fun queryVirtualRootEntries(
        context: Context,
        kind: RootKind,
        mimeFilters: List<String>,
        showHidden: Boolean
    ): List<DocumentEntry> {
        val entries = ArrayList<DocumentEntry>()
        val seenPaths = HashSet<String>()

        val mediaUri = when (kind) {
            RootKind.IMAGES -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            RootKind.VIDEOS -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            RootKind.AUDIO -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            RootKind.RECENT, RootKind.DOCUMENTS -> MediaStore.Files.getContentUri("external")
            else -> null
        }

        if (mediaUri != null) {
            val projection = arrayOf(
                MediaStore.MediaColumns.DATA,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.MIME_TYPE,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.DATE_MODIFIED
            )
            val sortOrder = "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
            runCatching {
                context.contentResolver.query(mediaUri, projection, null, null, sortOrder)?.use { cursor ->
                    val dataIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                    val mimeIdx = cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
                    var count = 0
                    while (cursor.moveToNext() && count < 250) {
                        val path = if (dataIdx >= 0) cursor.getString(dataIdx) else null
                        if (path.isNullOrBlank()) continue
                        val file = safeCanonical(File(path))
                        if (!file.exists() || !file.isFile) continue
                        if (!showHidden && file.name.startsWith(".")) continue
                        if (!seenPaths.add(file.path)) continue

                        val mime = (if (mimeIdx >= 0) cursor.getString(mimeIdx) else null)
                            ?.takeIf { it.isNotBlank() }
                            ?: getMimeTypeForFile(file)

                        if (kind == RootKind.DOCUMENTS && !isDocumentFile(file, mime)) continue
                        if (!matchesMimeFilters(mime, mimeFilters)) continue

                        entries.add(
                            DocumentEntry(
                                file = file,
                                name = file.name,
                                isDirectory = false,
                                mimeType = mime,
                                size = file.length(),
                                lastModified = file.lastModified(),
                                selectable = true
                            )
                        )
                        count++
                    }
                }
            }
        }

        // Also scan common directories if MediaStore didn't index recent files or during tests
        if (entries.isEmpty()) {
            val scanDirs = when (kind) {
                RootKind.IMAGES -> listOf(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM),
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                )
                RootKind.VIDEOS -> listOf(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM),
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                )
                RootKind.AUDIO -> listOf(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PODCASTS),
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                )
                RootKind.DOCUMENTS -> listOf(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                )
                RootKind.RECENT -> listOf(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
                )
                else -> emptyList()
            }

            for (dir in scanDirs) {
                collectMatchingFiles(dir, kind, mimeFilters, showHidden, seenPaths, entries, depth = 0)
            }
        }

        return entries
    }

    private fun collectMatchingFiles(
        dir: File,
        kind: RootKind,
        mimeFilters: List<String>,
        showHidden: Boolean,
        seenPaths: MutableSet<String>,
        out: MutableList<DocumentEntry>,
        depth: Int
    ) {
        if (depth > 2 || out.size >= 200 || !dir.exists() || !dir.isDirectory) return
        val children = dir.listFiles() ?: return
        for (child in children) {
            if (out.size >= 200) break
            if (!showHidden && child.name.startsWith(".")) continue
            val canonical = safeCanonical(child)
            if (canonical.isDirectory) {
                collectMatchingFiles(canonical, kind, mimeFilters, showHidden, seenPaths, out, depth + 1)
            } else if (canonical.isFile) {
                if (!seenPaths.add(canonical.path)) continue
                val mime = getMimeTypeForFile(canonical)
                val categoryOk = when (kind) {
                    RootKind.IMAGES -> mime.startsWith("image/")
                    RootKind.VIDEOS -> mime.startsWith("video/")
                    RootKind.AUDIO -> mime.startsWith("audio/")
                    RootKind.DOCUMENTS -> isDocumentFile(canonical, mime)
                    RootKind.RECENT -> true
                    else -> false
                }
                if (categoryOk && matchesMimeFilters(mime, mimeFilters)) {
                    out.add(
                        DocumentEntry(
                            file = canonical,
                            name = canonical.name,
                            isDirectory = false,
                            mimeType = mime,
                            size = canonical.length(),
                            lastModified = canonical.lastModified(),
                            selectable = true
                        )
                    )
                }
            }
        }
    }

    private fun isDocumentFile(file: File, mime: String): Boolean {
        if (mime.startsWith("text/") || mime == "application/pdf") return true
        val ext = file.name.substringAfterLast('.', "").lowercase(Locale.US)
        return ext in DOCUMENT_EXTENSIONS
    }

    fun sortEntries(entries: List<DocumentEntry>, sortOption: SortOption): List<DocumentEntry> {
        val comparator = when (sortOption) {
            SortOption.NAME_ASC -> compareBy<DocumentEntry>({ !it.isDirectory }, { it.name.lowercase(Locale.US) })
            SortOption.NAME_DESC -> compareBy<DocumentEntry>({ !it.isDirectory })
                .thenByDescending { it.name.lowercase(Locale.US) }
            SortOption.DATE_DESC -> compareBy<DocumentEntry>({ !it.isDirectory })
                .thenByDescending { it.lastModified }
                .thenBy { it.name.lowercase(Locale.US) }
            SortOption.DATE_ASC -> compareBy<DocumentEntry>({ !it.isDirectory }, { it.lastModified }, { it.name.lowercase(Locale.US) })
            SortOption.SIZE_DESC -> compareBy<DocumentEntry>({ !it.isDirectory })
                .thenByDescending { it.size }
                .thenBy { it.name.lowercase(Locale.US) }
            SortOption.SIZE_ASC -> compareBy<DocumentEntry>({ !it.isDirectory }, { it.size }, { it.name.lowercase(Locale.US) })
            SortOption.TYPE_ASC -> compareBy<DocumentEntry>({ !it.isDirectory }, { it.mimeType }, { it.name.lowercase(Locale.US) })
        }
        return entries.sortedWith(comparator)
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.US, "%.2f GB", gb)
    }

    fun formatDate(millis: Long): String {
        if (millis <= 0L) return ""
        return DateFormat.getDateInstance(DateFormat.MEDIUM, Locale.US).format(Date(millis))
    }

    fun iconForEntry(entry: DocumentEntry): Int {
        if (entry.isDirectory) return R.drawable.ic_folder
        val mime = entry.mimeType.lowercase(Locale.US)
        return when {
            mime.startsWith("image/") -> R.drawable.ic_image
            mime.startsWith("video/") -> R.drawable.ic_video
            mime.startsWith("audio/") -> R.drawable.ic_audio
            mime == "application/pdf" || mime.startsWith("text/") || isDocumentFile(entry.file, mime) ->
                R.drawable.ic_document
            else -> R.drawable.ic_file
        }
    }

    fun getStorageVolumes(context: Context): List<StorageVolumeInfo> {
        val result = ArrayList<StorageVolumeInfo>()
        val seenPaths = HashSet<String>()
        val storageManager = context.getSystemService(StorageManager::class.java)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && storageManager != null) {
            for (volume in storageManager.storageVolumes) {
                if (volume.state != Environment.MEDIA_MOUNTED) continue
                val dir = volume.directory ?: continue
                val canonical = safeCanonical(dir)
                if (!seenPaths.add(canonical.path)) continue
                val id = if (volume.isPrimary) "primary" else (volume.uuid ?: "vol_${canonical.name}")
                val label = if (volume.isPrimary) {
                    context.getString(R.string.internal_storage)
                } else {
                    volume.getDescription(context)?.takeIf { it.isNotBlank() }
                        ?: context.getString(R.string.usb_storage)
                }
                result.add(StorageVolumeInfo(id, label, canonical, volume.isPrimary))
            }
        } else {
            val primaryDir = safeCanonical(Environment.getExternalStorageDirectory())
            if (primaryDir.exists() && seenPaths.add(primaryDir.path)) {
                result.add(
                    StorageVolumeInfo(
                        id = "primary",
                        label = context.getString(R.string.internal_storage),
                        directory = primaryDir,
                        isPrimary = true
                    )
                )
            }

            if (storageManager != null) {
                for (volume in storageManager.storageVolumes) {
                    if (volume.isPrimary || volume.state != Environment.MEDIA_MOUNTED) continue
                    val uuid = volume.uuid ?: continue
                    val candidate = safeCanonical(File("/storage", uuid))
                    if (candidate.exists() && candidate.isDirectory && seenPaths.add(candidate.path)) {
                        val label = volume.getDescription(context)?.takeIf { it.isNotBlank() }
                            ?: context.getString(R.string.usb_storage)
                        result.add(StorageVolumeInfo(uuid, label, candidate, false))
                    }
                }
            }

            val externalDirs = context.getExternalFilesDirs(null)
            for (appDir in externalDirs) {
                val rootDir = extractVolumeRootFromAppDir(appDir) ?: continue
                val canonical = safeCanonical(rootDir)
                if (canonical.exists() && canonical.isDirectory && seenPaths.add(canonical.path)) {
                    result.add(
                        StorageVolumeInfo(
                            id = canonical.name.ifBlank { "external" },
                            label = "${context.getString(R.string.usb_storage)} (${canonical.name})",
                            directory = canonical,
                            isPrimary = false
                        )
                    )
                }
            }
        }

        if (result.isEmpty()) {
            val fallback = safeCanonical(Environment.getExternalStorageDirectory())
            result.add(
                StorageVolumeInfo(
                    id = "primary",
                    label = context.getString(R.string.internal_storage),
                    directory = fallback,
                    isPrimary = true
                )
            )
        }

        return result
    }

    fun toDocumentId(context: Context, file: File): String {
        val canonical = safeCanonical(file)
        val volumes = getStorageVolumes(context)
            .sortedByDescending { it.directory.path.length }

        for (volume in volumes) {
            val rootPath = volume.directory.path
            if (canonical.path == rootPath) {
                return "${volume.id}:"
            }
            val prefix = if (rootPath.endsWith(File.separator)) rootPath else "$rootPath${File.separator}"
            if (canonical.path.startsWith(prefix)) {
                val rel = canonical.path.substring(prefix.length)
                return "${volume.id}:$rel"
            }
        }
        return "abs:${canonical.path}"
    }

    fun fromDocumentId(context: Context, documentId: String): File? {
        if (documentId.startsWith("abs:")) {
            val absPath = documentId.removePrefix("abs:")
            if (absPath.isBlank()) return null
            return safeCanonical(File(absPath))
        }

        val colonIdx = documentId.indexOf(':')
        val rootId = if (colonIdx >= 0) documentId.substring(0, colonIdx) else documentId
        val relPath = if (colonIdx >= 0) documentId.substring(colonIdx + 1) else ""

        val volumes = getStorageVolumes(context)
        val rootDir = volumes.firstOrNull { it.id == rootId }?.directory
            ?: (if (rootId == "primary") safeCanonical(Environment.getExternalStorageDirectory()) else null)
            ?: return null

        if (relPath.isEmpty()) {
            return rootDir
        }

        val target = safeCanonical(File(rootDir, relPath))
        val rootPrefix = if (rootDir.path.endsWith(File.separator)) {
            rootDir.path
        } else {
            "${rootDir.path}${File.separator}"
        }
        return if (target.path == rootDir.path || target.path.startsWith(rootPrefix)) {
            target
        } else {
            null
        }
    }

    fun parseInitialDirectory(context: Context, initialUri: Uri?): File? {
        if (initialUri == null) return null
        if (initialUri.scheme == "file") {
            val path = initialUri.path ?: return null
            val dir = safeCanonical(File(path))
            return if (dir.exists() && dir.isDirectory) dir else dir.parentFile?.takeIf { it.exists() }
        }
        if (initialUri.scheme == "content") {
            val docId = runCatching {
                when {
                    DocumentsContract.isDocumentUri(context, initialUri) ->
                        DocumentsContract.getDocumentId(initialUri)
                    DocumentsContract.isTreeUri(initialUri) ->
                        DocumentsContract.getTreeDocumentId(initialUri)
                    else -> null
                }
            }.getOrNull() ?: return null

            val resolved = fromDocumentId(context, docId) ?: return null
            return when {
                resolved.exists() && resolved.isDirectory -> resolved
                resolved.parentFile?.exists() == true -> resolved.parentFile
                else -> null
            }
        }
        return null
    }

    private fun extractVolumeRootFromAppDir(appDir: File?): File? {
        var current = appDir ?: return null
        repeat(4) {
            current = current.parentFile ?: return null
        }
        return current
    }

    fun safeCanonical(file: File): File {
        return runCatching { file.canonicalFile }.getOrElse { file.absoluteFile }
    }
}

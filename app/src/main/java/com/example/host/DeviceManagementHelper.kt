package com.example.host

import android.Manifest
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Base64
import android.webkit.MimeTypeMap
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import android.app.ActivityManager
import android.provider.Settings
import com.example.core.model.BookmarkFolder
import com.example.core.model.ControlMessage
import com.example.core.model.DisplayMonitorInfo
import com.example.core.model.InstalledAppSummary
import com.example.core.model.RemoteFileAction
import com.example.core.model.RemoteFileEntry
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.Calendar

data class TransferSourceFile(
    val fileName: String,
    val totalBytes: Long,
    val mimeType: String?,
    val inputStream: InputStream,
)

data class TransferDestinationFile(
    val fileName: String,
    val outputStream: OutputStream,
    val displayLocation: String,
)

private data class SafDocNode(
    val documentId: String,
    val name: String,
    val mimeType: String?,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
) {
    val isDirectory: Boolean
        get() = mimeType == DocumentsContract.Document.MIME_TYPE_DIR
}

object DeviceManagementHelper {

    fun readBatteryPercent(context: Context): Int? {
        return runCatching {
            val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            val direct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            if (direct != null && direct in 0..100) {
                return@runCatching direct
            }
            val sticky = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = sticky?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = sticky?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            if (level >= 0 && scale > 0) ((level * 100f) / scale).toInt().coerceIn(0, 100) else null
        }.getOrNull()
    }

    @Volatile
    private var allFilesAccessOverrideForTesting: Boolean? = null

    fun setAllFilesAccessForTesting(granted: Boolean?) {
        allFilesAccessOverrideForTesting = granted
    }

    fun hasAllFilesAccess(context: Context): Boolean {
        allFilesAccessOverrideForTesting?.let { return it }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun sharedRootDir(context: Context): File {
        val dir = File(context.filesDir, "WiFiLinkShared")
        if (!dir.exists()) {
            dir.mkdirs()
        }
        val sentinel = File(context.filesDir, ".wifilink_shared_seeded")
        val welcome = File(dir, "WiFiLink_Shared_Info.txt")
        if (!sentinel.exists() && !welcome.exists()) {
            runCatching {
                welcome.writeText(
                    "WiFiLink Local & LAN Shared Folder\n" +
                        "Grant All Files Access to browse Internal Storage (Downloads, DCIM, Documents, Pictures, APKs) directly.\n",
                )
                sentinel.writeText("1")
            }
        }
        return dir
    }

    private fun storageRootDir(context: Context): Pair<File, Boolean> {
        if (hasAllFilesAccess(context)) {
            @Suppress("DEPRECATION")
            val extRoot = runCatching { Environment.getExternalStorageDirectory() }.getOrNull()
            if (extRoot != null && extRoot.exists() && extRoot.canRead()) {
                return extRoot to true
            }
        }
        return sharedRootDir(context) to false
    }

    private fun readStorageStats(dir: File): Pair<Long, Long> {
        return runCatching {
            val stat = StatFs(dir.absolutePath)
            stat.availableBytes to stat.totalBytes
        }.getOrDefault(0L to 0L)
    }

    private fun resolveSafeChild(root: File, relativePath: String): File? {
        val clean = relativePath.trim().trimStart('/').replace('\\', '/')
        val candidate = if (clean.isEmpty()) root else File(root, clean)
        val rootCanonical = root.canonicalFile
        val targetCanonical = candidate.canonicalFile
        return if (targetCanonical == rootCanonical ||
            targetCanonical.path.startsWith(rootCanonical.path + File.separator)
        ) {
            targetCanonical
        } else {
            null
        }
    }

    fun hasValidTreeAccess(context: Context, treeUriString: String?): Boolean {
        if (treeUriString.isNullOrBlank()) return false
        return runCatching {
            val uri = Uri.parse(treeUriString)
            context.contentResolver.persistedUriPermissions.any { perm ->
                perm.uri == uri && perm.isReadPermission
            }
        }.getOrDefault(false)
    }

    private fun parseTreeUri(context: Context, treeUriString: String?): Uri? {
        if (treeUriString.isNullOrBlank()) return null
        val uri = runCatching { Uri.parse(treeUriString) }.getOrNull() ?: return null
        val hasPerm = runCatching {
            context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }
        }.getOrDefault(false)
        return if (hasPerm) uri else null
    }

    private fun queryTreeRootLabel(context: Context, treeUri: Uri): String {
        return runCatching {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            context.contentResolver.query(
                docUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = cursor.getString(idx)
                        if (!name.isNullOrBlank()) return@runCatching "Internal Storage ($name)"
                    }
                }
                null
            }
        }.getOrNull() ?: "Internal Storage"
    }

    private fun querySafChildren(context: Context, treeUri: Uri, parentDocId: String): List<SafDocNode> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        val result = mutableListOf<SafDocNode>()
        runCatching {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                while (cursor.moveToNext()) {
                    val id = if (idIdx >= 0) cursor.getString(idIdx) else null
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx) else null
                    if (id.isNullOrBlank() || name.isNullOrBlank()) continue
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) else null
                    val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                    val mod = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L
                    result += SafDocNode(
                        documentId = id,
                        name = name,
                        mimeType = mime,
                        sizeBytes = size,
                        lastModifiedMs = mod,
                    )
                }
            }
        }
        return result.sortedWith(compareByDescending<SafDocNode> { it.isDirectory }.thenBy { it.name.lowercase() })
    }

    private fun resolveSafNode(context: Context, treeUri: Uri, relativePath: String): SafDocNode? {
        val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: return null
        val rootNode = SafDocNode(
            documentId = rootDocId,
            name = queryTreeRootLabel(context, treeUri),
            mimeType = DocumentsContract.Document.MIME_TYPE_DIR,
            sizeBytes = 0L,
            lastModifiedMs = 0L,
        )
        val cleanSegments = relativePath.trim().trim('/').replace('\\', '/').split('/')
            .filter { it.isNotBlank() }
        if (cleanSegments.any { it == "." || it == ".." }) return null
        if (cleanSegments.isEmpty()) return rootNode

        var current = rootNode
        for (segment in cleanSegments) {
            if (!current.isDirectory) return null
            val child = querySafChildren(context, treeUri, current.documentId)
                .firstOrNull { it.name == segment } ?: return null
            current = child
        }
        return current
    }

    fun listFiles(
        context: Context,
        relativePath: String = "",
        treeUriString: String? = null,
        showHidden: Boolean = false,
    ): ControlMessage.FileListResponse {
        val safUri = parseTreeUri(context, treeUriString)
        if (safUri != null) {
            val cleanRel = relativePath.trim().trim('/').replace('\\', '/')
            val targetNode = resolveSafNode(context, safUri, cleanRel)
                ?: return ControlMessage.FileListResponse(
                    relativePath = "",
                    entries = emptyList(),
                    error = "Folder not found in selected Internal Storage",
                    rootLabel = queryTreeRootLabel(context, safUri),
                    isInternalStorage = true,
                )
            if (!targetNode.isDirectory) {
                return ControlMessage.FileListResponse(
                    relativePath = cleanRel,
                    entries = emptyList(),
                    error = "Selected path is not a folder",
                    rootLabel = queryTreeRootLabel(context, safUri),
                    isInternalStorage = true,
                )
            }
            val children = querySafChildren(context, safUri, targetNode.documentId)
                .filter { showHidden || !it.name.startsWith(".") }
            val entries = children.map { child ->
                val rel = if (cleanRel.isEmpty()) child.name else "$cleanRel/${child.name}"
                RemoteFileEntry(
                    name = child.name,
                    relativePath = rel,
                    isDirectory = child.isDirectory,
                    sizeBytes = if (child.isDirectory) 0L else child.sizeBytes,
                    lastModifiedMs = child.lastModifiedMs,
                    mimeType = child.mimeType,
                )
            }
            val (free, total) = storageRootDir(context).let { readStorageStats(it.first) }
            return ControlMessage.FileListResponse(
                relativePath = cleanRel,
                entries = entries,
                rootLabel = queryTreeRootLabel(context, safUri),
                isInternalStorage = true,
                freeBytes = free,
                totalBytes = total,
                bookmarks = androidStorageBookmarks(),
            )
        }

        val (root, isFullDeviceStorage) = storageRootDir(context)
        val rootLabel = if (isFullDeviceStorage) "Internal Storage" else "WiFiLink Shared"
        val (freeBytes, totalBytes) = readStorageStats(root)
        val target = resolveSafeChild(root, relativePath)
            ?: return ControlMessage.FileListResponse(
                relativePath = relativePath,
                entries = emptyList(),
                error = "Invalid folder path",
                rootLabel = rootLabel,
                isInternalStorage = isFullDeviceStorage,
                freeBytes = freeBytes,
                totalBytes = totalBytes,
                storageRootPath = root.absolutePath,
            )
        if (!target.exists() || !target.isDirectory) {
            return ControlMessage.FileListResponse(
                relativePath = "",
                entries = listFiles(context, "", treeUriString, showHidden).entries,
                error = "Folder not found: $relativePath",
                rootLabel = rootLabel,
                isInternalStorage = isFullDeviceStorage,
                freeBytes = freeBytes,
                totalBytes = totalBytes,
                storageRootPath = root.absolutePath,
            )
        }
        val rootPath = root.canonicalPath
        val entries = (target.listFiles()?.toList() ?: emptyList())
            .filter { showHidden || !it.name.startsWith(".") }
            .sortedWith(compareByDescending<File> { it.isDirectory }.thenBy { it.name.lowercase() })
            .map { file ->
                val rel = file.canonicalPath.removePrefix(rootPath).trimStart(File.separatorChar)
                    .replace(File.separatorChar, '/')
                RemoteFileEntry(
                    name = file.name,
                    relativePath = rel,
                    isDirectory = file.isDirectory,
                    sizeBytes = if (file.isDirectory) 0L else file.length(),
                    lastModifiedMs = file.lastModified(),
                    mimeType = if (file.isDirectory) DocumentsContract.Document.MIME_TYPE_DIR else inferMimeType(file.name),
                )
            }
        val currentRel = target.canonicalPath.removePrefix(rootPath).trimStart(File.separatorChar)
            .replace(File.separatorChar, '/')
        return ControlMessage.FileListResponse(
            relativePath = currentRel,
            entries = entries,
            rootLabel = rootLabel,
            isInternalStorage = isFullDeviceStorage,
            freeBytes = freeBytes,
            totalBytes = totalBytes,
            storageRootPath = root.absolutePath,
            bookmarks = androidStorageBookmarks(root = root, isInternalStorage = isFullDeviceStorage),
        )
    }

    fun androidStorageBookmarks(
        root: File? = null,
        isInternalStorage: Boolean = true,
    ): List<BookmarkFolder> {
        if (!isInternalStorage && root != null) {
            return listOf(BookmarkFolder(id = "root", label = "Shared Root", relativePath = ""))
        }
        val candidates = listOf(
            BookmarkFolder(id = "root", label = "Internal Storage", relativePath = ""),
            BookmarkFolder(id = "gallery", label = "Gallery (DCIM)", relativePath = "DCIM"),
            BookmarkFolder(id = "pictures", label = "Pictures", relativePath = "Pictures"),
            BookmarkFolder(id = "videos", label = "Videos", relativePath = "Movies"),
            BookmarkFolder(id = "downloads", label = "Downloads", relativePath = "Download"),
            BookmarkFolder(id = "documents", label = "Documents", relativePath = "Documents"),
            BookmarkFolder(id = "apks", label = "APK Search (.apk)", relativePath = "__SEARCH_APK__"),
        )
        if (root == null) return candidates
        return candidates.filter { bm ->
            bm.relativePath.isEmpty() || bm.id == "apks" || File(root, bm.relativePath).exists()
        }.ifEmpty { listOf(BookmarkFolder(id = "root", label = "Internal Storage", relativePath = "")) }
    }

    fun searchFiles(
        context: Context,
        request: ControlMessage.FileSearchRequest,
        treeUriString: String? = null,
    ): ControlMessage.FileListResponse {
        val rawQuery = request.query.trim()
        val effectiveQuery = if (request.bookmarkId == "apks" && rawQuery.isBlank()) ".apk" else rawQuery
        if (effectiveQuery.isBlank()) {
            return listFiles(context, request.relativePath, treeUriString)
        }

        val safUri = parseTreeUri(context, treeUriString)
        val matches = mutableListOf<RemoteFileEntry>()
        if (safUri != null) {
            val startRel = if (request.relativePath == "__SEARCH_APK__") "" else request.relativePath
            val startNode = resolveSafNode(context, safUri, startRel)
            if (startNode != null && startNode.isDirectory) {
                val queue = ArrayDeque<Pair<String, SafDocNode>>()
                queue.add(startRel.trim('/') to startNode)
                var visitedDirs = 0
                while (queue.isNotEmpty() && visitedDirs < 60 && matches.size < 120) {
                    val (relPrefix, dirNode) = queue.removeFirst()
                    visitedDirs++
                    for (child in querySafChildren(context, safUri, dirNode.documentId)) {
                        if (child.name.startsWith(".")) continue
                        val childRel = if (relPrefix.isEmpty()) child.name else "$relPrefix/${child.name}"
                        if (child.name.contains(effectiveQuery, ignoreCase = true)) {
                            matches += RemoteFileEntry(
                                name = child.name,
                                relativePath = childRel,
                                isDirectory = child.isDirectory,
                                sizeBytes = if (child.isDirectory) 0L else child.sizeBytes,
                                lastModifiedMs = child.lastModifiedMs,
                                mimeType = child.mimeType,
                            )
                        }
                        if (child.isDirectory && childRel.count { it == '/' } < 3) {
                            queue.add(childRel to child)
                        }
                    }
                }
            }
            val (free, total) = storageRootDir(context).let { readStorageStats(it.first) }
            return ControlMessage.FileListResponse(
                relativePath = request.relativePath.takeIf { it != "__SEARCH_APK__" } ?: "",
                entries = matches,
                rootLabel = "Search: $effectiveQuery (${matches.size})",
                isInternalStorage = true,
                freeBytes = free,
                totalBytes = total,
                bookmarks = androidStorageBookmarks(),
            )
        }

        val (root, isFull) = storageRootDir(context)
        val startRel = if (request.relativePath == "__SEARCH_APK__") "" else request.relativePath
        val startDir = resolveSafeChild(root, startRel)?.takeIf { it.exists() && it.isDirectory } ?: root
        val rootPath = root.canonicalPath
        val queue = ArrayDeque<Pair<File, Int>>()
        queue.add(startDir to 0)
        var visited = 0
        while (queue.isNotEmpty() && visited < 160 && matches.size < 120) {
            val (dir, depth) = queue.removeFirst()
            visited++
            val children = dir.listFiles()?.toList().orEmpty()
            for (file in children) {
                if (file.name.startsWith(".")) continue
                val rel = file.canonicalPath.removePrefix(rootPath).trimStart(File.separatorChar)
                    .replace(File.separatorChar, '/')
                if (file.name.contains(effectiveQuery, ignoreCase = true)) {
                    matches += RemoteFileEntry(
                        name = file.name,
                        relativePath = rel,
                        isDirectory = file.isDirectory,
                        sizeBytes = if (file.isDirectory) 0L else file.length(),
                        lastModifiedMs = file.lastModified(),
                        mimeType = if (file.isDirectory) DocumentsContract.Document.MIME_TYPE_DIR else inferMimeType(file.name),
                    )
                }
                if (file.isDirectory && depth < 3) {
                    queue.add(file to (depth + 1))
                }
            }
        }
        val (free, total) = readStorageStats(root)
        return ControlMessage.FileListResponse(
            relativePath = startRel,
            entries = matches.sortedWith(compareByDescending<RemoteFileEntry> { it.isDirectory }.thenBy { it.name.lowercase() }),
            rootLabel = "Search: $effectiveQuery (${matches.size})",
            isInternalStorage = isFull,
            freeBytes = free,
            totalBytes = total,
            storageRootPath = root.absolutePath,
            bookmarks = androidStorageBookmarks(root = root, isInternalStorage = isFull),
        )
    }

    fun buildAndroidSystemInfoResponse(
        context: Context,
        deviceName: String,
        networkLabel: String,
        ipAddresses: List<String>,
        remoteInputReady: Boolean,
        isScreenSharing: Boolean,
    ): ControlMessage.SystemInfoResponse {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        if (am != null) {
            runCatching { am.getMemoryInfo(memInfo) }
        }
        val ramTotal = memInfo.totalMem.coerceAtLeast(0L)
        val ramUsed = (memInfo.totalMem - memInfo.availMem).coerceAtLeast(0L)
        val (root, _) = storageRootDir(context)
        val (freeBytes, totalBytes) = readStorageStats(root)
        val diskUsed = (totalBytes - freeBytes).coerceAtLeast(0L)

        val battery = readBatteryPercent(context)
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val charging = bm?.isCharging == true

        val metrics = context.resources.displayMetrics
        val monitor = DisplayMonitorInfo(
            index = 0,
            name = "Android Display",
            width = metrics.widthPixels,
            height = metrics.heightPixels,
            isPrimary = true,
        )

        val friendlyName = runCatching {
            Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)
        }.getOrNull()?.takeIf { !it.isNullOrBlank() } ?: deviceName

        return ControlMessage.SystemInfoResponse(
            hostname = friendlyName,
            distro = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}",
            osVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            kernelVersion = System.getProperty("os.version") ?: "",
            cpuCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1),
            ramUsedBytes = ramUsed,
            ramTotalBytes = ramTotal,
            diskUsedBytes = diskUsed,
            diskTotalBytes = totalBytes,
            batteryPercent = battery,
            isCharging = charging,
            interfaceName = networkLabel,
            ipAddresses = ipAddresses,
            uptimeSeconds = android.os.SystemClock.elapsedRealtime() / 1000L,
            monitors = listOf(monitor),
            captureBackend = if (isScreenSharing) "MediaProjection / WebRTC H.264" else "Accessibility UI Mirror",
            inputBackend = if (remoteInputReady) "AccessibilityService Gesture & Key Dispatcher" else "Permission Pending",
        )
    }

    fun queryTotalDailyScreenTimeMinutes(context: Context): Int {
        return queryDailyUsageMinutes(context).values.sum().coerceIn(0, 1440)
    }

    fun performFileAction(
        context: Context,
        request: ControlMessage.FileActionRequest,
        treeUriString: String? = null,
    ): Pair<ControlMessage.FileListResponse, ControlMessage.FilePreviewResponse?> {
        val safUri = parseTreeUri(context, treeUriString)
        if (safUri != null) {
            return performSafFileAction(context, safUri, request)
        }

        val (root, _) = storageRootDir(context)
        val target = resolveSafeChild(root, request.relativePath)
            ?: return listFiles(context, "") to ControlMessage.FilePreviewResponse(
                relativePath = request.relativePath,
                fileName = request.relativePath,
                error = "Access outside device storage root denied",
            )

        return when (request.action) {
            RemoteFileAction.PREVIEW_TEXT -> {
                if (!target.exists() || target.isDirectory) {
                    listFiles(context, parentRel(root, target)) to ControlMessage.FilePreviewResponse(
                        relativePath = request.relativePath,
                        fileName = target.name,
                        error = "File unavailable for preview",
                    )
                } else {
                    val mime = inferMimeType(target.name)
                    val preview = runCatching {
                        if (isImageFile(target.name, mime)) {
                            val encodedImage = encodeBoundedImagePreview(target.inputStream())
                            ControlMessage.FilePreviewResponse(
                                relativePath = request.relativePath,
                                fileName = target.name,
                                imageBase64 = encodedImage,
                                mimeType = mime,
                                sizeBytes = target.length(),
                                textPreview = if (encodedImage == null) "Unable to decode image preview" else null,
                            )
                        } else if (isLikelyTextFile(target.name, mime)) {
                            val text = target.bufferedReader().use { reader ->
                                val buf = CharArray(12_288)
                                val read = reader.read(buf)
                                if (read > 0) String(buf, 0, read) else "(Empty file)"
                            }
                            ControlMessage.FilePreviewResponse(
                                relativePath = request.relativePath,
                                fileName = target.name,
                                textPreview = text,
                                mimeType = mime,
                                sizeBytes = target.length(),
                            )
                        } else {
                            ControlMessage.FilePreviewResponse(
                                relativePath = request.relativePath,
                                fileName = target.name,
                                textPreview = "File (${formatSize(target.length())} · $mime). Drag & drop or tap Send / Share / Open With.",
                                mimeType = mime,
                                sizeBytes = target.length(),
                            )
                        }
                    }.getOrElse {
                        ControlMessage.FilePreviewResponse(
                            relativePath = request.relativePath,
                            fileName = target.name,
                            textPreview = "Unable to preview (${target.length()} bytes)",
                            sizeBytes = target.length(),
                        )
                    }
                    listFiles(context, parentRel(root, target)) to preview
                }
            }

            RemoteFileAction.CREATE_FOLDER -> {
                val cleanName = request.argument.orEmpty().trim().replace('/', '_').replace('\\', '_')
                if (target.exists() && target.isDirectory && cleanName.isNotEmpty() && cleanName != "." && cleanName != "..") {
                    val newDir = File(target, cleanName)
                    if (!newDir.exists()) {
                        runCatching { newDir.mkdirs() }
                    }
                }
                listFiles(context, relFromRoot(root, target)) to null
            }

            RemoteFileAction.CREATE_NOTE -> {
                val cleanName = request.argument.orEmpty().substringBefore('\n').trim()
                    .replace('/', '_').replace('\\', '_')
                    .ifBlank { "note_${System.currentTimeMillis()}.txt" }
                val finalName = if (cleanName.endsWith(".txt", ignoreCase = true)) cleanName else "$cleanName.txt"
                if (target.exists() && target.isDirectory) {
                    val noteFile = File(target, finalName)
                    if (!noteFile.exists()) {
                        val content = request.destinationPath ?: ""
                        runCatching { noteFile.writeText(content) }
                    }
                }
                listFiles(context, relFromRoot(root, target)) to null
            }

            RemoteFileAction.RENAME -> {
                val parentPath = parentRel(root, target)
                val newName = request.argument.orEmpty().trim().replace('/', '_').replace('\\', '_')
                if (target != root && target.exists() && newName.isNotEmpty() && newName != "." && newName != "..") {
                    val destFile = File(target.parentFile ?: root, newName)
                    if (!destFile.exists()) {
                        runCatching { target.renameTo(destFile) }
                    }
                }
                listFiles(context, parentPath) to null
            }

            RemoteFileAction.COPY,
            RemoteFileAction.MOVE -> {
                val isMove = request.action == RemoteFileAction.MOVE
                val destDirRel = request.destinationPath.orEmpty()
                val destDir = resolveSafeChild(root, destDirRel)?.takeIf { it.exists() && it.isDirectory }
                val parentPath = parentRel(root, target)
                if (destDir != null && target != root && target.exists()) {
                    val sameDir = destDir.canonicalFile == target.parentFile?.canonicalFile
                    val targetDest = if (sameDir && !isMove) {
                        uniqueCopyDestination(destDir, target.name)
                    } else {
                        File(destDir, target.name)
                    }
                    if (targetDest.canonicalFile != target.canonicalFile &&
                        !targetDest.canonicalPath.startsWith(target.canonicalPath + File.separator)
                    ) {
                        if (isMove) {
                            val moved = runCatching { target.renameTo(targetDest) }.getOrDefault(false)
                            if (!moved) {
                                val copied = runCatching { target.copyRecursively(targetDest, overwrite = true) }.getOrDefault(false)
                                if (copied) target.deleteRecursively()
                            }
                        } else {
                            runCatching { target.copyRecursively(targetDest, overwrite = false) }
                        }
                    }
                }
                listFiles(context, if (isMove) destDirRel else parentPath) to null
            }

            RemoteFileAction.DELETE -> {
                val parent = parentRel(root, target)
                if (target != root && target.exists()) {
                    target.deleteRecursively()
                }
                listFiles(context, parent) to null
            }
        }
    }

    private fun uniqueCopyDestination(dir: File, originalName: String): File {
        val dot = originalName.lastIndexOf('.')
        val stem = if (dot > 0) originalName.substring(0, dot) else originalName
        val ext = if (dot > 0) originalName.substring(dot) else ""
        var idx = 1
        while (true) {
            val suffix = if (idx == 1) " (copy)" else " (copy $idx)"
            val candidate = File(dir, "$stem$suffix$ext")
            if (!candidate.exists()) return candidate
            idx++
        }
    }

    private fun performSafFileAction(
        context: Context,
        treeUri: Uri,
        request: ControlMessage.FileActionRequest,
    ): Pair<ControlMessage.FileListResponse, ControlMessage.FilePreviewResponse?> {
        val target = resolveSafNode(context, treeUri, request.relativePath)
            ?: return listFiles(context, "", treeUri.toString()) to ControlMessage.FilePreviewResponse(
                relativePath = request.relativePath,
                fileName = request.relativePath,
                error = "File or folder not found in Internal Storage",
            )
        val parentPath = request.relativePath.trim('/').substringBeforeLast('/', missingDelimiterValue = "")

        return when (request.action) {
            RemoteFileAction.PREVIEW_TEXT -> {
                if (target.isDirectory) {
                    listFiles(context, request.relativePath, treeUri.toString()) to null
                } else {
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, target.documentId)
                    val mime = target.mimeType ?: inferMimeType(target.name)
                    val preview = runCatching {
                        if (isImageFile(target.name, mime)) {
                            val imgB64 = context.contentResolver.openInputStream(docUri)?.use { encodeBoundedImagePreview(it) }
                            ControlMessage.FilePreviewResponse(
                                relativePath = request.relativePath,
                                fileName = target.name,
                                imageBase64 = imgB64,
                                mimeType = mime,
                                sizeBytes = target.sizeBytes,
                                textPreview = if (imgB64 == null) "Unable to render image preview" else null,
                            )
                        } else if (isLikelyTextFile(target.name, mime)) {
                            val text = context.contentResolver.openInputStream(docUri)?.bufferedReader()?.use { reader ->
                                val buf = CharArray(12_288)
                                val read = reader.read(buf)
                                if (read > 0) String(buf, 0, read) else "(Empty file)"
                            }
                            ControlMessage.FilePreviewResponse(
                                relativePath = request.relativePath,
                                fileName = target.name,
                                textPreview = text,
                                mimeType = mime,
                                sizeBytes = target.sizeBytes,
                            )
                        } else {
                            ControlMessage.FilePreviewResponse(
                                relativePath = request.relativePath,
                                fileName = target.name,
                                textPreview = "File (${formatSize(target.sizeBytes)}). Tap Download or Send to transfer between devices.",
                                mimeType = mime,
                                sizeBytes = target.sizeBytes,
                            )
                        }
                    }.getOrElse { err ->
                        ControlMessage.FilePreviewResponse(
                            relativePath = request.relativePath,
                            fileName = target.name,
                            sizeBytes = target.sizeBytes,
                            error = err.localizedMessage ?: "Unable to read file",
                        )
                    }
                    listFiles(context, parentPath, treeUri.toString()) to preview
                }
            }

            RemoteFileAction.CREATE_FOLDER -> {
                val cleanName = request.argument.orEmpty().trim().replace('/', '_').replace('\\', '_')
                if (target.isDirectory && cleanName.isNotEmpty()) {
                    val dirUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, target.documentId)
                    runCatching {
                        DocumentsContract.createDocument(
                            context.contentResolver,
                            dirUri,
                            DocumentsContract.Document.MIME_TYPE_DIR,
                            cleanName,
                        )
                    }
                }
                listFiles(context, request.relativePath.trim('/'), treeUri.toString()) to null
            }

            RemoteFileAction.CREATE_NOTE -> {
                val cleanName = request.argument.orEmpty().substringBefore('\n').trim()
                    .replace('/', '_').replace('\\', '_')
                    .ifBlank { "note_${System.currentTimeMillis()}.txt" }
                val finalName = if (cleanName.endsWith(".txt", ignoreCase = true)) cleanName else "$cleanName.txt"
                if (target.isDirectory) {
                    val dirUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, target.documentId)
                    runCatching {
                        val created = DocumentsContract.createDocument(
                            context.contentResolver,
                            dirUri,
                            "text/plain",
                            finalName,
                        )
                        if (created != null && !request.destinationPath.isNullOrEmpty()) {
                            context.contentResolver.openOutputStream(created)?.use {
                                it.write(request.destinationPath.toByteArray(Charsets.UTF_8))
                            }
                        }
                    }
                }
                listFiles(context, request.relativePath.trim('/'), treeUri.toString()) to null
            }

            RemoteFileAction.RENAME -> {
                val newName = request.argument.orEmpty().trim().replace('/', '_').replace('\\', '_')
                if (request.relativePath.trim('/').isNotEmpty() && newName.isNotEmpty()) {
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, target.documentId)
                    runCatching { DocumentsContract.renameDocument(context.contentResolver, docUri, newName) }
                }
                listFiles(context, parentPath, treeUri.toString()) to null
            }

            RemoteFileAction.COPY,
            RemoteFileAction.MOVE -> {
                // SAF copy/move falls back to staying in parent folder if destination isn't writable tree
                listFiles(context, parentPath, treeUri.toString()) to null
            }

            RemoteFileAction.DELETE -> {
                if (request.relativePath.trim('/').isNotEmpty()) {
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, target.documentId)
                    runCatching { DocumentsContract.deleteDocument(context.contentResolver, docUri) }
                }
                listFiles(context, parentPath, treeUri.toString()) to null
            }
        }
    }

    fun openEntryInputStream(
        context: Context,
        relativePath: String,
        treeUriString: String? = null,
    ): TransferSourceFile? {
        val safUri = parseTreeUri(context, treeUriString)
        if (safUri != null) {
            val node = resolveSafNode(context, safUri, relativePath) ?: return null
            if (node.isDirectory) return null
            val docUri = DocumentsContract.buildDocumentUriUsingTree(safUri, node.documentId)
            val stream = runCatching { context.contentResolver.openInputStream(docUri) }.getOrNull() ?: return null
            return TransferSourceFile(
                fileName = node.name,
                totalBytes = node.sizeBytes.coerceAtLeast(0L),
                mimeType = node.mimeType ?: inferMimeType(node.name),
                inputStream = stream,
            )
        }

        val (root, _) = storageRootDir(context)
        val file = resolveSafeChild(root, relativePath) ?: return null
        if (!file.exists() || !file.isFile) return null
        val stream = runCatching { file.inputStream() }.getOrNull() ?: return null
        return TransferSourceFile(
            fileName = file.name,
            totalBytes = file.length(),
            mimeType = inferMimeType(file.name),
            inputStream = stream,
        )
    }

    fun resolveLocalShareUri(
        context: Context,
        relativePath: String,
        treeUriString: String? = null,
    ): Pair<Uri, String>? {
        val safUri = parseTreeUri(context, treeUriString)
        if (safUri != null) {
            val node = resolveSafNode(context, safUri, relativePath) ?: return null
            if (node.isDirectory) return null
            val docUri = DocumentsContract.buildDocumentUriUsingTree(safUri, node.documentId)
            return docUri to (node.mimeType ?: inferMimeType(node.name))
        }
        val (root, _) = storageRootDir(context)
        val file = resolveSafeChild(root, relativePath) ?: return null
        if (!file.exists() || !file.isFile) return null
        val uri = runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }.getOrNull() ?: return null
        return uri to inferMimeType(file.name)
    }

    fun shareLocalEntries(
        context: Context,
        entries: List<RemoteFileEntry>,
        treeUriString: String? = null,
    ): Boolean {
        val files = entries.filterNot { it.isDirectory }
        if (files.isEmpty()) return false
        val resolved = files.mapNotNull { entry ->
            resolveLocalShareUri(context, entry.relativePath, treeUriString)
        }
        if (resolved.isEmpty()) return false
        return runCatching {
            val intent = if (resolved.size == 1) {
                val (uri, mime) = resolved.first()
                Intent(Intent.ACTION_SEND).apply {
                    type = mime
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            } else {
                val uris = ArrayList<Uri>(resolved.map { it.first })
                Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                    type = "*/*"
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            }
            val chooser = Intent.createChooser(intent, "Share ${files.size} file(s)").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        }.getOrDefault(false)
    }

    fun openLocalEntryWithSystem(
        context: Context,
        entry: RemoteFileEntry,
        treeUriString: String? = null,
    ): Boolean {
        if (entry.isDirectory) return false
        val (uri, mime) = resolveLocalShareUri(context, entry.relativePath, treeUriString) ?: return false
        return runCatching {
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(viewIntent, "Open ${entry.name}").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
            true
        }.getOrDefault(false)
    }

    fun openPickedUriInputStream(context: Context, uri: Uri): TransferSourceFile? {
        var name = "shared_file_${System.currentTimeMillis() % 10000}"
        var size = 0L
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0) cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { name = it }
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                    }
                }
        }
        val stream = runCatching { context.contentResolver.openInputStream(uri) }.getOrNull() ?: return null
        val mime = context.contentResolver.getType(uri) ?: inferMimeType(name)
        return TransferSourceFile(
            fileName = name,
            totalBytes = size.coerceAtLeast(0L),
            mimeType = mime,
            inputStream = stream,
        )
    }

    fun createTransferDestination(
        context: Context,
        destinationDirPath: String,
        fileName: String,
        mimeType: String?,
        treeUriString: String? = null,
    ): TransferDestinationFile? {
        val safeFileName = fileName.trim()
            .replace('/', '_')
            .replace('\\', '_')
            .ifBlank { "transfer_${System.currentTimeMillis()}" }

        val safUri = parseTreeUri(context, treeUriString)
        if (safUri != null) {
            val cleanDir = destinationDirPath.trim('/').replace('\\', '/')
            val targetDirNode = resolveSafNode(context, safUri, cleanDir)
                ?.takeIf { it.isDirectory }
                ?: resolveSafNode(context, safUri, "")
            if (targetDirNode != null) {
                val parentUri = DocumentsContract.buildDocumentUriUsingTree(safUri, targetDirNode.documentId)
                // Remove existing duplicate file name cleanly before recreating
                querySafChildren(context, safUri, targetDirNode.documentId)
                    .firstOrNull { !it.isDirectory && it.name == safeFileName }
                    ?.let { existing ->
                        runCatching {
                            DocumentsContract.deleteDocument(
                                context.contentResolver,
                                DocumentsContract.buildDocumentUriUsingTree(safUri, existing.documentId),
                            )
                        }
                    }
                val docMime = mimeType ?: inferMimeType(safeFileName)
                val created = runCatching {
                    DocumentsContract.createDocument(context.contentResolver, parentUri, docMime, safeFileName)
                }.getOrNull()
                val out = created?.let { runCatching { context.contentResolver.openOutputStream(it) }.getOrNull() }
                if (out != null) {
                    val label = queryTreeRootLabel(context, safUri)
                    val pathText = if (cleanDir.isEmpty()) "$label/$safeFileName" else "$label/$cleanDir/$safeFileName"
                    return TransferDestinationFile(safeFileName, out, pathText)
                }
            }
        }

        val (root, isFullStorage) = storageRootDir(context)
        val defaultDest = if (destinationDirPath.isBlank() && isFullStorage) {
            val dl = File(root, Environment.DIRECTORY_DOWNLOADS)
            if (dl.exists() && dl.isDirectory) dl else root
        } else {
            resolveSafeChild(root, destinationDirPath)?.takeIf { it.exists() && it.isDirectory } ?: root
        }
        val relSubDir = relFromRoot(root, defaultDest)
        val targetFile = resolveSafeChild(root, if (relSubDir.isEmpty()) safeFileName else "$relSubDir/$safeFileName")
            ?: File(root, safeFileName)
        val out = runCatching { targetFile.outputStream() }.getOrNull() ?: return null
        val rootPrefix = if (isFullStorage) "Internal Storage" else "WiFiLink Shared"
        return TransferDestinationFile(
            fileName = targetFile.name,
            outputStream = out,
            displayLocation = "$rootPrefix/${relFromRoot(root, targetFile)}",
        )
    }

    private fun encodeBoundedImagePreview(input: InputStream): String? {
        return runCatching {
            val raw = input.use { it.readBytes() }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
            var sample = 1
            while (bounds.outWidth / sample > 960 || bounds.outHeight / sample > 960) {
                sample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = BitmapFactory.decodeByteArray(raw, 0, raw.size, decodeOpts) ?: return@runCatching null
            val baos = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, 76, baos)
            bmp.recycle()
            Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
        }.getOrNull()
    }

    private fun inferMimeType(fileName: String): String {
        val ext = fileName.substringAfterLast('.', missingDelimiterValue = "").lowercase()
        if (ext.isBlank()) return "application/octet-stream"
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: when (ext) {
            "txt", "log", "md", "json", "xml", "csv", "kt", "java", "py", "yml", "yaml" -> "text/plain"
            else -> "application/octet-stream"
        }
    }

    private fun isImageFile(name: String, mime: String?): Boolean {
        if (mime?.startsWith("image/") == true) return true
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")
    }

    private fun isLikelyTextFile(name: String, mime: String?): Boolean {
        if (mime?.startsWith("text/") == true || mime == "application/json" || mime == "application/xml") return true
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in setOf("txt", "md", "json", "xml", "csv", "log", "properties", "kt", "java", "gradle", "kts", "sh", "yaml", "yml", "html", "css", "js")
    }

    private fun formatSize(bytes: Long): String = when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
        else -> String.format("%.1f MB", bytes / (1024f * 1024f))
    }

    private fun relFromRoot(root: File, dir: File): String {
        val rootPath = root.canonicalPath
        return dir.canonicalPath.removePrefix(rootPath).trimStart(File.separatorChar)
            .replace(File.separatorChar, '/')
    }

    private fun parentRel(root: File, file: File): String {
        val parent = file.parentFile ?: return ""
        return if (parent.canonicalPath.startsWith(root.canonicalPath)) relFromRoot(root, parent) else ""
    }

    fun listInstalledLauncherApps(
        context: Context,
        hasUsageAccess: Boolean,
    ): List<InstalledAppSummary> {
        val pm = context.packageManager
        val usageByPackage = if (hasUsageAccess) queryDailyUsageMinutes(context) else emptyMap()
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
        }
        return resolved
            .mapNotNull { info ->
                val appInfo = info.activityInfo?.applicationInfo ?: return@mapNotNull null
                val pkg = appInfo.packageName ?: return@mapNotNull null
                val label = info.loadLabel(pm)?.toString()?.takeIf { it.isNotBlank() } ?: pkg
                val isSys = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                InstalledAppSummary(
                    packageName = pkg,
                    appName = label,
                    isSystemApp = isSys,
                    dailyMinutesUsed = usageByPackage[pkg] ?: 0,
                )
            }
            .distinctBy { it.packageName }
            .sortedWith(compareByDescending<InstalledAppSummary> { it.dailyMinutesUsed }.thenBy { it.appName.lowercase() })
    }

    fun queryDailyUsageMinutes(context: Context): Map<String, Int> {
        return runCatching {
            val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
                ?: return emptyMap()
            val cal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val start = cal.timeInMillis
            val end = System.currentTimeMillis()
            val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, start, end)
            stats.orEmpty()
                .groupBy { it.packageName }
                .mapValues { (_, list) ->
                    val totalMs = list.sumOf { it.totalTimeInForeground }
                    (totalMs / 60_000L).toInt().coerceAtLeast(0)
                }
        }.getOrDefault(emptyMap())
    }

    fun launchApp(context: Context, packageName: String): Boolean {
        return runCatching {
            val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}

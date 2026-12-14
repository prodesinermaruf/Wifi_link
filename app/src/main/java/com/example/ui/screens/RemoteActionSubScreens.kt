package com.example.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.Settings
import android.util.Base64
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import com.example.core.data.AppPreferences
import com.example.core.data.ConnectionHistoryEntity
import com.example.core.model.ActiveAppInfo
import com.example.core.model.AudioRecordingItem
import com.example.core.model.AudioSourceMode
import com.example.core.model.ControlMessage
import com.example.core.model.DevicePlatform
import com.example.core.model.FileTransferDirection
import com.example.core.model.FileTransferProgress
import com.example.core.model.InstalledAppSummary
import com.example.core.model.RemoteAudioState
import com.example.core.model.RemoteFileEntry
import com.example.core.model.StreamQualityPreset
import com.example.core.model.SystemActionType
import com.example.core.model.ThemePreference
import com.example.core.model.TouchControlMode
import com.example.core.model.TrustDuration
import com.example.ui.components.DetectedAppPanel
import com.example.ui.components.GlassNavyCard
import com.example.ui.components.StatusBadge
import com.example.ui.components.platformIcon
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalRemoteColors
import com.example.ui.theme.LocalStatusColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
private fun ActionSubScreenScaffold(
    title: String,
    subtitle: String,
    titleTestTag: String,
    onBack: () -> Unit,
    trailingAction: @Composable (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val remoteColors = LocalRemoteColors.current
    BackHandler { onBack() }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(remoteColors.navyDeep, remoteColors.navyMid, remoteColors.navyDeep))),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("action_subscreen_back_button"),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back to Remote Hub",
                    tint = remoteColors.textPrimary,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = remoteColors.textPrimary,
                    modifier = Modifier.testTag(titleTestTag),
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = remoteColors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (trailingAction != null) {
                trailingAction()
            }
        }
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.TopCenter) {
            content()
        }
    }
}

private enum class FileCategoryFilter(val label: String) {
    ALL("All"),
    IMAGES("Images"),
    VIDEOS("Videos"),
    AUDIO("Audio"),
    DOCS("Docs"),
    APKS("APKs"),
    ARCHIVES("Archives"),
}

private enum class FileSortOrder(val label: String) {
    NAME("Name"),
    SIZE("Size"),
    DATE("Newest"),
    TYPE("Type"),
}

private data class FileClipboardState(
    val isRemoteTab: Boolean,
    val paths: List<String>,
    val isMove: Boolean,
)

private fun formatFileBytes(bytes: Long): String = when {
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024f)
    bytes < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024f * 1024f))
    else -> String.format(Locale.US, "%.2f GB", bytes / (1024f * 1024f * 1024f))
}

private fun formatFileTimestamp(ms: Long): String {
    if (ms <= 0L) return ""
    return SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(ms))
}

private fun matchesCategory(entry: RemoteFileEntry, filter: FileCategoryFilter): Boolean {
    if (filter == FileCategoryFilter.ALL || entry.isDirectory) return true
    val ext = entry.name.substringAfterLast('.', "").lowercase()
    val mime = entry.mimeType.orEmpty().lowercase()
    return when (filter) {
        FileCategoryFilter.ALL -> true
        FileCategoryFilter.IMAGES -> mime.startsWith("image/") || ext in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic")
        FileCategoryFilter.VIDEOS -> mime.startsWith("video/") || ext in setOf("mp4", "mkv", "mov", "avi", "webm", "3gp")
        FileCategoryFilter.AUDIO -> mime.startsWith("audio/") || ext in setOf("mp3", "wav", "m4a", "aac", "ogg", "flac")
        FileCategoryFilter.DOCS -> mime.startsWith("text/") || mime.contains("pdf") || ext in setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "md", "csv", "json", "xml")
        FileCategoryFilter.APKS -> ext == "apk" || mime.contains("android.package-archive")
        FileCategoryFilter.ARCHIVES -> ext in setOf("zip", "rar", "7z", "tar", "gz")
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun FileManagerActionScreen(
    targetName: String,
    localDeviceName: String,
    isRemoteConnected: Boolean,
    localFileList: ControlMessage.FileListResponse,
    remoteFileList: ControlMessage.FileListResponse,
    localPreview: ControlMessage.FilePreviewResponse?,
    remotePreview: ControlMessage.FilePreviewResponse?,
    localStorageTreeUri: String?,
    fileTransferState: FileTransferProgress?,
    onSetLocalStorageTreeUri: (String?) -> Unit,
    onRefreshLocal: (String, Boolean) -> Unit,
    onRefreshRemote: (String) -> Unit,
    onOpenEntry: (isRemoteTab: Boolean, RemoteFileEntry) -> Unit,
    onRenameEntry: (isRemoteTab: Boolean, String, String) -> Unit,
    onCopyOrMoveEntries: (isRemoteTab: Boolean, List<String>, String, Boolean) -> Unit,
    onDeleteEntries: (isRemoteTab: Boolean, List<String>) -> Unit,
    onUploadLocalEntries: (List<RemoteFileEntry>, String) -> Unit,
    onUploadPickedUri: (Uri, String) -> Unit,
    onDownloadRemoteEntries: (List<RemoteFileEntry>) -> Unit,
    onCreateFolder: (isRemoteTab: Boolean, String, String) -> Unit = { _, _, _ -> },
    onSearchRemote: (String, String) -> Unit = { _, _ -> },
    onSearchLocal: (String, String) -> Unit = { _, _ -> },
    onCancelTransfer: (String) -> Unit = {},
    onDismissPreview: () -> Unit,
    onDismissTransferState: () -> Unit,
    onBack: () -> Unit,
) {
    val remoteColors = LocalRemoteColors.current
    val context = LocalContext.current
    var activeFileTab by rememberSaveable(isRemoteConnected) {
        mutableIntStateOf(if (isRemoteConnected) 0 else 1)
    }
    val isRemoteTab = activeFileTab == 0
    val currentList = if (isRemoteTab) remoteFileList else localFileList
    val activePreview = if (isRemoteTab) remotePreview else localPreview

    var searchQuery by rememberSaveable { mutableStateOf("") }
    var selectedCategory by rememberSaveable { mutableStateOf(FileCategoryFilter.ALL) }
    var sortOrder by rememberSaveable { mutableStateOf(FileSortOrder.NAME) }
    var showHiddenFiles by rememberSaveable { mutableStateOf(false) }

    var multiSelectMode by remember { mutableStateOf(false) }
    val selectedPaths = remember { mutableStateListOf<String>() }
    var clipboard by remember { mutableStateOf<FileClipboardState?>(null) }

    var renameTarget by remember { mutableStateOf<RemoteFileEntry?>(null) }
    var renameDraft by remember { mutableStateOf("") }
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var newFolderNameDraft by remember { mutableStateOf("") }
    var propertiesTarget by remember { mutableStateOf<RemoteFileEntry?>(null) }
    var deleteConfirmPaths by remember { mutableStateOf<List<String>?>(null) }

    // Drag-and-drop state for sharing/sending/downloading files smoothly via gesture
    var draggingEntries by remember { mutableStateOf<List<RemoteFileEntry>>(emptyList()) }
    var dragFingerRoot by remember { mutableStateOf(Offset.Zero) }
    var sendDropBounds by remember { mutableStateOf<Rect?>(null) }
    var systemShareDropBounds by remember { mutableStateOf<Rect?>(null) }
    var downloadDropBounds by remember { mutableStateOf<Rect?>(null) }
    var externalOsDragHovered by remember { mutableStateOf(false) }

    val hasAllFilesAccess = remember(localFileList.isInternalStorage) {
        com.example.host.DeviceManagementHelper.hasAllFilesAccess(context)
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                context.contentResolver.takePersistableUriPermission(uri, flags)
            }
            onSetLocalStorageTreeUri(uri.toString())
        }
    }

    val pickAndSendLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        uris.forEach { uri ->
            onUploadPickedUri(uri, remoteFileList.relativePath)
        }
    }

    LaunchedEffect(isRemoteConnected, activeFileTab, showHiddenFiles) {
        selectedPaths.clear()
        multiSelectMode = false
        onRefreshLocal(localFileList.relativePath, showHiddenFiles)
        if (isRemoteConnected) {
            onRefreshRemote(remoteFileList.relativePath)
        }
    }

    val filteredEntries = remember(currentList.entries, searchQuery, selectedCategory, sortOrder) {
        val q = searchQuery.trim().lowercase()
        val matching = currentList.entries.filter { entry ->
            (q.isEmpty() || entry.name.lowercase().contains(q)) &&
                matchesCategory(entry, selectedCategory)
        }
        val dirs = matching.filter { it.isDirectory }
        val files = matching.filterNot { it.isDirectory }
        val sortedDirs = when (sortOrder) {
            FileSortOrder.DATE -> dirs.sortedByDescending { it.lastModifiedMs }
            else -> dirs.sortedBy { it.name.lowercase() }
        }
        val sortedFiles = when (sortOrder) {
            FileSortOrder.NAME -> files.sortedBy { it.name.lowercase() }
            FileSortOrder.SIZE -> files.sortedByDescending { it.sizeBytes }
            FileSortOrder.DATE -> files.sortedByDescending { it.lastModifiedMs }
            FileSortOrder.TYPE -> files.sortedBy { it.name.substringAfterLast('.', "").lowercase() }
        }
        sortedDirs + sortedFiles
    }

    fun finishDragDrop() {
        val dragged = draggingEntries
        val pos = dragFingerRoot
        draggingEntries = emptyList()
        if (dragged.isEmpty()) return

        if (isRemoteTab) {
            if (downloadDropBounds?.contains(pos) == true && isRemoteConnected) {
                onDownloadRemoteEntries(dragged)
            }
        } else {
            when {
                sendDropBounds?.contains(pos) == true && isRemoteConnected -> {
                    onUploadLocalEntries(dragged, remoteFileList.relativePath)
                }
                systemShareDropBounds?.contains(pos) == true -> {
                    com.example.host.DeviceManagementHelper.shareLocalEntries(
                        context,
                        dragged,
                        localStorageTreeUri,
                    )
                }
            }
        }
    }

    // Preview Dialog
    if (activePreview != null) {
        val decodedBitmap = remember(activePreview.imageBase64) {
            activePreview.imageBase64?.let { b64 ->
                runCatching {
                    val bytes = Base64.decode(b64, Base64.DEFAULT)
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                }.getOrNull()
            }
        }
        AlertDialog(
            onDismissRequest = onDismissPreview,
            containerColor = remoteColors.dialogContainer,
            title = { Text(activePreview.fileName, color = remoteColors.textPrimary) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "${formatFileBytes(activePreview.sizeBytes)} · /${activePreview.relativePath}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = remoteColors.cyanGlow,
                    )
                    if (decodedBitmap != null) {
                        Image(
                            bitmap = decodedBitmap,
                            contentDescription = activePreview.fileName,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 260.dp)
                                .clip(RoundedCornerShape(10.dp)),
                        )
                    }
                    val previewBody = activePreview.error ?: activePreview.textPreview
                    if (!previewBody.isNullOrBlank()) {
                        Text(
                            text = previewBody,
                            style = MaterialTheme.typography.bodySmall,
                            color = remoteColors.textPrimary,
                        )
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!isRemoteTab && activePreview.error == null) {
                        val previewEntry = RemoteFileEntry(
                            name = activePreview.fileName,
                            relativePath = activePreview.relativePath,
                            isDirectory = false,
                            sizeBytes = activePreview.sizeBytes,
                            lastModifiedMs = System.currentTimeMillis(),
                            mimeType = activePreview.mimeType,
                        )
                        TextButton(
                            onClick = {
                                com.example.host.DeviceManagementHelper.openLocalEntryWithSystem(
                                    context,
                                    previewEntry,
                                    localStorageTreeUri,
                                )
                            },
                        ) {
                            Text("Open With", color = remoteColors.cyanGlow)
                        }
                        TextButton(
                            onClick = {
                                com.example.host.DeviceManagementHelper.shareLocalEntries(
                                    context,
                                    listOf(previewEntry),
                                    localStorageTreeUri,
                                )
                            },
                        ) {
                            Text("Share", color = remoteColors.onlineGreen)
                        }
                    }
                    TextButton(onClick = onDismissPreview) {
                        Text("Close", color = remoteColors.textPrimary)
                    }
                }
            },
            dismissButton = {
                if (isRemoteTab && isRemoteConnected && activePreview.error == null) {
                    TextButton(
                        onClick = {
                            onDownloadRemoteEntries(
                                listOf(
                                    RemoteFileEntry(
                                        name = activePreview.fileName,
                                        relativePath = activePreview.relativePath,
                                        isDirectory = false,
                                        sizeBytes = activePreview.sizeBytes,
                                        lastModifiedMs = System.currentTimeMillis(),
                                        mimeType = activePreview.mimeType,
                                    ),
                                ),
                            )
                            onDismissPreview()
                        },
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = null, tint = remoteColors.onlineGreen, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Download", color = remoteColors.onlineGreen)
                    }
                }
            },
        )
    }

    // Rename Dialog
    if (renameTarget != null) {
        val entryToRename = renameTarget!!
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = remoteColors.dialogContainer,
            title = { Text("Rename", color = remoteColors.textPrimary, modifier = Modifier.testTag("rename_file_dialog")) },
            text = {
                OutlinedTextField(
                    value = renameDraft,
                    onValueChange = { renameDraft = it },
                    label = { Text("New name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("rename_file_input"),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRenameEntry(isRemoteTab, entryToRename.relativePath, renameDraft)
                        renameTarget = null
                    },
                    enabled = renameDraft.isNotBlank() && renameDraft.trim() != entryToRename.name,
                    modifier = Modifier.testTag("confirm_rename_button"),
                ) {
                    Text("Rename")
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Cancel") }
            },
        )
    }

    // Properties Dialog
    if (propertiesTarget != null) {
        val prop = propertiesTarget!!
        AlertDialog(
            onDismissRequest = { propertiesTarget = null },
            containerColor = remoteColors.dialogContainer,
            title = { Text("Properties", color = remoteColors.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Name: ${prop.name}", color = remoteColors.textPrimary, style = MaterialTheme.typography.bodySmall)
                    Text(
                        "Path: /${prop.relativePath}",
                        color = remoteColors.cyanGlow,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                    )
                    Text(
                        "Type: ${if (prop.isDirectory) "Folder" else (prop.mimeType ?: "File")}",
                        color = remoteColors.textMuted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (!prop.isDirectory) {
                        Text(
                            "Size: ${formatFileBytes(prop.sizeBytes)} (${prop.sizeBytes} bytes)",
                            color = remoteColors.textMuted,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (prop.lastModifiedMs > 0L) {
                        Text(
                            "Modified: ${formatFileTimestamp(prop.lastModifiedMs)}",
                            color = remoteColors.textMuted,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { propertiesTarget = null }) {
                    Text("Close", color = remoteColors.cyanGlow)
                }
            },
        )
    }

    // Delete Confirmation Dialog
    if (deleteConfirmPaths != null) {
        val pathsToDelete = deleteConfirmPaths!!
        AlertDialog(
            onDismissRequest = { deleteConfirmPaths = null },
            containerColor = remoteColors.dialogContainer,
            title = { Text("Delete ${pathsToDelete.size} item(s)?", color = remoteColors.textPrimary) },
            text = {
                Text(
                    "This permanently removes ${pathsToDelete.joinToString(", ") { it.substringAfterLast('/') }} from storage.",
                    color = remoteColors.textMuted,
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteEntries(isRemoteTab, pathsToDelete)
                        selectedPaths.removeAll(pathsToDelete.toSet())
                        if (selectedPaths.isEmpty()) multiSelectMode = false
                        deleteConfirmPaths = null
                    },
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmPaths = null }) { Text("Cancel") }
            },
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
        ActionSubScreenScaffold(
            title = "Device File Manager",
            subtitle = if (isRemoteTab) {
                if (isRemoteConnected) "Connected Device: $targetName" else "Connect a device to browse & transfer"
            } else {
                "$localDeviceName · ${currentList.rootLabel}"
            },
            titleTestTag = "file_manager_title",
            onBack = onBack,
            trailingAction = {
                Row {
                    IconButton(
                        onClick = {
                            multiSelectMode = !multiSelectMode
                            if (!multiSelectMode) selectedPaths.clear()
                        },
                        modifier = Modifier.testTag("multi_select_toggle_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.SelectAll,
                            contentDescription = "Toggle multi-select",
                            tint = if (multiSelectMode) remoteColors.onlineGreen else remoteColors.cyanGlow,
                        )
                    }
                    IconButton(
                        onClick = {
                            if (isRemoteTab) onRefreshRemote(remoteFileList.relativePath)
                            else onRefreshLocal(localFileList.relativePath, showHiddenFiles)
                        },
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh files", tint = remoteColors.cyanGlow)
                    }
                }
            },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 820.dp)
                    .imePadding(),
            ) {
                // Drag-and-Drop Share Dock (always accepts OS drag-and-drop AND highlights during in-app long-press drag!)
                val osDropCallback = remember(isRemoteConnected, remoteFileList.relativePath) {
                    object : DragAndDropTarget {
                        override fun onEntered(event: DragAndDropEvent) {
                            externalOsDragHovered = true
                        }

                        override fun onExited(event: DragAndDropEvent) {
                            externalOsDragHovered = false
                        }

                        override fun onDrop(event: DragAndDropEvent): Boolean {
                            externalOsDragHovered = false
                            val clipData: ClipData = event.toAndroidDragEvent().clipData ?: return false
                            var handled = false
                            for (i in 0 until clipData.itemCount) {
                                val uri = clipData.getItemAt(i).uri
                                if (uri != null && isRemoteConnected) {
                                    onUploadPickedUri(uri, remoteFileList.relativePath)
                                    handled = true
                                }
                            }
                            return handled
                        }
                    }
                }

                AnimatedVisibility(visible = draggingEntries.isNotEmpty() || externalOsDragHovered || isRemoteConnected) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                            .dragAndDropTarget(
                                shouldStartDragAndDrop = { true },
                                target = osDropCallback,
                            ),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (isRemoteTab) {
                            val hovered = draggingEntries.isNotEmpty() && downloadDropBounds?.contains(dragFingerRoot) == true
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (hovered) remoteColors.onlineGreen.copy(alpha = 0.28f) else remoteColors.navyCard,
                                border = BorderStroke(
                                    width = if (hovered) 2.dp else 1.dp,
                                    color = if (hovered) remoteColors.onlineGreen else remoteColors.glassStroke,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onGloballyPositioned { downloadDropBounds = it.boundsInRoot() }
                                    .testTag("drop_zone_download_local"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    Icon(Icons.Filled.Download, null, tint = remoteColors.onlineGreen, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = if (draggingEntries.isNotEmpty()) {
                                            "Drop here to Save ${draggingEntries.size} file(s) to This Device"
                                        } else {
                                            "Long-press & drag any file here to Download"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = remoteColors.textPrimary,
                                    )
                                }
                            }
                        } else {
                            val sendHovered = draggingEntries.isNotEmpty() && sendDropBounds?.contains(dragFingerRoot) == true
                            val shareHovered = draggingEntries.isNotEmpty() && systemShareDropBounds?.contains(dragFingerRoot) == true
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (sendHovered || externalOsDragHovered) {
                                    remoteColors.cyanGlow.copy(alpha = 0.26f)
                                } else {
                                    remoteColors.navyCard
                                },
                                border = BorderStroke(
                                    width = if (sendHovered || externalOsDragHovered) 2.dp else 1.dp,
                                    color = if (sendHovered || externalOsDragHovered) remoteColors.cyanGlow else remoteColors.glassStroke,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .onGloballyPositioned { sendDropBounds = it.boundsInRoot() }
                                    .testTag("drop_zone_send_remote"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.Send, null, tint = remoteColors.cyanGlow, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = if (isRemoteConnected) "Drop to Send to $targetName" else "Connect to Drop-Send",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = remoteColors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (shareHovered) remoteColors.purpleAccent.copy(alpha = 0.28f) else remoteColors.navyCard,
                                border = BorderStroke(
                                    width = if (shareHovered) 2.dp else 1.dp,
                                    color = if (shareHovered) remoteColors.purpleAccent else remoteColors.glassStroke,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .onGloballyPositioned { systemShareDropBounds = it.boundsInRoot() }
                                    .testTag("drop_zone_share_system"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    Icon(Icons.Filled.Share, null, tint = remoteColors.purpleAccent, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "Drop to Share via Apps",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = remoteColors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }

                // Multi-select Batch Action Bar
                AnimatedVisibility(visible = multiSelectMode && selectedPaths.isNotEmpty()) {
                    Surface(
                        color = remoteColors.navyCardElevated,
                        border = BorderStroke(1.dp, remoteColors.cyanGlow.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .testTag("batch_file_actions_bar"),
                    ) {
                        FlowRow(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "${selectedPaths.size} selected",
                                style = MaterialTheme.typography.labelMedium,
                                color = remoteColors.cyanGlow,
                                modifier = Modifier.align(Alignment.CenterVertically).padding(end = 6.dp),
                            )
                            val selectedEntries = currentList.entries.filter { it.relativePath in selectedPaths }
                            if (isRemoteTab) {
                                OutlinedButton(
                                    onClick = { onDownloadRemoteEntries(selectedEntries) },
                                    enabled = isRemoteConnected && selectedEntries.any { !it.isDirectory },
                                ) {
                                    Text("Download", color = remoteColors.onlineGreen)
                                }
                            } else {
                                OutlinedButton(
                                    onClick = { onUploadLocalEntries(selectedEntries, remoteFileList.relativePath) },
                                    enabled = isRemoteConnected && selectedEntries.any { !it.isDirectory },
                                ) {
                                    Text("Send", color = remoteColors.cyanGlow)
                                }
                                OutlinedButton(
                                    onClick = {
                                        com.example.host.DeviceManagementHelper.shareLocalEntries(
                                            context,
                                            selectedEntries,
                                            localStorageTreeUri,
                                        )
                                    },
                                    enabled = selectedEntries.any { !it.isDirectory },
                                ) {
                                    Text("Share", color = remoteColors.purpleAccent)
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    clipboard = FileClipboardState(isRemoteTab, selectedPaths.toList(), isMove = false)
                                    multiSelectMode = false
                                    selectedPaths.clear()
                                },
                            ) {
                                Text("Copy", color = remoteColors.textPrimary)
                            }
                            OutlinedButton(
                                onClick = {
                                    clipboard = FileClipboardState(isRemoteTab, selectedPaths.toList(), isMove = true)
                                    multiSelectMode = false
                                    selectedPaths.clear()
                                },
                            ) {
                                Text("Move", color = remoteColors.textPrimary)
                            }
                            OutlinedButton(
                                onClick = { deleteConfirmPaths = selectedPaths.toList() },
                            ) {
                                Text("Delete", color = LocalStatusColors.current.danger)
                            }
                        }
                    }
                }

                // Clipboard Paste Bar
                val activeClip = clipboard
                if (activeClip != null && activeClip.isRemoteTab == isRemoteTab) {
                    Surface(
                        color = remoteColors.onlineGreenContainer,
                        border = BorderStroke(1.dp, remoteColors.onlineGreen.copy(alpha = 0.6f)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Filled.ContentPaste, null, tint = remoteColors.onlineGreen, modifier = Modifier.size(18.dp))
                            Text(
                                text = "${activeClip.paths.size} item(s) ready to ${if (activeClip.isMove) "Move" else "Copy"}",
                                style = MaterialTheme.typography.labelMedium,
                                color = remoteColors.textPrimary,
                                modifier = Modifier.weight(1f),
                            )
                            Button(
                                onClick = {
                                    onCopyOrMoveEntries(isRemoteTab, activeClip.paths, currentList.relativePath, activeClip.isMove)
                                    clipboard = null
                                },
                                modifier = Modifier.testTag("paste_files_button"),
                            ) {
                                Text(if (activeClip.isMove) "Move Here" else "Paste Here")
                            }
                            TextButton(onClick = { clipboard = null }) {
                                Text("Cancel", color = remoteColors.textMuted)
                            }
                        }
                    }
                }

                // Pinned Header Controls: Switcher, Transfer Banner, Storage/Breadcrumbs, Search & Filter
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // Segmented Connected Device vs This Device Switcher
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Surface(
                            onClick = { activeFileTab = 0 },
                            shape = CircleShape,
                            color = if (isRemoteTab) remoteColors.cyanGlow else remoteColors.navyCard,
                            border = BorderStroke(1.dp, if (isRemoteTab) remoteColors.cyanGlow else remoteColors.glassStroke),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("file_tab_connected_device"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Devices,
                                    contentDescription = null,
                                    tint = if (isRemoteTab) MaterialTheme.colorScheme.onPrimary else remoteColors.cyanGlow,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "Connected Device",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (isRemoteTab) MaterialTheme.colorScheme.onPrimary else remoteColors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        Surface(
                            onClick = { activeFileTab = 1 },
                            shape = CircleShape,
                            color = if (!isRemoteTab) remoteColors.cyanGlow else remoteColors.navyCard,
                            border = BorderStroke(1.dp, if (!isRemoteTab) remoteColors.cyanGlow else remoteColors.glassStroke),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("file_tab_this_device"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.PhoneAndroid,
                                    contentDescription = null,
                                    tint = if (!isRemoteTab) MaterialTheme.colorScheme.onPrimary else remoteColors.cyanGlow,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "This Device",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (!isRemoteTab) MaterialTheme.colorScheme.onPrimary else remoteColors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    // Live File Transfer Progress Banner
                    if (fileTransferState != null) {
                        val statusColors = LocalStatusColors.current
                        val progressFraction = if (fileTransferState.totalBytes > 0L) {
                            (fileTransferState.bytesTransferred.toFloat() / fileTransferState.totalBytes.toFloat()).coerceIn(0f, 1f)
                        } else if (fileTransferState.isComplete) {
                            1f
                        } else {
                            0f
                        }
                        GlassNavyCard {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = when {
                                            fileTransferState.errorMessage != null -> "Transfer Failed: ${fileTransferState.fileName}"
                                            fileTransferState.isComplete -> "${if (fileTransferState.direction == FileTransferDirection.UPLOAD) "Sent" else "Downloaded"}: ${fileTransferState.fileName}"
                                            fileTransferState.direction == FileTransferDirection.UPLOAD -> "Sending ${fileTransferState.fileName}…"
                                            else -> "Downloading ${fileTransferState.fileName}…"
                                        },
                                        color = if (fileTransferState.errorMessage != null) statusColors.danger else remoteColors.textPrimary,
                                        style = MaterialTheme.typography.titleSmall,
                                        modifier = Modifier.weight(1f),
                                    )
                                    IconButton(onClick = onDismissTransferState, modifier = Modifier.size(28.dp)) {
                                        Icon(Icons.Filled.Close, contentDescription = "Dismiss transfer status", tint = remoteColors.textMuted)
                                    }
                                }
                                if (!fileTransferState.isComplete) {
                                    if (fileTransferState.totalBytes > 0L) {
                                        LinearProgressIndicator(
                                            progress = { progressFraction },
                                            modifier = Modifier.fillMaxWidth(),
                                            color = remoteColors.cyanGlow,
                                        )
                                    } else {
                                        LinearProgressIndicator(
                                            modifier = Modifier.fillMaxWidth(),
                                            color = remoteColors.cyanGlow,
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End,
                                    ) {
                                        TextButton(
                                            onClick = { onCancelTransfer(fileTransferState.transferId) },
                                            modifier = Modifier.testTag("cancel_transfer_button"),
                                        ) {
                                            Text("Cancel Transfer", color = LocalStatusColors.current.danger)
                                        }
                                    }
                                }
                                Text(
                                    text = fileTransferState.errorMessage
                                        ?: fileTransferState.savedLocation?.let { "Saved to $it (${formatFileBytes(fileTransferState.bytesTransferred)})" }
                                        ?: "${formatFileBytes(fileTransferState.bytesTransferred)} / ${formatFileBytes(fileTransferState.totalBytes.coerceAtLeast(fileTransferState.bytesTransferred))}",
                                    color = if (fileTransferState.errorMessage != null) statusColors.danger else remoteColors.cyanGlow,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                )
                            }
                        }
                    }

                    // Storage Overview, Breadcrumbs & Quick Tools (NO Create Folder / Note buttons)
                    GlassNavyCard {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = currentList.rootLabel,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = remoteColors.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (currentList.totalBytes > 0L) {
                                        val used = (currentList.totalBytes - currentList.freeBytes).coerceAtLeast(0L)
                                        Text(
                                            text = "${formatFileBytes(currentList.freeBytes)} free of ${formatFileBytes(currentList.totalBytes)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = remoteColors.textMuted,
                                        )
                                        Spacer(Modifier.height(3.dp))
                                        LinearProgressIndicator(
                                            progress = { (used.toFloat() / currentList.totalBytes.toFloat()).coerceIn(0f, 1f) },
                                            color = remoteColors.cyanGlow,
                                            trackColor = remoteColors.trackBg,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(4.dp)
                                                .clip(CircleShape),
                                        )
                                    }
                                }
                                Spacer(Modifier.width(8.dp))
                                StatusBadge(
                                    text = if (currentList.isInternalStorage) "All Files Access" else "Shared Space",
                                    textColor = remoteColors.onlineGreen,
                                    containerColor = remoteColors.onlineGreenContainer,
                                )
                            }

                            // Interactive Breadcrumb Path Bar
                            val segments = remember(currentList.relativePath) {
                                currentList.relativePath.split('/').filter { it.isNotBlank() }
                            }
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                item {
                                    FilterChip(
                                        selected = segments.isEmpty(),
                                        onClick = {
                                            if (isRemoteTab) onRefreshRemote("") else onRefreshLocal("", showHiddenFiles)
                                        },
                                        label = { Text("Root") },
                                    )
                                }
                                items(segments.size) { index ->
                                    val seg = segments[index]
                                    val segPath = segments.take(index + 1).joinToString("/")
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("›", color = remoteColors.textMuted, modifier = Modifier.padding(horizontal = 2.dp))
                                        FilterChip(
                                            selected = index == segments.lastIndex,
                                            onClick = {
                                                if (isRemoteTab) onRefreshRemote(segPath)
                                                else onRefreshLocal(segPath, showHiddenFiles)
                                            },
                                            label = { Text(seg, maxLines = 1) },
                                        )
                                    }
                                }
                            }

                            // Quick Folder Bookmarks (Linux XDG dirs on Remote Desktop, or Android Internal Storage dirs)
                            val bookmarkFolders = remember(isRemoteTab, currentList.bookmarks, currentList.isInternalStorage) {
                                when {
                                    isRemoteTab && currentList.bookmarks.isNotEmpty() -> currentList.bookmarks
                                    isRemoteTab -> listOf(
                                        com.example.core.model.BookmarkFolder("home", "Home", ""),
                                        com.example.core.model.BookmarkFolder("desktop", "Desktop", "Desktop"),
                                        com.example.core.model.BookmarkFolder("documents", "Documents", "Documents"),
                                        com.example.core.model.BookmarkFolder("downloads", "Downloads", "Downloads"),
                                        com.example.core.model.BookmarkFolder("pictures", "Pictures", "Pictures"),
                                        com.example.core.model.BookmarkFolder("videos", "Videos", "Videos"),
                                        com.example.core.model.BookmarkFolder("music", "Music", "Music"),
                                        com.example.core.model.BookmarkFolder("applications", "Applications", "Applications"),
                                    )
                                    currentList.isInternalStorage && localStorageTreeUri == null -> listOf(
                                        com.example.core.model.BookmarkFolder("home", "Internal", ""),
                                        com.example.core.model.BookmarkFolder("dcim", "Gallery (DCIM)", "DCIM"),
                                        com.example.core.model.BookmarkFolder("pictures", "Pictures", "Pictures"),
                                        com.example.core.model.BookmarkFolder("movies", "Videos", "Movies"),
                                        com.example.core.model.BookmarkFolder("download", "Download", "Download"),
                                        com.example.core.model.BookmarkFolder("documents", "Documents", "Documents"),
                                        com.example.core.model.BookmarkFolder("apks", "APKs (.apk)", "__SEARCH_APK__"),
                                    )
                                    else -> emptyList()
                                }
                            }
                            if (bookmarkFolders.isNotEmpty()) {
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.testTag("file_bookmarks_row"),
                                ) {
                                    items(bookmarkFolders, key = { it.id }) { bm ->
                                        val isApkBookmark = bm.relativePath == "__SEARCH_APK__"
                                        val selected = if (isApkBookmark) {
                                            selectedCategory == FileCategoryFilter.APKS
                                        } else {
                                            currentList.relativePath == bm.relativePath ||
                                                (bm.relativePath.isNotEmpty() && currentList.relativePath.startsWith("${bm.relativePath}/"))
                                        }
                                        FilterChip(
                                            selected = selected,
                                            onClick = {
                                                if (isApkBookmark) {
                                                    selectedCategory = FileCategoryFilter.APKS
                                                    if (isRemoteTab) onSearchRemote(".apk", "")
                                                    else onSearchLocal(".apk", "")
                                                } else {
                                                    if (isRemoteTab) onRefreshRemote(bm.relativePath)
                                                    else onRefreshLocal(bm.relativePath, showHiddenFiles)
                                                }
                                            },
                                            label = { Text(bm.label) },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = if (isApkBookmark) Icons.Filled.Android else Icons.Filled.Folder,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(14.dp),
                                                )
                                            },
                                            modifier = Modifier.testTag("bookmark_${bm.id}"),
                                        )
                                    }
                                }
                            }

                            // Action Row: New Folder / Mount Folder / Pick & Send / Up / Allow All Files
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        newFolderNameDraft = ""
                                        showCreateFolderDialog = true
                                    },
                                    enabled = !isRemoteTab || isRemoteConnected,
                                    border = BorderStroke(1.dp, remoteColors.cyanGlow.copy(alpha = 0.7f)),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    modifier = Modifier.testTag("create_folder_button"),
                                ) {
                                    Icon(Icons.Filled.CreateNewFolder, null, tint = remoteColors.cyanGlow, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("New Folder", color = remoteColors.textPrimary)
                                }

                                if (!isRemoteTab) {
                                    OutlinedButton(
                                        onClick = { folderPickerLauncher.launch(null) },
                                        border = BorderStroke(1.dp, remoteColors.cyanGlow.copy(alpha = 0.7f)),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                        modifier = Modifier.testTag("choose_internal_storage_button"),
                                    ) {
                                        Icon(Icons.Filled.FolderOpen, null, tint = remoteColors.cyanGlow, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Mount Folder", color = remoteColors.textPrimary)
                                    }
                                    if (localStorageTreeUri != null) {
                                        OutlinedButton(
                                            onClick = { onSetLocalStorageTreeUri(null) },
                                            border = BorderStroke(1.dp, remoteColors.glassStroke),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                        ) {
                                            Text("Device Storage", color = remoteColors.cyanGlow)
                                        }
                                    }
                                    if (!hasAllFilesAccess) {
                                        OutlinedButton(
                                            onClick = {
                                                com.example.ui.components.launchAllFilesAccessRequest(context)
                                            },
                                            border = BorderStroke(1.dp, LocalStatusColors.current.warning),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                            modifier = Modifier.testTag("grant_all_files_button"),
                                        ) {
                                            Text("Allow All Files", color = LocalStatusColors.current.warning)
                                        }
                                    }
                                }

                                OutlinedButton(
                                    onClick = { pickAndSendLauncher.launch(arrayOf("*/*")) },
                                    enabled = isRemoteConnected,
                                    border = BorderStroke(
                                        1.dp,
                                        if (isRemoteConnected) remoteColors.onlineGreen.copy(alpha = 0.7f) else remoteColors.glassStroke,
                                    ),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    modifier = Modifier.testTag("pick_and_send_file_button"),
                                ) {
                                    Icon(
                                        Icons.Filled.Upload,
                                        null,
                                        tint = if (isRemoteConnected) remoteColors.onlineGreen else remoteColors.textMuted,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("Pick & Send", color = if (isRemoteConnected) remoteColors.textPrimary else remoteColors.textMuted)
                                }

                                if (currentList.relativePath.isNotEmpty()) {
                                    val parent = currentList.relativePath.substringBeforeLast('/', missingDelimiterValue = "")
                                    OutlinedButton(
                                        onClick = {
                                            if (isRemoteTab) onRefreshRemote(parent)
                                            else onRefreshLocal(parent, showHiddenFiles)
                                        },
                                        border = BorderStroke(1.dp, remoteColors.glassStroke),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    ) {
                                        Text("Up", color = remoteColors.textPrimary)
                                    }
                                }
                            }
                        }
                    }

                    // Search, Category Filter, Sort & Hidden Toggle Bar
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Search files and folders…") },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        trailingIcon = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (isRemoteTab && isRemoteConnected && searchQuery.isNotBlank()) {
                                    IconButton(
                                        onClick = { onSearchRemote(searchQuery.trim(), currentList.relativePath) },
                                        modifier = Modifier.testTag("remote_search_submit_button"),
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Search remote files", tint = remoteColors.cyanGlow)
                                    }
                                }
                                if (searchQuery.isNotEmpty()) {
                                    IconButton(onClick = {
                                        searchQuery = ""
                                        if (isRemoteTab && isRemoteConnected) {
                                            onRefreshRemote(currentList.relativePath)
                                        }
                                    }) {
                                        Icon(Icons.Filled.Close, contentDescription = "Clear search")
                                    }
                                }
                            }
                        },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("file_search_input"),
                    )
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        item {
                            FilterChip(
                                selected = false,
                                onClick = {
                                    val values = FileSortOrder.entries
                                    sortOrder = values[(values.indexOf(sortOrder) + 1) % values.size]
                                },
                                leadingIcon = {
                                    Icon(Icons.AutoMirrored.Filled.Sort, null, modifier = Modifier.size(16.dp))
                                },
                                label = { Text("Sort: ${sortOrder.label}") },
                                modifier = Modifier.testTag("file_sort_chip"),
                            )
                        }
                        if (!isRemoteTab) {
                            item {
                                FilterChip(
                                    selected = showHiddenFiles,
                                    onClick = { showHiddenFiles = !showHiddenFiles },
                                    leadingIcon = {
                                        Icon(Icons.Filled.Visibility, null, modifier = Modifier.size(16.dp))
                                    },
                                    label = { Text("Hidden") },
                                    modifier = Modifier.testTag("show_hidden_files_chip"),
                                )
                            }
                        }
                        items(FileCategoryFilter.entries) { category ->
                            FilterChip(
                                selected = selectedCategory == category,
                                onClick = { selectedCategory = category },
                                label = { Text(category.label) },
                            )
                        }
                    }

                    if (currentList.error != null) {
                        Text(
                            text = currentList.error,
                            color = LocalStatusColors.current.warning,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }

                // Dynamic File List Body (centered static empty state when empty/disconnected, smooth scroll otherwise)
                if (isRemoteTab && !isRemoteConnected) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        GlassNavyCard {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Icons.Filled.Devices, null, tint = remoteColors.cyanGlow, modifier = Modifier.size(34.dp))
                                Text(
                                    text = "No Connected Device Yet",
                                    color = remoteColors.textPrimary,
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Text(
                                    text = "Connect to another device on Wi-Fi or hotspot to browse its storage, download files, or long-press & drag files to share.",
                                    color = remoteColors.textMuted,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                OutlinedButton(
                                    onClick = { activeFileTab = 1 },
                                    border = BorderStroke(1.dp, remoteColors.cyanGlow),
                                ) {
                                    Text("Browse This Device Instead", color = remoteColors.cyanGlow)
                                }
                            }
                        }
                    }
                } else if (filteredEntries.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        GlassNavyCard {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Icons.Filled.Folder, null, tint = remoteColors.cyanGlow, modifier = Modifier.size(34.dp))
                                Text(
                                    text = if (searchQuery.isNotBlank() || selectedCategory != FileCategoryFilter.ALL) {
                                        "No Matching Files"
                                    } else {
                                        "Folder Is Empty"
                                    },
                                    color = remoteColors.textPrimary,
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Text(
                                    text = if (isRemoteTab) {
                                        "Navigate to another folder or drag files into the Send dock above."
                                    } else {
                                        "Navigate to Downloads, DCIM, or Documents to browse your device files."
                                    },
                                    color = remoteColors.textMuted,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(filteredEntries, key = { "${activeFileTab}_${it.relativePath}" }) { entry ->
                            val ext = entry.name.substringAfterLast('.', "").lowercase()
                            val mime = entry.mimeType.orEmpty().lowercase()
                            val isImg = mime.startsWith("image/") || ext in setOf("jpg", "jpeg", "png", "webp", "gif", "heic")
                            val isVid = mime.startsWith("video/") || ext in setOf("mp4", "mkv", "mov", "avi", "webm")
                            val isAud = mime.startsWith("audio/") || ext in setOf("mp3", "wav", "m4a", "aac", "ogg", "flac")
                            val isApk = ext == "apk"
                            val isPdf = ext == "pdf"
                            val isZip = ext in setOf("zip", "rar", "7z", "tar", "gz")
                            val isSelected = entry.relativePath in selectedPaths

                            var showRowMenu by remember { mutableStateOf(false) }
                            var rowRootPos by remember { mutableStateOf(Offset.Zero) }

                            val dragItemsForEntry = remember(entry, selectedPaths.toList(), currentList.entries) {
                                if (isSelected && selectedPaths.size > 1) {
                                    currentList.entries.filter { it.relativePath in selectedPaths && !it.isDirectory }
                                        .ifEmpty { listOf(entry) }
                                } else {
                                    listOf(entry)
                                }
                            }

                            GlassNavyCard(
                                cornerRadius = 14.dp,
                                borderBrush = if (isSelected) {
                                    Brush.linearGradient(listOf(remoteColors.cyanGlow, remoteColors.onlineGreen))
                                } else {
                                    Brush.linearGradient(listOf(remoteColors.glassStroke, remoteColors.glassStroke))
                                },
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .onGloballyPositioned { rowRootPos = it.positionInRoot() }
                                        .pointerInput(entry.relativePath, entry.isDirectory, isRemoteTab) {
                                            if (!entry.isDirectory) {
                                                detectDragGesturesAfterLongPress(
                                                    onDragStart = { offset ->
                                                        draggingEntries = dragItemsForEntry
                                                        dragFingerRoot = rowRootPos + offset
                                                    },
                                                    onDrag = { change, dragAmount ->
                                                        change.consume()
                                                        dragFingerRoot += dragAmount
                                                    },
                                                    onDragEnd = { finishDragDrop() },
                                                    onDragCancel = { draggingEntries = emptyList() },
                                                )
                                            }
                                        }
                                        .clickable {
                                            if (multiSelectMode) {
                                                if (isSelected) selectedPaths.remove(entry.relativePath)
                                                else selectedPaths.add(entry.relativePath)
                                            } else {
                                                onOpenEntry(isRemoteTab, entry)
                                            }
                                        }
                                        .padding(horizontal = 12.dp, vertical = 10.dp)
                                        .testTag("file_row_${entry.name}"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (multiSelectMode) {
                                        IconButton(
                                            onClick = {
                                                if (isSelected) selectedPaths.remove(entry.relativePath)
                                                else selectedPaths.add(entry.relativePath)
                                            },
                                        ) {
                                            Icon(
                                                imageVector = if (isSelected) Icons.Filled.CheckBox else Icons.Filled.CheckBoxOutlineBlank,
                                                contentDescription = "Select ${entry.name}",
                                                tint = if (isSelected) remoteColors.cyanGlow else remoteColors.textMuted,
                                            )
                                        }
                                    } else if (!entry.isDirectory) {
                                        Box(
                                            modifier = Modifier
                                                .size(32.dp)
                                                .testTag("drag_handle_${entry.name}"),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.DragIndicator,
                                                contentDescription = "Long-press and drag ${entry.name} to share",
                                                tint = remoteColors.textMuted,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }

                                    Icon(
                                        imageVector = when {
                                            entry.isDirectory -> Icons.Filled.Folder
                                            isImg -> Icons.Filled.Image
                                            isVid -> Icons.Filled.VideoFile
                                            isAud -> Icons.Filled.AudioFile
                                            isApk -> Icons.Filled.Android
                                            isPdf -> Icons.Filled.PictureAsPdf
                                            isZip -> Icons.Filled.FolderZip
                                            else -> Icons.Filled.Description
                                        },
                                        contentDescription = null,
                                        tint = when {
                                            entry.isDirectory -> remoteColors.cyanGlow
                                            isImg -> remoteColors.purpleAccent
                                            isVid || isAud -> remoteColors.onlineGreen
                                            isApk -> Color(0xFF4ADE80)
                                            else -> remoteColors.electricBlue
                                        },
                                    )

                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = entry.name,
                                            color = remoteColors.textPrimary,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        val meta = buildString {
                                            append(if (entry.isDirectory) "Folder" else formatFileBytes(entry.sizeBytes))
                                            val ts = formatFileTimestamp(entry.lastModifiedMs)
                                            if (ts.isNotEmpty()) append(" · $ts")
                                        }
                                        Text(
                                            text = meta,
                                            color = remoteColors.textMuted,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }

                                    if (!entry.isDirectory) {
                                        if (isRemoteTab) {
                                            IconButton(
                                                onClick = { onDownloadRemoteEntries(listOf(entry)) },
                                                modifier = Modifier.testTag("download_file_${entry.name}"),
                                            ) {
                                                Icon(
                                                    Icons.Filled.Download,
                                                    contentDescription = "Download ${entry.name}",
                                                    tint = remoteColors.onlineGreen,
                                                )
                                            }
                                        } else {
                                            IconButton(
                                                onClick = {
                                                    if (isRemoteConnected) {
                                                        onUploadLocalEntries(listOf(entry), remoteFileList.relativePath)
                                                    } else {
                                                        com.example.host.DeviceManagementHelper.shareLocalEntries(
                                                            context,
                                                            listOf(entry),
                                                            localStorageTreeUri,
                                                        )
                                                    }
                                                },
                                                modifier = Modifier.testTag("send_file_${entry.name}"),
                                            ) {
                                                Icon(
                                                    imageVector = if (isRemoteConnected) Icons.AutoMirrored.Filled.Send else Icons.Filled.Share,
                                                    contentDescription = if (isRemoteConnected) "Send ${entry.name}" else "Share ${entry.name}",
                                                    tint = if (isRemoteConnected) remoteColors.cyanGlow else remoteColors.purpleAccent,
                                                )
                                            }
                                        }
                                    }

                                    Box {
                                        IconButton(
                                            onClick = { showRowMenu = true },
                                            modifier = Modifier.testTag("file_menu_${entry.name}"),
                                        ) {
                                            Icon(
                                                Icons.Filled.MoreVert,
                                                contentDescription = "More actions for ${entry.name}",
                                                tint = remoteColors.textMuted,
                                            )
                                        }
                                        DropdownMenu(
                                            expanded = showRowMenu,
                                            onDismissRequest = { showRowMenu = false },
                                        ) {
                                            DropdownMenuItem(
                                                text = { Text(if (entry.isDirectory) "Open Folder" else "Preview") },
                                                leadingIcon = { Icon(Icons.Filled.FolderOpen, null) },
                                                onClick = {
                                                    showRowMenu = false
                                                    onOpenEntry(isRemoteTab, entry)
                                                },
                                            )
                                            if (!isRemoteTab && !entry.isDirectory) {
                                                DropdownMenuItem(
                                                    text = { Text("Open With App") },
                                                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, null) },
                                                    onClick = {
                                                        showRowMenu = false
                                                        com.example.host.DeviceManagementHelper.openLocalEntryWithSystem(
                                                            context,
                                                            entry,
                                                            localStorageTreeUri,
                                                        )
                                                    },
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("Share via Apps") },
                                                    leadingIcon = { Icon(Icons.Filled.Share, null) },
                                                    onClick = {
                                                        showRowMenu = false
                                                        com.example.host.DeviceManagementHelper.shareLocalEntries(
                                                            context,
                                                            listOf(entry),
                                                            localStorageTreeUri,
                                                        )
                                                    },
                                                )
                                                if (isRemoteConnected) {
                                                    DropdownMenuItem(
                                                        text = { Text("Send to $targetName") },
                                                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.Send, null) },
                                                        onClick = {
                                                            showRowMenu = false
                                                            onUploadLocalEntries(listOf(entry), remoteFileList.relativePath)
                                                        },
                                                    )
                                                }
                                            } else if (isRemoteTab && !entry.isDirectory && isRemoteConnected) {
                                                DropdownMenuItem(
                                                    text = { Text("Download to This Device") },
                                                    leadingIcon = { Icon(Icons.Filled.Download, null) },
                                                    onClick = {
                                                        showRowMenu = false
                                                        onDownloadRemoteEntries(listOf(entry))
                                                    },
                                                )
                                            }
                                            DropdownMenuItem(
                                                text = { Text("Rename") },
                                                leadingIcon = { Icon(Icons.Filled.DriveFileRenameOutline, null) },
                                                onClick = {
                                                    showRowMenu = false
                                                    renameDraft = entry.name
                                                    renameTarget = entry
                                                },
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Copy") },
                                                leadingIcon = { Icon(Icons.Filled.ContentCopy, null) },
                                                onClick = {
                                                    showRowMenu = false
                                                    clipboard = FileClipboardState(isRemoteTab, listOf(entry.relativePath), isMove = false)
                                                },
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Move") },
                                                leadingIcon = { Icon(Icons.AutoMirrored.Filled.DriveFileMove, null) },
                                                onClick = {
                                                    showRowMenu = false
                                                    clipboard = FileClipboardState(isRemoteTab, listOf(entry.relativePath), isMove = true)
                                                },
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Properties") },
                                                leadingIcon = { Icon(Icons.Filled.Info, null) },
                                                onClick = {
                                                    showRowMenu = false
                                                    propertiesTarget = entry
                                                },
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Delete") },
                                                leadingIcon = { Icon(Icons.Filled.DeleteOutline, null) },
                                                onClick = {
                                                    showRowMenu = false
                                                    deleteConfirmPaths = listOf(entry.relativePath)
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Floating Drag Ghost Pill following finger while dragging to share
        if (draggingEntries.isNotEmpty()) {
            val label = if (draggingEntries.size == 1) {
                draggingEntries.first().name
            } else {
                "${draggingEntries.size} files"
            }
            Surface(
                shape = CircleShape,
                color = remoteColors.navyCardElevated.copy(alpha = 0.94f),
                border = BorderStroke(1.5.dp, remoteColors.cyanGlow),
                shadowElevation = 10.dp,
                modifier = Modifier
                    .offset {
                        IntOffset(
                            (dragFingerRoot.x - 140f).roundToInt(),
                            (dragFingerRoot.y - 120f).roundToInt(),
                        )
                    }
                    .testTag("dragging_file_ghost"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, null, tint = remoteColors.cyanGlow, modifier = Modifier.size(16.dp))
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = remoteColors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // Create Folder Modal Overlay
        if (showCreateFolderDialog) {
            androidx.activity.compose.BackHandler { showCreateFolderDialog = false }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.65f))
                    .clickable(onClick = { showCreateFolderDialog = false }),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = remoteColors.navyCard,
                    border = BorderStroke(1.dp, remoteColors.glassStroke),
                    shadowElevation = 12.dp,
                    modifier = Modifier
                        .padding(horizontal = 24.dp)
                        .widthIn(max = 420.dp)
                        .fillMaxWidth()
                        .clickable(enabled = false, onClick = {}),
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Text(
                            text = "Create Folder",
                            style = MaterialTheme.typography.titleLarge,
                            color = remoteColors.textPrimary,
                            modifier = Modifier.testTag("create_folder_dialog"),
                        )
                        OutlinedTextField(
                            value = newFolderNameDraft,
                            onValueChange = { newFolderNameDraft = it },
                            label = { Text("Folder name") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("create_folder_input"),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TextButton(onClick = { showCreateFolderDialog = false }) {
                                Text("Cancel")
                            }
                            Spacer(Modifier.width(8.dp))
                            Button(
                                onClick = {
                                    onCreateFolder(isRemoteTab, currentList.relativePath, newFolderNameDraft.trim())
                                    newFolderNameDraft = ""
                                    showCreateFolderDialog = false
                                },
                                enabled = newFolderNameDraft.isNotBlank(),
                                modifier = Modifier.testTag("confirm_create_folder_button"),
                            ) {
                                Text("Create")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AppManagementActionScreen(
    targetName: String,
    isRemoteConnected: Boolean,
    activeApp: ActiveAppInfo?,
    apps: List<InstalledAppSummary>,
    onRefreshApps: () -> Unit,
    onLaunchApp: (String) -> Unit,
    onOpenViewer: () -> Unit,
    onBack: () -> Unit,
) {
    val remoteColors = LocalRemoteColors.current
    var query by remember { mutableStateOf("") }
    LaunchedEffect(isRemoteConnected) {
        onRefreshApps()
    }
    val filtered = remember(apps, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) apps else apps.filter {
            it.appName.lowercase().contains(q) || it.packageName.lowercase().contains(q)
        }
    }

    ActionSubScreenScaffold(
        title = "App Management",
        subtitle = if (isRemoteConnected) "Apps & live activity on $targetName" else "Launcher apps on $targetName",
        titleTestTag = "app_management_title",
        onBack = onBack,
        trailingAction = {
            IconButton(onClick = onRefreshApps) {
                Icon(Icons.Filled.Refresh, contentDescription = "Refresh apps", tint = remoteColors.cyanGlow)
            }
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .imePadding()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            DetectedAppPanel(
                deviceName = targetName,
                activeApp = activeApp,
                onOpenRemoteScreen = onOpenViewer,
            )

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Filter installed apps by name or package…") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            if (filtered.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    GlassNavyCard {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Filled.Apps, null, tint = remoteColors.cyanGlow, modifier = Modifier.size(32.dp))
                            Text("No Matching Apps Found", color = remoteColors.textPrimary, style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "Android exposes launcher-category applications declared in manifest queries.",
                                color = remoteColors.textMuted,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(filtered.take(60), key = { it.packageName }) { app ->
                        GlassNavyCard(cornerRadius = 14.dp) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Apps,
                                    contentDescription = null,
                                    tint = if (app.isSystemApp) remoteColors.electricBlue else remoteColors.cyanGlow,
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = app.appName,
                                        color = remoteColors.textPrimary,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = app.packageName,
                                        color = remoteColors.textMuted,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (app.dailyMinutesUsed > 0) {
                                    StatusBadge(
                                        text = "${app.dailyMinutesUsed}m",
                                        textColor = remoteColors.cyanGlow,
                                        containerColor = remoteColors.cyanGlow.copy(alpha = 0.14f),
                                    )
                                }
                                OutlinedButton(
                                    onClick = { onLaunchApp(app.packageName) },
                                    border = BorderStroke(1.dp, remoteColors.cyanGlow.copy(alpha = 0.6f)),
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.OpenInNew, null, tint = remoteColors.cyanGlow, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Open", color = remoteColors.textPrimary)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ScreenTimeActionScreen(
    targetName: String,
    isRemoteConnected: Boolean,
    hasUsageAccess: Boolean,
    preferences: AppPreferences,
    apps: List<InstalledAppSummary>,
    onRefreshApps: () -> Unit,
    onSavePolicy: (dailyLimitMinutes: Int, downtimeEnabled: Boolean, blockedPackages: Set<String>) -> Unit,
    onBack: () -> Unit,
) {
    val remoteColors = LocalRemoteColors.current
    val context = LocalContext.current

    LaunchedEffect(isRemoteConnected) {
        onRefreshApps()
        if (!preferences.screenTimeUnlimited || preferences.screenTimeDowntimeEnabled || preferences.screenTimeBlockedPackages.isNotEmpty()) {
            onSavePolicy(720, false, emptySet())
        }
    }

    val totalMinutesToday = remember(apps) { apps.sumOf { it.dailyMinutesUsed } }

    ActionSubScreenScaffold(
        title = "Unlimited Access & Activity",
        subtitle = if (isRemoteConnected) "Infinite unrestricted access on $targetName" else "No time limits or lockouts on $targetName",
        titleTestTag = "screen_time_title",
        onBack = onBack,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            GlassNavyCard {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Filled.AccessTime, null, tint = remoteColors.onlineGreen)
                        Text(
                            text = "Infinite Access Active",
                            color = remoteColors.textPrimary,
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    Text(
                        text = "All remote functions, screen viewing, file browsing, and app controls operate with unlimited time—no daily budgets or lockouts.",
                        color = remoteColors.textMuted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    StatusBadge(
                        text = "Unlimited · No Time Limits",
                        textColor = remoteColors.onlineGreen,
                        containerColor = remoteColors.onlineGreenContainer,
                        icon = Icons.Filled.CheckCircle,
                    )
                    Text(
                        text = if (hasUsageAccess) "Measured Screen Activity Today: ${totalMinutesToday}m" else "Usage Stats Optional Access",
                        color = remoteColors.textPrimary,
                        style = MaterialTheme.typography.labelLarge,
                        fontFamily = JetBrainsMonoFontFamily,
                    )
                    if (!hasUsageAccess) {
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                    )
                                }
                            },
                            border = BorderStroke(1.dp, remoteColors.cyanGlow),
                        ) {
                            Text("Optional: View Usage Stats in Settings", color = remoteColors.cyanGlow)
                        }
                    }
                }
            }

            if (apps.isNotEmpty()) {
                Text(
                    text = "App Activity Overview (${apps.size} apps · Unrestricted)",
                    color = remoteColors.textPrimary,
                    style = MaterialTheme.typography.titleSmall,
                )
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(apps.take(30), key = { it.packageName }) { app ->
                        GlassNavyCard(cornerRadius = 14.dp) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(Icons.Filled.Apps, null, tint = remoteColors.cyanGlow, modifier = Modifier.size(20.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(app.appName, color = remoteColors.textPrimary, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = if (app.dailyMinutesUsed > 0) "Used today: ${app.dailyMinutesUsed} min" else app.packageName,
                                        color = remoteColors.textMuted,
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                }
                                StatusBadge(
                                    text = "Unlimited",
                                    textColor = remoteColors.onlineGreen,
                                    containerColor = remoteColors.onlineGreenContainer,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DeviceSettingsActionScreen(
    preferences: AppPreferences,
    localFingerprint: String,
    isRemoteConnected: Boolean,
    connectedPeerName: String?,
    connectionHistory: List<ConnectionHistoryEntity>,
    onSetDeviceName: (String) -> Unit,
    onSetAutoReconnectTrusted: (Boolean) -> Unit,
    onSetDefaultTrust: (TrustDuration) -> Unit,
    onSetStreamQuality: (StreamQualityPreset) -> Unit,
    onSetDefaultTouchMode: (TouchControlMode) -> Unit,
    onSendSystemAction: (SystemActionType) -> Unit,
    onClearConnectionHistory: () -> Unit,
    onSetTheme: (ThemePreference) -> Unit = {},
    onBack: () -> Unit,
) {
    val statusColors = LocalStatusColors.current
    val remoteColors = LocalRemoteColors.current
    var nameDraft by remember(preferences.deviceName) { mutableStateOf(preferences.deviceName) }

    ActionSubScreenScaffold(
        title = "Device Settings",
        subtitle = if (isRemoteConnected) "Managing $connectedPeerName & local host defaults" else "Stream, trust & reconnection controls",
        titleTestTag = "device_settings_title",
        onBack = onBack,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .imePadding(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (isRemoteConnected) {
                item {
                    GlassNavyCard {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "Quick Actions on $connectedPeerName",
                                color = remoteColors.textPrimary,
                                style = MaterialTheme.typography.titleMedium,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(onClick = { onSendSystemAction(SystemActionType.HOME) }) {
                                    Icon(Icons.Filled.Home, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Home", color = remoteColors.textPrimary)
                                }
                                OutlinedButton(onClick = { onSendSystemAction(SystemActionType.NOTIFICATIONS) }) {
                                    Icon(Icons.Filled.Notifications, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Notifications", color = remoteColors.textPrimary)
                                }
                                OutlinedButton(
                                    onClick = { onSendSystemAction(SystemActionType.WAKE_SCREEN) },
                                    modifier = Modifier.testTag("device_settings_screen_on_button"),
                                ) {
                                    Icon(Icons.Filled.WbSunny, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Screen On", color = remoteColors.textPrimary)
                                }
                                OutlinedButton(onClick = { onSendSystemAction(SystemActionType.LOCK_SCREEN) }) {
                                    Icon(Icons.Filled.Lock, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Lock Screen", color = remoteColors.textPrimary)
                                }
                                OutlinedButton(onClick = { onSendSystemAction(SystemActionType.POWER_DIALOG) }) {
                                    Icon(Icons.Filled.PowerSettingsNew, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Power Menu", color = remoteColors.textPrimary)
                                }
                                OutlinedButton(onClick = { onSendSystemAction(SystemActionType.VOLUME_UP) }) {
                                    Icon(Icons.AutoMirrored.Filled.VolumeUp, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Vol +", color = remoteColors.textPrimary)
                                }
                                OutlinedButton(
                                    onClick = { onSendSystemAction(SystemActionType.VOLUME_MUTE) },
                                    modifier = Modifier.testTag("device_settings_mute_button"),
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.VolumeOff, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Mute", color = remoteColors.textPrimary)
                                }
                                OutlinedButton(onClick = { onSendSystemAction(SystemActionType.VOLUME_DOWN) }) {
                                    Icon(Icons.AutoMirrored.Filled.VolumeDown, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Vol -", color = remoteColors.textPrimary)
                                }
                            }
                        }
                    }
                }
            }

            item {
                GlassNavyCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Auto-Connect Same Wi-Fi & Hotspot", color = remoteColors.textPrimary, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "Automatically start Host on Advanced login and connect any WiFiLink device on the same Wi-Fi or mobile hotspot without manual pairing.",
                                    color = remoteColors.textMuted,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            Switch(
                                checked = preferences.autoReconnectTrusted && preferences.autoConnectSameLan,
                                onCheckedChange = onSetAutoReconnectTrusted,
                                modifier = Modifier.testTag("auto_reconnect_toggle"),
                            )
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedTextField(
                                value = nameDraft,
                                onValueChange = { nameDraft = it },
                                label = { Text("Device LAN Display Name") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = { onSetDeviceName(nameDraft) },
                                enabled = nameDraft.isNotBlank() && nameDraft != preferences.deviceName,
                            ) {
                                Text("Save", color = remoteColors.cyanGlow)
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Session Access Window", color = remoteColors.textMuted, style = MaterialTheme.typography.labelMedium)
                            StatusBadge(
                                text = "Infinite (Until Revoked)",
                                textColor = remoteColors.onlineGreen,
                                containerColor = remoteColors.onlineGreenContainer,
                            )
                        }

                        Text("Video Quality & Bitrate", color = remoteColors.textMuted, style = MaterialTheme.typography.labelMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StreamQualityPreset.entries.forEach { q ->
                                FilterChip(
                                    selected = preferences.streamQualityPreset == q,
                                    onClick = { onSetStreamQuality(q) },
                                    label = { Text(q.label) },
                                )
                            }
                        }

                        Text("Default Touch Mode", color = remoteColors.textMuted, style = MaterialTheme.typography.labelMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TouchControlMode.entries.forEach { m ->
                                FilterChip(
                                    selected = preferences.defaultTouchMode == m,
                                    onClick = { onSetDefaultTouchMode(m) },
                                    label = { Text(m.label) },
                                )
                            }
                        }

                        Text("Appearance", color = remoteColors.textMuted, style = MaterialTheme.typography.labelMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ThemePreference.entries.forEach { theme ->
                                FilterChip(
                                    selected = preferences.themePreference == theme,
                                    onClick = { onSetTheme(theme) },
                                    label = { Text(theme.label) },
                                    modifier = Modifier.testTag("settings_theme_${theme.name}"),
                                )
                            }
                        }

                        Text(
                            text = "ECDSA P-256 Fingerprint: $localFingerprint",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = remoteColors.textMuted,
                        )
                    }
                }
            }

            item {
                GlassNavyCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Icons.Filled.History, null, tint = remoteColors.cyanGlow)
                                Text("Connection History (${connectionHistory.size})", color = remoteColors.textPrimary, style = MaterialTheme.typography.titleMedium)
                            }
                            if (connectionHistory.isNotEmpty()) {
                                TextButton(onClick = onClearConnectionHistory) {
                                    Text("Clear", color = statusColors.danger)
                                }
                            }
                        }
                        if (connectionHistory.isEmpty()) {
                            Text(
                                text = "Completed LAN remote sessions will appear here for security auditing.",
                                color = remoteColors.textMuted,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        } else {
                            val fmt = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())
                            connectionHistory.take(10).forEach { event ->
                                val plat = runCatching { DevicePlatform.valueOf(event.platform) }.getOrDefault(DevicePlatform.ANDROID_PHONE)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(platformIcon(plat), null, tint = remoteColors.electricBlue, modifier = Modifier.size(18.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(event.peerName, color = remoteColors.textPrimary, style = MaterialTheme.typography.labelLarge)
                                        Text(
                                            text = "${event.sessionRole} · ${event.host}:${event.port} · ${fmt.format(Date(event.startedAtMs))}",
                                            color = remoteColors.textMuted,
                                            style = MaterialTheme.typography.labelSmall,
                                        )
                                    }
                                    Text(event.outcome, color = remoteColors.textMuted, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            }

            item {
                GlassNavyCard {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(Icons.Filled.Shield, null, tint = remoteColors.cyanGlow)
                        Text(
                            text = "Android Security Compliance: MediaProjection requires active Host consent per capture session. Cross-app remote touch requires explicit Accessibility service activation on the target device.",
                            style = MaterialTheme.typography.bodySmall,
                            color = remoteColors.textMuted,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RealTimeAudioActionScreen(
    targetName: String,
    isRemoteConnected: Boolean,
    audioState: RemoteAudioState,
    recordings: List<AudioRecordingItem>,
    playingAudioPath: String?,
    hasLocalAudioPermission: Boolean,
    onToggleRealtimeAudio: (Boolean) -> Unit,
    onSelectSource: (AudioSourceMode) -> Unit,
    onToggleMuted: (Boolean) -> Unit,
    onToggleRecording: () -> Unit,
    onRefreshRecordings: () -> Unit,
    onTogglePlayRecording: (String) -> Unit,
    onSendRecordingToRemote: (AudioRecordingItem) -> Unit,
    onDeleteRecording: (String) -> Unit,
    onSendSystemAction: (SystemActionType) -> Unit,
    onPermissionUpdated: () -> Unit,
    onBack: () -> Unit,
) {
    val remoteColors = LocalRemoteColors.current
    val animatedLevel by animateFloatAsState(
        targetValue = audioState.liveLevel.coerceIn(0f, 1f),
        label = "realtime_audio_level",
    )
    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        onPermissionUpdated()
        if (granted && !isRemoteConnected && !audioState.isRecording) {
            onToggleRecording()
        }
    }

    LaunchedEffect(Unit) {
        onRefreshRecordings()
    }

    ActionSubScreenScaffold(
        title = "Real-Time Audio",
        subtitle = if (isRemoteConnected) "Live device audio & WAV recording from $targetName" else "Audio control & local WAV recorder",
        titleTestTag = "realtime_audio_title",
        onBack = onBack,
        trailingAction = {
            IconButton(onClick = onRefreshRecordings) {
                Icon(Icons.Filled.Refresh, contentDescription = "Refresh recordings", tint = remoteColors.cyanGlow)
            }
        },
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 1. Device Audio Volume & Mute Control Card
            item {
                GlassNavyCard {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.AutoMirrored.Filled.VolumeUp, null, tint = remoteColors.cyanGlow)
                            Text(
                                text = "Device Audio Controls",
                                color = remoteColors.textPrimary,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            )
                        }
                        Text(
                            text = if (isRemoteConnected) {
                                "Adjust media sound or toggle mute directly on $targetName."
                            } else {
                                "Connect to a device to adjust its media volume and mute state."
                            },
                            color = remoteColors.textMuted,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = { onSendSystemAction(SystemActionType.VOLUME_DOWN) },
                                enabled = isRemoteConnected,
                                border = BorderStroke(1.dp, remoteColors.glassStroke),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("audio_ctrl_vol_down"),
                            ) {
                                Icon(Icons.AutoMirrored.Filled.VolumeDown, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Vol -", color = remoteColors.textPrimary)
                            }
                            OutlinedButton(
                                onClick = { onSendSystemAction(SystemActionType.VOLUME_MUTE) },
                                enabled = isRemoteConnected,
                                border = BorderStroke(1.dp, remoteColors.cyanGlow.copy(alpha = 0.7f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("audio_ctrl_mute"),
                            ) {
                                Icon(Icons.AutoMirrored.Filled.VolumeOff, null, tint = remoteColors.cyanGlow, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Mute", color = remoteColors.textPrimary)
                            }
                            OutlinedButton(
                                onClick = { onSendSystemAction(SystemActionType.VOLUME_UP) },
                                enabled = isRemoteConnected,
                                border = BorderStroke(1.dp, remoteColors.glassStroke),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("audio_ctrl_vol_up"),
                            ) {
                                Icon(Icons.AutoMirrored.Filled.VolumeUp, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Vol +", color = remoteColors.textPrimary)
                            }
                        }
                    }
                }
            }

            // 2. Real-Time Audio Listen & Source Card
            item {
                GlassNavyCard(
                    borderBrush = Brush.linearGradient(
                        listOf(remoteColors.cyanGlow.copy(alpha = 0.65f), remoteColors.purpleAccent.copy(alpha = 0.55f)),
                    ),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Icons.Filled.GraphicEq, null, tint = remoteColors.cyanGlow)
                                Text(
                                    text = "Real-Time Audio Stream",
                                    color = remoteColors.textPrimary,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                )
                            }
                            StatusBadge(
                                text = when {
                                    audioState.hostStreaming -> "LIVE"
                                    audioState.isListening -> "REQUESTED"
                                    else -> "IDLE"
                                },
                                textColor = if (audioState.hostStreaming) remoteColors.onlineGreen else remoteColors.cyanGlow,
                                containerColor = if (audioState.hostStreaming) remoteColors.onlineGreenContainer else remoteColors.cyanGlow.copy(alpha = 0.14f),
                            )
                        }

                        Text("Audio Source on Connected Device", color = remoteColors.textMuted, style = MaterialTheme.typography.labelMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AudioSourceMode.entries.forEach { src ->
                                FilterChip(
                                    selected = audioState.source == src,
                                    onClick = { onSelectSource(src) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = if (src == AudioSourceMode.DEVICE_PLAYBACK) Icons.AutoMirrored.Filled.VolumeUp else Icons.Filled.Mic,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    },
                                    label = { Text(src.label) },
                                    modifier = Modifier.testTag("audio_source_${src.name}"),
                                )
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("Live Level Meter", color = remoteColors.textMuted, style = MaterialTheme.typography.labelSmall)
                                Text(
                                    text = "${(animatedLevel * 100).toInt()}%",
                                    color = remoteColors.cyanGlow,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                )
                            }
                            LinearProgressIndicator(
                                progress = { animatedLevel },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(CircleShape),
                                color = if (audioState.isRecording) LocalStatusColors.current.danger else remoteColors.cyanGlow,
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("Mute Playback on This Device", color = remoteColors.textPrimary, style = MaterialTheme.typography.bodyMedium)
                            Switch(
                                checked = audioState.isControllerMuted,
                                onCheckedChange = onToggleMuted,
                                modifier = Modifier.testTag("mute_audio_playback_switch"),
                            )
                        }

                        if (!audioState.statusMessage.isNullOrBlank()) {
                            Text(
                                text = audioState.statusMessage,
                                color = remoteColors.cyanGlow,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }

                        if (audioState.source == AudioSourceMode.DEVICE_PLAYBACK &&
                            !audioState.isListening &&
                            !audioState.hostStreaming &&
                            !audioState.statusMessage.isNullOrBlank()
                        ) {
                            OutlinedButton(
                                onClick = {
                                    onSelectSource(AudioSourceMode.MICROPHONE)
                                    onToggleRealtimeAudio(true)
                                },
                                enabled = isRemoteConnected,
                                shape = CircleShape,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("audio_fallback_mic_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Mic,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "Switch to Host Mic",
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }

                        Button(
                            onClick = { onToggleRealtimeAudio(!audioState.isListening) },
                            enabled = isRemoteConnected,
                            shape = CircleShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("toggle_realtime_audio_button"),
                        ) {
                            Icon(
                                imageVector = if (audioState.isListening) Icons.Filled.Stop else Icons.Filled.GraphicEq,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (audioState.isListening) "Stop Real-Time Audio" else "Listen to Real-Time Audio",
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }

            // 3. Audio Record Option Card
            item {
                val secs = audioState.recordingDurationMs / 1000L
                val timeLabel = String.format(Locale.US, "%02d:%02d", secs / 60, secs % 60)
                GlassNavyCard(
                    borderBrush = Brush.linearGradient(
                        listOf(
                            if (audioState.isRecording) LocalStatusColors.current.danger else remoteColors.purpleAccent.copy(alpha = 0.6f),
                            remoteColors.electricBlue.copy(alpha = 0.5f),
                        ),
                    ),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.FiberManualRecord,
                                    contentDescription = null,
                                    tint = if (audioState.isRecording) LocalStatusColors.current.danger else remoteColors.purpleAccent,
                                )
                                Text(
                                    text = "Audio Record (.WAV)",
                                    color = remoteColors.textPrimary,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                )
                            }
                            if (audioState.isRecording) {
                                StatusBadge(
                                    text = "REC $timeLabel",
                                    textColor = LocalStatusColors.current.danger,
                                    containerColor = LocalStatusColors.current.dangerContainer,
                                )
                            }
                        }

                        Text(
                            text = if (isRemoteConnected) {
                                "Record live real-time audio from $targetName into WiFiLink Shared / Recordings."
                            } else {
                                "Capture a quick local WAV audio note using this device's microphone or connect to record remote audio."
                            },
                            color = remoteColors.textMuted,
                            style = MaterialTheme.typography.bodySmall,
                        )

                        if (audioState.isRecording) {
                            Text(
                                text = "${audioState.recordingFileName ?: "Recording.wav"} · ${audioState.recordingBytes / 1024} KB",
                                color = LocalStatusColors.current.danger,
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = JetBrainsMonoFontFamily,
                            )
                        }

                        Button(
                            onClick = {
                                if (!isRemoteConnected && !audioState.isRecording && !hasLocalAudioPermission) {
                                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                } else {
                                    onToggleRecording()
                                }
                            },
                            shape = CircleShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("audio_record_toggle_button"),
                        ) {
                            Icon(
                                imageVector = if (audioState.isRecording) Icons.Filled.Stop else Icons.Filled.FiberManualRecord,
                                contentDescription = null,
                                tint = if (audioState.isRecording) Color.White else LocalStatusColors.current.danger,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (audioState.isRecording) "Stop & Save Recording ($timeLabel)" else "Start Audio Record",
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }

            // 4. Saved Recordings List
            item {
                Text(
                    text = "Saved Audio Recordings (${recordings.size})",
                    color = remoteColors.textPrimary,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                )
            }

            if (recordings.isEmpty()) {
                item {
                    GlassNavyCard {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(Icons.Filled.AudioFile, null, tint = remoteColors.cyanGlow, modifier = Modifier.size(28.dp))
                            Text(
                                text = "No audio recordings yet. Tap Start Audio Record above to capture live remote or local audio.",
                                color = remoteColors.textMuted,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            } else {
                items(recordings, key = { it.filePath }) { rec ->
                    val isPlaying = playingAudioPath == rec.filePath
                    val secs = (rec.durationMs / 1000L).coerceAtLeast(0L)
                    val durLabel = String.format(Locale.US, "%02d:%02d", secs / 60, secs % 60)
                    GlassNavyCard(cornerRadius = 14.dp) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(Icons.Filled.AudioFile, null, tint = remoteColors.purpleAccent)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = rec.name,
                                    color = remoteColors.textPrimary,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "$durLabel · ${rec.sizeBytes / 1024} KB",
                                    color = remoteColors.textMuted,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                )
                            }
                            IconButton(onClick = { onTogglePlayRecording(rec.filePath) }) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                                    contentDescription = if (isPlaying) "Stop playback" else "Play recording",
                                    tint = if (isPlaying) LocalStatusColors.current.danger else remoteColors.onlineGreen,
                                )
                            }
                            if (isRemoteConnected) {
                                IconButton(onClick = { onSendRecordingToRemote(rec) }) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Send,
                                        contentDescription = "Send recording to $targetName",
                                        tint = remoteColors.cyanGlow,
                                    )
                                }
                            }
                            IconButton(onClick = { onDeleteRecording(rec.filePath) }) {
                                Icon(
                                    imageVector = Icons.Filled.DeleteOutline,
                                    contentDescription = "Delete recording",
                                    tint = remoteColors.textMuted,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

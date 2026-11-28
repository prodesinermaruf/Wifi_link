package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.Settings
import android.util.Base64
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.NoteAdd
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
import com.example.core.model.TouchControlMode
import com.example.core.model.TrustDuration
import com.example.ui.components.DetectedAppPanel
import com.example.ui.components.GlassNavyCard
import com.example.ui.components.StatusBadge
import com.example.ui.components.platformIcon
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalStatusColors
import com.example.ui.theme.RemoteCyanGlow
import com.example.ui.theme.RemoteElectricBlue
import com.example.ui.theme.RemoteGlassStroke
import com.example.ui.theme.RemoteNavyCard
import com.example.ui.theme.RemoteNavyDeep
import com.example.ui.theme.RemoteNavyMid
import com.example.ui.theme.RemoteOnlineGreen
import com.example.ui.theme.RemoteOnlineGreenContainer
import com.example.ui.theme.RemotePurpleAccent
import com.example.ui.theme.RemoteTextMuted
import com.example.ui.theme.RemoteTextPrimary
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
    BackHandler { onBack() }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(RemoteNavyDeep, RemoteNavyMid, RemoteNavyDeep))),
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
                    tint = RemoteTextPrimary,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = RemoteTextPrimary,
                    modifier = Modifier.testTag(titleTestTag),
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = RemoteTextMuted,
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

@OptIn(ExperimentalLayoutApi::class)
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
    onRefreshLocal: (String) -> Unit,
    onRefreshRemote: (String) -> Unit,
    onOpenEntry: (isRemoteTab: Boolean, RemoteFileEntry) -> Unit,
    onCreateFolder: (isRemoteTab: Boolean, String, String) -> Unit,
    onCreateNote: (isRemoteTab: Boolean, String, String, String) -> Unit,
    onDeleteEntry: (isRemoteTab: Boolean, String) -> Unit,
    onUploadLocalEntry: (RemoteFileEntry, String) -> Unit,
    onUploadPickedUri: (Uri, String) -> Unit,
    onDownloadRemoteEntry: (RemoteFileEntry) -> Unit,
    onDismissPreview: () -> Unit,
    onDismissTransferState: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var activeFileTab by rememberSaveable(isRemoteConnected) {
        mutableIntStateOf(if (isRemoteConnected) 0 else 1)
    }
    val isRemoteTab = activeFileTab == 0
    val currentList = if (isRemoteTab) remoteFileList else localFileList
    val activePreview = if (isRemoteTab) remotePreview else localPreview

    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var showCreateNoteDialog by remember { mutableStateOf(false) }
    var folderNameDraft by remember { mutableStateOf("") }
    var noteTitleDraft by remember { mutableStateOf("") }
    var noteBodyDraft by remember { mutableStateOf("") }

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
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            onUploadPickedUri(uri, remoteFileList.relativePath)
        }
    }

    LaunchedEffect(isRemoteConnected, activeFileTab) {
        onRefreshLocal(localFileList.relativePath)
        if (isRemoteConnected) {
            onRefreshRemote(remoteFileList.relativePath)
        }
    }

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
            containerColor = Color(0xFF0C1830),
            title = { Text(activePreview.fileName, color = RemoteTextPrimary) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "${activePreview.sizeBytes} bytes · /${activePreview.relativePath}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = RemoteCyanGlow,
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
                            color = RemoteTextPrimary,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = onDismissPreview) {
                    Text("Close", color = RemoteCyanGlow)
                }
            },
            dismissButton = {
                if (isRemoteTab && isRemoteConnected && activePreview.error == null) {
                    TextButton(
                        onClick = {
                            onDownloadRemoteEntry(
                                RemoteFileEntry(
                                    name = activePreview.fileName,
                                    relativePath = activePreview.relativePath,
                                    isDirectory = false,
                                    sizeBytes = activePreview.sizeBytes,
                                    lastModifiedMs = System.currentTimeMillis(),
                                    mimeType = activePreview.mimeType,
                                ),
                            )
                            onDismissPreview()
                        },
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = null, tint = RemoteOnlineGreen, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Download", color = RemoteOnlineGreen)
                    }
                }
            },
        )
    }

    if (showCreateFolderDialog) {
        AlertDialog(
            onDismissRequest = { showCreateFolderDialog = false },
            containerColor = Color(0xFF0C1830),
            title = { Text("New Folder", color = RemoteTextPrimary) },
            text = {
                OutlinedTextField(
                    value = folderNameDraft,
                    onValueChange = { folderNameDraft = it },
                    label = { Text("Folder name") },
                    singleLine = true,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onCreateFolder(isRemoteTab, currentList.relativePath, folderNameDraft)
                        folderNameDraft = ""
                        showCreateFolderDialog = false
                    },
                    enabled = folderNameDraft.isNotBlank(),
                ) {
                    Text("Create")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateFolderDialog = false }) { Text("Cancel") }
            },
        )
    }

    if (showCreateNoteDialog) {
        AlertDialog(
            onDismissRequest = { showCreateNoteDialog = false },
            containerColor = Color(0xFF0C1830),
            title = { Text("New Text Note", color = RemoteTextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = noteTitleDraft,
                        onValueChange = { noteTitleDraft = it },
                        label = { Text("File name (e.g. notes.txt)") },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = noteBodyDraft,
                        onValueChange = { noteBodyDraft = it },
                        label = { Text("Text content") },
                        minLines = 3,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onCreateNote(isRemoteTab, currentList.relativePath, noteTitleDraft, noteBodyDraft)
                        noteTitleDraft = ""
                        noteBodyDraft = ""
                        showCreateNoteDialog = false
                    },
                    enabled = noteTitleDraft.isNotBlank(),
                ) {
                    Text("Save File")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateNoteDialog = false }) { Text("Cancel") }
            },
        )
    }

    ActionSubScreenScaffold(
        title = "File Manager",
        subtitle = if (isRemoteTab) {
            if (isRemoteConnected) "Connected Device: $targetName" else "Connect a device to browse & transfer"
        } else {
            "This Device: $localDeviceName"
        },
        titleTestTag = "file_manager_title",
        onBack = onBack,
        trailingAction = {
            IconButton(
                onClick = {
                    if (isRemoteTab) onRefreshRemote(remoteFileList.relativePath)
                    else onRefreshLocal(localFileList.relativePath)
                },
            ) {
                Icon(Icons.Filled.Refresh, contentDescription = "Refresh files", tint = RemoteCyanGlow)
            }
        },
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Segmented Connected Device vs This Device Switcher
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Surface(
                        onClick = { activeFileTab = 0 },
                        shape = CircleShape,
                        color = if (isRemoteTab) RemoteCyanGlow else RemoteNavyCard,
                        border = BorderStroke(1.dp, if (isRemoteTab) RemoteCyanGlow else RemoteGlassStroke),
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
                                tint = if (isRemoteTab) Color(0xFF031422) else RemoteCyanGlow,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Connected Device",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = if (isRemoteTab) Color(0xFF031422) else RemoteTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    Surface(
                        onClick = { activeFileTab = 1 },
                        shape = CircleShape,
                        color = if (!isRemoteTab) RemoteCyanGlow else RemoteNavyCard,
                        border = BorderStroke(1.dp, if (!isRemoteTab) RemoteCyanGlow else RemoteGlassStroke),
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
                                tint = if (!isRemoteTab) Color(0xFF031422) else RemoteCyanGlow,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "This Device",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = if (!isRemoteTab) Color(0xFF031422) else RemoteTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // Live File Transfer Progress Banner
            if (fileTransferState != null) {
                item {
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
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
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
                                    color = if (fileTransferState.errorMessage != null) statusColors.danger else RemoteTextPrimary,
                                    style = MaterialTheme.typography.titleSmall,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(onClick = onDismissTransferState) {
                                    Icon(Icons.Filled.Close, contentDescription = "Dismiss transfer status", tint = RemoteTextMuted)
                                }
                            }
                            if (!fileTransferState.isComplete) {
                                if (fileTransferState.totalBytes > 0L) {
                                    LinearProgressIndicator(
                                        progress = { progressFraction },
                                        modifier = Modifier.fillMaxWidth(),
                                        color = RemoteCyanGlow,
                                    )
                                } else {
                                    LinearProgressIndicator(
                                        modifier = Modifier.fillMaxWidth(),
                                        color = RemoteCyanGlow,
                                    )
                                }
                            }
                            Text(
                                text = fileTransferState.errorMessage
                                    ?: fileTransferState.savedLocation?.let { "Saved to $it (${fileTransferState.bytesTransferred} bytes)" }
                                    ?: "${fileTransferState.bytesTransferred} / ${fileTransferState.totalBytes.coerceAtLeast(fileTransferState.bytesTransferred)} bytes",
                                color = if (fileTransferState.errorMessage != null) statusColors.danger else RemoteCyanGlow,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                            )
                        }
                    }
                }
            }

            // Storage Path, Internal Storage SAF Picker & Quick Actions Card
            item {
                GlassNavyCard {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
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
                                    color = RemoteTextPrimary,
                                )
                                Text(
                                    text = "/${currentList.relativePath}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = RemoteCyanGlow,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            StatusBadge(
                                text = if (currentList.isInternalStorage) "Internal Storage" else "Shared Space",
                                textColor = RemoteOnlineGreen,
                                containerColor = RemoteOnlineGreenContainer,
                            )
                        }

                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (!isRemoteTab) {
                                OutlinedButton(
                                    onClick = { folderPickerLauncher.launch(null) },
                                    border = BorderStroke(1.dp, RemoteCyanGlow.copy(alpha = 0.7f)),
                                    modifier = Modifier.testTag("choose_internal_storage_button"),
                                ) {
                                    Icon(Icons.Filled.FolderOpen, null, tint = RemoteCyanGlow, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Choose Folder", color = RemoteTextPrimary)
                                }
                                if (localStorageTreeUri != null) {
                                    OutlinedButton(
                                        onClick = { onSetLocalStorageTreeUri(null) },
                                        border = BorderStroke(1.dp, RemoteGlassStroke),
                                    ) {
                                        Text("Use Shared", color = RemoteTextMuted)
                                    }
                                }
                            }

                            OutlinedButton(
                                onClick = { pickAndSendLauncher.launch(arrayOf("*/*")) },
                                enabled = isRemoteConnected,
                                border = BorderStroke(
                                    1.dp,
                                    if (isRemoteConnected) RemoteOnlineGreen.copy(alpha = 0.7f) else RemoteGlassStroke,
                                ),
                                modifier = Modifier.testTag("pick_and_send_file_button"),
                            ) {
                                Icon(
                                    Icons.Filled.Upload,
                                    null,
                                    tint = if (isRemoteConnected) RemoteOnlineGreen else RemoteTextMuted,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Send File", color = if (isRemoteConnected) RemoteTextPrimary else RemoteTextMuted)
                            }

                            if (currentList.relativePath.isNotEmpty()) {
                                val parent = currentList.relativePath.substringBeforeLast('/', missingDelimiterValue = "")
                                OutlinedButton(
                                    onClick = {
                                        if (isRemoteTab) onRefreshRemote(parent) else onRefreshLocal(parent)
                                    },
                                    border = BorderStroke(1.dp, RemoteGlassStroke),
                                ) {
                                    Text("Up", color = RemoteTextPrimary)
                                }
                            }

                            OutlinedButton(
                                onClick = { showCreateFolderDialog = true },
                                enabled = !isRemoteTab || isRemoteConnected,
                                border = BorderStroke(1.dp, RemoteGlassStroke),
                                modifier = Modifier.testTag("new_folder_button"),
                            ) {
                                Icon(Icons.Filled.CreateNewFolder, null, tint = RemoteCyanGlow, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Folder", color = RemoteTextPrimary)
                            }

                            OutlinedButton(
                                onClick = { showCreateNoteDialog = true },
                                enabled = !isRemoteTab || isRemoteConnected,
                                border = BorderStroke(1.dp, RemoteGlassStroke),
                                modifier = Modifier.testTag("new_note_button"),
                            ) {
                                Icon(Icons.Filled.NoteAdd, null, tint = RemotePurpleAccent, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Note", color = RemoteTextPrimary)
                            }
                        }
                    }
                }
            }

            if (currentList.error != null) {
                item {
                    Text(
                        text = currentList.error,
                        color = LocalStatusColors.current.warning,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            if (isRemoteTab && !isRemoteConnected) {
                item {
                    GlassNavyCard {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(Icons.Filled.Devices, null, tint = RemoteCyanGlow, modifier = Modifier.size(36.dp))
                            Text(
                                text = "No Connected Device Yet",
                                color = RemoteTextPrimary,
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                text = "Connect to another device on the same Wi-Fi or hotspot to view its storage, download files, or send files over encrypted LAN.",
                                color = RemoteTextMuted,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            OutlinedButton(
                                onClick = { activeFileTab = 1 },
                                border = BorderStroke(1.dp, RemoteCyanGlow),
                            ) {
                                Text("Browse This Device Instead", color = RemoteCyanGlow)
                            }
                        }
                    }
                }
            } else if (currentList.entries.isEmpty()) {
                item {
                    GlassNavyCard {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Filled.Folder, null, tint = RemoteCyanGlow, modifier = Modifier.size(36.dp))
                            Text("Folder Is Empty", color = RemoteTextPrimary, style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = if (isRemoteTab) {
                                    "Create a folder or tap Send File to transfer files into $targetName."
                                } else {
                                    "Tap Choose Folder to open Internal Storage (Downloads, Documents, Pictures) or create shared files here."
                                },
                                color = RemoteTextMuted,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            } else {
                items(currentList.entries, key = { "${activeFileTab}_${it.relativePath}" }) { entry ->
                    val isImg = entry.mimeType?.startsWith("image/") == true ||
                        entry.name.substringAfterLast('.', "").lowercase() in setOf("jpg", "jpeg", "png", "webp", "gif")
                    GlassNavyCard(cornerRadius = 14.dp) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenEntry(isRemoteTab, entry) }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = when {
                                    entry.isDirectory -> Icons.Filled.Folder
                                    isImg -> Icons.Filled.Image
                                    else -> Icons.Filled.Description
                                },
                                contentDescription = null,
                                tint = when {
                                    entry.isDirectory -> RemoteCyanGlow
                                    isImg -> RemotePurpleAccent
                                    else -> RemoteElectricBlue
                                },
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.name,
                                    color = RemoteTextPrimary,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = if (entry.isDirectory) "Folder" else "${entry.sizeBytes} bytes",
                                    color = RemoteTextMuted,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                )
                            }
                            if (!entry.isDirectory) {
                                if (isRemoteTab) {
                                    IconButton(
                                        onClick = { onDownloadRemoteEntry(entry) },
                                        modifier = Modifier.testTag("download_file_${entry.name}"),
                                    ) {
                                        Icon(
                                            Icons.Filled.Download,
                                            contentDescription = "Download ${entry.name}",
                                            tint = RemoteOnlineGreen,
                                        )
                                    }
                                } else {
                                    IconButton(
                                        onClick = { onUploadLocalEntry(entry, remoteFileList.relativePath) },
                                        enabled = isRemoteConnected,
                                        modifier = Modifier.testTag("send_file_${entry.name}"),
                                    ) {
                                        Icon(
                                            Icons.AutoMirrored.Filled.Send,
                                            contentDescription = "Send ${entry.name} to connected device",
                                            tint = if (isRemoteConnected) RemoteCyanGlow else RemoteTextMuted,
                                        )
                                    }
                                }
                            }
                            IconButton(onClick = { onDeleteEntry(isRemoteTab, entry.relativePath) }) {
                                Icon(
                                    Icons.Filled.DeleteOutline,
                                    contentDescription = "Delete ${entry.name}",
                                    tint = RemoteTextMuted,
                                )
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
                Icon(Icons.Filled.Refresh, contentDescription = "Refresh apps", tint = RemoteCyanGlow)
            }
        },
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                DetectedAppPanel(
                    deviceName = targetName,
                    activeApp = activeApp,
                    onOpenRemoteScreen = onOpenViewer,
                )
            }

            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Filter installed apps by name or package…") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (filtered.isEmpty()) {
                item {
                    GlassNavyCard {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Filled.Apps, null, tint = RemoteCyanGlow, modifier = Modifier.size(32.dp))
                            Text("No Matching Apps Found", color = RemoteTextPrimary, style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "Android exposes launcher-category applications declared in manifest queries.",
                                color = RemoteTextMuted,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            } else {
                items(filtered.take(60), key = { it.packageName }) { app ->
                    GlassNavyCard(cornerRadius = 14.dp) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Apps,
                                contentDescription = null,
                                tint = if (app.isSystemApp) RemoteElectricBlue else RemoteCyanGlow,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = app.appName,
                                    color = RemoteTextPrimary,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = app.packageName,
                                    color = RemoteTextMuted,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (app.dailyMinutesUsed > 0) {
                                StatusBadge(
                                    text = "${app.dailyMinutesUsed}m",
                                    textColor = RemoteCyanGlow,
                                    containerColor = RemoteCyanGlow.copy(alpha = 0.14f),
                                )
                            }
                            OutlinedButton(
                                onClick = { onLaunchApp(app.packageName) },
                                border = BorderStroke(1.dp, RemoteCyanGlow.copy(alpha = 0.6f)),
                            ) {
                                Icon(Icons.AutoMirrored.Filled.OpenInNew, null, tint = RemoteCyanGlow, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Open", color = RemoteTextPrimary)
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
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                GlassNavyCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Filled.AccessTime, null, tint = RemoteOnlineGreen)
                            Text(
                                text = "Infinite Access Active",
                                color = RemoteTextPrimary,
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                        Text(
                            text = "All remote functions, screen viewing, file browsing, and app controls operate with unlimited time—no daily budgets, countdown timers, or downtime lockouts.",
                            color = RemoteTextMuted,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        StatusBadge(
                            text = "Unlimited · No Time Limits",
                            textColor = RemoteOnlineGreen,
                            containerColor = RemoteOnlineGreenContainer,
                            icon = Icons.Filled.CheckCircle,
                        )
                        Text(
                            text = if (hasUsageAccess) "Measured Screen Activity Today: ${totalMinutesToday}m" else "Usage Stats Optional Access",
                            color = RemoteTextPrimary,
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
                                border = BorderStroke(1.dp, RemoteCyanGlow),
                            ) {
                                Text("Optional: View Usage Stats in Settings", color = RemoteCyanGlow)
                            }
                        }
                    }
                }
            }

            if (apps.isNotEmpty()) {
                item {
                    Text(
                        text = "App Activity Overview (${apps.size} apps · Unrestricted)",
                        color = RemoteTextPrimary,
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
                items(apps.take(30), key = { it.packageName }) { app ->
                    GlassNavyCard(cornerRadius = 14.dp) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(Icons.Filled.Apps, null, tint = RemoteCyanGlow, modifier = Modifier.size(20.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(app.appName, color = RemoteTextPrimary, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = if (app.dailyMinutesUsed > 0) "Used today: ${app.dailyMinutesUsed} min" else app.packageName,
                                    color = RemoteTextMuted,
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                            StatusBadge(
                                text = "Unlimited",
                                textColor = RemoteOnlineGreen,
                                containerColor = RemoteOnlineGreenContainer,
                            )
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
    onBack: () -> Unit,
) {
    val statusColors = LocalStatusColors.current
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
                .widthIn(max = 760.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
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
                                color = RemoteTextPrimary,
                                style = MaterialTheme.typography.titleMedium,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(onClick = { onSendSystemAction(SystemActionType.HOME) }) {
                                    Icon(Icons.Filled.Home, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Home", color = RemoteTextPrimary)
                                }
                                OutlinedButton(onClick = { onSendSystemAction(SystemActionType.NOTIFICATIONS) }) {
                                    Icon(Icons.Filled.Notifications, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Notifications", color = RemoteTextPrimary)
                                }
                                OutlinedButton(
                                    onClick = { onSendSystemAction(SystemActionType.WAKE_SCREEN) },
                                    modifier = Modifier.testTag("device_settings_screen_on_button"),
                                ) {
                                    Icon(Icons.Filled.WbSunny, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Screen On", color = RemoteTextPrimary)
                                }
                                OutlinedButton(onClick = { onSendSystemAction(SystemActionType.LOCK_SCREEN) }) {
                                    Icon(Icons.Filled.Lock, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Lock Screen", color = RemoteTextPrimary)
                                }
                                OutlinedButton(onClick = { onSendSystemAction(SystemActionType.POWER_DIALOG) }) {
                                    Icon(Icons.Filled.PowerSettingsNew, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Power Menu", color = RemoteTextPrimary)
                                }
                                OutlinedButton(onClick = { onSendSystemAction(SystemActionType.VOLUME_UP) }) {
                                    Icon(Icons.AutoMirrored.Filled.VolumeUp, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Vol +", color = RemoteTextPrimary)
                                }
                                OutlinedButton(
                                    onClick = { onSendSystemAction(SystemActionType.VOLUME_MUTE) },
                                    modifier = Modifier.testTag("device_settings_mute_button"),
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.VolumeOff, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Mute", color = RemoteTextPrimary)
                                }
                                OutlinedButton(onClick = { onSendSystemAction(SystemActionType.VOLUME_DOWN) }) {
                                    Icon(Icons.AutoMirrored.Filled.VolumeDown, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Vol -", color = RemoteTextPrimary)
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
                                Text("Auto-Connect Same Wi-Fi & Hotspot", color = RemoteTextPrimary, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "Automatically start Host on Advanced login and connect any WiFiLink device on the same Wi-Fi or mobile hotspot without manual pairing.",
                                    color = RemoteTextMuted,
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
                                Text("Save", color = RemoteCyanGlow)
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Session Access Window", color = RemoteTextMuted, style = MaterialTheme.typography.labelMedium)
                            StatusBadge(
                                text = "Infinite (Until Revoked)",
                                textColor = RemoteOnlineGreen,
                                containerColor = RemoteOnlineGreenContainer,
                            )
                        }

                        Text("Video Quality & Bitrate", color = RemoteTextMuted, style = MaterialTheme.typography.labelMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StreamQualityPreset.entries.forEach { q ->
                                FilterChip(
                                    selected = preferences.streamQualityPreset == q,
                                    onClick = { onSetStreamQuality(q) },
                                    label = { Text(q.label) },
                                )
                            }
                        }

                        Text("Default Touch Mode", color = RemoteTextMuted, style = MaterialTheme.typography.labelMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TouchControlMode.entries.forEach { m ->
                                FilterChip(
                                    selected = preferences.defaultTouchMode == m,
                                    onClick = { onSetDefaultTouchMode(m) },
                                    label = { Text(m.label) },
                                )
                            }
                        }

                        Text(
                            text = "ECDSA P-256 Fingerprint: $localFingerprint",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = RemoteTextMuted,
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
                                Icon(Icons.Filled.History, null, tint = RemoteCyanGlow)
                                Text("Connection History (${connectionHistory.size})", color = RemoteTextPrimary, style = MaterialTheme.typography.titleMedium)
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
                                color = RemoteTextMuted,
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
                                    Icon(platformIcon(plat), null, tint = RemoteElectricBlue, modifier = Modifier.size(18.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(event.peerName, color = RemoteTextPrimary, style = MaterialTheme.typography.labelLarge)
                                        Text(
                                            text = "${event.sessionRole} · ${event.host}:${event.port} · ${fmt.format(Date(event.startedAtMs))}",
                                            color = RemoteTextMuted,
                                            style = MaterialTheme.typography.labelSmall,
                                        )
                                    }
                                    Text(event.outcome, color = RemoteTextMuted, style = MaterialTheme.typography.labelSmall)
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
                        Icon(Icons.Filled.Shield, null, tint = RemoteCyanGlow)
                        Text(
                            text = "Android Security Compliance: MediaProjection requires active Host consent per capture session. Cross-app remote touch requires explicit Accessibility service activation on the target device.",
                            style = MaterialTheme.typography.bodySmall,
                            color = RemoteTextMuted,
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
                Icon(Icons.Filled.Refresh, contentDescription = "Refresh recordings", tint = RemoteCyanGlow)
            }
        },
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 1. Device Audio Volume & Mute Control Card
            item {
                GlassNavyCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.AutoMirrored.Filled.VolumeUp, null, tint = RemoteCyanGlow)
                            Text(
                                text = "Device Audio Controls",
                                color = RemoteTextPrimary,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            )
                        }
                        Text(
                            text = if (isRemoteConnected) {
                                "Adjust media sound or toggle mute directly on $targetName."
                            } else {
                                "Connect to a device to adjust its media volume and mute state."
                            },
                            color = RemoteTextMuted,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = { onSendSystemAction(SystemActionType.VOLUME_DOWN) },
                                enabled = isRemoteConnected,
                                border = BorderStroke(1.dp, RemoteGlassStroke),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("audio_ctrl_vol_down"),
                            ) {
                                Icon(Icons.AutoMirrored.Filled.VolumeDown, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Vol -", color = RemoteTextPrimary)
                            }
                            OutlinedButton(
                                onClick = { onSendSystemAction(SystemActionType.VOLUME_MUTE) },
                                enabled = isRemoteConnected,
                                border = BorderStroke(1.dp, RemoteCyanGlow.copy(alpha = 0.7f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("audio_ctrl_mute"),
                            ) {
                                Icon(Icons.AutoMirrored.Filled.VolumeOff, null, tint = RemoteCyanGlow, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Mute", color = RemoteTextPrimary)
                            }
                            OutlinedButton(
                                onClick = { onSendSystemAction(SystemActionType.VOLUME_UP) },
                                enabled = isRemoteConnected,
                                border = BorderStroke(1.dp, RemoteGlassStroke),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("audio_ctrl_vol_up"),
                            ) {
                                Icon(Icons.AutoMirrored.Filled.VolumeUp, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Vol +", color = RemoteTextPrimary)
                            }
                        }
                    }
                }
            }

            // 2. Real-Time Audio Listen & Source Card
            item {
                GlassNavyCard(
                    borderBrush = Brush.linearGradient(
                        listOf(RemoteCyanGlow.copy(alpha = 0.65f), RemotePurpleAccent.copy(alpha = 0.55f)),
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
                                Icon(Icons.Filled.GraphicEq, null, tint = RemoteCyanGlow)
                                Text(
                                    text = "Real-Time Audio Stream",
                                    color = RemoteTextPrimary,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                )
                            }
                            StatusBadge(
                                text = when {
                                    audioState.hostStreaming -> "LIVE"
                                    audioState.isListening -> "REQUESTED"
                                    else -> "IDLE"
                                },
                                textColor = if (audioState.hostStreaming) RemoteOnlineGreen else RemoteCyanGlow,
                                containerColor = if (audioState.hostStreaming) RemoteOnlineGreenContainer else RemoteCyanGlow.copy(alpha = 0.14f),
                            )
                        }

                        Text("Audio Source on Connected Device", color = RemoteTextMuted, style = MaterialTheme.typography.labelMedium)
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
                                Text("Live Level Meter", color = RemoteTextMuted, style = MaterialTheme.typography.labelSmall)
                                Text(
                                    text = "${(animatedLevel * 100).toInt()}%",
                                    color = RemoteCyanGlow,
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
                                color = if (audioState.isRecording) Color(0xFFFB7185) else RemoteCyanGlow,
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("Mute Playback on This Device", color = RemoteTextPrimary, style = MaterialTheme.typography.bodyMedium)
                            Switch(
                                checked = audioState.isControllerMuted,
                                onCheckedChange = onToggleMuted,
                                modifier = Modifier.testTag("mute_audio_playback_switch"),
                            )
                        }

                        if (!audioState.statusMessage.isNullOrBlank()) {
                            Text(
                                text = audioState.statusMessage,
                                color = RemoteCyanGlow,
                                style = MaterialTheme.typography.bodySmall,
                            )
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
                            if (audioState.isRecording) Color(0xFFFB7185) else RemotePurpleAccent.copy(alpha = 0.6f),
                            RemoteElectricBlue.copy(alpha = 0.5f),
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
                                    tint = if (audioState.isRecording) Color(0xFFFB7185) else RemotePurpleAccent,
                                )
                                Text(
                                    text = "Audio Record (.WAV)",
                                    color = RemoteTextPrimary,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                )
                            }
                            if (audioState.isRecording) {
                                StatusBadge(
                                    text = "REC $timeLabel",
                                    textColor = Color(0xFFFB7185),
                                    containerColor = Color(0x33FB7185),
                                )
                            }
                        }

                        Text(
                            text = if (isRemoteConnected) {
                                "Record live real-time audio from $targetName into WiFiLink Shared / Recordings."
                            } else {
                                "Capture a quick local WAV audio note using this device's microphone or connect to record remote audio."
                            },
                            color = RemoteTextMuted,
                            style = MaterialTheme.typography.bodySmall,
                        )

                        if (audioState.isRecording) {
                            Text(
                                text = "${audioState.recordingFileName ?: "Recording.wav"} · ${audioState.recordingBytes / 1024} KB",
                                color = Color(0xFFFB7185),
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
                                tint = if (audioState.isRecording) Color.White else Color(0xFFFB7185),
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
                    color = RemoteTextPrimary,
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
                            Icon(Icons.Filled.AudioFile, null, tint = RemoteCyanGlow, modifier = Modifier.size(28.dp))
                            Text(
                                text = "No audio recordings yet. Tap Start Audio Record above to capture live remote or local audio.",
                                color = RemoteTextMuted,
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
                            Icon(Icons.Filled.AudioFile, null, tint = RemotePurpleAccent)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = rec.name,
                                    color = RemoteTextPrimary,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "$durLabel · ${rec.sizeBytes / 1024} KB",
                                    color = RemoteTextMuted,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                )
                            }
                            IconButton(onClick = { onTogglePlayRecording(rec.filePath) }) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                                    contentDescription = if (isPlaying) "Stop playback" else "Play recording",
                                    tint = if (isPlaying) Color(0xFFFB7185) else RemoteOnlineGreen,
                                )
                            }
                            if (isRemoteConnected) {
                                IconButton(onClick = { onSendRecordingToRemote(rec) }) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Send,
                                        contentDescription = "Send recording to $targetName",
                                        tint = RemoteCyanGlow,
                                    )
                                }
                            }
                            IconButton(onClick = { onDeleteRecording(rec.filePath) }) {
                                Icon(
                                    imageVector = Icons.Filled.DeleteOutline,
                                    contentDescription = "Delete recording",
                                    tint = RemoteTextMuted,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

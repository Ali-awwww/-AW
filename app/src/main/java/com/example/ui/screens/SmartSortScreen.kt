package com.example.ui.screens

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.media.AI_UNASSIGNED_FOLDER_NAME
import com.example.media.AiPersonFolder
import com.example.media.CreatedSmartPlaylistRecord
import com.example.media.MediaItemData
import com.example.media.MediaPlayerViewModel
import com.example.media.Playlist
import com.example.media.SmartAudioTaskState
import com.example.media.SmartSortSection
import com.example.media.SmartSortViewModel
import com.example.media.SmartVideoTaskState
import com.example.media.formatCountWithDurationSuffix
import com.example.ui.components.MediaArtworkThumb
import com.example.ui.components.MediaTimeFormatter
import com.example.ui.components.SectionContainer
import com.example.ui.components.SectionRowDivider

private val VIDEO_SORT_SUGGESTIONS = listOf(
    "قسّم الفيديوهات حسب الموضوع",
    "اجمع المحاضرات والدروس في قائمة واحدة",
    "مقاطع قصيرة أقل من 5 دقائق",
    "رتّب الفيديوهات حسب القناة",
    "اعزل المقاطع التعليمية والتقنية"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmartSortScreen(
    mediaViewModel: MediaPlayerViewModel,
    smartSortViewModel: SmartSortViewModel,
    onOpenSettings: () -> Unit,
    headerNotice: (@Composable () -> Unit)? = null
) {
    val context = LocalContext.current
    val allAudios by mediaViewModel.allAudios.collectAsState()
    val allVideos by mediaViewModel.allVideos.collectAsState()
    val playlists by mediaViewModel.playlists.collectAsState()

    val selectedSection by smartSortViewModel.selectedSection.collectAsState()
    val includeAudioSamples by smartSortViewModel.includeAudioSamples.collectAsState()
    val folders by smartSortViewModel.folders.collectAsState()
    val videoHistory by smartSortViewModel.videoHistory.collectAsState()
    val audioState by smartSortViewModel.audioState.collectAsState()
    val videoState by smartSortViewModel.videoState.collectAsState()

    val audioById = remember(allAudios) { allAudios.associateBy { it.id } }
    val playlistById = remember(playlists) { playlists.associateBy { it.id } }

    var previewPlaylist by remember { mutableStateOf<Playlist?>(null) }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = "الفرز الذكي",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            actions = {
                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.testTag("smart_settings_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = "الإعدادات"
                    )
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color.Transparent
            )
        )

        headerNotice?.invoke()

        // Segmented switcher between Audio Person Folders & Video Prompt Playlists
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = selectedSection == SmartSortSection.AUDIO_PEOPLE,
                onClick = { smartSortViewModel.selectSection(SmartSortSection.AUDIO_PEOPLE) },
                label = { Text("فرز الأصوات", maxLines = 1) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.GraphicEq,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer
                ),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("smart_section_audio")
            )
            FilterChip(
                selected = selectedSection == SmartSortSection.VIDEO_REQUEST,
                onClick = { smartSortViewModel.selectSection(SmartSortSection.VIDEO_REQUEST) },
                label = { Text("فرز الفيديوهات", maxLines = 1) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.VideoLibrary,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer
                ),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("smart_section_video")
            )
        }

        if (selectedSection == SmartSortSection.AUDIO_PEOPLE) {
            AudioPeopleSection(
                allAudios = allAudios,
                audioById = audioById,
                folders = folders,
                includeAudioSamples = includeAudioSamples,
                audioState = audioState,
                onToggleSamples = { smartSortViewModel.setIncludeAudioSamples(it) },
                onStartSort = { smartSortViewModel.runAudioAutoSort(allAudios) },
                onCancelSort = { smartSortViewModel.cancelAudioSort() },
                onCreateFolder = { name ->
                    smartSortViewModel.createManualFolder(name)
                    Toast.makeText(context, "تم إنشاء مجلد «$name»", Toast.LENGTH_SHORT).show()
                },
                onRenameFolder = { id, newName -> smartSortViewModel.renameFolder(id, newName) },
                onDeleteFolder = { id -> smartSortViewModel.deleteFolder(id) },
                onClearAll = { smartSortViewModel.clearAllFolders() },
                onMoveAudio = { itemId, targetFolderId ->
                    smartSortViewModel.moveAudioToFolder(itemId, targetFolderId)
                    Toast.makeText(context, "تم نقل المقطع", Toast.LENGTH_SHORT).show()
                },
                onPlayTracks = { tracks, index -> mediaViewModel.playAudioList(tracks, index) },
                onShuffleTracks = { tracks -> mediaViewModel.shufflePlayAudioList(tracks) }
            )
        } else {
            VideoRequestSection(
                allVideos = allVideos,
                playlistById = playlistById,
                videoHistory = videoHistory,
                videoState = videoState,
                onRunRequest = { prompt ->
                    smartSortViewModel.runVideoSortByRequest(
                        userRequest = prompt,
                        allVideos = allVideos,
                        onCreatePlaylists = { plans ->
                            mediaViewModel.createSmartVideoPlaylists(plans)
                        }
                    )
                },
                onPlayPlaylist = { playlistId ->
                    mediaViewModel.playPlaylistFromStart(playlistId)
                },
                onPreviewPlaylist = { playlist -> previewPlaylist = playlist },
                onDeletePlaylist = { playlistId ->
                    mediaViewModel.deletePlaylist(playlistId)
                    smartSortViewModel.removeVideoHistoryRecord(playlistId)
                }
            )
        }
    }

    previewPlaylist?.let { playlist ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { previewPlaylist = null },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = playlist.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        if (playlist.description.isNotBlank()) {
                            Text(
                                text = playlist.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    FilledTonalButton(
                        onClick = {
                            previewPlaylist = null
                            mediaViewModel.playPlaylistFromStart(playlist.id)
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("smart_preview_play_all")
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("تشغيل")
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(playlist.items, key = { it.id }) { video ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    previewPlaylist = null
                                    val idx = playlist.items.indexOfFirst { it.id == video.id }.coerceAtLeast(0)
                                    mediaViewModel.playVideoList(playlist.items, idx)
                                }
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            MediaArtworkThumb(
                                item = video,
                                iconSize = 20.dp,
                                iconTint = MaterialTheme.colorScheme.primary,
                                contentDescription = video.title,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = video.manualTitle ?: video.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = MediaTimeFormatter.formatMs(video.durationMs),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = "تشغيل الفيديو",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AudioPeopleSection(
    allAudios: List<MediaItemData>,
    audioById: Map<String, MediaItemData>,
    folders: List<AiPersonFolder>,
    includeAudioSamples: Boolean,
    audioState: SmartAudioTaskState,
    onToggleSamples: (Boolean) -> Unit,
    onStartSort: () -> Unit,
    onCancelSort: () -> Unit,
    onCreateFolder: (String) -> Unit,
    onRenameFolder: (String, String) -> Unit,
    onDeleteFolder: (String) -> Unit,
    onClearAll: () -> Unit,
    onMoveAudio: (String, String) -> Unit,
    onPlayTracks: (List<MediaItemData>, Int) -> Unit,
    onShuffleTracks: (List<MediaItemData>) -> Unit
) {
    var expandedFolderIds by rememberSaveable { mutableStateOf(listOf<String>()) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<AiPersonFolder?>(null) }
    var moveTarget by remember { mutableStateOf<Pair<MediaItemData, String>?>(null) }
    var showClearConfirm by remember { mutableStateOf(false) }

    val namedFolderCount = folders.count { it.name != AI_UNASSIGNED_FOLDER_NAME }
    val isWorking = audioState is SmartAudioTaskState.Working

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "audio_controls") {
            SectionContainer(
                title = "تنظيم الأصوات تلقائياً",
                countText = "${allAudios.size} مقطع • $namedFolderCount مجلد",
                headerAction = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { showCreateDialog = true },
                            modifier = Modifier.testTag("smart_create_folder_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = "إنشاء مجلد شخص يدوياً"
                            )
                        }
                        if (folders.isNotEmpty() && !isWorking) {
                            IconButton(
                                onClick = { showClearConfirm = true },
                                modifier = Modifier.testTag("smart_clear_folders_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = "مسح المجلدات الذكية"
                                )
                            }
                        }
                    }
                }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "يحلّل Gemini عناوين المقاطع وبياناتها مع عينة صوتية قصيرة، ثم ينشئ مجلدات الأشخاص وينقل الأصوات إليها تلقائياً.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "تضمين عينات صوتية قصيرة",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "أدق في تمييز المتحدث (6 ثوانٍ لكل مقطع محلي)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = includeAudioSamples,
                            onCheckedChange = onToggleSamples,
                            enabled = !isWorking,
                            modifier = Modifier.testTag("smart_audio_sample_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onStartSort,
                            enabled = !isWorking && allAudios.isNotEmpty(),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("smart_run_audio_sort")
                        ) {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(if (folders.isEmpty()) "فرز الأصوات الآن" else "إعادة الفرز الذكي")
                        }

                        if (isWorking) {
                            OutlinedButton(
                                onClick = onCancelSort,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("smart_cancel_audio_sort")
                            ) {
                                Text("إلغاء")
                            }
                        }
                    }

                    when (audioState) {
                        is SmartAudioTaskState.Working -> {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = audioState.stageLabel,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                LinearProgressIndicator(
                                    progress = { audioState.progress },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                )
                            }
                        }
                        is SmartAudioTaskState.Success -> {
                            StatusBanner(
                                text = audioState.message,
                                isError = false
                            )
                        }
                        is SmartAudioTaskState.Error -> {
                            StatusBanner(
                                text = audioState.message,
                                isError = true,
                                retryAction = onStartSort
                            )
                        }
                        SmartAudioTaskState.Idle -> Unit
                    }
                }
            }
        }

        if (folders.isEmpty() && !isWorking) {
            item(key = "audio_empty") {
                SectionContainer(title = null) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Folder,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(36.dp)
                        )
                        Text(
                            text = if (allAudios.isEmpty()) {
                                "لا توجد ملفات صوتية في المكتبة بعد"
                            } else {
                                "لم تُنشأ مجلدات أشخاص ذكية بعد"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (allAudios.isEmpty()) {
                                "حمّل أو امسح ملفاتك الصوتية ثم عد إلى هنا لفرزها تلقائياً."
                            } else {
                                "اضغط «فرز الأصوات الآن» ليُنشئ Gemini مجلدات لكل شخص تلقائياً."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        items(folders, key = { it.id }) { folder ->
            val tracks = remember(folder.itemIds, audioById) {
                folder.itemIds.mapNotNull { audioById[it] }
            }
            val totalDurationMs = remember(tracks) { tracks.sumOf { it.durationMs } }
            val isExpanded = folder.id in expandedFolderIds
            var menuExpanded by remember { mutableStateOf(false) }

            SectionContainer(
                title = null,
                modifier = Modifier.testTag("smart_folder_card_${folder.id}")
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                expandedFolderIds = if (isExpanded) {
                                    expandedFolderIds - folder.id
                                } else {
                                    expandedFolderIds + folder.id
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(
                                    if (folder.name == AI_UNASSIGNED_FOLDER_NAME) {
                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                    } else {
                                        MaterialTheme.colorScheme.primaryContainer
                                    }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (folder.name == AI_UNASSIGNED_FOLDER_NAME) {
                                    Icons.Default.Folder
                                } else {
                                    Icons.Default.Person
                                },
                                contentDescription = null,
                                tint = if (folder.name == AI_UNASSIGNED_FOLDER_NAME) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                },
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = folder.name,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = formatCountWithDurationSuffix(
                                    countText = "${tracks.size} مقطع",
                                    totalMs = totalDurationMs
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = folder.matchSource.arabicLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }

                        if (tracks.isNotEmpty()) {
                            IconButton(onClick = { onPlayTracks(tracks, 0) }) {
                                Icon(
                                    imageVector = Icons.Default.PlayArrow,
                                    contentDescription = "تشغيل المجلد",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                            IconButton(onClick = { onShuffleTracks(tracks) }) {
                                Icon(
                                    imageVector = Icons.Default.Shuffle,
                                    contentDescription = "تشغيل عشوائي للمجلد"
                                )
                            }
                        }

                        Box {
                            IconButton(onClick = { menuExpanded = true }) {
                                Icon(
                                    imageVector = Icons.Default.MoreVert,
                                    contentDescription = "خيارات المجلد"
                                )
                            }
                            DropdownMenu(
                                expanded = menuExpanded,
                                onDismissRequest = { menuExpanded = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("إعادة التسمية") },
                                    leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                                    onClick = {
                                        menuExpanded = false
                                        renameTarget = folder
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("حذف المجلد") },
                                    leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
                                    onClick = {
                                        menuExpanded = false
                                        onDeleteFolder(folder.id)
                                    }
                                )
                            }
                        }

                        Icon(
                            imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = if (isExpanded) "طيّ المجلد" else "توسيع المجلد",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    AnimatedVisibility(visible = isExpanded) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            if (tracks.isEmpty()) {
                                Text(
                                    text = "لا توجد مقاطع في هذا المجلد حالياً.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                                )
                            } else {
                                tracks.forEachIndexed { index, track ->
                                    if (index == 0) {
                                        SectionRowDivider()
                                    }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onPlayTracks(tracks, index) }
                                            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        MediaArtworkThumb(
                                            item = track,
                                            iconSize = 18.dp,
                                            iconTint = MaterialTheme.colorScheme.primary,
                                            contentDescription = track.title,
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                        )
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = track.manualTitle ?: track.title,
                                                style = MaterialTheme.typography.bodyMedium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = MediaTimeFormatter.formatMs(track.durationMs),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        IconButton(
                                            onClick = { moveTarget = track to folder.id }
                                        ) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.DriveFileMove,
                                                contentDescription = "نقل إلى مجلد آخر",
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                    if (index < tracks.lastIndex) {
                                        SectionRowDivider()
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        FolderNameDialog(
            title = "إنشاء مجلد شخص",
            initialName = "",
            confirmLabel = "إنشاء",
            onDismiss = { showCreateDialog = false },
            onConfirm = { name ->
                showCreateDialog = false
                if (name.isNotBlank()) onCreateFolder(name)
            }
        )
    }

    renameTarget?.let { target ->
        FolderNameDialog(
            title = "إعادة تسمية المجلد",
            initialName = target.name,
            confirmLabel = "حفظ",
            onDismiss = { renameTarget = null },
            onConfirm = { newName ->
                renameTarget = null
                if (newName.isNotBlank()) onRenameFolder(target.id, newName)
            }
        )
    }

    moveTarget?.let { (track, currentFolderId) ->
        val destinations = folders.filter { it.id != currentFolderId }
        AlertDialog(
            onDismissRequest = { moveTarget = null },
            title = { Text("نقل «${track.manualTitle ?: track.title}»") },
            text = {
                if (destinations.isEmpty()) {
                    Text("أنشئ مجلداً آخر أولاً لنقل المقطع إليه.")
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        destinations.forEach { dest ->
                            TextButton(
                                onClick = {
                                    moveTarget = null
                                    onMoveAudio(track.id, dest.id)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                            ) {
                                Text(
                                    text = dest.name,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { moveTarget = null }) {
                    Text("إغلاق")
                }
            }
        )
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("مسح المجلدات الذكية") },
            text = { Text("سيتم حذف المجلدات المنشأة بالذكاء الاصطناعي فقط. ملفاتك الصوتية الأصلية لن تُحذف.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearConfirm = false
                        onClearAll()
                    }
                ) {
                    Text("مسح", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("إلغاء")
                }
            }
        )
    }
}

@Composable
private fun VideoRequestSection(
    allVideos: List<MediaItemData>,
    playlistById: Map<String, Playlist>,
    videoHistory: List<CreatedSmartPlaylistRecord>,
    videoState: SmartVideoTaskState,
    onRunRequest: (String) -> Unit,
    onPlayPlaylist: (String) -> Unit,
    onPreviewPlaylist: (Playlist) -> Unit,
    onDeletePlaylist: (String) -> Unit
) {
    var requestText by rememberSaveable { mutableStateOf("") }
    val isWorking = videoState is SmartVideoTaskState.Working

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "video_prompt_box") {
            SectionContainer(
                title = "فرز الفيديوهات بالطلب",
                countText = "${allVideos.size} فيديو"
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = requestText,
                        onValueChange = { requestText = it },
                        label = { Text("اكتب طريقة الفرز المطلوبة") },
                        placeholder = { Text("مثال: أنشئ قائمة لمحاضرات التقنية وأخرى لمقاطع الطبخ") },
                        minLines = 2,
                        maxLines = 4,
                        enabled = !isWorking,
                        trailingIcon = {
                            if (requestText.isNotEmpty() && !isWorking) {
                                IconButton(onClick = { requestText = "" }) {
                                    Icon(Icons.Default.Close, contentDescription = "مسح النص")
                                }
                            }
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("smart_video_prompt_input")
                    )

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(VIDEO_SORT_SUGGESTIONS) { suggestion ->
                            FilterChip(
                                selected = requestText == suggestion,
                                onClick = { requestText = suggestion },
                                enabled = !isWorking,
                                label = { Text(suggestion, maxLines = 1) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }

                    Button(
                        onClick = { onRunRequest(requestText) },
                        enabled = !isWorking && requestText.isNotBlank() && allVideos.isNotEmpty(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("smart_run_video_sort")
                    ) {
                        if (isWorking) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (isWorking) "جارٍ إنشاء قوائم التشغيل…" else "فرز وإنشاء قوائم التشغيل")
                    }

                    when (videoState) {
                        is SmartVideoTaskState.Working -> {
                            Text(
                                text = videoState.stageLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        is SmartVideoTaskState.Success -> {
                            StatusBanner(
                                text = videoState.message,
                                isError = false
                            )
                        }
                        is SmartVideoTaskState.Error -> {
                            StatusBanner(
                                text = videoState.message,
                                isError = true,
                                retryAction = { onRunRequest(requestText) }
                            )
                        }
                        SmartVideoTaskState.Idle -> Unit
                    }
                }
            }
        }

        val activeRecords = videoHistory.filter { it.playlistId in playlistById }
        if (activeRecords.isNotEmpty()) {
            item(key = "video_history_header") {
                SectionContainer(
                    title = "قوائم التشغيل المنشأة بالذكاء",
                    countText = "${activeRecords.size}"
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        activeRecords.forEachIndexed { index, record ->
                            val playlist = playlistById[record.playlistId] ?: return@forEachIndexed
                            if (index > 0) SectionRowDivider()
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onPreviewPlaylist(playlist) }
                                    .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(MaterialTheme.colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.PlaylistPlay,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = playlist.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${playlist.items.size} فيديو • ${record.prompt}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                FilledTonalIconButton(
                                    onClick = { onPlayPlaylist(playlist.id) },
                                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.PlayArrow,
                                        contentDescription = "تشغيل قائمة التشغيل"
                                    )
                                }
                                IconButton(
                                    onClick = { onDeletePlaylist(playlist.id) }
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = "حذف قائمة التشغيل"
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else if (!isWorking) {
            item(key = "video_empty") {
                SectionContainer(title = null) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlaylistPlay,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(36.dp)
                        )
                        Text(
                            text = "لا توجد قوائم منشأة بالطلب بعد",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "اكتب ما تريد فرزه فوق وسيُنشئ Gemini قوائم التشغيل مباشرة في مكتبتك.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusBanner(
    text: String,
    isError: Boolean,
    retryAction: (() -> Unit)? = null
) {
    Surface(
        color = if (isError) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
        },
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(
            width = 1.dp,
            color = if (isError) {
                MaterialTheme.colorScheme.error.copy(alpha = 0.4f)
            } else {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
            }
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = if (isError) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onPrimaryContainer
                },
                modifier = Modifier.weight(1f)
            )
            if (retryAction != null) {
                TextButton(
                    onClick = retryAction,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("إعادة المحاولة")
                }
            }
        }
    }
}

@Composable
private fun FolderNameDialog(
    title: String,
    initialName: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var text by remember { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("اسم الشخص / المجلد") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(text.trim()) },
                enabled = text.isNotBlank()
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("إلغاء")
            }
        }
    )
}

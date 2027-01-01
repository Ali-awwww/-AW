package com.example.ui.screens

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FolderOff
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.QueuePlayNext
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.media.LibrarySort
import com.example.media.MediaItemData
import com.example.media.MediaPlayerViewModel
import com.example.media.MediaType
import com.example.media.PlaybackHistoryEntry
import com.example.media.PlaybackManager
import com.example.media.artworkCacheFileMissing
import com.example.media.canEditLibraryTags
import com.example.media.effectiveLibraryCategory
import com.example.media.formatCountWithDurationSuffix
import com.example.media.hasManualTags
import com.example.media.isDownloadedLibraryItem
import com.example.media.isManualArtworkUri
import com.example.media.queueAddToast
import com.example.media.shareMediaItem
import com.example.ui.components.AddStreamDialog
import com.example.ui.components.BulkSelectionBar
import com.example.ui.components.BulkTagEditDialog
import com.example.ui.components.BulkTagOutcomeBar
import com.example.ui.components.CategorySourceMenu
import com.example.ui.components.ConfirmActionDialog
import com.example.ui.components.EditLibraryTagsDialog
import com.example.ui.components.LibraryEmptyCard
import com.example.ui.components.LibrarySortMenu
import com.example.ui.components.MediaArtworkThumb
import com.example.ui.components.MediaTimeFormatter
import com.example.ui.components.SelectPlaylistDialog
import com.example.ui.components.libraryHeaderCountText
import com.example.ui.theme.MonoTextStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideosScreen(
    viewModel: MediaPlayerViewModel,
    onOpenSettings: () -> Unit = {},
    headerNotice: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val videos by viewModel.filteredVideos.collectAsState()
    val allVideos by viewModel.allVideos.collectAsState()
    val playlists by viewModel.playlists.collectAsState()
    val history by viewModel.playbackHistory.collectAsState()
    val searchQuery by viewModel.videoSearchQuery.collectAsState()
    val selectedCategory by viewModel.selectedVideoCategory.collectAsState()
    val videoSort by viewModel.videoSort.collectAsState()
    val videoSortAscending by viewModel.videoSortAscending.collectAsState()
    val personFolders by viewModel.personFoldersVideo.collectAsState()
    val canUndoPersonDecision by viewModel.canUndoPersonDecision.collectAsState()
    val speakerAlbums by viewModel.speakerAlbumsVideo.collectAsState()
    val personExpansion by viewModel.personFolderExpansion.collectAsState()
    val bulkTagBusy by viewModel.bulkTagBusy.collectAsState()
    val bulkTagOutcome by viewModel.bulkTagOutcome.collectAsState()
    val voiceprintScanState by viewModel.voiceprintScanState.collectAsState()
    val voiceprintEngineAvailable by viewModel.voiceprintEngineAvailable.collectAsState()
    val currentPlayingItem by PlaybackManager.currentMediaItem.collectAsState()
    val isPlaying by PlaybackManager.isPlaying.collectAsState()

    var showPersonFolder by remember { mutableStateOf(false) }
    var searchExpanded by remember { mutableStateOf(searchQuery.isNotBlank()) }
    var showToolsSheet by remember { mutableStateOf(false) }

    BackHandler(enabled = showPersonFolder) {
        showPersonFolder = false
    }

    var bulkSelectionMode by remember { mutableStateOf(false) }
    var bulkSelectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showBulkTagEdit by remember { mutableStateOf(false) }
    var showBulkResetConfirm by remember { mutableStateOf(false) }
    fun exitBulkSelection() {
        bulkSelectionMode = false
        bulkSelectedIds = emptySet()
    }
    BackHandler(enabled = bulkSelectionMode) {
        exitBulkSelection()
    }

    val recentVideos = remember(history) {
        history.filter { it.item.mediaType == MediaType.VIDEO }
    }

    var showAddDialog by remember { mutableStateOf(false) }
    var playlistTargetVideo by remember { mutableStateOf<MediaItemData?>(null) }
    var manualCoverTargetVideo by remember { mutableStateOf<MediaItemData?>(null) }

    val videoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let {
            viewModel.importLocalMedia(it, context, isVideo = true)
        }
    }

    val manualCoverPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        val target = manualCoverTargetVideo
        manualCoverTargetVideo = null
        if (uri != null && target != null) {
            viewModel.setManualArtwork(target, context, uri) { ok ->
                Toast.makeText(
                    context,
                    if (ok) "تم تعيين الغلاف" else "تعذّر تعيين الغلاف",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    val categories = remember(allVideos) {
        listOf("All") + allVideos.map { it.category }.distinct()
    }
    val effectiveCat = effectiveLibraryCategory(selectedCategory, allVideos)
    val hasActiveFilterOrSort = effectiveCat != "All" || videoSort != LibrarySort.DEFAULT
    val listState = rememberLazyListState()

    if (showAddDialog) {
        AddStreamDialog(
            initialMediaType = MediaType.VIDEO,
            onDismiss = { showAddDialog = false },
            onAdd = { title, desc, url, type ->
                viewModel.addCustomMedia(title, desc, url, "", type)
            }
        )
    }

    if (showToolsSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showToolsSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "خيارات الفيديو",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (categories.size > 1) {
                        CategorySourceMenu(
                            categories = categories,
                            selectedCategory = effectiveCat,
                            onCategorySelected = { viewModel.setVideoCategory(it) }
                        )
                    }
                    LibrarySortMenu(
                        currentSort = videoSort,
                        onSortSelected = { viewModel.setVideoSort(it) },
                        options = listOf(
                            LibrarySort.DEFAULT,
                            LibrarySort.TITLE,
                            LibrarySort.DURATION,
                            LibrarySort.NEWEST,
                            LibrarySort.FOLDER
                        ),
                        ascending = videoSortAscending,
                        onDirectionSelected = { viewModel.setVideoSortAscending(it) }
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                SheetActionRow(
                    icon = Icons.Default.Add,
                    label = "إضافة رابط بث",
                    testTag = "add_video_stream_button",
                    onClick = {
                        showToolsSheet = false
                        showAddDialog = true
                    }
                )
                SheetActionRow(
                    icon = Icons.Default.FolderOpen,
                    label = "استيراد فيديو من الهاتف",
                    testTag = "import_local_video_button",
                    onClick = {
                        showToolsSheet = false
                        videoPickerLauncher.launch(arrayOf("video/*"))
                    }
                )
                if (!showPersonFolder && !bulkSelectionMode && videos.isNotEmpty()) {
                    SheetActionRow(
                        icon = Icons.Default.Checklist,
                        label = "تحديد متعدد لتحرير الوسوم",
                        testTag = "videos_bulk_select_button",
                        onClick = {
                            showToolsSheet = false
                            bulkSelectionMode = true
                        }
                    )
                }
            }
        }
    }

    playlistTargetVideo?.let { targetVideo ->
        SelectPlaylistDialog(
            itemTitle = targetVideo.title,
            playlists = playlists,
            onSelectPlaylist = { pl ->
                val added = viewModel.addItemsToPlaylist(pl.id, listOf(targetVideo))
                Toast.makeText(
                    context,
                    if (added > 0) "تمت الإضافة إلى ${pl.name}" else "المقطع موجود أصلاً في ${pl.name}",
                    Toast.LENGTH_SHORT
                ).show()
            },
            onCreatePlaylist = { newName ->
                val created = viewModel.createPlaylist(newName, "قائمة تشغيل مخصصة")
                if (created == null) {
                    false
                } else {
                    viewModel.addItemsToPlaylist(created.id, listOf(targetVideo))
                    Toast.makeText(
                        context,
                        "أُنشئت ${created.name} وأُضيف المقطع إليها",
                        Toast.LENGTH_SHORT
                    ).show()
                    true
                }
            },
            onDismiss = { playlistTargetVideo = null }
        )
    }

    if (showBulkTagEdit) {
        BulkTagEditDialog(
            count = bulkSelectedIds.size,
            mediaType = MediaType.VIDEO,
            onDismiss = { showBulkTagEdit = false },
            onApply = { edit ->
                showBulkTagEdit = false
                if (viewModel.applyBulkLibraryTags(MediaType.VIDEO, bulkSelectedIds, edit)) {
                    exitBulkSelection()
                } else {
                    Toast.makeText(context, "عملية وسوم جارية — انتظر انتهاءها", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }
    if (showBulkResetConfirm) {
        ConfirmActionDialog(
            title = "إعادة للوسوم الأصلية؟",
            text = "سيُمسح التحرير اليدوي من ${bulkSelectedIds.size} فيديو وتعود وسومه الأصلية من المسح/الملف. العناصر بلا تحرير يدوي لا تتغير.",
            confirmLabel = "إعادة ${bulkSelectedIds.size}",
            onConfirm = {
                showBulkResetConfirm = false
                if (viewModel.resetLibraryTagsToOriginal(MediaType.VIDEO, bulkSelectedIds)) {
                    exitBulkSelection()
                }
            },
            onDismiss = { showBulkResetConfirm = false },
            confirmTestTag = "bulk_reset_confirm"
        )
    }

    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color.Transparent,
                titleContentColor = MaterialTheme.colorScheme.onSurface
            ),
            title = {
                Column {
                    Text(
                        text = "التشغيل",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = formatCountWithDurationSuffix(
                            libraryHeaderCountText(
                                shown = (if (showPersonFolder) allVideos else videos).size,
                                total = allVideos.size,
                                unit = "فيديو",
                                filterActive = !showPersonFolder &&
                                    (searchQuery.isNotBlank() || effectiveCat != "All")
                            ),
                            (if (showPersonFolder) allVideos else videos).sumOf { it.durationMs }
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            },
            actions = {
                if (!showPersonFolder) {
                    IconButton(
                        onClick = {
                            if (searchExpanded && searchQuery.isNotBlank()) {
                                viewModel.setVideoSearchQuery("")
                            }
                            searchExpanded = !searchExpanded
                        },
                        modifier = Modifier.testTag("videos_search_toggle")
                    ) {
                        Icon(
                            imageVector = if (searchExpanded) Icons.Default.Close else Icons.Default.Search,
                            contentDescription = if (searchExpanded) "إغلاق البحث" else "بحث",
                            tint = if (searchQuery.isNotBlank()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(
                    onClick = { showToolsSheet = true },
                    modifier = Modifier.testTag("videos_options_sheet_button")
                ) {
                    Box {
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = "تصفية وإجراءات",
                            tint = if (hasActiveFilterOrSort) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (hasActiveFilterOrSort) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary)
                            )
                        }
                    }
                }
                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.testTag("open_settings_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = "الإعدادات",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        )

        headerNotice?.invoke()

        VideosViewChips(
            showPersonFolder = showPersonFolder,
            onSelect = { showPersonFolder = it },
            modifier = Modifier.padding(horizontal = 16.dp)
        )

        AnimatedVisibility(
            visible = !showPersonFolder && (searchExpanded || searchQuery.isNotBlank()),
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { viewModel.setVideoSearchQuery(it) },
                placeholder = {
                    Text(
                        text = "ابحث في الفيديوهات…",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { viewModel.setVideoSearchQuery("") }) {
                            Icon(
                                Icons.Default.Clear,
                                contentDescription = "مسح البحث",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = Color.Transparent,
                    focusedTextColor = MaterialTheme.colorScheme.onSurface,
                    unfocusedTextColor = MaterialTheme.colorScheme.onSurface
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .testTag("search_videos_input")
            )
        }

        bulkTagOutcome?.takeIf { it.mediaType == MediaType.VIDEO }?.let { outcome ->
            BulkTagOutcomeBar(
                outcome = outcome,
                busy = bulkTagBusy,
                onUndo = { viewModel.undoBulkTagEdit() },
                onDismiss = { viewModel.dismissBulkTagOutcome() },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }
        if (bulkSelectionMode && !showPersonFolder) {
            BulkSelectionBar(
                selectedCount = bulkSelectedIds.size,
                busy = bulkTagBusy,
                onSelectAll = { bulkSelectedIds = bulkSelectedIds + videos.map { it.id } },
                onBulkEdit = { showBulkTagEdit = true },
                onResetOriginal = { showBulkResetConfirm = true },
                onCancel = { exitBulkSelection() },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }

        if (showPersonFolder) {
            LaunchedEffect(Unit) {
                viewModel.ensureCoverHashes()
                viewModel.ensureVoiceprintsLoaded()
            }
            PersonFolderScreen(
                mediaType = MediaType.VIDEO,
                expansion = personExpansion[MediaType.VIDEO],
                onExpansionChange = { expansion ->
                    viewModel.updatePersonFolderExpansion(MediaType.VIDEO, expansion)
                },
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 16.dp),
                result = personFolders,
                currentPlayingItem = currentPlayingItem,
                isPlaying = isPlaying,
                onPlayTrack = { track, tracks, index ->
                    viewModel.playPersonFolderTrack(track, tracks, index)
                },
                onShufflePlay = { tracks -> viewModel.shufflePersonFolder(tracks) },
                onToggleFavorite = { viewModel.toggleFavorite(it) },
                onShare = { shareMediaItem(context, it) },
                onAcceptSuggestion = { suggestion ->
                    viewModel.acceptPersonMergeSuggestion(suggestion)
                    Toast.makeText(context, "تم الدمج في \u00ab${suggestion.intoName}\u00bb", Toast.LENGTH_SHORT).show()
                },
                onRejectSuggestion = { suggestion -> viewModel.rejectPersonMergeSuggestion(suggestion) },
                canUndoDecision = canUndoPersonDecision,
                onUndoDecision = { viewModel.undoPersonDecision() },
                onMergeGroup = { group, intoName ->
                    viewModel.mergePersonFolderGroup(group, intoName)
                    Toast.makeText(context, "تم دمج المجلد في \u00ab$intoName\u00bb", Toast.LENGTH_SHORT).show()
                },
                onMoveTrackToPerson = { track, intoName ->
                    viewModel.moveTrackToPerson(track, intoName)
                    Toast.makeText(context, "تم نقل المقطع إلى \u00ab$intoName\u00bb", Toast.LENGTH_SHORT).show()
                },
                speakerAlbums = speakerAlbums,
                scanState = voiceprintScanState,
                engineAvailable = voiceprintEngineAvailable,
                onStartScan = { viewModel.startVoiceprintScan() },
                onStopScan = { viewModel.stopVoiceprintScan() },
                onAcceptAlbumSuggestion = { assignment -> viewModel.acceptSpeakerAlbumSuggestion(assignment) },
                onRejectAlbumSuggestion = { assignment -> viewModel.rejectSpeakerAlbumSuggestion(assignment) },
                onRenameAlbum = { albumId, name -> viewModel.renameSpeakerAlbum(albumId, name) },
                onCreateAlbum = { name, type -> viewModel.createSpeakerAlbum(name, type) },
                onMergeAlbums = { fromId, intoId -> viewModel.mergeSpeakerAlbums(fromId, intoId) },
                onRejectAlbumMergeSuggestion = { firstId, secondId ->
                    viewModel.rejectSpeakerAlbumMergeSuggestion(firstId, secondId)
                },
                onDeleteAlbum = { albumId -> viewModel.deleteSpeakerAlbum(albumId) },
                onMoveTrackToAlbum = { track, toId, fromId ->
                    viewModel.moveTrackToSpeakerAlbum(track, toId, fromId)
                    Toast.makeText(context, "تم النقل — سيتعلّم التطبيق منه", Toast.LENGTH_SHORT).show()
                },
                onRemoveTrackFromAlbum = { track, albumId ->
                    viewModel.removeTrackFromSpeakerAlbum(track, albumId)
                }
            )
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(top = 12.dp, bottom = 136.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                if (recentVideos.isNotEmpty() && searchQuery.isBlank()) {
                    item(key = "recent_videos_strip") {
                        RecentPlaybackStrip(
                            entries = recentVideos,
                            accentColor = MaterialTheme.colorScheme.primary,
                            onResume = { viewModel.resumeFromHistory(it) },
                            onClear = { viewModel.clearHistory(MediaType.VIDEO) },
                            clearTypeLabel = "الفيديوهات",
                            otherTypeLabel = "الصوتيات",
                            widescreen = true
                        )
                    }
                }

                if (videos.isEmpty()) {
                    item(key = "videos_empty_state") {
                        val filteredEmpty = allVideos.isNotEmpty()
                        LibraryEmptyCard(
                            icon = Icons.Default.VideoLibrary,
                            title = if (filteredEmpty) "لا نتائج مطابقة" else "لا توجد فيديوهات بعد",
                            subtitle = if (filteredEmpty) {
                                "بحثك أو الفئة المختارة لا يطابق أي فيديو في مكتبتك"
                            } else {
                                "استورد ملفاتك من الهاتف أو أضف رابط بث من زر الخيارات بالأعلى"
                            },
                            actionLabel = if (filteredEmpty) "مسح البحث والفئة" else "استيراد من الهاتف",
                            onAction = if (filteredEmpty) {
                                {
                                    viewModel.setVideoSearchQuery("")
                                    viewModel.setVideoCategory("All")
                                    searchExpanded = false
                                }
                            } else {
                                { videoPickerLauncher.launch(arrayOf("video/*")) }
                            },
                            actionTestTag = "videos_empty_action",
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                        )
                    }
                } else {
                    items(
                        items = videos,
                        key = { video -> video.id }
                    ) { video ->
                        VideoCardItem(
                            video = video,
                            viewModel = viewModel,
                            onClick = {
                                viewModel.playVideoList(
                                    videos,
                                    videos.indexOfFirst { it.id == video.id }.coerceAtLeast(0)
                                )
                            },
                            onToggleFavorite = { viewModel.toggleFavorite(video) },
                            onPlayNext = {
                                Toast.makeText(
                                    context,
                                    queueAddToast(PlaybackManager.addToQueueNext(video), playNext = true),
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            onAddToQueue = {
                                Toast.makeText(
                                    context,
                                    queueAddToast(PlaybackManager.addToQueueEnd(video), playNext = false),
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            onAddToPlaylist = { playlistTargetVideo = video },
                            onShare = { shareMediaItem(context, video) },
                            onPickManualArtwork = {
                                manualCoverTargetVideo = video
                                manualCoverPickerLauncher.launch("image/*")
                            },
                            onRemoveManualArtwork = {
                                viewModel.removeManualArtwork(video, context) {
                                    Toast.makeText(context, "تمت إزالة الغلاف المخصص", Toast.LENGTH_SHORT).show()
                                }
                            },
                            onExcludeTrack = {
                                viewModel.excludeTrack(video)
                                Toast.makeText(context, "تم الاستبعاد من المكتبة", Toast.LENGTH_SHORT).show()
                            },
                            onExcludeFolder = {
                                val folder = viewModel.resolveFolderRelativePath(context, video)
                                if (folder != null) {
                                    viewModel.excludeFolder(folder, context)
                                    Toast.makeText(context, "تم استبعاد المجلد من المكتبة", Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(context, "تعذّر تحديد مجلد هذا المقطع", Toast.LENGTH_SHORT).show()
                                }
                            },
                            selectionMode = bulkSelectionMode,
                            isBulkSelected = video.id in bulkSelectedIds,
                            onToggleBulkSelect = {
                                bulkSelectedIds = if (video.id in bulkSelectedIds) {
                                    bulkSelectedIds - video.id
                                } else {
                                    bulkSelectedIds + video.id
                                }
                            },
                            onStartBulkSelect = {
                                bulkSelectionMode = true
                                bulkSelectedIds = bulkSelectedIds + video.id
                            },
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        color = Color.Transparent,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

/** شريط تبديل بسيط وهادئ بين قائمة الفيديوهات ومجلد الشخص. */
@Composable
internal fun VideosViewChips(
    showPersonFolder: Boolean,
    onSelect: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            listOf(
                false to "الفيديوهات",
                true to "مجلد الشخص"
            ).forEach { (personFolder, label) ->
                val isSelected = showPersonFolder == personFolder
                Column(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onSelect(personFolder) }
                        .padding(horizontal = 4.dp)
                        .testTag(
                            if (personFolder) "videos_view_person_folder" else "videos_view_list"
                        ),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(vertical = 10.dp)
                    )
                    Box(
                        modifier = Modifier
                            .width(if (isSelected) 36.dp else 0.dp)
                            .height(2.5.dp)
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.primary)
                    )
                }
            }
        }
        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant,
            thickness = 0.75.dp
        )
    }
}

@Composable
fun RecentPlaybackStrip(
    entries: List<PlaybackHistoryEntry>,
    accentColor: Color,
    onResume: (PlaybackHistoryEntry) -> Unit,
    onClear: () -> Unit,
    clearTypeLabel: String,
    otherTypeLabel: String,
    widescreen: Boolean = false
) {
    var showClearConfirm by remember { mutableStateOf(false) }

    if (showClearConfirm) {
        ConfirmActionDialog(
            title = "مسح السجل؟",
            text = "سيُمسح سجل $clearTypeLabel فقط مع نقاط الاستئناف فيه، ولا يمكن التراجع. سجل $otherTypeLabel وقوائم التشغيل لا تُمسّ.",
            confirmLabel = "مسح",
            onConfirm = {
                onClear()
                showClearConfirm = false
            },
            onDismiss = { showClearConfirm = false }
        )
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "متابعة التشغيل",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            IconButton(
                onClick = { showClearConfirm = true },
                modifier = Modifier
                    .size(48.dp)
                    .testTag("recent_clear_history_button")
            ) {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = "مسح السجل",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(horizontal = 16.dp)
        ) {
            items(entries, key = { "${it.item.id}_${it.playedAt}" }) { entry ->
                if (widescreen) {
                    Column(
                        modifier = Modifier
                            .width(176.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onResume(entry) }
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(16f / 9f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            MediaArtworkThumb(
                                item = entry.item,
                                iconSize = 24.dp,
                                iconTint = accentColor.copy(alpha = 0.7f),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            0.5f to Color.Transparent,
                                            1f to Color.Black.copy(alpha = 0.72f)
                                        )
                                    )
                            )
                            Surface(
                                color = Color.Black.copy(alpha = 0.65f),
                                shape = RoundedCornerShape(6.dp),
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(6.dp)
                            ) {
                                Text(
                                    text = MediaTimeFormatter.formatMs(entry.lastPositionMs),
                                    color = Color.White,
                                    style = MonoTextStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Medium),
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = entry.item.title,
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 2.dp)
                        )
                    }
                } else {
                    Surface(
                        onClick = { onResume(entry) },
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.width(184.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                                contentAlignment = Alignment.Center
                            ) {
                                MediaArtworkThumb(
                                    item = entry.item,
                                    iconSize = 20.dp,
                                    iconTint = accentColor,
                                    contentDescription = null,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.item.title,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = MediaTimeFormatter.formatMs(entry.lastPositionMs),
                                    color = accentColor,
                                    style = MonoTextStyle.copy(fontSize = 11.sp),
                                    maxLines = 1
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
fun VideoCardItem(
    video: MediaItemData,
    viewModel: MediaPlayerViewModel,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onShare: () -> Unit,
    onPickManualArtwork: () -> Unit,
    onRemoveManualArtwork: () -> Unit,
    onExcludeTrack: () -> Unit,
    onExcludeFolder: () -> Unit,
    selectionMode: Boolean = false,
    isBulkSelected: Boolean = false,
    onToggleBulkSelect: (() -> Unit)? = null,
    onStartBulkSelect: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var menuExpanded by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showEditTags by remember { mutableStateOf(false) }
    var showResetConfirm by remember { mutableStateOf(false) }
    val context = LocalContext.current

    LaunchedEffect(video.id, video.artworkUri) {
        if (video.mediaType == MediaType.VIDEO &&
            (video.artworkUri.isBlank() || artworkCacheFileMissing(video.artworkUri))
        ) {
            viewModel.ensureVideoThumbnail(video)
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("حذف الملف؟") },
            text = { Text("سيُحذف «${video.title}» من الهاتف نهائياً ويزول من المكتبة.") },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    viewModel.deleteLibraryItem(video) { deleted ->
                        Toast.makeText(
                            context,
                            if (deleted) "تم حذف الملف" else "تعذّر حذف الملف من الهاتف",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }) { Text("حذف") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("إلغاء")
                }
            }
        )
    }
    val shape = RoundedCornerShape(16.dp)
    Surface(
        onClick = {
            if (selectionMode) onToggleBulkSelect?.invoke() else onClick()
        },
        color = if (selectionMode && isBulkSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
        } else {
            Color.Transparent
        },
        shape = shape,
        border = if (selectionMode && isBulkSelected) {
            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
        } else {
            null
        },
        modifier = modifier
            .fillMaxWidth()
            .testTag("video_item_${video.id}")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // غلاف عريض سينمائي 16:9
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(shape)
                    .background(MaterialTheme.colorScheme.surfaceContainer),
                contentAlignment = Alignment.Center
            ) {
                MediaArtworkThumb(
                    item = video,
                    iconSize = 44.dp,
                    iconTint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                    contentDescription = video.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )

                // تدرج سفلي خفيف لقراءة واضحة لشارة المدة
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.6f to Color.Transparent,
                                1f to Color.Black.copy(alpha = 0.68f)
                            )
                        )
                )

                if (video.durationMs > 0) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(10.dp)
                    ) {
                        Text(
                            text = MediaTimeFormatter.formatMs(video.durationMs),
                            color = Color.White,
                            style = MonoTextStyle.copy(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }

                if (video.isFavorite && !selectionMode) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.6f),
                        shape = CircleShape,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Favorite,
                            contentDescription = "في المفضلة",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .padding(6.dp)
                                .size(14.dp)
                        )
                    }
                }

                if (selectionMode) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.55f),
                        shape = CircleShape,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                    ) {
                        Checkbox(
                            checked = isBulkSelected,
                            onCheckedChange = { onToggleBulkSelect?.invoke() },
                            colors = CheckboxDefaults.colors(
                                uncheckedColor = Color.White,
                                checkedColor = MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier.testTag("video_bulk_check_${video.id}")
                        )
                    }
                }
            }

            // صف سفلي هادئ: العنوان + سطر معلومات واحد + قائمة الخيارات
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp, top = 10.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = video.title,
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val subtitle = video.artistOrDesc.takeIf { it.isNotBlank() }
                        ?: video.category.takeIf { it.isNotBlank() && it != "All" }
                    if (!subtitle.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = subtitle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.testTag("video_menu_${video.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "خيارات الفيديو",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (video.isFavorite) "إزالة من المفضلة" else "إضافة إلى المفضلة",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    if (video.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onToggleFavorite()
                            },
                            modifier = Modifier.testTag("video_favorite_${video.id}")
                        )
                        DropdownMenuItem(
                            text = { Text("تشغيل تالياً", style = MaterialTheme.typography.bodyMedium) },
                            leadingIcon = {
                                Icon(Icons.Default.QueuePlayNext, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            },
                            onClick = {
                                menuExpanded = false
                                onPlayNext()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("إضافة للطابور", style = MaterialTheme.typography.bodyMedium) },
                            leadingIcon = {
                                Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(18.dp))
                            },
                            onClick = {
                                menuExpanded = false
                                onAddToQueue()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("إضافة لقائمة تشغيل", style = MaterialTheme.typography.bodyMedium) },
                            leadingIcon = {
                                Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(18.dp))
                            },
                            onClick = {
                                menuExpanded = false
                                onAddToPlaylist()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("مشاركة", style = MaterialTheme.typography.bodyMedium) },
                            leadingIcon = {
                                Icon(Icons.Default.Share, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            },
                            onClick = {
                                menuExpanded = false
                                onShare()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("اختيار غلاف", style = MaterialTheme.typography.bodyMedium) },
                            leadingIcon = {
                                Icon(Icons.Default.Image, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            },
                            onClick = {
                                menuExpanded = false
                                onPickManualArtwork()
                            }
                        )
                        if (isManualArtworkUri(video.artworkUri)) {
                            DropdownMenuItem(
                                text = { Text("إزالة الغلاف المخصص", style = MaterialTheme.typography.bodyMedium) },
                                leadingIcon = {
                                    Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                                },
                                onClick = {
                                    menuExpanded = false
                                    onRemoveManualArtwork()
                                }
                            )
                        }
                        if (isDownloadedLibraryItem(video)) {
                            DropdownMenuItem(
                                text = { Text("إعادة التحميل بصيغة أخرى", style = MaterialTheme.typography.bodyMedium) },
                                leadingIcon = {
                                    Icon(Icons.Default.Download, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                },
                                onClick = {
                                    menuExpanded = false
                                    viewModel.beginRedownload(video)
                                },
                                modifier = Modifier.testTag("video_redownload_${video.id}")
                            )
                        }
                        if (canEditLibraryTags(video)) {
                            DropdownMenuItem(
                                text = { Text("تحرير العنوان والوسوم", style = MaterialTheme.typography.bodyMedium) },
                                leadingIcon = {
                                    Icon(Icons.Default.Edit, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                },
                                onClick = {
                                    menuExpanded = false
                                    showEditTags = true
                                },
                                modifier = Modifier.testTag("video_edit_tags_${video.id}")
                            )
                        }
                        if (hasManualTags(video)) {
                            DropdownMenuItem(
                                text = { Text("إعادة للوسوم الأصلية", style = MaterialTheme.typography.bodyMedium) },
                                leadingIcon = {
                                    Icon(Icons.Default.Refresh, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                },
                                onClick = {
                                    menuExpanded = false
                                    showResetConfirm = true
                                },
                                modifier = Modifier.testTag("video_reset_tags_${video.id}")
                            )
                        }
                        if (onStartBulkSelect != null && !selectionMode) {
                            DropdownMenuItem(
                                text = { Text("تحديد متعدد", style = MaterialTheme.typography.bodyMedium) },
                                leadingIcon = {
                                    Icon(Icons.Default.Checklist, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                },
                                onClick = {
                                    menuExpanded = false
                                    onStartBulkSelect()
                                },
                                modifier = Modifier.testTag("video_bulk_start_${video.id}")
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("حذف الملف", style = MaterialTheme.typography.bodyMedium) },
                            leadingIcon = {
                                Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                            },
                            onClick = {
                                menuExpanded = false
                                showDeleteConfirm = true
                            },
                            modifier = Modifier.testTag("video_delete_${video.id}")
                        )
                        DropdownMenuItem(
                            text = { Text("استبعاد من المكتبة", style = MaterialTheme.typography.bodyMedium) },
                            leadingIcon = {
                                Icon(Icons.Default.Block, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                            },
                            onClick = {
                                menuExpanded = false
                                onExcludeTrack()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("استبعاد المجلد", style = MaterialTheme.typography.bodyMedium) },
                            leadingIcon = {
                                Icon(Icons.Default.FolderOff, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                            },
                            onClick = {
                                menuExpanded = false
                                onExcludeFolder()
                            }
                        )
                    }
                }
            }
        }
    }

    if (showEditTags) {
        EditLibraryTagsDialog(
            item = video,
            onDismiss = { showEditTags = false },
            onSave = { edit ->
                showEditTags = false
                if (viewModel.editLibraryItemTags(video, edit)) {
                    Toast.makeText(context, "حُفظ التحرير في المكتبة", Toast.LENGTH_SHORT).show()
                }
            },
            onResetOriginal = {
                showEditTags = false
                showResetConfirm = true
            }
        )
    }

    if (showResetConfirm) {
        ConfirmActionDialog(
            title = "إعادة للوسوم الأصلية؟",
            text = "سيُمسح التحرير اليدوي من «${video.title}» وتعود وسومه الأصلية من المسح/الملف.",
            confirmLabel = "إعادة",
            onConfirm = {
                showResetConfirm = false
                viewModel.resetLibraryTagsToOriginal(MediaType.VIDEO, listOf(video.id))
            },
            onDismiss = { showResetConfirm = false },
            confirmTestTag = "video_reset_confirm"
        )
    }
}

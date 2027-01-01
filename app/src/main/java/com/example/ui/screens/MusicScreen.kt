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
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Bedtime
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
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.QueuePlayNext
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.media.AlbumGroup
import com.example.media.FolderTree
import com.example.media.LibrarySort
import com.example.media.MediaItemData
import com.example.media.MediaPlayerViewModel
import com.example.media.MediaType
import com.example.media.PlaybackManager
import com.example.media.SleepTimerMode
import com.example.media.buildFolderTree
import com.example.media.effectiveLibraryCategory
import com.example.media.formatCountWithDurationSuffix
import com.example.media.groupAlbums
import com.example.media.hasManualTags
import com.example.media.isDownloadedLibraryItem
import com.example.media.isManualArtworkUri
import com.example.media.queueAddToast
import com.example.media.shareMediaItem
import com.example.ui.components.BulkSelectionBar
import com.example.ui.components.BulkTagEditDialog
import com.example.ui.components.BulkTagOutcomeBar
import com.example.ui.components.CategorySourceMenu
import com.example.ui.components.ConfirmActionDialog
import com.example.ui.components.EditLibraryTagsDialog
import com.example.ui.components.EqualizerDialog
import com.example.ui.components.LibraryEmptyCard
import com.example.ui.components.LibrarySortMenu
import com.example.ui.components.MediaArtworkThumb
import com.example.ui.components.MediaTimeFormatter
import com.example.ui.components.SelectPlaylistDialog
import com.example.ui.components.SleepTimerDialog
import com.example.ui.components.WaveformVisualizer
import com.example.ui.components.libraryHeaderCountText
import com.example.ui.theme.MonoTextStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class MusicLibraryView {
    SONGS, ALBUMS, PERSON_FOLDER, PLAYLISTS, FOLDERS
}

@Composable
private fun MusicLibraryViewSwitch(
    currentView: MusicLibraryView,
    onViewSelected: (MusicLibraryView) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            listOf(
                MusicLibraryView.SONGS to "الأغاني",
                MusicLibraryView.ALBUMS to "الألبومات",
                MusicLibraryView.PERSON_FOLDER to "مجلد الشخص",
                MusicLibraryView.PLAYLISTS to "القوائم",
                MusicLibraryView.FOLDERS to "المجلدات"
            ).forEach { (view, label) ->
                val isSelected = view == currentView
                Column(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onViewSelected(view) }
                        .padding(horizontal = 4.dp)
                        .testTag(
                            when (view) {
                                MusicLibraryView.SONGS -> "music_view_songs"
                                MusicLibraryView.ALBUMS -> "music_view_albums"
                                MusicLibraryView.PERSON_FOLDER -> "music_view_person_folder"
                                MusicLibraryView.PLAYLISTS -> "music_view_playlists"
                                MusicLibraryView.FOLDERS -> "music_view_folders"
                            }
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
                            .width(if (isSelected) 32.dp else 0.dp)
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
private fun MusicSheetActionRow(
    icon: ImageVector,
    label: String,
    testTag: String,
    active: Boolean = false,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        color = if (active) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f) else Color.Transparent,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 12.dp),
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
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            if (active) {
                Text(
                    text = "مفعّل",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicScreen(
    viewModel: MediaPlayerViewModel,
    onOpenSettings: () -> Unit = {},
    headerNotice: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val audios by viewModel.filteredAudios.collectAsState()
    val allAudios by viewModel.allAudios.collectAsState()
    val playlists by viewModel.playlists.collectAsState()
    val history by viewModel.playbackHistory.collectAsState()
    val searchQuery by viewModel.audioSearchQuery.collectAsState()
    val selectedCategory by viewModel.selectedAudioCategory.collectAsState()
    val audioSort by viewModel.audioSort.collectAsState()
    val audioSortAscending by viewModel.audioSortAscending.collectAsState()
    val personFolders by viewModel.personFoldersAudio.collectAsState()
    val canUndoPersonDecision by viewModel.canUndoPersonDecision.collectAsState()
    val speakerAlbums by viewModel.speakerAlbumsAudio.collectAsState()
    val personExpansion by viewModel.personFolderExpansion.collectAsState()
    val albumsExpansion by viewModel.albumsExpansion.collectAsState()
    val bulkTagBusy by viewModel.bulkTagBusy.collectAsState()
    val bulkTagOutcome by viewModel.bulkTagOutcome.collectAsState()
    val folderBrowserPath by viewModel.folderBrowserPath.collectAsState()
    val folderIncludeSubfolders by viewModel.folderBrowserIncludeSubfolders.collectAsState()
    val folderShowUnknown by viewModel.folderBrowserShowUnknown.collectAsState()
    val voiceprintScanState by viewModel.voiceprintScanState.collectAsState()
    val voiceprintEngineAvailable by viewModel.voiceprintEngineAvailable.collectAsState()
    val currentPlayingItem by PlaybackManager.currentMediaItem.collectAsState()
    val isPlaying by PlaybackManager.isPlaying.collectAsState()
    val sleepTimerMode by viewModel.sleepTimerMode.collectAsState()
    val sleepSeconds by viewModel.sleepTimerSeconds.collectAsState()
    val isFadeOut by viewModel.isFadeOutEnabled.collectAsState()
    val equalizerState by viewModel.equalizerState.collectAsState()
    val isEqualizerActive = equalizerState.isEnabled &&
        (equalizerState.currentPresetId != "flat" || equalizerState.bassBoostStrength > 0 ||
            equalizerState.preampGainPercent > 0)

    val recentAudios = remember(history) {
        history.filter { it.item.mediaType == MediaType.AUDIO }
    }

    var showEqualizerDialog by remember { mutableStateOf(false) }
    var showSleepDialog by remember { mutableStateOf(false) }
    var showToolsSheet by remember { mutableStateOf(false) }
    var searchExpanded by remember { mutableStateOf(searchQuery.isNotBlank()) }
    var musicView by remember { mutableStateOf(MusicLibraryView.SONGS) }

    BackHandler(enabled = musicView != MusicLibraryView.SONGS) {
        musicView = MusicLibraryView.SONGS
    }

    var bulkSelectionMode by remember { mutableStateOf(false) }
    var bulkSelectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showBulkTagEdit by remember { mutableStateOf(false) }
    var showBulkResetConfirm by remember { mutableStateOf(false) }
    var pendingEditAudio by remember { mutableStateOf<MediaItemData?>(null) }
    var pendingResetAudio by remember { mutableStateOf<MediaItemData?>(null) }
    fun exitBulkSelection() {
        bulkSelectionMode = false
        bulkSelectedIds = emptySet()
    }
    fun toggleBulkSelect(item: MediaItemData) {
        bulkSelectedIds = if (item.id in bulkSelectedIds) {
            bulkSelectedIds - item.id
        } else {
            bulkSelectedIds + item.id
        }
    }
    BackHandler(enabled = bulkSelectionMode) {
        exitBulkSelection()
    }

    var albums by remember { mutableStateOf<List<AlbumGroup>?>(null) }
    LaunchedEffect(allAudios, musicView) {
        if (musicView == MusicLibraryView.ALBUMS) {
            albums = withContext(Dispatchers.Default) {
                groupAlbums(allAudios, includeUnknown = true)
            }
        }
    }

    var folderTree by remember { mutableStateOf<FolderTree?>(null) }
    LaunchedEffect(allAudios, musicView) {
        if (musicView == MusicLibraryView.FOLDERS) {
            folderTree = withContext(Dispatchers.Default) {
                buildFolderTree(allAudios)
            }
        }
    }

    var playlistTargetAudio by remember { mutableStateOf<MediaItemData?>(null) }
    var manualCoverTargetAudio by remember { mutableStateOf<MediaItemData?>(null) }

    val audioPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let { viewModel.importLocalMedia(it, context, isVideo = false) }
    }

    val manualCoverPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        val target = manualCoverTargetAudio
        manualCoverTargetAudio = null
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

    val categories = remember(allAudios) {
        listOf("All") + allAudios.map { it.category }.distinct()
    }
    val effectiveCat = effectiveLibraryCategory(selectedCategory, allAudios)
    val hasActiveToolsOrFilter = effectiveCat != "All" ||
        audioSort != LibrarySort.DEFAULT ||
        isEqualizerActive ||
        sleepTimerMode != SleepTimerMode.OFF

    val listState = rememberLazyListState()

    val playGroupedTrack: (MediaItemData, List<MediaItemData>, Int) -> Unit = { track, queue, index ->
        viewModel.playAudioList(
            queue,
            if (index in queue.indices && queue[index].id == track.id) {
                index
            } else {
                queue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
            }
        )
    }
    val toggleGroupedFavorite: (MediaItemData) -> Unit = { viewModel.toggleFavorite(it) }
    val playGroupedNext: (MediaItemData) -> Unit = {
        Toast.makeText(context, queueAddToast(PlaybackManager.addToQueueNext(it), playNext = true), Toast.LENGTH_SHORT).show()
    }
    val addGroupedToQueue: (MediaItemData) -> Unit = {
        Toast.makeText(context, queueAddToast(PlaybackManager.addToQueueEnd(it), playNext = false), Toast.LENGTH_SHORT).show()
    }
    val addGroupedToPlaylist: (MediaItemData) -> Unit = { playlistTargetAudio = it }
    val shareGrouped: (MediaItemData) -> Unit = { shareMediaItem(context, it) }
    val pickGroupedCover: (MediaItemData) -> Unit = {
        manualCoverTargetAudio = it
        manualCoverPickerLauncher.launch("image/*")
    }
    val removeGroupedCover: (MediaItemData) -> Unit = {
        viewModel.removeManualArtwork(it, context) {
            Toast.makeText(context, "تمت إزالة الغلاف المخصص", Toast.LENGTH_SHORT).show()
        }
    }
    val excludeGroupedTrack: (MediaItemData) -> Unit = {
        viewModel.excludeTrack(it)
        Toast.makeText(context, "تم الاستبعاد من المكتبة", Toast.LENGTH_SHORT).show()
    }
    val excludeGroupedFolder: (MediaItemData) -> Unit = {
        val folder = viewModel.resolveFolderRelativePath(context, it)
        if (folder != null) {
            viewModel.excludeFolder(folder, context)
            Toast.makeText(context, "تم استبعاد المجلد من المكتبة", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(context, "تعذّر تحديد مجلد هذا المقطع", Toast.LENGTH_SHORT).show()
        }
    }

    if (showEqualizerDialog) {
        EqualizerDialog(
            viewModel = viewModel,
            onDismiss = { showEqualizerDialog = false }
        )
    }

    if (showSleepDialog) {
        SleepTimerDialog(
            timerMode = sleepTimerMode,
            currentRemainingSeconds = sleepSeconds,
            isFadeOut = isFadeOut,
            currentTrackTitle = currentPlayingItem?.title,
            onDismiss = { showSleepDialog = false },
            onSetDuration = { minutes, fadeOut -> viewModel.setSleepTimerDuration(minutes, fadeOut) },
            onSetEndOfTrack = { viewModel.setSleepTimerEndOfTrack() },
            onCancelTimer = { viewModel.cancelSleepTimer() },
            onAddFiveMinutes = { viewModel.addFiveMinutes() },
            onToggleFadeOut = { viewModel.toggleFadeOut() }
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
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "خيارات الاستماع",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )

                if (musicView == MusicLibraryView.SONGS) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (categories.size > 1) {
                            CategorySourceMenu(
                                categories = categories,
                                selectedCategory = effectiveCat,
                                onCategorySelected = { viewModel.setAudioCategory(it) }
                            )
                        }
                        LibrarySortMenu(
                            currentSort = audioSort,
                            onSortSelected = { viewModel.setAudioSort(it) },
                            ascending = audioSortAscending,
                            onDirectionSelected = { viewModel.setAudioSortAscending(it) }
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }

                MusicSheetActionRow(
                    icon = Icons.Default.GraphicEq,
                    label = "معادل الصوت",
                    active = isEqualizerActive,
                    testTag = "music_screen_equalizer_button",
                    onClick = {
                        showToolsSheet = false
                        showEqualizerDialog = true
                    }
                )
                MusicSheetActionRow(
                    icon = Icons.Default.Bedtime,
                    label = "مؤقت النوم",
                    active = sleepTimerMode != SleepTimerMode.OFF,
                    testTag = "music_screen_sleep_timer_button",
                    onClick = {
                        showToolsSheet = false
                        showSleepDialog = true
                    }
                )
                MusicSheetActionRow(
                    icon = Icons.Default.FolderOpen,
                    label = "استيراد صوتيات من الهاتف",
                    testTag = "import_local_audio_button",
                    onClick = {
                        showToolsSheet = false
                        audioPickerLauncher.launch(arrayOf("audio/*"))
                    }
                )
                if (!bulkSelectionMode &&
                    (musicView == MusicLibraryView.SONGS || musicView == MusicLibraryView.ALBUMS) &&
                    audios.isNotEmpty()
                ) {
                    MusicSheetActionRow(
                        icon = Icons.Default.Checklist,
                        label = "تحديد متعدد لتحرير الوسوم",
                        testTag = "music_bulk_select_button",
                        onClick = {
                            showToolsSheet = false
                            bulkSelectionMode = true
                        }
                    )
                }
            }
        }
    }

    if (showBulkTagEdit) {
        BulkTagEditDialog(
            count = bulkSelectedIds.size,
            mediaType = MediaType.AUDIO,
            onDismiss = { showBulkTagEdit = false },
            onApply = { edit ->
                showBulkTagEdit = false
                if (viewModel.applyBulkLibraryTags(MediaType.AUDIO, bulkSelectedIds, edit)) {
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
            text = "سيُمسح التحرير اليدوي من ${bulkSelectedIds.size} مقطع وتعود وسومه الأصلية من المسح/الملف. العناصر بلا تحرير يدوي لا تتغير.",
            confirmLabel = "إعادة ${bulkSelectedIds.size}",
            onConfirm = {
                showBulkResetConfirm = false
                if (viewModel.resetLibraryTagsToOriginal(MediaType.AUDIO, bulkSelectedIds)) {
                    exitBulkSelection()
                }
            },
            onDismiss = { showBulkResetConfirm = false },
            confirmTestTag = "bulk_reset_confirm"
        )
    }
    pendingEditAudio?.let { editAudio ->
        EditLibraryTagsDialog(
            item = editAudio,
            onDismiss = { pendingEditAudio = null },
            onSave = { edit ->
                pendingEditAudio = null
                if (viewModel.editLibraryItemTags(editAudio, edit)) {
                    Toast.makeText(context, "حُفظ التحرير في المكتبة", Toast.LENGTH_SHORT).show()
                }
            },
            onResetOriginal = {
                pendingEditAudio = null
                pendingResetAudio = editAudio
            }
        )
    }
    pendingResetAudio?.let { resetAudio ->
        ConfirmActionDialog(
            title = "إعادة للوسوم الأصلية؟",
            text = "سيُمسح التحرير اليدوي من «${resetAudio.title}» وتعود وسومه الأصلية من المسح/الملف.",
            confirmLabel = "إعادة",
            onConfirm = {
                pendingResetAudio = null
                viewModel.resetLibraryTagsToOriginal(MediaType.AUDIO, listOf(resetAudio.id))
            },
            onDismiss = { pendingResetAudio = null },
            confirmTestTag = "audio_reset_confirm"
        )
    }

    playlistTargetAudio?.let { targetAudio ->
        SelectPlaylistDialog(
            itemTitle = targetAudio.title,
            playlists = playlists,
            onSelectPlaylist = { pl ->
                val added = viewModel.addItemsToPlaylist(pl.id, listOf(targetAudio))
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
                    viewModel.addItemsToPlaylist(created.id, listOf(targetAudio))
                    Toast.makeText(
                        context,
                        "أُنشئت ${created.name} وأُضيف المقطع إليها",
                        Toast.LENGTH_SHORT
                    ).show()
                    true
                }
            },
            onDismiss = { playlistTargetAudio = null }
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
                        text = "الاستماع",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = formatCountWithDurationSuffix(
                            libraryHeaderCountText(
                                shown = (if (musicView == MusicLibraryView.SONGS) audios else allAudios).size,
                                total = allAudios.size,
                                unit = "مقطع صوتي",
                                filterActive = musicView == MusicLibraryView.SONGS &&
                                    (searchQuery.isNotBlank() || effectiveCat != "All")
                            ),
                            (if (musicView == MusicLibraryView.SONGS) audios else allAudios).sumOf { it.durationMs }
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            },
            actions = {
                if (musicView == MusicLibraryView.SONGS) {
                    IconButton(
                        onClick = {
                            if (searchExpanded && searchQuery.isNotBlank()) {
                                viewModel.setAudioSearchQuery("")
                            }
                            searchExpanded = !searchExpanded
                        },
                        modifier = Modifier.testTag("music_search_toggle")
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
                    modifier = Modifier.testTag("music_options_sheet_button")
                ) {
                    Box {
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = "تصفية وأدوات الصوت",
                            tint = if (hasActiveToolsOrFilter) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (hasActiveToolsOrFilter) {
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

        MusicLibraryViewSwitch(
            currentView = musicView,
            onViewSelected = { musicView = it },
            modifier = Modifier.padding(horizontal = 16.dp)
        )

        AnimatedVisibility(
            visible = musicView == MusicLibraryView.SONGS && (searchExpanded || searchQuery.isNotBlank()),
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { viewModel.setAudioSearchQuery(it) },
                placeholder = {
                    Text(
                        text = "ابحث في الصوتيات…",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                leadingIcon = {
                    Icon(
                        Icons.Default.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { viewModel.setAudioSearchQuery("") }) {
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
                    .testTag("search_audio_input")
            )
        }

        bulkTagOutcome?.takeIf { it.mediaType == MediaType.AUDIO }?.let { outcome ->
            BulkTagOutcomeBar(
                outcome = outcome,
                busy = bulkTagBusy,
                onUndo = { viewModel.undoBulkTagEdit() },
                onDismiss = { viewModel.dismissBulkTagOutcome() },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
        }
        if (bulkSelectionMode && (musicView == MusicLibraryView.SONGS || musicView == MusicLibraryView.ALBUMS)) {
            BulkSelectionBar(
                selectedCount = bulkSelectedIds.size,
                busy = bulkTagBusy,
                onSelectAll = {
                    val visible = if (musicView == MusicLibraryView.SONGS) audios else allAudios
                    bulkSelectedIds = bulkSelectedIds + visible.map { it.id }
                },
                onBulkEdit = { showBulkTagEdit = true },
                onResetOriginal = { showBulkResetConfirm = true },
                onCancel = { exitBulkSelection() },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
        }

        when (musicView) {
            MusicLibraryView.PLAYLISTS -> {
                PlaylistsScreen(
                    viewModel = viewModel,
                    embedded = true,
                    modifier = Modifier.weight(1f)
                )
            }

            MusicLibraryView.ALBUMS -> {
                AlbumsScreen(
                    albums = albums,
                    currentPlayingItem = currentPlayingItem,
                    isPlaying = isPlaying,
                    onPlayTrack = playGroupedTrack,
                    onToggleFavorite = toggleGroupedFavorite,
                    onPlayNext = playGroupedNext,
                    onAddToQueue = addGroupedToQueue,
                    onAddToPlaylist = addGroupedToPlaylist,
                    onShare = shareGrouped,
                    onPickManualArtwork = pickGroupedCover,
                    onRemoveManualArtwork = removeGroupedCover,
                    onExcludeTrack = excludeGroupedTrack,
                    onExcludeFolder = excludeGroupedFolder,
                    expandedAlbums = albumsExpansion,
                    onExpandedAlbumsChange = { expanded -> viewModel.updateAlbumsExpansion(expanded) },
                    selectionMode = bulkSelectionMode,
                    selectedIds = bulkSelectedIds,
                    onToggleSelect = { toggleBulkSelect(it) },
                    onSelectAlbumTracks = { tracks ->
                        bulkSelectionMode = true
                        bulkSelectedIds = bulkSelectedIds + tracks.map { it.id }
                    },
                    onEditTags = { pendingEditAudio = it },
                    onResetTags = { pendingResetAudio = it },
                    onStartBulkSelect = { track ->
                        bulkSelectionMode = true
                        bulkSelectedIds = bulkSelectedIds + track.id
                    },
                    onImportAudio = { audioPickerLauncher.launch(arrayOf("audio/*")) },
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 16.dp)
                        .padding(top = 8.dp)
                )
            }

            MusicLibraryView.FOLDERS -> {
                FolderBrowserScreen(
                    tree = folderTree,
                    currentPath = folderBrowserPath,
                    onPathChange = { path -> viewModel.updateFolderBrowserPath(path) },
                    includeSubfolders = folderIncludeSubfolders,
                    onIncludeSubfoldersChange = { include -> viewModel.updateFolderBrowserIncludeSubfolders(include) },
                    showUnknown = folderShowUnknown,
                    onShowUnknownChange = { show -> viewModel.updateFolderBrowserShowUnknown(show) },
                    currentPlayingItem = currentPlayingItem,
                    isPlaying = isPlaying,
                    onPlayTrack = playGroupedTrack,
                    onPlayQueue = { queue -> viewModel.playAudioList(queue, 0) },
                    onShuffleQueue = { queue -> viewModel.shufflePlayAudioList(queue) },
                    onToggleFavorite = toggleGroupedFavorite,
                    onPlayNext = playGroupedNext,
                    onAddToQueue = addGroupedToQueue,
                    onAddToPlaylist = addGroupedToPlaylist,
                    onShare = shareGrouped,
                    onPickManualArtwork = pickGroupedCover,
                    onRemoveManualArtwork = removeGroupedCover,
                    onExcludeTrack = excludeGroupedTrack,
                    onExcludeFolder = excludeGroupedFolder,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 16.dp)
                        .padding(top = 8.dp)
                )
            }

            MusicLibraryView.PERSON_FOLDER -> {
                LaunchedEffect(Unit) {
                    viewModel.ensureCoverHashes()
                    viewModel.ensureVoiceprintsLoaded()
                }
                PersonFolderScreen(
                    mediaType = MediaType.AUDIO,
                    expansion = personExpansion[MediaType.AUDIO],
                    onExpansionChange = { expansion ->
                        viewModel.updatePersonFolderExpansion(MediaType.AUDIO, expansion)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 16.dp)
                        .padding(top = 8.dp),
                    result = personFolders,
                    currentPlayingItem = currentPlayingItem,
                    isPlaying = isPlaying,
                    onPlayTrack = { track, tracks, index ->
                        viewModel.playPersonFolderTrack(track, tracks, index)
                    },
                    onShufflePlay = { tracks -> viewModel.shufflePersonFolder(tracks) },
                    onToggleFavorite = toggleGroupedFavorite,
                    onShare = shareGrouped,
                    onAcceptSuggestion = { suggestion ->
                        viewModel.acceptPersonMergeSuggestion(suggestion)
                        Toast.makeText(context, "تم الدمج في «${suggestion.intoName}»", Toast.LENGTH_SHORT).show()
                    },
                    onRejectSuggestion = { suggestion -> viewModel.rejectPersonMergeSuggestion(suggestion) },
                    canUndoDecision = canUndoPersonDecision,
                    onUndoDecision = { viewModel.undoPersonDecision() },
                    onMergeGroup = { group, intoName ->
                        viewModel.mergePersonFolderGroup(group, intoName)
                        Toast.makeText(context, "تم دمج المجلد في «$intoName»", Toast.LENGTH_SHORT).show()
                    },
                    onMoveTrackToPerson = { track, intoName ->
                        viewModel.moveTrackToPerson(track, intoName)
                        Toast.makeText(context, "تم نقل المقطع إلى «$intoName»", Toast.LENGTH_SHORT).show()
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
            }

            MusicLibraryView.SONGS -> {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 136.dp)
                ) {
                    if (recentAudios.isNotEmpty() && searchQuery.isBlank()) {
                        item(key = "recent_audios_strip") {
                            RecentPlaybackStrip(
                                entries = recentAudios,
                                accentColor = MaterialTheme.colorScheme.primary,
                                onResume = { viewModel.resumeFromHistory(it) },
                                onClear = { viewModel.clearHistory(MediaType.AUDIO) },
                                clearTypeLabel = "الصوتيات",
                                otherTypeLabel = "الفيديوهات",
                                widescreen = false
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                        }
                    }

                    if (audios.isEmpty()) {
                        item(key = "music_empty_state") {
                            val filteredEmpty = allAudios.isNotEmpty()
                            LibraryEmptyCard(
                                icon = Icons.Default.MusicNote,
                                title = if (filteredEmpty) "لا نتائج مطابقة" else "لا توجد مقاطع صوتية بعد",
                                subtitle = if (filteredEmpty) {
                                    "بحثك أو الفئة المختارة لا يطابق أي مقطع في مكتبتك"
                                } else {
                                    "استورد ملفاتك من الهاتف أو حمّل من مركز التحميل"
                                },
                                actionLabel = if (filteredEmpty) "مسح البحث والفئة" else "استيراد من الهاتف",
                                onAction = if (filteredEmpty) {
                                    {
                                        viewModel.setAudioSearchQuery("")
                                        viewModel.setAudioCategory("All")
                                        searchExpanded = false
                                    }
                                } else {
                                    { audioPickerLauncher.launch(arrayOf("audio/*")) }
                                },
                                actionTestTag = "music_empty_action",
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                            )
                        }
                    } else {
                        itemsIndexed(
                            items = audios,
                            key = { _, audio -> audio.id }
                        ) { index, audio ->
                            val isCurrent = currentPlayingItem?.id == audio.id
                            AudioTrackRowItem(
                                audio = audio,
                                isCurrentPlaying = isCurrent && isPlaying,
                                isSelected = isCurrent,
                                onClick = {
                                    viewModel.playAudioList(
                                        audios,
                                        audios.indexOfFirst { it.id == audio.id }.coerceAtLeast(0)
                                    )
                                },
                                onToggleFavorite = { viewModel.toggleFavorite(audio) },
                                onPlayNext = {
                                    Toast.makeText(
                                        context,
                                        queueAddToast(PlaybackManager.addToQueueNext(audio), playNext = true),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                },
                                onAddToQueue = {
                                    Toast.makeText(
                                        context,
                                        queueAddToast(PlaybackManager.addToQueueEnd(audio), playNext = false),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                },
                                onAddToPlaylist = { playlistTargetAudio = audio },
                                onShare = { shareMediaItem(context, audio) },
                                onRedownload = { viewModel.beginRedownload(audio) },
                                onPickManualArtwork = {
                                    manualCoverTargetAudio = audio
                                    manualCoverPickerLauncher.launch("image/*")
                                },
                                onRemoveManualArtwork = {
                                    viewModel.removeManualArtwork(audio, context) {
                                        Toast.makeText(context, "تمت إزالة الغلاف المخصص", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                onExcludeTrack = {
                                    viewModel.excludeTrack(audio)
                                    Toast.makeText(context, "تم الاستبعاد من المكتبة", Toast.LENGTH_SHORT).show()
                                },
                                onExcludeFolder = {
                                    val folder = viewModel.resolveFolderRelativePath(context, audio)
                                    if (folder != null) {
                                        viewModel.excludeFolder(folder, context)
                                        Toast.makeText(context, "تم استبعاد المجلد من المكتبة", Toast.LENGTH_SHORT).show()
                                    } else {
                                        Toast.makeText(context, "تعذّر تحديد مجلد هذا المقطع", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                onDeleteFile = {
                                    viewModel.deleteLibraryItem(audio) { deleted ->
                                        Toast.makeText(
                                            context,
                                            if (deleted) "تم حذف الملف" else "تعذّر حذف الملف من الهاتف",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                },
                                onEditTags = { pendingEditAudio = audio },
                                onResetTags = { pendingResetAudio = audio },
                                onStartBulkSelect = {
                                    bulkSelectionMode = true
                                    bulkSelectedIds = bulkSelectedIds + audio.id
                                },
                                selectionMode = bulkSelectionMode,
                                isBulkSelected = audio.id in bulkSelectedIds,
                                onToggleBulkSelect = { toggleBulkSelect(audio) }
                            )
                            if (index < audios.lastIndex) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                    thickness = 0.5.dp,
                                    modifier = Modifier.padding(horizontal = 16.dp)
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
fun AudioTrackRowItem(
    audio: MediaItemData,
    isCurrentPlaying: Boolean,
    isSelected: Boolean,
    trackNumber: Int = 0,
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
    onDeleteFile: (() -> Unit)? = null,
    onMoveToPerson: (() -> Unit)? = null,
    onRedownload: (() -> Unit)? = null,
    onEditTags: (() -> Unit)? = null,
    onResetTags: (() -> Unit)? = null,
    onStartBulkSelect: (() -> Unit)? = null,
    selectionMode: Boolean = false,
    isBulkSelected: Boolean = false,
    onToggleBulkSelect: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var menuExpanded by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    if (showDeleteConfirm && onDeleteFile != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("حذف الملف؟") },
            text = { Text("سيُحذف «${audio.title}» من الهاتف نهائياً ويزول من المكتبة.") },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    onDeleteFile()
                }) { Text("حذف") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("إلغاء")
                }
            }
        )
    }

    Surface(
        onClick = {
            if (selectionMode) onToggleBulkSelect?.invoke() else onClick()
        },
        color = if (selectionMode && isBulkSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        } else if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
        } else {
            Color.Transparent
        },
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .testTag("audio_track_${audio.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selectionMode) {
                Checkbox(
                    checked = isBulkSelected,
                    onCheckedChange = { onToggleBulkSelect?.invoke() },
                    modifier = Modifier.testTag("audio_bulk_check_${audio.id}")
                )
            }
            if (trackNumber > 0) {
                Text(
                    text = trackNumber.toString(),
                    style = MonoTextStyle.copy(fontSize = 12.sp),
                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.width(24.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = if (isSelected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)) else null,
                modifier = Modifier.size(56.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    MediaArtworkThumb(
                        item = audio,
                        iconSize = 26.dp,
                        iconTint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                        contentDescription = audio.title,
                        modifier = Modifier.fillMaxSize()
                    )

                    if (isCurrentPlaying) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.5f)),
                            contentAlignment = Alignment.Center
                        ) {
                            WaveformVisualizer(isPlaying = true, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = audio.title,
                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (audio.isFavorite) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Icon(
                            imageVector = Icons.Default.Favorite,
                            contentDescription = "في المفضلة",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = audio.artistOrDesc.ifBlank { "صوت" },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (audio.durationMs > 0) {
                        Text(
                            text = " • ",
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            text = MediaTimeFormatter.formatMs(audio.durationMs),
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                            style = MonoTextStyle.copy(fontSize = 11.sp)
                        )
                    }
                }
            }

            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("audio_menu_${audio.id}")
                ) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = "خيارات المقطع",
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
                                if (audio.isFavorite) "إزالة من المفضلة" else "إضافة إلى المفضلة",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        },
                        leadingIcon = {
                            Icon(
                                if (audio.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onToggleFavorite()
                        },
                        modifier = Modifier.testTag("audio_favorite_${audio.id}")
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
                    if (isManualArtworkUri(audio.artworkUri)) {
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
                    if (onMoveToPerson != null) {
                        DropdownMenuItem(
                            text = { Text("نقل إلى شخص آخر", style = MaterialTheme.typography.bodyMedium) },
                            leadingIcon = {
                                Icon(Icons.Default.Person, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            },
                            onClick = {
                                menuExpanded = false
                                onMoveToPerson()
                            }
                        )
                    }
                    if (onRedownload != null && isDownloadedLibraryItem(audio)) {
                        DropdownMenuItem(
                            text = { Text("إعادة التحميل بصيغة أخرى", style = MaterialTheme.typography.bodyMedium) },
                            leadingIcon = {
                                Icon(Icons.Default.Download, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            },
                            onClick = {
                                menuExpanded = false
                                onRedownload()
                            },
                            modifier = Modifier.testTag("audio_redownload_${audio.id}")
                        )
                    }
                    if (onEditTags != null) {
                        DropdownMenuItem(
                            text = { Text("تحرير العنوان والوسوم", style = MaterialTheme.typography.bodyMedium) },
                            leadingIcon = {
                                Icon(Icons.Default.Edit, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            },
                            onClick = {
                                menuExpanded = false
                                onEditTags()
                            },
                            modifier = Modifier.testTag("audio_edit_tags_${audio.id}")
                        )
                    }
                    if (onResetTags != null && hasManualTags(audio)) {
                        DropdownMenuItem(
                            text = { Text("إعادة للوسوم الأصلية", style = MaterialTheme.typography.bodyMedium) },
                            leadingIcon = {
                                Icon(Icons.Default.Refresh, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            },
                            onClick = {
                                menuExpanded = false
                                onResetTags()
                            },
                            modifier = Modifier.testTag("audio_reset_tags_${audio.id}")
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
                            modifier = Modifier.testTag("audio_bulk_start_${audio.id}")
                        )
                    }
                    if (onDeleteFile != null) {
                        DropdownMenuItem(
                            text = { Text("حذف الملف", style = MaterialTheme.typography.bodyMedium) },
                            leadingIcon = {
                                Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                            },
                            onClick = {
                                menuExpanded = false
                                showDeleteConfirm = true
                            },
                            modifier = Modifier.testTag("audio_delete_${audio.id}")
                        )
                    }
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

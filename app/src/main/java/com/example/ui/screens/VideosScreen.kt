package com.example.ui.screens

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOff
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.QueuePlayNext
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.media.LibrarySort
import com.example.media.effectiveLibraryCategory
import com.example.media.queueAddToast
import com.example.media.MediaItemData
import com.example.media.MediaPlayerViewModel
import com.example.media.MediaType
import com.example.media.artworkCacheFileMissing
import com.example.media.formatCountWithDurationSuffix
import com.example.media.canEditLibraryTags
import com.example.media.hasManualTags
import com.example.media.isDownloadedLibraryItem
import com.example.media.isManualArtworkUri
import com.example.media.shareMediaItem
import com.example.media.PlaybackHistoryEntry
import com.example.media.PlaybackManager
import com.example.ui.components.AddStreamDialog
import com.example.ui.components.BulkSelectionBar
import com.example.ui.components.BulkTagEditDialog
import com.example.ui.components.BulkTagOutcomeBar
import com.example.ui.components.CategoryFilterRow
import com.example.ui.components.LibraryEmptyCard
import com.example.ui.components.categoryDisplayName
import com.example.ui.components.ConfirmActionDialog
import com.example.ui.components.EditLibraryTagsDialog
import com.example.ui.components.LibrarySortMenu
import com.example.ui.components.libraryHeaderCountText
import com.example.ui.components.MediaArtworkThumb
import com.example.ui.components.rememberFabExpanded
import com.example.ui.components.MediaTimeFormatter
import com.example.ui.components.SelectPlaylistDialog
import com.example.ui.theme.MonoTextStyle
import com.example.ui.theme.glassCard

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
    // الجولة 19: توسيع مجلد الشخص من الـViewModel فيبقى
    // عند مغادرة العرض والعودة داخل الجلسة.
    val personExpansion by viewModel.personFolderExpansion
        .collectAsState()
    // الجولة 22 (حزمة C): عملية الوسوم الجماعية
    // ونتيجتها بشريط تراجع.
    val bulkTagBusy by viewModel.bulkTagBusy.collectAsState()
    val bulkTagOutcome by viewModel.bulkTagOutcome.collectAsState()
    val voiceprintScanState by viewModel.voiceprintScanState.collectAsState()
    val voiceprintEngineAvailable by
        viewModel.voiceprintEngineAvailable.collectAsState()
    val currentPlayingItem by PlaybackManager.currentMediaItem.collectAsState()
    val isPlaying by PlaybackManager.isPlaying.collectAsState()
    var showPersonFolder by remember { mutableStateOf(false) }
    // رجوع النظام من مجلد الشخص يعود للفيديوهات لا يخرج
    // من التطبيق (تدقيق P1).
    BackHandler(enabled = showPersonFolder) {
        showPersonFolder = false
    }
    // الجولة 22 (حزمة C): التحديد المتعدد للوسوم
    // الجماعية في قائمة الفيديوهات وحدها — مجلد
    // الشخص منفصل بالنوع ولا يدخله تحديد الصوت.
    var bulkSelectionMode by remember { mutableStateOf(false) }
    var bulkSelectedIds by remember {
        mutableStateOf<Set<String>>(emptySet())
    }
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
    // v1.0.18 (521): هدف منتقي الغلاف اليدوي — يُضبَط من
    // قائمة البطاقة ثم يُطلَق المنتقي؛ النتيجة تعود هنا.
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
    // الجولة 3: الزر العائم ينكمش عند التمرير للأسفل.
    val gridState = rememberLazyGridState()
    val fabExpanded = rememberFabExpanded(gridState)

    if (showAddDialog) {
        AddStreamDialog(
            initialMediaType = MediaType.VIDEO,
            onDismiss = { showAddDialog = false },
            onAdd = { title, desc, url, type ->
                viewModel.addCustomMedia(title, desc, url, "", type)
            }
        )
    }

    playlistTargetVideo?.let { targetVideo ->
        SelectPlaylistDialog(
            itemTitle = targetVideo.title,
            playlists = playlists,
            onSelectPlaylist = { pl ->
                val added = viewModel.addItemsToPlaylist(
                    pl.id, listOf(targetVideo)
                )
                Toast.makeText(
                    context,
                    if (added > 0) {
                        "تمت الإضافة إلى ${pl.name}"
                    } else {
                        "المقطع موجود أصلاً في ${pl.name}"
                    },
                    Toast.LENGTH_SHORT
                ).show()
            },
            onCreatePlaylist = { newName ->
                val created = viewModel.createPlaylist(
                    newName, "قائمة تشغيل مخصصة"
                )
                if (created == null) {
                    false
                } else {
                    viewModel.addItemsToPlaylist(
                        created.id, listOf(targetVideo)
                    )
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

    // الجولة 22 (حزمة C): حوارا الوسوم الجماعية
    // بعدّادهما قبل التنفيذ.
    if (showBulkTagEdit) {
        BulkTagEditDialog(
            count = bulkSelectedIds.size,
            mediaType = MediaType.VIDEO,
            onDismiss = { showBulkTagEdit = false },
            onApply = { edit ->
                showBulkTagEdit = false
                if (viewModel.applyBulkLibraryTags(
                        MediaType.VIDEO, bulkSelectedIds, edit
                    )
                ) {
                    exitBulkSelection()
                } else {
                    Toast.makeText(
                        context,
                        "عملية وسوم جارية — انتظر انتهاءها",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        )
    }
    if (showBulkResetConfirm) {
        ConfirmActionDialog(
            title = "إعادة للوسوم الأصلية؟",
            text = "سيُمسح التحرير اليدوي من " +
                "${bulkSelectedIds.size} فيديو وتعود وسومه " +
                "الأصلية من المسح/الملف. العناصر بلا تحرير " +
                "يدوي لا تتغير.",
            confirmLabel = "إعادة ${bulkSelectedIds.size}",
            onConfirm = {
                showBulkResetConfirm = false
                if (viewModel.resetLibraryTagsToOriginal(
                        MediaType.VIDEO, bulkSelectedIds
                    )
                ) {
                    exitBulkSelection()
                }
            },
            onDismiss = { showBulkResetConfirm = false },
            confirmTestTag = "bulk_reset_confirm"
        )
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            TopAppBar(
                modifier = Modifier.heightIn(min = 76.dp),
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                ),
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.VideoLibrary,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "التشغيل",
                                style = MaterialTheme.typography.titleLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                // v1.0.13 (152): العدد + المدة الإجمالية
                                // لفيديوهات القائمة المعروضة. v1.0.16 (245):
                                // مدة مجهولة (صفر) تعني نص العدد وحده.
                                // الجولة 19 (حزمة D، تدقيق 13):
                                // في مجلد الشخص المحتوى من
                                // المكتبة كلها فالعدّاد منها —
                                // لا عدّاد مفلتر ببحث خفي.
                                text = formatCountWithDurationSuffix(
                                    // الجولة 31 (حزمة E): كما
                                    // في الاستماع — «المُعروض
                                    // من الكل» أثناء الترشيح.
                                    libraryHeaderCountText(
                                        shown = (if (showPersonFolder) allVideos else videos).size,
                                        total = allVideos.size,
                                        unit = "فيديو",
                                        filterActive = !showPersonFolder &&
                                            (searchQuery.isNotBlank() ||
                                                effectiveLibraryCategory(
                                                    selectedCategory,
                                                    allVideos
                                                ) != "All")
                                    ),
                                    (if (showPersonFolder) allVideos else videos)
                                        .sumOf { it.durationMs }
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                actions = {
                    FilledTonalButton(
                        onClick = { showAddDialog = true },
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.heightIn(min = 48.dp)
                            .padding(end = 6.dp)
                            .testTag("add_video_stream_button")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("إضافة رابط", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }

                    FilledTonalIconButton(
                        onClick = onOpenSettings,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .testTag("open_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "الإعدادات",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            )

            headerNotice?.invoke()

            // الجولة 22 (حزمة C): شريطا التحديد
            // ونتيجة الوسوم الجماعية فوق المحتوى.
            bulkTagOutcome?.takeIf {
                it.mediaType == MediaType.VIDEO
            }?.let { outcome ->
                BulkTagOutcomeBar(
                    outcome = outcome,
                    busy = bulkTagBusy,
                    onUndo = { viewModel.undoBulkTagEdit() },
                    onDismiss = { viewModel.dismissBulkTagOutcome() },
                    modifier = Modifier.padding(
                        horizontal = 16.dp, vertical = 6.dp
                    )
                )
            }
            if (bulkSelectionMode && !showPersonFolder) {
                BulkSelectionBar(
                    selectedCount = bulkSelectedIds.size,
                    busy = bulkTagBusy,
                    onSelectAll = {
                        bulkSelectedIds = bulkSelectedIds +
                            videos.map { it.id }
                    },
                    onBulkEdit = { showBulkTagEdit = true },
                    onResetOriginal = {
                        showBulkResetConfirm = true
                    },
                    onCancel = { exitBulkSelection() },
                    modifier = Modifier.padding(
                        horizontal = 16.dp, vertical = 6.dp
                    )
                )
            }

            if (showPersonFolder) {
                // الجولة 16 (22): مجلد الشخص قائمة كسولة
                // خاصة به خارج شبكة الفيديوهات — كان عنصراً
                // واحداً فيها تُركَّب مقاطعه كلها دفعة واحدة.
                VideosViewChips(
                    showPersonFolder = showPersonFolder,
                    onSelect = { showPersonFolder = it },
                    modifier = Modifier.padding(
                        horizontal = 16.dp, vertical = 6.dp
                    )
                )
                LaunchedEffect(Unit) {
                    viewModel.ensureCoverHashes()
                    viewModel.ensureVoiceprintsLoaded()
                }
                PersonFolderScreen(
                    mediaType = MediaType.VIDEO,
                    expansion = personExpansion[MediaType.VIDEO],
                    onExpansionChange = { expansion ->
                        viewModel.updatePersonFolderExpansion(
                            MediaType.VIDEO, expansion
                        )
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
                onShufflePlay = { tracks ->
                    viewModel.shufflePersonFolder(tracks)
                },
                onToggleFavorite = { viewModel.toggleFavorite(it) },
                onShare = { shareMediaItem(context, it) },
                onAcceptSuggestion = { suggestion ->
                    viewModel.acceptPersonMergeSuggestion(suggestion)
                    Toast.makeText(
                        context,
                        "تم الدمج في \u00ab${suggestion.intoName}\u00bb",
                        Toast.LENGTH_SHORT
                    ).show()
                },
                onRejectSuggestion = { suggestion ->
                    viewModel.rejectPersonMergeSuggestion(suggestion)
                },
                canUndoDecision = canUndoPersonDecision,
                onUndoDecision = { viewModel.undoPersonDecision() },
                onMergeGroup = { group, intoName ->
                    viewModel.mergePersonFolderGroup(group, intoName)
                    Toast.makeText(
                        context,
                        "تم دمج المجلد في \u00ab$intoName\u00bb",
                        Toast.LENGTH_SHORT
                    ).show()
                },
                onMoveTrackToPerson = { track, intoName ->
                    viewModel.moveTrackToPerson(track, intoName)
                    Toast.makeText(
                        context,
                        "تم نقل المقطع إلى \u00ab$intoName\u00bb",
                        Toast.LENGTH_SHORT
                    ).show()
                },
                speakerAlbums = speakerAlbums,
                scanState = voiceprintScanState,
                engineAvailable = voiceprintEngineAvailable,
                onStartScan = { viewModel.startVoiceprintScan() },
                onStopScan = { viewModel.stopVoiceprintScan() },
                onAcceptAlbumSuggestion = { assignment ->
                    viewModel.acceptSpeakerAlbumSuggestion(
                        assignment
                    )
                },
                onRejectAlbumSuggestion = { assignment ->
                    viewModel.rejectSpeakerAlbumSuggestion(
                        assignment
                    )
                },
                onRenameAlbum = { albumId, name ->
                    viewModel.renameSpeakerAlbum(albumId, name)
                },
                onCreateAlbum = { name, type ->
                    viewModel.createSpeakerAlbum(name, type)
                },
                onMergeAlbums = { fromId, intoId ->
                    viewModel.mergeSpeakerAlbums(fromId, intoId)
                },
                onRejectAlbumMergeSuggestion = { firstId, secondId ->
                    viewModel.rejectSpeakerAlbumMergeSuggestion(
                        firstId, secondId
                    )
                },
                onDeleteAlbum = { albumId ->
                    viewModel.deleteSpeakerAlbum(albumId)
                },
                onMoveTrackToAlbum = { track, toId, fromId ->
                    viewModel.moveTrackToSpeakerAlbum(
                        track, toId, fromId
                    )
                    Toast.makeText(
                        context,
                        "تم النقل — سيتعلّم التطبيق منه",
                        Toast.LENGTH_SHORT
                    ).show()
                },
                onRemoveTrackFromAlbum = { track, albumId ->
                    viewModel.removeTrackFromSpeakerAlbum(
                        track, albumId
                    )
                }
            )
            } else {
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Adaptive(minSize = 280.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                contentPadding = PaddingValues(top = 6.dp, bottom = 148.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        // مجلد الشخص: رقاقة واضحة بجانب قائمة
                        // الفيديوهات — المحاضرات المنزّلة فيديو
                        // تُجمع هنا بالاسم والقناة والصورة.
                        VideosViewChips(
                            showPersonFolder = showPersonFolder,
                            onSelect = { showPersonFolder = it }
                        )
                        // الجولة 30 (حزمة E): كما في
                        // الاستماع — لا زر تحديد في
                        // مجلد الشخص (وضع بلا شريط)
                        // ولا بقائمة فارغة.
                        if (!bulkSelectionMode &&
                            !showPersonFolder &&
                            videos.isNotEmpty()
                        ) {
                            // الجولة 22 (حزمة C): دخول
                            // التحديد المتعدد للوسوم
                            // الجماعية من قائمة الفيديوهات.
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement =
                                    Arrangement.End
                            ) {
                                TextButton(
                                    onClick = {
                                        bulkSelectionMode = true
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                        .testTag(
                                            "videos_bulk_select_button"
                                        )
                                ) {
                                    Icon(
                                        Icons.Default.Checklist,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(
                                        modifier = Modifier.width(6.dp)
                                    )
                                    Text("تحديد متعدد")
                                }
                            }
                        }
                        // توحيد الهدف: أدوات القائمة (بحث/فرز/
                        // فئات/متابعة) لعرض الفيديوهات وحده —
                        // مجلد الشخص يبدأ بمحتواه مباشرة. مسح
                        // الجهاز في الإعدادات (المكتبة).
                        if (!showPersonFolder) {
                        // الجولة 3: فئة واحدة لا تستحق صفاً —
                        // الفرز في صف البحث (انظر MusicScreen).
                        val hasRealCategories = categories.size > 2
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { viewModel.setVideoSearchQuery(it) },
                            placeholder = {
                                Text(
                                    // الجولة 31 (حزمة E): كما في الاستماع —
                                    // قصير لا يُقتطع بجانب زر الفرز.
                                    text = "ابحث...",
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
                                        Icon(Icons.Default.Clear, contentDescription = "مسح البحث", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = Color.Transparent,
                                focusedTextColor = MaterialTheme.colorScheme.onSurface,
                                unfocusedTextColor = MaterialTheme.colorScheme.onSurface
                            ),
                            shape = RoundedCornerShape(28.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("search_videos_input")
                        )
                        if (!hasRealCategories) {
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
                                onDirectionSelected = {
                                    viewModel.setVideoSortAscending(it)
                                }
                            )
                        }
                        }

                        if (hasRealCategories) {
                        // الفرز والفئات في صف واحد — صف كامل أقل قبل المحتوى.
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // v1.0.18 (528): فرز المكتبة — قائمة صغيرة
                            // مشتركة؛ الاختيار محفوظ لكل شاشة على حدة.
                            // v1.0.19 (528): الفيديو بلا فنان — القائمة
                            // بلا خيار «الفنان» (الفنان حقل صوتي).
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
                                onDirectionSelected = {
                                    viewModel.setVideoSortAscending(it)
                                }
                            )
                            CategoryFilterRow(
                                categories = categories,
                                // الجولة 19 (حزمة D، تدقيق 13):
                                // كما في MusicScreen — رقاقة
                                // الفئة الفعالة لا المختارة
                                // المختفية.
                                selectedCategory = effectiveLibraryCategory(
                                    selectedCategory, allVideos
                                ),
                                onCategorySelected = { viewModel.setVideoCategory(it) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        }

                        if (recentVideos.isNotEmpty()) {
                            RecentPlaybackStrip(
                                entries = recentVideos,
                                accentColor = MaterialTheme.colorScheme.primary,
                                onResume = { viewModel.resumeFromHistory(it) },
                                onClear = { viewModel.clearHistory(MediaType.VIDEO) },
                                clearTypeLabel = "الفيديوهات",
                                otherTypeLabel = "الصوتيات"
                            )
                        }

                        }
                    }
                }


                if (!showPersonFolder && videos.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        // الجولة 30 (حزمة E): كما في
                        // الاستماع — فراغ ترشيح صادق بزر
                        // مسح، وفراغ حقيقي بزر استيراد.
                        val filteredEmpty = allVideos.isNotEmpty()
                        LibraryEmptyCard(
                            icon = Icons.Default.VideoLibrary,
                            title = if (filteredEmpty) {
                                "لا نتائج مطابقة"
                            } else {
                                "لا توجد فيديوهات بعد"
                            },
                            subtitle = if (filteredEmpty) {
                                "بحثك أو الفئة المختارة لا يطابق " +
                                    "أي فيديو في مكتبتك"
                            } else {
                                "استورد ملفاتك من الهاتف أو " +
                                    "أضف رابط بث"
                            },
                            actionLabel = if (filteredEmpty) {
                                "مسح البحث والفئة"
                            } else {
                                "استيراد من الهاتف"
                            },
                            onAction = if (filteredEmpty) {
                                {
                                    viewModel.setVideoSearchQuery("")
                                    viewModel.setVideoCategory("All")
                                }
                            } else {
                                {
                                    videoPickerLauncher.launch(
                                        arrayOf("video/*")
                                    )
                                }
                            },
                            actionTestTag = "videos_empty_action"
                        )
                    }
                }

                items(if (showPersonFolder) emptyList() else videos, key = { it.id }) { video ->
                    VideoCardItem(
                        video = video,
                        viewModel = viewModel,
                        onClick = {
                            viewModel.playVideoList(
                                videos,
                                videos.indexOfFirst {
                                    it.id == video.id
                                }.coerceAtLeast(0)
                            )
                        },
                        onToggleFavorite = { viewModel.toggleFavorite(video) },
                        onPlayNext = {
                            Toast.makeText(context, queueAddToast(PlaybackManager.addToQueueNext(video), playNext = true), Toast.LENGTH_SHORT).show()
                        },
                        onAddToQueue = {
                            Toast.makeText(context, queueAddToast(PlaybackManager.addToQueueEnd(video), playNext = false), Toast.LENGTH_SHORT).show()
                        },
                        onAddToPlaylist = { playlistTargetVideo = video },
                        onShare = { shareMediaItem(context, video) },
                        // v1.0.18 (521): غلاف يدوي.
                        onPickManualArtwork = {
                            manualCoverTargetVideo = video
                            manualCoverPickerLauncher.launch("image/*")
                        },
                        onRemoveManualArtwork = {
                            viewModel.removeManualArtwork(video, context) {
                                Toast.makeText(context, "تمت إزالة الغلاف المخصص", Toast.LENGTH_SHORT).show()
                            }
                        },
                        // v1.0.18 (527): استبعاد من المكتبة.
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
                            bulkSelectedIds =
                                if (video.id in bulkSelectedIds) {
                                    bulkSelectedIds - video.id
                                } else {
                                    bulkSelectedIds + video.id
                                }
                        },
                        onStartBulkSelect = {
                            bulkSelectionMode = true
                            bulkSelectedIds =
                                bulkSelectedIds + video.id
                        }
                    )
                }
            }
            }
        }

        ExtendedFloatingActionButton(
            expanded = fabExpanded,
            onClick = { videoPickerLauncher.launch(arrayOf("video/*")) },
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            shape = RoundedCornerShape(20.dp),
            elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 4.dp),
            icon = { Icon(Icons.Default.FolderOpen, contentDescription = null) },
            text = { Text("استيراد من الهاتف", style = MaterialTheme.typography.labelLarge) },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = 16.dp)
                .testTag("import_local_video_button")
        )
    }
}

/** رقاقتا عرض الفيديو: القائمة أو مجلد الشخص. */
@Composable
internal fun VideosViewChips(
    showPersonFolder: Boolean,
    onSelect: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        listOf(
            false to "الفيديوهات",
            true to "مجلد الشخص"
        ).forEach { (personFolder, label) ->
            val isSelected = showPersonFolder == personFolder
            FilterChip(
                selected = isSelected,
                onClick = { onSelect(personFolder) },
                label = {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isSelected) {
                            FontWeight.Bold
                        } else {
                            FontWeight.Medium
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = isSelected,
                    borderColor = MaterialTheme.colorScheme.outlineVariant,
                    selectedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag(
                        if (personFolder) {
                            "videos_view_person_folder"
                        } else {
                            "videos_view_list"
                        }
                    )
            )
        }
    }
}

@Composable
fun RecentPlaybackStrip(
    entries: List<PlaybackHistoryEntry>,
    accentColor: Color,
    onResume: (PlaybackHistoryEntry) -> Unit,
    onClear: () -> Unit,
    clearTypeLabel: String,
    otherTypeLabel: String
) {
    // v1.0.14 (213): «مسح السجل» كان يمسح سجل آخر 30 مقطعاً
    // ونقاط استئنافه فوراً بلا تأكيد؛ الحوار المشترك
    // ConfirmActionDialog (نمط البند 183) قبل المسح. الشريط
    // نفسه مشترك بين شاشتي الفيديوهات والموسيقى، فإصلاح
    // واحد هنا يحمي الشاشتين معاً.
    // v1.0.15 (232): المسح صار حسب النوع — زر كل شاشة يمسح
    // سجل نوعه فقط ويبقي سجل النوع الآخر؛ نص الحوار يقول
    // ذلك صراحةً بدل نص v1.0.14 الذي كان يعلن مسح النوعين معاً.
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

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.History, contentDescription = null, tint = accentColor, modifier = Modifier.size(17.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "متابعة التشغيل",
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.titleSmall
                )
            }
            TextButton(onClick = { showClearConfirm = true }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
modifier = Modifier.heightIn(min = 48.dp)
                    .testTag("recent_clear_history_button")
            ) {
                Text("مسح السجل", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
            }
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(entries, key = { "${it.item.id}_${it.playedAt}" }) { entry ->
                Surface(
                    onClick = { onResume(entry) },
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f)),
                    modifier = Modifier.width(184.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(accentColor.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            // v1.0.15 (عيب الأيقونة/الصورة — P1):
                            // أيقونة النوع بدل PlayArrow الثابت —
                            // فالصوت يظهر نوتة والفيديو كاميرا.
                            MediaArtworkThumb(
                                item = entry.item,
                                iconSize = 18.dp,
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
                            Text(
                                text = "عند ${MediaTimeFormatter.formatMs(entry.lastPositionMs)}",
                                color = accentColor,
                                style = MonoTextStyle.copy(fontSize = 11.sp)
                            )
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
    // v1.0.18 (521): غلاف يدوي — اختيار/إزالة.
    onPickManualArtwork: () -> Unit,
    onRemoveManualArtwork: () -> Unit,
    // v1.0.18 (527): استبعاد المقطع / مجلده من المكتبة.
    onExcludeTrack: () -> Unit,
    onExcludeFolder: () -> Unit,
    // الجولة 22 (حزمة C): وضع التحديد المتعدد —
    // النقرة تبدّل التحديد لا التشغيل.
    selectionMode: Boolean = false,
    isBulkSelected: Boolean = false,
    onToggleBulkSelect: (() -> Unit)? = null,
    onStartBulkSelect: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var menuExpanded by remember { mutableStateOf(false) }
    // الجولة 20 (حزمة D): حوار تحرير الوسوم؛ الجولة 21 للممسوح أيضاً.
    var showEditTags by remember { mutableStateOf(false) }
    // الجولة 22 (حزمة C): تأكيد إعادة الوسوم الأصلية.
    var showResetConfirm by remember { mutableStateOf(false) }
    val context = LocalContext.current

    // v1.0.16 (P2 الشريحة 2): توليد مصغّر الفيديو كسول عند
    // أول عرض للبطاقة — لا عند مسح MediaStore (قد يحوي حتى
    // 10,000 فيديو) ولا في الشريط الأخير ولا صفوف الطابور.
    // `LaunchedEffect(video.id)` + حارس `artworkUri.isBlank()`
    // + مجموعة الطيران في ViewModel تضمن توليداً واحداً على
    // الأكثر لكل عنصر؛ بعد ضبط `artworkUri` يصير الشرط خطأً
    // فلا يُعاد التوليد.
    // v1.0.17 (514/A1): الشرط يشمل «ملف الغلاف مفقود»
    // (أُخلي/كُنس/مُسح) فيُعاد التوليد كسولاً؛ والمفتاح
    // `(id, artworkUri)` ليعيد التقييم عند تغيّر الغلاف
    // (مسح ذاكرة الغلاف مثلاً — بمفتاح id وحده ما كان
    // التأثير ليعمل أبداً بعد المسح).
    LaunchedEffect(video.id, video.artworkUri) {
        if (video.mediaType == MediaType.VIDEO &&
            (video.artworkUri.isBlank() || artworkCacheFileMissing(video.artworkUri))
        ) {
            viewModel.ensureVideoThumbnail(video)
        }
    }

    ElevatedCard(
        onClick = {
            if (selectionMode) {
                onToggleBulkSelect?.invoke()
            } else {
                onClick()
            }
        },
        colors = CardDefaults.elevatedCardColors(
            containerColor = if (selectionMode && isBulkSelected) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            }
        ),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 2.dp),
        shape = RoundedCornerShape(20.dp),
        modifier = modifier
            .fillMaxWidth()
            .glassCard(RoundedCornerShape(20.dp))
            .testTag("video_item_${video.id}")
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(166.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            ) {
                // v1.0.15 (عيب الأيقونة/الصورة — P1): الصورة
                // المصغّرة المشتركة بدل `if` بلا `else` — فلا يبقى
                // الصندوق فارغاً أبداً؛ التدرّج وزر التشغيل فوقها
                // كما كانا.
                // v1.0.18 (A7): الإطار كاملاً بـ Fit — الصندوق
                // عريض (بعرض الشاشة × 166dp) فـ Crop كان يقصّ
                // الفيديو العمودي شريطاً من وسطه؛ أشرطة
                // letterbox هنا خلفية البطاقة نفسها
                // (surfaceContainerLowest). الشريط الأخير وصفوف
                // التفاصيل مربعة الشكل فتبقى على Crop الافتراضي.
                MediaArtworkThumb(
                    item = video,
                    iconSize = 56.dp,
                    iconTint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                    contentDescription = video.title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit
                )

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.Black.copy(alpha = 0.15f),
                                    Color.Black.copy(alpha = 0.45f)
                                )
                            )
                        )
                )

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
                    shape = CircleShape,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .size(48.dp)
                        .align(Alignment.Center)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = "تشغيل",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }

                if (video.durationMs > 0) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.75f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(10.dp)
                    ) {
                        Text(
                            text = MediaTimeFormatter.formatMs(video.durationMs),
                            color = Color.White,
                            style = MonoTextStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }

                if (selectionMode) {
                    Surface(
                        color = MaterialTheme.colorScheme
                            .surfaceContainerHigh.copy(alpha = 0.9f),
                        shape = CircleShape,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                    ) {
                        Checkbox(
                            checked = isBulkSelected,
                            onCheckedChange = {
                                onToggleBulkSelect?.invoke()
                            },
                            modifier = Modifier
                                .testTag("video_bulk_check_${video.id}")
                        )
                    }
                }

                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.88f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                ) {
                    Text(
                        text = categoryDisplayName(video.category),
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = video.title,
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = video.artistOrDesc,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = if (video.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = "المفضلة",
                        tint = if (video.isFavorite) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("video_menu_${video.id}")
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
                            // v1.0.13 (206): مشاركة الفيديو — الآلية
                            // المشتركة shareMediaItem.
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
                            // v1.0.18 (521): اختيار غلاف يدوي للفيديو.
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
                                // v1.0.18 (521): إزالة الغلاف المخصص —
                                // تظهر فقط حين يكون الغلاف يدوياً.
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
                                // الجولة 13 (حزمة B): إعادة
                                // التحميل بصيغة أخرى — نسخة
                                // إضافية، الحالية كما هي.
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
                                // الجولة 20 (حزمة D، تدقيق 48):
                                // تحرير العنوان والوصف في
                                // المكتبة — الجولة 21: الممسوح أيضاً،
                                // بوسوم يدوية تصمد بعد المسح.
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
                                // الجولة 22 (حزمة C): مسح
                                // اليدوي فقط والعودة للممسوح.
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
                            // v1.0.18 (527): استبعاد الفيديو من المكتبة.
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
                            // v1.0.18 (527): استبعاد مجلد الفيديو كاملاً.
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
                    Toast.makeText(
                        context, "حُفظ التحرير في المكتبة",
                        Toast.LENGTH_SHORT
                    ).show()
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
            text = "سيُمسح التحرير اليدوي من «${video.title}» " +
                "وتعود وسومه الأصلية من المسح/الملف.",
            confirmLabel = "إعادة",
            onConfirm = {
                showResetConfirm = false
                viewModel.resetLibraryTagsToOriginal(
                    MediaType.VIDEO, listOf(video.id)
                )
            },
            onDismiss = { showResetConfirm = false },
            confirmTestTag = "video_reset_confirm"
        )
    }
}

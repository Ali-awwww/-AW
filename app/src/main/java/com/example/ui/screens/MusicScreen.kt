package com.example.ui.screens

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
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
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.media.AlbumGroup
import com.example.media.FolderTree
import com.example.media.buildFolderTree
import com.example.media.effectiveLibraryCategory
import com.example.media.hasManualTags
import com.example.media.queueAddToast
import com.example.media.MediaItemData
import com.example.media.MediaPlayerViewModel
import com.example.media.MediaType
import com.example.media.formatCountWithDurationSuffix
import com.example.media.groupAlbums
import com.example.media.isDownloadedLibraryItem
import com.example.media.isManualArtworkUri
import com.example.media.shareMediaItem
import com.example.media.PlaybackManager
import com.example.media.SleepTimerMode
import com.example.ui.components.BulkSelectionBar
import com.example.ui.components.BulkTagEditDialog
import com.example.ui.components.BulkTagOutcomeBar
import com.example.ui.components.CategoryFilterRow
import com.example.ui.components.ConfirmActionDialog
import com.example.ui.components.EditLibraryTagsDialog
import com.example.ui.components.EqualizerDialog
import com.example.ui.components.LibraryEmptyCard
import com.example.ui.components.LibrarySortMenu
import com.example.ui.components.libraryHeaderCountText
import com.example.ui.components.MediaArtworkThumb
import com.example.ui.components.rememberFabExpanded
import com.example.ui.components.MediaTimeFormatter
import com.example.ui.components.SelectPlaylistDialog
import com.example.ui.components.SleepTimerDialog
import com.example.ui.components.WaveformVisualizer
import com.example.ui.theme.MonoTextStyle
import com.example.ui.theme.glassCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * v1.0.20 (557) — طرق عرض تبويب الموسيقى: أغانٍ مسطحة،
 * أو ألبومات، أو فنانون. حالة محلية فقط (`remember` —
 * تعود إلى «الأغاني» عند مغادرة التبويب)؛ لا تفضيل
 * محفوظ جديد. الألبومات/الفنانون عرضان فرعيان داخل
 * التبويب نفسه — لا تبويب تنقّل سفلي جديد (7 تبويبات
 * كانت ستزحم شريطي التنقل في MainActivity).
 */
private enum class MusicLibraryView {
    SONGS, ALBUMS, PERSON_FOLDER, PLAYLISTS,
    // الجولة 22 (حزمة D): تصفح مجلد هرمي اختياري —
    // عرض إضافي داخل الاستماع، وتبويب «الأغاني»
    // باسمه وبنيته كما هو بقرار علي.
    FOLDERS
}

/**
 * v1.0.20 (557) — مبدّل طرق العرض: ثلاث رقائق على نمط
 * `CategoryFilterRow` (الشكل والألوان نفسها) — «الأغاني
 * | الألبومات | الفنانون». لا `TabRow`/`SegmentedButton`
 * في الشجرة أصلاً، فلا مكوّن جديد كلياً هنا.
 */
@Composable
private fun MusicLibraryViewSwitch(
    currentView: MusicLibraryView,
    onViewSelected: (MusicLibraryView) -> Unit,
    modifier: Modifier = Modifier
) {
    // أربع رقائق: صف قابل للتمرير حتى لا يُقتطع «مجلد
    // الشخص» (ظهر في لقطات الجولة الثانية).
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        listOf(
            MusicLibraryView.SONGS to "الأغاني",
            MusicLibraryView.ALBUMS to "الألبومات",
            MusicLibraryView.PERSON_FOLDER to "مجلد الشخص",
            MusicLibraryView.PLAYLISTS to "القوائم",
            MusicLibraryView.FOLDERS to "المجلدات"
        ).forEach { (view, label) ->
            val isSelected = view == currentView
            FilterChip(
                selected = isSelected,
                onClick = { onViewSelected(view) },
                label = {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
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
                // الجولة 30 (حزمة E): هدف لمس ≥48dp
                // كسائر رقائق التطبيق.
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag(
                        when (view) {
                            MusicLibraryView.SONGS -> "music_view_songs"
                            MusicLibraryView.ALBUMS -> "music_view_albums"
                            MusicLibraryView.PERSON_FOLDER -> "music_view_person_folder"
                            MusicLibraryView.PLAYLISTS -> "music_view_playlists"
                            MusicLibraryView.FOLDERS -> "music_view_folders"
                        }
                    )
            )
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
    // الجولة 19: توسيع مجلد الشخص من الـViewModel فيبقى
    // عند مغادرة العرض والعودة داخل الجلسة.
    val personExpansion by viewModel.personFolderExpansion
        .collectAsState()
    // الجولة 20: توسيع عرض الألبومات من الـViewModel
    // فيبقى عند مغادرة العرض والعودة داخل الجلسة.
    val albumsExpansion by viewModel.albumsExpansion
        .collectAsState()
    // الجولة 22 (حزمة C): عملية الوسوم الجماعية
    // ونتيجتها بشريط تراجع.
    val bulkTagBusy by viewModel.bulkTagBusy.collectAsState()
    val bulkTagOutcome by viewModel.bulkTagOutcome.collectAsState()
    // الجولة 22 (حزمة D): تنقّل تصفح المجلدات من
    // الـViewModel فيبقى عند مغادرة العرض والعودة.
    val folderBrowserPath by viewModel.folderBrowserPath
        .collectAsState()
    val folderIncludeSubfolders by viewModel
        .folderBrowserIncludeSubfolders.collectAsState()
    val folderShowUnknown by viewModel.folderBrowserShowUnknown
        .collectAsState()
    val voiceprintScanState by viewModel.voiceprintScanState.collectAsState()
    val voiceprintEngineAvailable by
        viewModel.voiceprintEngineAvailable.collectAsState()
    val currentPlayingItem by PlaybackManager.currentMediaItem.collectAsState()
    val isPlaying by PlaybackManager.isPlaying.collectAsState()
    val sleepTimerMode by viewModel.sleepTimerMode.collectAsState()
    val sleepSeconds by viewModel.sleepTimerSeconds.collectAsState()
    val isFadeOut by viewModel.isFadeOutEnabled.collectAsState()
    val equalizerState by viewModel.equalizerState.collectAsState()
    // المعادل يتلوّن فقط حين يؤثر فعلاً في الصوت (مفعّل وبضبط غير مسطّح).
    val isEqualizerActive = equalizerState.isEnabled &&
        (equalizerState.currentPresetId != "flat" || equalizerState.bassBoostStrength > 0 ||
            equalizerState.preampGainPercent > 0)

    val recentAudios = remember(history) {
        history.filter { it.item.mediaType == MediaType.AUDIO }
    }

    var showEqualizerDialog by remember { mutableStateOf(false) }
    var showSleepDialog by remember { mutableStateOf(false) }
    // v1.0.20 (557): طريقة عرض التبويب — أغانٍ افتراضياً.
    var musicView by remember {
        mutableStateOf(MusicLibraryView.SONGS)
    }
    // رجوع النظام من عرض فرعي يعود للأغاني لا يخرج
    // من التطبيق (تدقيق P1).
    BackHandler(enabled = musicView != MusicLibraryView.SONGS) {
        musicView = MusicLibraryView.SONGS
    }
    // الجولة 22 (حزمة C): التحديد المتعدد للوسوم
    // الجماعية — مشترك بين الأغاني والألبومات (نوع
    // واحد صوت)، ورجوع النظام يخرج منه أولاً.
    var bulkSelectionMode by remember { mutableStateOf(false) }
    var bulkSelectedIds by remember {
        mutableStateOf<Set<String>>(emptySet())
    }
    var showBulkTagEdit by remember { mutableStateOf(false) }
    var showBulkResetConfirm by remember { mutableStateOf(false) }
    var pendingEditAudio by remember {
        mutableStateOf<MediaItemData?>(null)
    }
    var pendingResetAudio by remember {
        mutableStateOf<MediaItemData?>(null)
    }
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
    // الجولة 4: تجميع الألبومات كان remember على الخيط
    // الرئيسي (231ms لمكتبة 10,000 على VM سريعة، وأبطأ
    // على الهاتف) عند فتح العرض وكل تغيّر بحث أثناءه.
    // الآن على Default كنمط مجلد الشخص/البحث، والسابق
    // يبقى معروضاً حتى يجهز الجديد فلا وميض فارغ.
    // الجولة 33 (حزمة E): null قبل أول تجميع — البدء
    // بقائمة فارغة كان يومض «لا توجد ألبومات بعد»
    // عند أول دخول والمكتبة ممتلئة.
    var albums by remember {
        mutableStateOf<List<AlbumGroup>?>(null)
    }
    // الألبومات من المكتبة كلها لا من نتائج بحث/فئة
    // خفية في هذا العرض (تدقيق P1).
    LaunchedEffect(allAudios, musicView) {
        if (musicView == MusicLibraryView.ALBUMS) {
            albums = withContext(Dispatchers.Default) {
                // الجولة 15 (تدقيق 46): «بدون ألبوم» أخيرة
                // فلا تختفي مقاطع بلا وسم ألبوم من العرض.
                groupAlbums(allAudios, includeUnknown = true)
            }
        }
    }
    // الجولة 22 (حزمة D): شجرة المجلدات تُبنى على
    // Default من المكتبة كلها (لا نتائج بحث خفية في
    // هذا العرض) والسابق يبقى معروضاً حتى يجهز الجديد
    // فلا وميض فارغ — نمط الألبومات نفسه. null قبل
    // أول بناء: الشاشة تقول «جارٍ البناء» بصدق.
    var folderTree by remember { mutableStateOf<FolderTree?>(null) }
    LaunchedEffect(allAudios, musicView) {
        if (musicView == MusicLibraryView.FOLDERS) {
            folderTree = withContext(Dispatchers.Default) {
                buildFolderTree(allAudios)
            }
        }
    }
    var playlistTargetAudio by remember { mutableStateOf<MediaItemData?>(null) }
    // v1.0.18 (521): هدف منتقي الغلاف اليدوي — يُضبَط من
    // قائمة الصف ثم يُطلَق المنتقي؛ النتيجة تعود هنا.
    var manualCoverTargetAudio by remember { mutableStateOf<MediaItemData?>(null) }

    val audioPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let {
            viewModel.importLocalMedia(it, context, isVideo = false)
        }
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
    // الجولة 3: الزر العائم ينكمش لأيقونة عند التمرير
    // للأسفل فلا يحجب الصفوف، ويعود عند الصعود/القمة.
    val listState = rememberLazyListState()
    val fabExpanded = rememberFabExpanded(listState)

    // v1.0.20 (557): إجراءات صفوف المقاطع داخل عرضي
    // الألبومات والفنانين — الإجراءات نفسها في قائمة
    // الأغاني، مكتوبة مرة واحدة هنا وتُمرَّر للعرضين؛
    // والتشغيل وحده مختلف: طابور الألبوم/الفنان بترتيب
    // المقطع، لا المكتبة كلها (`playAudioList`).
    // الجولة 19: موضع الظهور المنقور يعبر من الصف —
    // نسخة مكررة متطابقة في الألبوم لا تقفز لأول ظهور
    // (كان indexOfFirst يحسمها دائماً للأول).
    val playGroupedTrack:
        (MediaItemData, List<MediaItemData>, Int) -> Unit =
        { track, queue, index ->
            viewModel.playAudioList(
                queue,
                if (index in queue.indices &&
                    queue[index].id == track.id
                ) {
                    index
                } else {
                    queue.indexOfFirst { it.id == track.id }
                        .coerceAtLeast(0)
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

    // الجولة 22 (حزمة C): حوارات الوسوم — جماعي
    // بعدّاده، وإعادة جماعية بتأكيد عدّاد، وتحرير/
    // إعادة عنصر واحد.
    if (showBulkTagEdit) {
        BulkTagEditDialog(
            count = bulkSelectedIds.size,
            mediaType = MediaType.AUDIO,
            onDismiss = { showBulkTagEdit = false },
            onApply = { edit ->
                showBulkTagEdit = false
                if (viewModel.applyBulkLibraryTags(
                        MediaType.AUDIO, bulkSelectedIds, edit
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
                "${bulkSelectedIds.size} مقطع وتعود وسومه " +
                "الأصلية من المسح/الملف. العناصر بلا تحرير " +
                "يدوي لا تتغير.",
            confirmLabel = "إعادة ${bulkSelectedIds.size}",
            onConfirm = {
                showBulkResetConfirm = false
                if (viewModel.resetLibraryTagsToOriginal(
                        MediaType.AUDIO, bulkSelectedIds
                    )
                ) {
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
                    Toast.makeText(
                        context, "حُفظ التحرير في المكتبة",
                        Toast.LENGTH_SHORT
                    ).show()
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
            text = "سيُمسح التحرير اليدوي من «${resetAudio.title}» " +
                "وتعود وسومه الأصلية من المسح/الملف.",
            confirmLabel = "إعادة",
            onConfirm = {
                pendingResetAudio = null
                viewModel.resetLibraryTagsToOriginal(
                    MediaType.AUDIO, listOf(resetAudio.id)
                )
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
                val added = viewModel.addItemsToPlaylist(
                    pl.id, listOf(targetAudio)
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
                        created.id, listOf(targetAudio)
                    )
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
                                .background(MaterialTheme.colorScheme.secondaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.MusicNote,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "الاستماع",
                                style = MaterialTheme.typography.titleLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                // v1.0.13 (152): العدد + المدة الإجمالية
                                // لمقاطع القائمة المعروضة. v1.0.16 (245):
                                // مدة مجهولة (صفر) تعني نص العدد وحده.
                                // الجولة 19 (حزمة D، تدقيق 13):
                                // خارج عرض الأغاني المحتوى من
                                // المكتبة كلها (ألبومات/شخص/قوائم)
                                // فالعدّاد منها أيضاً — عدّاد
                                // المفلتر ببحث خفي كان يكذب هناك.
                                text = formatCountWithDurationSuffix(
                                    // الجولة 31 (حزمة E):
                                    // بحث/فئة يخفيان مقاطع —
                                    // «المُعروض من الكل» لا
                                    // المُرشَّح وحده كأنه الكل.
                                    libraryHeaderCountText(
                                        shown = (if (musicView == MusicLibraryView.SONGS) audios else allAudios).size,
                                        total = allAudios.size,
                                        unit = "مقطع صوتي",
                                        filterActive = musicView ==
                                            MusicLibraryView.SONGS &&
                                            (searchQuery.isNotBlank() ||
                                                effectiveLibraryCategory(
                                                    selectedCategory,
                                                    allAudios
                                                ) != "All")
                                    ),
                                    (if (musicView == MusicLibraryView.SONGS) audios else allAudios)
                                        .sumOf { it.durationMs }
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                actions = {
                    FilledTonalIconButton(
                        onClick = onOpenSettings,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        modifier = Modifier.testTag("open_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "الإعدادات",
                            modifier = Modifier.size(19.dp)
                        )
                    }

                    FilledTonalIconButton(
                        onClick = { showSleepDialog = true },
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = if (sleepTimerMode != SleepTimerMode.OFF) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            contentColor = if (sleepTimerMode != SleepTimerMode.OFF) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        ),
                        modifier = Modifier.testTag("music_screen_sleep_timer_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Bedtime,
                            contentDescription = "مؤقت النوم",
                            modifier = Modifier.size(19.dp)
                        )
                    }

                    FilledTonalIconButton(
                        onClick = { showEqualizerDialog = true },
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = if (isEqualizerActive) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            contentColor = if (isEqualizerActive) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        ),
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .testTag("music_screen_equalizer_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.GraphicEq,
                            contentDescription = "معادل الصوت",
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            )

            headerNotice?.invoke()

            // الجولة 22 (حزمة C): شريطا التحديد
            // ونتيجة الوسوم الجماعية فوق المحتوى.
            bulkTagOutcome?.takeIf {
                it.mediaType == MediaType.AUDIO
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
            if (bulkSelectionMode &&
                (musicView == MusicLibraryView.SONGS ||
                    musicView == MusicLibraryView.ALBUMS)
            ) {
                BulkSelectionBar(
                    selectedCount = bulkSelectedIds.size,
                    busy = bulkTagBusy,
                    onSelectAll = {
                        val visible = if (
                            musicView == MusicLibraryView.SONGS
                        ) {
                            audios
                        } else {
                            allAudios
                        }
                        bulkSelectedIds = bulkSelectedIds +
                            visible.map { it.id }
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

            if (musicView == MusicLibraryView.PLAYLISTS) {
                // القوائم داخل الاستماع: شاشتها نفسها بلا
                // ترويسة مكررة، وخارج قائمة الاستماع الكسولة
                // حتى لا تتداخل قائمتان كسولتان.
                MusicLibraryViewSwitch(
                    currentView = musicView,
                    onViewSelected = { musicView = it },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
                PlaylistsScreen(
                    viewModel = viewModel,
                    embedded = true,
                    modifier = Modifier.weight(1f)
                )
            } else if (musicView == MusicLibraryView.ALBUMS) {
                // الجولة 17 (22): الألبومات قائمة كسولة
                // خاصة بها خارج قائمة الاستماع — كانت
                // عنصراً واحداً فيها تُركَّب مقاطع
                // الموسّع كلها دفعة واحدة.
                MusicLibraryViewSwitch(
                    currentView = musicView,
                    onViewSelected = { musicView = it },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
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
                    onExpandedAlbumsChange = { expanded ->
                        viewModel.updateAlbumsExpansion(expanded)
                    },
                    selectionMode = bulkSelectionMode,
                    selectedIds = bulkSelectedIds,
                    onToggleSelect = { toggleBulkSelect(it) },
                    onSelectAlbumTracks = { tracks ->
                        bulkSelectionMode = true
                        bulkSelectedIds = bulkSelectedIds +
                            tracks.map { it.id }
                    },
                    onEditTags = { pendingEditAudio = it },
                    onResetTags = { pendingResetAudio = it },
                    onStartBulkSelect = { track ->
                        bulkSelectionMode = true
                        bulkSelectedIds = bulkSelectedIds + track.id
                    },
                    onImportAudio = {
                        audioPickerLauncher.launch(arrayOf("audio/*"))
                    },
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 16.dp)
                )
            } else if (musicView == MusicLibraryView.FOLDERS) {
                // الجولة 22 (حزمة D): تصفح المجلد الهرمي
                // قائمة كسولة خاصة به خارج قائمة الاستماع
                // كالألبومات ومجلد الشخص.
                MusicLibraryViewSwitch(
                    currentView = musicView,
                    onViewSelected = { musicView = it },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
                FolderBrowserScreen(
                    tree = folderTree,
                    currentPath = folderBrowserPath,
                    onPathChange = { path ->
                        viewModel.updateFolderBrowserPath(path)
                    },
                    includeSubfolders = folderIncludeSubfolders,
                    onIncludeSubfoldersChange = { include ->
                        viewModel
                            .updateFolderBrowserIncludeSubfolders(include)
                    },
                    showUnknown = folderShowUnknown,
                    onShowUnknownChange = { show ->
                        viewModel.updateFolderBrowserShowUnknown(show)
                    },
                    currentPlayingItem = currentPlayingItem,
                    isPlaying = isPlaying,
                    onPlayTrack = playGroupedTrack,
                    onPlayQueue = { queue ->
                        viewModel.playAudioList(queue, 0)
                    },
                    onShuffleQueue = { queue ->
                        viewModel.shufflePlayAudioList(queue)
                    },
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
                )
            } else if (musicView == MusicLibraryView.PERSON_FOLDER) {
                // الجولة 16 (22): مجلد الشخص قائمة كسولة
                // خاصة به خارج قائمة الاستماع — كان عنصراً
                // واحداً فيها تُركَّب مقاطعه كلها دفعة واحدة.
                MusicLibraryViewSwitch(
                    currentView = musicView,
                    onViewSelected = { musicView = it },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
                androidx.compose.runtime.LaunchedEffect(Unit) {
                    viewModel.ensureCoverHashes()
                    viewModel.ensureVoiceprintsLoaded()
                }
                PersonFolderScreen(
                    mediaType = MediaType.AUDIO,
                    expansion = personExpansion[MediaType.AUDIO],
                    onExpansionChange = { expansion ->
                        viewModel.updatePersonFolderExpansion(
                            MediaType.AUDIO, expansion
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 16.dp),
                    result = personFolders,
                    currentPlayingItem = currentPlayingItem,
                    isPlaying = isPlaying,
                    onPlayTrack = { track, tracks, index ->
                        viewModel.playPersonFolderTrack(
                            track, tracks, index
                        )
                    },
                    onShufflePlay = { tracks ->
                        viewModel.shufflePersonFolder(tracks)
                    },
                    onToggleFavorite = toggleGroupedFavorite,
                    onShare = shareGrouped,
                    onAcceptSuggestion = { suggestion ->
                        viewModel.acceptPersonMergeSuggestion(suggestion)
                        Toast.makeText(
                            context,
                            "تم الدمج في «${suggestion.intoName}»",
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
                            "تم دمج المجلد في «$intoName»",
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    onMoveTrackToPerson = { track, intoName ->
                        viewModel.moveTrackToPerson(track, intoName)
                        Toast.makeText(
                            context,
                            "تم نقل المقطع إلى «$intoName»",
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
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                contentPadding = PaddingValues(top = 6.dp, bottom = 148.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        // ترتيب التركيز: العرض والبحث والفرز والمتابعة أولاً،
                        // وإضافة رابط ومسح الجهاز (أداتان ثانويتان) أخيراً.
                        // v1.0.20 (557): مبدّل طرق العرض — أغانٍ /
                        // ألبومات / فنانون — فوق البحث والفرز.
                        MusicLibraryViewSwitch(
                            currentView = musicView,
                            onViewSelected = { musicView = it }
                        )

                        // الجولة 30 (حزمة E): الزر لعرض
                        // الأغاني وحده وبعناصر ظاهرة —
                        // في مجلد الشخص/المجلدات كان
                        // يدخل وضعاً بلا شريط تحديد
                        // (طريق مسدود)، وبقائمة فارغة
                        // لا شيء يُحدَّد.
                        if (!bulkSelectionMode &&
                            musicView == MusicLibraryView.SONGS &&
                            audios.isNotEmpty()
                        ) {
                            // الجولة 22 (حزمة C): دخول
                            // التحديد المتعدد للوسوم
                            // الجماعية من قائمة الأغاني.
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement =
                                    Arrangement.End
                            ) {
                                TextButton(
                                    onClick = {
                                        bulkSelectionMode = true
                                    },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag(
                                            "music_bulk_select_button"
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

                        // توحيد الهدف: أدوات القائمة المسطحة
                        // (بحث/فرز/فئات/متابعة) لعرض الأغاني
                        // وحده — الألبومات ومجلد الشخص والقوائم
                        // تبدأ بمحتواها مباشرة. مسح الجهاز في
                        // الإعدادات (المكتبة)، وإضافة رابط بث في
                        // شاشة التشغيل.
                        if (musicView == MusicLibraryView.SONGS) {

                        // الجولة 3 — طبقات فوق أول مقطع: فئة
                        // واحدة (الكل + فئة) لا تستحق صفاً
                        // كاملاً؛ الفرز ينتقل لصف البحث نفسه
                        // فيسقط صف من الترويسة. فئات حقيقية
                        // متعددة تبقي صف الفرز والفئات كما كان.
                        val hasRealCategories = categories.size > 2
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { viewModel.setAudioSearchQuery(it) },
                            placeholder = {
                                Text(
                                    // الجولة 31 (حزمة E): النص الطويل كان
                                    // يُقتطع «ابحث ف...» بجانب زر الفرز
                                    // حتى بخط عادي — قصير يفي بالسياق
                                    // (عنوان الشاشة «الاستماع»).
                                    text = "ابحث...",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            leadingIcon = {
                                Icon(Icons.Default.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            },
                            trailingIcon = {
                                if (searchQuery.isNotEmpty()) {
                                    IconButton(onClick = { viewModel.setAudioSearchQuery("") }) {
                                        Icon(Icons.Default.Clear, contentDescription = "مسح البحث", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                                focusedBorderColor = MaterialTheme.colorScheme.secondary,
                                unfocusedBorderColor = Color.Transparent,
                                focusedTextColor = MaterialTheme.colorScheme.onSurface,
                                unfocusedTextColor = MaterialTheme.colorScheme.onSurface
                            ),
                            shape = RoundedCornerShape(28.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("search_audio_input")
                        )
                        if (!hasRealCategories) {
                            LibrarySortMenu(
                                currentSort = audioSort,
                                onSortSelected = { viewModel.setAudioSort(it) },
                                ascending = audioSortAscending,
                                onDirectionSelected = {
                                    viewModel.setAudioSortAscending(it)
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
                            // v1.0.20 (557): الفرز للقائمة المسطحة وحدها
                            // — داخل الألبوم الترتيب برقم المقطع دائماً،
                            // فالقائمة تُخفى في عرضي الألبومات والفنانين.
                            if (musicView == MusicLibraryView.SONGS) {
                                LibrarySortMenu(
                                    currentSort = audioSort,
                                    onSortSelected = { viewModel.setAudioSort(it) },
                                    ascending = audioSortAscending,
                                    onDirectionSelected = {
                                        viewModel.setAudioSortAscending(it)
                                    }
                                )
                            }
                            CategoryFilterRow(
                                categories = categories,
                                // الجولة 19 (حزمة D، تدقيق 13):
                                // فئة مختارة اختفت من المكتبة
                                // تعود «الكل» في الفلترة فعلاً
                                // (effectiveLibraryCategory) —
                                // الرقاقة تقول الشيء نفسه بدل
                                // لا رقاقة محددة فوق قائمة كاملة.
                                selectedCategory = effectiveLibraryCategory(
                                    selectedCategory, allAudios
                                ),
                                onCategorySelected = { viewModel.setAudioCategory(it) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        }

                        if (recentAudios.isNotEmpty()) {
                            RecentPlaybackStrip(
                                entries = recentAudios,
                                accentColor = MaterialTheme.colorScheme.secondary,
                                onResume = { viewModel.resumeFromHistory(it) },
                                onClear = { viewModel.clearHistory(MediaType.AUDIO) },
                                clearTypeLabel = "الصوتيات",
                                otherTypeLabel = "الفيديوهات"
                            )
                        }

                        }

                        Spacer(modifier = Modifier.height(2.dp))
                    }
                }

                if (audios.isEmpty() && musicView == MusicLibraryView.SONGS) {
                    item {
                        // الجولة 30 (حزمة E): فراغ ترشيح
                        // (بحث/فئة) والمكتبة ممتلئة كان
                        // يقول «لا مقاطع بعد، استورد» —
                        // الآن سبب صادق وزر مسح بنقرة،
                        // والفراغ الحقيقي زر استيراد.
                        val filteredEmpty = allAudios.isNotEmpty()
                        LibraryEmptyCard(
                            icon = Icons.Default.MusicNote,
                            title = if (filteredEmpty) {
                                "لا نتائج مطابقة"
                            } else {
                                "لا توجد مقاطع صوتية بعد"
                            },
                            subtitle = if (filteredEmpty) {
                                "بحثك أو الفئة المختارة لا يطابق " +
                                    "أي مقطع في مكتبتك"
                            } else {
                                "استورد ملفاتك من الهاتف أو " +
                                    "حمّل من مركز التحميل"
                            },
                            actionLabel = if (filteredEmpty) {
                                "مسح البحث والفئة"
                            } else {
                                "استيراد من الهاتف"
                            },
                            onAction = if (filteredEmpty) {
                                {
                                    viewModel.setAudioSearchQuery("")
                                    viewModel.setAudioCategory("All")
                                }
                            } else {
                                {
                                    audioPickerLauncher.launch(
                                        arrayOf("audio/*")
                                    )
                                }
                            },
                            actionTestTag = "music_empty_action"
                        )
                    }
                }

                when (musicView) {
                    MusicLibraryView.SONGS -> {
                        items(audios, key = { it.id }) { audio ->
                            val isCurrent = currentPlayingItem?.id == audio.id

                            AudioTrackRowItem(
                                audio = audio,
                                isCurrentPlaying = isCurrent && isPlaying,
                                isSelected = isCurrent,
                                onClick = {
                                    viewModel.playAudioList(
                                        audios,
                                        audios.indexOfFirst {
                                            it.id == audio.id
                                        }.coerceAtLeast(0)
                                    )
                                },
                                onToggleFavorite = { viewModel.toggleFavorite(audio) },
                                onPlayNext = {
                                    Toast.makeText(context, queueAddToast(PlaybackManager.addToQueueNext(audio), playNext = true), Toast.LENGTH_SHORT).show()
                                },
                                onAddToQueue = {
                                    Toast.makeText(context, queueAddToast(PlaybackManager.addToQueueEnd(audio), playNext = false), Toast.LENGTH_SHORT).show()
                                },
                                onAddToPlaylist = { playlistTargetAudio = audio },
                                onShare = { shareMediaItem(context, audio) },
                                onRedownload = {
                                    viewModel.beginRedownload(audio)
                                },
                                // v1.0.18 (521): غلاف يدوي.
                                onPickManualArtwork = {
                                    manualCoverTargetAudio = audio
                                    manualCoverPickerLauncher.launch("image/*")
                                },
                                onRemoveManualArtwork = {
                                    viewModel.removeManualArtwork(audio, context) {
                                        Toast.makeText(context, "تمت إزالة الغلاف المخصص", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                // v1.0.18 (527): استبعاد من المكتبة.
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
                                onEditTags = {
                                    pendingEditAudio = audio
                                },
                                onResetTags = {
                                    pendingResetAudio = audio
                                },
                                onStartBulkSelect = {
                                    bulkSelectionMode = true
                                    bulkSelectedIds =
                                        bulkSelectedIds + audio.id
                                },
                                selectionMode = bulkSelectionMode,
                                isBulkSelected =
                                    audio.id in bulkSelectedIds,
                                onToggleBulkSelect = {
                                    toggleBulkSelect(audio)
                                }
                            )
                        }
                    }
                    MusicLibraryView.ALBUMS -> {
                        // يُعرَض خارج هذه القائمة أعلاه.
                    }
                    MusicLibraryView.PLAYLISTS -> {
                        // يُعرَض خارج هذه القائمة أعلاه.
                    }
                    MusicLibraryView.PERSON_FOLDER -> {
                        // يُعرَض خارج هذه القائمة أعلاه.
                    }
                    MusicLibraryView.FOLDERS -> {
                        // يُعرَض خارج هذه القائمة أعلاه.
                    }
                }
            }
            }
        }

        if (musicView != MusicLibraryView.PLAYLISTS) {
        ExtendedFloatingActionButton(
            expanded = fabExpanded,
            onClick = { audioPickerLauncher.launch(arrayOf("audio/*")) },
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            shape = RoundedCornerShape(20.dp),
            elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 4.dp),
            icon = { Icon(Icons.Default.FolderOpen, contentDescription = null) },
            text = { Text("استيراد من الهاتف", style = MaterialTheme.typography.labelLarge) },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = 16.dp)
                .testTag("import_local_audio_button")
        )
        }
    }
}

@Composable
fun AudioTrackRowItem(
    audio: MediaItemData,
    isCurrentPlaying: Boolean,
    isSelected: Boolean,
    // v1.0.20 (557): رقم المقطع داخل الألبوم
    // (0 = لا رقم — قائمة الأغاني المسطحة).
    trackNumber: Int = 0,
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
    // فرز الأشخاص: نقل المقطع إلى شخص آخر (شاشة الأشخاص فقط).
    onMoveToPerson: (() -> Unit)? = null,
    // الجولة 13 (حزمة B): إعادة التحميل بصيغة أخرى
    // (يظهر للمحمَّل فقط؛ null في سياقات بلا ViewModel).
    onRedownload: (() -> Unit)? = null,
    // الجولة 22 (حزمة C): تحرير وسوم العنصر وإعادتها
    // للأصلية وبدء التحديد المتعدد منه — null في
    // سياقات لا تعرضها فلا تظهر بنودها.
    onEditTags: (() -> Unit)? = null,
    onResetTags: (() -> Unit)? = null,
    onStartBulkSelect: (() -> Unit)? = null,
    // وضع التحديد المتعدد: النقرة تبدّل التحديد لا
    // التشغيل، ومربع اختيار يظهر أول الصف.
    selectionMode: Boolean = false,
    isBulkSelected: Boolean = false,
    onToggleBulkSelect: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var menuExpanded by remember { mutableStateOf(false) }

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
                MaterialTheme.colorScheme.secondaryContainer
            } else if (isSelected) {
                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f)
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            }
        ),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = if (isSelected) 3.dp else 1.dp),
        shape = RoundedCornerShape(18.dp),
        modifier = modifier
            .fillMaxWidth()
            .glassCard(RoundedCornerShape(18.dp))
            .testTag("audio_track_${audio.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selectionMode) {
                Checkbox(
                    checked = isBulkSelected,
                    onCheckedChange = {
                        onToggleBulkSelect?.invoke()
                    },
                    modifier = Modifier
                        .testTag("audio_bulk_check_${audio.id}")
                )
            }
            // v1.0.20 (557): رقم المقطع داخل الألبوم —
            // يُعرض فقط عند وجود رقم (> 0)؛ قائمة الأغاني
            // المسطحة لا تعرضه.
            if (trackNumber > 0) {
                Text(
                    text = trackNumber.toString(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.width(22.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                border = if (isSelected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
                modifier = Modifier.size(52.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    // v1.0.15 (عيب الأيقونة/الصورة — P1): الصورة
                    // المصغّرة المشتركة بدل النسخة المحلية؛ طبقة
                    // التشغيل فوقها كما كانت.
                    MediaArtworkThumb(
                        item = audio,
                        iconSize = 26.dp,
                        iconTint = MaterialTheme.colorScheme.secondary,
                        contentDescription = audio.title,
                        modifier = Modifier.fillMaxSize()
                    )

                    if (isCurrentPlaying) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.45f)),
                            contentAlignment = Alignment.Center
                        ) {
                            WaveformVisualizer(isPlaying = true, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = audio.title,
                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = audio.artistOrDesc,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (audio.durationMs > 0) {
                        Text(
                            text = " • ",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            text = MediaTimeFormatter.formatMs(audio.durationMs),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MonoTextStyle.copy(fontSize = 11.sp)
                        )
                    }
                }
            }

            IconButton(
                onClick = onToggleFavorite,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = if (audio.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    contentDescription = "المفضلة",
                    tint = if (audio.isFavorite) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }

            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier
                        // الجولة 33 (حزمة E): كان 40dp —
                        // هدف لمس دون 48dp في صف مشترك
                        // (ألبومات/مجلدات/شخص/قوائم).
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
                        // v1.0.13 (206): مشاركة المقطع — الآلية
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
                        // v1.0.18 (521): اختيار غلاف يدوي للمقطع.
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
                            // الجولة 13 (حزمة B): إعادة
                            // التحميل بصيغة أخرى — نسخة
                            // إضافية، الحالية كما هي.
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
                            // الجولة 22 (حزمة C): تحرير
                            // العنوان والشخص والألبوم —
                            // كان للفيديو والقوائم فقط.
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
                            // الجولة 22 (حزمة C): مسح
                            // اليدوي فقط والعودة للممسوح.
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
                    DropdownMenuItem(
                        // v1.0.18 (527): استبعاد المقطع من المكتبة.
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
                        // v1.0.18 (527): استبعاد مجلد المقطع كاملاً.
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

package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FloatingActionButtonDefaults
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.media.MediaItemData
import com.example.media.canEditLibraryTags
import com.example.media.hasManualTags
import com.example.media.MediaPlayerViewModel
import com.example.media.MediaType
import com.example.media.artworkCacheFileMissing
import com.example.media.formatTotalDurationSuffix
import com.example.media.shareMediaItem
import com.example.media.PlaybackManager
import com.example.media.Playlist
import com.example.media.SMART_MOST_PLAYED_ID
import com.example.media.canManuallyAddToPlaylist
import com.example.media.manualPlaylistAddRejectionNote
import com.example.media.canManuallyRemoveFromPlaylist
import com.example.media.isSmartPlaylistId
import com.example.media.mergeLibraryItems
import com.example.media.libraryItemsNotInPlaylist
import com.example.media.mediaItemKey
import com.example.ui.components.BulkTagOutcomeBar
import com.example.ui.components.ConfirmActionDialog
import com.example.ui.components.EditLibraryTagsDialog
import com.example.ui.components.MediaArtworkThumb
import com.example.ui.components.rememberFabExpanded
import com.example.ui.components.MediaTimeFormatter
import com.example.ui.theme.HighlightContainerAlpha
import com.example.ui.theme.MonoTextStyle

/**
 * الجولة 29 (حزمة E): عدّاد ترويسة القوائم كان يعدّ
 * قوائم الجدول فقط بينما الذكيتان معروضتان فوقها —
 * العدد يطابق البطاقات المعروضة. درز نقي للاختبار.
 */
internal fun displayedPlaylistsCount(
    storedCount: Int,
    smartCount: Int
): Int = storedCount + smartCount

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistsScreen(
    viewModel: MediaPlayerViewModel,
    headerNotice: (@Composable () -> Unit)? = null,
    // داخل الاستماع: بلا ترويسة مكررة (ترويسة الاستماع فوقها).
    embedded: Boolean = false,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val playlists by viewModel.playlists.collectAsState()
    // الجولة 17 (بند 50): القائمتان الذكيتان
    // الافتراضيتان — مشتقتان، لا في جدول القوائم.
    val smartPlaylists by viewModel.smartPlaylists.collectAsState()
    val allVideos by viewModel.allVideos.collectAsState()
    val allAudios by viewModel.allAudios.collectAsState()
    // الجولة 22 (حزمة C): نتيجة إعادة الوسوم من
    // تفاصيل قائمة وتراجعها.
    val bulkTagBusy by viewModel.bulkTagBusy.collectAsState()
    val bulkTagOutcome by viewModel.bulkTagOutcome.collectAsState()
    var selectedPlaylistId by remember { mutableStateOf<String?>(null) }
    // الجولة 3: زر «قائمة جديدة» ينكمش عند التمرير للأسفل.
    val listState = rememberLazyListState()
    val fabExpanded = rememberFabExpanded(listState)
    var showCreateDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<Playlist?>(null) }
    // v1.0.14 (212): قائمة بانتظار تأكيد الحذف — حذف قائمة
    // كاملة كان فورياً بنقرة في القائمة المنسدلة، فتُفقد
    // القائمة بمقاطعها ونقطة استئنافها؛ الحوار المشترك
    // ConfirmActionDialog (نمط البند 183) قبل الحذف.
    var pendingDeletePlaylist by remember { mutableStateOf<Playlist?>(null) }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri: Uri? ->
        treeUri?.let {
            viewModel.importFolderAsPlaylist(it, context)
        }
    }

    val multiFilesPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            viewModel.importMultipleFilesAsPlaylist(uris, context)
        }
    }

    val selectedPlaylist = playlists.find { it.id == selectedPlaylistId }
        ?: smartPlaylists.find { it.id == selectedPlaylistId }

    if (showCreateDialog) {
        CreatePlaylistDialog(
            onDismiss = { showCreateDialog = false },
            onCreate = { name, desc ->
                viewModel.createPlaylist(name, desc)
            }
        )
    }

    renameTarget?.let { target ->
        RenamePlaylistDialog(
            initialName = target.name,
            onDismiss = { renameTarget = null },
            onRename = { newName ->
                viewModel.renamePlaylist(target.id, newName)
                renameTarget = null
            }
        )
    }

    // v1.0.14 (212): حوار تأكيد حذف القائمة الكاملة — يظهر
    // عند اختيار «حذف القائمة» من القائمة المنسدلة، والتأكيد
    // وحده ينفّذ الحذف؛ الإلغاء أو الإغلاق لا يحذف شيئاً.
    pendingDeletePlaylist?.let { target ->
        ConfirmActionDialog(
            title = "حذف القائمة؟",
            text = "سيُحذف «${target.name}» نهائياً مع كل مقاطعها (${target.items.size} مقاطع) ونقطة استئنافها، ولا يمكن التراجع. وتبقى المقاطع نفسها في المكتبة.",
            confirmLabel = "حذف",
            onConfirm = {
                viewModel.deletePlaylist(target.id)
                pendingDeletePlaylist = null
            },
            onDismiss = { pendingDeletePlaylist = null }
        )
    }

    if (selectedPlaylist != null) {
        // الجولة 17 (بند 50): تفاصيل الذكية بنفس
        // الشاشة؛ تشغيلها بلا نقطة استئناف، وإضافتها/
        // إزالتها اليدوية محجوبتان بالبوابة فلا زرّ لهما.
        val isSmart = isSmartPlaylistId(selectedPlaylist.id)
        Column(modifier = modifier) {
        // داخل الاستماع شريط الصوت فوق المحتوى أصلاً
        // في MusicScreen — هنا الفيديو فقط، أو الكل
        // عند الاستقلال، فلا شريطان مكرران.
        bulkTagOutcome?.takeIf {
            !embedded || it.mediaType == MediaType.VIDEO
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
        PlaylistDetailView(
            playlist = selectedPlaylist,
            viewModel = viewModel,
            libraryItems = remember(allAudios, allVideos) { mergeLibraryItems(allAudios, allVideos) },
            onBack = { selectedPlaylistId = null },
            onResume = {
                if (isSmart) {
                    viewModel.playSmartPlaylistFromStart(selectedPlaylist)
                } else {
                    viewModel.resumePlaylist(selectedPlaylist.id)
                }
            },
            onPlayFromStart = {
                if (isSmart) {
                    viewModel.playSmartPlaylistFromStart(selectedPlaylist)
                } else {
                    viewModel.playPlaylistFromStart(selectedPlaylist.id)
                }
            },
            onShufflePlay = {
                if (isSmart) {
                    viewModel.shufflePlaySmartPlaylist(selectedPlaylist)
                } else {
                    viewModel.shufflePlayPlaylist(selectedPlaylist.id)
                }
            },
            onSyncFolder = { viewModel.syncFolderPlaylist(selectedPlaylist.id) },
            onAddItems = { items -> viewModel.addItemsToPlaylist(selectedPlaylist.id, items) },
            onRemoveItem = { item -> viewModel.removeItemFromPlaylist(selectedPlaylist.id, item.mediaType, item.id) },
            onPlayItem = { item, index ->
                if (isSmart) {
                    viewModel.playSmartPlaylistItem(
                        selectedPlaylist, item, index
                    )
                } else {
                    viewModel.playItemInPlaylist(selectedPlaylist.id, item, index)
                }
            },
            onAddToQueueNext = { item -> PlaybackManager.addToQueueNext(item) },
            onToggleFavorite = { viewModel.toggleFavorite(it) },
            // v1.0.14 (206 — بقية): مشاركة المقطع من صف تفاصيل
            // القائمة — الآلية المشتركة shareMediaItem نفسها.
            onShare = { item -> shareMediaItem(context, item) },
            modifier = Modifier.weight(1f)
        )
        }
    } else {
        Box(modifier = modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                if (!embedded) {
                TopAppBar(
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
                                    .background(MaterialTheme.colorScheme.tertiaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "قوائم التشغيل",
                                    style = MaterialTheme.typography.titleLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${displayedPlaylistsCount(playlists.size, smartPlaylists.size)} قائمة",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                )

                }

                headerNotice?.invoke()

                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp),
                    contentPadding = PaddingValues(top = 6.dp, bottom = 148.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            FilledTonalButton(
                                onClick = { folderPickerLauncher.launch(null) },
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 11.dp),
                                modifier = Modifier.heightIn(min = 48.dp)
                                    .weight(1f)
                                    .testTag("import_folder_button")
                            ) {
                                Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("استيراد مجلد", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                            }

                            OutlinedButton(
                                onClick = { multiFilesPickerLauncher.launch(arrayOf("audio/*", "video/*")) },
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 11.dp),
                                modifier = Modifier.heightIn(min = 48.dp)
                                    .weight(1f)
                                    .testTag("import_multiple_files_button")
                            ) {
                                Icon(Icons.Default.LibraryMusic, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("تحديد ملفات", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                            }
                        }
                    }

                    // الجولة 17 (بند 50): الذكيتان أولاً —
                    // «الأكثر تشغيلاً» (عدّها يبدأ من الآن)
                    // و«المضافة حديثاً» (بختم إضافة حقيقي).
                    items(smartPlaylists, key = { it.id }) { playlist ->
                        PlaylistCardItem(
                            playlist = playlist,
                            canEditOrDelete = false,
                            onClick = { selectedPlaylistId = playlist.id },
                            onResume = {
                                viewModel.playSmartPlaylistFromStart(playlist)
                            },
                            onShuffle = {
                                viewModel.shufflePlaySmartPlaylist(playlist)
                            },
                            onRename = {},
                            onSyncFolder = {},
                            onDelete = {}
                        )
                    }

                    items(playlists, key = { it.id }) { playlist ->
                        PlaylistCardItem(
                            playlist = playlist,
                            canEditOrDelete = playlist.id != "fav_playlist" && playlist.id != "downloads_playlist",
                            onClick = { selectedPlaylistId = playlist.id },
                            onResume = { viewModel.resumePlaylist(playlist.id) },
                            onShuffle = { viewModel.shufflePlayPlaylist(playlist.id) },
                            onRename = { renameTarget = playlist },
                            onSyncFolder = { viewModel.syncFolderPlaylist(playlist.id) },
                            onDelete = { pendingDeletePlaylist = playlist }
                        )
                    }
                }
            }

            ExtendedFloatingActionButton(
                expanded = fabExpanded,
                onClick = { showCreateDialog = true },
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                shape = RoundedCornerShape(18.dp),
                elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 4.dp),
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("قائمة جديدة", style = MaterialTheme.typography.labelLarge) },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 16.dp)
                    .testTag("create_playlist_button")
            )
        }
    }
}

@Composable
fun PlaylistCardItem(
    playlist: Playlist,
    canEditOrDelete: Boolean,
    onClick: () -> Unit,
    onResume: () -> Unit,
    onShuffle: () -> Unit,
    onRename: () -> Unit,
    onSyncFolder: () -> Unit,
    onDelete: () -> Unit
) {
    val isFav = playlist.id == "fav_playlist"
    val isSmart = isSmartPlaylistId(playlist.id)
    val accentColor = if (isFav) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
    val containerTint = if (isFav) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.primaryContainer
    val cp = playlist.checkpoint
    var menuExpanded by remember { mutableStateOf(false) }
    // v1.0.17 (252): غلاف البطاقة = غلاف أول مقطع فيها يحمل
    // غلافاً حقيقياً، عبر `MediaArtworkThumb` المشترك؛ بلا
    // غلاف في أي مقطع يبقى صندوق الأيقونة كما كان.
    // الذكية بهويتها الأيقونية دائماً — غلاف أول مقطع
    // فيها يتغير مع الاشتقاق فلا يعرّفها.
    val coverItem = if (isSmartPlaylistId(playlist.id)) {
        null
    } else {
        playlist.items.firstOrNull { it.artworkUri.isNotBlank() }
    }

    ElevatedCard(
        onClick = onClick,
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 2.dp),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("playlist_card_${playlist.id}")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (coverItem != null) {
                    MediaArtworkThumb(
                        item = coverItem,
                        iconSize = 28.dp,
                        iconTint = accentColor,
                        contentDescription = null,
                        modifier = Modifier
                            .size(54.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(containerTint.copy(alpha = 0.7f))
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(containerTint.copy(alpha = 0.7f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = when {
                                isFav -> Icons.Default.Favorite
                                playlist.id == SMART_MOST_PLAYED_ID ->
                                    Icons.AutoMirrored.Filled.TrendingUp
                                isSmart -> Icons.Default.History
                                else ->
                                    Icons.AutoMirrored.Filled.PlaylistPlay
                            },
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.width(14.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = playlist.name,
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    // الوصف فقط إن وُجد — سطر العدد أدناه يقول
                    // «N مقاطع» فلا يتكرر العدد مرتين في البطاقة.
                    if (playlist.description.isNotBlank()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = playlist.description,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        // v1.0.13 (152): العدد + المدة الإجمالية
                        // لمقاطع القائمة.
                        text = if (playlist.sourceTreeUri != null) {
                            "${playlist.items.size} مقاطع${formatTotalDurationSuffix(playlist.items.sumOf { it.durationMs })} • متزامنة"
                        } else {
                            "${playlist.items.size} مقاطع${formatTotalDurationSuffix(playlist.items.sumOf { it.durationMs })}"
                        },
                        color = accentColor,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold
                    )
                }

                // الجولة 17: لا زر قائمة بلا أي إجراء —
                // «الأكثر تشغيلاً» الفارغة (والمفضلة
                // الفارغة) كانت تفتح قائمة خالية.
                if (playlist.items.isNotEmpty() ||
                    playlist.sourceTreeUri != null ||
                    canEditOrDelete
                ) {
                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.testTag(
                            "playlist_menu_${playlist.id}"
                        )
                    ) {
                        Icon(Icons.Default.MoreVert, contentDescription = "خيارات القائمة", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        if (playlist.items.isNotEmpty()) {
                            DropdownMenuItem(
                                text = { Text("تشغيل عشوائي") },
                                leadingIcon = { Icon(Icons.Default.Shuffle, null, tint = MaterialTheme.colorScheme.primary) },
                                onClick = {
                                    menuExpanded = false
                                    onShuffle()
                                }
                            )
                        }
                        if (playlist.sourceTreeUri != null) {
                            DropdownMenuItem(
                                text = { Text("مزامنة المجلد الآن") },
                                leadingIcon = { Icon(Icons.Default.Sync, null, tint = MaterialTheme.colorScheme.primary) },
                                onClick = {
                                    menuExpanded = false
                                    onSyncFolder()
                                }
                            )
                        }
                        if (canEditOrDelete) {
                            DropdownMenuItem(
                                text = { Text("إعادة تسمية") },
                                leadingIcon = { Icon(Icons.Default.Edit, null, tint = MaterialTheme.colorScheme.secondary) },
                                onClick = {
                                    menuExpanded = false
                                    onRename()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("حذف القائمة", color = MaterialTheme.colorScheme.tertiary) },
                                leadingIcon = { Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.tertiary) },
                                onClick = {
                                    menuExpanded = false
                                    onDelete()
                                }
                            )
                        }
                    }
                }
                }
            }

            if (cp != null && playlist.items.isNotEmpty()) {
                val progress = if (cp.durationMs > 0) {
                    (cp.positionMs.toFloat() / cp.durationMs.toFloat()).coerceIn(0f, 1f)
                } else 0f

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 14.dp)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Bookmark,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Column {
                                    Text(
                                        text = "نقطة التوقف: ${cp.trackTitle}",
                                        color = MaterialTheme.colorScheme.onSurface,
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "عند ${MediaTimeFormatter.formatMs(cp.positionMs)}",
                                        color = MaterialTheme.colorScheme.primary,
                                        style = MonoTextStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(8.dp))

                            FilledTonalButton(
                                onClick = onResume,
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.heightIn(min = 48.dp).testTag("resume_button_${playlist.id}")
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("استئناف", style = MaterialTheme.typography.labelMedium)
                            }
                        }

                        if (cp.durationMs > 0) {
                            Spacer(modifier = Modifier.height(8.dp))
                            LinearProgressIndicator(
                                progress = { progress },
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.outlineVariant,
                                strokeCap = StrokeCap.Round,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PlaylistDetailView(
    playlist: Playlist,
    viewModel: MediaPlayerViewModel,
    libraryItems: List<MediaItemData>,
    onBack: () -> Unit,
    onResume: () -> Unit,
    onPlayFromStart: () -> Unit,
    onShufflePlay: () -> Unit,
    onSyncFolder: () -> Unit,
    onAddItems: (List<MediaItemData>) -> Unit,
    onRemoveItem: (MediaItemData) -> Unit,
    onPlayItem: (MediaItemData, Int) -> Unit,
    onAddToQueueNext: (MediaItemData) -> Unit,
    onToggleFavorite: (MediaItemData) -> Unit,
    onShare: (MediaItemData) -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler { onBack() }
    val cp = playlist.checkpoint
    var showAddFromLibraryDialog by remember { mutableStateOf(false) }
    // v1.0.12 (182): المقطع الجاري يُجمَع كحالة (collectAsState)
    // لا يُقرأ مباشرةً من .value — القراءة المباشرة لا تعيد
    // التركيب عند تغيّر المقطع فكان التمييز عالقاً على المقطع
    // القديم. (collectAsState مستورَدة أصلاً في هذا الملف.)
    val currentPlaying by PlaybackManager.currentMediaItem.collectAsState()
    // v1.0.12 (183): عنصر بانتظار تأكيد الإزالة — الإزالة
    // كانت فورية بلا تأكيد ولا تراجع. حوار التأكيد وحده
    // يكفي (نمط حوار حذف التنزيل في DownloaderScreen)؛
    // لا تراجع (Snackbar) معه حتى لا تتعارض آليتان.
    var pendingRemoveItem by remember { mutableStateOf<MediaItemData?>(null) }
    // الجولة 20 (حزمة D، تدقيق 48): عنصر بانتظار تحرير
    // وسومه — الجولة 21: الممسوح أيضاً (وسوم يدوية تصمد بعد المسح).
    var pendingEditItem by remember { mutableStateOf<MediaItemData?>(null) }
    // الجولة 22 (حزمة C): عنصر بانتظار تأكيد إعادة
    // وسومه الأصلية.
    var pendingResetItem by remember { mutableStateOf<MediaItemData?>(null) }
    val editContext = androidx.compose.ui.platform.LocalContext.current

    // v1.0.14: حوار الإزالة صار يستخدم الحوار المشترك
    // ConfirmActionDialog (النمط نفسه، بلا تكرار) — السلوك
    // كما كان في v1.0.12 (183): الإزالة من القائمة فقط،
    // والمقطع يبقى في المكتبة.
    if (pendingRemoveItem != null) {
        ConfirmActionDialog(
            title = "إزالة من القائمة؟",
            text = "سيُزال «${pendingRemoveItem!!.title}» من قائمة «${playlist.name}» فقط، ويبقى في المكتبة.",
            confirmLabel = "إزالة",
            onConfirm = {
                onRemoveItem(pendingRemoveItem!!)
                pendingRemoveItem = null
            },
            onDismiss = { pendingRemoveItem = null }
        )
    }

    pendingEditItem?.let { editItem ->
        EditLibraryTagsDialog(
            item = editItem,
            onDismiss = { pendingEditItem = null },
            onSave = { edit ->
                pendingEditItem = null
                if (viewModel.editLibraryItemTags(editItem, edit)) {
                    android.widget.Toast.makeText(
                        editContext, "حُفظ التحرير في المكتبة",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            },
            onResetOriginal = {
                pendingEditItem = null
                pendingResetItem = editItem
            }
        )
    }

    pendingResetItem?.let { resetItem ->
        ConfirmActionDialog(
            title = "إعادة للوسوم الأصلية؟",
            text = "سيُمسح التحرير اليدوي من «${resetItem.title}» " +
                "وتعود وسومه الأصلية من المسح/الملف.",
            confirmLabel = "إعادة",
            onConfirm = {
                pendingResetItem = null
                viewModel.resetLibraryTagsToOriginal(
                    resetItem.mediaType, listOf(resetItem.id)
                )
            },
            onDismiss = { pendingResetItem = null },
            confirmTestTag = "playlist_reset_confirm"
        )
    }

    if (showAddFromLibraryDialog) {
        AddFromLibrarySheet(
            // الجولة 4: مجموعة معرّفات بدل فحص قائمة داخل
            // فلتر (مكتبة × قائمة تربيعي على الخيط الرئيسي
            // عند فتح الحوار)، محفوظة فلا يعاد حسابها مع
            // كل إعادة تركيب.
            availableItems = remember(libraryItems, playlist.items) {
                libraryItemsNotInPlaylist(libraryItems, playlist.items)
            },
            onDismiss = { showAddFromLibraryDialog = false },
            onConfirm = { chosen ->
                onAddItems(chosen)
                showAddFromLibraryDialog = false
            }
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 16.dp, bottom = 140.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalIconButton(
                        onClick = onBack,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        )
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "رجوع"
                        )
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = playlist.name,
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            // v1.0.13 (152): العدد + المدة الإجمالية
                            // لمقاطع القائمة في رأس التفاصيل.
                            text = "${playlist.items.size} مقاطع${formatTotalDurationSuffix(playlist.items.sumOf { it.durationMs })}",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall
                        )
                        // الجولة 17 (بند 50): وصف القائمة في
                        // تفاصيلها — للذكية يقول حدّ بياناتها
                        // بصدق («عدّ التشغيل يبدأ من الآن»).
                        if (playlist.description.isNotBlank()) {
                            Text(
                                text = playlist.description,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (playlist.sourceTreeUri != null) {
                        FilledTonalIconButton(onClick = onSyncFolder) {
                            Icon(Icons.Default.Sync, contentDescription = "مزامنة المجلد", tint = MaterialTheme.colorScheme.primary)
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                    }

                    // «التحميلات»/المتزامنة لا تقبلان إضافة
                    // يدوية تخالف طبيعتهما (تدقيق P1).
                    if (canManuallyAddToPlaylist(playlist)) {
                    FilledTonalIconButton(
                        onClick = { showAddFromLibraryDialog = true },
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                        ),
                        modifier = Modifier.testTag("playlist_add_from_library_button")
                    ) {
                        Icon(Icons.Default.LibraryAdd, contentDescription = "إضافة من المكتبة")
                    }
                    }
                }

                if (playlist.items.isNotEmpty()) {
                    if (cp != null) {
                        ElevatedCard(
                            colors = CardDefaults.elevatedCardColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = HighlightContainerAlpha)
                            ),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.Bookmark,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "نقطة التوقف: ${cp.trackTitle}",
                                        color = MaterialTheme.colorScheme.onSurface,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = "عند ${MediaTimeFormatter.formatMs(cp.positionMs)}",
                                    color = MaterialTheme.colorScheme.primary,
                                    style = MonoTextStyle.copy(fontSize = 12.sp)
                                )

                                Spacer(modifier = Modifier.height(12.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(
                                        onClick = onResume,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("playlist_resume")
                                    ) {
                                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("استئناف", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                                    }

                                    // الجولة 15 (تدقيق 38): «تشغيل
                                    // الكل» حاضرة حتى مع نقطة
                                    // توقف — بدء القائمة من أولها
                                    // لا يختفي خلف الاستئناف.
                                    FilledTonalButton(
                                        onClick = onPlayFromStart,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("playlist_play_all")
                                    ) {
                                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            "تشغيل الكل",
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 1
                                        )
                                    }
                                    FilledTonalIconButton(
                                        onClick = onShufflePlay,
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("playlist_shuffle")
                                    ) {
                                        Icon(Icons.Default.Shuffle, contentDescription = "تشغيل عشوائي")
                                    }
                                }
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = onPlayFromStart,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("playlist_play_all")
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("تشغيل الكل", style = MaterialTheme.typography.labelLarge)
                            }
                            FilledTonalButton(
                                onClick = onShufflePlay,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("playlist_shuffle")
                            ) {
                                Icon(Icons.Default.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("تشغيل عشوائي", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        }

        if (playlist.items.isEmpty()) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(48.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "القائمة فارغة حالياً",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        // الجولة 29 (حزمة E): البطاقة الفارغة
                        // كانت طريقاً مسدوداً — الإضافة أيقونة
                        // ترويسة فقط بلا شرح. الآن زر صريح
                        // داخلها، أو سبب صادق لقائمة لا تقبل
                        // إضافة يدوية (تحميلات/ذكية/متزامنة).
                        val rejectionNote =
                            manualPlaylistAddRejectionNote(playlist)
                        if (rejectionNote == null) {
                            Spacer(modifier = Modifier.height(12.dp))
                            FilledTonalButton(
                                onClick = {
                                    showAddFromLibraryDialog = true
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag(
                                        "playlist_empty_add_button"
                                    )
                            ) {
                                Icon(
                                    Icons.Default.LibraryAdd,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("إضافة من المكتبة")
                            }
                        } else {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = rejectionNote,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                                style = MaterialTheme.typography
                                    .bodySmall
                            )
                        }
                    }
                }
            }
        }

        itemsIndexed(playlist.items, key = { index, item -> "${index}_${item.id}" }) { index, item ->
            val isCheckpointTrack = cp?.trackId == item.id
            val isSelected = currentPlaying?.id == item.id

            // v1.0.17 (O6): فيديو يعيش في قائمة تشغيل فقط (سابق
            // لـ v1.0.16) لا يمرّ بمحفّز بطاقة الفيديوهات أبداً
            // فيبقى بأيقونة Videocam — صف التفاصيل محفّز ثانٍ
            // بالشرط نفسه (بلا غلاف، أو ملف غلافه مفقود —
            // 514/A1). المفتاح `(id, artworkUri)` ليعيد التقييم
            // عند تغيّر الغلاف (مسح ذاكرة الغلاف مثلاً)؛ بعد
            // التوليد يصير الشرط خطأً فلا حلقة.
            LaunchedEffect(item.id, item.artworkUri) {
                if (item.mediaType == MediaType.VIDEO &&
                    (item.artworkUri.isBlank() || artworkCacheFileMissing(item.artworkUri))
                ) {
                    viewModel.ensureVideoThumbnail(item)
                }
            }

            Column {
                var menuExpanded by remember(item.id) { mutableStateOf(false) }
                if (isCheckpointTrack) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Bookmark,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }

                ElevatedCard(
                    onClick = { onPlayItem(item, index) },
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = HighlightContainerAlpha)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
                        }
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(
                                1.dp,
                                if (item.mediaType == MediaType.VIDEO) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                } else {
                                    MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)
                                }
                            ),
                            modifier = Modifier.size(44.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                // v1.0.15 (عيب الأيقونة/الصورة — P1):
                                // الصورة المصغّرة المشتركة بدل الأيقونة
                                // وحدها — فيظهر غلاف الألبوم إن وُجد.
                                MediaArtworkThumb(
                                    item = item,
                                    iconSize = 22.dp,
                                    iconTint = if (item.mediaType == MediaType.VIDEO) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                                    contentDescription = null,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(12.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${item.artistOrDesc}",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        // صف هادئ: المفضلة ظاهرة، وبقية الإجراءات
                        // (تشغيل تالياً/مشاركة/إزالة) في قائمة خيارات —
                        // النمط نفسه في صفوف الموسيقى والفيديو.
                        IconButton(onClick = { onToggleFavorite(item) }, modifier = Modifier.size(48.dp)) {
                            Icon(
                                imageVector = if (item.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                contentDescription = "المفضلة",
                                tint = if (item.isFavorite) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        Box {
                            IconButton(
                                onClick = { menuExpanded = true },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    Icons.Default.MoreVert,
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
                                        Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                    },
                                    onClick = {
                                        menuExpanded = false
                                        onAddToQueueNext(item)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("مشاركة", style = MaterialTheme.typography.bodyMedium) },
                                    leadingIcon = {
                                        Icon(Icons.Default.Share, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                    },
                                    onClick = {
                                        menuExpanded = false
                                        onShare(item)
                                    }
                                )
                                if (canEditLibraryTags(item)) {
                                    DropdownMenuItem(
                                        text = { Text("تحرير العنوان والوسوم", style = MaterialTheme.typography.bodyMedium) },
                                        leadingIcon = {
                                            Icon(Icons.Default.Edit, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                        },
                                        onClick = {
                                            menuExpanded = false
                                            pendingEditItem = item
                                        }
                                    )
                                }
                                if (hasManualTags(item)) {
                                    DropdownMenuItem(
                                        // الجولة 22 (حزمة C):
                                        // مسح اليدوي فقط
                                        // والعودة للممسوح.
                                        text = { Text("إعادة للوسوم الأصلية", style = MaterialTheme.typography.bodyMedium) },
                                        leadingIcon = {
                                            Icon(Icons.Default.Refresh, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                        },
                                        onClick = {
                                            menuExpanded = false
                                            pendingResetItem = item
                                        }
                                    )
                                }
                                if (playlist.id != "fav_playlist" &&
                                    canManuallyRemoveFromPlaylist(playlist)
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("إزالة من القائمة", style = MaterialTheme.typography.bodyMedium) },
                                        leadingIcon = {
                                            Icon(Icons.Default.RemoveCircleOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                                        },
                                        onClick = {
                                            menuExpanded = false
                                            pendingRemoveItem = item
                                        }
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

/**
 * الجولة 4 — درز بحث ورقة «إضافة من المكتبة» النقي:
 * العنوان أو الوصف/الشخص، بلا حساسية حالة؛ استعلام فارغ
 * يعيد الكل كما كان. مكتبة آلاف بلا بحث كانت تمريراً
 * لا نهائياً للوصول لمقطع واحد.
 */
internal fun filterAddFromLibraryItems(
    items: List<MediaItemData>,
    query: String
): List<MediaItemData> {
    // الجولة 20 (حزمة D): البحث نفسه في شاشتي المكتبة —
    // توحيد عربي (همزات/تاء) ويشمل الألبوم والقناة
    // والمجلد؛ كان احتواءً خاماً في العنوان والوصف فقط
    // فبحث «الايمان» لا يجد «الإيمان» هنا ويجده هناك.
    val tokens = com.example.media.librarySearchTokens(query)
    if (tokens.isEmpty()) return items
    return com.example.media.LibrarySearchIndex(items).filter(tokens)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddFromLibrarySheet(
    availableItems: List<MediaItemData>,
    onDismiss: () -> Unit,
    onConfirm: (List<MediaItemData>) -> Unit
) {
    // الجولة 4: مجموعة لا قائمة — فحص العضوية لكل صف
    // معروض كان خطياً بعدد المحدد.
    // مهمة 1565: الهوية مركّبة (نوع+معرّف) عبر mediaItemKey
    // لا المعرّف وحده — صوت وفيديو بنفس المعرّف كانا
    // يتشاركان مفتاح الصف والتحديد والعدّ، فتحديد أحدهما
    // يضيف الاثنين والعدّ يقول 1.
    var selectedKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var searchQuery by remember { mutableStateOf("") }
    // الجولة 5: الفلتر على Default لا الرئيسي (نمط بحث
    // الشاشات الرئيسية) — مكتبة آلاف مع كل ضغطة حرف كانت
    // على خيط الواجهة. السابق يبقى معروضاً حتى يجهز الجديد.
    var visibleItems by remember(availableItems) {
        mutableStateOf(availableItems)
    }
    // الجولة 23 (أداء): فهرس البحث يُبنى مرة واحدة
    // عند تغيّر القائمة (خلفياً)، لا من جديد مع كل
    // حرف — كان بناء الفهرس نفسه هو كلفة كل ضغطة.
    var searchIndex by remember(availableItems) {
        mutableStateOf<com.example.media.LibrarySearchIndex?>(null)
    }
    androidx.compose.runtime.LaunchedEffect(availableItems) {
        searchIndex = kotlinx.coroutines.withContext(
            kotlinx.coroutines.Dispatchers.Default
        ) {
            com.example.media.LibrarySearchIndex(availableItems)
        }
    }
    androidx.compose.runtime.LaunchedEffect(
        availableItems, searchQuery, searchIndex
    ) {
        val tokens = com.example.media.librarySearchTokens(searchQuery)
        visibleItems = when {
            tokens.isEmpty() -> availableItems
            searchIndex != null -> kotlinx.coroutines.withContext(
                kotlinx.coroutines.Dispatchers.Default
            ) {
                searchIndex!!.filter(tokens)
            }
            // الفهرس لم يجهز بعد: السابق يبقى معروضاً،
            // والأثر يعيد العمل فور جهوزه.
            else -> visibleItems
        }
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = { BottomSheetDefaults.DragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.75f)
                .padding(horizontal = 20.dp)
                .padding(bottom = 16.dp)
                .navigationBarsPadding()
        ) {
            Text("إضافة مقاطع من المكتبة", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
            Spacer(modifier = Modifier.height(12.dp))

            // الجولة 4: بحث فوري — مكتبة آلاف بلا بحث كانت
            // تمريراً لا نهائياً. التحديد يبقى محفوظاً ولو
            // اختفى المقطع من نتائج البحث الحالي.
            if (availableItems.isNotEmpty()) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("ابحث بالعنوان أو الشخص..") },
                    leadingIcon = {
                        Icon(
                            Icons.Default.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    // الجولة 31 (حزمة E): مسح بنقرة كبحثي
                    // الاستماع والتشغيل — كان الحقل الوحيد
                    // بلا مسح، وفراغه بلا طريق خروج صريح.
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { searchQuery = "" },
                                modifier = Modifier.testTag(
                                    "add_from_library_clear_search"
                                )
                            ) {
                                Icon(
                                    Icons.Default.Clear,
                                    contentDescription = "مسح البحث",
                                    tint = MaterialTheme.colorScheme
                                        .onSurfaceVariant
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.tertiary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                        focusedTextColor = MaterialTheme.colorScheme.onSurface,
                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("add_from_library_search")
                )
                Spacer(modifier = Modifier.height(12.dp))
            }

            if (availableItems.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "لا توجد مقاطع إضافية متاحة في المكتبة حالياً",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            } else if (visibleItems.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment =
                            Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "لا نتائج مطابقة لبحثك",
                            color = MaterialTheme.colorScheme
                                .onSurfaceVariant,
                            style = MaterialTheme.typography
                                .bodyMedium
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        FilledTonalButton(
                            onClick = { searchQuery = "" },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag(
                                    "add_from_library_empty_clear"
                                )
                        ) {
                            Text("مسح البحث")
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(visibleItems, key = { mediaItemKey(it) }) { item ->
                        val itemKey = mediaItemKey(item)
                        val isChecked = itemKey in selectedKeys
                        Surface(
                            color = if (isChecked) {
                                MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainer
                            },
                            shape = MaterialTheme.shapes.medium,
                            border = if (isChecked) BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary) else null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.medium)
                                .clickable {
                                    selectedKeys = if (isChecked) {
                                        selectedKeys - itemKey
                                    } else {
                                        selectedKeys + itemKey
                                    }
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // v1.0.15 (عيب الأيقونة/الصورة — P1):
                                // أيقونة النوع في أول الصف — فلا تبقى
                                // الصفوف نصاً بلا أيقونة. (حارس التفاف
                                // النص: العنوان يحتفظ بـ weight(1f) مع
                                // maxLines=1 وEllipsis كما كان.)
                                Icon(
                                    imageVector = if (item.mediaType == MediaType.VIDEO) Icons.Default.Videocam else Icons.Default.MusicNote,
                                    contentDescription = null,
                                    tint = if (item.mediaType == MediaType.VIDEO) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Icon(
                                    imageVector = if (isChecked) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank,
                                    contentDescription = null,
                                    tint = if (isChecked) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.heightIn(min = 48.dp).weight(1f)
                ) {
                    Text("إلغاء", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Button(
                    onClick = {
                        onConfirm(availableItems.filter { mediaItemKey(it) in selectedKeys })
                    },
                    enabled = selectedKeys.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.tertiary,
                        contentColor = MaterialTheme.colorScheme.onTertiary
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.heightIn(min = 48.dp).weight(1f)
                ) {
                    Text("إضافة (${selectedKeys.size})", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun CreatePlaylistDialog(
    onDismiss: () -> Unit,
    onCreate: (name: String, desc: String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }

    // v1.0.16 (البند 243): هجرة إلى الحوار المشترك — الحقلان
    // في فتحة `content`، والتأكيد بحارس المرة الواحدة فلا
    // تنشئ النقرة المزدوجة قائمتين بالاسم نفسه. فحص الاسم
    // الفارغ يسبق الحارس (`isConfirmEnabled`).
    ConfirmActionDialog(
        title = "قائمة تشغيل جديدة",
        confirmLabel = "إنشاء",
        onConfirm = {
            if (name.isNotBlank()) {
                onCreate(name.trim(), desc.trim())
                onDismiss()
            }
        },
        onDismiss = onDismiss,
        confirmColor = MaterialTheme.colorScheme.primary,
        isConfirmEnabled = name.isNotBlank(),
        confirmTestTag = "submit_playlist_button",
        content = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("اسم القائمة") },
                    placeholder = { Text("مثال: مفضلاتي أو دروس صوتية") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.tertiary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                        focusedTextColor = MaterialTheme.colorScheme.onSurface,
                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("playlist_name_input")
                )

                OutlinedTextField(
                    value = desc,
                    onValueChange = { desc = it },
                    label = { Text("وصف القائمة (اختياري)") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.tertiary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                        focusedTextColor = MaterialTheme.colorScheme.onSurface,
                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    )
}

/**
 * الجولة 31 (حزمة E): حفظ إعادة التسمية باسم فارغ
 * كان زراً حياً لا يفعل شيئاً — معطَّل بصدق كحوار
 * إنشاء القائمة. درز نقي (حوار AlertDialog بحقل نص
 * لا يهدأ تحت Robolectric فلا اختبار واجهة له).
 */
internal fun renamePlaylistConfirmEnabled(
    name: String
): Boolean = name.isNotBlank()

@Composable
internal fun RenamePlaylistDialog(
    initialName: String,
    onDismiss: () -> Unit,
    onRename: (String) -> Unit
) {
    var name by remember { mutableStateOf(initialName) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.extraLarge,
        title = {
            Text(
                text = "إعادة تسمية القائمة",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("الاسم الجديد") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                    focusedTextColor = MaterialTheme.colorScheme.onSurface,
                    unfocusedTextColor = MaterialTheme.colorScheme.onSurface
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("rename_playlist_input")
            )
        },
        confirmButton = {
            Button(
onClick = { onRename(name.trim()) },
                enabled = renamePlaylistConfirmEnabled(name),
                shape = RoundedCornerShape(14.dp),
modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("rename_playlist_confirm")
) {
                Text("حفظ", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss,
modifier = Modifier.heightIn(min = 48.dp)
) {
                Text("إلغاء", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    )
}

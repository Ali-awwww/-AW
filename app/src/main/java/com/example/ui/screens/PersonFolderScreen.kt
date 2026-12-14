package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMerge
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.media.AlbumAssignReason
import com.example.media.AlbumTrackAssignment
import com.example.media.MediaItemData
import com.example.media.MediaType
import com.example.media.PersonFolderConfidence
import com.example.media.PersonFolderExpansion
import com.example.media.PersonFolderGroup
import com.example.media.PersonFolderResult
import com.example.media.PersonMergeSuggestion
import com.example.media.SpeakerAlbumMergeSuggestion
import com.example.media.SpeakerAlbumView
import com.example.media.SpeakerAlbumsResult
import com.example.media.VoiceprintScanUiState
import com.example.media.formatCountWithDurationSuffix
import com.example.media.stripMediaExtension
import com.example.ui.components.MediaArtworkThumb
import com.example.ui.components.MediaTimeFormatter

/**
 * «مجلد الشخص» — قسم يجمع مقاطع الشخص ذاته صوتاً وفيديو.
 * الجولة 13 (حزمة A): الأساس بصمة صوت المتحدث على
 * الجهاز (نحو 10 ألبومات + «غير مصنّف» عند الشك،
 * اقتراح قبول/رفض، نقل بضغطة يتعلّم، سبب صادق على كل
 * مقطع)؛ وقبل المسح أو على جهاز بلا محرك بصمة يبقى
 * الفرز بالاسم والقناة والصورة سقوطاً كما كان.
 * الجولة 16 (تدقيق 22): قائمة كسولة خاصة به — البطاقات
 * والمقاطع الموسّعة عناصر مستقلة بمفاتيح ثابتة، فشخص
 * بآلاف المقاطع لا يُركَّب دفعة واحدة عند التوسيع،
 * وحالة «موسّع» بمفتاح المجموعة/الألبوم لا بموضعها
 * فلا تنتقل لشخص آخر بعد إعادة التجميع. المضيفة تعطيه
 * ارتفاعها (weight) خارج قائمتها الكسولة فلا تداخل.
 * الجولة 18 (حزمة B): مفاتيح المقاطع بترتيب ظهور
 * المعرّف لا بالموضع المطلق (إدراج مقطع في الأعلى لا
 * يبدّل هوية الصفوف ولا حالتها)، وحالة التوسيع
 * محفوظة عبر التدوير وموت العملية بمفتاح الشخص،
 * ونقرة نسخة مكررة متطابقة تمرّر موضع ظهورها المنقور
 * فلا تقفز لأول ظهور (باقي الجولة 15).
 * الجولة 19 (عيب علي 2026-12-13 + باقي 18): ألبومات
 * الصوت وألبومات الفيديو منفصلة بوضوح — وسم نوع على
 * كل بطاقة ومقدمة بنوع العرض، والتجميع نفسه لا يخلط
 * النوعين؛ وحالة التوسيع مرفوعة للـViewModel
 * ([expansion]) فتبقى عند مغادرة العرض والعودة
 * داخل الجلسة، لا عند التدوير وحده.
 */
@Composable
fun PersonFolderScreen(
    result: PersonFolderResult,
    currentPlayingItem: MediaItemData?,
    isPlaying: Boolean,
    // الجولة 18: الموضع الثالث موضع الظهور المنقور —
    // نسخة مكررة متطابقة تُشغَّل من ظهورها لا الأول.
    onPlayTrack: (MediaItemData, List<MediaItemData>, Int) -> Unit,
    onShufflePlay: (List<MediaItemData>) -> Unit,
    onToggleFavorite: (MediaItemData) -> Unit,
    onShare: (MediaItemData) -> Unit,
    onAcceptSuggestion: (PersonMergeSuggestion) -> Unit,
    onRejectSuggestion: (PersonMergeSuggestion) -> Unit = {},
    canUndoDecision: Boolean = false,
    onUndoDecision: () -> Unit = {},
    onMergeGroup: (PersonFolderGroup, intoName: String) -> Unit,
    onMoveTrackToPerson: (MediaItemData, intoName: String) -> Unit,
    modifier: Modifier = Modifier,
    speakerAlbums: SpeakerAlbumsResult? = null,
    scanState: VoiceprintScanUiState = VoiceprintScanUiState(),
    engineAvailable: Boolean? = null,
    onStartScan: () -> Unit = {},
    onStopScan: () -> Unit = {},
    onAcceptAlbumSuggestion: (AlbumTrackAssignment) -> Unit = {},
    onRejectAlbumSuggestion: (AlbumTrackAssignment) -> Unit = {},
    onRenameAlbum: (albumId: String, name: String) -> Unit = { _, _ -> },
    onCreateAlbum: (name: String, mediaType: MediaType) -> Unit =
        { _, _ -> },
    onMergeAlbums: (fromAlbumId: String, intoAlbumId: String) -> Unit =
        { _, _ -> },
    onRejectAlbumMergeSuggestion: (
        firstAlbumId: String, secondAlbumId: String
    ) -> Unit = { _, _ -> },
    onDeleteAlbum: (albumId: String) -> Unit = {},
    onMoveTrackToAlbum: (
        track: MediaItemData, toAlbumId: String, fromAlbumId: String?
    ) -> Unit = { _, _, _ -> },
    onRemoveTrackFromAlbum: (track: MediaItemData, albumId: String) -> Unit =
        { _, _ -> },
    /** نوع هذا العرض: ألبومات الصوت منفصلة عن الفيديو. */
    mediaType: MediaType = MediaType.AUDIO,
    /**
     * الجولة 19: حالة توسيع مرفوعة تعيش في الـViewModel
     * طوال الجلسة؛ null = حالة محلية محفوظة كما قبل
     * (اختبارات/لقطات بلا مضيف).
     */
    expansion: PersonFolderExpansion? = null,
    onExpansionChange: (PersonFolderExpansion) -> Unit = {},
    /** حشوة القائمة الكسولة — المضيفة تحجز أسفلها للمشغّل المصغّر. */
    contentPadding: PaddingValues = PaddingValues(bottom = 148.dp)
) {
    var mergeGroup by remember { mutableStateOf<PersonFolderGroup?>(null) }
    var moveTrack by remember { mutableStateOf<MediaItemData?>(null) }
    var moveFromName by remember { mutableStateOf("") }
    // الجولة 16 (22): حالة التوسيع بمفاتيح ثابتة —
    // المقاطع الموسّعة عناصر كسولة مستقلة.
    // الجولة 18: محفوظة (rememberSaveable) بمفتاح لكل
    // نوع وسائط، فتتبع الشخص عبر التدوير وموت العملية
    // (إعادة إنشاء النشاط)، لا موضعه في القائمة.
    // الجولة 19 (باقي 18): المضيف يرفعها للـViewModel
    // فتبقى أيضاً عند مغادرة العرض والعودة داخل
    // الجلسة (فكّ التركيب كان يمسحها)؛ بلا رفع تبقى
    // المحلية المحفوظة كما كانت.
    val expansionSaver = listSaver<PersonFolderExpansion, String>(
        save = { state ->
            state.groups.map { "g:$it" } +
                state.albums.map { "a:$it" } +
                if (state.unclassified) listOf("u:1") else emptyList()
        },
        restore = { saved ->
            PersonFolderExpansion(
                groups = saved.filter { it.startsWith("g:") }
                    .map { it.drop(2) }.toSet(),
                albums = saved.filter { it.startsWith("a:") }
                    .map { it.drop(2) }.toSet(),
                unclassified = "u:1" in saved
            )
        }
    )
    var localExpansion: PersonFolderExpansion by rememberSaveable(
        key = "person_expansion_${mediaType.name}",
        stateSaver = expansionSaver
    ) { mutableStateOf(PersonFolderExpansion()) }
    val currentExpansion = expansion ?: localExpansion
    fun updateExpansion(next: PersonFolderExpansion) {
        if (expansion != null) {
            onExpansionChange(next)
        } else {
            localExpansion = next
        }
    }
    // حوارات الألبومات هنا لا في قسمها: القسم عناصر
    // كسولة (LazyListScope) لا مكوّناً يحمل حالة.
    var renameAlbum by remember { mutableStateOf<SpeakerAlbumView?>(null) }
    var mergeAlbum by remember { mutableStateOf<SpeakerAlbumView?>(null) }
    var deleteAlbum by remember { mutableStateOf<SpeakerAlbumView?>(null) }
    var createAlbum by remember { mutableStateOf(false) }
    var moveAssignment by remember {
        mutableStateOf<AlbumTrackAssignment?>(null)
    }
    val namedPersons = result.groups.map { it.name }.filter { it.isNotBlank() }
    val showAlbums = speakerAlbums != null && speakerAlbums.albums.isNotEmpty()

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "person_folder_intro") {
            Text(
                text = if (showAlbums) {
                    if (mediaType == MediaType.AUDIO) {
                        "مجلد الشخص — ألبومات صوت بصوت المتحدث على جهازك، " +
                            "منفصلة عن ألبومات الفيديو، و«غير مصنّف» عند الشك"
                    } else {
                        "مجلد الشخص — ألبومات فيديو بصوت المتحدث على جهازك، " +
                            "منفصلة عن ألبومات الصوت، و«غير مصنّف» عند الشك"
                    }
                } else if (mediaType == MediaType.AUDIO) {
                    "مجلد الشخص — مجلدات صوت منفصلة عن الفيديو، " +
                        "تجمع مقاطع الشخص ذاته بالاسم والقناة والصورة"
                } else {
                    "مجلد الشخص — مجلدات فيديو منفصلة عن الصوت، " +
                        "تجمع مقاطع الشخص ذاته بالاسم والقناة والصورة"
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.testTag("person_folder_intro")
            )
        }

        item(key = "voiceprint_scan") {
            VoiceprintScanCard(
                scanState = scanState,
                engineAvailable = engineAvailable,
                diagnostics = speakerAlbums?.diagnostics,
                hasAlbums = showAlbums,
                onStartScan = onStartScan,
                onStopScan = onStopScan
            )
        }

        if (showAlbums && speakerAlbums != null) {
            speakerAlbumsItems(
                result = speakerAlbums,
                currentPlayingItem = currentPlayingItem,
                isPlaying = isPlaying,
                expandedAlbums = currentExpansion.albums,
                onToggleAlbum = { albumId ->
                    updateExpansion(currentExpansion.toggleAlbum(albumId))
                },
                expandedUnclassified = currentExpansion.unclassified,
                onToggleUnclassified = {
                    updateExpansion(currentExpansion.toggleUnclassified())
                },
                onPlayTrack = onPlayTrack,
                onShufflePlay = onShufflePlay,
                onToggleFavorite = onToggleFavorite,
                onShare = onShare,
                onAcceptSuggestion = onAcceptAlbumSuggestion,
                onRejectSuggestion = onRejectAlbumSuggestion,
                onRenameRequest = { renameAlbum = it },
                onMergeRequest = { mergeAlbum = it },
                onAcceptAlbumMergeSuggestion = { suggestion ->
                    onMergeAlbums(
                        suggestion.fromAlbumId, suggestion.intoAlbumId
                    )
                },
                onRejectAlbumMergeSuggestion =
                    onRejectAlbumMergeSuggestion,
                onDeleteRequest = { deleteAlbum = it },
                onCreateRequest = { createAlbum = true },
                onMoveTrackRequest = { moveAssignment = it },
                onRemoveTrackFromAlbum = onRemoveTrackFromAlbum
            )
        }

        // الفرز النصي سقوط قبل المسح/بلا محرك — لا يُعرَض
        // مع الألبومات حتى لا يتشتت الفرز بين طريقتين.
        if (!showAlbums && result.groups.isEmpty()) {
            item(key = "person_folder_empty") {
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
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Person,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "لا توجد مقاطع بعد",
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "نزّل أو استورد مقاطع وستُجمع لكل شخص تلقائياً",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }

        if (!showAlbums && canUndoDecision) {
            item(key = "person_folder_undo") {
                OutlinedButton(
                    onClick = onUndoDecision,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("person_folder_undo")
                ) {
                    Text("تراجع عن آخر قرار (دمج/نقل/رفض)")
                }
            }
        }

        if (!showAlbums) {
            // الجولة 20 (صيد أخطاء): مفتاحا اقتراحين قد
            // يتصادمان (نفس الاسمين من مجموعتين مختلفتين)
            // فينهار LazyColumn بمفتاح مكرر — ترتيب
            // الظهور يميّز النسخ كالمقاطع المكررة.
            val suggestionOccurrences = trackOccurrences(
                result.suggestions.map {
                    "${it.intoName}_${it.fromName}"
                }
            )
            itemsIndexed(
                result.suggestions,
                key = { index, suggestion ->
                    "suggestion_${suggestion.intoName}_" +
                        "${suggestion.fromName}" +
                        "#${suggestionOccurrences[index]}"
                },
                contentType = { _, _ -> "person_suggestion" }
            ) { _, suggestion ->
                SuggestionCard(
                    suggestion = suggestion,
                    onAccept = { onAcceptSuggestion(suggestion) },
                    onReject = { onRejectSuggestion(suggestion) }
                )
            }

            // الجولة 20 (صيد أخطاء): مجموعتان قد تحملان
            // مفتاح التجميع نفسه (مجموعة بالاسم وأخرى
            // بقناة تحمل الاسم نفسه لم تُدمجا لشك) —
            // مفتاح كسول مكرر ينهار، وتوسيع واحدة يوسّع
            // الأخرى. ترتيب الظهور يميّز اللاحقة وحدها
            // فتبقى حالة الأولى كما كانت.
            val groupOccurrences = trackOccurrences(
                result.groups.map { personGroupKey(it) }
            )
            result.groups.forEachIndexed { groupIndex, group ->
                val baseGroupKey = personGroupKey(group)
                val groupKey = if (groupOccurrences[groupIndex] == 0) {
                    baseGroupKey
                } else {
                    "$baseGroupKey#${groupOccurrences[groupIndex]}"
                }
                val expanded = groupKey in currentExpansion.groups
                item(key = "person_group_$groupKey") {
                    PersonFolderCard(
                        group = group,
                        expanded = expanded,
                        onToggleExpanded = {
                            updateExpansion(
                                currentExpansion.toggleGroup(groupKey)
                            )
                        },
                        currentPlayingItem = currentPlayingItem,
                        isPlaying = isPlaying,
                        onPlayTrack = onPlayTrack,
                        onShufflePlay = onShufflePlay
                    )
                }
                if (expanded) {
                    if (namedPersons.any { it != group.name }) {
                        item(key = "person_group_merge_$groupKey") {
                            OutlinedButton(
                                onClick = { mergeGroup = group },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag(
                                        "person_folder_merge_" +
                                            group.name.ifBlank { "غير معروف" }
                                    )
                            ) {
                                Icon(
                                    imageVector =
                                        Icons.AutoMirrored.Filled.CallMerge,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("دمج هذا المجلد مع شخص آخر")
                            }
                        }
                    }
                    // الجولة 18: مفتاح بترتيب ظهور المعرّف
                    // لا بالموضع المطلق — إدراج في الأعلى
                    // لا يبدّل هوية بقية الصفوف.
                    val occurrences = trackOccurrences(
                        group.tracks.map { it.id }
                    )
                    itemsIndexed(
                        group.tracks,
                        key = { index, track ->
                            "person_track_${groupKey}_${track.id}" +
                                "#${occurrences[index]}"
                        },
                        contentType = { _, _ -> "person_track" }
                    ) { index, track ->
                        Box(
                            modifier = Modifier.padding(start = 16.dp)
                        ) {
                            PersonFolderTrackRow(
                                track = track,
                                occurrence = occurrences[index],
                                isCurrent =
                                    currentPlayingItem?.id == track.id,
                                isPlaying = isPlaying &&
                                    currentPlayingItem?.id == track.id,
                                onClick = {
                                    onPlayTrack(track, group.tracks, index)
                                },
                                onToggleFavorite = {
                                    onToggleFavorite(track)
                                },
                                onShare = { onShare(track) },
                                onMoveToPerson = {
                                    moveTrack = track
                                    moveFromName = group.name
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    mergeGroup?.let { group ->
        PersonPickerDialog(
            title = "دمج هذا المجلد مع شخص آخر",
            explanation = "ستنتقل كل مقاطع هذا المجلد إلى الشخص المختار، " +
                "ويُحفَظ القرار فيبقى بعد إعادة تشغيل التطبيق.",
            persons = namedPersons.filter { it != group.name },
            onPick = { target ->
                onMergeGroup(group, target)
                mergeGroup = null
            },
            onDismiss = { mergeGroup = null }
        )
    }

    moveTrack?.let { track ->
        PersonPickerDialog(
            title = "نقل المقطع إلى شخص آخر",
            explanation = "«${stripMediaExtension(track.title)}» سيظهر تحت " +
                "الشخص المختار، ويُحفَظ القرار فيبقى بعد إعادة تشغيل التطبيق.",
            persons = namedPersons.filter { it != moveFromName },
            onPick = { target ->
                onMoveTrackToPerson(track, target)
                moveTrack = null
            },
            onDismiss = { moveTrack = null }
        )
    }

    // حوارات ألبومات بصمة الصوت (كانت في قسمها قبل
    // الجولة 16 — القسم صار عناصر كسولة).
    renameAlbum?.let { album ->
        AlbumNameDialog(
            title = "اسم الألبوم",
            explanation = "سمِّ الألبوم مرة واحدة وسيبقى — المقترح من " +
                "أسماء مقاطعه، صحّحه إن لم يكن الشخص نفسه.",
            initialName = album.def.displayName,
            confirmLabel = "حفظ الاسم",
            onConfirm = { name ->
                onRenameAlbum(album.def.id, name)
                renameAlbum = null
            },
            onDismiss = { renameAlbum = null }
        )
    }

    if (createAlbum) {
        AlbumNameDialog(
            title = "ألبوم جديد",
            explanation = "أنشئ ألبوماً باسم شخص ثم انقل مقاطعه إليه " +
                "بضغطة من كل مقطع — ويتعلّم التطبيق من نقلك.",
            initialName = "",
            confirmLabel = "إنشاء",
            onConfirm = { name ->
                onCreateAlbum(name, mediaType)
                createAlbum = false
            },
            onDismiss = { createAlbum = false }
        )
    }

    mergeAlbum?.let { album ->
        AlbumPickerDialog(
            title = "دمج هذا الألبوم مع ألبوم آخر",
            explanation = "ستنتقل مقاطع «${album.def.displayName}» كلها " +
                "إلى الألبوم المختار ويُحذف هذا الألبوم.",
            albums = (speakerAlbums?.albums ?: emptyList()).filter {
                it.def.id != album.def.id && it.mediaType == album.mediaType
            },
            onPick = { targetId ->
                onMergeAlbums(album.def.id, targetId)
                mergeAlbum = null
            },
            onDismiss = { mergeAlbum = null }
        )
    }

    deleteAlbum?.let { album ->
        AlertDialog(
            onDismissRequest = { deleteAlbum = null },
            title = { Text("حذف الألبوم؟") },
            text = {
                Text(
                    "سيُحذف ألبوم «${album.def.displayName}» وتعود " +
                        "مقاطعه «غير مصنّف». المقاطع نفسها لا تُحذف."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteAlbum(album.def.id)
                        deleteAlbum = null
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("speaker_album_delete_confirm")
                ) { Text("حذف الألبوم") }
            },
            dismissButton = {
                TextButton(
                    onClick = { deleteAlbum = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("إلغاء") }
            }
        )
    }

    moveAssignment?.let { assignment ->
        AlbumPickerDialog(
            title = "نقل المقطع إلى ألبوم",
            explanation = "«${stripMediaExtension(assignment.track.title)}» " +
                "سينتقل إلى الألبوم المختار، ويتعلّم التطبيق من نقلك " +
                "فلا يعود إلى ألبومه السابق وحده.",
            albums = (speakerAlbums?.albums ?: emptyList()).filter {
                it.def.id != assignment.albumId &&
                    it.mediaType == assignment.track.mediaType
            },
            onPick = { targetId ->
                onMoveTrackToAlbum(
                    assignment.track, targetId, assignment.albumId
                )
                moveAssignment = null
            },
            onDismiss = { moveAssignment = null }
        )
    }
}

/**
 * مفتاح ثابت لمجموعة شخص (الجولة 16، 22): مفتاح التجميع
 * إن وُجد، وإلا أول مقطع فيها — فحالة التوسيع ومفاتيح
 * العناصر الكسولة لا تعتمد على الموضع.
 */
private fun personGroupKey(group: PersonFolderGroup): String =
    group.key.ifBlank {
        "tracks:" + (group.tracks.firstOrNull()?.id ?: group.name)
    }

/** بطاقة اقتراح دمج: السبب بصدق وزر دمج واحد. */
@Composable
private fun SuggestionCard(
    suggestion: PersonMergeSuggestion,
    onAccept: () -> Unit,
    onReject: () -> Unit = {}
) {
    val fromLabel = suggestion.fromName.ifBlank {
        "${suggestion.fromTrackKeys.size} مقطع بلا اسم"
    }
    Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("person_merge_suggestion_${suggestion.intoName}")
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = "قد يكون «$fromLabel» هو «${suggestion.intoName}» نفسه",
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                style = MaterialTheme.typography.titleSmall
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = suggestion.reason,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                style = MaterialTheme.typography.bodySmall
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = onAccept,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("person_merge_suggestion_accept_${suggestion.intoName}")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.CallMerge,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("دمج في «${suggestion.intoName}»")
            }
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = onReject,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag(
                        "person_merge_suggestion_reject_${suggestion.intoName}"
                    )
            ) {
                Text("ليس الشخص نفسه — لا تقترحه مجدداً")
            }
        }
    }
}

/** بطاقة مجلد شخص: رأس بمصدر التجميع وثقته، وتوسيع بالمقاطع. */
@Composable
private fun PersonFolderCard(
    group: PersonFolderGroup,
    // الجولة 16 (22): رأس فقط — المقاطع الموسّعة عناصر
    // كسولة في الشاشة، وحالة التوسيع عندها بمفتاح ثابت.
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    currentPlayingItem: MediaItemData?,
    isPlaying: Boolean,
    onPlayTrack: (MediaItemData, List<MediaItemData>, Int) -> Unit,
    onShufflePlay: (List<MediaItemData>) -> Unit
) {
    val firstTrack = group.tracks.firstOrNull()
    val displayName = group.name.ifBlank {
        if (group.confidence == PersonFolderConfidence.LOW) {
            "مجموعة بالصورة"
        } else {
            "غير معروف"
        }
    }
    val confidenceLabel = when (group.confidence) {
        PersonFolderConfidence.HIGH -> "ثقة عالية"
        PersonFolderConfidence.MEDIUM -> "ثقة متوسطة"
        PersonFolderConfidence.LOW -> "ثقة منخفضة"
        PersonFolderConfidence.UNKNOWN -> null
    }
    val counts = buildList {
        if (group.audioCount > 0) add("${group.audioCount} صوتي")
        if (group.videoCount > 0) add("${group.videoCount} فيديو")
    }.joinToString(" • ")

    ElevatedCard(
        onClick = onToggleExpanded,
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 1.dp),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("person_folder_card_$displayName")
            .semantics { stateDescription = if (expanded) "موسّع" else "مطوي" }
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier.size(52.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        MediaArtworkThumb(
                            item = group.coverTrack,
                            iconSize = 26.dp,
                            iconTint = MaterialTheme.colorScheme.secondary,
                            contentDescription = displayName,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = displayName,
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = formatCountWithDurationSuffix(
                            counts,
                            group.totalDurationMs
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = listOfNotNull(
                            // الجولة 19: وسم نوع المجلد صريحاً —
                            // مجلد صوت أو مجلد فيديو، لا خلط.
                            if (group.mediaType == MediaType.AUDIO) {
                                "مجلد صوت"
                            } else {
                                "مجلد فيديو"
                            },
                            group.signalLabel,
                            confidenceLabel,
                            group.channelName.takeIf {
                                it.isNotBlank() && it != group.name
                            }?.let { "القناة: $it" }
                        ).joinToString(" • "),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (firstTrack != null) {
                    IconButton(
                        onClick = { onShufflePlay(group.tracks) },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("person_folder_shuffle_$displayName")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Shuffle,
                            contentDescription = "تشغيل عشوائي لمجلد $displayName",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    FilledTonalIconButton(
                        onClick = { onPlayTrack(firstTrack, group.tracks, 0) },
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        ),
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("person_folder_play_$displayName")
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = "تشغيل مجلد $displayName كاملاً",
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                Box(
                    modifier = Modifier.size(48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (expanded) {
                            Icons.Default.ExpandLess
                        } else {
                            Icons.Default.ExpandMore
                        },
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

        }
    }
}

/** صف مقطع داخل مجلد شخص: غلاف ونوع وعنوان وقائمة إجراءات. */
@Composable
private fun PersonFolderTrackRow(
    track: MediaItemData,
    // الجولة 18: ترتيب ظهور هذا المعرّف في قائمته —
    // وسم النسخ المكررة مميز، والأول بلا لاحقة كسابقاً.
    occurrence: Int = 0,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onShare: () -> Unit,
    onMoveToPerson: () -> Unit,
    reasonLabel: String? = null,
    onRemoveFromAlbum: (() -> Unit)? = null
) {
    var menuExpanded by remember { mutableStateOf(false) }
    ElevatedCard(
        onClick = onClick,
        colors = CardDefaults.elevatedCardColors(
            containerColor = if (isCurrent) {
                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            }
        ),
        elevation = CardDefaults.elevatedCardElevation(
            defaultElevation = if (isCurrent) 3.dp else 1.dp
        ),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(
                if (occurrence == 0) {
                    "person_folder_track_${track.id}"
                } else {
                    "person_folder_track_${track.id}_occ$occurrence"
                }
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier.size(52.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    MediaArtworkThumb(
                        item = track,
                        iconSize = 26.dp,
                        iconTint = MaterialTheme.colorScheme.secondary,
                        contentDescription = stripMediaExtension(track.title),
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stripMediaExtension(track.title),
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (track.mediaType == MediaType.VIDEO) {
                            Icons.Default.Videocam
                        } else {
                            Icons.Default.MusicNote
                        },
                        contentDescription = if (track.mediaType == MediaType.VIDEO) {
                            "فيديو"
                        } else {
                            "صوت"
                        },
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = listOfNotNull(
                            if (track.durationMs > 0) {
                                MediaTimeFormatter.formatMs(track.durationMs)
                            } else {
                                null
                            },
                            track.sourceChannel.takeIf { it.isNotBlank() },
                            reasonLabel,
                            if (isPlaying) "يُشغَّل الآن" else null
                        ).joinToString(" • "),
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
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = "خيارات المقطع",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("نقل إلى شخص آخر") },
                        leadingIcon = {
                            Icon(
                                Icons.AutoMirrored.Filled.CallMerge,
                                contentDescription = null
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onMoveToPerson()
                        }
                    )
                    if (onRemoveFromAlbum != null) {
                        DropdownMenuItem(
                            text = { Text("إخراج من الألبوم") },
                            leadingIcon = {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = null
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onRemoveFromAlbum()
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = {
                            Text(
                                if (track.isFavorite) {
                                    "إزالة من المفضلة"
                                } else {
                                    "إضافة إلى المفضلة"
                                }
                            )
                        },
                        leadingIcon = {
                            Icon(
                                if (track.isFavorite) {
                                    Icons.Default.Favorite
                                } else {
                                    Icons.Default.FavoriteBorder
                                },
                                contentDescription = null
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onToggleFavorite()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("مشاركة") },
                        leadingIcon = {
                            Icon(Icons.Default.Share, contentDescription = null)
                        },
                        onClick = {
                            menuExpanded = false
                            onShare()
                        }
                    )
                }
            }
        }
    }
}


/**
 * الجولة 20 (حزمة A): هيكل حوار منتقٍ بقائمة كسولة
 * حقيقية. `AlertDialog` يضع نصه في عمود متمرر،
 * وقائمة كسولة داخله تُقاس بارتفاع لا نهائي فلا
 * تهدأ إعادة التركيب (ثبت باختبار Robolectric:
 * Compose did not get idle) — هنا الحوار سطح
 * بمظهر AlertDialog نفسه والقائمة الكسولة ابنه
 * المباشر بارتفاع محدود، فلا تمرير متداخل.
 */
@Composable
private fun LazyPickerDialog(
    title: String,
    onDismiss: () -> Unit,
    content: LazyListScope.() -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 600.dp)
        ) {
            Column(modifier = Modifier.padding(24.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(16.dp))
                LazyColumn(
                    modifier = Modifier.weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    content = content
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("إلغاء")
                    }
                }
            }
        }
    }
}

/**
 * حوار اختيار شخص هدف للدمج/النقل: شرح القرار وقائمة
 * أشخاص بأهداف لمس 56dp، عربي RTL كسائر الواجهة.
 * الجولة 20 (حزمة A): القائمة كسولة بسقف ارتفاع —
 * كانت عموداً متمرراً يُركّب كل الأشخاص دفعة واحدة
 * (مكتبة بمئات الأشخاص تُركّب كلها عند فتح الحوار)،
 * وهي آخر قائمة داخلية غير كسولة في مجلد الشخص بعد
 * قوائم البطاقات والمقاطع (الجولتان 16/17).
 */
@Composable
internal fun PersonPickerDialog(
    title: String,
    explanation: String,
    persons: List<String>,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit
) {
    // إنشاء شخص جديد من المنتقي نفسه (كان النقل/الدمج
    // لأشخاص موجودين فقط). الحالة في نطاق الحوار لا
    // داخل لامبدا النص.
    var newPersonName by remember { mutableStateOf("") }
    LazyPickerDialog(title = title, onDismiss = onDismiss) {
        personPickerItems(
            explanation = explanation,
            persons = persons,
            newPersonName = newPersonName,
            onNewPersonNameChange = { newPersonName = it },
            onPick = onPick
        )
    }
}

/** عناصر منتقي الشخص الكسولة — منفصلة لتُختبر بلا نافذة حوار. */
internal fun LazyListScope.personPickerItems(
    explanation: String,
    persons: List<String>,
    newPersonName: String,
    onNewPersonNameChange: (String) -> Unit,
    onPick: (String) -> Unit
) {
                item(key = "person_picker_explanation") {
                    Text(
                        text = explanation,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (persons.isEmpty()) {
                    item(key = "person_picker_empty") {
                        Text(
                            text = "لا يوجد شخص آخر للاختيار منه بعد — " +
                                "أنشئ شخصاً جديداً بالأسفل.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
                item(key = "person_picker_create_row") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = newPersonName,
                        onValueChange = onNewPersonNameChange,
                        label = { Text("شخص جديد") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("person_picker_new_name")
                    )
                    OutlinedButton(
                        onClick = {
                            val name = newPersonName.trim()
                            if (name.isNotBlank()) onPick(name)
                        },
                        enabled = newPersonName.isNotBlank(),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("person_picker_create")
                    ) {
                        Text("إنشاء")
                    }
                }
                }
                itemsIndexed(
                    persons,
                    key = { index, person ->
                        "person_picker_${index}_$person"
                    },
                    contentType = { _, _ -> "person_picker" }
                ) { _, person ->
                    Surface(
                        onClick = { onPick(person) },
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .testTag("person_picker_$person")
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Text(
                                text = person,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
}

// ---------------------------------------------------------------------
// الجولة 13 (حزمة A): ألبومات بصمة صوت المتحدث
// ---------------------------------------------------------------------

/**
 * بطاقة مسح بصمات الصوت: الحالة والتقدم بصدق، بدء/
 * إيقاف، وأرقام القياس (مصنّف/غير مصنّف/تغطية). بلا
 * محرك على الجهاز رسالة صادقة والفرز النصي يعمل.
 */
@Composable
private fun VoiceprintScanCard(
    scanState: VoiceprintScanUiState,
    engineAvailable: Boolean?,
    diagnostics: com.example.media.SpeakerDiagnostics?,
    hasAlbums: Boolean,
    onStartScan: () -> Unit,
    onStopScan: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("voiceprint_scan_card")
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = "فرز بصوت المتحدث",
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.titleSmall
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = when {
                    engineAvailable == false || scanState.engineUnavailable ->
                        "غير متاح على هذا الجهاز — الفرز بالاسم والقناة " +
                            "والصورة يعمل كالمعتاد."
                    // الجولة 25: توقف معلن بعد استنفاد
                    // إعادة المحاولة — ما حُسب محفوظ
                    // والبدء اليدوي يستأنف من حيث وقف.
                    scanState.retriesExhausted ->
                        "أوقف النظام المسح مراراً فتوقفت إعادة " +
                            "المحاولة التلقائية عند " +
                            "${scanState.done} من " +
                            "${scanState.total} مقطعاً — ما حُسب " +
                            "محفوظ، وابدأ المسح من جديد ليستأنف " +
                            "من حيث وقف."
                    scanState.running && scanState.total > 0 ->
                        "جارٍ مسح أصوات المكتبة: ${scanState.done} من " +
                            "${scanState.total} مقطعاً…"
                    scanState.running ->
                        "جارٍ بدء مسح أصوات المكتبة…"
                    // الجولة 23: مسح جزئي بلا ألبومات بعد —
                    // الألبومات تُقترح من مكتبة كاملة،
                    // فالنص يقول ذلك بصدق لا «مصنّف 0».
                    diagnostics != null &&
                        diagnostics.albumCount == 0 &&
                        diagnostics.voiceprintedTracks > 0 &&
                        diagnostics.notScannedTracks > 0 ->
                        "مسح جزئي: بصمات " +
                            "${diagnostics.voiceprintedTracks} من " +
                            "${diagnostics.totalTracks} مقطعاً، وبقي " +
                            "${diagnostics.notScannedTracks} — أكمل " +
                            "المسح فيُقترح كل شخص ألبوماً من " +
                            "المكتبة كاملة."
                    diagnostics != null && diagnostics.voiceprintedTracks > 0 ->
                        "مصنّف ${diagnostics.classifiedTracks} من " +
                            "${diagnostics.totalTracks} مقطعاً " +
                            "(${diagnostics.coveragePercent}٪) في " +
                            "${diagnostics.albumCount} ألبوماً، وغير مصنّف " +
                            "${diagnostics.unclassifiedTracks}" +
                            if (diagnostics.suggestedTracks > 0) {
                                " — منها ${diagnostics.suggestedTracks} " +
                                    "باقتراح ينتظر تأكيدك."
                            } else {
                                "."
                            }
                    else ->
                        "امسح مكتبتك مرة واحدة فيُجمَع كل شخص بصوته في " +
                            "نحو 10 ألبومات تسمّيها مرة واحدة. الحساب على " +
                            "جهازك فقط بلا إنترنت، والبصمات لا تُشارك ولا " +
                            "تدخل النسخ الاحتياطي."
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.testTag("voiceprint_scan_status")
            )
            if (scanState.running && scanState.total > 0) {
                Spacer(modifier = Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = {
                        scanState.done.toFloat() /
                            scanState.total.coerceAtLeast(1)
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (engineAvailable != false && !scanState.engineUnavailable) {
                Spacer(modifier = Modifier.height(8.dp))
                if (scanState.running) {
                    OutlinedButton(
                        onClick = onStopScan,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("voiceprint_scan_stop")
                    ) {
                        Text("إيقاف المسح")
                    }
                } else {
                    OutlinedButton(
                        onClick = onStartScan,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("voiceprint_scan_start")
                    ) {
                        Text(
                            when {
                                // إعادة محاولة المتعذّر معلنة
                                // بعددها، لا مفاجأة صامتة.
                                (diagnostics?.failedTracks ?: 0) > 0 &&
                                    (diagnostics?.notScannedTracks
                                        ?: 0) == 0 ->
                                    "إعادة محاولة المتعذّر " +
                                        "(${diagnostics?.failedTracks}) " +
                                        "ومسح الجديد"
                                hasAlbums ||
                                    (diagnostics?.voiceprintedTracks
                                        ?: 0) > 0 ->
                                    "مسح المقاطع الجديدة"
                                else -> "مسح المكتبة بصوت المتحدث"
                            }
                        )
                    }
                }
            }
        }
    }
}

/**
 * قسم الألبومات: اقتراحات قبول/رفض أولاً، ثم الألبومات
 * (≤10 تلقائية + يدوية)، ثم «غير مصنّف» بسبب كل مقطع،
 * وزر إنشاء ألبوم يدوي.
 */
/**
 * الجولة 16 (22): قسم ألبومات البصمة عناصر كسولة في
 * قائمة الشاشة — الاقتراحات والألبومات ومقاطع الموسّع
 * وغير المصنّف كلٌّ عنصر بمفتاح ثابت، والحوارات وحالة
 * التوسيع في الشاشة المضيفة.
 */
private fun LazyListScope.speakerAlbumsItems(
    result: SpeakerAlbumsResult,
    currentPlayingItem: MediaItemData?,
    isPlaying: Boolean,
    expandedAlbums: Set<String>,
    onToggleAlbum: (String) -> Unit,
    expandedUnclassified: Boolean,
    onToggleUnclassified: () -> Unit,
    onPlayTrack: (MediaItemData, List<MediaItemData>, Int) -> Unit,
    onShufflePlay: (List<MediaItemData>) -> Unit,
    onToggleFavorite: (MediaItemData) -> Unit,
    onShare: (MediaItemData) -> Unit,
    onAcceptSuggestion: (AlbumTrackAssignment) -> Unit,
    onRejectSuggestion: (AlbumTrackAssignment) -> Unit,
    onRenameRequest: (SpeakerAlbumView) -> Unit,
    onMergeRequest: (SpeakerAlbumView) -> Unit,
    onAcceptAlbumMergeSuggestion: (SpeakerAlbumMergeSuggestion) -> Unit,
    onRejectAlbumMergeSuggestion: (
        firstAlbumId: String, secondAlbumId: String
    ) -> Unit,
    onDeleteRequest: (SpeakerAlbumView) -> Unit,
    onCreateRequest: () -> Unit,
    onMoveTrackRequest: (AlbumTrackAssignment) -> Unit,
    onRemoveTrackFromAlbum: (track: MediaItemData, albumId: String) -> Unit
) {
    val albumNameById = result.albums.associate {
        it.def.id to it.def.displayName.ifBlank { "ألبوم بلا اسم" }
    }

    // الجولة 20 (صيد أخطاء): نسختا مقطع متطابقتان
    // مقترحتان للألبوم نفسه مفتاحهما واحد — ترتيب
    // الظهور يمنع انهيار المفتاح المكرر.
    val suggestionOccurrences = trackOccurrences(
        result.suggestions.map {
            "${it.track.id}_${it.suggestedAlbumId}"
        }
    )
    itemsIndexed(
        result.suggestions,
        key = { index, assignment ->
            "album_suggestion_${assignment.track.id}_" +
                "${assignment.suggestedAlbumId}" +
                "#${suggestionOccurrences[index]}"
        },
        contentType = { _, _ -> "album_suggestion" }
    ) { _, assignment ->
        AlbumSuggestionCard(
            assignment = assignment,
            albumName = albumNameById[assignment.suggestedAlbumId]
                ?: "ألبوم",
            onAccept = { onAcceptSuggestion(assignment) },
            onReject = { onRejectSuggestion(assignment) }
        )
    }

    // الجولة 23: اقتراحات دمج ألبومين انقسم بهما
    // شخص واحد — قبول يدمج الأصغر في الأكبر، ورفض
    // يُحفَظ فلا يتكرر.
    itemsIndexed(
        result.mergeSuggestions,
        key = { _, suggestion ->
            "album_merge_suggestion_${suggestion.fromAlbumId}_" +
                suggestion.intoAlbumId
        },
        contentType = { _, _ -> "album_merge_suggestion" }
    ) { _, suggestion ->
        AlbumMergeSuggestionCard(
            suggestion = suggestion,
            onAccept = { onAcceptAlbumMergeSuggestion(suggestion) },
            onReject = {
                onRejectAlbumMergeSuggestion(
                    suggestion.fromAlbumId, suggestion.intoAlbumId
                )
            }
        )
    }

    result.albums.forEach { album ->
        val expanded = album.def.id in expandedAlbums
        item(key = "speaker_album_${album.def.id}") {
            SpeakerAlbumCard(
                album = album,
                expanded = expanded,
                onToggleExpanded = { onToggleAlbum(album.def.id) },
                currentPlayingItem = currentPlayingItem,
                isPlaying = isPlaying,
                onPlayTrack = onPlayTrack,
                onShufflePlay = onShufflePlay,
                onRenameRequest = { onRenameRequest(album) },
                onMergeRequest = { onMergeRequest(album) },
                onDeleteRequest = { onDeleteRequest(album) }
            )
        }
        if (expanded) {
            if (album.def.name.isBlank()) {
                item(key = "speaker_album_name_${album.def.id}") {
                    OutlinedButton(
                        onClick = { onRenameRequest(album) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("speaker_album_name_${album.def.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("تسمية هذا الألبوم")
                    }
                }
            }
            val displayName = album.def.displayName.ifBlank {
                "ألبوم بلا اسم"
            }
            val occurrences = trackOccurrences(
                album.assignments.map { it.track.id }
            )
            itemsIndexed(
                album.assignments,
                key = { index, assignment ->
                    "speaker_album_track_${album.def.id}_" +
                        "${assignment.track.id}#${occurrences[index]}"
                },
                contentType = { _, _ -> "person_track" }
            ) { index, assignment ->
                Box(modifier = Modifier.padding(start = 16.dp)) {
                    PersonFolderTrackRow(
                        track = assignment.track,
                        occurrence = occurrences[index],
                        isCurrent = currentPlayingItem?.id ==
                            assignment.track.id,
                        isPlaying = isPlaying &&
                            currentPlayingItem?.id == assignment.track.id,
                        onClick = {
                            onPlayTrack(
                                assignment.track, album.tracks, index
                            )
                        },
                        onToggleFavorite = {
                            onToggleFavorite(assignment.track)
                        },
                        onShare = { onShare(assignment.track) },
                        onMoveToPerson = { onMoveTrackRequest(assignment) },
                        reasonLabel = assignment.reasonLabel(displayName),
                        onRemoveFromAlbum = {
                            onRemoveTrackFromAlbum(
                                assignment.track, album.def.id
                            )
                        }
                    )
                }
            }
        }
    }

    if (result.unclassified.isNotEmpty()) {
        item(key = "speaker_album_unclassified") {
            UnclassifiedCard(
                assignments = result.unclassified,
                expanded = expandedUnclassified,
                onToggleExpanded = onToggleUnclassified
            )
        }
        if (expandedUnclassified) {
            val tracks = result.unclassified.map { it.track }
            val occurrences = trackOccurrences(
                result.unclassified.map { it.track.id }
            )
            itemsIndexed(
                result.unclassified,
                key = { index, assignment ->
                    "unclassified_track_${assignment.track.id}" +
                        "#${occurrences[index]}"
                },
                contentType = { _, _ -> "person_track" }
            ) { index, assignment ->
                Box(modifier = Modifier.padding(start = 16.dp)) {
                    PersonFolderTrackRow(
                        track = assignment.track,
                        occurrence = occurrences[index],
                        isCurrent = currentPlayingItem?.id ==
                            assignment.track.id,
                        isPlaying = isPlaying &&
                            currentPlayingItem?.id == assignment.track.id,
                        onClick = {
                            onPlayTrack(assignment.track, tracks, index)
                        },
                        onToggleFavorite = {
                            onToggleFavorite(assignment.track)
                        },
                        onShare = { onShare(assignment.track) },
                        onMoveToPerson = { onMoveTrackRequest(assignment) },
                        reasonLabel = if (
                            assignment.reason == AlbumAssignReason.SUGGESTED
                        ) {
                            "باقتراح ينتظر تأكيدك أعلاه"
                        } else {
                            assignment.note ?: "غير مصنّف"
                        }
                    )
                }
            }
        }
    }

    item(key = "speaker_album_create") {
        OutlinedButton(
            onClick = onCreateRequest,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("speaker_album_create")
        ) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = null,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text("إنشاء ألبوم جديد")
        }
    }
}

/** بطاقة اقتراح دمج ألبومين: قبول ورفض — الرفض لا يتكرر. */
@Composable
private fun AlbumMergeSuggestionCard(
    suggestion: SpeakerAlbumMergeSuggestion,
    onAccept: () -> Unit,
    onReject: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(
                "album_merge_suggestion_${suggestion.fromAlbumId}_" +
                    suggestion.intoAlbumId
            )
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = "دمج «${suggestion.fromName}» في " +
                    "«${suggestion.intoName}»؟",
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = suggestion.reason +
                    " — تأكد بنفسك، ورفضك يُحفَظ فلا يتكرر الاقتراح.",
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                style = MaterialTheme.typography.bodySmall
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onAccept,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag(
                            "album_merge_suggestion_accept_" +
                                suggestion.fromAlbumId
                        )
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("نعم، ادمج")
                }
                OutlinedButton(
                    onClick = onReject,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag(
                            "album_merge_suggestion_reject_" +
                                suggestion.fromAlbumId
                        )
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("ليس الشخص نفسه")
                }
            }
        }
    }
}

/** بطاقة اقتراح «يبدو أنه X»: قبول ورفض — الرفض لا يتكرر. */
@Composable
private fun AlbumSuggestionCard(
    assignment: AlbumTrackAssignment,
    albumName: String,
    onAccept: () -> Unit,
    onReject: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("album_suggestion_${assignment.track.id}")
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = "«${stripMediaExtension(assignment.track.title)}» " +
                    "يبدو أنه «$albumName»",
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "صوته قريب لكن غير مؤكد — تأكد بنفسك، ورفضك " +
                    "يُحفَظ فلا يتكرر الاقتراح.",
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                style = MaterialTheme.typography.bodySmall
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onAccept,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag(
                            "album_suggestion_accept_${assignment.track.id}"
                        )
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("نعم، هو")
                }
                OutlinedButton(
                    onClick = onReject,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag(
                            "album_suggestion_reject_${assignment.track.id}"
                        )
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("ليس هو")
                }
            }
        }
    }
}

/** بطاقة ألبوم صوت: رأس وسبب، توسع بالمقاطع وأسبابها. */
@Composable
private fun SpeakerAlbumCard(
    album: SpeakerAlbumView,
    // الجولة 16 (22): رأس فقط — المقاطع عناصر كسولة.
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    currentPlayingItem: MediaItemData?,
    isPlaying: Boolean,
    onPlayTrack: (MediaItemData, List<MediaItemData>, Int) -> Unit,
    onShufflePlay: (List<MediaItemData>) -> Unit,
    onRenameRequest: () -> Unit,
    onMergeRequest: () -> Unit,
    onDeleteRequest: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val displayName = album.def.displayName.ifBlank { "ألبوم بلا اسم" }
    val unnamed = album.def.name.isBlank()
    val counts = buildList {
        if (album.audioCount > 0) add("${album.audioCount} صوتي")
        if (album.videoCount > 0) add("${album.videoCount} فيديو")
    }.joinToString(" • ")
    val firstTrack = album.tracks.firstOrNull()

    ElevatedCard(
        onClick = onToggleExpanded,
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 1.dp),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("speaker_album_card_${album.def.id}")
            .semantics { stateDescription = if (expanded) "موسّع" else "مطوي" }
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier.size(52.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        MediaArtworkThumb(
                            item = album.coverTrack,
                            iconSize = 26.dp,
                            iconTint = MaterialTheme.colorScheme.secondary,
                            contentDescription = displayName,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = displayName,
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = formatCountWithDurationSuffix(
                            counts,
                            album.totalDurationMs
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = listOfNotNull(
                            // الجولة 19: وسم نوع الألبوم صريحاً —
                            // ألبوم صوت أو ألبوم فيديو، لا خلط.
                            if (album.mediaType == MediaType.AUDIO) {
                                "ألبوم صوت"
                            } else {
                                "ألبوم فيديو"
                            },
                            "بصوت المتحدث",
                            if (unnamed) "اسم مقترح — سمِّه مرة واحدة" else null,
                            if (album.confirmedCount > 0) {
                                "${album.confirmedCount} بنقلك"
                            } else {
                                null
                            }
                        ).joinToString(" • "),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (firstTrack != null) {
                    IconButton(
                        onClick = { onShufflePlay(album.tracks) },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("speaker_album_shuffle_${album.def.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Shuffle,
                            contentDescription = "تشغيل عشوائي لألبوم $displayName",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    FilledTonalIconButton(
                        onClick = { onPlayTrack(firstTrack, album.tracks, 0) },
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor =
                                MaterialTheme.colorScheme.secondaryContainer,
                            contentColor =
                                MaterialTheme.colorScheme.onSecondaryContainer
                        ),
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("speaker_album_play_${album.def.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = "تشغيل ألبوم $displayName كاملاً",
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("speaker_album_menu_${album.def.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "خيارات الألبوم",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("تسمية الألبوم") },
                            leadingIcon = {
                                Icon(Icons.Default.Edit, contentDescription = null)
                            },
                            onClick = {
                                menuExpanded = false
                                onRenameRequest()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("دمج مع ألبوم آخر") },
                            leadingIcon = {
                                Icon(
                                    Icons.AutoMirrored.Filled.CallMerge,
                                    contentDescription = null
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onMergeRequest()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("حذف الألبوم") },
                            leadingIcon = {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = null
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onDeleteRequest()
                            }
                        )
                    }
                }
            }

        }
    }
}

/** بطاقة «غير مصنّف»: كل مقطع بسببه الصادق ونقل بضغطة. */
@Composable
private fun UnclassifiedCard(
    assignments: List<AlbumTrackAssignment>,
    // الجولة 16 (22): رأس فقط — المقاطع عناصر كسولة.
    expanded: Boolean,
    onToggleExpanded: () -> Unit
) {
    ElevatedCard(
        onClick = onToggleExpanded,
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 1.dp),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("speaker_album_unclassified")
            .semantics { stateDescription = if (expanded) "موسّع" else "مطوي" }
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "غير مصنّف",
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = unclassifiedHeaderText(
                            assignments.size
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Icon(
                    imageVector = if (expanded) {
                        Icons.Default.ExpandLess
                    } else {
                        Icons.Default.ExpandMore
                    },
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

/** حوار اسم ألبوم (تسمية مرة واحدة/إنشاء يدوي). */
@Composable
private fun AlbumNameDialog(
    title: String,
    explanation: String,
    initialName: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = explanation,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("اسم الشخص") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("speaker_album_name_field")
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name) },
                enabled = name.isNotBlank(),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("speaker_album_name_confirm")
            ) { Text(confirmLabel) }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("إلغاء") }
        }
    )
}

/**
 * حوار اختيار ألبوم هدف للنقل/الدمج بأهداف لمس 56dp.
 * الجولة 20: قائمة كسولة بسقف ارتفاع كمنتقي الشخص.
 */
@Composable
private fun AlbumPickerDialog(
    title: String,
    explanation: String,
    albums: List<SpeakerAlbumView>,
    onPick: (albumId: String) -> Unit,
    onDismiss: () -> Unit
) {
    LazyPickerDialog(title = title, onDismiss = onDismiss) {
                item(key = "album_picker_explanation") {
                    Text(
                        text = explanation,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (albums.isEmpty()) {
                    item(key = "album_picker_empty") {
                        Text(
                            text = "لا يوجد ألبوم آخر للاختيار منه بعد.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
                items(
                    albums,
                    key = { "album_picker_${it.def.id}" },
                    contentType = { "album_picker" }
                ) { album ->
                    Surface(
                        onClick = { onPick(album.def.id) },
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .testTag("album_picker_${album.def.id}")
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Text(
                                text = album.def.displayName
                                    .ifBlank { "ألبوم بلا اسم" } +
                                    " (${album.assignments.size})",
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
    }
}

/**
 * الجولة 18 (حزمة B) — ترتيب ظهور كل معرّف في قائمته:
 * أول ظهور 0، وثاني ظهور للمعرّف نفسه 1، وهكذا.
 * مفاتيح الصفوف الكسولة بهذا الترتيب لا بالموضع
 * المطلق، فإدراج مقطع جديد في أعلى مجلد شخص بآلاف
 * المقاطع لا يبدّل هوية بقية الصفوف ولا تنتقل حالة
 * صف (قائمته المفتوحة) لصف آخر، والنسخ المكررة
 * المتطابقة تبقى مميزة المفاتيح والوسوم.
 */
/**
 * الجولة 32 (حزمة E): رأس «غير مصنّف» كان يدّعي لكل
 * مقاطعه «لم يقترب صوته من ألبوم بيقين» بينما فيها
 * لم يُمسح بعد وفشل فكّ وبلا ألبوم أصلاً واقتراحات —
 * سبب كل مقطع بجانبه، والرأس يقول المشترك الصادق فقط.
 */
internal fun unclassifiedHeaderText(count: Int): String =
    "$count مقطعاً بلا ألبوم مؤكد — سبب كل مقطع بجانبه، " +
        "انقل أيّاً منها بضغطة فيتعلّم التطبيق."

internal fun trackOccurrences(ids: List<String>): List<Int> {
    val seen = HashMap<String, Int>(ids.size)
    return ids.map { id ->
        val occurrence = seen.getOrDefault(id, 0)
        seen[id] = occurrence + 1
        occurrence
    }
}

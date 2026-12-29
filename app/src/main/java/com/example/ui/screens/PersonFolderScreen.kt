package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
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
import com.example.media.normalizePersonName
import com.example.media.stripMediaExtension
import com.example.ui.components.MediaArtworkThumb
import com.example.ui.components.SectionContainer
import com.example.ui.components.SectionRowDivider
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
 * تبسيط 2026-12-26 (حكم علي على v1.0.76: البطاقات
 * والقوائم مزدحمة، ثم «قم باضافة حاويات»): حاوية
 * قسم واحدة هادئة لكل قسم (SectionContainer) وصفوف
 * مسطحة بفواصل رفيعة، إجراءات صغيرة في رأس الحاوية،
 * وبلا شرح تعليمي في الواجهة. المقاطع الموسّعة تبقى
 * عناصر كسولة في القائمة الرئيسة (شخص بآلاف المقاطع
 * لا يُركَّب دفعة واحدة) وتظهر مسطحة تحت قسمها،
 * فتنقسم حاوية الصفوف حولها عند التوسيع.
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
        // التنفس بين الحاويات بفواصل صريحة؛ داخل القسم
        // الواحد لا فجوات — صفوفه متصلة بفواصل رفيعة.
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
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
        item(key = "person_spacer_scan") {
            Spacer(modifier = Modifier.height(20.dp))
        }

        if (showAlbums && speakerAlbums != null) {
            speakerAlbumsItems(
                result = speakerAlbums,
                mediaType = mediaType,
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
        if (!showAlbums) {
            if (result.suggestions.isNotEmpty()) {
                item(key = "person_suggestions") {
                    SectionContainer(
                        title = "اقتراحات الدمج",
                        countText = "${result.suggestions.size}"
                    ) {
                        result.suggestions.forEachIndexed { index, suggestion ->
                            if (index > 0) SectionRowDivider()
                            SuggestionRow(
                                suggestion = suggestion,
                                onAccept = {
                                    onAcceptSuggestion(suggestion)
                                },
                                onReject = {
                                    onRejectSuggestion(suggestion)
                                }
                            )
                        }
                    }
                }
                item(key = "person_spacer_suggestions") {
                    Spacer(modifier = Modifier.height(20.dp))
                }
            }

            if (result.groups.isEmpty()) {
                item(key = "person_folder_empty") {
                    SectionContainer(
                        title = null,
                        modifier = Modifier.testTag("person_folder_intro")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .background(
                                        MaterialTheme.colorScheme
                                            .surfaceContainerHigh
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Person,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = "لا توجد مقاطع بعد",
                                color = MaterialTheme.colorScheme.onSurface,
                                style = MaterialTheme.typography.titleMedium
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "نزّل أو استورد مقاطع وستُجمع هنا تلقائياً",
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall
                            )
                            if (canUndoDecision) {
                                Spacer(modifier = Modifier.height(4.dp))
                                TextButton(
                                    onClick = onUndoDecision,
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("person_folder_undo")
                                ) {
                                    Text("تراجع عن آخر قرار")
                                }
                            }
                        }
                    }
                }
            } else {
                personGroupsItems(
                    groups = result.groups,
                    mediaType = mediaType,
                    namedPersons = namedPersons,
                    expandedGroups = currentExpansion.groups,
                    onToggleGroup = { groupKey ->
                        updateExpansion(
                            currentExpansion.toggleGroup(groupKey)
                        )
                    },
                    currentPlayingItem = currentPlayingItem,
                    isPlaying = isPlaying,
                    onPlayTrack = onPlayTrack,
                    onShufflePlay = onShufflePlay,
                    onToggleFavorite = onToggleFavorite,
                    onShare = onShare,
                    onMergeRequest = { mergeGroup = it },
                    onMoveTrackRequest = { track, fromName ->
                        moveTrack = track
                        moveFromName = fromName
                    },
                    canUndoDecision = canUndoDecision,
                    onUndoDecision = onUndoDecision
                )
            }
        }
    }

    mergeGroup?.let { group ->
        PersonPickerDialog(
            title = "دمج هذا المجلد مع شخص آخر",
            explanation = "ستنتقل كل مقاطع هذا المجلد إلى الشخص المختار، " +
                "ويُحفَظ القرار فيبقى بعد إعادة تشغيل التطبيق.",
            persons = namedPersons.filter { it != group.name },
            sourceName = group.name,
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
            sourceName = moveFromName,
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
            explanation = "سيبقى الاسم كما تكتبه.",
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
            explanation = "أنشئ الألبوم ثم انقل مقاطعه إليه من قائمة كل مقطع.",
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
                "سينتقل إلى الألبوم المختار.",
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

/**
 * صف اقتراح دمج مسطح داخل حاوية الاقتراحات: السبب
 * باختصار وإجراءان صغيران، بلا بطاقة سؤال مستقلة.
 */
@Composable
private fun SuggestionRow(
    suggestion: PersonMergeSuggestion,
    onAccept: () -> Unit,
    onReject: () -> Unit = {}
) {
    val fromLabel = suggestion.fromName.ifBlank {
        "${suggestion.fromTrackKeys.size} مقطع بلا اسم"
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag("person_merge_suggestion_${suggestion.intoName}")
    ) {
        Text(
            text = "قد يكون «$fromLabel» هو «${suggestion.intoName}» نفسه",
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = suggestion.reason,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(
                onClick = onReject,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag(
                        "person_merge_suggestion_reject_" +
                            suggestion.intoName
                    )
            ) {
                Text("ليس الشخص نفسه")
            }
            TextButton(
                onClick = onAccept,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag(
                        "person_merge_suggestion_accept_" +
                            suggestion.intoName
                    )
            ) {
                Text("دمج في «${suggestion.intoName}»")
            }
        }
    }
}

/**
 * مجلدات الأشخاص (فرز نصي) حاوية واحدة بصفوف مسطحة؛
 * مقاطع المجلد الموسّع عناصر كسولة تحت الحاوية،
 * فتنقسم الحاوية حولها وتبقى المقاطع ملاصقة لمجلدها.
 * الجولة 20: مجموعتان قد تحملان مفتاح التجميع نفسه —
 * ترتيب الظهور يميّز اللاحقة وحدها فتبقى حالة الأولى.
 */
private fun LazyListScope.personGroupsItems(
    groups: List<PersonFolderGroup>,
    mediaType: MediaType,
    namedPersons: List<String>,
    expandedGroups: Set<String>,
    onToggleGroup: (String) -> Unit,
    currentPlayingItem: MediaItemData?,
    isPlaying: Boolean,
    onPlayTrack: (MediaItemData, List<MediaItemData>, Int) -> Unit,
    onShufflePlay: (List<MediaItemData>) -> Unit,
    onToggleFavorite: (MediaItemData) -> Unit,
    onShare: (MediaItemData) -> Unit,
    onMergeRequest: (PersonFolderGroup) -> Unit,
    onMoveTrackRequest: (MediaItemData, String) -> Unit,
    canUndoDecision: Boolean,
    onUndoDecision: () -> Unit
) {
    val occurrences = trackOccurrences(groups.map { personGroupKey(it) })
    val keyed = groups.mapIndexed { index, group ->
        val base = personGroupKey(group)
        val key = if (occurrences[index] == 0) {
            base
        } else {
            "$base#${occurrences[index]}"
        }
        group to key
    }
    // مقاطع متصلة من الصفوف تنتهي عند مجلد موسّع.
    val segments = mutableListOf<List<Pair<PersonFolderGroup, String>>>()
    var current = mutableListOf<Pair<PersonFolderGroup, String>>()
    for (entry in keyed) {
        current.add(entry)
        if (entry.second in expandedGroups) {
            segments.add(current)
            current = mutableListOf()
        }
    }
    if (current.isNotEmpty()) segments.add(current)

    segments.forEachIndexed { segmentIndex, segment ->
        item(key = "person_groups_seg_${segment.first().second}") {
            SectionContainer(
                title = if (segmentIndex == 0) {
                    if (mediaType == MediaType.AUDIO) {
                        "مجلدات الصوت"
                    } else {
                        "مجلدات الفيديو"
                    }
                } else {
                    null
                },
                modifier = if (segmentIndex == 0) {
                    Modifier.testTag("person_folder_intro")
                } else {
                    Modifier
                },
                countText = if (segmentIndex == 0) {
                    "${groups.size}"
                } else {
                    null
                },
                headerAction = if (segmentIndex == 0 &&
                    canUndoDecision
                ) {
                    {
                        TextButton(
                            onClick = onUndoDecision,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("person_folder_undo")
                        ) {
                            Text("تراجع")
                        }
                    }
                } else {
                    null
                }
            ) {
                segment.forEachIndexed { index, (group, groupKey) ->
                    if (index > 0) SectionRowDivider()
                    PersonFolderRow(
                        group = group,
                        expanded = groupKey in expandedGroups,
                        onToggleExpanded = { onToggleGroup(groupKey) },
                        onPlayTrack = onPlayTrack,
                        onShufflePlay = onShufflePlay,
                        canMerge = namedPersons.any { it != group.name },
                        onMergeRequest = { onMergeRequest(group) }
                    )
                }
            }
        }
        val (group, groupKey) = segment.last()
        if (groupKey in expandedGroups) {
            // الجولة 18: مفتاح بترتيب ظهور المعرّف لا
            // بالموضع المطلق — إدراج في الأعلى لا يبدّل
            // هوية بقية الصفوف.
            val trackOccurrences = trackOccurrences(
                group.tracks.map { it.id }
            )
            itemsIndexed(
                group.tracks,
                key = { index, track ->
                    "person_track_${groupKey}_${track.id}" +
                        "#${trackOccurrences[index]}"
                },
                contentType = { _, _ -> "person_track" }
            ) { index, track ->
                PersonFolderTrackRow(
                    track = track,
                    occurrence = trackOccurrences[index],
                    isCurrent = currentPlayingItem?.id == track.id,
                    isPlaying = isPlaying &&
                        currentPlayingItem?.id == track.id,
                    onClick = { onPlayTrack(track, group.tracks, index) },
                    onToggleFavorite = { onToggleFavorite(track) },
                    onShare = { onShare(track) },
                    moveLabel = "نقل إلى شخص آخر",
                    onMove = { onMoveTrackRequest(track, group.name) }
                )
            }
        }
    }
}

/**
 * صف مجلد شخص مسطح: مصغر واسم وعدد+مدة بسطر واحد
 * وتشغيل رئيسي؛ العشوائي والدمج في قائمة النقاط.
 */
@Composable
private fun PersonFolderRow(
    group: PersonFolderGroup,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onPlayTrack: (MediaItemData, List<MediaItemData>, Int) -> Unit,
    onShufflePlay: (List<MediaItemData>) -> Unit,
    canMerge: Boolean,
    onMergeRequest: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val firstTrack = group.tracks.firstOrNull()
    val displayName = group.name.ifBlank {
        if (group.confidence == PersonFolderConfidence.LOW) {
            "مجموعة بالصورة"
        } else {
            "غير معروف"
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(onClick = onToggleExpanded)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag("person_folder_card_$displayName")
            .semantics {
                stateDescription = if (expanded) "موسّع" else "مطوي"
            },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            modifier = Modifier.size(44.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                MediaArtworkThumb(
                    item = group.coverTrack,
                    iconSize = 22.dp,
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
            Text(
                text = (if (group.mediaType == MediaType.AUDIO) {
                    "مجلد صوت"
                } else {
                    "مجلد فيديو"
                }) + " • " + formatCountWithDurationSuffix(
                    "${group.tracks.size} مقطعاً",
                    group.totalDurationMs
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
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
            modifier = Modifier.size(20.dp)
        )
        if (firstTrack != null) {
            FilledTonalIconButton(
                onClick = { onPlayTrack(firstTrack, group.tracks, 0) },
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor =
                        MaterialTheme.colorScheme.secondaryContainer,
                    contentColor =
                        MaterialTheme.colorScheme.onSecondaryContainer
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
        Box {
            IconButton(
                onClick = { menuExpanded = true },
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.MoreVert,
                    contentDescription = "خيارات مجلد $displayName",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false }
            ) {
                if (firstTrack != null) {
                    DropdownMenuItem(
                        text = { Text("تشغيل عشوائي") },
                        leadingIcon = {
                            Icon(
                                Icons.Default.Shuffle,
                                contentDescription = null
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onShufflePlay(group.tracks)
                        },
                        modifier = Modifier.testTag(
                            "person_folder_shuffle_$displayName"
                        )
                    )
                }
                if (canMerge) {
                    DropdownMenuItem(
                        text = { Text("دمج مع شخص آخر") },
                        leadingIcon = {
                            Icon(
                                Icons.AutoMirrored.Filled.CallMerge,
                                contentDescription = null
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onMergeRequest()
                        },
                        modifier = Modifier.testTag(
                            "person_folder_merge_" +
                                group.name.ifBlank { "غير معروف" }
                        )
                    )
                }
            }
        }
    }
}

/**
 * صف مقطع مسطح تحت قسمه: عنوان ومدة بسطر واحد،
 * وبقية الإجراءات في قائمة النقاط. بلا بطاقة ولا ظل؛
 * الحالي مميز بخلفية هادئة فقط.
 */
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
    moveLabel: String,
    onMove: () -> Unit,
    onRemoveFromAlbum: (() -> Unit)? = null
) {
    var menuExpanded by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 24.dp, end = 8.dp)
                .then(
                    if (isCurrent) {
                        Modifier.background(
                            MaterialTheme.colorScheme.secondaryContainer
                                .copy(alpha = 0.45f),
                            RoundedCornerShape(12.dp)
                        )
                    } else {
                        Modifier
                    }
                )
                .clickable(onClick = onClick)
                .heightIn(min = 56.dp)
                .padding(horizontal = 8.dp, vertical = 6.dp)
                .testTag(
                    if (occurrence == 0) {
                        "person_folder_track_${track.id}"
                    } else {
                        "person_folder_track_${track.id}_occ$occurrence"
                    }
                ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    MediaArtworkThumb(
                        item = track,
                        iconSize = 20.dp,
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
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = listOfNotNull(
                        if (track.durationMs > 0) {
                            MediaTimeFormatter.formatMs(track.durationMs)
                        } else if (track.mediaType == MediaType.VIDEO) {
                            "فيديو"
                        } else {
                            "صوت"
                        },
                        if (isPlaying) "يُشغَّل الآن" else null
                    ).joinToString(" • "),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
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
                        text = { Text(moveLabel) },
                        leadingIcon = {
                            Icon(
                                Icons.AutoMirrored.Filled.CallMerge,
                                contentDescription = null
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onMove()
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
        SectionRowDivider()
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
 * حكم اسم «شخص جديد» في منتقي الدمج/النقل (البند
 * 1564، درز نقي): القائمة تستثني المصدر لكن الإنشاء
 * كان يقبل اسمه نفسه فيمرّ دمج/نقل ذاتي يُثبّت
 * المقاطع مكانها برسالة نجاح كاذبة. المطابقة بعد
 * [normalizePersonName] كما في بقية التجميع، واسم
 * موجود في القائمة يُنبَّه لاختياره منها لا إنشاء
 * مكرر له.
 */
internal enum class NewPersonNameVerdict {
    OK,
    BLANK,
    SAME_AS_SOURCE,
    EXISTING
}

internal fun newPersonNameVerdict(
    name: String,
    sourceName: String?,
    persons: List<String>
): NewPersonNameVerdict {
    val trimmed = name.trim()
    if (trimmed.isBlank()) return NewPersonNameVerdict.BLANK
    val normalized = normalizePersonName(trimmed)
    if (normalized.isBlank()) return NewPersonNameVerdict.BLANK
    if (sourceName != null &&
        normalized == normalizePersonName(sourceName)
    ) {
        return NewPersonNameVerdict.SAME_AS_SOURCE
    }
    if (persons.any { normalizePersonName(it) == normalized }) {
        return NewPersonNameVerdict.EXISTING
    }
    return NewPersonNameVerdict.OK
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
    onDismiss: () -> Unit,
    sourceName: String? = null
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
            onPick = onPick,
            sourceName = sourceName
        )
    }
}

/** عناصر منتقي الشخص الكسولة — منفصلة لتُختبر بلا نافذة حوار. */
internal fun LazyListScope.personPickerItems(
    explanation: String,
    persons: List<String>,
    newPersonName: String,
    onNewPersonNameChange: (String) -> Unit,
    onPick: (String) -> Unit,
    sourceName: String? = null
) {
                val newNameVerdict = newPersonNameVerdict(
                    newPersonName, sourceName, persons
                )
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
                    Column {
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
                                    if (newNameVerdict ==
                                        NewPersonNameVerdict.OK
                                    ) {
                                        onPick(name)
                                    }
                                },
                                enabled = newNameVerdict ==
                                    NewPersonNameVerdict.OK,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("person_picker_create")
                            ) {
                                Text("إنشاء")
                            }
                        }
                        when (newNameVerdict) {
                            NewPersonNameVerdict.SAME_AS_SOURCE -> Text(
                                text = "هذا هو الشخص الحالي نفسه — " +
                                    "اكتب اسم شخص آخر أو اختر من القائمة.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier
                                    .testTag("person_picker_same_as_source")
                            )
                            NewPersonNameVerdict.EXISTING -> Text(
                                text = "يوجد شخص بهذا الاسم في القائمة — " +
                                    "اختره منها بدل إنشائه من جديد.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier
                                    .testTag("person_picker_existing_name")
                            )
                            else -> Unit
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
 * حاوية حالة الفرز التلقائي: سطر حالة مختصر واحد
 * وتقدم عند الجري، وإجراء المسح صغيراً في رأس
 * الحاوية. الشرح الطويل مكانه الإعدادات لا الواجهة.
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
    val engineOff = engineAvailable == false || scanState.engineUnavailable
    SectionContainer(
        title = "الفرز التلقائي",
        modifier = Modifier.testTag("voiceprint_scan_card"),
        headerAction = if (engineOff) {
            null
        } else {
            {
                if (scanState.running) {
                    TextButton(
                        onClick = onStopScan,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("voiceprint_scan_stop")
                    ) {
                        Text("إيقاف")
                    }
                } else {
                    TextButton(
                        onClick = onStartScan,
                        modifier = Modifier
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
                                    "إعادة المتعذّر " +
                                        "(${diagnostics?.failedTracks})"
                                hasAlbums ||
                                    (diagnostics?.voiceprintedTracks
                                        ?: 0) > 0 ->
                                    "مسح الجديد"
                                else -> "مسح المكتبة"
                            }
                        )
                    }
                }
            }
        }
    ) {
        Text(
            text = when {
                engineOff ->
                    "الفرز بصوت المتحدث غير متاح على هذا الجهاز"
                // الجولة 25: توقف معلن بعد استنفاد إعادة
                // المحاولة — ما حُسب محفوظ والمسح اليدوي
                // يستأنف من حيث وقف.
                scanState.retriesExhausted ->
                    "توقف المسح عند ${scanState.done} من " +
                        "${scanState.total} مقطعاً — ما حُسب محفوظ"
                scanState.running && scanState.total > 0 ->
                    "جارٍ الفرز… ${scanState.done} من " +
                        "${scanState.total} مقطعاً"
                scanState.running ->
                    "جارٍ بدء الفرز…"
                // الجولة 23: مسح جزئي بلا ألبومات بعد —
                // الألبومات تُقترح من مكتبة كاملة.
                diagnostics != null &&
                    diagnostics.albumCount == 0 &&
                    diagnostics.voiceprintedTracks > 0 &&
                    diagnostics.notScannedTracks > 0 ->
                    "بصمات ${diagnostics.voiceprintedTracks} من " +
                        "${diagnostics.totalTracks} مقطعاً — أكمل المسح"
                diagnostics != null &&
                    diagnostics.voiceprintedTracks > 0 ->
                    "مصنّف ${diagnostics.classifiedTracks} من " +
                        "${diagnostics.totalTracks} مقطعاً " +
                        "(${diagnostics.coveragePercent}٪) • " +
                        "${diagnostics.albumCount} ألبوماً • " +
                        "غير مصنّف ${diagnostics.unclassifiedTracks}"
                else ->
                    "لم تُفرز المكتبة بصوت المتحدث بعد"
            },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .testTag("voiceprint_scan_status")
        )
        if (scanState.running && scanState.total > 0) {
            LinearProgressIndicator(
                progress = {
                    scanState.done.toFloat() /
                        scanState.total.coerceAtLeast(1)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            )
        }
    }
}

/**
 * قسم الألبومات: اقتراحات دمج (إن وُجدت) في حاويتها،
 * ثم الألبومات صفوفاً مسطحة في حاوية واحدة وإنشاء
 * جديد إجراء صغير في رأسها، ثم «غير مصنّف» حاوية
 * قابلة للطي. مقاطع الألبوم الموسّع عناصر كسولة تحت
 * الحاوية فتنقسم حولها وتبقى ملاصقة لألبومها.
 * أمر علي 2026-12-26: لا بطاقات تأكيد لشك بصمة
 * الصوت — الإسناد تلقائي والمشكوك غير مصنّف بصمت.
 */
private fun LazyListScope.speakerAlbumsItems(
    result: SpeakerAlbumsResult,
    mediaType: MediaType,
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
    // الجولة 23: اقتراحات دمج ألبومين انقسم بهما شخص
    // واحد — قبول يدمج الأصغر في الأكبر، ورفض يُحفَظ
    // فلا يتكرر.
    if (result.mergeSuggestions.isNotEmpty()) {
        item(key = "album_merge_suggestions") {
            SectionContainer(
                title = "اقتراحات الدمج",
                countText = "${result.mergeSuggestions.size}"
            ) {
                result.mergeSuggestions.forEachIndexed { index, suggestion ->
                    if (index > 0) SectionRowDivider()
                    AlbumMergeSuggestionRow(
                        suggestion = suggestion,
                        onAccept = {
                            onAcceptAlbumMergeSuggestion(suggestion)
                        },
                        onReject = {
                            onRejectAlbumMergeSuggestion(
                                suggestion.fromAlbumId,
                                suggestion.intoAlbumId
                            )
                        }
                    )
                }
            }
        }
        item(key = "speaker_spacer_suggestions") {
            Spacer(modifier = Modifier.height(20.dp))
        }
    }

    val segments = mutableListOf<List<SpeakerAlbumView>>()
    var current = mutableListOf<SpeakerAlbumView>()
    for (album in result.albums) {
        current.add(album)
        if (album.def.id in expandedAlbums) {
            segments.add(current)
            current = mutableListOf()
        }
    }
    if (current.isNotEmpty()) segments.add(current)

    segments.forEachIndexed { segmentIndex, segment ->
        item(key = "speaker_albums_seg_${segment.first().def.id}") {
            SectionContainer(
                title = if (segmentIndex == 0) {
                    if (mediaType == MediaType.AUDIO) {
                        "ألبومات الصوت"
                    } else {
                        "ألبومات الفيديو"
                    }
                } else {
                    null
                },
                modifier = if (segmentIndex == 0) {
                    Modifier.testTag("person_folder_intro")
                } else {
                    Modifier
                },
                countText = if (segmentIndex == 0) {
                    "${result.albums.size}"
                } else {
                    null
                },
                headerAction = if (segmentIndex == 0) {
                    {
                        TextButton(
                            onClick = onCreateRequest,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("speaker_album_create")
                                .semantics {
                                    contentDescription = "إنشاء ألبوم جديد"
                                }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("جديد")
                        }
                    }
                } else {
                    null
                }
            ) {
                segment.forEachIndexed { index, album ->
                    if (index > 0) SectionRowDivider()
                    SpeakerAlbumRow(
                        album = album,
                        expanded = album.def.id in expandedAlbums,
                        onToggleExpanded = {
                            onToggleAlbum(album.def.id)
                        },
                        onPlayTrack = onPlayTrack,
                        onShufflePlay = onShufflePlay,
                        onRenameRequest = { onRenameRequest(album) },
                        onMergeRequest = { onMergeRequest(album) },
                        onDeleteRequest = { onDeleteRequest(album) }
                    )
                }
            }
        }
        val album = segment.last()
        if (album.def.id in expandedAlbums) {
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
                PersonFolderTrackRow(
                    track = assignment.track,
                    occurrence = occurrences[index],
                    isCurrent = currentPlayingItem?.id ==
                        assignment.track.id,
                    isPlaying = isPlaying &&
                        currentPlayingItem?.id == assignment.track.id,
                    onClick = {
                        onPlayTrack(assignment.track, album.tracks, index)
                    },
                    onToggleFavorite = {
                        onToggleFavorite(assignment.track)
                    },
                    onShare = { onShare(assignment.track) },
                    moveLabel = "نقل إلى ألبوم آخر",
                    onMove = { onMoveTrackRequest(assignment) },
                    onRemoveFromAlbum = {
                        onRemoveTrackFromAlbum(
                            assignment.track, album.def.id
                        )
                    }
                )
            }
        }
    }

    if (result.unclassified.isNotEmpty()) {
        item(key = "speaker_spacer_unclassified") {
            Spacer(modifier = Modifier.height(20.dp))
        }
        item(key = "speaker_album_unclassified") {
            SectionContainer(
                title = "غير مصنّف",
                modifier = Modifier
                    .testTag("speaker_album_unclassified")
                    .clickable(onClick = onToggleUnclassified)
                    .semantics {
                        stateDescription =
                            if (expandedUnclassified) "موسّع" else "مطوي"
                    },
                countText = "${result.unclassified.size} مقطعاً",
                headerAction = {
                    Icon(
                        imageVector = if (expandedUnclassified) {
                            Icons.Default.ExpandLess
                        } else {
                            Icons.Default.ExpandMore
                        },
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                }
            ) {
                // الرأس وحده عند الطي؛ المقاطع عناصر كسولة
                // تحت الحاوية عند التوسيع.
            }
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
                    moveLabel = "نقل إلى ألبوم",
                    onMove = { onMoveTrackRequest(assignment) }
                )
            }
        }
    }
}

/** صف اقتراح دمج ألبومين مسطح: قبول ورفض صغيران. */
@Composable
private fun AlbumMergeSuggestionRow(
    suggestion: SpeakerAlbumMergeSuggestion,
    onAccept: () -> Unit,
    onReject: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag(
                "album_merge_suggestion_${suggestion.fromAlbumId}_" +
                    suggestion.intoAlbumId
            )
    ) {
        Text(
            text = "دمج «${suggestion.fromName}» في " +
                "«${suggestion.intoName}»؟",
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = suggestion.reason,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(
                onClick = onReject,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag(
                        "album_merge_suggestion_reject_" +
                            suggestion.fromAlbumId
                    )
            ) {
                Text("ليس الشخص نفسه")
            }
            TextButton(
                onClick = onAccept,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag(
                        "album_merge_suggestion_accept_" +
                            suggestion.fromAlbumId
                    )
            ) {
                Text("نعم، ادمج")
            }
        }
    }
}

/**
 * صف ألبوم صوت مسطح: مصغر واسم وعدد+مدة بسطر واحد
 * وتشغيل رئيسي؛ العشوائي والتسمية والدمج والحذف في
 * قائمة النقاط.
 */
@Composable
private fun SpeakerAlbumRow(
    album: SpeakerAlbumView,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onPlayTrack: (MediaItemData, List<MediaItemData>, Int) -> Unit,
    onShufflePlay: (List<MediaItemData>) -> Unit,
    onRenameRequest: () -> Unit,
    onMergeRequest: () -> Unit,
    onDeleteRequest: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val displayName = album.def.displayName.ifBlank { "ألبوم بلا اسم" }
    val unnamed = album.def.name.isBlank()
    val firstTrack = album.tracks.firstOrNull()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(onClick = onToggleExpanded)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag("speaker_album_card_${album.def.id}")
            .semantics {
                stateDescription = if (expanded) "موسّع" else "مطوي"
            },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            modifier = Modifier.size(44.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                MediaArtworkThumb(
                    item = album.coverTrack,
                    iconSize = 22.dp,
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
            Text(
                text = listOfNotNull(
                    if (album.mediaType == MediaType.AUDIO) {
                        "ألبوم صوت"
                    } else {
                        "ألبوم فيديو"
                    },
                    formatCountWithDurationSuffix(
                        "${album.assignments.size} مقطعاً",
                        album.totalDurationMs
                    ),
                    if (unnamed) "اسم مقترح" else null
                ).joinToString(" • "),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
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
            modifier = Modifier.size(20.dp)
        )
        if (firstTrack != null) {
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
                if (firstTrack != null) {
                    DropdownMenuItem(
                        text = { Text("تشغيل عشوائي") },
                        leadingIcon = {
                            Icon(
                                Icons.Default.Shuffle,
                                contentDescription = null
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onShufflePlay(album.tracks)
                        },
                        modifier = Modifier.testTag(
                            "speaker_album_shuffle_${album.def.id}"
                        )
                    )
                }
                DropdownMenuItem(
                    text = { Text("تسمية الألبوم") },
                    leadingIcon = {
                        Icon(Icons.Default.Edit, contentDescription = null)
                    },
                    onClick = {
                        menuExpanded = false
                        onRenameRequest()
                    },
                    modifier = Modifier.testTag(
                        "speaker_album_name_${album.def.id}"
                    )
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

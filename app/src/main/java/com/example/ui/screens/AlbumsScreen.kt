package com.example.ui.screens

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.media.AlbumGroup
import com.example.media.MediaItemData
import com.example.media.formatCountWithDurationSuffix
import com.example.media.toggleAlbumExpansion
import com.example.ui.components.MediaArtworkThumb

/**
 * v1.0.20 (557) — عرض الألبومات: بطاقة لكل ألبوم (اسمه +
 * فنانيه + عدده ومدته)، تنفتح على مقاطعه بترتيب المقطع
 * (قرص، رقم، عنوان).
 *
 * - الجولة 17 (حزمة B، تدقيق بند 22 — نصفه الباقي):
 *   قائمة كسولة خاصة بهذا العرض خارج قائمة المضيف،
 *   كبطاقة مجلد الشخص في الجولة 16 — رأس كل ألبوم
 *   عنصر مستقل ومقاطع الموسّع عناصر مستقلة بمفاتيح
 *   ثابتة، فألبوم بآلاف المقاطع لا يُركَّب دفعة
 *   واحدة عند التوسيع. حالة التوسيع بمفتاح مجموعة
 *   الألبوم في الشاشة، تتبع الألبوم لا الموضع.
 * - الغلاف لكل مقطع: صفوف المقاطع تعرض `artworkUri`
 *   الخاص بكل مقطع عبر `AudioTrackRowItem`؛ صورة رأس
 *   البطاقة غلاف أول مقطع كصورة رأس فقط، لا كغلاف
 *   للصفوف (قاعدة v1.0.18: لا تسريب لغلاف أول مقطع
 *   لباقي الألبوم).
 * - التشغيل: نقرة مقطع تشغّله بطابور الألبوم بترتيب
 *   المقطع (`onPlayTrack`)؛ زر التشغيل في الرأس يبدأ
 *   من المقطع الأول. لا تُستعمل `playAudio` هنا أبداً
 *   (طابورها المكتبة كلها).
 * - الجولة 19 (باقي 18): مفاتيح المقاطع بترتيب ظهور
 *   المعرّف لا بالموضع المطلق، ونقرة نسخة مكررة
 *   متطابقة تمرّر موضع ظهورها المنقور فلا تقفز لأول
 *   ظهور — النمط نفسه الذي أُصلح في مجلد الشخص.
 * - الجولة 20 (باقي 19): حالة التوسيع مرفوعة
 *   للـViewModel ([expandedAlbums]) فتبقى عند مغادرة
 *   العرض والعودة داخل الجلسة كعرض مجلد الشخص —
 *   كانت `remember` محلية تُنسى عند فكّ التركيب.
 */
@Composable
fun AlbumsScreen(
    albums: List<AlbumGroup>,
    currentPlayingItem: MediaItemData?,
    isPlaying: Boolean,
    // الجولة 19: الموضع الثالث موضع الظهور المنقور —
    // نسخة مكررة متطابقة تُشغَّل من ظهورها لا الأول.
    onPlayTrack: (MediaItemData, List<MediaItemData>, Int) -> Unit,
    onToggleFavorite: (MediaItemData) -> Unit,
    onPlayNext: (MediaItemData) -> Unit,
    onAddToQueue: (MediaItemData) -> Unit,
    onAddToPlaylist: (MediaItemData) -> Unit,
    onShare: (MediaItemData) -> Unit,
    onPickManualArtwork: (MediaItemData) -> Unit,
    onRemoveManualArtwork: (MediaItemData) -> Unit,
    onExcludeTrack: (MediaItemData) -> Unit,
    onExcludeFolder: (MediaItemData) -> Unit,
    modifier: Modifier = Modifier,
    /**
     * الجولة 20: مفاتيح الألبومات الموسّعة مرفوعة
     * تعيش في الـViewModel طوال الجلسة؛ null = حالة
     * محلية محفوظة (اختبارات/لقطات بلا مضيف).
     */
    expandedAlbums: Set<String>? = null,
    onExpandedAlbumsChange: (Set<String>) -> Unit = {},
    // الجولة 22 (حزمة C): التحديد المتعدد داخل
    // الألبوم — حالته عند المضيف (MusicScreen) فتُشارك
    // مع قائمة الأغاني، وزر رأس الألبوم يحدد مقاطعه
    // كلها ويدخل وضع التحديد. افتراضيات فارغة
    // للسياقات بلا تحديد (اختبارات/لقطات).
    selectionMode: Boolean = false,
    selectedIds: Set<String> = emptySet(),
    onToggleSelect: (MediaItemData) -> Unit = {},
    onSelectAlbumTracks: (List<MediaItemData>) -> Unit = {},
    onEditTags: ((MediaItemData) -> Unit)? = null,
    onResetTags: ((MediaItemData) -> Unit)? = null,
    onStartBulkSelect: ((MediaItemData) -> Unit)? = null,
    /** حشوة القائمة الكسولة — المضيفة تحجز أسفلها للمشغّل المصغّر. */
    contentPadding: PaddingValues = PaddingValues(bottom = 148.dp)
) {
    // الجولة 17 (22): حالة التوسيع بمفاتيح ثابتة —
    // المقاطع الموسّعة عناصر كسولة مستقلة.
    // الجولة 20 (باقي 19): المضيف يرفعها للـViewModel
    // فتبقى عند مغادرة العرض والعودة داخل الجلسة؛
    // بلا رفع تبقى محلية محفوظة عبر التدوير.
    var localExpanded: Set<String> by rememberSaveable(
        key = "albums_expansion",
        stateSaver = listSaver<Set<String>, String>(
            save = { it.toList() },
            restore = { it.toSet() }
        )
    ) { mutableStateOf(emptySet()) }
    val currentExpanded = expandedAlbums ?: localExpanded
    fun toggleExpanded(cardKey: String) {
        val next = toggleAlbumExpansion(currentExpanded, cardKey)
        if (expandedAlbums != null) {
            onExpandedAlbumsChange(next)
        } else {
            localExpanded = next
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (albums.isEmpty()) {
            item(key = "albums_empty") {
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
                                imageVector = Icons.Default.MusicNote,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "لا توجد ألبومات بعد",
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "استورد موسيقى بوسوم الألبوم أو امسح الجهاز",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }

        albums.forEach { album ->
            val cardKey = albumCardKey(album)
            val expanded = cardKey in currentExpanded
            item(key = "album_$cardKey") {
                AlbumCardHeader(
                    album = album,
                    cardKey = cardKey,
                    expanded = expanded,
                    onToggleExpanded = { toggleExpanded(cardKey) },
                    onPlayTrack = onPlayTrack,
                    onSelectAlbumTracks = onSelectAlbumTracks
                )
            }
            if (expanded) {
                // الجولة 19: مفتاح بترتيب ظهور المعرّف لا
                // بالموضع المطلق — إدراج في الأعلى لا
                // يبدّل هوية بقية الصفوف.
                val occurrences = trackOccurrences(
                    album.tracks.map { it.id }
                )
                itemsIndexed(
                    album.tracks,
                    key = { index, track ->
                        "album_track_${cardKey}_${track.id}" +
                            "#${occurrences[index]}"
                    },
                    contentType = { _, _ -> "album_track" }
                ) { index, track ->
                    val isCurrent = currentPlayingItem?.id == track.id
                    Box(modifier = Modifier.padding(start = 16.dp)) {
                        AudioTrackRowItem(
                            audio = track,
                            isCurrentPlaying = isCurrent && isPlaying,
                            isSelected = isCurrent,
                            trackNumber = track.trackNumber,
                            onClick = {
                                onPlayTrack(track, album.tracks, index)
                            },
                            onToggleFavorite = {
                                onToggleFavorite(track)
                            },
                            onPlayNext = { onPlayNext(track) },
                            onAddToQueue = { onAddToQueue(track) },
                            onAddToPlaylist = {
                                onAddToPlaylist(track)
                            },
                            onShare = { onShare(track) },
                            onPickManualArtwork = {
                                onPickManualArtwork(track)
                            },
                            onRemoveManualArtwork = {
                                onRemoveManualArtwork(track)
                            },
                            onExcludeTrack = {
                                onExcludeTrack(track)
                            },
                            onExcludeFolder = {
                                onExcludeFolder(track)
                            },
                            onEditTags = onEditTags?.let { edit ->
                                { edit(track) }
                            },
                            onResetTags = onResetTags?.let { reset ->
                                { reset(track) }
                            },
                            onStartBulkSelect =
                                onStartBulkSelect?.let { start ->
                                    { start(track) }
                                },
                            selectionMode = selectionMode,
                            isBulkSelected = track.id in selectedIds,
                            onToggleBulkSelect = {
                                onToggleSelect(track)
                            }
                        )
                    }
                }
            }
        }
    }
}

/**
 * مفتاح بطاقة ألبوم ثابت فريد — باسم الألبوم وحده
 * تتصادم بطاقتا الاسم نفسه لفنانين (الجولة 15).
 */
private fun albumCardKey(album: AlbumGroup): String =
    album.groupKey.ifBlank {
        album.album + "|" + album.artistDisplay
    }

/**
 * رأس بطاقة ألبوم: صورة أول مقطع + الاسم + الفنان +
 * العدد والمدة، وزر تشغيل من الأول، ونقرة توسّع/
 * تطوي مقاطعه (عناصر كسولة تالية في القائمة).
 */
@Composable
private fun AlbumCardHeader(
    album: AlbumGroup,
    cardKey: String,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onPlayTrack: (MediaItemData, List<MediaItemData>, Int) -> Unit,
    onSelectAlbumTracks: (List<MediaItemData>) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val firstTrack = album.tracks.firstOrNull()
    val displayName = album.album.ifBlank { "بدون ألبوم" }

    ElevatedCard(
        onClick = onToggleExpanded,
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 1.dp),
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("album_card_$cardKey")
            // حالة التوسيع لقارئ الشاشة على البطاقة نفسها —
            // السهم مؤشر بصري فقط لا زر مكرر (U3).
            .semantics { stateDescription = if (expanded) "موسّع" else "مطوي" }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier.size(52.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    // صورة رأس فقط: غلاف أول مقطع يمثّل
                    // الألبوم في الرأس؛ صفوف المقاطع أدناه
                    // تعرض غلاف كل مقطع هو — لا تسريب.
                    MediaArtworkThumb(
                        item = firstTrack,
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
                        if (album.artistDisplay.isBlank()) {
                            "${album.tracks.size} مقطع"
                        } else {
                            "${album.artistDisplay} • ${album.tracks.size} مقطع"
                        },
                        album.tracks.sumOf { it.durationMs }
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (album.tracks.isNotEmpty()) {
                // الجولة 22 (حزمة C): تحديد مقاطع
                // الألبوم كلها لتحرير وسومها جماعياً.
                IconButton(
                    onClick = { onSelectAlbumTracks(album.tracks) },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("album_select_$cardKey")
                ) {
                    Icon(
                        imageVector = Icons.Default.Checklist,
                        contentDescription = "تحديد مقاطع الألبوم",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            if (firstTrack != null) {
                FilledTonalIconButton(
                    onClick = { onPlayTrack(firstTrack, album.tracks, 0) },
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    ),
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("album_play_$cardKey")
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = "تشغيل الألبوم",
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Box(
                modifier = Modifier.size(40.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

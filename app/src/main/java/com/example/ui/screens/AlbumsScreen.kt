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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.example.ui.components.MediaArtworkThumb

/**
 * v1.0.20 (557) — عرض الألبومات: بطاقة لكل ألبوم (اسمه +
 * فنانيه + عدده ومدته)، تنفتح على مقاطعه بترتيب المقطع
 * (قرص، رقم، عنوان).
 *
 * - بلا LazyColumn خاصة: عمود عادي يعيش كعنصر واحد في
 * LazyColumn شاشة الموسيقى — فلا تداخل قوائم كسولة.
 * - الغلاف لكل مقطع: صفوف المقاطع تعرض `artworkUri`
 *   الخاص بكل مقطع عبر `AudioTrackRowItem`؛ صورة رأس
 *   البطاقة غلاف أول مقطع كصورة رأس فقط، لا كغلاف
 *   للصفوف (قاعدة v1.0.18: لا تسريب لغلاف أول مقطع
 *   لباقي الألبوم).
 * - التشغيل: نقرة مقطع تشغّله بطابور الألبوم بترتيب
 *   المقطع (`onPlayTrack`)؛ زر التشغيل في الرأس يبدأ
 *   من المقطع الأول. لا تُستعمل `playAudio` هنا أبداً
 *   (طابورها المكتبة كلها).
 */
@Composable
fun AlbumsScreen(
    albums: List<AlbumGroup>,
    currentPlayingItem: MediaItemData?,
    isPlaying: Boolean,
    onPlayTrack: (MediaItemData, List<MediaItemData>) -> Unit,
    onToggleFavorite: (MediaItemData) -> Unit,
    onPlayNext: (MediaItemData) -> Unit,
    onAddToQueue: (MediaItemData) -> Unit,
    onAddToPlaylist: (MediaItemData) -> Unit,
    onShare: (MediaItemData) -> Unit,
    onPickManualArtwork: (MediaItemData) -> Unit,
    onRemoveManualArtwork: (MediaItemData) -> Unit,
    onExcludeTrack: (MediaItemData) -> Unit,
    onExcludeFolder: (MediaItemData) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (albums.isEmpty()) {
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

        albums.forEach { album ->
            AlbumCard(
                album = album,
                currentPlayingItem = currentPlayingItem,
                isPlaying = isPlaying,
                onPlayTrack = onPlayTrack,
                onToggleFavorite = onToggleFavorite,
                onPlayNext = onPlayNext,
                onAddToQueue = onAddToQueue,
                onAddToPlaylist = onAddToPlaylist,
                onShare = onShare,
                onPickManualArtwork = onPickManualArtwork,
                onRemoveManualArtwork = onRemoveManualArtwork,
                onExcludeTrack = onExcludeTrack,
                onExcludeFolder = onExcludeFolder
            )
        }
    }
}

/**
 * بطاقة ألبوم واحدة (تُعاد في عرض الفنانين أيضاً):
 * رأس بصورة أول مقطع + الاسم + الفنان + العدد والمدة،
 * وزر تشغيل من الأول، وتوسيع يعرض المقاطع بترتيبها.
 */
@Composable
fun AlbumCard(
    album: AlbumGroup,
    currentPlayingItem: MediaItemData?,
    isPlaying: Boolean,
    onPlayTrack: (MediaItemData, List<MediaItemData>) -> Unit,
    onToggleFavorite: (MediaItemData) -> Unit,
    onPlayNext: (MediaItemData) -> Unit,
    onAddToQueue: (MediaItemData) -> Unit,
    onAddToPlaylist: (MediaItemData) -> Unit,
    onShare: (MediaItemData) -> Unit,
    onPickManualArtwork: (MediaItemData) -> Unit,
    onRemoveManualArtwork: (MediaItemData) -> Unit,
    onExcludeTrack: (MediaItemData) -> Unit,
    onExcludeFolder: (MediaItemData) -> Unit,
    modifier: Modifier = Modifier
) {
    // الجولة 15: حالة التوسيع بمفتاح المجموعة الفريد —
    // بلا مفتاح كانت تنتقل لبطاقة أخرى بعد إعادة التجميع
    // (تدقيق 22)، وباسم الألبوم وحده تتصادم بطاقتا
    // الاسم نفسه لفنانين.
    val cardKey = album.groupKey.ifBlank {
        album.album + "|" + album.artistDisplay
    }
    var expanded by remember(cardKey) { mutableStateOf(false) }
    val firstTrack = album.tracks.firstOrNull()
    val displayName = album.album.ifBlank { "بدون ألبوم" }

    ElevatedCard(
        onClick = { expanded = !expanded },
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

                if (firstTrack != null) {
                    FilledTonalIconButton(
                        onClick = { onPlayTrack(firstTrack, album.tracks) },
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

            if (expanded) {
                Spacer(modifier = Modifier.height(10.dp))
                album.tracks.forEach { track ->
                    val isCurrent = currentPlayingItem?.id == track.id
                    AudioTrackRowItem(
                        audio = track,
                        isCurrentPlaying = isCurrent && isPlaying,
                        isSelected = isCurrent,
                        trackNumber = track.trackNumber,
                        onClick = {
                            onPlayTrack(track, album.tracks)
                        },
                        onToggleFavorite = { onToggleFavorite(track) },
                        onPlayNext = { onPlayNext(track) },
                        onAddToQueue = { onAddToQueue(track) },
                        onAddToPlaylist = { onAddToPlaylist(track) },
                        onShare = { onShare(track) },
                        onPickManualArtwork = { onPickManualArtwork(track) },
                        onRemoveManualArtwork = { onRemoveManualArtwork(track) },
                        onExcludeTrack = { onExcludeTrack(track) },
                        onExcludeFolder = { onExcludeFolder(track) }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
        }
    }
}

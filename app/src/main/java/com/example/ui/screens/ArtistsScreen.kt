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
import androidx.compose.material.icons.filled.Shuffle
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
import com.example.media.ArtistAlbumGroup
import com.example.media.ArtistNameSource
import com.example.media.MediaItemData
import com.example.media.formatCountWithDurationSuffix
import com.example.ui.components.MediaArtworkThumb

/**
 * v1.0.20 (557) — عرض الفنانين: بطاقة لكل فنان (اسمه +
 * عدد ألبوماته ومقاطعه)، تنفتح على ألبوماته — كل ألبوم
 * بطاقته بمقاطعه بترتيب المقطع (لا قائمة مسطحة: القائمة
 * المسطحة كانت ستعيد الترتيب الأبجدي من باب آخر).
 *
 * - بلا LazyColumn خاصة: عمود عادي يعيش كعنصر واحد في
 * LazyColumn شاشة الموسيقى — فلا تداخل قوائم كسولة.
 * - الغلاف لكل مقطع: صفوف المقاطع (عبر `AlbumCard` →
 *   `AudioTrackRowItem`) تعرض `artworkUri` الخاص بكل
 *   مقطع؛ لا تسريب لغلاف أول مقطع إلى باقي الألبوم.
 * - التشغيل: نقرة مقطع تشغّله بطابور الفنان المسطح
 *   (ألبومات بالترتيب، مقاطع بالترتيب)؛ زر التشغيل في
 *   رأس الفنان يبدأ من أول مقطع. لا تُستعمل `playAudio`
 *   هنا أبداً (طابورها المكتبة كلها).
 */
@Composable
fun ArtistsScreen(
    artists: List<ArtistAlbumGroup>,
    currentPlayingItem: MediaItemData?,
    isPlaying: Boolean,
    onPlayTrack: (MediaItemData, List<MediaItemData>) -> Unit,
    onShufflePlay: (List<MediaItemData>) -> Unit,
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
        if (artists.isEmpty()) {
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
                        text = "لا توجد ألبومات أشخاص بعد",
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "استورد ملفات صوتية أو امسح الجهاز وستُفرز لكل شخص تلقائياً",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        artists.forEach { artist ->
            ArtistCard(
                artist = artist,
                currentPlayingItem = currentPlayingItem,
                isPlaying = isPlaying,
                onPlayTrack = onPlayTrack,
                onShufflePlay = onShufflePlay,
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
 * بطاقة فنان واحدة: رأس (أيقونة + الاسم + عدد الألبومات
 * والمقاطع والمدة) وزر تشغيل من أول مقطع، وتوسيع يعرض
 * ألبوماته — كل ألبوم بطاقة `AlbumCard` بمقاطعه.
 */
@Composable
fun ArtistCard(
    artist: ArtistAlbumGroup,
    currentPlayingItem: MediaItemData?,
    isPlaying: Boolean,
    onPlayTrack: (MediaItemData, List<MediaItemData>) -> Unit,
    onShufflePlay: (List<MediaItemData>) -> Unit,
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
    var expanded by remember { mutableStateOf(false) }
    val firstTrack = artist.tracks.firstOrNull()
    val displayName = artist.name.ifBlank { "غير معروف" }
    val sourceLabel = when (artist.source) {
        ArtistNameSource.METADATA -> null
        ArtistNameSource.FOLDER -> "من مجلد الملفات"
        ArtistNameSource.FILE_NAME -> "من اسم الملف"
        ArtistNameSource.UNKNOWN -> "بلا اسم معروف"
    }

    ElevatedCard(
        onClick = { expanded = !expanded },
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 1.dp),
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("artist_card_$displayName")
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
                        // غلاف الشخص: غلاف أول مقطع له
                        // غلاف في ألبومه، وإلا أيقونة صوت.
                        MediaArtworkThumb(
                            item = artist.coverTrack,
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
                            "${artist.albums.size} ألبوم • ${artist.tracks.size} مقطع",
                            artist.tracks.sumOf { it.durationMs }
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (firstTrack != null) {
                    IconButton(
                        onClick = { onShufflePlay(artist.tracks) },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("artist_shuffle_$displayName")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Shuffle,
                            contentDescription = "تشغيل عشوائي لألبوم $displayName",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    FilledTonalIconButton(
                        onClick = { onPlayTrack(firstTrack, artist.tracks) },
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        ),
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("artist_play_$displayName")
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = "تشغيل ألبوم $displayName كاملاً",
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                Box(
                    modifier = Modifier.size(48.dp),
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
                artist.albums.forEach { album ->
                    AlbumCard(
                        album = album,
                        currentPlayingItem = currentPlayingItem,
                        isPlaying = isPlaying,
                        // نقرة مقطع في ألبوم فنان تشغّله
                        // بطابور الألبوم نفسه، لا طابور
                        // الفنان كله — فالطابور هو سياق
                        // العرض الذي نُقر فيه المقطع.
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
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
        }
    }
}

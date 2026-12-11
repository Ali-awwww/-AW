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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMerge
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
    // دمج يدوي: دمج شخص في آخر، ونقل مقطع إلى شخص آخر؛
    // الحفظ والاحترام في التجميع عند المستدعي (ViewModel).
    onMergePersons: (fromName: String, intoName: String) -> Unit = { _, _ -> },
    onMoveTrackToPerson: (MediaItemData, intoName: String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    var mergeSourceName by remember { mutableStateOf<String?>(null) }
    var moveTrack by remember { mutableStateOf<MediaItemData?>(null) }
    var moveFromName by remember { mutableStateOf("") }
    val namedPersons = artists.map { it.name }.filter { it.isNotBlank() }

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
                onExcludeFolder = onExcludeFolder,
                canMerge = artist.name.isNotBlank() && namedPersons.size > 1,
                onMergeRequest = { mergeSourceName = artist.name },
                onMoveTrackRequest = { track ->
                    moveTrack = track
                    moveFromName = artist.name
                }
            )
        }
    }

    mergeSourceName?.let { source ->
        PersonPickerDialog(
            title = "دمج «$source» مع شخص آخر",
            explanation = "ستنتقل كل مقاطع «$source» إلى الشخص المختار، " +
                "ويُحفَظ القرار فيبقى بعد إعادة تشغيل التطبيق.",
            persons = namedPersons.filter { it != source },
            onPick = { target ->
                onMergePersons(source, target)
                mergeSourceName = null
            },
            onDismiss = { mergeSourceName = null }
        )
    }

    moveTrack?.let { track ->
        PersonPickerDialog(
            title = "نقل المقطع إلى شخص آخر",
            explanation = "«${track.title}» سيظهر تحت الشخص المختار، " +
                "ويُحفَظ القرار فيبقى بعد إعادة تشغيل التطبيق.",
            persons = namedPersons.filter { it != moveFromName },
            onPick = { target ->
                onMoveTrackToPerson(track, target)
                moveTrack = null
            },
            onDismiss = { moveTrack = null }
        )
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
    canMerge: Boolean = false,
    onMergeRequest: () -> Unit = {},
    onMoveTrackRequest: (MediaItemData) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    val firstTrack = artist.tracks.firstOrNull()
    val displayName = artist.name.ifBlank { "غير معروف" }
    val sourceLabel = when (artist.source) {
        ArtistNameSource.MANUAL -> "دمج يدوي"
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
                    if (sourceLabel != null) {
                        Text(
                            text = sourceLabel,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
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
                if (canMerge) {
                    OutlinedButton(
                        onClick = onMergeRequest,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("artist_merge_$displayName")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.CallMerge,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("دمج هذا الشخص مع شخص آخر")
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                }
                artist.albums.forEach { album ->
                    ArtistAlbumSection(
                        album = album,
                        currentPlayingItem = currentPlayingItem,
                        isPlaying = isPlaying,
                        // نقرة مقطع في ألبوم شخص تشغّله
                        // بطابور الألبوم نفسه، لا طابور
                        // الشخص كله — فالطابور هو سياق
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
                        onExcludeFolder = onExcludeFolder,
                        onMoveTrackRequest = onMoveTrackRequest
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
        }
    }
}

/**
 * ألبوم واحد داخل بطاقة شخص: رأس قابل للفتح ومقاطعه
 * بترتيب المقطع، وقائمة كل مقطع فيها «نقل إلى شخص
 * آخر». قسم خاص بشاشة الأشخاص (لا AlbumCard المشتركة)
 * حتى يصل إجراء النقل إلى صف المقطع.
 */
@Composable
private fun ArtistAlbumSection(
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
    onMoveTrackRequest: (MediaItemData) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember(album.album) { mutableStateOf(false) }
    val firstTrack = album.tracks.firstOrNull()
    val displayName = album.album.ifBlank { "بدون ألبوم" }

    ElevatedCard(
        onClick = { expanded = !expanded },
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 1.dp),
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("artist_album_${album.album}")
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
                            "${album.tracks.size} مقطع",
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
                            .testTag("artist_album_play_${album.album}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = "تشغيل الألبوم",
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                IconButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (expanded) "طيّ الألبوم" else "فتح الألبوم",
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
                        onClick = { onPlayTrack(track, album.tracks) },
                        onToggleFavorite = { onToggleFavorite(track) },
                        onPlayNext = { onPlayNext(track) },
                        onAddToQueue = { onAddToQueue(track) },
                        onAddToPlaylist = { onAddToPlaylist(track) },
                        onShare = { onShare(track) },
                        onPickManualArtwork = { onPickManualArtwork(track) },
                        onRemoveManualArtwork = { onRemoveManualArtwork(track) },
                        onExcludeTrack = { onExcludeTrack(track) },
                        onExcludeFolder = { onExcludeFolder(track) },
                        onMoveToPerson = { onMoveTrackRequest(track) }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
        }
    }
}

/**
 * حوار اختيار شخص هدف للدمج/النقل: شرح القرار وقائمة
 * أشخاص بأهداف لمس 56dp، عربي RTL كسائر الواجهة.
 */
@Composable
private fun PersonPickerDialog(
    title: String,
    explanation: String,
    persons: List<String>,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = explanation,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (persons.isEmpty()) {
                    Text(
                        text = "لا يوجد شخص آخر للاختيار منه بعد.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                persons.forEach { person ->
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
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("إلغاء")
            }
        }
    )
}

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
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.media.MediaItemData
import com.example.media.MediaType
import com.example.media.PersonFolderConfidence
import com.example.media.PersonFolderGroup
import com.example.media.PersonFolderResult
import com.example.media.PersonMergeSuggestion
import com.example.media.formatCountWithDurationSuffix
import com.example.media.stripMediaExtension
import com.example.ui.components.MediaArtworkThumb
import com.example.ui.components.MediaTimeFormatter

/**
 * «مجلد الشخص» — قسم يجمع مقاطع الشخص ذاته صوتاً وفيديو
 * بالاسم والقناة والصورة (انظر PersonFolder.kt). بطاقة
 * لكل شخص بمصدر التجميع ودرجته بصدق، واقتراحات دمج عند
 * الشك بضغطة واحدة لا دمج صامت. يعيش كعنصر واحد في قائمة
 * الشاشة المضيفة (موسيقى/فيديوهات) فلا تداخل قوائم كسولة.
 */
@Composable
fun PersonFolderScreen(
    result: PersonFolderResult,
    currentPlayingItem: MediaItemData?,
    isPlaying: Boolean,
    onPlayTrack: (MediaItemData, List<MediaItemData>) -> Unit,
    onShufflePlay: (List<MediaItemData>) -> Unit,
    onToggleFavorite: (MediaItemData) -> Unit,
    onShare: (MediaItemData) -> Unit,
    onAcceptSuggestion: (PersonMergeSuggestion) -> Unit,
    onMergeGroup: (PersonFolderGroup, intoName: String) -> Unit,
    onMoveTrackToPerson: (MediaItemData, intoName: String) -> Unit,
    modifier: Modifier = Modifier
) {
    var mergeGroup by remember { mutableStateOf<PersonFolderGroup?>(null) }
    var moveTrack by remember { mutableStateOf<MediaItemData?>(null) }
    var moveFromName by remember { mutableStateOf("") }
    val namedPersons = result.groups.map { it.name }.filter { it.isNotBlank() }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "مجلد الشخص — يجمع مقاطع الشخص ذاته بالاسم والقناة والصورة",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.testTag("person_folder_intro")
        )

        if (result.groups.isEmpty()) {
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

        result.suggestions.forEach { suggestion ->
            SuggestionCard(
                suggestion = suggestion,
                onAccept = { onAcceptSuggestion(suggestion) }
            )
        }

        result.groups.forEach { group ->
            PersonFolderCard(
                group = group,
                currentPlayingItem = currentPlayingItem,
                isPlaying = isPlaying,
                onPlayTrack = onPlayTrack,
                onShufflePlay = onShufflePlay,
                onToggleFavorite = onToggleFavorite,
                onShare = onShare,
                canMerge = namedPersons.any { it != group.name },
                onMergeRequest = { mergeGroup = group },
                onMoveTrackRequest = { track ->
                    moveTrack = track
                    moveFromName = group.name
                }
            )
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
}

/** بطاقة اقتراح دمج: السبب بصدق وزر دمج واحد. */
@Composable
private fun SuggestionCard(
    suggestion: PersonMergeSuggestion,
    onAccept: () -> Unit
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
        }
    }
}

/** بطاقة مجلد شخص: رأس بمصدر التجميع وثقته، وتوسيع بالمقاطع. */
@Composable
private fun PersonFolderCard(
    group: PersonFolderGroup,
    currentPlayingItem: MediaItemData?,
    isPlaying: Boolean,
    onPlayTrack: (MediaItemData, List<MediaItemData>) -> Unit,
    onShufflePlay: (List<MediaItemData>) -> Unit,
    onToggleFavorite: (MediaItemData) -> Unit,
    onShare: (MediaItemData) -> Unit,
    canMerge: Boolean,
    onMergeRequest: () -> Unit,
    onMoveTrackRequest: (MediaItemData) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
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
        onClick = { expanded = !expanded },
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
                            group.tracks.sumOf { it.durationMs }
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = listOfNotNull(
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
                        onClick = { onPlayTrack(firstTrack, group.tracks) },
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

            if (expanded) {
                Spacer(modifier = Modifier.height(10.dp))
                if (canMerge) {
                    OutlinedButton(
                        onClick = onMergeRequest,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("person_folder_merge_$displayName")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.CallMerge,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("دمج هذا المجلد مع شخص آخر")
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                }
                group.tracks.forEach { track ->
                    PersonFolderTrackRow(
                        track = track,
                        isCurrent = currentPlayingItem?.id == track.id,
                        isPlaying = isPlaying &&
                            currentPlayingItem?.id == track.id,
                        onClick = { onPlayTrack(track, group.tracks) },
                        onToggleFavorite = { onToggleFavorite(track) },
                        onShare = { onShare(track) },
                        onMoveToPerson = { onMoveTrackRequest(track) }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
        }
    }
}

/** صف مقطع داخل مجلد شخص: غلاف ونوع وعنوان وقائمة إجراءات. */
@Composable
private fun PersonFolderTrackRow(
    track: MediaItemData,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onShare: () -> Unit,
    onMoveToPerson: () -> Unit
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
            .testTag("person_folder_track_${track.id}")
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
 * حوار اختيار شخص هدف للدمج/النقل: شرح القرار وقائمة
 * أشخاص بأهداف لمس 56dp، عربي RTL كسائر الواجهة.
 */
@Composable
internal fun PersonPickerDialog(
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

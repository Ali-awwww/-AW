package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.media.LocalLyrics
import com.example.media.MediaPlayerViewModel
import com.example.media.PLAYBACK_SPEED_OPTIONS
import com.example.media.PlaybackManager
import com.example.media.RepeatState
import com.example.media.SleepTimerMode
import com.example.media.shareMediaItem
import com.example.media.loadLocalLyrics
import com.example.ui.components.EqualizerDialog
import com.example.ui.components.LyricsSheet
import com.example.ui.components.MediaArtworkThumb
import com.example.ui.components.MediaTimeFormatter
import com.example.ui.components.QueueSheetDialog
import com.example.ui.components.SleepTimerDialog
import com.example.ui.components.WaveformVisualizer
import com.example.ui.theme.MonoTextStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * هدف بحث سلايدر الصوت، أو null إن لا بحث: مدة غير موجبة
 * (مجهولة/بث) لا يجوز أن تتحول إلى seekTo(0) فيعيد المقطع
 * من البداية.
 */
internal fun audioSliderSeekTargetMs(dragValue: Float, durationMs: Long): Long? =
    if (durationMs > 0 && dragValue.isFinite()) {
        (dragValue.coerceIn(0f, 1f) * durationMs).toLong()
    } else {
        null
    }

/** الوقت المتبقي من المقطع عند التبديل بين الكلي والمتبقي. */
internal fun playbackRemainingMs(
    durationMs: Long,
    positionMs: Long
): Long = (durationMs - positionMs).coerceAtLeast(0L)

/** نص سرعة ظاهر فقط إن خالفت الطبيعية. */
internal fun playbackSpeedLabel(speed: Float): String? =
    if (speed == 1.0f) null else "${speed}x"

@Composable
fun BottomMiniPlayer(
    viewModel: MediaPlayerViewModel,
    modifier: Modifier = Modifier
) {
    val currentItem by PlaybackManager.currentMediaItem.collectAsState()
    val isPlaying by PlaybackManager.isPlaying.collectAsState()
    val currentPosMs by PlaybackManager.currentPositionMs.collectAsState()
    val durationMs by PlaybackManager.durationMs.collectAsState()
    val sleepTimerMode by viewModel.sleepTimerMode.collectAsState()
    val isBuffering by PlaybackManager.isBuffering.collectAsState()

    if (currentItem == null) return

    val progress = if (durationMs > 0) {
        (currentPosMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    val shape = RoundedCornerShape(18.dp)
    ElevatedCard(
        onClick = { viewModel.expandAudioPlayer(true) },
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f)
        ),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 10.dp),
        shape = shape,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .border(0.75.dp, Color.White.copy(alpha = 0.10f), shape)
            .clip(shape)
            .testTag("mini_player_dock")
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 6.dp, top = 8.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier.size(46.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        MediaArtworkThumb(
                            item = currentItem,
                            iconSize = 22.dp,
                            iconTint = MaterialTheme.colorScheme.primary,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        if (isPlaying) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.Black.copy(alpha = 0.42f)),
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
                        text = currentItem?.title ?: "",
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = currentItem?.artistOrDesc.orEmpty().ifBlank { "قيد التشغيل" },
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (sleepTimerMode != SleepTimerMode.OFF) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.Default.Bedtime,
                                contentDescription = "مؤقت النوم مفعّل",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                    }
                }

                IconButton(
                    onClick = { PlaybackManager.skipBackward(10) },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("mini_player_rewind10")
                ) {
                    Icon(
                        imageVector = Icons.Default.Replay10,
                        contentDescription = "إرجاع 10 ثوانٍ",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(21.dp)
                    )
                }

                IconButton(
                    onClick = { PlaybackManager.togglePlayPause() },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("mini_player_play_pause")
                ) {
                    if (isBuffering) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .size(20.dp)
                                .testTag("mini_player_buffering"),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = "تشغيل أو إيقاف مؤقت",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }
                }

                IconButton(
                    onClick = { PlaybackManager.next() },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.SkipNext,
                        contentDescription = "التالي",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.5f),
                strokeCap = StrokeCap.Butt
            )
        }
    }
}

@Composable
fun FullScreenAudioPlayer(
    viewModel: MediaPlayerViewModel,
    onDismiss: () -> Unit
) {
    val currentItem by PlaybackManager.currentMediaItem.collectAsState()
    val isPlaying by PlaybackManager.isPlaying.collectAsState()
    val currentPosMs by PlaybackManager.currentPositionMs.collectAsState()
    val durationMs by PlaybackManager.durationMs.collectAsState()
    val isShuffle by PlaybackManager.isShuffle.collectAsState()
    val repeatMode by PlaybackManager.repeatMode.collectAsState()
    val speed by PlaybackManager.playbackSpeed.collectAsState()
    val sleepSeconds by viewModel.sleepTimerSeconds.collectAsState()
    val sleepTimerMode by viewModel.sleepTimerMode.collectAsState()
    val isFadeOut by viewModel.isFadeOutEnabled.collectAsState()
    val abLoop by PlaybackManager.abLoopState.collectAsState()
    val isBuffering by PlaybackManager.isBuffering.collectAsState()
    val equalizerState by viewModel.equalizerState.collectAsState()
    val queue by PlaybackManager.queue.collectAsState()
    val queueIndex by PlaybackManager.queueIndex.collectAsState()
    var showRemaining by remember { mutableStateOf(false) }
    val isEqualizerActive = equalizerState.isEnabled &&
        (equalizerState.currentPresetId != "flat" || equalizerState.bassBoostStrength > 0 ||
            equalizerState.preampGainPercent > 0)

    var showSleepDialog by remember { mutableStateOf(false) }
    var showEqDialog by remember { mutableStateOf(false) }
    var showQueueDialog by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var speedMenuOpen by remember { mutableStateOf(false) }

    val context = LocalContext.current
    var showLyricsSheet by remember { mutableStateOf(false) }
    var lyricsResult by remember { mutableStateOf<Pair<String, LocalLyrics?>?>(null) }
    val lyricsKey = currentItem?.let { "${it.id}|${it.mediaUri}" }
    LaunchedEffect(lyricsKey) {
        val item = currentItem ?: return@LaunchedEffect
        val key = lyricsKey ?: return@LaunchedEffect
        val loaded = withContext(Dispatchers.IO) {
            loadLocalLyrics(context, item)
        }
        lyricsResult = key to loaded
    }
    val currentLyrics = lyricsResult?.takeIf { it.first == lyricsKey }?.second
    val lyricsLoading = lyricsKey != null && lyricsResult?.first != lyricsKey

    var isDraggingSlider by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }

    if (showSleepDialog) {
        SleepTimerDialog(
            timerMode = sleepTimerMode,
            currentRemainingSeconds = sleepSeconds,
            isFadeOut = isFadeOut,
            currentTrackTitle = currentItem?.title,
            onDismiss = { showSleepDialog = false },
            onSetDuration = { minutes, fadeOut -> viewModel.setSleepTimerDuration(minutes, fadeOut) },
            onSetEndOfTrack = { viewModel.setSleepTimerEndOfTrack() },
            onCancelTimer = { viewModel.cancelSleepTimer() },
            onAddFiveMinutes = { viewModel.addFiveMinutes() },
            onToggleFadeOut = { viewModel.toggleFadeOut() }
        )
    }

    if (showEqDialog) {
        EqualizerDialog(
            viewModel = viewModel,
            onDismiss = { showEqDialog = false }
        )
    }

    if (showQueueDialog) {
        QueueSheetDialog(
            viewModel = viewModel,
            onDismiss = { showQueueDialog = false }
        )
    }

    if (showLyricsSheet) {
        LyricsSheet(
            trackTitle = currentItem?.title ?: "",
            lyrics = currentLyrics,
            isLoading = lyricsLoading,
            onDismiss = { showLyricsSheet = false }
        )
    }

    val primaryColor = MaterialTheme.colorScheme.primary
    val surfaceBg = MaterialTheme.colorScheme.background
    val artworkScale by animateFloatAsState(
        targetValue = if (isPlaying) 1.0f else 0.94f,
        animationSpec = tween(durationMillis = 280),
        label = "artwork_scale"
    )
    val speedLabel = playbackSpeedLabel(speed)
    val isTimerActive = sleepTimerMode != SleepTimerMode.OFF
    val hasActiveModifiers = isTimerActive || speedLabel != null

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.surfaceContainerHigh,
                            MaterialTheme.colorScheme.surface,
                            surfaceBg
                        )
                    )
                )
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 540.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // شريط علوي هادئ: طيّ + موضع الطابور + قائمة المزيد
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("audio_player_collapse")
                        ) {
                            Icon(
                                imageVector = Icons.Default.KeyboardArrowDown,
                                contentDescription = "طيّ المشغّل",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(30.dp)
                            )
                        }

                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = listOfNotNull(
                                    if (queue.size > 1 && queueIndex in queue.indices) {
                                        "${queueIndex + 1} من ${queue.size}"
                                    } else {
                                        "قيد التشغيل"
                                    },
                                    currentItem?.category?.takeIf { it.isNotBlank() && it != "All" }
                                ).joinToString(" • "),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Box {
                            IconButton(
                                onClick = { showMoreMenu = true },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("audio_player_more_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MoreVert,
                                    contentDescription = "خيارات التشغيل",
                                    tint = MaterialTheme.colorScheme.onSurface
                                )
                            }

                            DropdownMenu(
                                expanded = showMoreMenu,
                                onDismissRequest = { showMoreMenu = false },
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                currentItem?.let { itemToShare ->
                                    DropdownMenuItem(
                                        text = { Text("مشاركة") },
                                        leadingIcon = {
                                            Icon(Icons.Default.Share, contentDescription = null)
                                        },
                                        onClick = {
                                            showMoreMenu = false
                                            shareMediaItem(context, itemToShare)
                                        },
                                        modifier = Modifier.testTag("audio_share_button")
                                    )
                                }
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            when (sleepTimerMode) {
                                                SleepTimerMode.DURATION -> "مؤقت النوم (${MediaTimeFormatter.formatMs(sleepSeconds * 1000L)})"
                                                SleepTimerMode.END_OF_TRACK -> "مؤقت النوم (نهاية المقطع)"
                                                SleepTimerMode.OFF -> "مؤقت النوم"
                                            }
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(Icons.Default.Bedtime, contentDescription = null, tint = if (isTimerActive) primaryColor else MaterialTheme.colorScheme.onSurfaceVariant)
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        showSleepDialog = true
                                    },
                                    modifier = Modifier.testTag("open_sleep_timer_button")
                                )
                                DropdownMenuItem(
                                    text = { Text("سرعة التشغيل (${speedLabel ?: "1x"})") },
                                    leadingIcon = {
                                        Icon(Icons.Default.Speed, contentDescription = null, tint = if (speedLabel != null) primaryColor else MaterialTheme.colorScheme.onSurfaceVariant)
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        speedMenuOpen = true
                                    },
                                    modifier = Modifier.testTag("audio_speed_button")
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (abLoop.pointAMs != null || abLoop.isActive) {
                                                "إلغاء تكرار مقطع A–B"
                                            } else {
                                                "تكرار مقطع A–B"
                                            }
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(Icons.Default.Repeat, contentDescription = null, tint = if (abLoop.isActive) primaryColor else MaterialTheme.colorScheme.onSurfaceVariant)
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        if (abLoop.pointAMs != null || abLoop.isActive) {
                                            PlaybackManager.clearABLoop()
                                        } else {
                                            PlaybackManager.togglePointA()
                                        }
                                    },
                                    modifier = Modifier.testTag("audio_ab_toggle")
                                )
                            }

                            DropdownMenu(
                                expanded = speedMenuOpen,
                                onDismissRequest = { speedMenuOpen = false },
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                PLAYBACK_SPEED_OPTIONS.forEach { s ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = "${s}x",
                                                color = if (speed == s) primaryColor else MaterialTheme.colorScheme.onSurface,
                                                style = MonoTextStyle,
                                                fontWeight = if (speed == s) FontWeight.Bold else FontWeight.Normal
                                            )
                                        },
                                        onClick = {
                                            PlaybackManager.setPlaybackSpeed(s)
                                            speedMenuOpen = false
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // شارات حالة نشطة فقط (تختفي كلياً في الحالة العادية)
                    AnimatedVisibility(visible = hasActiveModifiers) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(top = 4.dp)
                        ) {
                            if (speedLabel != null) {
                                Surface(
                                    onClick = { speedMenuOpen = true },
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier.heightIn(min = 32.dp)
                                ) {
                                    Text(
                                        text = speedLabel,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        style = MonoTextStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                            if (isTimerActive) {
                                Surface(
                                    onClick = { showSleepDialog = true },
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier.heightIn(min = 32.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Bedtime,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Text(
                                            text = if (sleepTimerMode == SleepTimerMode.DURATION) {
                                                MediaTimeFormatter.formatMs(sleepSeconds * 1000L)
                                            } else {
                                                "نهاية المقطع"
                                            },
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            style = MonoTextStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // غلاف ألبوم سينمائي كبير مربع بحواف دائرية
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.86f)
                        .aspectRatio(1f)
                        .scale(artworkScale)
                        .shadow(
                            elevation = 28.dp,
                            shape = RoundedCornerShape(24.dp),
                            spotColor = Color.Black.copy(alpha = 0.65f),
                            ambientColor = Color.Black.copy(alpha = 0.5f)
                        )
                        .clip(RoundedCornerShape(24.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .border(0.75.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(24.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    MediaArtworkThumb(
                        item = currentItem,
                        iconSize = 96.dp,
                        iconTint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                        contentDescription = currentItem?.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // معلومات المقطع + الأزرار السفلية
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // العنوان والفنان + كلمات (إن توفرت) ومفضلة
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = currentItem?.title ?: "",
                                color = MaterialTheme.colorScheme.onSurface,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = currentItem?.artistOrDesc.orEmpty().ifBlank { "مقطع صوتي" },
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (isBuffering) {
                                Text(
                                    text = "جارٍ التحميل…",
                                    color = primaryColor,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.testTag("full_player_buffering")
                                )
                            }
                        }

                        if (currentLyrics != null) {
                            IconButton(
                                onClick = { showLyricsSheet = true },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("open_lyrics_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Lyrics,
                                    contentDescription = "الكلمات",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }

                        currentItem?.let { item ->
                            IconButton(
                                onClick = { viewModel.toggleFavorite(item) },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = if (item.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                    contentDescription = "المفضلة",
                                    tint = if (item.isFavorite) primaryColor else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                        }
                    }

                    // شريط A-B يظهر فقط عند تفعيله من القائمة
                    AnimatedVisibility(
                        visible = abLoop.pointAMs != null || abLoop.isActive,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                onClick = { PlaybackManager.togglePointA() },
                                color = if (abLoop.pointAMs != null) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = RoundedCornerShape(50),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("audio_ab_point_a")
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .padding(horizontal = 14.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (abLoop.pointAMs != null) "A: ${MediaTimeFormatter.formatMs(abLoop.pointAMs!!)}" else "نقطة A",
                                        color = if (abLoop.pointAMs != null) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MonoTextStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    )
                                }
                            }
                            Surface(
                                onClick = { PlaybackManager.togglePointB() },
                                color = if (abLoop.isActive) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = RoundedCornerShape(50),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("audio_ab_point_b")
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .padding(horizontal = 14.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (abLoop.isActive && abLoop.pointBMs != null) "B: ${MediaTimeFormatter.formatMs(abLoop.pointBMs!!)}" else "نقطة B",
                                        color = if (abLoop.isActive) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MonoTextStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    )
                                }
                            }
                            IconButton(
                                onClick = { PlaybackManager.clearABLoop() },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("audio_ab_clear")
                            ) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "مسح A-B",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    // شريط التقدم والأوقات باتجاه LTR ثابت
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            val sliderProgress = if (isDraggingSlider) {
                                dragValue
                            } else if (durationMs > 0) {
                                (currentPosMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                            } else 0f
                            val displayPos = if (isDraggingSlider) (dragValue * durationMs).toLong() else currentPosMs

                            Slider(
                                value = sliderProgress,
                                enabled = durationMs > 0,
                                onValueChange = {
                                    isDraggingSlider = true
                                    dragValue = it
                                },
                                onValueChangeFinished = {
                                    audioSliderSeekTargetMs(dragValue, durationMs)?.let { PlaybackManager.seekTo(it) }
                                    isDraggingSlider = false
                                },
                                colors = SliderDefaults.colors(
                                    thumbColor = Color.White,
                                    activeTrackColor = Color.White,
                                    inactiveTrackColor = Color.White.copy(alpha = 0.22f)
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("full_audio_slider")
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = MediaTimeFormatter.formatMs(displayPos),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MonoTextStyle.copy(fontSize = 12.sp)
                                )
                                Text(
                                    text = if (showRemaining) {
                                        "-" + MediaTimeFormatter.formatMs(playbackRemainingMs(durationMs, displayPos))
                                    } else {
                                        MediaTimeFormatter.formatMs(durationMs)
                                    },
                                    color = if (showRemaining) primaryColor else MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MonoTextStyle.copy(
                                        fontSize = 12.sp,
                                        fontWeight = if (showRemaining) FontWeight.Bold else FontWeight.Normal
                                    ),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .clickable { showRemaining = !showRemaining }
                                        .padding(horizontal = 4.dp, vertical = 14.dp)
                                        .testTag("audio_duration_toggle")
                                )
                            }
                        }
                    }

                    // صف التحكم الرئيسي المتوازن (LTR ثابت)
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = { PlaybackManager.previous() },
                                modifier = Modifier
                                    .size(52.dp)
                                    .testTag("audio_previous_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.SkipPrevious,
                                    contentDescription = "السابق",
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(34.dp)
                                )
                            }

                            IconButton(
                                onClick = { PlaybackManager.skipBackward(10) },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("audio_rewind10_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Replay10,
                                    contentDescription = "إرجاع 10 ثوانٍ",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(28.dp)
                                )
                            }

                            FilledIconButton(
                                onClick = { PlaybackManager.togglePlayPause() },
                                colors = IconButtonDefaults.filledIconButtonColors(
                                    containerColor = Color.White,
                                    contentColor = Color.Black
                                ),
                                modifier = Modifier
                                    .size(74.dp)
                                    .shadow(18.dp, CircleShape, spotColor = Color.Black.copy(alpha = 0.55f))
                                    .testTag("audio_play_pause_button")
                            ) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = if (isPlaying) "إيقاف مؤقت" else "تشغيل",
                                    modifier = Modifier.size(40.dp)
                                )
                            }

                            IconButton(
                                onClick = { PlaybackManager.skipForward(10) },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("audio_forward10_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Forward10,
                                    contentDescription = "تقديم 10 ثوانٍ",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(28.dp)
                                )
                            }

                            IconButton(
                                onClick = { PlaybackManager.next() },
                                modifier = Modifier
                                    .size(52.dp)
                                    .testTag("audio_next_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.SkipNext,
                                    contentDescription = "التالي",
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(34.dp)
                                )
                            }
                        }
                    }

                    // صف الأدوات السفلي الهادئ
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp, bottom = 6.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { PlaybackManager.toggleShuffle() },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Shuffle,
                                contentDescription = "تشغيل عشوائي",
                                tint = if (isShuffle) primaryColor else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        IconButton(
                            onClick = { showEqDialog = true },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("open_equalizer_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.GraphicEq,
                                contentDescription = "معادل الصوت",
                                tint = if (isEqualizerActive) primaryColor else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        IconButton(
                            onClick = { showQueueDialog = true },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("open_queue_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                                contentDescription = "طابور التشغيل",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        IconButton(
                            onClick = { PlaybackManager.cycleRepeatMode() },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = if (repeatMode == RepeatState.ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                                contentDescription = "التكرار",
                                tint = if (repeatMode != RepeatState.OFF) primaryColor else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

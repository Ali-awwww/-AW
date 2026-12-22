package com.example.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Replay10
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
import androidx.compose.material3.FilledTonalIconButton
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.ui.theme.glassSurface
import com.example.media.LocalLyrics
import com.example.media.MediaPlayerViewModel
import com.example.media.PLAYBACK_SPEED_OPTIONS
import com.example.media.PlaybackManager
import com.example.media.RepeatState
import com.example.media.SleepTimerMode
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
 * من البداية — عيب كونان، الجولة 19.
 */
internal fun audioSliderSeekTargetMs(dragValue: Float, durationMs: Long): Long? =
    // الجولة 30: قيمة فاسدة (NaN) كانت تمرّ من
    // coerceIn وتتحول toLong إلى 0 — بحث لبداية
    // المقطع بلا طلب؛ الفاسد لا بحث أصلاً.
    if (durationMs > 0 && dragValue.isFinite()) {
        (dragValue.coerceIn(0f, 1f) * durationMs).toLong()
    } else {
        null
    }

/**
 * الجولة 23 (حزمة D) — الوقت المتبقي من المقطع:
 * نقرة على المدة تبدّل بين الكلي والمتبقي (Poweramp)
 * فلا حساب ذهني في محاضرة طويلة. موضع تجاوز المدة
 * (بحث/بث) متبقيه صفر لا سالب.
 */
internal fun playbackRemainingMs(
    durationMs: Long,
    positionMs: Long
): Long = (durationMs - positionMs).coerceAtLeast(0L)

/** نص سرعة ظاهر على الزر نفسه إن خالفت الطبيعية. */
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
    var showQueueDialog by remember { mutableStateOf(false) }

    if (currentItem == null) return

    if (showQueueDialog) {
        QueueSheetDialog(
            viewModel = viewModel,
            onDismiss = { showQueueDialog = false }
        )
    }

    val progress = if (durationMs > 0) {
        (currentPosMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    ElevatedCard(
        onClick = { viewModel.expandAudioPlayer(true) },
        colors = CardDefaults.elevatedCardColors(
            containerColor = Color.Transparent
        ),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 0.dp),
        shape = RoundedCornerShape(26.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .glassSurface(RoundedCornerShape(26.dp), elevation = 14.dp)
            .testTag("mini_player_dock")
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        // v1.0.15 (عيب الأيقونة/الصورة — P1): الصورة
                        // المصغّرة المشتركة بدل النسخة المحلية.
                        MediaArtworkThumb(
                            item = currentItem,
                            iconSize = 22.dp,
                            iconTint = MaterialTheme.colorScheme.primary,
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize()
                        )

                        if (isPlaying) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.Black.copy(alpha = 0.4f)),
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
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = currentItem?.artistOrDesc ?: "",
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
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.width(4.dp))

                // الجولة 23 (حزمة D): ترجيع 10 ثوانٍ من
                // المصغّر بنقرة — كان يتطلب فتح المشغّل
                // الكامل ثم النقر ثم الطيّ (3 نقرات)
                // لأهم زر في محاضرة طويلة.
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
                        modifier = Modifier.size(22.dp)
                    )
                }

                FilledIconButton(
                    onClick = { PlaybackManager.togglePlayPause() },
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    ),
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("mini_player_play_pause")
                ) {
                    if (isBuffering) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .size(20.dp)
                                .testTag("mini_player_buffering"),
                            strokeWidth = 2.5.dp
                        )
                    } else {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = "تشغيل أو إيقاف مؤقت",
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.width(4.dp))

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

                IconButton(
                    onClick = { showQueueDialog = true },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                        contentDescription = "طابور التشغيل",
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp)
                    .padding(bottom = 4.dp)
                    .height(3.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                strokeCap = StrokeCap.Round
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
    var speedMenuOpen by remember { mutableStateOf(false) }

    // الجولة 22 (حزمة B): كلمات محلية فقط (.lrc
    // مجاور أو مضمّنة في الوسوم) — تُحمَّل خلفياً
    // عند تبدّل المقطع، والزر مخفي إن لا كلمات
    // فلا وعد كاذب ولا تنزيل من الإنترنت.
    val context = LocalContext.current
    var showLyricsSheet by remember { mutableStateOf(false) }
    var lyricsResult by remember {
        mutableStateOf<Pair<String, LocalLyrics?>?>(null)
    }
    val lyricsKey = currentItem?.let { "${it.id}|${it.mediaUri}" }
    LaunchedEffect(lyricsKey) {
        val item = currentItem ?: return@LaunchedEffect
        val key = lyricsKey ?: return@LaunchedEffect
        val loaded = withContext(Dispatchers.IO) {
            loadLocalLyrics(context, item)
        }
        lyricsResult = key to loaded
    }
    val currentLyrics = lyricsResult
        ?.takeIf { it.first == lyricsKey }?.second
    val lyricsLoading = lyricsKey != null &&
        lyricsResult?.first != lyricsKey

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
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val surfaceBg = MaterialTheme.colorScheme.background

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
                            MaterialTheme.colorScheme.surfaceContainerLow,
                            surfaceBg
                        )
                    )
                )
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 560.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Top Bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalIconButton(
                        onClick = onDismiss,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest
                        ),
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("audio_player_collapse")
                    ) {
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowDown,
                            contentDescription = "طيّ المشغّل",
                            modifier = Modifier.size(26.dp)
                        )
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "قيد التشغيل الآن",
                            color = primaryColor,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            // الجولة 23: موضع الطابور ظاهر
                            // بلا فتح ورقته («3 من 30»).
                            text = listOfNotNull(
                                currentItem?.category
                                    ?.takeIf { it.isNotBlank() },
                                if (queue.size > 1 &&
                                    queueIndex in queue.indices
                                ) {
                                    "${queueIndex + 1} من ${queue.size}"
                                } else {
                                    null
                                }
                            ).joinToString(" • "),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        val isTimerActive = sleepTimerMode != SleepTimerMode.OFF
                        Surface(
                            onClick = { showSleepDialog = true },
                            shape = RoundedCornerShape(14.dp),
                            color = if (isTimerActive) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
                            border = if (isTimerActive) BorderStroke(1.dp, secondaryColor) else null,
                            // الجولة 19: هدف لمس 48dp كجيرانها
                            // (كانت 40dp ارتفاعاً و~38dp عرضاً
                            // بلا نص مؤقت).
                            modifier = Modifier
                                .height(48.dp)
                                .widthIn(min = 48.dp)
                                .testTag("open_sleep_timer_button")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(
                                    4.dp, Alignment.CenterHorizontally
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Bedtime,
                                    contentDescription = "مؤقت النوم",
                                    tint = if (isTimerActive) secondaryColor else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                                if (sleepTimerMode == SleepTimerMode.DURATION) {
                                    Text(
                                        text = MediaTimeFormatter.formatMs(sleepSeconds * 1000L),
                                        color = secondaryColor,
                                        style = MonoTextStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    )
                                } else if (sleepTimerMode == SleepTimerMode.END_OF_TRACK) {
                                    Text(
                                        text = "نهاية",
                                        color = secondaryColor,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }

                        Box {
                            FilledTonalIconButton(
                                onClick = { speedMenuOpen = true },
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest
                                ),
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("audio_speed_button")
                            ) {
                                // الجولة 23: السرعة غير
                                // الطبيعية مكتوبة على الزر
                                // نفسه — معرفتها كانت تتطلب
                                // فتح القائمة.
                                val speedLabel =
                                    playbackSpeedLabel(speed)
                                if (speedLabel != null) {
                                    Text(
                                        text = speedLabel,
                                        color = primaryColor,
                                        style = MonoTextStyle.copy(
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.Speed,
                                        contentDescription = "سرعة التشغيل",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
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

                        FilledTonalIconButton(
                            onClick = { showQueueDialog = true },
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest
                            ),
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("open_queue_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                                contentDescription = "طابور التشغيل",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        FilledTonalIconButton(
                            onClick = { showEqDialog = true },
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = if (isEqualizerActive) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHighest
                                }
                            ),
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("open_equalizer_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.GraphicEq,
                                contentDescription = "معادل الصوت",
                                tint = if (isEqualizerActive) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Glowing Circular Vinyl Artwork
                val rotationAngle = remember { Animatable(0f) }
                LaunchedEffect(isPlaying) {
                    if (isPlaying) {
                        rotationAngle.animateTo(
                            targetValue = rotationAngle.value + 360f,
                            animationSpec = infiniteRepeatable(
                                animation = tween(24000, easing = LinearEasing),
                                repeatMode = RepeatMode.Restart
                            )
                        )
                    } else {
                        rotationAngle.stop()
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.76f)
                        .aspectRatio(1f)
                        .shadow(
                            elevation = 24.dp,
                            shape = CircleShape,
                            spotColor = secondaryColor.copy(alpha = 0.45f),
                            ambientColor = primaryColor.copy(alpha = 0.25f)
                        )
                        .clip(CircleShape)
                        .border(3.dp, Brush.sweepGradient(listOf(primaryColor, secondaryColor, tertiaryColor, primaryColor)), CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest),
                    contentAlignment = Alignment.Center
                ) {
                    // v1.0.15 (عيب الأيقونة/الصورة — P1): الصورة
                    // المصغّرة المشتركة بدل النسخة المحلية؛ الدوران
                    // يمرّر للصورة وحدها كما كان.
                    MediaArtworkThumb(
                        item = currentItem,
                        iconSize = 84.dp,
                        iconTint = secondaryColor.copy(alpha = 0.7f),
                        contentDescription = currentItem?.title,
                        modifier = Modifier.fillMaxSize(),
                        artworkModifier = Modifier.rotate(rotationAngle.value)
                    )

                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(surfaceBg)
                            .border(2.dp, primaryColor, CircleShape)
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Title & Favorite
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
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = currentItem?.artistOrDesc ?: "",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (isBuffering) {
                            Text(
                                text = "جاري التحميل…",
                                color = primaryColor,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier
                                    .testTag("full_player_buffering")
                            )
                        }
                    }

                    // الجولة 22 (حزمة B): زر الكلمات
                    // يظهر فقط إن وُجدت كلمات محلية
                    // فعلاً لهذا المقطع — بجانب المفضلة
                    // لا في صف ±10 الممتلئ أصلاً.
                    if (currentLyrics != null) {
                        FilledTonalIconButton(
                            onClick = { showLyricsSheet = true },
                            colors = IconButtonDefaults
                                .filledTonalIconButtonColors(
                                    containerColor = MaterialTheme
                                        .colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme
                                        .colorScheme.onSecondaryContainer
                                ),
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("open_lyrics_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lyrics,
                                contentDescription = "الكلمات",
                                modifier = Modifier.size(22.dp)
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
                                tint = if (item.isFavorite) tertiaryColor else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }
                }

                // Slider & A-B Repeat
                Column(modifier = Modifier.fillMaxWidth()) {
                    val sliderProgress = if (isDraggingSlider) {
                        dragValue
                    } else if (durationMs > 0) {
                        (currentPosMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                    } else 0f

                    Slider(
                        value = sliderProgress,
                        enabled = durationMs > 0,
                        onValueChange = {
                            isDraggingSlider = true
                            dragValue = it
                        },
                        onValueChangeFinished = {
                            audioSliderSeekTargetMs(dragValue, durationMs)
                                ?.let { PlaybackManager.seekTo(it) }
                            isDraggingSlider = false
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = primaryColor,
                            activeTrackColor = primaryColor,
                            inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest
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
                        val displayPos = if (isDraggingSlider) (dragValue * durationMs).toLong() else currentPosMs
                        Text(
                            text = MediaTimeFormatter.formatMs(displayPos),
                            color = primaryColor,
                            style = MonoTextStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        )

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // الجولة 19: رقائق A-B أهداف لمس
                            // 48dp (كانت ~24dp ارتفاعاً).
                            Surface(
                                onClick = { PlaybackManager.togglePointA() },
                                color = if (abLoop.pointAMs != null) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
                                shape = RoundedCornerShape(50),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("audio_ab_point_a")
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .padding(horizontal = 12.dp),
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
                                color = if (abLoop.isActive) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
                                shape = RoundedCornerShape(50),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("audio_ab_point_b")
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .padding(horizontal = 12.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (abLoop.isActive && abLoop.pointBMs != null) "B: ${MediaTimeFormatter.formatMs(abLoop.pointBMs!!)}" else "نقطة B",
                                        color = if (abLoop.isActive) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MonoTextStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    )
                                }
                            }
                            if (abLoop.pointAMs != null || abLoop.isActive) {
                                Surface(
                                    onClick = { PlaybackManager.clearABLoop() },
                                    color = MaterialTheme.colorScheme.tertiaryContainer,
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("audio_ab_clear")
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxHeight()
                                            .padding(horizontal = 12.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "مسح A-B",
                                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }

                        Text(
                            text = if (showRemaining) {
                                "-" + MediaTimeFormatter.formatMs(
                                    playbackRemainingMs(
                                        durationMs, displayPos
                                    )
                                )
                            } else {
                                MediaTimeFormatter.formatMs(durationMs)
                            },
                            color = if (showRemaining) {
                                primaryColor
                            } else {
                                MaterialTheme.colorScheme
                                    .onSurfaceVariant
                            },
                            style = MonoTextStyle.copy(
                                fontSize = 12.sp,
                                fontWeight = if (showRemaining) {
                                    FontWeight.Bold
                                } else {
                                    FontWeight.Normal
                                }
                            ),
                            // الجولة 30 (حزمة E): هدف لمس
                            // ≥48dp (كان ~41dp).
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clickable {
                                    showRemaining = !showRemaining
                                }
                                .padding(
                                    horizontal = 8.dp,
                                    vertical = 16.dp
                                )
                                .testTag("audio_duration_toggle")
                        )
                    }
                }

                // الجولة 17 (حزمة C، تدقيق P3 بند 48): تخطي
                // ±10 ثوانٍ في مشغّل الصوت كما في الفيديو.
                // رقاقتان فوق صف التحكم الرئيسي بدل حشر
                // زرّين إضافيين فيه (خمسة أزرار بأهداف لمس
                // 48dp تملأ العرض أصلاً). الترتيب في RTL:
                // الرجوع يميناً والتقديم يساراً كأزرار
                // الفيديو المركزية.
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement =
                        Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        onClick = { PlaybackManager.skipBackward(10) },
                        color = MaterialTheme.colorScheme
                            .surfaceContainerHighest,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("audio_rewind10_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(
                                horizontal = 18.dp, vertical = 12.dp
                            ),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement =
                                Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Replay10,
                                contentDescription = "إرجاع 10 ثوانٍ",
                                tint = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                                modifier = Modifier.size(22.dp)
                            )
                            Text(
                                text = "-10 ث",
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                                style = MonoTextStyle.copy(
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            )
                        }
                    }
                    Surface(
                        onClick = { PlaybackManager.skipForward(10) },
                        color = MaterialTheme.colorScheme
                            .surfaceContainerHighest,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("audio_forward10_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(
                                horizontal = 18.dp, vertical = 12.dp
                            ),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement =
                                Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Forward10,
                                contentDescription = "تقديم 10 ثوانٍ",
                                tint = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                                modifier = Modifier.size(22.dp)
                            )
                            Text(
                                text = "+10 ث",
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                                style = MonoTextStyle.copy(
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            )
                        }
                    }
                }

                // Controls Row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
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
                            tint = if (isShuffle) primaryColor else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    FilledTonalIconButton(
                        onClick = { PlaybackManager.previous() },
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest
                        ),
                        modifier = Modifier
                            .size(54.dp)
                            .testTag("audio_previous_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipPrevious,
                            contentDescription = "السابق",
                            modifier = Modifier.size(28.dp)
                        )
                    }

                    FilledIconButton(
                        onClick = { PlaybackManager.togglePlayPause() },
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = primaryColor,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .size(72.dp)
                            .shadow(16.dp, CircleShape, spotColor = primaryColor)
                            .testTag("audio_play_pause_button")
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) "إيقاف مؤقت" else "تشغيل",
                            modifier = Modifier.size(38.dp)
                        )
                    }

                    FilledTonalIconButton(
                        onClick = { PlaybackManager.next() },
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest
                        ),
                        modifier = Modifier
                            .size(54.dp)
                            .testTag("audio_next_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipNext,
                            contentDescription = "التالي",
                            modifier = Modifier.size(28.dp)
                        )
                    }

                    IconButton(
                        onClick = { PlaybackManager.cycleRepeatMode() },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = if (repeatMode == RepeatState.ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                            contentDescription = "التكرار",
                            tint = if (repeatMode != RepeatState.OFF) secondaryColor else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }
    }
}

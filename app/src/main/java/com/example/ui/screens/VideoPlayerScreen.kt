package com.example.ui.screens

import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Rect
import android.media.AudioManager
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import android.util.Rational
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toAndroidRectF
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.toRect
import androidx.media3.common.VideoSize
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import com.example.media.longPressTempSpeed
import com.example.media.PLAYBACK_SPEED_OPTIONS
import com.example.media.MediaItemData
import com.example.media.shareMediaItem
import com.example.media.MediaPlayerViewModel
import com.example.media.PlaybackManager
import com.example.media.RepeatState
import com.example.media.SleepTimerManager
import com.example.media.SleepTimerMode
import com.example.media.restoreSpeedAfterLongPress
import com.example.media.subtitleColorOption
import com.example.media.subtitleFractionalTextSize
import com.example.media.videoScreenItem
import com.example.ui.components.EqualizerDialog
import com.example.ui.components.MediaTimeFormatter
import com.example.ui.components.QueueSheetDialog
import com.example.ui.components.SleepTimerDialog
import com.example.ui.components.TrackAndSubtitleDialog
import com.example.ui.theme.MonoTextStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.abs

private enum class GestureAxis { NONE, BRIGHTNESS, VOLUME, SEEK }

@Composable
fun VideoPlayerScreen(
    video: MediaItemData,
    onClose: () -> Unit,
    isInPipMode: Boolean = false,
    onEnterPip: () -> Unit = {},
    onPlayInBackgroundAudio: () -> Unit = {},
    onUpdatePipParams: (Rational?, Rect?) -> Unit = { _, _ -> },
    onAttachSubtitle: (uri: String, fileName: String?) -> Unit = { _, _ -> },
    onDetachSubtitle: () -> Unit = {},
    // الجولة 17 (حزمة C): ورقة الطابور تحتاج ViewModel
    // (حفظ الطابور كقائمة) كما في مشغّل الصوت؛ اختياري
    // حتى لا تنكسر الاستدعاءات/الاختبارات بلا ViewModel،
    // وزر الطابور يختفي عند غيابه بدل زر ميت.
    viewModel: MediaPlayerViewModel? = null
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxStreamVolume = remember { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }

    val player = PlaybackManager.getPlayer()
    val isPlaying by PlaybackManager.isPlaying.collectAsState()
    val currentPosMs by PlaybackManager.currentPositionMs.collectAsState()
    val durationMs by PlaybackManager.durationMs.collectAsState()
    val speed by PlaybackManager.playbackSpeed.collectAsState()
    val keepScreenOn by PlaybackManager.keepScreenOn.collectAsState()
    // الجولة 17 (حزمة C، بند 51): حالة بمستوى مشغّل
    // الصوت — خلط/تكرار/طابور/مؤقت نوم/حجم خط ترجمة،
    // كلها من المصدر الواحد نفسه فلا تتباعد الشاشتان.
    val isShuffle by PlaybackManager.isShuffle.collectAsState()
    val repeatMode by PlaybackManager.repeatMode.collectAsState()
    val subtitleTextSizeScale by
        PlaybackManager.subtitleTextSizeScale.collectAsState()
    // الجولة 18 (حزمة C): لون ترجمة محفوظ، ومعادل
    // صوتي بنفس مصدر مشغّل الصوت وإعداداته المحفوظة
    // (AudioEqualizerManager عبر ViewModel نفسه) —
    // ضبطٌ هنا هو ضبطٌ هناك حرفياً.
    val subtitleColorId by
        PlaybackManager.subtitleColorId.collectAsState()
    val equalizerState =
        viewModel?.equalizerState?.collectAsState()?.value
    val isEqualizerActive = equalizerState?.let { eq ->
        eq.isEnabled &&
            (eq.currentPresetId != "flat" ||
                eq.bassBoostStrength > 0 ||
                eq.preampGainPercent > 0)
    } ?: false
    val sleepTimerMode by SleepTimerManager.mode.collectAsState()
    val sleepSeconds by
        SleepTimerManager.remainingSeconds.collectAsState()
    val isFadeOut by
        SleepTimerManager.fadeOutEnabled.collectAsState()
    val abLoop by PlaybackManager.abLoopState.collectAsState()
    val isBuffering by PlaybackManager.isBuffering.collectAsState()
    // العنوان يتبع الجاري بعد تقدّم الطابور (تدقيق P1).
    val currentItem by PlaybackManager.currentMediaItem.collectAsState()
    val displayedVideo = videoScreenItem(video, currentItem) ?: video

    var showControls by remember { mutableStateOf(true) }
    var isLocked by remember { mutableStateOf(false) }
    var resizeMode by remember { mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT) }
    var speedMenuOpen by remember { mutableStateOf(false) }
    var showRemainingTime by remember { mutableStateOf(false) }
    var isLandscape by remember { mutableStateOf(false) }
    var showTracksDialog by remember { mutableStateOf(false) }
    var showQueueDialog by remember { mutableStateOf(false) }
    var showSleepDialog by remember { mutableStateOf(false) }
    var showEqDialog by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    // تلميح الإيماءات مرة واحدة فقط لا سطر دائم:
    // يظهر أول فتح لشاشة الفيديو ثم يُحفَظ أنه عُرض.
    var showGestureHint by remember {
        mutableStateOf(
            !context.getSharedPreferences(
                "aw_player", Context.MODE_PRIVATE
            ).getBoolean("video_gesture_hint_shown", false)
        )
    }
    LaunchedEffect(showGestureHint) {
        if (showGestureHint) {
            delay(4000)
            context.getSharedPreferences(
                "aw_player", Context.MODE_PRIVATE
            ).edit()
                .putBoolean("video_gesture_hint_shown", true)
                .apply()
            showGestureHint = false
        }
    }
    var playerViewRef by remember { mutableStateOf<PlayerView?>(null) }

    var zoomScale by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }

    var isDraggingSlider by remember { mutableStateOf(false) }
    var dragSliderValue by remember { mutableFloatStateOf(0f) }

    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var activeGesture by remember { mutableStateOf(GestureAxis.NONE) }
    var brightnessLevel by remember {
        mutableFloatStateOf(
            // الجولة 29: البدء من سطوع النظام الفعلي
            // لا 0.6 ثابتة — أول سحبة كانت تقفز
            // بالشاشة إلى 60% ولو كان النظام 15%.
            activity?.window?.attributes?.screenBrightness
                ?.takeIf { it in 0.05f..1f }
                ?: runCatching {
                    Settings.System.getInt(
                        context.contentResolver,
                        Settings.System.SCREEN_BRIGHTNESS
                    ) / 255f
                }.getOrNull()?.takeIf { it in 0.05f..1f }
                ?: 0.6f
        )
    }
    var volumeFraction by remember {
        mutableFloatStateOf(
            audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxStreamVolume.toFloat()
        )
    }
    var seekTargetMs by remember { mutableLongStateOf(0L) }
    var doubleTapFeedback by remember { mutableStateOf<String?>(null) }
    // v1.0.12 (191): سرعة ما قبل الضغط المطوّل، لتُعاد عند الرفع.
    // الجولة 20: حالتان صريحتان يقرأهما onDispose — مغادرة
    // الشاشة والإصبع ما زال ضاغطاً (تقدّم الطابور لصوت مثلاً)
    // كانت تترك السرعة المؤقتة 2x عالقة وتُحفَظ عند أول
    // ضبط لاحق رغم أنها مؤقتة.
    val speedBeforeLongPressState = remember { mutableFloatStateOf(1f) }
    val longPressSpeedActiveState = remember { mutableStateOf(false) }

    if (showTracksDialog) {
        TrackAndSubtitleDialog(
            videoId = displayedVideo.id,
            onAttachSubtitle = onAttachSubtitle,
            onDismiss = { showTracksDialog = false },
            onDetachSubtitle = onDetachSubtitle
        )
    }

    if (showQueueDialog && viewModel != null) {
        QueueSheetDialog(
            viewModel = viewModel,
            onDismiss = { showQueueDialog = false }
        )
    }

    if (showEqDialog && viewModel != null) {
        // ورقة المعادل نفسها كما في مشغّل الصوت، بنفس
        // المصدر والإعدادات المحفوظة — لا نسخة فيديو.
        EqualizerDialog(
            viewModel = viewModel,
            onDismiss = { showEqDialog = false }
        )
    }

    if (showSleepDialog) {
        // الحوار نفسه ومدير المؤقت نفسه كما في الصوت —
        // المؤقت يعيش في خدمة التشغيل فلا يموت بإغلاق
        // شاشة الفيديو، و«نهاية المقطع» تتبع الجاري.
        SleepTimerDialog(
            timerMode = sleepTimerMode,
            currentRemainingSeconds = sleepSeconds,
            isFadeOut = isFadeOut,
            // الجولة 20: عنوان الجاري فعلاً لا المحدد —
            // بلا جارٍ تتعطّل بطاقة «نهاية المقطع» بدل
            // تسليحها لمقطع لم يبدأ.
            currentTrackTitle = currentItem?.title,
            onDismiss = { showSleepDialog = false },
            onSetDuration = { minutes, fadeOut ->
                SleepTimerManager.start(minutes, fadeOut)
            },
            onSetEndOfTrack = {
                SleepTimerManager.setEndOfTrack(
                    PlaybackManager.currentMediaItem.value?.id
                )
            },
            onCancelTimer = { SleepTimerManager.cancel() },
            onAddFiveMinutes = { SleepTimerManager.addFiveMinutes() },
            onToggleFadeOut = {
                SleepTimerManager.setFadeOutEnabled(!isFadeOut)
            }
        )
    }

    BackHandler {
        if (isLocked) {
            // الجولة 25 (حزمة C، قفل أطفال MX): الرجوع
            // كان يفك القفل نفسه فيُهزم القفل بأسهل
            // زر يضغطه طفل. الآن يبقى مقفلاً ويُظهر
            // زر الفك وتنبيهاً — الفك من القفل وحده.
            showControls = true
            doubleTapFeedback = "الشاشة مقفلة"
        } else if (isLandscape) {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            isLandscape = false
        } else {
            onClose()
        }
    }

    // الجولة 16 (حزمة C): إبقاء الشاشة مضيئة ما دام
    // الفيديو يعمل والإعداد مفعّلاً — العلم يُرفع ويُمسح
    // مع الحالة، ويُمسح حتماً عند مغادرة الشاشة.
    DisposableEffect(isPlaying, keepScreenOn) {
        val window = activity?.window
        if (isPlaying && keepScreenOn) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (longPressSpeedActiveState.value) {
                longPressSpeedActiveState.value = false
                PlaybackManager.setPlaybackSpeed(
                    restoreSpeedAfterLongPress(
                        speedBeforeLongPressState.floatValue
                    ),
                    persist = false
                )
            }
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            activity?.window?.let { win ->
                val lp = win.attributes
                lp.screenBrightness = -1f
                win.attributes = lp
            }
        }
    }

    // الجولة 30: الإخفاء التلقائي كان يقع ولو كان
    // المستخدم يسحب منزلق التقدم أو قائمة سرعة/
    // حوار مفتوح — تختفي العناصر تحت إصبعه وسط
    // السحب. أي تفاعل جارٍ يوقف العدّ ويعيد بدءه
    // بعد انتهائه.
    val controlsInteractionActive = isDraggingSlider ||
        speedMenuOpen || showMoreMenu || showTracksDialog ||
        showQueueDialog || showSleepDialog || showEqDialog
    LaunchedEffect(
        showControls, isPlaying, isLocked,
        controlsInteractionActive
    ) {
        if (shouldAutoHideVideoControls(
                showControls, isPlaying,
                controlsInteractionActive
            )
        ) {
            delay(3500)
            showControls = false
        }
    }

    LaunchedEffect(doubleTapFeedback) {
        if (doubleTapFeedback != null) {
            delay(750)
            doubleTapFeedback = null
        }
    }

    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    // إعادة تصميم 2026-12-26 بطلب علي: لا دوائر داكنة
    // ضخمة لكل زر — حاوية شفافة خفيفة فوق تدرج ظل
    // علوي/سفلي فقط، والأيقونة البيضاء هي العنصر.
    val overlayContainer = Color.Black.copy(alpha = 0.28f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clipToBounds()
            .onSizeChanged { containerSize = it }
            .pointerInput(isLocked, isInPipMode) {
                if (isInPipMode) return@pointerInput
                detectTapGestures(
                    onTap = {
                        showControls = !showControls
                    },
                    onDoubleTap = { offset ->
                        if (isLocked || containerSize.width <= 0) return@detectTapGestures
                        if (offset.x < containerSize.width * 0.45f) {
                            PlaybackManager.skipBackward(10)
                            doubleTapFeedback = "-10 ث"
                        } else if (offset.x > containerSize.width * 0.55f) {
                            PlaybackManager.skipForward(10)
                            doubleTapFeedback = "+10 ث"
                        } else {
                            PlaybackManager.togglePlayPause()
                        }
                    }
                )
            }
            // v1.0.12 (191): ضغط مطوّل = سرعة 2x مؤقتة (VLC):
            // إصبع ثابت بعد مهلة الضغط المطوّل يرفع السرعة إلى
            // 2x، والرفع يعيد السرعة السابقة. المراقب لا يستهلك
            // الأحداث فلا يعطّل النقر/النقر المزدوج/السحب؛ وأي
            // حركة تتجاوز عتبة اللمس تعني سحباً (تقديم/سطوع/
            // صوت) فيُلغى الضغط المطوّل. مقفل أو PiP: لا شيء.
            // الصوت وحده بلا سطح فيديو يُضغَط عليه مطولاً،
            // فالميزة للفيديو فقط.
            .pointerInput(isLocked, isInPipMode) {
                if (isLocked || isInPipMode) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val startPos = down.position
                    val slop = viewConfiguration.touchSlop
                    val held = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        var releasedOrDragged = false
                        while (!releasedOrDragged) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull()
                            if (change == null || !change.pressed) {
                                releasedOrDragged = true
                            } else if ((change.position - startPos).getDistance() > slop) {
                                releasedOrDragged = true
                            }
                        }
                        false
                    }
                    if (held == null) {
                        // ما زال مضغوطاً بعد المهلة: ضغط مطوّل.
                        speedBeforeLongPressState.floatValue =
                            PlaybackManager.playbackSpeed.value
                        longPressSpeedActiveState.value = true
                        // الجولة 26: المؤقتة 2x على الأقل —
                        // من هو فوقها أصلاً لا يُبطأ بالضغط.
                        val tempSpeed = longPressTempSpeed(
                            speedBeforeLongPressState.floatValue
                        )
                        PlaybackManager.setPlaybackSpeed(tempSpeed, persist = false)
                        doubleTapFeedback =
                            if (tempSpeed == tempSpeed.toInt().toFloat()) {
                                "${tempSpeed.toInt()}x"
                            } else {
                                "${tempSpeed}x"
                            }
                        waitForUpOrCancellation()
                        longPressSpeedActiveState.value = false
                        PlaybackManager.setPlaybackSpeed(
                            restoreSpeedAfterLongPress(
                                speedBeforeLongPressState.floatValue
                            ),
                            persist = false
                        )
                        doubleTapFeedback = null
                    }
                }
            }
            .pointerInput(isLocked, isInPipMode) {
                if (isLocked || isInPipMode) return@pointerInput
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }
                        if (pressedCount >= 2 || zoomScale > 1.02f) {
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            if (pressedCount >= 2 || zoomChange != 1f) {
                                val nextScale = (zoomScale * zoomChange).coerceIn(1f, 3f)
                                zoomScale = nextScale
                                if (nextScale <= 1.01f) {
                                    zoomScale = 1f
                                    panOffset = Offset.Zero
                                } else {
                                    val maxX = containerSize.width * (nextScale - 1f) / 2f
                                    val maxY = containerSize.height * (nextScale - 1f) / 2f
                                    panOffset = Offset(
                                        x = (panOffset.x + panChange.x).coerceIn(-maxX, maxX),
                                        y = (panOffset.y + panChange.y).coerceIn(-maxY, maxY)
                                    )
                                }
                                event.changes.forEach { it.consume() }
                            } else if (zoomScale > 1.02f && panChange != Offset.Zero) {
                                val maxX = containerSize.width * (zoomScale - 1f) / 2f
                                val maxY = containerSize.height * (zoomScale - 1f) / 2f
                                panOffset = Offset(
                                    x = (panOffset.x + panChange.x).coerceIn(-maxX, maxX),
                                    y = (panOffset.y + panChange.y).coerceIn(-maxY, maxY)
                                )
                                event.changes.forEach { it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .pointerInput(isLocked, isInPipMode, durationMs, zoomScale) {
                if (isLocked || isInPipMode || zoomScale > 1.02f) return@pointerInput
                var startX = 0f
                var initialSeekMs = 0L
                detectDragGestures(
                    onDragStart = { startOffset ->
                        activeGesture = GestureAxis.NONE
                        startX = startOffset.x
                        initialSeekMs = PlaybackManager.currentPositionMs.value
                        volumeFraction = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxStreamVolume.toFloat()
                    },
                    onDrag = { change, dragAmount ->
                        if (zoomScale > 1.02f) {
                            activeGesture = GestureAxis.NONE
                            return@detectDragGestures
                        }
                        change.consume()
                        val w = containerSize.width.coerceAtLeast(1).toFloat()
                        val h = containerSize.height.coerceAtLeast(1).toFloat()

                        if (activeGesture == GestureAxis.NONE) {
                            activeGesture = if (abs(dragAmount.x) > abs(dragAmount.y) * 1.2f) {
                                GestureAxis.SEEK
                            } else if (startX < w / 2f) {
                                GestureAxis.BRIGHTNESS
                            } else {
                                GestureAxis.VOLUME
                            }
                        }

                        when (activeGesture) {
                            GestureAxis.BRIGHTNESS -> {
                                val delta = -dragAmount.y / h
                                brightnessLevel = (brightnessLevel + delta).coerceIn(0.05f, 1.0f)
                                activity?.window?.let { win ->
                                    val lp = win.attributes
                                    lp.screenBrightness = brightnessLevel
                                    win.attributes = lp
                                }
                            }
                            GestureAxis.VOLUME -> {
                                val delta = -dragAmount.y / h
                                volumeFraction = (volumeFraction + delta).coerceIn(0f, 1f)
                                val targetVol = volumeStepForFraction(
                                    volumeFraction, maxStreamVolume
                                )
                                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, 0)
                            }
                            GestureAxis.SEEK -> {
                                val totalSeekDelta = ((dragAmount.x / w) * 90_000L).toLong()
                                val maxDur = durationMs.coerceAtLeast(1L)
                                initialSeekMs = (initialSeekMs + totalSeekDelta).coerceIn(0L, maxDur)
                                seekTargetMs = initialSeekMs
                            }
                            GestureAxis.NONE -> Unit
                        }
                    },
                    onDragEnd = {
                        if (activeGesture == GestureAxis.SEEK && durationMs > 0L) {
                            PlaybackManager.seekTo(seekTargetMs)
                        }
                        activeGesture = GestureAxis.NONE
                    },
                    onDragCancel = {
                        activeGesture = GestureAxis.NONE
                    }
                )
            }
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = false
                    this.resizeMode = resizeMode
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    playerViewRef = this
                }
            },
            update = { playerView ->
                playerView.player = player
                playerView.resizeMode = resizeMode
                playerViewRef = playerView
                // الجولة 17 (بند 51): حجم خط الترجمة
                // المحفوظ يُطبَّق على SubtitleView الفعلي.
                // الافتراضي 1.0 يبقي سلوك Media3 كما كان
                // (أحجام الخط المدمجة في ملف ASS تُحترم)،
                // وأي اختيار آخر يفرض حجم المستخدم.
                playerView.subtitleView?.apply {
                    setFractionalTextSize(
                        subtitleFractionalTextSize(
                            subtitleTextSizeScale
                        )
                    )
                    setApplyEmbeddedFontSizes(
                        subtitleTextSizeScale == 1.0f
                    )
                    // الجولة 18 (حزمة C): لون الترجمة
                    // المحفوظ. «افتراضي» يعيد نمط Media3
                    // وألوان الملف المدمجة كما كانت، وأي
                    // لون آخر يفرض لون المستخدم بحدّ أسود
                    // حول الحرف ويوقف أنماط الخط المدمجة
                    // حتى لا تتغلب على اختياره.
                    val colorArgb =
                        subtitleColorOption(subtitleColorId).argb
                    if (colorArgb == null) {
                        setUserDefaultStyle()
                        setApplyEmbeddedStyles(true)
                    } else {
                        setStyle(
                            CaptionStyleCompat(
                                colorArgb,
                                android.graphics.Color.TRANSPARENT,
                                android.graphics.Color.TRANSPARENT,
                                CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                                android.graphics.Color.BLACK,
                                null
                            )
                        )
                        setApplyEmbeddedStyles(false)
                    }
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(
                    scaleX = if (isInPipMode) 1f else zoomScale,
                    scaleY = if (isInPipMode) 1f else zoomScale,
                    translationX = if (isInPipMode) 0f else panOffset.x,
                    translationY = if (isInPipMode) 0f else panOffset.y
                )
                .onGloballyPositioned { coordinates ->
                    val rect = coordinates.boundsInWindow().toAndroidRectF().toRect()
                    val vSize = player?.videoSize
                    val ratio = if (vSize != null && vSize != VideoSize.UNKNOWN && vSize.width > 0 && vSize.height > 0) {
                        val rawRatio = vSize.width.toFloat() / vSize.height.toFloat()
                        if (rawRatio in 0.45f..2.35f) {
                            Rational(vSize.width, vSize.height)
                        } else {
                            Rational(16, 9)
                        }
                    } else {
                        Rational(16, 9)
                    }
                    onUpdatePipParams(ratio, rect)
                }
        )

        if (!isInPipMode && zoomScale > 1.02f) {
            Surface(
                onClick = {
                    zoomScale = 1f
                    panOffset = Offset.Zero
                },
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.9f),
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, primaryColor),
                // الجولة 29 (حزمة E): رقاقة إعادة الزوم
                // كانت ~28dp ارتفاعاً — هدف لمس 48dp.
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 66.dp)
                    .heightIn(min = 48.dp)
                    .testTag("video_zoom_reset_chip")
            ) {
                Text(
                    text = "${String.format(Locale.US, "%.1fx", zoomScale)} • اضغط للعودة إلى 1x",
                    color = primaryColor,
                    style = MonoTextStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        if (!isInPipMode && activeGesture != GestureAxis.NONE) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
                shape = MaterialTheme.shapes.large,
                border = BorderStroke(1.dp, primaryColor.copy(alpha = 0.6f)),
                modifier = Modifier.align(Alignment.Center)
            ) {
                Box(modifier = Modifier.padding(horizontal = 22.dp, vertical = 14.dp)) {
                    when (activeGesture) {
                        GestureAxis.BRIGHTNESS -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.BrightnessHigh, contentDescription = null, tint = primaryColor)
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = "السطوع: ${(brightnessLevel * 100).toInt()}%",
                                    color = MaterialTheme.colorScheme.onSurface,
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                        }
                        GestureAxis.VOLUME -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, tint = secondaryColor)
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = "الصوت: ${(volumeFraction * 100).toInt()}%",
                                    color = MaterialTheme.colorScheme.onSurface,
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                        }
                        GestureAxis.SEEK -> {
                            Text(
                                text = "${MediaTimeFormatter.formatMs(seekTargetMs)} / ${MediaTimeFormatter.formatMs(durationMs)}",
                                color = primaryColor,
                                style = MonoTextStyle.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            )
                        }
                        GestureAxis.NONE -> Unit
                    }
                }
            }
        }

        if (!isInPipMode) {
            // مؤشر تخزين مؤقت — بث بطيء لا يبدو تجمّداً.
            if (isBuffering && !isInPipMode) {
                CircularProgressIndicator(
                    color = primaryColor,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(48.dp)
                        .testTag("video_buffering_indicator")
                )
            }

            doubleTapFeedback?.let { label ->
                val align = if (label.startsWith("-")) Alignment.CenterStart else Alignment.CenterEnd
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f),
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, primaryColor.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .align(align)
                        .padding(horizontal = 36.dp)
                ) {
                    Text(
                        text = label,
                        color = primaryColor,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = !isInPipMode && showControls && isLocked,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(16.dp)
        ) {
            FilledTonalIconButton(
                onClick = { isLocked = false },
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                ),
                modifier = Modifier.size(48.dp)
            ) {
                Icon(Icons.Default.Lock, contentDescription = "إلغاء قفل الشاشة")
            }
        }

        AnimatedVisibility(
            visible = !isInPipMode && showControls && !isLocked,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.78f),
                            0.26f to Color.Transparent,
                            0.65f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.84f)
                        )
                    )
            ) {
                val speedLabel = playbackSpeedLabel(speed)
                val isTimerActive = sleepTimerMode != SleepTimerMode.OFF

                // شريط علوي سينمائي نظيف: رجوع + عنوان + ترجمة + المزيد
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("video_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "رجوع",
                            tint = Color.White
                        )
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 4.dp)
                    ) {
                        Text(
                            text = displayedVideo.title,
                            color = Color.White,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (displayedVideo.artistOrDesc.isNotBlank()) {
                            Text(
                                text = displayedVideo.artistOrDesc,
                                color = Color.White.copy(alpha = 0.70f),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    IconButton(
                        onClick = { showTracksDialog = true },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("video_subtitles_tracks_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.ClosedCaption,
                            contentDescription = "الترجمة والمسارات الصوتية",
                            tint = Color.White
                        )
                    }

                    Box {
                        IconButton(
                            onClick = { showMoreMenu = true },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("video_more_button")
                        ) {
                            Icon(
                                Icons.Default.MoreVert,
                                contentDescription = "المزيد",
                                tint = Color.White
                            )
                        }

                        DropdownMenu(
                            expanded = showMoreMenu,
                            onDismissRequest = { showMoreMenu = false },
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            DropdownMenuItem(
                                text = { Text("مشاركة") },
                                leadingIcon = {
                                    Icon(Icons.Default.Share, contentDescription = null)
                                },
                                onClick = {
                                    showMoreMenu = false
                                    shareMediaItem(context, displayedVideo)
                                },
                                modifier = Modifier.testTag("video_share_button")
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
                                modifier = Modifier.testTag("video_speed_button")
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        when (sleepTimerMode) {
                                            SleepTimerMode.DURATION -> "مؤقت النوم (${MediaTimeFormatter.formatMs(sleepSeconds * 1000L)})"
                                            SleepTimerMode.END_OF_TRACK -> "مؤقت النوم (نهاية)"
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
                                modifier = Modifier.testTag("video_sleep_timer_button")
                            )
                            if (viewModel != null) {
                                DropdownMenuItem(
                                    text = { Text(if (isEqualizerActive) "معادل الصوت (مفعّل)" else "معادل الصوت") },
                                    leadingIcon = {
                                        Icon(Icons.Default.GraphicEq, contentDescription = null, tint = if (isEqualizerActive) primaryColor else MaterialTheme.colorScheme.onSurfaceVariant)
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        showEqDialog = true
                                    },
                                    modifier = Modifier.testTag("video_equalizer_button")
                                )
                                DropdownMenuItem(
                                    text = { Text("طابور التشغيل") },
                                    leadingIcon = {
                                        Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null)
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        showQueueDialog = true
                                    },
                                    modifier = Modifier.testTag("video_queue_button")
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(if (isShuffle) "إيقاف التشغيل العشوائي" else "تشغيل عشوائي") },
                                leadingIcon = {
                                    Icon(Icons.Default.Shuffle, contentDescription = null, tint = if (isShuffle) primaryColor else MaterialTheme.colorScheme.onSurfaceVariant)
                                },
                                onClick = {
                                    showMoreMenu = false
                                    PlaybackManager.toggleShuffle()
                                },
                                modifier = Modifier.testTag("video_shuffle_button")
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        when (repeatMode) {
                                            RepeatState.OFF -> "التكرار: إيقاف"
                                            RepeatState.ALL -> "التكرار: الكل"
                                            RepeatState.ONE -> "التكرار: مقطع واحد"
                                        }
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        if (repeatMode == RepeatState.ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                                        contentDescription = null,
                                        tint = if (repeatMode != RepeatState.OFF) primaryColor else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                },
                                onClick = {
                                    showMoreMenu = false
                                    PlaybackManager.cycleRepeatMode()
                                },
                                modifier = Modifier.testTag("video_repeat_button")
                            )
                            DropdownMenuItem(
                                text = { Text("تشغيل كصوت في الخلفية") },
                                leadingIcon = {
                                    Icon(Icons.Default.Headphones, contentDescription = null)
                                },
                                onClick = {
                                    showMoreMenu = false
                                    onPlayInBackgroundAudio()
                                },
                                modifier = Modifier.testTag("video_background_audio_button")
                            )
                            DropdownMenuItem(
                                text = { Text("التقاط صورة من الفيديو") },
                                leadingIcon = {
                                    Icon(Icons.Default.CameraAlt, contentDescription = null)
                                },
                                onClick = {
                                    showMoreMenu = false
                                    captureVideoFrame(
                                        context = context,
                                        playerView = playerViewRef,
                                        onResult = { saved ->
                                            doubleTapFeedback = if (saved) {
                                                "تم حفظ لقطة الشاشة"
                                            } else {
                                                "تعذر التقاط الشاشة"
                                            }
                                        },
                                        launchIoSave = { bitmap, onSaved ->
                                            com.example.media.BackgroundTasks.launchDetached {
                                                val ok = saveBitmapToGallery(context, bitmap)
                                                onSaved(ok)
                                            }
                                        }
                                    )
                                },
                                modifier = Modifier.testTag("video_screenshot_button")
                            )
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                DropdownMenuItem(
                                    text = { Text("نافذة مصغرة PiP") },
                                    leadingIcon = {
                                        Icon(Icons.Default.PictureInPictureAlt, contentDescription = null)
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        onEnterPip()
                                    },
                                    modifier = Modifier.testTag("video_pip_button")
                                )
                            }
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
                                    Icon(Icons.Default.Repeat, contentDescription = null)
                                },
                                onClick = {
                                    showMoreMenu = false
                                    if (abLoop.pointAMs != null || abLoop.isActive) {
                                        PlaybackManager.clearABLoop()
                                    } else {
                                        PlaybackManager.togglePointA()
                                    }
                                },
                                modifier = Modifier.testTag("video_ab_toggle")
                            )
                        }

                        DropdownMenu(
                            expanded = speedMenuOpen,
                            onDismissRequest = { speedMenuOpen = false },
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            PLAYBACK_SPEED_OPTIONS.forEach { option ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = "${option}x",
                                            color = if (speed == option) primaryColor else MaterialTheme.colorScheme.onSurface,
                                            style = MonoTextStyle,
                                            fontWeight = if (speed == option) FontWeight.Bold else FontWeight.Normal
                                        )
                                    },
                                    onClick = {
                                        PlaybackManager.setPlaybackSpeed(option)
                                        speedMenuOpen = false
                                    }
                                )
                            }
                        }
                    }
                }

                // وسط الشاشة: أزرار نقل شفافة هادئة باتجاه LTR ثابت
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Row(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { PlaybackManager.previous() },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("video_previous_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.SkipPrevious,
                                contentDescription = "السابق",
                                tint = Color.White.copy(alpha = 0.9f),
                                modifier = Modifier.size(30.dp)
                            )
                        }

                        FilledTonalIconButton(
                            onClick = { PlaybackManager.skipBackward(10) },
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = Color.Black.copy(alpha = 0.34f),
                                contentColor = Color.White
                            ),
                            modifier = Modifier
                                .size(54.dp)
                                .testTag("video_rewind_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.FastRewind,
                                contentDescription = "إرجاع 10 ثوانٍ",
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
                                .size(72.dp)
                                .testTag("video_play_pause_button")
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (isPlaying) "إيقاف مؤقت" else "تشغيل",
                                modifier = Modifier.size(40.dp)
                            )
                        }

                        FilledTonalIconButton(
                            onClick = { PlaybackManager.skipForward(10) },
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = Color.Black.copy(alpha = 0.34f),
                                contentColor = Color.White
                            ),
                            modifier = Modifier
                                .size(54.dp)
                                .testTag("video_forward_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.FastForward,
                                contentDescription = "تقديم 10 ثوانٍ",
                                modifier = Modifier.size(28.dp)
                            )
                        }

                        IconButton(
                            onClick = { PlaybackManager.next() },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("video_next_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.SkipNext,
                                contentDescription = "التالي",
                                tint = Color.White.copy(alpha = 0.9f),
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }
                }

                // الشريط السفلي السينمائي: شريط التقدم + 3 أدوات سريعة
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.Bottom)
                ) {
                    if (showGestureHint) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.58f),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier
                                .align(Alignment.CenterHorizontally)
                                .padding(bottom = 8.dp)
                                .testTag("video_gesture_hint")
                        ) {
                            Text(
                                text = "سحب: سطوع/صوت/تقديم • إصبعين: تكبير",
                                color = Color.White.copy(alpha = 0.88f),
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                            )
                        }
                    }

                    // شارات الحالة النشطة فقط (تختفي كلياً في الوضع الطبيعي)
                    if (speedLabel != null || isTimerActive) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (speedLabel != null) {
                                Surface(
                                    onClick = { speedMenuOpen = true },
                                    color = Color.Black.copy(alpha = 0.55f),
                                    shape = RoundedCornerShape(50)
                                ) {
                                    Text(
                                        text = speedLabel,
                                        color = primaryColor,
                                        style = MonoTextStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }
                            if (isTimerActive) {
                                Surface(
                                    onClick = { showSleepDialog = true },
                                    color = Color.Black.copy(alpha = 0.55f),
                                    shape = RoundedCornerShape(50)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(Icons.Default.Bedtime, contentDescription = null, tint = primaryColor, modifier = Modifier.size(13.dp))
                                        Text(
                                            text = if (sleepTimerMode == SleepTimerMode.DURATION) {
                                                MediaTimeFormatter.formatMs(sleepSeconds * 1000L)
                                            } else {
                                                "نهاية"
                                            },
                                            color = Color.White,
                                            style = MonoTextStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // رقائق A/B تظهر فقط عند تفعيلها من القائمة
                    if (abLoop.pointAMs != null || abLoop.isActive) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                onClick = { PlaybackManager.togglePointA() },
                                color = if (abLoop.pointAMs != null) MaterialTheme.colorScheme.primaryContainer else overlayContainer,
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, if (abLoop.pointAMs != null) primaryColor else Color.White.copy(alpha = 0.18f)),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("video_ab_point_a")
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .padding(horizontal = 14.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (abLoop.pointAMs != null) "A: ${MediaTimeFormatter.formatMs(abLoop.pointAMs!!)}" else "نقطة A",
                                        color = if (abLoop.pointAMs != null) MaterialTheme.colorScheme.onPrimaryContainer else Color.White.copy(alpha = 0.85f),
                                        style = MonoTextStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    )
                                }
                            }

                            Surface(
                                onClick = { PlaybackManager.togglePointB() },
                                color = if (abLoop.isActive) MaterialTheme.colorScheme.secondaryContainer else overlayContainer,
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, if (abLoop.isActive) secondaryColor else Color.White.copy(alpha = 0.18f)),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("video_ab_point_b")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .padding(horizontal = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Repeat,
                                        contentDescription = null,
                                        tint = if (abLoop.isActive) MaterialTheme.colorScheme.onSecondaryContainer else Color.White.copy(alpha = 0.85f),
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = if (abLoop.pointBMs != null) "B: ${MediaTimeFormatter.formatMs(abLoop.pointBMs!!)}" else "نقطة B",
                                        color = if (abLoop.isActive) MaterialTheme.colorScheme.onSecondaryContainer else Color.White.copy(alpha = 0.85f),
                                        style = MonoTextStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    )
                                }
                            }

                            IconButton(
                                onClick = { PlaybackManager.clearABLoop() },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("video_ab_clear")
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "إلغاء التكرار", tint = Color.White)
                            }
                        }
                    }

                    val progressValue = if (isDraggingSlider) {
                        dragSliderValue
                    } else if (durationMs > 0) {
                        (currentPosMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                    } else 0f
                    val displayPos = if (isDraggingSlider) {
                        (dragSliderValue * durationMs).toLong()
                    } else currentPosMs

                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = MediaTimeFormatter.formatMs(displayPos),
                                color = Color.White,
                                style = MonoTextStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            )
                            Slider(
                                value = progressValue,
                                enabled = durationMs > 0,
                                onValueChange = {
                                    isDraggingSlider = true
                                    dragSliderValue = it
                                },
                                onValueChangeFinished = {
                                    audioSliderSeekTargetMs(dragSliderValue, durationMs)?.let { PlaybackManager.seekTo(it) }
                                    isDraggingSlider = false
                                },
                                colors = SliderDefaults.colors(
                                    thumbColor = Color.White,
                                    activeTrackColor = Color.White,
                                    inactiveTrackColor = Color.White.copy(alpha = 0.28f)
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 4.dp)
                                    .testTag("video_progress_slider")
                            )
                            Text(
                                text = if (showRemainingTime) {
                                    "-" + MediaTimeFormatter.formatMs(playbackRemainingMs(durationMs, displayPos))
                                } else {
                                    MediaTimeFormatter.formatMs(durationMs)
                                },
                                color = if (showRemainingTime) primaryColor else Color.White.copy(alpha = 0.85f),
                                style = MonoTextStyle.copy(
                                    fontSize = 12.sp,
                                    fontWeight = if (showRemainingTime) FontWeight.Bold else FontWeight.Normal
                                ),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clickable { showRemainingTime = !showRemainingTime }
                                    .padding(horizontal = 4.dp, vertical = 14.dp)
                                    .testTag("video_duration_toggle")
                            )
                        }
                    }

                    // 3 أزرار أساسية فقط: قفل / حجم العرض / تدوير الشاشة
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { isLocked = true },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("video_lock_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.LockOpen,
                                contentDescription = "قفل الشاشة",
                                tint = Color.White.copy(alpha = 0.88f),
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        IconButton(
                            onClick = {
                                resizeMode = when (resizeMode) {
                                    AspectRatioFrameLayout.RESIZE_MODE_FIT -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                    AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                                    else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                                }
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("video_resize_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.AspectRatio,
                                contentDescription = "تغيير حجم العرض",
                                tint = Color.White.copy(alpha = 0.88f),
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        IconButton(
                            onClick = {
                                isLandscape = !isLandscape
                                activity?.requestedOrientation = if (isLandscape) {
                                    ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                                } else {
                                    ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                                }
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("video_fullscreen_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.ScreenRotation,
                                contentDescription = "تدوير الشاشة",
                                tint = Color.White.copy(alpha = 0.88f),
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }
        }

}
}

private fun findSurfaceView(root: View?): SurfaceView? {
    if (root == null) return null
    if (root is SurfaceView) return root
    if (root is ViewGroup) {
        for (i in 0 until root.childCount) {
            val found = findSurfaceView(root.getChildAt(i))
            if (found != null) return found
        }
    }
    return null
}

private fun captureVideoFrame(
    context: Context,
    playerView: PlayerView?,
    onResult: (Boolean) -> Unit,
    launchIoSave: (Bitmap, (Boolean) -> Unit) -> Unit
) {
    val surfaceView = findSurfaceView(playerView)
    if (surfaceView == null || surfaceView.width <= 0 || surfaceView.height <= 0 || !surfaceView.holder.surface.isValid) {
        onResult(false)
        return
    }
    val bitmap = Bitmap.createBitmap(surfaceView.width, surfaceView.height, Bitmap.Config.ARGB_8888)
    try {
        PixelCopy.request(
            surfaceView,
            bitmap,
            { copyResult ->
                if (copyResult == PixelCopy.SUCCESS) {
                    launchIoSave(bitmap, onResult)
                } else {
                    bitmap.recycle()
                    onResult(false)
                }
            },
            Handler(Looper.getMainLooper())
        )
    } catch (_: Exception) {
        bitmap.recycle()
        onResult(false)
    }
}

private suspend fun saveBitmapToGallery(context: Context, bitmap: Bitmap): Boolean = withContext(Dispatchers.IO) {
    val fileName = "frame_${System.currentTimeMillis()}.png"
    return@withContext try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/MediaPlayer")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                context.contentResolver.update(uri, values, null, null)
                true
            } else {
                false
            }
        } else {
            val dir = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: context.filesDir
            if (!dir.exists()) dir.mkdirs()
            val file = File(dir, fileName)
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            true
        }
    } catch (_: Exception) {
        false
    } finally {
        bitmap.recycle()
    }
}

/**
 * الجولة 30 (حزمة C) — إخفاء عناصر تحكم الفيديو
 * تلقائياً فقط أثناء تشغيل بلا تفاعل جارٍ: سحب
 * منزلق أو قائمة/حوار مفتوح يبقيها ظاهرة حتى
 * ينتهي التفاعل، والموقوف تبقى عناصره كما كانت.
 */
internal fun shouldAutoHideVideoControls(
    showControls: Boolean,
    isPlaying: Boolean,
    interactionActive: Boolean
): Boolean = showControls && isPlaying && !interactionActive

/**
 * الجولة 29 (حزمة C) — درجة صوت إيماءة السحب:
 * الاقتطاع كان يجعل 99% درجةً دون القصوى وكل
 * درجة تبدأ متأخرة؛ التقريب لأقرب درجة فتصل
 * السحبة للحد الأقصى والأدنى بصدق.
 */
internal fun volumeStepForFraction(
    fraction: Float,
    maxStep: Int
): Int {
    if (maxStep <= 0) return 0
    val safe = fraction.takeIf { it.isFinite() }
        ?.coerceIn(0f, 1f) ?: 0f
    return kotlin.math.round(safe * maxStep).toInt()
        .coerceIn(0, maxStep)
}

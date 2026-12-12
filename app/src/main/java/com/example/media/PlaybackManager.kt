package com.example.media

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * البند 154 — حارس الاستئناف عند نهاية المقطع (درز نقي قابل للاختبار):
 * إن كان الموضع المحفوظ ضمن آخر ثانيتين من المدة يبدأ التشغيل من 0،
 * فلا يستأنف مقطع مكتمل لينتهي فوراً. مدة غير معروفة (<= 0) تعني
 * لا حارس — يُعاد الموضع كما هو (مقيّداً بـ 0 على الأقل).
 */
internal fun resolveResumePosition(positionMs: Long, durationMs: Long): Long {
    val safePosition = positionMs.coerceAtLeast(0L)
    if (durationMs <= 0L) return safePosition
    return if (safePosition >= durationMs - 2000L) 0L else safePosition
}

/**
 * v1.0.12 (191) — سرعة الضغط المطوّل المؤقتة: الضغط مطولاً على
 * الفيديو يرفع السرعة إلى 2x، وعند الرفع تعود السرعة السابقة.
 * 2.0x ضمن الحد الأقصى الحالي لقائمة السرعة (0.5x–2.0x)، فلا
 * حدّ جديد هنا. [restoreSpeedAfterLongPress] يقيّد سرعة العودة
 * بالحدّ نفسه، فسرعة قديمة خارج النطاق (إن وُجدت) لا تُعاد كما هي.
 */
internal const val LONG_PRESS_TEMP_SPEED: Float = 2.0f

internal fun restoreSpeedAfterLongPress(previousSpeed: Float): Float =
    previousSpeed.coerceIn(0.5f, LONG_PRESS_TEMP_SPEED)

/**
 * v1.0.12 (181) — ترتيب مخلوط لطابور: يُبقي المقاطع حتى الحالي
 * (بما فيه) في مواضعها ويخلط ما بعد الحالي فقط، فالمقطع الجاري
 * لا يقفز والطابور المعروض هو ترتيب التشغيل الفعلي. طابور فارغ
 * أو فهرس خارج النطاق يعيد الطابور كما هو. `random` قابل للحقن
 * حتى يُختبَر الخلط ببذرة ثابتة.
 */
internal fun shuffledQueue(
    queue: List<MediaItemData>,
    currentIndex: Int,
    random: kotlin.random.Random = kotlin.random.Random.Default
): List<MediaItemData> {
    if (queue.isEmpty() || currentIndex !in queue.indices) return queue
    if (currentIndex >= queue.lastIndex) return queue
    val head = queue.subList(0, currentIndex + 1)
    val tail = queue.subList(currentIndex + 1, queue.size).shuffled(random)
    return head + tail
}

/**
 * v1.0.13 (D2) — درز نقي: هل يصفّر `play()` علامة الخلط؟
 * نعم فقط عندما يختلف الطابور الجديد عن القديم (معرّفات
 * مختلفة أو ترتيب مختلف) — فالترتيب الأصلي المحفوظ من خلط
 * سابق لا ينطبق على طابور جديد. استدعاء `play()` على
 * الطابور نفسه (مثل `next()` عند نهاية القائمة) يُبقي
 * الترتيب المحفوظ والعلامة حتى يعيد إيقاف الخلط الترتيب
 * الأصلي فعلاً.
 */
internal fun shouldResetShuffleOnNewQueue(
    newQueueIds: List<String>,
    oldQueueIds: List<String>
): Boolean = newQueueIds != oldQueueIds


/**
 * الجولة 10 — درز نقي: هل يكفي القفز داخل الطابور نفسه
 * بدل إعادة بناء عناصر المشغّل كلها؟ الطابور قد يكون
 * المكتبة كلها (آلاف المقاطع)، وكل نقرة كانت تعيد
 * setMediaItems بالكل فتقطع التخزين المؤقت وتبطئ بدء
 * التشغيل. القفز آمن فقط إن تطابقت المعرّفات بالترتيب،
 * وعدد عناصر المشغّل يساوي الطابور، وبيانات المقطع
 * المطلوب لم تتغيّر (ترجمة/غلاف جديدان يحتاجان إعادة
 * بناء عنصره).
 */
internal fun shouldSeekSameQueue(
    newQueueIds: List<String>,
    oldQueueIds: List<String>,
    playerItemCount: Int,
    targetItemUnchanged: Boolean
): Boolean =
    targetItemUnchanged &&
        newQueueIds.isNotEmpty() &&
        newQueueIds == oldQueueIds &&
        playerItemCount == newQueueIds.size

object PlaybackManager {

    private var exoPlayer: ExoPlayer? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null
    private var appContext: Context? = null
    var equalizerManager: AudioEqualizerManager? = null
        private set
    private val scope = CoroutineScope(Dispatchers.Main + Job())
    private var progressJob: Job? = null

    private val _currentMediaItem = MutableStateFlow<MediaItemData?>(null)
    val currentMediaItem: StateFlow<MediaItemData?> = _currentMediaItem.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    // الجولة 13 (تدقيق P1): حالة التخزين المؤقت لم تكن
    // معروضة في أي مشغّل — بث بطيء يبدو زراً ميتاً.
    private val _isBuffering = MutableStateFlow(false)
    val isBuffering: StateFlow<Boolean> = _isBuffering.asStateFlow()

    private val _currentPositionMs = MutableStateFlow(0L)
    val currentPositionMs: StateFlow<Long> = _currentPositionMs.asStateFlow()

    private val _durationMs = MutableStateFlow(0L)
    val durationMs: StateFlow<Long> = _durationMs.asStateFlow()

    private val _bufferedPositionMs = MutableStateFlow(0L)
    val bufferedPositionMs: StateFlow<Long> = _bufferedPositionMs.asStateFlow()

    private val _playbackSpeed = MutableStateFlow(1.0f)
    val playbackSpeed: StateFlow<Float> = _playbackSpeed.asStateFlow()

    private val _repeatMode = MutableStateFlow(RepeatState.OFF)
    val repeatMode: StateFlow<RepeatState> = _repeatMode.asStateFlow()

    private val _isShuffle = MutableStateFlow(false)
    val isShuffle: StateFlow<Boolean> = _isShuffle.asStateFlow()

    private val _queue = MutableStateFlow<List<MediaItemData>>(emptyList())
    val queue: StateFlow<List<MediaItemData>> = _queue.asStateFlow()

    /**
     * v1.0.12 (181) — الترتيب الأصلي للطابور قبل تفعيل الخلط،
     * ليُستعاد عند إيقافه. null تعني لا خلط مفعّل على الطابور
     * الحالي (أو أن طابوراً جديداً بدأ بعد الخلط فصار هو الأساس).
     */
    private var queueOriginalOrder: List<MediaItemData>? = null

    private val _queueIndex = MutableStateFlow(-1)
    val queueIndex: StateFlow<Int> = _queueIndex.asStateFlow()

    private val _abLoopState = MutableStateFlow(ABLoopState())
    val abLoopState: StateFlow<ABLoopState> = _abLoopState.asStateFlow()

    private val _audioTracks = MutableStateFlow<List<TrackOption>>(emptyList())
    val audioTracks: StateFlow<List<TrackOption>> = _audioTracks.asStateFlow()

    private val _subtitleTracks = MutableStateFlow<List<TrackOption>>(emptyList())
    val subtitleTracks: StateFlow<List<TrackOption>> = _subtitleTracks.asStateFlow()

    private var latestTracks: Tracks = Tracks.EMPTY

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _activePlaylistId = MutableStateFlow<String?>(null)
    val activePlaylistId: StateFlow<String?> = _activePlaylistId.asStateFlow()

    var onTrackEndedListener: (() -> Boolean)? = null

    /** أخطاء تشغيل متتالية — تُصفَّر عند أول تشغيل ناجح. */
    private var consecutivePlaybackErrors = 0

    private const val MAX_ERROR_SKIPS = 5

    /**
     * الجولة 5 — مؤقّت «نهاية المقطع»: إيقاف المشغّل عند
     * نهاية المقطع الحالي نفسه (لا نهاية الطابور) ولو كان
     * التكرار مفعّلاً. يُضبط عند تسليح المؤقّت ويُرفع عند
     * إلغائه أو إطلاقه.
     */
    fun setPauseAtEndOfTrack(enabled: Boolean) {
        try {
            exoPlayer?.setPauseAtEndOfMediaItems(enabled)
        } catch (_: Exception) {
        }
    }

    fun init(context: Context) {
        val application = context.applicationContext
        appContext = application
        getOrCreatePlayer(application)
        ensureMediaControllerConnected(application)
    }

    @Synchronized
    fun getOrCreatePlayer(context: Context): ExoPlayer? {
        val application = context.applicationContext
        appContext = application
        if (equalizerManager == null) {
            equalizerManager = AudioEqualizerManager(application)
        }
        if (exoPlayer != null) return exoPlayer

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        exoPlayer = ExoPlayer.Builder(application)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
            .apply {
                addListener(object : Player.Listener {
                    override fun onAudioSessionIdChanged(audioSessionId: Int) {
                        equalizerManager?.attachToSession(audioSessionId)
                    }

                    override fun onIsPlayingChanged(playing: Boolean) {
                        _isPlaying.value = playing
                        if (playing) {
                            startProgressUpdates()
                        } else {
                            stopProgressUpdates()
                        }
                    }

                    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                        // الجولة 5: مؤقّت «نهاية المقطع» — انتقال
                        // تلقائي/تكرار يعني المقطع السابق انتهى
                        // طبيعياً؛ STATE_ENDED وحده لا يصل مع
                        // التكرار ولا وسط الطابور فكان المؤقّت
                        // لا يعمل أبداً. الحارس الأساسي
                        // pauseAtEndOfMediaItems (انظر
                        // setPauseAtEndOfTrack) وهذا احتياطه.
                        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                            reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT
                        ) {
                            if (onTrackEndedListener?.invoke() == true) {
                                pause()
                                _isPlaying.value = false
                                stopProgressUpdates()
                            }
                        }
                        val id = mediaItem?.mediaId ?: return
                        // الجولة 14: انتقال يدوي لمقطع غير
                        // المسلَّح له مؤقّت «نهاية المقطع»
                        // يلغيه — لا يبقى مسلحاً لنهاية
                        // مقطع لم يقصده المستخدم.
                        if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_AUTO &&
                            reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT
                        ) {
                            SleepTimerManager.onManualTrackChanged(id)
                        }
                        val q = _queue.value
                        // المؤشر من المشغّل نفسه لا بحث بالمعرّف:
                        // المقطع نفسه مرتين في الطابور كان يقفز
                        // المؤشر لأول ظهور دائماً.
                        val playerIdx = currentMediaItemIndex
                        val idx = if (playerIdx in q.indices &&
                            q[playerIdx].id == id
                        ) {
                            playerIdx
                        } else {
                            q.indexOfFirst { it.id == id }
                        }
                        if (idx >= 0) {
                            _queueIndex.value = idx
                            _currentMediaItem.value = q[idx]
                        }
                        if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) {
                            clearABLoop()
                        }
                        _durationMs.value = duration.coerceAtLeast(0L)
                        _currentPositionMs.value = currentPosition.coerceAtLeast(0L)
                    }

                    override fun onTracksChanged(tracks: Tracks) {
                        latestTracks = tracks
                        parseTracks(tracks)
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        _isBuffering.value =
                            playbackState == Player.STATE_BUFFERING
                        when (playbackState) {
                            Player.STATE_READY -> {
                                consecutivePlaybackErrors = 0
                                _durationMs.value = duration.coerceAtLeast(0L)
                                _bufferedPositionMs.value = bufferedPosition.coerceAtLeast(0L)
                                equalizerManager?.attachToSession(audioSessionId)
                            }
                            Player.STATE_ENDED -> {
                                handleTrackEnded()
                            }
                            else -> Unit
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        // الجولة 5: ملف محذوف/تالف وسط قائمة كان
                        // يوقف التشغيل نهائياً (في الخلفية: صمت
                        // بلا تفسير). تخطٍّ للتالي بحدّ محاولات
                        // متتالية حتى لا يدور على قائمة كلها تالفة.
                        consecutivePlaybackErrors++
                        _isBuffering.value = false
                        val q = _queue.value
                        val idx = _queueIndex.value
                        // الجولة 13 (تدقيق P1): مع تكرار الكل
                        // يوجد تالٍ دائماً (يلتف الطابور) ولو
                        // كان الجاري آخره — التخطي لا يتوقف.
                        val hasNext = idx < q.size - 1 ||
                            (_repeatMode.value == RepeatState.ALL &&
                                q.size > 1)
                        if (consecutivePlaybackErrors <= MAX_ERROR_SKIPS &&
                            hasNext
                        ) {
                            _errorMessage.value =
                                playbackErrorMessage(skipped = true)
                            seekToNextMediaItem()
                            prepare()
                            play()
                        } else {
                            // لا نص استثناء إنجليزي خام للمستخدم.
                            _errorMessage.value =
                                playbackErrorMessage(skipped = false)
                            _isPlaying.value = false
                        }
                    }
                })
            }

        exoPlayer?.let { player ->
            equalizerManager?.attachToSession(player.audioSessionId)
        }
        return exoPlayer
    }

    private fun parseTracks(tracks: Tracks) {
        val audioList = mutableListOf<TrackOption>()
        val subList = mutableListOf<TrackOption>()

        tracks.groups.forEachIndexed { groupIdx, group ->
            if (group.type == C.TRACK_TYPE_AUDIO) {
                for (i in 0 until group.length) {
                    val format = group.getTrackFormat(i)
                    val lang = format.language?.takeIf { it.isNotBlank() && it != "und" } ?: "افتراضي"
                    val label = format.label?.takeIf { it.isNotBlank() } ?: "صوت ${audioList.size + 1} ($lang)"
                    audioList.add(
                        TrackOption(
                            groupIndex = groupIdx,
                            trackIndex = i,
                            label = label,
                            language = lang,
                            isSelected = group.isTrackSelected(i)
                        )
                    )
                }
            } else if (group.type == C.TRACK_TYPE_TEXT) {
                for (i in 0 until group.length) {
                    val format = group.getTrackFormat(i)
                    val lang = format.language?.takeIf { it.isNotBlank() && it != "und" } ?: "خارجي"
                    val label = format.label?.takeIf { it.isNotBlank() } ?: "ترجمة ${subList.size + 1} ($lang)"
                    subList.add(
                        TrackOption(
                            groupIndex = groupIdx,
                            trackIndex = i,
                            label = label,
                            language = lang,
                            isSelected = group.isTrackSelected(i)
                        )
                    )
                }
            }
        }
        _audioTracks.value = audioList
        _subtitleTracks.value = subList
    }

    private fun ensureMediaControllerConnected(context: Context) {
        if (mediaController != null || controllerFuture != null) return
        try {
            val sessionToken = SessionToken(
                context,
                ComponentName(context, PlaybackService::class.java)
            )
            val future = MediaController.Builder(context, sessionToken).buildAsync()
            controllerFuture = future
            future.addListener(
                {
                    try {
                        mediaController = future.get()
                    } catch (_: Exception) {
                        controllerFuture = null
                    }
                },
                ContextCompat.getMainExecutor(context)
            )
        } catch (_: Exception) {
            controllerFuture = null
        }
    }

    fun getPlayer(): ExoPlayer? = exoPlayer

    fun hasActivePlayback(): Boolean {
        val player = exoPlayer ?: return false
        return (player.isPlaying || player.playWhenReady) && _currentMediaItem.value != null
    }

    fun play(
        item: MediaItemData,
        newQueue: List<MediaItemData>? = null,
        playlistId: String? = null,
        startPositionMs: Long = 0L
    ) {
        val ctx = appContext
        val player = exoPlayer ?: (ctx?.let { getOrCreatePlayer(it) }) ?: return
        ctx?.let { ensureMediaControllerConnected(it) }

        val currentQueue = when {
            newQueue != null && newQueue.isNotEmpty() -> {
                if (newQueue.any { it.id == item.id }) newQueue else listOf(item) + newQueue
            }
            _queue.value.isNotEmpty() && _queue.value.any { it.id == item.id } -> _queue.value
            else -> listOf(item)
        }

        val oldQueue = _queue.value
        val oldQueueIds = oldQueue.map { it.id }
        _queue.value = currentQueue
        val index = currentQueue.indexOfFirst { it.id == item.id }.coerceAtLeast(0)
        _queueIndex.value = index
        _currentMediaItem.value = item
        _activePlaylistId.value = playlistId
        _errorMessage.value = null
        clearABLoop()
        // v1.0.12 (181) + إصلاح جولة المراجعة (QA D2) + درز v1.0.13:
        // طابور جديد (مقاطع مختلفة) يبدأ من جديد — الترتيب الأصلي
        // المحفوظ من خلط سابق لا ينطبق عليه، فالطابور الجديد
        // هو الأساس، وعلامة الخلط تُصفَّر معه: الطابور الجديد
        // يُشغَّل بترتيبه الطبيعي، فبقاء «مخلوط» مرفوعة كان
        // يعرض ترتيباً مخلوطاً كاذباً في ورقة الطابور. أما
        // استدعاء play() على الطابور نفسه (مثل next() عند
        // نهاية القائمة) فيُبقي الترتيب المحفوظ والعلامة حتى
        // يعيد إيقاف الخلط الترتيب الأصلي فعلاً.
        if (shouldResetShuffleOnNewQueue(currentQueue.map { it.id }, oldQueueIds)) {
            queueOriginalOrder = null
            _isShuffle.value = false
        }

        // البند 154 — حارس احتياطي: حتى لو وصل موضع نهاية من مسار لم
        // يمرّ بالحارس في ViewModel، يُصحَّح هنا قبل التمرير للمشغّل.
        // بلا أثر عندما تكون مدة العنصر غير معروفة (0).
        val safeStartPositionMs = resolveResumePosition(startPositionMs, item.durationMs)
        // v1.0.12 (181): الخلط مصدره الوحيد ترتيب _queue — لا
        // خلط ثانٍ في ExoPlayer يبدّل ترتيب التشغيل خلف ظهره.
        player.shuffleModeEnabled = false
        // الجولة 10: الطابور نفسه (قد يكون المكتبة كلها) —
        // قفز داخلي بدل إعادة بناء آلاف العناصر وقطع
        // التخزين المؤقت عند كل نقرة.
        val oldTarget = oldQueue.getOrNull(index)
        if (shouldSeekSameQueue(
                newQueueIds = currentQueue.map { it.id },
                oldQueueIds = oldQueueIds,
                playerItemCount = player.mediaItemCount,
                targetItemUnchanged = oldTarget == item
            )
        ) {
            player.seekTo(index, safeStartPositionMs)
            if (player.playbackState == Player.STATE_IDLE ||
                player.playbackState == Player.STATE_ENDED
            ) {
                player.prepare()
            }
            player.play()
            return
        }
        val mediaItems = currentQueue.map { toMedia3Item(it) }
        player.setMediaItems(mediaItems, index, safeStartPositionMs)
        player.prepare()
        player.play()
    }

    /**
     * v1.0.12 إصلاح جولة المراجعة (مراجع N2): تشغيل قائمة
     * مخلوطة مع حالة خلط متسقة. play() وحده على طابور جديد
     * يصفّر الخلط (QA D2)، لكن هنا التشغيل مخلوط فعلاً،
     * فبعد play() تُرفَع علامة الخلط ويُحفَظ الترتيب الأصلي
     * للقائمة — وإلا أظهرت ورقة الطابور «خلط: متوقف» على
     * طابور مخلوط فعلاً، وعامل إيقاف الخلط الترتيبَ المخلوط
     * أصلياً. الترتيب المخلوط نفسه يبقى كما مرّره المتصل
     * (أول مقطع فيه مختار عشوائياً كما كان).
     */
    fun playShuffledQueue(
        item: MediaItemData,
        shuffledQueue: List<MediaItemData>,
        originalOrder: List<MediaItemData>,
        playlistId: String? = null
    ) {
        play(item = item, newQueue = shuffledQueue, playlistId = playlistId, startPositionMs = 0L)
        queueOriginalOrder = originalOrder
        _isShuffle.value = true
    }

    // Dynamic Queue Operations (Musicolet / Poweramp style)
    /** يعيد true إن أُضيف للطابور، false إن شُغِّل فوراً لفراغه. */
    fun addToQueueNext(item: MediaItemData): Boolean {
        val player = exoPlayer
        val currentQueue = _queue.value.toMutableList()
        if (currentQueue.isEmpty() || player == null) {
            play(item)
            return false
        }
        val insertIdx = (_queueIndex.value + 1).coerceIn(0, currentQueue.size)
        currentQueue.add(insertIdx, item)
        _queue.value = currentQueue
        player.addMediaItem(insertIdx, toMedia3Item(item))
        return true
    }

    /** يعيد true إن أُضيف للطابور، false إن شُغِّل فوراً لفراغه. */
    fun addToQueueEnd(item: MediaItemData): Boolean {
        val player = exoPlayer
        val currentQueue = _queue.value.toMutableList()
        if (currentQueue.isEmpty() || player == null) {
            play(item)
            return false
        }
        currentQueue.add(item)
        _queue.value = currentQueue
        player.addMediaItem(toMedia3Item(item))
        return true
    }

    fun playQueueItemAt(index: Int) {
        val q = _queue.value
        if (index !in q.indices) return
        val player = exoPlayer ?: return
        _queueIndex.value = index
        _currentMediaItem.value = q[index]
        player.seekTo(index, 0L)
        player.play()
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        val q = _queue.value.toMutableList()
        if (fromIndex !in q.indices || toIndex !in q.indices || fromIndex == toIndex) return
        val item = q.removeAt(fromIndex)
        q.add(toIndex, item)
        _queue.value = q

        val curIdx = _queueIndex.value
        _queueIndex.value = when {
            curIdx == fromIndex -> toIndex
            fromIndex < curIdx && toIndex >= curIdx -> curIdx - 1
            fromIndex > curIdx && toIndex <= curIdx -> curIdx + 1
            else -> curIdx
        }
        exoPlayer?.moveMediaItem(fromIndex, toIndex)
    }

    fun removeFromQueue(index: Int) {
        val q = _queue.value.toMutableList()
        if (index !in q.indices || q.size <= 1) return
        q.removeAt(index)
        _queue.value = q

        val curIdx = _queueIndex.value
        if (index < curIdx) {
            _queueIndex.value = curIdx - 1
        } else if (index == curIdx) {
            val safeIdx = curIdx.coerceAtMost(q.lastIndex)
            _queueIndex.value = safeIdx
            _currentMediaItem.value = q[safeIdx]
        }
        exoPlayer?.removeMediaItem(index)
    }

    fun clearUpcomingQueue() {
        val q = _queue.value
        val curIdx = _queueIndex.value
        if (curIdx !in q.indices) return
        // الجولة 13 (تدقيق P1): الحوار يعد بمسح «القادم بعد
        // الجاري» فقط — التنفيذ كان يمسح السابق أيضاً خلافاً
        // للوعد وبلا تراجع. الآن يُمسح ما بعد الجاري حصراً،
        // ويبقى السابق والجاري ومؤشره كما هي.
        val remaining = queueAfterClearUpcoming(q, curIdx)
        if (remaining.size == q.size) return
        exoPlayer?.removeMediaItems(curIdx + 1, q.size)
        _queue.value = remaining
        // الترتيب الأصلي قبل الخلط صار بالياً (يحوي مقاطع
        // مُزالة) وعلامة الخلط معه: الباقي بترتيبه الحالي
        // هو الأساس، فلا «مخلوط» على طابور مقصوص.
        queueOriginalOrder = null
        _isShuffle.value = false
    }
    // A-B Repeat Loop
    fun togglePointA() {
        val pos = exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: _currentPositionMs.value
        val cur = _abLoopState.value
        if (cur.pointAMs != null && cur.isActive) {
            clearABLoop()
        } else {
            _abLoopState.value = ABLoopState(pointAMs = pos, pointBMs = null, isActive = false)
        }
    }

    fun togglePointB() {
        val pos = exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: _currentPositionMs.value
        val cur = _abLoopState.value
        val start = cur.pointAMs ?: 0L
        if (pos > start + 300L) {
            _abLoopState.value = ABLoopState(pointAMs = start, pointBMs = pos, isActive = true)
            exoPlayer?.seekTo(start)
        }
    }

    fun clearABLoop() {
        _abLoopState.value = ABLoopState()
    }

    // Subtitles & Audio Tracks
    fun selectAudioTrack(option: TrackOption) {
        val player = exoPlayer ?: return
        val group = latestTracks.groups.getOrNull(option.groupIndex) ?: return
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex))
            .build()
    }

    fun selectSubtitleTrack(option: TrackOption?) {
        val player = exoPlayer ?: return
        if (option == null) {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .build()
            return
        }
        val group = latestTracks.groups.getOrNull(option.groupIndex) ?: return
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex))
            .build()
    }

    fun attachExternalSubtitle(subtitleUri: String, fileName: String? = null) {
        val player = exoPlayer ?: return
        val item = _currentMediaItem.value ?: return
        val updatedItem = item.copy(subtitleUri = subtitleUri)
        _currentMediaItem.value = updatedItem

        val idx = _queueIndex.value
        if (idx in _queue.value.indices) {
            val mutable = _queue.value.toMutableList()
            mutable[idx] = updatedItem
            _queue.value = mutable
        }

        val currentPos = player.currentPosition.coerceAtLeast(0L)
        val wasPlaying = player.isPlaying || player.playWhenReady
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .build()
        val mediaItem = toMedia3Item(updatedItem, fileName)
        if (idx in 0 until player.mediaItemCount) {
            player.replaceMediaItem(idx, mediaItem)
        } else {
            player.setMediaItem(mediaItem, currentPos)
        }
        player.seekTo(currentPos)
        player.prepare()
        if (wasPlaying) player.play()
    }

    private fun toMedia3Item(item: MediaItemData, subtitleLabel: String? = null): MediaItem {
        val artworkParsed = item.artworkUri.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
        val metadata = MediaMetadata.Builder()
            .setTitle(item.title)
            .setArtist(item.artistOrDesc)
            .setDisplayTitle(item.title)
            .setSubtitle(item.category)
            .setArtworkUri(artworkParsed)
            .setMediaType(
                if (item.mediaType == MediaType.VIDEO) MediaMetadata.MEDIA_TYPE_VIDEO
                else MediaMetadata.MEDIA_TYPE_MUSIC
            )
            .build()

        val builder = MediaItem.Builder()
            .setUri(Uri.parse(item.mediaUri))
            .setMediaId(item.id)
            .setMediaMetadata(metadata)

        val subUriStr = item.subtitleUri
        if (!subUriStr.isNullOrBlank()) {
            val mime = when {
                subUriStr.contains(".vtt", ignoreCase = true) ||
                    subtitleLabel?.endsWith(".vtt", ignoreCase = true) == true -> MimeTypes.TEXT_VTT
                subUriStr.contains(".ass", ignoreCase = true) ||
                    subUriStr.contains(".ssa", ignoreCase = true) -> MimeTypes.TEXT_SSA
                else -> MimeTypes.APPLICATION_SUBRIP
            }
            val subConfig = MediaItem.SubtitleConfiguration.Builder(Uri.parse(subUriStr))
                .setMimeType(mime)
                .setLabel(subtitleLabel ?: "ترجمة خارجية")
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                .build()
            builder.setSubtitleConfigurations(listOf(subConfig))
        }

        return builder.build()
    }

    fun togglePlayPause() {
        val player = exoPlayer ?: return
        if (player.isPlaying) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_ENDED) {
                player.seekTo(0)
            }
            player.play()
        }
    }

    fun seekTo(positionMs: Long) {
        val player = exoPlayer ?: return
        val maxDur = _durationMs.value.coerceAtLeast(1L)
        val safePos = positionMs.coerceIn(0L, maxDur)
        player.seekTo(safePos)
        _currentPositionMs.value = safePos
    }

    fun skipForward(seconds: Long = 10) {
        val player = exoPlayer ?: return
        val dur = player.duration.takeIf { it > 0 } ?: _durationMs.value
        val maxTarget = if (dur > 0) dur else Long.MAX_VALUE
        val newPos = (player.currentPosition + seconds * 1000).coerceAtMost(maxTarget)
        player.seekTo(newPos)
        _currentPositionMs.value = newPos
    }

    fun skipBackward(seconds: Long = 10) {
        val player = exoPlayer ?: return
        val newPos = (player.currentPosition - seconds * 1000).coerceAtLeast(0L)
        player.seekTo(newPos)
        _currentPositionMs.value = newPos
    }

    fun next() {
        val player = exoPlayer
        val q = _queue.value
        if (q.isEmpty()) return
        if (player != null && player.hasNextMediaItem()) {
            player.seekToNextMediaItem()
            player.play()
            return
        }
        // v1.0.12 (181): لا اختيار عشوائي هنا بعد اليوم — الخلط
        // يعيش في ترتيب _queue نفسه (toggleShuffle)، وnext()
        // تتقدم تسلسلياً في ذلك الترتيب، فيتطابق ما يُعرض في
        // ورقة الطابور مع ما سيُشغَّل فعلاً.
        val currentIdx = _queueIndex.value
        val nextIdx = (currentIdx + 1) % q.size
        play(q[nextIdx], playlistId = _activePlaylistId.value)
    }

    fun previous() {
        val q = _queue.value
        if (q.isEmpty()) return
        val player = exoPlayer
        if (player != null && player.currentPosition > 3000L) {
            seekTo(0L)
            return
        }
        if (player != null && player.hasPreviousMediaItem()) {
            player.seekToPreviousMediaItem()
            player.play()
            return
        }
        val currentIdx = _queueIndex.value
        val prevIdx = if (currentIdx - 1 < 0) q.size - 1 else currentIdx - 1
        play(q[prevIdx], playlistId = _activePlaylistId.value)
    }

    fun setPlaybackSpeed(speed: Float) {
        val player = exoPlayer ?: return
        _playbackSpeed.value = speed
        player.playbackParameters = PlaybackParameters(speed)
    }

    fun cycleRepeatMode() {
        val player = exoPlayer ?: return
        val nextMode = when (_repeatMode.value) {
            RepeatState.OFF -> RepeatState.ALL
            RepeatState.ALL -> RepeatState.ONE
            RepeatState.ONE -> RepeatState.OFF
        }
        _repeatMode.value = nextMode
        player.repeatMode = when (nextMode) {
            RepeatState.OFF -> Player.REPEAT_MODE_OFF
            RepeatState.ALL -> Player.REPEAT_MODE_ALL
            RepeatState.ONE -> Player.REPEAT_MODE_ONE
        }
    }

    /**
     * v1.0.12 (181) — الخلط مصدر واحد: ترتيب _queue نفسه.
     * كان قبل هذا يفعّل `player.shuffleModeEnabled` بينما بقي
     * _queue بترتيبه الأصلي، فكانت ورقة الطابور تعرض ترتيباً
     * وExoPlayer يشغّل ترتيباً آخر، وكان next() يختار عشوائياً
     * بنفسه — آليتا خلط متوازيتان. الآن: التفعيل يحفظ الترتيب
     * الأصلي ويخلط ما بعد المقطع الجاري فقط (المقطع الجاري لا
     * يقفز)، والإيقاف يعيد الترتيب الأصلي؛ وExoPlayer يبقى
     * بلا خلط دائماً (انظر play) فيتبع _queue حرفياً. يُعاد
     * مزامنة عناصر المشغّل مع الطابور الجديد مع الحفاظ على
     * الموضع وحالة التشغيل/الإيقاف.
     */
    fun toggleShuffle() {
        val shuffle = !_isShuffle.value
        _isShuffle.value = shuffle
        val q = _queue.value
        val currentId = _currentMediaItem.value?.id
        val newQueue = if (shuffle) {
            if (queueOriginalOrder == null) queueOriginalOrder = q
            shuffledQueue(q, _queueIndex.value)
        } else {
            val original = queueOriginalOrder
            queueOriginalOrder = null
            // يُستعاد الترتيب الأصلي فقط إن كان يحوي المقاطع
            // نفسها (بلا إضافة/حذف أثناء الخلط)؛ وإلا يبقى
            // الطابور الحالي كما هو.
            if (original != null && original.map { it.id }.toSet() == q.map { it.id }.toSet()) {
                original
            } else {
                q
            }
        }
        if (newQueue !== q) {
            _queue.value = newQueue
            if (!shuffle) {
                val idx = newQueue.indexOfFirst { it.id == currentId }
                if (idx >= 0) _queueIndex.value = idx
            }
        }
        resyncPlayerToQueue()
    }

    /** يعيد بناء عناصر ExoPlayer من _queue مع الحفاظ على الموضع وحالة التشغيل. */
    private fun resyncPlayerToQueue() {
        val player = exoPlayer ?: return
        val q = _queue.value
        if (q.isEmpty()) return
        val wasPlaying = player.isPlaying || player.playWhenReady
        val position = player.currentPosition.coerceAtLeast(0L)
        player.shuffleModeEnabled = false
        player.setMediaItems(q.map { toMedia3Item(it) }, _queueIndex.value.coerceIn(0, q.lastIndex), position)
        player.prepare()
        player.playWhenReady = wasPlaying
    }

    fun setVolume(volume: Float) {
        exoPlayer?.volume = volume.coerceIn(0f, 1f)
    }

    /** مستوى الصوت الحالي (1.0f إن لم يكن هناك مشغّل بعد) — البند 155. */
    fun getVolume(): Float = exoPlayer?.volume ?: 1.0f

    fun clearError() {
        _errorMessage.value = null
    }

    /**
     * الجولة 13 (تدقيق P1): قلب المفضلة كان عالقاً في
     * المشغّل — نسخة العنصر الجاري ونسخ الطابور لا تُحدَّث
     * عند التبديل من أي مكان. تُضبط هنا صراحة (لا قلباً
     * أعمى) فتتفق كل النسخ على القيمة نفسها.
     */
    fun updateFavoriteState(itemId: String, isFavorite: Boolean) {
        _currentMediaItem.value = _currentMediaItem.value?.let {
            if (it.id == itemId) it.copy(isFavorite = isFavorite) else it
        }
        if (_queue.value.any { it.id == itemId }) {
            _queue.value = _queue.value.map {
                if (it.id == itemId) it.copy(isFavorite = isFavorite)
                else it
            }
        }
    }

    private fun handleTrackEnded() {
        if (onTrackEndedListener?.invoke() == true) {
            _isPlaying.value = false
            stopProgressUpdates()
            return
        }
        when (_repeatMode.value) {
            RepeatState.ONE -> {
                seekTo(0L)
                exoPlayer?.play()
            }
            RepeatState.ALL -> {
                next()
            }
            RepeatState.OFF -> {
                val q = _queue.value
                val idx = _queueIndex.value
                if (idx < q.size - 1) {
                    next()
                } else {
                    _isPlaying.value = false
                    stopProgressUpdates()
                }
            }
        }
    }

    private fun startProgressUpdates() {
        stopProgressUpdates()
        progressJob = scope.launch {
            while (isActive) {
                exoPlayer?.let { player ->
                    val pos = player.currentPosition.coerceAtLeast(0L)
                    _currentPositionMs.value = pos
                    _durationMs.value = player.duration.coerceAtLeast(0L)
                    _bufferedPositionMs.value = player.bufferedPosition.coerceAtLeast(0L)

                    val loop = _abLoopState.value
                    if (loop.isActive && loop.pointAMs != null && loop.pointBMs != null && pos >= loop.pointBMs) {
                        player.seekTo(loop.pointAMs)
                        _currentPositionMs.value = loop.pointAMs
                    }
                }
                delay(250)
            }
        }
    }

    private fun stopProgressUpdates() {
        progressJob?.cancel()
        progressJob = null
    }

    fun release() {
        stopProgressUpdates()
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        mediaController = null
        equalizerManager?.release()
        equalizerManager = null
        exoPlayer?.release()
        exoPlayer = null
    }
}

/**
 * v1.0.14 (214) — عدد المقاطع القادمة بعد المقطع الجاري في
 * طابور حجمه `queueSize` ومؤشره الجاري `currentIndex`:
 * كل ما بعد المؤشر، لا الطابور كله — فالمقطع الجاري يبقى
 * دائماً بعد «مسح القادم». صفر إن كان الجاري آخر الطابور
 * أو كان المؤشر خارج النطاق (طابور فارغ مثلاً). درز نقي
 * يقرره حوار التأكيد (يخفي الزر عند صفر) ونصّه.
 */
fun upcomingQueueCount(queueSize: Int, currentIndex: Int): Int {
    if (queueSize <= 0) return 0
    if (currentIndex !in 0 until queueSize) return 0
    return queueSize - currentIndex - 1
}

/**
 * الجولة 13 (تدقيق P1) — الطابور بعد «مسح القادم»: السابق
 * والجاري يبقيان، وما بعد الجاري وحده يُمسح كما يعد
 * الحوار. مؤشر خارج النطاق يعيد الطابور كما هو.
 */
fun <T> queueAfterClearUpcoming(queue: List<T>, currentIndex: Int): List<T> {
    if (currentIndex !in queue.indices) return queue
    return queue.take(currentIndex + 1)
}

/** رسالة خطأ تشغيل عربية واحدة — لا نص استثناء خام أبداً. */
fun playbackErrorMessage(skipped: Boolean): String =
    if (skipped) {
        "تعذر تشغيل مقطع — تم تخطيه"
    } else {
        "تعذر تشغيل المقطع — قد يكون الملف محذوفاً أو تالفاً"
    }

/**
 * الجولة 13 (تدقيق P1) — عنصر شاشة الفيديو الفعلي: الجاري
 * إن كان فيديو (الطابور تقدّم لغير الأول)، وإلا المحدد
 * الذي فُتحت به الشاشة. العنوان والترجمة يتبعان هذا.
 */
fun videoScreenItem(
    selected: MediaItemData?,
    current: MediaItemData?
): MediaItemData? =
    current?.takeIf { it.mediaType == MediaType.VIDEO } ?: selected

/**
 * هل تُغلَق شاشة الفيديو لأن الطابور تقدّم لمقطع صوتي؟
 * بقاؤها شاشة سوداء تتحكم بصوت؛ الإغلاق يترك الصوت
 * للمشغّل المصغّر. بلا محدد أو بلا جارٍ لا إغلاق.
 */
fun shouldCloseVideoScreen(
    selected: MediaItemData?,
    current: MediaItemData?
): Boolean =
    selected != null && current != null &&
        current.mediaType == MediaType.AUDIO

/**
 * نص Toast إضافة الطابور بصدق: طابور فارغ يعني تشغيلاً
 * فورياً لا «سيتم تشغيله تالياً» (تدقيق P1).
 */
fun queueAddToast(queued: Boolean, playNext: Boolean): String = when {
    !queued -> "يُشغَّل الآن"
    playNext -> "سيتم تشغيله تالياً"
    else -> "تمت الإضافة للطابور"
}

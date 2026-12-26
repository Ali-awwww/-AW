package com.example.media

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.example.MainActivity
import com.example.R
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class PlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null

    /**
     * نطاق خدمة التشغيل: يعيش فيه العدّ التنازلي لمؤقّت النوم (البند 80).
     * سحب الواجهة من قائمة التطبيقات لا يقتل هذه الخدمة الأمامية ما دام
     * الصوت يعمل (انظر onTaskRemoved)، فيبقى المؤقّت يعدّ ويوقف التشغيل
     * عند انتهاء الوقت حتى بعد موت الـ ViewModel.
     */
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    companion object {
        const val MEDIA_CHANNEL_ID = "media_playback_channel"
        const val MEDIA_NOTIFICATION_ID = 2001
        const val ACTION_REWIND_10 = "com.example.media.ACTION_REWIND_10"
        const val ACTION_FORWARD_10 = "com.example.media.ACTION_FORWARD_10"
        const val EXTRA_OPEN_AUDIO_PLAYER = "extra_open_audio_player"
    }

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()

        val notificationProvider = DefaultMediaNotificationProvider.Builder(this)
            .setChannelId(MEDIA_CHANNEL_ID)
            .setChannelName(R.string.media_notification_channel_name)
            .setNotificationId(MEDIA_NOTIFICATION_ID)
            .build()
        notificationProvider.setSmallIcon(R.drawable.ic_stat_media)
        setMediaNotificationProvider(notificationProvider)

        val player = PlaybackManager.getOrCreatePlayer(applicationContext) ?: return

        // مؤقّت النوم يعيش هنا لا في الواجهة (البند 80): العدّاد في نطاق
        // الخدمة، ومؤقّت «نهاية المقطع» يُسمَع هنا أيضاً.
        // العدّاد على خيط التطبيق الرئيسي صراحة لا على
        // نطاق الخدمة الخلفي: خطوة تلاشي المؤقّت تلمس
        // exoPlayer.volume وMedia3 ينهي العملية إن
        // لُمس من خيط خلفي (كراش 2026-12-26).
        SleepTimerManager.attach(
            serviceScope,
            playerDispatcher = Dispatchers.Main.immediate
        )
        // الجولة 21 (حزمة E): ويدجت الشاشة الرئيسية
        // يتبع العنصر الجاري وحالة التشغيل من الخدمة
        // نفسها — يعمل والواجهة مسحوبة، وآخر عنوان
        // يُحفَظ ليظهر بصدق بعد موت العملية.
        serviceScope.launch {
            combine(
                PlaybackManager.currentMediaItem,
                PlaybackManager.isPlaying
            ) { item, playing -> item to playing }
                .collect { (item, _) ->
                    HomeWidgetUpdater.remember(
                        applicationContext, item
                    )
                    HomeWidgetUpdater.updateAll(applicationContext)
                }
        }
        PlaybackManager.onTrackEndedListener = {
            if (SleepTimerManager.mode.value == SleepTimerMode.END_OF_TRACK) {
                SleepTimerManager.cancel()
                PlaybackManager.getPlayer()?.pause()
                true
            } else {
                false
            }
        }

        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_AUDIO_PLAYER, true)
        }
        val sessionActivityPendingIntent = PendingIntent.getActivity(
            this,
            200,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val rewindCommand = SessionCommand(ACTION_REWIND_10, Bundle.EMPTY)
        val forwardCommand = SessionCommand(ACTION_FORWARD_10, Bundle.EMPTY)

        val rewindButton = CommandButton.Builder(CommandButton.ICON_REWIND)
            .setDisplayName("تأخير 10 ثوانٍ")
            .setCustomIconResId(R.drawable.ic_rewind_10)
            .setSessionCommand(rewindCommand)
            .build()

        val forwardButton = CommandButton.Builder(CommandButton.ICON_FAST_FORWARD)
            .setDisplayName("تقديم 10 ثوانٍ")
            .setCustomIconResId(R.drawable.ic_forward_10)
            .setSessionCommand(forwardCommand)
            .build()

        val callback = object : MediaSession.Callback {
            override fun onConnect(
                session: MediaSession,
                controller: MediaSession.ControllerInfo
            ): MediaSession.ConnectionResult {
                val availableSessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS
                    .buildUpon()
                    .add(rewindCommand)
                    .add(forwardCommand)
                    .build()

                // الجولة 32: أوامر استبدال/تعديل عناصر
                // الطابور لا تُعلَن لمتحكم خارجي —
                // الطابور ملك التطبيق (انظر
                // SessionPlayer) وإعلانها كان يعد
                // المتحكم بقدرة تفصل المشغّل عن
                // المعروض. بقية الأوامر كما هي.
                val availablePlayerCommands =
                    session.player.availableCommands
                        .buildUpon()
                        .remove(Player.COMMAND_SET_MEDIA_ITEM)
                        .remove(
                            Player.COMMAND_CHANGE_MEDIA_ITEMS
                        )
                        .build()

                return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                    .setAvailableSessionCommands(availableSessionCommands)
                    .setAvailablePlayerCommands(
                        availablePlayerCommands
                    )
                    .build()
            }

            override fun onCustomCommand(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
                customCommand: SessionCommand,
                args: Bundle
            ): ListenableFuture<SessionResult> {
                when (customCommand.customAction) {
                    ACTION_REWIND_10 -> PlaybackManager.skipBackward(10)
                    ACTION_FORWARD_10 -> PlaybackManager.skipForward(10)
                }
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
        }

        // الجولة 31 (حزمة C): الجلسة على غلاف لا على
        // المشغّل الخام — أوامر الإشعار/البلوتوث
        // (التالي/السابق مع تكرار الواحد، التشغيل بعد
        // الانتهاء، التكرار/الخلط/السرعة) تمرّ
        // بـPlaybackManager فلا تتجاوز حالة التطبيق.
        mediaSession = MediaSession.Builder(
            this, SessionPlayer(player)
        )
            .setSessionActivity(sessionActivityPendingIntent)
            .setCallback(callback)
            .setCustomLayout(listOf(rewindButton, forwardButton))
            .build()

        mediaSession?.let { addSession(it) }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        // موت الخدمة يوقف مؤقّت النوم معها (وإلا بقي عدّاد بلا تشغيل).
        SleepTimerManager.detach()
        serviceScope.cancel()
        mediaSession?.run {
            release()
            mediaSession = null
        }
        super.onDestroy()
    }
}

/**
 * الجولة 31 (حزمة C) — غلاف المشغّل المقدَّم
 * لـMediaSession وحده: كل ما لم يُذكَر هنا يُفوَّض
 * للمشغّل الخام حرفياً (ForwardingPlayer)، فلا
 * يتغير سلوك الإشعار/البلوتوث إلا في الأوامر
 * التي كانت تتجاوز حالة التطبيق:
 * - التالي/السابق (بصيغتيه MediaItem والعامة)
 *   مع تكرار الواحد كان يعيد الجاري؛ يُوجَّه
 *   لقفز التطبيق الصريح. التكرار التلقائي عند
 *   نهاية المقطع انتقال داخلي لا يمرّ هنا.
 * - التشغيل بعد انتهاء الطابور/إيقاف خارجي كان
 *   play() على منتهٍ/خامل فلا صوت.
 * - ضبط التكرار/السرعة على الخام كان يفصلهما
 *   عن الحالة المعروضة والمحفوظة، وضبط الخلط
 *   عليه كان يكسر «الخلط ترتيب الطابور نفسه»؛
 *   وحالة الخلط المعلنة للمتحكمات من التطبيق
 *   لا من علم المشغّل المطفأ دائماً.
 * المعالجات قابلة للحقن ليُختبَر التوجيه/التفويض
 * دون مشغّل حقيقي أو حالة وحيدة.
 */
internal class SessionPlayer(
    player: Player,
    private val externalSkip: (Boolean) -> Boolean =
        PlaybackManager::handleExternalSkip,
    private val externalPlay: () -> Boolean =
        PlaybackManager::handleExternalPlay,
    private val externalSetRepeatMode: (Int) -> Boolean =
        PlaybackManager::handleExternalSetRepeatMode,
    private val externalSetShuffle: (Boolean) -> Unit =
        PlaybackManager::handleExternalSetShuffle,
    private val shuffleEnabled: () -> Boolean =
        { PlaybackManager.isShuffle.value },
    private val externalPlaybackParameters:
        (Float, Float) -> Unit =
        PlaybackManager::handleExternalPlaybackParameters,
    private val externalSeekBySeconds: (Long) -> Unit =
        { seconds ->
            if (seconds >= 0) {
                PlaybackManager.skipForward(seconds)
            } else {
                PlaybackManager.skipBackward(-seconds)
            }
        },
    private val externalSeekTo: (Long) -> Unit =
        PlaybackManager::seekTo,
    private val externalSeekToIndex: (Int, Long) -> Boolean =
        PlaybackManager::handleExternalSeekToIndex
) : ForwardingPlayer(player) {

    override fun seekToNextMediaItem() {
        if (!externalSkip(true)) super.seekToNextMediaItem()
    }

    override fun seekToPreviousMediaItem() {
        if (!externalSkip(false)) {
            super.seekToPreviousMediaItem()
        }
    }

    override fun seekToNext() {
        if (!externalSkip(true)) super.seekToNext()
    }

    override fun seekToPrevious() {
        if (!externalSkip(false)) super.seekToPrevious()
    }

    override fun play() {
        if (!externalPlay()) super.play()
    }

    override fun setPlayWhenReady(playWhenReady: Boolean) {
        if (playWhenReady && externalPlay()) return
        super.setPlayWhenReady(playWhenReady)
    }

    override fun setRepeatMode(repeatMode: Int) {
        if (!externalSetRepeatMode(repeatMode)) {
            super.setRepeatMode(repeatMode)
        }
    }

    override fun setShuffleModeEnabled(
        shuffleModeEnabled: Boolean
    ) {
        externalSetShuffle(shuffleModeEnabled)
    }

    override fun getShuffleModeEnabled(): Boolean =
        shuffleEnabled()

    override fun setPlaybackParameters(
        playbackParameters: PlaybackParameters
    ) {
        externalPlaybackParameters(
            playbackParameters.speed,
            playbackParameters.pitch
        )
    }

    /**
     * الجولة 32 (حزمة C): ضبط السرعة وحده من متحكم
     * خارجي يصل setPlaybackSpeed لا
     * setPlaybackParameters، وتفويض ForwardingPlayer
     * كان يمرّره للمشغّل الخام متجاوزاً حالة السرعة
     * المعروضة والمحفوظة (باقي الجولة 31). يُوجَّه
     * للمعالج نفسه مع حدّة الصوت الجارية كما هي.
     */
    override fun setPlaybackSpeed(speed: Float) {
        externalPlaybackParameters(
            speed, playbackParameters.pitch
        )
    }

    /**
     * الجولة 33 (حزمة C): بحث خارجي كان آخر باب
     * للخام — تقديم/تأخير البلوتوث بخطوتي
     * ExoPlayer الافتراضيتين (15+/5-) لا ±10
     * التطبيق، وبلا مزامنة طابور فموضع عنصر غريب
     * أساسه؛ وبحث لموضع (شريط الإشعار) أثناء
     * الإيقاف لا يحدّث الموضع المعروض/المحفوظ؛
     * وبحث لمؤشر عند انفصال يقفز لغير المعروض.
     * الكل يمرّ بـPlaybackManager كأزرار التطبيق،
     * والخطوة المعلنة للمتحكمات ±10 نفسها.
     */
    override fun seekBack() {
        externalSeekBySeconds(-10L)
    }

    override fun seekForward() {
        externalSeekBySeconds(10L)
    }

    override fun getSeekBackIncrement(): Long = 10_000L

    override fun getSeekForwardIncrement(): Long = 10_000L

    override fun seekTo(positionMs: Long) {
        externalSeekTo(positionMs)
    }

    override fun seekTo(
        mediaItemIndex: Int,
        positionMs: Long
    ) {
        if (!externalSeekToIndex(mediaItemIndex, positionMs)) {
            super.seekTo(mediaItemIndex, positionMs)
        }
    }

    /**
     * الجولة 32: تعديل عناصر الطابور من متحكم
     * خارجي (استبدال/إضافة/حذف/مسح/نقل) كان يصل
     * المشغّل الخام فينفصل عن طابور التطبيق
     * المعروض ومؤشره ومجلداته — الجاري المعروض
     * غير المسموع. الطابور ملك التطبيق (لا تصفح
     * خارجي مُنفَّذ أصلاً)، فتُتجاهل هذه الأوامر
     * هنا وتُسحب من الأوامر المتاحة في onConnect
     * فلا تُعلَن للمتحكمات أصلاً. التشغيل/الإيقاف/
     * القفز/البحث كما كانت حرفياً.
     */
    /**
     * إصلاح 2026-12-15 (أمر علي «ازرار تقليب»):
     * ExoPlayer لا يعلن أمري القفز للتالي/السابق
     * إلا بوجود مقطع تالٍ/سابق فعلي، فعند أول
     * الطابور أو آخره أو طابور المقطع الواحد
     * يختفي الزرّان من إشعار الوسائط وشاشة القفل
     * (لقطة علي: بحث ±10 وإيقاف فقط). قفز التطبيق
     * يلتفّ عند الطرفين (manualSkipTargetIndex)
     * فالزرّان صالحان دائماً ما دام طابور معروضاً؛
     * تُعلَن الأوامر الأربعة هنا دائماً فيبنيهما
     * مزوّد الإشعار وتتعرف عليهما سماعات
     * البلوتوث، ونقرتهما تمرّ بـexternalSkip إلى
     * PlaybackManager لا للمشغّل الخام.
     */
    override fun getAvailableCommands(): Player.Commands =
        super.getAvailableCommands().buildUpon()
            .remove(Player.COMMAND_SET_MEDIA_ITEM)
            .remove(Player.COMMAND_CHANGE_MEDIA_ITEMS)
            .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
            .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
            .add(Player.COMMAND_SEEK_TO_NEXT)
            .add(Player.COMMAND_SEEK_TO_PREVIOUS)
            .build()

    override fun setMediaItem(mediaItem: MediaItem) = Unit

    override fun setMediaItem(
        mediaItem: MediaItem,
        startPositionMs: Long
    ) = Unit

    override fun setMediaItem(
        mediaItem: MediaItem,
        resetPosition: Boolean
    ) = Unit

    override fun setMediaItems(
        mediaItems: MutableList<MediaItem>
    ) = Unit

    override fun setMediaItems(
        mediaItems: MutableList<MediaItem>,
        startIndex: Int,
        startPositionMs: Long
    ) = Unit

    override fun setMediaItems(
        mediaItems: MutableList<MediaItem>,
        resetPosition: Boolean
    ) = Unit

    override fun addMediaItem(mediaItem: MediaItem) = Unit

    override fun addMediaItem(
        index: Int,
        mediaItem: MediaItem
    ) = Unit

    override fun addMediaItems(
        mediaItems: MutableList<MediaItem>
    ) = Unit

    override fun addMediaItems(
        index: Int,
        mediaItems: MutableList<MediaItem>
    ) = Unit

    override fun removeMediaItem(index: Int) = Unit

    override fun removeMediaItems(
        fromIndex: Int,
        toIndex: Int
    ) = Unit

    override fun clearMediaItems() = Unit

    override fun moveMediaItem(
        currentIndex: Int,
        newIndex: Int
    ) = Unit

    override fun moveMediaItems(
        fromIndex: Int,
        toIndex: Int,
        newIndex: Int
    ) = Unit

    override fun replaceMediaItem(
        index: Int,
        mediaItem: MediaItem
    ) = Unit

    override fun replaceMediaItems(
        fromIndex: Int,
        toIndex: Int,
        mediaItems: MutableList<MediaItem>
    ) = Unit
}

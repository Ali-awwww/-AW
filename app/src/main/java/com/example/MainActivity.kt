package com.example

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.annotation.RequiresApi
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.media.AppTab
import com.example.media.BackgroundRestrictionManager
import com.example.media.DownloadStatus
import com.example.media.DownloadWorker
import com.example.media.MediaPlayerViewModel
import com.example.media.MediaType
import com.example.media.PlaybackManager
import com.example.media.PlaybackService
import com.example.media.shouldRequestNotificationPermission
import com.example.ui.components.BackgroundShieldDialog
import com.example.ui.components.GeometricBackground
import com.example.ui.components.UpdateCheckHost
import com.example.ui.screens.BottomMiniPlayer
import com.example.ui.screens.DownloaderScreen
import com.example.ui.screens.FullScreenAudioPlayer
import com.example.ui.screens.MusicScreen
import com.example.ui.screens.PlaylistsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.VideoPlayerScreen
import com.example.ui.screens.VideosScreen
import com.example.ui.theme.MyApplicationTheme

// البند 142: استمرار إغلاق لافتي البطارية والإشعارات عبر التشغيلات.
private const val PREFS_BANNERS = "aw_player_banners_prefs"
private const val KEY_RESTRICTION_BANNER_DISMISSED = "restriction_banner_dismissed"
private const val KEY_NOTIFICATION_BANNER_DISMISSED = "notification_banner_dismissed"
// v1.0.11 (N5/N7): آخر حالة جيدة مسجَّلة لكل لافتة — تُقارَن بالحالة
// الحالية عند الإقلاع والاستئناف، فيُعاد إظهار اللافتة فقط عند
// انتقال الحالة من جيدة إلى سيئة منذ آخر فحص.
private const val KEY_NOTIFICATION_BANNER_LAST_GRANTED = "notification_banner_last_granted"
private const val KEY_RESTRICTION_BANNER_LAST_PROTECTED = "restriction_banner_last_protected"
// v1.0.12 (187): هل طُلب إذن الإشعارات من قبل؟ يُحفَظ حتى
// لا يُطلَب مع كل مقطع جديد ما دام مرفوضاً.
private const val KEY_NOTIFICATION_PERMISSION_ASKED = "notification_permission_asked"

/** هل إذن الإشعارات ممنوح الآن؟ (قبل TIRAMISU لا إذن أصلاً فيُعَدّ ممنوحاً). */
private fun currentNotificationPermission(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    } else {
        true
    }

/**
 * v1.0.11 (N5/N7) — درز نقي قابل للاختبار: فحص إغلاق لافتة مقابل
 * تغيّر حالتها الأساسية منذ آخر فحص. يعيد الزوج
 * (الإغلاق بعد الفحص، آخر حالة جيدة مسجَّلة).
 *
 * القاعدة: الإغلاق يُلغى فقط عند انتقال من جيد إلى سيئ — أي أن
 * الحالة كانت جيدة عند آخر فحص (مُنح الإذن / فُعّلت الحماية)
 * وصارت سيئة الآن (سُحب الإذن من الإعدادات / أُلغيت الحماية).
 * فمن أغلق اللافتة بـ «لاحقاً» والحالة سيئة كما هي لا يراها مجدداً
 * عند كل تشغيل؛ ومن مُنح ثم سُحب منه يرى اللافتة من جديد لأن
 * الحادثة جديدة تستحق التنبيه. وآخر حالة تُحدَّث دائماً إلى الحالة
 * الحالية — وإلا أعاد الفحص التالي إلغاء الإغلاق نفسه فوراً بعد
 * أن يغلق المستخدم اللافتة من جديد.
 * اللافتة غير المغلقة أصلاً تبقى غير مغلقة، وتُحدَّث حالتها المسجَّلة فقط.
 *
 * v1.0.12 (F3): قيد الترقية — انتقالات حدثت قبل أول تشغيل
 * لـ v1.0.11 غير مرئية: آخر حالة تُهيَّأ بـ false عند غياب
 * المفتاح، فسحبٌ سبق الترقية لا يُعيد إظهار اللافتة مرة
 * واحدة؛ يبدأ التتبع من أول تشغيل لـ v1.0.11 فصاعداً.
 */
internal fun refreshBannerDismissal(
    dismissed: Boolean,
    wasGoodAtLastCheck: Boolean,
    isGoodNow: Boolean
): Pair<Boolean, Boolean> {
    val reset = dismissed && wasGoodAtLastCheck && !isGoodNow
    return (dismissed && !reset) to isGoodNow
}

class MainActivity : ComponentActivity() {

    private val viewModel: MediaPlayerViewModel by viewModels()
    private val isInPipModeState = mutableStateOf(false)
    private var latestPipRatio: Rational = Rational(16, 9)
    private var latestPipRect: Rect? = null

    companion object {
        private const val ACTION_PIP_CONTROL = "com.example.media.ACTION_PIP_CONTROL"
        private const val EXTRA_PIP_COMMAND = "extra_pip_command"
        private const val CMD_REWIND = "REWIND"
        private const val CMD_TOGGLE = "TOGGLE"
        private const val CMD_FORWARD = "FORWARD"
    }

    private val pipActionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != ACTION_PIP_CONTROL) return
            when (intent.getStringExtra(EXTRA_PIP_COMMAND)) {
                CMD_REWIND -> PlaybackManager.skipBackward(10)
                CMD_TOGGLE -> PlaybackManager.togglePlayPause()
                CMD_FORWARD -> PlaybackManager.skipForward(10)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        ContextCompat.registerReceiver(
            this,
            pipActionReceiver,
            IntentFilter(ACTION_PIP_CONTROL),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        handleNavigationIntent(intent)

        setContent {
            MyApplicationTheme {
                MainAppContent(
                    viewModel = viewModel,
                    isInPipMode = isInPipModeState.value,
                    onEnterPip = { enterPipIfSupported() },
                    onUpdatePipParams = { ratio, rect ->
                        if (ratio != null) latestPipRatio = ratio
                        if (rect != null) latestPipRect = rect
                        syncPipParams()
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNavigationIntent(intent)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT in Build.VERSION_CODES.O until Build.VERSION_CODES.S) {
            if (viewModel.selectedVideo.value != null && PlaybackManager.isPlaying.value) {
                enterPipIfSupported()
            }
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipModeState.value = isInPictureInPictureMode
    }

    fun syncPipParams() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return
        val shouldAutoEnter = viewModel.selectedVideo.value != null && PlaybackManager.isPlaying.value
        runCatching {
            setPictureInPictureParams(
                buildPipParams(
                    isPlaying = PlaybackManager.isPlaying.value,
                    autoEnter = shouldAutoEnter
                )
            )
        }
    }

    private fun enterPipIfSupported() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return
        runCatching {
            enterPictureInPictureMode(
                buildPipParams(
                    isPlaying = PlaybackManager.isPlaying.value,
                    autoEnter = true
                )
            )
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun buildPipParams(isPlaying: Boolean, autoEnter: Boolean): PictureInPictureParams {
        val rewindIntent = PendingIntent.getBroadcast(
            this,
            101,
            Intent(ACTION_PIP_CONTROL).setPackage(packageName).putExtra(EXTRA_PIP_COMMAND, CMD_REWIND),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val toggleIntent = PendingIntent.getBroadcast(
            this,
            102,
            Intent(ACTION_PIP_CONTROL).setPackage(packageName).putExtra(EXTRA_PIP_COMMAND, CMD_TOGGLE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val forwardIntent = PendingIntent.getBroadcast(
            this,
            103,
            Intent(ACTION_PIP_CONTROL).setPackage(packageName).putExtra(EXTRA_PIP_COMMAND, CMD_FORWARD),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val actions = listOf(
            RemoteAction(
                Icon.createWithResource(this, R.drawable.ic_rewind_10),
                "ترجيع 10 ث",
                "ترجيع 10 ثوانٍ",
                rewindIntent
            ),
            RemoteAction(
                Icon.createWithResource(
                    this,
                    if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
                ),
                if (isPlaying) "إيقاف" else "تشغيل",
                if (isPlaying) "إيقاف مؤقت" else "تشغيل",
                toggleIntent
            ),
            RemoteAction(
                Icon.createWithResource(this, R.drawable.ic_forward_10),
                "تقديم 10 ث",
                "تقديم 10 ثوانٍ",
                forwardIntent
            )
        )

        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(latestPipRatio)
            .setActions(actions)

        latestPipRect?.let { rect ->
            if (!rect.isEmpty) {
                builder.setSourceRectHint(rect)
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(autoEnter)
        }
        return builder.build()
    }

    private fun handleNavigationIntent(intent: Intent?) {
        if (intent == null) return
        // v1.0.24 (خطة §8 خطوة 7) — مشاركة رابط إلى التطبيق
        // (`ACTION_SEND` من فيسبوك/إنستغرام/تيك توك/المتصفح،
        // كما في SnapTube): يُستخرَج أول رابط http(s) من
        // النص المشارَك، ويُفتَح تبويب التنزيلات ويُلصَق
        // الرابط ويُفحَص تلقائياً. نص بلا رابط يُتجاهَل
        // بصمت. `singleTop` + `onNewIntent` يغطيان
        // المشاركة والتطبيق مفتوح أيضاً.
        if (intent.action == Intent.ACTION_SEND &&
            intent.type?.startsWith("text/") == true
        ) {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
            val sharedUrl = sharedText?.let { com.example.media.extractFirstHttpUrl(it) }
            if (sharedUrl != null) {
                viewModel.setTab(AppTab.DOWNLOADER)
                viewModel.setDownloadUrl(sharedUrl)
            }
            intent.action = null
            intent.removeExtra(Intent.EXTRA_TEXT)
        }
        if (intent.getBooleanExtra(DownloadWorker.EXTRA_OPEN_DOWNLOADS, false)) {
            // v1.0.12 (180): إشعار اكتمال التحميل كان يعد
            // بالتشغيل («اضغط للتشغيل») ثم يفتح تبويب التنزيلات
            // فقط — KEY_SAVED_URI كان يُمرَّر ولا يُقرأ أبداً.
            // الآن يُقرأ الرابط ويُشغَّل الملف مباشرة؛ فإن لم
            // يُوجَد الملف (حُذف مثلاً) عاد السلوك القديم:
            // تبويب التنزيلات.
            val savedUri = intent.getStringExtra(DownloadWorker.KEY_SAVED_URI)
            val played = viewModel.playDownloadBySavedUri(savedUri)
            if (!played) {
                viewModel.setTab(AppTab.DOWNLOADER)
            }
            intent.removeExtra(DownloadWorker.EXTRA_OPEN_DOWNLOADS)
            intent.removeExtra(DownloadWorker.KEY_SAVED_URI)
        }
        if (intent.getBooleanExtra(PlaybackService.EXTRA_OPEN_AUDIO_PLAYER, false)) {
            val current = PlaybackManager.currentMediaItem.value
            if (current != null && current.mediaType == MediaType.AUDIO) {
                viewModel.expandAudioPlayer(true)
            } else if (current != null && current.mediaType == MediaType.VIDEO) {
                viewModel.playVideo(current)
            }
            intent.removeExtra(PlaybackService.EXTRA_OPEN_AUDIO_PLAYER)
        }
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(pipActionReceiver) }
        super.onDestroy()
        if (isFinishing && !PlaybackManager.hasActivePlayback()) {
            PlaybackManager.release()
        }
    }
}

@Composable
fun MainAppContent(
    viewModel: MediaPlayerViewModel,
    isInPipMode: Boolean = false,
    onEnterPip: () -> Unit = {},
    onUpdatePipParams: (Rational?, Rect?) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val lifecycleOwner = LocalLifecycleOwner.current

    val currentTab by viewModel.currentTab.collectAsState()
    val selectedVideo by viewModel.selectedVideo.collectAsState()
    val isAudioPlayerExpanded by viewModel.isAudioPlayerExpanded.collectAsState()
    val activeDownloads by viewModel.activeDownloads.collectAsState()
    val currentItem by PlaybackManager.currentMediaItem.collectAsState()
    val isPlaying by PlaybackManager.isPlaying.collectAsState()

    var showBackgroundShieldDialog by remember { mutableStateOf(false) }
    var isBatteryProtected by remember {
        mutableStateOf(BackgroundRestrictionManager.getProtectionState(context).isBatteryOptimizationIgnored)
    }
    // البند 142: الإغلاق يُقرأ من SharedPreferences عند الإقلاع
    // ويُكتب عند كل إغلاق، فلا تعود اللافتتان عند كل تشغيل.
    // v1.0.11 (N5/N7): وتُسجَّل معه آخر حالة جيدة لكل لافتة، فيُعاد
    // إظهارها فقط عند انتقال الحالة من جيدة إلى سيئة منذ آخر فحص
    // (انظر refreshBannerDismissal) — لا عند كل تشغيل، ولا أبداً.
    val bannerPrefs = remember {
        context.getSharedPreferences(PREFS_BANNERS, Context.MODE_PRIVATE)
    }
    var restrictionBannerDismissed by remember {
        mutableStateOf(bannerPrefs.getBoolean(KEY_RESTRICTION_BANNER_DISMISSED, false))
    }
    var restrictionBannerLastProtected by remember {
        mutableStateOf(bannerPrefs.getBoolean(KEY_RESTRICTION_BANNER_LAST_PROTECTED, false))
    }

    var hasNotificationPermission by remember {
        mutableStateOf(currentNotificationPermission(context))
    }
    var notificationBannerDismissed by remember {
        mutableStateOf(bannerPrefs.getBoolean(KEY_NOTIFICATION_BANNER_DISMISSED, false))
    }
    var notificationBannerLastGranted by remember {
        mutableStateOf(bannerPrefs.getBoolean(KEY_NOTIFICATION_BANNER_LAST_GRANTED, false))
    }

    // v1.0.12 (187): طُلب إذن الإشعارات مرة واحدة على الأقل؟
    // يُقرأ من SharedPreferences عند الإقلاع ويُكتب عند أول
    // طلب، فيبقى الطلب واحداً عبر التشغيلات لا عند كل مقطع.
    var notificationPermissionAsked by remember {
        mutableStateOf(bannerPrefs.getBoolean(KEY_NOTIFICATION_PERMISSION_ASKED, false))
    }

    fun markNotificationPermissionAsked() {
        if (!notificationPermissionAsked) {
            notificationPermissionAsked = true
            bannerPrefs.edit().putBoolean(KEY_NOTIFICATION_PERMISSION_ASKED, true).apply()
        }
    }

    // البند 142: مساعدات صغيرة تكتب الإغلاق (أو إعادة إظهاره) في
    // الحالة وفي SharedPreferences معاً، حتى لا ينسى موقع منهما.
    fun dismissRestrictionBanner() {
        restrictionBannerDismissed = true
        bannerPrefs.edit().putBoolean(KEY_RESTRICTION_BANNER_DISMISSED, true).apply()
    }

    fun dismissNotificationBanner() {
        notificationBannerDismissed = true
        bannerPrefs.edit().putBoolean(KEY_NOTIFICATION_BANNER_DISMISSED, true).apply()
    }

    fun resetNotificationBanner() {
        notificationBannerDismissed = false
        bannerPrefs.edit().putBoolean(KEY_NOTIFICATION_BANNER_DISMISSED, false).apply()
    }

    // v1.0.11 (N5/N7): يعيد فحص اللافتتين مقابل آخر حالة مسجَّلة
    // ويكتب أي تغيير في الحالة وفي SharedPreferences معاً. يُستدعى
    // عند الإقلاع وعند كل استئناف، وبعد أي إعادة حساب للحالة.
    fun refreshBannerDismissals() {
        val (newNotifDismissed, newNotifLastGranted) = refreshBannerDismissal(
            dismissed = notificationBannerDismissed,
            wasGoodAtLastCheck = notificationBannerLastGranted,
            isGoodNow = hasNotificationPermission
        )
        if (newNotifDismissed != notificationBannerDismissed ||
            newNotifLastGranted != notificationBannerLastGranted
        ) {
            notificationBannerDismissed = newNotifDismissed
            notificationBannerLastGranted = newNotifLastGranted
            bannerPrefs.edit()
                .putBoolean(KEY_NOTIFICATION_BANNER_DISMISSED, newNotifDismissed)
                .putBoolean(KEY_NOTIFICATION_BANNER_LAST_GRANTED, newNotifLastGranted)
                .apply()
        }
        val (newRestrictionDismissed, newRestrictionLastProtected) = refreshBannerDismissal(
            dismissed = restrictionBannerDismissed,
            wasGoodAtLastCheck = restrictionBannerLastProtected,
            isGoodNow = isBatteryProtected
        )
        if (newRestrictionDismissed != restrictionBannerDismissed ||
            newRestrictionLastProtected != restrictionBannerLastProtected
        ) {
            restrictionBannerDismissed = newRestrictionDismissed
            restrictionBannerLastProtected = newRestrictionLastProtected
            bannerPrefs.edit()
                .putBoolean(KEY_RESTRICTION_BANNER_DISMISSED, newRestrictionDismissed)
                .putBoolean(KEY_RESTRICTION_BANNER_LAST_PROTECTED, newRestrictionLastProtected)
                .apply()
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                // v1.0.11 (N7): يُعاد حساب الحالتين عند كل استئناف —
                // فمن سحب إذن الإشعارات (أو ألغى حماية البطارية) من
                // إعدادات النظام يرى اللافتة من جديد إن كان قد مُنح
                // قبل السحب، لا عند الإقلاع فقط.
                isBatteryProtected =
                    BackgroundRestrictionManager.getProtectionState(context).isBatteryOptimizationIgnored
                hasNotificationPermission = currentNotificationPermission(context)
                refreshBannerDismissals()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // v1.0.11 (N7): فحص الإقلاع — من سحب الإذن/الحماية من إعدادات
    // النظام أثناء غياب التطبيق يُعاد إظهار لافتته عند هذا التشغيل.
    LaunchedEffect(Unit) {
        refreshBannerDismissals()
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPermission = granted
        // v1.0.11 (N7): تُسجَّل نتيجة الطلب كآخر حالة — فمن مُنح
        // هنا ثم سحب الإذن من الإعدادات لاحقاً يُعاد إظهار لافتته.
        notificationBannerLastGranted = granted
        bannerPrefs.edit().putBoolean(KEY_NOTIFICATION_BANNER_LAST_GRANTED, granted).apply()
        if (!granted) {
            resetNotificationBanner()
        }
    }

    val requestNotificationsIfNeeded = remember(hasNotificationPermission) {
        {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission) {
                // طلب صريح من المستخدم (زر في حوار الحماية) —
                // لا يمرّ ببوابة «مرة واحدة» التلقائية، لكنه
                // يُسجَّل طلباً حتى لا يعود المسار التلقائي
                // يطلبه لاحقاً.
                markNotificationPermissionAsked()
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    // v1.0.12 (187): كان هذا الأثر يطلب الإذن مع كل مقطع
    // جديد ما دام مرفوضاً — إلحاح عند كل أغنية. الآن يُطلب
    // مرة واحدة فقط (تُسجَّل قبل الإطلاق)، والرفض يُحترَم
    // حتى يطلبه المستخدم بنفسه من حوار الحماية أو اللافتة.
    LaunchedEffect(currentItem) {
        if (shouldRequestNotificationPermission(
                alreadyAsked = notificationPermissionAsked,
                hasPermission = hasNotificationPermission,
                isTiramisuOrLater = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
                hasCurrentItem = currentItem != null
            )
        ) {
            markNotificationPermissionAsked()
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    LaunchedEffect(isPlaying, selectedVideo, isInPipMode) {
        onUpdatePipParams(null, null)
    }

    val hasActiveBackgroundWork = isPlaying || activeDownloads.any {
        it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED
    }
    BackHandler(enabled = selectedVideo == null && !isAudioPlayerExpanded && hasActiveBackgroundWork) {
        activity?.moveTaskToBack(true)
    }

    if (showBackgroundShieldDialog) {
        BackgroundShieldDialog(
            onRequestNotificationPermission = requestNotificationsIfNeeded,
            onDismiss = {
                showBackgroundShieldDialog = false
                isBatteryProtected =
                    BackgroundRestrictionManager.getProtectionState(context).isBatteryOptimizationIgnored
                // v1.0.11 (N5): تُسجَّل الحالة الجديدة هنا أيضاً،
                // فيُعاد إظهار لافتة البطارية إن أُلغيت الحماية لاحقاً.
                refreshBannerDismissals()
            }
        )
    }

    if (selectedVideo != null) {
        VideoPlayerScreen(
            video = selectedVideo!!,
            onClose = { viewModel.closeVideoPlayer() },
            isInPipMode = isInPipMode,
            onEnterPip = onEnterPip,
            onPlayInBackgroundAudio = { viewModel.moveVideoToBackgroundAudio() },
            onUpdatePipParams = onUpdatePipParams,
            onAttachSubtitle = { uri, fileName ->
                selectedVideo?.id?.let { videoId ->
                    viewModel.updateVideoSubtitleUri(videoId, uri, fileName)
                }
            }
        )
    } else {
        GeometricBackground(modifier = Modifier.fillMaxSize()) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val useNavigationRail = maxWidth >= 600.dp

                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    containerColor = Color.Transparent,
                    contentWindowInsets = WindowInsets.statusBars,
                    bottomBar = {
                        if (!useNavigationRail) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .windowInsetsPadding(WindowInsets.navigationBars)
                            ) {
                                if (currentItem != null) {
                                    BottomMiniPlayer(viewModel = viewModel)
                                }

                                NavigationBar(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                    tonalElevation = 3.dp,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("main_bottom_nav")
                                ) {
                                    NavigationBarItem(
                                        selected = currentTab == AppTab.VIDEOS,
                                        onClick = { viewModel.setTab(AppTab.VIDEOS) },
                                        icon = { Icon(Icons.Default.VideoLibrary, contentDescription = "الفيديوهات") },
                                        label = {
                                            Text(
                                                text = "الفيديوهات",
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, lineHeight = 13.sp, letterSpacing = 0.sp),
                                                maxLines = 1,
                                                softWrap = false,
                                                fontWeight = if (currentTab == AppTab.VIDEOS) FontWeight.Bold else FontWeight.Medium
                                            )
                                        },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                            selectedTextColor = MaterialTheme.colorScheme.primary,
                                            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                        ),
                                        modifier = Modifier.testTag("nav_videos_tab")
                                    )

                                    NavigationBarItem(
                                        selected = currentTab == AppTab.MUSIC,
                                        onClick = { viewModel.setTab(AppTab.MUSIC) },
                                        icon = { Icon(Icons.Default.MusicNote, contentDescription = "الموسيقى") },
                                        label = {
                                            Text(
                                                text = "موسيقى",
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, lineHeight = 13.sp, letterSpacing = 0.sp),
                                                maxLines = 1,
                                                softWrap = false,
                                                fontWeight = if (currentTab == AppTab.MUSIC) FontWeight.Bold else FontWeight.Medium
                                            )
                                        },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                            selectedTextColor = MaterialTheme.colorScheme.secondary,
                                            indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                        ),
                                        modifier = Modifier.testTag("nav_music_tab")
                                    )

                                    NavigationBarItem(
                                        selected = currentTab == AppTab.PLAYLISTS,
                                        onClick = { viewModel.setTab(AppTab.PLAYLISTS) },
                                        icon = { Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = "القوائم") },
                                        label = {
                                            Text(
                                                text = "القوائم",
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, lineHeight = 13.sp, letterSpacing = 0.sp),
                                                maxLines = 1,
                                                softWrap = false,
                                                fontWeight = if (currentTab == AppTab.PLAYLISTS) FontWeight.Bold else FontWeight.Medium
                                            )
                                        },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                            selectedTextColor = MaterialTheme.colorScheme.tertiary,
                                            indicatorColor = MaterialTheme.colorScheme.tertiaryContainer,
                                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                        ),
                                        modifier = Modifier.testTag("nav_playlists_tab")
                                    )

                                    NavigationBarItem(
                                        selected = currentTab == AppTab.DOWNLOADER,
                                        onClick = { viewModel.setTab(AppTab.DOWNLOADER) },
                                        icon = { Icon(Icons.Default.CloudDownload, contentDescription = "التحميل") },
                                        label = {
                                            Text(
                                                text = "التحميل",
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, lineHeight = 13.sp, letterSpacing = 0.sp),
                                                maxLines = 1,
                                                softWrap = false,
                                                fontWeight = if (currentTab == AppTab.DOWNLOADER) FontWeight.Bold else FontWeight.Medium
                                            )
                                        },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                            selectedTextColor = MaterialTheme.colorScheme.primary,
                                            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                        ),
                                        modifier = Modifier.testTag("nav_downloader_tab")
                                    )
                                    NavigationBarItem(
                                        selected = currentTab == AppTab.SETTINGS,
                                        onClick = { viewModel.setTab(AppTab.SETTINGS) },
                                        icon = { Icon(Icons.Default.Settings, contentDescription = "الإعدادات") },
                                        label = {
                                            Text(
                                                text = "الإعدادات",
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, lineHeight = 13.sp, letterSpacing = 0.sp),
                                                maxLines = 1,
                                                softWrap = false,
                                                fontWeight = if (currentTab == AppTab.SETTINGS) FontWeight.Bold else FontWeight.Medium
                                            )
                                        },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                            selectedTextColor = MaterialTheme.colorScheme.primary,
                                            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                        ),
                                        modifier = Modifier.testTag("nav_settings_tab")
                                    )
                                    NavigationBarItem(selected = false, onClick = { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://apps-showcase.pages.dev")).apply { addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK) }) }, icon = { Icon(Icons.Default.Apps, contentDescription = "تطبيقاتنا") }, label = { Text("تطبيقاتنا", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, lineHeight = 13.sp, letterSpacing = 0.sp), maxLines = 1, softWrap = false) }, modifier = Modifier.testTag("nav_our_apps_tab"))
                                }
                            }
                        }
                    }
                ) { innerPadding ->
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        if (useNavigationRail) {
                            NavigationRail(
                                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .windowInsetsPadding(WindowInsets.navigationBars)
                                    .testTag("main_navigation_rail")
                            ) {
                                Spacer(modifier = Modifier.weight(0.2f))

                                NavigationRailItem(
                                    selected = currentTab == AppTab.VIDEOS,
                                    onClick = { viewModel.setTab(AppTab.VIDEOS) },
                                    icon = { Icon(Icons.Default.VideoLibrary, contentDescription = "الفيديوهات") },
                                    label = { Text("الفيديوهات", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, lineHeight = 13.sp, letterSpacing = 0.sp), maxLines = 1, softWrap = false) },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    modifier = Modifier.testTag("nav_videos_tab")
                                )

                                NavigationRailItem(
                                    selected = currentTab == AppTab.MUSIC,
                                    onClick = { viewModel.setTab(AppTab.MUSIC) },
                                    icon = { Icon(Icons.Default.MusicNote, contentDescription = "الموسيقى") },
                                    label = { Text("موسيقى", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, lineHeight = 13.sp, letterSpacing = 0.sp), maxLines = 1, softWrap = false) },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                        selectedTextColor = MaterialTheme.colorScheme.secondary,
                                        indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    modifier = Modifier.testTag("nav_music_tab")
                                )

                                NavigationRailItem(
                                    selected = currentTab == AppTab.PLAYLISTS,
                                    onClick = { viewModel.setTab(AppTab.PLAYLISTS) },
                                    icon = { Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = "القوائم") },
                                    label = { Text("القوائم", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, lineHeight = 13.sp, letterSpacing = 0.sp), maxLines = 1, softWrap = false) },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                        selectedTextColor = MaterialTheme.colorScheme.tertiary,
                                        indicatorColor = MaterialTheme.colorScheme.tertiaryContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    modifier = Modifier.testTag("nav_playlists_tab")
                                )

                                NavigationRailItem(
                                    selected = currentTab == AppTab.DOWNLOADER,
                                    onClick = { viewModel.setTab(AppTab.DOWNLOADER) },
                                    icon = { Icon(Icons.Default.CloudDownload, contentDescription = "التحميل") },
                                    label = { Text("التحميل", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, lineHeight = 13.sp, letterSpacing = 0.sp), maxLines = 1, softWrap = false) },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    modifier = Modifier.testTag("nav_downloader_tab")
                                )
                                NavigationRailItem(
                                    selected = currentTab == AppTab.SETTINGS,
                                    onClick = { viewModel.setTab(AppTab.SETTINGS) },
                                    icon = { Icon(Icons.Default.Settings, contentDescription = "الإعدادات") },
                                    label = { Text("الإعدادات", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, lineHeight = 13.sp, letterSpacing = 0.sp), maxLines = 1, softWrap = false) },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    modifier = Modifier.testTag("nav_settings_tab")
                                )
                                NavigationRailItem(selected = false, onClick = { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://apps-showcase.pages.dev")).apply { addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK) }) }, icon = { Icon(Icons.Default.Apps, contentDescription = "تطبيقاتنا") }, label = { Text("تطبيقاتنا", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, lineHeight = 13.sp, letterSpacing = 0.sp), maxLines = 1, softWrap = false) }, modifier = Modifier.testTag("nav_our_apps_rail_tab"))

                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }

                        val showNotifBanner = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            !hasNotificationPermission &&
                            !notificationBannerDismissed
                        val showBatteryBanner = !isBatteryProtected && !restrictionBannerDismissed

                        val topNoticeBanner: (@Composable () -> Unit)? = when {
                            showBatteryBanner -> {
                                {
                                    Surface(
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        shape = RoundedCornerShape(16.dp),
                                        tonalElevation = 2.dp,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 4.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Row(
                                                modifier = Modifier.weight(1f),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Shield,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.tertiary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text(
                                                    text = "فعّل حماية البطارية لاستمرار الخلفية",
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    style = MaterialTheme.typography.bodySmall
                                                )
                                            }
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                TextButton(onClick = { showBackgroundShieldDialog = true }) {
                                                    Text("ضبط", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                                }
                                                TextButton(onClick = { dismissRestrictionBanner() }) {
                                                    Text("لاحقاً", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            showNotifBanner -> {
                                {
                                    Surface(
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        shape = RoundedCornerShape(16.dp),
                                        tonalElevation = 2.dp,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 4.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Row(
                                                modifier = Modifier.weight(1f),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.NotificationsActive,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text(
                                                    text = "فعّل الإشعارات لعرض تحكم المشغّل",
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    style = MaterialTheme.typography.bodySmall
                                                )
                                            }
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                TextButton(onClick = { requestNotificationsIfNeeded() }) {
                                                    Text("تفعيل", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                                }
                                                TextButton(onClick = { dismissNotificationBanner() }) {
                                                    Text("لاحقاً", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            else -> null
                        }

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .widthIn(max = 920.dp)
                            ) {
                                when (currentTab) {
                                    AppTab.VIDEOS -> VideosScreen(
                                        viewModel = viewModel,
                                        isBatteryProtected = isBatteryProtected,
                                        onOpenBackgroundShield = { showBackgroundShieldDialog = true },
                                        headerNotice = topNoticeBanner
                                    )
                                    AppTab.MUSIC -> MusicScreen(
                                        viewModel = viewModel,
                                        isBatteryProtected = isBatteryProtected,
                                        onOpenBackgroundShield = { showBackgroundShieldDialog = true },
                                        headerNotice = topNoticeBanner
                                    )
                                    AppTab.PLAYLISTS -> PlaylistsScreen(
                                        viewModel = viewModel,
                                        headerNotice = topNoticeBanner
                                    )
                                    AppTab.DOWNLOADER -> DownloaderScreen(
                                        viewModel = viewModel,
                                        onRequestNotificationPermission = requestNotificationsIfNeeded,
                                        isBatteryProtected = isBatteryProtected,
                                        onOpenBackgroundShield = { showBackgroundShieldDialog = true },
                                        headerNotice = topNoticeBanner
                                    )
                                    AppTab.SETTINGS -> SettingsScreen(viewModel = viewModel, headerNotice = topNoticeBanner)
                                }
                            }

                            UpdateCheckHost()
                            if (useNavigationRail && currentItem != null) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .widthIn(max = 920.dp)
                                        .windowInsetsPadding(WindowInsets.navigationBars)
                                        .padding(bottom = 8.dp)
                                ) {
                                    BottomMiniPlayer(viewModel = viewModel)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (isAudioPlayerExpanded && !isInPipMode) {
        BackHandler {
            viewModel.expandAudioPlayer(false)
        }
        FullScreenAudioPlayer(
            viewModel = viewModel,
            onDismiss = { viewModel.expandAudioPlayer(false) }
        )
    }
}

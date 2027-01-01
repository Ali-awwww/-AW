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
import android.provider.Settings
import android.util.Rational
import android.widget.Toast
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.NotificationsActive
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalConfiguration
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
import com.example.media.EXTRA_SHORTCUT_TAB
import com.example.media.MediaPlayerViewModel
import com.example.media.MediaType
import com.example.media.PlaybackManager
import com.example.media.PlaybackService
import com.example.media.SmartSortViewModel
import com.example.media.configureAppCheck
import com.example.media.mediaStoreAccess
import com.example.media.mediaStorePermissionsForSdk
import com.example.media.shortcutTabFor
import com.example.media.shouldCloseVideoScreen
import com.example.media.shouldRequestNotificationPermission
import com.example.media.videoScreenItem
import com.example.ui.components.BackgroundShieldDialog
import com.example.ui.components.GeometricBackground
import com.example.ui.components.ImeWindowTracker
import com.example.ui.components.RedownloadFormatHost
import com.example.ui.components.adaptiveImeBottomPadding
import com.example.ui.components.UpdateCheckHost
import com.example.ui.screens.BottomMiniPlayer
import com.example.ui.screens.DownloaderScreen
import com.example.ui.screens.FullScreenAudioPlayer
import com.example.ui.screens.MusicScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SmartSortScreen
import com.example.ui.screens.VideoPlayerScreen
import com.example.ui.screens.VideosScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.theme.glassSurface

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
private const val KEY_STARTUP_PERMISSIONS_ASKED = "startup_permissions_asked_v1"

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

/** فعل زر «تفعيل الإشعارات» — درز نقي (تدقيق P1). */
internal enum class NotificationEnableAction {
    REQUEST_PERMISSION,
    OPEN_APP_NOTIFICATION_SETTINGS,
    NONE
}

/**
 * زر التفعيل كان ميتاً عند الرفض النهائي («لا تسأل
 * مجدداً» يعيد الرفض فوراً بلا حوار) وقبل Android 13
 * (لا إذن يُطلب والإشعارات معطلة من الإعدادات). الآن:
 * طلب إذن حين يمكن أن يظهر الحوار فعلاً، وإلا صفحة
 * إعدادات إشعارات التطبيق حيث التفعيل ممكن دائماً.
 */
internal fun notificationEnableAction(
    isTiramisuOrLater: Boolean,
    hasPermission: Boolean,
    notificationsEnabled: Boolean,
    askedBefore: Boolean,
    shouldShowRationale: Boolean
): NotificationEnableAction = when {
    notificationsEnabled && hasPermission ->
        NotificationEnableAction.NONE
    isTiramisuOrLater && !hasPermission &&
        (!askedBefore || shouldShowRationale) ->
        NotificationEnableAction.REQUEST_PERMISSION
    else -> NotificationEnableAction.OPEN_APP_NOTIFICATION_SETTINGS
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
    private val smartSortViewModel: SmartSortViewModel by viewModels()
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
        // Configure Firebase App Check with launch intent before any UI or Firebase operations.
        configureAppCheck(this, intent)
        enableEdgeToEdge()
        ContextCompat.registerReceiver(
            this,
            pipActionReceiver,
            IntentFilter(ACTION_PIP_CONTROL),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        handleNavigationIntent(intent)
        // فرز ليلي مفعَّل صراحة: إعادة تأكيد جدولته
        // (شحن + واي فاي فقط)؛ مغلقاً لا شيء يُجدول.
        runCatching {
            com.example.media.NightSortScheduler.ensureScheduled(this)
        }

        setContent {
            MyApplicationTheme {
                MainAppContent(
                    viewModel = viewModel,
                    smartSortViewModel = smartSortViewModel,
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

    // دفعة 5 (كشف الروابط عند الدخول): آخر نص حافظة
    // عُرض على الكشف في هذه الجلسة — نفس النص لا يُعاد
    // فحصه عند كل تغيّر تركيز (حوار إذن مثلاً).
    private var lastClipboardTextOffered: String? = null

    override fun onResume() {
        super.onResume()
        checkClipboardForDetectedLink()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // أندرويد 10+ لا يسلّم الحافظة إلا لتطبيق في
        // الواجهة ومركَّز النافذة — التركيز هو اللحظة
        // المضمونة، والاستئناف وحده قد يسبقها على بعض
        // الأجهزة فيعيد null.
        if (hasFocus) checkClipboardForDetectedLink()
    }

    /**
     * قراءة الحافظة في الواجهة فقط عند دخول التطبيق/
     * عودته إليها — لا قراءة خلفية ولا دورية أبداً،
     * ولا يغادر محتواها الجهاز قبل ضغط «تحميل» في
     * البطاقة (الكشف محلي خالص، انظر LinkDetect).
     */
    private fun checkClipboardForDetectedLink() {
        if (isFinishing) return
        // الإعداد موقوف: الحافظة لا تُقرأ أصلاً.
        if (!viewModel.linkAutoDetectEnabled.value) return
        val clipboard = getSystemService(
            Context.CLIPBOARD_SERVICE
        ) as? android.content.ClipboardManager ?: return
        val text = try {
            clipboard.primaryClip?.getItemAt(0)
                ?.coerceToText(this)?.toString()
        } catch (_: Exception) {
            null
        } ?: return
        if (text == lastClipboardTextOffered) return
        // بطاقة معروضة أصلاً: لا يُحسَب النص مفحوصاً،
        // فيُعاد عرضه بعد إغلاقها عند عودة التركيز.
        if (viewModel.offerClipboardTextForLinkDetect(text)) {
            lastClipboardTextOffered = text
        }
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
        // البند 3022 (أمني): ضغط إشعار اكتمال التحديث
        // يفتح التطبيق بإصدار ومسار ملف — المعالج ينادي
        // installFromNotification فيعيد verifyApk وفحص
        // canInstall لحظة الضغط (كان الإشعار يفتح
        // المثبّت مباشرة فملف مبدَّل يصله بلا تحقق).
        // الإضافتان تُزالان حتى لا يعيد تدوير الشاشة
        // فتح المثبّت.
        val installVersion = intent.getStringExtra(
            com.example.util.UpdateDownloader.EXTRA_INSTALL_VERSION
        )
        val installFile = intent.getStringExtra(
            com.example.util.UpdateDownloader.EXTRA_INSTALL_FILE
        )
        if (installVersion != null || installFile != null) {
            intent.removeExtra(
                com.example.util.UpdateDownloader.EXTRA_INSTALL_VERSION
            )
            intent.removeExtra(
                com.example.util.UpdateDownloader.EXTRA_INSTALL_FILE
            )
            com.example.util.UpdateDownloader.installFromNotification(
                this, installFile, installVersion
            )
        }
        // الجولة 21 (حزمة E): اختصار شاشة رئيسية أو
        // ويدجت — يفتح تبويب المهمة مباشرة (تحميل/
        // استماع/تشغيل). قيمة مجهولة تُتجاهَل، والمفتاح
        // يُزال حتى لا يعيد تدوير الشاشة فتح التبويب.
        shortcutTabFor(
            intent.getStringExtra(EXTRA_SHORTCUT_TAB)
        )?.let { tab -> viewModel.setTab(tab) }
        intent.removeExtra(EXTRA_SHORTCUT_TAB)
        // دفعة 5 (طلب علي: يعرف التطبيق روابط الفيديو/
        // الصوت بمجرد الدخول له) — مشاركة رابط إلى
        // التطبيق (`ACTION_SEND` من فيسبوك/إنستغرام/
        // تيك توك/المتصفح): الرابط المدعوم يظهر ببطاقة
        // تحميل/تجاهل، بلا لصق وفحص شبكي صامت كما كان
        // (v1.0.24). العنوان من موضوع المشاركة المحلي
        // فقط. غير المدعوم/بلا رابط: صمت تام.
        // `singleTop` + `onNewIntent` يغطيان المشاركة
        // والتطبيق مفتوح أيضاً.
        if (intent.action == Intent.ACTION_SEND ||
            intent.action == Intent.ACTION_PROCESS_TEXT
        ) {
            // بعض التطبيقات (Threads) تضع الرابط في
            // الموضوع أو ClipData لا EXTRA_TEXT، أو بنوع
            // غير text/plain — تُقرأ كل المواضع فلا صمت.
            val clipText = intent.clipData?.takeIf { it.itemCount > 0 }
                ?.getItemAt(0)?.coerceToText(this)?.toString()
            viewModel.offerSharedTextForLinkDetect(
                text = intent.getStringExtra(Intent.EXTRA_TEXT)
                    ?: intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
                    ?: intent.getStringExtra(Intent.EXTRA_PROCESS_TEXT)
                    ?: clipText,
                subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)
            )
            intent.action = null
            intent.removeExtra(Intent.EXTRA_TEXT)
            intent.removeExtra(Intent.EXTRA_SUBJECT)
            intent.removeExtra(Intent.EXTRA_PROCESS_TEXT)
        }
        // دفعة 5: زر «إعادة المحاولة» في إشعار فشل
        // تحميل — تبويب التنزيلات وإعادة بمسار
        // الاستئناف الكامل (إعادة استخراج عند الحاجة).
        // المفتاح يُزال حتى لا يعيد تدوير الشاشة المحاولة.
        val retryDownloadId = intent.getStringExtra(
            DownloadWorker.EXTRA_RETRY_DOWNLOAD_ID
        )
        if (!retryDownloadId.isNullOrBlank()) {
            intent.removeExtra(
                DownloadWorker.EXTRA_RETRY_DOWNLOAD_ID
            )
            viewModel.setTab(AppTab.DOWNLOADER)
            viewModel.retryDownloadFromNotification(retryDownloadId)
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
    smartSortViewModel: SmartSortViewModel,
    isInPipMode: Boolean = false,
    onEnterPip: () -> Unit = {},
    onUpdatePipParams: (Rational?, Rect?) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val lifecycleOwner = LocalLifecycleOwner.current

    val currentTab by viewModel.currentTab.collectAsState()
    // آخر مهمة قبل الإعدادات — زر رجوع الإعدادات يعود إليها.
    var lastTaskTab by remember { mutableStateOf(AppTab.VIDEOS) }
    LaunchedEffect(currentTab) {
        if (currentTab != AppTab.SETTINGS) {
            lastTaskTab = currentTab
        }
    }
    val selectedVideo by viewModel.selectedVideo.collectAsState()
    // دفعة 5: بطاقة رابط فيديو/صوت مكتشَف عند الدخول.
    val detectedLinkCard by viewModel.detectedLinkCard.collectAsState()
    val isAudioPlayerExpanded by viewModel.isAudioPlayerExpanded.collectAsState()
    val activeDownloads by viewModel.activeDownloads.collectAsState()
    val currentItem by PlaybackManager.currentMediaItem.collectAsState()
    val isPlaying by PlaybackManager.isPlaying.collectAsState()
    // الجولة 13 (تدقيق P1): خطأ التشغيل كان يُكتب ولا
    // يعرضه أحد — ملف محذوف/تالف صمت أو قفز بلا تفسير.
    val playbackError by PlaybackManager.errorMessage.collectAsState()
    LaunchedEffect(playbackError) {
        playbackError?.let { message ->
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            PlaybackManager.clearError()
        }
    }
    // الطابور تقدّم لمقطع صوتي وشاشة الفيديو مفتوحة:
    // تُغلَق ويبقى الصوت للمشغّل المصغّر (تدقيق P1).
    LaunchedEffect(selectedVideo, currentItem) {
        if (shouldCloseVideoScreen(selectedVideo, currentItem)) {
            viewModel.moveVideoToBackgroundAudio()
        }
    }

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
        // الجولة 13 (تدقيق P1): الرفض لا يعيد إظهار اللافتة
        // فوراً — إغلاق المستخدم يُحترَم، وإعادة الإظهار
        // عند انتقال جيد→سيئ فقط (refreshBannerDismissal).
    }

    val startupPermissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            results.containsKey(Manifest.permission.POST_NOTIFICATIONS)
        ) {
            val notifGranted = results[Manifest.permission.POST_NOTIFICATIONS] == true
            hasNotificationPermission = notifGranted
            notificationBannerLastGranted = notifGranted
            bannerPrefs.edit()
                .putBoolean(KEY_NOTIFICATION_BANNER_LAST_GRANTED, notifGranted)
                .apply()
        }
        val accessNow = mediaStoreAccess(context)
        if (accessNow.audio || accessNow.video) {
            viewModel.runMediaStoreScan(context)
        }
    }

    LaunchedEffect(Unit) {
        val alreadyAskedStartup = bannerPrefs.getBoolean(KEY_STARTUP_PERMISSIONS_ASKED, false)
        if (!alreadyAskedStartup) {
            val candidates = buildList {
                addAll(mediaStorePermissionsForSdk(Build.VERSION.SDK_INT))
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    add(Manifest.permission.POST_NOTIFICATIONS)
                }
            }.distinct()
            val missing = candidates.filter { perm ->
                ContextCompat.checkSelfPermission(context, perm) != PackageManager.PERMISSION_GRANTED
            }
            bannerPrefs.edit().putBoolean(KEY_STARTUP_PERMISSIONS_ASKED, true).apply()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                Manifest.permission.POST_NOTIFICATIONS in missing
            ) {
                markNotificationPermissionAsked()
            }
            if (missing.isNotEmpty()) {
                startupPermissionsLauncher.launch(missing.toTypedArray())
            }
        }
    }

    val requestNotificationsIfNeeded = remember(
        hasNotificationPermission,
        notificationPermissionAsked
    ) {
        {
            // طلب صريح من المستخدم (زر اللافتة/حوار الحماية):
            // حوار إذن حين يمكن ظهوره، وإلا إعدادات إشعارات
            // التطبيق — لا زر ميت عند الرفض النهائي أو قبل
            // Android 13 (تدقيق P1).
            val notificationsEnabled =
                BackgroundRestrictionManager
                    .getProtectionState(context).isNotificationsEnabled
            when (
                notificationEnableAction(
                    isTiramisuOrLater = Build.VERSION.SDK_INT >=
                        Build.VERSION_CODES.TIRAMISU,
                    hasPermission = hasNotificationPermission,
                    notificationsEnabled = notificationsEnabled,
                    askedBefore = notificationPermissionAsked,
                    shouldShowRationale = activity
                        ?.shouldShowRequestPermissionRationale(
                            Manifest.permission.POST_NOTIFICATIONS
                        ) == true
                )
            ) {
                NotificationEnableAction.REQUEST_PERMISSION -> {
                    markNotificationPermissionAsked()
                    notificationPermissionLauncher.launch(
                        Manifest.permission.POST_NOTIFICATIONS
                    )
                }
                NotificationEnableAction
                    .OPEN_APP_NOTIFICATION_SETTINGS -> {
                    try {
                        context.startActivity(
                            Intent(
                                Settings
                                    .ACTION_APP_NOTIFICATION_SETTINGS
                            ).putExtra(
                                Settings.EXTRA_APP_PACKAGE,
                                context.packageName
                            )
                        )
                    } catch (_: Exception) {
                        Toast.makeText(
                            context,
                            "افتح إعدادات التطبيق وفعّل الإشعارات",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
                NotificationEnableAction.NONE -> Unit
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

    // حزمة F: عمليات طويلة خلفية (استيراد/مزامنة/مسح/
    // نسخ احتياطي/تجميع) ومسح بصمة جارٍ — الرجوع ينقل
    // التطبيق للخلفية ولا يغلقه أثناءها.
    val backgroundTasks by com.example.media.BackgroundTasks.tasks
        .collectAsState()
    val voiceprintScan by viewModel.voiceprintScanState.collectAsState()
    val hasActiveBackgroundWork = isPlaying || activeDownloads.any {
        it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED
    } || backgroundTasks.isNotEmpty() || voiceprintScan.running
    BackHandler(enabled = selectedVideo == null && !isAudioPlayerExpanded && hasActiveBackgroundWork) {
        activity?.moveTaskToBack(true)
    }
    // الجولة 13 (تدقيق P1): رجوع النظام في الإعدادات يعود
    // لآخر مهمة كزر الرجوع المرئي، لا يخرج من التطبيق.
    BackHandler(
        enabled = currentTab == AppTab.SETTINGS &&
            selectedVideo == null && !isAudioPlayerExpanded
    ) {
        viewModel.setTab(lastTaskTab)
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
        // العنوان/الترجمة يتبعان الجاري فعلاً بعد تقدّم
        // الطابور، لا أول مقطع فُتحت به الشاشة (تدقيق P1).
        val effectiveVideo = videoScreenItem(selectedVideo, currentItem)
            ?: selectedVideo!!
        VideoPlayerScreen(
            video = effectiveVideo,
            onClose = { viewModel.closeVideoPlayer() },
            isInPipMode = isInPipMode,
            onEnterPip = onEnterPip,
            onPlayInBackgroundAudio = { viewModel.moveVideoToBackgroundAudio() },
            onUpdatePipParams = onUpdatePipParams,
            viewModel = viewModel,
            onAttachSubtitle = { uri, fileName ->
                val videoId = PlaybackManager.currentMediaItem.value
                    ?.takeIf { it.mediaType == MediaType.VIDEO }?.id
                    ?: selectedVideo?.id
                videoId?.let {
                    viewModel.updateVideoSubtitleUri(it, uri, fileName)
                }
            },
            onDetachSubtitle = {
                val videoId = PlaybackManager.currentMediaItem.value
                    ?.takeIf { it.mediaType == MediaType.VIDEO }?.id
                    ?: selectedVideo?.id
                videoId?.let { viewModel.removeVideoSubtitle(it) }
            }
        )
    } else {
        val ambientTint = when {
            isPlaying -> MaterialTheme.colorScheme.primary
            currentTab == AppTab.DOWNLOADER -> Color(0xFF4EB8E5)
            currentTab == AppTab.SETTINGS -> Color(0xFF7B8FA8)
            currentTab == AppTab.VIDEOS -> Color(0xFF6B9EC9)
            else -> MaterialTheme.colorScheme.primary
        }
        GeometricBackground(
            modifier = Modifier.fillMaxSize(),
            accentTint = ambientTint
        ) {
            // تأقلم الكيبورد (طلب علي 2026-12-27): راصد
            // انكماش/إزاحة النافذة وارتفاع الشريط السفلي
            // المقاس، لحساب حجز سفلي واحد للمحتوى أدناه
            // بدل imePadding داخل كل شاشة فوق حجز Scaffold
            // (كان ارتفاع الكيبورد يُحسب مرتين فتبقى فجوة).
            // يُعاد ضبط الراصد مع الاتجاه/حجم الشاشة حتى لا
            // يُقرأ دوران الشاشة انكماشاً من الكيبورد.
            val imeConfiguration = LocalConfiguration.current
            val imeWindowTracker = remember(
                imeConfiguration.orientation,
                imeConfiguration.screenWidthDp,
                imeConfiguration.screenHeightDp
            ) { ImeWindowTracker() }
            var bottomBarHeightPx by remember { mutableIntStateOf(0) }
            val imeInsets = WindowInsets.ime
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .onGloballyPositioned { coordinates ->
                        imeWindowTracker.onRootPositioned(
                            heightPx = coordinates.size.height,
                            topOnScreenPx =
                                coordinates.positionOnScreen().y.toInt()
                        )
                    }
            ) {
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
                                    .onSizeChanged {
                                        bottomBarHeightPx = it.height
                                    }
                            ) {
                                if (currentItem != null) {
                                    BottomMiniPlayer(viewModel = viewModel)
                                }

                                // شريط سفلي زجاجي عائم
                                // (2026-12-22): سطح شفاف
                                // متدرج بحدّ ضوئي وظل ناعم،
                                // بهوية المشغل المصغر نفسها.
                                NavigationBar(
                                    containerColor = Color.Transparent,
                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                    tonalElevation = 0.dp,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 6.dp)
                                        .glassSurface(
                                            RoundedCornerShape(22.dp),
                                            elevation = 6.dp
                                        )
                                        .testTag("main_bottom_nav")
                                ) {
                                    // توحيد الهدف (علي 2026-12-12): ثلاث مهام
                                    // فقط — تحميل، استماع، تشغيل. القوائم داخل
                                    // الاستماع، والإعدادات خلف ترس، وتطبيقاتنا
                                    // داخل الإعدادات.
                                    NavigationBarItem(
                                        selected = currentTab == AppTab.DOWNLOADER,
                                        onClick = { viewModel.setTab(AppTab.DOWNLOADER) },
                                        icon = { Icon(Icons.Default.CloudDownload, contentDescription = "تحميل") },
                                        label = {
                                            Text(
                                                text = "تحميل",
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.sp),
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
                                        selected = currentTab == AppTab.MUSIC,
                                        onClick = { viewModel.setTab(AppTab.MUSIC) },
                                        icon = { Icon(Icons.Default.MusicNote, contentDescription = "استماع") },
                                        label = {
                                            Text(
                                                text = "استماع",
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.sp),
                                                maxLines = 1,
                                                softWrap = false,
                                                fontWeight = if (currentTab == AppTab.MUSIC) FontWeight.Bold else FontWeight.Medium
                                            )
                                        },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                            selectedTextColor = MaterialTheme.colorScheme.primary,
                                            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                        ),
                                        modifier = Modifier.testTag("nav_music_tab")
                                    )

                                    NavigationBarItem(
                                        selected = currentTab == AppTab.VIDEOS,
                                        onClick = { viewModel.setTab(AppTab.VIDEOS) },
                                        icon = { Icon(Icons.Default.VideoLibrary, contentDescription = "تشغيل") },
                                        label = {
                                            Text(
                                                text = "تشغيل",
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.sp),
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
                                        selected = currentTab == AppTab.SMART,
                                        onClick = { viewModel.setTab(AppTab.SMART) },
                                        icon = { Icon(Icons.Default.AutoAwesome, contentDescription = "منظّم الوسائط") },
                                        label = {
                                            Text(
                                                text = "المنظّم",
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.sp),
                                                maxLines = 1,
                                                softWrap = false,
                                                fontWeight = if (currentTab == AppTab.SMART) FontWeight.Bold else FontWeight.Medium
                                            )
                                        },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                            selectedTextColor = MaterialTheme.colorScheme.primary,
                                            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                        ),
                                        modifier = Modifier.testTag("nav_smart_tab")
                                    )
                                }
                            }
                        }
                    }
                ) { innerPadding ->
                    val contentTopPadding =
                        innerPadding.calculateTopPadding()
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            // حجز سفلي واحد يتأقلم مع ارتفاع
                            // الكيبورد الفعلي: الأكبر بين
                            // الشريط السفلي وارتفاع الكيبورد
                            // بعد طرح ما طبّقه النظام من
                            // انكماش/إزاحة، فتجلس خانة
                            // الكتابة فوق الكيبورد مباشرة بلا
                            // فجوة وبلا حساب مزدوج. القراءة في
                            // مرحلة التخطيط فتتبع حركة الكيبورد
                            // إطاراً بإطار بلا إعادة تركيب.
                            .adaptiveImeBottomPadding(
                                imeBottomPx = { imeInsets.getBottom(this) },
                                bottomBarHeightPx = {
                                    if (useNavigationRail) 0
                                    else bottomBarHeightPx
                                },
                                tracker = imeWindowTracker,
                                topPadding = contentTopPadding
                            )
                    ) {
                        if (useNavigationRail) {
                            NavigationRail(
                                containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.72f),
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .windowInsetsPadding(WindowInsets.navigationBars)
                                    .testTag("main_navigation_rail")
                            ) {
                                Spacer(modifier = Modifier.weight(0.2f))

                                NavigationRailItem(
                                    selected = currentTab == AppTab.DOWNLOADER,
                                    onClick = { viewModel.setTab(AppTab.DOWNLOADER) },
                                    icon = { Icon(Icons.Default.CloudDownload, contentDescription = "تحميل") },
                                    label = {
                                        Text(
                                            text = "تحميل",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.sp),
                                            maxLines = 1,
                                            softWrap = false,
                                            fontWeight = if (currentTab == AppTab.DOWNLOADER) FontWeight.Bold else FontWeight.Medium
                                        )
                                    },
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
                                    selected = currentTab == AppTab.MUSIC,
                                    onClick = { viewModel.setTab(AppTab.MUSIC) },
                                    icon = { Icon(Icons.Default.MusicNote, contentDescription = "استماع") },
                                    label = {
                                        Text(
                                            text = "استماع",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.sp),
                                            maxLines = 1,
                                            softWrap = false,
                                            fontWeight = if (currentTab == AppTab.MUSIC) FontWeight.Bold else FontWeight.Medium
                                        )
                                    },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    modifier = Modifier.testTag("nav_music_tab")
                                )

                                NavigationRailItem(
                                    selected = currentTab == AppTab.VIDEOS,
                                    onClick = { viewModel.setTab(AppTab.VIDEOS) },
                                    icon = { Icon(Icons.Default.VideoLibrary, contentDescription = "تشغيل") },
                                    label = {
                                        Text(
                                            text = "تشغيل",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.sp),
                                            maxLines = 1,
                                            softWrap = false,
                                            fontWeight = if (currentTab == AppTab.VIDEOS) FontWeight.Bold else FontWeight.Medium
                                        )
                                    },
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
                                    selected = currentTab == AppTab.SMART,
                                    onClick = { viewModel.setTab(AppTab.SMART) },
                                    icon = { Icon(Icons.Default.AutoAwesome, contentDescription = "منظّم الوسائط") },
                                    label = {
                                        Text(
                                            text = "المنظّم",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.sp),
                                            maxLines = 1,
                                            softWrap = false,
                                            fontWeight = if (currentTab == AppTab.SMART) FontWeight.Bold else FontWeight.Medium
                                        )
                                    },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    modifier = Modifier.testTag("nav_smart_tab")
                                )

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
                                                TextButton(onClick = { showBackgroundShieldDialog = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                                                    Text("ضبط", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                                }
                                                TextButton(onClick = { dismissRestrictionBanner() }, modifier = Modifier.heightIn(min = 48.dp)) {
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
                                                TextButton(onClick = { requestNotificationsIfNeeded() }, modifier = Modifier.heightIn(min = 48.dp)) {
                                                    Text("تفعيل", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                                }
                                                TextButton(onClick = { dismissNotificationBanner() }, modifier = Modifier.heightIn(min = 48.dp)) {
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
                                        onOpenSettings = { viewModel.setTab(AppTab.SETTINGS) },
                                        headerNotice = topNoticeBanner
                                    )
                                    AppTab.MUSIC -> MusicScreen(
                                        viewModel = viewModel,
                                        onOpenSettings = { viewModel.setTab(AppTab.SETTINGS) },
                                        headerNotice = topNoticeBanner
                                    )
                                    AppTab.SMART -> SmartSortScreen(
                                        mediaViewModel = viewModel,
                                        smartSortViewModel = smartSortViewModel,
                                        onOpenSettings = { viewModel.setTab(AppTab.SETTINGS) },
                                        headerNotice = topNoticeBanner
                                    )
                                    AppTab.DOWNLOADER -> DownloaderScreen(
                                        viewModel = viewModel,
                                        onRequestNotificationPermission = requestNotificationsIfNeeded,
                                        onOpenSettings = { viewModel.setTab(AppTab.SETTINGS) },
                                        headerNotice = topNoticeBanner
                                    )
                                    AppTab.SETTINGS -> SettingsScreen(
                                        viewModel = viewModel,
                                        headerNotice = topNoticeBanner,
                                        onBack = { viewModel.setTab(lastTaskTab) },
                                        isBatteryProtected = isBatteryProtected,
                                        onOpenBackgroundShield = { showBackgroundShieldDialog = true }
                                    )
                                }
                            }

                            // دفعة 5: بطاقة هادئة واحدة لرابط
                            // مكتشَف عند الدخول — منصة/نوع
                            // وعنوان محلي إن وُجد، وتحميل/
                            // تجاهل. لا شيء يُرسَل قبل
                            // «تحميل» (LinkDetect).
                            detectedLinkCard?.let { detected ->
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    shape = RoundedCornerShape(16.dp),
                                    tonalElevation = 2.dp,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .widthIn(max = 920.dp)
                                        .padding(horizontal = 16.dp, vertical = 4.dp)
                                        .testTag("detected_link_card")
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(
                                                start = 14.dp,
                                                end = 6.dp,
                                                top = 6.dp,
                                                bottom = 6.dp
                                            ),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.CloudDownload,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = when {
                                                    detected.platform != null ->
                                                        "رابط من ${detected.platform}"
                                                    detected.mediaType != null ->
                                                        "رابط " +
                                                            com.example.media.mediaTypeArabicLabel(
                                                                detected.mediaType
                                                            ) + " مباشر"
                                                    else -> "رابط وسائط"
                                                },
                                                color = MaterialTheme.colorScheme.onSurface,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1
                                            )
                                            Text(
                                                text = detected.title ?: detected.url,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                style = MaterialTheme.typography.bodySmall,
                                                maxLines = 1
                                            )
                                        }
                                        TextButton(
                                            onClick = {
                                                viewModel.acceptDetectedLinkCard()
                                            },
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("detected_link_download")
                                        ) {
                                            Text(
                                                "تحميل",
                                                color = MaterialTheme.colorScheme.primary,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 13.sp
                                            )
                                        }
                                        TextButton(
                                            onClick = {
                                                viewModel.dismissDetectedLinkCard()
                                            },
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("detected_link_ignore")
                                        ) {
                                            Text(
                                                "تجاهل",
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                fontSize = 12.sp
                                            )
                                        }
                                    }
                                }
                            }

                            UpdateCheckHost()
                            // الجولة 13 (حزمة B): حوار إعادة
                            // التحميل بصيغة أخرى في الجذر —
                            // يظهر من أي شاشة بدأ منها الطلب.
                            RedownloadFormatHost(viewModel)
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

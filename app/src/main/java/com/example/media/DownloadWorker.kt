package com.example.media

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.PowerManager
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.MainActivity
import com.example.R
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * قرار ما بعد توقف التحميل (البند 86) — درز نقي قابل للاختبار:
 * الملف الجزئي (.part) يُحفَظ دائماً عند التوقف أو الخطأ، ليستأنف
 * التحميل من حيث توقف (Range من `existingBytes`)؛ الإيقاف المؤقت
 * الصريح وحده يعيد "PAUSED". الإلغاء الصريح من المستخدم هو مسار
 * الحذف الوحيد لمحتوى لم يكتمل، ويعيش في
 * `MediaPlayerViewModel.removeDownload` لا هنا — فلا حذف لأي .part
 * في مسارات التوقف/الخطأ داخل هذا العامل إطلاقاً. (الاستثناء
 * الوحيد: بعد نجاح الحفظ يُحذف الجزئي لأن محتواه صار في الملف
 * النهائي — استهلاك لا فقدان تقدّم.)
 */
enum class DownloadStopOutcome {
    PAUSED,
    /** توقف بلا علم إيقاف مؤقت (فقدان شبكة/بطارية أوقف العامل): يُحفَظ الجزئي. */
    KEEP_RESUMABLE,
    /** استثناء أثناء التحميل: يُحفَظ الجزئي، ورسالة الخطأ تبقى رسالة الاستثناء. */
    KEEP_ON_ERROR
}

fun resolveDownloadStopOutcome(
    isPaused: Boolean,
    isStopped: Boolean,
    error: Throwable?,
    hasSavedFile: Boolean = false
): DownloadStopOutcome = when {
    // الجولة 5: إيقاف أثناء النسخ النهائي — الملف حُفظ فعلاً
    // وحُذف الجزئي، فإبلاغه إيقافاً يعني استئنافاً من الصفر
    // ونسخة ثانية وملفاً يتيماً. المحفوظ نجاح مهما كان العلم.
    hasSavedFile -> DownloadStopOutcome.KEEP_ON_ERROR
    isPaused -> DownloadStopOutcome.PAUSED
    isStopped -> DownloadStopOutcome.KEEP_RESUMABLE
    error != null -> DownloadStopOutcome.KEEP_ON_ERROR
    else -> DownloadStopOutcome.KEEP_ON_ERROR
}

/**
 * البند 141 + 177 — معرّفات إشعارات التنزيل:
 *
 * إشعار التقدم: عدّاد ذري يمنح كل تشغيل معرّفاً زوجياً
 * جديداً (`BASE + 2*slot`) فلا تنزيلان متزامنان
 * يتشاركان إشعار تقدم أو إلغاءه، وكل مسار خروج في
 * doWork يلغيه صراحة.
 *
 * إشعار النتيجة (فشل/اكتمال) — دفعة 5 (لقطة علي
 * 2026-12-27): كان يأخذ معرّفاً فردياً جديداً من
 * العدّاد نفسه عند كل تشغيل، ففشل التحميل نفسه مرتين
 * (HTTP 403 ثم إعادة محاولة فاشلة) ترك إشعارَي فشل
 * مكررين للعنصر نفسه، ولا سبيل لكتابة الثاني فوق
 * الأول. الآن هوية الإشعار ثابتة بهوية التحميل:
 * وسم `download_terminal_<downloadId>` مع معرّف ثابت
 * — هوية إشعار أندرويد هي زوج (الوسم، المعرّف)،
 * فتكرار الفشل يحدّث الإشعار نفسه، والاكتمال بعد
 * فشل يحلّ محله، وتحميلان مختلفان وسمان مختلفان
 * فإشعاران، بلا تصادم هاش إطلاقاً.
 */
private val downloadNotificationIdCounter = AtomicInteger(0)

internal fun allocateDownloadProgressNotificationId(): Int {
    val slot = downloadNotificationIdCounter.getAndIncrement()
    return DownloadWorker.BASE_NOTIFICATION_ID + slot * 2
}

/** معرّف إشعار نتيجة التحميل الثابت؛ الوسم يفرّق التحميلات. */
internal const val DOWNLOAD_TERMINAL_NOTIFICATION_ID = 1101

internal fun downloadTerminalNotificationTag(downloadId: String): String =
    "download_terminal_$downloadId"

/** إزالة إشعار نتيجة تحميل (عند إعادة محاولته مثلاً). */
internal fun cancelDownloadTerminalNotification(
    context: Context,
    downloadId: String
) {
    runCatching {
        val manager = context.getSystemService(
            Context.NOTIFICATION_SERVICE
        ) as NotificationManager
        manager.cancel(
            downloadTerminalNotificationTag(downloadId),
            DOWNLOAD_TERMINAL_NOTIFICATION_ID
        )
    }
}

private fun ensureDownloadCompleteChannel(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val manager = context.getSystemService(
        Context.NOTIFICATION_SERVICE
    ) as NotificationManager
    if (manager.getNotificationChannel(
            DownloadWorker.CHANNEL_COMPLETE_ID
        ) == null
    ) {
        manager.createNotificationChannel(
            NotificationChannel(
                DownloadWorker.CHANNEL_COMPLETE_ID,
                context.getString(
                    R.string.download_complete_channel_name
                ),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "تنبيهات اكتمال أو تعذر التحميل"
            }
        )
    }
}

/**
 * إشعار فشل تحميل واحد لكل تحميل (دفعة 5): تكرار
 * الفشل يحدّثه بدل إشعار جديد، وفيه زر «إعادة
 * المحاولة» يفتح التطبيق على تبويب التنزيلات ويعيد
 * المحاولة بمسار الاستئناف الكامل (إعادة استخراج
 * الرابط المنتهي مثلاً — فشل 403 في لقطة علي) لا
 * بإعادة إدراج الرابط الميت نفسه من العامل.
 * قابل للإزالة (autoCancel) لا دائم.
 */
internal fun postDownloadFailureNotification(
    context: Context,
    downloadId: String,
    fileName: String,
    reason: String
) {
    val app = context.applicationContext
    ensureDownloadCompleteChannel(app)
    val openIntent = Intent(app, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or
            Intent.FLAG_ACTIVITY_CLEAR_TOP
        data = Uri.parse("awplayer://download-failed/$downloadId")
        putExtra(DownloadWorker.EXTRA_OPEN_DOWNLOADS, true)
    }
    val openPendingIntent = PendingIntent.getActivity(
        app,
        DOWNLOAD_TERMINAL_NOTIFICATION_ID,
        openIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or
            PendingIntent.FLAG_IMMUTABLE
    )
    val retryIntent = Intent(app, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or
            Intent.FLAG_ACTIVITY_CLEAR_TOP
        data = Uri.parse("awplayer://retry-download/$downloadId")
        putExtra(DownloadWorker.EXTRA_RETRY_DOWNLOAD_ID, downloadId)
    }
    val retryPendingIntent = PendingIntent.getActivity(
        app,
        DOWNLOAD_TERMINAL_NOTIFICATION_ID + 1,
        retryIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or
            PendingIntent.FLAG_IMMUTABLE
    )
    val notification = NotificationCompat.Builder(
        app, DownloadWorker.CHANNEL_COMPLETE_ID
    )
        .setContentTitle("فشل تحميل: $fileName")
        .setContentText(reason)
        .setStyle(NotificationCompat.BigTextStyle().bigText(reason))
        .setSmallIcon(android.R.drawable.stat_notify_error)
        .setAutoCancel(true)
        .setContentIntent(openPendingIntent)
        .addAction(
            android.R.drawable.ic_menu_rotate,
            "إعادة المحاولة",
            retryPendingIntent
        )
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .build()
    try {
        val manager = app.getSystemService(
            Context.NOTIFICATION_SERVICE
        ) as NotificationManager
        manager.notify(
            downloadTerminalNotificationTag(downloadId),
            DOWNLOAD_TERMINAL_NOTIFICATION_ID,
            notification
        )
    } catch (_: SecurityException) {
        // Permission not granted
    }
}

/**
 * إشعار اكتمال التحميل بهوية النتيجة الثابتة نفسها
 * (دفعة 5): اكتمال بعد فشل يحلّ محل إشعار الفشل
 * بدل تركه بجانبه.
 */
internal fun postDownloadCompletionNotification(
    context: Context,
    downloadId: String,
    fileName: String,
    savedUri: String
) {
    val app = context.applicationContext
    ensureDownloadCompleteChannel(app)
    val openIntent = Intent(app, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or
            Intent.FLAG_ACTIVITY_CLEAR_TOP
        data = Uri.parse("awplayer://download-complete/$downloadId")
        putExtra(DownloadWorker.EXTRA_OPEN_DOWNLOADS, true)
        putExtra(DownloadWorker.KEY_SAVED_URI, savedUri)
    }
    val pendingIntent = PendingIntent.getActivity(
        app,
        DOWNLOAD_TERMINAL_NOTIFICATION_ID,
        openIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or
            PendingIntent.FLAG_IMMUTABLE
    )
    val notification = NotificationCompat.Builder(
        app, DownloadWorker.CHANNEL_COMPLETE_ID
    )
        .setContentTitle("اكتمل التحميل")
        // v1.0.12 (180): النص صادق — الضغط يشغّل
        // الملف فعلاً (كان يفتح تبويب التنزيلات فقط).
        .setContentText("$fileName • اضغط للتشغيل الآن")
        .setSmallIcon(R.drawable.ic_stat_download)
        .setAutoCancel(true)
        .setContentIntent(pendingIntent)
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .build()
    try {
        val manager = app.getSystemService(
            Context.NOTIFICATION_SERVICE
        ) as NotificationManager
        manager.notify(
            downloadTerminalNotificationTag(downloadId),
            DOWNLOAD_TERMINAL_NOTIFICATION_ID,
            notification
        )
    } catch (_: SecurityException) {
        // Permission not granted
    }
}

/**
 * v1.0.24 — درز نقي لكشف التوقف: نافذة كاملة مرّت (60 ث)
 * وأقل من 1 ك.ب وصل فيها → توقف يستحق الإجهاض
 * والاستئناف لاحقاً؛ وإلا تابع.
 */
fun isDownloadStalled(
    nowMs: Long,
    lastCheckMs: Long,
    bytesSinceCheck: Long,
    windowMs: Long = DownloadWorker.STALL_CHECK_WINDOW_MS,
    minBytes: Long = DownloadWorker.STALL_MIN_BYTES
): Boolean = nowMs - lastCheckMs >= windowMs && bytesSinceCheck < minBytes

/**
 * يوتيوب (googlevideo) يرفض الطلب الكامل والنطاقات
 * الكبيرة بـ HTTP 403 — مثبت حياً 2027-01-01 على رابط
 * علي EbDbbZZoxYE: طلب كامل 403، نطاق أكبر من 1MiB
 * ‏403، ونطاقات 1MiB متسلسلة نزّلت الصوت كاملاً
 * (4,398,329 بايت). فمسار googlevideo نطاقات متسلسلة
 * بهذا الحجم لا طلب واحد ولا توازٍ.
 */
internal const val GOOGLE_VIDEO_CHUNK_BYTES: Long = 1_048_576L

internal fun isGoogleVideoUrl(url: String): Boolean {
    val host = extractUrlHost(url) ?: return false
    return host == "googlevideo.com" || host.endsWith(".googlevideo.com")
}

/** نهاية نطاق القطعة التالية (شاملة) أو null عند اكتمال الملف. */
internal fun googleVideoChunkEnd(offset: Long, totalBytes: Long): Long? =
    if (offset >= totalBytes) null
    else minOf(totalBytes - 1, offset + GOOGLE_VIDEO_CHUNK_BYTES - 1)

/**
 * البند 203 (v1.0.13) — درز نقي: تنظيف اسم ملف التنزيل.
 * الأحرف غير المسموح بها تُستبدَل بـ `_` كما كان؛ أما الاسم
 * الفارغ بعد التنظيف فامتداده من نوع الوسائط: صوت →
 * `media_<زمن>.mp3`، فيديو → `media_<زمن>.mp4`. لا يُسمَّى
 * ملف صوتي أبداً بامتداد حاوية فيديو من هذا الاحتياطي.
 * `doWork` يقرأ `KEY_MEDIA_TYPE` قبل الاستدعاء لهذا الغرض.
 */
internal fun sanitizeFileName(name: String, mediaType: MediaType): String {
    val cleaned = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim()
    if (cleaned.isNotBlank()) return cleaned
    val ext = if (mediaType == MediaType.AUDIO) "mp3" else "mp4"
    return "media_${System.currentTimeMillis()}.$ext"
}

/**
 * البند 105 — حارس أقفال التحميل (درز نقي قابل
 * للاختبار): إمساك واحد وتحرير واحد مهما تكرر النداء،
 * فلا قفل يتيم يبقى بعد انتهاء التحميل ولا تحرير مزدوج.
 * التوصيل الفعلي (WakeLock + WifiLock) في `doWork`.
 */
class DownloadLockGuard(
    private val acquireLocks: () -> Unit,
    private val releaseLocks: () -> Unit
) {
    private var held = false

    @Synchronized
    fun acquire() {
        if (held) return
        acquireLocks()
        held = true
    }

    @Synchronized
    fun release() {
        if (!held) return
        held = false
        releaseLocks()
    }
}

class DownloadWorker(
    context: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(context, workerParams) {

    private val notificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    /** معرّف التنزيل الجاري — لزر إيقاف إشعار التقدم. */
    @Volatile
    private var currentDownloadId: String = ""

    companion object {
        const val CHANNEL_PROGRESS_ID = "download_progress_channel"
        const val CHANNEL_COMPLETE_ID = "download_complete_channel"
        const val BASE_NOTIFICATION_ID = 1100

        const val KEY_DOWNLOAD_ID = "download_id"
        const val KEY_URL = "url"
        const val KEY_FILE_NAME = "file_name"
        const val KEY_MEDIA_TYPE = "media_type"

        /** الحجم الكلي المعروف عند الإدراج (-1 = مجهول) — هوية ملف عند الاستئناف. */
        const val KEY_EXPECTED_TOTAL_BYTES = "expected_total_bytes"

        /** هدف ارتفاع درجة HLS من جودة المستخدم (0 = سقف افتراضي). */
        const val KEY_HLS_TARGET_HEIGHT = "hls_target_height"

        /**
         * دمج/فصل صوت معلّق بعد هذا التنزيل: إشعار
         * الاكتمال يُؤجَّل حتى تنتهي المعالجة (الجولة 14)
         * فلا يُعلَن اكتمال فيديو صامت قبل دمجه.
         */
        const val KEY_DEFER_COMPLETION_NOTIFICATION =
            "defer_completion_notification"

        /** دفعة 5 — الرابط الأصلي: Referer طلب التجديد بعد 403. */
        const val KEY_ORIGIN_URL = "origin_url"

        /**
         * دفعة 5 — عند 403/410 سيعيد ViewModel استخراج
         * الأصل تلقائياً (محاولات متبقية): العامل يكتم
         * إشعار الفشل فلا يرى المستخدم فشلاً نهائياً
         * كاذباً أثناء الاسترداد الجاري.
         */
        const val KEY_403_RECOVERY_WILL_RETRY =
            "http403_recovery_will_retry"

        /** دفعة 5 — محاولات إعادة استخراج 403 المستهلكة. */
        const val KEY_403_ATTEMPTS_USED = "http403_attempts_used"

        /** معرّف التنزيل في قصد زر إيقاف الإشعار. */
        const val EXTRA_DOWNLOAD_ID = "extra_download_id"

        /** معرّف تنزيل فاشل يُعاد من زر إشعار فشله (دفعة 5). */
        const val EXTRA_RETRY_DOWNLOAD_ID = "extra_retry_download_id"

        const val PROGRESS = "progress"
        const val KEY_BYTES_READ = "bytes_read"
        const val KEY_TOTAL_BYTES = "total_bytes"
        const val KEY_SPEED_BPS = "speed_bps"
        const val KEY_SAVED_URI = "saved_uri"
        const val KEY_MIME_TYPE = "mime_type"
        const val KEY_ERROR_MESSAGE = "error_message"

        const val EXTRA_OPEN_DOWNLOADS = "extra_open_downloads"
        const val PREFS_DOWNLOADS = "media_player_downloads_prefs"
        const val PAUSED_FLAG_PREFIX = "paused_"

        /**
         * v1.0.24 (خطة §8 خطوة 8) — كشف التوقف (stall):
         * اتصال يتقاطر بايتاً كل 29 ثانية لا يُوقِفه مهلة
         * القراءة (30 ثانية لكل قراءة) أبداً فيبقى التنزيل
         * عالقاً في DOWNLOADING إلى الأبد. كل 60 ثانية بلا
         * 1 ك.ب على الأقل → توقف: يُرمى ويُحفَظ الجزئي
         * ويُستأنَف لاحقاً. النافذة والحدّ ثابتان هنا
         * ليُختبرا باختبار وحدة دون عامل.
         */
        const val STALL_CHECK_WINDOW_MS: Long = 90_000L
        const val STALL_MIN_BYTES: Long = 1024L

        private const val DOWNLOAD_CONNECT_TIMEOUT_SEC = 45L
        private const val DOWNLOAD_READ_TIMEOUT_SEC = 90L
        private const val DOWNLOAD_WRITE_TIMEOUT_SEC = 45L
        private const val INLINE_MAX_RETRIES = 2

        /** عميل OkHttp مشترك لكل التحميلات بمهلات مناسبة للشبكة الضعيفة وإعادة اتصال تلقائية. */
        val sharedDownloadClient: OkHttpClient by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            OkHttpClient.Builder()
                .connectTimeout(DOWNLOAD_CONNECT_TIMEOUT_SEC, TimeUnit.SECONDS)
                .readTimeout(DOWNLOAD_READ_TIMEOUT_SEC, TimeUnit.SECONDS)
                .writeTimeout(DOWNLOAD_WRITE_TIMEOUT_SEC, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .followRedirects(true)
                .followSslRedirects(true)
                .build()
        }

        private fun isTransientHttpCode(code: Int): Boolean =
            code == 429 || code == 500 || code == 502 || code == 503 || code == 504

        private fun resolveDownloadUserAgent(url: String): String =
            mediaUserAgentForUrl(url) ?: BROWSER_DESKTOP_UA

        internal fun describeDownloadError(e: Exception): String = when (e) {
            is java.net.SocketTimeoutException ->
                "انتهت مهلة الاتصال — يمكنك استئناف التحميل"
            is java.net.UnknownHostException ->
                "تعذّر الوصول إلى الخادم — تحقق من الإنترنت ثم استأنف"
            is javax.net.ssl.SSLException ->
                "انقطع الاتصال الآمن بالخادم — أعد المحاولة"
            is java.net.ConnectException ->
                "فشل الاتصال بالخادم — تحقق من الشبكة ثم استأنف"
            else -> e.localizedMessage?.takeIf { it.isNotBlank() } ?: "تعذر تحميل الملف"
        }

        private class TransientHttpException(val code: Int) :
            java.io.IOException("خطأ من الخادم: HTTP $code")

        /**
         * دفعة 5 — رفض HTTP غير عابر برمزه مكتوباً:
         * 403/410 يُستردّان بتجديد الترويسات/الجلسة مرة
         * في العامل ثم بإعادة استخراج الأصل في
         * ViewModel، وغيرهما فشل صادق كما كان.
         */
        internal class HttpStatusException(val code: Int) :
            IllegalStateException("خطأ من الخادم: HTTP $code")
    }

    init {
        createChannels()
    }

    override suspend fun doWork(): Result {
        // البند 105: قفل تنبيه + واي فاي طوال التحميل فعلاً
        // (كان صف «قفل التنبيه والشبكة» أخضر بلا قفل
        // للتحميل). يُحرَّران في finally عند كل خروج:
        // نجاحاً أو إيقافاً أو خطأ أو إعادة محاولة.
        val wakeLock = runCatching {
            val pm = applicationContext.getSystemService(
                Context.POWER_SERVICE
            ) as PowerManager
            pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "awplayer:download"
            ).apply { setReferenceCounted(false) }
        }.getOrNull()
        val wifiLock = runCatching {
            val wm = applicationContext.applicationContext
                .getSystemService(Context.WIFI_SERVICE)
                as WifiManager
            @Suppress("DEPRECATION")
            wm.createWifiLock(
                WifiManager.WIFI_MODE_FULL_HIGH_PERF,
                "awplayer:download"
            ).apply { setReferenceCounted(false) }
        }.getOrNull()
        val guard = DownloadLockGuard(
            acquireLocks = {
                runCatching { wakeLock?.acquire() }
                runCatching { wifiLock?.acquire() }
            },
            releaseLocks = {
                runCatching {
                    if (wakeLock?.isHeld == true) wakeLock.release()
                }
                runCatching {
                    if (wifiLock?.isHeld == true) wifiLock.release()
                }
            }
        )
        guard.acquire()
        return try {
            doWorkInternal()
        } finally {
            guard.release()
        }
    }

    private suspend fun doWorkInternal(): Result {
        val downloadId = inputData.getString(KEY_DOWNLOAD_ID) ?: id.toString()
        currentDownloadId = downloadId
        val url = inputData.getString(KEY_URL) ?: return Result.failure(
            workDataOf(KEY_ERROR_MESSAGE to "رابط التحميل غير صالح")
        )
        // v1.0.13 (203): نوع الوسائط يُقرَأ قبل التسمية، فاسم
        // فارغ لملف صوتي يُسمَّى mp3 لا mp4 — انظر sanitizeFileName.
        val mediaType = inputData.getString(KEY_MEDIA_TYPE) ?: MediaType.VIDEO.name
        val rawFileName = inputData.getString(KEY_FILE_NAME) ?: "media_${System.currentTimeMillis()}"
        val fileName = sanitizeFileName(rawFileName, runCatching { MediaType.valueOf(mediaType) }.getOrDefault(MediaType.VIDEO))
        // البند 141 + 177: معرّف تقدم من العدّاد الذري،
        // وإشعار النتيجة بهوية ثابتة للتحميل (دفعة 5).
        val notificationId = allocateDownloadProgressNotificationId()

        val prefs = applicationContext.getSharedPreferences(PREFS_DOWNLOADS, Context.MODE_PRIVATE)
        prefs.edit().remove("$PAUSED_FLAG_PREFIX$downloadId").apply()

        try {
            setForeground(
                createForegroundInfo(
                    notificationId = notificationId,
                    progress = 0,
                    indeterminate = true,
                    fileName = fileName,
                    subtitle = "جاري الاتصال بالخادم..."
                )
            )
        } catch (_: Exception) {
            // Continue safely even if OS restricts FGS promotion on background start
        }

        return try {
            // الجولة 12 (حزمة B): قفل `.part` طوال الكتابة —
            // عامل جديد (استئناف سريع بعد إيقاف) ينتظر خروج
            // القديم كاملاً فلا كتابة متزامنة في الملف نفسه،
            // وحذف المستخدم ينتظر القفل فلا حذف من تحت عامل.
            // الانتظار يفحص isStopped فعامل أُلغي وهو ينتظر
            // يخرج بدل أن يبدأ بعد إلغائه.
            val partLock = DownloadPartGuard.lockFor(downloadId)
            var acquired = false
            while (!acquired) {
                if (isStopped) {
                    notificationManager.cancel(notificationId)
                    val paused = prefs.getBoolean("$PAUSED_FLAG_PREFIX$downloadId", false)
                    return if (paused) {
                        Result.failure(workDataOf(KEY_ERROR_MESSAGE to "PAUSED"))
                    } else {
                        Result.failure(
                            workDataOf(KEY_ERROR_MESSAGE to "توقف التحميل — يمكنك استئنافه")
                        )
                    }
                }
                acquired = partLock.tryLock(200, TimeUnit.MILLISECONDS)
            }
            val outcome = try {
                if (DownloadPartGuard.isDeleted(downloadId)) {
                    // حُذف قبل أن يبدأ (إعادة محاولة بعد حذف):
                    // لا كتابة ولا حفظ لتنزيل محذوف.
                    val partialDir = File(applicationContext.cacheDir, "partial_downloads")
                    DownloadPartGuard.deletePartialFiles(partialDir, downloadId)
                    throw IllegalStateException("حُذف التحميل")
                }
                downloadToScopedStorage(
                    downloadId = downloadId,
                    url = url,
                    fileName = fileName,
                    mediaType = mediaType,
                    notificationId = notificationId
                )
            } finally {
                partLock.unlock()
            }
            val isPaused = prefs.getBoolean("$PAUSED_FLAG_PREFIX$downloadId", false)
            when (resolveDownloadStopOutcome(
                isPaused, isStopped, null,
                hasSavedFile = outcome.savedUri.isNotBlank()
            )) {
                DownloadStopOutcome.PAUSED -> {
                    notificationManager.cancel(notificationId)
                    return Result.failure(workDataOf(KEY_ERROR_MESSAGE to "PAUSED"))
                }
                DownloadStopOutcome.KEEP_RESUMABLE -> {
                    // البند 86: التوقف بلا علم إيقاف مؤقت يُبقي الملف
                    // الجزئي — يستأنفه المستخدم من حيث توقف، والمراقب
                    // يحوّل FAILED إلى حالة FAILED قابلة للاستئناف.
                    notificationManager.cancel(notificationId)
                    return Result.failure(
                        workDataOf(KEY_ERROR_MESSAGE to "توقف التحميل — يمكنك استئنافه")
                    )
                }
                DownloadStopOutcome.KEEP_ON_ERROR -> {
                    // لا توقف ولا خطأ هنا (التنزيل اكتمل): لا نفعل شيئاً،
                    // ويكمل التنفيذ إلى نجاح الإكمال أدناه.
                }
            }

            notificationManager.cancel(notificationId)
            // دمج/فصل معلّق: لا إعلان اكتمال قبل
            // المعالجة — الواجهة تعلنه بعدها (الجولة 14).
            if (!inputData.getBoolean(
                    KEY_DEFER_COMPLETION_NOTIFICATION, false
                )
            ) {
                postDownloadCompletionNotification(
                    applicationContext, downloadId,
                    fileName, outcome.savedUri
                )
            }

            Result.success(
                workDataOf(
                    KEY_SAVED_URI to outcome.savedUri,
                    KEY_FILE_NAME to fileName,
                    KEY_BYTES_READ to outcome.totalBytes,
                    KEY_TOTAL_BYTES to outcome.totalBytes,
                    KEY_MIME_TYPE to outcome.mimeType
                )
            )
        } catch (e: Exception) {
            val isPaused = prefs.getBoolean("$PAUSED_FLAG_PREFIX$downloadId", false)
            notificationManager.cancel(notificationId)
            if (resolveDownloadStopOutcome(isPaused, isStopped, e) == DownloadStopOutcome.PAUSED) {
                Result.failure(workDataOf(KEY_ERROR_MESSAGE to "PAUSED"))
            } else {
                // البند 86: الخطأ أثناء التحميل يُبقي الملف الجزئي —
                // الاستئناف لاحقاً يكمل من `existingBytes`؛ ورسالة
                // الخطأ تبقى رسالة الاستثناء نفسه.
                // v1.0.24 (خطوة 8): مهلة الاتصال/التوقف (SocketTimeout)
                // رسالتها الخام («timeout») لا تُقال للمستخدم —
                // تُستبدَل برسالة الاستئناف نفسها، والجزئي محفوظ
                // كما في كل مسار خطأ هنا.
                val msg = describeDownloadError(e)
                // إعادة المحاولة تلقائياً في الخلفية عند أخطاء الشبكة العابرة
                // (حتى 6 مرات بتراجع متباعد) بدل إيقاف التحميل عند انقطاع لحظي.
                if (e is java.io.IOException && runAttemptCount < 6) {
                    Result.retry()
                } else {
                    // دفعة 5: 403/410 مع إعادة استخراج
                    // تلقائية قادمة لا إشعار فشل نهائي
                    // كاذباً؛ وإلا رسالة صادقة محددة بما
                    // جُرّب فعلاً وزر إعادة المحاولة في
                    // الإشعار والبطاقة.
                    val httpCode =
                        (e as? HttpStatusException)?.code
                    val recoveryWillRetry =
                        (httpCode == 403 || httpCode == 410) &&
                            inputData.getBoolean(
                                KEY_403_RECOVERY_WILL_RETRY, false
                            )
                    if (!recoveryWillRetry) {
                        val shownMsg = if (
                            httpCode == 403 || httpCode == 410
                        ) {
                            download403HonestMessage(
                                httpCode,
                                hasOrigin = !inputData.getString(
                                    KEY_ORIGIN_URL
                                ).isNullOrBlank(),
                                attemptsUsed = inputData.getInt(
                                    KEY_403_ATTEMPTS_USED, 0
                                )
                            )
                        } else {
                            msg
                        }
                        postDownloadFailureNotification(
                            applicationContext, downloadId,
                            fileName, shownMsg
                        )
                    }
                    Result.failure(workDataOf(KEY_ERROR_MESSAGE to msg))
                }
            }
        }
    }

    private data class DownloadOutcome(
        val savedUri: String,
        val totalBytes: Long,
        val mimeType: String
    )

    /**
     * الجولة 14 (تدقيق P1): قائمة HLS بلا لاحقة .m3u8
     * (رابط موقّع) تُكتشف بنوع MIME أو بمحتوى #EXTM3U
     * أثناء المسار الأحادي فتُحوَّل لمسار HLS — كانت
     * تُنزَّل نصاً باسم mp4.
     */
    private class HlsPlaylistSignal : Exception()

    /**
     * دفعة 5 — ترويسات طلب التحميل على الباني: عادية
     * كما كانت، أو مجدَّدة بعد 403/410 تحاكي طلب وسائط
     * متصفح الهاتف (Referer الرابط الأصلي وsec-fetch
     * لعنصر وسائط) وبلا Accept-Encoding يدوي أبداً.
     * انظر [downloadRequestHeaders].
     */
    private fun applyDownloadHeaders(
        builder: Request.Builder,
        url: String,
        mediaType: String,
        refreshed: Boolean
    ): Request.Builder {
        val headers = downloadRequestHeaders(
            url = url,
            originUrl = inputData.getString(KEY_ORIGIN_URL)
                .orEmpty(),
            mediaType = runCatching {
                MediaType.valueOf(mediaType)
            }.getOrDefault(MediaType.VIDEO),
            refreshed = refreshed,
            userAgent = resolveDownloadUserAgent(url),
            mediaReferer = mediaRefererForUrl(url)
        )
        for ((name, value) in headers) builder.header(name, value)
        return builder
    }

    private fun downloadToScopedStorage(
        downloadId: String,
        url: String,
        fileName: String,
        mediaType: String,
        notificationId: Int
    ): DownloadOutcome {
        // دفعة 5: 403/410 أثناء التحميل (أحادي/مجزّأ/HLS)
        // لا فشل نهائي فوراً — إعادة محاولة واحدة
        // بترويسات مجدَّدة وجلسة جديدة (إفراغ مجمّع
        // الاتصالات) والجزئي محفوظ يستأنف من حيث توقف؛
        // بقي الرفض صعد الاستثناء لإعادة استخراج الأصل
        // في ViewModel بحدّها المعلن.
        var refreshedHeaders = false
        while (true) {
            try {
                return try {
                    downloadDirectToScopedStorage(
                        downloadId, url, fileName, mediaType,
                        notificationId, refreshedHeaders
                    )
                } catch (_: HlsPlaylistSignal) {
                    val partialDir = File(
                        applicationContext.cacheDir,
                        "partial_downloads"
                    ).apply { if (!exists()) mkdirs() }
                    downloadHlsToScopedStorage(
                        downloadId = downloadId,
                        url = url,
                        fileName = fileName,
                        mediaType = mediaType,
                        notificationId = notificationId,
                        partFile = File(
                            partialDir, "$downloadId.part"
                        ),
                        stateFile = File(
                            partialDir, "$downloadId.hlsstate"
                        ),
                        refreshedHeaders = refreshedHeaders
                    )
                }
            } catch (e: HttpStatusException) {
                if ((e.code != 403 && e.code != 410) ||
                    refreshedHeaders || isStopped
                ) {
                    throw e
                }
                refreshedHeaders = true
                sharedDownloadClient.connectionPool.evictAll()
            }
        }
    }

    private fun downloadDirectToScopedStorage(
        downloadId: String,
        url: String,
        fileName: String,
        mediaType: String,
        notificationId: Int,
        refreshedHeaders: Boolean = false
    ): DownloadOutcome {
        val partialDir = File(applicationContext.cacheDir, "partial_downloads").apply {
            if (!exists()) mkdirs()
        }
        val partFile = File(partialDir, "$downloadId.part")
        // HLS (ديلي موشن/ساوند كلاود): مقاطع متسلسلة
        // تُلصَق في ملف واحد؛ بلا استئناف جزئي.
        if (isHlsPlaylistUrl(url)) {
            return downloadHlsToScopedStorage(
                downloadId = downloadId,
                url = url,
                fileName = fileName,
                mediaType = mediaType,
                notificationId = notificationId,
                partFile = partFile,
                stateFile = File(partialDir, "$downloadId.hlsstate"),
                refreshedHeaders = refreshedHeaders
            )
        }
        val expectedTotalBytes = inputData.getLong(KEY_EXPECTED_TOTAL_BYTES, -1L)
        // يوتيوب: نطاقات 1MiB متسلسلة (الطلب الكامل
        // والنطاق الكبير 403 — انظر GOOGLE_VIDEO_CHUNK_BYTES).
        if (isGoogleVideoUrl(url)) {
            return downloadGoogleVideoChunked(
                downloadId = downloadId, url = url,
                fileName = fileName, mediaType = mediaType,
                notificationId = notificationId, partFile = partFile,
                expectedTotalBytes = expectedTotalBytes,
                refreshedHeaders = refreshedHeaders
            )
        }
        val segStateFile = File(partialDir, "$downloadId.segstate")
        // الجولة 2: ملف كبير يدعم Range → اتصالات متوازية
        // مع استئناف لكل جزء؛ أي تعذر يعود للمسار الأحادي.
        val segmented = downloadSegmentedIfPossible(
            downloadId = downloadId,
            url = url, fileName = fileName, mediaType = mediaType,
            notificationId = notificationId, partFile = partFile,
            stateFile = segStateFile,
            refreshedHeaders = refreshedHeaders
        )
        if (segmented != null) return segmented

        // الجولة 12 (حزمة B): المسار الأحادي بتحقق كامل —
        // لا إلحاق إلا بـ 206 يبدأ من حيث توقف الجزئي
        // ويطابق الحجم المعلن، و416 بجزئي مكتمل الحجم
        // يُعتمد مكتملاً، وحجم نهائي مخالف للمعلن لا
        // يُحفَظ «مكتملاً» أبداً. ردّ لا يُوثق به → رمي
        // الجزئي وطلب من الصفر مرة واحدة بصدق.
        val client = sharedDownloadClient

        var freshRestartCount = 0
        var transientRetries = 0
        while (true) {
            if (isStopped) {
                return DownloadOutcome("", if (partFile.exists()) partFile.length() else 0L, mediaType)
            }
            // جزئي مجزّأ (حالة أجزاء موجودة) ملف مُسبق
            // الحجم لا يُستأنف أحادياً — يُكتب فوقه من الصفر
            // وتُحذف حالته عند الحفظ فلا تبقى يتيمة.
            val existingBytes = if (freshRestartCount == 0 && partFile.exists() && !segStateFile.exists()) {
                partFile.length()
            } else 0L

            // مطابقة User-Agent مع العميل الذي استخرج
            // الرابط (خصوصاً YouTube وokcdn)، وReferer
            // منصة تحجب الربط الساخن (Imgur مثبت حياً) —
            // أو الترويسات المجدَّدة بعد 403 (دفعة 5).
            val requestBuilder = applyDownloadHeaders(
                Request.Builder().url(url),
                url, mediaType, refreshedHeaders
            )
            if (existingBytes > 0L) {
                requestBuilder.header("Range", "bytes=$existingBytes-")
            }

            val outcome: DownloadOutcome? = try {
                val response = client.newCall(requestBuilder.build()).execute()
                // null = ردّ استئناف غير موثوق: رُمِي الجزئي
                // ويُعاد الطلب من الصفر (مرة واحدة).
                response.use { resp ->
                    val contentType = resp.header("Content-Type")?.substringBefore(";")?.trim()
                    val verdict = resumeRangeVerdict(
                        resp.code, resp.header("Content-Range"),
                        existingBytes, expectedTotalBytes
                    )
                    if (verdict == ResumeRangeVerdict.COMPLETE_ALREADY) {
                        // جزئي مكتمل الحجم قُتل قبل حفظه: يُعتمد
                        // مكتملاً الآن بدل 416 في كل استئناف.
                        val resolvedMime = resolveMimeType(contentType, fileName, mediaType)
                        val savedUri = saveUnlessDeleted(downloadId, partFile, fileName, resolvedMime)
                        DownloadPartGuard.deletePartialFiles(partialDir, downloadId)
                        return DownloadOutcome(savedUri, existingBytes, resolvedMime)
                    }
                    if (verdict == ResumeRangeVerdict.RESTART_FRESH && existingBytes > 0L) {
                        freshRestartCount++
                        if (freshRestartCount >= 2) {
                            throw IllegalStateException("تعذر استئناف التحميل من حيث توقف — أعد المحاولة")
                        }
                        DownloadPartGuard.deletePartialFiles(partialDir, downloadId)
                        return@use null
                    }
                    if (!resp.isSuccessful && resp.code != 206) {
                        if (isTransientHttpCode(resp.code)) {
                            throw TransientHttpException(resp.code)
                        }
                        throw HttpStatusException(resp.code)
                    }

                val body = resp.body ?: throw IllegalStateException("لا توجد بيانات في الاستجابة")
                if (isHlsContentType(contentType)) {
                    throw HlsPlaylistSignal()
                }
                if (contentType != null && contentType.startsWith("text/html", ignoreCase = true)) {
                    throw IllegalStateException("الرابط يشير إلى صفحة ويب وليس ملف وسائط مباشر")
                }

                val append = verdict == ResumeRangeVerdict.APPEND
                val offsetBytes = if (append) existingBytes else 0L
                val bodyLength = body.contentLength()
                val rangeTotal = parseContentRange(resp.header("Content-Range"))
                    ?.total?.takeIf { it > 0L }
                val totalBytes = when {
                    rangeTotal != null -> rangeTotal
                    bodyLength > 0 -> offsetBytes + bodyLength
                    else -> -1L
                }
                val resolvedMime = resolveMimeType(contentType, fileName, mediaType)

                val buffer = ByteArray(16 * 1024)
                var bytesRead: Int
                var totalBytesRead = offsetBytes
                var receivedThisResponse = 0L
                var lastUpdateMs = System.currentTimeMillis()
                var lastBytesSnapshot = totalBytesRead
                var lastStallCheckMs = lastUpdateMs
                var lastStallBytes = totalBytesRead

                // الجولة 34: تقدم ابتدائي فور معرفة
                // الحجم — الواجهة كانت تبقى 0% و0B
                // حتى أول نشر بعد 400ms من القراءة،
                // وأطول إن تأخر أول بايت.
                publishProgress(
                    notificationId = notificationId,
                    progress = if (totalBytes > 0) {
                        ((totalBytesRead * 100L) / totalBytes)
                            .toInt().coerceIn(0, 100)
                    } else {
                        0
                    },
                    indeterminate = totalBytes <= 0,
                    bytesRead = totalBytesRead,
                    totalBytes = totalBytes,
                    speedBps = 0L,
                    fileName = fileName
                )

                body.byteStream().use { input ->
                    FileOutputStream(partFile, append).use { output ->
                        var htmlChecked = false
                        while (input.read(buffer).also { bytesRead = it } != -1) {
                            if (isStopped) {
                                output.flush()
                                return DownloadOutcome("", totalBytesRead, resolvedMime)
                            }
                            if (!htmlChecked && offsetBytes == 0L) {
                                htmlChecked = true
                                if (looksLikeHlsPlaylist(
                                        buffer.copyOf(bytesRead)
                                    )
                                ) {
                                    throw HlsPlaylistSignal()
                                }
                                if (looksLikeHtml(buffer.copyOf(bytesRead))) {
                                    throw IllegalStateException("الرابط يشير إلى صفحة ويب وليس ملف وسائط مباشر")
                                }
                            }
                            output.write(buffer, 0, bytesRead)
                            totalBytesRead += bytesRead
                            receivedThisResponse += bytesRead

                            val now = System.currentTimeMillis()
                            val elapsed = now - lastUpdateMs
                            if (isDownloadStalled(now, lastStallCheckMs, totalBytesRead - lastStallBytes)) {
                                output.flush()
                                throw java.net.SocketTimeoutException("توقف التحميل — يمكنك استئنافه")
                            }
                            if (now - lastStallCheckMs >= DownloadWorker.STALL_CHECK_WINDOW_MS) {
                                lastStallCheckMs = now
                                lastStallBytes = totalBytesRead
                            }
                            if (elapsed >= 400L) {
                                val deltaBytes = totalBytesRead - lastBytesSnapshot
                                val speedBps = if (elapsed > 0) (deltaBytes * 1000L) / elapsed else 0L
                                val progressPct = if (totalBytes > 0) {
                                    ((totalBytesRead * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                } else 0

                                publishProgress(
                                    notificationId = notificationId,
                                    progress = progressPct,
                                    indeterminate = totalBytes <= 0,
                                    bytesRead = totalBytesRead,
                                    totalBytes = totalBytes,
                                    speedBps = speedBps,
                                    fileName = fileName
                                )

                                lastUpdateMs = now
                                lastBytesSnapshot = totalBytesRead
                            }
                        }
                        output.flush()
                    }
                }

                if (isStopped) {
                    return DownloadOutcome("", totalBytesRead, resolvedMime)
                }

                // حجم نهائي مخالف للمعلن (جسم مقطوع بترميز
                // chunked أو زائد) لا يُحفَظ مكتملاً —
                // الجزئي يبقى والاستئناف يكمل أو يبدأ نظيفاً.
                if (bodyLength > 0L && receivedThisResponse != bodyLength) {
                    throw java.io.IOException("توقف التحميل — يمكنك استئنافه")
                }
                if (totalBytes > 0L && totalBytesRead != totalBytes) {
                    throw java.io.IOException("توقف التحميل — يمكنك استئنافه")
                }
                if (partFile.length() != totalBytesRead) {
                    throw IllegalStateException("توقف التحميل — يمكنك استئنافه")
                }

                val savedUri = saveUnlessDeleted(downloadId, partFile, fileName, resolvedMime)
                DownloadPartGuard.deletePartialFiles(partialDir, downloadId)
                DownloadOutcome(savedUri, totalBytesRead, resolvedMime)
                }
            } catch (e: java.io.IOException) {
                if (isStopped || transientRetries >= INLINE_MAX_RETRIES) throw e
                transientRetries++
                try {
                    Thread.sleep(1_200L * transientRetries)
                } catch (_: InterruptedException) {
                    throw e
                }
                null
            }
            if (outcome != null) return outcome
        }
    }

    /**
     * تنزيل googlevideo بنطاقات 1MiB متسلسلة مع استئناف
     * من الجزئي القائم وتقدم حي. 403/410 يصعدان
     * HttpStatusException لمسار تجديد الترويسات/إعادة
     * الاستخراج القائم، والجزئي يبقى فيستأنف من حيث وقف.
     */
    private fun downloadGoogleVideoChunked(
        downloadId: String,
        url: String,
        fileName: String,
        mediaType: String,
        notificationId: Int,
        partFile: File,
        expectedTotalBytes: Long,
        refreshedHeaders: Boolean
    ): DownloadOutcome {
        val client = sharedDownloadClient
        fun rangeRequest(start: Long, end: Long): Request =
            applyDownloadHeaders(
                Request.Builder().url(url), url, mediaType, refreshedHeaders
            ).header("Range", "bytes=$start-$end").build()

        var totalBytes = expectedTotalBytes
        var contentType: String? = null
        if (totalBytes <= 0L) {
            client.newCall(rangeRequest(0L, 0L)).execute().use { resp ->
                if (resp.code == 403 || resp.code == 410) {
                    throw HttpStatusException(resp.code)
                }
                val range = parseContentRange(resp.header("Content-Range"))
                if (resp.code != 206 || range == null || range.total <= 0L) {
                    throw IllegalStateException("تعذر معرفة حجم ملف يوتيوب — أعد المحاولة")
                }
                totalBytes = range.total
                contentType = resp.header("Content-Type")
                    ?.substringBefore(";")?.trim()
            }
        }
        if (partFile.exists() && partFile.length() > totalBytes) {
            partFile.delete()
        }
        var offset = if (partFile.exists()) partFile.length() else 0L
        val resolvedMime = resolveMimeType(contentType, fileName, mediaType)
        publishProgress(
            notificationId, ((offset * 100L) / totalBytes).toInt().coerceIn(0, 100),
            false, offset, totalBytes, 0L, fileName
        )
        var lastUpdateMs = System.currentTimeMillis()
        var lastBytes = offset
        while (true) {
            val end = googleVideoChunkEnd(offset, totalBytes) ?: break
            if (isStopped) return DownloadOutcome("", offset, resolvedMime)
            var retries = 0
            while (true) {
                try {
                    client.newCall(rangeRequest(offset, end)).execute().use { resp ->
                        if (resp.code == 403 || resp.code == 410) {
                            throw HttpStatusException(resp.code)
                        }
                        val range = parseContentRange(resp.header("Content-Range"))
                        if (resp.code != 206 || range == null ||
                            range.start != offset || range.endInclusive != end
                        ) {
                            throw IllegalStateException(
                                "ردّ خادم يوتيوب بنطاق غير متوقع — أعد المحاولة"
                            )
                        }
                        val body = resp.body
                            ?: throw IllegalStateException("لا توجد بيانات في الاستجابة")
                        val bytes = body.bytes()
                        if (bytes.size.toLong() != end - offset + 1) {
                            throw java.io.IOException("توقف التحميل — يمكنك استئنافه")
                        }
                        FileOutputStream(partFile, offset > 0L).use { it.write(bytes) }
                    }
                    break
                } catch (e: java.io.IOException) {
                    if (isStopped || retries >= INLINE_MAX_RETRIES) throw e
                    retries++
                    try {
                        Thread.sleep(1_200L * retries)
                    } catch (_: InterruptedException) {
                        throw e
                    }
                }
            }
            offset = end + 1
            val now = System.currentTimeMillis()
            if (now - lastUpdateMs >= 400L || offset >= totalBytes) {
                val speed = if (now > lastUpdateMs) {
                    (offset - lastBytes) * 1000L / (now - lastUpdateMs)
                } else 0L
                publishProgress(
                    notificationId,
                    ((offset * 100L) / totalBytes).toInt().coerceIn(0, 100),
                    false, offset, totalBytes, speed, fileName
                )
                lastUpdateMs = now
                lastBytes = offset
            }
        }
        if (partFile.length() != totalBytes) {
            throw IllegalStateException("توقف التحميل — يمكنك استئنافه")
        }
        val savedUri = saveUnlessDeleted(downloadId, partFile, fileName, resolvedMime)
        DownloadPartGuard.deletePartialFiles(partFile.parentFile!!, downloadId)
        return DownloadOutcome(savedUri, totalBytes, resolvedMime)
    }

    /**
     * الجولة 2 — تعدد الاتصالات: فحص Range بطلب بايت واحد؛
     * إن رد الخادم 206 بحجم كلي ≥ الحد قُسّم الملف أجزاء
     * تُنزَّل متوازية في .part واحد، وتقدّم كل جزء في ملف
     * حالة جانبي فيستأنف كل جزء من حيث توقف. الفحص الفاشل
     * أو الحجم الصغير → null والمسار الأحادي القائم. بعد
     * بدء الكتابة لا تراجع صامت: الخطأ يُرمى والجزئي
     * والحالة يبقيان للاستئناف. لا Accept-Encoding يدوي.
     */
    private fun downloadSegmentedIfPossible(
        downloadId: String,
        url: String,
        fileName: String,
        mediaType: String,
        notificationId: Int,
        partFile: File,
        stateFile: File,
        refreshedHeaders: Boolean = false
    ): DownloadOutcome? {
        val host = extractUrlHost(url)
        if (host != null && (host == "googlevideo.com" || host.endsWith(".googlevideo.com"))) {
            // خوادم YouTube قد ترفض تعدد الاتصالات المتوازية بـ HTTP 403 — المسار الأحادي أكثر ثباتاً.
            return null
        }
        val client = sharedDownloadClient

        val probeBuilder = applyDownloadHeaders(
            Request.Builder().url(url),
            url, mediaType, refreshedHeaders
        ).header("Range", "bytes=0-0")
        val probe = probeBuilder.build()
        // الجولة 12 (حزمة B): فحص النطاق يتحقق من
        // Content-Range نفسه (يبدأ 0 وينتهي 0 وحجم كلي
        // معلن) ويأخذ هوية الملف (ETag/Last-Modified)
        // فلا يكمل ملف آخر بالحجم نفسه على أجزاء غريبة.
        val probeResult = try {
            client.newCall(probe).execute().use { resp ->
                // دفعة 5: 403/410 في الفحص رفض رابط لا
                // «لا تجزئة» — يُرمى مكتوباً فيُجدَّد
                // الطلب/يُعاد استخراج الأصل بدل طلب
                // أحادي محكوم عليه بالرفض نفسه.
                if (resp.code == 403 || resp.code == 410) {
                    throw HttpStatusException(resp.code)
                }
                if (resp.code != 206) return null
                val range = parseContentRange(resp.header("Content-Range"))
                    ?: return null
                if (range.start != 0L || range.endInclusive != 0L || range.total <= 0L) {
                    return null
                }
                Triple(
                    range.total,
                    resp.header("Content-Type")?.substringBefore(";")?.trim(),
                    downloadFileIdentity(
                        resp.header("ETag"), resp.header("Last-Modified")
                    )
                )
            }
        } catch (e: HttpStatusException) {
            throw e
        } catch (_: Exception) {
            return null
        }
        val (totalBytes, contentType, fileIdentity) = probeResult
        if (totalBytes < SEGMENTED_MIN_BYTES) return null
        if (contentType != null && contentType.startsWith("text/html", ignoreCase = true)) {
            return null
        }
        // قائمة HLS بنوعها لا تُجزَّأ — المسار الأحادي
        // يكشفها ويحوّلها لمسار HLS.
        if (isHlsContentType(contentType)) return null
        val resolvedMime = resolveMimeType(contentType, fileName, mediaType)
        val chunks = planDownloadChunks(totalBytes)
        // البند 3004: بقية مؤقت من قتل عملية وسط كتابة
        // حالة سابقة تُكنَس قبل القراءة — الحالة نفسها
        // إما سابقة كاملة أو جديدة كاملة بفضل الذرية.
        cleanupDownloadStateTemp(stateFile)
        val saved = SegmentedState.decode(
            runCatching { stateFile.readText() }.getOrNull()
        )
        val resumed = resumableSegmentedState(saved, totalBytes, chunks, fileIdentity)
            ?.takeIf { partFile.exists() && partFile.length() == totalBytes }
        val done = LongArray(chunks.size) {
            resumed?.downloadedPerChunk?.get(it) ?: 0L
        }
        java.io.RandomAccessFile(partFile, "rw").use { raf ->
            if (resumed == null) raf.setLength(totalBytes)
        }
        val doneLock = Any()
        fun persistState() {
            synchronized(doneLock) {
                // البند 3004: كتابة ذرية (مؤقت+fsync+
                // rename) — قتل العملية وسطها يبقي
                // الحالة السابقة فلا تضيع الاستئنافة.
                writeDownloadStateAtomically(
                    stateFile,
                    SegmentedState(totalBytes, done.toList(), fileIdentity).encode()
                )
            }
        }
        persistState()
        // الجولة 34: تقدم ابتدائي (المستأنف منه
        // خاصة) قبل بدء الخيوط لا بعد أول 400ms.
        publishProgress(
            notificationId = notificationId,
            progress = ((done.sum() * 100L) / totalBytes)
                .toInt().coerceIn(0, 100),
            indeterminate = false,
            bytesRead = done.sum(),
            totalBytes = totalBytes,
            speedBps = 0L,
            fileName = fileName
        )

        val failure = java.util.concurrent.atomic.AtomicReference<Exception?>(null)
        // الجولة 12 (حزمة B): الاتصالات الجارية تُتتبَّع
        // لتُلغى عند التوقف/الفشل — interrupt لا يقطع قراءة
        // OkHttp الحاجبة، وبلا إلغاء قد يبقى خيط يكتب في
        // `.part` بعد خروج العامل وتحرير قفله.
        val activeCalls = java.util.concurrent.ConcurrentLinkedQueue<okhttp3.Call>()
        val threads = chunks.map { chunk ->
            Thread {
                try {
                    var offset = chunk.start + done[chunk.index]
                    var chunkRetries = 0
                    while (offset <= chunk.endInclusive) {
                        if (isStopped) return@Thread
                        val requestBuilder = applyDownloadHeaders(
                            Request.Builder().url(url),
                            url, mediaType, refreshedHeaders
                        ).header(
                            "Range",
                            "bytes=$offset-${chunk.endInclusive}"
                        )
                        val request = requestBuilder.build()
                        val call = client.newCall(request)
                        activeCalls.add(call)
                        try {
                            call.execute().use { resp ->
                                if (resp.code != 206) {
                                    if (isTransientHttpCode(resp.code)) {
                                        throw TransientHttpException(resp.code)
                                    }
                                    throw HttpStatusException(resp.code)
                                }
                                // لا كتابة إلا بنطاق يبدأ عند
                                // الإزاحة المطلوبة وينتهي داخل
                                // الجزء وحجمه الكلي حجم الملف.
                                if (!isValidChunkRange(
                                        resp.header("Content-Range"),
                                        offset, chunk.endInclusive, totalBytes
                                    )
                                ) {
                                    throw IllegalStateException(
                                        "توقف التحميل — يمكنك استئنافه"
                                    )
                                }
                                val input = resp.body?.byteStream()
                                    ?: throw IllegalStateException("لا توجد بيانات في الاستجابة")
                                var receivedThisResponse = 0L
                                java.io.RandomAccessFile(partFile, "rw").use { raf ->
                                    raf.seek(offset)
                                    val buffer = ByteArray(32 * 1024)
                                    while (offset <= chunk.endInclusive) {
                                        if (isStopped) return@Thread
                                        // سقف صارم بحدود الجزء:
                                        // خادم يرسل أكثر من النطاق
                                        // لا يفيض على جزء جاره.
                                        val want = minOf(
                                            buffer.size.toLong(),
                                            chunk.endInclusive - offset + 1
                                        ).toInt()
                                        val read = input.read(buffer, 0, want)
                                        if (read == -1) break
                                        raf.write(buffer, 0, read)
                                        offset += read
                                        receivedThisResponse += read
                                        synchronized(doneLock) {
                                            done[chunk.index] = offset - chunk.start
                                        }
                                    }
                                }
                                if (receivedThisResponse == 0L &&
                                    offset <= chunk.endInclusive && !isStopped
                                ) {
                                    // ردّ فارغ متكرر = حلقة بلا
                                    // تقدم؛ خطأ قابل للاستئناف.
                                    throw java.io.IOException(
                                        "توقف التحميل — يمكنك استئنافه"
                                    )
                                }
                                if (receivedThisResponse > 0L) {
                                    chunkRetries = 0
                                }
                            }
                        } catch (e: java.io.IOException) {
                            if (isStopped || chunkRetries >= INLINE_MAX_RETRIES) throw e
                            chunkRetries++
                            try {
                                Thread.sleep(1_200L * chunkRetries)
                            } catch (_: InterruptedException) {
                                throw e
                            }
                        } finally {
                            activeCalls.remove(call)
                        }
                    }
                } catch (e: Exception) {
                    // إلغاء الاتصال عند التوقف ليس فشلاً جديداً.
                    if (!isStopped) failure.compareAndSet(null, e)
                }
            }.apply { isDaemon = true; start() }
        }

        var lastUpdateMs = System.currentTimeMillis()
        var lastBytesSnapshot = synchronized(doneLock) { done.sum() }
        var lastStallCheckMs = lastUpdateMs
        var lastStallBytes = lastBytesSnapshot
        while (threads.any { it.isAlive }) {
            Thread.sleep(400)
            val now = System.currentTimeMillis()
            val downloaded = synchronized(doneLock) { done.sum() }
            if (isDownloadStalled(now, lastStallCheckMs, downloaded - lastStallBytes)
                && failure.get() == null && !isStopped
            ) {
                failure.compareAndSet(
                    null,
                    java.net.SocketTimeoutException("توقف التحميل — يمكنك استئنافه")
                )
                activeCalls.forEach { it.cancel() }
                break
            }
            if (now - lastStallCheckMs >= STALL_CHECK_WINDOW_MS) {
                lastStallCheckMs = now
                lastStallBytes = downloaded
            }
            val elapsed = now - lastUpdateMs
            if (elapsed >= 400L) {
                val speedBps = ((downloaded - lastBytesSnapshot) * 1000L) / elapsed
                publishProgress(
                    notificationId = notificationId,
                    progress = ((downloaded * 100L) / totalBytes).toInt()
                        .coerceIn(0, 100),
                    indeterminate = false,
                    bytesRead = downloaded,
                    totalBytes = totalBytes,
                    speedBps = speedBps,
                    fileName = fileName
                )
                persistState()
                lastUpdateMs = now
                lastBytesSnapshot = downloaded
            }
            if (isStopped || failure.get() != null) break
        }
        // إلغاء الاتصالات يقطع القراءات الحاجبة، ثم انتظار
        // الخيوط كلها بلا سقف زمني: لا خروج من العامل
        // (وتحرير قفل `.part`) وخيط ما زال يكتب.
        if (isStopped || failure.get() != null) {
            activeCalls.forEach { it.cancel() }
        }
        threads.forEach { it.join() }
        persistState()

        if (isStopped) return DownloadOutcome("", synchronized(doneLock) { done.sum() }, resolvedMime)
        failure.get()?.let { throw it }
        val downloadedTotal = synchronized(doneLock) { done.sum() }
        if (downloadedTotal != totalBytes || partFile.length() != totalBytes) {
            throw IllegalStateException("توقف التحميل — يمكنك استئنافه")
        }
        val savedUri = saveUnlessDeleted(downloadId, partFile, fileName, resolvedMime)
        partFile.delete()
        stateFile.delete()
        cleanupDownloadStateTemp(stateFile)
        return DownloadOutcome(savedUri, totalBytes, resolvedMime)
    }

    /**
     * تنزيل HLS: القائمة الرئيسية تُختار منها درجة
     * بجودة المستخدم (لا الأعلى دائماً — الجولة 14)،
     * ثم خريطة التهيئة والمقاطع بالترتيب في `.part` واحد.
     * المشفَّر والبث المباشر (بلا ENDLIST) ودرجة بصوت
     * منفصل تُرفَض برسائل صادقة. مقاطع BYTERANGE
     * تُنزَّل بنطاقها ويُتحقق من طولها. التقدم بعدد
     * المقاطع. لا Accept-Encoding يدوي (درس Brotli).
     */
    private fun downloadHlsToScopedStorage(
        downloadId: String,
        url: String,
        fileName: String,
        mediaType: String,
        notificationId: Int,
        partFile: File,
        stateFile: File,
        refreshedHeaders: Boolean = false
    ): DownloadOutcome {
        val client = sharedDownloadClient

        // البند 502: يعيد النص والرابط النهائي بعد التوجيه
        // معاً — التحليل في المستويين ضد النهائي.
        fun fetchText(target: String): Pair<String, String> {
            var lastErr: Exception? = null
            repeat(INLINE_MAX_RETRIES + 1) { attempt ->
                try {
                    // دفعة 5: بعد 403 تُجدَّد ترويسات
                    // القائمة أيضاً (Referer الأصل
                    // وsec-fetch وسائط) بلا Accept-Encoding.
                    val headers = if (refreshedHeaders) {
                        downloadRequestHeaders(
                            url = target,
                            originUrl = inputData.getString(
                                KEY_ORIGIN_URL
                            ).orEmpty(),
                            mediaType = runCatching {
                                MediaType.valueOf(mediaType)
                            }.getOrDefault(MediaType.VIDEO),
                            refreshed = true,
                            userAgent = resolveDownloadUserAgent(
                                target
                            ),
                            mediaReferer = mediaRefererForUrl(
                                target
                            )
                        ).toMutableMap()
                    } else {
                        browserRequestHeaders().toMutableMap()
                    }
                    mediaUserAgentForUrl(target)?.let {
                        headers["User-Agent"] = it
                    }
                    mediaRefererForUrl(target)?.let {
                        if (!refreshedHeaders) {
                            headers["Referer"] = it
                        }
                    }
                    return fetchHlsPlaylistText(client, target, headers)
                } catch (e: HlsPlaylistHttpException) {
                    if (!isTransientHttpCode(e.code)) {
                        throw HttpStatusException(e.code)
                    }
                    lastErr = e
                    if (isStopped || attempt >= INLINE_MAX_RETRIES) {
                        throw HttpStatusException(e.code)
                    }
                    try {
                        Thread.sleep(1_200L * (attempt + 1))
                    } catch (_: InterruptedException) {
                        throw e
                    }
                } catch (e: java.io.IOException) {
                    lastErr = e
                    if (isStopped || attempt >= INLINE_MAX_RETRIES) throw e
                    try {
                        Thread.sleep(1_200L * (attempt + 1))
                    } catch (_: InterruptedException) {
                        throw e
                    }
                }
            }
            throw lastErr ?: IllegalStateException("تعذر جلب قائمة البث")
        }

        var playlistUrl = url
        val (masterText, masterFinalUrl) = fetchText(playlistUrl)
        playlistUrl = masterFinalUrl
        var playlist = parseHlsPlaylist(playlistUrl, masterText)
        if (playlist.variants.isNotEmpty()) {
            val chosen = selectHlsVariant(
                playlist.variants,
                inputData.getInt(KEY_HLS_TARGET_HEIGHT, 0),
                playlist.separateAudioGroups
            )!!
            if (hlsVariantNeedsSeparateAudio(playlist, chosen)) {
                throw IllegalStateException(
                    "صوت هذا البث منفصل عن صورته ولا يمكن دمجه هنا — " +
                        "لن يُنزَّل فيديو صامت"
                )
            }
            val (variantText, variantFinalUrl) =
                fetchText(chosen.url)
            playlistUrl = variantFinalUrl
            playlist = parseHlsPlaylist(playlistUrl, variantText)
        }
        if (playlist.encrypted) {
            throw IllegalStateException("هذا البث مشفَّر ولا يمكن تنزيله")
        }
        if (!playlist.hasEndList) {
            // بلا ENDLIST القائمة بث مباشر لم يكتمل —
            // إعلان اكتماله كاذب، فيُرفَض بصدق.
            throw IllegalStateException(
                "هذا بث مباشر لم ينتهِ بعد — أعد المحاولة بعد انتهائه"
            )
        }
        if (playlist.initRangeMalformed) {
            throw IllegalStateException(
                "نطاق تهيئة هذا البث فاسد الصيغة — لن يُنزَّل ملف فاسد"
            )
        }
        val segments = listOfNotNull(
            playlist.initSegment
        ) + playlist.segments
        val segmentUrls = segments.map { segment ->
            if (segment.byteRangeLength > 0) {
                "${segment.url}#range=${segment.byteRangeOffset}" +
                    "+${segment.byteRangeLength}"
            } else {
                segment.url
            }
        }
        if (segments.isEmpty()) {
            throw IllegalStateException("لم أجد مقاطع في قائمة البث")
        }
        // الجولة 2: استئناف من المقطع التالي إن طابقت
        // القائمة الجديدة وبايتات الجزئي الحالة المحفوظة؛
        // غير ذلك بدء نظيف (لا لصق مقاطع من قائمة أخرى).
        // البند 3004: كنس بقية مؤقت كتابة مقتولة قبل
        // قراءة حالة HLS (كما في المسار المجزأ).
        cleanupDownloadStateTemp(stateFile)
        val savedState = HlsResumeState.decode(
            runCatching { stateFile.readText() }.getOrNull()
        )
        // الجولة 12 (حزمة B): هوية القائمة بصمة مسارات
        // مقاطعها — قائمة أخرى بالعدد والبايتات نفسيهما
        // تبدأ نظيفاً بدل لصق مقاطعها.
        val playlistIdentity = hlsPlaylistIdentity(segmentUrls)
        val resumeFrom = hlsResumeFromSegment(
            savedState, segmentUrls.size,
            if (partFile.exists()) partFile.length() else 0L,
            playlistIdentity
        )
        if (resumeFrom == 0 && partFile.exists()) partFile.delete()
        var totalBytesRead = if (resumeFrom > 0) partFile.length() else 0L
        val buffer = ByteArray(16 * 1024)
        // إزاحة النطاق الضمنية: مقطع BYTERANGE بلا بداية
        // يبدأ حيث انتهى نطاق المقطع السابق على الرابط
        // نفسه (مواصفة HLS).
        var nextRangeOffset = 0L
        // الجولة 34: تقدم HLS كان يُنشر عند انتهاء
        // كل مقطع فقط — مقطع واحد كبير (أو قائمة
        // بمقاطع قليلة) يبقي المؤشر 0% و0B طوال
        // التحميل رغم امتلاء الشريط المتحرك.
        // الآن نشر ابتدائي ثم داخل المقطع كل
        // 400ms ببايتات حقيقية، والنسبة بمقاطع
        // مكتملة كما كانت بصدق.
        var lastHlsPublishMs = System.currentTimeMillis()
        publishProgress(
            notificationId = notificationId,
            progress = (resumeFrom * 100 / segmentUrls.size)
                .coerceIn(0, 100),
            indeterminate = false,
            bytesRead = totalBytesRead,
            totalBytes = -1L,
            speedBps = 0L,
            fileName = fileName
        )
        FileOutputStream(partFile, resumeFrom > 0).use { output ->
            for ((index, segment) in segments.withIndex()) {
                val rangeStart = when {
                    segment.byteRangeLength <= 0 -> -1L
                    segment.byteRangeOffset >= 0 -> segment.byteRangeOffset
                    else -> nextRangeOffset
                }
                if (segment.byteRangeLength > 0) {
                    nextRangeOffset = rangeStart + segment.byteRangeLength
                }
                if (index < resumeFrom) continue
                if (isStopped) {
                    output.flush()
                    return DownloadOutcome("", totalBytesRead, "application/octet-stream")
                }
                val builder = Request.Builder().url(segment.url)
                if (refreshedHeaders) {
                    // دفعة 5: مقاطع بترويسات مجدَّدة بعد 403.
                    applyDownloadHeaders(
                        builder, segment.url, mediaType, true
                    )
                } else {
                    for ((name, value) in browserRequestHeaders()) {
                        builder.header(name, value)
                    }
                    mediaUserAgentForUrl(segment.url)?.let {
                        builder.header("User-Agent", it)
                    }
                    mediaRefererForUrl(segment.url)?.let {
                        builder.header("Referer", it)
                    }
                }
                if (segment.byteRangeLength > 0) {
                    builder.header(
                        "Range",
                        "bytes=$rangeStart-" +
                            "${rangeStart + segment.byteRangeLength - 1}"
                    )
                }
                val response = client.newCall(builder.get().build()).execute()
                var segmentBytes = 0L
                response.use { resp ->
                    // دفعة 5: 403/410 مقطع رفض رابط يُستردّ
                    // بتجديد/إعادة استخراج لا «توقف» عام.
                    if (resp.code == 403 || resp.code == 410) {
                        throw HttpStatusException(resp.code)
                    }
                    if (segment.byteRangeLength > 0 && resp.code != 206) {
                        // خادم تجاهل النطاق وأرسل الملف كاملاً:
                        // لصقه يكرر المحتوى — خطأ قابل
                        // للاستئناف لا ملف فاسد مكتمل.
                        throw IllegalStateException(
                            "توقف التحميل — يمكنك استئنافه"
                        )
                    }
                    if (!resp.isSuccessful && resp.code != 206) {
                        if (isTransientHttpCode(resp.code)) {
                            throw TransientHttpException(resp.code)
                        }
                        throw HttpStatusException(resp.code)
                    }
                    val segmentType = resp.header("Content-Type")
                        ?.substringBefore(";")?.trim()
                    if (segmentType != null &&
                        segmentType.startsWith("text/html", ignoreCase = true)
                    ) {
                        throw IllegalStateException(
                            "الرابط يشير إلى صفحة ويب وليس ملف وسائط مباشر"
                        )
                    }
                    val input = resp.body?.byteStream()
                        ?: throw IllegalStateException("لا توجد بيانات في الاستجابة")
                    input.use { stream ->
                        var read: Int
                        while (stream.read(buffer).also { read = it } != -1) {
                            if (isStopped) {
                                output.flush()
                                return DownloadOutcome(
                                    "", totalBytesRead, "application/octet-stream"
                                )
                            }
                            // سقف صارم بطول النطاق: زائد
                            // الخادم لا يفيض في الملف.
                            val allowed = if (segment.byteRangeLength > 0) {
                                minOf(
                                    read.toLong(),
                                    segment.byteRangeLength - segmentBytes
                                ).toInt()
                            } else {
                                read
                            }
                            if (allowed > 0) {
                                output.write(buffer, 0, allowed)
                                totalBytesRead += allowed
                                segmentBytes += allowed
                            }
                            val nowMs = System.currentTimeMillis()
                            if (nowMs - lastHlsPublishMs >= 400L) {
                                lastHlsPublishMs = nowMs
                                publishProgress(
                                    notificationId = notificationId,
                                    progress = (index * 100 /
                                        segmentUrls.size)
                                        .coerceIn(0, 100),
                                    indeterminate = false,
                                    bytesRead = totalBytesRead,
                                    totalBytes = -1L,
                                    speedBps = 0L,
                                    fileName = fileName
                                )
                            }
                            if (segment.byteRangeLength > 0 &&
                                segmentBytes >= segment.byteRangeLength
                            ) {
                                break
                            }
                        }
                    }
                }
                if (segmentBytes == 0L ||
                    (segment.byteRangeLength > 0 &&
                        segmentBytes != segment.byteRangeLength)
                ) {
                    throw java.io.IOException(
                        "توقف التحميل — يمكنك استئنافه"
                    )
                }
                output.flush()
                // البند 3004: حالة HLS ذرية أيضاً
                // (مؤقت+fsync+rename) لا writeText في
                // المكان يضيع الاستئنافة عند قتل العملية.
                writeDownloadStateAtomically(
                    stateFile,
                    HlsResumeState(
                        segmentUrls.size, index + 1, totalBytesRead,
                        playlistIdentity
                    ).encode()
                )
                publishProgress(
                    notificationId = notificationId,
                    progress = ((index + 1) * 100 / segmentUrls.size).coerceIn(0, 100),
                    indeterminate = false,
                    bytesRead = totalBytesRead,
                    totalBytes = -1L,
                    speedBps = 0L,
                    fileName = fileName
                )
            }
            output.flush()
        }
        if (isStopped) {
            return DownloadOutcome("", totalBytesRead, "application/octet-stream")
        }
        val mime = resolveMimeType(null, fileName, mediaType)
        val savedUri = saveUnlessDeleted(downloadId, partFile, fileName, mime)
        partFile.delete()
        stateFile.delete()
        cleanupDownloadStateTemp(stateFile)
        return DownloadOutcome(savedUri, totalBytesRead, mime)
    }

    /**
     * الجولة 12 (حزمة B): لا حفظ نهائي لتنزيل حذفه
     * المستخدم أثناء عمل العامل — شاهد الحذف يُفحص لحظة
     * الحفظ، والجزئي يُحذف بدل أن يبقى يتيماً. يُستدعى
     * وقفل `.part` ممسوك.
     */
    private fun saveUnlessDeleted(
        downloadId: String,
        partFile: File,
        fileName: String,
        mimeType: String
    ): String {
        if (DownloadPartGuard.isDeleted(downloadId)) {
            DownloadPartGuard.deletePartialFiles(partFile.parentFile!!, downloadId)
            throw IllegalStateException("حُذف التحميل")
        }
        val savedUri = saveFileToDownloads(partFile, fileName, mimeType)
        if (DownloadPartGuard.isDeleted(downloadId)) {
            // حُذف أثناء النسخ النهائي نفسه: الملف المحفوظ
            // يُزال بدل أن يبقى يتيماً في التنزيلات.
            runCatching {
                applicationContext.contentResolver.delete(
                    Uri.parse(savedUri), null, null
                )
            }
            runCatching {
                val uri = Uri.parse(savedUri)
                if (uri.scheme == "file") uri.path?.let { File(it).delete() }
            }
            DownloadPartGuard.deletePartialFiles(partFile.parentFile!!, downloadId)
            throw IllegalStateException("حُذف التحميل")
        }
        return savedUri
    }

    private fun saveFileToDownloads(sourceFile: File, fileName: String, mimeType: String): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = applicationContext.contentResolver
            val contentValues = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/MediaPlayer")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }

            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, contentValues)
                ?: throw IllegalStateException("تعذر إنشاء الملف في مجلد التنزيلات")

            try {
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(sourceFile).use { input ->
                        input.copyTo(out)
                    }
                } ?: throw IllegalStateException("تعذر فتح مسار الحفظ")

                contentValues.clear()
                contentValues.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, contentValues, null, null)
                return uri.toString()
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
        } else {
            @Suppress("DEPRECATION")
            val publicDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val targetDir = File(publicDir, "MediaPlayer")
            val destDir = try {
                if (!targetDir.exists()) targetDir.mkdirs()
                if (targetDir.canWrite()) targetDir else {
                    applicationContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                        ?: applicationContext.filesDir
                }
            } catch (_: Exception) {
                applicationContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                    ?: applicationContext.filesDir
            }
            if (!destDir.exists()) destDir.mkdirs()
            val targetFile = File(destDir, fileName)
            FileInputStream(sourceFile).use { input ->
                FileOutputStream(targetFile).use { output ->
                    input.copyTo(output)
                }
            }
            return Uri.fromFile(targetFile).toString()
        }
    }

    private fun publishProgress(
        notificationId: Int,
        progress: Int,
        indeterminate: Boolean,
        bytesRead: Long,
        totalBytes: Long,
        speedBps: Long,
        fileName: String
    ) {
        setProgressAsync(
            workDataOf(
                PROGRESS to progress,
                KEY_BYTES_READ to bytesRead,
                KEY_TOTAL_BYTES to totalBytes,
                KEY_SPEED_BPS to speedBps
            )
        )

        val sizeText = if (totalBytes > 0) {
            "${formatBytes(bytesRead)} / ${formatBytes(totalBytes)}"
        } else {
            formatBytes(bytesRead)
        }
        val speedText = if (speedBps > 0) " • ${formatBytes(speedBps)}/ث" else ""
        val pctText = if (!indeterminate) "$progress% • " else ""
        val subtitle = "$pctText$sizeText$speedText"

        try {
            notificationManager.notify(
                notificationId,
                buildProgressNotification(notificationId, progress, indeterminate, fileName, subtitle)
            )
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS denied on Android 13+; continue download silently
        }
    }

    private fun createForegroundInfo(
        notificationId: Int,
        progress: Int,
        indeterminate: Boolean,
        fileName: String,
        subtitle: String
    ): ForegroundInfo {
        val notification = buildProgressNotification(notificationId, progress, indeterminate, fileName, subtitle)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                notificationId,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }

    private fun buildProgressNotification(
        notificationId: Int,
        progress: Int,
        indeterminate: Boolean,
        fileName: String,
        subtitle: String
    ): android.app.Notification {
        // الجولة 14 (تدقيق P1): «إيقاف مؤقت» بصدق لا
        // «إلغاء» — المستقبِل يضبط علم الإيقاف ثم يلغي
        // العمل، فالجزئي محفوظ والعنصر PAUSED قابل
        // للاستئناف لا عالقاً «يُحمَّل».
        val pauseIntent = Intent(
            applicationContext, DownloadPauseReceiver::class.java
        ).apply {
            data = Uri.parse("awplayer://pause/$currentDownloadId")
            putExtra(EXTRA_DOWNLOAD_ID, currentDownloadId)
        }
        val pausePendingIntent = PendingIntent.getBroadcast(
            applicationContext,
            notificationId,
            pauseIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(
            applicationContext, CHANNEL_PROGRESS_ID
        )
            .setContentTitle("جاري تحميل: $fileName")
            .setContentText(subtitle)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, progress, indeterminate)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(
                android.R.drawable.ic_media_pause,
                "إيقاف مؤقت",
                pausePendingIntent
            )
            .build()
    }

    private fun createChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val progressChannel = NotificationChannel(
                CHANNEL_PROGRESS_ID,
                applicationContext.getString(R.string.download_notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "إشعارات تقدم التحميل المباشر"
            }

            val completeChannel = NotificationChannel(
                CHANNEL_COMPLETE_ID,
                applicationContext.getString(R.string.download_complete_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "تنبيهات اكتمال أو تعذر التحميل"
            }

            notificationManager.createNotificationChannel(progressChannel)
            notificationManager.createNotificationChannel(completeChannel)
        }
    }

    // البند 132 (v1.0.8): تفويض إلى المصدر الواحد
    // (resolveMimeTypeForFile في MediaClassification.kt) — الخريطة
    // الكاملة للامتدادات/الأنواع تعيش هناك، فلا تنحرف نسختان أبداً.
    // السلوك نفسه: نوع الخادم أولاً، ثم نوع الامتداد، ثم احتياطي
    // حسب نوع الوسائط. التوقيع بقي كما هو لأن الاستدعاء يمرّر
    // mediaType سلسلة نصية (MediaType.AUDIO.name).
    private fun resolveMimeType(serverMime: String?, fileName: String, mediaType: String): String {
        val type = runCatching { MediaType.valueOf(mediaType) }.getOrDefault(MediaType.VIDEO)
        return resolveMimeTypeForFile(fileName, serverMime, type)
    }

    private fun formatBytes(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024) return String.format(Locale.US, "%.2f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.US, "%.2f GB", gb)
    }
}

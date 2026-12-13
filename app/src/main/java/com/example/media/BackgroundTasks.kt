package com.example.media

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * الجولة 21 (حزمة F) — قاعدة علي 2026-12-13 14:32:
 * «كل عملية طويلة تعمل في الخلفية ولا تتوقف بخروجه من
 * التطبيق أو الشاشة» (مسح بصمة الصوت، مزامنة المجلدات،
 * الاستيراد، التجميع، النسخ الاحتياطي، التحميل، التحديث).
 *
 * قبل هذه الجولة كانت العمليات الطويلة داخل التطبيق
 * (استيراد/مزامنة/مسح MediaStore/نسخ احتياطي/أغلفة/
 * تجميع/معالجة ما بعد التحميل) كوروتينات في
 * `viewModelScope`: مغادرة الشاشة تبقيها، لكن إغلاق
 * التطبيق (مسح من الأخيرة) يلغي النطاق فتموت العملية
 * في المنتصف بلا إشعار ولا استئناف.
 *
 * البنية هنا على نمط التطبيق القائم (DownloadWorker:
 * عمل معجَّل + خدمة أمامية + إشعار تقدم):
 * - [BackgroundTasks] مشغّل بنطاق التطبيق (لا الشاشة ولا
 *   الـViewModel) بسجل مهام جارية وتقدم لكل مهمة.
 * - [BackgroundTaskService] خدمة أمامية `dataSync`
 *   تعيش ما دامت مهمة جارية، بإشعار تقدم واحد يسمّي
 *   العمليات الجارية ونسبتها — فلا يقتل النظام العملية
 *   عند الخروج أو إطفاء الشاشة، ويرى المستخدم التقدم.
 * - مهمة قابلة لإعادة التنفيذ بأمان (استيراد/مسح/نسخ
 *   احتياطي…) تُسجَّل في [PendingBackgroundTask] قبل
 *   بدئها وتُمحى عند انتهائها؛ إن ماتت العملية رغم
 *   الخدمة (قتل قسري/إعادة تشغيل) أعاد الـViewModel
 *   إطلاقها عند الإقلاع التالي من السجل نفسه.
 *
 * حدود صادقة: إعادة التنفيذ من البداية لا من نقطة
 * توقف داخلية — العمليات المسجلة كلها idempotent
 * (دمج بلا تكرار/استبدال كامل/مسح يضيف الجديد فقط)
 * فالإعادة آمنة. ما له نقطة استئناف حقيقية يبقى على
 * عامله الخاص: التحميل (.part + Range) ومسح البصمة
 * (كل مقطع محفوظ فوراً) وتنزيل التحديث (.part + Range).
 */

/** مهمة طويلة جارية كما يعرضها إشعار التقدم. */
data class BackgroundTaskInfo(
    val id: String,
    val title: String,
    /** ما أُنجز حتى الآن؛ [total] <= 0 = تقدم غير محدد. */
    val done: Int = 0,
    val total: Int = 0
) {
    /** نسبة 0..100 أو null لتقدم غير محدد (درز نقي). */
    val percent: Int?
        get() = backgroundTaskPercent(done, total)
}

/** نسبة تقدم مهمة 0..100، أو null إن كان الإجمالي مجهولاً. */
internal fun backgroundTaskPercent(done: Int, total: Int): Int? =
    if (total > 0) {
        ((done.coerceIn(0, total).toLong() * 100) / total).toInt()
    } else {
        null
    }

/**
 * سطر إشعار التقدم: مهمة واحدة باسمها ونسبتها، وعدة
 * مهام بأسمائها (درز نقي مختبَر).
 */
internal fun backgroundTasksNotificationText(
    tasks: List<BackgroundTaskInfo>
): String = when {
    tasks.isEmpty() -> "جارٍ العمل في الخلفية…"
    tasks.size == 1 -> {
        val task = tasks.first()
        val percent = task.percent
        if (percent != null) {
            "${task.title}… $percent% (${task.done} من ${task.total})"
        } else {
            "${task.title}…"
        }
    }
    else -> tasks.joinToString("، ") { task ->
        val percent = task.percent
        if (percent != null) "${task.title} $percent%" else task.title
    }
}

/**
 * وصف مهمة قابلة لإعادة الإطلاق بعد موت العملية:
 * نوعها ومعاملاتها النصية (روابط SAF/معرّفات) فقط —
 * لا حالة واجهة. الترميز سطر واحد بفواصل محارف
 * تحكم لا تظهر في الروابط المرمّزة.
 */
data class PendingBackgroundTask(
    val kind: String,
    val params: List<String> = emptyList()
) {
    fun encode(): String =
        (listOf(kind) + params).joinToString(FIELD_SEPARATOR)

    companion object {
        private const val FIELD_SEPARATOR = "\u0001"

        fun decode(encoded: String): PendingBackgroundTask? {
            val parts = encoded.split(FIELD_SEPARATOR)
            val kind = parts.firstOrNull()?.takeIf { it.isNotBlank() }
                ?: return null
            return PendingBackgroundTask(kind, parts.drop(1))
        }
    }
}

object BackgroundTasks {

    /** قناة إشعار تقدم العمليات الخلفية. */
    const val CHANNEL_ID = "background_tasks_channel"
    const val NOTIFICATION_ID = 1200

    private const val PREFS_NAME = "background_tasks_prefs"
    private const val KEY_PENDING = "pending_tasks"

    /**
     * نطاق التطبيق: يعيش بعمر العملية لا بعمر شاشة أو
     * ViewModel — مغادرة الواجهة لا تلغي شيئاً هنا.
     */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val jobs = ConcurrentHashMap<String, Job>()
    private val _tasks = MutableStateFlow<List<BackgroundTaskInfo>>(emptyList())
    val tasks: StateFlow<List<BackgroundTaskInfo>> = _tasks.asStateFlow()

    /** هل مهمة بهذا المعرّف جارية الآن؟ */
    fun isRunning(id: String): Boolean = jobs[id]?.isActive == true

    /**
     * إطلاق مهمة طويلة في الخلفية: خدمة أمامية بإشعار
     * تقدم طوال جريانها، و[pending] (إن وُجد) يُسجَّل
     * قبل البدء ليُعاد إطلاقه بعد موت العملية ويُمحى
     * عند الانتهاء. مهمة جارية بالمعرّف نفسه لا تُكرَّر
     * — يعاد عملها الجاري نفسه.
     *
     * [block] يتلقى دالة إبلاغ تقدم (أُنجز، الإجمالي).
     */
    fun launch(
        context: Context,
        id: String,
        title: String,
        pending: PendingBackgroundTask? = null,
        dispatcher: CoroutineDispatcher = Dispatchers.IO,
        block: suspend CoroutineScope.(report: (done: Int, total: Int) -> Unit) -> Unit
    ): Job {
        val app = context.applicationContext
        // الفحص والتسجيل ذريان: إطلاقان متزامنان
        // بالمعرّف نفسه لا يبدآن مهمتين.
        synchronized(jobs) {
            jobs[id]?.takeIf { it.isActive }?.let { return it }
            if (pending != null) recordPending(app, pending)
            updateTasks { it.filterNot { task -> task.id == id } +
                BackgroundTaskInfo(id, title) }
            startService(app)
            lateinit var job: Job
            job = scope.launch(dispatcher) {
                // الجولة 24 (حزمة D): سجل الاستئناف يُمحى
                // عند النجاح أو إلغاء صريح فقط — فشل
                // غير متوقع كان يمحوه فيضيع الاستئناف
                // نهائياً رغم أن العملية idempotent
                // وإعادتها عند الإقلاع التالي آمنة.
                // حدّ صادق: مهمة تفشل دائماً تُعاد عند
                // كل إقلاع حتى تنجح أو يلغيها المستخدم
                // من إشعارها/شاشتها — لا عدّاد محاولات.
                var clearRecord = false
                try {
                    block { done, total ->
                        updateTasks { current ->
                            current.map { task ->
                                if (task.id == id) {
                                    task.copy(done = done, total = total)
                                } else {
                                    task
                                }
                            }
                        }
                    }
                    clearRecord = true
                } catch (e: kotlinx.coroutines.CancellationException) {
                    clearRecord = true
                    throw e
                } finally {
                    // إزالة عملنا نحن فقط — مهمة أحدث
                    // بالمعرّف نفسه لا تُمحى بخروجنا.
                    synchronized(jobs) {
                        if (jobs[id] === job) jobs.remove(id)
                    }
                    if (pending != null && clearRecord) {
                        clearPending(app, pending)
                    }
                    updateTasks { it.filterNot { task -> task.id == id } }
                    if (_tasks.value.isEmpty()) stopService(app)
                }
            }
            jobs[id] = job
            return job
        }
    }

    /**
     * عمل قصير/كسول بنطاق التطبيق بلا خدمة أمامية ولا
     * إشعار (مصغّر فيديو عند العرض مثلاً): ينجو من
     * مغادرة الشاشة، وإن ماتت العملية أُعيد توليده
     * كسولاً عند الحاجة — لا يستحق إشعاراً دائماً.
     */
    fun launchDetached(
        dispatcher: CoroutineDispatcher = Dispatchers.IO,
        block: suspend CoroutineScope.() -> Unit
    ): Job = scope.launch(dispatcher) { block() }

    /** إلغاء مهمة جارية بمعرّفها (إيقاف صريح من المستخدم). */
    fun cancel(id: String) {
        jobs[id]?.cancel()
    }

    private fun updateTasks(
        transform: (List<BackgroundTaskInfo>) -> List<BackgroundTaskInfo>
    ) {
        synchronized(_tasks) { _tasks.value = transform(_tasks.value) }
    }

    private fun startService(context: Context) {
        try {
            ContextCompat.startForegroundService(
                context,
                Intent(context, BackgroundTaskService::class.java)
            )
        } catch (_: Exception) {
            // بدء خدمة أمامية من الخلفية قد يرفضه النظام
            // (قيود أندرويد 12+): المهمة تستمر في نطاق
            // التطبيق على أي حال — أضعف من الخدمة لكنها
            // لا تموت بمغادرة الشاشة كما قبل.
        }
    }

    private fun stopService(context: Context) {
        runCatching {
            context.stopService(
                Intent(context, BackgroundTaskService::class.java)
            )
        }
    }

    // ---- سجل الاستئناف بعد موت العملية ----

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /**
     * الجولة 24 (حزمة D، صيد أخطاء): قفل واحد لقراءة/
     * تعديل/كتابة سجل الاستئناف — مهمتان تنتهيان
     * وتبدآن معاً كانتا تتسابقان على مجموعة النصوص
     * فيضيع سجل مهمة بدأت للتو أو يعود سجل مهمة
     * انتهت، فيضيع استئناف أو تتكرر عملية منتهية.
     */
    private val pendingLock = Any()

    private fun recordPending(context: Context, task: PendingBackgroundTask) {
        synchronized(pendingLock) {
            val prefs = prefs(context)
            val current = prefs.getStringSet(KEY_PENDING, emptySet())
                ?.toMutableSet() ?: mutableSetOf()
            current.add(task.encode())
            // commit لا apply: السجل يجب أن ينجو من موت
            // عملية فوري بعد بدء المهمة، وإلا ضاع الاستئناف.
            prefs.edit().putStringSet(KEY_PENDING, current).commit()
        }
    }

    private fun clearPending(context: Context, task: PendingBackgroundTask) {
        synchronized(pendingLock) {
            val prefs = prefs(context)
            val current = prefs.getStringSet(KEY_PENDING, emptySet())
                ?.toMutableSet() ?: return
            if (current.remove(task.encode())) {
                prefs.edit().putStringSet(KEY_PENDING, current).commit()
            }
        }
    }

    /**
     * محو سجل مهمة معلقة بلا تنفيذ (الجولة 24): نوع
     * مجهول من نسخة أحدث/أقدم أو معاملات تالفة كانت
     * تبقى في السجل للأبد وتُفحص عند كل إقلاع.
     */
    fun clearPendingTask(context: Context, task: PendingBackgroundTask) {
        clearPending(context.applicationContext, task)
    }

    /**
     * مهام سُجّلت ولم تنتهِ (ماتت العملية أثناءها) —
     * يقرأها الـViewModel عند الإقلاع ويعيد إطلاقها.
     * السجل لا يُمسح هنا: إعادة الإطلاق نفسها تسجّل
     * المهمة من جديد وتمحوها عند انتهائها.
     */
    fun pendingTasks(context: Context): List<PendingBackgroundTask> =
        synchronized(pendingLock) {
            prefs(context).getStringSet(KEY_PENDING, emptySet())
                .orEmpty()
                .mapNotNull { PendingBackgroundTask.decode(it) }
        }
}

/**
 * الخدمة الأمامية للعمليات الطويلة: إشعار تقدم واحد
 * يتبع [BackgroundTasks.tasks]، وتتوقف بنفسها عند
 * فراغ السجل. النوع `dataSync` كما خدمة WorkManager
 * الأمامية القائمة في التطبيق.
 */
class BackgroundTaskService : Service() {

    private val serviceScope =
        CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var observeJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {
        createChannel()
        val notification = buildNotification(BackgroundTasks.tasks.value)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    BackgroundTasks.NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(BackgroundTasks.NOTIFICATION_ID, notification)
            }
        } catch (_: Exception) {
            // رفض النظام الترقية الأمامية: لا نسقط شيئاً —
            // المهام جارية في نطاق التطبيق وتكمل.
            stopSelf()
            return START_NOT_STICKY
        }
        if (observeJob?.isActive != true) {
            observeJob = serviceScope.launch {
                BackgroundTasks.tasks.collect { tasks ->
                    if (tasks.isEmpty()) {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    } else {
                        val manager = getSystemService(
                            Context.NOTIFICATION_SERVICE
                        ) as NotificationManager
                        try {
                            manager.notify(
                                BackgroundTasks.NOTIFICATION_ID,
                                buildNotification(tasks)
                            )
                        } catch (_: SecurityException) {
                            // إذن إشعارات مرفوض — العمل يكمل صامتاً.
                        }
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        observeJob?.cancel()
        super.onDestroy()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(
            Context.NOTIFICATION_SERVICE
        ) as NotificationManager
        if (manager.getNotificationChannel(BackgroundTasks.CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    BackgroundTasks.CHANNEL_ID,
                    "العمليات في الخلفية",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description =
                        "تقدم المسح والاستيراد والمزامنة والنسخ الاحتياطي"
                }
            )
        }
    }

    private fun buildNotification(
        tasks: List<BackgroundTaskInfo>
    ): android.app.Notification {
        val openIntent = Intent(
            this, com.example.MainActivity::class.java
        ).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            BackgroundTasks.NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE
        )
        val single = tasks.singleOrNull()
        val percent = single?.percent
        return NotificationCompat.Builder(this, BackgroundTasks.CHANNEL_ID)
            .setContentTitle("مشغل AW يعمل في الخلفية")
            .setContentText(backgroundTasksNotificationText(tasks))
            .setSmallIcon(com.example.R.drawable.ic_stat_download)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .apply {
                if (percent != null) {
                    setProgress(100, percent, false)
                } else {
                    setProgress(0, 0, true)
                }
            }
            .build()
    }
}

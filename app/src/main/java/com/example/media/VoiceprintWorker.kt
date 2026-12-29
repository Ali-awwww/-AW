package com.example.media

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * عامل مسح بصمات الصوت (الجولة 13، حزمة A؛ تصميم §4):
 * WorkManager فريد — مسح أولي بطلب المستخدم مع تقدم
 * وإيقاف، ثم تزايدي عند اكتمال كل تنزيل (مقطع واحد).
 * دفعات متسلسلة بلا إغراق: ~0.3 ثانية استدلال/مقطع +
 * فك النوافذ، فمكتبة ألف مقطع دقائق CPU موزعة في
 * الخلفية لا دفعة واحدة على الواجهة. الإيقاف من
 * الواجهة يلغي العمل الفريد فيتوقف بين مقطعين، وما
 * حُسب يبقى محفوظاً فيُستأنف المسح من حيث وقف.
 *
 * لا إعادة حساب إلا بتغيّر بصمة الملف (حجم+مدة) أو
 * إصدار النموذج. محرك غير متاح على الجهاز (معمارية
 * بلا مكتبة) = فشل صادق يظهر في الواجهة، والفرز النصي
 * يبقى سقوطاً.
 *
 * الجولة 21 (حزمة F، قاعدة علي 2026-12-13 مع لقطة
 * «1 من 1438»): كان المسح عمل WorkManager عادياً بلا
 * تعجيل ولا خدمة أمامية ولا إشعار — فيؤجّله النظام
 * ويوقفه عند الخروج من التطبيق أو إطفاء الشاشة
 * (حصص العمل الخلفي/Doze) فيبدو واقفاً. الآن على نمط
 * التحميل القائم: عمل معجَّل بخدمة أمامية `dataSync`
 * وإشعار تقدم (أُنجز من الإجمالي ونسبة) طوال المسح،
 * وكل مقطع محفوظ فور حسابه فموت العملية يستأنف من
 * أول مقطع غير محسوب لا من الصفر.
 */
/** حالة مسح بصمات الصوت كما تعرضها الواجهة بصدق. */
data class VoiceprintScanUiState(
    val running: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    val embedded: Int = 0,
    val failed: Int = 0,
    /** محرك البصمة غير متاح على هذا الجهاز (معمارية). */
    val engineUnavailable: Boolean = false,
    /**
     * الجولة 25: أوقف النظام المسح مراراً حتى استُنفدت
     * إعادة المحاولة التلقائية — ما حُسب محفوظ، وبدء
     * المسح يدوياً يستأنف من حيث وقف.
     */
    val retriesExhausted: Boolean = false,
    /** انتهى مسح في هذه الجلسة (لعرض ملخصه). */
    val finished: Boolean = false
)

/**
 * خطة مسح واحدة (الجولة 23، درز نقي مختبَر):
 * [pending] بترتيب التنفيذ — الجديد/المتغيّر أولاً،
 * وإعادة محاولة المتعذّر سابقاً أخيراً — وعدّادات
 * المنجز قبل هذا التشغيل فالتقدم المعروض تراكمي
 * على المكتبة كلها لا على بقية هذا التشغيل وحده
 * (كان الاستئناف يعرض «0 من المتبقي» فيبدو بدءاً
 * من الصفر). [fingerprintByKey] بصمات ملفات حُسبت
 * أثناء التخطيط تُعاد عند الحفظ بلا استعلام ثانٍ.
 */
data class VoiceprintScanPlan(
    val pending: List<MediaItemData>,
    val fingerprintByKey: Map<String, String>,
    val alreadyDone: Int,
    val baseEmbedded: Int,
    val baseFailed: Int,
    val total: Int
)

/**
 * تخطيط المسح: مقطع بلا بصمة مخزَّنة أو بنموذج أقدم
 * أو بملف متغيّر = جديد يُمسح؛ بصمة ناجحة بملف ثابت
 * = منجز لا يُعاد؛ فشل سابق بملف ثابت = إعادة
 * محاولة أخيرة إن [retryFailed] (مسح كامل بطلب
 * المستخدم — تعذّر عابر كصلاحية ملف عادت لا يبقى
 * «غير مصنّف» للأبد بلا سبيل إلا حذف كل البصمات).
 * بصمة ملف بحجم مجهول (-1) ومدة ثابتة لا تُستعلَم
 * من جديد كل مسح: الاستعلام نفسه سيعيد المجهول.
 */
fun planVoiceprintScan(
    items: List<MediaItemData>,
    existing: Map<String, VoiceprintEntity>,
    fingerprintOf: (MediaItemData) -> String,
    modelVersion: String = VOICEPRINT_MODEL_VERSION,
    retryFailed: Boolean
): VoiceprintScanPlan {
    val fresh = mutableListOf<MediaItemData>()
    val retries = mutableListOf<MediaItemData>()
    val fingerprints = mutableMapOf<String, String>()
    var baseEmbedded = 0
    var baseFailed = 0
    // الجولة 32: مقطع مكرر بالمفتاح نفسه كان يُمسح
    // مرتين ويضخّم إجمالي التقدم وعدّاداته.
    val uniqueItems = items.distinctBy { personTrackKey(it) }
    for (item in uniqueItems) {
        val trackKey = personTrackKey(item)
        val stored = existing[trackKey]
        if (stored == null || stored.modelVersion != modelVersion) {
            fresh.add(item)
            continue
        }
        val unknownSizeUnchanged =
            stored.fileFingerprint == "-1:${item.durationMs}"
        val fingerprint = if (unknownSizeUnchanged) {
            stored.fileFingerprint
        } else {
            fingerprintOf(item)
        }
        if (fingerprint != stored.fileFingerprint) {
            fingerprints[trackKey] = fingerprint
            fresh.add(item)
        } else if (storedEmbeddingUsable(stored)) {
            baseEmbedded++
        } else if (stored.embedding != null) {
            // الجولة 24: بصمة مخزَّنة تالفة (طول خاطئ/
            // قيم غير منتهية) كانت تُعدّ منجزة فلا
            // تُعاد أبداً ويبقى المقطع بلا بصمة صالحة؛
            // تُمسح من جديد كالجديد لا كإعادة فشل.
            fingerprints[trackKey] = fingerprint
            fresh.add(item)
        } else if (retryFailed) {
            fingerprints[trackKey] = fingerprint
            retries.add(item)
        } else {
            baseFailed++
        }
    }
    return VoiceprintScanPlan(
        pending = fresh + retries,
        fingerprintByKey = fingerprints,
        alreadyDone = baseEmbedded + baseFailed,
        baseEmbedded = baseEmbedded,
        baseFailed = baseFailed,
        total = uniqueItems.size
    )
}

/**
 * بصمة مخزَّنة صالحة فعلاً: طول النموذج وقيم منتهية
 * غير صفرية. الجولة 30: جودة تالفة (NaN/خارج 0..1)
 * تجعلها غير صالحة فتُعاد — كانت تُعدّ منجزة
 * وجودتها تُصفَّر عند القراءة فيبقى المقطع محجوباً
 * عن الإسناد والسؤال والبذر للأبد بلا إعادة مسح.
 * جودة 0 شرعية (نوافذ متعارضة) تبقى منجزة.
 */
fun storedEmbeddingUsable(entity: VoiceprintEntity): Boolean {
    val bytes = entity.embedding ?: return false
    if (bytes.size != VOICEPRINT_DIM * 2) return false
    if (!entity.quality.isFinite() ||
        entity.quality < 0f || entity.quality > 1f
    ) {
        return false
    }
    val decoded = fp16BytesToEmbedding(bytes) ?: return false
    return decoded.all { it.isFinite() } && decoded.any { it != 0f }
}

/**
 * هل يُستأنف المسح تلقائياً بعد إيقافه (الجولة 23 —
 * عيب مؤكد): إيقاف النظام (حصة/مهلة خدمة أمامية/
 * ضغط جهاز) كان ينتهي `Result.success` جزئياً فلا
 * يستأنف أبداً حتى يضغط المستخدم من جديد، خلاف قاعدة
 * «كل عملية طويلة خلفية مضمونة». أسباب النظام تعيد
 * المحاولة بتراجع، وإلغاء المستخدم/التطبيق والمجهول
 * لا يعيدان — لا يُبعث مسح أوقفه صاحبه.
 */
fun shouldRetryVoiceprintScan(stopReason: Int): Boolean =
    stopReason in setOf(
        WorkInfo.STOP_REASON_PREEMPT,
        WorkInfo.STOP_REASON_TIMEOUT,
        WorkInfo.STOP_REASON_DEVICE_STATE,
        WorkInfo.STOP_REASON_QUOTA,
        WorkInfo.STOP_REASON_BACKGROUND_RESTRICTION,
        WorkInfo.STOP_REASON_APP_STANDBY,
        WorkInfo.STOP_REASON_SYSTEM_PROCESSING,
        WorkInfo.STOP_REASON_FOREGROUND_SERVICE_TIMEOUT,
        WorkInfo.STOP_REASON_ESTIMATED_APP_LAUNCH_TIME_CHANGED,
        WorkInfo.STOP_REASON_CONSTRAINT_BATTERY_NOT_LOW,
        WorkInfo.STOP_REASON_CONSTRAINT_CHARGING,
        WorkInfo.STOP_REASON_CONSTRAINT_CONNECTIVITY,
        WorkInfo.STOP_REASON_CONSTRAINT_DEVICE_IDLE,
        WorkInfo.STOP_REASON_CONSTRAINT_STORAGE_NOT_LOW
    )

/**
 * هل استُنفدت بدءات المسح (الجولة 25، درز نقي):
 * [runAttemptCount] بدءات سابقة لهذا العمل نفسه
 * (0 عند أول بدء) — عند بلوغ السقف فشل معلن بدل
 * إعادة محاولة أبدية صامتة.
 */
fun voiceprintScanRetriesExhausted(runAttemptCount: Int): Boolean =
    runAttemptCount + 1 >= VoiceprintWorker.MAX_SCAN_ATTEMPTS

/**
 * مصير مسح مقطع تزايدي تعذّر إكماله (الجولة 26،
 * حدّ الجولة 25 الموثّق «يبقى بلا بصمة حتى مسح
 * كامل»): قبل السقف إعادة محاولة بتراجع، وعند
 * الاستنفاد مسح مكتبة كامل تلقائي — خطته تتخطى
 * المنجز وتعيد المتعذّر أخيراً، وبطاقة المسح تعلن
 * نتيجته أو استنفاده بصدق — فلا يبقى المقطع بلا
 * بصمة صامتاً بانتظار أن يطلب المستخدم مسحاً كاملاً
 * بنفسه. المسح الكامل المستنفد لا يبعث شيئاً:
 * إعلانه في البطاقة هو النهاية الصادقة.
 */
internal enum class IncrementalScanFate {
    RETRY,
    FULL_SCAN_FALLBACK
}

internal fun incrementalScanFate(
    runAttemptCount: Int
): IncrementalScanFate =
    if (voiceprintScanRetriesExhausted(runAttemptCount)) {
        IncrementalScanFate.FULL_SCAN_FALLBACK
    } else {
        IncrementalScanFate.RETRY
    }

/**
 * مصير مسح كامل أوقفه النظام (الجولة 27، نظير عفو
 * تقدم مهام الخلفية): قبل السقف إعادة بتراجع، وعند
 * الاستنفاد إن أنجزت هذه البدءة بصمات جديدة فعلاً
 * ([embeddedThisRun] > 0) يُبعث مسح جديد بعدّ جديد
 * بدل توقف معلن — كل بعث مشروط ببصمة محفوظة تخرج
 * من خطة التالي، فعدد البعثات محدود بحجم المكتبة
 * ولا حلقة أبدية. بدءة لم تُنجز إلا فشلاً (يُعاد
 * أخيراً في كل خطة) لا تُبعث: استنفاد معلن وبدء
 * يدوي يستأنف.
 */
internal enum class FullScanStopFate {
    RETRY,
    RESTART_FRESH,
    EXHAUSTED
}

internal fun fullScanStopFate(
    runAttemptCount: Int,
    embeddedThisRun: Int
): FullScanStopFate = when {
    !voiceprintScanRetriesExhausted(runAttemptCount) ->
        FullScanStopFate.RETRY
    embeddedThisRun > 0 -> FullScanStopFate.RESTART_FRESH
    else -> FullScanStopFate.EXHAUSTED
}

/**
 * مصير مسح رمى استثناءً غير متوقع (الجولة 28، صيد
 * أخطاء): حفظ بصمة يفشل (قرص ممتلئ/قاعدة مقفلة)
 * أو محرك يرمي منتصف الحلقة كان يخرج من العامل
 * فيسجّله WorkManager فشلاً فارغ البيانات — لا
 * إعادة محاولة لعطل عابر، وبطاقة المسح تعرض
 * عدّادات صفراً كأن شيئاً لم يُمسح، والتزايدي
 * يموت صامتاً بلا مسح كامل احتياطي. الآن كإيقاف
 * النظام: إعادة بتراجع حتى السقف، ثم استنفاد
 * معلن بعدّاداته (واحتياطي كامل للتزايدي).
 * إيقاف المستخدم/الحذف لا يُبعث أبداً ولو رافقته
 * رمية — يفحصه المستدعي قبل هذا المصير.
 */
internal enum class ScanExceptionFate {
    RETRY,
    EXHAUSTED
}

internal fun scanExceptionFate(
    runAttemptCount: Int
): ScanExceptionFate =
    if (voiceprintScanRetriesExhausted(runAttemptCount)) {
        ScanExceptionFate.EXHAUSTED
    } else {
        ScanExceptionFate.RETRY
    }

/**
 * مصير استثناء مقطع واحد أثناء المسح (الجولة 30،
 * درز نقي): استثناء استخراج/حفظ مقطع بعينه كان
 * يخرج من الحلقة كلها فيعيد WorkManager المسح من
 * المقطع نفسه أولاً — مقطع سامّ واحد يحجب بقية
 * المكتبة عن المسح حتى استنفاد البدءات. الآن
 * يُعزَل: يُحسب فشلاً ويكمل المسح لغيره (ولا
 * يُحفَظ له شيء فتعيده خطة المسح التالي)، إلا
 * ثلاثة استثناءات متتالية فهي عطل نظامي (قرص
 * ممتلئ/محرك ميت) يخرج لمصير استثناء المسح
 * بإعادة التراجع والاستنفاد المعلن كما كان.
 */
internal enum class ScanItemExceptionFate {
    SKIP_ITEM,
    ABORT_SCAN
}

internal fun scanItemExceptionFate(
    consecutiveItemFailures: Int
): ScanItemExceptionFate =
    if (consecutiveItemFailures >= 3) {
        ScanItemExceptionFate.ABORT_SCAN
    } else {
        ScanItemExceptionFate.SKIP_ITEM
    }

/**
 * مصير نهاية مسح عُزل فيه استثناء مقطع (البند 1562،
 * درز نقي): في المسح الكامل العزل يكفي — لا يُحفَظ
 * للمقطع شيء فتعيده خطة المسح التالي، وبقية المكتبة
 * أُنجزت فالنجاح صادق (null). أما التزايدي فمقطعه
 * الوحيد هو المعزول نفسه: نجاح صامت كان يتركه بلا
 * بصمة حتى مسح كامل يدوي، فمصيره مصير التزايدي
 * المتعذّر — إعادة بتراجع حتى السقف ثم مسح كامل
 * احتياطي معلن.
 */
internal fun isolatedItemFailureFate(
    isIncremental: Boolean,
    isolatedItemFailures: Int,
    runAttemptCount: Int
): IncrementalScanFate? =
    if (!isIncremental || isolatedItemFailures <= 0) {
        null
    } else {
        incrementalScanFate(runAttemptCount)
    }

/**
 * أي عمل في سلسلة المسح الفريد تعرضه الواجهة
 * (الجولة 27): السلسلة قد تحمل عملاً منتهياً
 * وتكملة مسلسلة خلفه (احتياطي تزايدي/بعث تقدم)،
 * وأول القائمة كان يعرض المنتهي القديم فيبدو
 * المسح واقفاً أو مستنفداً وهو جارٍ. الجاري أولاً،
 * ثم المنتظر، ثم أحدث منتهٍ (آخر القائمة).
 */
internal fun selectVoiceprintScanWorkIndex(
    states: List<WorkInfo.State>
): Int {
    if (states.isEmpty()) return -1
    val running = states.indexOf(WorkInfo.State.RUNNING)
    if (running >= 0) return running
    val waiting = states.indexOfFirst {
        it == WorkInfo.State.ENQUEUED ||
            it == WorkInfo.State.BLOCKED
    }
    if (waiting >= 0) return waiting
    return states.lastIndex
}

class VoiceprintWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        // الجولة 23: مسح كامل وتزايدي لا يعملان معاً —
        // محركان متنافسان على CPU وذاكرة وحفظ مكرر
        // للمقطع نفسه. الانتظار قابل للإلغاء، والمسح
        // الجاري نفسه في NonCancellable أدناه فيقرر
        // بنفسه (إيقاف مستخدم = انتهاء، إيقاف نظام =
        // إعادة محاولة) عند حد مقطع.
        return scanMutex.withLock {
            withContext(NonCancellable) { doScan() }
        }
    }

    private suspend fun doScan(): Result {
        val storage = LibraryPersistence(applicationContext)
        val decoder = AudioWindowDecoder(applicationContext)
        // الجولة 30: المحرك يُنشأ بعد الخطة إن وُجد
        // عمل فعلاً — مسح بلا متبقٍّ (كل شيء محسوب)
        // كان يحمّل النموذج عبثاً، وإن تعذّر إنشاؤه
        // أعلن «محرك غير متاح» بعدّادات صفر ولو
        // المكتبة كلها مبصومة أصلاً.
        var engine: SherpaSpeakerEngine? = null
        // الجولة 28: آخر عدّادات معروفة خارج try
        // ليرافق الاستنفادَ بالاستثناء عدّاداتُه
        // الحقيقية لا صفراً.
        var lastDone = 0
        var lastTotal = 0
        var lastEmbedded = 0
        var lastFailed = 0
        try {
            val onlyTrackKey = inputData.getString(KEY_ONLY_TRACK_KEY)
            // الجولة 26 (سباق مؤكد بالقراءة): مقطع
            // منزَّل يدخل قائمة التنزيلات بحفظ متزامن
            // وقائمتي المكتبة بحفظ غير متزامن قد لا
            // يهبط قبل بدء العامل، فكان التزايدي يجد
            // صفر مقاطع وينجح صامتاً بلا بصمة أبداً.
            // التزايدي يضم قائمة التنزيلات؛ الكامل لا
            // يضمها فلا تُمسح مقاطع خرجت من المكتبة
            // وبقيت في سجل التنزيلات.
            val libraryItems = storage.loadAudios() +
                storage.loadVideos() +
                if (onlyTrackKey != null) {
                    storage.loadDownloadedMedia()
                } else {
                    emptyList()
                }
            val items = libraryItems
                .distinctBy { personTrackKey(it) }
                .filter { onlyTrackKey == null || personTrackKey(it) == onlyTrackKey }
            if (onlyTrackKey != null && items.isEmpty()) {
                // المقطع ليس في أي قائمة بعد (حفظ لم
                // يهبط/حُذف فور تنزيله): إعادة بتراجع
                // حتى السقف ثم مسح كامل معلن، لا نجاح
                // فارغ يضيع بصمته صامتاً.
                return when (incrementalScanFate(runAttemptCount)) {
                    IncrementalScanFate.RETRY -> Result.retry()
                    IncrementalScanFate.FULL_SCAN_FALLBACK -> {
                        enqueueScanFallback(applicationContext)
                        Result.failure(
                            workDataOf(
                                KEY_ERROR to ERROR_RETRIES_EXHAUSTED,
                                KEY_DONE to 0,
                                KEY_TOTAL to 1,
                                KEY_EMBEDDED to 0,
                                KEY_FAILED to 1
                            )
                        )
                    }
                }
            }
            val existing = storage.loadVoiceprints()
                .associateBy { it.trackKey }
            // مسح كامل بطلب المستخدم يعيد محاولة المتعذّر
            // أخيراً؛ التزايدي لمقطع منزَّل لا يعيد فشلاً
            // ثابتاً بلا تغيّر ملف.
            val plan = planVoiceprintScan(
                items = items,
                existing = existing,
                fingerprintOf = { decoder.fileFingerprint(it) },
                retryFailed = onlyTrackKey == null
            )
            var doneThisRun = 0
            var embeddedThisRun = 0
            var failedThisRun = 0
            fun done() = plan.alreadyDone + doneThisRun
            fun embedded() = plan.baseEmbedded + embeddedThisRun
            fun failed() = plan.baseFailed + failedThisRun
            fun progressData(): Data {
                lastDone = done()
                lastTotal = plan.total
                lastEmbedded = embedded()
                lastFailed = failed()
                return workDataOf(
                    KEY_DONE to lastDone,
                    KEY_TOTAL to lastTotal,
                    KEY_EMBEDDED to lastEmbedded,
                    KEY_FAILED to lastFailed
                )
            }
            // ترقية أمامية قبل الحلقة الطويلة: بلا بها
            // يوقف النظام المسح عند الخروج/إطفاء الشاشة.
            // المسح الكامل وحده بإشعار — التزايدي مقطع
            // واحد قصير لا يستحق إشعاراً.
            if (onlyTrackKey == null && plan.pending.isNotEmpty()) {
                promoteToForeground(done = done(), total = plan.total)
            }
            setProgress(progressData())
            if (plan.pending.isEmpty()) {
                return Result.success(progressData())
            }
            val createdEngine =
                SherpaSpeakerEngine.create(applicationContext)
                    ?: return Result.failure(
                        workDataOf(
                            KEY_ERROR to ERROR_ENGINE_UNAVAILABLE,
                            KEY_DONE to done(),
                            KEY_TOTAL to plan.total,
                            KEY_EMBEDDED to embedded(),
                            KEY_FAILED to failed()
                        )
                    )
            engine = createdEngine
            val extractor = VoiceprintExtractor(decoder, createdEngine)
            var consecutiveItemFailures = 0
            var isolatedItemFailures = 0
            for (item in plan.pending) {
                if (isStopped) break
                // الجولة 30: بصمة الملف قبل الاستخراج لا
                // بعده — ملف استُبدل أثناء الاستدلال
                // كانت بصمته الجديدة تُختم على بصمة
                // صوت الملف القديم فلا يُعاد مسحه أبداً.
                val fingerprint = plan.fingerprintByKey[
                    personTrackKey(item)
                ] ?: decoder.fileFingerprint(item)
                val result = try {
                    val extracted = extractor.extract(item)
                    // إلغاء أثناء الاستدلال (إيقاف/حذف
                    // البصمات): لا حفظ بعد الإلغاء، فلا
                    // تعود بصمة محذوفة.
                    if (isStopped) break
                    val entity = extracted.toEntity(
                        fileFingerprint = fingerprint,
                        modelVersion = VOICEPRINT_MODEL_VERSION,
                        nowMs = System.currentTimeMillis()
                    )
                    storage.saveVoiceprint(entity)
                    // الجولة 31: العدّاد لما خُزّن صالحاً
                    // فعلاً لا لما أنتجه الاستخراج.
                    entity.embedding != null
                } catch (e: Exception) {
                    // الجولة 30 (انظر [scanItemExceptionFate]):
                    // مقطع سامّ يُعزَل ويكمل المسح،
                    // وثلاثة متتالية عطل نظامي يخرج.
                    if (isStopped) break
                    consecutiveItemFailures++
                    if (scanItemExceptionFate(
                            consecutiveItemFailures
                        ) == ScanItemExceptionFate.ABORT_SCAN
                    ) {
                        throw e
                    }
                    isolatedItemFailures++
                    doneThisRun++
                    failedThisRun++
                    if (onlyTrackKey == null &&
                        shouldUpdateScanNotification(done(), plan.total)
                    ) {
                        promoteToForeground(done(), plan.total)
                    }
                    setProgress(progressData())
                    continue
                }
                consecutiveItemFailures = 0
                doneThisRun++
                if (result) {
                    embeddedThisRun++
                } else {
                    failedThisRun++
                }
                if (onlyTrackKey == null &&
                    shouldUpdateScanNotification(done(), plan.total)
                ) {
                    promoteToForeground(done(), plan.total)
                }
                setProgress(progressData())
            }
            // إيقاف نظام قبل اكتمال الخطة: إعادة محاولة
            // بتراجع تستأنف من المحفوظ، لا نجاح جزئي
            // صامت يترك الباقي بلا مسح.
            // الجولة 25: إعادة المحاولة بلا سقف كانت
            // تبعث مسحاً يوقفه النظام دائماً (حصة/قيود
            // جهاز) للأبد بتراجع متصاعد صامت. بعد
            // MAX_SCAN_ATTEMPTS بدءات فشل صادق معلن
            // بعدّاداته — ما حُسب محفوظ وبدء يدوي
            // يستأنف من حيث وقف بعدّ جديد.
            if (isStopped && doneThisRun < plan.pending.size &&
                shouldRetryVoiceprintScan(stopReason)
            ) {
                // الجولة 27: مسح كامل مستنفد البدءات
                // لكنه أنجز بصمات جديدة في بدءته
                // الأخيرة يُبعث من جديد بعدّ جديد —
                // تقدمه مثبت ومحدود بحجم المكتبة،
                // فلا توقف معلن لمسح يتقدم فعلاً.
                if (onlyTrackKey == null &&
                    fullScanStopFate(
                        runAttemptCount, embeddedThisRun
                    ) == FullScanStopFate.RESTART_FRESH
                ) {
                    enqueueScanContinuation(applicationContext)
                    return Result.success(progressData())
                }
                return if (voiceprintScanRetriesExhausted(
                        runAttemptCount
                    )
                ) {
                    // الجولة 26: تزايدي مستنفد يبعث مسحاً
                    // كاملاً تلقائياً (يعلن في بطاقة
                    // المسح) فلا يبقى مقطعه بلا بصمة
                    // صامتاً حتى يطلب المستخدم مسحاً.
                    if (onlyTrackKey != null) {
                        enqueueScanFallback(applicationContext)
                    }
                    Result.failure(
                        workDataOf(
                            KEY_ERROR to ERROR_RETRIES_EXHAUSTED,
                            KEY_DONE to done(),
                            KEY_TOTAL to plan.total,
                            KEY_EMBEDDED to embedded(),
                            KEY_FAILED to failed()
                        )
                    )
                } else {
                    Result.retry()
                }
            }
            // البند 1562: تزايدي عُزل استثناء مقطعه
            // الوحيد لا يرجع نجاحاً صامتاً بلا بصمة —
            // إعادة بتراجع حتى السقف ثم مسح كامل
            // احتياطي معلن كالتزايدي المستنفد.
            // إيقاف مستخدم صريح لا يُبعث من هنا؛ إيقاف
            // نظام بعد عزل المقطع يستحق الإعادة كغيره.
            when (isolatedItemFailureFate(
                isIncremental = onlyTrackKey != null &&
                    !(isStopped &&
                        !shouldRetryVoiceprintScan(stopReason)),
                isolatedItemFailures = isolatedItemFailures,
                runAttemptCount = runAttemptCount
            )) {
                IncrementalScanFate.RETRY -> return Result.retry()
                IncrementalScanFate.FULL_SCAN_FALLBACK -> {
                    enqueueScanFallback(applicationContext)
                    return Result.failure(
                        workDataOf(
                            KEY_ERROR to ERROR_RETRIES_EXHAUSTED,
                            KEY_DONE to done(),
                            KEY_TOTAL to plan.total,
                            KEY_EMBEDDED to embedded(),
                            KEY_FAILED to failed()
                        )
                    )
                }
                null -> Unit
            }
            return Result.success(progressData())
        } catch (e: Exception) {
            // الجولة 28 (انظر [scanExceptionFate]):
            // رمية أثناء إيقاف مستخدم/حذف لا تبعث
            // مسحاً أوقفه صاحبه؛ غيرها إعادة بتراجع
            // حتى السقف ثم استنفاد معلن بعدّاداته،
            // والتزايدي المستنفد يبعث مسحاً كاملاً
            // كإيقاف النظام تماماً.
            if (isStopped &&
                !shouldRetryVoiceprintScan(stopReason)
            ) {
                return Result.success()
            }
            return when (scanExceptionFate(runAttemptCount)) {
                ScanExceptionFate.RETRY -> Result.retry()
                ScanExceptionFate.EXHAUSTED -> {
                    if (inputData.getString(
                            KEY_ONLY_TRACK_KEY
                        ) != null
                    ) {
                        enqueueScanFallback(applicationContext)
                    }
                    Result.failure(
                        workDataOf(
                            KEY_ERROR to ERROR_RETRIES_EXHAUSTED,
                            KEY_DONE to lastDone,
                            KEY_TOTAL to lastTotal,
                            KEY_EMBEDDED to lastEmbedded,
                            KEY_FAILED to lastFailed
                        )
                    )
                }
            }
        } finally {
            engine?.close()
        }
    }

    /** إشعار تقدم المسح وترقيته الأمامية (نمط التحميل). */
    private suspend fun promoteToForeground(done: Int, total: Int) {
        try {
            setForeground(createForegroundInfo(done, total))
        } catch (_: Exception) {
            // رفض النظام الترقية (بدء من الخلفية): المسح
            // يكمل عملاً عادياً — أبطأ لا واقفاً.
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo =
        createForegroundInfo(done = 0, total = 0)

    private fun createForegroundInfo(
        done: Int,
        total: Int
    ): ForegroundInfo {
        createChannel()
        val percent = backgroundTaskPercent(done, total)
        val openIntent = Intent(
            applicationContext, com.example.MainActivity::class.java
        ).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(
            applicationContext, CHANNEL_ID
        )
            .setContentTitle("مسح بصمة الصوت")
            .setContentText(
                if (percent != null) {
                    "جارٍ المسح في الخلفية… $percent% " +
                        "($done من $total مقطعاً)"
                } else {
                    "جارٍ تجهيز مسح بصمة الصوت…"
                }
            )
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
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = applicationContext.getSystemService(
            Context.NOTIFICATION_SERVICE
        ) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "مسح بصمة الصوت",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "تقدم مسح بصمات صوت المكتبة في الخلفية"
                }
            )
        }
    }

    companion object {
        /** تسلسل المسح الكامل والتزايدي في العملية. */
        private val scanMutex = Mutex()

        const val CHANNEL_ID = "voiceprint_scan_channel"
        const val NOTIFICATION_ID = 1210

        /** اسم العمل الفريد لمسح المكتبة الكامل. */
        const val UNIQUE_SCAN_WORK = "voiceprint_scan"

        /** اسم العمل الفريد التزايدي (مقطع منزَّل حديثاً). */
        const val UNIQUE_INCREMENTAL_WORK = "voiceprint_incremental"

        const val KEY_ONLY_TRACK_KEY = "only_track_key"
        const val KEY_DONE = "done"
        const val KEY_TOTAL = "total"
        const val KEY_EMBEDDED = "embedded"
        const val KEY_FAILED = "failed"
        const val KEY_ERROR = "error"

        const val ERROR_ENGINE_UNAVAILABLE = "engine_unavailable"
        const val ERROR_RETRIES_EXHAUSTED = "retries_exhausted"

        /**
         * سقف بدءات المسح الواحد قبل توقف معلن
         * (الجولة 25): تراجع أسي من دقيقة يعني ثماني
         * بدءات موزعة على ساعات — عطل عابر يزول
         * ضمنها، وقيد دائم لا يُبعث للأبد.
         */
        const val MAX_SCAN_ATTEMPTS = 8

        /**
         * مسح كامل احتياطي بعد استنفاد تزايدي
         * (الجولة 26): يُلحق بمسح جارٍ ولا يُبتلع به
         * (KEEP كان يضيّعه إن خطّط الجاري قبل وصول
         * المقطع)، ولا يلغيه — خطته عند بدئه تتخطى
         * المنجز وتشمل المقطع المتعذّر أخيراً.
         */
        fun enqueueScanFallback(context: Context) {
            // غير معجَّل: العمل المعجَّل لا يُسلسل خلف
            // عمل جارٍ، والاحتياطي ينتظر دوره على أي
            // حال ويرقّي نفسه أمامياً عند بدئه.
            enqueueScan(
                context,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                expedited = false
            )
        }

        /**
         * تكملة مسح كامل مستنفد البدءات أنجز بصمات
         * جديدة (الجولة 27): تُسلسل خلف العمل الحالي
         * بعدّ محاولات جديد، وخطتها تتخطى المحفوظ.
         * حذف البصمات يلغي السلسلة كلها وينتظرها
         * ([cancelAllAndAwaitStopped]) فلا تنجو تكملة
         * وُلدت لحظة الحذف.
         */
        fun enqueueScanContinuation(context: Context) {
            enqueueScan(
                context,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                expedited = false
            )
        }

        /**
         * بدء/استئناف مسح المكتبة: عمل فريد، طلب جديد
         * أثناء مسح جارٍ يُبقي الجاري (KEEP) فلا مسحان
         * يتنافسان على المحرك.
         */
        fun enqueueScan(
            context: Context,
            policy: ExistingWorkPolicy = ExistingWorkPolicy.KEEP,
            expedited: Boolean = true
        ) {
            val builder = OneTimeWorkRequestBuilder<VoiceprintWorker>()
                .addTag(UNIQUE_SCAN_WORK)
            if (expedited) {
                // معجَّل كالتحميل: يبدأ فوراً بخدمة أمامية
                // ولا يؤجَّل لحصص الخلفية؛ نفاد الحصة
                // يسقط لعمل عادي لا لفشل.
                builder.setExpedited(
                    OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST
                )
            }
            val request = builder
                // إيقاف نظام يعيد المحاولة بتراجع متصاعد
                // فيستأنف المسح وحده من المحفوظ.
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES
                )
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_SCAN_WORK, policy, request
            )
        }

        /** بصمة مقطع واحد بعد اكتمال تنزيله (تزايدي). */
        fun enqueueTrack(context: Context, trackKey: String) {
            val request = OneTimeWorkRequestBuilder<VoiceprintWorker>()
                .setInputData(
                    Data.Builder()
                        .putString(KEY_ONLY_TRACK_KEY, trackKey)
                        .build()
                )
                .addTag(UNIQUE_INCREMENTAL_WORK)
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES
                )
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_INCREMENTAL_WORK, ExistingWorkPolicy.APPEND_OR_REPLACE,
                request
            )
        }

        /** إيقاف المسح الجاري بطلب المستخدم. */
        fun cancelScan(context: Context) {
            WorkManager.getInstance(context)
                .cancelUniqueWork(UNIQUE_SCAN_WORK)
        }

        /** هل انتهت كل أعمال قائمة (أو لا عمل أصلاً)؟ */
        fun allWorkFinished(states: List<WorkInfo.State>): Boolean =
            states.all { it.isFinished }

        /**
         * إلغاء عملَي البصمة (المسح الكامل والتزايدي) وانتظار
         * وصولهما فعلاً لحالة منتهية — لا يكفي طلب الإلغاء،
         * فالحلقة قد تكون في منتصف مقطع وتحفظه بعد الطلب.
         * يُستخدم قبل مسح الجدول عند حذف البصمات حتى لا
         * يعود أي حفظ بعد المسح.
         */
        suspend fun cancelAllAndAwaitStopped(context: Context) {
            val wm = WorkManager.getInstance(context)
            // الجولة 26: تزايدي مستنفد قد يبعث مسحاً
            // كاملاً احتياطياً لحظة الإلغاء — حلقة
            // إلغاء/انتظار حتى يستقر العملان منتهيين
            // معاً، فلا ينجو احتياطي وُلد أثناء الانتظار
            // ويعيد بصمات بعد مسح الجدول.
            while (true) {
                wm.cancelUniqueWork(UNIQUE_SCAN_WORK)
                wm.cancelUniqueWork(UNIQUE_INCREMENTAL_WORK)
                awaitUniqueWorkFinished(wm, UNIQUE_SCAN_WORK)
                awaitUniqueWorkFinished(wm, UNIQUE_INCREMENTAL_WORK)
                val scanFinished = allWorkFinished(
                    wm.getWorkInfosForUniqueWorkFlow(UNIQUE_SCAN_WORK)
                        .first().map { it.state }
                )
                val incrementalFinished = allWorkFinished(
                    wm.getWorkInfosForUniqueWorkFlow(
                        UNIQUE_INCREMENTAL_WORK
                    ).first().map { it.state }
                )
                if (scanFinished && incrementalFinished) return
            }
        }

        private suspend fun awaitUniqueWorkFinished(
            wm: WorkManager,
            uniqueName: String
        ) {
            wm.getWorkInfosForUniqueWorkFlow(uniqueName).first { infos ->
                allWorkFinished(infos.map { it.state })
            }
        }
    }
}

/**
 * متى يُحدَّث إشعار تقدم المسح؟ كل مقطع في مكتبة
 * 1438 مقطعاً = 1438 إشعاراً يخنق النظام؛ التحديث
 * عند تغيّر النسبة المئوية أو في آخر مقطع وحده
 * (درز نقي مختبَر).
 */
internal fun shouldUpdateScanNotification(done: Int, total: Int): Boolean {
    if (total <= 0) return false
    if (done >= total) return true
    val percent = backgroundTaskPercent(done, total) ?: return false
    val previous = backgroundTaskPercent(done - 1, total) ?: return true
    return percent != previous
}

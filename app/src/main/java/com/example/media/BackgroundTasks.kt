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
 *
 * الجولة 25 (حزمة A، حدّ الجولة 24 الموثّق): مهمة
 * تفشل دائماً كانت تُعاد عند كل إقلاع بلا نهاية ولا
 * إعلان. الآن عدّاد محاولات محفوظ مع السجل: بدء
 * جديد بطلب المستخدم يصفّره، وكل استئناف عند إقلاع
 * يزيده، وعند [BackgroundTasks.MAX_PENDING_ATTEMPTS]
 * بدءات بلا اكتمال يتوقف الاستئناف التلقائي ويُمحى
 * السجل ويُعلَن بإشعار صادق — تشغيلها يدوياً من جديد
 * يبدأ عدّاً جديداً. فشل المهمة نفسه يُعلَن بإشعار
 * (ستُعاد/توقفت) ولا يُسقط العملية باستثناء غير
 * ملتقط كما كان ممكناً.
 *
 * الجولة 26 (حزمة A، حدّ الجولة 25 الموثّق): العدّاد
 * كان يعدّ البدءات لا الأسباب — مهمة طويلة تتقدم
 * فعلاً وتقتلها العملية (إغلاق/نظام) ثلاث مرات
 * تتوقف معلنة ولو لم تفشل قط. الآن علامة ماء تقدم
 * محفوظة مع السجل: محاولة أحرزت نسبة تقدم جديدة
 * فوق ما بدأت عنده ثم ماتت العملية تُعفى عند
 * الاستئناف التالي (عدّ جديد) لأن سبب عدم اكتمالها
 * خارجي مثبت بالتقدم، ومحاولة فشلت باستثناء تستهلك
 * تقدمها فلا عفو لها، ومحاولة بلا تقدم جديد تُحسب
 * كما قبل — حلقة انهيار بلا تقدم ما زالت تتوقف عند
 * السقف معلنة. مهمة بلا تقدم محدد النسبة لا علامة
 * لها فتبقى على عدّ البدءات (حدّ صادق باقٍ).
 *
 * الجولة 27 (حزمة A، حدّ الجولة 26 الموثّق): مهمة
 * بلا نسبة لكنها تُبلغ عدّاد «أُنجز» متنامياً (مسح
 * مجلد يعدّ ما وجده قبل معرفة الإجمالي) صارت لها
 * علامة ماء بالعدّاد نفسه: استئناف يجب أن يتجاوز
 * أعلى عدّاد بُلغ قبل موت العملية ليُعفى، فموت عند
 * النقطة نفسها مراراً (ملف سامّ/ذاكرة) لا يُعفى
 * ويبقى السقف. ومهمة لا تُبلغ شيئاً أصلاً تبقى على
 * عدّ البدءات — لا دليل تقدم لها بصدق.
 *
 * الجولة 28 (حزمة A، تدقيق كل مهمة معلقة): مسح
 * MediaStore كان لا يُبلغ إلا بعد انتهاء الاستعلام
 * كله (1 من 2) ومسح ذاكرة الأغلفة بعد حذف الملفات
 * كلها — موت عملية أثناء العمل الطويل نفسه بلا
 * دليل تقدم فيستنفد البدءات رغم التقدم. صارا
 * يُبلغان عدّاداً/نسبة أثناء العمل، والوسوم
 * الجماعية كانت تبلغ 100% قبل الحفظ (وAPPLY بلا
 * إبلاغ قبله) فصارت مراحلها صادقة، واستيراد ملف
 * واحد صارت له مرحلتان، وتجميع الأشخاص وحذف
 * البصمات صارت لهما مراحل معلنة
 * للإشعار، وفارق كتابة علامة العدّاد ضاق من
 * الثُمن إلى 1/32، ونشر تقدم الإشعار خُنّق فلا
 * إشعار لكل عنصر.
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

/**
 * نسبة مرحلة حذف ملفات ذاكرة الأغلفة من مهمة
 * مسحها كلها (الجولة 28، درز نقي): الحذف نصف
 * المهمة الأول (0..50) وتحديث المكتبة نصفها
 * الثاني، فلا تقفز النسبة 100 ثم تعود. مجلد
 * فارغ = الحذف منجز فالنصف كامل.
 */
internal fun artworkClearDeletePercent(
    examined: Int,
    totalFiles: Int
): Int = if (totalFiles <= 0) {
    50
} else {
    (examined.coerceIn(0, totalFiles).toLong() * 50 /
        totalFiles).toInt()
}

/**
 * إبلاغ تقدم مقصوص لحدوده الصادقة (الجولة 32، درز
 * نقي): إجمالي يتقلّص أثناء العمل (مقاطع حُذفت
 * أثناء مسح) أو عدّاد سالب من مستدعٍ كان يعرض
 * «150 من 100» في الإشعار ويختم علامة ماء فوق
 * الإجمالي. الإجمالي السالب مجهول (0)، والمنجز
 * بين 0 والإجمالي المعروف.
 */
internal fun sanitizeBackgroundProgress(
    done: Int,
    total: Int
): Pair<Int, Int> {
    val cleanTotal = total.coerceAtLeast(0)
    val cleanDone = if (cleanTotal > 0) {
        done.coerceIn(0, cleanTotal)
    } else {
        done.coerceAtLeast(0)
    }
    return cleanDone to cleanTotal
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

/**
 * هوية إشعار فشل مهمة خلفية (البند 1674): معرّف
 * ثابت واحد ووسم بترميز المهمة كاملاً — هوية
 * الإشعار عند النظام زوج (وسم، معرّف) فلا تصادم
 * إطلاقاً. كان المعرّف يُبنى من 8 بتات من الهاش
 * (256 خانة) فمهمتان في الخانة نفسها يدهس إشعار
 * فشل إحداهما الأخرى فيختفي إعلان توقفها. النمط
 * نفسه في إشعارات نتيجة التحميل (دفعة 5).
 */
internal const val BACKGROUND_TASK_FAILURE_NOTIFICATION_ID =
    BackgroundTasks.NOTIFICATION_ID + 100

internal fun backgroundTaskFailureNotificationTag(
    encodedTask: String
): String = "background_task_failure_$encodedTask"

/**
 * قرار عدّاد محاولات مهمة معلقة (الجولة 25، درز نقي):
 * بدء جديد بطلب المستخدم يبدأ من 1 دائماً (طلبه
 * الصريح يغلب فشلاً سابقاً)، واستئناف عند إقلاع
 * يزيد العدّاد، وبلوغ السقف بلا اكتمال يعني توقفاً
 * معلناً لا إعادة أبدية. [attempts] بدءات سابقة بلا
 * اكتمال (0 لسجل قديم بلا عدّاد يُعامل كبدء واحد
 * سابق عند أول استئناف).
 *
 * الجولة 26: [progressedSinceLastStart] محاولة سابقة
 * أحرزت تقدماً جديداً ثم ماتت العملية قبل اكتمالها
 * أو فشلها المعلن — عدم اكتمالها سببه خارجي لا
 * عطلها، فيُعفى عدّها ويبدأ من 1 ولو بلغ السقف.
 * تقدمٌ انتهى باستثناء لا يصل هنا: الفشل يستهلك
 * علامته قبل الاستئناف التالي.
 */
internal sealed interface PendingAttemptDecision {
    /** شغّل المهمة واختم عدّادها [attempts]. */
    data class Run(val attempts: Int) : PendingAttemptDecision

    /** لا تشغّل: استُنفدت المحاولات، امحُ السجل وأعلن. */
    data object Exhausted : PendingAttemptDecision
}

internal fun pendingAttemptDecision(
    attempts: Int,
    resumed: Boolean,
    maxAttempts: Int = BackgroundTasks.MAX_PENDING_ATTEMPTS,
    progressedSinceLastStart: Boolean = false
): PendingAttemptDecision = when {
    !resumed -> PendingAttemptDecision.Run(1)
    progressedSinceLastStart -> PendingAttemptDecision.Run(1)
    attempts >= maxAttempts -> PendingAttemptDecision.Exhausted
    else -> PendingAttemptDecision.Run(attempts.coerceAtLeast(1) + 1)
}

/** نص إعلان فشل/توقف مهمة خلفية بصدق (درز نقي). */
internal fun backgroundTaskFailureText(
    title: String,
    attempts: Int,
    maxAttempts: Int = BackgroundTasks.MAX_PENDING_ATTEMPTS
): String = if (attempts >= maxAttempts) {
    "توقفت إعادة محاولة «$title» تلقائياً بعد $maxAttempts " +
        "محاولات لم تكتمل — لن تُعاد عند كل إقلاع. " +
        "شغّلها يدوياً متى أردت."
} else {
    "لم تكتمل «$title» (محاولة $attempts من $maxAttempts) — " +
        "ستُعاد تلقائياً عند فتح التطبيق التالي."
}

/**
 * علامة ماء تقدم مهمة معلقة (الجولة 26، وُسّعت في
 * 27): [bestPercent] أعلى نسبة بُلغت و
 * [percentAtLastStart] النسبة عند آخر بدء، و
 * [bestDone]/[doneAtLastStart] نظيراهما لعدّاد
 * «أُنجز» بلا إجمالي — تجاوز الأعلى لنقطة البدء
 * عند استئناف يعني محاولة تقدمت ثم ماتت العملية
 * قبل اكتمالها أو فشلها. الترميز متوافق رجعياً:
 * سجل الجولة 26 «نسبة:بدء» يُقرأ بعدّاد صفر.
 */
internal data class ProgressWatermark(
    val bestPercent: Int = 0,
    val percentAtLastStart: Int = 0,
    val bestDone: Int = 0,
    val doneAtLastStart: Int = 0
) {
    fun progressedSinceLastStart(): Boolean =
        bestPercent > percentAtLastStart ||
            bestDone > doneAtLastStart

    /** ختم نقطة بدء جديدة عند أعلى ما بُلغ. */
    fun stampedAtStart(): ProgressWatermark = copy(
        percentAtLastStart = bestPercent,
        doneAtLastStart = bestDone
    )

    fun encode(): String =
        "$bestPercent:$percentAtLastStart:$bestDone:$doneAtLastStart"

    companion object {
        fun decode(raw: String): ProgressWatermark {
            val parts = raw.split(':')
            fun part(index: Int, max: Int): Int =
                parts.getOrNull(index)?.toIntOrNull()
                    ?.coerceIn(0, max) ?: 0
            return ProgressWatermark(
                bestPercent = part(0, 100),
                percentAtLastStart = part(1, 100),
                bestDone = part(2, Int.MAX_VALUE),
                doneAtLastStart = part(3, Int.MAX_VALUE)
            )
        }
    }
}

/**
 * هل يستحق عدّاد «أُنجز» جديد كتابة علامة ماء
 * (الجولة 27، درز نقي)؟ أول عدّاد يُكتب، وبعده
 * فارق أدنى متنامٍ فلا إغراق قرص من مستدعٍ يُبلغ
 * كل عنصر، والعلامة المحفوظة تخلّف الفعلي بفارق
 * محدود فلا عفو مجاني: الاستئناف يجب أن يبلغ قرب
 * نقطة الموت السابقة ويتجاوزها.
 *
 * الجولة 28: الفارق كان ثُمن الأعلى (12.5%) فتخلّف
 * العلامة نقطة الموت به، والاستئناف يحتاج فارقاً
 * آخر فوقها ليُكتب — عفو لا يأتي إلا بتجاوز نقطة
 * الموت بنحو الربع، فمهمة تتقدم فعلاً وتُقتل قرب
 * النقطة نفسها (نظام/إغلاق) تستنفد بدءاتها رغم
 * تقدمها. الآن 1/32 (نحو 3%): التخلّف وتجاوز
 * الموت المطلوب معاً بحدود 6%، والكتابات لمكتبة
 * عشرين ألفاً بضع مئات commit على مسح دقائق —
 * كلفة مقبولة بجانب قراءة المؤشر نفسها.
 */
internal fun shouldRecordProgressDone(done: Int, bestDone: Int): Boolean =
    done > bestDone &&
        (bestDone == 0 || done - bestDone >= maxOf(32, bestDone / 32))

/**
 * هل يُنشَر تقدم مهمة جديد لحالة المهام وإشعارها
 * (الجولة 28، درز نقي)؟ مستدعون يُبلغون كل عنصر
 * (أغلفة/بصمات أغلفة/حفظ حالات) كانوا يحدّثون
 * الحالة فيُعاد بناء الإشعار ونشره لكل عنصر —
 * آلاف إشعارات لمكتبة كبيرة يخنقها النظام فتتأخر
 * أو تُبتلع. النشر عند تغيّر النسبة المئوية، أو
 * اكتمال، أو تغيّر الإجمالي (مرحلة جديدة)، أو
 * قفزة عدّاد بلا إجمالي بمقدار 32 — وعلامة الماء
 * تُحفظ قبل هذا القرار فلا يتأثر العفو بالتخنيق.
 */
internal fun shouldPublishTaskProgress(
    previousDone: Int,
    previousTotal: Int,
    done: Int,
    total: Int
): Boolean {
    if (total != previousTotal) return true
    if (total > 0) {
        if (done >= total) return true
        return backgroundTaskPercent(done, total) !=
            backgroundTaskPercent(previousDone, previousTotal)
    }
    return done - previousDone >= 32 ||
        (previousDone == 0 && done > 0)
}


/**
 * الجولة 27 (حزمة D) — هل هذه المهمة الخلفية كاتبة
 * لما يدخل النسخ الاحتياطي (مكتبة/قوائم/سجل/أغلفة/
 * إعدادات فرز)؟ تصدير النسخ ينتظر انتهاءها داخل
 * مهمته قبل لقطته، فلا يلقط نصف كتابة مسح/استيراد/
 * وسوم جماعية (باقي الجولة 26: «تصدير أثناء مسح قد
 * يلقط حالة غير متسقة»). مهام لا تكتب ما في النسخ
 * (استخراج استئناف، مسح بصمة صوت — بصماتها محلية
 * مستثناة أصلاً) لا تعطّل التصدير.
 */
internal fun isLibraryWriterTask(id: String): Boolean =
    id in setOf(
        "mediastore_scan",
        "bulk_tag_edit",
        "artwork_fetch",
        "artwork_clear",
        "cover_hashes",
        "person_grouping",
        "voiceprint_delete",
        "whatsapp_status_scan"
    ) || id.startsWith("whatsapp_status_save_task") ||
        id.startsWith("import_local_") ||
        id.startsWith("import_folder") ||
        id.startsWith("import_files") ||
        id.startsWith("sync_folder_") ||
        id.startsWith("download_process_")

object BackgroundTasks {

    /** قناة إشعار تقدم العمليات الخلفية. */
    const val CHANNEL_ID = "background_tasks_channel"
    const val NOTIFICATION_ID = 1200

    /**
     * سقف بدءات مهمة معلقة بلا اكتمال (جديد + استئنافات
     * إقلاع) قبل توقف معلن: ثلاث بدءات تكفي لعطل عابر
     * (منحة عادت/قرص امتلأ ثم فرغ) ولا تتحول لحلقة
     * أبدية عند كل إقلاع.
     */
    const val MAX_PENDING_ATTEMPTS = 3

    private const val PREFS_NAME = "background_tasks_prefs"
    private const val KEY_PENDING = "pending_tasks"
    private const val KEY_ATTEMPTS = "pending_attempts"

    /** علامات ماء تقدم المهام المعلقة (الجولة 26). */
    private const val KEY_PROGRESS = "pending_progress"

    /**
     * نطاق التطبيق: يعيش بعمر العملية لا بعمر شاشة أو
     * ViewModel — مغادرة الواجهة لا تلغي شيئاً هنا.
     */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val jobs = ConcurrentHashMap<String, Job>()

    /**
     * ترميز المهمة المعلقة لآخر إطلاق بكل معرّف
     * (الجولة 30) — يُقرأ/يُكتب تحت قفل [jobs] وحده:
     * إنهاء مهمة حلّت محلها أحدث بالمعرّف نفسه لا
     * يمحو سجل الأحدث إن كان ترميزهما واحداً، ولا
     * يبقي سجل القديمة إن اختلف.
     */
    private val pendingById = mutableMapOf<String, String>()

    /**
     * رمز إطلاق كل مهمة جارية (الجولة 31) — يُقرأ/
     * يُكتب تحت قفل [jobs]: إبلاغ تقدم متأخر من
     * طفل مهمة انتهت كان يلوّث تقدم مهمة أحدث
     * بالمعرّف نفسه وعلامة مائها، لأن الإبلاغ
     * كان يعرف المعرّف وحده لا إطلاقه.
     */
    private val launchTokens = mutableMapOf<String, Any>()
    private val _tasks = MutableStateFlow<List<BackgroundTaskInfo>>(emptyList())
    val tasks: StateFlow<List<BackgroundTaskInfo>> = _tasks.asStateFlow()

    /** هل مهمة بهذا المعرّف جارية الآن؟ */
    fun isRunning(id: String): Boolean = jobs[id]?.isActive == true

    /** معرّفات المهام الجارية الآن (لقطة). */
    fun runningTaskIds(): Set<String> =
        jobs.entries.filter { it.value.isActive }
            .mapTo(HashSet()) { it.key }

    /**
     * إطلاق مهمة طويلة في الخلفية: خدمة أمامية بإشعار
     * تقدم طوال جريانها، و[pending] (إن وُجد) يُسجَّل
     * قبل البدء ليُعاد إطلاقه بعد موت العملية ويُمحى
     * عند الانتهاء. مهمة جارية بالمعرّف نفسه لا تُكرَّر
     * — يعاد عملها الجاري نفسه.
     *
     * [block] يتلقى دالة إبلاغ تقدم (أُنجز، الإجمالي).
     *
     * الجولة 26 (عيب كونان): استئناف مستنفد لا ينفّذ
     * [block] أصلاً ويعيد عملاً مكتملاً، فمن ضبط حالة
     * «جارٍ» قبل الإطلاق وصفّرها في `finally` البلوك
     * وحده علقت حالته حتى موت العملية. [onExhausted]
     * إشارة صريحة تُستدعى متزامنة قبل الإعادة في تلك
     * الحالة وحدها ليصفّر المستدعي ما ضبطه — سريعة
     * (تصفير حالة) لا عمل طويل. بلا [pending] أو بطلب
     * جديد لا استنفاد أصلاً فلا تُستدعى أبداً.
     */
    fun launch(
        context: Context,
        id: String,
        title: String,
        pending: PendingBackgroundTask? = null,
        dispatcher: CoroutineDispatcher = Dispatchers.IO,
        onExhausted: (() -> Unit)? = null,
        block: suspend CoroutineScope.(report: (done: Int, total: Int) -> Unit) -> Unit
    ): Job {
        val app = context.applicationContext
        // الفحص والتسجيل ذريان: إطلاقان متزامنان
        // بالمعرّف نفسه لا يبدآن مهمتين.
        synchronized(jobs) {
            jobs[id]?.takeIf { it.isActive }?.let { running ->
                // الجولة 30: مهمة جارية أصلاً طلبها
                // الاستئناف ثانيةً — علامة «مستأنفة»
                // تُستهلك هنا وإلا بقيت فحُسب أول طلب
                // يدوي لاحق للمهمة نفسها استئنافاً
                // يرث عدّاد فشل لم يطلبه صاحبه.
                if (pending != null) {
                    resumedMarks.remove(pending.encode())
                }
                return running
            }
            if (pending != null) {
                // الجولة 25: عدّاد المحاولات — استئناف
                // إقلاع مستنفد لا يُشغَّل أصلاً: يُمحى
                // سجله ويُعلَن توقفه، وعمل منتهٍ يعاد
                // حتى لا ينتظر المستدعي مهمة لن تجري.
                val resumed = resumedMarks.remove(pending.encode())
                // الجولة 26: تقدم جديد منذ آخر بدء يعفي
                // العدّاد — العملية ماتت والمهمة تتقدم،
                // فسبب عدم الاكتمال خارجي لا عطلها.
                val watermark = storedProgress(app, pending)
                val progressed = resumed &&
                    watermark.progressedSinceLastStart()
                when (val decision = pendingAttemptDecision(
                    attempts = storedAttempts(app, pending),
                    resumed = resumed,
                    progressedSinceLastStart = progressed
                )) {
                    is PendingAttemptDecision.Run ->
                        recordPending(
                            app, pending, decision.attempts,
                            // بدء جديد بطلب المستخدم يصفّر
                            // العلامة مع العدّاد؛ استئناف
                            // يختم نقطة بدئه عند أعلى ما
                            // بُلغ فلا يُعفى تقدم قديم مرتين.
                            progress = if (resumed) {
                                watermark.stampedAtStart()
                            } else {
                                ProgressWatermark()
                            }
                        )
                    PendingAttemptDecision.Exhausted -> {
                        clearPending(app, pending)
                        notifyTaskFailure(
                            app, pending, title, MAX_PENDING_ATTEMPTS
                        )
                        // البلوك لن يجري: المستدعي يصفّر
                        // حالة «جارٍ» التي ضبطها قبل
                        // الإطلاق هنا، لا في finally لن
                        // تُنفَّذ. فشل التصفير لا يمنع
                        // إعلان الاستنفاد ولا الإعادة.
                        runCatching { onExhausted?.invoke() }
                        return Job().apply { complete() }
                    }
                }
            }
            updateTasks { it.filterNot { task -> task.id == id } +
                BackgroundTaskInfo(id, title) }
            startService(app)
            // رمز هذا الإطلاق قبل بدء العمل: إبلاغ
            // تقدمه وحده يُقبل ما دام الرمز رمزه.
            val launchToken = Any()
            launchTokens[id] = launchToken
            lateinit var job: Job
            // دفعة 5: مهمة تُلغى قبل أن يبدأ جسمها أصلاً
            // (إلغاء فوري/موزّع مشغول) لا يُنفَّذ finally
            // جسمها في Kotlin، فكان مدخلها يبقى في السجل
            // وإشعار تقدمها عالقاً للأبد. الإنهاء دالة
            // واحدة يستدعيها finally الجسم، و
            // invokeOnCompletion إن لم يبدأ الجسم قط.
            val bodyStarted =
                java.util.concurrent.atomic.AtomicBoolean(false)
            val finishLaunch: (Boolean) -> Unit = { clearRecord ->
                // الجولة 30: كل الإنهاء تحت قفل الإطلاق
                // نفسه — مهمة أحدث حلّت محلنا بالمعرّف
                // نفسه (إلغاء ثم إعادة إطلاق فورية) كان
                // إنهاؤنا يمحو مدخلها من سجل المهام
                // ويوقف خدمتها الأمامية وهي جارية،
                // ويمحو سجل استئنافها إن شاركناها
                // الترميز. الآن: لا نمسّ إلا ما يخصنا،
                // وإيقاف الخدمة مسلسل مع بدئها بالقفل
                // نفسه.
                synchronized(jobs) {
                    val superseded = jobs[id] != null &&
                        jobs[id] !== job
                    if (launchTokens[id] === launchToken) {
                        launchTokens.remove(id)
                    }
                    if (jobs[id] === job) {
                        jobs.remove(id)
                        pendingById.remove(id)
                    }
                    if (pending != null && clearRecord &&
                        (!superseded ||
                            pendingById[id] != pending.encode())
                    ) {
                        clearPending(app, pending)
                    }
                    if (!superseded) {
                        updateTasks {
                            it.filterNot { task -> task.id == id }
                        }
                        if (_tasks.value.isEmpty()) {
                            // دفعة 5 (لقطة علي 2026-12-27):
                            // إشعار التقدم كان يُحدَّث بـ
                            // manager.notify على معرّف
                            // الخدمة الأمامية، وإزالته
                            // معلّقة على stopForeground/
                            // stopService وحدهما — على
                            // جهازه بقي «100% (100 من
                            // 100)» عالقاً بعد انتهاء
                            // قراءة الحالات. الإلغاء
                            // الصريح بالمعرّف نفسه هنا
                            // (اكتمال/فشل/إلغاء كلها تمرّ
                            // بهذا الإنهاء) يزيله فوراً
                            // مهما فعلت الخدمة بعدها.
                            cancelProgressNotification(app)
                            stopService(app)
                        }
                    }
                }
            }
            job = scope.launch(dispatcher) {
                bodyStarted.set(true)
                // الجولة 24 (حزمة D): سجل الاستئناف يُمحى
                // عند النجاح أو إلغاء صريح فقط — فشل
                // غير متوقع كان يمحوه فيضيع الاستئناف
                // نهائياً رغم أن العملية idempotent
                // وإعادتها عند الإقلاع التالي آمنة.
                // الجولة 25: الفشل محكوم بعدّاد المحاولات
                // ويُعلَن بإشعار، ولا يخرج استثناء غير
                // ملتقط قد يسقط العملية كلها (كان ممكناً
                // متى لم تلتقط المهمة نفسها فشلها).
                var clearRecord = false
                try {
                    block { rawDone, rawTotal ->
                        // الجولة 32: إبلاغ خارج حدوده
                        // يُقصّ قبل علامة الماء والنشر.
                        val (done, total) =
                            sanitizeBackgroundProgress(
                                rawDone, rawTotal
                            )
                        // الجولة 31: إبلاغ متأخر بعد انتهاء
                        // هذا الإطلاق أو حلول أحدث محله
                        // لا يلوّث تقدم الأحدث ولا علامته.
                        val stillOurs = synchronized(jobs) {
                            launchTokens[id] === launchToken
                        }
                        if (!stillOurs) return@block
                        // الجولة 26: علامة ماء التقدم تُحفظ
                        // عند كل نسبة جديدة (≤100 كتابة
                        // للمهمة) فتنجو من موت عملية
                        // فوري وتشهد أن المهمة كانت تتقدم.
                        if (pending != null) {
                            val percent =
                                backgroundTaskPercent(done, total)
                            if (percent != null) {
                                recordProgressPercent(
                                    app, pending, percent
                                )
                            } else if (done > 0) {
                                // الجولة 27: بلا إجمالي،
                                // عدّاد «أُنجز» المتنامي
                                // نفسه دليل تقدم (مسح
                                // مجلد يعدّ ما وجده).
                                recordProgressDone(
                                    app, pending, done
                                )
                            }
                        }
                        // الجولة 28: نشر مخنّق للإشعار/
                        // الحالة (انظر
                        // [shouldPublishTaskProgress]) —
                        // علامة الماء أعلاه حُفظت قبل
                        // التخنيق فلا عفو يضيع به.
                        updateTasks { current ->
                            current.map { task ->
                                if (task.id == id &&
                                    shouldPublishTaskProgress(
                                        task.done, task.total,
                                        done, total
                                    )
                                ) {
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
                } catch (_: Throwable) {
                    // الجولة 34 (انهيارات فيجيتا): خطأ
                    // من نوع Error (لا Exception) في
                    // مهمة طويلة — قراءة حالات واتساب،
                    // بصمات أغلفة، معالجة تحميل — كان
                    // يخرج من النطاق فيسقط العملية كلها
                    // رغم SupervisorJob. يُحتوى كفشل
                    // مهمة معلن بعدّاد محاولاته، والإلغاء
                    // وحده يمرّ أعلاه.
                    if (pending != null) {
                        // الجولة 26: فشل باستثناء يستهلك
                        // تقدمه — العفو لموت عملية أثناء
                        // تقدم، لا لمهمة تتقدم قليلاً ثم
                        // ترمي دائماً عند النقطة نفسها.
                        consumeProgress(app, pending)
                        val attempts = storedAttempts(app, pending)
                        if (attempts >= MAX_PENDING_ATTEMPTS) {
                            // آخر محاولة فشلت: لا سجل يبعثها
                            // عند الإقلاع التالي، وإعلان توقف.
                            clearRecord = true
                        }
                        notifyTaskFailure(app, pending, title, attempts)
                    }
                } finally {
                    finishLaunch(clearRecord)
                }
            }
            jobs[id] = job
            if (pending != null) {
                pendingById[id] = pending.encode()
            } else {
                pendingById.remove(id)
            }
            // دفعة 5: إلغاء قبل بدء الجسم — finally لن
            // يُنفَّذ، فالإنهاء من هنا بمعنى الإلغاء
            // الصريح (محو سجل الاستئناف كما في الجسم).
            job.invokeOnCompletion {
                if (!bodyStarted.get()) {
                    finishLaunch(true)
                }
            }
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
    ): Job = scope.launch(dispatcher) {
        // الجولة 32: عمل منفصل يرمي (مصغّر/غلاف/
        // حفظ لقطة) كان يصل معالج الأعطال غير
        // الملتقطة فيُسقط العملية كلها رغم
        // SupervisorJob — نتيجته كسولة تُعاد عند
        // الحاجة، ففشله يُحتوى هنا بصدق ولا يموت
        // به التطبيق. الإلغاء وحده يمرّ.
        try {
            block()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Throwable) {
            // الجولة 34: Error أيضاً يُحتوى كما
            // Exception — يُعاد توليده كسولاً عند
            // الحاجة التالية ولا يسقط العملية.
        }
    }

    /** إلغاء مهمة جارية بمعرّفها (إيقاف صريح من المستخدم). */
    fun cancel(id: String) {
        jobs[id]?.cancel()
    }

    /**
     * تنفيذ [stop] ذرياً إن كان سجل المهام فارغاً
     * (البند 1673): إطلاق مهمة يسجّلها ويبدأ خدمتها
     * تحت قفل [jobs] نفسه، فلا مهمة تُطلق من خيط
     * خلفي بين فحص الفراغ وإيقاف الخدمة فتوقفها
     * الخدمةُ برقم بدئها أو تزيل إشعارها وهي جارية.
     * يعيد true إن نُفّذ الإيقاف.
     */
    internal fun stopServiceIfTasksIdle(stop: () -> Unit): Boolean =
        synchronized(jobs) {
            if (_tasks.value.isNotEmpty()) {
                false
            } else {
                stop()
                true
            }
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

    /**
     * إزالة إشعار تقدم العمليات الخلفية صراحة بمعرّفه
     * (دفعة 5): لا يُترك مصيره لـstopForeground وحده —
     * تحديثه كان بـnotify على المعرّف نفسه، وعلى جهاز
     * علي بقي عالقاً عند 100% بعد انتهاء المهمة.
     * يُستدعى عند فراغ سجل المهام فقط، فلا يزيل إشعار
     * مهمة أحدث جارية.
     */
    internal fun cancelProgressNotification(context: Context) {
        runCatching {
            val manager = context.getSystemService(
                Context.NOTIFICATION_SERVICE
            ) as NotificationManager
            manager.cancel(NOTIFICATION_ID)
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

    /**
     * علامات «هذا الإطلاق استئناف إقلاع» بمفتاح ترميز
     * المهمة (الجولة 25): يضعها [takePendingForResume]
     * عند قراءة السجل في الإقلاع ويستهلكها أول إطلاق
     * مطابق، فطلب المستخدم الصريح للمهمة نفسها لا
     * يُحسب استئنافاً ولا يرث عدّاد فشل سابق. ذاكرة
     * عملية فقط — موت العملية قبل الإطلاق يبقي السجل
     * والعدّاد كما هما للإقلاع التالي.
     */
    private val resumedMarks = ConcurrentHashMap.newKeySet<String>()

    /** فاصل عدّاد المحاولات عن ترميز المهمة في التخزين. */
    private const val ATTEMPT_SEPARATOR = "\u0002"

    private fun attemptEntry(attempts: Int, task: PendingBackgroundTask) =
        "$attempts$ATTEMPT_SEPARATOR${task.encode()}"

    private fun progressEntry(
        watermark: ProgressWatermark,
        task: PendingBackgroundTask
    ) = "${watermark.encode()}$ATTEMPT_SEPARATOR${task.encode()}"

    private fun storedProgress(
        context: Context,
        task: PendingBackgroundTask
    ): ProgressWatermark = synchronized(pendingLock) {
        val raw = prefs(context)
            .getStringSet(KEY_PROGRESS, emptySet())
            .orEmpty()
            .firstOrNull {
                it.substringAfter(ATTEMPT_SEPARATOR, "") == task.encode()
            }
            ?.substringBefore(ATTEMPT_SEPARATOR)
            ?: return@synchronized ProgressWatermark()
        ProgressWatermark.decode(raw)
    }

    /** مداخل مجموعة مخزَّنة بلا مدخل [task] (قابل للاستبدال). */
    private fun entriesWithout(
        context: Context,
        key: String,
        task: PendingBackgroundTask
    ): MutableSet<String> =
        prefs(context).getStringSet(key, emptySet())
            ?.filterNot {
                it.substringAfter(ATTEMPT_SEPARATOR, "") ==
                    task.encode()
            }?.toMutableSet() ?: mutableSetOf()

    private fun recordPending(
        context: Context,
        task: PendingBackgroundTask,
        attempts: Int,
        progress: ProgressWatermark = ProgressWatermark()
    ) {
        synchronized(pendingLock) {
            val prefs = prefs(context)
            val current = prefs.getStringSet(KEY_PENDING, emptySet())
                ?.toMutableSet() ?: mutableSetOf()
            current.add(task.encode())
            // عدّاد المهمة وعلامتها يُستبدلان لا يُراكمان:
            // مدخل واحد لكل مهمة بقيمتها الحالية.
            val counters = entriesWithout(context, KEY_ATTEMPTS, task)
            counters.add(attemptEntry(attempts, task))
            val marks = entriesWithout(context, KEY_PROGRESS, task)
            marks.add(progressEntry(progress, task))
            // commit لا apply: السجل يجب أن ينجو من موت
            // عملية فوري بعد بدء المهمة، وإلا ضاع الاستئناف.
            prefs.edit()
                .putStringSet(KEY_PENDING, current)
                .putStringSet(KEY_ATTEMPTS, counters)
                .putStringSet(KEY_PROGRESS, marks)
                .commit()
        }
    }

    /**
     * حفظ نسبة تقدم جديدة إن تجاوزت علامة الماء
     * (الجولة 26) — commit فتنجو من موت عملية فوري،
     * وبلا كتابة إن لم تتجاوزها فلا إغراق للقرص.
     */
    private fun recordProgressPercent(
        context: Context,
        task: PendingBackgroundTask,
        percent: Int
    ) {
        synchronized(pendingLock) {
            val current = storedProgress(context, task)
            if (percent <= current.bestPercent) return
            val marks = entriesWithout(context, KEY_PROGRESS, task)
            marks.add(
                progressEntry(
                    current.copy(
                        bestPercent = percent.coerceIn(0, 100)
                    ),
                    task
                )
            )
            prefs(context).edit()
                .putStringSet(KEY_PROGRESS, marks)
                .commit()
        }
    }

    /**
     * حفظ عدّاد «أُنجز» بلا إجمالي إن تجاوز علامة
     * الماء بفارق يستحق كتابة (الجولة 27) — commit
     * فتنجو من موت عملية فوري، والفارق الأدنى يمنع
     * إغراق القرص من مستدعٍ يُبلغ كل عنصر.
     */
    private fun recordProgressDone(
        context: Context,
        task: PendingBackgroundTask,
        done: Int
    ) {
        synchronized(pendingLock) {
            val current = storedProgress(context, task)
            if (!shouldRecordProgressDone(done, current.bestDone)) {
                return
            }
            val marks = entriesWithout(context, KEY_PROGRESS, task)
            marks.add(
                progressEntry(current.copy(bestDone = done), task)
            )
            prefs(context).edit()
                .putStringSet(KEY_PROGRESS, marks)
                .commit()
        }
    }

    /** فشل معلن يستهلك تقدمه فلا عفو عند الاستئناف. */
    private fun consumeProgress(
        context: Context,
        task: PendingBackgroundTask
    ) {
        synchronized(pendingLock) {
            val current = storedProgress(context, task)
            if (!current.progressedSinceLastStart()) {
                return
            }
            val marks = entriesWithout(context, KEY_PROGRESS, task)
            marks.add(
                progressEntry(current.stampedAtStart(), task)
            )
            prefs(context).edit()
                .putStringSet(KEY_PROGRESS, marks)
                .commit()
        }
    }

    /** بدءات المهمة بلا اكتمال؛ 0 لسجل قديم بلا عدّاد. */
    private fun storedAttempts(
        context: Context,
        task: PendingBackgroundTask
    ): Int = synchronized(pendingLock) {
        prefs(context).getStringSet(KEY_ATTEMPTS, emptySet())
            .orEmpty()
            .firstOrNull {
                it.substringAfter(ATTEMPT_SEPARATOR, "") == task.encode()
            }
            ?.substringBefore(ATTEMPT_SEPARATOR)
            ?.toIntOrNull()
            ?.coerceAtLeast(0)
            ?: 0
    }

    private fun clearPending(context: Context, task: PendingBackgroundTask) {
        synchronized(pendingLock) {
            val prefs = prefs(context)
            val current = prefs.getStringSet(KEY_PENDING, emptySet())
                ?.toMutableSet() ?: mutableSetOf()
            val removed = current.remove(task.encode())
            val counters = prefs.getStringSet(KEY_ATTEMPTS, emptySet())
                ?.toMutableSet() ?: mutableSetOf()
            val counterRemoved = counters.removeAll {
                it.substringAfter(ATTEMPT_SEPARATOR, "") == task.encode()
            }
            val marks = prefs.getStringSet(KEY_PROGRESS, emptySet())
                ?.toMutableSet() ?: mutableSetOf()
            val markRemoved = marks.removeAll {
                it.substringAfter(ATTEMPT_SEPARATOR, "") == task.encode()
            }
            if (removed || counterRemoved || markRemoved) {
                prefs.edit()
                    .putStringSet(KEY_PENDING, current)
                    .putStringSet(KEY_ATTEMPTS, counters)
                    .putStringSet(KEY_PROGRESS, marks)
                    .commit()
            }
        }
    }

    /**
     * إعلان فشل/توقف مهمة خلفية بإشعار (الجولة 25):
     * الفشل الصامت كان يترك المستخدم يظن العملية
     * اكتملت، والتوقف بعد استنفاد المحاولات بلا إعلان
     * يبدو نسياناً. إشعار واحد لكل مهمة يُستبدل عند
     * كل محاولة، قابل للإغلاق، يفتح التطبيق.
     */
    private fun notifyTaskFailure(
        context: Context,
        task: PendingBackgroundTask,
        title: String,
        attempts: Int
    ) {
        try {
            val manager = context.getSystemService(
                Context.NOTIFICATION_SERVICE
            ) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                manager.getNotificationChannel(CHANNEL_ID) == null
            ) {
                manager.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        "العمليات في الخلفية",
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        description =
                            "تقدم المسح والاستيراد والمزامنة والنسخ الاحتياطي"
                    }
                )
            }
            val openIntent = Intent(
                context, com.example.MainActivity::class.java
            ).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val text = backgroundTaskFailureText(title, attempts)
            val notification = NotificationCompat.Builder(
                context, CHANNEL_ID
            )
                .setContentTitle("مشغل AW — عملية في الخلفية")
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setSmallIcon(com.example.R.drawable.ic_stat_download)
                .setAutoCancel(true)
                .setContentIntent(
                    PendingIntent.getActivity(
                        context,
                        BACKGROUND_TASK_FAILURE_NOTIFICATION_ID,
                        openIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or
                            PendingIntent.FLAG_IMMUTABLE
                    )
                )
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build()
            manager.notify(
                backgroundTaskFailureNotificationTag(task.encode()),
                BACKGROUND_TASK_FAILURE_NOTIFICATION_ID,
                notification
            )
        } catch (_: Exception) {
            // إذن إشعارات مرفوض/نظام غريب: العدّاد والسجل
            // يعملان على أي حال، والإعلان وحده يتعذر.
        }
    }

    /**
     * محو سجل مهمة معلقة بلا تنفيذ (الجولة 24): نوع
     * مجهول من نسخة أحدث/أقدم أو معاملات تالفة كانت
     * تبقى في السجل للأبد وتُفحص عند كل إقلاع.
     */
    fun clearPendingTask(context: Context, task: PendingBackgroundTask) {
        // الجولة 30: علامة «مستأنفة» الموضوعة عند
        // قراءة الإقلاع تُمحى مع السجل — بقاؤها كان
        // يحسب أول طلب يدوي لاحق للمهمة نفسها
        // استئنافاً بعدّاد محاولات لم يبدأه صاحبه.
        resumedMarks.remove(task.encode())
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
            val raw = prefs(context)
                .getStringSet(KEY_PENDING, emptySet()).orEmpty()
            val decoded = raw.mapNotNull {
                PendingBackgroundTask.decode(it)
            }
            // الجولة 31: مدخل لا يُفكّ ترميزه أصلاً
            // (نوع فارغ) كان يبقى في السجل للأبد
            // يُفحص عند كل إقلاع ولا يصل المستدعي
            // ليمحوه — يُقلم هنا مع عدّاده وعلامته.
            val corrupt = raw.filter {
                PendingBackgroundTask.decode(it) == null
            }.toSet()
            if (corrupt.isNotEmpty()) {
                val prefs = prefs(context)
                fun pruned(key: String): Set<String> =
                    prefs.getStringSet(key, emptySet()).orEmpty()
                        .filterNot {
                            it.substringAfter(
                                ATTEMPT_SEPARATOR, ""
                            ) in corrupt
                        }.toSet()
                prefs.edit()
                    .putStringSet(KEY_PENDING, raw - corrupt)
                    .putStringSet(KEY_ATTEMPTS, pruned(KEY_ATTEMPTS))
                    .putStringSet(KEY_PROGRESS, pruned(KEY_PROGRESS))
                    .commit()
            }
            decoded
        }

    /**
     * قراءة سجل الاستئناف عند الإقلاع (الجولة 25):
     * كـ[pendingTasks] وتعلّم كل مهمة «مستأنفة» فيُحسب
     * إطلاقها التالي على عدّاد محاولاتها لا بدءاً
     * جديداً بطلب المستخدم. تُستدعى مرة عند الإقلاع
     * قبل إعادة إطلاق المهام.
     */
    fun takePendingForResume(
        context: Context
    ): List<PendingBackgroundTask> {
        val tasks = pendingTasks(context)
        for (task in tasks) resumedMarks.add(task.encode())
        return tasks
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

    /**
     * أحدث رقم بدء وصل الخدمة (الجولة 31): إيقاف
     * الخدمة عند فراغ السجل برقمه وحده — إيقاف
     * مطلق كان قد يهدم خدمة بدأتها مهمة أحدث
     * وصل بدؤها بعد فراغ لحظي.
     */
    @Volatile
    private var latestStartId: Int = 0

    override fun onBind(intent: Intent?): IBinder? = null

    /**
     * ترقية أمامية فورية بإشعار أدنى (دفعة ANR
     * 2026-12-28): ‏ForegroundServiceDidNotStartInTime
     * ظهر 5 مرات (1.0.74/1.0.78، بصمات أندرويد حقيقية)
     * ولا ظهور بعدها — لكن المسار كان ينتظر رسالة
     * onStartCommand ثم يبني قناة وإشعاراً كاملاً قبل
     * startForeground، فخيط رئيسي مشغول أو إيقاف/بدء
     * متسابقان قد يفوّتان مهلة النظام (~5 ثوانٍ).
     * الآن الترقية في onCreate نفسها — أول رسالة تصل
     * الخدمة — بإشعار أدنى، وonStartCommand يحدّثه
     * بالكامل. فشل الكامل لا يعني الاستسلام: يُعاد
     * بالأدنى قبل أي stopSelf، لأن إيقاف النفس قبل
     * الترقية لا يعفي من استثناء المهلة.
     */
    override fun onCreate() {
        super.onCreate()
        promoteToForeground(minimal = true)
    }

    /** يعيد true إن صارت الخدمة أمامية فعلاً. */
    private fun promoteToForeground(minimal: Boolean): Boolean {
        // الجولة 34: بناء القناة/الإشعار داخل احتواء —
        // فشله لا يسقط العملية والمهام جارية.
        try {
            createChannel()
            val notification = if (minimal) {
                buildMinimalNotification()
            } else {
                buildNotification(BackgroundTasks.tasks.value)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    BackgroundTasks.NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(BackgroundTasks.NOTIFICATION_ID, notification)
            }
            return true
        } catch (_: Exception) {
            if (!minimal) return promoteToForeground(minimal = true)
            return false
        }
    }

    private fun buildMinimalNotification(): android.app.Notification =
        NotificationCompat.Builder(this, BackgroundTasks.CHANNEL_ID)
            .setContentTitle("مشغل AW يعمل في الخلفية")
            .setSmallIcon(com.example.R.drawable.ic_stat_download)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {
        latestStartId = startId
        if (!promoteToForeground(minimal = false)) {
            // رفض النظام الترقية حتى بالأدنى: لا نسقط
            // شيئاً — المهام جارية في نطاق التطبيق وتكمل.
            stopSelf()
            return START_NOT_STICKY
        }
        // دفعة 5 (إشعار علي العالق): بدء خدمة وصل بعد
        // انتهاء آخر مهمة (سباق startForegroundService
        // مع اكتمال سريع) كان يُبقي خدمة أمامية بإشعار
        // وسجلّها فارغ، والجامع القائم لا يصله انبعاث
        // جديد لأن القيمة فارغة أصلاً — إشعار دائم بلا
        // مهمة. startForeground استُدعي أعلاه وفاءً
        // بعقد البدء الأمامي، ثم الإزالة والإيقاف فوراً.
        if (BackgroundTasks.tasks.value.isEmpty()) {
            // البند 1673: الفراغ والإيقاف ذريان — مهمة
            // أُطلقت من خيط خلفي بعد الفحص الأول تُبقي
            // الخدمة، فيكمل هذا البدء لمراقبتها.
            val stopped =
                BackgroundTasks.stopServiceIfTasksIdle {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    BackgroundTasks
                        .cancelProgressNotification(this)
                    stopSelf(startId)
                }
            if (stopped) return START_NOT_STICKY
        }
        if (observeJob?.isActive != true) {
            observeJob = serviceScope.launch {
                BackgroundTasks.tasks.collect {
                    // القيمة الحالية لا الانبعاث وحده:
                    // انبعاث قديم غير فارغ لا يعيد نشر
                    // إشعار مهمة انتهت وأُلغي إشعارها.
                    // البند 1673: رقم البدء يُلتقط قبل
                    // الفحص، والفراغ والإيقاف ذريان تحت
                    // قفل الإطلاق — مهمة أُطلقت بين
                    // الانبعاث والتنفيذ تُبقي الخدمة
                    // وإشعارها، ولا يُقرأ latestStartId
                    // لحظة الإيقاف فيُوقف بدءٌ جديد.
                    val capturedStartId = latestStartId
                    val stopped =
                        BackgroundTasks.stopServiceIfTasksIdle {
                            stopForeground(
                                STOP_FOREGROUND_REMOVE
                            )
                            BackgroundTasks
                                .cancelProgressNotification(
                                    this@BackgroundTaskService
                                )
                            stopSelf(capturedStartId)
                        }
                    if (!stopped) {
                        val tasks = BackgroundTasks.tasks.value
                        if (tasks.isNotEmpty()) {
                            val manager = getSystemService(
                                Context.NOTIFICATION_SERVICE
                            ) as NotificationManager
                            try {
                                manager.notify(
                                    BackgroundTasks.NOTIFICATION_ID,
                                    buildNotification(tasks)
                                )
                            } catch (_: Throwable) {
                                // إذن إشعارات مرفوض أو فشل
                                // بناء إشعار — العمل يكمل
                                // صامتاً ولا يسقط جامع
                                // الخدمة العملية.
                            }
                        }
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        observeJob?.cancel()
        // دفعة 5: خدمة تُهدم وسجلّها فارغ لا تترك
        // إشعار تقدم يتيماً خلفها. مهام جارية فعلاً
        // إشعارها يخصّ خدمة أحدث فلا يُمسّ.
        if (BackgroundTasks.tasks.value.isEmpty()) {
            BackgroundTasks.cancelProgressNotification(this)
        }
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

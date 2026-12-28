package com.example.media

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/**
 * فرز ليلي تلقائي (اقتراح وافق عليه علي 2026-12-27:
 * «فرز ليلي تلقائي عند الشحن والواي فاي وتقرير صباحي
 * قصير» — «نفّذ كل الاقتراحات»).
 *
 * الاختيار المعلن: **مغلق افتراضياً ولا يعمل إلا بتفعيل
 * صريح من علي أول مرة** — لأنه يرسل بيانات وصفية إلى
 * Gemini من تلقاء نفسه ليلاً، وموافقة العينات (3362)
 * سابقة التطبيق: لا رفع بلا موافقة صريحة، فلا فرز
 * ليلي بلا تفعيل صريح. التفعيل مفتاح واضح في شاشة
 * المنظّم والإعدادات، وإيقافه يلغي العمل المجدول فوراً.
 *
 * قيود WorkManager: شحن + شبكة غير مقيدة (واي فاي)
 * فقط — لا عمل على بطارية ولا على بيانات جوال. النافذة
 * ليلية (الاستحقاق 02:00 وحارس وقت حتى 07:30) فلا إزعاج
 * نهاري، والتقرير الصباحي واحد: بطاقة داخل التطبيق +
 * إشعار صامت منخفض الأهمية بمعرّف ثابت يُستبدل لا
 * يتكرر، ومفتاح ليلة يمنع تقريرين لليلة واحدة.
 *
 * موافقة العينات محترمة ليلاً كما نهاراً: بيانات وصفية
 * فقط ما لم تكن موافقة العينات مفتوحة لحظة الرفع.
 * الاستئناف من حالة مهمة محفوظة ([OrganizerJobStore])
 * فلا تكرار لعمل منجز، وبصمة مكتبة لم تتغير تعني لا
 * فرز ولا تقرير جديد.
 */

// --------------------------------------------------------------------
// منطق نقي
// --------------------------------------------------------------------

/** بداية نافذة الفرز الليلي المحلية. */
val NIGHT_SORT_START_TIME: LocalTime = LocalTime.of(2, 0)

/**
 * نهاية نافذة الفرز الليلي المحلية. لا flex في الطلب
 * الدوري: نافذة flex تقع في آخر الفترة فتفتح 22:00
 * مساءً لا 02:00؛ بدلها استحقاق 02:00 وقيود تؤجل،
 * وحارس وقت في العامل يرفض التشغيل خارج النافذة إن
 * تأخرت القيود إلى النهار.
 */
val NIGHT_SORT_END_TIME: LocalTime = LocalTime.of(7, 30)

/** هل الوقت داخل نافذة الفرز الليلي (02:00–07:30)؟ */
fun isNightSortWindow(
    atMs: Long,
    zone: ZoneId = ZoneId.systemDefault()
): Boolean {
    val time = Instant.ofEpochMilli(atMs).atZone(zone).toLocalTime()
    return time >= NIGHT_SORT_START_TIME && time < NIGHT_SORT_END_TIME
}

/** قيود الفرز الليلي: شحن + واي فاي فقط، لا غير. */
fun nightSortConstraints(): Constraints =
    Constraints.Builder()
        .setRequiresCharging(true)
        .setRequiredNetworkType(NetworkType.UNMETERED)
        .build()

/** مللي ثانية حتى نافذة الليلة التالية (اليوم إن لم تحن بعد). */
fun nightSortInitialDelayMs(
    nowMs: Long,
    zone: ZoneId = ZoneId.systemDefault()
): Long {
    val now = Instant.ofEpochMilli(nowMs).atZone(zone)
    var next: ZonedDateTime = now.toLocalDate()
        .atTime(NIGHT_SORT_START_TIME).atZone(zone)
    if (!next.isAfter(now)) next = next.plusDays(1)
    return (next.toInstant().toEpochMilli() - nowMs).coerceAtLeast(0L)
}

/**
 * مفتاح ليلة التقرير: تاريخ الليلة التي بدأت فيها
 * النافذة (فرز 02:00–07:30 يعود لليلة اليوم نفسه،
 * وفرز بعد منتصف الليل قبل 02:00 لليلة أمس).
 */
fun nightSortNightKey(
    atMs: Long,
    zone: ZoneId = ZoneId.systemDefault()
): String {
    val at = Instant.ofEpochMilli(atMs).atZone(zone)
    val date: LocalDate = if (at.toLocalTime() < NIGHT_SORT_START_TIME) {
        at.toLocalDate().minusDays(1)
    } else {
        at.toLocalDate()
    }
    return date.toString()
}

/**
 * بصمة ما يبرر فرزاً ليلياً جديداً: عناصر المكتبة +
 * قواعد التعلّم + موافقة العينات. لم تتغير = لا عمل
 * مكرر ولا تقرير مكرر.
 */
fun nightSortLibraryHash(
    itemIds: Collection<String>,
    learnedRuleIds: Collection<String>,
    samplesConsent: Boolean
): String {
    val raw = buildString {
        append(itemIds.sorted().joinToString(","))
        append('|')
        append(learnedRuleIds.sorted().joinToString(","))
        append('|')
        append(if (samplesConsent) "samples" else "metadata")
    }
    return MessageDigest.getInstance("SHA-256")
        .digest(raw.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
        .take(32)
}

/** هل يعمل الفرز الليلي الآن؟ مغلق/لا جديد/مكتبة فارغة = لا. */
fun shouldRunNightSort(
    enabled: Boolean,
    itemCount: Int,
    libraryHash: String,
    lastCompletedHash: String,
    hasResumableJob: Boolean
): Boolean {
    if (!enabled || itemCount <= 0) return false
    if (hasResumableJob) return true
    return libraryHash != lastCompletedHash
}

/** تقرير صباحي قصير واحد لليلة واحدة. */
data class NightSortReport(
    val nightKey: String,
    val sortedCount: Int,
    val doubtCount: Int,
    val geminiRequests: Int,
    val remainingCount: Int = 0,
    val finishedAtMs: Long,
    val error: String = ""
) {
    /** سطر التقرير الواحد للبطاقة والإشعار. */
    val arabicSummary: String
        get() = if (error.isNotBlank()) {
            "فرز الليلة لم يكتمل: $error"
        } else {
            buildString {
                append("فرز الليلة: $sortedCount مقطعاً فُرز")
                append("، $doubtCount بقي مشكوكاً")
                append("، $geminiRequests طلب Gemini")
                if (remainingCount > 0) {
                    append("، و$remainingCount ينتظر الاستئناف")
                }
                append('.')
            }
        }
}

/**
 * يبني تقرير الليلة من قرارات جديدة فقط (دلتا عن ما
 * قبل التشغيل) فلا يُحسب منجز سابق ثانية عند الاستئناف.
 */
fun buildNightSortReport(
    nightKey: String,
    newDecisions: List<OrganizerDecision>,
    geminiRequestsDelta: Int,
    remainingCount: Int,
    finishedAtMs: Long
): NightSortReport {
    val distinct = newDecisions.distinctBy { it.itemId }
    return NightSortReport(
        nightKey = nightKey,
        sortedCount = distinct.count {
            it.personName != AI_UNASSIGNED_FOLDER_NAME
        },
        doubtCount = distinct.count {
            it.personName == AI_UNASSIGNED_FOLDER_NAME
        },
        geminiRequests = geminiRequestsDelta.coerceAtLeast(0),
        remainingCount = remainingCount.coerceAtLeast(0),
        finishedAtMs = finishedAtMs
    )
}

/**
 * يقرر مصير إعداد الفرز الليلي — درز نقي: تفعيل يجدول،
 * إيقاف يلغي العمل المجدول فوراً ولا يجدول شيئاً.
 */
fun applyNightSortSetting(
    enabled: Boolean,
    schedule: () -> Unit,
    cancel: () -> Unit
) {
    if (enabled) schedule() else cancel()
}

// --------------------------------------------------------------------
// مخزن الإعداد والتقرير
// --------------------------------------------------------------------

class NightSortStore(context: Context) {
    private val prefs =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** مغلق افتراضياً — تفعيل صريح فقط (انظر رأس الملف). */
    fun isEnabled(): Boolean = prefs.getBoolean(KEY_ENABLED, false)

    fun setEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).commit()
    }

    fun lastCompletedHash(): String =
        prefs.getString(KEY_LAST_HASH, "").orEmpty()

    fun setLastCompletedHash(hash: String) {
        prefs.edit().putString(KEY_LAST_HASH, hash).commit()
    }

    fun loadReport(): NightSortReport? {
        val raw = prefs.getString(KEY_REPORT, null) ?: return null
        return runCatching {
            val obj = JSONObject(raw)
            NightSortReport(
                nightKey = obj.optString("nightKey"),
                sortedCount = obj.optInt("sortedCount", 0),
                doubtCount = obj.optInt("doubtCount", 0),
                geminiRequests = obj.optInt("geminiRequests", 0),
                remainingCount = obj.optInt("remainingCount", 0),
                finishedAtMs = obj.optLong("finishedAtMs", 0L),
                error = obj.optString("error")
            )
        }.getOrNull()?.takeIf { it.nightKey.isNotBlank() }
    }

    /**
     * يحفظ تقرير الليلة؛ يعيد true إن أول تقرير لهذه
     * الليلة (يُشعَر مرة واحدة)، وfalse إن تحديث صامت
     * لتقرير الليلة نفسها — بطاقة واحدة لا مكررة أبداً.
     */
    fun saveReport(report: NightSortReport): Boolean {
        val isFirstForNight = loadReport()?.nightKey != report.nightKey
        val obj = JSONObject()
            .put("nightKey", report.nightKey)
            .put("sortedCount", report.sortedCount)
            .put("doubtCount", report.doubtCount)
            .put("geminiRequests", report.geminiRequests)
            .put("remainingCount", report.remainingCount)
            .put("finishedAtMs", report.finishedAtMs)
            .put("error", report.error)
        prefs.edit().putString(KEY_REPORT, obj.toString()).commit()
        return isFirstForNight
    }

    /** إخفاء بطاقة التقرير بعد قراءتها. */
    fun clearReport() {
        prefs.edit().remove(KEY_REPORT).commit()
    }

    companion object {
        private const val PREFS_NAME = "aw_night_sort_prefs"
        private const val KEY_ENABLED = "night_sort_enabled"
        private const val KEY_LAST_HASH = "night_sort_last_hash"
        private const val KEY_REPORT = "night_sort_report_v1"
    }
}

// --------------------------------------------------------------------
// جدولة WorkManager
// --------------------------------------------------------------------

object NightSortScheduler {
    const val UNIQUE_WORK_NAME = "aw_night_sort"

    /** طلب دوري ليلي بقيود الشحن+الواي فاي وحدها. */
    fun buildRequest(nowMs: Long): PeriodicWorkRequest =
        PeriodicWorkRequestBuilder<NightSortWorker>(
            1, TimeUnit.DAYS
        )
            .setConstraints(nightSortConstraints())
            .setInitialDelay(
                nightSortInitialDelayMs(nowMs), TimeUnit.MILLISECONDS
            )
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES
            )
            .addTag(UNIQUE_WORK_NAME)
            .build()

    /**
     * يفعّل/يوقف الفرز الليلي: الإيقاف يلغي العمل
     * المجدول والجاري فوراً، والتفعيل يجدول دورياً
     * (UPDATE فيلتقط أي تغيير قيود/نافذة).
     */
    fun setEnabled(context: Context, enabled: Boolean) {
        NightSortStore(context).setEnabled(enabled)
        val workManager = WorkManager.getInstance(context)
        applyNightSortSetting(
            enabled = enabled,
            schedule = {
                workManager.enqueueUniquePeriodicWork(
                    UNIQUE_WORK_NAME,
                    ExistingPeriodicWorkPolicy.UPDATE,
                    buildRequest(System.currentTimeMillis())
                )
            },
            cancel = {
                workManager.cancelUniqueWork(UNIQUE_WORK_NAME)
            }
        )
    }

    /** عند إقلاع التطبيق: إعادة تأكيد الجدولة إن مفعّلاً. */
    fun ensureScheduled(context: Context) {
        if (!NightSortStore(context).isEnabled()) return
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            buildRequest(System.currentTimeMillis())
        )
    }
}

// --------------------------------------------------------------------
// العامل الليلي
// --------------------------------------------------------------------

/**
 * عامل الفرز الليلي: يستأنف مهمة محفوظة أو يخطط جديدة
 * بقواعد التعلّم، بيانات وصفية فقط ما لم تكن موافقة
 * العينات مفتوحة، ويحفظ بعد كل طلب فإيقاف الشحن/الواي
 * فاي لا يضيّع منجزاً ولا يكرره. تقرير صباحي واحد.
 */
class NightSortWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val context = applicationContext
        val nightStore = NightSortStore(context)
        if (!nightStore.isEnabled()) return Result.success()
        // قيود تأخرت إلى النهار: لا فرز نهاري، والفترة
        // التالية تحاول الليلة القادمة من المحفوظ.
        if (!isNightSortWindow(System.currentTimeMillis())) {
            return Result.success()
        }

        val nowMs = System.currentTimeMillis()
        val nightKey = nightSortNightKey(nowMs)
        return try {
            runNightSort(context, nightStore, nightKey, nowMs)
        } catch (e: CancellationException) {
            // قيود انقطعت (شحن/واي فاي): الحالة محفوظة
            // بعد كل طلب، وWorkManager يعيد عند عودتها.
            throw e
        } catch (e: Exception) {
            val report = NightSortReport(
                nightKey = nightKey,
                sortedCount = 0,
                doubtCount = 0,
                geminiRequests = 0,
                finishedAtMs = System.currentTimeMillis(),
                // تقرير الصباح عربي مصنّف أيضاً، لا إنجليزية خام.
                error = organizerErrorInfo(e).arabicMessage
            )
            if (nightStore.saveReport(report)) {
                notifyMorningReport(context, report)
            }
            if (runAttemptCount < MAX_NIGHT_ATTEMPTS) {
                Result.retry()
            } else {
                Result.success()
            }
        }
    }

    private suspend fun runNightSort(
        context: Context,
        nightStore: NightSortStore,
        nightKey: String,
        nowMs: Long
    ): Result {
        val folderStore = AiPersonFolderStore(context)
        val jobStore = OrganizerJobStore(context)
        val learnedStore = OrganizerLearnedRuleStore(context)
        val sampleEncoder = AudioSampleEncoder(context)
        val geminiSorter = GeminiMediaSorter()

        val items = withContext(Dispatchers.IO) {
            val persistence = LibraryPersistence(context)
            (persistence.loadAudios() + persistence.loadVideos())
                .distinctBy { it.id }
        }
        val foldersBefore = folderStore.loadFolders()
        val learnedRules = learnedStore.loadRules()
        // 3362 ليلاً كما نهاراً: عينات بموافقة صريحة قائمة فقط.
        val samplesConsent = context
            .getSharedPreferences(SMART_SORT_PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_INCLUDE_AUDIO_SAMPLES, false)
        val libraryHash = nightSortLibraryHash(
            itemIds = items.map { it.id },
            learnedRuleIds = learnedRules.map { it.id },
            samplesConsent = samplesConsent
        )
        val savedJob = jobStore.loadJob()
        val resumableJob = savedJob?.first?.takeIf { it.isResumable }
        if (!shouldRunNightSort(
                enabled = nightStore.isEnabled(),
                itemCount = items.size,
                libraryHash = libraryHash,
                lastCompletedHash = nightStore.lastCompletedHash(),
                hasResumableJob = resumableJob != null
            )
        ) {
            return Result.success()
        }

        val validIds = items.map { it.id }.toSet()
        val itemsById = items.associateBy { it.id }
        val job: OrganizerJobState
        val jobFoldersBefore: List<AiPersonFolder>
        if (resumableJob != null) {
            job = resumableJob
            jobFoldersBefore = savedJob.second
        } else {
            val voiceprints = withContext(Dispatchers.IO) {
                runCatching {
                    LibraryPersistence(context)
                        .loadVoiceprints()
                        .filter { it.modelVersion == VOICEPRINT_MODEL_VERSION }
                        .associate { it.trackKey to it.toTrackVoiceprint() }
                }.getOrDefault(emptyMap())
            }
            val manualAssignments = foldersBefore
                .filter { it.matchSource == AiAudioMatchSource.MANUAL }
                .flatMap { folder -> folder.itemIds.map { it to folder.name } }
                .toMap()
            val existingAssignments = foldersBefore
                .flatMap { folder -> folder.itemIds.map { it to folder.name } }
                .toMap()
            val cache = withContext(Dispatchers.IO) { jobStore.loadCache() }
            val plan = withContext(Dispatchers.Default) {
                planOrganizerClusters(
                    items = items,
                    voiceprints = voiceprints,
                    knownFolderNames = foldersBefore.map { it.name },
                    existingAssignments = existingAssignments,
                    manualAssignments = manualAssignments,
                    cache = cache,
                    learnedRules = learnedRules
                )
            }
            job = newOrganizerJob(
                id = "night-$nightKey",
                plan = plan,
                useSamples = samplesConsent,
                nowMs = nowMs
            )
            jobFoldersBefore = foldersBefore
        }

        val decisionsBeforeIds = job.decisions.map { it.itemId }.toSet()
        val requestsBefore = job.geminiRequestsDone
        val knownNames = foldersBefore.map { it.name } +
            job.clusters.map { it.plan.candidateName }

        fun applyDecisions(current: OrganizerJobState) {
            if (current.decisions.isEmpty()) return
            val entries = current.decisions
                .distinctBy { it.itemId }
                .map { decision ->
                    AudioClassificationEntry(
                        itemId = decision.itemId,
                        personName = decision.personName,
                        usedAudioSample = decision.usedAudioSample,
                        reason = decision.reason,
                        confidence = decision.confidence
                    )
                }
            val merged = mergeAudioFolderAssignments(
                existing = folderStore.loadFolders(),
                assignments = entries,
                validAudioIds = validIds
            )
            folderStore.saveFolders(merged)
        }

        fun cacheFinished(current: OrganizerJobState) {
            val fresh = current.clusters
                .filter {
                    it.status == OrganizerClusterStatus.DONE &&
                        it.plan.needsGemini &&
                        it.decidedName.isNotBlank() &&
                        it.decidedName != AI_UNASSIGNED_FOLDER_NAME &&
                        it.plan.fingerprint.isNotBlank()
                }
                .associate { cluster ->
                    cluster.plan.fingerprint to CachedOrganizerDecision(
                        personName = cluster.decidedName,
                        confidence = cluster.confidence,
                        reason = cluster.reason,
                        decidedAtMs = System.currentTimeMillis()
                    )
                }
            if (fresh.isNotEmpty()) jobStore.mergeCache(fresh)
        }

        // قرارات محلية/مستأنفة تُطبق وتحفظ فوراً قبل أي طلب.
        applyDecisions(job)
        withContext(Dispatchers.IO) { jobStore.saveJob(job, jobFoldersBefore) }

        val finished = runOrganizerJob(
            initialJob = job,
            itemsById = itemsById,
            knownFolderNames = knownNames,
            classifyBatch = { requests ->
                val batch = withContext(Dispatchers.IO) {
                    requests.map { request ->
                        // موافقة قائمة لحظة الرفع، لا لحظة التخطيط.
                        val consentNow = context.getSharedPreferences(
                            SMART_SORT_PREFS_NAME, Context.MODE_PRIVATE
                        ).getBoolean(KEY_INCLUDE_AUDIO_SAMPLES, false)
                        val wav = if (request.wantSample && consentNow) {
                            sampleEncoder.extractCompactWavSample(request.item)
                        } else {
                            null
                        }
                        request.item to wav
                    }
                }
                val hints = requests.associate { request ->
                    request.item.id to buildString {
                        append("ممثل عنقود من ${request.clusterSize} مقطعاً متشابهاً")
                        if (request.candidateName.isNotBlank()) {
                            append("؛ الاسم المرشح محلياً: ${request.candidateName}")
                        }
                        if (request.reason.isNotBlank()) {
                            append("؛ سبب التحقق: ${request.reason}")
                        }
                    }
                }
                geminiSorter.classifyAudioBatch(
                    batch = batch,
                    knownFolderNames = knownNames
                        .filter {
                            it.isNotBlank() && it != AI_UNASSIGNED_FOLDER_NAME
                        }
                        .distinct(),
                    clusterHints = hints
                )
            },
            isTransientFailure = { e -> geminiSorter.isTransientAiFailure(e) },
            shouldPause = { !nightStore.isEnabled() },
            onUpdate = { progress ->
                applyDecisions(progress.job)
                withContext(Dispatchers.IO) {
                    jobStore.saveJob(progress.job, jobFoldersBefore)
                    cacheFinished(progress.job)
                }
            }
        )

        withContext(Dispatchers.IO) {
            jobStore.saveJob(finished, jobFoldersBefore)
            cacheFinished(finished)
        }
        applyDecisions(finished)

        // عداد قواعد التعلّم المطبقة في هذه الليلة.
        val learnedApplied = finished.clusters
            .filter {
                it.status == OrganizerClusterStatus.DONE &&
                    it.plan.learnedRuleId.isNotBlank()
            }
            .flatMap { cluster ->
                List(cluster.plan.itemIds.size) { cluster.plan.learnedRuleId }
            }
        learnedStore.recordApplications(
            appliedRuleIds = learnedApplied,
            itemCount = learnedApplied.size,
            nowMs = System.currentTimeMillis()
        )

        val newDecisions = finished.decisions
            .filter { it.itemId !in decisionsBeforeIds }
        val report = buildNightSortReport(
            nightKey = nightKey,
            newDecisions = newDecisions,
            geminiRequestsDelta = finished.geminiRequestsDone - requestsBefore,
            remainingCount = finished.remainingItems,
            finishedAtMs = System.currentTimeMillis()
        )
        if (nightStore.saveReport(report)) {
            notifyMorningReport(context, report)
        }

        val complete = finished.status == OrganizerJobStatus.DONE &&
            finished.failedClusters == 0
        if (complete) {
            nightStore.setLastCompletedHash(libraryHash)
            return Result.success()
        }
        // جزئي/فشل عابر: إعادة بتراجع ما دامت القيود قائمة،
        // وإلا الليلة التالية تستأنف من المحفوظ بلا تكرار.
        return if (runAttemptCount < MAX_NIGHT_ATTEMPTS &&
            nightStore.isEnabled()
        ) {
            Result.retry()
        } else {
            Result.success()
        }
    }

    companion object {
        private const val MAX_NIGHT_ATTEMPTS = 3
        private const val SMART_SORT_PREFS_NAME = "smart_sort_prefs"
    }
}

/**
 * إشعار التقرير الصباحي: صامت منخفض الأهمية بمعرّف
 * ثابت — يظهر في الصباح بلا إزعاج ليلي، ويُستبدل لا
 * يتكدس. البطاقة داخل التطبيق هي الأصل إن مُنع الإشعار.
 */
internal fun notifyMorningReport(context: Context, report: NightSortReport) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(
            context, Manifest.permission.POST_NOTIFICATIONS
        ) != PackageManager.PERMISSION_GRANTED
    ) {
        return
    }
    val manager = context.getSystemService(NotificationManager::class.java)
        ?: return
    if (manager.getNotificationChannel(NIGHT_SORT_CHANNEL_ID) == null) {
        manager.createNotificationChannel(
            NotificationChannel(
                NIGHT_SORT_CHANNEL_ID,
                "تقرير الفرز الليلي",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "تقرير صباحي قصير واحد عن الفرز الليلي"
                setSound(null, null)
                enableVibration(false)
            }
        )
    }
    val notification = NotificationCompat.Builder(context, NIGHT_SORT_CHANNEL_ID)
        .setSmallIcon(android.R.drawable.stat_sys_download_done)
        .setContentTitle("تقرير الفرز الليلي")
        .setContentText(report.arabicSummary)
        .setStyle(NotificationCompat.BigTextStyle().bigText(report.arabicSummary))
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .setSilent(true)
        .setAutoCancel(true)
        .build()
    runCatching {
        NotificationManagerCompat.from(context)
            .notify(NIGHT_SORT_NOTIFICATION_ID, notification)
    }
}

private const val NIGHT_SORT_CHANNEL_ID = "aw_night_sort_report"
private const val NIGHT_SORT_NOTIFICATION_ID = 61027

package com.example.media

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first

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
    /** انتهى مسح في هذه الجلسة (لعرض ملخصه). */
    val finished: Boolean = false
)

class VoiceprintWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val storage = LibraryPersistence(applicationContext)
        val decoder = AudioWindowDecoder(applicationContext)
        val engine = SherpaSpeakerEngine.create(applicationContext)
            ?: return Result.failure(
                workDataOf(KEY_ERROR to ERROR_ENGINE_UNAVAILABLE)
            )
        try {
            val extractor = VoiceprintExtractor(decoder, engine)
            val onlyTrackKey = inputData.getString(KEY_ONLY_TRACK_KEY)
            val items = (storage.loadAudios() + storage.loadVideos())
                .distinctBy { personTrackKey(it) }
                .filter { onlyTrackKey == null || personTrackKey(it) == onlyTrackKey }
            val existing = storage.loadVoiceprints()
                .associateBy { it.trackKey }
            val pending = items.filter { item ->
                val stored = existing[personTrackKey(item)]
                stored == null ||
                    stored.modelVersion != VOICEPRINT_MODEL_VERSION ||
                    stored.fileFingerprint != decoder.fileFingerprint(item)
            }
            var done = 0
            var embedded = 0
            var failed = 0
            setProgress(
                workDataOf(
                    KEY_DONE to 0,
                    KEY_TOTAL to pending.size,
                    KEY_EMBEDDED to 0,
                    KEY_FAILED to 0
                )
            )
            for (item in pending) {
                currentCoroutineContext().ensureActive()
                if (isStopped) break
                val result = extractor.extract(item)
                // إلغاء أثناء الاستدلال (إيقاف/حذف البصمات):
                // لا حفظ بعد الإلغاء، فلا تعود بصمة محذوفة.
                currentCoroutineContext().ensureActive()
                if (isStopped) break
                storage.saveVoiceprint(
                    result.toEntity(
                        fileFingerprint = decoder.fileFingerprint(item),
                        modelVersion = VOICEPRINT_MODEL_VERSION,
                        nowMs = System.currentTimeMillis()
                    )
                )
                done++
                if (result.embedding != null) embedded++ else failed++
                setProgress(
                    workDataOf(
                        KEY_DONE to done,
                        KEY_TOTAL to pending.size,
                        KEY_EMBEDDED to embedded,
                        KEY_FAILED to failed
                    )
                )
            }
            return Result.success(
                workDataOf(
                    KEY_DONE to done,
                    KEY_TOTAL to pending.size,
                    KEY_EMBEDDED to embedded,
                    KEY_FAILED to failed
                )
            )
        } finally {
            engine.close()
        }
    }

    companion object {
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

        /**
         * بدء/استئناف مسح المكتبة: عمل فريد، طلب جديد
         * أثناء مسح جارٍ يُبقي الجاري (KEEP) فلا مسحان
         * يتنافسان على المحرك.
         */
        fun enqueueScan(context: Context) {
            val request = OneTimeWorkRequestBuilder<VoiceprintWorker>()
                .addTag(UNIQUE_SCAN_WORK)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_SCAN_WORK, ExistingWorkPolicy.KEEP, request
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
            wm.cancelUniqueWork(UNIQUE_SCAN_WORK)
            wm.cancelUniqueWork(UNIQUE_INCREMENTAL_WORK)
            awaitUniqueWorkFinished(wm, UNIQUE_SCAN_WORK)
            awaitUniqueWorkFinished(wm, UNIQUE_INCREMENTAL_WORK)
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

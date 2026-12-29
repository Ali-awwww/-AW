package com.example.media

import android.content.Context
import android.os.Build
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractor
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractorConfig

/**
 * استخراج بصمة صوت المتحدث (الجولة 13، حزمة A؛ تصميم
 * §3–§4): نموذج CAM++ ‏(3D-Speaker، zh-en advanced،
 * fp16 بأطراف fp32) مضمّن في APK ويعمل عبر sherpa-onnx
 * على الجهاز — fbank ‏80 وCMN في C++ كما درّب النموذج
 * تماماً، فلا إعادة تنفيذ فلاتر في Kotlin. لا إنترنت في
 * الميزة كلها.
 *
 * كل شيء خلف واجهة [SpeakerEmbeddingEngine]: تبديل
 * النموذج (WeSpeaker إن خذل CAM++ على عيّنات علي) يبدّل
 * الملف و[MODEL_VERSION] فقط — والعتبات تُعاد معايرتها
 * لأن البصمات تُعاد كلها عند تغيّر الإصدار.
 */

/** إصدار النموذج الحالي — يختم كل بصمة مخزَّنة. */
const val VOICEPRINT_MODEL_VERSION = "campplus-zh-en-fp16-v1"

/** ملف النموذج في assets (انظر NOTICE-voiceprint.txt). */
const val VOICEPRINT_MODEL_ASSET = "campplus_sv_zh_en_fp16.onnx"

/** بُعد بصمة CAM++. */
const val VOICEPRINT_DIM = 192

/**
 * معماريتا مكتبتَي sherpa/ONNX المضمّنتين في
 * jniLibs (انظر abiFilters في build.gradle).
 * درز نقي للاختبار: الأولى وحدها تحسم، فجهاز
 * x86_64 بترجمة ARM لا تُحمَّل مكتبته أبداً.
 */
internal fun voiceprintNativeSupported(
    primaryAbi: String?
): Boolean = primaryAbi == "arm64-v8a" ||
    primaryAbi == "armeabi-v7a"

/**
 * محرك بصمة: عيّنات mono ‏16kHz ← بصمة 192 بُعداً، أو
 * null عند فشل الاستدلال. التنفيذ غير آمن للخيوط —
 * عامل واحد يستعمله تسلسلياً.
 */
interface SpeakerEmbeddingEngine {
    val modelVersion: String
    fun embed(samples16k: FloatArray): FloatArray?
    fun close()
}

/**
 * تنفيذ sherpa-onnx. إنشاء المحرك قد يفشل (معمارية بلا
 * مكتبة أصلية، نموذج تالف) — [create] يعيد null عندها
 * فيبقى الفرز النصي سقوطاً بصدق معروض، لا انهيار.
 */
class SherpaSpeakerEngine private constructor(
    private val extractor: SpeakerEmbeddingExtractor
) : SpeakerEmbeddingEngine {

    override val modelVersion: String = VOICEPRINT_MODEL_VERSION

    override fun embed(samples16k: FloatArray): FloatArray? {
        if (samples16k.isEmpty()) return null
        return runCatching {
            val stream = extractor.createStream()
            try {
                stream.acceptWaveform(samples16k, VOICE_SAMPLE_RATE)
                stream.inputFinished()
                if (!extractor.isReady(stream)) return null
                val embedding = extractor.compute(stream)
                // الجولة 31: NaN/لانهاية من المحرك
                // كانت تمرّ «غير صفرية» فتُخزَّن بصمة
                // تالفة تُعاد مسحاً للأبد — فشل نافذة
                // صادق بدلاً من ذلك.
                if (embedding.size == VOICEPRINT_DIM &&
                    embedding.all { it.isFinite() } &&
                    embedding.any { it != 0f }
                ) {
                    l2Normalize(embedding)
                } else {
                    null
                }
            } finally {
                stream.release()
            }
        }.getOrNull()
    }

    override fun close() {
        runCatching { extractor.release() }
    }

    companion object {
        /**
         * ينشئ المحرك من أصول التطبيق؛ null إن تعذّر تحميل
         * المكتبة الأصلية أو النموذج على هذا الجهاز.
         */
        fun create(context: Context): SherpaSpeakerEngine? = runCatching {
            val extractor = SpeakerEmbeddingExtractor(
                assetManager = context.assets,
                config = SpeakerEmbeddingExtractorConfig(
                    model = VOICEPRINT_MODEL_ASSET,
                    numThreads = 2,
                    debug = false,
                    provider = "cpu"
                )
            )
            if (extractor.dim() != VOICEPRINT_DIM) {
                extractor.release()
                null
            } else {
                SherpaSpeakerEngine(extractor)
            }
        }.getOrNull()

        /**
         * هل معمارية الجهاز الأصلية من معماريتَي
         * المكتبة المضمّنتين؟ الجولة 34 (انهيارات
         * فيجيتا): الفحص كان `System.loadLibrary`
         * فعلياً عند فتح الإعدادات و«مجلد الشخص»
         * واكتمال كل تحميل — تحميل sherpa/ONNX
         * ‏(نحو 29MB) لمجرد جواب نعم/لا، وانهيار
         * أصلي أثناء تهيئة المكتبة (جهاز بترجمة
         * ARM أو معمارية غير أصلية) لا يلتقطه
         * `runCatching` فيسقط العملية كلها بعد
         * ثوانٍ من فتح الشاشة. الآن الفحص بمعمارية
         * الجهاز الأولى وحدها بلا أي تحميل؛ التحميل
         * الفعلي عند إنشاء المحرك لمسح مطلوب
         * ([create]) وفشله معلن «محرك غير متاح».
         * جهاز أول معماريته x86_64 ولو قبل ARM
         * بالترجمة يُعدّ غير متاح بصدق — الفرز
         * النصي سقوطه المعلن.
         */
        fun isNativeAvailable(): Boolean =
            voiceprintNativeSupported(
                Build.SUPPORTED_ABIS.firstOrNull()
            )
    }
}

/**
 * استخراج بصمة مقطع كامل: نوافذ المنتصف الثلاث
 * ([planVoiceWindows])، فكّ كل نافذة مع إزاحة ±10
 * ثوانٍ حتى مرتين عند الصمت بحثاً عن كلام، بصمة لكل
 * عيّنة، وتجميع متين يستبعد الشاذة
 * ([combineWindowEmbeddings]). الفشل الكامل بسبب صادق
 * واحد (أوضح أسباب النوافذ) — المقطع يبقى «غير مصنّف»
 * أو «بالاسم»، لا تخمين.
 */
class VoiceprintExtractor(
    private val decoder: AudioWindowDecoder,
    private val engine: SpeakerEmbeddingEngine
) {

    fun extract(item: MediaItemData): TrackVoiceprint {
        val trackKey = personTrackKey(item)
        val durationMs = item.durationMs.takeIf { it > 0 }
            ?: decoder.probeDurationMs(item.mediaUri)
            ?: return failure(trackKey, "مدة المقطع غير معروفة")
        val windows = planVoiceWindows(durationMs)
        if (windows.isEmpty()) {
            return failure(trackKey, "مدة المقطع غير معروفة")
        }

        val embeddings = mutableListOf<FloatArray>()
        // الجولة 23: بوابة القصّ كانت معرّفة ولا
        // تُستعمل — نافذة مقصوصة بشدة بصمتها مشوّهة.
        // تُزاح بحثاً عن أنظف، وبصماتها احتياط أخير
        // إن لم توجد نافذة نظيفة واحدة.
        val clippedEmbeddings = mutableListOf<FloatArray>()
        var firstFailure: String? = null
        var silentWindows = 0
        // الجولة 33: نوافذ ساهمت ببصمة فعلاً —
        // إزاحة بحث كلام هبطت فوق إحداها لا تُبصَم
        // ثانية (انظر voiceWindowAlreadySampled).
        val sampledWindows = mutableListOf<VoiceWindow>()
        for (window in windows) {
            val (samples, energy, chosenWindow) =
                decodeWithSpeechSearch(item, window, durationMs)
            when (samples) {
                is AudioWindowDecoder.Result.Success -> {
                    if (energy == null || energy.isSilent) {
                        silentWindows++
                        continue
                    }
                    if (voiceWindowAlreadySampled(
                            chosenWindow, sampledWindows
                        )
                    ) {
                        continue
                    }
                    // الجولة 32 + مهمة 768: غير المنتهي
                    // يُستبعَد في الدمج قبل إعادة العيّنة
                    // ويُصفَّر ما بقي قبل المحرك فلا
                    // يسمّمه؛ ونسبة تالف الخام دخلت
                    // بوابة الطاقة أعلاه قصّاً صادقاً.
                    val embedding = engine.embed(
                        sanitizeVoiceSamples(samples.samples16k)
                    )
                    if (embedding != null) {
                        sampledWindows.add(chosenWindow)
                        if (energy.isHeavilyClipped) {
                            clippedEmbeddings.add(embedding)
                        } else {
                            embeddings.add(embedding)
                        }
                    } else if (firstFailure == null) {
                        firstFailure = "تعذّر حساب بصمة صوت المقطع"
                    }
                }
                is AudioWindowDecoder.Result.Failure ->
                    if (firstFailure == null) firstFailure = samples.reason
            }
        }

        val selection = selectWindowEmbeddings(
            embeddings, clippedEmbeddings
        )
        val combined = combineWindowEmbeddings(selection.embeddings)
            ?: return failure(
                trackKey,
                firstFailure ?: if (silentWindows > 0) {
                    "المقطع صامت حول منتصفه"
                } else {
                    "تعذّر استخراج بصمة صوت المقطع"
                }
            )
        // مقطع قصير بعينة واحدة أو بصمة من نوافذ
        // مقصوصة: جودة أخفض بصدق معروض.
        var quality = combined.second
        if (durationMs < 12_000L) quality *= 0.7f
        if (selection.onlyClipped) quality *= 0.7f
        if (selection.mixedClipped) quality *= 0.85f
        return TrackVoiceprint(
            trackKey = trackKey,
            embedding = combined.first,
            quality = quality
        )
    }

    /**
     * فك نافذة مع بحث عن كلام نظيف: صامتة أو مقصوصة
     * بشدة تُزاح +10ث ثم -10ث (مرتين كحد أقصى) قبل
     * الاستسلام لها. الطاقة تُحسب مرة واحدة هنا
     * وتُمرَّر للمستدعي فلا تُعاد على العيّنات نفسها.
     */
    private fun decodeWithSpeechSearch(
        item: MediaItemData,
        window: VoiceWindow,
        durationMs: Long
    ): Triple<AudioWindowDecoder.Result, WindowEnergy?, VoiceWindow> {
        fun usable(energy: WindowEnergy): Boolean =
            !energy.isSilent && !energy.isHeavilyClipped
        val first = decoder.decodeWindow(item.mediaUri, window)
        if (first !is AudioWindowDecoder.Result.Success) {
            return Triple(first, null, window)
        }
        // كراش LMK: لا احتجاز للمحاولات الثلاث معاً
        // (3 × ‏6ث × ‏16kHz × ‏4B ≈ 1.15MB لكل نافذة
        // مخططة) — يُحتفظ بالاحتياط وحده ويُطلق
        // الباقي فوراً. الاختيار نفسه حرفياً
        // (chooseSpeechWindowAttempt): نظيفة تعود
        // فوراً، وإلا أول كلام مقصوص، وإلا الأصلية.
        var fallback: Triple<
            AudioWindowDecoder.Result, WindowEnergy?, VoiceWindow
            > = Triple(first, windowEnergy(first.samples16k, first.rawCorruptRatio), window)
        if (usable(fallback.second!!)) return fallback
        var fallbackHasSpeech = !fallback.second!!.isSilent
        // الجولة 30: البحث نحو المنتصف أولاً — نافذة
        // أخيرة لا تبحث في الخاتمة قبل الداخل.
        for (shift in speechSearchShifts(window, durationMs)) {
            val shifted = shiftedVoiceWindow(window, shift, durationMs)
            if (shifted.startMs == window.startMs) continue
            val attempt = decoder.decodeWindow(item.mediaUri, shifted)
            val energy = (attempt as? AudioWindowDecoder.Result.Success)
                ?.let { windowEnergy(it.samples16k, it.rawCorruptRatio) }
            if (energy != null && usable(energy)) {
                return Triple(attempt, energy, shifted)
            }
            // الجولة 24: لا نظيفة — كلام مقصوص وُجد في
            // إزاحة خير من أصلية صامتة تُرمى بها النافذة.
            if (!fallbackHasSpeech && energy != null &&
                !energy.isSilent
            ) {
                fallback = Triple(attempt, energy, shifted)
                fallbackHasSpeech = true
            }
            // غير ذلك تُطلق عيّنات هذه المحاولة الآن
            // (لا مرجع لها بعد هذه الدورة).
        }
        return fallback
    }

    private fun failure(trackKey: String, reason: String) = TrackVoiceprint(
        trackKey = trackKey,
        embedding = null,
        quality = 0f,
        failureReason = reason
    )
}

/**
 * بصمة مخزَّنة ← [TrackVoiceprint] للمنطق النقي.
 * الجولة 24: بصمة تالفة (طول خاطئ/قيم غير منتهية/
 * صفرية) تُقرأ فشلاً صادقاً لا بصمة — درجتها NaN
 * كانت تحجز «أفضل ألبوم» في الإسناد، وخطة المسح
 * تعدّها منجزة فلا تُعاد أبداً. جودة غير منتهية
 * أو خارج 0..1 تُصفَّر بصدق.
 */
fun VoiceprintEntity.toTrackVoiceprint(): TrackVoiceprint {
    val decoded = embedding?.let { fp16BytesToEmbedding(it) }
    val usable = decoded?.takeIf { vector ->
        vector.size == VOICEPRINT_DIM &&
            vector.all { it.isFinite() } &&
            vector.any { it != 0f }
    }
    return TrackVoiceprint(
        trackKey = trackKey,
        embedding = usable?.let { l2Normalize(it) },
        quality = if (quality.isFinite()) {
            quality.coerceIn(0f, 1f)
        } else {
            0f
        },
        failureReason = failureReason ?: if (
            embedding != null && usable == null
        ) {
            "بصمة صوت مخزَّنة تالفة — أعد المسح"
        } else {
            null
        }
    )
}

/**
 * نتيجة استخراج ← صف تخزين مختوم ببصمة الملف
 * والنموذج. الجولة 31: بصمة/جودة غير منتهية لا
 * تُخزَّن أبداً — كانت تُحسب «مبصومة» في عدّادات
 * المسح ثم تُعاد كل مسح كامل لأن خطة المسح تعدّها
 * تالفة. تُخزَّن فشلاً صادقاً بسببها.
 */
fun TrackVoiceprint.toEntity(
    fileFingerprint: String,
    modelVersion: String,
    nowMs: Long
): VoiceprintEntity {
    // البند 1561: البُعد شرط تخزين كما هو شرط قراءة
    // (toTrackVoiceprint) واستخراج (embed) — بصمة
    // منتهية غير صفرية بطول خاطئ كانت تُخزَّن ناجحة
    // بجودتها ثم تُقرأ «تالفة» وتُعاد مسحاً.
    val usable = embedding?.takeIf { vector ->
        vector.size == VOICEPRINT_DIM &&
            vector.all { it.isFinite() } &&
            vector.any { it != 0f }
    }
    return VoiceprintEntity(
        trackKey = trackKey,
        fileFingerprint = fileFingerprint,
        modelVersion = modelVersion,
        embedding = usable?.let { embeddingToFp16Bytes(it) },
        quality = if (usable != null && quality.isFinite()) {
            quality.coerceIn(0f, 1f)
        } else {
            0f
        },
        failureReason = failureReason ?: if (
            embedding != null && usable == null
        ) {
            "تعذّر حساب بصمة صوت المقطع"
        } else {
            null
        },
        updatedAtMs = nowMs
    )
}

package com.example.media

import android.content.Context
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
                if (embedding.size == VOICEPRINT_DIM &&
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

        /** هل مكتبة البصمة الأصلية قابلة للتحميل هنا؟ */
        fun isNativeAvailable(): Boolean = runCatching {
            System.loadLibrary("sherpa-onnx-jni")
            true
        }.getOrDefault(false)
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
        for (window in windows) {
            val (samples, energy) =
                decodeWithSpeechSearch(item, window, durationMs)
            when (samples) {
                is AudioWindowDecoder.Result.Success -> {
                    if (energy == null || energy.isSilent) {
                        silentWindows++
                        continue
                    }
                    val embedding = engine.embed(samples.samples16k)
                    if (embedding != null) {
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

        val usedClipped = embeddings.isEmpty() &&
            clippedEmbeddings.isNotEmpty()
        val combined = combineWindowEmbeddings(
            if (usedClipped) clippedEmbeddings else embeddings
        )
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
        if (usedClipped) quality *= 0.7f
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
    ): Pair<AudioWindowDecoder.Result, WindowEnergy?> {
        fun usable(energy: WindowEnergy): Boolean =
            !energy.isSilent && !energy.isHeavilyClipped
        val first = decoder.decodeWindow(item.mediaUri, window)
        if (first !is AudioWindowDecoder.Result.Success) {
            return first to null
        }
        val firstEnergy = windowEnergy(first.samples16k)
        if (usable(firstEnergy)) return first to firstEnergy
        for (shift in listOf(VOICE_WINDOW_SHIFT_MS, -VOICE_WINDOW_SHIFT_MS)) {
            val shifted = shiftedVoiceWindow(window, shift, durationMs)
            if (shifted.startMs == window.startMs) continue
            val attempt = decoder.decodeWindow(item.mediaUri, shifted)
            if (attempt is AudioWindowDecoder.Result.Success) {
                val attemptEnergy = windowEnergy(attempt.samples16k)
                if (usable(attemptEnergy)) {
                    return attempt to attemptEnergy
                }
            }
        }
        return first to firstEnergy
    }

    private fun failure(trackKey: String, reason: String) = TrackVoiceprint(
        trackKey = trackKey,
        embedding = null,
        quality = 0f,
        failureReason = reason
    )
}

/** بصمة مخزَّنة ← [TrackVoiceprint] للمنطق النقي. */
fun VoiceprintEntity.toTrackVoiceprint(): TrackVoiceprint = TrackVoiceprint(
    trackKey = trackKey,
    embedding = embedding?.let { fp16BytesToEmbedding(it) }
        ?.let { l2Normalize(it) },
    quality = quality,
    failureReason = failureReason
)

/** نتيجة استخراج ← صف تخزين مختوم ببصمة الملف والنموذج. */
fun TrackVoiceprint.toEntity(
    fileFingerprint: String,
    modelVersion: String,
    nowMs: Long
): VoiceprintEntity = VoiceprintEntity(
    trackKey = trackKey,
    fileFingerprint = fileFingerprint,
    modelVersion = modelVersion,
    embedding = embedding?.let { embeddingToFp16Bytes(it) },
    quality = quality,
    failureReason = failureReason,
    updatedAtMs = nowMs
)

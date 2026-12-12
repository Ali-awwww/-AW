package com.example.media

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * نوافذ عيّنات بصمة الصوت — حساب نقي (الجولة 13،
 * حزمة A؛ تصميم §4): ثلاث عيّنات حول منتصف المقطع
 * بقرار علي (قبله بقليل، المنتصف، بعده بقليل) تجنّباً
 * للمقدمات والخواتيم، بوابة طاقة رخيصة، دمج قنوات
 * mono وإعادة عيّنة إلى 16kHz، تجميع متين للبصمات
 * الثلاث، وترميز fp16 للتخزين. الفك الفعلي من الملف
 * في [AudioWindowDecoder] — هنا لا أندرويد، فكل شيء
 * قابل لاختبار وحدة.
 */

/** طول كل عيّنة: 6 ثوانٍ (قياس العربية: 3–6 أفضل). */
const val VOICE_WINDOW_MS = 6_000L

/** معدل عيّنة النموذج. */
const val VOICE_SAMPLE_RATE = 16_000

/** نافذة عيّنة واحدة: بداية ونهاية بالمللي ثانية. */
data class VoiceWindow(val startMs: Long, val endMs: Long) {
    val durationMs: Long get() = endMs - startMs
    val centerMs: Long get() = (startMs + endMs) / 2
}

/**
 * خطة النوافذ لمدة مقطع: مراكز عند 50% وإزاحة
 * `clamp(6% من المدة، 20ث، 180ث)` قبلها وبعدها؛ كل
 * عيّنة [VOICE_WINDOW_MS]. مدة <30ث: عيّنة مركزية
 * واحدة؛ <12ث: المقطع كله (ثقة منخفضة تُعرَض من
 * الجودة). مدة مجهولة (0) = خطة فارغة — لا تخمين.
 * النوافذ مقصوصة داخل المدة دائماً.
 */
fun planVoiceWindows(durationMs: Long): List<VoiceWindow> {
    if (durationMs <= 0) return emptyList()
    if (durationMs < 12_000L) {
        return listOf(VoiceWindow(0L, durationMs))
    }
    val half = VOICE_WINDOW_MS / 2
    fun windowAt(centerMs: Long): VoiceWindow {
        val start = (centerMs - half).coerceIn(0L, max(0L, durationMs - VOICE_WINDOW_MS))
        return VoiceWindow(start, min(durationMs, start + VOICE_WINDOW_MS))
    }
    val mid = durationMs / 2
    if (durationMs < 30_000L) return listOf(windowAt(mid))
    val offset = (durationMs * 6 / 100).coerceIn(20_000L, 180_000L)
    return listOf(windowAt(mid - offset), windowAt(mid), windowAt(mid + offset))
        .distinctBy { it.startMs }
}

/** إزاحة بحث عن كلام عند عيّنة صامتة: ±10 ثوانٍ. */
const val VOICE_WINDOW_SHIFT_MS = 10_000L

/**
 * نافذة مزاحة بحثاً عن كلام (بوابة الطاقة): تُزاح
 * [shiftMs] وتبقى داخل المدة وبطولها نفسه.
 */
fun shiftedVoiceWindow(
    window: VoiceWindow,
    shiftMs: Long,
    durationMs: Long
): VoiceWindow {
    val length = window.durationMs
    val start = (window.startMs + shiftMs)
        .coerceIn(0L, max(0L, durationMs - length))
    return VoiceWindow(start, min(durationMs, start + length))
}

/** إحصاء طاقة عيّنة: RMS ونسبة القصّ (clipping). */
data class WindowEnergy(val rms: Float, val clippingRatio: Float) {
    /** صامتة عملياً: لا كلام يُبصَم. */
    val isSilent: Boolean get() = rms < SILENCE_RMS

    /** مقصوصة بشدة: تشوّه يفسد البصمة. */
    val isHeavilyClipped: Boolean get() = clippingRatio > 0.05f

    companion object {
        /** عتبة صمت RMS لعيّنات مُطبَّعة -1..1. */
        const val SILENCE_RMS = 0.003f
    }
}

fun windowEnergy(samples: FloatArray): WindowEnergy {
    if (samples.isEmpty()) return WindowEnergy(0f, 0f)
    var sumSquares = 0.0
    var clipped = 0
    for (sample in samples) {
        sumSquares += sample.toDouble() * sample
        if (abs(sample) >= 0.999f) clipped++
    }
    return WindowEnergy(
        rms = sqrt(sumSquares / samples.size).toFloat(),
        clippingRatio = clipped.toFloat() / samples.size
    )
}

/**
 * دمج قنوات متداخلة (interleaved) إلى mono بمتوسطها.
 * قناة واحدة تعود كما هي (نسخة).
 */
fun mixToMono(interleaved: FloatArray, channels: Int): FloatArray {
    if (channels <= 1) return interleaved.copyOf()
    val frames = interleaved.size / channels
    val mono = FloatArray(frames)
    for (frame in 0 until frames) {
        var sum = 0f
        for (channel in 0 until channels) {
            sum += interleaved[frame * channels + channel]
        }
        mono[frame] = sum / channels
    }
    return mono
}

/**
 * إعادة عيّنة mono إلى [targetRate] بمرشح sinc نافذي
 * (Hann، نصف عرض 16 عيّنة مصدر) — 18 ثانية فقط فالكلفة
 * مهملة، والمرشح يمنع طيّ الترددات (aliasing) عند
 * النزول من 44.1/48kHz إلى 16kHz. معدل مساوٍ = نسخة.
 */
fun resampleMono(
    samples: FloatArray,
    sourceRate: Int,
    targetRate: Int = VOICE_SAMPLE_RATE
): FloatArray {
    if (samples.isEmpty() || sourceRate <= 0 || targetRate <= 0) {
        return FloatArray(0)
    }
    if (sourceRate == targetRate) return samples.copyOf()
    val ratio = sourceRate.toDouble() / targetRate
    val outputLength = (samples.size / ratio).roundToInt().coerceAtLeast(1)
    val output = FloatArray(outputLength)
    // قطع المرشح عند نصف معدل الهدف عند النزول.
    val cutoff = min(1.0, targetRate.toDouble() / sourceRate)
    val halfWidth = 16
    for (outIndex in 0 until outputLength) {
        val center = outIndex * ratio
        val start = max(0, (center - halfWidth / cutoff).toInt())
        val end = min(
            samples.size - 1,
            (center + halfWidth / cutoff).toInt() + 1
        )
        var sum = 0.0
        var weightSum = 0.0
        for (inIndex in start..end) {
            val distance = (inIndex - center) * cutoff
            if (abs(distance) >= halfWidth) continue
            val sinc = if (abs(distance) < 1e-9) {
                1.0
            } else {
                sin(PI * distance) / (PI * distance)
            }
            val window = 0.5 + 0.5 * cos(PI * distance / halfWidth)
            val weight = sinc * window
            sum += samples[inIndex] * weight
            weightSum += weight
        }
        output[outIndex] = if (weightSum != 0.0) {
            (sum / weightSum).toFloat()
        } else {
            0f
        }
    }
    return output
}

/**
 * تجميع متين لبصمات العيّنات: عيّنة شاذة (ضيف/مقدمة
 * متبقية/نشيد) وسيط تشابهها مع الأخريين منخفض
 * (<0.15 بينما الأخريان >0.35) تُستبعَد، والباقي
 * متوسط مُطبَّع = بصمة المقطع. الجودة = متوسط تشابه
 * العيّنات المستعملة متبادلاً (اتفاقها) 0..1؛ عيّنة
 * واحدة جودتها 0.5 (لا اتفاق يُقاس — ثقة أخفض بصدق).
 * فارغ = null.
 */
fun combineWindowEmbeddings(
    embeddings: List<FloatArray>
): Pair<FloatArray, Float>? {
    val usable = embeddings.filter { it.isNotEmpty() }
    if (usable.isEmpty()) return null
    if (usable.size == 1) return l2Normalize(usable[0]) to 0.5f

    val similarities = Array(usable.size) { i ->
        FloatArray(usable.size) { j ->
            if (i == j) 1f else cosineSimilarity(usable[i], usable[j])
        }
    }
    val kept = usable.indices.filter { i ->
        val others = usable.indices.filter { it != i }
        val medianToOthers = others
            .map { similarities[i][it] }
            .sorted()[others.size / 2]
        val othersMutual = if (others.size >= 2) {
            similarities[others[0]][others[1]]
        } else {
            1f
        }
        !(medianToOthers < 0.15f && othersMutual > 0.35f)
    }.ifEmpty { usable.indices.toList() }

    val combined = embeddingCentroid(kept.map { usable[it] })
        ?: return null
    val quality = if (kept.size < 2) {
        0.5f
    } else {
        var sum = 0f
        var pairs = 0
        for (a in kept.indices) {
            for (b in a + 1 until kept.size) {
                sum += similarities[kept[a]][kept[b]]
                pairs++
            }
        }
        (sum / pairs).coerceIn(0f, 1f)
    }
    return combined to quality
}

// ---------------------------------------------------------------------
// ترميز fp16 للتخزين (192 قيمة = 384 بايت/مقطع)
// ---------------------------------------------------------------------

/** Float إلى بتات half-precision (IEEE 754 binary16). */
fun floatToHalfBits(value: Float): Int {
    val bits = value.toRawBits()
    val sign = (bits ushr 16) and 0x8000
    val exponent = ((bits ushr 23) and 0xFF) - 112
    val mantissa = bits and 0x7FFFFF
    return when {
        exponent >= 31 -> sign or 0x7C00 // لانهاية/NaN → لانهاية
        exponent <= 0 -> {
            if (exponent < -10) {
                sign // دون الطبيعي جداً → صفر بإشارة
            } else {
                val m = mantissa or 0x800000
                val shift = 14 - exponent
                var half = sign or (m ushr shift)
                // تقريب لأقرب زوجي
                val remainder = m and ((1 shl shift) - 1)
                val halfway = 1 shl (shift - 1)
                if (remainder > halfway ||
                    (remainder == halfway && half and 1 == 1)
                ) {
                    half++
                }
                half
            }
        }
        else -> {
            var half = sign or (exponent shl 10) or (mantissa ushr 13)
            val remainder = mantissa and 0x1FFF
            if (remainder > 0x1000 ||
                (remainder == 0x1000 && half and 1 == 1)
            ) {
                half++
            }
            half
        }
    }
}

/** بتات half-precision إلى Float. */
fun halfBitsToFloat(half: Int): Float {
    val sign = (half and 0x8000) shl 16
    val exponent = (half ushr 10) and 0x1F
    val mantissa = half and 0x3FF
    val bits = when {
        exponent == 0 -> {
            if (mantissa == 0) {
                sign
            } else {
                var e = -14
                var m = mantissa
                while (m and 0x400 == 0) {
                    m = m shl 1
                    e--
                }
                sign or ((e + 127) shl 23) or ((m and 0x3FF) shl 13)
            }
        }
        exponent == 31 -> sign or 0x7F800000 or (mantissa shl 13)
        else -> sign or ((exponent + 112) shl 23) or (mantissa shl 13)
    }
    return Float.fromBits(bits)
}

/** بصمة إلى بايتات fp16 (little-endian لكل قيمة). */
fun embeddingToFp16Bytes(embedding: FloatArray): ByteArray {
    val bytes = ByteArray(embedding.size * 2)
    for (i in embedding.indices) {
        val half = floatToHalfBits(embedding[i])
        bytes[i * 2] = (half and 0xFF).toByte()
        bytes[i * 2 + 1] = ((half ushr 8) and 0xFF).toByte()
    }
    return bytes
}

/** بايتات fp16 إلى بصمة؛ طول فردي/فارغ = null. */
fun fp16BytesToEmbedding(bytes: ByteArray): FloatArray? {
    if (bytes.isEmpty() || bytes.size % 2 != 0) return null
    return FloatArray(bytes.size / 2) { i ->
        val half = (bytes[i * 2].toInt() and 0xFF) or
            ((bytes[i * 2 + 1].toInt() and 0xFF) shl 8)
        halfBitsToFloat(half)
    }
}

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
    // الجولة 30 (عيب مقاس): حد الإزاحة الأدنى 20ث
    // كان يدفع نافذتي مقطع 30–80ث إلى حافتيه —
    // مقطع 30ث نوافذه 0–6 و12–18 و24–30، أي
    // المقدمة والخاتمة بعينهما اللتين قرر علي
    // تجنّبهما (نشيد/ضيف/إعلان قناة يلوّث البصمة
    // أو يُستبعد شاذاً فيضيع ثلث العيّنة). الإزاحة
    // الآن لا تتجاوز ربع المدة فتبقى المراكز داخل
    // النصف الأوسط: 30ث ← مراكز 7.5/15/22.5ث
    // ونوافذ 4.5–25.5ث، و60ث ← 15/30/45ث، ومن
    // 80ث فأعلى الخطة كما كانت حرفياً (20ث حداً
    // أدنى و180ث سقفاً للمحاضرات).
    val offset = minOf(
        (durationMs * 6 / 100).coerceIn(20_000L, 180_000L),
        durationMs / 4
    )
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

/**
 * إطارات تُحفَظ من مخزن فكّ يبدأ عند [presentationUs]
 * داخل نافذة [windowStartUs]..[windowEndUs] (الجولة
 * 23 — عيب مؤكد): بحث المزامنة `SEEK_TO_CLOSEST_SYNC`
 * يقف عند إطار مفتاحي قبل بداية النافذة، وكان الفك
 * يجمع PCM من هناك بلا قصّ فتدخل مقدمة/ضيف قبل
 * النافذة في العيّنة وتمتد لثماني ثوانٍ. يعيد مدى
 * إطارات [from, until) أو null إن المخزن كله خارج
 * النافذة. طابع صفر مع بداية موجبة = طابع غير موثوق
 * من بعض المفكّات، فيُحفَظ المخزن كله كالسابق.
 */
fun windowFrameTrim(
    presentationUs: Long,
    frameCount: Int,
    sampleRate: Int,
    windowStartUs: Long,
    windowEndUs: Long
): IntRange? {
    if (frameCount <= 0 || sampleRate <= 0) return null
    if (presentationUs <= 0L && windowStartUs > 0L) {
        return 0 until frameCount
    }
    val frameEndUs = presentationUs +
        frameCount.toLong() * 1_000_000L / sampleRate
    if (frameEndUs <= windowStartUs || presentationUs >= windowEndUs) {
        return null
    }
    val skip = if (presentationUs < windowStartUs) {
        ((windowStartUs - presentationUs) * sampleRate +
            999_999L) / 1_000_000L
    } else {
        0L
    }
    val keepUntil = if (frameEndUs > windowEndUs) {
        ((windowEndUs - presentationUs) * sampleRate +
            999_999L) / 1_000_000L
    } else {
        frameCount.toLong()
    }
    val from = skip.toInt().coerceIn(0, frameCount)
    val until = keepUntil.toInt().coerceIn(from, frameCount)
    return if (until > from) from until until else null
}

/**
 * ترتيب إزاحات بحث الكلام لنافذة (الجولة 30):
 * نحو منتصف المقطع أولاً لا بعيداً عنه — البحث كان
 * يجرّب +10ث دائماً أولاً، فنافذة أخيرة صامتة
 * تبحث في الخاتمة قبل الداخل ونافذة أولى مقصوصة
 * قد تنتهي عند المقدمة، خلاف قرار علي تجنّب
 * المقدمات والخواتيم. الإزاحة الثانية عكسها كما
 * كانت إن لم يوجد كلام نظيف داخلاً.
 */
fun speechSearchShifts(window: VoiceWindow, durationMs: Long): List<Long> =
    if (window.centerMs > durationMs / 2) {
        listOf(-VOICE_WINDOW_SHIFT_MS, VOICE_WINDOW_SHIFT_MS)
    } else {
        listOf(VOICE_WINDOW_SHIFT_MS, -VOICE_WINDOW_SHIFT_MS)
    }

/**
 * هل عُيّنت هذه النافذة فعلاً ضمن [sampled]
 * (الجولة 33، حزمة A، درز نقي)؟ بحث الكلام يزيح
 * نافذة صامتة ±10ث، وفي مقطع 30–80ث قد تهبط
 * الإزاحة فوق نافذة مخططة أخرى تماماً أو
 * بمعظمها (40ث: أولى صامتة 7–13ث تُزاح إلى
 * 17–23ث وهي الوسطى بعينها) — الصوت نفسه يُبصَم
 * مرتين فيتضخم اتفاق النوافذ (الجودة) بعيّنة
 * ليست مستقلة ويتضاعف وزن منطقة واحدة (قد تكون
 * ضيفاً) في بصمة المقطع. تداخل نصف النافذة
 * الأقصر فأكثر = عُيّنت؛ النوافذ المخططة نفسها
 * لا تتداخل أبداً فلا يمسّها الحارس.
 */
fun voiceWindowAlreadySampled(
    window: VoiceWindow,
    sampled: List<VoiceWindow>
): Boolean = sampled.any { other ->
    val overlapMs = min(window.endMs, other.endMs) -
        max(window.startMs, other.startMs)
    overlapMs > 0 &&
        overlapMs * 2 >= min(window.durationMs, other.durationMs)
}

/**
 * بايتات عيّنة PCM واحدة بترميز `AudioFormat`
 * (الجولة 30): 16-بت=2 و8-بت=3 وعائم=4 هي ما
 * يخرجه مفكّ أندرويد عادة؛ ترميز آخر (24/32-بت
 * من مفكّ غريب) كان يُقرأ 16-بت فيخرج ضجيج
 * بصمته بصمة لا تخص أحداً — null هنا تعني فشلاً
 * صادقاً للمقطع وحده لا بصمة مشوّهة.
 */
/** أعلى معدل مصدر يُفكّ للبصمة (FLAC عالي المعدل). */
const val MAX_VOICE_SAMPLE_RATE = 192_000

/**
 * هل صيغة فكّ النافذة معقولة (الجولة 31، درز نقي)؟
 * معدل عبثي من حاوية تالفة (ملايين) كان يبني
 * مرشح إعادة عيّنة بملايين الأوزان فيسقط عامل
 * المسح بذاكرة، وقنوات عبثية تفيض حساب الإطارات.
 * خارج النطاق فشل صادق للمقطع وحده.
 */
fun voiceDecodeFormatUsable(sampleRate: Int, channels: Int): Boolean =
    sampleRate in 4_000..MAX_VOICE_SAMPLE_RATE &&
        channels in 1..8

fun pcmBytesPerSample(pcmEncoding: Int): Int? = when (pcmEncoding) {
    2 -> 2 // ENCODING_PCM_16BIT
    3 -> 1 // ENCODING_PCM_8BIT
    4 -> 4 // ENCODING_PCM_FLOAT
    else -> null
}

/**
 * سقف إطارات فك نافذة (الجولة 30): كان محسوباً
 * بمعدل مصدر أقصى 48kHz فنافذة 6ث من مصدر
 * 96/192kHz (FLAC) تُقطع عند 4/2ث بصمت وجودتها
 * كاملة كأنها ست. السقف الآن بمعدل 192kHz وبحد
 * مطلق للإطارات فلا تنفجر الذاكرة بنافذة مقطع
 * قصير كامل عالي المعدل متعدد القنوات.
 */
fun voiceWindowMaxFrames(windowDurationMs: Long): Int =
    minOf(
        ((windowDurationMs + 2_000L) * 192_000L / 1_000L),
        1_600_000L
    ).toInt().coerceAtLeast(1)

/**
 * اختيار محاولة نافذة من محاولات فُكّت فعلاً
 * (الجولة 24 — عيب مؤكد): البحث عن كلام كان يعود
 * بالنافذة الأصلية الصامتة إن كانت الإزاحتان
 * مقصوصتين، فيُرمى كلام وُجد فعلاً وتُحسب النافذة
 * صامتة. الأولوية: أول نظيفة (لا صمت ولا قصّ
 * شديد)، وإلا أول فيها كلام ولو مقصوصة، وإلا
 * الأولى. [energies] null = فشل فكّ تلك المحاولة.
 */
fun chooseSpeechWindowAttempt(energies: List<WindowEnergy?>): Int {
    val clean = energies.indexOfFirst {
        it != null && !it.isSilent && !it.isHeavilyClipped
    }
    if (clean >= 0) return clean
    val speech = energies.indexOfFirst { it != null && !it.isSilent }
    return if (speech >= 0) speech else 0
}

/** نتيجة اختيار بصمات النوافذ للتجميع وجودتها. */
data class WindowEmbeddingSelection(
    val embeddings: List<FloatArray>,
    /** كلها مقصوصة (لا نظيفة واحدة): عقوبة جودة كاملة. */
    val onlyClipped: Boolean,
    /** مقصوصة متفقة ضُمّت لنظيفة وحيدة: عقوبة أخف. */
    val mixedClipped: Boolean
)

/**
 * اختيار بصمات نوافذ للتجميع (الجولة 24): نظيفتان
 * فأكثر تكفيان وحدهما. نظيفة وحيدة ومقصوصات
 * متفقة معها (تشابه ≥0.35، حدّ اتفاق النوافذ
 * نفسه في [combineWindowEmbeddings]) تُضمّ إليها
 * فلا تبقى بصمة المقطع من نافذة واحدة بجودة
 * ثابتة بينما كلام الشخص نفسه مقصوص في أختيها؛
 * مقصوصة لا تتفق مع النظيفة (ضيف/نشيد) لا تُضمّ.
 * لا نظيفة: المقصوصات وحدها كما كان.
 */
fun selectWindowEmbeddings(
    clean: List<FloatArray>,
    clipped: List<FloatArray>
): WindowEmbeddingSelection = when {
    clean.size >= 2 ->
        WindowEmbeddingSelection(clean, onlyClipped = false, mixedClipped = false)
    clean.size == 1 -> {
        val agreeing = clipped.filter {
            cosineSimilarity(clean[0], it) >= 0.35f
        }
        if (agreeing.isEmpty()) {
            WindowEmbeddingSelection(
                clean, onlyClipped = false, mixedClipped = false
            )
        } else {
            WindowEmbeddingSelection(
                clean + agreeing, onlyClipped = false, mixedClipped = true
            )
        }
    }
    else ->
        WindowEmbeddingSelection(
            clipped, onlyClipped = clipped.isNotEmpty(), mixedClipped = false
        )
}

/**
 * هل توقف فكّ نافذة (الجولة 23): مفكّ لا يقدّم
 * مدخلاً ولا مخرجاً كان يعلّق حلقة الفك للأبد فيقف
 * المسح كله عند مقطع واحد ولا ينفع إيقاف. لا تقدم
 * 10 ثوانٍ أو نافذة تتجاوز 30 ثانية = فشل صادق
 * لهذا المقطع وحده ويكمل المسح.
 */
fun decodeWindowStalled(elapsedMs: Long, sinceProgressMs: Long): Boolean =
    sinceProgressMs > 10_000L || elapsedMs > 30_000L

/**
 * هل صُرّف خرج مفكّ النافذة فعلاً (الجولة 32، درز
 * نقي): أول «حاول لاحقاً» بعد إرسال نهاية التيار
 * (مهلة 10ms) كان ينهي الفك فوراً، فمفكّ بطيء على
 * جهاز مشغول يسلّم نافذة مقطوعة أو يفشل «أقصر من
 * أن يُبصَم» وصوته سليم. التصريف يُنتظر حتى صمت
 * خرج [DECODE_DRAIN_GRACE_MS] بعد آخر تقدم، ومهلة
 * التوقف الأطول تبقى حارس المفكّ العالق.
 */
const val DECODE_DRAIN_GRACE_MS = 750L

fun decodeOutputDrained(
    inputDone: Boolean,
    sinceProgressMs: Long
): Boolean =
    inputDone && sinceProgressMs > DECODE_DRAIN_GRACE_MS

/**
 * عيّنات جاهزة للمحرك (الجولة 32): قيمة غير
 * منتهية قليلة (PCM عائم تالف جزئياً، دون عتبة
 * القصّ الشديد) كانت تصل المحرك كما هي فتسمّم
 * مرشحاته وتضيع نافذة 99% منها كلام سليم. تُصفَّر
 * وحدها قبل الاستدلال، وبوابة الطاقة تبقى على
 * الخام فتحسبها قصّاً وتبحث عن أنظف إن كثرت.
 * عيّنات سليمة تعود كما هي بلا نسخ.
 */
fun sanitizeVoiceSamples(samples: FloatArray): FloatArray {
    if (samples.all { it.isFinite() }) return samples
    return FloatArray(samples.size) { index ->
        samples[index].takeIf { it.isFinite() } ?: 0f
    }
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

/**
 * طاقة نافذة مع نسبة تلف الخام (مهمة 768): غير
 * المنتهي يُستبعَد في [mixToMono] قبل إعادة العيّنة
 * فلا ينتشر، لكن كثرته في الخام تبقى قصّاً صادقاً —
 * نسبة الإطارات التالفة على الخام تدخل بوابة
 * القصّ كما هي، فلا تختفي نافذة أغلبها تالف خلف
 * تنظيفها ولا تُعاقَب نافذة 0.2% منها تالف.
 */
fun windowEnergy(
    samples: FloatArray,
    rawCorruptRatio: Float
): WindowEnergy {
    val base = windowEnergy(samples)
    val corrupt = if (rawCorruptRatio.isFinite()) {
        rawCorruptRatio.coerceIn(0f, 1f)
    } else {
        1f
    }
    return if (corrupt > base.clippingRatio) {
        base.copy(clippingRatio = corrupt)
    } else {
        base
    }
}

fun windowEnergy(samples: FloatArray): WindowEnergy {
    if (samples.isEmpty()) return WindowEnergy(0f, 0f)
    var sumSquares = 0.0
    var finiteCount = 0
    var clipped = 0
    for (sample in samples) {
        // الجولة 31: عيّنة غير منتهية (PCM عائم
        // تالف) كانت تجعل RMS ‏NaN فلا تُحسب
        // صامتة ولا مقصوصة وتُبصَم ضجيجاً. تُحسب
        // قصّاً وتخرج من RMS: كلها تالفة = صامتة
        // بصدق، وبعضها = مقصوصة يُبحث عن أنظف.
        if (!sample.isFinite()) {
            clipped++
            continue
        }
        finiteCount++
        sumSquares += sample.toDouble() * sample
        if (abs(sample) >= 0.999f) clipped++
    }
    return WindowEnergy(
        rms = if (finiteCount == 0) {
            0f
        } else {
            sqrt(sumSquares / finiteCount).toFloat()
        },
        clippingRatio = clipped.toFloat() / samples.size
    )
}

/**
 * نسبة إطارات الخام التالفة (مهمة 768): إطار فيه
 * عيّنة غير منتهية واحدة على الأقل، على عدد
 * الإطارات كلها — تُحسب على الخام قبل الدمج وإعادة
 * العيّنة وتُمرَّر لبوابة الطاقة
 * ([windowEnergy] بوسيطين) فتبقى الكثرة مقصوصة
 * بصدق ولو نُظّف الخرج.
 */
fun rawCorruptRatio(interleaved: FloatArray, channels: Int): Float {
    val channelCount = channels.coerceAtLeast(1)
    val frames = interleaved.size / channelCount
    if (frames == 0) return 0f
    var corruptFrames = 0
    for (frame in 0 until frames) {
        for (channel in 0 until channelCount) {
            if (!interleaved[frame * channelCount + channel].isFinite()) {
                corruptFrames++
                break
            }
        }
    }
    return corruptFrames.toFloat() / frames
}

/**
 * دمج قنوات متداخلة (interleaved) إلى mono بمتوسط
 * قنواتها المنتهية (مهمة 768): عيّنة NaN/Infinity
 * في قناة كانت تسمّم الإطار كله ولو أختها سليمة،
 * ثم يوزّعها مرشح إعادة العيّنة على نحو 32 عيّنة
 * خرج فتتجاوز نافذة 0.2% تالفة عتبة القص الشديد.
 * الآن التالفة تُستبعَد وحدها قبل إعادة العيّنة:
 * إطار قناة سليمة واحدة = قيمتها، وكلها تالفة =
 * صفر، وقناة واحدة تُصفَّر تالفتها. نسبة التالف
 * على الخام في [rawCorruptRatio] لبوابة الطاقة.
 */
fun mixToMono(interleaved: FloatArray, channels: Int): FloatArray {
    if (channels <= 1) {
        return FloatArray(interleaved.size) { index ->
            interleaved[index].takeIf { it.isFinite() } ?: 0f
        }
    }
    val frames = interleaved.size / channels
    val mono = FloatArray(frames)
    for (frame in 0 until frames) {
        var sum = 0f
        var finite = 0
        for (channel in 0 until channels) {
            val sample = interleaved[frame * channels + channel]
            if (sample.isFinite()) {
                sum += sample
                finite++
            }
        }
        mono[frame] = if (finite > 0) sum / finite else 0f
    }
    return mono
}

/**
 * إعادة عيّنة mono إلى [targetRate] بمرشح sinc نافذي
 * (Hann، نصف عرض 16) — والمرشح يمنع طيّ الترددات
 * (aliasing) عند النزول من 44.1/48kHz إلى 16kHz.
 * معدل مساوٍ = نسخة.
 *
 * الجولة 23 (حزمة C، سرعة المسح): الحساب المباشر كان
 * يحسب sin وcos لكل عيّنة مصدر في كل نافذة — نافذة
 * 6 ثوانٍ من 48kHz تعني 96 ألف عيّنة خرج × ~97 وزناً
 * ≈ 9.3 مليون زوج sin/cos، وثلاث نوافذ لكل مقطع في
 * مكتبة 1438 مقطعاً. الوزن يعتمد فقط على الكسر من
 * موضع المركز، فجدول أطوار (polyphase) بـ256 طوراً
 * يُبنى مرة واحدة لكل زوج معدلات ويُخزَّن، ويبقى شكل
 * المرشح نفسه حرفياً (تكمية الكسر 1/256 عيّنة مصدر —
 * خطأ طور مهمل، وبصمات قديمة وجديدة قابلة للمقارنة).
 */
fun resampleMono(
    samples: FloatArray,
    sourceRate: Int,
    targetRate: Int = VOICE_SAMPLE_RATE
): FloatArray {
    if (samples.isEmpty() || sourceRate <= 0 || targetRate <= 0 ||
        sourceRate > MAX_VOICE_SAMPLE_RATE ||
        targetRate > MAX_VOICE_SAMPLE_RATE
    ) {
        return FloatArray(0)
    }
    if (sourceRate == targetRate) return samples.copyOf()
    val ratio = sourceRate.toDouble() / targetRate
    val outputLength = (samples.size / ratio).roundToInt().coerceAtLeast(1)
    val output = FloatArray(outputLength)
    val kernel = resampleKernel(sourceRate, targetRate)
    val radius = kernel.radius
    val lastIndex = samples.size - 1
    for (outIndex in 0 until outputLength) {
        val center = outIndex * ratio
        var base = center.toInt()
        var phase = ((center - base) * RESAMPLE_PHASES).roundToInt()
        if (phase >= RESAMPLE_PHASES) {
            phase = 0
            base++
        }
        val weights = kernel.weights[phase]
        var sum = 0.0
        var weightSum = 0.0
        var tap = 0
        while (tap < weights.size) {
            val inIndex = base + tap - radius
            if (inIndex in 0..lastIndex) {
                val weight = weights[tap].toDouble()
                if (weight != 0.0) {
                    sum += samples[inIndex] * weight
                    weightSum += weight
                }
            }
            tap++
        }
        output[outIndex] = if (weightSum != 0.0) {
            (sum / weightSum).toFloat()
        } else {
            0f
        }
    }
    return output
}

/** أطوار جدول مرشح إعادة العيّنة (كسر المركز مكمّى). */
private const val RESAMPLE_PHASES = 256

/** مرشح sinc نافذي مجدول بالأطوار لزوج معدلات واحد. */
private class ResampleKernel(
    /** نصف قطر المرشح بعيّنات المصدر. */
    val radius: Int,
    /** أوزان كل طور: `2*radius+1` وزناً حول المركز. */
    val weights: Array<FloatArray>
)

private val resampleKernelCache =
    mutableMapOf<Pair<Int, Int>, ResampleKernel>()

/**
 * جدول مرشح زوج المعدلات، مخزَّناً: معدلات المصدر
 * الشائعة قليلة (8/16/22.05/24/32/44.1/48kHz) فالسقف
 * 6 جداول (~100KB للواحد عند 48kHz) يكفي مكتبة كاملة
 * بلا إعادة بناء لكل نافذة. آمن للخيوط بقفل الخريطة.
 */
private fun resampleKernel(sourceRate: Int, targetRate: Int): ResampleKernel {
    val key = sourceRate to targetRate
    synchronized(resampleKernelCache) {
        resampleKernelCache[key]?.let { return it }
    }
    // قطع المرشح عند نصف معدل الهدف عند النزول.
    val cutoff = min(1.0, targetRate.toDouble() / sourceRate)
    val halfWidth = 16
    val radius = (halfWidth / cutoff).toInt() + 1
    val weights = Array(RESAMPLE_PHASES) { phase ->
        val fraction = phase.toDouble() / RESAMPLE_PHASES
        FloatArray(2 * radius + 1) { tap ->
            val distance = (tap - radius - fraction) * cutoff
            if (abs(distance) >= halfWidth) {
                0f
            } else {
                val sinc = if (abs(distance) < 1e-9) {
                    1.0
                } else {
                    sin(PI * distance) / (PI * distance)
                }
                val window = 0.5 + 0.5 * cos(PI * distance / halfWidth)
                (sinc * window).toFloat()
            }
        }
    }
    val kernel = ResampleKernel(radius, weights)
    synchronized(resampleKernelCache) {
        if (resampleKernelCache.size >= 6) resampleKernelCache.clear()
        resampleKernelCache[key] = kernel
    }
    return kernel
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
    // الجولة 31: بصمة نافذة تالفة (قيم غير منتهية/
    // صفرية من محرك خذلته عيّنة) كانت تدخل التجميع
    // فتخرج بصمة مقطع NaN تُخزَّن «ناجحة» ثم تُعاد
    // مسحاً كل مسح كامل للأبد. تُستبعَد وحدها،
    // وكلها تالفة = فشل صادق للمقطع.
    val usable = embeddings.filter { vector ->
        vector.isNotEmpty() &&
            vector.all { it.isFinite() } &&
            vector.any { it != 0f }
    }
    if (usable.isEmpty()) return null
    if (usable.size == 1) return l2Normalize(usable[0]) to 0.5f

    val similarities = Array(usable.size) { i ->
        FloatArray(usable.size) { j ->
            if (i == j) 1f else cosineSimilarity(usable[i], usable[j])
        }
    }
    val kept = usable.indices.filter { i ->
        val others = usable.indices.filter { it != i }
        // مهمة 1452: وسيط حقيقي لعدد زوجي = متوسط
        // الوسطيين. بثلاث نوافذ others=2 وكان
        // sorted()[1] يأخذ التشابه الأكبر لا الوسيط،
        // فنافذة ضيف تشابهها 0.2 و0.0 مع مضيفين
        // متفقين 0.5 بقيت في المركز (وسيطها الحقيقي
        // 0.1 دون 0.15 فيجب استبعادها كما وُثّق).
        val sortedSimilarities = others
            .map { similarities[i][it] }
            .sorted()
        val medianToOthers = if (sortedSimilarities.size % 2 == 1) {
            sortedSimilarities[sortedSimilarities.size / 2]
        } else {
            (sortedSimilarities[sortedSimilarities.size / 2 - 1] +
                sortedSimilarities[sortedSimilarities.size / 2]) / 2f
        }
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

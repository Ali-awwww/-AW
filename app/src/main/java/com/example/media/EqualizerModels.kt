package com.example.media

data class EqualizerBand(
    val index: Int,
    val centerFreqHz: Int,
    val levelDb: Int // Range: -10 to +10 dB
)

data class EqualizerPreset(
    val id: String,
    val name: String,
    val bandLevelsDb: List<Int> // 5 values for 60Hz, 230Hz, 910Hz, 3.6kHz, 14kHz
)

object DefaultEqualizerData {
    val defaultFrequencies = listOf(60, 230, 910, 3600, 14000)

    val defaultBands = defaultFrequencies.mapIndexed { index, freq ->
        EqualizerBand(index = index, centerFreqHz = freq, levelDb = 0)
    }

    val presets = listOf(
        EqualizerPreset("flat", "متوازن", listOf(0, 0, 0, 0, 0)),
        EqualizerPreset("bass_boost", "تضخيم الباس", listOf(7, 5, 1, 0, 0)),
        EqualizerPreset("electronic", "إلكتروني", listOf(5, 3, 0, 3, 5)),
        EqualizerPreset("vocal", "صوت غنائي", listOf(-2, 1, 5, 2, -1)),
        EqualizerPreset("rock", "روك ونبض", listOf(4, 2, -1, 3, 5)),
        EqualizerPreset("pop", "بوب وإيقاع", listOf(-1, 2, 4, 2, -1)),
        EqualizerPreset("treble", "تضخيم التريبل", listOf(-3, -1, 1, 4, 7)),
        EqualizerPreset("custom", "مخصص", listOf(0, 0, 0, 0, 0))
    )
}

/**
 * الجولة 13 (تدقيق P1) — هدف منزلق نطاق أثناء السحب:
 * يُحسَب من قيمة بدء السحب ومجموع إزاحته، لا من قيمة
 * النطاق لحظة أول تركيب (كانت الإيماءة تلتقط قيمة قديمة
 * و`toInt()` يبتلع الدلتا الصغيرة فلا يتحرك المنزلق).
 * التقريب لأقرب dB والسحب البطيء يتراكم بصدق.
 */
fun equalizerDragTargetDb(
    startLevelDb: Float,
    totalDragPx: Float,
    trackHeightPx: Float,
    minDb: Int = -10,
    maxDb: Int = 10
): Int {
    if (trackHeightPx <= 0f) return startLevelDb.toInt()
    val rangeDb = (maxDb - minDb).coerceAtLeast(1).toFloat()
    val deltaDb = -(totalDragPx / trackHeightPx) * rangeDb
    return kotlin.math.round(startLevelDb + deltaDb)
        .toInt().coerceIn(minDb, maxDb)
}

/**
 * الجولة 14 — مستويات نمط جاهز (مكتوبة لخمسة ترددات
 * قياسية) على نطاقات جهاز فعلي قد تكون أقل أو أكثر:
 * كل نطاق جهاز يأخذ مستوى أقرب تردد قياسي إليه
 * (بمقياس لوغاريتمي)، مقصوصاً لمدى الجهاز.
 */
fun mapPresetLevelsToBands(
    presetLevelsDb: List<Int>,
    bandFrequenciesHz: List<Int>,
    minDb: Int = -10,
    maxDb: Int = 10
): List<Int> {
    if (presetLevelsDb.isEmpty()) {
        return bandFrequenciesHz.map { 0 }
    }
    val presetFreqs = DefaultEqualizerData.defaultFrequencies
    return bandFrequenciesHz.map { freq ->
        val nearest = presetFreqs.indices.minByOrNull { i ->
            kotlin.math.abs(
                kotlin.math.ln(freq.coerceAtLeast(1).toDouble()) -
                    kotlin.math.ln(presetFreqs[i].toDouble())
            )
        } ?: 0
        presetLevelsDb.getOrElse(nearest) { 0 }.coerceIn(minDb, maxDb)
    }
}

/** تسمية تردد صادقة: 3600 → «3.6k» لا «3k». */
fun equalizerFreqLabel(freqHz: Int): String = when {
    freqHz >= 10000 -> "${freqHz / 1000}k"
    freqHz >= 1000 -> {
        val khz = freqHz / 1000.0
        val text = if (khz % 1.0 == 0.0) {
            khz.toInt().toString()
        } else {
            String.format(java.util.Locale.US, "%.1f", khz)
        }
        "${text}k"
    }
    else -> freqHz.toString()
}

/**
 * الأنماط القابلة للنقر: «مخصص» وصف لضبط المستخدم لا
 * نمط يُختار — نقره كان يصفّر النطاقات الخمسة ويمسح
 * الضبط بلا تأكيد ولا تراجع.
 */
fun selectableEqualizerPresets(): List<EqualizerPreset> =
    DefaultEqualizerData.presets.filter { it.id != "custom" }

/**
 * الجولة 23 (حزمة D) — تطبيع منحنى المعادل بمدى
 * الجهاز الفعلي: المنحنى كان يفترض ±10dB ثابتاً
 * بينما المنزلقات بمدى العتاد، فجهاز ±15 يتشبّع
 * منحنىه عند الحواف وجهاز ±6 لا يبلغها أبداً —
 * صورة تكذب الضبط. 0 عند الأدنى و1 عند الأعلى.
 */
fun equalizerCurveNormalized(
    levelDb: Int,
    minDb: Int,
    maxDb: Int
): Float {
    val range = (maxDb - minDb).coerceAtLeast(1).toFloat()
    return ((levelDb - minDb) / range).coerceIn(0f, 1f)
}

/**
 * الجولة 23 (حزمة D) — نقرة على مسار منزلق النطاق
 * تضبطه عند موضع النقرة (Poweramp) بدل سحب فقط:
 * أعلى المسار الأعلى dB وأسفله الأدنى، مقصوصاً.
 */
fun equalizerTapTargetDb(
    tapYPx: Float,
    trackHeightPx: Float,
    minDb: Int = -10,
    maxDb: Int = 10
): Int {
    if (trackHeightPx <= 0f) return 0.coerceIn(minDb, maxDb)
    val fraction = (tapYPx / trackHeightPx).coerceIn(0f, 1f)
    val rangeDb = (maxDb - minDb).coerceAtLeast(1).toFloat()
    return kotlin.math.round(maxDb - fraction * rangeDb)
        .toInt().coerceIn(minDb, maxDb)
}

data class EqualizerState(
    val isEnabled: Boolean = true,
    val currentPresetId: String = "flat",
    val bands: List<EqualizerBand> = DefaultEqualizerData.defaultBands,
    val bassBoostStrength: Int = 0, // 0 to 100%
    val preampGainPercent: Int = 0, // 0 to 100% (up to +15dB via LoudnessEnhancer)
    /** مدى نطاق الجهاز الفعلي بالديسيبل (يُقرأ من العتاد). */
    val minBandDb: Int = -10,
    val maxBandDb: Int = 10,
    /**
     * الجولة 22: مخرج الصوت الحالي الذي يخصّه هذا
     * الضبط وحده (ملف لكل مخرج). الافتراضي «عام»
     * حتى يُكشف المخرج فعلاً — لا ادعاء بلا كشف.
     */
    val outputKind: EqOutputKind = EqOutputKind.GENERIC
)

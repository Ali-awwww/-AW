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
    trackHeightPx: Float
): Int {
    if (trackHeightPx <= 0f) return startLevelDb.toInt()
    val deltaDb = -(totalDragPx / trackHeightPx) * 20f
    return kotlin.math.round(startLevelDb + deltaDb)
        .toInt().coerceIn(-10, 10)
}

/**
 * الأنماط القابلة للنقر: «مخصص» وصف لضبط المستخدم لا
 * نمط يُختار — نقره كان يصفّر النطاقات الخمسة ويمسح
 * الضبط بلا تأكيد ولا تراجع.
 */
fun selectableEqualizerPresets(): List<EqualizerPreset> =
    DefaultEqualizerData.presets.filter { it.id != "custom" }

data class EqualizerState(
    val isEnabled: Boolean = true,
    val currentPresetId: String = "flat",
    val bands: List<EqualizerBand> = DefaultEqualizerData.defaultBands,
    val bassBoostStrength: Int = 0, // 0 to 100%
    val preampGainPercent: Int = 0 // 0 to 100% (up to +15dB via LoudnessEnhancer)
)

package com.example.media

/**
 * الجولة 22 (حزمة A، بند خطة التفوق 2) — ملف معادل
 * منفصل لكل مخرج صوت على طريقة Musicolet: ضبط
 * السماعة لا يدهس ضبط البلوتوث ولا العكس، والتبديل
 * بين المخارج يطبّق ملف المخرج الجديد وحده دون
 * مقاطعة التشغيل.
 *
 * صدق التمييز: مخرج لا يُعرَف بثقة (جهاز HDMI،
 * سماعة طبية، مخارج خارجية متعددة متصلة معاً على
 * نظام قديم لا يخبر بالموجَّه إليه) يقع في ملف
 * «عام» واحد — لا تخمين يوزّع الضبط على ملفات
 * خاطئة بصمت.
 */
enum class EqOutputKind(val key: String, val labelArabic: String) {
    SPEAKER("speaker", "سماعة الجهاز"),
    WIRED("wired", "سماعات سلكية"),
    USB("usb", "سماعات USB"),
    BLUETOOTH("bluetooth", "بلوتوث"),
    GENERIC("generic", "عام");

    companion object {
        fun fromKey(key: String): EqOutputKind? =
            entries.firstOrNull { it.key == key }
    }
}

/**
 * نوع جهاز إخراج (AudioDeviceInfo.TYPE_*) ← صنف
 * المخرج، أو null لجهاز افتراضي ليس مخرجاً حقيقياً
 * (غير معروف/مزيج بعيد/هاتف) فيُستبعد من الحكم.
 * القيم الحرفية ثابتة في أندرويد منذ إدخالها،
 * وتُكتب هنا بأسمائها حتى لا يتوقف المنطق النقي
 * على مستوى API الجهاز.
 */
fun classifyEqOutputDeviceType(type: Int): EqOutputKind? = when (type) {
    // TYPE_BUILTIN_EARPIECE / TYPE_BUILTIN_SPEAKER:
    // محوّل الجهاز نفسه.
    1, 2 -> EqOutputKind.SPEAKER
    // TYPE_WIRED_HEADSET / TYPE_WIRED_HEADPHONES /
    // TYPE_LINE_ANALOG / TYPE_LINE_DIGITAL: سلكي.
    3, 4, 5, 6 -> EqOutputKind.WIRED
    // TYPE_BLUETOOTH_SCO / TYPE_BLUETOOTH_A2DP /
    // TYPE_BLE_HEADSET / TYPE_BLE_SPEAKER /
    // TYPE_BLE_BROADCAST: بلوتوث.
    7, 8, 26, 27, 30 -> EqOutputKind.BLUETOOTH
    // TYPE_USB_DEVICE / TYPE_USB_ACCESSORY /
    // TYPE_USB_HEADSET: USB.
    11, 12, 22 -> EqOutputKind.USB
    // TYPE_UNKNOWN / TYPE_TELEPHONY /
    // TYPE_REMOTE_SUBMIX: افتراضية لا مخرج حقيقي.
    0, 18, 25 -> null
    // HDMI/قاعدة/سماعة طبية/غيرها: مخرج حقيقي لا
    // ينتمي بثقة لأصنافنا الأربعة — ملف «عام».
    else -> EqOutputKind.GENERIC
}

/**
 * المخرج الموجَّه إليه فعلياً (API 31+
 * `getAudioDevicesForAttributes` لاستعمال الوسائط):
 * أول جهاز حقيقي في القائمة هو الموجَّه إليه.
 * قائمة فارغة/افتراضية كلها = «عام» بلا تخمين.
 */
fun resolveRoutedEqOutputKind(routedTypes: List<Int>): EqOutputKind =
    routedTypes.firstNotNullOfOrNull { classifyEqOutputDeviceType(it) }
        ?: EqOutputKind.GENERIC

/**
 * أنظمة قبل API 31 لا تخبر بالموجَّه إليه، فالحكم
 * من المتصل وحده وبمحافظة: صنف خارجي واحد متصل
 * (بلوتوث/سلكي/USB/عام) هو المخرج، وسماعة الجهاز
 * وحدها هي السماعة، وأصناف خارجية متعددة معاً
 * (بلوتوث وسلكي مثلاً) غامضة فتقع في «عام» بدل
 * تخمين أيّها يصدر الصوت.
 */
fun resolveConnectedEqOutputKind(
    connectedTypes: List<Int>
): EqOutputKind {
    val kinds = connectedTypes
        .mapNotNull { classifyEqOutputDeviceType(it) }
        .toSet()
    val external = kinds - EqOutputKind.SPEAKER
    return when {
        external.size == 1 -> external.single()
        external.size > 1 -> EqOutputKind.GENERIC
        EqOutputKind.SPEAKER in kinds -> EqOutputKind.SPEAKER
        else -> EqOutputKind.GENERIC
    }
}

/** مفتاح تفضيلات ملف مخرج: `eqp_<kind>_<field>`. */
fun eqProfileKey(kind: EqOutputKind, field: String): String =
    "eqp_${kind.key}_$field"

fun eqProfileBandKey(kind: EqOutputKind, bandIndex: Int): String =
    eqProfileKey(kind, "band_$bandIndex")

/** علامة إتمام ترحيل الضبط القديم إلى ملفات المخارج. */
const val EQ_PROFILES_MIGRATED_KEY = "eqp_migrated_v1"

/** أقصى نطاقات تُحفظ/تُستعاد لملف — فوقها مفتاح غريب. */
const val EQ_MAX_BANDS = 32

/** حد مستوى نطاق محفوظ؛ مدى العتاد الفعلي يقصّه عند التطبيق. */
const val EQ_BAND_LEVEL_LIMIT_DB = 30

// رقم النطاق بصورته القانونية حصراً (بلا أصفار
// بادئة): مفتاح band_007 كان يجتاز الفحص ويُستعاد
// ويُعدّ مستعاداً، بينما القراءة بالمفتاح القانوني
// band_7 وحده فتضيع القيمة صامتاً (مهمة 1421).
private val EQ_PROFILE_KEY_REGEX = Regex(
    """eqp_(speaker|wired|usb|bluetooth|generic)_""" +
        """(enabled|preset|bass|preamp|band_(0|[1-9]\d*))"""
)
private val EQ_LEGACY_BAND_KEY_REGEX =
    Regex("""eq_band_(0|[1-9]\d*)""")

/** هل المفتاح مفتاح ملف مخرج معادل صالح الشكل؟ */
fun isEqProfileSettingKey(key: String): Boolean {
    if (key == EQ_PROFILES_MIGRATED_KEY) return true
    val match = EQ_PROFILE_KEY_REGEX.matchEntire(key) ?: return false
    val band = match.groupValues[3].toIntOrNull()
    return band == null || band in 0 until EQ_MAX_BANDS
}

/** هل تحمل خريطة إعدادات المعادل ملفات مخارج أصلاً؟ */
fun hasEqOutputProfileSettings(settings: Map<String, Any>): Boolean =
    settings.keys.any { isEqProfileSettingKey(it) }

/**
 * تحقق قيمة إعداد معادل واحدة للنسخ الاحتياطي
 * (تصديراً واستعادة): مفاتيح معروفة حصراً (القديمة
 * وملفات المخارج)، نوع صارم كما يكتبه التطبيق،
 * وقيم مقصوصة لنطاقها. null = مفتاح غريب/قيمة
 * فاسدة تُرفض وتُعدّ، لا تُستعاد بصمت.
 */
fun sanitizeEqSetting(key: String, value: Any?): Any? {
    val bandMatch = EQ_LEGACY_BAND_KEY_REGEX.matchEntire(key)
    val profileMatch = EQ_PROFILE_KEY_REGEX.matchEntire(key)
    return when {
        key == "eq_enabled" || key == EQ_PROFILES_MIGRATED_KEY ->
            value as? Boolean
        key == "eq_preset" -> sanitizeEqPresetId(value)
        key == "eq_bass_boost" || key == "eq_preamp_gain" ->
            (value as? Int)?.coerceIn(0, 100)
        bandMatch != null -> {
            val index = bandMatch.groupValues[1].toIntOrNull()
            if (index == null || index !in 0 until EQ_MAX_BANDS) {
                null
            } else {
                (value as? Int)?.coerceIn(
                    -EQ_BAND_LEVEL_LIMIT_DB, EQ_BAND_LEVEL_LIMIT_DB
                )
            }
        }
        profileMatch != null -> when (profileMatch.groupValues[2]) {
            "enabled" -> value as? Boolean
            "preset" -> sanitizeEqPresetId(value)
            "bass", "preamp" -> (value as? Int)?.coerceIn(0, 100)
            else -> {
                val index =
                    profileMatch.groupValues[3].toIntOrNull()
                if (index == null ||
                    index !in 0 until EQ_MAX_BANDS
                ) {
                    null
                } else {
                    (value as? Int)?.coerceIn(
                        -EQ_BAND_LEVEL_LIMIT_DB,
                        EQ_BAND_LEVEL_LIMIT_DB
                    )
                }
            }
        }
        else -> null
    }
}

private fun sanitizeEqPresetId(value: Any?): String? =
    (value as? String)?.takeIf { id ->
        DefaultEqualizerData.presets.any { it.id == id }
    }

package com.example.media

import android.content.Context
import android.content.SharedPreferences
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * معادل الصوت بملف منفصل لكل مخرج (الجولة 22،
 * بند خطة التفوق 2 على طريقة Musicolet): سماعة
 * الجهاز/سماعات سلكية/USB/بلوتوث — و«عام» واحد
 * لما لا يُميَّز بثقة. تبديل المخرج يطبّق ملفه
 * فوراً على مؤثرات الجلسة نفسها فلا ينقطع التشغيل.
 *
 * الترحيل: ضبط ما قبل الجولة 22 (مفاتيح `eq_*`)
 * يصبح ملف المخرج الحالي وقت أول تشغيل، بلا فقدان
 * وبلا دهس ملفات موجودة. المفاتيح القديمة تبقى
 * مرآة لآخر ملف مطبّق (رجوع لإصدار أقدم يقرأ ضبطاً
 * حقيقياً، ونسخ احتياطي قديم يُرحَّل عند استعادته).
 */
class AudioEqualizerManager internal constructor(
    private val context: Context,
    /**
     * مصانع مؤثرات العتاد — تُحقن في الاختبارات
     * لمحاكاة فشل إنشاء عابر ثم نجاحه (مهمة 1467)؛
     * الافتراضي إنشاء النظام الحقيقي.
     */
    private val equalizerFactory: (Int) -> EqualizerEffect =
        { sessionId ->
            AndroidEqualizerEffect(Equalizer(0, sessionId))
        },
    private val bassBoostFactory: (Int) -> BassBoostEffect =
        { sessionId ->
            AndroidBassBoostEffect(BassBoost(0, sessionId))
        },
    private val loudnessEnhancerFactory:
        (Int) -> LoudnessEnhancerEffect =
        { sessionId ->
            AndroidLoudnessEnhancerEffect(
                LoudnessEnhancer(sessionId)
            )
        },
    /**
     * كاشف المخرج الحالي — يُحقن في الاختبارات
     * لتبديل المخرج بلا عتاد؛ الافتراضي كشف النظام.
     * أخيراً حتى يبقى اللامدا الختامي في مواضع
     * الاستدعاء القديمة له لا لمصنع مؤثر.
     */
    private val outputKindProvider: () -> EqOutputKind =
        { detectOutputKind(context) }
) {

    private val prefs: SharedPreferences = context.getSharedPreferences("vibe_player_eq", Context.MODE_PRIVATE)

    private var androidEqualizer: EqualizerEffect? = null
    private var androidBassBoost: BassBoostEffect? = null
    private var androidLoudnessEnhancer: LoudnessEnhancerEffect? = null
    private var currentSessionId: Int = 0

    private val _equalizerState = MutableStateFlow(loadInitialState())
    val equalizerState: StateFlow<EqualizerState> = _equalizerState.asStateFlow()

    /**
     * تبديل مخرج أثناء حياة المدير (وصل/فصل سماعة
     * أو بلوتوث) يبدّل الملف فوراً ولو كان التشغيل
     * جارياً في الخلفية والواجهة مسحوبة.
     */
    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(
            addedDevices: Array<out AudioDeviceInfo>
        ) {
            refreshOutputKind()
        }

        override fun onAudioDevicesRemoved(
            removedDevices: Array<out AudioDeviceInfo>
        ) {
            refreshOutputKind()
        }
    }

    init {
        try {
            val audioManager = context.getSystemService(
                AudioManager::class.java
            )
            audioManager?.registerAudioDeviceCallback(
                deviceCallback,
                Handler(Looper.getMainLooper())
            )
        } catch (_: Exception) {
            // نظام لا يجيب: يبقى الكشف عند ربط الجلسة
            // وفتح المعادل، بلا انهيار.
        }
    }

    private fun loadInitialState(): EqualizerState {
        val kind = outputKindProvider()
        migrateLegacyProfileIfNeeded(kind)
        return loadProfile(kind)
    }

    /**
     * أول تشغيل بعد الجولة 22 (أو استعادة نسخ قديم
     * بلا ملفات مخارج): الضبط القديم الواحد يصبح
     * ملف المخرج الحالي كما هو تماماً. وجود أي ملف
     * مخرج يمنع الترحيل فلا يُدهس ضبط محفوظ أبداً.
     */
    private fun migrateLegacyProfileIfNeeded(kind: EqOutputKind) {
        if (prefs.all.keys.any { isEqProfileSettingKey(it) }) return
        // الجولة 15 (تدقيق P2 بند 29): جديد لم يطلب
        // شيئاً لا يُفعَّل له معادل ولا باس — الصوت
        // كما هو حتى يضبطه بنفسه. أي ضبط محفوظ
        // صراحة يبقى كما اختاره.
        val editor = prefs.edit()
        editor.putBoolean(
            eqProfileKey(kind, "enabled"),
            prefs.getBoolean("eq_enabled", false)
        )
        editor.putString(
            eqProfileKey(kind, "preset"),
            prefs.getString("eq_preset", "flat") ?: "flat"
        )
        editor.putInt(
            eqProfileKey(kind, "bass"),
            prefs.getInt("eq_bass_boost", 0).coerceIn(0, 100)
        )
        editor.putInt(
            eqProfileKey(kind, "preamp"),
            prefs.getInt("eq_preamp_gain", 0).coerceIn(0, 100)
        )
        for (index in 0 until EQ_MAX_BANDS) {
            if (prefs.contains("eq_band_$index")) {
                editor.putInt(
                    eqProfileBandKey(kind, index),
                    prefs.getInt("eq_band_$index", 0).coerceIn(
                        -EQ_BAND_LEVEL_LIMIT_DB,
                        EQ_BAND_LEVEL_LIMIT_DB
                    )
                )
            }
        }
        editor.putBoolean(EQ_PROFILES_MIGRATED_KEY, true)
        editor.apply()
    }

    /**
     * ملف مخرج محفوظ، أو الافتراضي الصادق لمخرج لم
     * يُضبط قط: معادل مطفأ وصوت كما هو (لا يرث ضبط
     * مخرج آخر بصمت).
     */
    private fun loadProfile(kind: EqOutputKind): EqualizerState {
        val bands = DefaultEqualizerData.defaultFrequencies
            .mapIndexed { index, freq ->
                EqualizerBand(
                    index = index,
                    centerFreqHz = freq,
                    levelDb = prefs.getInt(
                        eqProfileBandKey(kind, index), 0
                    )
                )
            }
        return EqualizerState(
            isEnabled = prefs.getBoolean(
                eqProfileKey(kind, "enabled"), false
            ),
            currentPresetId = prefs.getString(
                eqProfileKey(kind, "preset"), "flat"
            ) ?: "flat",
            bands = bands,
            bassBoostStrength = prefs.getInt(
                eqProfileKey(kind, "bass"), 0
            ).coerceIn(0, 100),
            preampGainPercent = prefs.getInt(
                eqProfileKey(kind, "preamp"), 0
            ).coerceIn(0, 100),
            outputKind = kind
        )
    }

    /**
     * إعادة كشف المخرج الحالي؛ إن تغيّر بُدّل الملف
     * وطُبّق على العتاد فوراً. نطاقات العتاد وتردداتها
     * ومداها تبقى كما هي — المستويات وحدها من الملف
     * الجديد بمواضعها.
     */
    fun refreshOutputKind() {
        val kind = outputKindProvider()
        val current = _equalizerState.value
        if (kind == current.outputKind) return
        val profile = loadProfile(kind)
        val bands = current.bands.map { band ->
            band.copy(
                levelDb = prefs.getInt(
                    eqProfileBandKey(kind, band.index),
                    profile.bands.getOrNull(band.index)
                        ?.levelDb ?: 0
                ).coerceIn(current.minBandDb, current.maxBandDb)
            )
        }
        _equalizerState.value = profile.copy(
            bands = bands,
            minBandDb = current.minBandDb,
            maxBandDb = current.maxBandDb
        )
        applyCurrentStateToHardware()
    }

    /**
     * حفظ الضبط الحالي في ملف مخرجه، ومرآته في
     * المفاتيح القديمة دفعة واحدة.
     */
    private fun persistCurrentProfile() {
        val state = _equalizerState.value
        val kind = state.outputKind
        val editor = prefs.edit()
        editor.putBoolean(
            eqProfileKey(kind, "enabled"), state.isEnabled
        )
        editor.putString(
            eqProfileKey(kind, "preset"), state.currentPresetId
        )
        editor.putInt(
            eqProfileKey(kind, "bass"), state.bassBoostStrength
        )
        editor.putInt(
            eqProfileKey(kind, "preamp"), state.preampGainPercent
        )
        state.bands.forEach { band ->
            editor.putInt(
                eqProfileBandKey(kind, band.index), band.levelDb
            )
        }
        editor.putBoolean(EQ_PROFILES_MIGRATED_KEY, true)
        // مرآة قديمة: آخر ملف مطبّق يقرأه إصدار أقدم.
        editor.putBoolean("eq_enabled", state.isEnabled)
        editor.putString("eq_preset", state.currentPresetId)
        editor.putInt("eq_bass_boost", state.bassBoostStrength)
        editor.putInt("eq_preamp_gain", state.preampGainPercent)
        state.bands.forEach { band ->
            editor.putInt("eq_band_${band.index}", band.levelDb)
        }
        editor.apply()
    }

    fun attachToSession(audioSessionId: Int) {
        // المخرج قد يكون تبدّل والمدير حي بلا جلسة —
        // يُكشف قبل التطبيق فلا يُطبَّق ملف مخرج سابق.
        refreshOutputKind()
        if (audioSessionId <= 0) return
        if (audioSessionId == currentSessionId) {
            // مهمة 1467: فشل عابر في إنشاء مؤثر (جلسة
            // غير جاهزة/حد مؤثرات) كان يعطّله طوال
            // الجلسة لأن تسجيل الجلسة سبق الإنشاء
            // والعودة المبكرة منعت أي إعادة محاولة،
            // رغم أن المتصل ينادي عند كل STATE_READY.
            // الآن الناقص وحده يُعاد إنشاؤه عند كل ربط
            // لنفس الجلسة، والسليم لا يُلمس.
            if (androidEqualizer != null &&
                androidBassBoost != null &&
                androidLoudnessEnhancer != null
            ) {
                return
            }
            createMissingEffects(audioSessionId)
            adoptHardwareBands()
            applyCurrentStateToHardware()
            return
        }
        currentSessionId = audioSessionId

        releaseEffects()
        createMissingEffects(audioSessionId)
        adoptHardwareBands()
        applyCurrentStateToHardware()
    }

    /** إنشاء المؤثرات الناقصة وحدها؛ فشل واحد لا يلغي الباقي. */
    private fun createMissingEffects(audioSessionId: Int) {
        if (androidEqualizer == null) {
            try {
                androidEqualizer =
                    equalizerFactory(audioSessionId).apply {
                        enabled = _equalizerState.value.isEnabled
                    }
            } catch (_: Exception) {
                androidEqualizer = null
            }
        }

        if (androidBassBoost == null) {
            try {
                androidBassBoost =
                    bassBoostFactory(audioSessionId).apply {
                        enabled = _equalizerState.value.isEnabled
                    }
            } catch (_: Exception) {
                androidBassBoost = null
            }
        }

        if (androidLoudnessEnhancer == null) {
            try {
                androidLoudnessEnhancer =
                    loudnessEnhancerFactory(audioSessionId).apply {
                        enabled = _equalizerState.value.isEnabled &&
                            _equalizerState.value.preampGainPercent > 0
                    }
            } catch (_: Exception) {
                androidLoudnessEnhancer = null
            }
        }
    }

    /** وجود مؤثرات العتاد فعلاً — لاختبارات إعادة الإنشاء. */
    internal fun hasHardwareEffects(): Triple<Boolean, Boolean, Boolean> =
        Triple(
            androidEqualizer != null,
            androidBassBoost != null,
            androidLoudnessEnhancer != null
        )

    /**
     * الجولة 14: لا افتراض خمسة نطاقات ±10dB — يُقرأ
     * عدد نطاقات الجهاز ومداه وتردد كل نطاق من العتاد،
     * وتُبنى حالة النطاقات عليه مع حفظ مستويات ملف
     * المخرج الحالي بمواضعها. جهاز بنطاقات أقل لا
     * يرمي بعد اليوم فيُلغي الباس والمضخم معه.
     */
    private fun adoptHardwareBands() {
        val eq = androidEqualizer ?: return
        try {
            val bandCount = eq.numberOfBands.toInt()
            if (bandCount <= 0) return
            val range = eq.bandLevelRange
            val minDb = (range[0].toInt() / 100).coerceAtMost(0)
            val maxDb = (range[1].toInt() / 100).coerceAtLeast(0)
            val current = _equalizerState.value
            val bands = (0 until bandCount).map { index ->
                val freqHz = try {
                    eq.getCenterFreq(index.toShort()) / 1000
                } catch (_: Exception) {
                    DefaultEqualizerData.defaultFrequencies
                        .getOrElse(index) { 1000 }
                }
                val saved = prefs.getInt(
                    eqProfileBandKey(current.outputKind, index),
                    Int.MIN_VALUE
                )
                val level = if (saved != Int.MIN_VALUE) {
                    saved
                } else {
                    current.bands.getOrNull(index)?.levelDb ?: 0
                }
                EqualizerBand(
                    index = index,
                    centerFreqHz = freqHz.coerceAtLeast(1),
                    levelDb = level.coerceIn(minDb, maxDb)
                )
            }
            _equalizerState.value = current.copy(
                bands = bands,
                minBandDb = minDb,
                maxBandDb = maxDb
            )
        } catch (_: Exception) {
            // عتاد لا يجيب: تبقى النطاقات الافتراضية.
        }
    }

    private fun applyCurrentStateToHardware() {
        val state = _equalizerState.value
        try {
            androidEqualizer?.enabled = state.isEnabled
            androidBassBoost?.enabled = state.isEnabled
            androidLoudnessEnhancer?.enabled = state.isEnabled && state.preampGainPercent > 0

            if (state.isEnabled) {
                // كل نطاق وحده: فشل نطاق لا يلغي الباقي
                // ولا الباس ولا المضخم (كان استثناء واحد
                // حول الكل).
                state.bands.forEach { band ->
                    try {
                        val millibels = (band.levelDb * 100)
                            .coerceIn(
                                state.minBandDb * 100,
                                state.maxBandDb * 100
                            ).toShort()
                        androidEqualizer?.setBandLevel(
                            band.index.toShort(), millibels
                        )
                    } catch (_: Exception) {
                    }
                }
                try {
                    val bassStrength =
                        (state.bassBoostStrength * 10).coerceIn(0, 1000).toShort()
                    androidBassBoost?.setStrength(bassStrength)
                } catch (_: Exception) {
                }
                try {
                    val targetGainMb =
                        (state.preampGainPercent * 15).coerceIn(0, 1500)
                    androidLoudnessEnhancer?.setTargetGain(targetGainMb)
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
            // Safe fallback for devices/emulators with partial audiofx support
        }
    }

    /**
     * الجولة 12 — إعادة قراءة ضبط المعادل من التفضيلات
     * وتطبيقه فوراً (استعادة نسخ احتياطي كتبت التفضيلات
     * من خارج المدير، فلا ينتظر إعادة تشغيل العملية).
     * نسخ قديم بلا ملفات مخارج يُرحَّل ضبطه لملف
     * المخرج الحالي؛ نسخ جديد تعود ملفاته كلها.
     */
    fun reloadFromPrefs() {
        val kind = outputKindProvider()
        migrateLegacyProfileIfNeeded(kind)
        val current = _equalizerState.value
        val profile = loadProfile(kind)
        val bands = current.bands.map { band ->
            band.copy(
                levelDb = prefs.getInt(
                    eqProfileBandKey(kind, band.index),
                    profile.bands.getOrNull(band.index)
                        ?.levelDb ?: 0
                ).coerceIn(current.minBandDb, current.maxBandDb)
            )
        }
        _equalizerState.value = profile.copy(
            bands = bands,
            minBandDb = current.minBandDb,
            maxBandDb = current.maxBandDb
        )
        applyCurrentStateToHardware()
    }

    fun setEqualizerEnabled(enabled: Boolean) {
        _equalizerState.value = _equalizerState.value.copy(isEnabled = enabled)
        persistCurrentProfile()
        applyCurrentStateToHardware()
    }

    fun selectPreset(presetId: String) {
        // «مخصص» وصف لضبط المستخدم لا نمط — اختياره كان
        // يصفّر النطاقات ويمسح الضبط (تدقيق P1).
        if (presetId == "custom") return
        val preset = DefaultEqualizerData.presets.find { it.id == presetId } ?: return
        val state = _equalizerState.value
        val levels = mapPresetLevelsToBands(
            preset.bandLevelsDb,
            state.bands.map { it.centerFreqHz },
            state.minBandDb, state.maxBandDb
        )
        val newBands = state.bands.mapIndexed { index, band ->
            band.copy(levelDb = levels.getOrElse(index) { 0 })
        }

        // الجولة 24 (حزمة C): رقائق الأنماط وحدها
        // كانت حية والمعادل مطفأ (المنزلقات والنطاقات
        // معطلة)، فنقر نمط يبدّل المستويات بصمت بلا
        // أي أثر مسموع حتى نقرة ثانية على المفتاح.
        // اختيار نمط طلب صريح لتطبيقه — يُفعَّل معه
        // بنقرة واحدة كما عند قمة الفئة.
        _equalizerState.value = _equalizerState.value.copy(
            isEnabled = true,
            currentPresetId = presetId,
            bands = newBands
        )
        persistCurrentProfile()
        applyCurrentStateToHardware()
    }

    fun setBandLevel(bandIndex: Int, levelDb: Int) {
        val state = _equalizerState.value
        val clampedLevel = levelDb.coerceIn(state.minBandDb, state.maxBandDb)
        val newBands = _equalizerState.value.bands.map { band ->
            if (band.index == bandIndex) {
                band.copy(levelDb = clampedLevel)
            } else band
        }

        _equalizerState.value = _equalizerState.value.copy(
            currentPresetId = "custom",
            bands = newBands
        )
        persistCurrentProfile()

        try {
            androidEqualizer?.setBandLevel(bandIndex.toShort(), (clampedLevel * 100).toShort())
        } catch (_: Exception) {
        }
    }

    fun setBassBoost(percentage: Int) {
        val clamped = percentage.coerceIn(0, 100)
        _equalizerState.value = _equalizerState.value.copy(bassBoostStrength = clamped)
        persistCurrentProfile()

        try {
            androidBassBoost?.setStrength((clamped * 10).toShort())
        } catch (_: Exception) {
        }
    }

    fun setPreampGain(percentage: Int) {
        val clamped = percentage.coerceIn(0, 100)
        _equalizerState.value = _equalizerState.value.copy(preampGainPercent = clamped)
        persistCurrentProfile()

        try {
            androidLoudnessEnhancer?.enabled = _equalizerState.value.isEnabled && clamped > 0
            androidLoudnessEnhancer?.setTargetGain((clamped * 15).coerceIn(0, 1500))
        } catch (_: Exception) {
        }
    }

    private fun releaseEffects() {
        try {
            androidEqualizer?.release()
        } catch (_: Exception) { }
        androidEqualizer = null

        try {
            androidBassBoost?.release()
        } catch (_: Exception) { }
        androidBassBoost = null

        try {
            androidLoudnessEnhancer?.release()
        } catch (_: Exception) { }
        androidLoudnessEnhancer = null
    }

    fun release() {
        try {
            context.getSystemService(AudioManager::class.java)
                ?.unregisterAudioDeviceCallback(deviceCallback)
        } catch (_: Exception) { }
        releaseEffects()
        currentSessionId = 0
    }

    companion object {
        /**
         * كشف مخرج الصوت الحالي من النظام: API 31+
         * يخبر بالموجَّه إليه لاستعمال الوسائط فعلاً،
         * وقبلها حكم محافظ من المتصل (انظر
         * [resolveConnectedEqOutputKind]). أي فشل =
         * «عام» — لا تخمين.
         */
        fun detectOutputKind(context: Context): EqOutputKind {
            return try {
                val audioManager = context.getSystemService(
                    AudioManager::class.java
                ) ?: return EqOutputKind.GENERIC
                if (Build.VERSION.SDK_INT >= 31) {
                    val attributes = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(
                            AudioAttributes.CONTENT_TYPE_MUSIC
                        )
                        .build()
                    resolveRoutedEqOutputKind(
                        audioManager
                            .getAudioDevicesForAttributes(attributes)
                            .map { it.type }
                    )
                } else {
                    @Suppress("DEPRECATION")
                    resolveConnectedEqOutputKind(
                        audioManager.getDevices(
                            AudioManager.GET_DEVICES_OUTPUTS
                        ).map { it.type }
                    )
                }
            } catch (_: Exception) {
                EqOutputKind.GENERIC
            }
        }
    }
}

/**
 * واجهات مؤثرات المعادل بحدّ ما يستعمله المدير
 * فعلاً — تتيح حقن مؤثرات وهمية في الاختبارات
 * (فشل إنشاء عابر، عتاد بعشرة نطاقات) بلا عتاد
 * صوت، والمحولات تحتها هي مؤثرات النظام الحقيقية.
 */
internal interface EqualizerEffect {
    var enabled: Boolean
    val numberOfBands: Short
    val bandLevelRange: ShortArray
    fun getCenterFreq(band: Short): Int
    fun setBandLevel(band: Short, level: Short)
    fun release()
}

internal interface BassBoostEffect {
    var enabled: Boolean
    fun setStrength(strength: Short)
    fun release()
}

internal interface LoudnessEnhancerEffect {
    var enabled: Boolean
    fun setTargetGain(gainMb: Int)
    fun release()
}

private class AndroidEqualizerEffect(
    private val effect: Equalizer
) : EqualizerEffect {
    override var enabled: Boolean
        get() = effect.enabled
        set(value) {
            effect.enabled = value
        }
    override val numberOfBands: Short
        get() = effect.numberOfBands
    override val bandLevelRange: ShortArray
        get() = effect.bandLevelRange
    override fun getCenterFreq(band: Short): Int =
        effect.getCenterFreq(band)
    override fun setBandLevel(band: Short, level: Short) =
        effect.setBandLevel(band, level)
    override fun release() = effect.release()
}

private class AndroidBassBoostEffect(
    private val effect: BassBoost
) : BassBoostEffect {
    override var enabled: Boolean
        get() = effect.enabled
        set(value) {
            effect.enabled = value
        }
    override fun setStrength(strength: Short) =
        effect.setStrength(strength)
    override fun release() = effect.release()
}

private class AndroidLoudnessEnhancerEffect(
    private val effect: LoudnessEnhancer
) : LoudnessEnhancerEffect {
    override var enabled: Boolean
        get() = effect.enabled
        set(value) {
            effect.enabled = value
        }
    override fun setTargetGain(gainMb: Int) =
        effect.setTargetGain(gainMb)
    override fun release() = effect.release()
}

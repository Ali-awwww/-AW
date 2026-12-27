package com.example.media

import android.app.Application
import android.content.Context
import androidx.media3.common.MimeTypes
import androidx.test.core.app.ApplicationProvider
import java.nio.charset.Charset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * حزمة batch3-player — مهام المشغل/الترجمة/المعادل:
 * 65 إعادة تحميل المعادل بعد استعادة، 109 ترجمة
 * خارجية عند إعادة التشغيل، 111 نقل يدوي أثناء
 * الخلط، 366 ترميز TTML، 1421 مفتاح نطاق بأصفار
 * بادئة، 1467 إعادة إنشاء مؤثرات المعادل بعد فشل
 * عابر.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Batch3PlayerTest {

    private lateinit var app: Application

    private fun eqPrefs() = app.getSharedPreferences(
        "vibe_player_eq", Context.MODE_PRIVATE
    )

    @Before
    fun setup() {
        app = ApplicationProvider.getApplicationContext()
        eqPrefs().edit().clear().commit()
    }

    // --- مؤثرات وهمية ---

    private class FakeEqualizer(
        private val bandCount: Int = 10,
        private val rangeDb: Int = 15
    ) : EqualizerEffect {
        override var enabled: Boolean = false
        override val numberOfBands: Short
            get() = bandCount.toShort()
        override val bandLevelRange: ShortArray
            get() = shortArrayOf(
                (-rangeDb * 100).toShort(),
                (rangeDb * 100).toShort()
            )
        val appliedLevels = mutableMapOf<Int, Int>()
        override fun getCenterFreq(band: Short): Int =
            (band.toInt() + 1) * 100 * 1000
        override fun setBandLevel(band: Short, level: Short) {
            appliedLevels[band.toInt()] = level.toInt()
        }
        override fun release() {}
    }

    private class FakeBassBoost : BassBoostEffect {
        override var enabled: Boolean = false
        override fun setStrength(strength: Short) {}
        override fun release() {}
    }

    private class FakeLoudness : LoudnessEnhancerEffect {
        override var enabled: Boolean = false
        override fun setTargetGain(gainMb: Int) {}
        override fun release() {}
    }

    private fun managerWith(
        equalizer: EqualizerEffect = FakeEqualizer()
    ) = AudioEqualizerManager(
        app,
        outputKindProvider = { EqOutputKind.SPEAKER },
        equalizerFactory = { equalizer },
        bassBoostFactory = { FakeBassBoost() },
        loudnessEnhancerFactory = { FakeLoudness() }
    )

    // --- 65: إعادة التحميل بعد استعادة ---

    @Test
    fun `reload after restore keeps hardware bands and range`() {
        eqPrefs().edit()
            .putBoolean("eqp_speaker_enabled", true)
            .putInt("eqp_speaker_band_9", 6)
            .commit()
        val fake = FakeEqualizer(bandCount = 10, rangeDb = 15)
        val manager = managerWith(fake)
        manager.attachToSession(7)
        // تبنّي العتاد: 10 نطاقات بمدى ±15 لا الافتراضي.
        assertEquals(10, manager.equalizerState.value.bands.size)
        assertEquals(-15, manager.equalizerState.value.minBandDb)
        assertEquals(15, manager.equalizerState.value.maxBandDb)
        assertEquals(6, manager.equalizerState.value.bands[9].levelDb)

        // استعادة نسخة احتياطية تكتب التفضيلات من خارج
        // المدير، ثم إعادة التحميل.
        eqPrefs().edit()
            .putInt("eqp_speaker_band_0", 4)
            .putInt("eqp_speaker_band_9", -8)
            .putInt("eqp_speaker_bass", 70)
            .commit()
        manager.reloadFromPrefs()

        val state = manager.equalizerState.value
        // بنية العتاد ومداه وتردداته لا ترجع لافتراضي
        // الخمسة نطاقات ±10، ومستوى ما فوق الخامس يصل.
        assertEquals(10, state.bands.size)
        assertEquals(-15, state.minBandDb)
        assertEquals(15, state.maxBandDb)
        assertEquals(1000, state.bands[9].centerFreqHz)
        assertEquals(4, state.bands[0].levelDb)
        assertEquals(-8, state.bands[9].levelDb)
        assertEquals(70, state.bassBoostStrength)
        // وطُبّق على العتاد فعلاً بلا جلسة جديدة.
        assertEquals(-800, fake.appliedLevels[9])
    }

    // --- 1467: فشل عابر في إنشاء المؤثرات ---

    @Test
    fun `transient effect failure retries on same session attach`() {
        var eqCalls = 0
        var bassCalls = 0
        var loudCalls = 0
        val manager = AudioEqualizerManager(
            app,
            outputKindProvider = { EqOutputKind.SPEAKER },
            equalizerFactory = {
                eqCalls++
                if (eqCalls == 1) {
                    throw RuntimeException("session not ready")
                }
                FakeEqualizer()
            },
            bassBoostFactory = {
                bassCalls++
                if (bassCalls == 1) {
                    throw RuntimeException("effect limit")
                }
                FakeBassBoost()
            },
            loudnessEnhancerFactory = {
                loudCalls++
                if (loudCalls == 1) {
                    throw RuntimeException("session not ready")
                }
                FakeLoudness()
            }
        )
        manager.attachToSession(42)
        assertEquals(
            Triple(false, false, false),
            manager.hasHardwareEffects()
        )
        // ربط ثانٍ لنفس الجلسة (STATE_READY التالي)
        // يعيد إنشاء الناقص فتعود المؤثرات.
        manager.attachToSession(42)
        assertEquals(
            Triple(true, true, true),
            manager.hasHardwareEffects()
        )
        // ربط ثالث بلا نقص لا يعيد إنشاء السليم.
        manager.attachToSession(42)
        assertEquals(2, eqCalls)
        assertEquals(2, bassCalls)
        assertEquals(2, loudCalls)
    }

    @Test
    fun `partial effect failure retries only the missing one`() {
        var eqCalls = 0
        var bassCalls = 0
        val manager = AudioEqualizerManager(
            app,
            outputKindProvider = { EqOutputKind.SPEAKER },
            equalizerFactory = {
                eqCalls++
                FakeEqualizer()
            },
            bassBoostFactory = {
                bassCalls++
                if (bassCalls == 1) {
                    throw RuntimeException("effect limit")
                }
                FakeBassBoost()
            },
            loudnessEnhancerFactory = { FakeLoudness() }
        )
        manager.attachToSession(9)
        assertEquals(
            Triple(true, false, true),
            manager.hasHardwareEffects()
        )
        manager.attachToSession(9)
        assertEquals(
            Triple(true, true, true),
            manager.hasHardwareEffects()
        )
        assertEquals(1, eqCalls)
        assertEquals(2, bassCalls)
    }

    // --- 1421: مفتاح نطاق بأصفار بادئة ---

    @Test
    fun `band keys with leading zeros are rejected`() {
        assertNull(sanitizeEqSetting("eqp_speaker_band_007", 5))
        assertNull(sanitizeEqSetting("eq_band_007", 5))
        assertNull(sanitizeEqSetting("eqp_bluetooth_band_01", 5))
        assertFalse(isEqProfileSettingKey("eqp_speaker_band_007"))
        // القانوني يبقى يعمل، والصفر وحده قانوني.
        assertEquals(5, sanitizeEqSetting("eqp_speaker_band_7", 5))
        assertEquals(5, sanitizeEqSetting("eq_band_7", 5))
        assertEquals(5, sanitizeEqSetting("eqp_speaker_band_0", 5))
        assertTrue(isEqProfileSettingKey("eqp_speaker_band_7"))
    }

    // --- 366: ترميز TTML المحفوظ ---

    private fun ttmlText(encoding: String): String =
        """<?xml version="1.0" encoding="$encoding"?>""" +
            """<tt xmlns="http://www.w3.org/ns/ttml"><body><div>""" +
            """<p begin="00:00:01.000" end="00:00:03.000">""" +
            "السلام عليكم ورحمة الله وبركاته أهلاً وسهلاً بكم" +
            """</p></div></body></tt>"""

    @Test
    fun `ttml utf16 stored as utf8 with matching declaration`() {
        val bytes = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) +
            ttmlText("utf-16").toByteArray(Charsets.UTF_16LE)
        val stored = storedExternalSubtitleBytes(
            ExternalSubtitleFormat.TTML, bytes
        )
        val text = String(stored, Charsets.UTF_8)
        assertTrue(text.contains("""encoding="UTF-8""""))
        assertFalse(text.contains("utf-16", ignoreCase = true))
        assertTrue(text.contains("السلام عليكم"))
        assertEquals(
            ExternalSubtitleFormat.TTML,
            sniffExternalSubtitleFormat(stored)
        )
        // ثابتة عند التكرار (ترحيل متكرر لا يعبث).
        assertTrue(
            stored.contentEquals(
                storedExternalSubtitleBytes(
                    ExternalSubtitleFormat.TTML, stored
                )
            )
        )
    }

    @Test
    fun `ttml legacy encoding stored as utf8 with matching declaration`() {
        val bytes = ttmlText("windows-1256")
            .toByteArray(Charset.forName("windows-1256"))
        val stored = storedExternalSubtitleBytes(
            ExternalSubtitleFormat.TTML, bytes
        )
        val text = String(stored, Charsets.UTF_8)
        assertTrue(text.contains("""encoding="UTF-8""""))
        assertFalse(
            text.contains("windows-1256", ignoreCase = true)
        )
        assertTrue(text.contains("السلام عليكم"))
    }

    @Test
    fun `ttml without declaration or already utf8 stays intact`() {
        val noDecl = ttmlText("UTF-8")
            .substringAfter("?>")
            .toByteArray(Charsets.UTF_8)
        assertTrue(
            noDecl.contentEquals(
                storedExternalSubtitleBytes(
                    ExternalSubtitleFormat.TTML, noDecl
                )
            )
        )
        val utf8 = ttmlText("UTF-8").toByteArray(Charsets.UTF_8)
        assertTrue(
            utf8.contentEquals(
                storedExternalSubtitleBytes(
                    ExternalSubtitleFormat.TTML, utf8
                )
            )
        )
    }

    // --- 111: نقل يدوي أثناء الخلط ---

    @Test
    fun `manual move during shuffle survives unshuffle`() {
        val original = listOf("a", "b", "c", "d", "e")
        val shuffled = listOf("a", "d", "c", "b", "e")
        // نقل e من الذيل إلى بعد الجاري مباشرة.
        val updated = applyManualQueueMoveToOriginalOrder(
            original, shuffled, fromIndex = 4, toIndex = 1
        ) { it }
        val queueAfter = listOf("a", "e", "d", "c", "b")
        val restored = restoreOriginalOrder(
            updated, queueAfter
        ) { it }
        // e قبل d كما نقلها المستخدم، والبقية بترتيبها
        // الأصلي قبل الخلط.
        assertEquals(listOf("a", "b", "c", "e", "d"), restored)
    }

    @Test
    fun `manual move to end during shuffle survives unshuffle`() {
        val original = listOf("a", "b", "c", "d", "e")
        val shuffled = listOf("a", "d", "c", "b", "e")
        val updated = applyManualQueueMoveToOriginalOrder(
            original, shuffled, fromIndex = 1, toIndex = 4
        ) { it }
        val queueAfter = listOf("a", "c", "b", "e", "d")
        val restored = restoreOriginalOrder(
            updated, queueAfter
        ) { it }
        assertEquals(listOf("a", "b", "c", "e", "d"), restored)
    }

    @Test
    fun `moved item added during shuffle keeps manual place`() {
        val original = listOf("a", "b", "c")
        val shuffled = listOf("a", "x", "c", "b")
        // x أُضيف أثناء الخلط ونُقل يدوياً للذيل.
        val updated = applyManualQueueMoveToOriginalOrder(
            original, shuffled, fromIndex = 1, toIndex = 3
        ) { it }
        val queueAfter = listOf("a", "c", "b", "x")
        val restored = restoreOriginalOrder(
            updated, queueAfter
        ) { it }
        // x بعد b كما نُقل، لا ملحقاً بعد c عند الاستعادة.
        assertEquals(listOf("a", "b", "x", "c"), restored)
    }

    // --- 109: ترجمة خارجية عند إعادة التشغيل ---

    @Test
    fun `stored subtitle uri carries its format without label`() {
        // الرابط المحفوظ وحده (بلا اسم ملف عند إعادة
        // البناء من الطابور) يحدد النوع لكل صيغة.
        assertEquals(
            ExternalSubtitleFormat.VTT,
            externalSubtitleFormatOfName(
                "file:///data/files/subtitles/sub_v1.vtt"
            )
        )
        assertEquals(
            MimeTypes.TEXT_VTT,
            externalSubtitleMimeType(
                externalSubtitleFormatOfName("sub_v1.vtt")
            )
        )
        assertEquals(
            MimeTypes.TEXT_SSA,
            externalSubtitleMimeType(
                externalSubtitleFormatOfName("sub_v1.ass")
            )
        )
        assertEquals(
            MimeTypes.APPLICATION_TTML,
            externalSubtitleMimeType(
                externalSubtitleFormatOfName("sub_v1.ttml")
            )
        )
    }

    @Test
    fun `attached vtt is stored with vtt extension for replay`() {
        val vtt = (
            "WEBVTT\n\n00:00:01.000 --> 00:00:03.000\n" +
                "السلام عليكم\n"
            ).toByteArray(Charsets.UTF_8)
        val format = sniffExternalSubtitleFormat(vtt)
        assertEquals(ExternalSubtitleFormat.VTT, format)
        val storedUri = writeExternalSubtitle(
            app, "video109", format!!, vtt
        )
        assertTrue(storedUri!!.endsWith(".vtt"))
        // إعادة تشغيل: النوع من الرابط المحفوظ وحده.
        assertEquals(
            ExternalSubtitleFormat.VTT,
            externalSubtitleFormatOfName(storedUri)
        )
    }
}

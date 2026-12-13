package com.example.media

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.nio.charset.Charset

/**
 * الجولة 24 (حزمة C) — المشغّل والطابور والترجمة
 * والمعادل:
 * 1) ترجمة عربية Windows-1256/UTF-16 تُحفظ UTF-8
 *    فلا يعرضها ExoPlayer مشوّهة، وUTF-8 السليم
 *    يمر حرفياً، والغربي القديم لا يصير عربياً.
 * 2) نقر نمط معادل وهو مطفأ يفعّله بنقرة واحدة
 *    بدل تبديل مستويات صامت بلا أثر مسموع.
 * 3) إرفاق ترجمة بمقطع مكرر في الطابور يحدّث كل
 *    نسخه لا الجارية وحدها.
 */
@RunWith(RobolectricTestRunner::class)
class ContinuousRound24cTest {

    private val app: Context =
        ApplicationProvider.getApplicationContext()

    private val arabicSrt = """
        1
        00:00:01,000 --> 00:00:03,500
        مرحبا بالعالم، هذه ترجمة عربية كاملة الجمل

        2
        00:00:04,000 --> 00:00:06,000
        سطر ثانٍ بالعربية أيضاً لرفع كثافة الحروف
    """.trimIndent()

    // --- 1) تطبيع ترميز الترجمة ---

    @Test
    fun `windows-1256 arabic subtitle becomes utf8`() {
        val legacy = arabicSrt.toByteArray(
            Charset.forName("windows-1256")
        )
        val normalized = normalizeExternalSubtitleBytes(legacy)
        assertEquals(
            arabicSrt,
            String(normalized, Charsets.UTF_8)
        )
    }

    @Test
    fun `valid utf8 passes through byte for byte`() {
        val utf8 = arabicSrt.toByteArray(Charsets.UTF_8)
        assertArrayEquals(
            utf8, normalizeExternalSubtitleBytes(utf8)
        )
    }

    @Test
    fun `utf16 with and without bom becomes utf8`() {
        val bom = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) +
            arabicSrt.toByteArray(Charsets.UTF_16LE)
        assertEquals(
            arabicSrt,
            String(
                normalizeExternalSubtitleBytes(bom),
                Charsets.UTF_8
            )
        )
        val noBom = arabicSrt.toByteArray(Charsets.UTF_16LE)
        assertEquals(
            arabicSrt,
            String(
                normalizeExternalSubtitleBytes(noBom),
                Charsets.UTF_8
            )
        )
    }

    @Test
    fun `arabic utf16 without bom is sniffed as srt`() {
        // بايت عربي عليا 0x06 لا صفر — كشف الأصفال
        // وحده كان يرفض هذه الترجمة أصلاً.
        val noBom = arabicSrt.toByteArray(Charsets.UTF_16LE)
        assertEquals(
            ExternalSubtitleFormat.SRT,
            sniffExternalSubtitleFormat(noBom)
        )
    }

    @Test
    fun `utf8 bom is stripped not kept`() {
        val bom = byteArrayOf(
            0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()
        ) + arabicSrt.toByteArray(Charsets.UTF_8)
        assertArrayEquals(
            arabicSrt.toByteArray(Charsets.UTF_8),
            normalizeExternalSubtitleBytes(bom)
        )
    }

    @Test
    fun `western legacy subtitle is not turned arabic`() {
        val french = """
            1
            00:00:01,000 --> 00:00:03,500
            Où est le café ? Très bien, merci beaucoup.

            2
            00:00:04,000 --> 00:00:06,000
            Voilà le résumé de la journée à Noël.
        """.trimIndent()
        val legacy = french.toByteArray(
            Charset.forName("windows-1252")
        )
        assertEquals(
            french,
            String(
                normalizeExternalSubtitleBytes(legacy),
                Charsets.UTF_8
            )
        )
    }

    @Test
    fun `stored subtitle file on disk is utf8`() {
        val legacy = arabicSrt.toByteArray(
            Charset.forName("windows-1256")
        )
        val uri = writeExternalSubtitle(
            app, "vid24c", ExternalSubtitleFormat.SRT, legacy
        )
        assertTrue(uri != null)
        val file = File(
            externalSubtitleDir(app), "sub_vid24c.srt"
        )
        assertEquals(
            arabicSrt,
            String(file.readBytes(), Charsets.UTF_8)
        )
    }

    // --- 2) نمط المعادل يفعّله بنقرة ---

    @Test
    fun `selecting preset while equalizer off enables it`() {
        val manager = AudioEqualizerManager(app) {
            EqOutputKind.SPEAKER
        }
        manager.setEqualizerEnabled(false)
        assertFalse(manager.equalizerState.value.isEnabled)
        manager.selectPreset("bass_boost")
        val state = manager.equalizerState.value
        assertTrue(state.isEnabled)
        assertEquals("bass_boost", state.currentPresetId)
        assertEquals(7, state.bands[0].levelDb)
    }

    @Test
    fun `custom preset tap still changes nothing`() {
        val manager = AudioEqualizerManager(app) {
            EqOutputKind.SPEAKER
        }
        manager.setEqualizerEnabled(false)
        manager.selectPreset("custom")
        assertFalse(manager.equalizerState.value.isEnabled)
    }

    // --- 3) ترجمة كل نسخ الطابور ---

    @Test
    fun `subtitle attach updates every queue occurrence`() {
        fun item(id: String) = MediaItemData(
            id = id, title = id, artistOrDesc = "",
            mediaUri = "file:///m/$id.mp4", artworkUri = "",
            mediaType = MediaType.VIDEO
        )
        val queue = listOf(
            item("a"), item("b"), item("a"), item("c"), item("a")
        )
        val updated = queueWithSubtitleAttached(
            queue, "a", "file:///files/subtitles/sub_a.srt"
        )
        assertEquals(
            listOf(
                "file:///files/subtitles/sub_a.srt", null,
                "file:///files/subtitles/sub_a.srt", null,
                "file:///files/subtitles/sub_a.srt"
            ),
            updated.map { it.subtitleUri }
        )
        // الأصل لا يُمسّ.
        assertTrue(queue.all { it.subtitleUri == null })
    }
}

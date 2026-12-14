package com.example.media

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 27 (حزمة C) — المشغّل والترجمة:
 * 1) ASS: كتلة إغلاق ذيلية وكتلة مكرّرة و\t حول صفات
 *    ثابتة لم تعد تحجب رفع تنسيق السطر كله، والمعالجة
 *    ثابتة عند التكرار.
 * 2) ترجمات مخزّنة قبل الجولة 26 تُرحَّل في مكانها
 *    (والمستعادة من نسخة قديمة تمرّ بالمعالجة نفسها).
 * 3) طابور معروض ومشغّل فارغ بعد release/إعادة فتح:
 *    قرار إعادة المزامنة قبل أي عملية طابور/تشغيل.
 */
class Round27cPlayerSubtitleTest {

    private val assHeader = """
        [Script Info]
        Title: test

        [V4+ Styles]
        Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding
        Style: Default,Arial,48,&H00FFFFFF,&H000000FF,&H00000000,&H00000000,0,0,0,0,100,100,0,0,1,2,0,2,10,10,10,1

        [Events]
        Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
    """.trimIndent()

    private fun dialogue(text: String): String =
        "Dialogue: 0,0:00:01.00,0:00:03.00,Default,,0,0,0,,$text"

    // ---- ASS: ما لم يعد يحجب الرفع ----

    @Test
    fun `trailing reset block no longer blocks the lift`() {
        val ass = assHeader + "\n" + dialogue("{\\b1}عريض{\\b0}")
        val out = enhanceAssSubtitle(ass)
        assertTrue(out.contains("Style: AWGen1"))
        assertTrue(out.contains(",-1,0,0,0,"))
        assertTrue(out.contains(",AWGen1,,0,0,0,,{\\b1}عريض{\\b0}"))
    }

    @Test
    fun `trailing reset to style no longer blocks the lift`() {
        val ass = assHeader + "\n" +
            dialogue("{\\c&H0000FF&}أحمر{\\r}  ")
        val out = enhanceAssSubtitle(ass)
        assertTrue(out.contains("Style: AWGen1,Arial,48,&H000000FF"))
    }

    @Test
    fun `midline block repeating leading attrs does not block`() {
        val ass = assHeader + "\n" +
            dialogue("{\\b1}أول {\\b1}ثانٍ")
        val out = enhanceAssSubtitle(ass)
        assertTrue(out.contains(",AWGen1,,0,0,0,,{\\b1}أول"))
    }

    @Test
    fun `transform around static attrs keeps the static lift`() {
        val ass = assHeader + "\n" +
            dialogue("{\\b1\\t(0,500,\\fscx120)}يكبر وهو عريض")
        val out = enhanceAssSubtitle(ass)
        assertTrue(out.contains("Style: AWGen1"))
        assertTrue(out.contains(",-1,0,0,0,"))
    }

    @Test
    fun `transform alone is still not frozen into a style`() {
        val ass = assHeader + "\n" +
            dialogue("{\\t(0,1000,\\c&H0000FF&)}يتلون")
        assertEquals(ass, enhanceAssSubtitle(ass))
    }

    @Test
    fun `real midline change still blocks the whole lift`() {
        val ass = assHeader + "\n" +
            dialogue("{\\b1}عريض {\\b0}عادي")
        assertEquals(ass, enhanceAssSubtitle(ass))
    }

    @Test
    fun `leading spaces before the block still lift`() {
        val ass = assHeader + "\n" + dialogue("  {\\i1}مائل")
        val out = enhanceAssSubtitle(ass)
        assertTrue(out.contains(",AWGen1,,0,0,0,,  {\\i1}مائل"))
        assertTrue(out.contains(",0,-1,0,0,"))
    }

    @Test
    fun `enhance is idempotent`() {
        val ass = assHeader + "\n" +
            dialogue("{\\b1\\c&H0000FF&}أحمر عريض{\\b0}") + "\n" +
            dialogue("{\\i1}مائل")
        val once = enhanceAssSubtitle(ass)
        assertTrue(once.contains("AWGen"))
        assertEquals(once, enhanceAssSubtitle(once))
        assertEquals(
            once,
            enhanceAssSubtitle(enhanceAssSubtitle(once))
        )
    }

    @Test
    fun `override repeating the base style generates nothing`() {
        // Default غير عريض أصلاً: \b0 تكرار لا تغيير.
        val ass = assHeader + "\n" + dialogue("{\\b0}عادي")
        assertEquals(ass, enhanceAssSubtitle(ass))
    }

    // ---- ترحيل المخزّن واستعادته ----

    @Test
    fun `stored bytes are stable when reprocessed`() {
        val ass = (assHeader + "\n" + dialogue("{\\b1}عريض"))
            .toByteArray(Charsets.UTF_8)
        val once = storedExternalSubtitleBytes(
            ExternalSubtitleFormat.ASS, ass
        )
        assertTrue(
            once.contentEquals(
                storedExternalSubtitleBytes(
                    ExternalSubtitleFormat.ASS, once
                )
            )
        )
    }

    @Test
    fun `migration processes pre-round26 stored subtitles once`() {
        val dir = Files.createTempDirectory("aw-subs").toFile()
        try {
            val assFile = File(dir, "sub_v1.ass")
            assFile.writeText(
                assHeader + "\n" + dialogue("{\\b1}عريض{\\b0}"),
                Charsets.UTF_8
            )
            // SRT قديم بترميز Windows-1256 (قبل الجولة 24).
            val srtFile = File(dir, "sub_v2.srt")
            srtFile.writeBytes(
                "1\n00:00:01,000 --> 00:00:03,000\nسلام\n"
                    .toByteArray(charset("windows-1256"))
            )
            // ملف سليم أصلاً وملف غريب الاسم لا يُلمسان.
            val plain = File(dir, "sub_v3.srt")
            val plainBytes = "1\n00:00:01,000 --> 00:00:03,000\nHi\n"
                .toByteArray(Charsets.UTF_8)
            plain.writeBytes(plainBytes)
            val foreign = File(dir, "notes.txt")
            foreign.writeText("{\\b1}ليس ترجمة مخزّنة")

            assertEquals(2, migrateStoredExternalSubtitlesInDir(dir))
            assertTrue(assFile.readText().contains("Style: AWGen1"))
            assertTrue(srtFile.readText().contains("سلام"))
            assertTrue(plain.readBytes().contentEquals(plainBytes))
            assertEquals(
                "{\\b1}ليس ترجمة مخزّنة", foreign.readText()
            )
            // إقلاع ثانٍ: لا شيء يتغير ولا أنماط تتكاثر.
            val afterFirst = assFile.readBytes()
            assertEquals(0, migrateStoredExternalSubtitlesInDir(dir))
            assertTrue(assFile.readBytes().contentEquals(afterFirst))
            assertFalse(
                dir.listFiles()!!.any { it.name.endsWith(".migrate-tmp") }
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    // ---- طابور معروض ومشغّل فارغ ----

    @Test
    fun `empty player under a displayed queue resyncs`() {
        // بعد release وإعادة فتح: طابور ومشغّل فارغ.
        assertTrue(
            shouldResyncQueueToPlayer(
                listOf("a", "b", "c"), emptyList()
            )
        )
        // عنصر وحيد أُضيف لفارغ قبل الإصلاح.
        assertTrue(
            shouldResyncQueueToPlayer(
                listOf("a", "b"), listOf("b")
            )
        )
        assertFalse(
            shouldResyncQueueToPlayer(
                listOf("a", "b"), listOf("a", "b")
            )
        )
        assertFalse(
            shouldResyncQueueToPlayer(listOf("a"), listOf("a"))
        )
        // لا طابور: لا مزامنة ولا مسح لما في المشغّل.
        assertFalse(
            shouldResyncQueueToPlayer(emptyList(), emptyList())
        )
        assertFalse(
            shouldResyncQueueToPlayer(
                emptyList(), listOf("a", "b", "c")
            )
        )
    }

    @Test
    fun `end of track timer reapplies to a recreated player`() {
        assertTrue(
            shouldPauseAtEndOfTrackOnCreate(
                SleepTimerMode.END_OF_TRACK
            )
        )
        assertFalse(
            shouldPauseAtEndOfTrackOnCreate(SleepTimerMode.OFF)
        )
        assertFalse(
            shouldPauseAtEndOfTrackOnCreate(
                SleepTimerMode.DURATION
            )
        )
    }

    @Test
    fun `migration writes nothing while restore gate is closed`() {
        val dir = Files.createTempDirectory("aw-subs-gate").toFile()
        try {
            val assFile = File(dir, "sub_v1.ass")
            val original = assHeader + "\n" + dialogue("{\\b1}عريض")
            assFile.writeText(original, Charsets.UTF_8)
            assertEquals(
                0,
                migrateStoredExternalSubtitlesInDir(dir) { false }
            )
            assertEquals(original, assFile.readText())
        } finally {
            dir.deleteRecursively()
        }
    }
}

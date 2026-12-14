package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 26 (حزمة C) — المشغّل والترجمة:
 * 1) مدى سرعة 0.25x–3.0x بحدّين واحدين لكل نقاط
 *    القصّ والاستعادة، والضغط المطوّل لا يُبطئ من
 *    هو فوق 2x أصلاً.
 * 2) تنسيق ASS الذي يجرّده Media3 يُرفع عند الحفظ
 *    إلى أنماط يقرأها: تجاوزات السطر الكامل وقسم
 *    [V4 Styles] القديم ومحاذاته.
 */
class Round26cPlayerSubtitleTest {

    // ---- مدى السرعة ----

    @Test
    fun `speed options span quarter to triple`() {
        assertEquals(0.25f, PLAYBACK_SPEED_OPTIONS.first())
        assertEquals(3.0f, PLAYBACK_SPEED_OPTIONS.last())
        assertEquals(MIN_PLAYBACK_SPEED, PLAYBACK_SPEED_OPTIONS.first())
        assertEquals(MAX_PLAYBACK_SPEED, PLAYBACK_SPEED_OPTIONS.last())
        assertTrue(1.0f in PLAYBACK_SPEED_OPTIONS)
        assertEquals(
            PLAYBACK_SPEED_OPTIONS.sorted(), PLAYBACK_SPEED_OPTIONS
        )
        assertEquals(
            PLAYBACK_SPEED_OPTIONS.distinct(), PLAYBACK_SPEED_OPTIONS
        )
    }

    @Test
    fun `resolve speed clamps to the wider range only`() {
        assertEquals(0.25f, resolvePlaybackSpeed(0.25f))
        assertEquals(2.5f, resolvePlaybackSpeed(2.5f))
        assertEquals(3.0f, resolvePlaybackSpeed(3.0f))
        assertEquals(3.0f, resolvePlaybackSpeed(9.0f))
        assertEquals(0.25f, resolvePlaybackSpeed(0.1f))
        assertEquals(1.0f, resolvePlaybackSpeed(null))
        assertEquals(1.0f, resolvePlaybackSpeed(Float.NaN))
        assertEquals(1.0f, resolvePlaybackSpeed(Float.POSITIVE_INFINITY))
    }

    @Test
    fun `persisted and restored speeds keep the wider range`() {
        assertEquals(
            2.5f,
            resolvePersistedPlaybackSettings(2.5f, "ALL", false).speed
        )
        assertEquals(
            0.25f,
            resolvePersistedPlaybackSettings(0.25f, "ALL", false).speed
        )
        assertEquals(3.0f, restoreSpeedAfterLongPress(3.0f))
        assertEquals(0.25f, restoreSpeedAfterLongPress(0.25f))
        assertEquals(3.0f, restoreSpeedAfterLongPress(4.0f))
    }

    @Test
    fun `long press never slows down a faster viewer`() {
        assertEquals(2.0f, longPressTempSpeed(1.0f))
        assertEquals(2.0f, longPressTempSpeed(0.25f))
        assertEquals(2.0f, longPressTempSpeed(2.0f))
        assertEquals(2.5f, longPressTempSpeed(2.5f))
        assertEquals(3.0f, longPressTempSpeed(3.0f))
    }

    @Test
    fun `backup restore keeps speeds inside the wider range`() {
        assertEquals(
            2.5f,
            AppBackup.sanitizeSubtitleSetting("playback_speed", 2.5f)
        )
        assertEquals(
            0.25f,
            AppBackup.sanitizeSubtitleSetting("playback_speed", 0.25f)
        )
        assertEquals(
            3.0f,
            AppBackup.sanitizeSubtitleSetting("playback_speed", 9.0f)
        )
    }

    // ---- تنسيق ASS ----

    private val assHeader = """
        [Script Info]
        Title: test
        PlayResX: 1280
        PlayResY: 720

        [V4+ Styles]
        Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding
        Style: Default,Arial,48,&H00FFFFFF,&H000000FF,&H00000000,&H00000000,0,0,0,0,100,100,0,0,1,2,0,2,10,10,10,1
        Style: Sign,Arial,40,&H0000FFFF,&H000000FF,&H00000000,&H00000000,-1,0,0,0,100,100,0,0,1,2,0,8,10,10,10,1

        [Events]
        Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
    """.trimIndent()

    @Test
    fun `whole line overrides become a generated style`() {
        val ass = assHeader + "\n" +
            "Dialogue: 0,0:00:01.00,0:00:03.00,Default,,0,0,0,," +
            "{\\b1\\i1\\c&H0000FF&\\fs60}سطر أحمر عريض\n" +
            "Dialogue: 0,0:00:04.00,0:00:05.00,Default,,0,0,0,,عادي"
        val out = enhanceAssSubtitle(ass)
        // نمط مولّد واحد بصفات التجاوز، والسطر يشير إليه.
        assertTrue(out.contains("Style: AWGen1,Arial,60,&H000000FF"))
        assertTrue(out.contains(",-1,-1,0,0,"))
        assertTrue(out.contains(",AWGen1,,0,0,0,,{\\b1"))
        // السطر العادي بلا مساس.
        assertTrue(out.contains(",Default,,0,0,0,,عادي"))
        assertEquals(1, out.split("AWGen1").size - 2)
    }

    @Test
    fun `identical overrides share one generated style`() {
        val line = "Dialogue: 0,0:00:01.00,0:00:03.00,Default,,0,0,0,," +
            "{\\b1}أول"
        val ass = assHeader + "\n" + line + "\n" +
            line.replace("أول", "ثانٍ")
        val out = enhanceAssSubtitle(ass)
        assertEquals(1, Regex("Style: AWGen").findAll(out).count())
        assertEquals(2, Regex(",AWGen1,").findAll(out).count())
    }

    @Test
    fun `midline style change is left untouched`() {
        val ass = assHeader + "\n" +
            "Dialogue: 0,0:00:01.00,0:00:03.00,Default,,0,0,0,," +
            "{\\c&H0000FF&}أحمر {\\c&HFFFFFF&}أبيض"
        assertEquals(ass, enhanceAssSubtitle(ass))
    }

    @Test
    fun `alignment and position overrides stay for media3`() {
        val ass = assHeader + "\n" +
            "Dialogue: 0,0:00:01.00,0:00:03.00,Default,,0,0,0,," +
            "{\\an8\\pos(640,60)}عنوان علوي"
        assertEquals(ass, enhanceAssSubtitle(ass))
    }

    @Test
    fun `reset tag points the line at the named style`() {
        val ass = assHeader + "\n" +
            "Dialogue: 0,0:00:01.00,0:00:03.00,Default,,0,0,0,," +
            "{\\rSign}لافتة"
        val out = enhanceAssSubtitle(ass)
        assertTrue(out.contains(",Sign,,0,0,0,,{\\rSign}لافتة"))
        assertFalse(out.contains("AWGen"))
    }

    @Test
    fun `alpha override folds into primary colour`() {
        val ass = assHeader + "\n" +
            "Dialogue: 0,0:00:01.00,0:00:03.00,Default,,0,0,0,," +
            "{\\alpha&H80&}نصف شفاف"
        val out = enhanceAssSubtitle(ass)
        assertTrue(out.contains("Style: AWGen1,Arial,48,&H80FFFFFF"))
    }

    @Test
    fun `animated transform is not frozen into a style`() {
        val ass = assHeader + "\n" +
            "Dialogue: 0,0:00:01.00,0:00:03.00,Default,,0,0,0,," +
            "{\\t(0,1000,\\c&H0000FF&)}يتلون"
        assertEquals(ass, enhanceAssSubtitle(ass))
    }

    @Test
    fun `legacy v4 styles section is converted`() {
        val ass = """
            [Script Info]
            Title: old

            [V4 Styles]
            Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, AlphaLevel, Encoding
            Style: Default,Arial,48,&H00FFFFFF,&H000000FF,&H00000000,&H00000000,0,0,0,0,100,100,0,0,1,2,0,6,10,10,10,0,1

            [Events]
            Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
            Dialogue: 0,0:00:01.00,0:00:03.00,Default,,0,0,0,,{\a5}أعلى يسار
        """.trimIndent()
        val out = enhanceAssSubtitle(ass)
        assertTrue(out.contains("[V4+ Styles]"))
        assertFalse(out.contains("[V4 Styles]"))
        // محاذاة النمط 6 (أعلى وسط قديماً) تصير 8،
        // وتجاوز \a5 (أعلى يسار) يصير \an7.
        assertTrue(out.contains(",1,2,0,8,10,10,10,0,1"))
        assertTrue(out.contains("{\\an7}أعلى يسار"))
    }

    @Test
    fun `plain ass without overrides is byte identical`() {
        val ass = assHeader + "\n" +
            "Dialogue: 0,0:00:01.00,0:00:03.00,Default,,0,0,0,," +
            "نص, بفاصلة داخله"
        assertEquals(ass, enhanceAssSubtitle(ass))
    }

    @Test
    fun `dialogue commas in text survive style rewrite`() {
        val ass = assHeader + "\n" +
            "Dialogue: 0,0:00:01.00,0:00:03.00,Default,,0,0,0,," +
            "{\\u1}أول, ثانٍ, ثالث"
        val out = enhanceAssSubtitle(ass)
        assertTrue(out.contains(",AWGen1,,0,0,0,,{\\u1}أول, ثانٍ, ثالث"))
        // تحته خط في النمط المولّد.
        assertTrue(out.contains(",0,0,-1,0,"))
    }
}

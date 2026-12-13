package com.example.media

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * الجولة 21 (حزمة C):
 * 1) ترجمة خارجية بلا امتداد معروف تُقبل بفحص المحتوى
 *    (SRT/VTT/ASS)، وغير الترجمة يُرفض مهما كان اسمه،
 *    والمقبولة تُنسخ لتخزين دائم بصيغتها المفحوصة.
 * 2) باقي P0-9: الغلاف اليدوي في تخزين دائم لا ذاكرة
 *    مؤقتة — يصمد أمام مسح الذاكرة وتطهير النظام،
 *    ويُرحَّل القديم، ويدخل النسخ الاحتياطي مع الترجمة
 *    الخارجية، وروابط بلا ملف تُمسح بصدق عند الاستعادة.
 * 3) صيد أخطاء: سقف سجل النسخ، قيمة إعداد غير منتهية
 *    لا تُسقط التصدير، نوع ترجمة من الامتداد لا المسار.
 */
@RunWith(RobolectricTestRunner::class)
class ContinuousRound21cTest {

    private val app: Context =
        ApplicationProvider.getApplicationContext()

    private val srt = """
        1
        00:00:01,000 --> 00:00:03,500
        مرحبا بالعالم

        2
        00:00:04,000 --> 00:00:06,000
        سطر ثان
    """.trimIndent().toByteArray(Charsets.UTF_8)

    private val vtt = """
        WEBVTT

        00:01.000 --> 00:03.500
        مرحبا
    """.trimIndent().toByteArray(Charsets.UTF_8)

    private val ass = """
        [Script Info]
        Title: ترجمة
        ScriptType: v4.00+

        [Events]
        Format: Layer, Start, End, Style, Text
        Dialogue: 0,0:00:01.00,0:00:03.50,Default,مرحبا
    """.trimIndent().toByteArray(Charsets.UTF_8)

    // --- 1) فحص المحتوى ---

    @Test
    fun `sniff accepts srt vtt ass by content alone`() {
        assertEquals(
            ExternalSubtitleFormat.SRT,
            sniffExternalSubtitleFormat(srt)
        )
        assertEquals(
            ExternalSubtitleFormat.VTT,
            sniffExternalSubtitleFormat(vtt)
        )
        assertEquals(
            ExternalSubtitleFormat.ASS,
            sniffExternalSubtitleFormat(ass)
        )
    }

    @Test
    fun `sniff rejects non subtitle whatever its name`() {
        // صورة JPEG وأرشيف ZIP ونص عادي وملف فارغ.
        assertNull(
            sniffExternalSubtitleFormat(
                byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 1, 2)
            )
        )
        assertNull(
            sniffExternalSubtitleFormat(
                "PK\u0003\u0004rest".toByteArray(Charsets.ISO_8859_1)
            )
        )
        assertNull(
            sniffExternalSubtitleFormat(
                "محاضرة مكتوبة بلا توقيتات".toByteArray(Charsets.UTF_8)
            )
        )
        assertNull(sniffExternalSubtitleFormat(ByteArray(0)))
        // ذكر السهم عابراً بلا توقيت كامل لا يكفي.
        assertNull(
            sniffExternalSubtitleFormat(
                "من هنا --> إلى هناك".toByteArray(Charsets.UTF_8)
            )
        )
    }

    @Test
    fun `sniff handles bom utf16 and windows1256 encodings`() {
        val utf8Bom = byteArrayOf(
            0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()
        ) + srt
        assertEquals(
            ExternalSubtitleFormat.SRT,
            sniffExternalSubtitleFormat(utf8Bom)
        )
        val utf16 = String(srt, Charsets.UTF_8)
            .toByteArray(Charsets.UTF_16LE)
        assertEquals(
            ExternalSubtitleFormat.SRT,
            sniffExternalSubtitleFormat(utf16)
        )
        val utf16Bom = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + utf16
        assertEquals(
            ExternalSubtitleFormat.SRT,
            sniffExternalSubtitleFormat(utf16Bom)
        )
        // عربي Windows-1256: أنماط التوقيت ASCII سليمة.
        val cp1256 = "1\r\n00:00:01,000 --> 00:00:02,000\r\n"
            .toByteArray(Charsets.ISO_8859_1) +
            byteArrayOf(0xC7.toByte(), 0xE1.toByte(), 0xD3.toByte())
        assertEquals(
            ExternalSubtitleFormat.SRT,
            sniffExternalSubtitleFormat(cp1256)
        )
    }

    @Test
    fun `vtt content wins over srt name and dot timing is srt`() {
        // المحتوى يغلب الاسم: ملف مسمى .srt ومحتواه VTT.
        assertEquals(
            ExternalSubtitleFormat.VTT,
            sniffExternalSubtitleFormat(vtt)
        )
        val dotSrt = "1\n0:00:01.000 --> 0:00:02.000\nنص"
            .toByteArray(Charsets.UTF_8)
        assertEquals(
            ExternalSubtitleFormat.SRT,
            sniffExternalSubtitleFormat(dotSrt)
        )
    }

    @Test
    fun `format from name uses extension not path contains`() {
        assertEquals(
            ExternalSubtitleFormat.SRT,
            externalSubtitleFormatOfName("file:///x.vtt/lecture.srt")
        )
        assertEquals(
            ExternalSubtitleFormat.ASS,
            externalSubtitleFormatOfName("lecture.ASS")
        )
        assertEquals(
            ExternalSubtitleFormat.ASS,
            externalSubtitleFormatOfName("lecture.ssa")
        )
        assertNull(externalSubtitleFormatOfName("lecture"))
        assertNull(externalSubtitleFormatOfName("lecture.txt"))
        assertNull(externalSubtitleFormatOfName(null))
    }

    @Test
    fun `accepted subtitle copies to durable storage with sniffed extension`() {
        val uri = writeExternalSubtitle(
            app, "video/1", ExternalSubtitleFormat.VTT, vtt
        )
        assertNotNull(uri)
        assertTrue(uri!!.endsWith("sub_video_1.vtt"))
        assertTrue(File(uri.removePrefix("file://")).isFile)
        // إعادة إرفاق بصيغة أخرى تحذف النسخة القديمة.
        val uri2 = writeExternalSubtitle(
            app, "video/1", ExternalSubtitleFormat.SRT, srt
        )
        assertTrue(uri2!!.endsWith("sub_video_1.srt"))
        assertFalse(File(uri.removePrefix("file://")).exists())
        // فارغ/عملاق يُرفض بلا كتابة.
        assertNull(
            writeExternalSubtitle(
                app, "v2", ExternalSubtitleFormat.SRT, ByteArray(0)
            )
        )
    }

    // --- 2) الغلاف اليدوي الدائم ---

    private fun jpeg(tag: Byte) = byteArrayOf(
        0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), tag
    )

    @Test
    fun `manual artwork migrates from cache to durable storage`() {
        val legacy = File(artworkDir(app), "manual_legacy1.jpg")
        legacy.writeBytes(jpeg(7))
        val copied = migrateLegacyManualArtwork(app)
        assertTrue(copied >= 1)
        val durable = File(manualArtworkDir(app), "manual_legacy1.jpg")
        assertTrue(durable.isFile)
        assertTrue(jpeg(7).contentEquals(durable.readBytes()))
        // ترحيل ثانٍ لا يدهس الموجود.
        durable.writeBytes(jpeg(9))
        migrateLegacyManualArtwork(app)
        assertTrue(jpeg(9).contentEquals(durable.readBytes()))
    }

    @Test
    fun `clearing artwork cache keeps manual covers`() {
        File(artworkDir(app), "art_auto1.jpg").writeBytes(jpeg(1))
        File(artworkDir(app), "vthumb_auto1.jpg").writeBytes(jpeg(2))
        File(artworkDir(app), "manual_keep1.jpg").writeBytes(jpeg(3))
        val deleted = clearArtworkCacheFiles(app)
        assertTrue(deleted >= 2)
        assertFalse(File(artworkDir(app), "art_auto1.jpg").exists())
        assertFalse(File(artworkDir(app), "vthumb_auto1.jpg").exists())
        // اليدوي باقٍ — ورُحّل للدائم قبل المسح.
        assertTrue(
            File(manualArtworkDir(app), "manual_keep1.jpg").isFile
        )
    }

    @Test
    fun `clear updates spare manual artwork links`() {
        fun item(id: String, uri: String) = MediaItemData(
            id = id, title = id, artistOrDesc = "",
            mediaUri = "file:///m/$id.mp3", artworkUri = uri
        )
        val updates = clearArtworkUpdates(
            listOf(
                item("a", "file:///cache/artwork/art_a.jpg"),
                item(
                    "b",
                    "file:///files/manual_artwork/manual_b.jpg"
                )
            )
        )
        assertEquals(mapOf("a" to ""), updates)
    }

    @Test
    fun `dangling reconcile rewrites legacy manual link to durable`() {
        val durable = File(manualArtworkDir(app), "manual_mig1.jpg")
        durable.writeBytes(jpeg(5))
        val item = MediaItemData(
            id = "mig1", title = "t", artistOrDesc = "",
            mediaUri = "file:///m.mp3",
            artworkUri = "file:///old/cache/artwork/manual_mig1.jpg"
        )
        val updates = danglingArtworkUpdates(
            listOf(item), manualArtworkDir(app).absolutePath
        )
        assertEquals(
            "file://${durable.absolutePath}",
            updates["mig1"]
        )
        // يدوي بلا ملف في أي مكان يُمسح رابطه كالسابق.
        val gone = item.copy(
            id = "gone1",
            artworkUri = "file:///old/cache/artwork/manual_gone1.jpg"
        )
        assertEquals(
            "",
            danglingArtworkUpdates(
                listOf(gone), manualArtworkDir(app).absolutePath
            )["gone1"]
        )
    }

    @Test
    fun `manual artwork exists check migrates and returns durable uri`() {
        File(artworkDir(app), "manual_lazy1.jpg").writeBytes(jpeg(4))
        val uri = artworkFileUriIfExists(
            app, ArtworkKind.MANUAL, "lazy1"
        )
        assertNotNull(uri)
        assertTrue(uri!!.contains("manual_artwork"))
        // الحذف يزيل الدائم والقديم معاً فلا يعود بالترحيل.
        deleteArtworkFile(app, ArtworkKind.MANUAL, "lazy1")
        assertNull(
            artworkFileUriIfExists(app, ArtworkKind.MANUAL, "lazy1")
        )
    }

    // --- النسخ الاحتياطي ---

    @Test
    fun `backup round trips external subtitles and manual artwork`() {
        val json = AppBackup.buildJson(
            audios = emptyList(),
            videos = listOf(
                MediaItemData(
                    id = "v1", title = "t", artistOrDesc = "",
                    mediaUri = "file:///v.mp4",
                    artworkUri =
                        "file:///old/files/manual_artwork/manual_v1.jpg",
                    mediaType = MediaType.VIDEO,
                    subtitleUri =
                        "file:///old/files/subtitles/sub_v1.srt"
                )
            ),
            downloaded = emptyList(),
            playlists = emptyList(),
            history = emptyList(),
            settings = emptyMap(),
            manualArtwork = mapOf("manual_v1.jpg" to jpeg(6)),
            appVersion = "1.0.53",
            exportedAtMs = 1L,
            externalSubtitles = mapOf("sub_v1.srt" to srt)
        )
        val parsed = AppBackup.parse(json)
        assertNotNull(parsed)
        assertTrue(srt.contentEquals(parsed!!.externalSubtitles["sub_v1.srt"]))
        assertTrue(
            jpeg(6).contentEquals(parsed.manualArtwork["manual_v1.jpg"])
        )
    }

    @Test
    fun `backup rejects subtitle whose content contradicts extension`() {
        val json = AppBackup.buildJson(
            audios = emptyList(), videos = emptyList(),
            downloaded = emptyList(), playlists = emptyList(),
            history = emptyList(), settings = emptyMap(),
            manualArtwork = emptyMap(),
            appVersion = "1.0.53", exportedAtMs = 1L,
            externalSubtitles = mapOf(
                "sub_bad.srt" to vtt,
                "sub_ok.vtt" to vtt
            )
        ).replace("sub_ok.vtt", "../evil.srt")
        val parsed = AppBackup.parse(json)
        assertNotNull(parsed)
        assertTrue(parsed!!.externalSubtitles.isEmpty())
        assertTrue(parsed.skippedEntries >= 2)
    }

    @Test
    fun `restore rewrite drops manual and subtitle links without files`() {
        val item = MediaItemData(
            id = "v9", title = "t", artistOrDesc = "",
            mediaUri = "file:///v.mp4",
            artworkUri = "file:///old/manual_artwork/manual_v9.jpg",
            mediaType = MediaType.VIDEO,
            subtitleUri = "file:///old/subtitles/sub_v9.srt"
        )
        val dropped = AppBackup.rewriteItemForRestore(
            item = item,
            artworkCacheDirPath = "/new/cache/artwork",
            manualArtworkDirPath = "/new/files/manual_artwork",
            subtitleDirPath = "/new/files/subtitles",
            availableManualArtwork = emptySet(),
            availableSubtitles = emptySet()
        )
        assertEquals("", dropped.item.artworkUri)
        assertNull(dropped.item.subtitleUri)
        assertTrue(dropped.droppedManualArtwork)
        assertTrue(dropped.droppedSubtitle)

        val kept = AppBackup.rewriteItemForRestore(
            item = item,
            artworkCacheDirPath = "/new/cache/artwork",
            manualArtworkDirPath = "/new/files/manual_artwork",
            subtitleDirPath = "/new/files/subtitles",
            availableManualArtwork = setOf("manual_v9.jpg"),
            availableSubtitles = setOf("sub_v9.srt")
        )
        assertEquals(
            "file:///new/files/manual_artwork/manual_v9.jpg",
            kept.item.artworkUri
        )
        assertEquals(
            "file:///new/files/subtitles/sub_v9.srt",
            kept.item.subtitleUri
        )
        assertFalse(kept.droppedManualArtwork)
        assertFalse(kept.droppedSubtitle)
    }

    @Test
    fun `manual artwork and subtitles write to durable dirs and collect back`() {
        val writtenArt = AppBackup.writeManualArtwork(
            app, mapOf("manual_bk1.jpg" to jpeg(8))
        )
        assertEquals(1, writtenArt)
        assertTrue(
            File(manualArtworkDir(app), "manual_bk1.jpg").isFile
        )
        assertTrue(
            jpeg(8).contentEquals(
                AppBackup.collectManualArtwork(app)["manual_bk1.jpg"]
            )
        )
        val writtenSub = AppBackup.writeExternalSubtitles(
            app,
            mapOf("sub_bk1.srt" to srt, "../evil.srt" to srt)
        )
        assertEquals(setOf("sub_bk1.srt"), writtenSub)
        assertTrue(
            srt.contentEquals(
                AppBackup.collectExternalSubtitles(app)["sub_bk1.srt"]
            )
        )
    }

    // --- 3) صيد أخطاء النسخ ---

    @Test
    fun `non finite float setting does not sink backup export`() {
        val json = AppBackup.buildJson(
            audios = emptyList(), videos = emptyList(),
            downloaded = emptyList(), playlists = emptyList(),
            history = emptyList(),
            settings = mapOf(
                "vibe_player_eq" to mapOf(
                    "eq_gain" to Float.NaN,
                    "eq_enabled" to true
                )
            ),
            manualArtwork = emptyMap(),
            appVersion = "1.0.53", exportedAtMs = 1L
        )
        val parsed = AppBackup.parse(json)
        assertNotNull(parsed)
        assertEquals(
            true,
            parsed!!.settings["vibe_player_eq"]!!["eq_enabled"]
        )
        assertFalse(
            parsed.settings["vibe_player_eq"]!!.containsKey("eq_gain")
        )
    }

    @Test
    fun `oversized history rejects whole backup`() {
        val history = (1..20_001).map { i ->
            PlaybackHistoryEntry(
                item = MediaItemData(
                    id = "h$i", title = "t", artistOrDesc = "",
                    mediaUri = "file:///m$i.mp3", artworkUri = ""
                ),
                lastPositionMs = 0L, durationMs = 0L, playedAt = 0L
            )
        }
        val json = AppBackup.buildJson(
            audios = emptyList(), videos = emptyList(),
            downloaded = emptyList(), playlists = emptyList(),
            history = history, settings = emptyMap(),
            manualArtwork = emptyMap(),
            appVersion = "1.0.53", exportedAtMs = 1L
        )
        assertNull(AppBackup.parse(json))
    }
}

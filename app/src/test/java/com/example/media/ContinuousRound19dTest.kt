package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 19 (حزمة D) — صيد أخطاء مكتبة (تدقيق 13/14/15/19).
 *
 * أغلب البنود أُصلحت في جولات سابقة (ألبومات من المكتبة
 * كلها، فئة مختفية تعود «الكل»، مصالحة مسح تزيل المفقود،
 * إعلان حدّ 10,000، هبوط ثقة المقطع الواحد)؛ هنا بقاياها
 * المثبتة في الكود الحالي:
 *
 * - المصالحة كانت تزيل عنصراً غاب ملفه ولو كان في قائمة
 *   تشغيل/المفضلة/التحميلات — الآن محمي ويُعلَن في النتيجة.
 * - تأكيد القناة في مجلد الشخص كان يكتفي بمقطعين بالاسم
 *   نفسه ولو من قناتين مختلفتين لا تحملانه؛ والسطر الوصفي
 *   كان يقول «بالاسم والقناة» بلا تأكيد أصلاً.
 */
class ContinuousRound19dTest {

    private fun item(
        id: String,
        title: String = "t$id",
        artist: String = "",
        channel: String = "",
        mediaType: MediaType = MediaType.AUDIO
    ) = MediaItemData(
        id = id, title = title, artistOrDesc = "",
        mediaUri = "content://media/external/audio/media/$id",
        artworkUri = "", mediaType = mediaType,
        artist = artist, sourceChannel = channel
    )

    // ---- مصالحة المسح: حماية القوائم/التحميلات ----

    @Test
    fun `protected missing item stays in library and is counted`() {
        val inPlaylist = item("mediastore_audio_1")
            .copy(isFavorite = true, addedAtMs = 42L)
        val unprotected = item("mediastore_audio_2")
        val present = item("mediastore_audio_3")
        val result = reconcileScannedLibrary(
            existing = listOf(inPlaylist, unprotected, present),
            scanned = listOf(item("mediastore_audio_3")),
            authoritative = true,
            protectedIds = setOf("mediastore_audio_1")
        )
        assertEquals(
            listOf("mediastore_audio_1", "mediastore_audio_3"),
            result.items.map { it.id }
        )
        assertEquals(1, result.removedMissing)
        assertEquals(1, result.protectedMissing)
        // المحمي يبقى كما هو: مفضلته ووقت إضافته لا يُمسّان.
        val kept = result.items.first()
        assertTrue(kept.isFavorite)
        assertEquals(42L, kept.addedAtMs)
    }

    @Test
    fun `protection does not block tag update of present item`() {
        val old = item("mediastore_audio_1", title = "قديم")
        val fresh = item("mediastore_audio_1", title = "جديد")
        val result = reconcileScannedLibrary(
            existing = listOf(old),
            scanned = listOf(fresh),
            authoritative = true,
            protectedIds = setOf("mediastore_audio_1")
        )
        assertEquals("جديد", result.items.single().title)
        assertEquals(0, result.protectedMissing)
        assertEquals(0, result.removedMissing)
    }

    @Test
    fun `without authority protected missing is not counted`() {
        // بلا موثوقية لا حذف أصلاً، فلا «محمي» يُعلَن —
        // الغياب قد يكون إذناً جزئياً لا حذف ملف.
        val result = reconcileScannedLibrary(
            existing = listOf(item("mediastore_audio_1")),
            scanned = emptyList(),
            authoritative = false,
            protectedIds = setOf("mediastore_audio_1")
        )
        assertEquals(1, result.items.size)
        assertEquals(0, result.protectedMissing)
    }

    @Test
    fun `scan result text announces protected missing`() {
        val text = mediaStoreScanResultText(
            MediaStoreScanState.Done(
                addedAudios = 0, addedVideos = 0,
                scannedTotal = 5, alreadyPresent = 5,
                rawScannedTotal = 5,
                removedMissing = 1, protectedMissing = 2
            )
        )
        assertTrue(text.contains("حُذف 1"))
        assertTrue(text.contains("بقي 2"))
        assertTrue(text.contains("قائمة أو المفضلة أو التحميلات"))
    }

    @Test
    fun `scan result text silent about protection when none`() {
        val text = mediaStoreScanResultText(
            MediaStoreScanState.Done(
                addedAudios = 1, addedVideos = 0,
                scannedTotal = 5, alreadyPresent = 4,
                rawScannedTotal = 5
            )
        )
        assertFalse(text.contains("بقي"))
    }

    // ---- ثقة مجلد الشخص ----

    private fun lecture(id: String, title: String, channel: String) =
        MediaItemData(
            id = id, title = title, artistOrDesc = "",
            mediaUri = "content://media/external/downloads/$id",
            artworkUri = "", mediaType = MediaType.VIDEO,
            sourceChannel = channel
        )

    @Test
    fun `two tracks from different unrelated channels do not corroborate`() {
        // الاسم من اسم الملف، وقناتان مختلفتان لا تحملانه:
        // لا تأكيد قناة، فلا ثقة عالية ولا «بالاسم والقناة».
        val result = groupPersonFolders(
            listOf(
                lecture(
                    "1", "محاضرة الصبر - الشيخ سمير مصطفى.mp4",
                    "قناة دروس عامة"
                ),
                lecture(
                    "2", "محاضرة الشكر - الشيخ سمير مصطفى.mp4",
                    "منصة محاضرات أخرى"
                )
            )
        )
        val group = result.groups.single()
        assertEquals(2, group.tracks.size)
        assertFalse(group.channelCorroborates)
        assertEquals(PersonFolderConfidence.MEDIUM, group.confidence)
        assertEquals("بالاسم — القناة لا تؤكده", group.signalLabel)
    }

    @Test
    fun `single track unrelated channel label does not claim channel`() {
        val result = groupPersonFolders(
            listOf(
                lecture(
                    "1", "محاضرة الصبر - الشيخ سمير مصطفى.mp4",
                    "قناة دروس عامة"
                )
            )
        )
        val group = result.groups.single()
        assertFalse(group.channelCorroborates)
        assertEquals(PersonFolderConfidence.MEDIUM, group.confidence)
        assertEquals("بالاسم — القناة لا تؤكده", group.signalLabel)
    }

    @Test
    fun `same channel repeated across tracks still corroborates`() {
        val result = groupPersonFolders(
            listOf(
                lecture(
                    "1", "محاضرة الصبر - الشيخ سمير مصطفى.mp4",
                    "قناة دروس عامة"
                ),
                lecture(
                    "2", "محاضرة الشكر - الشيخ سمير مصطفى.mp4",
                    "قناة دروس عامة"
                )
            )
        )
        val group = result.groups.single()
        assertTrue(group.channelCorroborates)
        assertEquals(PersonFolderConfidence.HIGH, group.confidence)
        assertEquals("بالاسم والقناة", group.signalLabel)
    }

    @Test
    fun `channel carrying the name still corroborates single track`() {
        val result = groupPersonFolders(
            listOf(
                item(
                    "1", artist = "سمير مصطفى",
                    channel = "قناة الشيخ سمير مصطفى الرسمية"
                )
            )
        )
        val group = result.groups.single()
        assertTrue(group.channelCorroborates)
        assertEquals(PersonFolderConfidence.HIGH, group.confidence)
        assertEquals("بالاسم والقناة", group.signalLabel)
    }
}

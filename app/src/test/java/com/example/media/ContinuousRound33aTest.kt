package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 33 (حزمة A) — فرز/بصمة صوت/خلفية فوق
 * v1.0.65: غلاف منصة عام ببصمات متقاربة لا متطابقة
 * لا يجرّ مجهولاً إلى شخص، وتكرار قناة على مقاطع
 * مجهولة لا يؤكد اسماً لم تحمله، ونافذة بحث كلام
 * مزاحة فوق نافذة عُيّنت لا تُحسب عيّنة ثانية
 * مستقلة، وبصمات أغلفة عامة/متعذرة لا تُعاد
 * حساباً عند كل فتح لقسم مجلد الشخص.
 */
class ContinuousRound33aTest {

    private fun item(
        id: String,
        title: String = "محاضرة $id",
        artist: String = "",
        channel: String = "",
        artworkUri: String = "",
        mediaType: MediaType = MediaType.AUDIO
    ) = MediaItemData(
        id = id,
        title = title,
        artistOrDesc = artist,
        artist = artist,
        mediaUri = "content://media/$id",
        artworkUri = artworkUri,
        durationMs = 600_000,
        mediaType = mediaType,
        sourceChannel = channel
    )

    private fun groupOf(
        result: PersonFolderResult,
        id: String
    ): PersonFolderGroup = result.groups.single { group ->
        group.tracks.any { it.id == id }
    }

    // ---- غلاف عام ببصمات متقاربة لا متطابقة ----

    @Test
    fun `near identical platform cover across four people is generic`() {
        // شعار منصة أُعيد ضغطه لكل مقطع: بصمات الغرباء
        // الأربعة متقاربة (مسافة بتّين) لا متطابقة،
        // فعدّ التطابق الحرفي وحده لا يراها عامة وكان
        // المجهول بنفس الشعار ينضم صامتاً لأول شخص.
        val base = 0x5555555555555555L
        val names = listOf(
            "سمير مصطفى", "صالح الفوزان",
            "مشاري العفاسي", "عبد الرحمن السديس"
        )
        val named = names.mapIndexed { index, name ->
            item(id = "n$index", artist = name)
        }
        val unnamed = item(id = "u", title = "مقطع بلا اسم")
        val items = named + unnamed
        val hashes = named.mapIndexed { index, track ->
            personTrackKey(track) to (base xor (1L shl index))
        }.toMap() + (personTrackKey(unnamed) to base)
        val result = groupPersonFolders(items, coverHashes = hashes)
        assertEquals("", groupOf(result, "u").name)
        assertEquals(5, result.groups.size)
        // ولا سؤال دمج من شعار منصة وحده.
        assertTrue(result.suggestions.isEmpty())
    }

    @Test
    fun `near cover shared by three people still joins unknown`() {
        // حدّ الأربعة كما كان: ثلاثة مسمّين بغلاف
        // متقارب لا يجعلونه عاماً، والمجهول بنفس
        // الغلاف ينضم لأحدهم كما قبل الجولة.
        val base = 0x5555555555555555L
        val names = listOf(
            "سمير مصطفى", "صالح الفوزان", "مشاري العفاسي"
        )
        val named = names.mapIndexed { index, name ->
            item(id = "n$index", artist = name)
        }
        val unnamed = item(id = "u", title = "مقطع بلا اسم")
        val items = named + unnamed
        val hashes = named.mapIndexed { index, track ->
            personTrackKey(track) to (base xor (1L shl index))
        }.toMap() + (personTrackKey(unnamed) to base)
        val result = groupPersonFolders(items, coverHashes = hashes)
        assertTrue(groupOf(result, "u").name.isNotBlank())
        assertEquals(3, result.groups.size)
    }

    // ---- تأكيد القناة يحتاج الاسم معها ----

    @Test
    fun `channel repeated only on unnamed tracks does not corroborate`() {
        // مقطع واحد باسمه وقناته، ومجهول من القناة
        // نفسها انضم بها: تكرار القناة على المجهول
        // لا يؤكد أن القناة قناة صاحب الاسم — كان
        // يُحسب تأكيداً فيرتفع لثقة عالية و«بالاسم
        // والقناة» بلا مقطع ثانٍ يحمل الاسم والقناة معاً.
        val result = groupPersonFolders(
            listOf(
                item(
                    id = "1",
                    title = "محاضرة الصبر - الشيخ سمير مصطفى.mp4",
                    channel = "قناة دروس عامة",
                    mediaType = MediaType.VIDEO
                ),
                item(
                    id = "2",
                    title = "محاضرة أخرى.mp4",
                    channel = "قناة دروس عامة",
                    mediaType = MediaType.VIDEO
                )
            )
        )
        val group = result.groups.single()
        assertEquals(2, group.tracks.size)
        assertFalse(group.channelCorroborates)
        assertEquals(
            PersonFolderConfidence.MEDIUM, group.confidence
        )
        assertEquals("بالاسم — القناة لا تؤكده", group.signalLabel)
    }

    @Test
    fun `channel repeated on named tracks still corroborates`() {
        // مقطعان يحمل كلٌّ منهما الاسم والقناة معاً:
        // التأكيد كما كان حرفياً.
        val result = groupPersonFolders(
            listOf(
                item(
                    id = "1",
                    title = "محاضرة الصبر - الشيخ سمير مصطفى.mp4",
                    channel = "قناة دروس عامة",
                    mediaType = MediaType.VIDEO
                ),
                item(
                    id = "2",
                    title = "محاضرة الشكر - الشيخ سمير مصطفى.mp4",
                    channel = "قناة دروس عامة",
                    mediaType = MediaType.VIDEO
                )
            )
        )
        val group = result.groups.single()
        assertTrue(group.channelCorroborates)
        assertEquals(
            PersonFolderConfidence.HIGH, group.confidence
        )
        assertEquals("بالاسم والقناة", group.signalLabel)
    }

    @Test
    fun `cover joined unnamed channel does not corroborate name`() {
        // مجهولان من قناة واحدة انضما بالصورة إلى
        // مسمّى بلا قناة: القناة المتكررة على
        // المجهولين لا تصير شريكة الاسم في البطاقة.
        val hash = 0x5555555555555555L
        val named = item(id = "n", artist = "سمير مصطفى")
        val first = item(
            id = "u1", title = "مقطع أول", channel = "قناة دروس عامة"
        )
        val second = item(
            id = "u2", title = "مقطع ثانٍ", channel = "قناة دروس عامة"
        )
        val items = listOf(named, first, second)
        val hashes = items.associate { personTrackKey(it) to hash }
        val result = groupPersonFolders(items, coverHashes = hashes)
        val group = result.groups.single()
        assertEquals(3, group.tracks.size)
        assertFalse(group.channelCorroborates)
        assertEquals(
            "بالاسم والصورة — القناة لا تؤكده", group.signalLabel
        )
    }
}

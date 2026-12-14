package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * «مجلد الشخص» (بأمر علي 2026-12-12): تجميع صوت وفيديو
 * بالاسم والقناة والصورة، ثقة ومصدر صادقان، اقتراح دمج
 * عند الشك لا دمج صامت — وتشخيص لماذا لم يعمل الموحّد
 * السابق على بيانات واقعية الصيغ من كل منصة.
 */
class PersonFolderTest {

    private fun item(
        id: String,
        title: String = "مقطع $id",
        artist: String = "",
        mediaUri: String = "content://media/external/audio/media/$id",
        mediaType: MediaType = MediaType.AUDIO,
        channel: String = "",
        folderPath: String = ""
    ) = MediaItemData(
        id = id, title = title, artistOrDesc = "",
        mediaUri = mediaUri, artworkUri = "",
        mediaType = mediaType, artist = artist,
        sourceChannel = channel, folderPath = folderPath
    )

    private fun groupOf(result: PersonFolderResult, trackId: String) =
        result.groups.first { group -> group.tracks.any { it.id == trackId } }

    // ---- التشخيص: لماذا لم يعمل الموحّد السابق ----


    @Test
    fun `diagnosis platform file names carry no person and stay unknown honestly`() {
        val items = listOf(
            // واتساب
            item(id = "1", title = "AUD-20261211-WA0001",
                folderPath = "WhatsApp/Media/WhatsApp Audio/"),
            item(id = "2", title = "VID-20261211-WA0002",
                mediaType = MediaType.VIDEO,
                folderPath = "WhatsApp/Media/WhatsApp Video/"),
            // تلغرام
            item(id = "3", title = "video_2026-12-11_10-30-00",
                mediaType = MediaType.VIDEO, folderPath = "Telegram/Telegram Video/"),
            item(id = "4", title = "audio_2026-12-11_11-00-00",
                folderPath = "Telegram/Telegram Audio/"),
            // فيسبوك/إنستغرام/تيك توك بأسماء رقمية
            item(id = "5", title = "1234567890123456",
                mediaType = MediaType.VIDEO, folderPath = "Download/"),
            item(id = "6", title = "123456789_987654321_111222333_n",
                mediaType = MediaType.VIDEO, folderPath = "Download/Instagram/"),
            item(id = "7", title = "v0f025gc0000d1234567c77u12345678",
                mediaType = MediaType.VIDEO, folderPath = "Download/"),
            // مجلد تنزيلات التطبيق نفسه كان «شخصاً» وهمياً
            item(id = "8", title = "محاضرة الصبر",
                mediaType = MediaType.VIDEO, folderPath = "Download/MediaPlayer/")
        )
        val result = groupPersonFolders(items)
        // لا شخص مخترع من اسم منصة أو مجلد عام: الكل
        // «غير معروف». الجولة 19 (عيب علي): «غير معروف»
        // الصوت و«غير معروف» الفيديو مجموعتان منفصلتان
        // لا مجموعة مختلطة واحدة كما قبل.
        assertEquals(2, result.groups.size)
        assertEquals(8, result.groups.sumOf { it.tracks.size })
        for (group in result.groups) {
            assertEquals("", group.name)
            assertEquals(
                PersonFolderConfidence.UNKNOWN,
                group.confidence
            )
            assertEquals(
                setOf(group.mediaType),
                group.tracks.map { it.mediaType }.toSet()
            )
        }
        assertEquals(
            setOf(MediaType.AUDIO, MediaType.VIDEO),
            result.groups.map { it.mediaType }.toSet()
        )
    }

    @Test
    fun `diagnosis folder signal survives mediastore scan and ancestor folders`() {
        val items = listOf(
            // مسح MediaStore: لا مسار ملف، والمجلد من RELATIVE_PATH.
            item(id = "1", title = "درس الصبر",
                folderPath = "Download/الشيخ سمير مصطفى/"),
            // مجلد فرعي عام تحت مجلد الشخص.
            item(id = "2", title = "درس التوحيد",
                folderPath = "Music/سمير مصطفى/محاضرات/"),
            // مجلد بمحتوى وعلامة.
            item(id = "3", title = "درس آخر",
                folderPath = "محاضرات الشيخ سمير مصطفى/")
        )
        val result = groupPersonFolders(items)
        assertEquals(1, result.groups.size)
        assertEquals(3, result.groups.single().tracks.size)
    }

    @Test
    fun `diagnosis name forms the old normalization missed now unify`() {
        assertEquals(
            normalizePersonName("سمير مصطفى"),
            normalizePersonName("سمير مصطفى الشيخ")
        )
        assertEquals(
            normalizePersonName("مشاري العفاسي"),
            normalizePersonName("مشاري عفاسي")
        )
        assertEquals(
            normalizePersonName("سمير مصطفى"),
            normalizePersonName("قناة الشيخ سمير مصطفى الرسمية")
        )
        assertEquals(
            normalizePersonName("سمير مصطفى"),
            normalizePersonName("سمير مصطفى محاضرات")
        )
        // إلياس لا يُجرَّد، ومحمد الشيخ (كلمتان) لا يُحذف لقبه.
        assertFalse(
            normalizePersonName("إلياس خوري") == normalizePersonName("ياس خوري")
        )
        assertFalse(
            normalizePersonName("محمد الشيخ") == normalizePersonName("محمد")
        )
    }

    @Test
    fun `diagnosis filename separators and hashtag attribute the person`() {
        assertEquals(
            "سمير مصطفى",
            resolveArtistName(
                item(id = "1", title = "سمير مصطفى _ محاضرة الصبر.mp3")
            ).first
        )
        assertEquals(
            "سمير مصطفى",
            resolveArtistName(
                item(id = "2", title = "محاضرة الصبر #سمير_مصطفى")
            ).first
        )
        // هاشتاغ موضوع لا شخص.
        assertEquals(
            "",
            resolveArtistName(
                item(id = "3", title = "محاضرة الصبر #محاضرات_دينية")
            ).first
        )
    }

    // ---- إشارة الاسم موسّعة ----

    @Test
    fun `known person name inside untagged title joins that person`() {
        val items = listOf(
            item(id = "1", artist = "سمير مصطفى",
                mediaType = MediaType.VIDEO),
            // بلا علامة ولا فاصل — الاسم داخل العنوان فقط.
            item(id = "2", title = "محاضرة الصبر سمير مصطفى كاملة",
                mediaType = MediaType.VIDEO),
            item(id = "3", title = "محاضرة الصبر",
                mediaType = MediaType.VIDEO),
            // صوت الشخص نفسه: مجلد صوت منفصل لا يندمج
            // بمجلد الفيديو (الجولة 19، عيب علي).
            item(id = "4", artist = "سمير مصطفى")
        )
        val result = groupPersonFolders(items)
        assertEquals(groupOf(result, "1"), groupOf(result, "2"))
        assertFalse(groupOf(result, "1") === groupOf(result, "3"))
        assertEquals("", groupOf(result, "3").name)
        assertFalse(groupOf(result, "1") === groupOf(result, "4"))
        assertEquals("سمير مصطفى", groupOf(result, "4").name)
        assertEquals(MediaType.VIDEO, groupOf(result, "1").mediaType)
        assertEquals(MediaType.AUDIO, groupOf(result, "4").mediaType)
    }

    // ---- إشارة القناة ----

    @Test
    fun `channel gathers unnamed downloads and links to matching person`() {
        val items = listOf(
            item(id = "1", artist = "سمير مصطفى",
                channel = "قناة الشيخ سمير مصطفى الرسمية"),
            item(id = "2", title = "123456789", mediaType = MediaType.VIDEO,
                channel = "قناة الشيخ سمير مصطفى الرسمية"),
            item(id = "3", title = "987654321", mediaType = MediaType.VIDEO,
                channel = "قناة الشيخ سمير مصطفى الرسمية")
        )
        val result = groupPersonFolders(items)
        // الجولة 19 (عيب علي): القناة نفسها لا تدمج
        // الصوت والفيديو في مجلد واحد — مجلد صوت باسم
        // الشخص ومجلد فيديو بقناته، منفصلان.
        assertEquals(2, result.groups.size)
        val audioGroup = groupOf(result, "1")
        assertEquals(MediaType.AUDIO, audioGroup.mediaType)
        assertEquals(1, audioGroup.tracks.size)
        assertTrue(PersonSignal.NAME in audioGroup.signals)
        assertTrue(PersonSignal.CHANNEL in audioGroup.signals)
        assertEquals(PersonFolderConfidence.HIGH, audioGroup.confidence)
        assertEquals("بالاسم والقناة", audioGroup.signalLabel)
        val videoGroup = groupOf(result, "2")
        assertEquals(videoGroup, groupOf(result, "3"))
        assertEquals(MediaType.VIDEO, videoGroup.mediaType)
        assertEquals(2, videoGroup.tracks.size)
        assertTrue(PersonSignal.CHANNEL in videoGroup.signals)
        assertEquals("بالقناة", videoGroup.signalLabel)
    }

    @Test
    fun `channel alone forms its own folder named by the channel`() {
        val items = listOf(
            item(id = "1", title = "VID-1", mediaType = MediaType.VIDEO,
                channel = "دروس التوحيد"),
            item(id = "2", title = "VID-2", mediaType = MediaType.VIDEO,
                channel = "قناة دروس التوحيد")
        )
        val result = groupPersonFolders(items)
        assertEquals(1, result.groups.size)
        val group = result.groups.single()
        assertEquals(2, group.tracks.size)
        assertEquals(PersonFolderConfidence.MEDIUM, group.confidence)
        assertEquals("بالقناة", group.signalLabel)
    }

    @Test
    fun `one channel posting several people does not merge them`() {
        val items = listOf(
            item(id = "1", artist = "سمير مصطفى", channel = "قناة الدروس"),
            item(id = "2", artist = "صالح الفوزان", channel = "قناة الدروس")
        )
        val result = groupPersonFolders(items)
        assertEquals(2, result.groups.size)
        // الجولة 29 (حزمة D): قناة واحدة واسم مختلف
        // وحدهما لا سؤال — قناة تنشر لعدة أشخاص هي
        // التفسير الغالب، واقتراح خاطئ أسوأ من غيابه
        // (قاعدة علي). السؤال يحتاج غلافاً مؤكداً أيضاً.
        assertTrue(result.suggestions.isEmpty())
    }

    // ---- إشارة الصورة ----

    private fun grayPattern(seed: Int): IntArray {
        // بنية حتمية غير موحّدة: تدرّج + كتلة حسب البذرة.
        return IntArray(72) { index ->
            val x = index % 9
            val y = index / 9
            // كتل متناوبة: بتات البصمة قريبة من النصف،
            // وبذرة مختلفة تقلب بنية كاملة.
            ((x / 2 + y + seed) % 2) * 170 + x * 6 + y * 3
        }
    }

    @Test
    fun `cover hash is stable and generic covers are not a signal`() {
        val hash = coverDifferenceHash(grayPattern(1))
        assertEquals(hash, coverDifferenceHash(grayPattern(1)))
        assertEquals(0, coverHashDistance(hash, hash))
        assertTrue(
            coverHashDistance(hash, coverDifferenceHash(grayPattern(2))) >
                COVER_HASH_MAX_DISTANCE
        )
        // صورة موحّدة (أسود/أبيض) بصمتها عامة.
        assertTrue(isGenericCoverHash(coverDifferenceHash(IntArray(72) { 0 })))
        assertTrue(isGenericCoverHash(coverDifferenceHash(IntArray(72) { 255 })))
        assertFalse(isGenericCoverHash(hash))
    }

    @Test
    fun `same cover gathers unnamed tracks as low confidence image group`() {
        val hash = coverDifferenceHash(grayPattern(1))
        val items = listOf(
            item(id = "1", title = "VID-1", mediaType = MediaType.VIDEO),
            item(id = "2", title = "VID-2", mediaType = MediaType.VIDEO),
            item(id = "3", title = "VID-3", mediaType = MediaType.VIDEO)
        )
        val hashes = mapOf(
            personTrackKey(items[0]) to hash,
            personTrackKey(items[1]) to (hash xor 0b101L),
            personTrackKey(items[2]) to coverDifferenceHash(grayPattern(2))
        )
        val result = groupPersonFolders(items, coverHashes = hashes)
        val imageGroup = groupOf(result, "1")
        assertEquals(imageGroup, groupOf(result, "2"))
        assertEquals("", imageGroup.name)
        assertEquals(PersonFolderConfidence.LOW, imageGroup.confidence)
        assertEquals("بالصورة فقط — تأكد", imageGroup.signalLabel)
        assertEquals("", groupOf(result, "3").name)
        assertEquals(
            PersonFolderConfidence.UNKNOWN,
            groupOf(result, "3").confidence
        )
    }

    @Test
    fun `same cover joins unnamed track to its named person`() {
        val hash = coverDifferenceHash(grayPattern(1))
        val items = listOf(
            item(id = "1", artist = "سمير مصطفى",
                mediaType = MediaType.VIDEO),
            item(id = "2", title = "VID-9", mediaType = MediaType.VIDEO),
            // صوت بالغلاف نفسه: لا يندمج بمجلد الفيديو
            // ولو تطابق الغلاف (الجولة 19، عيب علي).
            item(id = "3", artist = "سمير مصطفى")
        )
        val hashes = items.associate { personTrackKey(it) to hash }
        val result = groupPersonFolders(items, coverHashes = hashes)
        assertEquals(2, result.groups.size)
        val videoGroup = groupOf(result, "1")
        assertEquals(videoGroup, groupOf(result, "2"))
        assertTrue(PersonSignal.COVER in videoGroup.signals)
        assertEquals("بالاسم والصورة", videoGroup.signalLabel)
        assertEquals(MediaType.AUDIO, groupOf(result, "3").mediaType)
        assertFalse(videoGroup === groupOf(result, "3"))
    }

    @Test
    fun `same cover with different names suggests instead of merging`() {
        val hash = coverDifferenceHash(grayPattern(1))
        val items = listOf(
            item(id = "1", artist = "سمير مصطفى"),
            item(id = "2", artist = "صالح الفوزان")
        )
        val hashes = items.associate { personTrackKey(it) to hash }
        val result = groupPersonFolders(items, coverHashes = hashes)
        assertEquals(2, result.groups.size)
        // الجولة 29 (حزمة D): غلاف واحد واسم مختلف
        // وحدهما لا سؤال (غلاف سلسلة/قناة غالباً) —
        // السؤال يحتاج قناة مؤكدة أيضاً.
        assertTrue(result.suggestions.isEmpty())
    }

    @Test
    fun `cover shared by many named people is generic and ignored`() {
        val hash = coverDifferenceHash(grayPattern(1))
        val named = listOf("سمير مصطفى", "صالح الفوزان", "مشاري العفاسي", "عبد الرحمن السديس")
            .mapIndexed { index, name -> item(id = "n$index", artist = name) }
        val unnamed = item(id = "u", title = "VID-1", mediaType = MediaType.VIDEO)
        val items = named + unnamed
        val hashes = items.associate { personTrackKey(it) to hash }
        val result = groupPersonFolders(items, coverHashes = hashes)
        // الغلاف العام لا يجرّ المجهول إلى أي شخص.
        assertEquals("", groupOf(result, "u").name)
        assertEquals(5, result.groups.size)
    }

    // ---- الشك واليدوي ----

    @Test
    fun `partial name suggests merge instead of merging silently`() {
        val items = listOf(
            item(id = "1", artist = "مشاري العفاسي"),
            item(id = "2", artist = "العفاسي")
        )
        val result = groupPersonFolders(items)
        assertEquals(2, result.groups.size)
        assertEquals(1, result.suggestions.size)
        assertEquals("مشاري العفاسي", result.suggestions.single().intoName)
    }

    @Test
    fun `manual decisions are respected before any signal guess`() {
        val hash = coverDifferenceHash(grayPattern(1))
        val moved = item(id = "2", title = "VID-2", mediaType = MediaType.VIDEO,
            channel = "قناة أخرى")
        val items = listOf(
            item(id = "1", artist = "سمير مصطفى"),
            moved,
            item(id = "3", title = "VID-3", mediaType = MediaType.VIDEO,
                channel = "قناة أخرى")
        )
        val overrides = assignTrackToPerson(
            PersonOverrides(), personTrackKey(moved), intoName = "سمير مصطفى"
        )
        // صورة المنقول والمقطع الثالث واحدة، وصورة سمير غيرها:
        // اليدوي لا يجرّ صورته فلا يلتحق الثالث.
        val otherHash = coverDifferenceHash(grayPattern(2))
        val hashes = mapOf(
            personTrackKey(items[0]) to otherHash,
            personTrackKey(items[1]) to hash,
            personTrackKey(items[2]) to hash
        )
        val result = groupPersonFolders(items, overrides, hashes)
        // المنقول يدوياً عند سمير رغم قناته وصورته المشتركة
        // مع المقطع الثالث، والثالث لا يلتحق بهما تخميناً.
        // الجولة 19: مجلد فيديو سمير منفصل عن مجلد صوته
        // ولو كان القرار اليدوي لشخص واحد.
        assertFalse(groupOf(result, "1") === groupOf(result, "2"))
        assertEquals("سمير مصطفى", groupOf(result, "1").name)
        assertEquals("سمير مصطفى", groupOf(result, "2").name)
        assertEquals(MediaType.AUDIO, groupOf(result, "1").mediaType)
        assertEquals(MediaType.VIDEO, groupOf(result, "2").mediaType)
        assertFalse(groupOf(result, "2") === groupOf(result, "3"))
        assertTrue(PersonSignal.MANUAL in groupOf(result, "2").signals)
    }

    @Test
    fun `accepting a suggestion shape merges via manual overrides`() {
        val items = listOf(
            item(id = "1", artist = "مشاري العفاسي"),
            item(id = "2", artist = "العفاسي")
        )
        val suggestion = groupPersonFolders(items).suggestions.single()
        var overrides = mergePersonOverrides(
            PersonOverrides(), suggestion.fromName, suggestion.intoName
        )
        for (key in suggestion.fromTrackKeys) {
            overrides = assignTrackToPerson(overrides, key, suggestion.intoName)
        }
        val result = groupPersonFolders(items, overrides)
        assertEquals(1, result.groups.size)
        assertEquals(2, result.groups.single().tracks.size)
    }
}

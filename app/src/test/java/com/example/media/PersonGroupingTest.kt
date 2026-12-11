package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * توسعة فرز الأشخاص (بأمر علي 2026-12-11 23:05):
 * توحيد صيغ الاسم، مطابقة تقريبية محافظة، بحث الاسم
 * داخل العنوان، ودمج/نقل يدوي محفوظ — محاضرات الشيخ
 * سمير مصطفى من أماكن عدة في مجلد واحد.
 */
class PersonGroupingTest {

    private fun item(
        id: String,
        title: String = "مقطع $id",
        artist: String = "",
        mediaUri: String = "content://media/external/audio/media/$id"
    ) = MediaItemData(
        id = id, title = title, artistOrDesc = "",
        mediaUri = mediaUri, artworkUri = "",
        mediaType = MediaType.AUDIO, artist = artist, album = ""
    )

    // ---- 1. توحيد صيغ الاسم ----

    @Test
    fun `normalize strips titles and unifies arabic variants`() {
        val key = normalizePersonName("سمير مصطفى")
        assertEquals(key, normalizePersonName("الشيخ سمير مصطفى"))
        assertEquals(key, normalizePersonName("سمير مصطفي"))
        assertEquals(key, normalizePersonName("فضيلة الشيخ  سمير   مصطفى"))
        assertEquals(key, normalizePersonName("الدكتور سمير مصطفى"))
        assertEquals(key, normalizePersonName("سَمِير مُصْطَفَى"))
        assertEquals(key, normalizePersonName("سميــر مصطفى"))
        assertEquals(key, normalizePersonName("سمير مصطفى رحمه الله"))
        assertEquals(
            normalizePersonName("أحمد إبراهيم"),
            normalizePersonName("احمد ابراهيم")
        )
        assertEquals(
            normalizePersonName("فاطمة الزهراء"),
            normalizePersonName("فاطمه الزهراء")
        )
        assertEquals(
            normalizePersonName("عبد الرحمن السديس"),
            normalizePersonName("عبدالرحمن السديس")
        )
        assertEquals(
            normalizePersonName("محمد بن عبد الوهاب"),
            normalizePersonName("محمد ابن عبد الوهاب")
        )
        // لقب آخر الاسم اسم عائلة محتمل — لا يُحذف.
        assertFalse(
            normalizePersonName("محمد الشيخ") == normalizePersonName("محمد")
        )
    }

    @Test
    fun `name variants from several places form one group with cleanest display`() {
        val items = listOf(
            item(id = "1", artist = "الشيخ سمير مصطفى"),
            item(
                id = "2",
                mediaUri = "file:///storage/emulated/0/Download/سمير مصطفي - محاضرة الصبر.mp3"
            ),
            item(
                id = "3",
                mediaUri = "file:///storage/emulated/0/Music/سمير مصطفى/درس.mp3"
            ),
            item(id = "4", title = "محاضرة في الصبر - الشيخ سمير مصطفى")
        )
        val groups = groupArtistAlbums(items)
        assertEquals(1, groups.size)
        assertEquals("سمير مصطفى", groups.single().name)
        assertEquals(4, groups.single().tracks.size)
    }

    // ---- 2. مطابقة تقريبية محافظة ----

    @Test
    fun `fuzzy threshold merges one edit in a long word only`() {
        // يندمج: حرف واحد في كلمة طويلة ومرساة مطابقة.
        assertTrue(
            isFuzzyPersonNameMatch(
                normalizePersonName("سمير مصطفى"),
                normalizePersonName("سمير مصطفا")
            )
        )
        assertTrue(
            isFuzzyPersonNameMatch(
                normalizePersonName("عبد الرحمن السديس"),
                normalizePersonName("عبد الرحمن السديسي")
            )
        )
        // لا يندمج: أشخاص مختلفون.
        assertFalse(
            isFuzzyPersonNameMatch(
                normalizePersonName("سمير مصطفى"),
                normalizePersonName("سمير محمود")
            )
        )
        assertFalse(
            isFuzzyPersonNameMatch(
                normalizePersonName("محمد علي"),
                normalizePersonName("محمود علي")
            )
        )
        assertFalse(
            isFuzzyPersonNameMatch(
                normalizePersonName("أحمد علي"),
                normalizePersonName("محمد علي")
            )
        )
        assertFalse(
            isFuzzyPersonNameMatch(
                normalizePersonName("سليمان علي"),
                normalizePersonName("سلمان علي")
            )
        )
        assertFalse(
            isFuzzyPersonNameMatch(
                normalizePersonName("كريم الدين"),
                normalizePersonName("كريمة الدين")
            )
        )
        // حدود العتبة: كلمة مختلفة قصيرة، كلمتان مختلفتان،
        // حرفان، اسم من كلمة واحدة — كلها لا تندمج.
        assertFalse(
            isFuzzyPersonNameMatch(
                normalizePersonName("سمير حسن"),
                normalizePersonName("سمير حسين")
            )
        )
        assertFalse(
            isFuzzyPersonNameMatch(
                normalizePersonName("سمير مصطفا"),
                normalizePersonName("سميرر مصطفى")
            )
        )
        assertFalse(
            isFuzzyPersonNameMatch(
                normalizePersonName("سمير مصطفى"),
                normalizePersonName("سمير مصطاا")
            )
        )
        assertFalse(
            isFuzzyPersonNameMatch(
                normalizePersonName("العفاسي"),
                normalizePersonName("العفاسيو")
            )
        )
    }

    @Test
    fun `fuzzy grouping merges typo but keeps different people apart`() {
        val items = listOf(
            item(id = "1", artist = "سمير مصطفى"),
            item(id = "2", artist = "سمير مصطفا"),
            item(id = "3", artist = "سمير محمود"),
            item(id = "4", artist = "محمد علي"),
            item(id = "5", artist = "محمود علي")
        )
        val groups = groupArtistAlbums(items)
        assertEquals(4, groups.size)
        val sameer = groups.first { it.tracks.any { track -> track.id == "1" } }
        assertEquals(listOf("1", "2"), sameer.tracks.map { it.id }.sorted())
        assertEquals("سمير مصطفى", sameer.name)
    }

    @Test
    fun `ambiguous fuzzy candidates do not chain-merge`() {
        // الأوسط مرشح للطرفين — لا دمج أصلاً، فلا سلسلة.
        val items = listOf(
            item(id = "1", artist = "سمير مصطفى"),
            item(id = "2", artist = "سمير مصطفا"),
            item(id = "3", artist = "سمير مصطفات")
        )
        assertEquals(3, groupArtistAlbums(items).size)
    }

    // ---- 3. بحث الاسم داخل العنوان ----

    @Test
    fun `embedded name in title is attributed`() {
        assertEquals(
            "سمير مصطفى" to ArtistNameSource.FILE_NAME,
            resolveArtistName(item(id = "1", title = "محاضرة في الصبر - الشيخ سمير مصطفى"))
        )
        assertEquals(
            "مشاري العفاسي" to ArtistNameSource.FILE_NAME,
            resolveArtistName(item(id = "2", title = "سورة الكهف بصوت مشاري العفاسي"))
        )
        assertEquals(
            "صالح الفوزان" to ArtistNameSource.FILE_NAME,
            resolveArtistName(item(id = "3", title = "شرح كتاب التوحيد للشيخ صالح الفوزان"))
        )
        assertEquals(
            "سمير مصطفى" to ArtistNameSource.FILE_NAME,
            resolveArtistName(item(id = "4", title = "محاضرة في الصبر - سمير مصطفى"))
        )
        assertEquals(
            "عبد الله الموسى" to ArtistNameSource.FILE_NAME,
            resolveArtistName(item(id = "5", title = "درس العقيدة بصوت الشيخ عبد الله الموسى"))
        )
    }

    @Test
    fun `content title without marker is not attributed to a person`() {
        assertEquals(
            "" to ArtistNameSource.UNKNOWN,
            resolveArtistName(item(id = "1", title = "محاضرة في الصبر"))
        )
        assertEquals(
            "" to ArtistNameSource.UNKNOWN,
            resolveArtistName(item(id = "2", title = "سورة الكهف - تلاوة خاشعة"))
        )
        assertEquals(
            "" to ArtistNameSource.UNKNOWN,
            resolveArtistName(item(id = "3", title = "قصة الشيخ والذئب"))
        )
        assertEquals(
            "" to ArtistNameSource.UNKNOWN,
            resolveArtistName(item(id = "4", title = "الصبر - الجزء الأول"))
        )
    }

    // ---- 4. دمج ونقل يدوي ----

    @Test
    fun `manual merge is respected in later grouping`() {
        val items = listOf(
            item(id = "1", artist = "سمير مصطفى"),
            item(id = "2", artist = "أبو أنس الشامي"),
            item(id = "3", artist = "الشيخ أبو أنس الشامي")
        )
        val overrides = mergePersonOverrides(
            PersonOverrides(), fromName = "أبو أنس الشامي", intoName = "سمير مصطفى"
        )
        val groups = groupArtistAlbums(items, overrides)
        assertEquals(1, groups.size)
        assertEquals("سمير مصطفى", groups.single().name)
        assertEquals(3, groups.single().tracks.size)
        assertEquals(ArtistNameSource.MANUAL, groups.single().source)
    }

    @Test
    fun `manual track move overrides resolved name`() {
        val moved = item(id = "2", artist = "سمير محمود")
        val items = listOf(item(id = "1", artist = "سمير مصطفى"), moved)
        val overrides = assignTrackToPerson(
            PersonOverrides(), personTrackKey(moved), intoName = "سمير مصطفى"
        )
        val groups = groupArtistAlbums(items, overrides)
        assertEquals(1, groups.size)
        assertEquals(listOf("1", "2"), groups.single().tracks.map { it.id }.sorted())
    }

    @Test
    fun `manual target is not fuzzy-merged away`() {
        // قرار المستخدم: الهدف يبقى كما هو ولو شابه غيره بحرف.
        val moved = item(id = "2", title = "بلا اسم")
        val items = listOf(item(id = "1", artist = "سمير مصطفا"), moved)
        val overrides = assignTrackToPerson(
            PersonOverrides(), personTrackKey(moved), intoName = "سمير مصطفى"
        )
        val groups = groupArtistAlbums(items, overrides)
        assertEquals(2, groups.size)
        assertTrue(groups.any { it.name == "سمير مصطفى" && it.tracks.single().id == "2" })
    }

    @Test
    fun `overrides survive encode decode round trip`() {
        var overrides = mergePersonOverrides(
            PersonOverrides(), fromName = "أبو أنس الشامي", intoName = "سمير مصطفى"
        )
        overrides = assignTrackToPerson(
            overrides, "content://media/external/audio/media/7", intoName = "سمير مصطفى"
        )
        // دمج لاحق يعيد توجيه ما كان يشير إلى المدموج.
        overrides = mergePersonOverrides(
            overrides, fromName = "سمير مصطفى", intoName = "سمير مصطفى أبو أنس"
        )
        val decoded = decodePersonOverrides(
            encodePersonOverrides(overrides) + "سطر تالف بلا فواصل"
        )
        assertEquals(overrides, decoded)
        assertEquals(
            "سمير مصطفى أبو أنس",
            decoded.merges.getValue(normalizePersonName("أبو أنس الشامي"))
        )
        assertEquals(
            "سمير مصطفى أبو أنس",
            decoded.trackAssignments.getValue("content://media/external/audio/media/7")
        )
    }
}

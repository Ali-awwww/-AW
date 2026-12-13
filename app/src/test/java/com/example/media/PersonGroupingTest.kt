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

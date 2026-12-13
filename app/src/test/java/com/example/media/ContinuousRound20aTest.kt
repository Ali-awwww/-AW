package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 20 (حزمة A) — باقي الجولة 19 وصيد أخطاء
 * الفرز/الألبومات:
 * - توسيع عرض الألبومات بمفتاح المجموعة (الحالة
 *   مرفوعة للـViewModel فتبقى داخل الجلسة).
 * - مفتاح مقطع بنسختي صوت وفيديو لا يقلب ألبوم صوت
 *   نقياً إلى «فيديو» عند ختم/تقسيم الألبومات
 *   القديمة — كان المتصل يبني خريطة نوع واحد فتغطي
 *   نسخة الفيديو نسخة الصوت.
 * - نقل/دمج يخلط ألبوماً غير مختوم يُقسَم فوراً
 *   (الدالة النقية هنا؛ الربط في الـViewModel).
 * الفصل الصارم صوت/فيديو لا يُكسر في أيٍّ منها.
 */
class ContinuousRound20aTest {

    private fun item(
        id: String,
        type: MediaType = MediaType.AUDIO,
        uri: String = "content://media/$id"
    ) = MediaItemData(
        id = id,
        title = "محاضرة $id",
        artistOrDesc = "سمير مصطفى",
        artist = "سمير مصطفى",
        mediaUri = uri,
        artworkUri = "",
        durationMs = 600_000,
        mediaType = type
    )

    private fun typesOf(
        items: List<MediaItemData>
    ): (String) -> Set<MediaType> {
        val byKey = mutableMapOf<String, MutableSet<MediaType>>()
        for (item in items) {
            byKey.getOrPut(personTrackKey(item)) { mutableSetOf() }
                .add(item.mediaType)
        }
        return { key -> byKey[key].orEmpty() }
    }

    // ---- توسيع الألبومات ----

    @Test
    fun `album expansion toggles follow group keys`() {
        var expanded = emptySet<String>()
        expanded = toggleAlbumExpansion(expanded, "album:شرح|سمير")
        expanded = toggleAlbumExpansion(expanded, "unknown-album")
        assertEquals(
            setOf("album:شرح|سمير", "unknown-album"), expanded
        )
        expanded = toggleAlbumExpansion(expanded, "album:شرح|سمير")
        assertEquals(setOf("unknown-album"), expanded)
    }

    // ---- مفتاح مزدوج النوع ----

    @Test
    fun `dual copy seeds never stamp pure album as other type`() {
        // بذور ألبوم قديم غير مختوم، وكل مفتاح موجود
        // بنسختي صوت وفيديو: قبل الجولة 20 كانت خريطة
        // النوع الواحد تجعلها كلها «فيديو» فيُختم
        // الألبوم فيديو ويختفي من تبويب الصوت.
        val audios = (0 until 3).map {
            item("a$it", MediaType.AUDIO, "content://media/shared$it")
        }
        val videoCopies = (0 until 3).map {
            item("v$it", MediaType.VIDEO, "content://media/shared$it")
        }
        val state = SpeakerAlbumState(
            albums = listOf(
                SpeakerAlbumDef(
                    id = "album_1", name = "سمير مصطفى",
                    seedTrackKeys = audios.map { personTrackKey(it) }
                )
            ),
            seeded = true
        )
        val split = splitMixedSpeakerAlbums(
            state, typesOf(audios + videoCopies)
        )
        // لكل نسخة ألبوم نوعها بالاسم نفسه؛ الأصل صوت
        // بمعرّفه، والبذور المزدوجة في الألبومين.
        assertEquals(2, split.albums.size)
        val audioAlbum = split.albums.single {
            it.mediaType == MediaType.AUDIO
        }
        assertEquals("album_1", audioAlbum.id)
        assertEquals(
            audios.map { personTrackKey(it) }.toSet(),
            audioAlbum.seedTrackKeys.toSet()
        )
        val videoAlbum = split.albums.single {
            it.mediaType == MediaType.VIDEO
        }
        assertEquals("album_1_video", videoAlbum.id)
        assertEquals(
            audios.map { personTrackKey(it) }.toSet(),
            videoAlbum.seedTrackKeys.toSet()
        )
        // ثابت عند التكرار: المختومان لا يُقسمان مجدداً
        // لمجرد ازدواج نسخ بذورهما.
        assertEquals(
            split,
            splitMixedSpeakerAlbums(
                split, typesOf(audios + videoCopies)
            )
        )
    }

    @Test
    fun `typed album is not split by dual copy seeds alone`() {
        val audio = item("a0", MediaType.AUDIO, "content://media/s0")
        val videoCopy = item("v0", MediaType.VIDEO, "content://media/s0")
        val state = SpeakerAlbumState(
            albums = listOf(
                SpeakerAlbumDef(
                    id = "album_audio_1", name = "سمير",
                    seedTrackKeys = listOf(personTrackKey(audio)),
                    mediaType = MediaType.AUDIO
                )
            ),
            seeded = true
        )
        assertEquals(
            state,
            splitMixedSpeakerAlbums(
                state, typesOf(listOf(audio, videoCopy))
            )
        )
    }

    @Test
    fun `dual copy confirmed branches per type`() {
        // مؤكد مزدوج النوع: كان يبقى مع الأصل بمفتاح
        // قرار واحد (باقي الجولة 20)؛ الجولة 21 يتفرع
        // تأكيداً مكتوباً لكل نوع إلى توأمه.
        val audioSeeds = (0 until 2).map { item("as$it") }
        val videoSeed = item("vs0", MediaType.VIDEO)
        val dualAudio = item(
            "da", MediaType.AUDIO, "content://media/dual"
        )
        val dualVideo = item(
            "dv", MediaType.VIDEO, "content://media/dual"
        )
        val items = audioSeeds + videoSeed + dualAudio + dualVideo
        val state = SpeakerAlbumState(
            albums = listOf(
                SpeakerAlbumDef(
                    id = "album_1", name = "سمير",
                    seedTrackKeys = (audioSeeds + videoSeed)
                        .map { personTrackKey(it) }
                )
            ),
            confirmed = mapOf(
                AlbumDecisionKey(personTrackKey(dualAudio)) to "album_1"
            ),
            seeded = true
        )
        val split = splitMixedSpeakerAlbums(state, typesOf(items))
        assertEquals(2, split.albums.size)
        assertEquals(
            "album_1",
            split.confirmed[AlbumDecisionKey(
                personTrackKey(dualAudio), MediaType.AUDIO
            )]
        )
        assertEquals(
            "album_1_video",
            split.confirmed[AlbumDecisionKey(
                personTrackKey(dualVideo), MediaType.VIDEO
            )]
        )
        // وبذور كل ألبوم من نوعه الصريح وحده هنا.
        val videoAlbum = split.albums.single {
            it.mediaType == MediaType.VIDEO
        }
        assertEquals(
            listOf(personTrackKey(videoSeed)),
            videoAlbum.seedTrackKeys
        )
    }

    // ---- نقل/دمج يخلط غير مختوم ----

    @Test
    fun `move into untyped other type album splits immediately`() {
        // ألبوم قديم غير مختوم بذوره صوت، ونقل فيديو
        // إليه (منتقٍ قديم/حالة متغيرة): قبل الجولة 20
        // كان المقطع يُطرد «غير مصنّف» حتى فتح تالٍ.
        val audioSeeds = (0 until 2).map { item("as$it") }
        val movedVideo = item("mv0", MediaType.VIDEO)
        val items = audioSeeds + movedVideo
        val state = SpeakerAlbumState(
            albums = listOf(
                SpeakerAlbumDef(
                    id = "album_1", name = "سمير",
                    seedTrackKeys = audioSeeds
                        .map { personTrackKey(it) }
                )
            ),
            seeded = true
        )
        val moved = moveTrackToAlbum(
            state, personTrackKey(movedVideo), "album_1", null,
            trackMediaType = MediaType.VIDEO
        )
        val split = splitMixedSpeakerAlbums(moved, typesOf(items))
        assertEquals(2, split.albums.size)
        // المؤكد الفيديو في ألبوم فيديو باسمه، لا مطروداً.
        assertEquals(
            "album_1_video",
            split.confirmed[AlbumDecisionKey(
                personTrackKey(movedVideo), MediaType.VIDEO
            )]
        )
        val audioAlbum = split.albums.single {
            it.mediaType == MediaType.AUDIO
        }
        assertEquals("album_1", audioAlbum.id)
        assertTrue(
            audioAlbum.seedTrackKeys.all { key ->
                typesOf(items)(key) == setOf(MediaType.AUDIO)
            }
        )
    }

    @Test
    fun `merge with untyped other type album splits immediately`() {
        val audioSeeds = (0 until 2).map { item("as$it") }
        val videoSeeds = (0 until 2).map {
            item("vs$it", MediaType.VIDEO)
        }
        val items = audioSeeds + videoSeeds
        val state = SpeakerAlbumState(
            albums = listOf(
                SpeakerAlbumDef(
                    id = "album_audio_1", name = "سمير",
                    seedTrackKeys = audioSeeds
                        .map { personTrackKey(it) },
                    mediaType = MediaType.AUDIO
                ),
                SpeakerAlbumDef(
                    id = "album_legacy", name = "سمير",
                    seedTrackKeys = videoSeeds
                        .map { personTrackKey(it) }
                    // غير مختوم: الدمج عبر النوعين مسموح
                    // بالدالة وحدها، والتقسيم يفصله فوراً.
                )
            ),
            seeded = true
        )
        val merged = mergeSpeakerAlbums(
            state, "album_legacy", "album_audio_1"
        )
        val split = splitMixedSpeakerAlbums(merged, typesOf(items))
        assertEquals(2, split.albums.size)
        assertEquals(
            setOf(MediaType.AUDIO, MediaType.VIDEO),
            split.albums.map { it.mediaType }.toSet()
        )
        for (album in split.albums) {
            assertTrue(
                album.seedTrackKeys.all { key ->
                    typesOf(items)(key) == setOf(album.mediaType)
                }
            )
        }
    }
}

package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 19 (حزمة A) — عيب علي 2026-12-13: فرز مجلد
 * الشخص كان يدمج الصوت والفيديو في ألبوم واحد.
 * الفصل كان عند المتصل وحده (قائمتان منفصلتان) وفي
 * إسناد بصمة الصوت، وبقيت ثغرات: [groupPersonFolders]
 * نفسه يخلط إن وصلته قائمة مختلطة، والألبوم القديم
 * المختلط يظهر في تبويب أغلبيته ويُطرد منه النوع
 * الآخر بلا ألبوم في تبويبه. هنا إثبات عدم الدمج في
 * التجميع والتقسيم والإسناد، وحالة التوسيع الجلسية.
 */
class ContinuousRound19aTest {

    private fun vec(axis: Int): FloatArray {
        val v = FloatArray(192)
        v[axis] = 1f
        return l2Normalize(v)
    }

    private fun item(
        id: String,
        type: MediaType = MediaType.AUDIO,
        artist: String = "سمير مصطفى",
        uri: String = "content://media/$id"
    ) = MediaItemData(
        id = id,
        title = "محاضرة $id",
        artistOrDesc = artist,
        artist = artist,
        mediaUri = uri,
        artworkUri = "",
        durationMs = 600_000,
        mediaType = type
    )

    private fun print(item: MediaItemData, axis: Int = 0) =
        TrackVoiceprint(personTrackKey(item), vec(axis), quality = 0.9f)

    // ---- التجميع النصي لا يخلط النوعين ----

    @Test
    fun `person grouping never mixes audio and video in one folder`() {
        val audios = (0 until 3).map { item("a$it", MediaType.AUDIO) }
        val videos = (0 until 2).map { item("v$it", MediaType.VIDEO) }
        // قائمة مختلطة عمداً: الفصل في التجميع نفسه لا
        // عند المتصل وحده.
        val result = groupPersonFolders(audios + videos)
        assertEquals(2, result.groups.size)
        for (group in result.groups) {
            assertEquals(
                setOf(group.mediaType),
                group.tracks.map { it.mediaType }.toSet()
            )
            assertEquals("سمير مصطفى", group.name)
        }
        val audioGroup = result.groups.single {
            it.mediaType == MediaType.AUDIO
        }
        val videoGroup = result.groups.single {
            it.mediaType == MediaType.VIDEO
        }
        assertEquals(3, audioGroup.tracks.size)
        assertEquals(0, audioGroup.videoCount)
        assertEquals(2, videoGroup.tracks.size)
        assertEquals(0, videoGroup.audioCount)
    }

    @Test
    fun `person grouping for one type filters the other out`() {
        val mixed = listOf(
            item("a1", MediaType.AUDIO),
            item("v1", MediaType.VIDEO)
        )
        val audioOnly = groupPersonFolders(
            mixed, mediaType = MediaType.AUDIO
        )
        assertEquals(
            listOf("a1"),
            audioOnly.groups.flatMap { it.tracks }.map { it.id }
        )
        val videoOnly = groupPersonFolders(
            mixed, mediaType = MediaType.VIDEO
        )
        assertEquals(
            listOf("v1"),
            videoOnly.groups.flatMap { it.tracks }.map { it.id }
        )
    }

    @Test
    fun `manual assignment keeps audio and video folders separate`() {
        val audio = item("a1", MediaType.AUDIO, artist = "")
        val video = item("v1", MediaType.VIDEO, artist = "")
        val overrides = PersonOverrides(
            trackAssignments = mapOf(
                personTrackKey(audio) to "سمير مصطفى",
                personTrackKey(video) to "سمير مصطفى"
            )
        )
        val result = groupPersonFolders(listOf(audio, video), overrides)
        assertEquals(2, result.groups.size)
        assertTrue(result.groups.all { it.name == "سمير مصطفى" })
        assertEquals(
            setOf(MediaType.AUDIO, MediaType.VIDEO),
            result.groups.map { it.mediaType }.toSet()
        )
    }

    // ---- تقسيم الألبوم القديم المختلط ----

    @Test
    fun `legacy mixed album splits into audio and video albums`() {
        val audioSeeds = (0 until 3).map { item("as$it", MediaType.AUDIO) }
        val videoSeed = item("vs0", MediaType.VIDEO)
        val videoConfirmed = item("vc0", MediaType.VIDEO)
        val audioRejected = item("ar0", MediaType.AUDIO)
        val items = audioSeeds + videoSeed + videoConfirmed +
            audioRejected
        val byKey = items.associateBy { personTrackKey(it) }
        val state = SpeakerAlbumState(
            albums = listOf(
                SpeakerAlbumDef(
                    id = "album_1", name = "سمير مصطفى",
                    seedTrackKeys = (audioSeeds + videoSeed)
                        .map { personTrackKey(it) }
                    // mediaType null: ألبوم قبل فصل الجولة 14
                )
            ),
            confirmed = mapOf(
                AlbumDecisionKey(personTrackKey(videoConfirmed)) to
                    "album_1"
            ),
            cannotLink = setOf(
                AlbumDecisionKey(personTrackKey(videoSeed)) to "album_1",
                AlbumDecisionKey(personTrackKey(audioRejected)) to
                    "album_1"
            ),
            seeded = true
        )
        val split = splitMixedSpeakerAlbums(state) { key ->
            setOfNotNull(byKey[key]?.mediaType)
        }
        assertEquals(2, split.albums.size)
        // الأغلبية (صوت) تحتفظ بالمعرّف الأصلي والاسم.
        val audioAlbum = split.albums.single {
            it.mediaType == MediaType.AUDIO
        }
        assertEquals("album_1", audioAlbum.id)
        assertEquals("سمير مصطفى", audioAlbum.name)
        assertEquals(
            audioSeeds.map { personTrackKey(it) }.toSet(),
            audioAlbum.seedTrackKeys.toSet()
        )
        // الأقلية (فيديو) ألبومها الخاص بالاسم نفسه.
        val videoAlbum = split.albums.single {
            it.mediaType == MediaType.VIDEO
        }
        assertEquals("album_1_video", videoAlbum.id)
        assertEquals("سمير مصطفى", videoAlbum.name)
        assertEquals(
            listOf(personTrackKey(videoSeed)),
            videoAlbum.seedTrackKeys
        )
        // المؤكد والرفض القديم بلا نوع يتفرعان مكتوبين
        // لكل نوع إلى توأمه (الجولة 21).
        assertEquals(
            "album_1_video",
            split.confirmed[AlbumDecisionKey(
                personTrackKey(videoConfirmed), MediaType.VIDEO
            )]
        )
        assertTrue(
            (AlbumDecisionKey(
                personTrackKey(videoSeed), MediaType.VIDEO
            ) to "album_1_video") in split.cannotLink
        )
        assertTrue(
            (AlbumDecisionKey(
                personTrackKey(audioRejected), MediaType.AUDIO
            ) to "album_1") in split.cannotLink
        )
        assertTrue(split.seeded)
        // ثابت عند التكرار، والنوعان ينجوان من الترميز.
        assertEquals(
            split,
            splitMixedSpeakerAlbums(split) { key ->
                setOfNotNull(byKey[key]?.mediaType)
            }
        )
        val decoded = decodeSpeakerAlbumState(
            encodeSpeakerAlbumState(split)
        )
        assertEquals(
            setOf(MediaType.AUDIO, MediaType.VIDEO),
            decoded.albums.map { it.mediaType }.toSet()
        )
    }

    @Test
    fun `split stamps single type album and leaves typed alone`() {
        val audio = item("a1", MediaType.AUDIO)
        val byKey = mapOf(personTrackKey(audio) to audio)
        val untyped = SpeakerAlbumState(
            albums = listOf(
                SpeakerAlbumDef(
                    id = "album_1", name = "سمير",
                    seedTrackKeys = listOf(personTrackKey(audio))
                )
            )
        )
        val stamped = splitMixedSpeakerAlbums(untyped) { key ->
            setOfNotNull(byKey[key]?.mediaType)
        }
        assertEquals(
            MediaType.AUDIO, stamped.albums.single().mediaType
        )
        // مختوم أصلاً بنوعه: لا تغيير إطلاقاً.
        assertEquals(
            stamped,
            splitMixedSpeakerAlbums(stamped) { key ->
                setOfNotNull(byKey[key]?.mediaType)
            }
        )
        // بلا معلومة نوع: يبقى كما هو بصدق.
        assertEquals(
            untyped,
            splitMixedSpeakerAlbums(untyped) { emptySet() }
        )
    }

    @Test
    fun `after split the expelled type gets its own album`() {
        // سيناريو علي كاملاً: ألبوم قديم مختلط، فيديو
        // مؤكد فيه كان يُطرد «غير مصنّف» في تبويب
        // الفيديو؛ بعد التقسيم له ألبوم فيديو باسمه.
        val audioSeeds = (0 until 3).map { item("as$it", MediaType.AUDIO) }
        val videoSeed = item("vs0", MediaType.VIDEO)
        val videoProbe = item("vp0", MediaType.VIDEO)
        val items = audioSeeds + videoSeed + videoProbe
        val byKey = items.associateBy { personTrackKey(it) }
        val legacy = SpeakerAlbumState(
            albums = listOf(
                SpeakerAlbumDef(
                    id = "album_1", name = "سمير مصطفى",
                    seedTrackKeys = (audioSeeds + videoSeed)
                        .map { personTrackKey(it) }
                )
            ),
            seeded = true
        )
        val split = splitMixedSpeakerAlbums(legacy) { key ->
            setOfNotNull(byKey[key]?.mediaType)
        }
        val prints = items.associate { personTrackKey(it) to print(it) }
        val videoResult = assignSpeakerAlbums(
            items, prints, split, mediaType = MediaType.VIDEO
        )
        val videoAlbum = videoResult.albums.single()
        assertEquals(MediaType.VIDEO, videoAlbum.mediaType)
        assertTrue(videoAlbum.tracks.any { it.id == "vp0" })
        assertTrue(
            videoAlbum.tracks.all { it.mediaType == MediaType.VIDEO }
        )
        val audioResult = assignSpeakerAlbums(
            items, prints, split, mediaType = MediaType.AUDIO
        )
        assertTrue(
            audioResult.albums.single().tracks
                .all { it.mediaType == MediaType.AUDIO }
        )
    }

    @Test
    fun `same track key in both types keeps audio album exemplar`() {
        // ملف واحد بنسختين (صوت وفيديو) بالمفتاح نفسه:
        // نسخة الفيديو أخيرة في القائمة لا تحجب بذرة
        // ألبوم الصوت.
        val seedAudio = item(
            "seed", MediaType.AUDIO, uri = "content://media/shared"
        )
        val seedVideoCopy = item(
            "seed_video", MediaType.VIDEO,
            uri = "content://media/shared"
        )
        val probe = item("probe", MediaType.AUDIO)
        val items = listOf(seedAudio, seedVideoCopy, probe)
        val state = SpeakerAlbumState(
            albums = listOf(
                SpeakerAlbumDef(
                    id = "album_audio_1", name = "سمير",
                    seedTrackKeys = listOf(personTrackKey(seedAudio)),
                    mediaType = MediaType.AUDIO
                )
            )
        )
        val prints = mapOf(
            personTrackKey(seedAudio) to print(seedAudio),
            personTrackKey(probe) to print(probe)
        )
        val result = assignSpeakerAlbums(
            items, prints, state, mediaType = MediaType.AUDIO
        )
        val album = result.albums.single()
        assertTrue(album.tracks.any { it.id == "probe" })
        assertTrue(
            album.tracks.all { it.mediaType == MediaType.AUDIO }
        )
    }

    // ---- حالة التوسيع الجلسية ----

    @Test
    fun `expansion toggles follow keys not positions`() {
        var expansion = PersonFolderExpansion()
        expansion = expansion.toggleGroup("samir")
            .toggleAlbum("album_1")
            .toggleUnclassified()
        assertEquals(setOf("samir"), expansion.groups)
        assertEquals(setOf("album_1"), expansion.albums)
        assertTrue(expansion.unclassified)
        expansion = expansion.toggleGroup("samir")
            .toggleAlbum("album_1")
            .toggleUnclassified()
        assertEquals(PersonFolderExpansion(), expansion)
    }
}

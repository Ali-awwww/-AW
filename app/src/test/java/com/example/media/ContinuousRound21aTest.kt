package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 21 (حزمة A) — باقي الجولة 20: «مؤكد مزدوج
 * النوع لا يتفرع تأكيدين (مفتاح قرار واحد)». صار مفتاح
 * القرار مكتوب النوع: مقطع مؤكد بنسختي صوت وفيديو
 * يتفرع تأكيداً لكل نوع في ألبوم نوعه بلا خلط، ونقل/
 * إخراج/رفض نسخة لا يدهس أختها. مع صيد أخطاء الفصل
 * الصارم المصاحب: اقتراح البدء البارد وترحيل قرارات
 * مجلد الشخص للمفتاح المزدوج، بذرة التوأم عند النقل،
 * مثال مؤكد للنوع الآخر في ملف ألبوم، ومعرّف ألبوم
 * مصرَّح بنوعه عند تقسيمه.
 */
class ContinuousRound21aTest {

    private fun vec(axis: Int): FloatArray {
        val v = FloatArray(192)
        v[axis] = 1f
        return l2Normalize(v)
    }

    private fun atAngle(axis: Int, toward: Int, cosine: Float): FloatArray {
        val sine = kotlin.math.sin(kotlin.math.acos(cosine.toDouble()))
            .toFloat()
        val v = FloatArray(192)
        v[axis] = cosine
        v[toward] = sine
        return l2Normalize(v)
    }

    private fun item(
        id: String,
        type: MediaType = MediaType.AUDIO,
        uri: String = "content://media/$id",
        artist: String = "سمير مصطفى"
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

    private fun dualPair(id: String): Pair<MediaItemData, MediaItemData> =
        item("${id}_a", MediaType.AUDIO, "content://media/$id") to
            item("${id}_v", MediaType.VIDEO, "content://media/$id")

    // ---- تفرّع المؤكد/المرفوض القديم عند التقسيم ----

    @Test
    fun `legacy dual confirmed and cannot branch per type`() {
        val audioSeeds = (0 until 2).map { item("as$it") }
        val videoSeed = item("vs0", MediaType.VIDEO)
        val (dualAudio, dualVideo) = dualPair("dual")
        val (rejAudio, rejVideo) = dualPair("rej")
        val items = audioSeeds + videoSeed + dualAudio + dualVideo +
            rejAudio + rejVideo
        val state = SpeakerAlbumState(
            albums = listOf(
                SpeakerAlbumDef(
                    id = "album_1", name = "سمير مصطفى",
                    seedTrackKeys = (audioSeeds + videoSeed)
                        .map { personTrackKey(it) }
                )
            ),
            confirmed = mapOf(
                AlbumDecisionKey(personTrackKey(dualAudio)) to "album_1"
            ),
            cannotLink = setOf(
                AlbumDecisionKey(personTrackKey(rejAudio)) to "album_1"
            ),
            seeded = true
        )
        val split = splitMixedSpeakerAlbums(state, typesOf(items))
        // تأكيدان مكتوبان، كلٌّ في توأم نوعه، ولا قديم باقٍ.
        assertEquals(2, split.confirmed.size)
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
        assertNull(
            split.confirmed[AlbumDecisionKey(personTrackKey(dualAudio))]
        )
        // والرفض القديم يتفرع رفضين مكتوبين كذلك.
        assertTrue(
            AlbumDecisionKey(
                personTrackKey(rejAudio), MediaType.AUDIO
            ) to "album_1" in split.cannotLink
        )
        assertTrue(
            AlbumDecisionKey(
                personTrackKey(rejVideo), MediaType.VIDEO
            ) to "album_1_video" in split.cannotLink
        )
        // النسختان مؤكدتان في تبويبيهما فعلاً، لا مطرودة.
        val prints = items.associate { personTrackKey(it) to print(it) }
        val audioResult = assignSpeakerAlbums(
            items, prints, split, mediaType = MediaType.AUDIO
        )
        assertTrue(
            audioResult.albums.single().assignments.any {
                it.track.id == "dual_a" &&
                    it.reason == AlbumAssignReason.CONFIRMED
            }
        )
        val videoResult = assignSpeakerAlbums(
            items, prints, split, mediaType = MediaType.VIDEO
        )
        assertTrue(
            videoResult.albums.single().assignments.any {
                it.track.id == "dual_v" &&
                    it.reason == AlbumAssignReason.CONFIRMED
            }
        )
        // ثابت عند التكرار، وينجو من الترميز بمفاتيحه.
        assertEquals(
            split, splitMixedSpeakerAlbums(split, typesOf(items))
        )
        val decoded = decodeSpeakerAlbumState(
            encodeSpeakerAlbumState(split)
        )
        assertEquals(split.confirmed, decoded.confirmed)
        assertEquals(split.cannotLink, decoded.cannotLink)
    }

    @Test
    fun `explicit typed decision wins over branched legacy`() {
        // تأكيد قديم لألبوم منقسم وتأكيد صريح لنسخة
        // الفيديو في ألبوم آخر: الصريح لا يدهسه التفرع.
        val audioSeeds = (0 until 2).map { item("as$it") }
        val videoSeed = item("vs0", MediaType.VIDEO)
        val (dualAudio, dualVideo) = dualPair("dual")
        val items = audioSeeds + videoSeed + dualAudio + dualVideo
        val key = personTrackKey(dualAudio)
        val state = SpeakerAlbumState(
            albums = listOf(
                SpeakerAlbumDef(
                    id = "album_1", name = "سمير",
                    seedTrackKeys = (audioSeeds + videoSeed)
                        .map { personTrackKey(it) }
                ),
                SpeakerAlbumDef(
                    id = "album_video_9", name = "آخر",
                    mediaType = MediaType.VIDEO
                )
            ),
            confirmed = mapOf(
                AlbumDecisionKey(key) to "album_1",
                AlbumDecisionKey(key, MediaType.VIDEO) to "album_video_9"
            ),
            seeded = true
        )
        val split = splitMixedSpeakerAlbums(state, typesOf(items))
        assertEquals(
            "album_1",
            split.confirmed[AlbumDecisionKey(key, MediaType.AUDIO)]
        )
        assertEquals(
            "album_video_9",
            split.confirmed[AlbumDecisionKey(key, MediaType.VIDEO)]
        )
    }

    // ---- نقل/إخراج/رفض نسخة لا يمس أختها ----

    @Test
    fun `moving each copy keeps both confirmations`() {
        val (dualAudio, dualVideo) = dualPair("dual")
        val items = listOf(dualAudio, dualVideo)
        var state = SpeakerAlbumState(
            albums = listOf(
                SpeakerAlbumDef(
                    id = "a1", name = "سمير", mediaType = MediaType.AUDIO
                ),
                SpeakerAlbumDef(
                    id = "v1", name = "مشاري", mediaType = MediaType.VIDEO
                )
            ),
            seeded = true
        )
        state = moveTrackToAlbum(
            state, personTrackKey(dualAudio), "a1", null,
            trackMediaType = MediaType.AUDIO
        )
        // قبل الجولة 21 كان هذا النقل يدهس تأكيد الصوت.
        state = moveTrackToAlbum(
            state, personTrackKey(dualVideo), "v1", null,
            trackMediaType = MediaType.VIDEO
        )
        val key = personTrackKey(dualAudio)
        assertEquals(
            "a1", state.confirmed[AlbumDecisionKey(key, MediaType.AUDIO)]
        )
        assertEquals(
            "v1", state.confirmed[AlbumDecisionKey(key, MediaType.VIDEO)]
        )
        val prints = mapOf(key to print(dualAudio))
        val audio = assignSpeakerAlbums(
            items, prints, state, mediaType = MediaType.AUDIO
        )
        assertEquals(
            AlbumAssignReason.CONFIRMED,
            audio.albums.single { it.def.id == "a1" }
                .assignments.single().reason
        )
        val video = assignSpeakerAlbums(
            items, prints, state, mediaType = MediaType.VIDEO
        )
        assertEquals(
            AlbumAssignReason.CONFIRMED,
            video.albums.single { it.def.id == "v1" }
                .assignments.single().reason
        )
    }

    @Test
    fun `move and remove of one copy keep twin seed and confirmation`() {
        val (dualAudio, dualVideo) = dualPair("dual")
        val key = personTrackKey(dualAudio)
        val state = SpeakerAlbumState(
            albums = listOf(
                SpeakerAlbumDef(
                    id = "a1", name = "سمير",
                    seedTrackKeys = listOf(key),
                    mediaType = MediaType.AUDIO
                ),
                SpeakerAlbumDef(
                    id = "v1", name = "سمير",
                    seedTrackKeys = listOf(key),
                    mediaType = MediaType.VIDEO
                ),
                SpeakerAlbumDef(
                    id = "a2", name = "آخر", mediaType = MediaType.AUDIO
                )
            ),
            confirmed = mapOf(
                AlbumDecisionKey(key, MediaType.VIDEO) to "v1"
            ),
            seeded = true
        )
        // نقل الصوت: بذرته تُزال من ألبوم الصوت وحده،
        // بذرة توأم الفيديو وتأكيده يبقيان.
        val moved = moveTrackToAlbum(
            state, key, "a2", "a1", trackMediaType = MediaType.AUDIO
        )
        assertTrue(key !in moved.album("a1")!!.seedTrackKeys)
        assertTrue(key in moved.album("v1")!!.seedTrackKeys)
        assertEquals(
            "v1", moved.confirmed[AlbumDecisionKey(key, MediaType.VIDEO)]
        )
        assertTrue(
            AlbumDecisionKey(key, MediaType.AUDIO) to "a1" in
                moved.cannotLink
        )
        // إخراج الصوت من a2 بعد نقله لا يخرج الفيديو.
        val removed = removeTrackFromAlbum(
            moved, key, "a2", trackMediaType = MediaType.AUDIO
        )
        assertNull(
            removed.confirmed[AlbumDecisionKey(key, MediaType.AUDIO)]
        )
        assertEquals(
            "v1",
            removed.confirmed[AlbumDecisionKey(key, MediaType.VIDEO)]
        )
        assertTrue(key in removed.album("v1")!!.seedTrackKeys)
        val prints = mapOf(key to print(dualAudio))
        val video = assignSpeakerAlbums(
            listOf(dualAudio, dualVideo), prints, removed,
            mediaType = MediaType.VIDEO
        )
        assertTrue(
            video.albums.single { it.def.id == "v1" }
                .assignments.any {
                    it.track.id == "dual_v" &&
                        it.reason == AlbumAssignReason.CONFIRMED
                }
        )
    }

    @Test
    fun `rejecting audio suggestion does not block video suggestion`() {
        val audioSeeds = (0 until 3).map { item("as$it", artist = "") }
        val videoSeeds = (0 until 3).map {
            item("vs$it", MediaType.VIDEO, artist = "")
        }
        val (dualAudio, dualVideo) = dualPair("dual")
        val probeAudio = dualAudio.copy(artist = "", artistOrDesc = "")
        val probeVideo = dualVideo.copy(artist = "", artistOrDesc = "")
        val items = audioSeeds + videoSeeds + probeAudio + probeVideo
        var state = SpeakerAlbumState(
            albums = listOf(
                SpeakerAlbumDef(
                    id = "a1", name = "سمير",
                    seedTrackKeys = audioSeeds.map { personTrackKey(it) },
                    mediaType = MediaType.AUDIO
                ),
                SpeakerAlbumDef(
                    id = "v1", name = "سمير",
                    seedTrackKeys = videoSeeds.map { personTrackKey(it) },
                    mediaType = MediaType.VIDEO
                )
            ),
            seeded = true
        )
        val key = personTrackKey(probeAudio)
        state = rejectAlbumSuggestion(
            state, key, "a1", trackMediaType = MediaType.AUDIO
        )
        // بصمة في منطقة الاقتراح العالية (0.48) للنوعين معاً.
        val prints = (audioSeeds + videoSeeds)
            .associate { personTrackKey(it) to print(it) } +
            (key to TrackVoiceprint(key, atAngle(0, 5, 0.48f), 0.9f))
        val audio = assignSpeakerAlbums(
            items, prints, state, mediaType = MediaType.AUDIO
        )
        assertTrue(
            audio.suggestions.none { it.track.id == "dual_a" }
        )
        val video = assignSpeakerAlbums(
            items, prints, state, mediaType = MediaType.VIDEO
        )
        // نسخة الفيديو لم تُرفض: تُسند تلقائياً لألبومها
        assertTrue(video.suggestions.isEmpty())
        assertTrue(
            video.albums.first { it.def.id == "v1" }
                .assignments.any { it.track.id == "dual_v" }
        )
    }

    @Test
    fun `legacy decision preserved for sister on move and remove`() {
        val (dualAudio, dualVideo) = dualPair("dual")
        val key = personTrackKey(dualAudio)
        val state = SpeakerAlbumState(
            albums = listOf(
                SpeakerAlbumDef(id = "legacy", name = "سمير"),
                SpeakerAlbumDef(
                    id = "a2", name = "آخر", mediaType = MediaType.AUDIO
                )
            ),
            confirmed = mapOf(AlbumDecisionKey(key) to "legacy"),
            cannotLink = setOf(AlbumDecisionKey(key) to "a2"),
            seeded = true
        )
        // نقل الصوت إلى a2: تأكيد الفيديو القديم يبقى
        // مكتوباً في legacy، ورفض الفيديو لـa2 يبقى.
        val moved = moveTrackToAlbum(
            state, key, "a2", "legacy", trackMediaType = MediaType.AUDIO
        )
        assertEquals(
            "a2", moved.confirmed[AlbumDecisionKey(key, MediaType.AUDIO)]
        )
        assertEquals(
            "legacy",
            moved.confirmed[AlbumDecisionKey(key, MediaType.VIDEO)]
        )
        assertTrue(
            AlbumDecisionKey(key, MediaType.VIDEO) to "a2" in
                moved.cannotLink
        )
        assertTrue(
            AlbumDecisionKey(key, MediaType.AUDIO) to "legacy" in
                moved.cannotLink
        )
        // إخراج الصوت من legacy مباشرة يبقي تأكيد أخته.
        val removed = removeTrackFromAlbum(
            state, key, "legacy", trackMediaType = MediaType.AUDIO
        )
        assertNull(
            removed.confirmed[AlbumDecisionKey(key, MediaType.AUDIO)]
        )
        assertEquals(
            "legacy",
            removed.confirmed[AlbumDecisionKey(key, MediaType.VIDEO)]
        )
    }

    // ---- صيد أخطاء مصاحب ----

    @Test
    fun `cold start proposal includes dual key in both types`() {
        val pairs = (0 until 3).map { dualPair("d$it") }
        val items = pairs.flatMap { listOf(it.first, it.second) }
        val prints = pairs.map { print(it.first) }
        val albums = proposeSpeakerAlbumsByType(
            voiceprints = prints,
            dominantNameOf = { "سمير مصطفى" },
            typesOfKey = typesOf(items)
        )
        assertEquals(2, albums.size)
        for (album in albums) {
            assertEquals(
                pairs.map { personTrackKey(it.first) }.toSet(),
                album.seedTrackKeys.toSet()
            )
        }
        assertEquals(
            setOf(MediaType.AUDIO, MediaType.VIDEO),
            albums.map { it.mediaType }.toSet()
        )
    }

    @Test
    fun `seed from overrides branches dual assignment`() {
        val (dualAudio, dualVideo) = dualPair("dual")
        val items = listOf(dualAudio, dualVideo)
        val overrides = PersonOverrides(
            trackAssignments = mapOf(
                personTrackKey(dualAudio) to "سمير مصطفى"
            )
        )
        val seeded = seedAlbumsFromPersonOverrides(
            SpeakerAlbumState(), overrides,
            typesOfKey = typesOf(items)
        )
        assertEquals(2, seeded.albums.size)
        assertEquals(2, seeded.confirmed.size)
        val audioId = seeded.confirmed[AlbumDecisionKey(
            personTrackKey(dualAudio), MediaType.AUDIO
        )]
        val videoId = seeded.confirmed[AlbumDecisionKey(
            personTrackKey(dualVideo), MediaType.VIDEO
        )]
        assertTrue(audioId != null && videoId != null && audioId != videoId)
        assertEquals(
            MediaType.AUDIO, seeded.album(audioId!!)!!.mediaType
        )
        assertEquals(
            MediaType.VIDEO, seeded.album(videoId!!)!!.mediaType
        )
    }

    @Test
    fun `declared album type keeps its id when split`() {
        // ألبوم صوت مصرَّح بذوره فيديو أكثر عدداً (دمج
        // قديم): معرّفه يبقى للصوت لا ينقلب فيديو.
        val audioSeed = item("as0")
        val videoSeeds = (0 until 3).map { item("vs$it", MediaType.VIDEO) }
        val items = listOf(audioSeed) + videoSeeds
        val state = SpeakerAlbumState(
            albums = listOf(
                SpeakerAlbumDef(
                    id = "album_audio_1", name = "سمير",
                    seedTrackKeys = items.map { personTrackKey(it) },
                    mediaType = MediaType.AUDIO
                )
            ),
            seeded = true
        )
        val result = splitMixedSpeakerAlbumsWithMap(state, typesOf(items))
        val audioAlbum = result.state.albums.single {
            it.mediaType == MediaType.AUDIO
        }
        assertEquals("album_audio_1", audioAlbum.id)
        assertEquals(
            "album_audio_1",
            result.albumIdFor("album_audio_1", MediaType.AUDIO)
        )
        assertEquals(
            "album_audio_1_video",
            result.albumIdFor("album_audio_1", MediaType.VIDEO)
        )
    }

    @Test
    fun `typed other confirmation does not pollute album profile`() {
        val seed = item("seed", artist = "")
        val (dualAudio, dualVideo) = dualPair("dual")
        val probe = item("probe", artist = "")
        val items = listOf(seed, dualAudio, dualVideo, probe)
        val dualKey = personTrackKey(dualAudio)
        val state = SpeakerAlbumState(
            albums = listOf(
                SpeakerAlbumDef(
                    id = "a1", name = "سمير",
                    seedTrackKeys = listOf(personTrackKey(seed)),
                    mediaType = MediaType.AUDIO
                )
            ),
            // تأكيد مكتوب للفيديو يشير خطأً لألبوم الصوت:
            // بصمته (محور آخر) لا تدخل ملف ألبوم الصوت.
            confirmed = mapOf(
                AlbumDecisionKey(dualKey, MediaType.VIDEO) to "a1"
            ),
            seeded = true
        )
        val prints = mapOf(
            personTrackKey(seed) to print(seed, axis = 0),
            dualKey to print(dualAudio, axis = 1),
            personTrackKey(probe) to TrackVoiceprint(
                personTrackKey(probe), atAngle(0, 5, 0.48f), 0.9f
            )
        )
        val result = assignSpeakerAlbums(
            items, prints, state, mediaType = MediaType.AUDIO
        )
        // بملف نظيف درجة probe ‏0.48 تُسند تلقائياً؛
        // بملوث تنزل دون العتبة فتبقى غير مصنّفة.
        assertTrue(result.suggestions.isEmpty())
        assertTrue(
            result.albums.first { it.def.id == "a1" }
                .assignments.any { it.track.id == "probe" }
        )
    }

    @Test
    fun `old and new decision lines decode side by side`() {
        val decoded = decodeSpeakerAlbumState(
            setOf(
                "seeded\t1",
                "album\ta1\tسمير\t\t0\t\tAUDIO",
                "album\tv1\tسمير\t\t0\t\tVIDEO",
                // سطر قديم بثلاثة حقول: قرار بلا نوع.
                "confirmed\tcontent://media/old\ta1",
                // سطرا الجولة 21 لنفس المفتاح بنوعين.
                "confirmed\tcontent://media/dual\ta1\tAUDIO",
                "confirmed\tcontent://media/dual\tv1\tVIDEO",
                "cannot\tcontent://media/dual\ta1\tVIDEO"
            )
        )
        assertEquals(
            "a1",
            decoded.confirmed[AlbumDecisionKey("content://media/old")]
        )
        assertEquals(
            "a1",
            decoded.confirmed[AlbumDecisionKey(
                "content://media/dual", MediaType.AUDIO
            )]
        )
        assertEquals(
            "v1",
            decoded.confirmed[AlbumDecisionKey(
                "content://media/dual", MediaType.VIDEO
            )]
        )
        assertTrue(
            AlbumDecisionKey("content://media/dual", MediaType.VIDEO) to
                "a1" in decoded.cannotLink
        )
        // وإعادة الترميز تحفظ الثلاثة بلا دهس.
        val roundtrip = decodeSpeakerAlbumState(
            encodeSpeakerAlbumState(decoded)
        )
        assertEquals(decoded.confirmed, roundtrip.confirmed)
        assertEquals(decoded.cannotLink, roundtrip.cannotLink)
    }
}

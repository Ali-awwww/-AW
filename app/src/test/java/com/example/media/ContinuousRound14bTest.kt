package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 14 (حزمة B) + ملاحظة علي 2026-12-13:
 * ألبومات بصمة الصوت منفصلة بالنوع، مصالحة مسح،
 * رفض/إنشاء مجلد شخص، استيراد للمكتبة، مؤقّت نهاية
 * مقطع مربوط بمقطعه، معادل عتاد، نقطة استئناف مخنوقة.
 */
class ContinuousRound14bTest {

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

    // ---- فصل الصوت عن الفيديو في بصمة الصوت ----

    @Test
    fun `cold start proposes separate audio and video albums`() {
        val audios = (0 until 4).map { item("a$it", MediaType.AUDIO) }
        val videos = (0 until 4).map { item("v$it", MediaType.VIDEO) }
        val all = audios + videos
        val byKey = all.associateBy { personTrackKey(it) }
        // بصمات متطابقة تماماً: بلا فصل لصارت عنقوداً واحداً مختلطاً.
        val albums = proposeSpeakerAlbumsByType(
            voiceprints = all.map { print(it) },
            typeOfKey = { byKey[it]?.mediaType },
            dominantNameOf = { "سمير مصطفى" }
        )
        assertEquals(2, albums.size)
        val audioAlbum = albums.single { it.mediaType == MediaType.AUDIO }
        val videoAlbum = albums.single { it.mediaType == MediaType.VIDEO }
        assertTrue(audioAlbum.seedTrackKeys.all { "a" in it })
        assertTrue(videoAlbum.seedTrackKeys.all { "v" in it })
        assertTrue(audioAlbum.id.startsWith("album_audio"))
        assertTrue(videoAlbum.id.startsWith("album_video"))
    }

    @Test
    fun `assignment never mixes types in one album`() {
        val audioSeeds = (0 until 3).map { item("as$it", MediaType.AUDIO) }
        val videoSeeds = (0 until 3).map { item("vs$it", MediaType.VIDEO) }
        val audioProbe = item("ap", MediaType.AUDIO)
        val videoProbe = item("vp", MediaType.VIDEO)
        val items = audioSeeds + videoSeeds + audioProbe + videoProbe
        val state = SpeakerAlbumState(
            albums = listOf(
                SpeakerAlbumDef(
                    id = "album_audio_1", name = "سمير",
                    seedTrackKeys = audioSeeds.map { personTrackKey(it) },
                    mediaType = MediaType.AUDIO
                ),
                SpeakerAlbumDef(
                    id = "album_video_1", name = "سمير",
                    seedTrackKeys = videoSeeds.map { personTrackKey(it) },
                    mediaType = MediaType.VIDEO
                )
            )
        )
        val prints = items.associate { personTrackKey(it) to print(it) }
        val result = assignSpeakerAlbums(items, prints, state)
        for (album in result.albums) {
            assertTrue(
                album.assignments.all { it.track.mediaType == album.mediaType }
            )
        }
        val audioAlbum = result.albums.single {
            it.mediaType == MediaType.AUDIO
        }
        assertTrue(audioAlbum.tracks.any { it.id == "ap" })
        assertTrue(audioAlbum.tracks.none { it.mediaType == MediaType.VIDEO })
        val videoAlbum = result.albums.single {
            it.mediaType == MediaType.VIDEO
        }
        assertTrue(videoAlbum.tracks.any { it.id == "vp" })

        // وطلب نوع بعينه يعيد ألبوماته ومقاطعه فقط.
        val audioOnly = assignSpeakerAlbums(
            items, prints, state, mediaType = MediaType.AUDIO
        )
        assertTrue(audioOnly.albums.all { it.mediaType == MediaType.AUDIO })
        assertEquals(
            audioSeeds.size + 1, audioOnly.diagnostics.totalTracks
        )
    }

    @Test
    fun `old mixed album expels other type and cross confirmed`() {
        val audioSeeds = (0 until 3).map { item("as$it", MediaType.AUDIO) }
        val videoSeed = item("vs0", MediaType.VIDEO)
        val items = audioSeeds + videoSeed
        val state = SpeakerAlbumState(
            albums = listOf(
                SpeakerAlbumDef(
                    id = "album_1", name = "سمير",
                    seedTrackKeys = items.map { personTrackKey(it) }
                    // mediaType null: ألبوم قديم قبل الفصل
                )
            ),
            confirmed = mapOf(
                AlbumDecisionKey(personTrackKey(videoSeed)) to "album_1"
            )
        )
        val prints = items.associate { personTrackKey(it) to print(it) }
        val result = assignSpeakerAlbums(items, prints, state)
        val album = result.albums.single()
        assertEquals(MediaType.AUDIO, album.mediaType)
        assertTrue(album.tracks.none { it.mediaType == MediaType.VIDEO })
        // الفيديو المؤكد قديماً في ألبوم الصوت لا يبقى فيه.
        assertTrue(
            result.unclassified.any { it.track.id == "vs0" }
        )
    }

    @Test
    fun `suggestion stays within same type`() {
        val audioSeeds = (0 until 3).map { item("as$it", MediaType.AUDIO) }
        // فيديو بصوته قريب من ألبوم الصوت وحده: لا اقتراح له فيه.
        val videoProbe = item("vp", MediaType.VIDEO)
        val items = audioSeeds + videoProbe
        val state = SpeakerAlbumState(
            albums = listOf(
                SpeakerAlbumDef(
                    id = "album_audio_1", name = "سمير",
                    seedTrackKeys = audioSeeds.map { personTrackKey(it) },
                    mediaType = MediaType.AUDIO
                )
            )
        )
        val prints = items.associate { personTrackKey(it) to print(it) }
        val result = assignSpeakerAlbums(items, prints, state)
        val probe = result.unclassified.single { it.track.id == "vp" }
        assertEquals(AlbumAssignReason.UNCLASSIFIED, probe.reason)
        assertNull(probe.suggestedAlbumId)
    }

    @Test
    fun `move and merge across types are rejected`() {
        val state = SpeakerAlbumState(
            albums = listOf(
                SpeakerAlbumDef(
                    id = "a1", name = "سمير", mediaType = MediaType.AUDIO
                ),
                SpeakerAlbumDef(
                    id = "v1", name = "سمير", mediaType = MediaType.VIDEO
                )
            )
        )
        val moved = moveTrackToAlbum(
            state, "key1", "a1", null, trackMediaType = MediaType.VIDEO
        )
        assertEquals(state, moved)
        assertEquals(state, mergeSpeakerAlbums(state, "v1", "a1"))
        // والنقل ضمن النوع يعمل.
        val ok = moveTrackToAlbum(
            state, "key1", "a1", null, trackMediaType = MediaType.AUDIO
        )
        assertEquals(
            "a1",
            ok.confirmed[AlbumDecisionKey("key1", MediaType.AUDIO)]
        )
    }

    @Test
    fun `album media type survives encode and old lines decode`() {
        val state = SpeakerAlbumState(
            albums = listOf(
                SpeakerAlbumDef(
                    id = "v1", name = "سمير", mediaType = MediaType.VIDEO
                )
            ),
            seeded = true
        )
        val decoded = decodeSpeakerAlbumState(encodeSpeakerAlbumState(state))
        assertEquals(MediaType.VIDEO, decoded.albums.single().mediaType)
        // سطر قديم بستة حقول: النوع null فيُستنتج عند الإسناد.
        val old = decodeSpeakerAlbumState(
            setOf("album\talbum_1\tسمير\t\t0\tkey1")
        )
        assertNull(old.albums.single().mediaType)
    }

    @Test
    fun `seed from overrides splits album per type`() {
        val audio = item("a1", MediaType.AUDIO)
        val video = item("v1", MediaType.VIDEO)
        val overrides = PersonOverrides(
            trackAssignments = mapOf(
                personTrackKey(audio) to "سمير",
                personTrackKey(video) to "سمير"
            )
        )
        val byKey = listOf(audio, video).associateBy { personTrackKey(it) }
        val seeded = seedAlbumsFromPersonOverrides(
            SpeakerAlbumState(), overrides,
            trackTypeOf = { byKey[it]?.mediaType }
        )
        assertEquals(2, seeded.albums.size)
        assertEquals(
            setOf(MediaType.AUDIO, MediaType.VIDEO),
            seeded.albums.map { it.mediaType }.toSet()
        )
        val audioAlbumId = seeded.confirmed[
            AlbumDecisionKey(personTrackKey(audio), MediaType.AUDIO)
        ]
        val videoAlbumId = seeded.confirmed[
            AlbumDecisionKey(personTrackKey(video), MediaType.VIDEO)
        ]
        assertNotNull(audioAlbumId)
        assertNotNull(videoAlbumId)
        assertTrue(audioAlbumId != videoAlbumId)
    }

    @Test
    fun `calibration pairs skip cross type`() {
        val audios = (0 until 3).map { item("a$it", MediaType.AUDIO) }
        val videos = (0 until 3).map { item("v$it", MediaType.VIDEO) }
        val all = audios + videos
        val byKey = all.associateBy { personTrackKey(it) }
        val (same, _) = calibrationPairScores(
            all.map { print(it) },
            nameKeyOf = { "سمير" },
            channelKeyOf = { "قناة" },
            typeOfKey = { byKey[it]?.mediaType }
        )
        // أزواج ضمن النوع فقط: 3+3 لا 15.
        assertEquals(6, same.size)
    }

    // ---- مصالحة المسح ----

    @Test
    fun `scan reconcile removes missing and updates tags`() {
        val kept = item("mediastore_audio_1").copy(
            title = "عنوان قديم", isFavorite = true, addedAtMs = 123L,
            artworkUri = "file:///cache/artwork/manual_x.jpg"
        )
        val gone = item("mediastore_audio_2")
        val imported = item("uuid-1")
        val fresh = item("mediastore_audio_1").copy(
            title = "عنوان جديد", album = "ألبوم"
        )
        val result = reconcileScannedLibrary(
            listOf(kept, gone, imported), listOf(fresh),
            authoritative = true
        )
        assertEquals(listOf("mediastore_audio_1", "uuid-1"),
            result.items.map { it.id })
        assertEquals(1, result.removedMissing)
        val updated = result.items.first()
        assertEquals("عنوان جديد", updated.title)
        assertEquals("ألبوم", updated.album)
        assertTrue(updated.isFavorite)
        assertEquals(123L, updated.addedAtMs)
        assertEquals("file:///cache/artwork/manual_x.jpg", updated.artworkUri)
    }

    @Test
    fun `scan reconcile without authority never deletes`() {
        val gone = item("mediastore_audio_2")
        val result = reconcileScannedLibrary(
            listOf(gone), emptyList(), authoritative = false
        )
        assertEquals(1, result.items.size)
        assertEquals(0, result.removedMissing)
    }

    // ---- مجلد شخص: رفض ----

    @Test
    fun `rejected person suggestion persists in encoding`() {
        val overrides = rejectPersonSuggestion(
            PersonOverrides(), "العفاسي", listOf("k1"), "مشاري العفاسي"
        )
        val decoded = decodePersonOverrides(encodePersonOverrides(overrides))
        assertEquals(overrides.rejectedSuggestions, decoded.rejectedSuggestions)
        assertTrue(
            personSuggestionKey("العفاسي", listOf("k1"), "مشاري العفاسي") in
                decoded.rejectedSuggestions
        )
    }

    // ---- استيراد للمكتبة ----

    @Test
    fun `import merges into library without duplicates`() {
        val existing = item("lib1", uri = "content://doc/song.mp3")
            .copy(isFavorite = true)
        val duplicate = item("uuid-new", uri = "content://doc/song.mp3")
        val fresh = item("uuid-2", uri = "content://doc/other.mp3")
        val resolved = resolveImportedItems(
            listOf(existing), listOf(duplicate, fresh)
        )
        assertEquals("lib1", resolved[0].id)
        assertTrue(resolved[0].isFavorite)
        val (merged, added) = mergeImportedIntoLibrary(
            listOf(existing), resolved
        )
        assertEquals(1, added)
        assertEquals(2, merged.size)
    }

    @Test
    fun `reimporting same files reuses playlist`() {
        val items = listOf(item("a"), item("b"))
        val playlist = Playlist(
            id = "pl1", name = "ملفات الجهاز", items = items
        )
        assertEquals(
            playlist,
            findReusableImportedPlaylist(listOf(playlist), items.reversed())
        )
        assertNull(
            findReusableImportedPlaylist(
                listOf(playlist), listOf(item("c"))
            )
        )
    }

    // ---- مؤقّت نهاية المقطع ----

    @Test
    fun `end of track timer refuses without track and binds to it`() {
        SleepTimerManager.cancel()
        assertFalse(SleepTimerManager.setEndOfTrack(null))
        assertFalse(SleepTimerManager.setEndOfTrack(""))
        assertEquals(SleepTimerMode.OFF, SleepTimerManager.mode.value)

        assertTrue(SleepTimerManager.setEndOfTrack("track-1"))
        assertEquals(
            SleepTimerMode.END_OF_TRACK, SleepTimerManager.mode.value
        )
        // انتقال لنفس المقطع لا يلغي، ولمقطع آخر يلغي.
        assertFalse(SleepTimerManager.onManualTrackChanged("track-1"))
        assertTrue(SleepTimerManager.onManualTrackChanged("track-2"))
        assertEquals(SleepTimerMode.OFF, SleepTimerManager.mode.value)
        SleepTimerManager.cancel()
    }

    // ---- معادل العتاد ----

    @Test
    fun `preset maps onto hardware bands by nearest frequency`() {
        // جهاز بثلاثة نطاقات: 100 / 1000 / 10000
        val levels = mapPresetLevelsToBands(
            presetLevelsDb = listOf(7, 5, 1, 0, 0),
            bandFrequenciesHz = listOf(100, 1000, 10000)
        )
        assertEquals(listOf(7, 1, 0), levels)
        // قصّ لمدى الجهاز.
        val clamped = mapPresetLevelsToBands(
            listOf(7, 5, 1, 0, 0), listOf(60), minDb = -6, maxDb = 6
        )
        assertEquals(listOf(6), clamped)
        assertEquals("3.6k", equalizerFreqLabel(3600))
        assertEquals("14k", equalizerFreqLabel(14000))
        assertEquals("230", equalizerFreqLabel(230))
        // سحب بمدى جهاز ±6.
        assertEquals(
            6, equalizerDragTargetDb(0f, -1000f, 100f, -6, 6)
        )
    }

    // ---- نقطة الاستئناف ----

    @Test
    fun `checkpoint writes are throttled but pause and seek flush`() {
        // نبضات 250ms أثناء التشغيل: لا كتابة قبل 5 ثوانٍ.
        assertFalse(
            shouldPersistCheckpoint(
                "pl\u0001t1", "pl\u0001t1", 1_000L, 1_250L,
                10_000L, 10_250L, isPlaying = true
            )
        )
        assertTrue(
            shouldPersistCheckpoint(
                "pl\u0001t1", "pl\u0001t1", 1_000L, 6_000L,
                10_000L, 15_000L, isPlaying = true
            )
        )
        // إيقاف مؤقت وتغيّر مقطع وقفزة بحث: كتابة فورية.
        assertTrue(
            shouldPersistCheckpoint(
                "pl\u0001t1", "pl\u0001t1", 1_000L, 1_250L,
                10_000L, 10_250L, isPlaying = false
            )
        )
        assertTrue(
            shouldPersistCheckpoint(
                "pl\u0001t1", "pl\u0001t2", 1_000L, 1_250L,
                10_000L, 0L, isPlaying = true
            )
        )
        assertTrue(
            shouldPersistCheckpoint(
                "pl\u0001t1", "pl\u0001t1", 1_000L, 1_250L,
                10_000L, 60_000L, isPlaying = true
            )
        )
    }
}

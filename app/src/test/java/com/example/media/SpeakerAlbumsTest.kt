package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

/**
 * الجولة 13 (حزمة A) — منطق ألبومات بصمة الصوت النقي
 * ببصمات مصطنعة مضبوطة الزاوية: حدود عتبة/هامش، مناطق
 * إسناد ثلاث، cannot-link، تلوث مثال، سقف 10، معايرة
 * ذاتية، وتعلّم من النقل/الرفض. لا نموذج في الاختبارات.
 */
class SpeakerAlbumsTest {

    /** متجه 192 بُعداً بقيم عند مؤشرات محددة. */
    private fun vec(vararg entries: Pair<Int, Float>): FloatArray {
        val vector = FloatArray(192)
        for ((index, value) in entries) vector[index] = value
        return l2Normalize(vector)
    }

    /** بصمة بزاوية θ من المحور [axis] نحو [toward]. */
    private fun atAngle(axis: Int, toward: Int, cosine: Float): FloatArray {
        val sine = sin(kotlin.math.acos(cosine.toDouble())).toFloat()
        return vec(axis to cosine, toward to sine)
    }

    private fun item(
        id: String,
        title: String = "محاضرة $id",
        artist: String = "",
        channel: String = ""
    ) = MediaItemData(
        id = id,
        title = title,
        artistOrDesc = artist,
        artist = artist,
        mediaUri = "content://media/$id",
        artworkUri = "",
        durationMs = 600_000,
        sourceChannel = channel
    )

    private fun voiceprint(item: MediaItemData, embedding: FloatArray) =
        TrackVoiceprint(personTrackKey(item), embedding, quality = 0.9f)

    // ---- رياضيات ----

    @Test
    fun `cosine and centroid behave`() {
        val a = vec(0 to 1f)
        val b = vec(1 to 1f)
        assertEquals(1f, cosineSimilarity(a, a), 0.001f)
        assertEquals(0f, cosineSimilarity(a, b), 0.001f)
        assertEquals(0.6f, cosineSimilarity(a, atAngle(0, 1, 0.6f)), 0.001f)
        val centroid = embeddingCentroid(listOf(a, a, b))!!
        assertTrue(cosineSimilarity(centroid, a) > cosineSimilarity(centroid, b))
        assertNull(embeddingCentroid(emptyList()))
    }

    @Test
    fun `album score blends centroid and top exemplars`() {
        val center = vec(0 to 1f)
        val probe = atAngle(0, 1, 0.5f)
        val exemplars = listOf(vec(0 to 1f), atAngle(0, 2, 0.9f), vec(3 to 1f))
        val score = albumVoiceScore(probe, center, exemplars)
        // 0.7*0.5 + 0.3*avg(0.5, ~0.45, 0) ≈ 0.445
        assertTrue(score in 0.40f..0.50f)
        assertEquals(0f, albumVoiceScore(probe, null, emptyList()), 0.001f)
    }

    // ---- تجميع البدء البارد ----

    @Test
    fun `clustering separates speakers and leaves outliers alone`() {
        val prints = mutableListOf<TrackVoiceprint>()
        // متحدث أ: 6 مقاطع حول المحور 0
        for (i in 0 until 6) {
            prints.add(
                TrackVoiceprint("a$i", atAngle(0, 10 + i, 0.85f))
            )
        }
        // متحدث ب: 5 مقاطع حول المحور 1
        for (i in 0 until 5) {
            prints.add(
                TrackVoiceprint("b$i", atAngle(1, 20 + i, 0.85f))
            )
        }
        // شاذان لا يشبهان أحداً
        prints.add(TrackVoiceprint("x1", vec(100 to 1f)))
        prints.add(TrackVoiceprint("x2", vec(101 to 1f)))

        val clusters = clusterVoiceprints(prints)
        val big = clusters.filter { it.size >= MIN_ALBUM_CLUSTER_SIZE }
        assertEquals(2, big.size)
        assertEquals(setOf(6, 5), big.map { it.size }.toSet())
        assertTrue(big.any { cluster -> cluster.all { it.startsWith("a") } })
        assertTrue(big.any { cluster -> cluster.all { it.startsWith("b") } })
        // الشاذان ليسا في أي عنقود كبير
        assertTrue(big.none { "x1" in it || "x2" in it })
    }

    @Test
    fun `propose albums caps at ten and skips small clusters`() {
        val clusters = (1..14).map { n ->
            (1..(20 - n)).map { "c${n}_$it" }
        } + listOf(listOf("s1", "s2"))
        val albums = proposeSpeakerAlbums(
            clusters,
            dominantNameOf = { members -> "اسم ${members.first()}" }
        )
        assertEquals(MAX_AUTO_ALBUMS, albums.size)
        assertTrue(albums.all { it.seedTrackKeys.size >= MIN_ALBUM_CLUSTER_SIZE })
        assertEquals("album_1", albums.first().id)
        assertTrue(albums.first().suggestedName.isNotBlank())
    }

    // ---- مناطق الإسناد ----

    private fun twoAlbumState(): Pair<SpeakerAlbumState, List<MediaItemData>> {
        val seedsA = (0 until 4).map { item("sa$it", artist = "سمير مصطفى") }
        val seedsB = (0 until 4).map { item("sb$it", artist = "مشاري العفاسي") }
        val state = SpeakerAlbumState(
            albums = listOf(
                SpeakerAlbumDef(
                    id = "album_1", name = "سمير مصطفى",
                    seedTrackKeys = seedsA.map { personTrackKey(it) }
                ),
                SpeakerAlbumDef(
                    id = "album_2", name = "مشاري العفاسي",
                    seedTrackKeys = seedsB.map { personTrackKey(it) }
                )
            ),
            seeded = true
        )
        return state to (seedsA + seedsB)
    }

    private fun seedPrints(
        seeds: List<MediaItemData>
    ): Map<String, TrackVoiceprint> = seeds.associate { seed ->
        val axis = if (seed.id.startsWith("sa")) 0 else 1
        personTrackKey(seed) to voiceprint(
            seed, atAngle(axis, 30 + seed.id.last().digitToInt(), 0.9f)
        )
    }

    @Test
    fun `assignment zones auto doubt-auto and unclassified`() {
        val (state, seeds) = twoAlbumState()
        val close = item("close")
        val borderline = item("borderline")
        val far = item("far")
        val items = seeds + listOf(close, borderline, far)
        val prints = seedPrints(seeds) + mapOf(
            personTrackKey(close) to voiceprint(close, atAngle(0, 50, 0.8f)),
            // درجة ~0.48: منطقة شك قريبة تُسند تلقائياً
            // ببوابات الهامش/الجودة/المركز الصارمة
            personTrackKey(borderline) to
                voiceprint(borderline, atAngle(0, 51, 0.48f)),
            personTrackKey(far) to voiceprint(far, vec(90 to 1f))
        )
        val result = assignSpeakerAlbums(items, prints, state)

        val albumA = result.albums.first { it.def.id == "album_1" }
        assertTrue(
            albumA.assignments.any {
                it.track.id == "close" &&
                    it.reason == AlbumAssignReason.VOICE
            }
        )
        // علي 2026-12-26: الشك تلقائي — منطقة القرب
        // ببوابات صارمة تُسند وحده بلا بطاقة تأكيد،
        // ولا اقتراحات معلقة أبداً.
        assertTrue(result.suggestions.isEmpty())
        assertTrue(
            albumA.assignments.any {
                it.track.id == "borderline" &&
                    it.reason == AlbumAssignReason.VOICE
            }
        )
        val farAssignment = result.unclassified
            .first { it.track.id == "far" }
        assertEquals(AlbumAssignReason.UNCLASSIFIED, farAssignment.reason)
        assertEquals(items.size, result.diagnostics.totalTracks)
        assertEquals(
            result.diagnostics.classifiedTracks +
                result.diagnostics.unclassifiedTracks,
            items.size
        )
    }

    @Test
    fun `narrow margin stays silent not a coin flip question`() {
        val (state, seeds) = twoAlbumState()
        // مقطع بين المتحدثين بالتساوي تقريباً: درجة عالية
        // لكن هامش ضيق — لا إسناد قسري ولا سؤال تخمين
        // (أولوية علي: اقتراح خاطئ أسوأ من غيابه).
        val between = item("between")
        val items = seeds + between
        val prints = seedPrints(seeds) + mapOf(
            personTrackKey(between) to voiceprint(
                between, vec(0 to 0.71f, 1 to 0.71f)
            )
        )
        val result = assignSpeakerAlbums(items, prints, state)
        val assignment = result.unclassified
            .firstOrNull { it.track.id == "between" }
        assertNotNull(assignment)
        assertEquals(AlbumAssignReason.UNCLASSIFIED, assignment!!.reason)
        assertTrue(assignment.margin < VOICE_SUGGEST_MARGIN)
    }

    @Test
    fun `confirmed track never moves and cannot-link blocks`() {
        val (state, seeds) = twoAlbumState()
        val moved = item("moved")
        val rejected = item("rejected")
        val items = seeds + listOf(moved, rejected)
        val prints = seedPrints(seeds) + mapOf(
            // صوته صوت أ لكن المستخدم نقله إلى ب
            personTrackKey(moved) to voiceprint(moved, atAngle(0, 50, 0.9f)),
            personTrackKey(rejected) to
                voiceprint(rejected, atAngle(0, 51, 0.33f))
        )
        var updated = moveTrackToAlbum(
            state, personTrackKey(moved), "album_2", "album_1"
        )
        updated = rejectAlbumSuggestion(
            updated, personTrackKey(rejected), "album_1"
        )
        val result = assignSpeakerAlbums(items, prints, updated)
        val albumB = result.albums.first { it.def.id == "album_2" }
        assertTrue(
            albumB.assignments.any {
                it.track.id == "moved" &&
                    it.reason == AlbumAssignReason.CONFIRMED
            }
        )
        // المرفوض لا يعود للألبوم نفسه تلقائياً أبداً
        assertTrue(result.suggestions.isEmpty())
        assertTrue(
            result.albums.first { it.def.id == "album_1" }
                .assignments.none { it.track.id == "rejected" }
        )
    }

    @Test
    fun `undecodable track falls back to name honestly`() {
        val (state, seeds) = twoAlbumState()
        val broken = item("broken", artist = "سمير مصطفى")
        val unknown = item("unknown")
        val items = seeds + listOf(broken, unknown)
        val prints = seedPrints(seeds) + mapOf(
            personTrackKey(broken) to TrackVoiceprint(
                personTrackKey(broken), null,
                failureReason = "صيغة صوت لا يفكّها الجهاز"
            )
        )
        val result = assignSpeakerAlbums(items, prints, state)
        val albumA = result.albums.first { it.def.id == "album_1" }
        val byName = albumA.assignments.first { it.track.id == "broken" }
        assertEquals(AlbumAssignReason.BY_NAME, byName.reason)
        assertEquals("بالاسم — تعذّر فكّ صوته", byName.reasonLabel("سمير"))
        val notScanned = result.unclassified.first { it.track.id == "unknown" }
        assertEquals("لم يُمسح صوته بعد", notScanned.note)
        assertEquals(1, result.diagnostics.failedTracks)
        assertEquals(1, result.diagnostics.notScannedTracks)
    }

    @Test
    fun `one wrong confirmed exemplar does not drag the album`() {
        val (state, seeds) = twoAlbumState()
        // مثال مؤكد خاطئ بصوت ب داخل ألبوم أ
        val wrong = item("wrong")
        val probeB = item("probeB")
        val items = seeds + listOf(wrong, probeB)
        val prints = seedPrints(seeds) + mapOf(
            personTrackKey(wrong) to voiceprint(wrong, atAngle(1, 60, 0.95f)),
            personTrackKey(probeB) to voiceprint(probeB, atAngle(1, 61, 0.85f))
        )
        val updated = moveTrackToAlbum(
            state, personTrackKey(wrong), "album_1", null
        )
        val result = assignSpeakerAlbums(items, prints, updated)
        // مقطع ب الحقيقي يذهب لألبوم ب لا لألبوم أ الملوث
        val albumB = result.albums.first { it.def.id == "album_2" }
        assertTrue(albumB.assignments.any { it.track.id == "probeB" })
    }

    // ---- تعلّم وقرارات ----

    @Test
    fun `move learns cannot-link and removes seed from source`() {
        val (state, seeds) = twoAlbumState()
        val seedKey = personTrackKey(seeds.first())
        val updated = moveTrackToAlbum(state, seedKey, "album_2", "album_1")
        assertEquals(
            "album_2", updated.confirmed[AlbumDecisionKey(seedKey)]
        )
        assertTrue(
            (AlbumDecisionKey(seedKey) to "album_1") in
                updated.cannotLink
        )
        assertTrue(seedKey !in updated.album("album_1")!!.seedTrackKeys)
    }

    @Test
    fun `remove merge delete create rename`() {
        val (state, seeds) = twoAlbumState()
        val key = personTrackKey(seeds.first())
        val removed = removeTrackFromAlbum(state, key, "album_1")
        assertTrue(key !in removed.album("album_1")!!.seedTrackKeys)
        assertTrue(
            (AlbumDecisionKey(key) to "album_1") in removed.cannotLink
        )

        val merged = mergeSpeakerAlbums(state, "album_2", "album_1")
        assertEquals(1, merged.albums.size)
        assertEquals(
            8, merged.album("album_1")!!.seedTrackKeys.size
        )

        val deleted = deleteSpeakerAlbum(state, "album_1")
        assertEquals(1, deleted.albums.size)

        val (created, id) = createSpeakerAlbum(state, "شخص جديد")
        assertNotNull(id)
        assertEquals(3, created.albums.size)
        assertTrue(created.album(id!!)!!.manual)

        val renamed = renameSpeakerAlbum(state, "album_1", "الاسم الصحيح")
        assertEquals("الاسم الصحيح", renamed.album("album_1")!!.name)
        // اسم فارغ لا يمسح
        assertEquals(
            "سمير مصطفى",
            renameSpeakerAlbum(state, "album_1", "  ")
                .album("album_1")!!.name
        )
    }

    @Test
    fun `state encode decode roundtrip and corrupt lines skipped`() {
        val (state, seeds) = twoAlbumState()
        var updated = moveTrackToAlbum(
            state, personTrackKey(seeds.first()), "album_2", "album_1"
        )
        updated = rejectAlbumSuggestion(updated, "content://x", "album_1")
        val decoded = decodeSpeakerAlbumState(
            encodeSpeakerAlbumState(updated) + setOf("سطر\tتالف", "album")
        )
        assertEquals(updated.albums, decoded.albums)
        assertEquals(updated.confirmed, decoded.confirmed)
        assertEquals(updated.cannotLink, decoded.cannotLink)
        assertEquals(updated.seeded, decoded.seeded)
    }

    @Test
    fun `seed albums from existing person overrides`() {
        val overrides = PersonOverrides(
            merges = mapOf("سمير" to "سمير مصطفى"),
            trackAssignments = mapOf(
                "content://media/t1" to "سمير مصطفى",
                "content://media/t2" to "مشاري العفاسي"
            )
        )
        val seeded = seedAlbumsFromPersonOverrides(
            SpeakerAlbumState(), overrides
        )
        assertEquals(2, seeded.albums.size)
        assertEquals(2, seeded.confirmed.size)
        // لا بذر فوق ألبومات قائمة
        val (state, _) = twoAlbumState()
        assertEquals(
            state, seedAlbumsFromPersonOverrides(state, overrides)
        )
    }

    // ---- معايرة ----

    @Test
    fun `calibration needs data and clamps thresholds`() {
        assertEquals(
            VoiceThresholds(),
            calibrateVoiceThresholds(List(5) { 0.6f }, List(5) { 0.0f })
        )
        val calibrated = calibrateVoiceThresholds(
            List(50) { 0.55f }, List(50) { 0.05f }
        )
        assertTrue(calibrated.calibrated)
        assertTrue(calibrated.auto in 0.30f..0.55f)
        assertTrue(calibrated.suggest < calibrated.auto)
        // توزيعات متداخلة بشدة: العتبة تبقى ضمن الحدود الآمنة
        val harsh = calibrateVoiceThresholds(
            List(50) { 0.2f }, List(50) { 0.3f }
        )
        assertTrue(harsh.auto >= 0.30f)
    }

    @Test
    fun `calibration pair scores split same and different`() {
        val prints = (0 until 6).map { i ->
            // جودة حقيقية: منخفضة الجودة تُستبعد من
            // أزواج المعايرة منذ الجولة 25.
            TrackVoiceprint(
                "k$i", atAngle(i % 2, 40 + i, 0.9f), quality = 0.9f
            )
        }
        val (same, different) = calibrationPairScores(
            prints,
            nameKeyOf = { key ->
                if (key.last().digitToInt() % 2 == 0) "أ" else "ب"
            },
            channelKeyOf = { "قناة" }
        )
        assertTrue(same.isNotEmpty() && different.isNotEmpty())
        assertTrue(same.average() > different.average() + 0.3)
    }
}

package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * الجولة 24 (حزمة A) — فرز بصمة الصوت ومجلد الشخص:
 * قياس البذرة بلا ذاتها (بذرة دخيلة في عنقود صغير
 * لا تُقترح ولا تُسند)، بوابة جودة التلقائي أشدّ
 * من السؤال لا ألين، بذور منخفضة الجودة لا تُلوّث
 * تجميعاً ولا ملف ألبوم، اسم ألبوم معاد تسميته لا
 * يلغي اسم أعضائه الغالب، معايرة منتشرة لا من أول
 * المكتبة، أزواج قرارات بسقف بلا حساب كل الأزواج،
 * نافذة مقصوصة فيها كلام لا تُرمى لصامتة، وبصمة
 * مخزَّنة تالفة تُقرأ فشلاً وتُعاد في المسح.
 * قاعدة علي: لا اقتراح إلا بثقة عالية.
 */
class ContinuousRound24aTest {

    private fun vec(vararg entries: Pair<Int, Float>): FloatArray {
        val vector = FloatArray(192)
        for ((index, value) in entries) vector[index] = value
        return l2Normalize(vector)
    }

    private fun atAngle(axis: Int, toward: Int, cosine: Float): FloatArray {
        val sine = sin(acos(cosine.toDouble())).toFloat()
        return vec(axis to cosine, toward to sine)
    }

    private fun item(
        id: String,
        artist: String = "",
        channel: String = "",
        mediaType: MediaType = MediaType.AUDIO
    ) = MediaItemData(
        id = id,
        title = "محاضرة $id",
        artistOrDesc = artist,
        artist = artist,
        mediaUri = "content://media/$id",
        artworkUri = "",
        durationMs = 600_000,
        mediaType = mediaType,
        sourceChannel = channel
    )

    private fun print(
        item: MediaItemData,
        embedding: FloatArray,
        quality: Float = 0.9f
    ) = TrackVoiceprint(personTrackKey(item), embedding, quality)

    // ---- استبعاد الذات ----

    @Test
    fun `stranger seed in small album is not suggested or assigned`() {
        // عنقود صغير: بذرتان لسمير وبذرة دخيلة لصوت
        // آخر. بذاتها في المركز وأعلى الأمثلة كانت
        // الدخيلة تُقترح/تُسند لألبوم لا تمتّ له.
        val seeds = listOf(item("s0"), item("s1"), item("stranger"))
        val other = (0 until 3).map { item("o$it") }
        val state = SpeakerAlbumState(
            albums = listOf(
                SpeakerAlbumDef(
                    id = "album_1", name = "سمير",
                    seedTrackKeys = seeds.map { personTrackKey(it) },
                    mediaType = MediaType.AUDIO
                ),
                SpeakerAlbumDef(
                    id = "album_2", name = "مشاري",
                    seedTrackKeys = other.map { personTrackKey(it) },
                    mediaType = MediaType.AUDIO
                )
            ),
            seeded = true
        )
        val prints = mapOf(
            personTrackKey(seeds[0]) to print(seeds[0], vec(0 to 1f)),
            personTrackKey(seeds[1]) to print(seeds[1], vec(0 to 1f)),
            personTrackKey(seeds[2]) to print(seeds[2], vec(5 to 1f))
        ) + other.associate {
            personTrackKey(it) to print(it, vec(1 to 1f))
        }
        val result = assignSpeakerAlbums(
            seeds + other, prints, state, mediaType = MediaType.AUDIO
        )
        val stranger = result.unclassified
            .single { it.track.id == "stranger" }
        assertEquals(AlbumAssignReason.UNCLASSIFIED, stranger.reason)
        assertNull(stranger.suggestedAlbumId)
        // البذرتان الأصليتان تبقيان في ألبومهما بلا ذات.
        val album1 = result.albums.first { it.def.id == "album_1" }
        assertEquals(
            setOf("s0", "s1"),
            album1.assignments.map { it.track.id }.toSet()
        )
    }

    @Test
    fun `shared seed alone does not suggest album merge`() {
        val shared = item("shared")
        val a1 = item("a1")
        val b1 = item("b1")
        val state = SpeakerAlbumState(
            albums = listOf(
                SpeakerAlbumDef(
                    id = "album_1", name = "سمير",
                    seedTrackKeys = listOf(
                        personTrackKey(shared), personTrackKey(a1)
                    ),
                    mediaType = MediaType.AUDIO
                ),
                SpeakerAlbumDef(
                    id = "album_2", name = "مشاري",
                    seedTrackKeys = listOf(
                        personTrackKey(shared), personTrackKey(b1)
                    ),
                    mediaType = MediaType.AUDIO
                )
            ),
            seeded = true
        )
        val prints = mapOf(
            personTrackKey(shared) to print(shared, vec(0 to 1f)),
            personTrackKey(a1) to print(a1, vec(0 to 1f)),
            personTrackKey(b1) to print(b1, vec(1 to 1f))
        )
        val result = assignSpeakerAlbums(
            listOf(shared, a1, b1), prints, state,
            mediaType = MediaType.AUDIO
        )
        assertTrue(result.mergeSuggestions.isEmpty())
    }

    // ---- بوابة الجودة ----

    private fun qualityFixture(quality: Float): SpeakerAlbumsResult {
        val seedsA = (0 until 4).map { item("sa$it") }
        val seedsB = (0 until 4).map { item("sb$it") }
        val probe = item("probe")
        val state = SpeakerAlbumState(
            albums = listOf(
                SpeakerAlbumDef(
                    id = "album_1", name = "سمير",
                    seedTrackKeys = seedsA.map { personTrackKey(it) },
                    mediaType = MediaType.AUDIO
                ),
                SpeakerAlbumDef(
                    id = "album_2", name = "مشاري",
                    seedTrackKeys = seedsB.map { personTrackKey(it) },
                    mediaType = MediaType.AUDIO
                )
            ),
            seeded = true
        )
        val prints = seedsA.associate {
            personTrackKey(it) to print(it, vec(0 to 1f))
        } + seedsB.associate {
            personTrackKey(it) to print(it, vec(1 to 1f))
        } + mapOf(
            personTrackKey(probe) to
                print(probe, atAngle(0, 2, 0.9f), quality)
        )
        return assignSpeakerAlbums(
            seedsA + seedsB + probe, prints, state,
            mediaType = MediaType.AUDIO
        )
    }

    @Test
    fun `mid quality high score stays unclassified silently`() {
        // جودة 0.27 ودرجة عالية: دون بوابة جودة
        // الإسناد التلقائي 0.30 فيبقى غير مصنّف
        // بصمت — لا إسناد صامت ولا بطاقة تأكيد
        // (علي 2026-12-26: الشك تلقائي).
        val mid = qualityFixture(0.27f)
        val asked = mid.unclassified.single { it.track.id == "probe" }
        assertEquals(AlbumAssignReason.UNCLASSIFIED, asked.reason)
        assertNull(asked.suggestedAlbumId)
        assertTrue(mid.suggestions.isEmpty())

        val low = qualityFixture(0.20f)
        val silent = low.unclassified.single { it.track.id == "probe" }
        assertEquals(AlbumAssignReason.UNCLASSIFIED, silent.reason)
        assertNull(silent.suggestedAlbumId)

        val high = qualityFixture(0.9f)
        assertTrue(
            high.albums.first { it.def.id == "album_1" }
                .assignments.any {
                    it.track.id == "probe" &&
                        it.reason == AlbumAssignReason.VOICE
                }
        )
    }

    // ---- بذور منخفضة الجودة ----

    @Test
    fun `low quality seed does not enter album profile`() {
        val genuine = item("genuine")
        val noisySeed = item("noisy")
        val probe = item("probe")
        val state = SpeakerAlbumState(
            albums = listOf(
                SpeakerAlbumDef(
                    id = "album_1", name = "سمير",
                    seedTrackKeys = listOf(
                        personTrackKey(genuine),
                        personTrackKey(noisySeed)
                    ),
                    mediaType = MediaType.AUDIO
                )
            ),
            seeded = true
        )
        val prints = mapOf(
            personTrackKey(genuine) to print(genuine, vec(0 to 1f)),
            personTrackKey(noisySeed) to
                print(noisySeed, vec(1 to 1f), quality = 0.1f),
            personTrackKey(probe) to print(probe, vec(1 to 1f))
        )
        val result = assignSpeakerAlbums(
            listOf(genuine, noisySeed, probe), prints, state,
            mediaType = MediaType.AUDIO
        )
        val probeAssignment = result.unclassified
            .single { it.track.id == "probe" }
        assertEquals(
            AlbumAssignReason.UNCLASSIFIED, probeAssignment.reason
        )
    }

    @Test
    fun `low quality prints do not seed cold start albums`() {
        val noisy = (0 until 4).map { item("n$it") }
        val clean = (0 until 4).map { item("c$it") }
        val prints = noisy.map {
            print(it, vec(0 to 1f), quality = 0.1f)
        } + clean.map { print(it, vec(1 to 1f)) }
        val proposed = proposeSpeakerAlbumsByType(
            voiceprints = prints,
            dominantNameOf = { "اسم" },
            typesOfKey = { setOf(MediaType.AUDIO) }
        )
        assertEquals(1, proposed.size)
        assertTrue(
            proposed.single().seedTrackKeys
                .all { it.startsWith("content://media/c") }
        )
    }

    // ---- اسم بديل ----

    @Test
    fun `renamed album still matches member dominant name`() {
        val seeds = (0 until 3).map {
            item("s$it", artist = "سمير مصطفى")
        }
        val failedProbe = item("probe", artist = "سمير مصطفى")
        val state = SpeakerAlbumState(
            albums = listOf(
                SpeakerAlbumDef(
                    id = "album_1", name = "أبو معاذ",
                    seedTrackKeys = seeds.map { personTrackKey(it) },
                    mediaType = MediaType.AUDIO
                )
            ),
            seeded = true
        )
        val prints = seeds.associate {
            personTrackKey(it) to print(it, vec(0 to 1f))
        } + mapOf(
            personTrackKey(failedProbe) to TrackVoiceprint(
                personTrackKey(failedProbe), null, 0f,
                "تعذّر فكّ صوته"
            )
        )
        val result = assignSpeakerAlbums(
            seeds + failedProbe, prints, state,
            mediaType = MediaType.AUDIO
        )
        val assignment = result.albums.single().assignments
            .single { it.track.id == "probe" }
        assertEquals(AlbumAssignReason.BY_NAME, assignment.reason)
    }

    // ---- بصمة تالفة ----

    @Test
    fun `nan album does not block a healthy album`() {
        val badSeed = item("bad")
        val goodSeeds = (0 until 3).map { item("g$it") }
        val probe = item("probe")
        val nan = FloatArray(192) { Float.NaN }
        val state = SpeakerAlbumState(
            albums = listOf(
                SpeakerAlbumDef(
                    id = "album_bad", name = "تالف",
                    seedTrackKeys = listOf(personTrackKey(badSeed)),
                    mediaType = MediaType.AUDIO
                ),
                SpeakerAlbumDef(
                    id = "album_good", name = "سمير",
                    seedTrackKeys = goodSeeds.map { personTrackKey(it) },
                    mediaType = MediaType.AUDIO
                )
            ),
            seeded = true
        )
        val prints = mapOf(
            personTrackKey(badSeed) to
                TrackVoiceprint(personTrackKey(badSeed), nan, 0.9f),
            personTrackKey(probe) to print(probe, vec(0 to 1f))
        ) + goodSeeds.associate {
            personTrackKey(it) to print(it, vec(0 to 1f))
        }
        val result = assignSpeakerAlbums(
            listOf(badSeed, probe) + goodSeeds, prints, state,
            mediaType = MediaType.AUDIO
        )
        assertTrue(
            result.albums.first { it.def.id == "album_good" }
                .assignments.any { it.track.id == "probe" }
        )
    }

    @Test
    fun `corrupt stored embedding reads as failure and rescans`() {
        val track = item("t1")
        val corrupt = VoiceprintEntity(
            trackKey = personTrackKey(track),
            fileFingerprint = "100:600000",
            modelVersion = VOICEPRINT_MODEL_VERSION,
            embedding = ByteArray(10) { 0x7F },
            quality = Float.NaN,
            failureReason = null,
            updatedAtMs = 1L
        )
        val read = corrupt.toTrackVoiceprint()
        assertNull(read.embedding)
        assertEquals(0f, read.quality)
        assertTrue(read.failureReason != null)
        assertFalse(storedEmbeddingUsable(corrupt))

        val plan = planVoiceprintScan(
            items = listOf(track),
            existing = mapOf(personTrackKey(track) to corrupt),
            fingerprintOf = { "100:600000" },
            retryFailed = false
        )
        assertEquals(listOf(track), plan.pending)
        assertEquals(0, plan.baseEmbedded)
    }

    // ---- معايرة منتشرة وأزواج قرارات ----

    @Test
    fun `exact calibration pairs spread across whole library`() {
        // مجموعتان بنفس الاسم والقناة وصوتين مختلفين:
        // أزواج «نفس الشخص» نصفها تشابه 1 ونصفها 0؛
        // أخذ أول السقف وحده كان يميل لمجموعة واحدة.
        val groupA = (0 until 30).map { item("a$it") }
        val groupB = (0 until 30).map { item("b$it") }
        val prints = groupA.map { print(it, vec(0 to 1f)) } +
            groupB.map { print(it, vec(1 to 1f)) }
        val (same, _) = calibrationPairScores(
            prints,
            nameKeyOf = { "سمير" },
            channelKeyOf = { "قناة" }
        )
        assertEquals(400, same.size)
        val zeros = same.count { it < 0.01f }
        assertTrue("zeros=$zeros", zeros in 150..250)
    }

    @Test
    fun `decision pairs capped without losing sides`() {
        val albumA = (0 until 300).map { item("a$it") }
        val albumB = (0 until 300).map { item("b$it") }
        val state = SpeakerAlbumState(
            albums = listOf(
                SpeakerAlbumDef(
                    id = "album_1", mediaType = MediaType.AUDIO
                ),
                SpeakerAlbumDef(
                    id = "album_2", mediaType = MediaType.AUDIO
                )
            ),
            confirmed = albumA.associate {
                AlbumDecisionKey(
                    personTrackKey(it), MediaType.AUDIO
                ) to "album_1"
            } + albumB.associate {
                AlbumDecisionKey(
                    personTrackKey(it), MediaType.AUDIO
                ) to "album_2"
            },
            seeded = true
        )
        val prints = (albumA.associate {
            personTrackKey(it) to print(it, vec(0 to 1f))
        } + albumB.associate {
            personTrackKey(it) to print(it, vec(1 to 1f))
        })
        val (same, different) = decisionPairScores(prints, state)
        assertEquals(200, same.size)
        assertEquals(200, different.size)
        assertTrue(same.all { it > 0.99f })
        assertTrue(different.all { it < 0.01f })
    }

    // ---- نوافذ الاستخراج ----

    @Test
    fun `clipped speech beats silent original window`() {
        val silent = WindowEnergy(rms = 0.001f, clippingRatio = 0f)
        val clipped = WindowEnergy(rms = 0.2f, clippingRatio = 0.2f)
        val clean = WindowEnergy(rms = 0.2f, clippingRatio = 0f)
        assertEquals(
            1,
            chooseSpeechWindowAttempt(listOf(silent, clipped, silent))
        )
        assertEquals(
            2,
            chooseSpeechWindowAttempt(listOf(silent, clipped, clean))
        )
        assertEquals(
            0,
            chooseSpeechWindowAttempt(listOf(silent, null, silent))
        )
    }

    @Test
    fun `agreeing clipped windows join a single clean window`() {
        val clean = vec(0 to 1f)
        val agreeing = atAngle(0, 1, 0.8f)
        val guest = vec(5 to 1f)
        val mixed = selectWindowEmbeddings(
            listOf(clean), listOf(agreeing, guest)
        )
        assertEquals(2, mixed.embeddings.size)
        assertTrue(mixed.mixedClipped)
        assertFalse(mixed.onlyClipped)

        val twoClean = selectWindowEmbeddings(
            listOf(clean, agreeing), listOf(agreeing)
        )
        assertEquals(2, twoClean.embeddings.size)
        assertFalse(twoClean.mixedClipped)

        val onlyClipped = selectWindowEmbeddings(
            emptyList(), listOf(agreeing)
        )
        assertTrue(onlyClipped.onlyClipped)
    }

    // ---- محاكاة قبل/بعد بوابة الجودة ----

    @Test
    fun `simulation with mid quality keeps false suggestions near zero`() {
        val random = Random(20261214)
        fun gaussian(): Double {
            val u1 = max(random.nextDouble(), 1e-9)
            val u2 = random.nextDouble()
            return sqrt(-2.0 * ln(u1)) * cos(2 * PI * u2)
        }
        fun unit(): FloatArray =
            l2Normalize(FloatArray(192) { gaussian().toFloat() })
        fun mix(vararg parts: Pair<Float, FloatArray>): FloatArray {
            val out = FloatArray(192)
            for ((weight, vector) in parts) {
                for (index in out.indices) {
                    out[index] += weight * vector[index]
                }
            }
            return l2Normalize(out)
        }
        val albumCount = 10
        val centers = MutableList(albumCount) { unit() }
        for ((a, b, rho) in listOf(
            Triple(0, 1, 0.35f), Triple(2, 3, 0.30f)
        )) {
            centers[b] = mix(
                rho to centers[a], sqrt(1f - rho * rho) to unit()
            )
        }
        val channels = List(albumCount) { unit() }
        val music = unit()
        fun track(
            center: FloatArray,
            channel: FloatArray?,
            kind: Int
        ): Pair<FloatArray, Float> {
            val weights = when (kind) {
                0 -> listOf(0.85f, 0.65f, 0.25f, 0.55f, 0.70f)
                1 -> listOf(0.68f, 0.75f, 0.35f, 0.65f, 0.42f)
                2 -> listOf(0.55f, 0.60f, 0.80f, 0.55f, 0.32f)
                // جودة بين البوابتين القديمتين 0.25/0.30.
                4 -> listOf(0.80f, 0.60f, 0.30f, 0.60f, 0.27f)
                else -> listOf(0.75f, 0.50f, 0.30f, 0.65f, 0.20f)
            }
            val parts = mutableListOf(
                weights[0] to center,
                weights[1] to unit(),
                weights[2] to music,
                weights[3] to unit()
            )
            if (channel != null) parts.add(0.35f to channel)
            if (kind == 3) parts.add(0.65f to unit())
            return mix(*parts.toTypedArray()) to weights[4]
        }
        val items = mutableListOf<MediaItemData>()
        val prints = mutableMapOf<String, TrackVoiceprint>()
        val albums = (0 until albumCount).map { albumIndex ->
            val seedKeys = (0 until 30).map { seedIndex ->
                val seed = item("sim_seed_${albumIndex}_$seedIndex")
                items.add(seed)
                val (embedding, quality) = track(
                    centers[albumIndex], channels[albumIndex],
                    if (random.nextDouble() < 0.8) 0 else 1
                )
                prints[personTrackKey(seed)] =
                    print(seed, embedding, quality)
                personTrackKey(seed)
            }
            SpeakerAlbumDef(
                id = "album_${albumIndex + 1}",
                name = "شخص $albumIndex",
                seedTrackKeys = seedKeys,
                mediaType = MediaType.AUDIO
            )
        }
        val truth = mutableMapOf<String, Int>()
        for (index in 0 until 600) {
            val albumIndex = index % albumCount
            val probe = item("sim_same_$index")
            items.add(probe)
            truth[probe.id] = albumIndex
            var center = centers[albumIndex]
            if (random.nextDouble() < 0.25) {
                center = mix(0.55f to center, 0.835f to unit())
            }
            val roll = random.nextDouble()
            val kind = when {
                roll < 0.50 -> 0
                roll < 0.72 -> 1
                roll < 0.82 -> 2
                roll < 0.93 -> 4
                else -> 3
            }
            val (embedding, quality) = track(
                center,
                if (random.nextDouble() < 0.7) {
                    channels[albumIndex]
                } else {
                    null
                },
                kind
            )
            prints[personTrackKey(probe)] =
                print(probe, embedding, quality)
        }
        for (index in 0 until 600) {
            val probe = item("sim_unrelated_$index")
            items.add(probe)
            truth[probe.id] = -1
            val center = if (random.nextDouble() < 0.35) {
                val albumIndex = random.nextInt(albumCount)
                val rho = 0.25f + random.nextFloat() * 0.20f
                mix(
                    rho to centers[albumIndex],
                    sqrt(1f - rho * rho) to unit()
                )
            } else {
                unit()
            }
            val roll = random.nextDouble()
            val kind = when {
                roll < 0.45 -> 0
                roll < 0.68 -> 1
                roll < 0.82 -> 2
                else -> 4
            }
            val (embedding, quality) = track(center, null, kind)
            prints[personTrackKey(probe)] =
                print(probe, embedding, quality)
        }
        val result = assignSpeakerAlbums(
            items, prints,
            SpeakerAlbumState(albums = albums, seeded = true),
            mediaType = MediaType.AUDIO
        )
        fun correct(trackId: String, albumId: String?): Boolean {
            val trueIndex = truth[trackId] ?: -1
            return trueIndex >= 0 &&
                albumId == "album_${trueIndex + 1}"
        }
        val auto = result.albums.flatMap { album ->
            album.assignments
                .filter { it.track.id in truth }
                .map { it to album.def.id }
        }
        val suggested = result.suggestions
            .filter { it.track.id in truth }
        val falseAuto = auto.count {
            !correct(it.first.track.id, it.second)
        }
        val falseSuggestions = suggested.count {
            !correct(it.track.id, it.suggestedAlbumId)
        }
        val covered = auto.count {
            correct(it.first.track.id, it.second)
        } + suggested.count {
            correct(it.track.id, it.suggestedAlbumId)
        }
        println(
            "SIM24 auto=${auto.size} falseAuto=$falseAuto " +
                "suggested=${suggested.size} " +
                "falseSuggestions=$falseSuggestions " +
                "sameCoverage=${covered / 600.0}"
        )
        assertTrue("falseAuto=$falseAuto", falseAuto <= 6)
        assertTrue(
            "falseSuggestions=$falseSuggestions",
            falseSuggestions <= 6
        )
        if (suggested.isNotEmpty()) {
            assertTrue(
                (suggested.size - falseSuggestions).toFloat() /
                    suggested.size >= 0.85f
            )
        }
        // علي 2026-12-26: الشك تلقائي ببوابات صارمة؛
        // ما كان سؤالاً ولا يجتازها يبقى غير مصنّف،
        // فالتغطية 416 بدل 420 وإسناد خاطئ صفر.
        assertTrue("covered=$covered", covered >= 410)
    }
}

package com.example.media

import androidx.work.WorkInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * الجولة 23 (حزمة C) — مجلد الشخص وبصمة الصوت:
 * سرعة مسح (جدول أطوار إعادة العيّنة، قصّ نافذة
 * الفك، خطة مسح تراكمية تعيد محاولة المتعذّر أخيراً،
 * استئناف بعد إيقاف نظام)، دقة تجميع (أمثلة مؤكدة
 * لا تحجبها البذور، بذور منتشرة ومتداخلة، بوابة
 * جودة، سقف مكافأة نص، لا بذر من مسح جزئي)،
 * اقتراحات دمج ألبومات برفض محفوظ وفصل نوع صارم،
 * ومعايرة بقرارات المستخدم ومفتاح ذاكرة يرى الوسوم.
 */
class ContinuousRound23cTest {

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
        mediaType: MediaType = MediaType.AUDIO,
        durationMs: Long = 600_000
    ) = MediaItemData(
        id = id,
        title = "محاضرة $id",
        artistOrDesc = artist,
        artist = artist,
        mediaUri = "content://media/$id",
        artworkUri = "",
        durationMs = durationMs,
        mediaType = mediaType,
        sourceChannel = channel
    )

    private fun print(
        item: MediaItemData,
        embedding: FloatArray,
        quality: Float = 0.9f
    ) = TrackVoiceprint(personTrackKey(item), embedding, quality)

    // ---- إعادة العيّنة بجدول الأطوار ----

    /** المرشح المباشر الأصلي مرجعاً للتكافؤ. */
    private fun resampleDirect(
        samples: FloatArray,
        sourceRate: Int,
        targetRate: Int = VOICE_SAMPLE_RATE
    ): FloatArray {
        val ratio = sourceRate.toDouble() / targetRate
        val outputLength =
            (samples.size / ratio).roundToInt().coerceAtLeast(1)
        val output = FloatArray(outputLength)
        val cutoff = min(1.0, targetRate.toDouble() / sourceRate)
        val halfWidth = 16
        for (outIndex in 0 until outputLength) {
            val center = outIndex * ratio
            val start = max(0, (center - halfWidth / cutoff).toInt())
            val end = min(
                samples.size - 1,
                (center + halfWidth / cutoff).toInt() + 1
            )
            var sum = 0.0
            var weightSum = 0.0
            for (inIndex in start..end) {
                val distance = (inIndex - center) * cutoff
                if (abs(distance) >= halfWidth) continue
                val sinc = if (abs(distance) < 1e-9) {
                    1.0
                } else {
                    sin(PI * distance) / (PI * distance)
                }
                val window = 0.5 + 0.5 * cos(PI * distance / halfWidth)
                val weight = sinc * window
                sum += samples[inIndex] * weight
                weightSum += weight
            }
            output[outIndex] = if (weightSum != 0.0) {
                (sum / weightSum).toFloat()
            } else {
                0f
            }
        }
        return output
    }

    @Test
    fun `polyphase resample matches direct filter`() {
        for (rate in listOf(48_000, 44_100, 32_000, 22_050, 8_000)) {
            val source = FloatArray(rate / 2) { index ->
                (sin(2 * PI * 440.0 * index / rate) * 0.4 +
                    sin(2 * PI * 1_700.0 * index / rate) * 0.2 +
                    sin(index * 0.37) * 0.05).toFloat()
            }
            val fast = resampleMono(source, rate)
            val direct = resampleDirect(source, rate)
            assertEquals(direct.size, fast.size)
            var maxError = 0f
            for (index in fast.indices) {
                maxError = max(maxError, abs(fast[index] - direct[index]))
            }
            assertTrue("rate=$rate maxError=$maxError", maxError < 0.002f)
        }
    }

    // ---- قصّ نافذة الفك ومهلة التوقف ----

    @Test
    fun `window frame trim drops pre-window sync frames`() {
        // مخزن يبدأ ثانية قبل النافذة عند 16kHz.
        val trim = windowFrameTrim(
            presentationUs = 9_000_000,
            frameCount = 32_000,
            sampleRate = 16_000,
            windowStartUs = 10_000_000,
            windowEndUs = 16_000_000
        )
        assertEquals(16_000 until 32_000, trim)
        // مخزن كله قبل النافذة أو بعدها: لا شيء.
        assertNull(
            windowFrameTrim(1_000_000, 16_000, 16_000, 10_000_000, 16_000_000)
        )
        assertNull(
            windowFrameTrim(
                20_000_000, 16_000, 16_000, 10_000_000, 16_000_000
            )
        )
        // تجاوز نهاية النافذة يُقصّ عندها.
        val tail = windowFrameTrim(
            presentationUs = 15_000_000,
            frameCount = 32_000,
            sampleRate = 16_000,
            windowStartUs = 10_000_000,
            windowEndUs = 16_000_000
        )
        assertEquals(0 until 16_000, tail)
        // طابع صفر غير موثوق: يُحفَظ المخزن كالسابق.
        assertEquals(
            0 until 100,
            windowFrameTrim(0, 100, 16_000, 10_000_000, 16_000_000)
        )
    }

    @Test
    fun `decode stall gate bounds a hung codec`() {
        assertFalse(decodeWindowStalled(5_000, 5_000))
        assertTrue(decodeWindowStalled(5_000, 10_001))
        assertTrue(decodeWindowStalled(30_001, 0))
    }

    // ---- خطة المسح والاستئناف ----

    private fun entity(
        item: MediaItemData,
        fingerprint: String,
        embedding: ByteArray?,
        failure: String? = null
    ) = VoiceprintEntity(
        trackKey = personTrackKey(item),
        fileFingerprint = fingerprint,
        modelVersion = VOICEPRINT_MODEL_VERSION,
        embedding = embedding,
        quality = if (embedding != null) 0.9f else 0f,
        failureReason = failure,
        updatedAtMs = 1L
    )

    @Test
    fun `scan plan retries failures last and counts cumulatively`() {
        val done = item("done")
        val failed = item("failed")
        val fresh = item("fresh")
        val changed = item("changed")
        val unknownSize = item("unknown")
        val items = listOf(failed, done, fresh, changed, unknownSize)
        val existing = mapOf(
            personTrackKey(done) to
                entity(done, "100:600000", embeddingToFp16Bytes(vec(0 to 1f))),
            personTrackKey(failed) to
                entity(failed, "100:600000", null, "تعذّر الوصول"),
            personTrackKey(changed) to
                entity(changed, "100:600000", embeddingToFp16Bytes(vec(0 to 1f))),
            personTrackKey(unknownSize) to
                entity(unknownSize, "-1:600000", embeddingToFp16Bytes(vec(0 to 1f)))
        )
        val queried = mutableListOf<String>()
        val plan = planVoiceprintScan(
            items = items,
            existing = existing,
            fingerprintOf = { candidate ->
                queried.add(candidate.id)
                if (candidate.id == "changed") {
                    "200:600000"
                } else {
                    "100:600000"
                }
            },
            retryFailed = true
        )
        // الجديد/المتغيّر أولاً بترتيب المكتبة، والمتعذّر أخيراً.
        assertEquals(
            listOf("fresh", "changed", "failed"),
            plan.pending.map { it.id }
        )
        assertEquals(5, plan.total)
        assertEquals(2, plan.alreadyDone)
        assertEquals(2, plan.baseEmbedded)
        assertEquals(0, plan.baseFailed)
        // بصمة المتغيّر والمتعذّر محسوبة مرة وتُعاد عند الحفظ.
        assertEquals(
            "200:600000",
            plan.fingerprintByKey[personTrackKey(changed)]
        )
        // حجم مجهول ثابت لا يُستعلَم من جديد، والجديد
        // لا يُستعلَم في التخطيط أصلاً.
        assertFalse("unknown" in queried)
        assertFalse("fresh" in queried)

        // بلا إعادة محاولة (تزايدي): المتعذّر منجز فاشل.
        val incremental = planVoiceprintScan(
            items, existing,
            fingerprintOf = { "100:600000" },
            retryFailed = false
        )
        assertFalse(incremental.pending.any { it.id == "failed" })
        assertEquals(1, incremental.baseFailed)
    }

    @Test
    fun `system stop retries but user cancel does not`() {
        assertTrue(
            shouldRetryVoiceprintScan(WorkInfo.STOP_REASON_QUOTA)
        )
        assertTrue(
            shouldRetryVoiceprintScan(
                WorkInfo.STOP_REASON_FOREGROUND_SERVICE_TIMEOUT
            )
        )
        assertTrue(
            shouldRetryVoiceprintScan(WorkInfo.STOP_REASON_TIMEOUT)
        )
        assertFalse(
            shouldRetryVoiceprintScan(
                WorkInfo.STOP_REASON_CANCELLED_BY_APP
            )
        )
        assertFalse(
            shouldRetryVoiceprintScan(WorkInfo.STOP_REASON_USER)
        )
        assertFalse(
            shouldRetryVoiceprintScan(WorkInfo.STOP_REASON_NOT_STOPPED)
        )
        assertFalse(
            shouldRetryVoiceprintScan(WorkInfo.STOP_REASON_UNKNOWN)
        )
    }

    // ---- أمثلة مؤكدة وبذور منتشرة ----

    @Test
    fun `confirmed exemplars are not crowded out by fifty seeds`() {
        val seeds = (0 until 50).map { item("seed$it") }
        val confirmed = (0 until 20).map { item("confirmed$it") }
        val probe = item("probe")
        val state = SpeakerAlbumState(
            albums = listOf(
                SpeakerAlbumDef(
                    id = "album_1", name = "شخص",
                    seedTrackKeys = seeds.map { personTrackKey(it) },
                    mediaType = MediaType.AUDIO
                )
            ),
            confirmed = confirmed.associate {
                AlbumDecisionKey(personTrackKey(it), MediaType.AUDIO) to
                    "album_1"
            },
            seeded = true
        )
        val prints = (seeds.associate {
            personTrackKey(it) to print(it, vec(0 to 1f))
        } + confirmed.associate {
            personTrackKey(it) to print(it, vec(1 to 1f))
        } + mapOf(
            personTrackKey(probe) to
                print(probe, atAngle(1, 2, 0.8f))
        ))
        val result = assignSpeakerAlbums(
            seeds + confirmed + probe, prints, state,
            mediaType = MediaType.AUDIO
        )
        val probeAssignment = result.albums.single().assignments
            .firstOrNull { it.track.id == "probe" }
        assertEquals(
            AlbumAssignReason.VOICE, probeAssignment?.reason
        )
    }

    @Test
    fun `spread take and proposed seeds cover whole cluster`() {
        assertEquals(
            listOf(0, 40, 80, 120, 160),
            spreadTake((0 until 200).toList(), 5)
        )
        assertEquals(
            listOf(1, 2, 3), spreadTake(listOf(1, 2, 3), 50)
        )
        val members = (0 until 200).map { "m$it" }
        val album = proposeSpeakerAlbums(
            listOf(members), dominantNameOf = { "شخص" }
        ).single()
        assertEquals(MAX_ALBUM_EXEMPLARS, album.seedTrackKeys.size)
        assertTrue("m196" in album.seedTrackKeys)
        assertTrue("m100" in album.seedTrackKeys)
    }

    @Test
    fun `merged album seeds interleave both sides`() {
        val state = SpeakerAlbumState(
            albums = listOf(
                SpeakerAlbumDef(
                    id = "a", name = "أ",
                    seedTrackKeys = (0 until 50).map { "a$it" }
                ),
                SpeakerAlbumDef(
                    id = "b", name = "ب",
                    seedTrackKeys = (0 until 50).map { "b$it" }
                )
            ),
            seeded = true
        )
        val merged = mergeSpeakerAlbums(state, "b", "a")
        val seeds = merged.album("a")!!.seedTrackKeys
        assertEquals(MAX_ALBUM_EXEMPLARS, seeds.size)
        assertTrue(seeds.any { it.startsWith("a") })
        assertTrue(seeds.any { it.startsWith("b") })
    }

    // ---- بوابة جودة وسقف مكافأة ----

    private fun twoAlbumFixture(
        probe: MediaItemData,
        probePrint: TrackVoiceprint
    ): SpeakerAlbumsResult {
        val seedsA = (0 until 4).map {
            item("sa$it", artist = "سمير", channel = "قناة سمير")
        }
        val seedsB = (0 until 4).map {
            item("sb$it", artist = "مشاري", channel = "قناة مشاري")
        }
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
        } + mapOf(personTrackKey(probe) to probePrint)
        return assignSpeakerAlbums(
            seedsA + seedsB + probe, prints, state,
            mediaType = MediaType.AUDIO
        )
    }

    @Test
    fun `low quality voiceprint stays silent not a question`() {
        val probe = item("probe")
        val low = twoAlbumFixture(
            probe, print(probe, atAngle(0, 2, 0.9f), quality = 0.1f)
        )
        val silent = low.unclassified.single { it.track.id == "probe" }
        assertEquals(AlbumAssignReason.UNCLASSIFIED, silent.reason)
        assertNull(silent.suggestedAlbumId)

        val high = twoAlbumFixture(
            probe, print(probe, atAngle(0, 2, 0.9f), quality = 0.9f)
        )
        assertTrue(
            high.albums.first { it.def.id == "album_1" }
                .assignments.any {
                    it.track.id == "probe" &&
                        it.reason == AlbumAssignReason.VOICE
                }
        )
    }

    @Test
    fun `text bonus cap cannot flip a clear voice margin`() {
        // صوتاً: أ 0.50 وب 0.46. اسم وقناة ب معاً كانا
        // يرفعانه 0.085 فيقلبان ويسندان تلقائياً؛
        // بالسقف هامشه ضيق فلا إسناد ولا سؤال.
        val probe = item(
            "probe", artist = "مشاري", channel = "قناة مشاري"
        )
        val rest = sqrt(1f - 0.50f * 0.50f - 0.46f * 0.46f)
        val result = twoAlbumFixture(
            probe,
            print(probe, vec(0 to 0.50f, 1 to 0.46f, 2 to rest))
        )
        val assignment = result.unclassified
            .single { it.track.id == "probe" }
        assertEquals(AlbumAssignReason.UNCLASSIFIED, assignment.reason)
        assertTrue(assignment.margin < VOICE_SUGGEST_MARGIN)
    }

    // ---- اقتراحات دمج الألبومات ----

    @Test
    fun `merge suggestion for split speaker and reject persists`() {
        val seedsA = (0 until 6).map { item("sa$it") }
        val seedsB = (0 until 3).map { item("sb$it") }
        val seedsVideo = (0 until 3).map {
            item("sv$it", mediaType = MediaType.VIDEO)
        }
        val state = SpeakerAlbumState(
            albums = listOf(
                SpeakerAlbumDef(
                    id = "album_1", name = "سمير محاضرات",
                    seedTrackKeys = seedsA.map { personTrackKey(it) },
                    mediaType = MediaType.AUDIO
                ),
                SpeakerAlbumDef(
                    id = "album_2", name = "سمير تلاوة",
                    seedTrackKeys = seedsB.map { personTrackKey(it) },
                    mediaType = MediaType.AUDIO
                ),
                SpeakerAlbumDef(
                    id = "album_v", name = "سمير فيديو",
                    seedTrackKeys =
                        seedsVideo.map { personTrackKey(it) },
                    mediaType = MediaType.VIDEO
                )
            ),
            seeded = true
        )
        val prints = (seedsA + seedsB + seedsVideo).associate {
            personTrackKey(it) to print(it, atAngle(0, 5, 0.95f))
        }
        val items = seedsA + seedsB + seedsVideo
        val result = assignSpeakerAlbums(
            items, prints, state, mediaType = MediaType.AUDIO
        )
        // اقتراح واحد صوتي، الأصغر في الأكبر، ولا عبر النوعين.
        val suggestion = result.mergeSuggestions.single()
        assertEquals("album_2", suggestion.fromAlbumId)
        assertEquals("album_1", suggestion.intoAlbumId)
        assertTrue(
            suggestion.similarity >= VOICE_MERGE_SUGGEST_SIMILARITY
        )

        val rejected = rejectSpeakerAlbumMerge(
            state, "album_1", "album_2"
        )
        assertTrue(
            assignSpeakerAlbums(
                items, prints, rejected, mediaType = MediaType.AUDIO
            ).mergeSuggestions.isEmpty()
        )
        // الرفض يصمد في الترميز والحذف ينظّفه.
        val restored = decodeSpeakerAlbumState(
            encodeSpeakerAlbumState(rejected)
        )
        assertTrue(restored.isAlbumMergeRejected("album_2", "album_1"))
        assertTrue(
            deleteSpeakerAlbum(rejected, "album_2")
                .rejectedAlbumMerges.isEmpty()
        )
    }

    @Test
    fun `same name with moderate voice similarity suggests merge`() {
        val seedsA = (0 until 4).map { item("sa$it") }
        val seedsB = (0 until 4).map { item("sb$it") }
        fun stateWith(nameB: String) = SpeakerAlbumState(
            albums = listOf(
                SpeakerAlbumDef(
                    id = "album_1", name = "سمير مصطفى",
                    seedTrackKeys = seedsA.map { personTrackKey(it) },
                    mediaType = MediaType.AUDIO
                ),
                SpeakerAlbumDef(
                    id = "album_2", name = nameB,
                    seedTrackKeys = seedsB.map { personTrackKey(it) },
                    mediaType = MediaType.AUDIO
                )
            ),
            seeded = true
        )
        // تشابه مركزي 0.35: دون عتبة الصوت وحده.
        val prints = seedsA.associate {
            personTrackKey(it) to print(it, vec(0 to 1f))
        } + seedsB.associate {
            personTrackKey(it) to print(it, atAngle(0, 1, 0.35f))
        }
        assertEquals(
            1,
            assignSpeakerAlbums(
                seedsA + seedsB, prints, stateWith("سمير مصطفى"),
                mediaType = MediaType.AUDIO
            ).mergeSuggestions.size
        )
        assertTrue(
            assignSpeakerAlbums(
                seedsA + seedsB, prints, stateWith("شخص آخر"),
                mediaType = MediaType.AUDIO
            ).mergeSuggestions.isEmpty()
        )
    }

    // ---- معايرة بقرارات المستخدم ----

    @Test
    fun `decision pairs calibrate from confirmed and rejected`() {
        val a1 = item("a1")
        val a2 = item("a2")
        val b1 = item("b1")
        val rejectedTrack = item("r1")
        val videoConfirmed = item("v1", mediaType = MediaType.VIDEO)
        val state = SpeakerAlbumState(
            albums = listOf(
                SpeakerAlbumDef(id = "album_1", mediaType = MediaType.AUDIO),
                SpeakerAlbumDef(id = "album_2", mediaType = MediaType.AUDIO)
            ),
            confirmed = mapOf(
                AlbumDecisionKey(personTrackKey(a1), MediaType.AUDIO) to
                    "album_1",
                AlbumDecisionKey(personTrackKey(a2), MediaType.AUDIO) to
                    "album_1",
                AlbumDecisionKey(personTrackKey(b1), MediaType.AUDIO) to
                    "album_2",
                AlbumDecisionKey(
                    personTrackKey(videoConfirmed), MediaType.VIDEO
                ) to "album_2"
            ),
            cannotLink = setOf(
                AlbumDecisionKey(
                    personTrackKey(rejectedTrack), MediaType.AUDIO
                ) to "album_1"
            ),
            seeded = true
        )
        val prints = mapOf(
            personTrackKey(a1) to print(a1, vec(0 to 1f)),
            personTrackKey(a2) to print(a2, atAngle(0, 3, 0.8f)),
            personTrackKey(b1) to print(b1, vec(1 to 1f)),
            personTrackKey(rejectedTrack) to
                print(rejectedTrack, atAngle(0, 4, 0.6f)),
            personTrackKey(videoConfirmed) to
                print(videoConfirmed, vec(0 to 1f))
        )
        val (same, different) = decisionPairScores(prints, state)
        // زوج مؤكد واحد في الألبوم نفسه بتشابه 0.8.
        assertEquals(1, same.size)
        assertEquals(0.8f, same.single(), 0.01f)
        // مختلف: مؤكدا ألبومين (2 زوج) + مرفوض مقابل
        // مؤكدي الألبوم المرفوض (2) — والفيديو لا يعايِر صوتاً.
        assertEquals(4, different.size)
        assertTrue(different.all { it < 0.65f })
    }

    @Test
    fun `calibration cache key sees tags embeddings and decisions`() {
        val track = item("t1")
        val prints = mapOf(
            personTrackKey(track) to print(track, vec(0 to 1f))
        )
        val state = SpeakerAlbumState(seeded = true)
        fun key(
            name: String,
            voiceprints: Map<String, TrackVoiceprint>,
            albumState: SpeakerAlbumState
        ) = calibrationCacheKey(
            voiceprints,
            nameKeyOf = { name },
            channelKeyOf = { "" },
            typeOfKey = { MediaType.AUDIO },
            state = albumState
        )
        val base = key("سمير", prints, state)
        assertEquals(base, key("سمير", prints, state))
        // تحرير وسوم يبدّل الاسم: مفتاح جديد.
        assertNotEquals(base, key("مشاري", prints, state))
        // إعادة مسح تبدّل البصمة: مفتاح جديد.
        val rescanned = mapOf(
            personTrackKey(track) to print(track, vec(1 to 1f))
        )
        assertNotEquals(base, key("سمير", rescanned, state))
        // نقل مؤكد جديد: مفتاح جديد.
        val decided = state.copy(
            confirmed = mapOf(
                AlbumDecisionKey(personTrackKey(track), MediaType.AUDIO) to
                    "album_1"
            )
        )
        assertNotEquals(base, key("سمير", prints, decided))
    }

    // ---- لا بذر من مسح جزئي ----

    @Test
    fun `cold start seeding waits for a complete scan`() {
        // 200 من 1438: لا بذر.
        assertFalse(shouldSeedSpeakerAlbums(200, 1438, 190))
        // اكتمل المسح: بذر.
        assertTrue(shouldSeedSpeakerAlbums(1438, 1438, 1300))
        // تنزيلات جديدة قليلة بعد اكتمال: بذر.
        assertTrue(shouldSeedSpeakerAlbums(1430, 1438, 1300))
        // مكتبة صغيرة ممسوحة: بذر.
        assertTrue(shouldSeedSpeakerAlbums(10, 10, 9))
        // بلا بصمات كافية: لا بذر ولو اكتمل.
        assertFalse(shouldSeedSpeakerAlbums(100, 100, 2))
    }

    @Test
    fun `proposed album name comes from its own media type`() {
        val prints = (0 until 4).map {
            TrackVoiceprint("k$it", atAngle(0, 5, 0.95f), 0.9f)
        }
        val albums = proposeSpeakerAlbumsByType(
            voiceprints = prints,
            dominantNameOf = { "اسم عام" },
            typesOfKey = {
                setOf(MediaType.AUDIO, MediaType.VIDEO)
            },
            dominantNameOfType = { _, type ->
                if (type == MediaType.AUDIO) "اسم الصوت" else "اسم الفيديو"
            }
        )
        assertEquals(
            "اسم الصوت",
            albums.single { it.mediaType == MediaType.AUDIO }
                .suggestedName
        )
        assertEquals(
            "اسم الفيديو",
            albums.single { it.mediaType == MediaType.VIDEO }
                .suggestedName
        )
    }

    /**
     * محاكاة أصوات متنوعة أقرب للحقيقي (أولوية علي
     * 2026-12-13 21:47): مراكز متحدثين بعضها متشابه،
     * أثر جلسة وقناة، موسيقى خلفية مشتركة، ضجيج،
     * ضيف، وتحوّل أسلوب (تلاوة/محاضرة). القياس
     * الكامل قبل/بعد في تعليق العتبات؛ هنا حارس
     * دائم: أسئلة خاطئة شبه معدومة ودقة سؤال عالية
     * ولو قلّت التغطية.
     */
    @Test
    fun `diverse voice simulation keeps false suggestions near zero`() {
        val random = Random(20261213)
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
                rho to centers[a],
                sqrt(1f - rho * rho) to unit()
            )
        }
        val channels = List(albumCount) { unit() }
        val music = unit()
        fun track(
            center: FloatArray,
            channel: FloatArray?,
            kind: Int
        ): Pair<FloatArray, Float> {
            val (wCenter, wSession, wMusic, wNoise, quality) =
                when (kind) {
                    0 -> listOf(0.85f, 0.65f, 0.25f, 0.55f, 0.70f)
                    1 -> listOf(0.68f, 0.75f, 0.35f, 0.65f, 0.42f)
                    2 -> listOf(0.55f, 0.60f, 0.80f, 0.55f, 0.32f)
                    else -> listOf(0.75f, 0.50f, 0.30f, 0.65f, 0.20f)
                }
            val parts = mutableListOf(
                wCenter to center,
                wSession to unit(),
                wMusic to music,
                wNoise to unit()
            )
            if (channel != null) parts.add(0.35f to channel)
            if (kind == 3) parts.add(0.65f to unit()) // ضيف
            return mix(*parts.toTypedArray()) to quality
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
                roll < 0.60 -> 0
                roll < 0.85 -> 1
                roll < 0.95 -> 2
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
                roll < 0.55 -> 0
                roll < 0.80 -> 1
                else -> 2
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
        val auto = result.albums.flatMap { album ->
            album.assignments
                .filter {
                it.track.id.startsWith("sim_same_") ||
                    it.track.id.startsWith("sim_unrelated_")
            }
                .map { it to album.def.id }
        }
        val suggested = result.suggestions
            .filter {
                it.track.id.startsWith("sim_same_") ||
                    it.track.id.startsWith("sim_unrelated_")
            }
        fun correctAlbum(trackId: String, albumId: String?): Boolean {
            val trueIndex = truth[trackId] ?: -1
            return trueIndex >= 0 &&
                albumId == "album_${trueIndex + 1}"
        }
        val falseAuto = auto.count {
            !correctAlbum(it.first.track.id, it.second)
        }
        val falseSuggestions = suggested.count {
            !correctAlbum(it.track.id, it.suggestedAlbumId)
        }
        val sameAuto = auto.count {
            correctAlbum(it.first.track.id, it.second)
        }
        println(
            "SIM auto=${auto.size} falseAuto=$falseAuto " +
                "suggested=${suggested.size} " +
                "falseSuggestions=$falseSuggestions " +
                "sameAutoCoverage=${sameAuto / 600.0}"
        )
        // سؤال خاطئ أسوأ من غيابه: شبه معدوم، ودقة
        // ما يظهر من أسئلة عالية، وتغطية معقولة باقية.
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
        assertTrue("falseAuto=$falseAuto", falseAuto <= 6)
        assertTrue(sameAuto >= 330)
    }

    // ---- مقياس مكتبة علي ----

    @Test
    fun `assignment at library scale classifies ten albums`() {
        val albums = (0 until 10).map { albumIndex ->
            SpeakerAlbumDef(
                id = "album_${albumIndex + 1}",
                name = "شخص $albumIndex",
                seedTrackKeys = (0 until 50).map {
                    personTrackKey(item("seed_${albumIndex}_$it"))
                },
                mediaType = MediaType.AUDIO
            )
        }
        val items = mutableListOf<MediaItemData>()
        val prints = mutableMapOf<String, TrackVoiceprint>()
        for (albumIndex in 0 until 10) {
            for (index in 0 until 50) {
                val seed = item("seed_${albumIndex}_$index")
                items.add(seed)
                prints[personTrackKey(seed)] =
                    print(seed, atAngle(albumIndex, 20 + index % 7, 0.9f))
            }
        }
        for (index in 0 until 938) {
            val albumIndex = index % 10
            val track = item("track_$index")
            items.add(track)
            prints[personTrackKey(track)] =
                print(track, atAngle(albumIndex, 40 + index % 11, 0.85f))
        }
        assertEquals(1438, items.size)
        val started = System.nanoTime()
        val result = assignSpeakerAlbums(
            items, prints,
            SpeakerAlbumState(albums = albums, seeded = true),
            mediaType = MediaType.AUDIO
        )
        val elapsedMs = (System.nanoTime() - started) / 1_000_000
        println("assign 1438x10 elapsedMs=$elapsedMs")
        assertEquals(10, result.albums.size)
        assertTrue(result.diagnostics.coveragePercent >= 95)
        assertTrue(result.mergeSuggestions.isEmpty())
    }
}

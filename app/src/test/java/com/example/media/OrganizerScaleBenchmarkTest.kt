package com.example.media

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.ceil
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * قياس قبل/بعد على مكتبة معلومة التسميات بحجم مكتبة علي
 * (670 صوتاً + 857 فيديو، 38 متحدثاً): صيغ أسماء variants،
 * مكررات، قنوات مجمّعة، بلا اسم ببصمة، اسم واحد بصوتين،
 * وصوتان متشابهان باسمين. النموذج الوهمي يعرّف ممثل العنقود
 * من تسميته الحقيقية عند وجود دليل، ويشك عند غيابه — فالدقة
 * المقاسة دقة خط التجميع/العتبات، لا دقة Gemini نفسه.
 * الزمن محاكاة بافتراض معلن: 6 ثوانٍ للطلب.
 */
class OrganizerScaleBenchmarkTest {

    private data class Labeled(val item: MediaItemData, val speaker: String)

    private val firstNames = listOf(
        "محمد", "أحمد", "خالد", "عمر", "يوسف", "إبراهيم", "حسن", "حسين",
        "علي", "سعيد", "طارق", "وليد", "سامي", "رامي", "كريم", "نبيل",
        "فادي", "هاني", "زياد", "بلال"
    )
    private val familyNames = listOf(
        "الحلبي", "الشامي", "الدمشقي", "الحمصي", "الحموي", "اللاذقاني",
        "الطرطوسي", "الحسكاوي", "الرقي", "الديري"
    )
    private val speakers: List<String> = (0 until 38).map { i ->
        "${firstNames[i % firstNames.size]} ${familyNames[i / firstNames.size]}"
    }

    private fun embedding(speakerIndex: Int, noiseSeed: Int): FloatArray {
        val center = Random(10_000 + speakerIndex)
        val noise = Random(noiseSeed)
        val raw = FloatArray(64) { center.nextFloat() * 2f - 1f }
        val norm = sqrt(raw.sumOf { (it * it).toDouble() }).toFloat()
        return FloatArray(64) { i ->
            raw[i] / norm * 0.85f + (noise.nextFloat() * 2f - 1f) * 0.12f
        }
    }

    private fun buildLibrary(): Pair<List<Labeled>, Map<String, TrackVoiceprint>> {
        val weights = speakers.indices.map { 1.0 / (it + 1).toDouble().pow(0.7) }
        val totalWeight = weights.sum()
        val rng = Random(42)
        fun pickSpeaker(): Int {
            var roll = rng.nextDouble() * totalWeight
            for ((index, weight) in weights.withIndex()) {
                roll -= weight
                if (roll <= 0) return index
            }
            return speakers.lastIndex
        }

        val labeled = mutableListOf<Labeled>()
        val voiceprints = mutableMapOf<String, TrackVoiceprint>()
        var seq = 0
        fun add(type: MediaType) {
            val speakerIndex = pickSpeaker()
            val speaker = speakers[speakerIndex]
            val id = "${if (type == MediaType.AUDIO) "a" else "v"}${seq++}"
            val variant = rng.nextInt(100)
            // 12 مقطعاً باسم المتحدث 0 وصوت المتحدث 1 (وسم خاطئ).
            val wrongTag = speakerIndex == 0 && labeled.count {
                it.speaker == speakers[1] && it.item.artist == speakers[0]
            } < 12 && variant < 50
            val item = when {
                wrongTag -> MediaItemData(
                    id = id, title = "محاضرة $seq", artistOrDesc = speakers[0],
                    mediaUri = "file:///dl/$id.mp3", artworkUri = "",
                    durationMs = 900_000L, mediaType = type, artist = speakers[0]
                )
                variant < 55 -> MediaItemData(
                    id = id, title = "محاضرة $seq", artistOrDesc = speaker,
                    mediaUri = "file:///dl/$id.mp3", artworkUri = "",
                    durationMs = 900_000L, mediaType = type, artist = speaker
                )
                variant < 65 -> MediaItemData(
                    id = id, title = "درس $seq", artistOrDesc = "الشيخ $speaker",
                    mediaUri = "file:///dl/$id.mp3", artworkUri = "",
                    durationMs = 900_000L, mediaType = type,
                    artist = "الشيخ $speaker"
                )
                variant < 73 -> MediaItemData(
                    id = id, title = "خطبة $seq", artistOrDesc = speaker,
                    mediaUri = "file:///dl/$id.mp3", artworkUri = "",
                    durationMs = 900_000L, mediaType = type,
                    artist = "$speaker الرسمية",
                    sourceChannel = "قناة $speaker الرسمية"
                )
                variant < 80 -> MediaItemData(
                    // قناة فقط: تحتاج ممثلاً واحداً لكل متحدث.
                    id = id, title = "مقطع $seq", artistOrDesc = "",
                    mediaUri = "file:///dl/$id.mp4", artworkUri = "",
                    durationMs = 900_000L, mediaType = type,
                    sourceChannel = "قناة $speaker الرسمية"
                )
                variant < 88 -> MediaItemData(
                    // مجلد فقط بلا قناة مؤكدة.
                    id = id, title = "تسجيل $seq", artistOrDesc = "",
                    mediaUri = "file:///dl/$id.mp3", artworkUri = "",
                    durationMs = 900_000L, mediaType = type,
                    folderPath = "Download/$speaker/"
                )
                variant < 95 -> MediaItemData(
                    // بلا اسم: بصمة الصوت وحدها تجمعه.
                    id = id, title = "مقطع صوتي $seq", artistOrDesc = "",
                    mediaUri = "file:///dl/$id.mp3", artworkUri = "",
                    durationMs = 900_000L, mediaType = type
                )
                else -> MediaItemData(
                    // مكرر بيانات وصفية حرفياً (نفس العنوان والوسم).
                    id = id, title = "محاضرة مكررة", artistOrDesc = speaker,
                    mediaUri = "file:///dl/$id.mp3", artworkUri = "",
                    durationMs = 900_000L, mediaType = type, artist = speaker
                )
            }
            val trueSpeaker = if (wrongTag) speakers[1] else speaker
            val voiceIndex = if (wrongTag) 1 else speakerIndex
            labeled += Labeled(item, trueSpeaker)
            voiceprints[personTrackKey(item)] = TrackVoiceprint(
                personTrackKey(item),
                embedding(voiceIndex, id.hashCode()),
                quality = 0.8f
            )
        }
        repeat(670) { add(MediaType.AUDIO) }
        repeat(857) { add(MediaType.VIDEO) }
        // 30 مجهولاً حقيقياً بلا أي دليل: يجب أن يبقوا غير مصنّفين.
        repeat(30) { i ->
            val id = "unknown$i"
            val item = MediaItemData(
                id = id, title = "تسجيل مجهول $i", artistOrDesc = "",
                mediaUri = "file:///dl/$id.mp3", artworkUri = "",
                durationMs = 300_000L, mediaType = MediaType.AUDIO
            )
            labeled += Labeled(item, "")
            voiceprints[personTrackKey(item)] = TrackVoiceprint(
                personTrackKey(item),
                embedding(5_000 + i, id.hashCode()),
                quality = 0.8f
            )
        }
        return labeled to voiceprints
    }

    @Test
    fun `benchmark 670 audio 857 video requests time accuracy`() = runBlocking {
        val (labeled, voiceprints) = buildLibrary()
        val items = labeled.map { it.item }
        val truthById = labeled.associate { it.item.id to it.speaker }
        assertEquals(670 + 857 + 30, items.size)

        // قبل: كل صوت إلى Gemini بدفعات 18 متسلسلة (اللقطة: 38).
        val oldAudioRequests = ceil(670 / 18.0).toInt()
        val oldAudioSampleRequests = ceil(670 / 4.0).toInt()
        assertEquals(38, oldAudioRequests)

        val planStarted = System.nanoTime()
        val plan = planOrganizerClusters(items, voiceprints)
        val planMs = (System.nanoTime() - planStarted) / 1_000_000

        var geminiRequests = 0
        var representativesSent = 0
        val job = newOrganizerJob("bench", plan, useSamples = false, nowMs = 0L)
        val finished = runOrganizerJob(
            initialJob = job,
            itemsById = items.associateBy { it.id },
            knownFolderNames = emptyList(),
            classifyBatch = { batch ->
                geminiRequests++
                representativesSent += batch.size
                batch.map { request ->
                    val truth = truthById[request.item.id].orEmpty()
                    if (truth.isBlank()) {
                        AudioClassificationEntry(
                            request.item.id, AI_UNASSIGNED_FOLDER_NAME,
                            false, "لا دليل", 0.30f
                        )
                    } else {
                        AudioClassificationEntry(
                            request.item.id, truth, false,
                            "ممثل العنقود", 0.92f
                        )
                    }
                }
            },
            isTransientFailure = { false },
            clockMs = { 0L },
            delayFn = {},
            maxParallel = ORGANIZER_MAX_PARALLEL
        )
        assertEquals(OrganizerJobStatus.DONE, finished.status)
        assertEquals(items.size, finished.processedItems)

        val decisionById = finished.decisions.associateBy { it.itemId }
        var correct = 0
        var wrong = 0
        var unassigned = 0
        for (entry in labeled) {
            val decision = decisionById[entry.item.id]
            when {
                decision == null ||
                    decision.personName == AI_UNASSIGNED_FOLDER_NAME ->
                    unassigned++
                canonicalPersonKey(decision.personName) ==
                    canonicalPersonKey(entry.speaker) -> correct++
                else -> wrong++
            }
        }
        val knownTotal = labeled.count { it.speaker.isNotBlank() }
        val accuracy = correct.toDouble() / knownTotal
        // محاكاة زمن: 6 ثوانٍ للطلب؛ القديم متسلسل، الجديد توازي 3.
        val oldSimSeconds = oldAudioRequests * 6
        val newSimSeconds = ceil(geminiRequests * 6.0 / ORGANIZER_MAX_PARALLEL).toInt()
        println(
            "BENCH items=${items.size} clusters=${plan.clusters.size} " +
                "localItems=${plan.localItems} geminiClusters=${plan.geminiClusters.size} " +
                "geminiItems=${plan.geminiItems} planMs=$planMs"
        )
        println(
            "BENCH requests oldAudioOnly=$oldAudioRequests " +
                "oldAudioSamples=$oldAudioSampleRequests newAudioVideo=$geminiRequests " +
                "representativesSent=$representativesSent itemsSentOld=670"
        )
        println(
            "BENCH simSeconds old=$oldSimSeconds new=$newSimSeconds " +
                "correct=$correct wrong=$wrong unassigned=$unassigned " +
                "accuracyKnown=${"%.4f".format(accuracy)}"
        )

        // أرقام ملزمة: طلبات أقل بكثير رغم شمول الفيديو، ودقة عالية،
        // وخطأ إسناد شبه معدوم (المشكوك غير مصنّف لا مخمَّن).
        assertTrue(
            "requests $geminiRequests must beat old audio-only $oldAudioRequests",
            geminiRequests < oldAudioRequests
        )
        assertTrue(representativesSent < items.size / 4)
        assertTrue("accuracy $accuracy", accuracy >= 0.97)
        assertTrue("wrong $wrong", wrong <= knownTotal / 100)
        assertTrue("unassigned $unassigned", unassigned >= 30)
    }
}

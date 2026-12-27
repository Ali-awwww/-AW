package com.example.media

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * محرك فرز المنظّم واسع النطاق: توحيد أسماء، عتبات محافظة،
 * تقسيم طلبات، تراجع أسي، إيقاف/استئناف بلا إعادة منجز، كاش،
 * وموافقة عينات (3362) على مستوى الطلبات نفسها.
 */
class OrganizerScaleEngineTest {

    private fun item(
        id: String,
        title: String = "محاضرة $id",
        artist: String = "",
        channel: String = "",
        folder: String = "",
        type: MediaType = MediaType.AUDIO
    ) = MediaItemData(
        id = id,
        title = title,
        artistOrDesc = artist,
        mediaUri = "file:///storage/emulated/0/Download/$id.mp3",
        artworkUri = "",
        durationMs = 600_000L,
        mediaType = type,
        artist = artist,
        sourceChannel = channel,
        folderPath = folder
    )

    private fun embedding(seed: Int, noiseSeed: Int): FloatArray {
        val center = Random(seed)
        val noise = Random(noiseSeed)
        val vector = FloatArray(64) {
            center.nextFloat() * 2f - 1f
        }
        val centerNorm = sqrt(vector.sumOf { (it * it).toDouble() }).toFloat()
        return FloatArray(64) { i ->
            vector[i] / centerNorm * 0.85f +
                (noise.nextFloat() * 2f - 1f) * 0.12f
        }
    }

    // ---- توحيد الأسماء ----

    @Test
    fun `arabic titles channel words and english aliases unify`() {
        assertEquals(
            canonicalPersonKey("سمير مصطفى"),
            canonicalPersonKey("الشيخ سمير مصطفى")
        )
        assertEquals(
            canonicalPersonKey("سمير مصطفى"),
            canonicalPersonKey("قناة سمير مصطفى الرسمية")
        )
        assertEquals(
            canonicalPersonKey("مشاري راشد العفاسي"),
            canonicalPersonKey("Mishary Rashid Alafasy")
        )
        assertEquals(
            canonicalPersonKey("مشاري راشد العفاسي"),
            canonicalPersonKey("Sheikh Mishary Alafasy")
        )
        assertEquals(
            "مشاري راشد العفاسي",
            canonicalPersonDisplayName("Mishary Alafasy", emptyList())
        )
        // مجلد معروف يفوز حرفياً فلا يتكرر بصيغة أخرى.
        assertEquals(
            "الشيخ سمير مصطفى",
            canonicalPersonDisplayName(
                "سمير مصطفى", listOf("الشيخ سمير مصطفى")
            )
        )
        // اسمان مختلفان لا يتوحدان.
        assertFalse(
            canonicalPersonKey("محمد حسان") ==
                canonicalPersonKey("محمد حسين يعقوب")
        )
    }

    // ---- تخطيط محلي محافظ ----

    @Test
    fun `consistent metadata name is local and channel only asks gemini`() {
        val items = listOf(
            item("a1", artist = "سمير مصطفى"),
            item("a2", artist = "الشيخ سمير مصطفى"),
            item("a3", artist = "سمير مصطفي"),
            item("b1", channel = "قناة الدروس النافعة"),
            item("b2", channel = "قناة الدروس النافعة"),
            item("c1", title = "مقطع بلا اسم")
        )
        val plan = planOrganizerClusters(items)
        val local = plan.localClusters.single()
        assertEquals(setOf("a1", "a2", "a3"), local.itemIds.toSet())
        assertEquals(OrganizerDecisionSource.LOCAL_NAME, local.localSource)
        // قناة فقط + بلا اسم: ممثلان فقط إلى Gemini لا ستة ملفات.
        assertEquals(2, plan.geminiClusters.size)
        assertEquals(3, plan.geminiItems)
    }

    @Test
    fun `known folder and manual items are skipped without gemini`() {
        val items = listOf(
            item("a1", artist = "سمير مصطفى"),
            item("m1", artist = "شخص آخر")
        )
        val plan = planOrganizerClusters(
            items = items,
            knownFolderNames = listOf("سمير مصطفى"),
            manualAssignments = mapOf("m1" to "مجلدي")
        )
        assertEquals(1, plan.totalItems)
        assertEquals(0, plan.geminiClusters.size)
        assertEquals(
            OrganizerDecisionSource.LOCAL_KNOWN_FOLDER,
            plan.localClusters.single().localSource
        )
    }

    @Test
    fun `same name with two different voices splits instead of merging`() {
        val items = (1..6).map { item("a$it", artist = "محمد الحلبي") } +
            (1..6).map { item("b$it", artist = "محمد الحلبي") }
        val voiceprints = items.associate { media ->
            val seed = if (media.id.startsWith("a")) 11 else 99
            personTrackKey(media) to TrackVoiceprint(
                personTrackKey(media),
                embedding(seed, media.id.hashCode()),
                quality = 0.8f
            )
        }
        val plan = planOrganizerClusters(items, voiceprints)
        assertEquals(0, plan.localClusters.size)
        assertTrue(plan.geminiClusters.size >= 2)
        // لا عنقود يخلط الصوتين.
        for (cluster in plan.geminiClusters) {
            val prefixes = cluster.itemIds.map { it.first() }.toSet()
            assertEquals(1, prefixes.size)
        }
    }

    @Test
    fun `similar voice never merges two different metadata names`() {
        val items = listOf(
            item("a1", artist = "خالد الشامي"),
            item("a2", artist = "خالد الشامي"),
            item("b1", artist = "عمر الدمشقي"),
            item("b2", artist = "عمر الدمشقي")
        )
        // بصمة شبه واحدة للجميع عمداً.
        val voiceprints = items.associate { media ->
            personTrackKey(media) to TrackVoiceprint(
                personTrackKey(media),
                embedding(7, media.id.hashCode()),
                quality = 0.8f
            )
        }
        val plan = planOrganizerClusters(items, voiceprints)
        assertEquals(2, plan.localClusters.size)
        assertEquals(
            setOf("خالد الشامي", "عمر الدمشقي"),
            plan.localClusters.map { it.localDecisionName }.toSet()
        )
    }

    // ---- عتبات قبول جواب النموذج ----

    private fun geminiCluster(candidate: String = "") = OrganizerClusterPlan(
        id = "c0",
        itemIds = listOf("x1", "x2"),
        representativeId = "x1",
        candidateName = candidate,
        candidateKey = canonicalPersonKey(candidate),
        nameSource = ArtistNameSource.UNKNOWN,
        needsGemini = true,
        wantSample = true
    )

    @Test
    fun `low confidence doubt stays unassigned with reason`() {
        val decisions = decisionsFromGeminiEntry(
            geminiCluster(),
            AudioClassificationEntry("x1", "اسم مخمّن", false, "تشابه ضعيف", 0.60f),
            emptyList()
        )
        assertTrue(decisions.all {
            it.personName == AI_UNASSIGNED_FOLDER_NAME &&
                it.source == OrganizerDecisionSource.UNASSIGNED_DOUBT &&
                it.reason.contains("عتبة")
        })
    }

    @Test
    fun `confirming candidate needs lower confidence than new name`() {
        val confirmed = decisionsFromGeminiEntry(
            geminiCluster("سمير مصطفى"),
            AudioClassificationEntry("x1", "الشيخ سمير مصطفى", true, "العينة تطابق", 0.60f),
            emptyList()
        )
        assertTrue(confirmed.all { it.personName == "سمير مصطفى" })
        val accepted = decisionsFromGeminiEntry(
            geminiCluster(),
            AudioClassificationEntry("x1", "Mishary Alafasy", false, "العنوان", 0.90f),
            emptyList()
        )
        assertTrue(accepted.all { it.personName == "مشاري راشد العفاسي" })
        val missing = decisionsFromGeminiEntry(geminiCluster(), null, emptyList())
        assertTrue(missing.all {
            it.source == OrganizerDecisionSource.UNASSIGNED_DOUBT
        })
    }

    // ---- تقسيم الطلبات والتراجع الأسي ----

    @Test
    fun `chunking caps metadata batch and sample batch`() {
        val clusters = (1..60).map { i ->
            OrganizerClusterState(
                plan = geminiCluster().copy(
                    id = "c$i",
                    itemIds = listOf("x$i"),
                    representativeId = "x$i",
                    wantSample = i % 2 == 0
                )
            )
        }
        val metadataChunks = chunkRepresentativeClusters(clusters, useSamples = false)
        assertEquals(listOf(24, 24, 12), metadataChunks.map { it.size })
        val sampleChunks = chunkRepresentativeClusters(clusters, useSamples = true)
        for (chunk in sampleChunks) {
            assertTrue(chunk.size <= ORGANIZER_METADATA_BATCH)
            assertTrue(
                chunk.count { it.plan.wantSample } <= ORGANIZER_SAMPLE_BATCH
            )
        }
        assertEquals(60, sampleChunks.sumOf { it.size })
    }

    @Test
    fun `backoff grows exponentially`() {
        assertTrue(organizerBackoffMs(0) in 2_000L..2_500L)
        assertTrue(organizerBackoffMs(1) in 4_000L..4_500L)
        assertTrue(organizerBackoffMs(2) in 8_000L..8_500L)
    }

    // ---- تشغيل: استئناف، 429، موافقة عينات، كاش ----

    private fun unnamedItems(count: Int): List<MediaItemData> =
        (1..count).map { item("u$it", title = "مقطع مجهول $it") }

    @Test
    fun `pause then resume never resends finished representatives`() = runBlocking {
        val items = unnamedItems(50)
        val plan = planOrganizerClusters(items)
        assertEquals(50, plan.geminiClusters.size)
        val job = newOrganizerJob("job1", plan, useSamples = false, nowMs = 0L)
        val sentRepresentatives = mutableListOf<String>()
        var requests = 0
        var pause = false
        val classifier: suspend (List<RepresentativeRequest>) -> List<AudioClassificationEntry> =
            { requestsBatch ->
                requests++
                sentRepresentatives += requestsBatch.map { it.item.id }
                requestsBatch.map {
                    AudioClassificationEntry(it.item.id, "متحدث معروف", false, "بيانات", 0.9f)
                }
            }
        val paused = runOrganizerJob(
            initialJob = job,
            itemsById = items.associateBy { it.id },
            knownFolderNames = emptyList(),
            classifyBatch = classifier,
            isTransientFailure = { false },
            shouldPause = { pause },
            onUpdate = { progress ->
                if (progress.job.geminiRequestsDone >= 1) pause = true
            },
            clockMs = { 1_000L },
            delayFn = {},
            maxParallel = 1
        )
        assertEquals(OrganizerJobStatus.PAUSED, paused.status)
        assertTrue(paused.processedItems in 1 until 50)
        val sentBeforeResume = sentRepresentatives.toList()

        pause = false
        val finished = runOrganizerJob(
            initialJob = paused,
            itemsById = items.associateBy { it.id },
            knownFolderNames = emptyList(),
            classifyBatch = classifier,
            isTransientFailure = { false },
            shouldPause = { pause },
            clockMs = { 2_000L },
            delayFn = {},
            maxParallel = 1
        )
        assertEquals(OrganizerJobStatus.DONE, finished.status)
        assertEquals(50, finished.processedItems)
        // كل ممثل أُرسل مرة واحدة بالضبط عبر الإيقاف والاستئناف.
        assertEquals(50, sentRepresentatives.size)
        assertEquals(50, sentRepresentatives.toSet().size)
        assertTrue(sentBeforeResume.isNotEmpty())
        // 50 ممثلاً ببيانات وصفية = 3 طلبات مجمعة لا 50.
        assertEquals(3, requests)
        assertTrue(finished.decisions.all { it.reason.isNotBlank() })
    }

    @Test
    fun `transient 429 retries with exponential backoff`() = runBlocking {
        val items = unnamedItems(3)
        val plan = planOrganizerClusters(items)
        val job = newOrganizerJob("job2", plan, useSamples = false, nowMs = 0L)
        var calls = 0
        val delays = mutableListOf<Long>()
        val finished = runOrganizerJob(
            initialJob = job,
            itemsById = items.associateBy { it.id },
            knownFolderNames = emptyList(),
            classifyBatch = { batch ->
                calls++
                if (calls <= 2) throw IllegalStateException("HTTP 429 quota")
                batch.map {
                    AudioClassificationEntry(it.item.id, "متحدث", false, "بيانات", 0.9f)
                }
            },
            isTransientFailure = { e -> e.message?.contains("429") == true },
            clockMs = { 0L },
            delayFn = { delays += it },
            maxParallel = 1
        )
        assertEquals(OrganizerJobStatus.DONE, finished.status)
        assertEquals(3, calls)
        assertEquals(
            listOf(organizerBackoffMs(0), organizerBackoffMs(1)),
            delays.filter { it >= 2_000L }
        )
    }

    @Test
    fun `samples are never requested when consent is off`() = runBlocking {
        val items = unnamedItems(10)
        val plan = planOrganizerClusters(items)
        assertTrue(plan.geminiClusters.all { it.wantSample })
        val job = newOrganizerJob("job3", plan, useSamples = false, nowMs = 0L)
        var sawSampleRequest = false
        runOrganizerJob(
            initialJob = job,
            itemsById = items.associateBy { it.id },
            knownFolderNames = emptyList(),
            classifyBatch = { batch ->
                if (batch.any { it.wantSample }) sawSampleRequest = true
                batch.map {
                    AudioClassificationEntry(it.item.id, AI_UNASSIGNED_FOLDER_NAME, false, "شك", 0.3f)
                }
            },
            isTransientFailure = { false },
            clockMs = { 0L },
            delayFn = {},
            maxParallel = 1
        )
        assertFalse(sawSampleRequest)
    }

    @Test
    fun `cache from finished job removes gemini need on replan`() = runBlocking {
        val items = unnamedItems(5)
        val plan = planOrganizerClusters(items)
        val job = newOrganizerJob("job4", plan, useSamples = false, nowMs = 0L)
        val finished = runOrganizerJob(
            initialJob = job,
            itemsById = items.associateBy { it.id },
            knownFolderNames = emptyList(),
            classifyBatch = { batch ->
                batch.map {
                    AudioClassificationEntry(it.item.id, "متحدث معروف", false, "بيانات", 0.9f)
                }
            },
            isTransientFailure = { false },
            clockMs = { 0L },
            delayFn = {},
            maxParallel = 1
        )
        val cache = finished.clusters.associate { cluster ->
            cluster.plan.fingerprint to CachedOrganizerDecision(
                personName = cluster.decidedName,
                confidence = cluster.confidence,
                reason = cluster.reason,
                decidedAtMs = 1L
            )
        }
        val replanned = planOrganizerClusters(items, cache = cache)
        assertEquals(0, replanned.geminiClusters.size)
        assertEquals(5, replanned.localItems)
        assertTrue(replanned.localClusters.all {
            it.localSource == OrganizerDecisionSource.CACHE
        })
    }

    @Test
    fun `failed chunk stays resumable without false assignment`() = runBlocking {
        val items = unnamedItems(4)
        val plan = planOrganizerClusters(items)
        val job = newOrganizerJob("job5", plan, useSamples = false, nowMs = 0L)
        val finished = runOrganizerJob(
            initialJob = job,
            itemsById = items.associateBy { it.id },
            knownFolderNames = emptyList(),
            classifyBatch = { throw IllegalStateException("403 forbidden") },
            isTransientFailure = { false },
            clockMs = { 0L },
            delayFn = {},
            maxParallel = 1
        )
        assertEquals(4, finished.failedClusters)
        assertTrue(finished.isResumable)
        assertTrue(finished.decisions.isEmpty())
    }
}

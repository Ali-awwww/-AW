package com.example.media

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * دفعة 6 — ذاكرة قرارات المنظّم والفرز الليلي
 * (اقتراحان وافق عليهما علي 2026-12-27):
 * تصحيح يُطبق على مشابه ولا يُطبق على مختلف، حذف
 * قاعدة، قيود WorkManager (شحن+واي فاي فقط)، تقرير
 * صباحي واحد لا مكرر، إيقاف الإعداد يلغي العمل.
 */
class Batch6LearnNightTest {

    private fun item(
        id: String,
        artist: String = "",
        channel: String = "",
        title: String = "محاضرة $id"
    ) = MediaItemData(
        id = id,
        title = title,
        artistOrDesc = artist,
        mediaUri = "file:///storage/emulated/0/Download/$id.mp3",
        artworkUri = "",
        durationMs = 600_000L,
        mediaType = MediaType.AUDIO,
        artist = artist,
        sourceChannel = channel
    )

    private fun basis(index: Int, dim: Int = 16): FloatArray =
        FloatArray(dim) { if (it == index) 1f else 0f }

    private fun rule(
        kind: LearnedRuleKind = LearnedRuleKind.ASSIGN,
        target: String = "سمير مصطفى",
        nameKey: String = "",
        channelKey: String = "",
        voiceprint: List<Float> = emptyList(),
        id: String = "r1"
    ) = OrganizerLearnedRule(
        id = id,
        kind = kind,
        targetName = target,
        nameKey = nameKey,
        channelKey = channelKey,
        voiceprint = voiceprint,
        reason = "تصحيح اختبار",
        createdAtMs = 1_000L
    )

    // ---- تصحيح يُطبق على مشابه ولا يُطبق على مختلف ----

    @Test
    fun `name correction applies to similar and not to different person`() {
        // نقل علي مقطعاً موسوماً باسم خاطئ إلى سمير مصطفى.
        val wrong = item("a1", artist = "محمد حسان")
        val correction = learnedRuleFromCorrection(
            kind = LearnedRuleKind.ASSIGN,
            targetName = "سمير مصطفى",
            signals = learnedSignalsOf(wrong),
            reason = "نقلتَ المقطع يدوياً",
            nowMs = 1_000L
        )
        assertNotNull(correction)

        val similar = item("a2", artist = "الشيخ محمد حسان")
        val verdict = evaluateLearnedRules(
            listOf(correction!!), learnedSignalsOf(similar)
        )
        assertTrue(verdict is LearnedRuleVerdict.Assign)
        assertEquals(
            "سمير مصطفى",
            (verdict as LearnedRuleVerdict.Assign).targetName
        )

        // شخص مختلف تماماً لا تمسّه القاعدة.
        val different = item("a3", artist = "ياسر الدوسري")
        assertEquals(
            LearnedRuleVerdict.None,
            evaluateLearnedRules(
                listOf(correction), learnedSignalsOf(different)
            )
        )
    }

    @Test
    fun `channel rule does not swallow explicit different artist`() {
        val channelRule = rule(
            channelKey = learnedChannelKey("قناة المحاضرات")
        )
        // قناة مطابقة بلا اسم صريح: يُطبق.
        val unnamed = item("b1", channel = "قناة المحاضرات")
        assertTrue(
            evaluateLearnedRules(
                listOf(channelRule), learnedSignalsOf(unnamed)
            ) is LearnedRuleVerdict.Assign
        )
        // قناة مجمّعة واسم صريح لشخص آخر: لا دمج.
        val namedOther = item(
            "b2", artist = "ياسر الدوسري", channel = "قناة المحاضرات"
        )
        assertEquals(
            LearnedRuleVerdict.None,
            evaluateLearnedRules(
                listOf(channelRule), learnedSignalsOf(namedOther)
            )
        )
    }

    @Test
    fun `voiceprint rule needs high similarity and no name conflict`() {
        val voiceRule = rule(voiceprint = basis(0).toList())
        val sameVoice = LearnedItemSignals("", "", basis(0))
        assertTrue(
            evaluateLearnedRules(listOf(voiceRule), sameVoice)
                is LearnedRuleVerdict.Assign
        )
        // صوت مختلف: لا تطبيق.
        val otherVoice = LearnedItemSignals("", "", basis(1))
        assertEquals(
            LearnedRuleVerdict.None,
            evaluateLearnedRules(listOf(voiceRule), otherVoice)
        )
        // نفس الصوت واسم صريح لشخص آخر: الصوت وحده لا يدمج اسمين.
        val namedOther = LearnedItemSignals(
            canonicalPersonKey("ياسر الدوسري"), "", basis(0)
        )
        assertEquals(
            LearnedRuleVerdict.None,
            evaluateLearnedRules(listOf(voiceRule), namedOther)
        )
    }

    @Test
    fun `name rule does not apply to different voice with same name`() {
        val nameVoiceRule = rule(
            nameKey = canonicalPersonKey("محمد حسان"),
            voiceprint = basis(0).toList()
        )
        val sameNameOtherVoice = LearnedItemSignals(
            canonicalPersonKey("محمد حسان"), "", basis(1)
        )
        assertEquals(
            LearnedRuleVerdict.None,
            evaluateLearnedRules(listOf(nameVoiceRule), sameNameOtherVoice)
        )
        // بلا بصمة عند المقطع: الاسم وحده يكفي.
        val sameNameNoVoice = LearnedItemSignals(
            canonicalPersonKey("محمد حسان"), "", null
        )
        assertTrue(
            evaluateLearnedRules(listOf(nameVoiceRule), sameNameNoVoice)
                is LearnedRuleVerdict.Assign
        )
    }

    @Test
    fun `conflicting rules never auto assign`() {
        val toSamir = rule(
            target = "سمير مصطفى",
            nameKey = canonicalPersonKey("محمد حسان"),
            id = "r1"
        )
        val toYasser = rule(
            target = "ياسر الدوسري",
            nameKey = canonicalPersonKey("محمد حسان"),
            id = "r2"
        )
        val verdict = evaluateLearnedRules(
            listOf(toSamir, toYasser),
            learnedSignalsOf(item("c1", artist = "محمد حسان"))
        )
        assertTrue(verdict is LearnedRuleVerdict.Conflict)
    }

    @Test
    fun `correction without any signal makes no rule`() {
        assertNull(
            learnedRuleFromCorrection(
                kind = LearnedRuleKind.ASSIGN,
                targetName = "سمير مصطفى",
                signals = LearnedItemSignals("", ""),
                reason = "نقل",
                nowMs = 1_000L
            )
        )
        assertNull(
            learnedRuleFromCorrection(
                kind = LearnedRuleKind.ASSIGN,
                targetName = AI_UNASSIGNED_FOLDER_NAME,
                signals = LearnedItemSignals(
                    canonicalPersonKey("محمد حسان"), ""
                ),
                reason = "نقل",
                nowMs = 1_000L
            )
        )
    }

    @Test
    fun `plan applies learned rule locally without gemini`() {
        val correction = rule(
            nameKey = canonicalPersonKey("محمد حسان")
        )
        val plan = planOrganizerClusters(
            items = listOf(
                item("d1", artist = "محمد حسان"),
                item("d2", artist = "الشيخ محمد حسان"),
                item("d3", artist = "ياسر الدوسري")
            ),
            learnedRules = listOf(correction)
        )
        val learnedCluster = plan.clusters.single {
            it.localSource == OrganizerDecisionSource.LEARNED_RULE
        }
        assertFalse(learnedCluster.needsGemini)
        assertEquals(setOf("d1", "d2"), learnedCluster.itemIds.toSet())
        assertEquals("سمير مصطفى", learnedCluster.localDecisionName)
        assertEquals("r1", learnedCluster.learnedRuleId)
        // المختلف لم يُبتلع في قاعدة سمير.
        assertTrue("d3" !in learnedCluster.itemIds)
        val decisions = localDecisionsOf(plan)
        assertTrue(
            decisions.filter { it.itemId in setOf("d1", "d2") }
                .all { it.personName == "سمير مصطفى" }
        )
    }

    @Test
    fun `reject rule blocks local assign and gemini answer`() {
        val reject = rule(
            kind = LearnedRuleKind.REJECT,
            target = "سمير مصطفى",
            nameKey = canonicalPersonKey("سمير مصطفى")
        )
        val plan = planOrganizerClusters(
            items = listOf(item("e1", artist = "سمير مصطفى")),
            knownFolderNames = listOf("سمير مصطفى"),
            learnedRules = listOf(reject)
        )
        val cluster = plan.clusters.single()
        assertTrue(cluster.needsGemini)
        assertEquals("سمير مصطفى", cluster.rejectedTargetName)
        // جواب Gemini بالشخص المرفوض يُرفض رغم الثقة العالية.
        val decisions = decisionsFromGeminiEntry(
            cluster = cluster,
            entry = AudioClassificationEntry(
                itemId = "e1",
                personName = "سمير مصطفى",
                usedAudioSample = false,
                reason = "متأكد",
                confidence = 0.99f
            ),
            knownFolderNames = listOf("سمير مصطفى")
        )
        assertEquals(
            AI_UNASSIGNED_FOLDER_NAME, decisions.single().personName
        )
        assertTrue(decisions.single().reason.contains("رفضتَ"))
    }

    // ---- فرز ليلي: قيود ونافذة وتقرير ----

    @Test
    fun `night constraints are charging and unmetered only`() {
        val constraints = nightSortConstraints()
        assertTrue(constraints.requiresCharging())
        assertEquals(NetworkType.UNMETERED, constraints.requiredNetworkType)
        assertFalse(constraints.requiresDeviceIdle())
        assertFalse(constraints.requiresBatteryNotLow())
        assertFalse(constraints.requiresStorageNotLow())
        // الطلب الدوري نفسه يحمل القيود نفسها.
        val request = NightSortScheduler.buildRequest(0L)
        assertTrue(request.workSpec.constraints.requiresCharging())
        assertEquals(
            NetworkType.UNMETERED,
            request.workSpec.constraints.requiredNetworkType
        )
    }

    @Test
    fun `night window delay and night key`() {
        val zone = ZoneId.of("Asia/Damascus")
        val evening = ZonedDateTime.of(2026, 12, 27, 23, 0, 0, 0, zone)
        val delay = nightSortInitialDelayMs(
            evening.toInstant().toEpochMilli(), zone
        )
        assertEquals(3L * 60 * 60 * 1000, delay)
        val afterMidnight =
            ZonedDateTime.of(2026, 12, 28, 1, 0, 0, 0, zone)
        assertEquals(
            "2026-12-27",
            nightSortNightKey(afterMidnight.toInstant().toEpochMilli(), zone)
        )
        val morning = ZonedDateTime.of(2026, 12, 28, 7, 0, 0, 0, zone)
        assertEquals(
            "2026-12-28",
            nightSortNightKey(morning.toInstant().toEpochMilli(), zone)
        )
        // حارس النافذة: 02:00–07:30 فقط، لا مساء ولا نهار.
        fun at(hour: Int, minute: Int) = isNightSortWindow(
            ZonedDateTime.of(2026, 12, 28, hour, minute, 0, 0, zone)
                .toInstant().toEpochMilli(), zone
        )
        assertFalse(at(22, 0))
        assertFalse(at(1, 59))
        assertTrue(at(2, 0))
        assertTrue(at(7, 29))
        assertFalse(at(7, 30))
        assertFalse(at(12, 0))
        // بلا flex: نافذته في آخر الفترة فتفتح مساءً.
        val spec = NightSortScheduler.buildRequest(0L).workSpec
        assertEquals(spec.intervalDuration, spec.flexDuration)
    }

    @Test
    fun `night run gate off empty unchanged resumable`() {
        assertFalse(
            shouldRunNightSort(false, 10, "h1", "", false)
        )
        assertFalse(
            shouldRunNightSort(true, 0, "h1", "", false)
        )
        assertFalse(
            shouldRunNightSort(true, 10, "h1", "h1", false)
        )
        assertTrue(
            shouldRunNightSort(true, 10, "h2", "h1", false)
        )
        // مهمة قابلة للاستئناف تعمل ولو لم تتغير البصمة.
        assertTrue(
            shouldRunNightSort(true, 10, "h1", "h1", true)
        )
    }

    @Test
    fun `morning report counts sorted doubt and gemini once`() {
        val decisions = listOf(
            OrganizerDecision(
                "f1", "سمير مصطفى", 0.9f,
                OrganizerDecisionSource.LEARNED_RULE, "قاعدة", "c0"
            ),
            OrganizerDecision(
                "f2", AI_UNASSIGNED_FOLDER_NAME, 0.3f,
                OrganizerDecisionSource.UNASSIGNED_DOUBT, "مشكوك", "c1"
            ),
            // مكرر لنفس المقطع لا يُحسب مرتين.
            OrganizerDecision(
                "f1", "سمير مصطفى", 0.9f,
                OrganizerDecisionSource.LEARNED_RULE, "قاعدة", "c0"
            )
        )
        val report = buildNightSortReport(
            nightKey = "2026-12-27",
            newDecisions = decisions,
            geminiRequestsDelta = 2,
            remainingCount = 0,
            finishedAtMs = 5_000L
        )
        assertEquals(1, report.sortedCount)
        assertEquals(1, report.doubtCount)
        assertEquals(2, report.geminiRequests)
        assertTrue(report.arabicSummary.contains("1 مقطعاً فُرز"))
        assertTrue(report.arabicSummary.contains("2 طلب Gemini"))
    }

    @Test
    fun `disabling setting cancels and never schedules`() {
        var scheduled = 0
        var cancelled = 0
        applyNightSortSetting(
            enabled = false,
            schedule = { scheduled++ },
            cancel = { cancelled++ }
        )
        assertEquals(0, scheduled)
        assertEquals(1, cancelled)
        applyNightSortSetting(
            enabled = true,
            schedule = { scheduled++ },
            cancel = { cancelled++ }
        )
        assertEquals(1, scheduled)
        assertEquals(1, cancelled)
    }
}

/** مخازن محلية وحذف قاعدة وتقرير واحد وإلغاء عمل فعلي. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Batch6LearnNightStoreTest {

    private lateinit var app: Application

    @Before
    fun setup() {
        app = ApplicationProvider.getApplicationContext()
        for (name in listOf(
            "aw_organizer_learned_prefs", "aw_night_sort_prefs"
        )) {
            app.getSharedPreferences(name, Context.MODE_PRIVATE)
                .edit().clear().commit()
        }
    }

    private fun sampleRule(id: String = "r1") = OrganizerLearnedRule(
        id = id,
        kind = LearnedRuleKind.ASSIGN,
        targetName = "سمير مصطفى",
        nameKey = canonicalPersonKey("محمد حسان"),
        channelKey = "",
        voiceprint = listOf(1f, 0f, 0f),
        reason = "نقلتَ المقطع يدوياً",
        createdAtMs = 1_000L
    )

    @Test
    fun `rule persists with reason and delete removes it`() {
        val store = OrganizerLearnedRuleStore(app)
        store.recordCorrection(sampleRule())
        val loaded = OrganizerLearnedRuleStore(app).loadRules()
        assertEquals(1, loaded.size)
        assertEquals("سمير مصطفى", loaded.single().targetName)
        assertEquals("نقلتَ المقطع يدوياً", loaded.single().reason)
        assertEquals(3, loaded.single().voiceprint.size)
        assertTrue(store.loadLog().isNotEmpty())

        val afterDelete = store.deleteRule("r1", 2_000L)
        assertTrue(afterDelete.isEmpty())
        assertTrue(OrganizerLearnedRuleStore(app).loadRules().isEmpty())
        // بعد الحذف لا حسم للمشابه.
        assertEquals(
            LearnedRuleVerdict.None,
            evaluateLearnedRules(
                afterDelete,
                LearnedItemSignals(canonicalPersonKey("محمد حسان"), "")
            )
        )
    }

    @Test
    fun `night sort default off and report one per night`() {
        val store = NightSortStore(app)
        assertFalse(store.isEnabled())
        val first = NightSortReport(
            nightKey = "2026-12-27", sortedCount = 10, doubtCount = 2,
            geminiRequests = 3, finishedAtMs = 1_000L
        )
        assertTrue(store.saveReport(first))
        // تحديث الليلة نفسها: بطاقة واحدة، لا إشعار ثانٍ.
        val updated = first.copy(sortedCount = 12, finishedAtMs = 2_000L)
        assertFalse(store.saveReport(updated))
        assertEquals(12, store.loadReport()?.sortedCount)
        // ليلة جديدة: تقرير جديد.
        assertTrue(
            store.saveReport(updated.copy(nightKey = "2026-12-28"))
        )
        store.clearReport()
        assertNull(store.loadReport())
    }

    @Test
    fun `disabling night sort cancels scheduled work`() = runBlocking {
        runCatching {
            WorkManager.initialize(
                app, Configuration.Builder().build()
            )
        }
        NightSortScheduler.setEnabled(app, true)
        assertTrue(NightSortStore(app).isEnabled())
        val enqueued = WorkManager.getInstance(app)
            .getWorkInfosForUniqueWorkFlow(NightSortScheduler.UNIQUE_WORK_NAME)
            .first()
        assertTrue(
            enqueued.any { it.state == WorkInfo.State.ENQUEUED }
        )

        NightSortScheduler.setEnabled(app, false)
        assertFalse(NightSortStore(app).isEnabled())
        val afterDisable = WorkManager.getInstance(app)
            .getWorkInfosForUniqueWorkFlow(NightSortScheduler.UNIQUE_WORK_NAME)
            .first { infos ->
                infos.isNotEmpty() &&
                    infos.all { it.state == WorkInfo.State.CANCELLED }
            }
        assertTrue(afterDisable.isNotEmpty())
    }
}

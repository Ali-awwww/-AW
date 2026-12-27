package com.example.media

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * حفظ مهمة الفرز: استئناف بعد إغلاق التطبيق دون إعادة المنجز،
 * لقطة التراجع عن الدفعة، وكاش القرارات.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OrganizerJobStoreTest {

    private lateinit var app: Application
    private lateinit var store: OrganizerJobStore

    @Before
    fun setup() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences("aw_organizer_job_prefs", Context.MODE_PRIVATE)
            .edit().clear().commit()
        store = OrganizerJobStore(app)
    }

    private fun sampleJob(): OrganizerJobState {
        val items = listOf(
            MediaItemData(
                id = "a1", title = "محاضرة", artistOrDesc = "سمير مصطفى",
                mediaUri = "file:///dl/a1.mp3", artworkUri = "",
                artist = "سمير مصطفى"
            ),
            MediaItemData(
                id = "u1", title = "مجهول", artistOrDesc = "",
                mediaUri = "file:///dl/u1.mp3", artworkUri = ""
            )
        )
        val plan = planOrganizerClusters(items)
        val job = newOrganizerJob("job-x", plan, useSamples = true, nowMs = 100L)
        return job.copy(status = OrganizerJobStatus.PAUSED)
    }

    @Test
    fun `job roundtrip preserves progress decisions and rollback snapshot`() {
        val job = sampleJob()
        val foldersBefore = listOf(
            AiPersonFolder(
                id = "f1", name = "مجلد قديم", itemIds = listOf("a1"),
                matchSource = AiAudioMatchSource.MANUAL, summary = "يدوي"
            )
        )
        store.saveJob(job, foldersBefore)

        // مخزن جديد = إقلاع تطبيق جديد.
        val loaded = OrganizerJobStore(app).loadJob()
        assertNotNull(loaded)
        val (loadedJob, loadedFolders) = loaded!!
        assertEquals(job.id, loadedJob.id)
        assertEquals(OrganizerJobStatus.PAUSED, loadedJob.status)
        assertTrue(loadedJob.isResumable)
        assertEquals(job.processedItems, loadedJob.processedItems)
        assertEquals(job.remainingItems, loadedJob.remainingItems)
        assertEquals(job.decisions.size, loadedJob.decisions.size)
        assertEquals(
            job.decisions.first().reason,
            loadedJob.decisions.first().reason
        )
        assertEquals(foldersBefore, loadedFolders)
        // العنقود المنجز محلياً لا يعود معلقاً بعد التحميل.
        assertEquals(1, loadedJob.pendingGeminiClusters)

        store.clearJob()
        assertNull(store.loadJob())
    }

    @Test
    fun `decision cache merges and reloads`() {
        store.mergeCache(
            mapOf(
                "fp1" to CachedOrganizerDecision("سمير مصطفى", 0.9f, "سبب", 10L)
            )
        )
        store.mergeCache(
            mapOf(
                "fp2" to CachedOrganizerDecision("خالد الشامي", 0.8f, "سبب", 20L)
            )
        )
        val cache = OrganizerJobStore(app).loadCache()
        assertEquals(2, cache.size)
        assertEquals("سمير مصطفى", cache["fp1"]?.personName)
    }
}

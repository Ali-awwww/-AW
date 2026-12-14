package com.example.media

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * الجولة 26 (حزمة D) — بوابة الاستعادة ضد المسح/
 * الاستيراد (حدّ الجولة 25: «مسح/استيراد متزامن مع
 * استعادة ما زال قادراً على الكتابة فوقها») وسباق
 * تحديث الغلاف الصفّي مع حفظ قائمة كاملة معلّق.
 */
class Round26dRestoreGateTest {

    @Test
    fun `capture while idle is immediate and goes stale at restore`() =
        runBlocking {
            val gate = RestoreGate()
            val captured = gate.captureGeneration()
            assertFalse(gate.isStale(captured))
            assertTrue(gate.beginRestore())
            // عمل بدأ قبل الاستعادة صار بالياً لحظة بدئها،
            // قبل أي كتابة منها — فيعيد نفسه بعدها.
            assertTrue(gate.isStale(captured))
            gate.endRestore()
            assertTrue(gate.isStale(captured))
            val fresh = gate.captureGeneration()
            assertFalse(gate.isStale(fresh))
        }

    @Test
    fun `capture during restore waits and returns new generation`() =
        runBlocking {
            val gate = RestoreGate()
            val before = gate.captureGeneration()
            assertTrue(gate.beginRestore())
            val waiter = async { gate.captureGeneration() }
            delay(50)
            assertFalse(waiter.isCompleted)
            gate.endRestore()
            val after = waiter.await()
            assertTrue(after != before)
            assertFalse(gate.isStale(after))
        }

    @Test
    fun `second restore is refused and end is idempotent`() =
        runBlocking {
            val gate = RestoreGate()
            assertTrue(gate.beginRestore())
            assertFalse(gate.beginRestore())
            gate.endRestore()
            gate.endRestore()
            assertFalse(gate.isRestoring())
            // بوابة لا تعلق بعد انتهاء زائد: التقاط فوري
            // واستعادة جديدة ممكنة.
            gate.captureGeneration()
            assertTrue(gate.beginRestore())
            gate.endRestore()
        }

    @Test
    fun `awaitRestoreEnd reports whether it waited`() = runBlocking {
        val gate = RestoreGate()
        assertFalse(gate.awaitRestoreEnd())
        assertTrue(gate.beginRestore())
        val waiter = async { gate.awaitRestoreEnd() }
        delay(50)
        assertFalse(waiter.isCompleted)
        gate.endRestore()
        assertTrue(waiter.await())
    }

    @Test
    fun `cancelled waiter does not jam the gate`() = runBlocking {
        val gate = RestoreGate()
        assertTrue(gate.beginRestore())
        val waiter = async { gate.captureGeneration() }
        delay(50)
        waiter.cancel()
        gate.endRestore()
        val captured = gate.captureGeneration()
        assertFalse(gate.isStale(captured))
        assertTrue(gate.beginRestore())
        gate.endRestore()
    }
}

/**
 * سباق الحفظ المعلّق: تحديث غلاف صفّي أحدث من حفظ
 * قائمة كاملة معلّق كان يُدهس عند تنفيذ المعلّق.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Round26dPendingSaveArtworkTest {

    private lateinit var storage: LibraryPersistence
    private lateinit var app: Application

    @Before
    fun setup() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences(
            "media_player_storage", Context.MODE_PRIVATE
        ).edit().clear().commit()
        val db = Room.inMemoryDatabaseBuilder(
            app, AWLibraryDatabase::class.java
        ).build()
        storage = LibraryPersistence(app, db)
    }

    private fun audio(
        id: String,
        artworkUri: String,
        favorite: Boolean = false
    ) = MediaItemData(
        id = id, title = "t-$id", artistOrDesc = "a",
        mediaUri = "file:///x/$id.mp3", artworkUri = artworkUri,
        mediaType = MediaType.AUDIO, isFavorite = favorite
    )

    @Test
    fun `artwork update survives pending whole list save`() {
        storage.saveAudios(
            listOf(audio("a1", "old1"), audio("a2", "old2"))
        )
        // حفظ معلّق التقط الغلاف القديم وتعديلاً آخر
        // (مفضلة) يجب أن يبقى هو أيضاً.
        storage.saveAudiosAsync(
            listOf(
                audio("a1", "old1", favorite = true),
                audio("a2", "old2")
            )
        )
        storage.updateMediaItemArtwork("audios", "a1", "new1")
        storage.flushPendingSaves()
        val after = storage.loadAudios()
        assertEquals(
            "new1",
            after.find { it.id == "a1" }?.artworkUri
        )
        assertTrue(after.find { it.id == "a1" }!!.isFavorite)
        assertEquals(
            "old2",
            after.find { it.id == "a2" }?.artworkUri
        )
    }

    @Test
    fun `artwork update does not resurrect item removed in pending save`() {
        storage.saveAudios(
            listOf(audio("a1", "old1"), audio("a2", "old2"))
        )
        storage.saveAudiosAsync(listOf(audio("a1", "old1")))
        storage.updateMediaItemArtwork("audios", "a2", "new2")
        storage.flushPendingSaves()
        val after = storage.loadAudios()
        assertEquals(listOf("a1"), after.map { it.id })
    }

    /**
     * عيب كونان (جولة 26): استئناف مستنفد يعيد عملاً
     * مكتملاً دون تنفيذ البلوك — حالة «جارٍ» وبوابتا
     * الاستعادة المضبوطة قبل الإطلاق يجب أن تتحرر
     * عبر onExhausted لا تعلق حتى موت العملية.
     */
    @Test
    fun `exhausted resume releases caller state and gates`() {
        val pending = PendingBackgroundTask(
            "backup_import", listOf("content://tree/test26d_dead")
        )
        val runs = AtomicInteger(0)
        fun launchFailing(id: String) = BackgroundTasks.launch(
            context = app,
            id = id,
            title = "استعادة النسخ الاحتياطي",
            pending = pending
        ) {
            runs.incrementAndGet()
            throw IllegalStateException("منحة مفقودة")
        }
        runBlocking { launchFailing("test26d_dead").join() }
        BackgroundTasks.takePendingForResume(app)
        runBlocking { launchFailing("test26d_dead").join() }
        assertEquals(2, runs.get())
        // محاولة ثالثة تعلّق (موت عملية أثناءها).
        val hang = kotlinx.coroutines.CompletableDeferred<Unit>()
        BackgroundTasks.takePendingForResume(app)
        val third = BackgroundTasks.launch(
            context = app,
            id = "test26d_dead",
            title = "استعادة النسخ الاحتياطي",
            pending = pending
        ) {
            runs.incrementAndGet()
            hang.await()
        }
        val deadline = System.currentTimeMillis() + 10_000
        while (runs.get() < 3 &&
            System.currentTimeMillis() < deadline
        ) {
            Thread.sleep(10)
        }
        assertEquals(3, runs.get())

        // إقلاع تالٍ: importBackup يضبط busy ويفتح
        // البوابتين ثم يطلق — مستنفد فلا بلوك، و
        // onExhausted يحرر كل شيء.
        var backupBusy = true
        var backupProgress: Float? = 0f
        val restoreGate = RestoreGate()
        val downloadGate = DownloadFinalizationGate()
        assertTrue(restoreGate.beginRestore())
        downloadGate.beginRestore()
        BackgroundTasks.takePendingForResume(app)
        val job = BackgroundTasks.launch(
            context = app,
            id = "test26d_dead_resume",
            title = "استعادة النسخ الاحتياطي",
            pending = pending,
            onExhausted = {
                backupBusy = false
                backupProgress = null
                downloadGate.endRestore()
                restoreGate.endRestore()
            }
        ) {
            runs.incrementAndGet()
        }
        assertTrue(job.isCompleted)
        assertEquals(3, runs.get())
        assertFalse(backupBusy)
        assertEquals(null, backupProgress)
        assertFalse(restoreGate.isRestoring())
        // البوابة حرة لاستعادة/مسح لاحقين.
        runBlocking { restoreGate.captureGeneration() }
        assertTrue(restoreGate.beginRestore())
        restoreGate.endRestore()
        hang.complete(Unit)
        runBlocking { third.join() }
    }
}

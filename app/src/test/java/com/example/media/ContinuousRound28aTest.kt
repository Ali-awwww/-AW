package com.example.media

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import java.io.File

/**
 * الجولة 28 (حزمة A) — فرز بصمة الصوت + مهام الخلفية:
 * تدقيق كل مهمة خلفية معلقة على إبلاغ التقدم — مسح
 * MediaStore ومسح ذاكرة الأغلفة كانا لا يُبلغان إلا
 * بعد انتهاء عملهما الطويل نفسه فيستنفدان بدءات
 * الاستئناف عند موت العملية أثناءه رغم تقدمهما،
 * وتجميع الأشخاص وحذف البصمات بلا مراحل معلنة،
 * وفارق كتابة علامة العدّاد كان يطلب تجاوز نقطة
 * الموت بنحو الربع ليعفو، ونشر إشعار التقدم كان
 * لكل عنصر، واستثناء عابر في عامل البصمة كان
 * فشلاً فارغاً بلا إعادة ولا عدّادات. عتبات
 * الاقتراح لم تُمسّ: لا اقتراح إلا بثقة عالية.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ContinuousRound28aTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext<Application>()

    // ---- دروز نقية ----

    @Test
    fun `done watermark gap is a thirty-second not an eighth`() {
        // عند 8000 الفارق 250: تخلّف العلامة عن نقطة
        // الموت وتجاوزها المطلوب للعفو معاً بحدود 6%
        // لا نحو الربع كما كان بفارق الثُمن.
        assertFalse(shouldRecordProgressDone(8_200, 8_000))
        assertTrue(shouldRecordProgressDone(8_300, 8_000))
        // صغيراً يبقى الحد الأدنى 32.
        assertFalse(shouldRecordProgressDone(40, 32))
        assertTrue(shouldRecordProgressDone(64, 32))
        assertTrue(shouldRecordProgressDone(1, 0))
    }

    @Test
    fun `task progress publishing is coalesced by percent`() {
        // نسبة لم تتغير: لا نشر (إشعار لكل عنصر كان
        // يخنق النظام في مكتبة كبيرة).
        assertFalse(shouldPublishTaskProgress(1, 1000, 9, 1000))
        // نسبة تغيرت: نشر.
        assertTrue(shouldPublishTaskProgress(9, 1000, 500, 1000))
        // اكتمال يُنشر دائماً ولو لم تتغير النسبة.
        assertTrue(shouldPublishTaskProgress(999, 1000, 1000, 1000))
        // مرحلة جديدة بإجمالي مختلف تُنشر فوراً.
        assertTrue(shouldPublishTaskProgress(5000, 0, 1, 2))
        assertTrue(shouldPublishTaskProgress(1, 2, 300, 0))
        // عدّاد بلا إجمالي: أوله ثم كل 32.
        assertTrue(shouldPublishTaskProgress(0, 0, 32, 0))
        assertFalse(shouldPublishTaskProgress(32, 0, 40, 0))
        assertTrue(shouldPublishTaskProgress(32, 0, 64, 0))
    }

    @Test
    fun `artwork clear delete percent is the first half`() {
        assertEquals(0, artworkClearDeletePercent(0, 200))
        assertEquals(25, artworkClearDeletePercent(100, 200))
        assertEquals(50, artworkClearDeletePercent(200, 200))
        // مجلد فارغ: الحذف منجز فالنصف كامل.
        assertEquals(50, artworkClearDeletePercent(0, 0))
        // خارج المدى يُقصّ ولا يتجاوز النصف.
        assertEquals(50, artworkClearDeletePercent(999, 200))
        assertEquals(0, artworkClearDeletePercent(-5, 200))
    }

    @Test
    fun `scan exception retries until cap then exhausted`() {
        assertEquals(
            ScanExceptionFate.RETRY,
            scanExceptionFate(0)
        )
        assertEquals(
            ScanExceptionFate.RETRY,
            scanExceptionFate(VoiceprintWorker.MAX_SCAN_ATTEMPTS - 2)
        )
        assertEquals(
            ScanExceptionFate.EXHAUSTED,
            scanExceptionFate(VoiceprintWorker.MAX_SCAN_ATTEMPTS - 1)
        )
        assertEquals(
            ScanExceptionFate.EXHAUSTED,
            scanExceptionFate(VoiceprintWorker.MAX_SCAN_ATTEMPTS + 3)
        )
    }

    // ---- تجميع الأشخاص: مرحلتا النوعين ----

    @Test
    fun `grouping reports each clustered type in order`() {
        fun print(key: String) = TrackVoiceprint(
            trackKey = key,
            embedding = floatArrayOf(1f, 0f, 0f),
            quality = 0.9f
        )
        val prints = (0 until 4).map { print("a$it") }
        val clustered = mutableListOf<MediaType>()
        val proposed = proposeSpeakerAlbumsByType(
            voiceprints = prints,
            dominantNameOf = { "سمير مصطفى" },
            typesOfKey = { setOf(MediaType.AUDIO) },
            onTypeClustered = { clustered.add(it) }
        )
        // مرحلتان صادقتان بترتيب النوعين ولو فرغ أحدهما.
        assertEquals(
            listOf(MediaType.AUDIO, MediaType.VIDEO),
            clustered
        )
        assertEquals(1, proposed.size)
        assertEquals(MediaType.AUDIO, proposed.first().mediaType)
    }

    // ---- مسح ذاكرة الأغلفة: تقدم أثناء الحذف ----

    @Test
    fun `artwork clear reports during deletion and keeps manual`() {
        val dir = artworkDir(context)
        dir.listFiles()?.forEach { it.delete() }
        val evictable = (0 until 40).map {
            File(dir, "art_item$it.jpg").apply { writeText("x") }
        }
        val manual = File(dir, "manual_keep.jpg").apply {
            writeText("x")
        }
        val progress = mutableListOf<Pair<Int, Int>>()
        val deleted = clearArtworkCacheFiles(context) { examined, total ->
            progress.add(examined to total)
        }
        assertEquals(40, deleted)
        assertTrue(evictable.none { it.exists() })
        // اليدوي اختيار مستخدم لا ذاكرة مؤقتة: يبقى.
        assertTrue(manual.exists())
        // إبلاغ أثناء الحذف لا بعده فقط، وآخره الإجمالي.
        assertTrue(progress.size >= 2)
        assertEquals(41 to 41, progress.last())
        assertTrue(
            progress.zipWithNext().all { (a, b) -> b.first > a.first }
        )
        manual.delete()
    }

    // ---- مسح MediaStore: عدّاد أثناء الاستعلام ----

    private class FixedProvider(
        private val audioRows: List<Array<Any?>>,
        private val videoRows: List<Array<Any?>>
    ) : ContentProvider() {
        override fun onCreate(): Boolean = true
        override fun query(
            uri: Uri,
            projection: Array<String>?,
            selection: String?,
            selectionArgs: Array<String>?,
            sortOrder: String?
        ): Cursor {
            val isAudio =
                uri == MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            val columns = if (isAudio) {
                arrayOf(
                    MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.TITLE,
                    MediaStore.MediaColumns.ARTIST,
                    MediaStore.MediaColumns.ALBUM,
                    MediaStore.MediaColumns.DURATION,
                    MediaStore.MediaColumns.SIZE,
                    MediaStore.MediaColumns.DATE_ADDED,
                    MediaStore.MediaColumns.DATA,
                    MediaStore.MediaColumns.MIME_TYPE,
                    MediaStore.Audio.Media.IS_MUSIC
                )
            } else {
                arrayOf(
                    MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.TITLE,
                    MediaStore.MediaColumns.ARTIST,
                    MediaStore.MediaColumns.ALBUM,
                    MediaStore.MediaColumns.DURATION,
                    MediaStore.MediaColumns.SIZE,
                    MediaStore.MediaColumns.DATE_ADDED,
                    MediaStore.MediaColumns.DATA,
                    MediaStore.MediaColumns.MIME_TYPE
                )
            }
            val cursor = MatrixCursor(columns)
            (if (isAudio) audioRows else videoRows)
                .forEach { cursor.addRow(it) }
            return cursor
        }
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(
            uri: Uri,
            selection: String?,
            selectionArgs: Array<String>?
        ): Int = 0
        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            selectionArgs: Array<String>?
        ): Int = 0
    }

    @Test
    fun `mediastore scan reports cumulative rows while querying`() {
        val audio = (0 until 600).map { i ->
            arrayOf<Any?>(
                i.toLong(), "song$i.mp3", "Song $i", "Artist",
                "Album", 180_000L, 4_000_000L, 1_700_000_000L,
                null, "audio/mpeg", 1
            )
        }
        val video = (0 until 100).map { i ->
            arrayOf<Any?>(
                i.toLong(), "clip$i.mp4", "Clip $i", null, null,
                60_000L, 20_000_000L, 1_700_000_000L, null,
                "video/mp4"
            )
        }
        ShadowContentResolver.registerProviderInternal(
            "media", FixedProvider(audio, video)
        )
        val progress = mutableListOf<Int>()
        val outcome = scanMediaStore(context) { rowsRead ->
            progress.add(rowsRead)
        }
        assertEquals(700, outcome.rawScannedTotal)
        // عدّاد تراكمي عبر النوعين أثناء القراءة،
        // مخنّق كل 256 صفاً: 256 ثم 512، لا إبلاغ
        // بعد انتهاء الاستعلام وحده كما كان.
        assertEquals(listOf(256, 512), progress)
    }

    // ---- تخنيق نشر التقدم: سلوك فعلي ----

    @Test
    fun `background task state coalesces per-item reports`() {
        val gate = CompletableDeferred<Unit>()
        val reported = CompletableDeferred<Unit>()
        val job = BackgroundTasks.launch(
            context = context,
            id = "test28a_coalesce",
            title = "مهمة اختبار"
        ) { report ->
            // تسعة تقارير بنسبة 0% كلها: أولها يُنشر
            // (إجمالي جديد) وبقيتها تُخنّق.
            for (done in 1..9) report(done, 1000)
            reported.complete(Unit)
            gate.await()
            report(500, 1000)
        }
        runBlocking {
            withTimeout(10_000) { reported.await() }
            val published = BackgroundTasks.tasks.value
                .first { it.id == "test28a_coalesce" }
            assertEquals(1, published.done)
            assertEquals(1000, published.total)
            gate.complete(Unit)
            withTimeout(10_000) { job.join() }
        }
        assertFalse(BackgroundTasks.isRunning("test28a_coalesce"))
    }
}

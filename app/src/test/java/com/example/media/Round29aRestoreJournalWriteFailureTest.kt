package com.example.media

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * الجولة 29 (حزمة A) — عيب كونان: فشل كتابة سجلّ
 * الاستعادة كان صامتاً في التجهيز والتعليم معاً.
 * محاكاة الفشل بنظام ملفات حقيقي بلا نقطة حقن في
 * كود الإنتاج: مجلد غير فارغ مكان مؤقت السجلّ
 * (restore-journal.json.tmp) يجعل الكتابة والحذف
 * يفشلان معاً عبر كل إعادة محاولة.
 */
@RunWith(RobolectricTestRunner::class)
class Round29aRestoreJournalWriteFailureTest {

    private val context: Context =
        ApplicationProvider.getApplicationContext()

    private val artworkName = "manual_item1.jpg"
    private val subtitleName = "sub_item1.srt"
    private val oldArtwork = byteArrayOf(1, 2, 3)
    private val newArtwork = byteArrayOf(9, 8, 7, 6)
    private val oldSubtitle = "old subtitle".toByteArray()
    private val newSubtitle =
        "1\n00:00:01,000 --> 00:00:02,000\nnew\n".toByteArray()

    private fun artworkFile() =
        File(manualArtworkDir(context), artworkName)

    private fun subtitleFile() =
        File(externalSubtitleDir(context), subtitleName)

    private fun journalFile() =
        File(context.filesDir, "restore-journal.json")

    private fun journalTmpBlocker() =
        File(context.filesDir, "restore-journal.json.tmp")

    private fun prefs() = context.getSharedPreferences(
        "vibe_player_checkpoints", Context.MODE_PRIVATE
    )

    /** سدّ كتابة السجلّ: مجلد غير فارغ مكان مؤقته. */
    private fun blockJournalWrite() {
        val blocker = journalTmpBlocker()
        blocker.mkdirs()
        File(blocker, "keep").writeText("x")
        assertTrue(blocker.isDirectory)
    }

    private fun unblockJournalWrite() {
        journalTmpBlocker().deleteRecursively()
    }

    @Before
    fun setUp() {
        unblockJournalWrite()
        AppBackup.recoverRestoreJournal(context)
        artworkFile().writeBytes(oldArtwork)
        subtitleFile().writeBytes(oldSubtitle)
        prefs().edit().clear()
            .putString("library_sort_video", "DEFAULT")
            .commit()
    }

    @After
    fun tearDown() {
        unblockJournalWrite()
        AppBackup.recoverRestoreJournal(context)
    }

    private fun stage() = AppBackup.stageRestore(
        context,
        mapOf(artworkName to newArtwork),
        mapOf(subtitleName to newSubtitle),
        mapOf(
            "vibe_player_checkpoints" to mapOf<String, Any>(
                "library_sort_video" to "TITLE"
            )
        )
    )

    @Test
    fun `journal write failure at staging throws and cleans up`() {
        blockJournalWrite()
        try {
            stage()
            fail("stageRestore must throw when journal write fails")
        } catch (_: IllegalStateException) {
            // متوقع: رمي صريح قبل معاملة المكتبة.
        }
        // لا سجلّ جزئي ولا مؤقتات مجهّزة متبقية.
        assertFalse(journalFile().exists())
        assertFalse(
            File(
                manualArtworkDir(context),
                "$artworkName.restore-tmp"
            ).exists()
        )
        assertFalse(
            File(
                externalSubtitleDir(context),
                "$subtitleName.restore-tmp"
            ).exists()
        )
        // الأهداف النهائية والإعدادات لم تُلمس: رسالة
        // «لم يتغير شيء» عند المستدعي صادقة.
        assertTrue(artworkFile().readBytes().contentEquals(oldArtwork))
        assertTrue(
            subtitleFile().readBytes().contentEquals(oldSubtitle)
        )
        assertEquals(
            "DEFAULT", prefs().getString("library_sort_video", null)
        )
        // بعد زوال سبب الفشل التجهيز يعمل من جديد نظيفاً.
        unblockJournalWrite()
        val staged = stage()
        assertEquals(setOf(artworkName), staged.artworkNames)
        assertTrue(journalFile().isFile)
        AppBackup.discardStagedRestore(context)
    }

    @Test
    fun `journal write failure at marking reports false then finishes in process`() {
        stage()
        blockJournalWrite()
        // التعليم يفشل عبر كل إعادة محاولة ويُقال بصدق.
        assertFalse(AppBackup.markRestoreCommitted(context))
        // السجلّ ما زال «staged» — لا ادعاء إكمال إقلاع.
        assertTrue(
            journalFile().readText(Charsets.UTF_8)
                .contains("\"staged\"")
        )
        // الإنهاء فوراً في العملية نفسها (كما يفعل
        // المستدعي) يطبّق كل شيء ويحذف السجلّ.
        unblockJournalWrite()
        val finished = AppBackup.finishStagedRestore(context)
        assertEquals(1, finished.artworkWritten)
        assertEquals(setOf(subtitleName), finished.subtitleNames)
        assertTrue(finished.settingsCommitted)
        assertTrue(finished.journalCleared)
        assertTrue(artworkFile().readBytes().contentEquals(newArtwork))
        assertTrue(
            subtitleFile().readBytes()
                .toString(Charsets.UTF_8).contains("new")
        )
        assertEquals(
            "TITLE", prefs().getString("library_sort_video", null)
        )
        assertFalse(journalFile().exists())
    }

    @Test
    fun `marking succeeds normally and is idempotent`() {
        stage()
        assertTrue(AppBackup.markRestoreCommitted(context))
        assertTrue(
            journalFile().readText(Charsets.UTF_8)
                .contains("\"committed\"")
        )
        assertTrue(AppBackup.markRestoreCommitted(context))
        val finished = AppBackup.finishStagedRestore(context)
        assertTrue(finished.settingsCommitted)
        assertTrue(finished.journalCleared)
    }

    @Test
    fun `finish without journal never claims settings committed`() {
        assertFalse(journalFile().exists())
        val finished = AppBackup.finishStagedRestore(context)
        assertEquals(0, finished.artworkWritten)
        assertTrue(finished.subtitleNames.isEmpty())
        assertFalse(finished.settingsCommitted)
        // لا شيء تغيّر فعلاً.
        assertTrue(artworkFile().readBytes().contentEquals(oldArtwork))
        assertEquals(
            "DEFAULT", prefs().getString("library_sort_video", null)
        )
    }

    @Test
    fun `marking without journal reports false`() {
        assertFalse(journalFile().exists())
        assertFalse(AppBackup.markRestoreCommitted(context))
    }
}

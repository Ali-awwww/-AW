package com.example.media

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * الجولة 28 (حزمة D) — سجلّ الاستعادة يضيّق نافذة
 * «الإعدادات والأغلفة/الترجمات خارج معاملة المكتبة»:
 * تجهيز بلا لمس أهداف نهائية، رمي عند موت قبل
 * الالتزام، وإكمال عند الإقلاع بعد الالتزام.
 */
@RunWith(RobolectricTestRunner::class)
class Round28dRestoreJournalTest {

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

    private fun prefs() = context.getSharedPreferences(
        "vibe_player_checkpoints", Context.MODE_PRIVATE
    )

    @Before
    fun setUp() {
        AppBackup.recoverRestoreJournal(context)
        artworkFile().writeBytes(oldArtwork)
        subtitleFile().writeBytes(oldSubtitle)
        prefs().edit().clear()
            .putString("library_sort_video", "DEFAULT")
            .commit()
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
    fun `staging touches no final target or setting`() {
        val staged = stage()
        assertEquals(setOf(artworkName), staged.artworkNames)
        assertEquals(setOf(subtitleName), staged.subtitleNames)
        // الأهداف النهائية والإعدادات كما هي حتى الالتزام.
        assertTrue(artworkFile().readBytes().contentEquals(oldArtwork))
        assertTrue(
            subtitleFile().readBytes().contentEquals(oldSubtitle)
        )
        assertEquals(
            "DEFAULT", prefs().getString("library_sort_video", null)
        )
        assertTrue(journalFile().isFile)
    }

    @Test
    fun `death before commit discards staging at startup`() {
        stage()
        // محاكاة إقلاع بعد موت قبل التزام المعاملة.
        AppBackup.recoverRestoreJournal(context)
        assertTrue(artworkFile().readBytes().contentEquals(oldArtwork))
        assertTrue(
            subtitleFile().readBytes().contentEquals(oldSubtitle)
        )
        assertEquals(
            "DEFAULT", prefs().getString("library_sort_video", null)
        )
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
    }

    @Test
    fun `death after commit completes at startup`() {
        stage()
        AppBackup.markRestoreCommitted(context)
        // محاكاة إقلاع بعد موت قطع الإنهاء.
        AppBackup.recoverRestoreJournal(context)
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
    fun `finish in process renames applies and clears journal`() {
        stage()
        AppBackup.markRestoreCommitted(context)
        val finished = AppBackup.finishStagedRestore(context)
        assertEquals(1, finished.artworkWritten)
        assertEquals(setOf(subtitleName), finished.subtitleNames)
        assertTrue(finished.settingsCommitted)
        assertTrue(artworkFile().readBytes().contentEquals(newArtwork))
        assertEquals(
            "TITLE", prefs().getString("library_sort_video", null)
        )
        assertFalse(journalFile().exists())
    }

    @Test
    fun `discard never drops a committed restore`() {
        stage()
        AppBackup.markRestoreCommitted(context)
        // مسار finally عند إلغاء بعد الالتزام: يُنهى لا يُرمى.
        AppBackup.discardStagedRestore(context)
        assertTrue(artworkFile().readBytes().contentEquals(newArtwork))
        assertEquals(
            "TITLE", prefs().getString("library_sort_video", null)
        )
        assertFalse(journalFile().exists())
    }

    @Test
    fun `corrupt journal is cleared without touching targets`() {
        journalFile().writeText("{not json")
        AppBackup.recoverRestoreJournal(context)
        assertFalse(journalFile().exists())
        assertTrue(artworkFile().readBytes().contentEquals(oldArtwork))
        assertEquals(
            "DEFAULT", prefs().getString("library_sort_video", null)
        )
    }

    @Test
    fun `new staging first resolves a leftover journal`() {
        stage()
        AppBackup.markRestoreCommitted(context)
        // استعادة ثانية تبدأ والسجلّ ملتزم لم يُنهَ:
        // يُنهى الأول قبل تجهيز الثاني فلا يضيع.
        val staged = AppBackup.stageRestore(
            context,
            mapOf(artworkName to byteArrayOf(5, 5)),
            emptyMap(),
            emptyMap()
        )
        assertEquals(setOf(artworkName), staged.artworkNames)
        assertTrue(artworkFile().readBytes().contentEquals(newArtwork))
        AppBackup.discardStagedRestore(context)
        assertTrue(artworkFile().readBytes().contentEquals(newArtwork))
    }
}

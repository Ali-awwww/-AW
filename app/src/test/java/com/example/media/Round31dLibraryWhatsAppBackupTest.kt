package com.example.media

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * الجولة 31 (حزمة D) — مكتبة وواتساب ونسخ احتياطي:
 * بقية عيب كونان في سجلّ الاستعادة، وإعدادات فاسدة
 * كلها لا تمسح إعدادات الجهاز، وأغلفة/ترجمات فاسدة
 * لا تُصدَّر كأنها سليمة، ونوع وسائط مجهول لا يتحول
 * صوتاً/فيديو صامتاً، وغياب مجلد حالات مرشح ليس
 * فشل إذن، وخام ترحيل تالف لا يحجب نسخته الصالحة.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Round31dLibraryWhatsAppBackupTest {

    private val context: Context =
        ApplicationProvider.getApplicationContext()

    private val jpeg = byteArrayOf(
        0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 1, 2, 3
    )
    private val srt =
        "1\n00:00:01,000 --> 00:00:02,000\nhello\n"
            .toByteArray()

    @Before
    fun setUp() {
        cleanFiles()
        context.getSharedPreferences(
            "media_player_storage", Context.MODE_PRIVATE
        ).edit().clear().commit()
        context.getSharedPreferences(
            "vibe_player_checkpoints", Context.MODE_PRIVATE
        ).edit().clear()
            .putString("library_sort_video", "TITLE")
            .commit()
    }

    @After
    fun tearDown() {
        cleanFiles()
        AppBackup.recoverRestoreJournal(context)
    }

    private fun cleanFiles() {
        for (dir in listOf(
            artworkDir(context),
            manualArtworkDir(context),
            externalSubtitleDir(context)
        )) {
            dir.listFiles()?.forEach { file ->
                if (file.name.contains("r31d")) file.delete()
            }
        }
        File(context.filesDir, "restore-journal.json").delete()
        File(context.filesDir, "restore-journal.json.tmp")
            .deleteRecursively()
    }

    // --- بقية عيب كونان: سجلّ حاضر غير مقروء ---

    @Test
    fun `finish with corrupt journal does not claim cleared`() {
        File(context.filesDir, "restore-journal.json")
            .writeText("{not json", Charsets.UTF_8)
        val finished = AppBackup.finishStagedRestore(context)
        assertEquals(0, finished.artworkWritten)
        assertFalse(finished.settingsCommitted)
        // الملف باقٍ فعلاً — لا ادعاء مسح لم يحدث.
        assertFalse(finished.journalCleared)
        assertTrue(
            File(context.filesDir, "restore-journal.json")
                .exists()
        )
        // الإقلاع التالي يحسمه كنساً.
        AppBackup.recoverRestoreJournal(context)
        assertFalse(
            File(context.filesDir, "restore-journal.json")
                .exists()
        )
    }

    // --- إعدادات فاسدة كلها لا تمسح إعدادات الجهاز ---

    private fun backupJson(settingsJson: String): String =
        """{"format":"aw-player-backup","formatVersion":1,""" +
            """"audios":[],"videos":[],"downloaded":[],""" +
            """"playlists":[],"history":[],""" +
            """"settings":$settingsJson}"""

    @Test
    fun `all corrupt settings file does not wipe device settings`() {
        val parsed = AppBackup.parse(
            backupJson(
                """{"vibe_player_checkpoints":{""" +
                    """"unknown_key":{"t":"s","v":"x"},""" +
                    """"library_sort_video":{"t":"i","v":7}}}"""
            )
        )!!
        assertTrue(parsed.skippedEntries >= 2)
        assertFalse(
            parsed.settings.containsKey("vibe_player_checkpoints")
        )
        AppBackup.applySettings(context, parsed.settings)
        assertEquals(
            "TITLE",
            context.getSharedPreferences(
                "vibe_player_checkpoints", Context.MODE_PRIVATE
            ).getString("library_sort_video", null)
        )
    }

    @Test
    fun `genuinely empty settings file still mirrors empty`() {
        val parsed = AppBackup.parse(
            backupJson("""{"vibe_player_checkpoints":{}}""")
        )!!
        assertTrue(
            parsed.settings["vibe_player_checkpoints"]!!
                .isEmpty()
        )
        AppBackup.applySettings(context, parsed.settings)
        assertNull(
            context.getSharedPreferences(
                "vibe_player_checkpoints", Context.MODE_PRIVATE
            ).getString("library_sort_video", null)
        )
    }

    // --- أغلفة/ترجمات فاسدة لا تُصدَّر كسليمة ---

    @Test
    fun `buildJson drops artwork restore would reject`() {
        val json = AppBackup.buildJson(
            audios = emptyList(),
            videos = emptyList(),
            downloaded = emptyList(),
            playlists = emptyList(),
            history = emptyList(),
            settings = emptyMap(),
            manualArtwork = mapOf(
                "manual_r31d_ok.jpg" to jpeg,
                "manual_r31d_bad.jpg" to byteArrayOf(1, 2, 3),
                "manual_r31d_empty.jpg" to ByteArray(0)
            ),
            appVersion = "test",
            exportedAtMs = 0L
        )
        val parsed = AppBackup.parse(json)!!
        assertEquals(
            setOf("manual_r31d_ok.jpg"),
            parsed.manualArtwork.keys
        )
        assertEquals(0, parsed.skippedEntries)
    }

    @Test
    fun `collect artwork counts corrupt and keeps valid twin`() {
        // توأم صالح في الذاكرة القديمة وفاسد في الدائم:
        // الفاسد لا يدهس الصالح ولا يُعدّ متخطى ما دام
        // الصالح جُمع. وغلاف فاسد وحده يُعدّ متخطى.
        File(artworkDir(context), "manual_r31d_twin.jpg")
            .writeBytes(jpeg)
        File(manualArtworkDir(context), "manual_r31d_twin.jpg")
            .writeBytes(byteArrayOf(9, 9, 9))
        File(manualArtworkDir(context), "manual_r31d_bad.jpg")
            .writeBytes(byteArrayOf(9, 9, 9))
        val collected =
            AppBackup.collectManualArtworkWithSkipped(context)
        assertTrue(
            collected.files["manual_r31d_twin.jpg"]!!
                .contentEquals(jpeg)
        )
        assertFalse(
            collected.files.containsKey("manual_r31d_bad.jpg")
        )
        assertEquals(1, collected.skipped)
    }

    @Test
    fun `collect subtitles counts content mismatch as skipped`() {
        File(externalSubtitleDir(context), "sub_r31d_ok.srt")
            .writeBytes(srt)
        File(externalSubtitleDir(context), "sub_r31d_bad.srt")
            .writeBytes("not a subtitle".toByteArray())
        val collected =
            AppBackup.collectExternalSubtitlesWithSkipped(context)
        assertTrue(
            collected.files.containsKey("sub_r31d_ok.srt")
        )
        assertFalse(
            collected.files.containsKey("sub_r31d_bad.srt")
        )
        assertEquals(1, collected.skipped)
    }

    // --- فصل النوعين: مجهول لا يتحول صامتاً ---

    private fun itemJson(id: String, mediaType: String): String =
        """{"id":"$id","title":"t","artistOrDesc":"",""" +
            """"mediaUri":"content://media/$id",""" +
            """"artworkUri":"","durationMs":1,""" +
            """"mediaType":"$mediaType"}"""

    @Test
    fun `unknown media type item is skipped and counted`() {
        val (items, skipped) = parseMediaItemJsonArray(
            "[${itemJson("a1", "AUDIO")}," +
                "${itemJson("x1", "IMAGE")}," +
                "${itemJson("v1", "VIDEO")}]"
        )
        assertEquals(listOf("a1", "v1"), items.map { it.id })
        assertEquals(1, skipped)
        // الغائب قديماً يبقى AUDIO كما كان.
        val (legacy, legacySkipped) = parseMediaItemJsonArray(
            """[{"id":"o1","title":"t","mediaUri":"u"}]"""
        )
        assertEquals(MediaType.AUDIO, legacy.single().mediaType)
        assertEquals(0, legacySkipped)
    }

    @Test
    fun `unknown media type download is skipped and counted`() {
        val (items, skipped) = parseDownloadJsonArray(
            """[{"id":"d1","url":"https://x/a.mp3",""" +
                """"fileName":"a.mp3","status":"FAILED",""" +
                """"mediaType":"IMAGE"},""" +
                """{"id":"d2","url":"https://x/b.mp3",""" +
                """"fileName":"b.mp3","status":"FAILED",""" +
                """"mediaType":"AUDIO"}]"""
        )
        assertEquals(listOf("d2"), items.map { it.id })
        assertEquals(1, skipped)
    }

    @Test
    fun `corrupt play count type is dropped not merged to audio`() {
        val map = listOf(
            PlayCountEntity("VIDEO", "same", 3, 10L),
            PlayCountEntity("IMAGE", "same", 9, 20L),
            PlayCountEntity("AUDIO", "same", 1, 30L)
        ).toPlayCountMap()
        assertEquals(2, map.size)
        assertEquals(
            3, map[playCountKey(MediaType.VIDEO, "same")]!!.count
        )
        assertEquals(
            1, map[playCountKey(MediaType.AUDIO, "same")]!!.count
        )
    }

    @Test
    fun `corrupt download row type inferred from file name`() {
        val entity = DownloadTaskEntity(
            id = "d1", url = "https://x/a.mp3",
            fileName = "a.mp3", progress = 0f,
            bytesDownloaded = 0L, totalBytes = -1L,
            status = "FAILED", mediaType = "IMAGE",
            savedUri = null, errorMessage = null,
            supportsResume = true, timestamp = 0L,
            originUrl = "", audioUrl = "", expiresAtMs = 0L,
            sourceChannel = "", thumbnailUrl = "",
            mediaLabel = ""
        )
        assertEquals(
            MediaType.AUDIO, entity.toDownloadItem().mediaType
        )
    }

    // --- واتساب: غياب مرشح ليس فشل إذن ---

    @Test
    fun `absent whatsapp candidate is not announced failure`() {
        // واتساب قُرئ وأعمال غير مثبّت: لا فشل أصلاً.
        assertEquals(
            false to false,
            resolveWhatsAppCandidateOutcomes(
                listOf(
                    WhatsAppCandidateOutcome.READ,
                    WhatsAppCandidateOutcome.ABSENT
                )
            )
        )
        // غياب الكل: منح سليم بلا مجلدات — فارغ لا فشل.
        assertEquals(
            false to false,
            resolveWhatsAppCandidateOutcomes(
                listOf(
                    WhatsAppCandidateOutcome.ABSENT,
                    WhatsAppCandidateOutcome.ABSENT
                )
            )
        )
        // فشل حقيقي بجوار مقروء: جزئي معلن كما كان.
        assertEquals(
            false to true,
            resolveWhatsAppCandidateOutcomes(
                listOf(
                    WhatsAppCandidateOutcome.READ,
                    WhatsAppCandidateOutcome.FAILED
                )
            )
        )
        // فشل الكل: فشل كلي.
        assertEquals(
            true to false,
            resolveWhatsAppCandidateOutcomes(
                listOf(
                    WhatsAppCandidateOutcome.FAILED,
                    WhatsAppCandidateOutcome.FAILED
                )
            )
        )
        // مجسّ مجلد مخصص فاشل بجوار مقروء: معفى.
        assertEquals(
            false to false,
            resolveWhatsAppCandidateOutcomes(
                listOf(
                    WhatsAppCandidateOutcome.FAILED,
                    WhatsAppCandidateOutcome.READ
                ),
                probeFlags = listOf(true, false)
            )
        )
    }

    // --- ترحيل: خام تالف لا يحجب نسخته الصالحة ---

    @Test
    fun `legacy raw choice prefers parseable and backup`() {
        assertEquals(
            "[]", legacyRawOrBackup("[]", "[{\"id\":1}]")
        )
        assertEquals(
            "[{\"id\":1}]",
            legacyRawOrBackup("{garbage", "[{\"id\":1}]")
        )
        assertEquals(
            "[{\"id\":1}]", legacyRawOrBackup("", "[{\"id\":1}]")
        )
        assertEquals(
            "{garbage", legacyRawOrBackup("{garbage", "junk")
        )
        assertNull(legacyRawOrBackup(null, null))
    }

    @Test
    fun `migration uses backup when raw is corrupt`() {
        val prefs = context.getSharedPreferences(
            "media_player_storage", Context.MODE_PRIVATE
        )
        prefs.edit()
            .putString("library_audios_json", "{corrupt")
            .putString(
                "library_audios_json.bak_v1",
                "[${itemJson("a1", "AUDIO")}]"
            )
            .commit()
        val db = Room.inMemoryDatabaseBuilder(
            context, AWLibraryDatabase::class.java
        ).build()
        val storage = LibraryPersistence(context, db)
        assertEquals(
            listOf("a1"), storage.loadAudios().map { it.id }
        )
        db.close()
    }
}

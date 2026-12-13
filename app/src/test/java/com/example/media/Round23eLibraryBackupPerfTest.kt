package com.example.media

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * الجولة 23 (حزمة E) — نسخ حالات واتساب المحفوظة
 * بتحقق صارم وصدق مع النسخ القديم، صرامة أنواع
 * إعدادات النسخ، تقليم سجل المحفوظة، وتكافؤ بحث
 * الفهرس الكسول وتوحيد النص بعد تسريعهما.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Round23eLibraryBackupPerfTest {

    private lateinit var app: Application

    @Before
    fun setup() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences(
            AppBackup.WHATSAPP_PREFS, Context.MODE_PRIVATE
        ).edit().clear().commit()
    }

    private fun jsonWithSettings(
        settings: Map<String, Map<String, Any>>
    ): String = AppBackup.buildJson(
        emptyList(), emptyList(), emptyList(), emptyList(),
        emptyList(), settings, emptyMap(), "1.0.55", 1L
    )

    @Test
    fun `whatsapp saved keys round trip and tree grants never export`() {
        val saved = setOf(
            "img-20261213-wa0001.jpg|123456|1765600000000",
            "uri|content://com.android.externalstorage.documents/tree/x"
        )
        val json = jsonWithSettings(
            mapOf(
                AppBackup.WHATSAPP_PREFS to mapOf(
                    AppBackup.WHATSAPP_SAVED_KEYS_KEY to saved,
                    // منحة SAF: لا تُصدَّر أبداً.
                    AppBackup.WHATSAPP_TREE_URIS_KEY to
                        setOf("content://tree/secret-grant")
                )
            )
        )
        assertFalse(json.contains("secret-grant"))
        val parsed = AppBackup.parse(json)
        assertNotNull(parsed)
        parsed!!
        assertTrue(parsed.hasWhatsAppSavedKeys)
        assertEquals(saved, parsed.whatsAppSavedKeys)
    }

    @Test
    fun `old backup without whatsapp keys is honest and leaves device keys`() {
        val json = jsonWithSettings(
            mapOf("vibe_player_checkpoints" to mapOf("k" to "v"))
        )
        val parsed = AppBackup.parse(json)!!
        assertFalse(parsed.hasWhatsAppSavedKeys)
        assertTrue(parsed.whatsAppSavedKeys.isEmpty())
        val report = AppBackup.reportFor(
            emptyList(), emptyList(), emptyList(), emptyList(), 0,
            whatsAppSavedIncluded = parsed.hasWhatsAppSavedKeys
        )
        assertTrue(
            report.summaryArabic(restored = true)
                .contains("لا يحمل سجل حالات واتساب المحفوظة")
        )
        // الاستعادة لا تمس سجل الجهاز.
        val prefs = app.getSharedPreferences(
            AppBackup.WHATSAPP_PREFS, Context.MODE_PRIVATE
        )
        prefs.edit().putStringSet(
            AppBackup.WHATSAPP_SAVED_KEYS_KEY,
            setOf("a.jpg|10|1765600000000")
        ).commit()
        AppBackup.applySettings(app, parsed.settings)
        assertEquals(
            setOf("a.jpg|10|1765600000000"),
            prefs.getStringSet(
                AppBackup.WHATSAPP_SAVED_KEYS_KEY, emptySet()
            )
        )
    }

    @Test
    fun `invalid whatsapp keys and foreign keys are skipped and counted`() {
        val json = """
            {"format":"aw-player-backup","formatVersion":1,
             "audios":[],"videos":[],"downloaded":[],
             "playlists":[],"history":[],
             "settings":{"whatsapp_status_prefs":{
               "saved_keys":{"t":"ss","v":[
                 "ok.jpg|10|1765600000000",
                 "bad-no-pipes",
                 "x.jpg|-5|1765600000000",
                 "y.jpg|10|99999999999999",
                 "z.jpg|0|0",
                 "uri|"
               ]},
               "tree_uris":{"t":"ss","v":["content://tree/x"]}
             }}}
        """.trimIndent()
        val parsed = AppBackup.parse(json)!!
        assertEquals(
            setOf("ok.jpg|10|1765600000000"),
            parsed.whatsAppSavedKeys
        )
        // 5 هويات فاسدة + مفتاح tree_uris الغريب.
        assertEquals(6, parsed.skippedEntries)
    }

    @Test
    fun `collect and apply whatsapp keys merge as union`() {
        val prefs = app.getSharedPreferences(
            AppBackup.WHATSAPP_PREFS, Context.MODE_PRIVATE
        )
        prefs.edit()
            .putStringSet(
                AppBackup.WHATSAPP_SAVED_KEYS_KEY,
                setOf("here.jpg|10|1765600000000")
            )
            .putStringSet(
                AppBackup.WHATSAPP_TREE_URIS_KEY,
                setOf("content://tree/here")
            )
            .commit()
        val collected = AppBackup.collectSettings(app)
        assertEquals(
            setOf("here.jpg|10|1765600000000"),
            collected[AppBackup.WHATSAPP_PREFS]
                ?.get(AppBackup.WHATSAPP_SAVED_KEYS_KEY)
        )
        AppBackup.applySettings(
            app,
            mapOf(
                AppBackup.WHATSAPP_PREFS to mapOf(
                    AppBackup.WHATSAPP_SAVED_KEYS_KEY to
                        setOf("there.mp4|20|1765600000000")
                )
            )
        )
        assertEquals(
            setOf(
                "here.jpg|10|1765600000000",
                "there.mp4|20|1765600000000"
            ),
            prefs.getStringSet(
                AppBackup.WHATSAPP_SAVED_KEYS_KEY, emptySet()
            )
        )
        // منحة هذا الجهاز لا تُمسّ.
        assertEquals(
            setOf("content://tree/here"),
            prefs.getStringSet(
                AppBackup.WHATSAPP_TREE_URIS_KEY, emptySet()
            )
        )
    }

    @Test
    fun `setting values with wrong json type are rejected not zeroed`() {
        val json = """
            {"format":"aw-player-backup","formatVersion":1,
             "audios":[],"videos":[],"downloaded":[],
             "playlists":[],"history":[],
             "settings":{"vibe_player_checkpoints":{
               "cp_pos_pl1":{"t":"l","v":7},
               "cp_pos_pl2":{"t":"l","v":"7"},
               "library_sort_audio_ascending":{"t":"b","v":1},
               "library_sort_audio":{"t":"s","v":42},
               "person_overrides":{"t":"ss","v":["ok",5]},
               "library_exclusions":{"t":"ss","v":["folder:Music/x"]}
             }}}
        """.trimIndent()
        val parsed = AppBackup.parse(json)!!
        val values = parsed.settings["vibe_player_checkpoints"]!!
        assertEquals(7L, values["cp_pos_pl1"])
        assertEquals(
            setOf("folder:Music/x"),
            values["library_exclusions"]
        )
        assertFalse(values.containsKey("cp_pos_pl2"))
        assertFalse(
            values.containsKey("library_sort_audio_ascending")
        )
        assertFalse(values.containsKey("library_sort_audio"))
        assertFalse(values.containsKey("person_overrides"))
    }

    @Test
    fun `prune drops only old timestamped saved keys`() {
        val now = 1_800_000_000_000L
        val day = 24L * 60 * 60 * 1000
        val keys = setOf(
            "new.jpg|10|${now - day}",
            "old.jpg|10|${now - 91 * day}",
            "uri|content://tree/x",
            "unparseable",
            "zero.jpg|10|0"
        )
        assertEquals(
            keys - "old.jpg|10|${now - 91 * day}",
            pruneWhatsAppSavedKeys(keys, now)
        )
    }

    private fun item(id: String, title: String) = MediaItemData(
        id = id, title = title, artistOrDesc = "الشيخ محمد",
        mediaUri = "file:///x/$id", artworkUri = "",
        album = "سلسلة الدروس", folderPath = "Download/دروس/"
    )

    @Test
    fun `lazy search index cache matches direct index and empty query`() {
        val items = listOf(
            item("1", "محاضرة الإيمان"),
            item("2", "شرح التوحيد"),
            item("3", "الإيمان والعمل")
        )
        val cache = LibrarySearchIndexCache()
        assertSame(items, cache.filter(items, emptyList()))
        val tokens = librarySearchTokens("الايمان")
        assertEquals(
            LibrarySearchIndex(items).filter(tokens).map { it.id },
            cache.filter(items, tokens).map { it.id }
        )
        // قائمة جديدة بمحتوى مختلف: لا نتائج قديمة.
        val changed = listOf(item("9", "موضوع آخر"))
        assertTrue(cache.filter(changed, tokens).isEmpty())
        // العودة للقائمة الأولى تعيد بناءً صحيحاً.
        assertEquals(2, cache.filter(items, tokens).size)
    }

    @Test
    fun `repeated text sorts with warm collation keys stay identical`() {
        val items = listOf(
            item("1", "موسيقى"), item("2", "أغنية"),
            item("3", "باب"), item("4", "banana"),
            item("5", "Apple")
        )
        val first = sortLibraryItems(items, LibrarySort.TITLE)
            .map { it.id }
        repeat(3) {
            assertEquals(
                first,
                sortLibraryItems(items, LibrarySort.TITLE)
                    .map { it.id }
            )
            assertEquals(
                first.reversed(),
                sortLibraryItems(
                    items, LibrarySort.TITLE, ascending = false
                ).map { it.id }
            )
        }
    }

    @Test
    fun `normalize search text collapses whitespace exactly`() {
        assertEquals(
            "محاضره الايمان 1",
            normalizeSearchText("  محاضرة\tالإيمان\n١  ")
        )
        assertEquals("", normalizeSearchText("  -_/  "))
        assertEquals(
            "a b c",
            normalizeSearchText("a\u000Bb\u000Cc")
        )
        assertNull(
            AppBackup.sanitizeWhatsAppSavedKey("x.jpg|10")
        )
        assertEquals(
            "a|b.jpg|10|1765600000000",
            AppBackup.sanitizeWhatsAppSavedKey(
                "a|b.jpg|10|1765600000000"
            )
        )
    }
}

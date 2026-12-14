package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * الجولة 30 (حزمة D) — مكتبة/مسح/حالات واتساب/نسخ
 * احتياطي: صيد أخطاء حقيقي بأدلة، وفصل صوت/فيديو
 * صارم، وقياس أداء بحث/فرز في ملف القياس المرافق.
 */
class ContinuousRound30dTest {

    private fun item(id: String) = MediaItemData(
        id = id,
        title = "مقطع $id",
        artistOrDesc = "",
        mediaUri = "content://tree/$id",
        artworkUri = "",
        durationMs = 1000L,
        mediaType = MediaType.AUDIO
    )

    private val treeUri =
        "content://com.android.externalstorage.documents" +
            "/tree/primary%3AMusic"

    // ---- مزامنة مجلد أُفرغ تماماً ----

    @Test
    fun `complete empty rescan empties the folder playlist`() {
        // حذف كل ملفات المجلد: مسح مكتمل فارغ يجب أن
        // يُزامَن كحذف أي ملف — كان الحارس القديم يُبقي
        // العناصر الميتة للأبد لأن علم الاكتمال لم يكن
        // يصل قرار الاستيراد أصلاً.
        val existing = Playlist(
            id = "pl-1",
            name = "مجلد: الموسيقى",
            description = "2 ملفات وسائط متزامنة",
            items = listOf(item("a"), item("b")),
            checkpoint = null,
            sourceTreeUri = treeUri
        )
        val result = resolveFolderPlaylistImport(
            playlists = listOf(existing),
            treeUriString = treeUri,
            folderName = "الموسيقى",
            items = emptyList(),
            scanComplete = true
        )
        assertTrue(result is FolderPlaylistImport.Reused)
        val reused =
            (result as FolderPlaylistImport.Reused).playlist
        assertEquals("pl-1", reused.id)
        assertTrue(reused.items.isEmpty())
        assertEquals(
            "0 ملفات وسائط متزامنة", reused.description
        )
    }

    @Test
    fun `incomplete empty rescan still keeps existing items`() {
        // فشل قراءة/سحب منح = مسح جزئي فارغ: الحارس
        // باقٍ فلا يمسح فشلٌ قائمةً قائمة.
        val existing = Playlist(
            id = "pl-1",
            name = "مجلد: الموسيقى",
            description = "2 ملفات وسائط متزامنة",
            items = listOf(item("a"), item("b")),
            checkpoint = null,
            sourceTreeUri = treeUri
        )
        val result = resolveFolderPlaylistImport(
            playlists = listOf(existing),
            treeUriString = treeUri,
            folderName = "الموسيقى",
            items = emptyList(),
            scanComplete = false
        )
        val reused =
            (result as FolderPlaylistImport.Reused).playlist
        assertEquals(
            listOf("a", "b"), reused.items.map { it.id }
        )
    }

    // ---- قصّ مسح كاذب لمجلد مزار ----

    @Test
    fun `folder reached beyond depth but visited shallow is not truncated`() {
        fun dir(id: String) = FolderDocEntry(
            id, id, "vnd.android.document/directory", true
        )
        fun file(id: String) = FolderDocEntry(
            id, "$id.mp3", "audio/mpeg", false
        )
        // «shared» يظهر أولاً وراء حد العمق (طريق طويل)
        // ثم من الجذر مباشرة (اختصار مزوّد): محتواه
        // يُجمع كاملاً فلا قصّ يُعلَن.
        val tree = mapOf(
            "root" to listOf(dir("a"), dir("shared")),
            "a" to listOf(dir("b")),
            "b" to listOf(dir("shared")),
            "shared" to listOf(file("f1"))
        )
        var truncated = false
        val found = collectFolderMediaDocs(
            "root", maxDepth = 2,
            onTruncated = { truncated = true }
        ) { tree[it].orEmpty() }
        assertEquals(listOf("f1"), found.map { it.docId })
        assertFalse(truncated)

        // وبلا الطريق القصير يبقى القصّ معلناً كما كان.
        truncated = false
        val deepOnly = mapOf(
            "root" to listOf(dir("a")),
            "a" to listOf(dir("b")),
            "b" to listOf(dir("shared")),
            "shared" to listOf(file("f1"))
        )
        val foundDeep = collectFolderMediaDocs(
            "root", maxDepth = 2,
            onTruncated = { truncated = true }
        ) { deepOnly[it].orEmpty() }
        assertTrue(foundDeep.isEmpty())
        assertTrue(truncated)
    }
}

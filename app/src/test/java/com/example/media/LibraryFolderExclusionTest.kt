package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * v1.0.20 (NB-2) — درز نقي لاستبعاد المجلد: استخراج
 * معرّف MediaStore من رابط المحتوى، ليمطابَق عنصر
 * ممسوح (رابطه `content://media/...`) بروابط إخوته
 * في المجلد نفسه عند الاستبعاد. قبل هذا الإصلاح كان
 * `excludeFolder` يزيل المطابِقين بمسار الملف فقط —
 * فعنصر ممسوح لا مسار له لم يكن يُزال أبداً، ولا حتى
 * المقطع المنقور نفسه.
 */
class LibraryFolderExclusionTest {

    @Test
    fun `audio content uri yields its id`() {
        assertEquals(
            42L,
            mediaStoreItemIdForContentUri("content://media/external/audio/media/42")
        )
    }

    @Test
    fun `video content uri yields its id`() {
        assertEquals(
            7L,
            mediaStoreItemIdForContentUri("content://media/external/video/media/7")
        )
    }

    @Test
    fun `non mediastore uri yields null`() {
        assertNull(mediaStoreItemIdForContentUri("file:///storage/emulated/0/Music/song.mp3"))
        assertNull(
            mediaStoreItemIdForContentUri(
                "content://com.android.externalstorage.documents/document/primary%3AMusic%2Fsong.mp3"
            )
        )
        assertNull(mediaStoreItemIdForContentUri("https://example.com/song.mp3"))
    }

    @Test
    fun `non numeric tail yields null`() {
        assertNull(mediaStoreItemIdForContentUri("content://media/external/audio/media/abc"))
        assertNull(mediaStoreItemIdForContentUri("content://media/external/audio/media/"))
        assertNull(mediaStoreItemIdForContentUri("content://media/external/audio/media"))
    }

    @Test
    fun `blank uri yields null`() {
        assertNull(mediaStoreItemIdForContentUri(""))
        assertNull(mediaStoreItemIdForContentUri("   "))
    }

    @Test
    fun `albumart uri is not an item uri`() {
        assertNull(
            mediaStoreItemIdForContentUri("content://media/external/audio/albumart/5")
        )
    }
}

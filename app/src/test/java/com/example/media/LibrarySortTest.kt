package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.0.18 (528) — خيارات فرز المكتبة. الفرز عرضي فقط
 * (لا يعيد ترتيب القوائم المخزّنة — فترتيب التشغيل والطابور
 * والاستيراد يعتمد عليها) ولكل شاشة (موسيقى/فيديو) اختيارها
 * المحفوظ. العنوان بترتيب لغة (`Collator`) لا بمقارنة نقاط
 * الشفرة الخام — فالترتيب الخام يضع «Banana» قبل «apple»
 * (B قبل a)، بينما الترتيب بلكنة يقدّم «apple» (مقارنة بلا
 * حساسية لحالة الأحرف).
 *
 * النطاق الصادق: العنوان والمدة فقط في v1.0.18 — الفنان
 * والأحدث يحتاجان حقلاً محفوظاً جديداً + ترحيل Room (لا
 * حقل `artist` منفصل — الفنان مطوي في `artistOrDesc` —
 * ولا حقل تاريخ إضافة؛ انظر RESEARCH-1.0.18 §2-528)،
 * فيُرحَّلان إلى دورة الترحيل بدل تزويرهما من `mtime`.
 */
class LibrarySortTest {

    private fun item(id: String, title: String, durationMs: Long = 0L) =
        MediaItemData(
            id = id, title = title, artistOrDesc = "a",
            mediaUri = "file:///x/$id", artworkUri = "",
            durationMs = durationMs, mediaType = MediaType.AUDIO
        )

    @Test
    fun `default sort keeps insertion order untouched`() {
        val items = listOf(item("1", "ب"), item("2", "أ"), item("3", "ت"))
        assertSame(items, sortLibraryItems(items, LibrarySort.DEFAULT))
    }

    @Test
    fun `title sort orders arabic titles`() {
        val items = listOf(
            item("1", "موسيقى"), item("2", "أغنية"), item("3", "باب")
        )
        val sorted = sortLibraryItems(items, LibrarySort.TITLE)
        assertEquals(listOf("أغنية", "باب", "موسيقى"), sorted.map { it.title })
    }

    @Test
    fun `title sort uses locale collation not code points`() {
        // نقاط الشفرة: «B» (66) قبل «a» (97) فيضع «Banana»
        // أولاً؛ أما الترتيب بلكنة فيقارن الحروف دون حساسية
        // لحالة الأحرف فيقدّم «apple».
        val items = listOf(item("1", "Banana"), item("2", "apple"))
        val sorted = sortLibraryItems(items, LibrarySort.TITLE)
        assertEquals(listOf("apple", "Banana"), sorted.map { it.title })
    }

    @Test
    fun `title sort keeps alef variants in code-point order`() {
        // موثَّق بالتنفيذ (scratch): `Collator` العربي يعامل
        // الألفات حرفاً واحداً على المستوى الأول، لكن الترتيب
        // بينها يبقى ترتيب نقاط الشفرة — «إيمان» قبل «احمد».
        val items = listOf(item("1", "احمد"), item("2", "إيمان"))
        val sorted = sortLibraryItems(items, LibrarySort.TITLE)
        assertEquals(listOf("إيمان", "احمد"), sorted.map { it.title })
    }

    @Test
    fun `title sort is stable for equal titles`() {
        val items = listOf(item("1", "نفس"), item("2", "نفس"), item("3", "أول"))
        val sorted = sortLibraryItems(items, LibrarySort.TITLE)
        assertEquals(listOf("3", "1", "2"), sorted.map { it.id })
    }

    @Test
    fun `duration sort puts longest first`() {
        val items = listOf(
            item("1", "a", 1000L), item("2", "b", 5000L), item("3", "c", 3000L)
        )
        val sorted = sortLibraryItems(items, LibrarySort.DURATION)
        assertEquals(listOf("2", "3", "1"), sorted.map { it.id })
    }

    @Test
    fun `duration sort keeps insertion order among ties`() {
        val items = listOf(
            item("1", "a", 0L), item("2", "b", 2000L), item("3", "c", 0L)
        )
        val sorted = sortLibraryItems(items, LibrarySort.DURATION)
        assertEquals(listOf("2", "1", "3"), sorted.map { it.id })
    }

    @Test
    fun `duration sort puts unknown duration last`() {
        val items = listOf(item("1", "a", 0L), item("2", "b", 100L))
        val sorted = sortLibraryItems(items, LibrarySort.DURATION)
        assertEquals(listOf("2", "1"), sorted.map { it.id })
    }

    @Test
    fun `fromName falls back to default for unknown or null`() {
        assertEquals(LibrarySort.TITLE, LibrarySort.fromName("TITLE"))
        assertEquals(LibrarySort.DURATION, LibrarySort.fromName("DURATION"))
        assertEquals(LibrarySort.DEFAULT, LibrarySort.fromName("DEFAULT"))
        assertEquals(LibrarySort.DEFAULT, LibrarySort.fromName("BOGUS"))
        assertEquals(LibrarySort.DEFAULT, LibrarySort.fromName(null))
        assertEquals(LibrarySort.DEFAULT, LibrarySort.fromName(""))
    }

    @Test
    fun `sort labels are the arabic option names`() {
        assertEquals("الافتراضي", librarySortLabel(LibrarySort.DEFAULT))
        assertEquals("العنوان", librarySortLabel(LibrarySort.TITLE))
        assertEquals("المدة", librarySortLabel(LibrarySort.DURATION))
    }

    @Test
    fun `sorting never mutates the input list`() {
        val items = listOf(item("1", "ب"), item("2", "أ"))
        sortLibraryItems(items, LibrarySort.TITLE)
        assertTrue(items.map { it.title } == listOf("ب", "أ"))
    }
}

package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

/**
 * اختبارات الصورة المضمّنة عند الاستيراد (v1.0.16، عيب
 * الأيقونة/الصورة — P2 الشريحة 2). الدرز النقي هنا هو قاعدة
 * «لا شيء إطلاقاً» في `MediaMetadataExtractor.kt` + مساواة
 * `ImportMetadata` القائمة على المحتوى لمصفوفة البايتات —
 * فالمساواة المرجعية الافتراضية لـ ByteArray في data class
 * تكسر مساواة القيم. القراءة الفعلية من MediaMetadataRetriever
 * تحتاج جهازاً (بند فحص §6)، لا اختبار JVM.
 */
class EmbeddedPictureMetadataTest {

    @Test
    fun `import metadata with only an embedded picture is not null`() {
        val metadata = ImportMetadata(
            title = null,
            artist = null,
            album = null,
            durationMs = null,
            embeddedPicture = byteArrayOf(1, 2, 3)
        )
        assertNotNull(importMetadataOrNull(metadata))
    }

    @Test
    fun `import metadata with nothing at all is null`() {
        val metadata = ImportMetadata(
            title = null,
            artist = null,
            album = null,
            durationMs = null,
            embeddedPicture = null
        )
        assertNull(importMetadataOrNull(metadata))
    }

    @Test
    fun `import metadata with only a title is not null`() {
        val metadata = ImportMetadata(
            title = "أغنية",
            artist = null,
            album = null,
            durationMs = null,
            embeddedPicture = null
        )
        assertNotNull(importMetadataOrNull(metadata))
    }

    @Test
    fun `import metadata with everything present is not null`() {
        val metadata = ImportMetadata(
            title = "أغنية",
            artist = "فنّان",
            album = "ألبوم",
            durationMs = 180_000L,
            embeddedPicture = byteArrayOf(9, 8, 7)
        )
        assertNotNull(importMetadataOrNull(metadata))
    }

    @Test
    fun `import metadata equality is content based for the picture bytes`() {
        val first = ImportMetadata(
            title = "أغنية",
            artist = null,
            album = null,
            durationMs = null,
            embeddedPicture = byteArrayOf(1, 2, 3)
        )
        val second = ImportMetadata(
            title = "أغنية",
            artist = null,
            album = null,
            durationMs = null,
            embeddedPicture = byteArrayOf(1, 2, 3)
        )
        assertEquals(first, second)
        assertEquals(first.hashCode(), second.hashCode())
    }

    @Test
    fun `import metadata with different picture bytes is not equal`() {
        val first = ImportMetadata(
            title = "أغنية",
            artist = null,
            album = null,
            durationMs = null,
            embeddedPicture = byteArrayOf(1, 2, 3)
        )
        val second = ImportMetadata(
            title = "أغنية",
            artist = null,
            album = null,
            durationMs = null,
            embeddedPicture = byteArrayOf(1, 2, 4)
        )
        assertNotEquals(first, second)
    }
}

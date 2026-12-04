package com.example.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * اختبارات توحيد الخلط في ترتيب الطابور نفسه (v1.0.12، البند 181).
 * اختبار JVM عادٍ: `shuffledQueue` درز نقي بلا Android ولا ExoPlayer.
 * ما يُختبَر هنا هو عقد الخلط؛ مزامنة ExoPlayer مع الطابور
 * (resyncPlayerToQueue) واستدعاء toggleShuffle نفسه يُتتبَّعان
 * يدوياً من الكود (لا مشغّل حقيقي في JVM).
 */
class ShuffleOrderTest {

    private fun item(id: String) = MediaItemData(
        id = id,
        title = "مقطع $id",
        artistOrDesc = "",
        mediaUri = "uri://$id",
        artworkUri = ""
    )

    private val queue = listOf("a", "b", "c", "d", "e").map { item(it) }

    @Test
    fun `shuffle keeps the played head including the current item in place`() {
        // الحالي b (الفهرس 1): الرأس a,b يبقى كما هو.
        val shuffled = shuffledQueue(queue, currentIndex = 1, random = Random(42))
        assertEquals(listOf("a", "b"), shuffled.subList(0, 2).map { it.id })
        assertEquals("b", shuffled[1].id)
    }

    @Test
    fun `shuffle is a permutation of the same items`() {
        val shuffled = shuffledQueue(queue, currentIndex = 1, random = Random(7))
        assertEquals(5, shuffled.size)
        assertEquals(queue.map { it.id }.toSet(), shuffled.map { it.id }.toSet())
    }

    @Test
    fun `shuffle with the current item last leaves the queue unchanged`() {
        // لا ذيل بعد الحالي ليُخلط.
        assertEquals(queue, shuffledQueue(queue, currentIndex = 4, random = Random(1)))
    }

    @Test
    fun `shuffle of a single item queue leaves it unchanged`() {
        val single = listOf(item("only"))
        assertEquals(single, shuffledQueue(single, currentIndex = 0, random = Random(1)))
    }

    @Test
    fun `shuffle of an empty queue returns it unchanged`() {
        assertTrue(shuffledQueue(emptyList(), currentIndex = -1).isEmpty())
        assertTrue(shuffledQueue(emptyList(), currentIndex = 0).isEmpty())
    }

    @Test
    fun `shuffle with an out of range index returns the queue unchanged`() {
        assertEquals(queue, shuffledQueue(queue, currentIndex = -1, random = Random(1)))
        assertEquals(queue, shuffledQueue(queue, currentIndex = 9, random = Random(1)))
    }

    @Test
    fun `same seed reproduces the same shuffle and the shuffle actually permutes`() {
        // الخلط ببذرة ثابتة حتمي: نفس البذرة → نفس النتيجة،
        // فيُعاد إنتاج أي ترتيب يُبلَّغ عنه. وكون بذرة أخرى
        // تعطي ذيلاً مختلفاً يثبت أن الخلط ليس دالة الهوية —
        // البذور ثابتة (لا بذرة زمنية)، فالنتيجة حتمية قابلة
        // لإعادة الإنتاج، لا اختباراً إحصائياً. (إصلاح جولة
        // المراجعة N4: الصياغة القديمة بدت احتمالية الشكل.)
        val first = shuffledQueue(queue, currentIndex = 0, random = Random(123))
        val second = shuffledQueue(queue, currentIndex = 0, random = Random(123))
        assertEquals(first, second)
        val others = (1..10).map { seed ->
            shuffledQueue(queue, currentIndex = 0, random = Random(seed))
        }
        assertTrue(others.any { it != first })
    }
}

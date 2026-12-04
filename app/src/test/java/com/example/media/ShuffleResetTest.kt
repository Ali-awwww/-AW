package com.example.media

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * اختبارات تصفير الخلط عند بدء طابور جديد (v1.0.13، D2).
 * اختبار JVM عادٍ: `shouldResetShuffleOnNewQueue` درز نقي بلا
 * Android ولا ExoPlayer — وهو الشرط نفسه الذي يستخدمه
 * `PlaybackManager.play()` قبل تصفير `_isShuffle`.
 * الاختبار المميِّز: طابور جديد (معرّفات مختلفة) يعيد true —
 * كود ما قبل الإصلاح (بلا أي تصفير) كان يبقي علامة الخلط
 * مرفوعة فيعرض ورقة الطابور ترتيباً مخلوطاً كاذباً.
 */
class ShuffleResetTest {

    @Test
    fun `new queue with different items resets shuffle`() {
        assertTrue(
            shouldResetShuffleOnNewQueue(
                newQueueIds = listOf("c", "d"),
                oldQueueIds = listOf("a", "b")
            )
        )
    }

    @Test
    fun `same queue in the same order does not reset shuffle`() {
        assertFalse(
            shouldResetShuffleOnNewQueue(
                newQueueIds = listOf("a", "b", "c"),
                oldQueueIds = listOf("a", "b", "c")
            )
        )
    }

    @Test
    fun `same items in a different order reset shuffle`() {
        assertTrue(
            shouldResetShuffleOnNewQueue(
                newQueueIds = listOf("b", "a"),
                oldQueueIds = listOf("a", "b")
            )
        )
    }

    @Test
    fun `first queue after an empty one resets shuffle`() {
        assertTrue(
            shouldResetShuffleOnNewQueue(
                newQueueIds = listOf("a"),
                oldQueueIds = emptyList()
            )
        )
    }

    @Test
    fun `empty new queue after a non empty one resets shuffle`() {
        assertTrue(
            shouldResetShuffleOnNewQueue(
                newQueueIds = emptyList(),
                oldQueueIds = listOf("a", "b")
            )
        )
    }

    @Test
    fun `empty queue after an empty one does not reset shuffle`() {
        assertFalse(
            shouldResetShuffleOnNewQueue(
                newQueueIds = emptyList(),
                oldQueueIds = emptyList()
            )
        )
    }

    @Test
    fun `single item queue replayed does not reset shuffle`() {
        assertFalse(
            shouldResetShuffleOnNewQueue(
                newQueueIds = listOf("only"),
                oldQueueIds = listOf("only")
            )
        )
    }
}

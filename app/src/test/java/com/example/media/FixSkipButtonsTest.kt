package com.example.media

import androidx.media3.common.Player
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * إصلاح أزرار التقليب 2026-12-15 (أمر علي
 * «ازرار تقليب»): إشعار الوسائط على هاتفه عرض
 * بحث ±10 وإيقافاً فقط بلا تالٍ/سابق، لأن
 * ExoPlayer لا يعلن أمري القفز إلا بوجود مقطع
 * تالٍ/سابق فعلي فيختفي الزرّان عند أول
 * الطابور وآخره وطابور المقطع الواحد.
 * SessionPlayer صار يعلن الأوامر الأربعة دائماً
 * فيبني مزوّد الإشعار الزرّين، ونقرتهما تمرّ
 * بمدير الطابور فيلتفّ عند الطرفين كأزرار
 * التطبيق. أزرار البحث ±10 المخصصة باقية في
 * التخطيط كما هي (خمسة إجراءات في الموسّع).
 */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35])
class FixSkipButtonsTest {

    /**
     * مشغّل وكيل بأوامر متاحة فارغة — محاكاة
     * ExoPlayer عند طرف الطابور/مقطع واحد حيث
     * لا يعلن أي أمر قفز.
     */
    private fun playerWithoutSkipCommands(): Player =
        Proxy.newProxyInstance(
            Player::class.java.classLoader,
            arrayOf(Player::class.java)
        ) { _, method, _ ->
            when (method.name) {
                "getAvailableCommands" ->
                    Player.Commands.Builder()
                        .add(Player.COMMAND_PLAY_PAUSE)
                        .build()
                else -> when (method.returnType) {
                    java.lang.Boolean.TYPE -> false
                    Integer.TYPE -> 0
                    java.lang.Long.TYPE -> 0L
                    java.lang.Float.TYPE -> 0f
                    else -> null
                }
            }
        } as Player

    @Test
    fun `skip commands advertised even when player hides them`() {
        val commands =
            SessionPlayer(playerWithoutSkipCommands())
                .availableCommands
        // الأربعة التي يبني منها مزوّد الإشعار
        // زرّي التالي/السابق وتقرأها البلوتوث.
        assertTrue(
            commands.contains(
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM
            )
        )
        assertTrue(
            commands.contains(
                Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM
            )
        )
        assertTrue(
            commands.contains(
                Player.COMMAND_SEEK_TO_NEXT
            )
        )
        assertTrue(
            commands.contains(
                Player.COMMAND_SEEK_TO_PREVIOUS
            )
        )
        // تعديل الطابور الخارجي يبقى غير معلن.
        assertFalse(
            commands.contains(
                Player.COMMAND_SET_MEDIA_ITEM
            )
        )
        assertFalse(
            commands.contains(
                Player.COMMAND_CHANGE_MEDIA_ITEMS
            )
        )
    }

    @Test
    fun `skip wraps at both queue ends and single item`() {
        // آخر الطابور: التالي يلتفّ للأول.
        assertEquals(
            0, manualSkipTargetIndex(4, 5, forward = true)
        )
        // أول الطابور: السابق يلتفّ للآخر.
        assertEquals(
            4, manualSkipTargetIndex(0, 5, forward = false)
        )
        // الوسط: خطوة واحدة بالاتجاهين.
        assertEquals(
            3, manualSkipTargetIndex(2, 5, forward = true)
        )
        assertEquals(
            1, manualSkipTargetIndex(2, 5, forward = false)
        )
        // مقطع واحد: الزر يعيد الجاري من بدايته
        // بدل أن يكون ميتاً أو غائباً.
        assertEquals(
            0, manualSkipTargetIndex(0, 1, forward = true)
        )
        assertEquals(
            0, manualSkipTargetIndex(0, 1, forward = false)
        )
        // طابور فارغ/مؤشر غريب: لا هدف.
        assertNull(manualSkipTargetIndex(0, 0, true))
        assertNull(manualSkipTargetIndex(5, 5, true))
    }

    @Test
    fun `notification skip routes to manager not raw player`() {
        val directions = mutableListOf<Boolean>()
        val sessionPlayer = SessionPlayer(
            playerWithoutSkipCommands(),
            externalSkip = { forward ->
                directions.add(forward)
                // مدير الطابور يعالج كل قفز مع طابور
                // معروض (externalSkipUsesManager).
                externalSkipUsesManager(
                    RepeatState.OFF, queueSize = 5
                )
            }
        )
        // صيغتا الإشعار/البلوتوث كلتاهما.
        sessionPlayer.seekToNextMediaItem()
        sessionPlayer.seekToPreviousMediaItem()
        sessionPlayer.seekToNext()
        sessionPlayer.seekToPrevious()
        assertEquals(
            listOf(true, false, true, false), directions
        )
    }
}

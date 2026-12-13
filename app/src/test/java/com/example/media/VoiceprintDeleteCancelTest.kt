package com.example.media

import androidx.work.WorkInfo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * حذف بصمات الصوت أثناء مسح جارٍ: المسح لا يصمد إن مُسح
 * الجدول قبل توقف العمل، فحذفٌ صحيح يلغي العملين وينتظر
 * انتهاءهما فعلاً ثم يمسح. هنا منطق «انتهى الكل» النقي
 * الذي يقوم عليه الانتظار.
 */
class VoiceprintDeleteCancelTest {

    @Test
    fun noWorkAtAllCountsAsFinished() {
        assertTrue(VoiceprintWorker.allWorkFinished(emptyList()))
    }

    @Test
    fun cancelledAndSucceededCountAsFinished() {
        assertTrue(
            VoiceprintWorker.allWorkFinished(
                listOf(WorkInfo.State.CANCELLED)
            )
        )
        assertTrue(
            VoiceprintWorker.allWorkFinished(
                listOf(
                    WorkInfo.State.SUCCEEDED,
                    WorkInfo.State.CANCELLED,
                    WorkInfo.State.FAILED
                )
            )
        )
    }

    @Test
    fun runningOrQueuedWorkIsNotFinished() {
        assertFalse(
            VoiceprintWorker.allWorkFinished(
                listOf(WorkInfo.State.RUNNING)
            )
        )
        assertFalse(
            VoiceprintWorker.allWorkFinished(
                listOf(
                    WorkInfo.State.CANCELLED,
                    WorkInfo.State.ENQUEUED
                )
            )
        )
        assertFalse(
            VoiceprintWorker.allWorkFinished(
                listOf(WorkInfo.State.BLOCKED)
            )
        )
    }
}

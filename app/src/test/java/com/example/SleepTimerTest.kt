package com.example

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.media.MediaPlayerViewModel
import com.example.media.SleepTimerMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SleepTimerTest {

    private lateinit var app: Application
    private lateinit var viewModel: MediaPlayerViewModel

    @Before
    fun setup() {
        app = ApplicationProvider.getApplicationContext()
        viewModel = MediaPlayerViewModel(app)
        // المؤقّت وحيد (singleton) في SleepTimerManager، فيعيش عبر نسخ
        // الـ ViewModel؛ ألغِ أي مؤقّت متبقٍّ من اختبار سابق قبل كل اختبار.
        viewModel.cancelSleepTimer()
    }

    @Test
    fun `test initial sleep timer is off`() {
        assertEquals(SleepTimerMode.OFF, viewModel.sleepTimerMode.value)
        assertEquals(0, viewModel.sleepTimerSeconds.value)
    }

    @Test
    fun `test setting duration sleep timer sets mode and seconds`() {
        viewModel.setSleepTimerDuration(15, fadeOut = true)
        assertEquals(SleepTimerMode.DURATION, viewModel.sleepTimerMode.value)
        assertEquals(15 * 60, viewModel.sleepTimerSeconds.value)
        assertTrue(viewModel.isFadeOutEnabled.value)
    }

    @Test
    fun `test end of track timer refuses without current track`() {
        // الجولة 14: بلا مقطع جارٍ لا يُسلَّح المؤقّت
        // لمقطع لاحق يفاجئ المستخدم (كان يُسلَّح دائماً).
        assertEquals(false, viewModel.setSleepTimerEndOfTrack())
        assertEquals(SleepTimerMode.OFF, viewModel.sleepTimerMode.value)
        assertEquals(0, viewModel.sleepTimerSeconds.value)
    }

    @Test
    fun `test add five minutes to active timer`() {
        viewModel.setSleepTimerDuration(10, fadeOut = false)
        val initialSeconds = viewModel.sleepTimerSeconds.value
        viewModel.addFiveMinutes()
        assertEquals(initialSeconds + 300, viewModel.sleepTimerSeconds.value)
    }

    @Test
    fun `test cancel sleep timer resets state`() {
        viewModel.setSleepTimerDuration(30)
        viewModel.cancelSleepTimer()
        assertEquals(SleepTimerMode.OFF, viewModel.sleepTimerMode.value)
        assertEquals(0, viewModel.sleepTimerSeconds.value)
    }

    @Test
    fun `test timer state survives viewmodel recreation`() {
        // البند 80: إعادة فتح التطبيق تنشئ ViewModel جديداً، لكن المؤقّت
        // يعيش في خدمة التشغيل، فيجب أن يرى الجديد الوقت المتبقي نفسه.
        viewModel.setSleepTimerDuration(15, fadeOut = false)
        val reopenedViewModel = MediaPlayerViewModel(app)
        assertEquals(SleepTimerMode.DURATION, reopenedViewModel.sleepTimerMode.value)
        assertEquals(15 * 60, reopenedViewModel.sleepTimerSeconds.value)
        reopenedViewModel.cancelSleepTimer()
    }

    @Test
    fun `test cancel from a reopened viewmodel stops the timer`() {
        viewModel.setSleepTimerDuration(10, fadeOut = false)
        val reopenedViewModel = MediaPlayerViewModel(app)
        reopenedViewModel.cancelSleepTimer()
        assertEquals(SleepTimerMode.OFF, viewModel.sleepTimerMode.value)
        assertEquals(0, viewModel.sleepTimerSeconds.value)
    }
}

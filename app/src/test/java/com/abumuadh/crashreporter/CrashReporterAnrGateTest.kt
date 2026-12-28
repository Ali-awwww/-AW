package com.abumuadh.crashreporter

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * دفعة ANR (2026-12-28) — الدليل من crashes-list:
 * مجموعة ANR بـ37 مرة حتى 1.0.81 بصمتها
 * `java.base@17` وخيط ThreadPoolExecutor خامل،
 * ومجموعات مفردة بصماتها `$$robo$$`/`org.robolectric`
 * صريحة: كلها ضجيج بيئة اختبار JVM لا هاتف، لأن
 * AwApp.onCreate يركّب المراقب تحت Robolectric وخيط
 * الواجهة الموقوف لا يرد على النبض. هذه الاختبارات
 * تثبّت بوابة بيئة الاختبار ورفض البصمات غير المثبتة.
 */
class CrashReporterAnrGateTest {

    @Test
    fun `robolectric and jvm and instrumented are test environments`() {
        // Robolectric: بصمة الجهاز نفسها.
        assertTrue(
            CrashReporter.isTestEnvironment(
                "robolectric", "Dalvik", false, false, null
            )
        )
        // أصناف Robolectric محقونة ولو تغيّرت البصمة.
        assertTrue(
            CrashReporter.isTestEnvironment(
                "google/sdk", "Dalvik", true, false, null
            )
        )
        // JVM عادي: آلة افتراضية ليست Dalvik/ART.
        assertTrue(
            CrashReporter.isTestEnvironment(
                "unknown", "OpenJDK 64-Bit Server VM",
                false, false, null
            )
        )
        // اختبار مُجهَّز على جهاز حقيقي.
        assertTrue(
            CrashReporter.isTestEnvironment(
                "google/sdk", "Dalvik", false, true, null
            )
        )
        assertTrue(
            CrashReporter.isTestEnvironment(
                "google/sdk", "Dalvik", false, false, "true"
            )
        )
    }

    @Test
    fun `real phone is not a test environment`() {
        assertFalse(
            CrashReporter.isTestEnvironment(
                "samsung/a54/a54:14/UP1A", "Dalvik",
                false, false, null
            )
        )
    }

    @Test
    fun `the 37-count idle worker stack is not reportable`() {
        // بصمة المجموعة الكبرى حرفياً من crashes-list.
        val frames = arrayOf(
            "java.base@17.0.21.1/jdk.internal.misc.Unsafe.park(Native Method)",
            "java.base@17.0.21.1/java.util.concurrent.locks.LockSupport.park(LockSupport.java:341)",
            "java.base@17.0.21.1/java.util.concurrent.LinkedBlockingQueue.take(LinkedBlockingQueue.java:435)",
            "java.base@17.0.21.1/java.util.concurrent.ThreadPoolExecutor.getTask(ThreadPoolExecutor.java:1062)",
            "java.base@17.0.21.1/java.lang.Thread.run(Thread.java:840)"
        )
        assertFalse(CrashReporter.isReportableAnrStack(frames))
    }

    @Test
    fun `robolectric frames are not reportable`() {
        val frames = arrayOf(
            "android.content.res.Resources.\$\$robo\$\$android_content_res_Resources\$getColor(Resources.java:1090)",
            "org.robolectric.shadows.ShadowPackageManager.installPackage(ShadowPackageManager.java:959)"
        )
        assertFalse(CrashReporter.isReportableAnrStack(frames))
    }

    @Test
    fun `idle main thread is not a freeze`() {
        val frames = arrayOf(
            "android.os.MessageQueue.nativePollOnce(Native Method)",
            "android.os.MessageQueue.next(MessageQueue.java:335)",
            "android.os.Looper.loopOnce(Looper.java:204)",
            "android.os.Looper.loop(Looper.java:294)",
            "android.app.ActivityThread.main(ActivityThread.java:8171)"
        )
        assertFalse(CrashReporter.isReportableAnrStack(frames))
    }

    @Test
    fun `blocked main thread with app work is reportable`() {
        val frames = arrayOf(
            "com.example.media.MediaPlayerViewModel.loadPersistedLibrary(MediaPlayerViewModel.kt:2282)",
            "com.example.MainActivity.onCreate(MainActivity.kt:120)",
            "android.app.Activity.performCreate(Activity.java:8315)",
            "android.os.Handler.dispatchMessage(Handler.java:106)",
            "android.os.Looper.loopOnce(Looper.java:204)",
            "android.os.Looper.loop(Looper.java:294)"
        )
        assertTrue(CrashReporter.isReportableAnrStack(frames))
        assertFalse(
            CrashReporter.isReportableAnrStack(emptyArray<String>())
        )
    }

    @Test
    fun `exit evidence carries memory size for lmk judgement`() {
        val evidence = CrashReporter.formatExitEvidence(
            null, 182_340L, 210_500L, 0, 3
        )
        assertTrue(evidence.contains("pssKb=182340"))
        assertTrue(evidence.contains("rssKb=210500"))
        assertTrue(evidence.contains("exitReason=3"))
        val withDesc = CrashReporter.formatExitEvidence(
            "low memory", 1L, 2L, 9, 3
        )
        assertTrue(withDesc.startsWith("low memory"))
    }
}

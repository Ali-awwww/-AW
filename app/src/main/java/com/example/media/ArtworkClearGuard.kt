package com.example.media

import java.util.concurrent.atomic.AtomicBoolean

/**
 * v1.0.20 (F3-clear) — حارس إعادة دخول «مسح ذاكرة
 * الغلاف»: أول `tryAcquire()` يعيد true، وكل استدعاء
 * لاحق أثناء التشغيل false، فيمنع نقرتين متتاليتين من
 * تشغيل المسح مرتين (المسح يحذف ملفات ويعيد كتابة
 * الروابط — تشغيلان متزامنان يتنافسان على `artwork/`
 * وعلى خريطة التحديثات نفسها).
 *
 * على خلاف `OneShotGuard` (مرة واحدة نهائياً — دورة
 * حياة الحوار)، هذا الحارس يُطلَق صراحةً عند انتهاء
 * المسح (`release()` في `finally`) فيُتاح المسح مجدداً
 * — دورة حياته دورة المهمة نفسها، لا دورة الحوار.
 * `compareAndSet` يجعل الفوز واحداً حتماً من أي خيط.
 */
class ArtworkClearGuard {
    private val running = AtomicBoolean(false)

    fun tryAcquire(): Boolean = running.compareAndSet(false, true)

    fun release() {
        running.set(false)
    }

    val isRunning: Boolean get() = running.get()
}

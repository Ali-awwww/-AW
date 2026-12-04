package com.example.media

/**
 * v1.0.16 (البند 243) — مزلاج المرة الواحدة: أول `tryAcquire()`
 * يعيد true، وكل استدعاء لاحق false. درز نقي بلا Android
 * فيُختبر JVM — وهو الآلية نفسها التي يستعملها
 * `ConfirmActionDialog` لمنع النقرة المزدوجة على زر التأكيد
 * (إنشاء قائمتين بالاسم نفسه مثلاً).
 *
 * ملاحظة: المزلاج لا يُعاد ضبطه أبداً — الحوار نفسه يُعاد
 * إنشاؤه (remember جديد) عند كل فتح، فكل فتح له مزلاجه.
 */
class OneShotGuard {
    private var acquired = false

    fun tryAcquire(): Boolean {
        if (acquired) return false
        acquired = true
        return true
    }

    val isAcquired: Boolean get() = acquired
}

package com.example.media

import java.util.concurrent.atomic.AtomicBoolean

/**
 * v1.0.16 (البند 243) — مزلاج المرة الواحدة: أول `tryAcquire()`
 * يعيد true، وكل استدعاء لاحق false. درز نقي بلا Android
 * فيُختبر JVM — وهو الآلية نفسها التي يستعملها
 * `ConfirmActionDialog` لمنع النقرة المزدوجة على زر التأكيد
 * (إنشاء قائمتين بالاسم نفسه مثلاً).
 *
 * v1.0.17 (NB-1/O1): المزلاج كان `var` عادياً بفحص-ثم-فعل —
 * `@Volatile` وحدها لا تكفي (خيطان يقرآن false قبل أن يكتب
 * أحدهما true)، فالمزلاج الآن `AtomicBoolean` بـ
 * `compareAndSet` — فوز واحد حتماً من أي خيط، بلا تكلفة.
 *
 * ملاحظة: المزلاج لا يُعاد ضبطه أبداً — الحوار نفسه يُعاد
 * إنشاؤه (remember جديد) عند كل فتح، فكل فتح له مزلاجه.
 * الاستثناء الوحيد `reset()` أدناه: فشل `onConfirm` نفسه.
 */
class OneShotGuard {
    private val acquired = AtomicBoolean(false)

    fun tryAcquire(): Boolean = acquired.compareAndSet(false, true)

    val isAcquired: Boolean get() = acquired.get()

    /**
     * v1.0.17 (518/A5) — يعيد المزلاج إلى غير مكتسَب،
     * للفشل فقط: `onConfirm` رمى استثناءً والحوار بقي
     * مفتوحاً، فيُتاح للمستخدم إعادة المحاولة. لا يُستدعى
     * في أي مسار نجاح — النجاح يستهلك المزلاج نهائياً
     * لتلك الفتحة.
     */
    fun reset() {
        acquired.set(false)
    }
}

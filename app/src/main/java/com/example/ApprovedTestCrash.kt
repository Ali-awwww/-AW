package com.example

/**
 * 1.0.74 (طلب علي): كراش تجريبي معتمد لاختبار وصول تقرير
 * الكراش إلى لوحة مطور المعرض. الزر في الإعدادات ← «التطبيق»
 * يرمي هذا الاستثناء غير ملتقط عمداً، فيلتقطه CrashReporter
 * ويحفظ التقرير على القرص قبل موت العملية، ويُرسل عند فتح
 * التطبيق التالي (flush المعلّق في أول Application.onCreate).
 * درز نقي بلا أندرويد ليُختبر بوحدة دون جهاز.
 */
const val APPROVED_TEST_CRASH_MESSAGE: String = "كراش تجريبي معتمد 1.0.74"

/** الاستثناء الحقيقي الذي يرميه الزر — رسالته تظهر في التقرير كما هي. */
fun approvedTestCrash(): RuntimeException =
    RuntimeException(APPROVED_TEST_CRASH_MESSAGE)

/** يرمي الكراش التجريبي المعتمد. لا يُستدعى إلا بضغطة صريحة من الزر. */
fun throwApprovedTestCrash(): Nothing = throw approvedTestCrash()

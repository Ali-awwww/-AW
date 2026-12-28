package com.example.ui.components

import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

/**
 * تأقلم خانة الكتابة مع ارتفاع الكيبورد الفعلي (طلب علي
 * 2026-12-27: «هناك مساحة بينه وبين خانة الكتابة، اجعلها
 * تتأقلم مع ارتفاع الكيبورد»).
 *
 * السبب الجذري للفجوة في اللقطة: ارتفاع الكيبورد كان يُحسب
 * مرتين وزيادة. شاشة المنظّم طبّقت `imePadding()` داخل محتوى
 * Scaffold الذي يحجز أصلاً ارتفاع الشريط السفلي (المشغّل
 * المصغّر + التنقّل) الواقع خلف الكيبورد، ولم يكن
 * `windowSoftInputMode` مضبوطاً في المانيفست فاختار النظام
 * على هاتف علي تغيير حجم النافذة/إزاحتها بمقدار الكيبورد
 * أيضاً — فصعدت خانة الكتابة بمقدار ارتفاع الكيبورد مرتين
 * تقريباً وبقيت فجوة فارغة تساوي ارتفاعه بينها وبينه،
 * وخرج رأس الشاشة من الأعلى.
 *
 * الإصلاح حساب واحد في مكان واحد (جذر Scaffold في
 * MainActivity): الحجز السفلي للمحتوى هو الأكبر بين ارتفاع
 * الشريط السفلي وارتفاع الكيبورد الفعلي بعد طرح ما طبّقه
 * النظام أصلاً (انكماش النافذة أو إزاحتها). بهذا:
 * - كيبورد مغلق: الحجز = الشريط السفلي كما كان تماماً.
 * - كيبورد مفتوح بلا تغيير حجم (edge-to-edge): الحجز =
 *   ارتفاع الكيبورد، فتجلس خانة الكتابة فوقه مباشرة بلا
 *   فجوة، ويتبع أي تغيّر ارتفاع (إيموجي/صوتي/كيبورد آخر)
 *   لأن IME insets تتحدث معه إطاراً بإطار.
 * - كيبورد مفتوح والنظام غيّر حجم النافذة أو أزاحها
 *   (بعض الأجهزة): يُطرح ما طبّقه النظام فلا يُحسب مرتين.
 * - الانتقال سلس بلا قفزة: ما دام ارتفاع الكيبورد أقل من
 *   الشريط السفلي يبقى الحجز ثابتاً، ثم يصعد مع الكيبورد.
 */
internal fun adaptiveBottomReservePx(
    imeBottomPx: Int,
    bottomBarHeightPx: Int,
    windowShrinkPx: Int,
    windowPanPx: Int
): Int {
    val systemAppliedPx = (windowShrinkPx.coerceAtLeast(0) +
        windowPanPx.coerceAtLeast(0))
        .coerceAtMost(imeBottomPx.coerceAtLeast(0))
    val imeReservePx = imeBottomPx.coerceAtLeast(0) - systemAppliedPx
    return maxOf(bottomBarHeightPx.coerceAtLeast(0), imeReservePx)
}

/**
 * يرصد ما يفعله النظام بالنافذة عند فتح الكيبورد: انكماش
 * ارتفاع الجذر عن أكبر ارتفاع شوهد في هذا الاتجاه/الحجم،
 * أو صعود موضعه على الشاشة عن أعلى موضع شوهد (إزاحة pan).
 * القيم Snapshot state تُقرأ في مرحلة التخطيط فقط فلا
 * تُعيد تركيب الشاشة مع كل إطار من حركة الكيبورد.
 */
internal class ImeWindowTracker {
    private var baselineHeightPx by mutableIntStateOf(0)
    private var baselineTopPx by mutableIntStateOf(Int.MIN_VALUE)
    private var rootHeightPx by mutableIntStateOf(0)
    private var rootTopPx by mutableIntStateOf(0)

    fun onRootPositioned(heightPx: Int, topOnScreenPx: Int) {
        if (heightPx > baselineHeightPx) baselineHeightPx = heightPx
        if (topOnScreenPx > baselineTopPx) baselineTopPx = topOnScreenPx
        rootHeightPx = heightPx
        rootTopPx = topOnScreenPx
    }

    val windowShrinkPx: Int
        get() = if (baselineHeightPx == 0) 0
        else (baselineHeightPx - rootHeightPx).coerceAtLeast(0)

    val windowPanPx: Int
        get() = if (baselineTopPx == Int.MIN_VALUE) 0
        else (baselineTopPx - rootTopPx).coerceAtLeast(0)
}

/**
 * حشو سفلي متأقلم يُقرأ في مرحلة القياس (لا التركيب) فيتبع
 * حركة الكيبورد إطاراً بإطار: [imeBottomPx] ارتفاع الكيبورد
 * الفعلي لحظة القياس، و[bottomBarHeightPx] ارتفاع الشريط
 * السفلي المقاس، و[tracker] ما طبّقه النظام أصلاً.
 */
internal fun Modifier.adaptiveImeBottomPadding(
    imeBottomPx: Density.() -> Int,
    bottomBarHeightPx: Density.() -> Int,
    tracker: ImeWindowTracker,
    topPadding: Dp = Dp.Unspecified
): Modifier =
    layout { measurable, constraints ->
        val topPx = if (topPadding == Dp.Unspecified) 0
        else topPadding.roundToPx()
        val reservePx = adaptiveBottomReservePx(
            imeBottomPx = imeBottomPx(),
            bottomBarHeightPx = bottomBarHeightPx(),
            windowShrinkPx = tracker.windowShrinkPx,
            windowPanPx = tracker.windowPanPx
        )
        val verticalPx = (topPx + reservePx)
            .coerceAtMost(constraints.maxHeight)
        val placeable = measurable.measure(
            constraints.copy(
                minHeight = (constraints.minHeight - verticalPx)
                    .coerceAtLeast(0),
                maxHeight = (constraints.maxHeight - verticalPx)
                    .coerceAtLeast(0)
            )
        )
        layout(
            width = placeable.width,
            height = (placeable.height + verticalPx)
                .coerceAtMost(constraints.maxHeight)
        ) {
            placeable.placeRelative(0, topPx)
        }
    }

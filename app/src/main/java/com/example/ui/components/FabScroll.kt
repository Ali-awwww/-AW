package com.example.ui.components

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow

/**
 * الزر العائم الموسّع ينكمش إلى أيقونة عند التمرير
 * للأسفل ويعود موسّعاً عند التمرير للأعلى أو العودة
 * للقمة — نمط Material المعتاد، ويبقى قابلاً للضغط
 * في الحالتين فلا يختفي فعل الاستيراد أبداً.
 *
 * منطق الاتجاه نقي قابل للاختبار (مهمة 1283): موضع
 * افتراضي متراكم بالبكسل عبر العناصر — دلتا كل حدث
 * تُحسب من حجم العنصر الأول الظاهر الفعلي عند عبوره،
 * فعبور حد عنصر ببكسل واحد ذهاباً وإياباً لا يرفرف،
 * والعتبة تعمل عبر العناصر لا داخل العنصر وحده.
 * المرساة أقصى موضع في اتجاه الحالة الحالية: موسّعاً
 * تُتتبَّع القمة، ومنكمشاً يُتتبَّع القاع، ولا تبديل
 * إلا بتجاوز العتبة فعلياً عنها.
 */
class FabScrollState(
    private val thresholdPx: Int = 48
) {
    var expanded: Boolean = true
        private set

    private var lastIndex: Int = 0
    private var lastOffset: Int = 0
    private var lastItemSizePx: Int = 0
    private var positionPx: Long = 0L
    private var anchorPx: Long = 0L

    // أحجام عناصر معروفة وأقصى إزاحة شوهدت لكل عنصر:
    // تقدير حجم عنصر لم يُمرَّر حجمه (إطار أول بلا
    // تخطيط) من أقصى إزاحة له +1 على الأقل.
    private val knownItemSizes = mutableMapOf<Int, Int>()
    private val maxOffsetSeen = mutableMapOf<Int, Int>()

    private fun itemSizePx(index: Int, sizePx: Int): Int = when {
        sizePx > 0 -> sizePx
        knownItemSizes[index] != null -> knownItemSizes.getValue(index)
        maxOffsetSeen[index] != null ->
            maxOffsetSeen.getValue(index) + 1
        else -> thresholdPx + 1
    }

    /**
     * يعيد حالة التوسّع بعد موضع تمرير جديد.
     * [firstVisibleItemSizePx] حجم العنصر الأول الظاهر
     * من التخطيط؛ صفر يعني مجهولاً فيُقدَّر.
     */
    fun onScroll(
        firstVisibleIndex: Int,
        firstVisibleOffsetPx: Int,
        firstVisibleItemSizePx: Int = 0
    ): Boolean {
        if (firstVisibleItemSizePx > 0) {
            knownItemSizes[firstVisibleIndex] =
                firstVisibleItemSizePx
        }
        val seen = maxOffsetSeen[firstVisibleIndex] ?: 0
        if (firstVisibleOffsetPx > seen) {
            maxOffsetSeen[firstVisibleIndex] = firstVisibleOffsetPx
        }
        if (firstVisibleIndex == 0 && firstVisibleOffsetPx == 0) {
            expanded = true
            lastIndex = 0
            lastOffset = 0
            lastItemSizePx = firstVisibleItemSizePx
            positionPx = 0L
            anchorPx = 0L
            return expanded
        }
        val deltaPx: Long = when {
            firstVisibleIndex == lastIndex ->
                (firstVisibleOffsetPx - lastOffset).toLong()
            firstVisibleIndex > lastIndex -> {
                var delta = (itemSizePx(lastIndex, lastItemSizePx) -
                    lastOffset + firstVisibleOffsetPx).toLong()
                for (index in lastIndex + 1 until firstVisibleIndex) {
                    delta += itemSizePx(index, 0)
                }
                delta
            }
            else -> {
                var delta = (lastOffset + itemSizePx(
                    firstVisibleIndex, firstVisibleItemSizePx
                ) - firstVisibleOffsetPx).toLong()
                for (index in firstVisibleIndex + 1 until lastIndex) {
                    delta += itemSizePx(index, 0)
                }
                -delta
            }
        }
        positionPx += deltaPx
        lastIndex = firstVisibleIndex
        lastOffset = firstVisibleOffsetPx
        lastItemSizePx = firstVisibleItemSizePx
        if (expanded) {
            if (positionPx < anchorPx) anchorPx = positionPx
            if (positionPx - anchorPx > thresholdPx) {
                expanded = false
                anchorPx = positionPx
            }
        } else {
            if (positionPx > anchorPx) anchorPx = positionPx
            if (anchorPx - positionPx > thresholdPx) {
                expanded = true
                anchorPx = positionPx
            }
        }
        return expanded
    }
}

@Composable
fun rememberFabExpanded(listState: LazyListState): Boolean {
    val state = remember { FabScrollState() }
    var expanded by remember { mutableStateOf(true) }
    LaunchedEffect(listState) {
        snapshotFlow {
            val index = listState.firstVisibleItemIndex
            Triple(
                index,
                listState.firstVisibleItemScrollOffset,
                listState.layoutInfo.visibleItemsInfo
                    .firstOrNull { it.index == index }?.size ?: 0
            )
        }.collect { (index, offset, size) ->
            expanded = state.onScroll(index, offset, size)
        }
    }
    return expanded
}

@Composable
fun rememberFabExpanded(gridState: LazyGridState): Boolean {
    val state = remember { FabScrollState() }
    var expanded by remember { mutableStateOf(true) }
    LaunchedEffect(gridState) {
        snapshotFlow {
            val index = gridState.firstVisibleItemIndex
            Triple(
                index,
                gridState.firstVisibleItemScrollOffset,
                gridState.layoutInfo.visibleItemsInfo
                    .firstOrNull { it.index == index }?.size?.height
                    ?: 0
            )
        }.collect { (index, offset, size) ->
            expanded = state.onScroll(index, offset, size)
        }
    }
    return expanded
}

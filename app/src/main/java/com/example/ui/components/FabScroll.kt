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
 * الجولة المستمرة 3 — الزر العائم الموسّع («استيراد من
 * الهاتف» / «قائمة جديدة») كان يحجب صفاً كاملاً أثناء
 * التمرير (لقطات round3-before المبذورة: يغطي عنوان
 * المقطع وأزراره). الحشوة السفلية (148dp) تحمي آخر عنصر
 * فقط، لا ما يمرّ تحت الزر.
 *
 * الحل: ينكمش الزر إلى أيقونة فقط عند التمرير للأسفل
 * (المحتوى يصعد) ويعود موسّعاً عند التمرير للأعلى أو
 * العودة للقمة — نمط Material المعتاد، والزر يبقى قابلاً
 * للضغط في الحالتين فلا يختفي فعل الاستيراد أبداً.
 *
 * منطق الاتجاه نقي قابل للاختبار: مرساة (فهرس+إزاحة)
 * تُقارن بها الحركة؛ تجاوز العتبة للأسفل ينكمش ويعيد
 * ضبط المرساة، وللأعلى يوسّع ويعيد ضبطها — فلا يرفرف
 * الزر مع كل بكسل.
 */
class FabScrollState(
    private val thresholdPx: Int = 48
) {
    var expanded: Boolean = true
        private set

    private var anchorIndex: Int = 0
    private var anchorOffset: Int = 0

    /** يعيد حالة التوسّع بعد موضع تمرير جديد. */
    fun onScroll(firstVisibleIndex: Int, firstVisibleOffsetPx: Int): Boolean {
        if (firstVisibleIndex == 0 && firstVisibleOffsetPx == 0) {
            expanded = true
            anchorIndex = 0
            anchorOffset = 0
            return expanded
        }
        val movedDown = firstVisibleIndex > anchorIndex ||
            (firstVisibleIndex == anchorIndex &&
                firstVisibleOffsetPx - anchorOffset > thresholdPx)
        val movedUp = firstVisibleIndex < anchorIndex ||
            (firstVisibleIndex == anchorIndex &&
                anchorOffset - firstVisibleOffsetPx > thresholdPx)
        when {
            movedDown -> {
                expanded = false
                anchorIndex = firstVisibleIndex
                anchorOffset = firstVisibleOffsetPx
            }
            movedUp -> {
                expanded = true
                anchorIndex = firstVisibleIndex
                anchorOffset = firstVisibleOffsetPx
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
            listState.firstVisibleItemIndex to
                listState.firstVisibleItemScrollOffset
        }.collect { (index, offset) ->
            expanded = state.onScroll(index, offset)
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
            gridState.firstVisibleItemIndex to
                gridState.firstVisibleItemScrollOffset
        }.collect { (index, offset) ->
            expanded = state.onScroll(index, offset)
        }
    }
    return expanded
}

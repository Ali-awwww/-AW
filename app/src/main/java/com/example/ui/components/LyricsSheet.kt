package com.example.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.media.LocalLyrics
import com.example.media.LyricsSource
import com.example.media.PlaybackManager
import com.example.media.activeLyricIndex

/**
 * الجولة 22 (حزمة B): ورقة الكلمات المحلية من
 * المشغّل الصوتي. سطر جارٍ مظلَّل يزامن موضع
 * التشغيل، نقر سطر موقوت يقفز إليه، وتمرير يدوي
 * يوقف المتابعة التلقائية حتى يطلبها المستخدم
 * بزر «السطر الجاري» — لا قتال مع إصبعه.
 *
 * [lyrics] ‏null مع [isLoading] ‏false تعني «لا
 * كلمات محلية لهذا المقطع» وتُقال بصدق؛ الزر
 * نفسه مخفي أصلاً عند الغياب، فلا تظهر الرسالة
 * إلا إن تبدّل المقطع والورقة مفتوحة.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LyricsSheet(
    trackTitle: String,
    lyrics: LocalLyrics?,
    isLoading: Boolean,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true
    )
    val positionMs by PlaybackManager.currentPositionMs.collectAsState()
    val listState = rememberLazyListState()
    var followCurrent by remember(lyrics) { mutableStateOf(true) }
    var programmaticScroll by remember { mutableStateOf(false) }

    val activeIndex = lyrics?.let { activeLyricIndex(it, positionMs) } ?: -1

    // تمرير يدوي يوقف المتابعة؛ تمريرنا البرمجي لا.
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress && !programmaticScroll) {
            followCurrent = false
        }
    }
    LaunchedEffect(activeIndex, followCurrent, lyrics) {
        if (lyrics == null || !lyrics.isSynced || !followCurrent ||
            activeIndex < 0
        ) {
            return@LaunchedEffect
        }
        // سياق سطرين قبل الجاري كما في ورقة الطابور.
        val target = (activeIndex - 2).coerceAtLeast(0)
        if (target != listState.firstVisibleItemIndex) {
            programmaticScroll = true
            try {
                listState.animateScrollToItem(target)
            } finally {
                programmaticScroll = false
            }
        }
    }

    // مهمة 1247: تبدّل المقطع والورقة مفتوحة يبدأ من
    // الأعلى لا بموضع تمرير السابق — غير المتزامنة وما
    // قبل أول سطر موقوت لا يصحّحهما أثر المتابعة أعلاه.
    LaunchedEffect(lyrics) {
        if (lyrics != null &&
            (!lyrics.isSynced || activeIndex < 0)
        ) {
            programmaticScroll = true
            try {
                listState.scrollToItem(0)
            } finally {
                programmaticScroll = false
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.testTag("lyrics_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.85f)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
        ) {
            Text(
                text = "الكلمات",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (trackTitle.isNotBlank()) {
                Text(
                    text = trackTitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
            if (lyrics != null) {
                val sourceLabel = when (lyrics.source) {
                    LyricsSource.SIBLING_LRC ->
                        "من ملف .lrc بجانب الملف الصوتي"
                    LyricsSource.EMBEDDED ->
                        "مضمّنة في وسوم الملف"
                }
                val syncLabel = if (lyrics.isSynced) {
                    "متزامنة مع التشغيل — انقر سطراً للقفز إليه"
                } else {
                    "نص عادي بلا توقيت"
                }
                Text(
                    text = "$sourceLabel • $syncLabel",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("lyrics_source_label")
                )
            }
            Spacer(modifier = Modifier.height(12.dp))

            when {
                isLoading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment =
                                Alignment.CenterHorizontally,
                            verticalArrangement =
                                Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator()
                            Text(
                                text = "جارٍ البحث عن كلمات محلية…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant
                            )
                        }
                    }
                }
                lyrics == null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .testTag("lyrics_empty_message"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "لا كلمات محلية لهذا المقطع.\n" +
                                "ضع ملف .lrc بنفس اسم الملف " +
                                "الصوتي بجانبه، أو نصاً مضمّناً " +
                                "في وسومه — لا ننزّل كلمات " +
                                "من الإنترنت.",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme
                                .onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                else -> {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .testTag("lyrics_lines"),
                        verticalArrangement =
                            Arrangement.spacedBy(4.dp)
                    ) {
                        itemsIndexed(
                            lyrics.lines,
                            key = { index, _ -> index }
                        ) { index, line ->
                            val isActive = lyrics.isSynced &&
                                index == activeIndex
                            // الجولة 30 (حزمة E): سطر موقوت
                            // قابل للنقر ≥48dp حتى بخط 1.0
                            // (كان ~44dp).
                            val lineModifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("lyrics_line_$index")
                                .then(
                                    if (lyrics.isSynced && line.isTimed) {
                                        Modifier.clickable {
                                            PlaybackManager.seekTo(
                                                line.timeMs
                                            )
                                            followCurrent = true
                                        }
                                    } else {
                                        Modifier
                                    }
                                )
                                .padding(
                                    horizontal = 8.dp,
                                    vertical = 10.dp
                                )
                            Text(
                                text = line.text.ifEmpty { "···" },
                                style = if (isActive) {
                                    MaterialTheme.typography.titleLarge
                                } else {
                                    MaterialTheme.typography.titleMedium
                                },
                                fontWeight = if (isActive) {
                                    FontWeight.Bold
                                } else {
                                    FontWeight.Normal
                                },
                                color = when {
                                    isActive ->
                                        MaterialTheme.colorScheme.primary
                                    lyrics.isSynced ->
                                        MaterialTheme.colorScheme
                                            .onSurfaceVariant
                                    else ->
                                        MaterialTheme.colorScheme.onSurface
                                },
                                textAlign = TextAlign.Center,
                                modifier = lineModifier
                            )
                        }
                    }
                    if (lyrics.isSynced && !followCurrent) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.Center
                        ) {
                            FilledTonalButton(
                                onClick = { followCurrent = true },
                                modifier = Modifier.heightIn(min = 48.dp)
                                    .testTag("lyrics_follow_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MyLocation,
                                    contentDescription = null,
                                    modifier = Modifier
                                        .padding(end = 6.dp)
                                )
                                Text(text = "السطر الجاري")
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

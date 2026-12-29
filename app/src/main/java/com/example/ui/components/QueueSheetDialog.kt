package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.media.MediaPlayerViewModel
import com.example.media.MediaType
import com.example.media.PlaybackManager
import com.example.media.upcomingQueueCount

/**
 * الجولة 15 (تدقيق 23): موضع التمرير الابتدائي لورقة
 * الطابور — المقطع الجاري عند فتحها، مقصوصاً لحدود
 * الطابور (فارغ/مؤشر سالب/مؤشر تجاوز الحجم بعد حذف).
 * الجولة 19: يُفتح بسياق مقطعين قبل الجاري لا
 * ملتصقاً بأعلى الورقة، فيرى المستخدم ما سبقه
 * ويبقى الجاري ظاهراً كاملاً في الصف الثالث.
 */
fun queueInitialScrollIndex(queueSize: Int, currentIndex: Int): Int =
    if (queueSize <= 0) {
        0
    } else {
        (currentIndex.coerceIn(0, queueSize - 1) - 2)
            .coerceAtLeast(0)
    }

/**
 * البند 2156 — وصف حالة صف الطابور لقارئ الشاشة:
 * الموضع «X من Y» لكل صف، والجاري وحده يحمل
 * «الجاري الآن» وحالة تشغيله/توقفه. كان الجاري
 * لوناً وحداً فقط فلا يعرف مستخدم TalkBack أين هو.
 */
fun queueRowStateDescription(
    index: Int,
    queueSize: Int,
    isCurrent: Boolean,
    isPlaying: Boolean
): String = buildString {
    append("المقطع ${index + 1} من $queueSize")
    if (isCurrent) {
        append("، الجاري الآن، ")
        append(if (isPlaying) "يُشغَّل" else "متوقف")
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueSheetDialog(
    viewModel: MediaPlayerViewModel,
    onDismiss: () -> Unit
) {
    val queue by PlaybackManager.queue.collectAsState()
    val currentIndex by PlaybackManager.queueIndex.collectAsState()
    val isPlaying by PlaybackManager.isPlaying.collectAsState()
    // v1.0.12 (181): حالة الخلط تُجمَع هنا — الترتيب المعروض
    // هو ترتيب _queue نفسه، وهو ترتيب التشغيل الفعلي الوحيد
    // بعد توحيد الخلط فيه (لا خلط في ExoPlayer بعد اليوم).
    val isShuffle by PlaybackManager.isShuffle.collectAsState()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var showSaveDialog by remember { mutableStateOf(false) }
    // v1.0.14 (214): «مسح القادم» كان يمسح كل ما بعد المقطع
    // الجاري فوراً بلا تأكيد ولا تراجع؛ الحوار المشترك
    // ConfirmActionDialog (نمط البند 183) قبل المسح. العدد
    // من الدرز النقي upcomingQueueCount — فالزر نفسه يختفي
    // عندما لا يكون بعد الجاري شيء يُمسح (الجاري آخر الطابور).
    val upcomingCount = upcomingQueueCount(queue.size, currentIndex)
    var showClearUpcomingConfirm by remember { mutableStateOf(false) }

    if (showClearUpcomingConfirm) {
        ConfirmActionDialog(
            title = "مسح القادم؟",
            text = "ستُمسح المقاطع القادمة بعد المقطع الجاري من الطابور (عددها $upcomingCount)، ولا يمكن التراجع.",
            confirmLabel = "مسح",
            onConfirm = {
                PlaybackManager.clearUpcomingQueue()
                showClearUpcomingConfirm = false
            },
            onDismiss = { showClearUpcomingConfirm = false }
        )
    }

    if (showSaveDialog) {
        var playlistName by remember { mutableStateOf("") }
        // v1.0.16 (البند 243): هجرة إلى الحوار المشترك — حقل
        // الاسم في فتحة `content`، والتأكيد بحارس المرة الواحدة
        // فلا تنشئ النقرة المزدوجة قائمتين بالاسم نفسه. فحص
        // الاسم الفارغ يسبق الحارس (`isConfirmEnabled`) فلا
        // تستهلك نقرة باسم فارغ المزلاج.
        // v1.0.17 (O7): عنوان الحوار عاد `titleMedium` كما
        // كان قبل الهجرة (الحوار المشترك افتراضيه `titleLarge`).
        ConfirmActionDialog(
            title = "حفظ كقائمة",
            confirmLabel = "حفظ",
            onConfirm = {
                if (playlistName.isNotBlank()) {
                    viewModel.saveQueueAsPlaylist(playlistName)
                    showSaveDialog = false
                }
            },
            onDismiss = { showSaveDialog = false },
            confirmColor = MaterialTheme.colorScheme.primary,
            isConfirmEnabled = playlistName.isNotBlank(),
            titleStyle = MaterialTheme.typography.titleMedium,
            content = {
                OutlinedTextField(
                    value = playlistName,
                    onValueChange = { playlistName = it },
                    label = { Text("اسم القائمة") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                        focusedTextColor = MaterialTheme.colorScheme.onSurface,
                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = { BottomSheetDefaults.DragHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.76f)
                .padding(horizontal = 20.dp)
                .padding(bottom = 16.dp)
                .navigationBarsPadding()
                .testTag("queue_sheet_dialog")
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.PlaylistPlay,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "طابور التشغيل (${queue.size})" + if (isShuffle) " • مخلوط" else "",
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        // الجولة 23: موضع الجاري من العدد
                        // في الترويسة نفسها.
                        text = buildString {
                            if (queue.isNotEmpty() &&
                                currentIndex in queue.indices
                            ) {
                                append(
                                    "المقطع ${currentIndex + 1} " +
                                        "من ${queue.size} • "
                                )
                            }
                            append(
                                if (isShuffle) {
                                    "الترتيب المعروض هو " +
                                        "ترتيب التشغيل الفعلي"
                                } else {
                                    "إعادة الترتيب أو التشغيل الفوري"
                                }
                            )
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (queue.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = { showSaveDialog = true },
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("queue_save_playlist")
                    ) {
                        Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("حفظ كقائمة", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }

                    // v1.0.12 (181): زر الخلط هنا — المستخدم
                    // يرى حالة الخلط ويبدّلها من الورقة نفسها
                    // التي تعرض الترتيب، فلا خلط خفيّ يبدّل
                    // ما سيُشغَّل خلف ظهر القائمة.
                    FilledTonalButton(
                        onClick = { PlaybackManager.toggleShuffle() },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = if (isShuffle) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHighest
                            }
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("queue_shuffle")
                    ) {
                        Icon(Icons.Default.Shuffle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            if (isShuffle) "خلط: مفعّل" else "خلط: متوقف",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1
                        )
                    }

                    if (upcomingCount > 0) {
                        OutlinedButton(
                            onClick = { showClearUpcomingConfirm = true },
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.6f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.tertiary),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("queue_clear_upcoming")
                        ) {
                            Icon(Icons.Default.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("مسح القادم", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }

            if (queue.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "طابور التشغيل فارغ حالياً",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            } else {
                // الجولة 14: الفتح على المقطع الجاري لا
                // أول الطابور — في طابور مكتبة كاملة قد
                // يكون الجاري على بعد آلاف الصفوف.
                val initialIndex = remember {
                    queueInitialScrollIndex(queue.size, currentIndex)
                }
                val queueListState = rememberLazyListState(
                    initialFirstVisibleItemIndex = initialIndex
                )
                LaunchedEffect(Unit) {
                    if (queue.isNotEmpty()) {
                        queueListState.scrollToItem(initialIndex)
                    }
                }
                LazyColumn(
                    state = queueListState,
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(queue, key = { index, item -> "${item.id}_$index" }) { index, item ->
                        val isCurrent = index == currentIndex
                        Surface(
                            color = if (isCurrent) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = com.example.ui.theme.HighlightContainerAlpha)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainer
                            },
                            shape = MaterialTheme.shapes.medium,
                            border = if (isCurrent) {
                                BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f))
                            } else null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.medium)
                                .then(
                                    if (isCurrent) {
                                        Modifier.testTag("queue_current_item")
                                    } else {
                                        Modifier.testTag(
                                            "queue_item_$index"
                                        )
                                    }
                                )
                                // البند 2156: موضع الصف
                                // وحالة الجاري لقارئ الشاشة،
                                // لا لون وحدّ فقط.
                                .semantics {
                                    stateDescription =
                                        queueRowStateDescription(
                                            index,
                                            queue.size,
                                            isCurrent,
                                            isPlaying
                                        )
                                }
                                .clickable { PlaybackManager.playQueueItemAt(index) }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isCurrent && isPlaying) {
                                        WaveformVisualizer(isPlaying = true, color = MaterialTheme.colorScheme.primary)
                                    } else {
                                        // v1.0.15 (عيب الأيقونة/الصورة — P1):
                                        // الصورة المصغّرة المشتركة بدل
                                        // الأيقونة وحدها — فيظهر غلاف
                                        // الألبوم إن وُجد.
                                        MediaArtworkThumb(
                                            item = item,
                                            iconSize = 18.dp,
                                            iconTint = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                                            contentDescription = null,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.width(12.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title,
                                        color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        // الجولة 23: مدة كل
                                        // مقطع بجانب صاحبه —
                                        // تقدير القادم بلا فتحه.
                                        text = listOfNotNull(
                                            item.artistOrDesc
                                                .takeIf {
                                                    it.isNotBlank()
                                                },
                                            item.durationMs
                                                .takeIf { it > 0 }
                                                ?.let {
                                                    MediaTimeFormatter
                                                        .formatMs(it)
                                                }
                                        ).joinToString(" • "),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                // الجولة 23: «شغّله تالياً»
                                // بنقرة لعنصر قادم بعيد، بدل
                                // نقرات سهم لأعلى بعدد مواضعه.
                                if (index > currentIndex + 1) {
                                    IconButton(
                                        onClick = {
                                            PlaybackManager
                                                .moveQueueItemToNext(
                                                    index
                                                )
                                        },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag(
                                                "queue_play_next_$index"
                                            )
                                    ) {
                                        Icon(
                                            Icons.AutoMirrored
                                                .Filled.PlaylistPlay,
                                            contentDescription =
                                                "تشغيل «${item.title}» تالياً",
                                            tint = MaterialTheme
                                                .colorScheme.primary,
                                            modifier =
                                                Modifier.size(20.dp)
                                        )
                                    }
                                }
                                if (index > 0) {
                                    IconButton(
                                        onClick = { PlaybackManager.moveQueueItem(index, index - 1) },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("queue_move_up_$index")
                                    ) {
                                        Icon(Icons.Default.ArrowUpward, contentDescription = "نقل «${item.title}» لأعلى", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                                    }
                                }
                                if (index < queue.lastIndex) {
                                    IconButton(
                                        onClick = { PlaybackManager.moveQueueItem(index, index + 1) },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("queue_move_down_$index")
                                    ) {
                                        Icon(Icons.Default.ArrowDownward, contentDescription = "نقل «${item.title}» لأسفل", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                                    }
                                }
                                if (queue.size > 1 && !isCurrent) {
                                    IconButton(
                                        onClick = { PlaybackManager.removeFromQueue(index) },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("queue_remove_$index")
                                    ) {
                                        Icon(Icons.Default.DeleteOutline, contentDescription = "إزالة «${item.title}» من الطابور", tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

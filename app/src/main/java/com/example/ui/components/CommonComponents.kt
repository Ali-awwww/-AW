package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import com.example.ui.theme.glassBorder
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.media.LibrarySort
import com.example.media.MediaItemData
import com.example.media.MediaType
import com.example.media.OneShotGuard
import com.example.media.SleepTimerMode
import com.example.media.addablePlaylists
import com.example.media.isValidStreamUrl
import com.example.media.librarySortDirectionLabel
import com.example.media.librarySortLabel
import com.example.media.librarySortNaturalAscending
import com.example.ui.theme.HighlightContainerAlpha
import com.example.ui.theme.MonoTextStyle
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class HexagonShape : Shape {
    override fun createOutline(size: androidx.compose.ui.geometry.Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val path = Path().apply {
            val radius = minOf(size.width, size.height) / 2f
            val centerX = size.width / 2f
            val centerY = size.height / 2f
            for (i in 0..5) {
                val angle = (i * 60f) * (PI / 180f).toFloat()
                val x = centerX + radius * cos(angle)
                val y = centerY + radius * sin(angle)
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        }
        return Outline.Generic(path)
    }
}

class TriangleShape : Shape {
    override fun createOutline(size: androidx.compose.ui.geometry.Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val path = Path().apply {
            moveTo(size.width / 2f, 0f)
            lineTo(size.width, size.height)
            lineTo(0f, size.height)
            close()
        }
        return Outline.Generic(path)
    }
}

fun Modifier.isometricShadow(
    color: Color = Color.Transparent,
    offset: Offset = Offset.Zero
) = this

object MediaTimeFormatter {
    fun formatMs(ms: Long): String {
        if (ms <= 0L) return "0:00"
        val totalSec = ms / 1000
        val seconds = totalSec % 60
        val minutes = (totalSec / 60) % 60
        val hours = totalSec / 3600
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
    }
}

@Composable
fun WaveformVisualizer(
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    barCount: Int = 4,
    color: Color = MaterialTheme.colorScheme.primary
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(2.5.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        repeat(barCount) { index ->
            val animHeight = remember { Animatable(0.3f) }
            LaunchedEffect(isPlaying) {
                if (isPlaying) {
                    val target = (0.3f + (index % 3) * 0.35f).coerceIn(0.2f, 1f)
                    animHeight.animateTo(
                        targetValue = target,
                        animationSpec = infiniteRepeatable(
                            animation = tween(280 + index * 90, easing = LinearEasing),
                            repeatMode = RepeatMode.Reverse
                        )
                    )
                } else {
                    animHeight.snapTo(0.25f)
                }
            }
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height((16 * animHeight.value).dp)
                    .clip(CircleShape)
                    .background(color)
            )
        }
    }
}

@Composable
fun GeometricBackground(
    modifier: Modifier = Modifier,
    accentTint: Color? = null,
    content: @Composable () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val bgColor = scheme.background
    val dark = bgColor.luminance() < 0.5f
    val targetGlow = accentTint ?: scheme.primary
    val animatedGlow by animateColorAsState(
        targetValue = targetGlow,
        animationSpec = tween(durationMillis = 900),
        label = "bgAccentGlow"
    )
    Box(modifier = modifier.fillMaxWidth().background(bgColor)) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        if (dark) Color(0xFF111826) else Color(0xFFF7F9FC),
                        bgColor,
                        bgColor
                    ),
                    startY = 0f,
                    endY = size.height * 0.58f
                )
            )
            // Subtle reactive top-end glass ambience
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        animatedGlow.copy(
                            alpha = if (dark) 0.14f else 0.12f
                        ),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.85f, size.height * 0.04f),
                    radius = size.maxDimension * 0.62f
                ),
                center = Offset(size.width * 0.85f, size.height * 0.04f),
                radius = size.maxDimension * 0.62f
            )
            // Whisper-quiet secondary depth glow near bottom-start
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        animatedGlow.copy(
                            alpha = if (dark) 0.07f else 0.06f
                        ),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.12f, size.height * 0.88f),
                    radius = size.maxDimension * 0.48f
                ),
                center = Offset(size.width * 0.12f, size.height * 0.88f),
                radius = size.maxDimension * 0.48f
            )
        }
        content()
    }
}

/**
 * الجولة 31 (حزمة E): عدّاد ترويسة المكتبة أثناء ترشيح
 * (بحث/فئة) كان يعرض المُرشَّح وحده — «0 مقطع صوتي»
 * والمكتبة ممتلئة خلف بحث فارغ فيبدو أنها فُرّغت.
 * الآن «المُعروض من الكل» ما دام الترشيح يخفي شيئاً،
 * وبلا ترشيح (أو ترشيح لا يخفي) النص كما كان حرفياً.
 * درز نقي للاختبار.
 */
internal fun libraryHeaderCountText(
    shown: Int,
    total: Int,
    unit: String,
    filterActive: Boolean
): String =
    if (filterActive && shown != total) {
        "$shown من $total $unit"
    } else {
        "$shown $unit"
    }

/**
 * الجولة 30 (حزمة E): بطاقة فراغ مكتبة مشتركة بين
 * الاستماع والتشغيل والألبومات. الزر داخل البطاقة
 * نفسها (استيراد عند الفراغ الحقيقي، مسح البحث/الفئة
 * عند فراغ الترشيح) فلا نص يصف فعلاً بلا طريق، ولا
 * ادعاء «لا مقاطع بعد» والمكتبة ممتلئة خلف بحث.
 */
@Composable
fun LibraryEmptyCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    actionLabel: String?,
    onAction: (() -> Unit)?,
    actionTestTag: String,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.large,
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp)
            .glassBorder(MaterialTheme.shapes.large)
    ) {
        Column(
            modifier = Modifier.padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(
                        MaterialTheme.colorScheme
                            .surfaceContainerHigh
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(30.dp)
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = title,
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = subtitle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall
            )
            if (actionLabel != null && onAction != null) {
                Spacer(modifier = Modifier.height(16.dp))
                FilledTonalButton(
                    onClick = onAction,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag(actionTestTag)
                ) {
                    Text(actionLabel)
                }
            }
        }
    }
}

/**
 * حاوية قسم واحدة هادئة (علي 2026-12-26: «قم باضافة
 * حاويات» بعد حكمه أن البطاقات والقوائم مزدحمة):
 * تجمع عناصر القسم المترابط بصرياً في سطح واحد برأس
 * عنوان وعدد/إجراء، وداخلها صفوف مسطحة بفواصل رفيعة
 * — بلا بطاقة مستقلة لكل عنصر وبلا حاويات متداخلة
 * وبلا ظل لكل صف. التنفس بين الحاويات مسؤولية الشاشة.
 */
@Composable
fun SectionContainer(
    title: String?,
    modifier: Modifier = Modifier,
    countText: String? = null,
    headerAction: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow
            .copy(alpha = 0.72f),
        shape = RoundedCornerShape(20.dp),
        modifier = modifier
            .fillMaxWidth()
            .glassBorder(RoundedCornerShape(20.dp))
    ) {
        Column(modifier = Modifier.padding(vertical = 6.dp)) {
            if (title != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = title,
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    if (countText != null) {
                        Text(
                            text = countText,
                            color = MaterialTheme.colorScheme
                                .onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    headerAction?.invoke()
                }
            }
            content()
        }
    }
}

/** فاصل رفيع بين صفوف الحاوية، مزاح عن حافة المصغر. */
@Composable
fun SectionRowDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 72.dp)
            .height(1.dp)
            .background(
                MaterialTheme.colorScheme.outlineVariant
                    .copy(alpha = 0.35f)
            )
    )
}

/** اسم عرض الفئة: القيم الداخلية الإنجليزية تُعرَض عربياً. */
fun categoryDisplayName(category: String): String = when (category) {
    "All" -> "الكل"
    "General" -> "عام"
    else -> category
}

/**
 * v1.0.18 (528) — قائمة فرز المكتبة الصغيرة، مشتركة بين
 * شاشتي الموسيقى والفيديو (معيار الجودة: لا نسختين من
 * القائمة نفسها). زر صغير يعرض الخيار الحالي («الفرز:
 * العنوان») وقائمة منسدلة بالخيارات — الخيار الحالي بعلامة
 * صح. حارس التفاف النص: الزر نص قصير + أيقونة بلا عرض
 * ثابت، وعناصر القائمة قصيرة — لا نص في صف يُعصر.
 * v1.0.19 (528): `options` — خيارات الشاشة؛ الفيديو بلا
 * فنان فيمرّر القائمة بلا `ARTIST` (انظر VideosScreen).
 * v1.0.19 (NB-4): زر الفرز `maxLines = 1` مع Ellipsis —
 * حارس نظيف.
 */
@Composable
fun LibrarySortMenu(
    currentSort: LibrarySort,
    onSortSelected: (LibrarySort) -> Unit,
    modifier: Modifier = Modifier,
    options: List<LibrarySort> = LibrarySort.entries,
    // الجولة 16 (49): اتجاه الفرز الحالي وقلبه. الافتراضي
    // الطبيعي للخيار، فالمستدعون بلا اتجاه كما كانوا.
    ascending: Boolean = librarySortNaturalAscending(currentSort),
    onDirectionSelected: (Boolean) -> Unit = {}
) {
    var expanded by remember { mutableStateOf(false) }
    // علي 2026-12-26: عنصر فرز واحد فقط — الزر يعرض
    // الخيار والاتجاه، وقلب الاتجاه داخل قائمته، بلا
    // أيقونة منفصلة تبدو تكراراً بجانبه.
    Box(modifier = modifier) {
        FilledTonalButton(
            onClick = { expanded = true },
            shape = RoundedCornerShape(14.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            // الجولة 27: هدف لمس ≥48dp (كان ~36dp).
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag("library_sort_button")
        ) {
            Icon(Icons.Default.Sort, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                "الفرز: ${librarySortLabel(currentSort)} " +
                    if (ascending) "↑" else "↓",
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(16.dp)
        ) {
            options.forEach { sort ->
                DropdownMenuItem(
                    text = { Text(librarySortLabel(sort), style = MaterialTheme.typography.bodyMedium) },
                    leadingIcon = {
                        if (sort == currentSort) {
                            Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        }
                    },
                    onClick = {
                        expanded = false
                        onSortSelected(sort)
                    },
                    modifier = Modifier.testTag("library_sort_option_${sort.name}")
                )
            }
            // الجولة 16 (49): قلب الاتجاه — صف أخير يعلن
            // الاتجاه الحالي وينقله لعكسه، ويبقى الفرز
            // نفسه. اختيار خيار جديد أعلاه يعود لاتجاهه
            // الطبيعي (في ViewModel).
            DropdownMenuItem(
                text = {
                    Text(
                        "الاتجاه: ${librarySortDirectionLabel(ascending)} — اقلب",
                        style = MaterialTheme.typography.bodyMedium
                    )
                },
                leadingIcon = {
                    Icon(
                        Icons.Default.Sort,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                },
                onClick = {
                    expanded = false
                    onDirectionSelected(!ascending)
                },
                modifier = Modifier.testTag("library_sort_direction")
            )
        }
    }
}

/**
 * مصدر المحتوى (الكل/التحميلات/مكتبة الجهاز…) خيار
 * صغير واحد بجانب البحث والفرز — لا صف تصنيف ثانٍ
 * تحت أقسام الشاشة الرئيسية (علي 2026-12-26:
 * «التصنيفات تظهر مرتين»). القائمة تعرض المصدر
 * الحالي بعلامة صح، وكل المصادر متاحة كما كانت.
 */
@Composable
fun CategorySourceMenu(
    categories: List<String>,
    selectedCategory: String,
    onCategorySelected: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        FilledTonalButton(
            onClick = { expanded = true },
            shape = RoundedCornerShape(14.dp),
            contentPadding = PaddingValues(
                horizontal = 10.dp, vertical = 6.dp
            ),
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag("category_source_button")
        ) {
            Icon(
                Icons.Default.FilterList,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                categoryDisplayName(selectedCategory),
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = MaterialTheme.colorScheme
                .surfaceContainerHigh,
            shape = RoundedCornerShape(16.dp)
        ) {
            categories.forEach { category ->
                DropdownMenuItem(
                    text = {
                        Text(
                            categoryDisplayName(category),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    },
                    leadingIcon = {
                        if (category == selectedCategory) {
                            Icon(
                                Icons.Default.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    },
                    onClick = {
                        expanded = false
                        onCategorySelected(category)
                    },
                    modifier = Modifier.testTag(
                        "category_option_$category"
                    )
                )
            }
        }
    }
}
@Composable
fun AddStreamDialog(
    initialMediaType: MediaType,
    onDismiss: () -> Unit,
    onAdd: (title: String, artistOrDesc: String, url: String, type: MediaType) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var selectedType by remember { mutableStateOf(initialMediaType) }

    // v1.0.16 (البند 243): هجرة إلى الحوار المشترك — الحقول
    // نفسها في فتحة `content`، والتأكيد بحارس المرة الواحدة.
    // فحص الرابط الفارغ يسبق الحارس (`isConfirmEnabled`) فلا
    // تستهلك نقرة برابط فارغ المزلاج.
    // v1.0.17 (O7): أيقونة الرابط في العنوان عادت —
    // `titleLeadingIcon` في الحوار المشترك يرسم صف العنوان
    // القديم حرفياً (دائرة 38dp + Link 20dp).
    ConfirmActionDialog(
        title = "إضافة رابط بث مباشر",
        confirmLabel = "تشغيل وإضافة",
        onConfirm = {
            // البند 113: http(s) بمضيف فقط، وإلا لا حفظ.
            if (isValidStreamUrl(url)) {
                onAdd(title, desc, url.trim(), selectedType)
                onDismiss()
            }
        },
        onDismiss = onDismiss,
        confirmColor = MaterialTheme.colorScheme.primary,
        isConfirmEnabled = isValidStreamUrl(url),
        confirmTestTag = "submit_stream_button",
        titleLeadingIcon = Icons.Default.Link,
        content = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectedType == MediaType.VIDEO,
                        onClick = { selectedType = MediaType.VIDEO },
                        leadingIcon = { Icon(Icons.Default.Videocam, null, modifier = Modifier.size(16.dp)) },
                        label = { Text("فيديو") },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    )
                    FilterChip(
                        selected = selectedType == MediaType.AUDIO,
                        onClick = { selectedType = MediaType.AUDIO },
                        leadingIcon = { Icon(Icons.Default.MusicNote, null, modifier = Modifier.size(16.dp)) },
                        label = { Text("صوت") },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    )
                }

                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("رابط البث (.mp4, .m3u8, .mp3)") },
                    placeholder = { Text("https://example.com/stream.mp4") },
                    singleLine = true,
                    isError = url.isNotBlank() &&
                        !isValidStreamUrl(url),
                    supportingText = if (url.isNotBlank() &&
                        !isValidStreamUrl(url)
                    ) {
                        {
                            Text(
                                "أدخل رابطاً كاملاً يبدأ بـ https:// أو http://"
                            )
                        }
                    } else {
                        null
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                        focusedTextColor = MaterialTheme.colorScheme.onSurface,
                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("stream_url_input")
                )

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("عنوان المقطع") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                        focusedTextColor = MaterialTheme.colorScheme.onSurface,
                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("stream_title_input")
                )

                OutlinedTextField(
                    value = desc,
                    onValueChange = { desc = it },
                    label = { Text("الوصف أو اسم الفنان") },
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
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SleepTimerDialog(
    timerMode: SleepTimerMode,
    currentRemainingSeconds: Int,
    isFadeOut: Boolean,
    currentTrackTitle: String?,
    onDismiss: () -> Unit,
    onSetDuration: (minutes: Int, fadeOut: Boolean) -> Unit,
    onSetEndOfTrack: () -> Unit,
    onCancelTimer: () -> Unit,
    onAddFiveMinutes: () -> Unit,
    onToggleFadeOut: () -> Unit
) {
    val presetOptions = listOf(10, 15, 30, 45, 60, 90)
    var customMinutes by remember { mutableFloatStateOf(20f) }
    var fadeOutState by remember { mutableStateOf(isFadeOut) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.secondaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Bedtime,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = "مؤقت النوم",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            // Active Timer Card
            if (timerMode != SleepTimerMode.OFF) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = HighlightContainerAlpha)
                    ),
                    shape = MaterialTheme.shapes.large,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        if (timerMode == SleepTimerMode.END_OF_TRACK) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.MusicNote,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "يتوقف عند نهاية المقطع الحالي",
                                    color = MaterialTheme.colorScheme.primary,
                                    style = MaterialTheme.typography.titleSmall
                                )
                            }
                            if (!currentTrackTitle.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = currentTrackTitle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        text = "الوقت المتبقي",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                    Text(
                                        text = MediaTimeFormatter.formatMs(currentRemainingSeconds * 1000L),
                                        color = MaterialTheme.colorScheme.primary,
                                        style = MaterialTheme.typography.headlineMedium.merge(MonoTextStyle),
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                FilledTonalButton(
                                    onClick = onAddFiveMinutes,
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
modifier = Modifier.heightIn(min = 48.dp)
                                        .testTag("sleep_add_five_button")
                                ) {
                                    Text("+5 دقائق", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        OutlinedButton(
                            onClick = {
                                onCancelTimer()
                                onDismiss()
                            },
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.tertiary
                            ),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.6f)),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.heightIn(min = 48.dp)
                                .fillMaxWidth()
                                .testTag("cancel_sleep_timer_button")
                        ) {
                            Text("إلغاء مؤقت النوم", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }

            // End of Track Card
            Card(
                onClick = {
                    onSetEndOfTrack()
                    onDismiss()
                },
                // بلا مقطع جارٍ لا يُسلَّح المؤقّت لمقطع
                // لاحق يفاجئ المستخدم (تدقيق P1).
                enabled = currentTrackTitle != null,
                colors = CardDefaults.cardColors(
                    containerColor = if (timerMode == SleepTimerMode.END_OF_TRACK)
                        MaterialTheme.colorScheme.secondaryContainer
                    else
                        MaterialTheme.colorScheme.surfaceContainer
                ),
                shape = MaterialTheme.shapes.medium,
                border = if (timerMode == SleepTimerMode.END_OF_TRACK) {
                    BorderStroke(1.dp, MaterialTheme.colorScheme.secondary)
                } else null,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("sleep_timer_end_of_track")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.MusicNote,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "عند نهاية المقطع الحالي",
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.titleSmall
                        )
                        if (currentTrackTitle == null) {
                            Text(
                                text = "شغّل مقطعاً أولاً",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }

            // Preset Durations
            Text(
                text = "مدد سريعة",
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.titleSmall
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                presetOptions.take(3).forEach { min ->
                    FilledTonalButton(
                        onClick = {
                            onSetDuration(min, fadeOutState)
                            onDismiss()
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.heightIn(min = 48.dp).weight(1f)
                    ) {
                        Text("$min د", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                presetOptions.drop(3).forEach { min ->
                    FilledTonalButton(
                        onClick = {
                            onSetDuration(min, fadeOutState)
                            onDismiss()
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.heightIn(min = 48.dp).weight(1f)
                    ) {
                        Text("$min د", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            // Custom Duration Card
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "مدة مخصصة",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelLarge
                        )
                        Text(
                            text = "${customMinutes.toInt()} دقيقة",
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.titleMedium.merge(MonoTextStyle),
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Slider(
                        value = customMinutes,
                        onValueChange = { customMinutes = it },
                        valueRange = 5f..120f,
                        steps = 22,
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.primary,
                            activeTrackColor = MaterialTheme.colorScheme.primary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Button(
                        onClick = {
                            onSetDuration(customMinutes.toInt(), fadeOutState)
                            onDismiss()
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.heightIn(min = 48.dp).fillMaxWidth()
                    ) {
                        Text(
                            text = "تفعيل",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }

            // Fade Out Row
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    // الجولة 33 (حزمة E): مفتاح واحد
                    // بدل هدفين بلا حالة لقارئ الشاشة.
                    .toggleable(
                        value = fadeOutState,
                        role = Role.Switch,
                        onValueChange = { enabled ->
                            fadeOutState = enabled
                            onToggleFadeOut()
                        }
                    )
                    .testTag("sleep_fade_row")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "تلاشي تدريجي للصوت",
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = "خفض الصوت بنعومة في آخر 20 ثانية",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }

                    Switch(
                        checked = fadeOutState,
                        onCheckedChange = null,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                            checkedTrackColor = MaterialTheme.colorScheme.primary
                        )
                    )
                }
            }
        }
    }
}

@Composable
fun SelectPlaylistDialog(
    itemTitle: String,
    playlists: List<com.example.media.Playlist>,
    onSelectPlaylist: (com.example.media.Playlist) -> Unit,
    // يعيد هل أُنشئت القائمة وأُضيف المقطع إليها فعلاً.
    onCreatePlaylist: (name: String) -> Boolean,
    onDismiss: () -> Unit
) {
    var newPlaylistName by remember { mutableStateOf("") }
    // «التحميلات» والمجلد المتزامن ليستا هدف إضافة يدوية.
    val targetPlaylists = addablePlaylists(playlists)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.extraLarge,
        modifier = Modifier.testTag("select_playlist_dialog"),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.tertiaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = "إضافة إلى قائمة تشغيل",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = itemTitle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = newPlaylistName,
                        onValueChange = { newPlaylistName = it },
                        placeholder = { Text("إنشاء قائمة جديدة...") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.tertiary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                            focusedTextColor = MaterialTheme.colorScheme.onSurface,
                            unfocusedTextColor = MaterialTheme.colorScheme.onSurface
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            // الإنشاء يضيف المقطع فوراً ويغلق —
                            // لا قائمة فارغة يبحث عنها المستخدم
                            // فيظن أن المقطع أُضيف (تدقيق P1).
                            if (onCreatePlaylist(newPlaylistName.trim())) {
                                newPlaylistName = ""
                                onDismiss()
                            }
                        },
                        enabled = newPlaylistName.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.tertiary,
                            contentColor = MaterialTheme.colorScheme.onTertiary
                        ),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
modifier = Modifier.heightIn(min = 48.dp)
                                    .widthIn(min = 48.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "إنشاء", modifier = Modifier.size(20.dp))
                    }
                }

                if (targetPlaylists.isEmpty()) {
                    Text(
                        text = "لا توجد قوائم تشغيل بعد — أنشئ واحدة بالأعلى",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(targetPlaylists, key = { it.id }) { pl ->
                            Surface(
                                onClick = {
                                    onSelectPlaylist(pl)
                                    onDismiss()
                                },
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                shape = MaterialTheme.shapes.medium,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = pl.name,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "${pl.items.size} مقطع",
                                        color = MaterialTheme.colorScheme.tertiary,
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss,
modifier = Modifier.heightIn(min = 48.dp)
) {
                Text("إغلاق", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    )
}

/**
 * v1.0.14 (212/213/214) — حوار التأكيد الواحد المشترك لكل
 * إجراء مدمّر في التطبيق، بدل نسخ AlertDialog نفسه في كل
 * شاشة (معيار الجودة: الحوار المكرر يُدمج في مكان واحد).
 *
 * الشكل هو نمط حوار تأكيد الإزالة من v1.0.12 (البند 183)
 * وحوار حذف التنزيل (البند 130) حرفياً: الخلفية
 * surfaceContainerHigh، الزوايا 20dp، العنوان titleLarge،
 * وزر التأكيد بلون الخطأ افتراضاً (إجراء مدمّر) مع إمكان
 * تجاوزه بلون آخر عند الحاجة، وزر «إلغاء» للإغلاق.
 * المتصل وحده يقرر النصوص وما يحدث عند التأكيد — الحوار
 * لا يعرف أي إجراء، فيبقى صالحاً لأي تأكيد قادم.
 *
 * v1.0.16 (البند 243) — حارس المرة الواحدة: نقرة مزدوجة
 * سريعة على زر التأكيد تنفّذ `onConfirm` مرة واحدة فقط
 * (`OneShotGuard` المنطق، وحالة `confirmed` للشكل المعطَّل
 * الظاهر — فالنقرة الثانية تبدو متجاهَلة لا متأخرة فقط).
 * والمزلاج منطق متزامن: حتى قبل إعادة التركيب تمنع النقرة
 * الثانية، لأن `tryAcquire()` نفسه يفشل فوراً.
 *
 * v1.0.16 — فتحة `content` الاختيارية: تحل محل نص `text`
 * عندما يحتاج الحوار حقل إدخال (حفظ/إنشاء/إضافة)؛ `text`
 * يبقى للمتصلين الأربعة الحاليين. و`isConfirmEnabled`:
 * فحص الفراغ (اسم فارغ/رابط فارغ) يسبق الحارس — زر معطَّل
 * لا يستهلك المزلاج أبداً، فيبقى «حفظ» يعمل بعد أول نقرة
 * باسم فارغ.
 */
@Composable
fun ConfirmActionDialog(
    title: String,
    text: String = "",
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    dismissLabel: String = "إلغاء",
    confirmColor: Color? = null,
    content: @Composable (() -> Unit)? = null,
    isConfirmEnabled: Boolean = true,
    confirmTestTag: String? = null,
    // v1.0.17 (O7): استعادة تفصيلتي الحوارات المهاجرة —
    // أيقونة بادئة في العنوان (رابط البث) ونمط عنوان أصغر
    // (حفظ الطابور). الافتراضيان يحفظان كل المتصلين الآخرين
    // كما هم (عنوان نص وحده بـ titleLarge).
    titleLeadingIcon: ImageVector? = null,
    titleStyle: TextStyle = MaterialTheme.typography.titleLarge
) {
    val guard = remember { OneShotGuard() }
    var confirmed by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(20.dp),
        title = {
            if (titleLeadingIcon != null) {
                // v1.0.17 (O7): صف العنوان القديم لحوار البث
                // حرفياً — دائرة 38dp بأيقونة Link 20dp ثم
                // العنوان؛ كان في `AddStreamDialog` قبل هجرة
                // v1.0.16 إلى الحوار المشترك.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = titleLeadingIcon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = title,
                        style = titleStyle,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            } else {
                Text(
                    text = title,
                    style = titleStyle,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        },
        text = {
            if (content != null) {
                content()
            } else {
                Text(
                    text = text,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = isConfirmEnabled && !confirmed,
                onClick = {
                    if (guard.tryAcquire()) {
                        // v1.0.17 (518/A5): `confirmed` تُضبط بعد
                        // نجاح `onConfirm` فقط — لا قبله. إن رمى
                        // `onConfirm` استثناءً يُعاد ضبط المزلاج
                        // فيبقى الزر مفعَّلاً للمحاولة من جديد،
                        // بدل حوار مفتوح بزر تأكيد ميت نهائياً.
                        // (إرجاع مبكر بلا فعل داخل `onConfirm`
                        // ما زال يضبط `confirmed` — لكنه غير
                        // قابل للوصول عبر الزر: `isConfirmEnabled`
                        // يعطّله والاسم/الرابط فارغ، وكل
                        // `onConfirm` يعيد الفحص نفسه دفاعاً
                        // إضافياً.)
                        try {
                            onConfirm()
                            confirmed = true
                        } catch (_: Exception) {
                            guard.reset()
                        }
                    }
                },
                // هدف لمس 48dp (جولة 25 حزمة E).
                modifier = if (confirmTestTag != null) {
                    Modifier
                        .heightIn(min = 48.dp)
                        .testTag(confirmTestTag)
                } else {
                    Modifier.heightIn(min = 48.dp)
                }
            ) {
                Text(confirmLabel, color = confirmColor ?: MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(dismissLabel)
            }
        }
    )
}

/**
 * v1.0.15 (عيب الأيقونة/الصورة — P1) — الصورة المصغّرة الواحدة
 * المشتركة لكل عنصر وسائط، بدل أربع نسخ من `if (artworkUri) AsyncImage
 * else Icon` (معيار الجودة: المكرر يُدمج في مكان واحد).
 *
 * - غلاف حقيقي إن وُجد (`artworkUri` غير فارغ): `AsyncImage` مع
 *   `placeholder` و`error` بأيقونة النوع نفسها — فلا يبقى المربع
 *   فارغاً أبداً: أثناء التحميل تظهر الأيقونة، وعند فشل التحميل
 *   (رابط بالٍ، ملف محذوف) تعود الأيقونة بدل مربع فارغ.
 * - بلا غلاف: أيقونة النوع (`MusicNote` للصوت، `Videocam`
 *   للفيديو) بالحجم واللون اللذين يمرّرهما المتصل.
 * المتصل يحتفظ بإطاره (الحجم والشكل والخلفية)؛ هذه الدالة تملأ
 * الإطار فقط (`modifier` يملأ إطار المتصل، و`artworkModifier`
 * لالتفافات خاصة بالصورة وحدها كدوران الفينيل).
 *
 * v1.0.18 (A7): `contentScale` لكل موضع استدعاء — الافتراضي
 * `Crop` كما كان (صفوف صغيرة مربعة الشكل: القصّ فيها
 * مقبول)؛ بطاقة الفيديو العريضة تمرّر `Fit` فيظهر الإطار
 * كاملاً بأشرطة letterbox من خلفية البطاقة بدل شريط مقصوص
 * من وسطه. التوليد نفسه كان fit-inside أصلاً (`scaleBitmapToFit`
 * بـ `minOf`) — القصّ كان عند العرض لا عند التوليد، فالإصلاح
 * هنا أيضاً: مصغّرات مخزَّنة قديماً تُصلَح به دون إعادة توليد.
 */
@Composable
fun MediaArtworkThumb(
    item: MediaItemData?,
    iconSize: Dp,
    iconTint: Color,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    artworkModifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop
) {
    // عنصر null (لا مقطع قيد التشغيل) → أيقونة الصوت الافتراضية،
    // كما كانت نسخة الفينيل الأصلية تعرض النوتة عند null.
    val fallbackIcon: ImageVector =
        if (item?.mediaType == MediaType.VIDEO) Icons.Default.Videocam else Icons.Default.MusicNote
    val fallbackPainter = rememberVectorPainter(fallbackIcon)
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        if (!item?.artworkUri.isNullOrBlank()) {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(item.artworkUri)
                    .crossfade(true)
                    .build(),
                placeholder = fallbackPainter,
                error = fallbackPainter,
                contentDescription = contentDescription,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize().then(artworkModifier)
            )
        } else {
            // v1.0.16 (N2): فرع الاحتياط يمرّر وصف المتصل
            // (عنوان المقطع) بدل null — فيُعلَن العنوان لـ
            // TalkBack عندما لا يوجد غلاف. المتصلون الذين
            // يمرّرون null أصلاً (المشغّل المصغّر، صفوف تفاصيل
            // القائمة والطابور) يبقون null قصداً: العنوان نص
            // مجاور يُقرأ وحده، فتمريره هنا ازدواج إعلان.
            Icon(
                imageVector = fallbackIcon,
                contentDescription = contentDescription,
                tint = iconTint,
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

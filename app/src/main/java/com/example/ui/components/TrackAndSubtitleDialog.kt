package com.example.ui.components

import android.net.Uri
import android.widget.Toast
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.media.MAX_EXTERNAL_SUBTITLE_BYTES
import com.example.media.PlaybackManager
import com.example.media.readCappedBytes
import com.example.media.sniffExternalSubtitleFormat
import com.example.media.writeExternalSubtitle
import com.example.media.SUBTITLE_COLOR_OPTIONS
import com.example.media.SUBTITLE_DELAY_MAX_MS
import com.example.media.SUBTITLE_TEXT_SIZE_OPTIONS
import com.example.media.formatSubtitleDelayMs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackAndSubtitleDialog(
    videoId: String,
    onAttachSubtitle: (uri: String, fileName: String?) -> Unit,
    onDismiss: () -> Unit,
    onDetachSubtitle: () -> Unit = {}
) {
    val context = LocalContext.current
    val currentItem by
        PlaybackManager.currentMediaItem.collectAsState()
    // الجولة 25 (حزمة C): ترجمة خارجية مرفقة بهذا
    // الفيديو فعلاً — زر فصلها يظهر حينها فقط.
    val hasExternalSubtitle = currentItem?.id == videoId &&
        !currentItem?.subtitleUri.isNullOrBlank()
    val audioTracks by PlaybackManager.audioTracks.collectAsState()
    val subtitleTracks by PlaybackManager.subtitleTracks.collectAsState()
    val subtitleTextSizeScale by
        PlaybackManager.subtitleTextSizeScale.collectAsState()
    // الجولة 18 (حزمة C): تأخير/لون ترجمة محفوظان
    // يُطبَّقان فوراً دون إغلاق الورقة، كحجم الخط.
    val subtitleDelayMs by
        PlaybackManager.subtitleDelayMs.collectAsState()
    val subtitleColorId by
        PlaybackManager.subtitleColorId.collectAsState()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val scope = rememberCoroutineScope()
    val subtitlePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let { picked ->
            var fileName: String? = null
            try {
                context.contentResolver.query(picked, null, null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx != -1) fileName = c.getString(idx)
                    }
                }
            } catch (_: Exception) {
            }
            // الجولة 21: القبول بفحص المحتوى لا الامتداد —
            // ملف بلا امتداد معروف ومحتواه ترجمة يُقبل،
            // وملف باسم .srt ومحتواه غير ترجمة يُرفض.
            // المقبول يُنسخ لتخزين التطبيق الدائم بصيغته
            // المفحوصة، فلا يرتبط بمنحة SAF لا تنتقل
            // لهاتف آخر، ويدخل النسخ الاحتياطي.
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    val bytes = try {
                        context.contentResolver
                            .openInputStream(picked)?.use { stream ->
                                readCappedBytes(
                                    stream,
                                    MAX_EXTERNAL_SUBTITLE_BYTES
                                )
                            }
                    } catch (_: Exception) {
                        null
                    }
                    when {
                        bytes == null -> SubtitlePickResult.Unreadable
                        bytes.isEmpty() ->
                            SubtitlePickResult.NotSubtitle
                        else -> {
                            val format =
                                sniffExternalSubtitleFormat(bytes)
                            if (format == null) {
                                SubtitlePickResult.NotSubtitle
                            } else {
                                val stored = writeExternalSubtitle(
                                    context, videoId, format, bytes
                                )
                                if (stored == null) {
                                    SubtitlePickResult.Unreadable
                                } else {
                                    SubtitlePickResult.Stored(stored)
                                }
                            }
                        }
                    }
                }
                when (result) {
                    is SubtitlePickResult.Stored -> {
                        onAttachSubtitle(result.uri, fileName)
                        Toast.makeText(
                            context,
                            "حُفظت الترجمة لهذا الفيديو",
                            Toast.LENGTH_SHORT
                        ).show()
                        onDismiss()
                    }
                    SubtitlePickResult.NotSubtitle -> Toast.makeText(
                        context,
                        "هذا الملف ليس ترجمة مدعومة — اختر ملف " +
                            "ترجمة .srt أو .vtt أو .ass أو .ttml",
                        Toast.LENGTH_LONG
                    ).show()
                    SubtitlePickResult.Unreadable -> Toast.makeText(
                        context,
                        "تعذّرت قراءة ملف الترجمة أو حفظه — " +
                            "قد يكون أكبر من الحد أو غير متاح",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .navigationBarsPadding()
                .testTag("track_subtitle_dialog"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.ClosedCaption,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = "الترجمة والمسارات الصوتية",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "تحديد لغة الصوت أو إضافة ملف ترجمة خارجي",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Button(
                onClick = {
                    subtitlePicker.launch(arrayOf("application/x-subrip", "text/vtt", "text/*", "*/*"))
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.heightIn(min = 48.dp)
                    .fillMaxWidth()
                    .testTag("pick_external_subtitle_button")
            ) {
                Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("إضافة ملف ترجمة (.srt / .vtt / .ass / .ttml)", style = MaterialTheme.typography.labelLarge)
            }
            Text(
                text = "يُفحص محتوى الملف نفسه، فيُقبل ولو بلا امتداد، وتُحفظ نسخته داخل التطبيق.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (hasExternalSubtitle) {
                // الجولة 25: فصل نهائي لترجمة أُرفقت
                // خطأً — «بدون ترجمة» تحت يعطّلها لهذه
                // الجلسة فقط وتعود عند التشغيل التالي.
                Surface(
                    onClick = {
                        onDetachSubtitle()
                        Toast.makeText(
                            context,
                            "فُصلت الترجمة الخارجية عن هذا الفيديو",
                            Toast.LENGTH_SHORT
                        ).show()
                        onDismiss()
                    },
                    color = MaterialTheme.colorScheme
                        .errorContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("detach_external_subtitle_button")
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "فصل الترجمة الخارجية نهائياً",
                            color = MaterialTheme.colorScheme
                                .onErrorContainer,
                            style = MaterialTheme
                                .typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Text(
                text = "مسارات الترجمة",
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.titleSmall
            )
            val noneSelected = subtitleTracks.none { it.isSelected }
            TrackChoiceItem(
                label = "بدون ترجمة",
                selected = noneSelected,
                accentColor = MaterialTheme.colorScheme.primary,
                onClick = {
                    PlaybackManager.selectSubtitleTrack(null)
                    onDismiss()
                }
            )
            if (subtitleTracks.isEmpty()) {
                Text(
                    text = "لا توجد مسارات ترجمة مدمجة أو محملة حالياً",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall
                )
            } else {
                subtitleTracks.forEach { track ->
                    TrackChoiceItem(
                        label = track.label,
                        selected = track.isSelected,
                        accentColor = MaterialTheme.colorScheme.primary,
                        onClick = {
                            PlaybackManager.selectSubtitleTrack(track)
                            onDismiss()
                        }
                    )
                }
            }

            // الجولة 17 (حزمة C، بند 51): حجم خط الترجمة —
            // مضاعفات للحجم الافتراضي، محفوظة وتُطبَّق فوراً
            // على الترجمة الجارية دون إغلاق الورقة، فيرى
            // المستخدم أثرها على الفيديو خلفها. معاينة نصية
            // بالحجم النسبي نفسه داخل كل رقاقة.
            Text(
                text = "حجم خط الترجمة",
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.titleSmall
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SUBTITLE_TEXT_SIZE_OPTIONS.forEach { scale ->
                    val selected = subtitleTextSizeScale == scale
                    Surface(
                        onClick = {
                            PlaybackManager.setSubtitleTextSizeScale(scale)
                        },
                        color = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
                        },
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            }
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(72.dp)
                            // الجولة 33: حالة الاختيار
                            // لقارئ الشاشة لا لون فقط.
                            .semantics {
                                role = Role.RadioButton
                                this.selected = selected
                            }
                            .testTag(
                                "subtitle_text_size_" +
                                    scale.toString().replace(".", "_")
                            )
                    ) {
                        Column(
                            modifier = Modifier.padding(vertical = 4.dp),
                            horizontalAlignment =
                                Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Box(
                                modifier = Modifier.height(34.dp),
                                contentAlignment = Alignment.Center
                            ) {
                            Text(
                                text = "أ",
                                color = if (selected) {
                                    MaterialTheme.colorScheme
                                        .onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                fontSize = (12f * scale).sp,
                                lineHeight = (14f * scale).sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )
                            }
                            Text(
                                text = if (scale == 1.0f) {
                                    "افتراضي"
                                } else {
                                    "${scale}x"
                                },
                                color = if (selected) {
                                    MaterialTheme.colorScheme
                                        .onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme
                                        .onSurfaceVariant
                                },
                                style = MaterialTheme.typography.labelSmall,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }

            // الجولة 18 (حزمة C): تأخير الترجمة — خطوات
            // ربع ثانية حتى ±10 ثوانٍ، محفوظ ويُطبَّق
            // فوراً على الجملة الجارية. موجب يؤخّر ظهور
            // الترجمة وسالب يقدّمها، والنص يقول ذلك حتى
            // لا يخمّن المستخدم الاتجاه. عند الحدّ يتعطّل
            // الزر بدل نقرة صامتة بلا أثر.
            Text(
                text = "تأخير الترجمة",
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.titleSmall
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // الجولة 23 (حزمة D): خطوة ثانية كاملة
                // بجانب ربع الثانية — تأخير ثانيتين كان
                // 8 نقرات، صار نقرتين (MX يضبط بالإيماء).
                val minusSecondEnabled =
                    subtitleDelayMs > -SUBTITLE_DELAY_MAX_MS
                Surface(
                    onClick = {
                        PlaybackManager.stepSubtitleDelay(-4)
                    },
                    enabled = minusSecondEnabled,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("subtitle_delay_minus_second")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "-1ث",
                            color = if (minusSecondEnabled) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme
                                    .onSurfaceVariant
                                    .copy(alpha = 0.4f)
                            },
                            style = MaterialTheme.typography
                                .labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                val minusEnabled =
                    subtitleDelayMs > -SUBTITLE_DELAY_MAX_MS
                Surface(
                    onClick = {
                        PlaybackManager.stepSubtitleDelay(-1)
                    },
                    enabled = minusEnabled,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier
                        .size(56.dp)
                        .testTag("subtitle_delay_minus")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Remove,
                            contentDescription =
                                "تقديم الترجمة ربع ثانية",
                            tint = if (minusEnabled) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme
                                    .onSurfaceVariant
                                    .copy(alpha = 0.4f)
                            },
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment =
                        Alignment.CenterHorizontally
                ) {
                    Text(
                        text = formatSubtitleDelayMs(subtitleDelayMs),
                        color = if (subtitleDelayMs != 0L) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.testTag(
                            "subtitle_delay_value"
                        )
                    )
                    Text(
                        text = "+ يؤخّر ظهور الترجمة، " +
                            "− يقدّمها (خطوة ربع ثانية)",
                        color = MaterialTheme.colorScheme
                            .onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center
                    )
                }
                val plusEnabled =
                    subtitleDelayMs < SUBTITLE_DELAY_MAX_MS
                Surface(
                    onClick = {
                        PlaybackManager.stepSubtitleDelay(1)
                    },
                    enabled = plusEnabled,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier
                        .size(56.dp)
                        .testTag("subtitle_delay_plus")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription =
                                "تأخير الترجمة ربع ثانية",
                            tint = if (plusEnabled) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme
                                    .onSurfaceVariant
                                    .copy(alpha = 0.4f)
                            },
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
                Surface(
                    onClick = {
                        PlaybackManager.stepSubtitleDelay(4)
                    },
                    enabled = plusEnabled,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("subtitle_delay_plus_second")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "+1ث",
                            color = if (plusEnabled) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme
                                    .onSurfaceVariant
                                    .copy(alpha = 0.4f)
                            },
                            style = MaterialTheme.typography
                                .labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
            if (subtitleDelayMs != 0L) {
                Surface(
                    onClick = {
                        PlaybackManager.setSubtitleDelayMs(0L)
                    },
                    color = MaterialTheme.colorScheme
                        .primaryContainer,
                    shape = RoundedCornerShape(50),
                    // الجولة 19: هدف لمس 48dp (كان ~40dp).
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .heightIn(min = 48.dp)
                        .testTag("subtitle_delay_reset")
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "تصفير التأخير",
                            color = MaterialTheme.colorScheme
                                .onPrimaryContainer,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // الجولة 18 (حزمة C): لون الترجمة — معاينة
            // حرف باللون نفسه على أسود كما سيظهر على
            // الفيديو. «افتراضي» يحترم ألوان ملف الترجمة
            // المدمجة، وغيره يفرض لون المستخدم.
            Text(
                text = "لون الترجمة",
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.titleSmall
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SUBTITLE_COLOR_OPTIONS.forEach { option ->
                    val selected = subtitleColorId == option.id
                    Surface(
                        onClick = {
                            PlaybackManager
                                .setSubtitleColorId(option.id)
                        },
                        color = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
                        },
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            }
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(76.dp)
                            .semantics {
                                role = Role.RadioButton
                                this.selected = selected
                            }
                            .testTag("subtitle_color_${option.id}")
                    ) {
                        Column(
                            modifier = Modifier.padding(
                                horizontal = 4.dp, vertical = 4.dp
                            ),
                            horizontalAlignment =
                                Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(36.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.Black),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "أ",
                                    color = option.argb
                                        ?.let { Color(it) }
                                        ?: Color.White,
                                    fontSize = 18.sp,
                                    lineHeight = 20.sp,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = option.label,
                                color = if (selected) {
                                    MaterialTheme.colorScheme
                                        .onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme
                                        .onSurfaceVariant
                                },
                                style = MaterialTheme
                                    .typography.labelSmall,
                                textAlign = TextAlign.Center,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.AudioFile,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "المسارات الصوتية",
                    color = MaterialTheme.colorScheme.secondary,
                    style = MaterialTheme.typography.titleSmall
                )
            }
            if (audioTracks.isEmpty()) {
                Text(
                    text = "مسار صوتي افتراضي واحد",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall
                )
            } else {
                audioTracks.forEach { track ->
                    TrackChoiceItem(
                        label = track.label,
                        selected = track.isSelected,
                        accentColor = MaterialTheme.colorScheme.secondary,
                        onClick = {
                            PlaybackManager.selectAudioTrack(track)
                            onDismiss()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun TrackChoiceItem(
    label: String,
    selected: Boolean,
    accentColor: Color,
    onClick: () -> Unit
) {
    Surface(
        color = if (selected) accentColor.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) accentColor else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .fillMaxWidth()
            // الجولة 30: هدف لمس ≥48dp — الحشوة وحدها
            // كانت ~44dp لصف اختيار مسار.
            .heightIn(min = 48.dp)
            .clip(MaterialTheme.shapes.medium)
            // الجولة 33 (حزمة E): الاختيار كان لوناً
            // وعلامة صح فقط — قارئ الشاشة لا يعرفه.
            .semantics {
                role = Role.RadioButton
                this.selected = selected
            }
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                color = if (selected) accentColor else MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                modifier = Modifier.weight(1f)
            )
            if (selected) {
                Icon(Icons.Default.Check, contentDescription = null, tint = accentColor, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/** نتيجة اختيار ملف ترجمة خارجية — نجاح مخزّن أو رفض صادق. */
private sealed interface SubtitlePickResult {
    data class Stored(val uri: String) : SubtitlePickResult
    data object NotSubtitle : SubtitlePickResult
    data object Unreadable : SubtitlePickResult
}

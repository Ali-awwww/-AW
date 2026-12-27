package com.example.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.media.MediaPlayerViewModel
import com.example.media.MediaType
import com.example.media.redownloadFailureMessage
import com.example.media.redownloadFormatOptions
import com.example.media.RedownloadDialogState
import com.example.media.redownloadInspectionMatches
import com.example.media.resolveRedownloadDialogState
import com.example.ui.screens.formatSize

/**
 * الجولة 13 (حزمة B) — حوار «إعادة التحميل بصيغة أخرى»:
 * يُستضاف في جذر التطبيق (MainActivity) فيظهر من أي
 * شاشة بدأ منها الطلب (بطاقة التنزيل أو قائمة عنصر
 * المكتبة). حالاته من حالة ViewModel وحدها:
 * - بلا رابط أصلي محفوظ → الرسالة الصادقة فوراً.
 * - جارٍ فحص الرابط الأصلي → مؤشر + العنوان.
 * - فشل الفحص/لا صيغة → سبب الفحص الصادق + «إعادة
 *   فحص الرابط» + إغلاق.
 * - صيغ متاحة → زر لكل صيغة (فيديو بجوداته/صوت) مع
 *   حجمها إن عُرف؛ الاختيار يبدأ نسخة إضافية مستقلة
 *   ولا يستبدل الحالية — مكتوب صراحة في الحوار.
 */
@Composable
fun RedownloadFormatHost(viewModel: MediaPlayerViewModel) {
    val request by viewModel.redownloadRequest.collectAsState()
    val inspection by viewModel.linkInspection.collectAsState()
    val isInspecting by viewModel.isInspectingLink.collectAsState()
    val context = LocalContext.current
    val current = request ?: return

    AlertDialog(
        onDismissRequest = { viewModel.dismissRedownload() },
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(20.dp),
        title = {
            Text(
                text = "إعادة التحميل بصيغة أخرى",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = current.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "ستُحفظ نسخة إضافية بالصيغة المختارة بجانب الحالية — الحالية تبقى كما هي دون استبدال.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(14.dp))

                val failureNote = current.failureNote
                val matchingInspection = inspection?.takeIf {
                    redownloadInspectionMatches(current.sourceUrl, it)
                }
                // البند 107: انتهاء الفحص بلا نتيجة مطابقة
                // فشل صريح بزر إعادة فحص، لا «جارٍ الفحص» أبداً.
                when (resolveRedownloadDialogState(
                    failureNote, isInspecting,
                    matchingInspection != null
                )) {
                    RedownloadDialogState.FAILURE_NOTE -> {
                        Text(
                            text = failureNote.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.testTag(
                                "redownload_failure_note"
                            )
                        )
                    }
                    RedownloadDialogState.INSPECTING -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "جارٍ فحص الرابط الأصلي…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    RedownloadDialogState.INSPECTION_FAILED -> {
                        Text(
                            text = "تعذّر فحص الرابط الأصلي — تحقق من الاتصال ثم أعد الفحص. النسخة الحالية كما هي.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.testTag(
                                "redownload_failure_note"
                            )
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        OutlinedButton(
                            onClick = {
                                viewModel.retryRedownloadInspection()
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.heightIn(min = 48.dp)
                                .fillMaxWidth()
                                .testTag("redownload_retry_button")
                        ) {
                            Text(
                                "إعادة فحص الرابط",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                    RedownloadDialogState.OPTIONS -> {
                        val options = redownloadFormatOptions(
                            matchingInspection!!
                        )
                        if (options.isEmpty()) {
                            Text(
                                text = redownloadFailureMessage(
                                    matchingInspection!!
                                ).orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.testTag(
                                    "redownload_failure_note"
                                )
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            OutlinedButton(
                                onClick = {
                                    viewModel.retryRedownloadInspection()
                                },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.heightIn(min = 48.dp)
                                    .fillMaxWidth()
                                    .testTag("redownload_retry_button")
                            ) {
                                Text(
                                    "إعادة فحص الرابط",
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        } else {
                            options.forEachIndexed { index, option ->
                                if (index > 0) {
                                    Spacer(
                                        modifier = Modifier.height(8.dp)
                                    )
                                }
                                OutlinedButton(
                                    onClick = {
                                        viewModel.confirmRedownload(
                                            context,
                                            option
                                        )
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag(
                                            "redownload_option_$index"
                                        )
                                ) {
                                    Icon(
                                        imageVector = if (
                                            option.mediaType ==
                                            MediaType.VIDEO
                                        ) {
                                            Icons.Default.VideoLibrary
                                        } else {
                                            Icons.Default.MusicNote
                                        },
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(
                                        modifier = Modifier.width(8.dp)
                                    )
                                    Text(
                                        text = if (option.sizeBytes > 0) {
                                            "${option.label} • " +
                                                formatSize(option.sizeBytes)
                                        } else {
                                            option.label
                                        },
                                        style = MaterialTheme
                                            .typography.labelLarge,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Icon(
                                        imageVector = Icons.Default.Download,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = { viewModel.dismissRedownload() },
modifier = Modifier.heightIn(min = 48.dp)
) {
                Text("إغلاق")
            }
        }
    )
}

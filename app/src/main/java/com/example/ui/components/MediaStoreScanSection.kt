package com.example.ui.components

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.media.MediaPlayerViewModel
import com.example.media.MediaStoreScanState
import com.example.media.hasAnyMediaStorePermission
import com.example.media.mediaStoreScanResultText
import com.example.media.mediaStorePermissionsForSdk

/**
 * هل رُفض الإذن نهائياً ("لا تسأل مجدداً")؟ الإذن ما زال غير ممنوح
 * و`shouldShowRequestPermissionRationale` يعيد false — وهذا الفحص
 * ذو معنى فقط بعد رفض، والزرّان اللذان يستخدمانه لا يظهران إلا بعد
 * رفض. بلا Activity متاح (سياق غير نشاط) نعود إلى إعادة الطلب.
 */
internal fun isPermanentlyDenied(context: Context, permission: String): Boolean {
    if (ContextCompat.checkSelfPermission(context, permission) ==
        PackageManager.PERMISSION_GRANTED
    ) return false
    val activity = context as? Activity ?: return false
    return !activity.shouldShowRequestPermissionRationale(permission)
}

/** إذن الصوت / الفيديو حسب إصدار النظام (لزر المنح الجزئي F4). */
private fun permissionForKind(sdkInt: Int, isAudio: Boolean): String {
    return if (sdkInt >= 33) {
        if (isAudio) "android.permission.READ_MEDIA_AUDIO"
        else "android.permission.READ_MEDIA_VIDEO"
    } else {
        "android.permission.READ_EXTERNAL_STORAGE"
    }
}

/** يفتح صفحة إعدادات التطبيق في النظام (لرفض نهائي). */
internal fun openAppSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.fromParts("package", context.packageName, null)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    // الجولة 26 (حزمة E): غياب شاشة إعدادات التطبيق
    // كان ينهار بدل رسالة صادقة.
    runCatching { context.startActivity(intent) }
        .onFailure {
            android.widget.Toast.makeText(
                context,
                "افتح إعدادات التطبيق وامنح إذن الوسائط",
                android.widget.Toast.LENGTH_LONG
            ).show()
        }
}

/**
 * قسم «مسح الجهاز» (البند 89) — يُعرض في أعلى شاشتي الموسيقى
 * والفيديوهات: زر المسح + تقدّم أثناء المسح + سطر النتيجة.
 *
 * تدفّق الإذن على نمط إذن الإشعارات في MainActivity:
 * rememberLauncherForActivityResult مع RequestMultiplePermissions؛
 * وفور منح الإذن يعمل المسح تلقائياً مرة واحدة (لا ينتظر المستخدم
 * ضغطة ثانية — الإذن نفسه كان طلبَ مسحٍ ضمنياً).
 *
 * حدود صادقة مكتوبة تحت الزر دائماً (لا تُخفى بعد أول مسح):
 * المسح يعرض ما فهرسه ماسح النظام فقط؛ ملفات مجلدات ‎.nomedia‎
 * وصيغ لا يتعرّف عليها النظام لن تظهر، والاستيراد اليدوي
 * («استيراد من الهاتف») يبقى البديل لتلك الملفات.
 */
@Composable
fun MediaStoreScanSection(
    viewModel: MediaPlayerViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scanState by viewModel.mediaStoreScanState.collectAsState()
    val isScanning = scanState == MediaStoreScanState.Scanning

    // طلب أذونات الوسائط: دقيقان في API 33+، والواسع القديم قبلها.
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        if (results.values.any { it }) {
            // مُنح إذن واحد على الأقل: امسح النوع الممنوح فقط (F4) —
            // المنح الجزئي لم يعد رفضاً كاملاً.
            viewModel.runMediaStoreScan(context)
        } else {
            viewModel.onMediaStorePermissionDenied()
        }
    }

    val onScanClick = {
        if (isScanning) {
            // مسح جارٍ — تجاهل الضغطات المكررة.
        } else if (hasAnyMediaStorePermission(context)) {
            // إذن ممنوح (ولو جزئياً): امسح ما مُنح، ولا تطلب الإذن مجدداً.
            viewModel.runMediaStoreScan(context)
        } else {
            permissionLauncher.launch(
                mediaStorePermissionsForSdk(Build.VERSION.SDK_INT)
            )
        }
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("media_store_scan_section")
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "مسح الجهاز",
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                // المسح أداة ثانوية بجانب محتوى المكتبة — زر
                // محدّد لا ممتلئ حتى لا ينافس التشغيل.
                OutlinedButton(
                    onClick = onScanClick,
                    enabled = !isScanning,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("media_store_scan_button")
                ) {
                    if (isScanning) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("جارٍ المسح…", style = MaterialTheme.typography.labelLarge)
                    } else {
                        Text("مسح", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            when (val state = scanState) {
                is MediaStoreScanState.Done -> {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // الجولة 16 (15): النص من بانٍ نقي —
                        // بلوغ حدّ 10,000 يُعلَن بالنوع والعدد.
                        Text(
                            text = mediaStoreScanResultText(state),
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("media_store_scan_result")
                        )
                        IconButton(
                            onClick = { viewModel.clearMediaStoreScanResult() },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "إخفاء النتيجة",
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    // منح جزئي (F4): وضّح النوع الذي لم يُمسح، واعرض منح إذنه.
                    if (!state.audioScanned || !state.videoScanned) {
                        val deniedKinds = listOfNotNull(
                            "الصوت".takeIf { !state.audioScanned },
                            "الفيديو".takeIf { !state.videoScanned }
                        ).joinToString(" و")
                        // الرفض النهائي: الإذن المرفوض نهائياً لا يعمل معه
                        // إعادة الطلب (النظام يتجاهلها بصمت)، فيُفتح
                        // الإعدادات بدلاً منه.
                        val deniedPerms = listOfNotNull(
                            permissionForKind(Build.VERSION.SDK_INT, true)
                                .takeIf { !state.audioScanned },
                            permissionForKind(Build.VERSION.SDK_INT, false)
                                .takeIf { !state.videoScanned }
                        )
                        val permanentlyDenied =
                            deniedPerms.all { isPermanentlyDenied(context, it) }
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "لم يُمسح $deniedKinds — الإذن غير ممنوح.",
                                color = MaterialTheme.colorScheme.onSurface,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                modifier = Modifier.heightIn(min = 48.dp),
                                onClick = {
                                    if (permanentlyDenied) {
                                        openAppSettings(context)
                                    } else {
                                        permissionLauncher.launch(
                                            mediaStorePermissionsForSdk(Build.VERSION.SDK_INT)
                                        )
                                    }
                                }
                            ) {
                                Text(
                                    if (permanentlyDenied) "فتح إعدادات التطبيق"
                                    else "منح الإذن",
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                    // 112: نوع مُنح إذنه وفشل استعلامه —
                    // صفّ صريح كصفّ غير الممنوح أعلاه، فلا
                    // تدّعي النتيجة اكتمالاً؛ زرّه إعادة
                    // المسح لا منح إذن (الإذن ممنوح أصلاً).
                    if (state.audioQueryFailed ||
                        state.videoQueryFailed
                    ) {
                        val failedKinds = listOfNotNull(
                            "الصوت".takeIf {
                                state.audioQueryFailed
                            },
                            "الفيديو".takeIf {
                                state.videoQueryFailed
                            }
                        ).joinToString(" و")
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag(
                                    "media_store_query_failed_row"
                                ),
                            verticalAlignment =
                                Alignment.CenterVertically
                        ) {
                            Text(
                                text = "لم يُمسح $failedKinds — " +
                                    "تعذّر استعلامه في هذا " +
                                    "المسح، فالنتيجة جزئية.",
                                color = MaterialTheme
                                    .colorScheme.onSurface,
                                style = MaterialTheme
                                    .typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag(
                                        "media_store_rescan_button"
                                    ),
                                onClick = { onScanClick() }
                            ) {
                                Text(
                                    "إعادة المسح",
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                    // الجولة 20 (حزمة D): منح بصري جزئي —
                    // زر يعيد طلب الإذن فيعرض النظام توسيع
                    // الاختيار أو منح الكل.
                    if (state.videoPartial) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "الفيديو بمنح جزئي — المختار فقط يُمسح.",
                                color = MaterialTheme.colorScheme.onSurface,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = {
                                    permissionLauncher.launch(
                                        mediaStorePermissionsForSdk(
                                            Build.VERSION.SDK_INT
                                        )
                                    )
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag(
                                        "media_store_expand_selection"
                                    )
                            ) {
                                Text(
                                    "توسيع الاختيار",
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
                MediaStoreScanState.PermissionDenied -> {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "يلزم إذن الوصول إلى ملفات الوسائط لمسح الجهاز.",
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        // الرفض النهائي لكل الأذونات: إعادة الطلب لا تعمل
                        // (النظام يتجاهلها بصمت)، فيُفتح الإعدادات بدلاً
                        // منه؛ وإلا يُعاد الطلب كالمعتاد.
                        val permanentlyDenied = mediaStorePermissionsForSdk(Build.VERSION.SDK_INT)
                            .all { isPermanentlyDenied(context, it) }
                        TextButton(
                            modifier = Modifier.heightIn(min = 48.dp),
                            onClick = {
                                if (permanentlyDenied) {
                                    openAppSettings(context)
                                } else {
                                    onScanClick()
                                }
                            }
                        ) {
                            Text(
                                if (permanentlyDenied) "فتح إعدادات التطبيق"
                                else "منح الإذن",
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
                is MediaStoreScanState.Failed -> {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "تعذّر المسح — حاول مرة أخرى.",
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                else -> {
                    // Idle / Scanning: لا سطر نتيجة.
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "يعرض ما فهرسه النظام فقط؛ ملفات ‎.nomedia‎ أو صيغ غير معروفة قد لا تظهر — استخدم «استيراد من الهاتف».",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelSmall
            )
        }
    }
}

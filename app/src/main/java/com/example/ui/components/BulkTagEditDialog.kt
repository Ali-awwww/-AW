package com.example.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.media.BulkLibraryTagEdit
import com.example.media.BulkTagOutcome
import com.example.media.MediaType
import com.example.media.bulkEditFromFields
import com.example.media.bulkTagOutcomeMessage

/**
 * الجولة 22 (حزمة C، خطة التفوق 4) — حوار تحرير
 * الوسوم الجماعي: الشخص و/أو الألبوم (الصوت) للمحدد
 * كله، وكل حقل بمفتاح «عيّنه» فغير المفعَّل لا
 * يُمسّ وحقل مفعَّل فارغ مسح صريح. التأكيد يعرض
 * العدد في العنوان وزر التطبيق معاً قبل أي تنفيذ.
 * العنوان لا يُحرَّر جماعياً أبداً. التحرير لبيانات
 * المكتبة وحدها كما تحرير العنصر الواحد.
 */
@Composable
fun BulkTagEditDialog(
    count: Int,
    mediaType: MediaType,
    onDismiss: () -> Unit,
    onApply: (BulkLibraryTagEdit) -> Unit
) {
    // الجولة 34 (حزمة ج، عيب كونان): المفتاحان
    // معطّلان عند الفتح — الشخص كان مفعَّلاً فارغاً
    // فالمفعَّل الفارغ مسح صريح، ونقرة تطبيق واحدة
    // (أو تعيين الألبوم وحده) تمسح الشخص من المحدد
    // كله. التطبيق معطّل حتى يفعّل المستخدم حقلاً.
    var setArtist by remember { mutableStateOf(false) }
    var artist by remember { mutableStateOf("") }
    var setAlbum by remember { mutableStateOf(false) }
    var album by remember { mutableStateOf("") }
    val isVideo = mediaType == MediaType.VIDEO
    val canApply = setArtist || (setAlbum && !isVideo)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                "تحرير وسوم $count مقطع",
                style = MaterialTheme.typography.titleMedium
            )
        },
        text = {
            BulkTagEditFields(
                count = count,
                mediaType = mediaType,
                setArtist = setArtist,
                onSetArtist = { setArtist = it },
                artist = artist,
                onArtist = { artist = it },
                setAlbum = setAlbum,
                onSetAlbum = { setAlbum = it },
                album = album,
                onAlbum = { album = it }
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onApply(
                        bulkEditFromFields(
                            setArtist, artist,
                            setAlbum, album, mediaType
                        )
                    )
                },
                enabled = canApply,
                modifier = Modifier.heightIn(min = 48.dp).testTag("bulk_tags_apply")
            ) {
                Text("تطبيق على $count")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss,
modifier = Modifier.heightIn(min = 48.dp)
) {
                Text("إلغاء")
            }
        }
    )
}

/**
 * حقول الحوار وحدها (منفصلة عن نافذته لاختبارها):
 * سطر العدد، ومفتاح وحقل لكل من الشخص والألبوم
 * (الألبوم صوتي فقط).
 */
@Composable
internal fun BulkTagEditFields(
    count: Int,
    mediaType: MediaType,
    setArtist: Boolean,
    onSetArtist: (Boolean) -> Unit,
    artist: String,
    onArtist: (String) -> Unit,
    setAlbum: Boolean,
    onSetAlbum: (Boolean) -> Unit,
    album: String,
    onAlbum: (String) -> Unit
) {
    val isVideo = mediaType == MediaType.VIDEO
    Column {
        Text(
            text = "سيُطبَّق على $count مقطع محدد",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag("bulk_tags_count")
        )
        Spacer(modifier = Modifier.height(8.dp))
        // الجولة 29 (حزمة E): الصف كله يبدّل لا مربع
        // الاختيار وحده — نقر النص كان بلا أثر.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .toggleable(
                    value = setArtist,
                    role = Role.Checkbox,
                    onValueChange = onSetArtist
                )
        ) {
            Checkbox(
                checked = setArtist,
                onCheckedChange = null,
                modifier = Modifier.testTag("bulk_tags_set_artist")
            )
            Text(
                "تعيين الشخص / الفنان",
                style = MaterialTheme.typography.bodyMedium
            )
        }
        OutlinedTextField(
            value = artist,
            onValueChange = onArtist,
            enabled = setArtist,
            label = { Text("الشخص / الفنان") },
            supportingText = {
                Text("فارغ = مسح الشخص من المحدد كله")
            },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("bulk_tags_artist")
        )
        if (!isVideo) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .toggleable(
                        value = setAlbum,
                        role = Role.Checkbox,
                        onValueChange = onSetAlbum
                    )
            ) {
                Checkbox(
                    checked = setAlbum,
                    onCheckedChange = null,
                    modifier = Modifier.testTag("bulk_tags_set_album")
                )
                Text(
                    "تعيين الألبوم / السلسلة",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            OutlinedTextField(
                value = album,
                onValueChange = onAlbum,
                enabled = setAlbum,
                label = { Text("الألبوم / السلسلة") },
                supportingText = {
                    Text("فارغ = مسح الألبوم من المحدد كله")
                },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("bulk_tags_album")
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = "يُحفَظ في مكتبة التطبيق وقوائمه فقط، " +
                "ولا يُغيّر وسوم الملفات نفسها، ويصمد " +
                "بعد إعادة مسح الجهاز.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * شريط التحديد المتعدد: العدد المحدد وإجراءاته
 * (تحرير جماعي، إعادة للأصلية، تحديد الكل/إلغاء).
 * أزراره معطلة أثناء عملية وسوم جارية فلا عمليتان
 * متداخلتان على المكتبة نفسها.
 */
@Composable
fun BulkSelectionBar(
    selectedCount: Int,
    busy: Boolean,
    onSelectAll: () -> Unit,
    onBulkEdit: () -> Unit,
    onResetOriginal: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.large,
        modifier = modifier
            .fillMaxWidth()
            .testTag("bulk_selection_bar")
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = if (busy) {
                    "جارٍ تنفيذ عملية الوسوم في الخلفية…"
                } else {
                    "محدد: $selectedCount مقطع"
                },
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.testTag("bulk_selection_count")
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.horizontalScroll(
                    rememberScrollState()
                )
            ) {
                // الجولة 29 (حزمة E): لون الحاوية الافتراضي
                // secondaryContainer يذوب في سطح الشريط
                // نفسه فلا يبدو زراً (لقطة «بعد»).
                FilledTonalButton(
                    onClick = onBulkEdit,
                    enabled = !busy && selectedCount > 0,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme
                            .surfaceContainerHighest,
                        contentColor = MaterialTheme.colorScheme
                            .onSurface
                    ),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("bulk_selection_edit")
                ) {
                    Text("تحرير الوسوم")
                }
                OutlinedButton(
                    onClick = onResetOriginal,
                    enabled = !busy && selectedCount > 0,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("bulk_selection_reset")
                ) {
                    Text("إعادة للوسوم الأصلية")
                }
                OutlinedButton(
                    onClick = onSelectAll,
                    enabled = !busy,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("bulk_selection_all")
                ) {
                    Text("تحديد الكل")
                }
                TextButton(
                    onClick = onCancel,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("bulk_selection_cancel")
                ) {
                    Text("إلغاء التحديد")
                }
            }
        }
    }
}

/**
 * شريط نتيجة آخر عملية وسوم جماعية: أعدادها
 * الصادقة وزر تراجع ما دامت لقطتها موجودة.
 */
@Composable
fun BulkTagOutcomeBar(
    outcome: BulkTagOutcome,
    busy: Boolean,
    onUndo: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.large,
        modifier = modifier
            .fillMaxWidth()
            .testTag("bulk_tag_outcome_bar")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(
                horizontal = 12.dp, vertical = 6.dp
            )
        ) {
            Text(
                text = bulkTagOutcomeMessage(outcome),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .weight(1f)
                    .testTag("bulk_tag_outcome_text")
            )
            if (outcome.canUndo) {
                TextButton(
                    onClick = onUndo,
                    enabled = !busy,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("bulk_tag_undo")
                ) {
                    Text("تراجع")
                }
            }
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp).testTag("bulk_tag_outcome_dismiss")
            ) {
                Text("إغلاق")
            }
        }
    }
}

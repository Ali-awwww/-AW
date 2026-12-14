package com.example.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.media.LibraryTagEdit
import com.example.media.hasManualTags
import com.example.media.MediaItemData
import com.example.media.MediaType

/**
 * الجولة 20 (حزمة D، تدقيق 48) — حوار تحرير وسوم عنصر
 * مكتبة: عنوان، وللصوت فنان وألبوم، وللفيديو
 * وصف. يُفتح من قائمة خيارات العنصر في الفيديوهات
 * وقوائم التشغيل؛ الجولة 21: عنصر المسح يصله أيضاً
 * وتحريره وسوم يدوية تصمد بعد إعادة المسح. التحرير لبيانات المكتبة
 * وحدها — يُقال ذلك في الحوار، فلا وهم أن وسم الملف
 * نفسه تغيّر.
 */
@Composable
fun EditLibraryTagsDialog(
    item: MediaItemData,
    onDismiss: () -> Unit,
    onSave: (LibraryTagEdit) -> Unit,
    /**
     * الجولة 22 (حزمة C): «إعادة للوسوم الأصلية» —
     * يظهر فقط لعنصر محرَّر يدوياً فعلاً؛ المتصل
     * يؤكد وينفذ ويغلق.
     */
    onResetOriginal: (() -> Unit)? = null
) {
    var title by remember(item.id) { mutableStateOf(item.title) }
    var artist by remember(item.id) { mutableStateOf(item.artist) }
    var album by remember(item.id) { mutableStateOf(item.album) }
    var description by remember(item.id) {
        mutableStateOf(item.artistOrDesc)
    }
    val isVideo = item.mediaType == MediaType.VIDEO
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                "تحرير العنوان والوسوم",
                style = MaterialTheme.typography.titleMedium
            )
        },
        text = {
            Column {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("العنوان") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("edit_tags_title")
                )
                Spacer(modifier = Modifier.height(10.dp))
                if (isVideo) {
                    OutlinedTextField(
                        value = description,
                        onValueChange = { description = it },
                        label = { Text("الوصف") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("edit_tags_description")
                    )
                } else {
                    OutlinedTextField(
                        value = artist,
                        onValueChange = { artist = it },
                        label = { Text("الفنان / الشخص") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("edit_tags_artist")
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = album,
                        onValueChange = { album = it },
                        label = { Text("الألبوم / السلسلة") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("edit_tags_album")
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "يُحفَظ في مكتبة التطبيق وقوائمه فقط، " +
                        "ولا يُغيّر وسوم الملف نفسه.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (onResetOriginal != null && hasManualTags(item)) {
                    Spacer(modifier = Modifier.height(6.dp))
                    TextButton(
                        onClick = onResetOriginal,
                        modifier = Modifier.heightIn(min = 48.dp)
                            .testTag("edit_tags_reset_original")
                    ) {
                        Text("إعادة للوسوم الأصلية")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        LibraryTagEdit(
                            title = title,
                            artist = artist,
                            album = album,
                            description = description
                        )
                    )
                },
                enabled = title.isNotBlank(),
                modifier = Modifier.heightIn(min = 48.dp).testTag("edit_tags_save")
            ) {
                Text("حفظ")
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

package com.example.ui.components

import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.media.MediaPlayerViewModel
import com.example.media.mediaStoreAccess
import com.example.media.mediaStorePermissionsForSdk

/**
 * First-run frosted glass welcome card shown whenever the media library is empty.
 * Requests media permission if missing and immediately triggers MediaStore scanning.
 */
@Composable
fun EmptyLibraryGlassCard(
    viewModel: MediaPlayerViewModel,
    modifier: Modifier = Modifier,
    title: String = "مكتبتك جاهزة للمسح",
    subtitle: String = "امنح صلاحية الوصول للوسائط ليعثر التطبيق على ملفات الصوت والفيديو تلقائياً.",
    accentColor: Color = MaterialTheme.colorScheme.primary
) {
    val context = LocalContext.current
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    var access by remember { mutableStateOf(mediaStoreAccess(context)) }
    val hasMediaAccess = access.audio || access.video

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        val updated = mediaStoreAccess(context)
        access = updated
        if (updated.audio || updated.video) {
            viewModel.runMediaStoreScan(context)
            Toast.makeText(context, "بدأ مسح الملفات من جهازك…", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(context, "لم يتم منح صلاحية الوسائط بعد.", Toast.LENGTH_SHORT).show()
        }
    }

    val shape = RoundedCornerShape(22.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .shadow(8.dp, shape, clip = false)
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = if (isDark) {
                        listOf(
                            Color(0xFF162030).copy(alpha = 0.78f),
                            Color(0xFF101723).copy(alpha = 0.68f)
                        )
                    } else {
                        listOf(
                            Color.White.copy(alpha = 0.86f),
                            Color(0xFFEAF0F6).copy(alpha = 0.72f)
                        )
                    }
                ),
                shape
            )
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        accentColor.copy(alpha = 0.45f),
                        Color.White.copy(alpha = if (isDark) 0.08f else 0.65f)
                    )
                ),
                shape = shape
            )
            .padding(18.dp)
            .testTag("empty_library_glass_card")
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(accentColor.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (hasMediaAccess) Icons.Default.Refresh else Icons.Default.LibraryMusic,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(24.dp)
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = if (hasMediaAccess) "ابدأ مسح جهازك" else title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = if (hasMediaAccess) {
                    "الصلاحية مفعّلة. اضغط أدناه لجلب الصوتيات والفيديوهات إلى مكتبتك."
                } else {
                    subtitle
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = {
                    val latest = mediaStoreAccess(context)
                    access = latest
                    if (latest.audio || latest.video) {
                        viewModel.runMediaStoreScan(context)
                        Toast.makeText(context, "جارٍ مسح الملفات من جهازك…", Toast.LENGTH_SHORT).show()
                    } else {
                        permLauncher.launch(mediaStorePermissionsForSdk(Build.VERSION.SDK_INT))
                    }
                },
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = accentColor,
                    contentColor = Color(0xFF061B24)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("empty_library_scan_button")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = if (hasMediaAccess) Icons.Default.Refresh else Icons.Default.FolderOpen,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (hasMediaAccess) "مسح الملفات الآن" else "منح الصلاحية ومسح المكتبة",
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

package com.example.ui.screens

import android.net.Uri
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.media.ArtworkFetchState
import com.example.media.MediaPlayerViewModel
import com.example.media.describeExclusion
import com.example.media.relativePathFromDocId
import com.example.ui.components.ConfirmActionDialog
import com.example.ui.components.UpdateSection

/**
 * شاشة الإعدادات: تضم قسم «التحديثات» الذي يعرض الإصدار الحالي
 * وزر التحقق اليدوي من وجود تحديث، وقسم «ذاكرة الغلاف»
 * (v1.0.17، البندان 253/254).
 */
@Composable
fun SettingsScreen(
    viewModel: MediaPlayerViewModel,
    headerNotice: (@Composable () -> Unit)? = null
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        headerNotice?.invoke()
        Text(
            text = "الإعدادات",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )
        UpdateSection()
        ArtworkCacheSection(viewModel = viewModel)
        ExclusionsSection(viewModel = viewModel)
        Spacer(modifier = Modifier.height(8.dp))
    }
}

/**
 * v1.0.17 (253/254) — قسم «ذاكرة الغلاف»: إجراءان يدويان
 * فقط، بلا أي تشغيل تلقائي.
 *
 * - «جلب الأغلفة المفقودة»: تمريرة خلفية محدودة (500 عنصر
 *   كحدّ) تستخرج الغلاف المضمّن — أو `folder.jpg`/`cover.jpg`
 *   المجاور — للصوت بلا غلاف (ممسوح بلا معرّف ألبوم، أو ملف
 *   غلافه مفقود).
 * - «مسح ذاكرة الغلاف»: يحذف ملفات `<cacheDir>/artwork/`
 *   فقط ويمسح روابطها — أبداً قوائم التشغيل أو السجل أو
 *   بيانات المكتبة؛ ويُؤكَّد بالحوار المشترك أولاً.
 *
 * التخطيط (حارس التفاف النص): الأزرار بعرض كامل في عمود —
 * لا صفّ يضغط نصاً وزراً معاً، ولا عرض ثابت على أي حاوية
 * نص، ولا `maxLines = 1` على الوصف.
 */
@Composable
private fun ArtworkCacheSection(viewModel: MediaPlayerViewModel) {
    val context = LocalContext.current
    val fetchState by viewModel.artworkFetchState.collectAsState()
    val clearedCount by viewModel.artworkCacheClearedCount.collectAsState()
    var showClearConfirm by remember { mutableStateOf(false) }

    if (showClearConfirm) {
        ConfirmActionDialog(
            title = "مسح ذاكرة الغلاف؟",
            text = "ستُحذف صور الأغلفة ومصغّرات الفيديو المحفوظة فقط — قوائم التشغيل والسجل والمكتبة لا تُمسّ. مصغّرات الفيديو تُعاد عند العرض، وأغلفة الصوت عبر «جلب الأغلفة المفقودة».",
            confirmLabel = "مسح",
            onConfirm = {
                viewModel.clearArtworkCache(context)
                showClearConfirm = false
            },
            onDismiss = { showClearConfirm = false }
        )
    }

    Column(modifier = Modifier.testTag("artwork_cache_section")) {
        Text(
            text = "ذاكرة الغلاف",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(8.dp))
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant
            )
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "أغلفة المقاطع ومصغّرات الفيديو محفوظة في ذاكرة مؤقتة داخل التطبيق. إن ظهر غلاف قديم بعد إعادة وسم ملف، أو بقي مقطع بلا غلاف بعد المسح، فالإجراءان أدناه يصلحان ذلك دون مسح أي بيانات أخرى.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = { viewModel.fetchMissingArtwork(context) },
                    enabled = fetchState != ArtworkFetchState.Running,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("fetch_missing_artwork_button")
                ) {
                    Text("جلب الأغلفة المفقودة")
                }
                when (val state = fetchState) {
                    is ArtworkFetchState.Running -> {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "جارٍ جلب الأغلفة…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    is ArtworkFetchState.Done -> {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = if (state.remaining > 0) {
                                "تم جلب ${state.fetched} غلافاً من أصل ${state.examined} — وبقي ${state.remaining} مرشحاً، أعد المحاولة لجلب الباقي."
                            } else if (state.fetched > 0) {
                                "تم جلب ${state.fetched} غلافاً من أصل ${state.examined}."
                            } else {
                                "لا أغلفة مفقودة — كل المقاطع الصوتية بغلاف أو بلا مصدر غلاف."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    ArtworkFetchState.Idle -> {
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { showClearConfirm = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("clear_artwork_cache_button")
                ) {
                    Text("مسح ذاكرة الغلاف")
                }
                if (clearedCount != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "تم مسح $clearedCount ملف غلاف — ستُعاد مصغّرات الفيديو عند العرض، وأغلفة الصوت عبر «جلب الأغلفة المفقودة».",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/**
 * v1.0.18 (527) — قسم «المجلدات والمقاطع المستبعَدة»:
 * قائمة الاستبعاد القابلة للعكس (نموذج BlackPlayer
 * «Blacklist Folders and Tracks»).
 *
 * - «استبعاد مجلد…» يفتح منتقي المجلدات (OpenDocumentTree)
 *   فيُحفَظ مساره النسبي قيداً؛ الاستبعاد من قائمة عنصر
 *   («استبعاد من المكتبة» / «استبعاد المجلد») يضيف القيد
 *   نفسه من شاشتي الموسيقى والفيديو.
 * - العنصر المستبعَد يغادر المكتبة فقط — قوائم التشغيل
 *   والسجل يبقيان، ولا يُحذَف أي ملف أبداً.
 * - «رفع الاستبعاد» يرفع القيد؛ العنصر يعود في المسح
 *   التالي (لا إعادة مسح تلقائية).
 *
 * التخطيط (حارس التفاف النص): الأزرار بعرض كامل في عمود،
 * وصفوف القائمة بنص ذي وزن مرن (`weight(1f, fill = false)`)
 * + زر صغير — لا نص في صف بلا وزن.
 */
@Composable
private fun ExclusionsSection(viewModel: MediaPlayerViewModel) {
    val context = LocalContext.current
    val exclusions by viewModel.exclusions.collectAsState()

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri: Uri? ->
        treeUri?.let {
            val relativePath = relativePathFromDocId(DocumentsContract.getTreeDocumentId(it))
            if (relativePath != null) {
                viewModel.excludeFolder(relativePath, context)
                Toast.makeText(context, "تم استبعاد المجلد من المكتبة", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, "تعذّر تحديد هذا المجلد", Toast.LENGTH_SHORT).show()
            }
        }
    }

    Column(modifier = Modifier.testTag("exclusions_section")) {
        Text(
            text = "المجلدات والمقاطع المستبعَدة",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(8.dp))
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant
            )
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "المجلدات والمقاطع هنا لا تدخل المكتبة في المسح أو الدمج — وتبقى قوائم التشغيل والسجل كما هي، ولا يُحذف أي ملف. رفع الاستبعاد يعيد العنصر في المسح التالي.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Button(
                    onClick = { folderPickerLauncher.launch(null) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("exclude_folder_button")
                ) {
                    Text("استبعاد مجلد…")
                }
                if (exclusions.isEmpty()) {
                    Text(
                        text = "لا مجلدات أو مقاطع مستبعَدة.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    exclusions.sorted().forEach { entry ->
                        val (kind, display) = describeExclusion(entry)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.weight(1f, fill = false)) {
                                Text(
                                    text = display,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Text(
                                    text = kind,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TextButton(
                                onClick = {
                                    viewModel.removeExclusion(entry)
                                    Toast.makeText(context, "تم رفع الاستبعاد — أعد المسح ليعيد العنصر", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.testTag("remove_exclusion_button")
                            ) {
                                Text("رفع الاستبعاد")
                            }
                        }
                    }
                }
            }
        }
    }
}

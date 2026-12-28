package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.media.AppBackup
import com.example.media.ArtworkFetchState
import com.example.media.MediaPlayerViewModel
import com.example.media.PLAYBACK_SPEED_OPTIONS
import com.example.media.PlaybackManager
import com.example.media.describeExclusion
import com.example.media.folderExclusionKey
import com.example.media.relativePathFromDocId
import com.example.ui.components.ConfirmActionDialog
import com.example.ui.components.MediaStoreScanSection
import com.example.throwApprovedTestCrash
import com.example.ui.components.UpdateSection

/**
 * شاشة الإعدادات مرتبة بمجموعات حسب مهمة التطبيق
 * (تحميل/استماع/تشغيل — علي 2026-12-12): «المكتبة»
 * (مسح الجهاز، المستبعَدات، ذاكرة الغلاف)، «التشغيل
 * والتحميل في الخلفية» (حماية البطارية)، «التطبيق»
 * (التحديثات وتطبيقاتنا). لا إعداد حقيقي حُذف — نُقل
 * مسح الجهاز وحماية الخلفية وتطبيقاتنا من الترويسات
 * والتنقل السفلي إلى هنا.
 */
@Composable
fun SettingsScreen(
    viewModel: MediaPlayerViewModel,
    headerNotice: (@Composable () -> Unit)? = null,
    onBack: () -> Unit = {},
    isBatteryProtected: Boolean = true,
    onOpenBackgroundShield: () -> Unit = {}
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        headerNotice?.invoke()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .size(48.dp)
                    .organizerGlass(
                        shape = CircleShape,
                        borderAlphaTop = 0.28f,
                        borderAlphaBottom = 0.08f,
                        fillAlphaTop = 0.14f,
                        elevation = 4.dp
                    )
                    .testTag("settings_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "رجوع",
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
            Column {
                Text(
                    text = "الإعدادات",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "إدارة المكتبة والتشغيل والتطبيق",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        SettingsGroupTitle("المكتبة")
        MediaStoreScanSection(viewModel = viewModel)
        ExclusionsSection(viewModel = viewModel)
        ArtworkCacheSection(viewModel = viewModel)
        BackupSection(viewModel = viewModel)
        VoiceprintSection(viewModel = viewModel)

        SettingsGroupTitle("التشغيل والتحميل في الخلفية")
        LinkDetectSettingsSection(viewModel = viewModel)
        PlaybackSettingsSection()
        NightSortSettingsSection()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .organizerGlass(
                    shape = RoundedCornerShape(22.dp),
                    borderAlphaTop = 0.24f,
                    borderAlphaBottom = 0.07f,
                    fillAlphaTop = 0.12f,
                    elevation = 4.dp
                )
                .padding(16.dp)
        ) {
            Text(
                text = if (isBatteryProtected) {
                    "حماية الخلفية مفعّلة — التشغيل والتحميل يستمران عند إغلاق الشاشة."
                } else {
                    "حماية الخلفية غير مفعّلة — قد يوقف النظام التشغيل أو التحميل عند إغلاق الشاشة."
                },
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedButton(
                onClick = onOpenBackgroundShield,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("background_shield_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Shield,
                    contentDescription = null
                )
                Spacer(modifier = Modifier.padding(horizontal = 4.dp))
                Text("حماية التشغيل والتحميل في الخلفية")
            }
        }

        SettingsGroupTitle("التطبيق")
        UpdateSection()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .organizerGlass(
                    shape = RoundedCornerShape(22.dp),
                    borderAlphaTop = 0.24f,
                    borderAlphaBottom = 0.07f,
                    fillAlphaTop = 0.12f,
                    elevation = 4.dp
                )
                .padding(16.dp)
        ) {
            Text(
                text = "بقية تطبيقاتنا في المعرض.",
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedButton(
                onClick = {
                    // الجولة 26 (حزمة E): بلا متصفح كان
                    // الزر ينهار بالتطبيق — رسالة صادقة
                    // بالرابط بدل الانهيار.
                    runCatching {
                        context.startActivity(
                            Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse(
                                    "https://apps-showcase.pages.dev"
                                )
                            ).apply {
                                addFlags(
                                    Intent.FLAG_ACTIVITY_NEW_TASK
                                )
                            }
                        )
                    }.onFailure {
                        Toast.makeText(
                            context,
                            "تعذّر فتح المتصفح — المعرض على " +
                                "apps-showcase.pages.dev",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("our_apps_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Apps,
                    contentDescription = null
                )
                Spacer(modifier = Modifier.padding(horizontal = 4.dp))
                Text("تطبيقاتنا")
            }
        }
        // 1.0.74 (طلب علي): كراش تجريبي معتمد — ينهار التطبيق
        // عمداً بضغطة صريحة لاختبار وصول تقرير الكراش إلى لوحة
        // مطور المعرض. التقرير يُحفظ قبل موت العملية ويُرسل عند
        // فتح التطبيق التالي.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .organizerGlass(
                    shape = RoundedCornerShape(22.dp),
                    borderAlphaTop = 0.24f,
                    borderAlphaBottom = 0.07f,
                    fillAlphaTop = 0.12f,
                    elevation = 4.dp
                )
                .padding(16.dp)
        ) {
            Text(
                text = "اختبار تقارير الكراش: الضغط على الزر ينهار " +
                    "التطبيق عمداً الآن، ويُرسل تقرير الكراش إلى " +
                    "لوحة المطور عند فتح التطبيق التالي.",
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedButton(
                onClick = { throwApprovedTestCrash() },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("approved_test_crash_button")
            ) {
                Text("كراش تجريبي معتمد")
            }
        }
        Spacer(modifier = Modifier.height(96.dp))
    }
}


/**
 * الجولة 27 (حزمة E): نص تأكيد الاستعادة بصدق كامل —
 * كان يعد «إن كان الملف غير صالح لن يتغير شيء إطلاقاً»
 * بينما فشل منتصف الكتابة قد يغيّر جزئياً (جولة 25).
 * الملف غير الصالح يُرفض قبل أي كتابة، وفشل أثناء
 * الاستعادة يُقال في الملخص بما تغيّر فعلاً.
 */
internal const val BACKUP_RESTORE_CONFIRM_TEXT: String =
    "ستُستبدل مكتبتك وقوائمك وإعداداتك الحالية بما في ملف النسخ. " +
        "ملف غير صالح يُرفض قبل أي تغيير، وإن فشلت الاستعادة " +
        "في منتصفها فقد تتغير بياناتك جزئياً ويقول الملخص ما حدث. " +
        "سجل حالات واتساب المحفوظة يُدمج مع سجلّك الحالي لا يُستبدل، " +
        "ونسخ أقدم بلا بعض الإعدادات يترك قيمك الحالية لها كما هي " +
        "ويقول الملخص ذلك. روابط الملفات الممنوحة (SAF) " +
        "قد تحتاج إعادة منح على هذا الهاتف."

/**
 * الجولة 27 (حزمة E): ملخص جلب الأغلفة بصدق — بلا أي
 * مرشح (مكتبة فارغة أو لا صوت) كان يدّعي «كل المقاطع
 * الصوتية بغلاف» وهو لا يعرف. درز نقي للاختبار.
 */
internal fun artworkFetchDoneText(
    fetched: Int,
    examined: Int,
    remaining: Int
): String = when {
    examined == 0 ->
        "لا مقاطع صوتية مرشحة لجلب غلاف — امسح جهازك أولاً " +
            "أو لا صوت في مكتبتك بعد."
    remaining > 0 ->
        "تم جلب $fetched غلافاً من أصل $examined — وبقي " +
            "$remaining مرشحاً، أعد المحاولة لجلب الباقي."
    fetched > 0 ->
        "تم جلب $fetched غلافاً من أصل $examined."
    else ->
        "لا أغلفة مفقودة — كل المقاطع الصوتية بغلاف أو بلا مصدر غلاف."
}

/**
 * الجولة 28 (حزمة E): استبعاد مجلد مستبعَد أصلاً كان
 * يقول «تم استبعاد المجلد» رغم أن الاستبعاد يعود بلا
 * فعل — الرسالة تقول الحقيقة. درز نقي للاختبار.
 */
internal fun excludeFolderToastText(
    alreadyExcluded: Boolean
): String = if (alreadyExcluded) {
    "هذا المجلد مستبعَد أصلاً"
} else {
    "تم استبعاد المجلد من المكتبة"
}

/**
 * فرز ليلي تلقائي: مغلق افتراضياً ولا يعمل إلا بتفعيل
 * صريح هنا أو في شاشة المنظّم؛ عند الشحن والواي فاي
 * فقط، وإيقافه يلغي العمل المجدول فوراً. تقرير صباحي
 * قصير واحد في شاشة المنظّم.
 */
@Composable
private fun NightSortSettingsSection() {
    val context = LocalContext.current
    var enabled by remember {
        mutableStateOf(
            com.example.media.NightSortStore(context).isEnabled()
        )
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .organizerGlass(
                shape = RoundedCornerShape(22.dp),
                borderAlphaTop = 0.24f,
                borderAlphaBottom = 0.07f,
                fillAlphaTop = 0.12f,
                elevation = 4.dp
            )
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "فرز ليلي تلقائي",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = if (enabled) {
                        "مفعّل: يفرز ليلاً عند الشحن والواي فاي فقط، " +
                            "وبيانات وصفية فقط ما لم تكن موافقة " +
                            "العينات مفتوحة. التقرير في شاشة المنظّم."
                    } else {
                        "مغلق افتراضياً: فعّله بنفسك إن أردت فرزاً " +
                            "ليلياً عند الشحن والواي فاي فقط."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = enabled,
                onCheckedChange = { value ->
                    enabled = value
                    com.example.media.NightSortScheduler
                        .setEnabled(context, value)
                },
                modifier = Modifier.testTag("settings_night_sort_switch")
            )
        }
    }
}

/** عنوان مجموعة إعدادات. */
@Composable
private fun SettingsGroupTitle(title: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, start = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary)
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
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
    // جولة 25 (حزمة E): جلب/مسح الأغلفة لا يعملان معاً.
    val clearing by viewModel.artworkCacheClearing.collectAsState()
    val clearFailed by viewModel.artworkCacheClearFailed
        .collectAsState()
    var showClearConfirm by remember { mutableStateOf(false) }

    if (showClearConfirm) {
        ConfirmActionDialog(
            title = "مسح ذاكرة الغلاف؟",
            text = "ستُحذف صور الأغلفة التلقائية ومصغّرات الفيديو المحفوظة فقط — الأغلفة التي اخترتها بنفسك تبقى، وقوائم التشغيل والسجل والمكتبة لا تُمسّ. مصغّرات الفيديو تُعاد عند العرض، وأغلفة الصوت عبر «جلب الأغلفة المفقودة».",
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
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .organizerGlass(
                    shape = RoundedCornerShape(22.dp),
                    borderAlphaTop = 0.24f,
                    borderAlphaBottom = 0.07f,
                    fillAlphaTop = 0.12f,
                    elevation = 4.dp
                )
                .padding(16.dp)
        ) {
            Text(
                    text = "الأغلفة ومصغّرات الفيديو محفوظة مؤقتاً داخل التطبيق.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = { viewModel.fetchMissingArtwork(context) },
                    enabled = fetchState != ArtworkFetchState.Running &&
                        !clearing,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("fetch_missing_artwork_button")
                ) {
                    Text("جلب الأغلفة المفقودة")
                }
                when (val state = fetchState) {
                    is ArtworkFetchState.Running -> {
                        Spacer(modifier = Modifier.height(8.dp))
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("artwork_fetch_progress")
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "جارٍ جلب الأغلفة في الخلفية…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    is ArtworkFetchState.Done -> {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = artworkFetchDoneText(
                                fetched = state.fetched,
                                examined = state.examined,
                                remaining = state.remaining
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    ArtworkFetchState.Failed -> {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "تعذّر جلب الأغلفة المفقودة — حاول مجدداً.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.testTag(
                                "artwork_fetch_failed_text"
                            )
                        )
                    }
                    ArtworkFetchState.Idle -> {
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { showClearConfirm = true },
                    enabled = fetchState !=
                        ArtworkFetchState.Running && !clearing,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("clear_artwork_cache_button")
                ) {
                    Text("مسح ذاكرة الغلاف")
                }
                if (clearing) {
                    Spacer(modifier = Modifier.height(8.dp))
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("artwork_clear_progress")
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "جارٍ مسح ذاكرة الغلاف في الخلفية…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (clearFailed && !clearing) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "تعذّر مسح ذاكرة الغلاف — حاول مجدداً.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag(
                            "artwork_clear_failed_text"
                        )
                    )
                }
                if (clearedCount != null && !clearing) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "تم مسح $clearedCount ملف غلاف.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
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
                // الجولة 28: مستبعَد أصلاً لا يُقال «تم».
                val already = folderExclusionKey(relativePath) in
                    exclusions
                if (!already) {
                    viewModel.excludeFolder(relativePath, context)
                }
                Toast.makeText(
                    context,
                    excludeFolderToastText(already),
                    Toast.LENGTH_SHORT
                ).show()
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
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .organizerGlass(
                    shape = RoundedCornerShape(22.dp),
                    borderAlphaTop = 0.24f,
                    borderAlphaBottom = 0.07f,
                    fillAlphaTop = 0.12f,
                    elevation = 4.dp
                )
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                    text = "المجلدات والمقاطع هنا لا تدخل المكتبة في المسح أو الدمج — وتبقى قوائم التشغيل والسجل كما هي، ولا يُحذف أي ملف. رفع الاستبعاد يعيد العنصر في المسح التالي.",
                    style = MaterialTheme.typography.bodyMedium
                )
                OutlinedButton(
                    onClick = { folderPickerLauncher.launch(null) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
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
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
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
                                    Toast.makeText(context, "تم رفع الاستبعاد — يعود العنصر في المسح التالي", Toast.LENGTH_LONG).show()
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("remove_exclusion_button")
                            ) {
                                Text("رفع الاستبعاد")
                            }
                        }
                    }
                }
        }
    }
}

/**
 * الجولة 12 (P0-9) — قسم «النسخ الاحتياطي»: تصدير ملف
 * واحد (إعدادات + قوائم + مكتبة + أغلفة يدوية) إلى مكان
 * يختاره المستخدم، واستعادته بعد تأكيد صريح لأنها
 * تستبدل الحالية. ملفات الوسائط نفسها لا تُنسخ، وروابط
 * SAF منحتها لا تنتقل — يُقال ذلك قبل الفعل وبعده في
 * ملخص النتيجة، لا فقدان صامت.
 */
@Composable
private fun BackupSection(viewModel: MediaPlayerViewModel) {
    val context = LocalContext.current
    val resultText by viewModel.backupResultText.collectAsState()
    val busy by viewModel.backupBusy.collectAsState()
    val backupProgress by viewModel.backupProgress.collectAsState()
    var pendingImportUri by remember { mutableStateOf<Uri?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        uri?.let { viewModel.exportBackup(it, context) }
    }
    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        // لا استعادة فورية: تأكيد أولاً لأنها تستبدل الحالية.
        pendingImportUri = uri
    }

    pendingImportUri?.let { uri ->
        ConfirmActionDialog(
            title = "استعادة النسخ الاحتياطي؟",
            text = BACKUP_RESTORE_CONFIRM_TEXT,
            confirmLabel = "استعادة",
            onConfirm = {
                viewModel.importBackup(uri, context)
                pendingImportUri = null
            },
            onDismiss = { pendingImportUri = null }
        )
    }

    Column(modifier = Modifier.testTag("backup_section")) {
        Text(
            text = "النسخ الاحتياطي",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(8.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .organizerGlass(
                    shape = RoundedCornerShape(22.dp),
                    borderAlphaTop = 0.24f,
                    borderAlphaBottom = 0.07f,
                    fillAlphaTop = 0.12f,
                    elevation = 4.dp
                )
                .padding(16.dp)
        ) {
            Text(
                    text = "ملف واحد يحفظ إعداداتك (ومنها سرعة التشغيل وإبقاء الشاشة " +
                        "مضيئة ووضع التكرار وإعدادات الترجمة) وقوائمك ومكتبتك " +
                        "وعدّادات تشغيلك وأغلفتك اليدوية وسجل حالات واتساب المحفوظة " +
                        "لتنقلها لهاتف آخر. ملفات الوسائط نفسها لا تُنسخ — بياناتها " +
                        "وروابطها فقط، وعلى الهاتف الجديد أعد مسح الجهاز لربطها.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = {
                        exportLauncher.launch(
                            AppBackup.backupFileName(
                                System.currentTimeMillis()
                            )
                        )
                    },
                    enabled = !busy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("export_backup_button")
                ) {
                    Text("تصدير نسخ احتياطي")
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        importLauncher.launch(
                            arrayOf("application/json", "application/octet-stream", "*/*")
                        )
                    },
                    enabled = !busy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("import_backup_button")
                ) {
                    Text("استعادة نسخ احتياطي")
                }
                if (busy) {
                    Spacer(modifier = Modifier.height(12.dp))
                    // جولة 25: تقدم محدد بنسبة حقيقية من
                    // مهمة الخلفية، لا مؤشر مجهول.
                    val fraction = backupProgress
                    if (fraction != null) {
                        LinearProgressIndicator(
                            progress = {
                                fraction.coerceIn(0f, 1f)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("backup_busy_indicator")
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("backup_busy_indicator")
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = if (fraction != null) {
                            "جارٍ العمل على النسخ الاحتياطي" +
                                " في الخلفية… " +
                                "${(fraction * 100).toInt()}%"
                        } else {
                            "جارٍ العمل على النسخ الاحتياطي في الخلفية…"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                // الجولة 26 (حزمة E): ملخص عملية سابقة لا
                // يُعرض تحت تقدم عملية جديدة كأنه نتيجتها،
                // ويُخفى بعد قراءته بزر صريح.
                if (!busy) resultText?.let { text ->
                    Spacer(modifier = Modifier.height(8.dp))
                    // ملخص طويل مهم: قابل للتحديد والنسخ.
                    SelectionContainer {
                        Text(
                            text = text,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("backup_result_text")
                        )
                    }
                    TextButton(
                        onClick = { viewModel.clearBackupResultText() },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("backup_result_dismiss_button")
                    ) {
                        Text("إخفاء الملخص")
                    }
                }
        }
    }
}

/**
 * الجولة 32 (حزمة E): نص قسم البصمات بصدق — سجلات
 * فشل فقط كانت تُعرض «لا بصمات صوت بعد» كأن لم يُمسح
 * شيء، وبصمات ناجحة مع فشل صامت عن الفشل. درز نقي.
 */
internal fun voiceprintSectionText(
    embedded: Int?,
    failed: Int,
    engineAvailable: Boolean?
): String = when {
    engineAvailable == false ->
        "فرز «مجلد الشخص» ببصمة الصوت غير متاح على " +
            "هذا الجهاز — الفرز بالاسم والقناة والصورة " +
            "يعمل كالمعتاد."
    embedded == null ->
        "بصمات صوت لفرز «مجلد الشخص» تُحسب على " +
            "جهازك فقط بلا إنترنت، ولا تدخل النسخ " +
            "الاحتياطي ولا تُشارك أبداً."
    embedded == 0 && failed > 0 ->
        "لا بصمات صوت ناجحة بعد — $failed محاولة فشلت " +
            "(تعذّر فكّ الصوت ونحوه). امسح مكتبتك من قسم " +
            "«مجلد الشخص» لإعادة المحاولة، أو احذف " +
            "سجلات الفشل من هنا."
    embedded == 0 ->
        "لا بصمات صوت بعد. امسح مكتبتك من قسم " +
            "«مجلد الشخص» لتجميع مقاطع كل شخص بصوته. " +
            "البصمات على جهازك فقط ولا تدخل النسخ " +
            "الاحتياطي."
    failed > 0 ->
        "$embedded بصمة صوت محفوظة على هذا الهاتف " +
            "فقط — لا إنترنت ولا نسخ احتياطي ولا مشاركة. " +
            "و$failed محاولة فشلت لا تدخل الفرز."
    else ->
        "$embedded بصمة صوت محفوظة على هذا الهاتف " +
            "فقط — لا إنترنت ولا نسخ احتياطي ولا مشاركة."
}

/**
 * الجولة 13 (حزمة A) — بصمات صوت المتحدث في الإعدادات:
 * عددها وحذفها الكامل. البصمات محلية فقط على الجهاز،
 * مستثناة من النسخ الاحتياطي والمشاركة، وحذفها لا يمسّ
 * المكتبة ولا أسماء الألبومات وقرارات النقل.
 */
@Composable
private fun VoiceprintSection(viewModel: MediaPlayerViewModel) {
    val voiceprints by viewModel.voiceprints.collectAsState()
    val engineAvailable by viewModel.voiceprintEngineAvailable.collectAsState()
    val deleteFailed by viewModel.voiceprintDeleteFailed
        .collectAsState()
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { viewModel.ensureVoiceprintsLoaded() }

    if (confirmDelete) {
        ConfirmActionDialog(
            title = "حذف بصمات الصوت؟",
            text = "ستُحذف كل بصمات صوت المتحدث وسجلات محاولاتها " +
                "الفاشلة من هذا الهاتف. مكتبتك " +
                "وأسماء ألبوماتك وقرارات النقل تبقى، ويمكنك إعادة " +
                "المسح من قسم «مجلد الشخص» متى شئت.",
            confirmLabel = "حذف البصمات",
            onConfirm = {
                viewModel.deleteAllVoiceprints()
                confirmDelete = false
            },
            onDismiss = { confirmDelete = false }
        )
    }

    Column(modifier = Modifier.testTag("voiceprint_section")) {
        Text(
            text = "بصمات صوت المتحدث",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(8.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .organizerGlass(
                    shape = RoundedCornerShape(22.dp),
                    borderAlphaTop = 0.24f,
                    borderAlphaBottom = 0.07f,
                    fillAlphaTop = 0.12f,
                    elevation = 4.dp
                )
                .padding(16.dp)
        ) {
            val embedded = voiceprints?.values
                    ?.count { it.embedding != null }
                val failed = voiceprints?.values
                    ?.count { it.embedding == null } ?: 0
                Text(
                    text = voiceprintSectionText(
                        embedded = embedded,
                        failed = failed,
                        engineAvailable = engineAvailable
                    ),
                    style = MaterialTheme.typography.bodyMedium
                )
                if (deleteFailed) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "تعذّر حذف بصمات الصوت — لم يُحذف شيء، حاول مجدداً.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag(
                            "voiceprint_delete_failed_text"
                        )
                    )
                }
                // الجولة 32 (حزمة E): سجلات فشل وحدها
                // كانت بلا زر حذف — طريق مسدود لمسحها.
                if ((embedded ?: 0) + failed > 0) {
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = { confirmDelete = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                        .testTag("delete_voiceprints_button")
                    ) {
                        Text("حذف بصمات الصوت")
                    }
                }
        }
    }
}

/**
 * دفعة 5 (طلب علي: يعرف التطبيق روابط الفيديو/الصوت
 * بمجرد الدخول له) — إعداد فحص الحافظة التلقائي عند
 * دخول التطبيق/عودته للواجهة. إيقافه يمنع قراءة
 * الحافظة أصلاً؛ المشاركة الصريحة إلى التطبيق تبقى
 * ببطاقتها لأنها فعل مقصود لا فحص تلقائي.
 */
@Composable
private fun LinkDetectSettingsSection(viewModel: MediaPlayerViewModel) {
    val enabled by viewModel.linkAutoDetectEnabled.collectAsState()

    Column(modifier = Modifier.testTag("link_detect_settings_section")) {
        Text(
            text = "التعرّف على الروابط",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(8.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .organizerGlass(
                    shape = RoundedCornerShape(22.dp),
                    borderAlphaTop = 0.24f,
                    borderAlphaBottom = 0.07f,
                    fillAlphaTop = 0.12f,
                    elevation = 4.dp
                )
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .toggleable(
                        value = enabled,
                        role = Role.Switch,
                        onValueChange = { value ->
                            viewModel.setLinkAutoDetectEnabled(value)
                        }
                    )
                    .testTag("link_auto_detect_row"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "فحص الحافظة عند فتح التطبيق",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "إن نسخت رابط فيديو أو صوت ثم فتحت " +
                            "التطبيق ظهرت بطاقة تحميل/تجاهل. " +
                            "لا يُقرأ شيء في الخلفية ولا يُرسَل " +
                            "شيء قبل ضغط تحميل.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = enabled,
                    onCheckedChange = null,
                    modifier = Modifier.testTag("link_auto_detect_switch")
                )
            }
        }
    }
}

/**
 * الجولة 16 (حزمة C، تدقيق 52) — إعدادات تشغيل في
 * الإعدادات أخيراً: سرعة التشغيل (نفس خيارات المشغّلين،
 * تُطبَّق فوراً وتُحفَظ للإقلاع التالي) وإبقاء الشاشة
 * مضيئة أثناء تشغيل فيديو. لا إعداد وهمي: كلاهما موصول
 * بـ [PlaybackManager] مباشرة.
 */
@Composable
private fun PlaybackSettingsSection() {
    val speed by PlaybackManager.playbackSpeed.collectAsState()
    val keepScreenOn by PlaybackManager.keepScreenOn.collectAsState()

    Column(modifier = Modifier.testTag("playback_settings_section")) {
        Text(
            text = "إعدادات التشغيل",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(8.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .organizerGlass(
                    shape = RoundedCornerShape(22.dp),
                    borderAlphaTop = 0.24f,
                    borderAlphaBottom = 0.07f,
                    fillAlphaTop = 0.12f,
                    elevation = 4.dp
                )
                .padding(16.dp)
        ) {
            Text(
                    text = "سرعة التشغيل",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "تُطبَّق فوراً على الصوت والفيديو وتبقى بعد إغلاق التطبيق.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
                PLAYBACK_SPEED_OPTIONS.chunked(3).forEach { rowSpeeds ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowSpeeds.forEach { option ->
                            val selected = speed == option
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    PlaybackManager.setPlaybackSpeed(option)
                                },
                                label = {
                                    Text(
                                        text = if (option == 1.0f) {
                                            "1x عادية"
                                        } else {
                                            "${option}x"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (selected) {
                                            FontWeight.Bold
                                        } else {
                                            FontWeight.Medium
                                        }
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = Color.White.copy(alpha = 0.06f),
                                    labelColor = MaterialTheme
                                        .colorScheme.onSurfaceVariant,
                                    selectedContainerColor = MaterialTheme
                                        .colorScheme.primary.copy(alpha = 0.28f),
                                    selectedLabelColor = MaterialTheme
                                        .colorScheme.onSurface
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("playback_speed_$option")
                            )
                        }
                        // الجولة 26: عشرة خيارات — آخر صف
                        // ناقص يُستكمل بفراغات فلا يتمدد
                        // زر وحيد على عرض الصف كله.
                        repeat(3 - rowSpeeds.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        // الجولة 33 (حزمة E): الصف مفتاح
                        // واحد بدل هدفين (صف قابل للنقر +
                        // مفتاح) بلا حالة لقارئ الشاشة.
                        .toggleable(
                            value = keepScreenOn,
                            role = Role.Switch,
                            onValueChange = { enabled ->
                                PlaybackManager.setKeepScreenOn(
                                    enabled
                                )
                            }
                        )
                        .testTag("keep_screen_on_row"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "إبقاء الشاشة مضيئة أثناء الفيديو",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "لا تنطفئ الشاشة ما دام الفيديو يعمل.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = keepScreenOn,
                        onCheckedChange = null,
                        modifier = Modifier.testTag("keep_screen_on_switch")
                    )
                }
        }
    }
}

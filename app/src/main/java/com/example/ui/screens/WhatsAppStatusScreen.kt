package com.example.ui.screens

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.provider.DocumentsContract
import android.util.Size
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import com.example.ui.theme.glassBorder
import com.example.ui.theme.glassCard
import com.example.media.MediaPlayerViewModel
import com.example.media.WHATSAPP_STATUS_SOURCES
import com.example.media.WhatsAppStatusItem
import com.example.media.WhatsAppStatusKind
import com.example.media.WhatsAppStatusState
import com.example.media.filterWhatsAppStatuses
import com.example.media.generateVideoThumbnail
import com.example.media.isWhatsAppStatusSaved
import com.example.media.whatsAppStatusAgeLabel
import com.example.media.whatsAppStatusExpiryLabel
import com.example.media.whatsAppAccessUi
import com.example.media.whatsAppStatusIdentityKey
import com.example.ui.components.MediaTimeFormatter
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * الجولة 22 (حزمة F) — قسم «حالات واتساب» داخل مهمة
 * التحميل: الحفظ تحميلٌ محلي من مجلد واتساب إلى
 * التنزيلات والمكتبة، فمكانه مهمة التحميل لا مهمة
 * رابعة تشتّت، ولا يزاحم الاستماع/التشغيل.
 *
 * الصلاحية (طلب علي 2026-12-22 «اجعله يحدد المجلد
 * لوحده»): زر «تفعيل الوصول التلقائي» أساسياً — موافقة
 * نظام واحدة على «الوصول إلى جميع الملفات» ثم يحدّد
 * التطبيق مجلدي `.Statuses` لواتساب وواتساب أعمال
 * بنفسه ويقرأهما، بلا منتقي وبلا منح منفصل. منح مجلد
 * SAF احتياطي ثانوي لمن يرفض الإذن الواسع.
 * الخصوصية: لا رفع ولا مشاركة تلقائية، والحفظ نسخ
 * محلي فقط، والأصل في مجلد واتساب لا يُحذف أبداً.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WhatsAppStatusScreen(
    viewModel: MediaPlayerViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val state by viewModel.whatsAppStatusState.collectAsState()
    val savedKeys by viewModel.whatsAppSavedKeys.collectAsState()
    val notice by viewModel.whatsAppStatusNotice.collectAsState()
    val refreshing by viewModel.whatsAppRefreshing.collectAsState()
    val autoAccess by viewModel.whatsAppAutoAccess.collectAsState()
    val savingKeys by viewModel.whatsAppSavingKeys.collectAsState()
    val saveProgress by viewModel.whatsAppSaveProgress.collectAsState()
    val allVideos by viewModel.allVideos.collectAsState()
    val allAudios by viewModel.allAudios.collectAsState()
    val libraryIds = remember(allVideos, allAudios) {
        (allVideos + allAudios).map { it.id }.toSet()
    }

    var filter by remember { mutableStateOf<WhatsAppStatusKind?>(null) }
    var previewImage by remember { mutableStateOf<WhatsAppStatusItem?>(null) }
    var confirmRevoke by remember { mutableStateOf(false) }

    BackHandler { onBack() }

    // أول دخول فقط هنا؛ الدخولات التالية يحدّثها زر
    // المدخل في شاشة التحميل قبل فتح القسم، فحالة
    // شاهدها للتو تظهر بلا تحديث يدوي.
    LaunchedEffect(Unit) {
        if (state == WhatsAppStatusState.Idle) {
            viewModel.refreshWhatsAppStatuses()
        }
    }
    // عودة من واتساب بعد مشاهدة حالة: تحديث تلقائي
    // (الجولة 23) — كانت القائمة تبقى قديمة حتى ضغطة
    // تحديث يدوية. الـViewModel يمنع القراءة المكررة
    // إن انتهت قراءة قبل ثوانٍ.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        // أول ON_RESUME هو مزامنة المراقب عند التسجيل
        // لا عودة فعلية — زر المدخل حدّث أصلاً قبل
        // الفتح، فلا قراءة مكررة عند كل دخول.
        var firstResume = true
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (firstResume) {
                    firstResume = false
                } else {
                    viewModel.refreshWhatsAppStatuses(
                        fromResume = true
                    )
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }
    LaunchedEffect(notice) {
        notice?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            viewModel.clearWhatsAppStatusNotice()
        }
    }

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri: Uri? ->
        treeUri?.let {
            viewModel.onWhatsAppStatusFolderGranted(it, context)
        }
    }
    // منح واتساب أولاً؛ إن مُنح وبقي واتساب أعمال فالمنتقي
    // يفتح على مجلد حالاته هو.
    val grantedLabels = when (val current = state) {
        is WhatsAppStatusState.Empty -> current.grantedLabels
        is WhatsAppStatusState.Ready -> current.grantedLabels
        else -> emptyList()
    }
    val grantBusinessNext = "واتساب" in grantedLabels &&
        "واتساب أعمال" !in grantedLabels
    fun launchGrant() {
        folderPicker.launch(
            whatsAppStatusesInitialUri(business = grantBusinessNext)
        )
    }
    // العودة من إعدادات «الوصول إلى جميع الملفات» أو من
    // طلب إذن التخزين القديم: تحديث فوري يتجاوز حارس
    // العودة القصير، فيقرأ التطبيق المجلدين بنفسه دون
    // أي اختيار إضافي من المستخدم.
    val autoAccessSettings = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { viewModel.refreshWhatsAppStatuses() }
    val legacyStoragePermission = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { viewModel.refreshWhatsAppStatuses() }
    fun launchAutoAccess() {
        if (Build.VERSION.SDK_INT >= 30) {
            val appIntent = Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:" + context.packageName)
            )
            runCatching { autoAccessSettings.launch(appIntent) }
                .recoverCatching {
                    autoAccessSettings.launch(
                        Intent(
                            Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION
                        )
                    )
                }
                .recoverCatching {
                    autoAccessSettings.launch(
                        Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:" + context.packageName)
                        )
                    )
                }
        } else {
            legacyStoragePermission.launch(
                android.Manifest.permission.READ_EXTERNAL_STORAGE
            )
        }
    }
    val accessUi = whatsAppAccessUi(
        autoAccess = autoAccess,
        hasSafGrant = grantedLabels.isNotEmpty()
    )

    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            modifier = Modifier.heightIn(min = 76.dp),
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = androidx.compose.ui.graphics.Color.Transparent,
                titleContentColor = MaterialTheme.colorScheme.onSurface
            ),
            navigationIcon = {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("whatsapp_status_back")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "رجوع"
                    )
                }
            },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.ChatBubbleOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "حالات واتساب",
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "احفظ الحالة التي شاهدتها قبل انتهائها",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            },
            actions = {
                FilledTonalIconButton(
                    onClick = { viewModel.refreshWhatsAppStatuses() },
                    enabled = !refreshing,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    modifier = Modifier
                        .padding(end = 8.dp)
                        .testTag("whatsapp_status_refresh")
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "تحديث الحالات",
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        )

        // مؤشرا عمل جارٍ صادقان: تحديث فوق قائمة
        // ظاهرة، وحفظ خلفي بتقدمه (يمكن الخروج —
        // الحفظ يكمل في الخلفية المضمونة).
        if (refreshing &&
            state !is WhatsAppStatusState.Loading &&
            state !is WhatsAppStatusState.Idle
        ) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .testTag("whatsapp_status_refreshing")
            )
        }
        saveProgress?.let { (done, total) ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                Text(
                    text = "جارٍ حفظ الحالات في الخلفية " +
                        "($done من $total) — يمكنك الخروج " +
                        "وسيكمل الحفظ",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(4.dp))
                LinearProgressIndicator(
                    progress = {
                        if (total > 0) {
                            done.toFloat() / total
                        } else {
                            0f
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("whatsapp_status_saving")
                )
            }
        }

        when (val current = state) {
            WhatsAppStatusState.Idle,
            WhatsAppStatusState.Loading -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = "جارٍ قراءة الحالات المشاهدة…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            WhatsAppStatusState.NoGrant -> {
                WhatsAppStatusGrantCard(
                    onAutoAccess = { launchAutoAccess() },
                    onGrant = { launchGrant() },
                    modifier = Modifier.padding(16.dp)
                )
            }

            is WhatsAppStatusState.Empty -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ElevatedCard(
                        colors = CardDefaults.elevatedCardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer
                        ),
                        modifier = Modifier.fillMaxWidth().glassBorder(RoundedCornerShape(24.dp))
                    ) {
                        Column(modifier = Modifier.padding(18.dp)) {
                            Text(
                                text = "لا حالات مشاهدة الآن",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "شاهد الحالة في واتساب أولاً ثم ارجع هنا " +
                                    "وحدّث — الحالات غير المشاهدة لا تصل إلى " +
                                    "مجلد الحالات أصلاً. وإن لم يكن واتساب " +
                                    "مثبّتاً على هذا الهاتف فلن توجد حالات.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if ("مجلد ممنوح" in current.grantedLabels) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "تنبيه: المجلد الممنوح ليس " +
                                        "مجلد حالات واتساب معروفاً — " +
                                        "تأكد أنك منحت مجلد " +
                                        ".Statuses نفسه.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                            if (accessUi.showAutoEnabled) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "الوصول التلقائي مفعّل — " +
                                        "التطبيق يحدّد مجلدي حالات " +
                                        "واتساب وواتساب أعمال بنفسه." +
                                        if (current.grantedLabels
                                                .isNotEmpty()
                                        ) {
                                            " المصادر المقروءة: " +
                                                current.grantedLabels
                                                    .joinToString("، ")
                                        } else {
                                            ""
                                        },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else if (current.grantedLabels.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "المجلدات الممنوحة: " +
                                        current.grantedLabels.joinToString("، "),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (current.failedFolderCount > 0) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "تنبيه: تعذّرت قراءة " +
                                        "${current.failedFolderCount} " +
                                        "من مجلدات الحالات الممنوحة — " +
                                        "ربما سُحب إذنها؛ امنحها من " +
                                        "جديد، فقد تكون الحالات فيها.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                    Button(
                        onClick = { viewModel.refreshWhatsAppStatuses() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("whatsapp_status_retry")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("تحديث")
                    }
                    if (accessUi.showAutoEnable) {
                        Button(
                            onClick = { launchAutoAccess() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("whatsapp_status_auto_access")
                        ) {
                            Text(
                                "تفعيل الوصول التلقائي لواتساب " +
                                    "وواتساب أعمال"
                            )
                        }
                        Text(
                            text = "موافقة نظام واحدة على «الوصول " +
                                "إلى جميع الملفات» يشترطها أندرويد " +
                                "ولا يمكن تجاوزها؛ بعدها يحدّد " +
                                "التطبيق المجلدين لوحده دون اختيار " +
                                "منك.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme
                                .onSurfaceVariant
                        )
                    }
                    if (accessUi.showAutoEnabled) {
                        OutlinedButton(
                            onClick = { launchAutoAccess() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("whatsapp_status_manage_access")
                        ) {
                            Text("إدارة إذن الوصول التلقائي")
                        }
                    }
                    if (accessUi.showSeparateGrant) {
                        OutlinedButton(
                            onClick = { launchGrant() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("whatsapp_status_grant_more")
                        ) {
                            Icon(
                                imageVector = Icons.Default.FolderOpen,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                if (grantBusinessNext) {
                                    "احتياطي: منح مجلد حالات " +
                                        "واتساب أعمال يدوياً"
                                } else {
                                    "احتياطي: منح مجلد حالات يدوياً"
                                }
                            )
                        }
                    }
                    if (accessUi.showRevokeSaf) {
                        TextButton(
                            onClick = { confirmRevoke = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("whatsapp_status_revoke")
                        ) {
                            Text("إلغاء منح مجلد الحالات")
                        }
                    }
                }
            }

            is WhatsAppStatusState.Failed -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ElevatedCard(
                        colors = CardDefaults.elevatedCardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer
                        ),
                        modifier = Modifier.fillMaxWidth().glassBorder(RoundedCornerShape(24.dp))
                    ) {
                        Column(modifier = Modifier.padding(18.dp)) {
                            Text(
                                text = "تعذّرت قراءة الحالات",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = current.reason,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                    Button(
                        onClick = { viewModel.refreshWhatsAppStatuses() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                    ) {
                        Text("إعادة المحاولة")
                    }
                    if (accessUi.showAutoEnable) {
                        Button(
                            onClick = { launchAutoAccess() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("whatsapp_status_auto_access")
                        ) {
                            Text("تفعيل الوصول التلقائي")
                        }
                    }
                    if (accessUi.showSeparateGrant) {
                        OutlinedButton(
                            onClick = { launchGrant() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                        ) {
                            Text("احتياطي: منح مجلد الحالات يدوياً")
                        }
                    }
                }
            }

            is WhatsAppStatusState.Ready -> {
                val visible = filterWhatsAppStatuses(current.items, filter)
                val unsavedVisible = visible.filterNot {
                    isWhatsAppStatusSaved(it, savedKeys, libraryIds)
                }
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        WhatsAppStatusFilterChip(
                            label = "الكل (${current.items.size})",
                            selected = filter == null,
                            onClick = { filter = null }
                        )
                        WhatsAppStatusFilterChip(
                            label = "فيديو (${current.items.count { it.kind == WhatsAppStatusKind.VIDEO }})",
                            selected = filter == WhatsAppStatusKind.VIDEO,
                            onClick = { filter = WhatsAppStatusKind.VIDEO }
                        )
                        WhatsAppStatusFilterChip(
                            label = "صور (${current.items.count { it.kind == WhatsAppStatusKind.IMAGE }})",
                            selected = filter == WhatsAppStatusKind.IMAGE,
                            onClick = { filter = WhatsAppStatusKind.IMAGE }
                        )
                        WhatsAppStatusFilterChip(
                            label = "صوت (${current.items.count { it.kind == WhatsAppStatusKind.AUDIO }})",
                            selected = filter == WhatsAppStatusKind.AUDIO,
                            onClick = { filter = WhatsAppStatusKind.AUDIO }
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = {
                                viewModel.saveWhatsAppStatuses(unsavedVisible)
                            },
                            enabled = unsavedVisible.isNotEmpty() &&
                                savingKeys.isEmpty(),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("whatsapp_status_save_all")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Download,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                whatsAppSaveAllLabel(
                                    visibleCount = visible.size,
                                    unsavedVisibleCount =
                                        unsavedVisible.size,
                                    filtered = filter != null
                                )
                            )
                        }
                        if (accessUi.showSeparateGrant) {
                            OutlinedButton(
                                onClick = { launchGrant() },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag(
                                        "whatsapp_status_grant_more"
                                    )
                            ) {
                                Icon(
                                    imageVector = Icons.Default.FolderOpen,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("مجلد آخر")
                            }
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (accessUi.showAutoEnabled) {
                                "الوصول التلقائي مفعّل • المصدر: " +
                                    current.grantedLabels
                                        .joinToString("، ")
                            } else {
                                "المصدر: " + current.grantedLabels
                                    .joinToString("، ")
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme
                                .onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (accessUi.showAutoEnabled) {
                            TextButton(
                                onClick = { launchAutoAccess() },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag(
                                        "whatsapp_status_manage_access"
                                    )
                            ) {
                                Text("إدارة الإذن")
                            }
                        } else {
                            TextButton(
                                onClick = { launchAutoAccess() },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag(
                                        "whatsapp_status_auto_access"
                                    )
                            ) {
                                Text("تفعيل التلقائي")
                            }
                            if (accessUi.showRevokeSaf) {
                                TextButton(
                                    onClick = { confirmRevoke = true },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag(
                                            "whatsapp_status_revoke"
                                        )
                                ) {
                                    Text("إلغاء المنح")
                                }
                            }
                        }
                    }
                    if (current.failedFolderCount > 0) {
                        Text(
                            text = "تنبيه: تعذّرت قراءة " +
                                "${current.failedFolderCount} من " +
                                "مجلدات الحالات الممنوحة — " +
                                "القائمة قد تكون ناقصة؛ امنحها " +
                                "من جديد.",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                    }
                    if (visible.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "لا حالات من هذا النوع الآن",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        // توزيع شبكي (طلب علي 2026-12-23):
                        // عمودان على الهاتف وثلاثة إن اتسع
                        // العرض، والمصغرة الحقيقية هي البطاقة.
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 148.dp),
                            modifier = Modifier.fillMaxSize()
                                .testTag("whatsapp_status_grid"),
                            contentPadding = PaddingValues(
                                start = 16.dp, end = 16.dp,
                                top = 4.dp, bottom = 24.dp
                            ),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(
                                visible,
                                key = { it.uri + it.name }
                            ) { item ->
                                WhatsAppStatusCard(
                                    item = item,
                                    saved = isWhatsAppStatusSaved(
                                        item, savedKeys, libraryIds
                                    ),
                                    saving = whatsAppStatusIdentityKey(
                                        item
                                    ) in savingKeys,
                                    onOpen = {
                                        if (item.kind ==
                                            WhatsAppStatusKind.IMAGE
                                        ) {
                                            previewImage = item
                                        } else {
                                            viewModel.playWhatsAppStatus(
                                                item, current.items
                                            )
                                        }
                                    },
                                    onSave = {
                                        viewModel.saveWhatsAppStatuses(
                                            listOf(item)
                                        )
                                    },
                                    onSaveAgain = {
                                        viewModel.saveWhatsAppStatuses(
                                            listOf(item),
                                            force = true
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmRevoke) {
        AlertDialog(
            onDismissRequest = { confirmRevoke = false },
            title = { Text("إلغاء منح مجلد الحالات؟") },
            text = {
                Text(
                    "لن يقرأ التطبيق حالات واتساب بعدها حتى " +
                        "تمنح المجلد من جديد. الحالات المحفوظة " +
                        "أصلاً في التنزيلات والمكتبة لا تُمسّ."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmRevoke = false
                        viewModel.revokeWhatsAppStatusGrants(context)
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag(
                            "whatsapp_status_revoke_confirm"
                        )
                ) { Text("إلغاء المنح") }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmRevoke = false },
modifier = Modifier.heightIn(min = 48.dp)
) { Text("تراجع") }
            }
        )
    }

    previewImage?.let { item ->
        Dialog(onDismissRequest = { previewImage = null }) {
            ElevatedCard(
                colors = CardDefaults.elevatedCardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                ),
                modifier = Modifier.fillMaxWidth().glassBorder(RoundedCornerShape(24.dp))
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "صورة الحالة",
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { previewImage = null }) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "إغلاق"
                            )
                        }
                    }
                    var previewFailed by remember(item.uri) {
                        mutableStateOf(false)
                    }
                    if (previewFailed) {
                        Text(
                            text = "تعذّر عرض هذه الصورة على " +
                                "هذا الجهاز — حفظها في " +
                                "التنزيلات ما زال ممكناً",
                            style = MaterialTheme.typography
                                .bodyMedium,
                            color = MaterialTheme.colorScheme
                                .onSurfaceVariant,
                            modifier = Modifier.padding(
                                vertical = 24.dp
                            )
                        )
                    } else {
                        AsyncImage(
                            model = Uri.parse(item.uri),
                            contentDescription = "صورة الحالة",
                            contentScale = ContentScale.Fit,
                            onError = { previewFailed = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 520.dp)
                                .clip(RoundedCornerShape(14.dp))
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    val saved = isWhatsAppStatusSaved(
                        item, savedKeys, libraryIds
                    )
                    Button(
                        onClick = {
                            viewModel.saveWhatsAppStatuses(
                                listOf(item), force = saved
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("whatsapp_status_preview_save")
                    ) {
                        Icon(
                            imageVector = if (saved) {
                                Icons.Default.CheckCircle
                            } else {
                                Icons.Default.Download
                            },
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            if (saved) {
                                "محفوظة — حفظ نسخة إضافية"
                            } else {
                                "حفظ الصورة في التنزيلات"
                            }
                        )
                    }
                }
            }
        }
    }
}

/**
 * رابط ابتدائي للمنتقي يفتحه على مجلد حالات واتساب
 * (أو واتساب أعمال) مباشرة، فيكفي المستخدم ضغطة
 * «استخدام هذا المجلد». إن لم يوجد المجلد (واتساب غير
 * مثبّت) يعود المنتقي لجذر التخزين والتنقّل اليدوي
 * موصوف في بطاقة المنح.
 */
private fun whatsAppStatusesInitialUri(business: Boolean): Uri {
    val path = if (business) {
        WHATSAPP_STATUS_SOURCES[1].relativePath
    } else {
        WHATSAPP_STATUS_SOURCES[0].relativePath
    }
    return DocumentsContract.buildTreeDocumentUri(
        "com.android.externalstorage.documents",
        "primary:$path"
    )
}

@Composable
private fun WhatsAppStatusGrantCard(
    onAutoAccess: () -> Unit,
    onGrant: () -> Unit,
    modifier: Modifier = Modifier
) {
    ElevatedCard(
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        modifier = modifier.fillMaxWidth().glassBorder(RoundedCornerShape(24.dp))
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Text(
                text = "فعّل الوصول التلقائي مرة واحدة",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "الحالات التي شاهدتها في واتساب تُحفظ مؤقتاً في " +
                    "مجلد مخفي وتنتهي بعد ٢٤ ساعة. بعد التفعيل يحدّد " +
                    "التطبيق مجلدي حالات واتساب وواتساب أعمال لوحده " +
                    "ويقرأهما — بلا منتقي مجلدات وبلا منح منفصل لكل " +
                    "تطبيق. قراءة فقط، بلا حذف من واتساب وبلا رفع أو " +
                    "مشاركة؛ الحفظ نسخ محلي إلى التنزيلات والمكتبة.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "سيفتح إعدادات النظام لتوافق مرة واحدة على " +
                    "«الوصول إلى جميع الملفات» — موافقة يشترطها " +
                    "أندرويد ولا يمكن تجاوزها. بعد عودتك تُقرأ " +
                    "الحالات تلقائياً.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = onAutoAccess,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("whatsapp_status_auto_access")
            ) {
                Text("تفعيل الوصول التلقائي")
            }
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = onGrant,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("whatsapp_status_grant")
            ) {
                Icon(
                    imageVector = Icons.Default.FolderOpen,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("احتياطي: اختيار مجلد الحالات يدوياً")
            }
        }
    }
}

/**
 * الجولة 31 (حزمة E): زر الحفظ الجماعي كان يقول «الكل
 * محفوظ» متى خلت المعروضة من غير المحفوظ — ولو كان
 * الترشيح يخفي حالات غير محفوظة، أو لا معروضة أصلاً.
 * التسمية تقول نطاقها بصدق. درز نقي للاختبار.
 */
internal fun whatsAppSaveAllLabel(
    visibleCount: Int,
    unsavedVisibleCount: Int,
    filtered: Boolean
): String = when {
    unsavedVisibleCount > 0 && filtered ->
        "حفظ المعروضة ($unsavedVisibleCount)"
    unsavedVisibleCount > 0 ->
        "حفظ كل الحالات ($unsavedVisibleCount)"
    visibleCount == 0 -> "لا حالات معروضة"
    filtered -> "المعروضة محفوظة"
    else -> "الكل محفوظ"
}

@Composable
internal fun WhatsAppStatusFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, maxLines = 1) },
        shape = RoundedCornerShape(16.dp),
        colors = androidx.compose.material3.FilterChipDefaults
            .filterChipColors(
                containerColor = MaterialTheme.colorScheme
                    .surfaceContainer,
                labelColor = MaterialTheme.colorScheme
                    .onSurfaceVariant,
                selectedContainerColor = MaterialTheme
                    .colorScheme.primaryContainer,
                selectedLabelColor = MaterialTheme
                    .colorScheme.onPrimaryContainer
            ),
        border = androidx.compose.material3.FilterChipDefaults
            .filterChipBorder(
                enabled = true,
                selected = selected,
                borderColor = MaterialTheme.colorScheme
                    .outlineVariant,
                selectedBorderColor = MaterialTheme
                    .colorScheme.primary.copy(alpha = 0.85f)
            ),
        modifier = Modifier.heightIn(min = 48.dp)
            .testTag("whatsapp_status_filter_chip")
    )
}

/**
 * ذاكرة مصغّرات فيديو الحالات بعمر العملية (الجولة
 * 23): توليدها عند كل تمرير/إعادة تركيب كان يثقل
 * القائمة. حدّها 90 مصغّرة.
 */
private val whatsAppThumbnailCache: MutableMap<String, Bitmap> =
    java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, Bitmap>(96, 0.75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<String, Bitmap>?
            ): Boolean = size > 90
        }
    )

@Composable
private fun WhatsAppStatusCard(
    item: WhatsAppStatusItem,
    saved: Boolean,
    saving: Boolean,
    onOpen: () -> Unit,
    onSave: () -> Unit,
    onSaveAgain: () -> Unit
) {
    val context = LocalContext.current
    val kindLabel = when (item.kind) {
        WhatsAppStatusKind.VIDEO -> "فيديو"
        WhatsAppStatusKind.IMAGE -> "صورة"
        WhatsAppStatusKind.AUDIO -> "صوت"
    }
    // بطاقة شبكية (طلب علي 2026-12-23 «اجعل المقطع يعرض
    // ايقونته او صوته والتوزيع شبكي»): المصغرة الحقيقية
    // كبيرة في الأعلى (إطار فيديو/الصورة نفسها/موجة صوت)،
    // شارات نوع ومصدر ومدة فوقها، ولا اسم ملف hash عنواناً.
    ElevatedCard(
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier
            .fillMaxWidth()
            .glassCard(RoundedCornerShape(20.dp))
            .testTag("whatsapp_status_item_${item.name}")
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.92f)
                    .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                    .background(
                        androidx.compose.ui.graphics.Brush.linearGradient(
                            listOf(
                                MaterialTheme.colorScheme.primaryContainer,
                                MaterialTheme.colorScheme.secondaryContainer,
                                MaterialTheme.colorScheme.tertiaryContainer
                            )
                        )
                    )
                    .clickable { onOpen() }
                    .testTag("whatsapp_status_thumb_${item.name}"),
                contentAlignment = Alignment.Center
            ) {
                when (item.kind) {
                    WhatsAppStatusKind.IMAGE -> {
                        var imageFailed by remember(item.uri) {
                            mutableStateOf(false)
                        }
                        if (imageFailed) {
                            Icon(
                                imageVector = Icons.Default.ChatBubbleOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(44.dp)
                            )
                        } else {
                            AsyncImage(
                                model = Uri.parse(item.uri),
                                contentDescription = "صورة الحالة",
                                contentScale = ContentScale.Crop,
                                onError = { imageFailed = true },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                    WhatsAppStatusKind.VIDEO -> {
                        val thumbnail by produceState<Bitmap?>(
                            initialValue = whatsAppThumbnailCache[item.uri],
                            item.uri
                        ) {
                            if (value == null) {
                                value = withContext(Dispatchers.IO) {
                                    generateVideoThumbnail(
                                        context,
                                        Uri.parse(item.uri),
                                        Size(360, 400)
                                    )?.also { generated ->
                                        whatsAppThumbnailCache[item.uri] =
                                            generated
                                    }
                                }
                            }
                        }
                        val bitmap = thumbnail
                        if (bitmap != null) {
                            Image(
                                bitmap = bitmap.asImageBitmap(),
                                contentDescription = "إطار من فيديو الحالة",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Movie,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(44.dp)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(
                                    MaterialTheme.colorScheme.primary
                                        .copy(alpha = 0.88f)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = "تشغيل الحالة",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                    WhatsAppStatusKind.AUDIO -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Default.MusicNote,
                                contentDescription = "حالة صوتية",
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(40.dp)
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            // موجة صوت واضحة بدل فراغ أسود.
                            Row(
                                horizontalArrangement =
                                    Arrangement.spacedBy(3.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                listOf(14, 26, 38, 22, 44, 30, 18, 34, 24, 12)
                                    .forEach { barHeight ->
                                        Box(
                                            modifier = Modifier
                                                .width(4.dp)
                                                .height(barHeight.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    MaterialTheme.colorScheme
                                                        .secondary
                                                )
                                        )
                                    }
                            }
                        }
                    }
                }
                // شارة المصدر والنوع أعلى المصغرة.
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            MaterialTheme.colorScheme.surfaceContainerHigh
                                .copy(alpha = 0.88f)
                        )
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.ChatBubbleOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "${item.sourceLabel} • $kindLabel",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1
                    )
                }
                if (item.durationMs > 0) {
                    Text(
                        text = "⁦" +
                            MediaTimeFormatter.formatMs(item.durationMs) +
                            "⁩",
                        style = MaterialTheme.typography.labelSmall,
                        color = androidx.compose.ui.graphics.Color.White,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(8.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                androidx.compose.ui.graphics.Color.Black
                                    .copy(alpha = 0.62f)
                            )
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
                if (saved) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                MaterialTheme.colorScheme.primary
                                    .copy(alpha = 0.92f)
                            )
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "محفوظة",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                }
            }
            Column(
                modifier = Modifier.padding(
                    start = 10.dp, end = 10.dp, top = 8.dp, bottom = 10.dp
                )
            ) {
                val age = whatsAppStatusAgeLabel(
                    System.currentTimeMillis(), item.modifiedMs
                )
                val expiry = whatsAppStatusExpiryLabel(
                    System.currentTimeMillis(), item.modifiedMs
                )
                Text(
                    text = listOf(
                        age,
                        if (item.sizeBytes > 0) {
                            "⁦" + formatSize(item.sizeBytes) + "⁩"
                        } else {
                            ""
                        }
                    ).filter { it.isNotBlank() }.joinToString(" • "),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (expiry.isNotEmpty() && !saved) {
                    Text(
                        text = expiry,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (expiry.startsWith("تجاوزت") ||
                            expiry.contains("دقيقة") ||
                            expiry.contains("الآن")
                        ) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                when {
                    saving -> FilledTonalButton(
                        onClick = {},
                        enabled = false,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("جارٍ الحفظ…")
                    }
                    saved -> OutlinedButton(
                        onClick = onSaveAgain,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag(
                                "whatsapp_status_save_again_${item.name}"
                            )
                    ) {
                        Icon(
                            imageVector = Icons.Default.Download,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("حفظ مجدداً")
                    }
                    else -> Button(
                        onClick = onSave,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("whatsapp_status_save_${item.name}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Download,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("حفظ")
                    }
                }
            }
        }
    }
}

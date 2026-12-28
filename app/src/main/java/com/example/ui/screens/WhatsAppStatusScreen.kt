package com.example.ui.screens

import android.content.Intent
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
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import com.example.ui.components.SectionContainer
import com.example.media.MediaPlayerViewModel
import com.example.media.WHATSAPP_STATUS_SOURCES
import com.example.media.WhatsAppStatusItem
import com.example.media.WhatsAppStatusKind
import com.example.media.WhatsAppStatusState
import com.example.media.filterWhatsAppStatuses
import com.example.media.WHATSAPP_THUMBNAIL_HEIGHT_PX
import com.example.media.WHATSAPP_THUMBNAIL_WIDTH_PX
import com.example.media.WhatsAppThumbnailState
import com.example.media.generateVideoThumbnail
import com.example.media.loadWhatsAppThumbnail
import com.example.media.whatsAppThumbnailInitialState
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
            modifier = Modifier.heightIn(min = 64.dp),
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
                            .size(34.dp)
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
                    Text(
                        text = "حالات واتساب",
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            },
            actions = {
                IconButton(
                    onClick = { viewModel.refreshWhatsAppStatuses() },
                    enabled = !refreshing,
                    modifier = Modifier
                        .padding(end = 4.dp)
                        .size(48.dp)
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
                    text = "جارٍ الحفظ في الخلفية ($done من $total)",
                    style = MaterialTheme.typography.labelSmall,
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
                        .height(3.dp)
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
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    SectionContainer(title = null) {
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
                    SectionContainer(title = null) {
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
                var accessMenuExpanded by remember {
                    mutableStateOf(false)
                }
                Column(modifier = Modifier.fillMaxSize()) {
                    // رقائق تصفية أنحف: الاسم فقط، والعدد في
                    // رأس الحاوية لا مكرراً في كل رقاقة.
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(
                                horizontal = 16.dp,
                                vertical = 2.dp
                            ),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        WhatsAppStatusFilterChip(
                            label = "الكل",
                            selected = filter == null,
                            onClick = { filter = null }
                        )
                        WhatsAppStatusFilterChip(
                            label = "فيديو",
                            selected = filter == WhatsAppStatusKind.VIDEO,
                            onClick = { filter = WhatsAppStatusKind.VIDEO }
                        )
                        WhatsAppStatusFilterChip(
                            label = "صور",
                            selected = filter == WhatsAppStatusKind.IMAGE,
                            onClick = { filter = WhatsAppStatusKind.IMAGE }
                        )
                        WhatsAppStatusFilterChip(
                            label = "صوت",
                            selected = filter == WhatsAppStatusKind.AUDIO,
                            onClick = { filter = WhatsAppStatusKind.AUDIO }
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    // حاوية واحدة للشبكة: رأس عنوان+عدد وحفظ
                    // الكل، وسطر مصدر صغير إجراءاته (منح/إذن/
                    // إلغاء) في قائمة نقاط — لا أزرار مكدسة
                    // فوق الشبكة كما كانت.
                    SectionContainer(
                        title = "الحالات",
                        countText = "${visible.size}",
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 16.dp)
                            .padding(bottom = 16.dp),
                        headerAction = {
                            TextButton(
                                onClick = {
                                    viewModel.saveWhatsAppStatuses(
                                        unsavedVisible
                                    )
                                },
                                enabled = unsavedVisible.isNotEmpty() &&
                                    savingKeys.isEmpty(),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("whatsapp_status_save_all")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Download,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    whatsAppSaveAllLabel(
                                        visibleCount = visible.size,
                                        unsavedVisibleCount =
                                            unsavedVisible.size,
                                        filtered = filter != null
                                    ),
                                    style = MaterialTheme.typography
                                        .labelMedium,
                                    maxLines = 1
                                )
                            }
                        }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (accessUi.showAutoEnabled) {
                                    "الوصول التلقائي مفعّل • " +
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
                            Box {
                                IconButton(
                                    onClick = {
                                        accessMenuExpanded = true
                                    },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag(
                                            "whatsapp_status_access_more"
                                        )
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.MoreVert,
                                        contentDescription =
                                            "إجراءات الوصول والمجلدات",
                                        tint = MaterialTheme.colorScheme
                                            .onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                DropdownMenu(
                                    expanded = accessMenuExpanded,
                                    onDismissRequest = {
                                        accessMenuExpanded = false
                                    },
                                    containerColor = MaterialTheme
                                        .colorScheme.surfaceContainerHigh,
                                    shape = RoundedCornerShape(16.dp)
                                ) {
                                    if (accessUi.showSeparateGrant) {
                                        DropdownMenuItem(
                                            text = {
                                                Text("منح مجلد آخر يدوياً")
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    Icons.Default.FolderOpen,
                                                    contentDescription = null,
                                                    modifier = Modifier
                                                        .size(18.dp)
                                                )
                                            },
                                            onClick = {
                                                accessMenuExpanded = false
                                                launchGrant()
                                            },
                                            modifier = Modifier.testTag(
                                                "whatsapp_status_grant_more"
                                            )
                                        )
                                    }
                                    if (accessUi.showAutoEnabled) {
                                        DropdownMenuItem(
                                            text = {
                                                Text("إدارة إذن الوصول التلقائي")
                                            },
                                            onClick = {
                                                accessMenuExpanded = false
                                                launchAutoAccess()
                                            },
                                            modifier = Modifier.testTag(
                                                "whatsapp_status_manage_access"
                                            )
                                        )
                                    } else {
                                        DropdownMenuItem(
                                            text = {
                                                Text("تفعيل الوصول التلقائي")
                                            },
                                            onClick = {
                                                accessMenuExpanded = false
                                                launchAutoAccess()
                                            },
                                            modifier = Modifier.testTag(
                                                "whatsapp_status_auto_access"
                                            )
                                        )
                                        if (accessUi.showRevokeSaf) {
                                            DropdownMenuItem(
                                                text = {
                                                    Text("إلغاء منح المجلد")
                                                },
                                                onClick = {
                                                    accessMenuExpanded = false
                                                    confirmRevoke = true
                                                },
                                                modifier = Modifier.testTag(
                                                    "whatsapp_status_revoke"
                                                )
                                            )
                                        }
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
                                modifier = Modifier.padding(
                                    horizontal = 16.dp, vertical = 4.dp
                                )
                            )
                        }
                        if (visible.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                                    .padding(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "لا حالات من هذا النوع الآن",
                                    style = MaterialTheme.typography
                                        .bodyMedium,
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant
                                )
                            }
                        } else {
                            // شبكة مصغرات نظيفة داخل الحاوية:
                            // ثلاث على الهاتف، والمعلومة على
                            // الصورة نفسها لا تحتها.
                            LazyVerticalGrid(
                                columns = GridCells.Adaptive(
                                    minSize = 96.dp
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("whatsapp_status_grid"),
                                contentPadding = PaddingValues(
                                    start = 12.dp, end = 12.dp,
                                    top = 4.dp, bottom = 72.dp
                                ),
                                horizontalArrangement =
                                    Arrangement.spacedBy(8.dp),
                                verticalArrangement =
                                    Arrangement.spacedBy(8.dp)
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
                                        saving =
                                            whatsAppStatusIdentityKey(
                                                item
                                            ) in savingKeys,
                                        onOpen = {
                                            if (item.kind ==
                                                WhatsAppStatusKind.IMAGE
                                            ) {
                                                previewImage = item
                                            } else {
                                                viewModel
                                                    .playWhatsAppStatus(
                                                        item, current.items
                                                    )
                                            }
                                        },
                                        onSave = {
                                            viewModel
                                                .saveWhatsAppStatuses(
                                                    listOf(item)
                                                )
                                        },
                                        onSaveAgain = {
                                            viewModel
                                                .saveWhatsAppStatuses(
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
            SectionContainer(title = null) {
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
                    // العمر والحجم والانتهاء هنا في المعاينة،
                    // لا نصوصاً تحت كل مصغرة في الشبكة.
                    val metaLine = listOf(
                        whatsAppStatusAgeLabel(
                            System.currentTimeMillis(), item.modifiedMs
                        ),
                        if (item.sizeBytes > 0) {
                            formatSize(item.sizeBytes)
                        } else {
                            ""
                        },
                        whatsAppStatusExpiryLabel(
                            System.currentTimeMillis(), item.modifiedMs
                        )
                    ).filter { it.isNotBlank() }.joinToString(" • ")
                    if (metaLine.isNotBlank()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = metaLine,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme
                                .onSurfaceVariant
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
    SectionContainer(title = null, modifier = modifier) {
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
        label = {
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1
            )
        },
        shape = RoundedCornerShape(999.dp),
        colors = androidx.compose.material3.FilterChipDefaults
            .filterChipColors(
                containerColor = MaterialTheme.colorScheme
                    .surfaceContainerLow,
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

// كاش مصغّرات الحالات في WhatsAppThumbnailCache
// بسقف بايتات صريح (كان 90 بالعدد ≈ 49MiB —
// كراش LMK) ويُفرَّغ عند ضغط الذاكرة.

/**
 * بديل مصغّرة فيديو لم تجهز أو فشل إطارها: خلفية
 * مفهومة وأيقونة فيلم كبيرة تظهر حول زر التشغيل
 * (الأيقونة القديمة 36dp كانت خلف دائرة التشغيل
 * 36dp بالضبط فاختفت كلياً) ونصّ يفرّق التحميل من
 * الفشل. زر التشغيل والمدة والحفظ فوقه كما هي.
 */
@Composable
internal fun WhatsAppVideoThumbnailPlaceholder(
    failed: Boolean,
    itemName: String
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                androidx.compose.ui.graphics.Brush
                    .verticalGradient(
                        listOf(
                            MaterialTheme.colorScheme
                                .primaryContainer,
                            MaterialTheme.colorScheme
                                .surfaceContainerHighest
                        )
                    )
            )
            .testTag(
                if (failed) {
                    "whatsapp_status_thumb_fallback_$itemName"
                } else {
                    "whatsapp_status_thumb_loading_$itemName"
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.Default.Movie,
                contentDescription = if (failed) {
                    "فيديو تعذّرت مصغّرته"
                } else {
                    "جارٍ توليد مصغّرة الفيديو"
                },
                tint = MaterialTheme.colorScheme
                    .onPrimaryContainer.copy(alpha = 0.55f),
                modifier = Modifier.size(72.dp)
            )
            Spacer(modifier = Modifier.height(26.dp))
            if (failed) {
                Text(
                    text = "تعذّرت المصغّرة",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme
                        .onSurfaceVariant,
                    maxLines = 1
                )
            } else {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp
                )
            }
        }
    }
}

/**
 * مصغرة حالة نظيفة داخل حاوية الشبكة: الصورة/الإطار/
 * الموجة هي العنصر كله — لا بطاقة ولا ظل ولا نصوص
 * تحتها. على الصورة فقط: شارة مدة أو نوع أسفل البداية،
 * وزر حفظ أيقوني صغير أسفل النهاية (لمس 48dp)، وشارة
 * «أعمال» إن كان المصدر واتساب أعمال، وتنبيه انتهاء
 * قريب فقط عند الحاجة. العمر والحجم والانتهاء الكامل
 * في معاينة الصورة، لا مكررة تحت كل حالة.
 */
@Composable
internal fun WhatsAppStatusCard(
    item: WhatsAppStatusItem,
    saved: Boolean,
    saving: Boolean,
    onOpen: () -> Unit,
    onSave: () -> Unit,
    onSaveAgain: () -> Unit
) {
    val context = LocalContext.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(0.85f)
            .clip(RoundedCornerShape(16.dp))
            .background(
                MaterialTheme.colorScheme.surfaceContainerHighest
            )
            .clickable { onOpen() }
            .testTag("whatsapp_status_item_${item.name}"),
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
                        modifier = Modifier.size(36.dp)
                    )
                } else {
                    AsyncImage(
                        model = Uri.parse(item.uri),
                        contentDescription = "صورة الحالة",
                        contentScale = ContentScale.Crop,
                        onError = { imageFailed = true },
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("whatsapp_status_thumb_${item.name}")
                    )
                }
            }
            WhatsAppStatusKind.VIDEO -> {
                // توليد كسول عند ظهور الخلية فقط؛
                // مغادرتها تلغي produceState فيُلغى
                // انتظار الرخصة ولا يُخزَّن إطار متأخر.
                // التحميل والفشل حالتان ظاهرتان لا
                // فراغ واحد كما في لقطة علي.
                val thumbnail by produceState(
                    initialValue =
                        whatsAppThumbnailInitialState(item.uri),
                    item.uri
                ) {
                    if (value is WhatsAppThumbnailState.Loading) {
                        value = loadWhatsAppThumbnail(item.uri) {
                            withContext(Dispatchers.IO) {
                                generateVideoThumbnail(
                                    context,
                                    Uri.parse(item.uri),
                                    Size(
                                        WHATSAPP_THUMBNAIL_WIDTH_PX,
                                        WHATSAPP_THUMBNAIL_HEIGHT_PX
                                    )
                                )
                            }
                        }
                    }
                }
                when (val state = thumbnail) {
                    is WhatsAppThumbnailState.Ready -> Image(
                        bitmap = state.bitmap.asImageBitmap(),
                        contentDescription = "إطار من فيديو الحالة",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("whatsapp_status_thumb_${item.name}")
                    )
                    WhatsAppThumbnailState.Loading ->
                        WhatsAppVideoThumbnailPlaceholder(
                            failed = false,
                            itemName = item.name
                        )
                    WhatsAppThumbnailState.Failed ->
                        WhatsAppVideoThumbnailPlaceholder(
                            failed = true,
                            itemName = item.name
                        )
                }
                Box(
                    modifier = Modifier
                        .size(36.dp)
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
                        modifier = Modifier.size(20.dp)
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
                        tint = MaterialTheme.colorScheme
                            .onSurfaceVariant,
                        modifier = Modifier.size(32.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        horizontalArrangement =
                            Arrangement.spacedBy(3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        listOf(12, 22, 32, 18, 36, 24, 14)
                            .forEach { barHeight ->
                                Box(
                                    modifier = Modifier
                                        .width(3.dp)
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
        // مصدر «أعمال» فقط يستحق شارة؛ واتساب هو الأصل
        // الصامت فلا شارة تكرره على كل مصغرة.
        if (item.sourceLabel == "واتساب أعمال") {
            Text(
                text = "أعمال",
                style = MaterialTheme.typography.labelSmall,
                color = androidx.compose.ui.graphics.Color.White,
                maxLines = 1,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        androidx.compose.ui.graphics.Color.Black
                            .copy(alpha = 0.55f)
                    )
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
        // انتهاء قريب فقط — الشارة الوحيدة الملحة؛ بقية
        // العمر/الانتهاء في المعاينة.
        val expiry = whatsAppStatusExpiryLabel(
            System.currentTimeMillis(), item.modifiedMs
        )
        if (!saved && expiry.isNotEmpty() &&
            (expiry.startsWith("تجاوزت") ||
                expiry.contains("دقيقة") ||
                expiry.contains("الآن"))
        ) {
            Text(
                text = "تنتهي قريباً",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onError,
                maxLines = 1,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        MaterialTheme.colorScheme.error
                            .copy(alpha = 0.92f)
                    )
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
        // شارة واحدة أسفل البداية: المدة إن وُجدت، وإلا النوع.
        Text(
            text = if (item.durationMs > 0) {
                "⁦" + MediaTimeFormatter.formatMs(item.durationMs) + "⁩"
            } else {
                when (item.kind) {
                    WhatsAppStatusKind.VIDEO -> "فيديو"
                    WhatsAppStatusKind.IMAGE -> "صورة"
                    WhatsAppStatusKind.AUDIO -> "صوت"
                }
            },
            style = MaterialTheme.typography.labelSmall,
            color = androidx.compose.ui.graphics.Color.White,
            maxLines = 1,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(6.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(
                    androidx.compose.ui.graphics.Color.Black
                        .copy(alpha = 0.55f)
                )
                .padding(horizontal = 6.dp, vertical = 2.dp)
        )
        // حفظ أيقوني صغير أسفل النهاية؛ اللمس 48dp
        // والدائرة المرئية 36dp. المحفوظة بعلامة صح
        // وضغطتها حفظ نسخة إضافية كما كان.
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .size(48.dp),
            contentAlignment = Alignment.Center
        ) {
            IconButton(
                onClick = if (saved) onSaveAgain else onSave,
                enabled = !saving,
                modifier = Modifier
                    .size(48.dp)
                    .testTag(
                        if (saved) {
                            "whatsapp_status_save_again_${item.name}"
                        } else {
                            "whatsapp_status_save_${item.name}"
                        }
                    )
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(
                            if (saved) {
                                MaterialTheme.colorScheme.primary
                                    .copy(alpha = 0.92f)
                            } else {
                                MaterialTheme.colorScheme
                                    .surfaceContainerHigh
                                    .copy(alpha = 0.92f)
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    when {
                        saving -> CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        saved -> Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription =
                                "محفوظة — حفظ نسخة إضافية",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        else -> Icon(
                            imageVector = Icons.Default.Download,
                            contentDescription = "حفظ الحالة",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

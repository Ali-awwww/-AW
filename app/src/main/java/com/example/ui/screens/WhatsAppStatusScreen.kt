package com.example.ui.screens

import android.graphics.Bitmap
import android.net.Uri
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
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
import com.example.media.MediaPlayerViewModel
import com.example.media.WHATSAPP_STATUS_SOURCES
import com.example.media.WhatsAppStatusItem
import com.example.media.WhatsAppStatusKind
import com.example.media.WhatsAppStatusState
import com.example.media.filterWhatsAppStatuses
import com.example.media.generateVideoThumbnail
import com.example.media.isWhatsAppStatusSaved
import com.example.media.whatsAppStatusAgeLabel
import com.example.ui.components.MediaTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * الجولة 22 (حزمة F) — قسم «حالات واتساب» داخل مهمة
 * التحميل: الحفظ تحميلٌ محلي من مجلد واتساب إلى
 * التنزيلات والمكتبة، فمكانه مهمة التحميل لا مهمة
 * رابعة تشتّت، ولا يزاحم الاستماع/التشغيل.
 *
 * الصلاحية: منح مجلد `.Statuses` عبر SAF بقراءة فقط
 * وإذن دائم — بلا صلاحية Manifest جديدة (ملفات الحالات
 * مخفية عن MediaStore فلا تنفع صلاحيات الوسائط).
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
    val allVideos by viewModel.allVideos.collectAsState()
    val allAudios by viewModel.allAudios.collectAsState()
    val libraryIds = remember(allVideos, allAudios) {
        (allVideos + allAudios).map { it.id }.toSet()
    }

    var filter by remember { mutableStateOf<WhatsAppStatusKind?>(null) }
    var previewImage by remember { mutableStateOf<WhatsAppStatusItem?>(null) }

    BackHandler { onBack() }

    // أول دخول فقط هنا؛ الدخولات التالية يحدّثها زر
    // المدخل في شاشة التحميل قبل فتح القسم، فحالة
    // شاهدها للتو تظهر بلا تحديث يدوي.
    LaunchedEffect(Unit) {
        if (state == WhatsAppStatusState.Idle) {
            viewModel.refreshWhatsAppStatuses()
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
                        modifier = Modifier.fillMaxWidth()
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
                            if (current.grantedLabels.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "المجلدات الممنوحة: " +
                                        current.grantedLabels.joinToString("، "),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    Button(
                        onClick = { viewModel.refreshWhatsAppStatuses() },
                        modifier = Modifier
                            .fillMaxWidth()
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
                    OutlinedButton(
                        onClick = { launchGrant() },
                        modifier = Modifier
                            .fillMaxWidth()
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
                                "منح مجلد حالات واتساب أعمال أيضاً"
                            } else {
                                "منح مجلد حالات آخر"
                            }
                        )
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
                        modifier = Modifier.fillMaxWidth()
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
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("إعادة المحاولة")
                    }
                    OutlinedButton(
                        onClick = { launchGrant() },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("منح مجلد الحالات من جديد")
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
                            enabled = unsavedVisible.isNotEmpty(),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("whatsapp_status_save_all")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Download,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                if (unsavedVisible.isEmpty()) {
                                    "الكل محفوظ"
                                } else if (filter == null) {
                                    "حفظ كل الحالات (${unsavedVisible.size})"
                                } else {
                                    "حفظ المعروضة (${unsavedVisible.size})"
                                }
                            )
                        }
                        OutlinedButton(
                            onClick = { launchGrant() },
                            modifier = Modifier.testTag(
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
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = 16.dp, end = 16.dp,
                                top = 4.dp, bottom = 24.dp
                            ),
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
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    previewImage?.let { item ->
        Dialog(onDismissRequest = { previewImage = null }) {
            ElevatedCard(
                colors = CardDefaults.elevatedCardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = item.name,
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
                    AsyncImage(
                        model = Uri.parse(item.uri),
                        contentDescription = "صورة الحالة",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 520.dp)
                            .clip(RoundedCornerShape(14.dp))
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    val saved = isWhatsAppStatusSaved(
                        item, savedKeys, libraryIds
                    )
                    Button(
                        onClick = {
                            viewModel.saveWhatsAppStatuses(listOf(item))
                        },
                        enabled = !saved,
                        modifier = Modifier
                            .fillMaxWidth()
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
                                "محفوظة في التنزيلات"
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
    onGrant: () -> Unit,
    modifier: Modifier = Modifier
) {
    ElevatedCard(
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Text(
                text = "امنح التطبيق قراءة مجلد الحالات",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "الحالات التي شاهدتها في واتساب تُحفظ مؤقتاً في " +
                    "مجلد مخفي وتنتهي بعد ٢٤ ساعة. لقراءتها وحفظها " +
                    "قبل انتهائها امنح التطبيق هذا المجلد وحده — " +
                    "قراءة فقط، بلا حذف من واتساب وبلا رفع أو مشاركة؛ " +
                    "الحفظ نسخ محلي إلى التنزيلات والمكتبة.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "سيفتح المنتقي على مجلد الحالات؛ اضغط " +
                    "«استخدام هذا المجلد» ثم اسمح. وإن لم يفتح عليه " +
                    "تنقّل يدوياً إلى:\n" +
                    "Android/media/com.whatsapp/WhatsApp/Media/.Statuses",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = onGrant,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("whatsapp_status_grant")
            ) {
                Icon(
                    imageVector = Icons.Default.FolderOpen,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("منح الوصول لمجلد الحالات")
            }
        }
    }
}

@Composable
private fun WhatsAppStatusFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, maxLines = 1) }
    )
}

@Composable
private fun WhatsAppStatusCard(
    item: WhatsAppStatusItem,
    saved: Boolean,
    onOpen: () -> Unit,
    onSave: () -> Unit
) {
    val context = LocalContext.current
    ElevatedCard(
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpen() }
            .testTag("whatsapp_status_item_${item.name}")
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center
            ) {
                when (item.kind) {
                    WhatsAppStatusKind.IMAGE -> AsyncImage(
                        model = Uri.parse(item.uri),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    WhatsAppStatusKind.VIDEO -> {
                        val thumbnail by produceState<Bitmap?>(
                            initialValue = null,
                            item.uri
                        ) {
                            value = withContext(Dispatchers.IO) {
                                generateVideoThumbnail(
                                    context,
                                    Uri.parse(item.uri),
                                    Size(240, 240)
                                )
                            }
                        }
                        val bitmap = thumbnail
                        if (bitmap != null) {
                            Image(
                                bitmap = bitmap.asImageBitmap(),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Movie,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(
                                    MaterialTheme.colorScheme.primary
                                        .copy(alpha = 0.85f)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = "تشغيل الحالة",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    WhatsAppStatusKind.AUDIO -> Icon(
                        imageVector = Icons.Default.MusicNote,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                val kindLabel = when (item.kind) {
                    WhatsAppStatusKind.VIDEO -> "فيديو"
                    WhatsAppStatusKind.IMAGE -> "صورة"
                    WhatsAppStatusKind.AUDIO -> "صوت"
                }
                val age = whatsAppStatusAgeLabel(
                    System.currentTimeMillis(), item.modifiedMs
                )
                val details = listOf(
                    kindLabel,
                    item.sourceLabel,
                    age,
                    if (item.durationMs > 0) {
                        "\u2066" +
                            MediaTimeFormatter.formatMs(item.durationMs) +
                            "\u2069"
                    } else {
                        ""
                    },
                    if (item.sizeBytes > 0) {
                        "\u2066" + formatSize(item.sizeBytes) + "\u2069"
                    } else {
                        ""
                    }
                ).filter { it.isNotBlank() }.joinToString(" • ")
                Text(
                    text = details,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (item.kind == WhatsAppStatusKind.IMAGE) {
                    Text(
                        text = "تُحفظ في التنزيلات (المكتبة صوت وفيديو)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            if (saved) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "محفوظة",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            } else {
                FilledTonalButton(
                    onClick = onSave,
                    contentPadding = PaddingValues(
                        horizontal = 14.dp, vertical = 8.dp
                    ),
                    modifier = Modifier.testTag(
                        "whatsapp_status_save_${item.name}"
                    )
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

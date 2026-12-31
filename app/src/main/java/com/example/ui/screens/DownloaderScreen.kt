package com.example.ui.screens

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.media.DownloadItem
import com.example.media.DownloadKindChoice
import com.example.media.audioDownloadChoice
import com.example.media.directDownloadKindAvailability
import com.example.media.uninspectedKindAvailability
import com.example.media.videoDownloadChoice
import com.example.media.DownloadStatus
import com.example.media.FACEBOOK_PERSONAL_USE_NOTE
import com.example.media.MediaPlayerViewModel
import com.example.media.MediaType
import com.example.media.downloadItemToMediaItem
import com.example.media.facebookQualityLabel
import com.example.media.isHttpUrlText
import com.example.media.isInventedFallbackName
import com.example.media.mediaTypeArabicLabel
import com.example.media.selectBrowserPackages
import com.example.media.selectOriginalQualityOption
import com.example.media.shareMediaItem
import com.example.media.shouldShowWaitingForNetwork
import com.example.ui.components.SectionContainer
import com.example.ui.components.SectionRowDivider
import coil.compose.AsyncImage
import coil.request.ImageRequest
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloaderScreen(
    viewModel: MediaPlayerViewModel,
    onRequestNotificationPermission: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    headerNotice: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val downloadUrl by viewModel.downloadUrl.collectAsState()
    val activeDownloads by viewModel.activeDownloads.collectAsState()
    val isInspecting by viewModel.isInspectingLink.collectAsState()
    val inspectionStep by viewModel.inspectionStep.collectAsState()
    val linkInspection by viewModel.linkInspection.collectAsState()
    val downloadDeleteNotice by viewModel.downloadDeleteNotice.collectAsState()
    // v1.0.21 (الشريحة 4): حالة الشبكة الحية لملاحظة الانتظار.
    val isNetworkAvailable by viewModel.isNetworkAvailable.collectAsState()
    // v1.0.21 (الشريحة 5.3): ملاحظة قصّ سقف الـ 50.
    val downloadCapTrimNote by viewModel.downloadCapTrimNote.collectAsState()
    // v1.0.12 (192): تنزيل كبير معلّق بانتظار تأكيد المستخدم
    // على اتصال مقيد (بيانات هاتف).
    val pendingMeteredDownload by viewModel.pendingMeteredDownload.collectAsState()

    // v1.0.11 (N4): إن تعذّر حذف ملف من الجهاز نفسه عند حذف تنزيل
    // مكتمل، يُعرض التنبيه مرة واحدة ثم يُمسح حتى لا يتكرر.
    LaunchedEffect(downloadDeleteNotice) {
        downloadDeleteNotice?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            viewModel.clearDownloadDeleteNotice()
        }
    }
    val downloadsListState = rememberLazyListState()
    var lastTopDownloadId by remember { mutableStateOf(activeDownloads.firstOrNull()?.id) }
    val currentTopDownloadId = activeDownloads.firstOrNull()?.id
    LaunchedEffect(currentTopDownloadId) {
        if (currentTopDownloadId != null && currentTopDownloadId != lastTopDownloadId) {
            downloadsListState.animateScrollToItem(0)
        }
        lastTopDownloadId = currentTopDownloadId
    }

    // دفعة 5: فحص الحافظة لم يعد هنا ولا لصقاً صامتاً —
    // عند دخول التطبيق/عودته للواجهة تظهر بطاقة رابط
    // مكتشَف بزرّي تحميل/تجاهل (MainActivity + LinkDetect).
    // v1.0.24 (خطة §8 خطوة 9): رابط المتصفح الداخلي
    // المفتوح حالياً؛ null = المركز نفسه.
    var inAppBrowserUrl by remember { mutableStateOf<String?>(null) }
    inAppBrowserUrl?.let { browserUrl ->
        InAppBrowserScreen(
            url = browserUrl,
            onClose = { inAppBrowserUrl = null },
            onVideoLinkFound = { videoUrl ->
                inAppBrowserUrl = null
                viewModel.setDownloadUrl(videoUrl)
            },
            onCookiesChanged = { viewModel.setInAppBrowserCookies(it) },
            modifier = modifier.fillMaxSize()
        )
        return
    }
    // الجولة 22 (حزمة F): قسم «حالات واتساب» داخل مهمة
    // التحميل — الحفظ تحميل محلي، فلا مهمة رابعة.
    var showWhatsAppStatuses by remember { mutableStateOf(false) }
    if (showWhatsAppStatuses) {
        WhatsAppStatusScreen(
            viewModel = viewModel,
            onBack = { showWhatsAppStatuses = false },
            modifier = modifier.fillMaxSize()
        )
        return
    }
    val clipboardManager = LocalClipboardManager.current

    // البند 130: تنزيل بانتظار تأكيد الحذف (حوار التأكيد أدناه).
    var pendingDeleteDownload by remember { mutableStateOf<DownloadItem?>(null) }

    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            windowInsets = WindowInsets(0),
            modifier = Modifier.heightIn(min = 64.dp),
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color.Transparent,
                scrolledContainerColor = Color.Transparent,
                titleContentColor = MaterialTheme.colorScheme.onSurface
            ),
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .organizerGlass(
                                shape = CircleShape,
                                tint = MaterialTheme.colorScheme.primaryContainer,
                                borderTint = MaterialTheme.colorScheme.primary,
                                borderAlphaTop = 0.48f,
                                borderAlphaBottom = 0.14f,
                                fillAlphaTop = 0.18f,
                                elevation = 4.dp
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.CloudDownload,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "التحميل",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (activeDownloads.isEmpty()) "جاهز للروابط" else "العناصر: ${activeDownloads.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            },
            actions = {
                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .size(48.dp)
                        .testTag("open_settings_button")
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .organizerGlass(
                                shape = CircleShape,
                                borderAlphaTop = 0.22f,
                                borderAlphaBottom = 0.06f,
                                fillAlphaTop = 0.08f,
                                elevation = 2.dp
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "الإعدادات",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
        )

        headerNotice?.invoke()

        // الجولة 13 (تدقيق P1): الشاشة لم تكن قابلة للتمرير
        // فتخرج أزرار التحميل من الشاشة القصيرة/الأفقية.
        // بطاقة الفحص الآن بسقف نسبي من الارتفاع المتاح
        // وقابلة للتمرير داخلها، وقائمة التحميلات تأخذ
        // الباقي دائماً.
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
        val inspectionCardMaxHeight = maxHeight * 0.55f
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
                .padding(top = 6.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .organizerGlass(
                        shape = RoundedCornerShape(22.dp),
                        borderTint = if (downloadUrl.isNotBlank()) MaterialTheme.colorScheme.primary else Color.White,
                        borderAlphaTop = if (downloadUrl.isNotBlank()) 0.45f else 0.24f,
                        borderAlphaBottom = 0.08f,
                        fillAlphaTop = 0.16f,
                        elevation = 8.dp
                    )
            ) {
                OutlinedTextField(
                    value = downloadUrl,
                    onValueChange = { viewModel.setDownloadUrl(it) },
                    placeholder = {
                        Text(
                            text = "الصق رابطاً هنا…",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = {
                        if (downloadUrl.isNotEmpty()) {
                            IconButton(onClick = { viewModel.setDownloadUrl("") }) {
                                Icon(Icons.Default.Close, contentDescription = "مسح الرابط", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        } else {
                            Icon(Icons.Default.CloudDownload, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        }
                    },
                    trailingIcon = {
                        IconButton(onClick = {
                            val pasted = clipboardManager.getText()?.text
                            if (pasted.isNullOrBlank()) {
                                Toast.makeText(
                                    context,
                                    "الحافظة فارغة — انسخ رابطاً أولاً",
                                    Toast.LENGTH_SHORT
                                ).show()
                            } else {
                                viewModel.setDownloadUrl(pasted)
                            }
                        }) {
                            Icon(Icons.Default.ContentPaste, contentDescription = "لصق الرابط", tint = MaterialTheme.colorScheme.primary)
                        }
                    },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent,
                        focusedTextColor = MaterialTheme.colorScheme.onSurface,
                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface
                    ),
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("download_url_input")
                )
            }

            // Frosted glass entry for WhatsApp Status saver
            FilledTonalButton(
                onClick = {
                    viewModel.refreshWhatsAppStatuses()
                    showWhatsAppStatuses = true
                },
                shape = RoundedCornerShape(18.dp),
                colors = androidx.compose.material3.ButtonDefaults.filledTonalButtonColors(
                    containerColor = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.onSurface
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
                    .heightIn(min = 50.dp)
                    .organizerGlass(
                        shape = RoundedCornerShape(18.dp),
                        tint = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                        borderTint = MaterialTheme.colorScheme.primary,
                        borderAlphaTop = 0.34f,
                        borderAlphaBottom = 0.10f,
                        fillAlphaTop = 0.14f,
                        elevation = 4.dp
                    )
                    .testTag("open_whatsapp_status_button")
            ) {
                Icon(
                    imageVector = Icons.Default.ChatBubbleOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    "حالات واتساب — حفظ قبل الانتهاء",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium
                )
            }

            AnimatedVisibility(visible = isInspecting) {
                // الجولة 9 (ملاحظة علي): بطاقة فحص واضحة
                // باسم المنصة بدل سطر صغير يضيع في الشاشة.
                SectionContainer(
                    title = null,
                    modifier = Modifier.padding(top = 16.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(
                            horizontal = 16.dp, vertical = 14.dp
                        ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.5.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "جاري فحص الرابط…",
                                color = MaterialTheme.colorScheme.onSurface,
                                style = MaterialTheme.typography.titleSmall
                            )
                            // خطوة الفحص الجارية فعلاً (طلب
                            // علي) لا عبارة انتظار عامة.
                            Text(
                                text = inspectionStep
                                    ?: "لحظات وتظهر الجودات المتاحة",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth(),
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = linkInspection != null,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                linkInspection?.let { info ->
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Spacer(modifier = Modifier.height(14.dp))
                        // الجودة المختارة تُعاد عند كل فحص جديد
                        // (مفتاح info.url) إلى الأصلية (قرار علي
                        // 2026-12-28)؛ والمستخدم يغيّرها من القائمة.
                        var selectedQualityOption by remember(info.url) {
                            mutableStateOf(
                                selectOriginalQualityOption(info.resolvedOptions)
                                    ?: info.resolvedOptions.firstOrNull()
                            )
                        }
                if (info.isSupportedPlatformPage) {
                    SectionContainer(title = null) {
                        Column(
                            modifier = Modifier
                                .heightIn(max = inspectionCardMaxHeight)
                                .verticalScroll(rememberScrollState())
                                .padding(16.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Public,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "رابط منصة خارجية: \u2066${info.platformName}\u2069",
                                    color = MaterialTheme.colorScheme.onSurface,
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            // v1.0.21 (الشريحة 5): السبب الدقيق بدل
                            // النص العام الواحد («لا يمكن تنزيلها»)
                            // — يقول ما يفعله التطبيق في هذه النسخة
                            // ولماذا، لا ما «لا يمكن» عموماً.
                            if (info.refusalReason != null) {
                                Text(
                                    text = info.refusalReason,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            if (info.showRecheck) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "يمكنك إعادة الفحص أو فتح الرابط في متصفح التطبيق لالتقاط الفيديو مباشرة.",
                                    color = MaterialTheme.colorScheme.primary,
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                            // v1.0.21 (الشريحة 5): الرابط النهائي
                            // بعد حلّ إعادة التوجيه — تسمية عربية
                            // RTL في سطر، والرابط نفسه LTR في سطر
                            // مستقل بملء العرض (حارس التفاف النص:
                            // رابط طويل بلا فراغات داخل نص عربي
                            // كان سيفيض من البطاقة؛ الفصل يبقي كلاً
                            // في اتجاهه ويلتف الرابط بحرية).
                            if (info.resolvedUrl != null && info.resolvedUrl != info.url) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "الرابط النهائي:",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Text(
                                    text = info.resolvedUrl,
                                    color = MaterialTheme.colorScheme.primary,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                            if (info.showRecheck) {
                                FilledTonalButton(
                                    onClick = { inAppBrowserUrl = info.resolvedUrl ?: info.url },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("open_in_app_browser_button")
                                ) {
                                    Icon(Icons.Default.Public, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("فتح في متصفح التطبيق", style = MaterialTheme.typography.labelLarge)
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                                OutlinedButton(
                                    onClick = { viewModel.recheckDownloadUrl() },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("recheck_link_button")
                                ) {
                                    Text("إعادة فحص الرابط", style = MaterialTheme.typography.labelLarge)
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                                OutlinedButton(
                                    onClick = {
                                        openUrlInBrowser(context, info.resolvedUrl ?: info.url) {
                                            Toast.makeText(
                                                context,
                                                "لا يوجد متصفح متاح لفتح هذا الرابط",
                                                Toast.LENGTH_LONG
                                            ).show()
                                        }
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("open_external_platform_button")
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("فتح الرابط في المتصفح", style = MaterialTheme.typography.labelLarge)
                                }
                            } else {
                                FilledTonalButton(
                                    onClick = {
                                        openUrlInBrowser(context, info.resolvedUrl ?: info.url) {
                                            Toast.makeText(
                                                context,
                                                "لا يوجد متصفح متاح لفتح هذا الرابط",
                                                Toast.LENGTH_LONG
                                            ).show()
                                        }
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("open_external_platform_button")
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("فتح الرابط في المتصفح", style = MaterialTheme.typography.labelLarge)
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                                OutlinedButton(
                                    onClick = { inAppBrowserUrl = info.resolvedUrl ?: info.url },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("open_in_app_browser_button")
                                ) {
                                    Icon(Icons.Default.Public, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("فتح في متصفح التطبيق", style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                    }
                } else {
                    SectionContainer(title = null) {
                        Column(
                            modifier = Modifier
                                .heightIn(max = inspectionCardMaxHeight)
                                .verticalScroll(rememberScrollState())
                                .padding(14.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                if (info.thumbnailUrl.isNotBlank()) {
                                    AsyncImage(
                                        model = info.thumbnailUrl,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(width = 96.dp, height = 64.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (isInventedFallbackName(info.suggestedFileName)) {
                                            "اسم الملف غير معروف"
                                        } else {
                                            info.suggestedFileName
                                        },
                                        color = MaterialTheme.colorScheme.onSurface,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    val displayedSizeBytes =
                                        selectedQualityOption?.sizeBytes
                                            ?.takeIf { it > 0 }
                                            ?: info.contentLengthBytes
                                    val sizeStr = if (displayedSizeBytes > 0) {
                                        formatSize(displayedSizeBytes)
                                    } else {
                                        "حجم غير محدد"
                                    }
                                    val typeLabel = mediaTypeArabicLabel(info.detectedMediaType)
                                    val mimeDetail = info.mimeType?.let { " (\u2066$it\u2069)" } ?: ""
                                    val resumeLabel = when {
                                        info.resolvedOptions.isNotEmpty() -> ""
                                        info.supportsRange -> " • يدعم الاستئناف"
                                        else -> " • تحميل متواصل"
                                    }
                                    val platformLabel =
                                        if (info.platformName != "رابط مباشر") {
                                            "\u2066${info.platformName}\u2069 • "
                                        } else {
                                            ""
                                        }
                                    Text(
                                        text = "$platformLabel$typeLabel$mimeDetail • \u2066$sizeStr\u2069$resumeLabel",
                                        color = MaterialTheme.colorScheme.primary,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }

                            if (info.resolvedOptions.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = FACEBOOK_PERSONAL_USE_NOTE,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                var qualityMenuExpanded by remember(info.url) { mutableStateOf(false) }
                                val activeOption = selectedQualityOption ?: info.resolvedOptions.first()
                                val activeOptionSize = if (activeOption.sizeBytes > 0) {
                                    formatSize(activeOption.sizeBytes)
                                } else {
                                    "≈ ${formatSize(com.example.media.estimatedBytesPerMinute(activeOption.quality))}/دقيقة"
                                }
                                val activeOptionLabel = com.example.media.resolvedOptionLabel(activeOption, activeOptionSize)

                                Box(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .organizerGlass(
                                                shape = RoundedCornerShape(14.dp),
                                                borderTint = MaterialTheme.colorScheme.primary,
                                                borderAlphaTop = 0.34f,
                                                borderAlphaBottom = 0.10f,
                                                fillAlphaTop = 0.14f,
                                                elevation = 4.dp
                                            )
                                            .clickable { qualityMenuExpanded = true }
                                            .padding(horizontal = 14.dp, vertical = 12.dp)
                                            .testTag("quality_dropdown_button"),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Tune,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = "الجودة: ",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Text(
                                                text = "\u2066$activeOptionLabel\u2069",
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Icon(
                                            imageVector = Icons.Default.KeyboardArrowDown,
                                            contentDescription = "اختر الجودة",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }

                                    DropdownMenu(
                                        expanded = qualityMenuExpanded,
                                        onDismissRequest = { qualityMenuExpanded = false }
                                    ) {
                                        info.resolvedOptions.forEachIndexed { optionIndex, option ->
                                            val optionSize = if (option.sizeBytes > 0) {
                                                formatSize(option.sizeBytes)
                                            } else {
                                                "≈ ${formatSize(com.example.media.estimatedBytesPerMinute(option.quality))}/دقيقة"
                                            }
                                            val optionLabel = com.example.media.resolvedOptionLabel(option, optionSize)
                                            val isSelected = selectedQualityOption?.url == option.url
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = "\u2066$optionLabel\u2069",
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                                    )
                                                },
                                                leadingIcon = if (isSelected) {
                                                    {
                                                        Icon(
                                                            imageVector = Icons.Default.Check,
                                                            contentDescription = null,
                                                            tint = MaterialTheme.colorScheme.primary,
                                                            modifier = Modifier.size(18.dp)
                                                        )
                                                    }
                                                } else null,
                                                onClick = {
                                                    selectedQualityOption = option
                                                    qualityMenuExpanded = false
                                                },
                                                modifier = Modifier.testTag(
                                                    "facebook_quality_${option.quality.name.lowercase()}_${optionIndex}_button"
                                                )
                                            )
                                        }
                                    }
                                }
                            }

                            if (!info.errorNote.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = info.errorNote,
                                    color = MaterialTheme.colorScheme.tertiary,
                                    style = MaterialTheme.typography.bodySmall
                                )
                                // v1.0.21 (الشريحة 2): إعادة فحص
                                // صريحة — فشل عابر (مهلة 10 ثوانٍ
                                // على 2G) كان يترك المستخدم عالقاً:
                                // الأزرار الاحتياطية تختفي بعد الفحص،
                                // والطريق الوحيد لإعادة الفحص كان
                                // تحرير الرابط يدوياً (غير مكتشَف).
                                Spacer(modifier = Modifier.height(12.dp))
                                OutlinedButton(
                                    onClick = {
                                        viewModel.recheckDownloadUrl()
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .testTag("recheck_link_button")
                                ) {
                                    Text("إعادة فحص الرابط", style = MaterialTheme.typography.labelLarge)
                                }
                            }

                            // الجولة 12 (P0): زرّا الفيديو/الصوت
                            // بخيار من نوعهما فعلاً — صوت فقط لا
                            // يُنزَّل فيديو، وفيديو لا يبقى كاملاً
                            // في مكتبة الصوت (يُفصَل صوته)، وغياب
                            // الخيار يُعطِّل الزر مع ملاحظة صادقة.
                            // اسم ملف العمل المختار يحمل
                            // تسميته عند تعدد الأعمال المميزة
                            // فلا تتطابق أسماء فيديوهات المنشور.
                            val downloadFileName = run {
                                val label = selectedQualityOption?.label
                                val distinctLabels = info.resolvedOptions
                                    .mapNotNull { it.label }.distinct()
                                if (!label.isNullOrBlank() &&
                                    distinctLabels.size > 1 &&
                                    !isInventedFallbackName(
                                        info.suggestedFileName
                                    )
                                ) {
                                    "${info.suggestedFileName} - $label"
                                } else {
                                    info.suggestedFileName
                                }
                            }
                            val videoChoice = if (
                                info.resolvedOptions.isNotEmpty()
                            ) {
                                videoDownloadChoice(
                                    info.resolvedOptions,
                                    selectedQualityOption
                                )
                            } else null
                            val audioChoice = if (
                                info.resolvedOptions.isNotEmpty()
                            ) {
                                audioDownloadChoice(
                                    info.resolvedOptions,
                                    selectedQualityOption
                                )
                            } else null
                            val directKinds = if (
                                info.resolvedOptions.isEmpty()
                            ) {
                                directDownloadKindAvailability(
                                    info.url,
                                    info.detectedMediaType,
                                    info.mimeType
                                )
                            } else null
                            val videoAvailable =
                                videoChoice is DownloadKindChoice.Available ||
                                    directKinds?.video == true
                            val audioAvailable =
                                audioChoice is DownloadKindChoice.Available ||
                                    directKinds?.audio == true
                            val kindNotes = listOfNotNull(
                                (videoChoice as?
                                    DownloadKindChoice.Unavailable)?.reason,
                                (audioChoice as?
                                    DownloadKindChoice.Unavailable)?.reason,
                                directKinds?.note
                            ).distinct()

                            Spacer(modifier = Modifier.height(12.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = {
                                        onRequestNotificationPermission()
                                        val chosen = videoChoice as?
                                            DownloadKindChoice.Available
                                        if (chosen != null) {
                                            viewModel.requestDownload(
                                                context,
                                                chosen.url,
                                                MediaType.VIDEO,
                                                downloadFileName,
                                                knownTotalBytes = chosen.sizeBytes,
                                                originUrl = info.originUrl,
                                                // خيار DASH بصوت منفصل
                                                // يُدمَج بعد الاكتمال.
                                                audioUrl = chosen.audioUrl,
                                                needsAudioMux = chosen.needsAudioMux,
                                                expiresAtMs = chosen.expiresAtMs,
                                                sourceChannel = info.sourceChannel,
                                                thumbnailUrl = info.thumbnailUrl,
                                                // درجة HLS بجودة
                                                // المستخدم لا الأعلى.
                                                hlsTargetHeight = com.example.media.hlsTargetHeightForQuality(chosen.quality),
                                                // الجولة 17: هوية
                                                // الوسيط المختار
                                                // لاستئناف نفسه.
                                                mediaLabel = chosen.label.orEmpty()
                                            )
                                        } else if (directKinds?.video == true) {
                                            viewModel.requestDownload(context, info.url, MediaType.VIDEO, info.suggestedFileName, originUrl = info.originUrl, sourceChannel = info.sourceChannel, thumbnailUrl = info.thumbnailUrl)
                                        }
                                    },
                                    enabled = info.errorNote == null &&
                                        videoAvailable,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("download_video_button")
                                ) {
                                    Icon(Icons.Default.VideoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("تحميل فيديو", style = MaterialTheme.typography.labelLarge)
                                }

                                Button(
                                    onClick = {
                                        onRequestNotificationPermission()
                                        val chosen = audioChoice as?
                                            DownloadKindChoice.Available
                                        if (chosen != null) {
                                            viewModel.requestDownload(
                                                context,
                                                chosen.url,
                                                MediaType.AUDIO,
                                                downloadFileName,
                                                knownTotalBytes = chosen.sizeBytes,
                                                originUrl = info.originUrl,
                                                expiresAtMs = chosen.expiresAtMs,
                                                sourceChannel = info.sourceChannel,
                                                thumbnailUrl = info.thumbnailUrl,
                                                // مصدر فيديو يُفصَل
                                                // صوته إلى .m4a.
                                                needsAudioSplit = chosen.needsAudioSplit,
                                                hlsTargetHeight = com.example.media.hlsTargetHeightForQuality(chosen.quality),
                                                // الجولة 17: هوية
                                                // الوسيط المختار
                                                // لاستئناف نفسه.
                                                mediaLabel = chosen.label.orEmpty()
                                            )
                                        } else if (directKinds?.audio == true) {
                                            viewModel.requestDownload(
                                                context,
                                                info.url,
                                                MediaType.AUDIO,
                                                downloadFileName,
                                                originUrl = info.originUrl,
                                                sourceChannel = info.sourceChannel,
                                                thumbnailUrl = info.thumbnailUrl,
                                                needsAudioSplit = directKinds.audioNeedsSplit
                                            )
                                        }
                                    },
                                    enabled = info.errorNote == null &&
                                        audioAvailable,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.tertiary,
                                        contentColor = MaterialTheme.colorScheme.onTertiary
                                    ),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("download_audio_button")
                                ) {
                                    Icon(Icons.Default.MusicNote, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("تحميل صوت", style = MaterialTheme.typography.labelLarge)
                                }
                            }
                            if (kindNotes.isNotEmpty() &&
                                info.errorNote == null
                            ) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = kindNotes.joinToString(" • "),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            }
            }
            }

            if (linkInspection == null && !isInspecting && downloadUrl.isNotBlank()) {
                // الجولة 12 (P0): رابط معروف النوع من امتداده
                // لا يُصنَّف عكسه حتى قبل الفحص.
                val isLinkText = isHttpUrlText(downloadUrl)
                val fallbackKinds = uninspectedKindAvailability(downloadUrl)
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            onRequestNotificationPermission()
                            viewModel.requestDownload(context, downloadUrl, MediaType.VIDEO)
                        },
                        enabled = isLinkText && fallbackKinds.video,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Default.VideoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("تحميل فيديو", style = MaterialTheme.typography.labelLarge)
                    }

                    Button(
                        onClick = {
                            onRequestNotificationPermission()
                            viewModel.requestDownload(
                                context,
                                downloadUrl,
                                MediaType.AUDIO,
                                needsAudioSplit = fallbackKinds.audioNeedsSplit
                            )
                        },
                        enabled = isLinkText && fallbackKinds.audio,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.tertiary,
                            contentColor = MaterialTheme.colorScheme.onTertiary
                        )
                    ) {
                        Icon(Icons.Default.MusicNote, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("تحميل صوت", style = MaterialTheme.typography.labelLarge)
                    }
                }
                if (!isLinkText) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "هذا ليس رابطاً — الصق رابطاً يبدأ بـ https://",
                        color = MaterialTheme.colorScheme.tertiary,
                        style = MaterialTheme.typography.bodySmall
                    )
                } else if (fallbackKinds.note != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = fallbackKinds.note,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // حاوية واحدة هادئة (طلب علي «قم باضافة
            // حاويات» بعد حكم الازدحام): رأس عنوان+عدد،
            // وصفوف مسطحة بفواصل رفيعة — لا بطاقة ولا
            // ظل لكل تحميل، ولا حاويات متداخلة.
            SectionContainer(
                title = "التحميلات الحالية",
                countText = "${activeDownloads.size}",
                modifier = Modifier
                    .weight(1f)
                    .padding(bottom = 16.dp)
            ) {
                // v1.0.21 (الشريحة 5.3): ملاحظة قصّ السقف —
                // تظهر فقط عند قصّ فعلي، داخل الحاوية تحت
                // رأسها، مع زر إغلاق. النص weight(1f) بلا
                // maxLines=1 (حارس التفاف النص).
                downloadCapTrimNote?.let { note ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(
                            start = 16.dp, end = 4.dp
                        )
                    ) {
                        Text(
                            text = note,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { viewModel.dismissDownloadCapNote() },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "إغلاق",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                if (activeDownloads.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(horizontal = 24.dp, vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(62.dp)
                                .organizerGlass(
                                    shape = CircleShape,
                                    borderTint = MaterialTheme.colorScheme.primary,
                                    borderAlphaTop = 0.36f,
                                    borderAlphaBottom = 0.08f,
                                    fillAlphaTop = 0.14f,
                                    elevation = 4.dp
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.CloudDownload,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = "لا توجد تحميلات نشطة",
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "الصق رابطاً بالأعلى وستظهر تحميلاتك هنا",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    LazyColumn(
                        state = downloadsListState,
                        modifier = Modifier.weight(1f),
                        // حشوة سفلية تتيح تمرير آخر صف فوق
                        // شريط التنقل العائم.
                        contentPadding = PaddingValues(bottom = 72.dp)
                    ) {
                        itemsIndexed(
                            activeDownloads,
                            key = { _, download -> download.id }
                        ) { index, download ->
                        DownloadCard(
                            download = download,
                            // الجولة 4: غلاف التنزيل المحفوظ
                            // (منصة/مضمّن/مصغّر/يدوي) على
                            // البطاقة نفسها — يُفحص وجود ملفه
                            // عند تغيّر الحالة فقط لا كل إطار
                            // تقدّم.
                            artworkUri = remember(
                                download.id, download.status,
                                // الجولة 5: الغلاف يُجلب غير متزامن
                                // بعد بدء التحميل دون تغيّر الحالة
                                // فكان يبقى مخفياً طوال التحميل.
                                // دلو تقدّم 10% يعيد الفحص بحدود
                                // 10 مرات لا كل إطار.
                                (download.progress * 10).toInt()
                            ) {
                                viewModel.downloadArtworkUri(download.id)
                            },
                            // v1.0.21 (الشريحة 4): ملاحظة الانتظار
                            // مشتقة حياً من حالة الاتصال.
                            isWaitingForNetwork = shouldShowWaitingForNetwork(
                                download.status,
                                isNetworkAvailable
                            ),
                            onPause = { viewModel.pauseDownload(download.id) },
                            onResume = {
                                onRequestNotificationPermission()
                                viewModel.resumeDownload(download.id)
                            },
                            onPlay = { viewModel.playDownloadedItem(download) },
                            // v1.0.14 (206 — بقية): مشاركة التنزيل
                            // المكتمل — التحويل من الدرز المشترك
                            // downloadItemToMediaItem (التعيين نفسه
                            // الذي يستعمله «تشغيل») ثم الآلية
                            // المشتركة shareMediaItem.
                            onShare = {
                                downloadItemToMediaItem(download)?.let {
                                    shareMediaItem(context, it)
                                }
                            },
                            // البند 130: الحذف لا ينفَّذ مباشرة — يفتح
                            // حوار تأكيد أولاً (التنزيل المكتمل يحذف
                            // ملفه ومدخله نهائياً).
                            onDelete = { pendingDeleteDownload = download },
                            // الجولة 13 (حزمة B): إعادة فحص
                            // الرابط الأصلي واختيار صيغة —
                            // نسخة إضافية، الأصلية كما هي.
                            onRedownload = {
                                viewModel.beginRedownload(download)
                            }
                            )
                            if (index < activeDownloads.lastIndex) {
                                SectionRowDivider()
                            }
                        }
                    }
                }
            }
        }
        }

        // البند 130: حوار تأكيد حذف التنزيل — للمكتمل يشرح أن الملف
        // ومدخله سيُحذفان نهائياً، ولغير المكتمل أنه سيُلغى ويُزال.
        val downloadToDelete = pendingDeleteDownload
        if (downloadToDelete != null) {
            AlertDialog(
                onDismissRequest = { pendingDeleteDownload = null },
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(20.dp),
                title = {
                    Text(
                        text = "حذف التنزيل؟",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                },
                text = {
                    Text(
                        text = if (downloadToDelete.status == DownloadStatus.COMPLETED) {
                            "سيُحذف الملف «${downloadToDelete.fileName}» نهائياً من مجلد التنزيلات ومن المكتبة، ولا يمكن التراجع."
                        } else {
                            "سيُلغى التنزيل «${downloadToDelete.fileName}» ويُحذف من القائمة."
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            viewModel.removeDownload(downloadToDelete.id)
                            pendingDeleteDownload = null
                        },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("حذف", color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { pendingDeleteDownload = null },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("إلغاء")
                    }
                }
            )
        }

        // v1.0.12 (192): حوار تأكيد التنزيل الكبير على اتصال
        // مقيد — يظهر مرة واحدة لكل رابط في الجلسة، ويعرض
        // الحجم الحقيقي من فحص الرابط؛ الإلغاء لا يبدأ شيئاً.
        val meteredPending = pendingMeteredDownload
        if (meteredPending != null) {
            AlertDialog(
                onDismissRequest = { viewModel.dismissPendingMeteredDownload() },
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(20.dp),
                title = {
                    Text(
                        text = "تنزيل كبير على بيانات الهاتف؟",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                },
                text = {
                    Text(
                        text = "أنت على اتصال مقيد (بيانات الهاتف)، وهذا الملف كبير (${formatSize(meteredPending.totalBytes)}). هل تريد بدء التحميل الآن؟",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = { viewModel.confirmPendingMeteredDownload() },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("تحميل الآن", color = MaterialTheme.colorScheme.primary)
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { viewModel.dismissPendingMeteredDownload() },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("إلغاء")
                    }
                }
            )
        }
    }
}

/**
 * صف تحميل مسطح داخل حاوية «التحميلات الحالية»:
 * مصغر صغير، عنوان سطر واحد، حالة+حجم بسطر واحد،
 * تقدم رفيع عند الحاجة، إجراء رئيسي واحد ظاهر
 * (تشغيل/استئناف/إيقاف)، والمشاركة وإعادة التحميل
 * والحذف في قائمة النقاط — بلا بطاقة ولا ظل لكل صف.
 * الاسم والتوقيع ثابتان لاختبارات الجولات السابقة.
 */
@Composable
fun DownloadCard(
    download: DownloadItem,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onPlay: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    // الجولة 13 (حزمة B): إعادة التحميل بصيغة أخرى —
    // للمكتمل فقط، يفتح حوار الصيغ بعد فحص الرابط الأصلي.
    onRedownload: () -> Unit = {},
    // v1.0.21 (الشريحة 4): عنصر QUEUED بلا شبكة يعرض ملاحظة
    // الانتظار في سطر الحالة. تُمرَّر مشتقةً من المتصل (حالة
    // الاتصال الحية)، لا محفوظة في العنصر نفسه.
    isWaitingForNetwork: Boolean = false,
    // الجولة 4: رابط غلاف محفوظ إن وُجد — مصغّر بدل
    // أيقونة النوع.
    artworkUri: String = ""
) {
    val accentColor = when (download.status) {
        DownloadStatus.FAILED -> MaterialTheme.colorScheme.error
        DownloadStatus.PAUSED -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.primary
    }
    var menuExpanded by remember { mutableStateOf(false) }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp)
            .testTag("download_item_${download.id}")
    ) {
        // مصغر صغير: الغلاف المحفوظ إن وُجد، وإلا أيقونة
        // النوع على سطح هادئ — بلا شارة حالة فوقه، فالحالة
        // مكتوبة في سطرها.
        Box(
            modifier = Modifier
                .size(46.dp)
                .organizerGlass(
                    shape = RoundedCornerShape(14.dp),
                    borderTint = accentColor,
                    borderAlphaTop = 0.28f,
                    borderAlphaBottom = 0.08f,
                    fillAlphaTop = 0.12f,
                    elevation = 2.dp
                ),
            contentAlignment = Alignment.Center
        ) {
            if (artworkUri.isNotBlank()) {
                val fallbackPainter = rememberVectorPainter(
                    if (download.mediaType == MediaType.VIDEO) {
                        Icons.Default.VideoLibrary
                    } else {
                        Icons.Default.MusicNote
                    }
                )
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(artworkUri)
                        .build(),
                    placeholder = fallbackPainter,
                    error = fallbackPainter,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = if (download.mediaType == MediaType.VIDEO) {
                        Icons.Default.VideoLibrary
                    } else {
                        Icons.Default.MusicNote
                    },
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = displayDownloadFileName(download.fileName),
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            // حالة+حجم (ونسبة عند الجريان) في سطر واحد.
            val statusLine = downloadCardStatusText(
                download, isWaitingForNetwork
            ) + if (
                (download.status == DownloadStatus.DOWNLOADING ||
                    download.status == DownloadStatus.PAUSED) &&
                (download.totalBytes > 0 || download.progress > 0f)
            ) {
                // النسبة فقط — الحجم في نص الحالة أصلاً
                // فلا يتكرر مرتين في السطر الواحد.
                " • ${(download.progress.coerceIn(0f, 1f) * 100).toInt()}%"
            } else {
                ""
            }
            Text(
                text = statusLine,
                color = when (download.status) {
                    DownloadStatus.COMPLETED ->
                        MaterialTheme.colorScheme.primary
                    DownloadStatus.FAILED ->
                        MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            // تقدم رفيع فقط ما دام التحميل لم ينتهِ — المكتمل
            // والفاشل لا يحتاجان شريطاً.
            if (download.status != DownloadStatus.COMPLETED &&
                download.status != DownloadStatus.FAILED
            ) {
                Spacer(modifier = Modifier.height(6.dp))
                if (download.status == DownloadStatus.DOWNLOADING &&
                    download.totalBytes <= 0L &&
                    download.progress <= 0f
                ) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp),
                        color = accentColor,
                        trackColor = MaterialTheme.colorScheme
                            .surfaceContainerHighest,
                        strokeCap = StrokeCap.Round
                    )
                } else {
                    LinearProgressIndicator(
                        progress = {
                            download.progress.coerceIn(0f, 1f)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp),
                        color = accentColor,
                        trackColor = MaterialTheme.colorScheme
                            .surfaceContainerHighest,
                        strokeCap = StrokeCap.Round
                    )
                }
            }
        }
        Spacer(modifier = Modifier.width(4.dp))
        // الإجراء الرئيسي الواحد الظاهر بحسب الحالة.
        when {
            download.status == DownloadStatus.COMPLETED &&
                !download.savedUri.isNullOrBlank() ->
                FilledTonalIconButton(
                    onClick = onPlay,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        Icons.Default.PlayArrow,
                        contentDescription = "تشغيل",
                        modifier = Modifier.size(22.dp)
                    )
                }
            download.status == DownloadStatus.PAUSED ||
                download.status == DownloadStatus.FAILED ->
                FilledTonalIconButton(
                    onClick = onResume,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        Icons.Default.PlayArrow,
                        contentDescription = "استئناف",
                        modifier = Modifier.size(22.dp)
                    )
                }
            download.status == DownloadStatus.DOWNLOADING ||
                download.status == DownloadStatus.QUEUED ->
                IconButton(
                    onClick = onPause,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        Icons.Default.Pause,
                        contentDescription = "إيقاف مؤقت",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            download.status == DownloadStatus.PROCESSING ->
                Box(
                    modifier = Modifier.size(48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            else -> Spacer(modifier = Modifier.width(48.dp))
        }
        // الثانوية في قائمة النقاط: إعادة تحميل ومشاركة
        // للمكتمل، وحذف دائماً (بتأكيده القائم).
        Box {
            IconButton(
                onClick = { menuExpanded = true },
                modifier = Modifier
                    .size(48.dp)
                    .testTag("download_more_${download.id}")
            ) {
                Icon(
                    Icons.Default.MoreVert,
                    contentDescription = "إجراءات إضافية",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
                containerColor = MaterialTheme.colorScheme
                    .surfaceContainerHigh,
                shape = RoundedCornerShape(16.dp)
            ) {
                if (download.status == DownloadStatus.COMPLETED) {
                    DropdownMenuItem(
                        text = { Text("إعادة التحميل بصيغة أخرى") },
                        leadingIcon = {
                            Icon(
                                Icons.Default.Download,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onRedownload()
                        },
                        modifier = Modifier
                            .testTag("redownload_${download.id}")
                    )
                }
                if (download.status == DownloadStatus.COMPLETED &&
                    !download.savedUri.isNullOrBlank()
                ) {
                    DropdownMenuItem(
                        text = { Text("مشاركة") },
                        leadingIcon = {
                            Icon(
                                Icons.Default.Share,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onShare()
                        }
                    )
                }
                DropdownMenuItem(
                    text = {
                        Text(
                            "حذف",
                            color = MaterialTheme.colorScheme.error
                        )
                    },
                    leadingIcon = {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onDelete()
                    }
                )
            }
        }
    }
}

/**
 * v1.0.21 (الشريحة 3) — فتح رابط في متصفح فعلاً، لا في أي
 * تطبيق يعلن الرابط (تطبيق فيسبوك مثلاً). `CATEGORY_BROWSABLE`
 * وحدها لا تستبعد تطبيقاً — فالخوارزمية المثبَّتة: استعلام
 * `queryIntentActivities` لرابط http عام يعطي مجموعة
 * المتصفحات، واستعلامه للرابط المحدد يعطي كل المعالجين،
 * والتقاطع ([selectBrowserPackages]) هو المتصفحات؛ متصفح
 * واحد → `setPackage` عليه؛ عدة متصفحات → منتقٍ مقصور
 * عليها؛ لا متصفح أو فشل الإطلاق → رسالة عبر onNoBrowser
 * (لا ابتلاع صامت). يحتاج إدخال <queries> في البيان
 * (API 30+) ليرى الاستعلام المتصفحات أصلاً.
 */
private fun openUrlInBrowser(
    context: Context,
    url: String,
    onNoBrowser: () -> Unit
) {
    try {
        val pm = context.packageManager
        val genericIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"))
            .addCategory(Intent.CATEGORY_BROWSABLE)
        val genericPackages = pm.queryIntentActivities(
            genericIntent,
            PackageManager.MATCH_DEFAULT_ONLY
        ).map { it.activityInfo.packageName }
        val specificIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            .addCategory(Intent.CATEGORY_BROWSABLE)
        val specific = pm.queryIntentActivities(
            specificIntent,
            PackageManager.MATCH_DEFAULT_ONLY
        )
        val browserPackages = selectBrowserPackages(
            genericPackages,
            specific.map { it.activityInfo.packageName }
        )
        if (browserPackages.isEmpty()) {
            onNoBrowser()
            return
        }
        if (browserPackages.size == 1) {
            context.startActivity(specificIntent.setPackage(browserPackages.first()))
            return
        }
        val browserIntents = browserPackages.map {
            Intent(Intent.ACTION_VIEW, Uri.parse(url))
                .addCategory(Intent.CATEGORY_BROWSABLE)
                .setPackage(it)
        }
        val chooser = Intent(Intent.ACTION_CHOOSER).apply {
            putExtra(Intent.EXTRA_INTENT, browserIntents.first())
            putExtra(Intent.EXTRA_INITIAL_INTENTS, browserIntents.drop(1).toTypedArray())
        }
        context.startActivity(chooser)
    } catch (_: ActivityNotFoundException) {
        onNoBrowser()
    }
}

/**
 * الجولة 4 — نص حالة بطاقة التنزيل درزاً نقياً. الأحجام
 * اللاتينية داخل سطر عربي كانت تُعرض مبعثرة الترتيب
 * (لقطة download-seeded: «MB/ث / 41.01 MB • 1.14 MB
 * 17.17») — تُعزل كل كتلة حجم بعزل ثنائي الاتجاه
 * (LRI/PDI) فتبقى بترتيبها داخل السطر العربي.
 */
/**
 * الجولة 4 — اسم ملف للعرض: امتداد لاتيني بعد رقم في
 * اسم عربي كان يُعرض معكوساً («mp3.1 الجزء» بدل
 * «الجزء 1.mp3» في اللقطة المبذورة) — يُعزل الامتداد
 * وحده بعزل ثنائي الاتجاه فيبقى بترتيبه في آخر الاسم.
 */
internal fun displayDownloadFileName(fileName: String): String {
    val dot = fileName.lastIndexOf('.')
    if (dot <= 0 || dot == fileName.lastIndex) return fileName
    val extension = fileName.substring(dot + 1)
    if (extension.length !in 2..5 ||
        !extension.all { it.isLetterOrDigit() }
    ) {
        return fileName
    }
    // رقم قبل الامتداد («الجزء 1.mp3») يُعزل معه كتلة
    // واحدة وإلا التصق الرقم بعد الامتداد بصرياً.
    var start = dot
    while (start > 0 && fileName[start - 1].isDigit()) start--
    return fileName.substring(0, start) +
        "\u2066" + fileName.substring(start) + "\u2069"
}

/**
 * الجولة 34 — نص مؤشر بطاقة التحميل درزاً نقياً:
 * حجم كلي معروف أو اكتمال = نسبة؛ نسبة معروفة
 * بلا حجم كلي (HLS بالمقاطع) = نسبة وبايتات معاً
 * فلا يبقى «0B» والشريط يمتلئ؛ لا نسبة ولا حجم
 * (chunked) = بايتات حقيقية وحدها بلا «0%» كاذبة.
 */
internal fun downloadCardProgressText(
    download: DownloadItem
): String = when {
    download.totalBytes > 0 ||
        download.status == DownloadStatus.COMPLETED ->
        "${(download.progress.coerceIn(0f, 1f) * 100).toInt()}%"
    download.progress > 0f ->
        "${(download.progress.coerceIn(0f, 1f) * 100).toInt()}% • " +
            formatSize(download.bytesDownloaded)
    else -> formatSize(download.bytesDownloaded)
}

internal fun downloadCardStatusText(
    download: DownloadItem,
    isWaitingForNetwork: Boolean
): String = when (download.status) {
    DownloadStatus.QUEUED ->
        if (isWaitingForNetwork) "بانتظار الاتصال بالإنترنت" else "في الانتظار..."
    DownloadStatus.DOWNLOADING -> {
        val sizePart = if (download.totalBytes > 0) {
            "${formatSize(download.bytesDownloaded)} / " +
                formatSize(download.totalBytes)
        } else {
            formatSize(download.bytesDownloaded)
        }
        val speedPart = if (download.speedBytesPerSec > 0) {
            // «ث» خارج العزل اللاتيني وإلا قفزت يسار الرقم
            // (لقطة الجولة 5: «ث1.14 MB/»).
            " • \u2066${formatSize(download.speedBytesPerSec)}\u2069/ث"
        } else {
            ""
        }
        "جاري التحميل • \u2066$sizePart\u2069$speedPart"
    }
    DownloadStatus.PAUSED ->
        "متوقف مؤقتاً (\u2066${formatSize(download.bytesDownloaded)}\u2069)"
    DownloadStatus.PROCESSING ->
        if (download.mediaType == MediaType.AUDIO) {
            "اكتمل التنزيل — جاري فصل الصوت..."
        } else {
            "اكتمل التنزيل — جاري دمج الصوت..."
        }
    DownloadStatus.COMPLETED ->
        "تم الحفظ (\u2066${formatSize(download.bytesDownloaded)}\u2069)"
    DownloadStatus.FAILED -> download.errorMessage ?: "فشل التحميل"
}

internal fun formatSize(bytes: Long): String {
    val raw = when {
        bytes <= 0L -> "0 B"
        bytes < 1024L -> "$bytes B"
        else -> {
            val kb = bytes / 1024.0
            if (kb < 1024.0) {
                String.format(Locale.US, "%.1f KB", kb)
            } else {
                val mb = kb / 1024.0
                if (mb < 1024.0) {
                    String.format(Locale.US, "%.2f MB", mb)
                } else {
                    String.format(Locale.US, "%.2f GB", mb / 1024.0)
                }
            }
        }
    }
    // الجولة 32 (حزمة E): الحجم وحده في سطر عربي كان
    // يُعرض معكوساً («B 0» في لقطة بطاقة الانتظار) —
    // العزل هنا مرة واحدة لكل عارضيه، والعزل المزدوج
    // عند من يعزله أصلاً غير مؤذٍ.
    return "\u2066$raw\u2069"
}

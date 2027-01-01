package com.example.ui.screens

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FolderShared
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.media.MediaItemData
import com.example.media.MediaPlayerViewModel
import com.example.media.MediaSearchPreviewItem
import com.example.media.MediaType
import com.example.media.ORGANIZER_QUICK_PROMPTS
import com.example.media.OrganizerChatMessage
import com.example.media.OrganizerMood
import com.example.media.PendingActionStatus
import com.example.media.PendingToolAction
import com.example.media.FirebaseInitState
import com.example.media.FirebaseInitStatus
import com.example.media.SmartAudioTaskState
import com.example.media.SmartSortViewModel
import com.example.media.formatSortEta
import com.example.ui.components.EmptyLibraryGlassCard
import com.example.ui.components.MediaArtworkThumb
import com.example.ui.components.MediaTimeFormatter

/**
 * "منظّم الوسائط": Frosted glassmorphic conversational workspace with a living
 * aurora background whose colors and motion react smoothly to Gemini's live state.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmartSortScreen(
    mediaViewModel: MediaPlayerViewModel,
    smartSortViewModel: SmartSortViewModel,
    onOpenSettings: () -> Unit,
    headerNotice: (@Composable () -> Unit)? = null
) {
    val allAudios by mediaViewModel.allAudios.collectAsState()
    val allVideos by mediaViewModel.allVideos.collectAsState()
    val folders by smartSortViewModel.folders.collectAsState()
    val messages by smartSortViewModel.chatMessages.collectAsState()
    val isSending by smartSortViewModel.isSending.collectAsState()
    val activeToolStatus by smartSortViewModel.activeToolStatus.collectAsState()
    val organizerMood by smartSortViewModel.organizerMood.collectAsState()
    val includeAudioSamples by smartSortViewModel.includeAudioSamples.collectAsState()
    val audioSortState by smartSortViewModel.audioState.collectAsState()
    val canRollbackSort by smartSortViewModel.canRollbackSort.collectAsState()
    val canUndoBulkMove by smartSortViewModel.canUndoBulkMove.collectAsState()
    val canUndoFileOperation by smartSortViewModel.canUndoFileOperation.collectAsState()
    val sortDecisionLog by smartSortViewModel.sortDecisionLog.collectAsState()
    val learnedRules by smartSortViewModel.learnedRules.collectAsState()
    val learnedLog by smartSortViewModel.learnedLog.collectAsState()
    val nightSortEnabled by smartSortViewModel.nightSortEnabled.collectAsState()
    val morningReport by smartSortViewModel.morningReport.collectAsState()
    val firebaseInitState by FirebaseInitStatus.state.collectAsState()

    LaunchedEffect(Unit) { smartSortViewModel.refreshNightSortState() }

    val moodPalette = rememberAnimatedMoodPalette(organizerMood)
    val audiosById = remember(allAudios) { allAudios.associateBy { it.id } }
    val videosById = remember(allVideos) { allVideos.associateBy { it.id } }

    val context = LocalContext.current
    var inputText by rememberSaveable { mutableStateOf("") }
    var showFoldersSheet by remember { mutableStateOf(false) }
    var showFixAllSheet by remember { mutableStateOf(false) }
    // علي 2026-12-31: المحادثة تفتح على آخر رسالة
    // مباشرة لا من أولها. الحالة تبدأ عند آخر عنصر إن
    // كانت الرسائل محملة، وأول وصول غير فارغ يقفز
    // فوراً (scrollToItem لا animate) لآخر رسالة.
    // قائمة معكوسة (آخر رسالة أول عنصر في الأسفل):
    // تفتح على آخر رسالة ببنائها ولو حُمّلت الرسائل
    // متأخرة، بلا قفز ولا تمرير من الأول (علي 2027-01-01).
    val listState = rememberLazyListState()
    val lastTextLength = (messages.lastOrNull() as? OrganizerChatMessage.AssistantText)?.text?.length ?: 0

    val voiceInputLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
            if (!spoken.isNullOrBlank()) {
                inputText = if (inputText.isBlank()) spoken else "$inputText $spoken"
            }
        }
    }

    fun launchVoiceInput() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "تحدّث مع منظّم الوسائط…")
        }
        try {
            voiceInputLauncher.launch(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "خدمة التعرف على الصوت غير متوفرة على هذا الجهاز.", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(messages.size, isSending, lastTextLength) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(0)
        }
    }

    fun submitMessage(text: String) {
        val trimmed = text.trim()
        if (trimmed.isBlank() || isSending) return
        smartSortViewModel.sendChatMessage(trimmed, mediaViewModel)
        inputText = ""
    }

    OrganizerGlassBackground(
        mood = organizerMood,
        palette = moodPalette,
        // بلا imePadding هنا: الحجز السفلي المتأقلم مع
        // ارتفاع الكيبورد يُحسب مرة واحدة في جذر Scaffold
        // (MainActivity/ImeAdaptation)؛ إضافته هنا فوق حجز
        // الشريط السفلي كانت تحسب الكيبورد مرتين وتترك فجوة
        // فارغة بين خانة الكتابة والكيبورد (لقطة علي
        // 2026-12-27).
        modifier = Modifier.fillMaxSize()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            TopAppBar(
                windowInsets = WindowInsets(0),
                title = {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "منظّم الوسائط",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(moodPalette.orbPrimary)
                            )
                        }
                        // Explicit Arabic labels prevent RTL/LTR BiDi number scrambling.
                        Text(
                            text = "الصوت: ${allAudios.size}  •  الفيديو: ${allVideos.size}  •  المجلدات: ${folders.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                actions = {
                    GlassHeaderIconButton(
                        icon = Icons.Default.FolderShared,
                        contentDescription = "مجلدات الأشخاص",
                        tint = if (folders.isNotEmpty()) moodPalette.orbPrimary
                        else MaterialTheme.colorScheme.onSurface,
                        onClick = { showFoldersSheet = true },
                        modifier = Modifier.testTag("organizer_folders_button")
                    )
                    if (messages.isNotEmpty()) {
                        Spacer(Modifier.width(4.dp))
                        GlassHeaderIconButton(
                            icon = Icons.Default.AddComment,
                            contentDescription = "محادثة جديدة",
                            tint = MaterialTheme.colorScheme.onSurface,
                            onClick = { smartSortViewModel.clearChat() },
                            modifier = Modifier.testTag("organizer_new_chat_button")
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    GlassHeaderIconButton(
                        icon = Icons.Default.Settings,
                        contentDescription = "الإعدادات",
                        tint = MaterialTheme.colorScheme.onSurface,
                        onClick = onOpenSettings,
                        modifier = Modifier.testTag("organizer_settings_button")
                    )
                    Spacer(Modifier.width(6.dp))
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent
                )
            )

            headerNotice?.invoke()

            // 3070: فشل تهيئة Firebase حالة مفسَّرة في الواجهة لا سجل فقط.
            (firebaseInitState as? FirebaseInitState.Failed)?.let { failed ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .organizerGlass(
                            shape = RoundedCornerShape(16.dp),
                            borderTint = MaterialTheme.colorScheme.error,
                            borderAlphaTop = 0.55f,
                            borderAlphaBottom = 0.18f,
                            fillAlphaTop = 0.18f,
                            elevation = 8.dp
                        )
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                        .testTag("organizer_firebase_init_error"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error
                    )
                    Text(
                        text = failed.userMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            // أدوات المنظّم مطوية افتراضياً (علي 2027-01-01:
            // الشاشة مزدحمة والمحادثة مضغوطة) — المحادثة
            // هي الأساس وتأخذ معظم الشاشة، والمفاتيح وذاكرة
            // القرارات و«أصلح كل شيء» خلف هذا الصف الواحد.
            var showOrganizerTools by rememberSaveable { mutableStateOf(false) }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "أدوات المنظّم",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = { showOrganizerTools = !showOrganizerTools },
                    modifier = Modifier.testTag("organizer_tools_toggle")
                ) { Text(if (showOrganizerTools) "إخفاء" else "عرض") }
            }
            if (showOrganizerTools) {
                // 3362: موافقة صريحة محفوظة (افتراضياً مغلقة) قبل أي رفع عينات صوتية.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "رفع عينات صوتية قصيرة للفرز الذكي",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (includeAudioSamples) {
                                "مفعّل بموافقتك: قد تُرفع عينات قصيرة عند الفرز."
                            } else {
                                "مغلق: الفرز بالبيانات الوصفية فقط، ولا تُرفع أي عينات."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = includeAudioSamples,
                        onCheckedChange = { smartSortViewModel.setIncludeAudioSamples(it) },
                        modifier = Modifier.testTag("organizer_include_audio_samples_switch")
                    )
                }

                // فرز ليلي تلقائي: مغلق افتراضياً، تفعيل صريح
                // فقط، عند الشحن والواي فاي وحدهما.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "فرز ليلي تلقائي",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (nightSortEnabled) {
                                "مفعّل: يفرز ليلاً عند الشحن والواي فاي فقط، " +
                                    "وتقرير صباحي قصير واحد هنا."
                            } else {
                                "مغلق: فعّله بنفسك إن أردت فرزاً ليلياً عند " +
                                    "الشحن والواي فاي فقط."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = nightSortEnabled,
                        onCheckedChange = {
                            smartSortViewModel.setNightSortEnabled(it)
                        },
                        modifier = Modifier.testTag("organizer_night_sort_switch")
                    )
                }

                // بطاقة التقرير الصباحي الواحدة.
                morningReport?.let { report ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                            .organizerGlass(
                                shape = RoundedCornerShape(16.dp),
                                borderTint = moodPalette.borderTint,
                                borderAlphaTop = 0.4f,
                                borderAlphaBottom = 0.12f,
                                fillAlphaTop = 0.14f,
                                elevation = 6.dp
                            )
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .testTag("organizer_morning_report_card"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "تقرير الفرز الليلي",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = report.arabicSummary,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(
                            onClick = { smartSortViewModel.dismissMorningReport() },
                            modifier = Modifier.testTag(
                                "organizer_morning_report_dismiss"
                            )
                        ) { Text("حسناً") }
                    }
                }

                // ذاكرة قرارات المنظّم: قواعد تعلّمها من تصحيحاتك
                // (سبب كل قاعدة وحذفها) وآخر القرارات لتأكيدها/رفضها.
                var showLearned by remember { mutableStateOf(false) }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "ذاكرة قرارات المنظّم",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (learnedRules.isEmpty()) {
                                    "لا قواعد بعد: انقل مقطعاً أو أكّد/ارفض " +
                                        "إسناداً فيتعلّم المشابه محلياً بلا سؤال."
                                } else {
                                    "${learnedRules.size} قاعدة من تصحيحاتك " +
                                        "تُطبق على المشابه محلياً بلا سؤال."
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(
                            onClick = { showLearned = !showLearned },
                            modifier = Modifier.testTag("organizer_learned_toggle")
                        ) { Text(if (showLearned) "إخفاء" else "عرض") }
                    }
                    if (showLearned) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 320.dp)
                                .verticalScroll(rememberScrollState())
                                .testTag("organizer_learned_rules_list"),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            // آخر قرارات الفرز: تأكيد/رفض يصنع قاعدة.
                            val recentDecisions = sortDecisionLog
                                .distinctBy { it.itemId }
                                .takeLast(5)
                                .reversed()
                            for (decision in recentDecisions) {
                                val item = audiosById[decision.itemId]
                                    ?: videosById[decision.itemId]
                                if (item == null ||
                                    decision.personName ==
                                    com.example.media.AI_UNASSIGNED_FOLDER_NAME
                                ) {
                                    continue
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement =
                                        Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "«${item.title}» ← " +
                                            "${decision.personName} " +
                                            "(${decision.source.arabicLabel})",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme
                                            .onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(
                                        onClick = {
                                            smartSortViewModel.confirmAssignment(
                                                item, decision.personName
                                            )
                                        },
                                        modifier = Modifier.testTag(
                                            "organizer_decision_confirm"
                                        )
                                    ) { Text("تأكيد") }
                                    TextButton(
                                        onClick = {
                                            smartSortViewModel.rejectAssignment(
                                                item, decision.personName
                                            )
                                        },
                                        modifier = Modifier.testTag(
                                            "organizer_decision_reject"
                                        )
                                    ) { Text("رفض") }
                                }
                            }
                            for (rule in learnedRules) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement =
                                        Arrangement.spacedBy(6.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${rule.kind.arabicLabel}: " +
                                                rule.arabicSummary,
                                            style = MaterialTheme.typography
                                                .labelMedium,
                                            color = MaterialTheme.colorScheme
                                                .onSurface
                                        )
                                        Text(
                                            text = rule.reason +
                                                if (rule.appliedCount > 0) {
                                                    " • طُبّقت ${rule.appliedCount} مرة"
                                                } else {
                                                    ""
                                                },
                                            style = MaterialTheme.typography
                                                .labelSmall,
                                            color = MaterialTheme.colorScheme
                                                .onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    TextButton(
                                        onClick = {
                                            smartSortViewModel
                                                .deleteLearnedRule(rule.id)
                                        },
                                        modifier = Modifier.testTag(
                                            "organizer_learned_rule_delete"
                                        )
                                    ) { Text("حذف") }
                                }
                            }
                            for (entry in learnedLog.take(10)) {
                                Text(
                                    text = entry.text,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                // دفعة 6: «أصلح كل شيء» — تقرير قبل التنفيذ وتراجع بعده.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = { showFixAllSheet = true },
                        modifier = Modifier.testTag("organizer_fixall_button")
                    ) { Text("أصلح كل شيء") }
                    Text(
                        text = "مجلدات فارغة/غير أشخاص، مكررات بالبصمة، " +
                            "نسخة احتياطية وتراجع",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

            }

            // فرز واسع النطاق: تقدم منجز/متبقٍ ووقت تقديري وتحكم كامل.
            (audioSortState as? SmartAudioTaskState.Working)?.let { working ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .organizerGlass(
                            shape = RoundedCornerShape(16.dp),
                            borderTint = moodPalette.borderTint,
                            borderAlphaTop = 0.4f,
                            borderAlphaBottom = 0.12f,
                            fillAlphaTop = 0.14f,
                            elevation = 6.dp
                        )
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                        .testTag("organizer_sort_progress_card"),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = working.stageLabel,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    LinearProgressIndicator(
                        progress = { working.progress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "أُنجز ${working.processedCount} • متبقٍ ${working.remainingCount}" +
                            (working.etaMs?.takeIf { it > 0 }?.let {
                                " • الوقت المتبقي تقديرياً ${formatSortEta(it)}"
                            } ?: "") +
                            " • طلبات Gemini: ${working.geminiRequestsDone} منجزة، " +
                            "${working.geminiRequestsRemaining} باقية",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (sortDecisionLog.isNotEmpty()) {
                        val last = sortDecisionLog.last()
                        Text(
                            text = "آخر قرار: ${last.personName} — ${last.reason} " +
                                "(${last.source.arabicLabel})",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (working.paused || working.resumable) {
                            Button(
                                onClick = {
                                    smartSortViewModel.resumeAudioSort(allAudios, allVideos)
                                },
                                modifier = Modifier.testTag("organizer_sort_resume_button")
                            ) { Text("استئناف") }
                        } else {
                            OutlinedButton(
                                onClick = { smartSortViewModel.pauseAudioSort() },
                                modifier = Modifier.testTag("organizer_sort_pause_button")
                            ) { Text("إيقاف مؤقت") }
                        }
                        OutlinedButton(
                            onClick = { smartSortViewModel.cancelAudioSort() },
                            modifier = Modifier.testTag("organizer_sort_cancel_button")
                        ) { Text("إلغاء") }
                        if (canRollbackSort) {
                            TextButton(
                                onClick = { smartSortViewModel.rollbackLastSort() },
                                modifier = Modifier.testTag("organizer_sort_rollback_button")
                            ) { Text("تراجع عن الفرز") }
                        }
                    }
                }
            }
            if (audioSortState !is SmartAudioTaskState.Working &&
                (canRollbackSort || canUndoBulkMove || canUndoFileOperation)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.End
                ) {
                    if (canUndoBulkMove) {
                        TextButton(
                            onClick = { smartSortViewModel.undoBulkMove() },
                            modifier = Modifier.testTag("organizer_bulk_move_undo_button")
                        ) { Text("تراجع عن عملية المجلدات") }
                    }
                    if (canUndoFileOperation) {
                        TextButton(
                            onClick = { smartSortViewModel.undoLastFileOperation(mediaViewModel) },
                            modifier = Modifier.testTag("organizer_file_op_undo_button")
                        ) { Text("تراجع عن عملية الملفات") }
                    }
                    if (canRollbackSort) {
                        TextButton(
                            onClick = { smartSortViewModel.rollbackLastSort() },
                            modifier = Modifier.testTag("organizer_sort_rollback_button")
                        ) { Text("تراجع عن آخر فرز") }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                if (messages.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (allAudios.isEmpty() && allVideos.isEmpty()) {
                            EmptyLibraryGlassCard(
                                viewModel = mediaViewModel,
                                accentColor = moodPalette.orbPrimary
                            )
                            Spacer(Modifier.height(22.dp))
                        }
                        OrganizerGlassWelcome(
                            mood = organizerMood,
                            palette = moodPalette,
                            onPickPrompt = { submitMessage(it) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        reverseLayout = true,
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("organizer_chat_list"),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(messages.asReversed(), key = { it.id }) { message ->
                            AnimatedChatEntry {
                                when (message) {
                                    is OrganizerChatMessage.UserText -> GlassUserBubble(
                                        text = message.text,
                                        palette = moodPalette
                                    )
                                    is OrganizerChatMessage.AssistantText -> GlassAssistantBubble(
                                        text = message.text,
                                        mood = organizerMood,
                                        palette = moodPalette
                                    )
                                    is OrganizerChatMessage.ToolResultCard -> GlassToolResultCard(
                                        card = message,
                                        palette = moodPalette
                                    )
                                    is OrganizerChatMessage.SearchResultsCard -> GlassSearchResultsCard(
                                        card = message,
                                        palette = moodPalette,
                                        resolveItem = { preview ->
                                            if (preview.mediaType == MediaType.AUDIO) audiosById[preview.id]
                                            else videosById[preview.id]
                                        },
                                        onPlay = { item ->
                                            if (item.mediaType == MediaType.AUDIO) mediaViewModel.playAudio(item)
                                            else mediaViewModel.playVideo(item)
                                        }
                                    )
                                    is OrganizerChatMessage.ConfirmationCard -> GlassConfirmationCard(
                                        action = message.action,
                                        palette = moodPalette,
                                        onConfirm = {
                                            smartSortViewModel.approvePendingAction(message.action.id, mediaViewModel)
                                        },
                                        onCancel = {
                                            smartSortViewModel.cancelPendingAction(message.action.id)
                                        }
                                    )
                                    is OrganizerChatMessage.ErrorCard -> GlassErrorCard(
                                        message = message.message,
                                        onRetry = message.retryPrompt?.let { prompt ->
                                            { submitMessage(prompt) }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = isSending && !activeToolStatus.isNullOrBlank(),
                enter = fadeIn(tween(220)) + expandVertically(),
                exit = fadeOut(tween(180)) + shrinkVertically()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Row(
                        modifier = Modifier
                            .organizerGlass(
                                shape = RoundedCornerShape(999.dp),
                                borderTint = moodPalette.borderTint,
                                borderAlphaTop = 0.55f,
                                borderAlphaBottom = 0.18f,
                                fillAlphaTop = 0.18f,
                                elevation = 8.dp
                            )
                            .padding(horizontal = 14.dp, vertical = 9.dp)
                            .testTag("organizer_status_pill"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ThinkingWaveDots(color = moodPalette.orbPrimary)
                        Text(
                            text = activeToolStatus.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Floating frosted glass composer capsule
            FloatingGlassComposer(
                value = inputText,
                onValueChange = { inputText = it },
                isSending = isSending,
                palette = moodPalette,
                onVoiceClick = ::launchVoiceInput,
                onSend = { submitMessage(inputText) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            )
        }
    }

    if (showFixAllSheet) {
        FixAllSheet(
            mediaViewModel = mediaViewModel,
            smartSortViewModel = smartSortViewModel,
            onDismiss = { showFixAllSheet = false }
        )
    }
    if (showFoldersSheet) {
        OrganizerFoldersSheet(
            folders = folders,
            allAudios = allAudios,
            allVideos = allVideos,
            onDismiss = { showFoldersSheet = false },
            onPlayAudio = { item ->
                if (item.mediaType == MediaType.AUDIO) {
                    mediaViewModel.playAudio(item)
                } else {
                    mediaViewModel.playVideo(item)
                }
            },
            onPlayFolder = { tracks -> mediaViewModel.playAudioList(tracks, 0) },
            onRenameFolder = { id, newName -> smartSortViewModel.renameFolder(id, newName) },
            onDeleteFolder = { id -> smartSortViewModel.deleteFolder(id) },
            onAskAutoSort = {
                submitMessage("افرز ملفات الصوت تلقائياً حسب المتحدث مع استخدام العينات الصوتية وأنشئ مجلدات الأشخاص.")
            }
        )
    }
}

@Composable
private fun GlassHeaderIconButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    IconButton(
        onClick = onClick,
        modifier = modifier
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
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(19.dp)
            )
        }
    }
}

@Composable
private fun OrganizerGlassWelcome(
    mood: OrganizerMood,
    palette: MoodPalette,
    onPickPrompt: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val icons = remember {
        listOf(
            Icons.Default.GraphicEq,
            Icons.Default.VideoLibrary,
            Icons.Default.Insights,
            Icons.Default.PlayArrow
        )
    }
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        OrganizerAiOrb(
            mood = mood,
            palette = palette,
            size = 86.dp,
            iconSize = 36.dp
        )

        Spacer(Modifier.height(22.dp))

        Text(
            text = "كيف أرتّب مكتبتك اليوم؟",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )

        Spacer(Modifier.height(8.dp))

        Text(
            text = "أنشئ القوائم وأفرز الأصوات تلقائياً، وسأطلب تأكيدك دائماً قبل أي تعديل أو نقل أو حذف.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 310.dp)
        )

        Spacer(Modifier.height(26.dp))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ORGANIZER_QUICK_PROMPTS.chunked(2).forEachIndexed { rowIdx, rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    rowItems.forEachIndexed { colIdx, quick ->
                        val idx = rowIdx * 2 + colIdx
                        val icon = icons.getOrElse(idx) { Icons.Default.AutoAwesome }
                        Surface(
                            color = Color.Transparent,
                            shape = RoundedCornerShape(20.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 76.dp)
                                .organizerGlass(
                                    shape = RoundedCornerShape(20.dp),
                                    borderTint = palette.borderTint,
                                    borderAlphaTop = 0.28f,
                                    borderAlphaBottom = 0.08f,
                                    fillAlphaTop = 0.12f,
                                    elevation = 4.dp
                                )
                                .clickable { onPickPrompt(quick.prompt) }
                                .testTag("organizer_quick_chip")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                horizontalAlignment = Alignment.Start
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(palette.orbPrimary.copy(alpha = 0.18f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = null,
                                        tint = palette.orbPrimary,
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                                Text(
                                    text = quick.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FloatingGlassComposer(
    value: String,
    onValueChange: (String) -> Unit,
    isSending: Boolean,
    palette: MoodPalette,
    onVoiceClick: () -> Unit,
    onSend: () -> Unit,
    modifier: Modifier = Modifier
) {
    val canSend = !isSending && value.isNotBlank()
    val borderColor by animateColorAsState(
        targetValue = when {
            isSending -> palette.orbPrimary
            canSend -> palette.borderTint
            else -> Color.White.copy(alpha = 0.45f)
        },
        animationSpec = tween(400),
        label = "composerBorder"
    )
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    Row(
        modifier = modifier
            .organizerGlass(
                shape = RoundedCornerShape(30.dp),
                tint = if (isDark) Color(0xFF141C29) else Color.White,
                borderTint = borderColor,
                borderAlphaTop = if (isSending || canSend) 0.55f else 0.24f,
                borderAlphaBottom = if (isSending) 0.24f else 0.08f,
                fillAlphaTop = 0.20f,
                fillAlphaBottom = 0.10f,
                elevation = 12.dp
            )
            .padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 38.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            if (value.isEmpty()) {
                Text(
                    text = if (isSending) "يعمل منظّم الوسائط الآن…" else "اكتب أمراً لتنظيم مكتبتك…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                enabled = !isSending,
                maxLines = 4,
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    color = MaterialTheme.colorScheme.onSurface
                ),
                cursorBrush = SolidColor(palette.orbPrimary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSend() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("organizer_chat_input")
            )
        }

        IconButton(
            onClick = onVoiceClick,
            enabled = !isSending,
            modifier = Modifier
                .size(48.dp)
                .testTag("organizer_voice_button")
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(palette.orbPrimary.copy(alpha = if (isSending) 0.08f else 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Mic,
                    contentDescription = "إدخال صوتي",
                    tint = if (isSending) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                    else palette.orbPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        Box(
            modifier = Modifier
                .size(48.dp)
                .shadow(
                    elevation = if (canSend) 8.dp else 0.dp,
                    shape = CircleShape,
                    ambientColor = palette.orbPrimary,
                    spotColor = palette.orbPrimary
                )
                .clip(CircleShape)
                .background(
                    if (canSend) {
                        Brush.linearGradient(
                            colors = listOf(palette.orbPrimary, palette.orbSecondary)
                        )
                    } else {
                        Brush.linearGradient(
                            colors = listOf(
                                MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.65f),
                                MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.55f)
                            )
                        )
                    }
                )
                .clickable(enabled = canSend, onClick = onSend)
                .testTag("organizer_send_button"),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.Send,
                contentDescription = "إرسال",
                tint = if (canSend) Color.White else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun GlassUserBubble(
    text: String,
    palette: MoodPalette
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = 300.dp)
                .organizerGlass(
                    shape = RoundedCornerShape(
                        topStart = 22.dp,
                        topEnd = 6.dp,
                        bottomStart = 22.dp,
                        bottomEnd = 22.dp
                    ),
                    tint = if (isDark) Color(0xFF1A4352) else MaterialTheme.colorScheme.primaryContainer,
                    borderTint = palette.borderTint,
                    borderAlphaTop = 0.42f,
                    borderAlphaBottom = 0.14f,
                    fillAlphaTop = 0.22f,
                    fillAlphaBottom = 0.12f,
                    elevation = 6.dp
                )
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(horizontal = 15.dp, vertical = 11.dp)
            )
        }
    }
}

@Composable
private fun GlassAssistantBubble(
    text: String,
    mood: OrganizerMood,
    palette: MoodPalette
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Start,
        verticalAlignment = Alignment.Top
    ) {
        OrganizerAiOrb(
            mood = mood,
            palette = palette,
            size = 32.dp,
            iconSize = 16.dp
        )
        Spacer(Modifier.width(9.dp))
        Box(
            modifier = Modifier
                .widthIn(max = 320.dp)
                .organizerGlass(
                    shape = RoundedCornerShape(
                        topStart = 6.dp,
                        topEnd = 22.dp,
                        bottomStart = 22.dp,
                        bottomEnd = 22.dp
                    ),
                    borderTint = palette.borderTint,
                    borderAlphaTop = 0.26f,
                    borderAlphaBottom = 0.06f,
                    fillAlphaTop = 0.12f,
                    elevation = 6.dp
                )
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 15.dp, vertical = 11.dp)
            )
        }
    }
}

@Composable
private fun GlassToolResultCard(
    card: OrganizerChatMessage.ToolResultCard,
    palette: MoodPalette
) {
    val accent = if (card.isSuccess) palette.orbPrimary else MaterialTheme.colorScheme.error
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .organizerGlass(
                shape = RoundedCornerShape(18.dp),
                tint = accent.copy(alpha = 0.22f),
                borderTint = accent,
                borderAlphaTop = 0.48f,
                borderAlphaBottom = 0.16f,
                fillAlphaTop = 0.08f,
                elevation = 4.dp
            )
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (card.isSuccess) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = card.title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = card.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun GlassSearchResultsCard(
    card: OrganizerChatMessage.SearchResultsCard,
    palette: MoodPalette,
    resolveItem: (MediaSearchPreviewItem) -> MediaItemData?,
    onPlay: (MediaItemData) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .organizerGlass(
                shape = RoundedCornerShape(22.dp),
                borderTint = palette.borderTint,
                borderAlphaTop = 0.28f,
                borderAlphaBottom = 0.08f,
                fillAlphaTop = 0.14f,
                elevation = 6.dp
            )
            .padding(vertical = 10.dp)
    ) {
        Text(
            text = if (card.query.isBlank()) "نتائج من المكتبة" else "نتائج «${card.query}»",
            style = MaterialTheme.typography.labelMedium,
            color = palette.orbPrimary,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
        )
        card.results.take(6).forEach { preview ->
            val resolved = resolveItem(preview)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = resolved != null) {
                        resolved?.let(onPlay)
                    }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MediaArtworkThumb(
                    item = resolved,
                    iconSize = 20.dp,
                    iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                    contentDescription = preview.title,
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(12.dp))
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = preview.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "${preview.subtitle} • ${MediaTimeFormatter.formatMs(preview.durationMs)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (preview.isFavorite) {
                            Icon(
                                Icons.Default.Favorite,
                                contentDescription = "مفضّل",
                                tint = palette.orbPrimary,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                    }
                }
                if (resolved != null) {
                    IconButton(onClick = { onPlay(resolved) }) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(palette.orbPrimary.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.PlayArrow,
                                contentDescription = "تشغيل ${preview.title}",
                                tint = palette.orbPrimary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GlassConfirmationCard(
    action: PendingToolAction,
    palette: MoodPalette,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    val accent = when {
        action.status == PendingActionStatus.APPROVED -> palette.orbPrimary
        action.status == PendingActionStatus.CANCELLED -> MaterialTheme.colorScheme.onSurfaceVariant
        action.status == PendingActionStatus.FAILED -> MaterialTheme.colorScheme.error
        action.isDestructive -> MaterialTheme.colorScheme.error
        else -> palette.orbPrimary
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .organizerGlass(
                shape = RoundedCornerShape(22.dp),
                borderTint = accent,
                borderAlphaTop = 0.50f,
                borderAlphaBottom = 0.16f,
                fillAlphaTop = 0.16f,
                elevation = 8.dp
            )
            .padding(16.dp)
            .testTag("organizer_confirmation_card")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = action.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(accent.copy(alpha = 0.16f))
                    .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = action.badgeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = accent,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        Spacer(Modifier.height(6.dp))

        Text(
            text = action.description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.height(14.dp))

        when (action.status) {
            PendingActionStatus.PENDING -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = onConfirm,
                        shape = RoundedCornerShape(14.dp),
                        colors = if (action.isDestructive) {
                            ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError
                            )
                        } else {
                            ButtonDefaults.buttonColors()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("organizer_confirm_button")
                    ) {
                        Text("تأكيد", fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = onCancel,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("organizer_cancel_button")
                    ) {
                        Text("إلغاء")
                    }
                }
            }
            PendingActionStatus.APPROVED -> {
                GlassOutcomeRow(
                    icon = Icons.Default.CheckCircle,
                    text = action.resultMessage ?: "تم التنفيذ بنجاح.",
                    tint = palette.orbPrimary
                )
            }
            PendingActionStatus.CANCELLED -> {
                GlassOutcomeRow(
                    icon = Icons.Default.Cancel,
                    text = action.resultMessage ?: "تم الإلغاء.",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            PendingActionStatus.FAILED -> {
                GlassOutcomeRow(
                    icon = Icons.Default.ErrorOutline,
                    text = action.resultMessage ?: "تعذّر التنفيذ.",
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun GlassOutcomeRow(
    icon: ImageVector,
    text: String,
    tint: Color
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = tint
        )
    }
}

@Composable
private fun GlassErrorCard(
    message: String,
    onRetry: (() -> Unit)?
) {
    val errorTint = MaterialTheme.colorScheme.error
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .organizerGlass(
                shape = RoundedCornerShape(20.dp),
                tint = Color(0xFF321820),
                borderTint = errorTint,
                borderAlphaTop = 0.48f,
                borderAlphaBottom = 0.16f,
                fillAlphaTop = 0.14f,
                elevation = 6.dp
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(errorTint.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.ErrorOutline,
                contentDescription = null,
                tint = errorTint,
                modifier = Modifier.size(18.dp)
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        if (onRetry != null) {
            TextButton(
                onClick = onRetry,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Icon(
                    Icons.Default.Refresh,
                    contentDescription = null,
                    tint = errorTint,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text("إعادة", color = errorTint, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

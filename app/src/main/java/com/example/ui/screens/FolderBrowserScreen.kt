package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOff
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.media.FolderNode
import com.example.media.FolderTree
import com.example.media.MediaItemData
import com.example.media.folderNodeAt
import com.example.media.folderPlayQueue
import com.example.media.folderQueueCount
import com.example.media.formatCountWithDurationSuffix
import com.example.media.nearestExistingFolderPath

/**
 * الجولة 22 (حزمة D) — تصفح مجلد هرمي اختياري داخل
 * الاستماع (بند خطة التفوق 5): شجرة مجلدات حقيقية من
 * مسارات العناصر ([FolderTree] يُبنى خارج الخيط
 * الرئيسي في المضيفة)، تنقّل بمستويات مع مسار تنقّل
 * (breadcrumb) يقفز لأي أب، وتشغيل الكل/خلط بنطاق
 * صريح مختار: «المجلد وفروعه» أو «هذا المستوى فقط»
 * وعدّاد كل نطاق على رقاقته وزرّه — العدد الموعود هو
 * حجم الطابور الفعلي نفسه.
 *
 * - قائمة كسولة خاصة بالعرض: مجلدات المستوى ثم
 *   مقاطعه عناصر مستقلة بمفاتيح ثابتة، فمستوى بآلاف
 *   المقاطع لا يُركَّب دفعة واحدة.
 * - نقرة مقطع تشغّله بطابور النطاق المختار نفسه
 *   (مقاطع المستوى أولاً في ترتيب الطابور فموضعها
 *   موضع ظهورها المنقور، نسخة مكررة لا تقفز للأولى).
 * - من لا مسار معروف لهم بطاقة «بلا مسار معروف»
 *   بعدّادها عند الجذر — لا إخفاء ولا مجلد متوهَّم؛
 *   ومكتبة بلا أي مسار حالة فارغة صادقة تشرح السبب.
 * - حالة التنقّل (المسار/النطاق/المجهول) مرفوعة
 *   للـViewModel فتبقى عند مغادرة العرض والعودة
 *   داخل الجلسة، كتوسيع الألبومات ومجلد الشخص.
 * - رجوع النظام يصعد مستوى قبل أن يعود للأغاني.
 */
@Composable
fun FolderBrowserScreen(
    tree: FolderTree?,
    currentPath: List<String>,
    onPathChange: (List<String>) -> Unit,
    includeSubfolders: Boolean,
    onIncludeSubfoldersChange: (Boolean) -> Unit,
    showUnknown: Boolean,
    onShowUnknownChange: (Boolean) -> Unit,
    currentPlayingItem: MediaItemData?,
    isPlaying: Boolean,
    onPlayTrack: (MediaItemData, List<MediaItemData>, Int) -> Unit,
    onPlayQueue: (List<MediaItemData>) -> Unit,
    onShuffleQueue: (List<MediaItemData>) -> Unit,
    onToggleFavorite: (MediaItemData) -> Unit,
    onPlayNext: (MediaItemData) -> Unit,
    onAddToQueue: (MediaItemData) -> Unit,
    onAddToPlaylist: (MediaItemData) -> Unit,
    onShare: (MediaItemData) -> Unit,
    onPickManualArtwork: (MediaItemData) -> Unit,
    onRemoveManualArtwork: (MediaItemData) -> Unit,
    onExcludeTrack: (MediaItemData) -> Unit,
    onExcludeFolder: (MediaItemData) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(bottom = 148.dp)
) {
    if (tree == null) {
        // أول بناء للشجرة على Default لم يجهز بعد —
        // نص صادق بدل وميض «فارغ» كاذب.
        Box(
            modifier = modifier.fillMaxWidth().padding(32.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "جارٍ بناء شجرة المجلدات…",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.testTag("folder_tree_loading")
            )
        }
        return
    }

    // مجلد حُذف من المكتبة أثناء التصفح: اصعد لأقرب
    // أب حي وزامن الحالة المرفوعة، لا شاشة ميتة.
    val effectivePath = nearestExistingFolderPath(tree.root, currentPath)
    LaunchedEffect(effectivePath, currentPath) {
        if (effectivePath != currentPath) onPathChange(effectivePath)
    }
    val node = folderNodeAt(tree.root, effectivePath) ?: tree.root
    val showingUnknown = showUnknown && tree.unknownItems.isNotEmpty()
    LaunchedEffect(showUnknown, tree.unknownItems.isEmpty()) {
        if (showUnknown && tree.unknownItems.isEmpty()) {
            onShowUnknownChange(false)
        }
    }

    BackHandler(enabled = showingUnknown || effectivePath.isNotEmpty()) {
        if (showingUnknown) {
            onShowUnknownChange(false)
        } else {
            onPathChange(effectivePath.dropLast(1))
        }
    }

    val queueCount = if (showingUnknown) {
        tree.unknownItems.size
    } else {
        folderQueueCount(node, includeSubfolders)
    }
    // الطابور يُبنى عند الطلب (نقرة) لا عند كل تركيب؛
    // العدد وحده محسوب من العدّادات الجاهزة.
    fun currentQueue(): List<MediaItemData> = if (showingUnknown) {
        tree.unknownItems
    } else {
        folderPlayQueue(node, includeSubfolders)
    }

    Column(modifier = modifier.fillMaxWidth()) {
        FolderBreadcrumb(
            path = effectivePath,
            showingUnknown = showingUnknown,
            onNavigate = { target ->
                onShowUnknownChange(false)
                onPathChange(target)
            }
        )
        Spacer(modifier = Modifier.height(8.dp))

        if (!showingUnknown) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FolderScopeChip(
                    label = "المجلد وفروعه (${node.totalCount})",
                    selected = includeSubfolders,
                    testTag = "folder_scope_recursive",
                    onClick = { onIncludeSubfoldersChange(true) }
                )
                FolderScopeChip(
                    label = "هذا المستوى فقط (${node.directCount})",
                    selected = !includeSubfolders,
                    testTag = "folder_scope_level",
                    onClick = { onIncludeSubfoldersChange(false) }
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilledTonalButton(
                onClick = { onPlayQueue(currentQueue()) },
                enabled = queueCount > 0,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.heightIn(min = 48.dp).testTag("folder_play_all")
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(19.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("تشغيل الكل • $queueCount")
            }
            FilledTonalIconButton(
                onClick = { onShuffleQueue(currentQueue()) },
                enabled = queueCount > 0,
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                ),
                modifier = Modifier
                    .size(48.dp)
                    .testTag("folder_shuffle")
            ) {
                Icon(
                    imageVector = Icons.Default.Shuffle,
                    contentDescription = "خلط وتشغيل",
                    modifier = Modifier.size(20.dp)
                )
            }
            if (!showingUnknown && queueCount == 0 &&
                node.totalCount > 0
            ) {
                Text(
                    text = "لا مقاطع في هذا المستوى — المقاطع في المجلدات الفرعية",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        Spacer(modifier = Modifier.height(10.dp))

        val levelItems = if (showingUnknown) {
            tree.unknownItems
        } else {
            node.directItems
        }
        val occurrences = remember(levelItems) {
            trackOccurrences(levelItems.map { it.id })
        }

        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (!showingUnknown && effectivePath.isEmpty() &&
                tree.knownCount == 0 && tree.unknownItems.isNotEmpty()
            ) {
                item(key = "folder_no_known_paths") {
                    FolderEmptyCard(
                        title = "لا مسارات معروفة لمقاطعك بعد",
                        body = "مقاطعك الحالية بلا مسار ملف معروف " +
                            "(تنزيلات قديمة أو روابط). امسح الجهاز " +
                            "من الإعدادات أو استورد من الهاتف " +
                            "لتظهر مجلداتها الحقيقية هنا — " +
                            "ومقاطعك كلها في «بلا مسار معروف» أدناه.",
                        testTag = "folder_no_known_paths"
                    )
                }
            }

            if (!showingUnknown) {
                itemsIndexed(
                    node.children,
                    key = { _, child ->
                        "folder_${child.path.joinToString("/")}"
                    },
                    contentType = { _, _ -> "folder" }
                ) { _, child ->
                    FolderCard(
                        node = child,
                        onClick = { onPathChange(child.path) }
                    )
                }

                if (effectivePath.isEmpty() &&
                    tree.unknownItems.isNotEmpty()
                ) {
                    item(key = "folder_unknown") {
                        ElevatedCard(
                            onClick = { onShowUnknownChange(true) },
                            colors = CardDefaults.elevatedCardColors(
                                containerColor =
                                    MaterialTheme.colorScheme.surfaceContainer
                            ),
                            elevation = CardDefaults
                                .elevatedCardElevation(defaultElevation = 1.dp),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("folder_unknown_card")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                FolderIconBox(unknown = true)
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "بلا مسار معروف",
                                        color = MaterialTheme
                                            .colorScheme.onSurface,
                                        style = MaterialTheme
                                            .typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = formatCountWithDurationSuffix(
                                            "${tree.unknownItems.size} مقطع صوتي",
                                            tree.unknownItems
                                                .sumOf { it.durationMs }
                                        ),
                                        color = MaterialTheme
                                            .colorScheme.onSurfaceVariant,
                                        style = MaterialTheme
                                            .typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                FolderChevron()
                            }
                        }
                    }
                }
            }

            if (!showingUnknown && node.children.isEmpty() &&
                node.directItems.isEmpty()
            ) {
                item(key = "folder_empty") {
                    FolderEmptyCard(
                        title = if (tree.knownCount == 0 &&
                            tree.unknownItems.isEmpty()
                        ) {
                            "لا توجد مقاطع صوتية بعد"
                        } else {
                            "هذا المجلد فارغ"
                        },
                        body = "استورد ملفاتك من الهاتف أو حمّل من مركز التحميل",
                        testTag = "folder_empty"
                    )
                }
            }

            itemsIndexed(
                levelItems,
                key = { index, track ->
                    val scope = if (showingUnknown) {
                        "unknown"
                    } else {
                        effectivePath.joinToString("/")
                    }
                    "folder_track_${scope}_${track.id}" +
                        "#${occurrences[index]}"
                },
                contentType = { _, _ -> "folder_track" }
            ) { index, track ->
                val isCurrent = currentPlayingItem?.id == track.id
                AudioTrackRowItem(
                    audio = track,
                    isCurrentPlaying = isCurrent && isPlaying,
                    isSelected = isCurrent,
                    onClick = {
                        // مقاطع المستوى أولاً في طابور
                        // النطاق، فموضع الصف موضعه في
                        // الطابور نفسه — ظهوره المنقور.
                        onPlayTrack(track, currentQueue(), index)
                    },
                    onToggleFavorite = { onToggleFavorite(track) },
                    onPlayNext = { onPlayNext(track) },
                    onAddToQueue = { onAddToQueue(track) },
                    onAddToPlaylist = { onAddToPlaylist(track) },
                    onShare = { onShare(track) },
                    onPickManualArtwork = { onPickManualArtwork(track) },
                    onRemoveManualArtwork = {
                        onRemoveManualArtwork(track)
                    },
                    onExcludeTrack = { onExcludeTrack(track) },
                    onExcludeFolder = { onExcludeFolder(track) }
                )
            }
        }
    }
}

@Composable
private fun FolderBreadcrumb(
    path: List<String>,
    showingUnknown: Boolean,
    onNavigate: (List<String>) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FolderCrumb(
            label = "المجلدات",
            selected = path.isEmpty() && !showingUnknown,
            testTag = "folder_crumb_root",
            onClick = { onNavigate(emptyList()) }
        )
        path.forEachIndexed { depth, segment ->
            CrumbSeparator()
            FolderCrumb(
                label = segment,
                selected = depth == path.lastIndex && !showingUnknown,
                testTag = "folder_crumb_$depth",
                onClick = { onNavigate(path.subList(0, depth + 1)) }
            )
        }
        if (showingUnknown) {
            CrumbSeparator()
            FolderCrumb(
                label = "بلا مسار معروف",
                selected = true,
                testTag = "folder_crumb_unknown",
                onClick = {}
            )
        }
    }
}

@Composable
private fun CrumbSeparator() {
    Icon(
        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(16.dp)
    )
}

@Composable
private fun FolderCrumb(
    label: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) {
                    FontWeight.Bold
                } else {
                    FontWeight.Medium
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        colors = FilterChipDefaults.filterChipColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
            selectedContainerColor =
                MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor =
                MaterialTheme.colorScheme.onPrimaryContainer
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = MaterialTheme.colorScheme.outlineVariant,
            selectedBorderColor =
                MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
        ),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.heightIn(min = 48.dp).testTag(testTag)
    )
}

@Composable
private fun FolderScopeChip(
    label: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) {
                    FontWeight.Bold
                } else {
                    FontWeight.Medium
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        colors = FilterChipDefaults.filterChipColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
            selectedContainerColor =
                MaterialTheme.colorScheme.secondaryContainer,
            selectedLabelColor =
                MaterialTheme.colorScheme.onSecondaryContainer
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = MaterialTheme.colorScheme.outlineVariant,
            selectedBorderColor =
                MaterialTheme.colorScheme.secondary.copy(alpha = 0.6f)
        ),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.heightIn(min = 48.dp).testTag(testTag)
    )
}

@Composable
private fun FolderCard(node: FolderNode, onClick: () -> Unit) {
    ElevatedCard(
        onClick = onClick,
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        elevation = CardDefaults.elevatedCardElevation(
            defaultElevation = 1.dp
        ),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("folder_card_${node.path.joinToString("/")}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FolderIconBox(unknown = false)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = node.name,
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = formatCountWithDurationSuffix(
                        if (node.children.isEmpty()) {
                            "${node.totalCount} مقطع صوتي"
                        } else {
                            "${node.totalCount} مقطع صوتي • " +
                                "${node.children.size} مجلد فرعي"
                        },
                        node.totalDurationMs
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            FolderChevron()
        }
    }
}

@Composable
private fun FolderIconBox(unknown: Boolean) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier.size(52.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = if (unknown) {
                    Icons.Default.FolderOff
                } else {
                    Icons.Default.Folder
                },
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(26.dp)
            )
        }
    }
}

@Composable
private fun FolderChevron() {
    Box(
        modifier = Modifier.size(40.dp),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp)
        )
    }
}

@Composable
private fun FolderEmptyCard(title: String, body: String, testTag: String) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp)
            .testTag(testTag)
    ) {
        Column(
            modifier = Modifier.padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.FolderOff,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(30.dp)
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = title,
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = body,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

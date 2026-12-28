package com.example.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.media.DuplicateGroup
import com.example.media.DuplicateTier
import com.example.media.FixAllSelection
import com.example.media.FixAllUiState
import com.example.media.MediaPlayerViewModel
import com.example.media.MediaType
import com.example.media.SmartSortViewModel
import com.example.media.formatBytesArabic
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * دفعة 6: واجهة «أصلح كل شيء» والمكررات ونسخ خطة
 * التنظيم. تقرير بأعداد قبل أي تنفيذ، تأكيد واحد،
 * تقدم أثناء التنفيذ، نتيجة لكل فعل، وتراجع كامل.
 * لا حذف/نقل فيزيائي صامت أبداً من هذه الورقة.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FixAllSheet(
    mediaViewModel: MediaPlayerViewModel,
    smartSortViewModel: SmartSortViewModel,
    onDismiss: () -> Unit
) {
    val state by smartSortViewModel.fixAllState.collectAsState()
    val backups by smartSortViewModel.planBackups.collectAsState()
    val keepers by smartSortViewModel.duplicateKeepers.collectAsState()
    var selection by remember { mutableStateOf(FixAllSelection()) }
    var selectedProbable by remember { mutableStateOf<Set<String>>(emptySet()) }

    LaunchedEffect(Unit) { smartSortViewModel.refreshPlanBackups() }

    ModalBottomSheet(
        onDismissRequest = {
            smartSortViewModel.dismissFixAll()
            onDismiss()
        },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .heightIn(max = 640.dp)
        ) {
            Text(
                text = "أصلح كل شيء",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "تقرير قبل التنفيذ دائماً، ونسخة احتياطية قبل أي نقل، " +
                    "وسلة بدل الحذف النهائي، وتراجع كامل بعده.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))

            when (val current = state) {
                is FixAllUiState.Idle -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { smartSortViewModel.scanFixAll(mediaViewModel) },
                            modifier = Modifier.testTag("fixall_scan_button")
                        ) { Text("افحص واعرض التقرير") }
                        OutlinedButton(
                            onClick = {
                                smartSortViewModel.scanDuplicates(mediaViewModel)
                            },
                            modifier = Modifier.testTag("fixall_duplicates_button")
                        ) { Text("المكررات بالبصمة") }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                smartSortViewModel.createPlanBackupManual(mediaViewModel)
                            },
                            modifier = Modifier.testTag("fixall_backup_button")
                        ) { Text("نسخة احتياطية الآن") }
                        if (smartSortViewModel.canUndoFixAll) {
                            TextButton(
                                onClick = {
                                    smartSortViewModel.undoFixAll(mediaViewModel)
                                },
                                modifier = Modifier.testTag("fixall_undo_button")
                            ) { Text("تراجع عن آخر إصلاح") }
                        }
                    }
                    if (backups.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "نسخ خطة التنظيم الاحتياطية",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        LazyColumn(
                            modifier = Modifier.heightIn(max = 220.dp)
                        ) {
                            items(backups, key = { it.id }) { backup ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            backup.label,
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            "${formatBackupDate(backup.createdAtMs)} • " +
                                                "${backup.folders.size} مجلداً • " +
                                                "${backup.assignedCount} إسناداً",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme
                                                .onSurfaceVariant
                                        )
                                    }
                                    TextButton(
                                        onClick = {
                                            smartSortViewModel.restorePlanBackup(
                                                backup, mediaViewModel
                                            )
                                        },
                                        modifier = Modifier
                                            .testTag("fixall_restore_${backup.id}")
                                    ) { Text("استعادة") }
                                }
                            }
                        }
                    }
                }

                is FixAllUiState.Scanning -> {
                    Text(current.label, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { current.progress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    TextButton(
                        onClick = { smartSortViewModel.cancelFixAllScan() }
                    ) { Text("إلغاء الفحص") }
                }

                is FixAllUiState.Executing -> {
                    Text(current.label, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = {
                            if (current.total > 0) {
                                current.done.toFloat() / current.total
                            } else {
                                0f
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "أُنجز ${current.done} من ${current.total}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                is FixAllUiState.Report -> {
                    val report = current.report
                    if (report.isClean) {
                        Text(
                            "مكتبتك نظيفة: لا مجلدات فارغة أو غير أشخاص، " +
                                "ولا إسنادات ميتة أو مكررة، ولا مكررات مؤكدة.",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.testTag("fixall_clean_report")
                        )
                        if (report.unclassifiedAudioCount > 0) {
                            Text(
                                "يبقى ${report.unclassifiedAudioCount} مقطعاً غير " +
                                    "مصنّف بلا مجلد مطابق — الفرز الذكي يصنّفه.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        LazyColumn(modifier = Modifier.heightIn(max = 380.dp)) {
                            item {
                                FixAllCheckRow(
                                    title = "مجلدات فارغة: ${report.emptyFolders.size}",
                                    subtitle = report.emptyFolders
                                        .take(4).joinToString("، ") { it.name },
                                    checked = selection.removeEmptyFolders,
                                    enabled = report.emptyFolders.isNotEmpty(),
                                    tag = "fixall_opt_empty"
                                ) {
                                    selection = selection.copy(
                                        removeEmptyFolders = it
                                    )
                                }
                                FixAllCheckRow(
                                    title = "مجلدات غير أشخاص: " +
                                        "${report.nonPersonFolders.size}",
                                    subtitle = report.nonPersonFolders
                                        .take(4).joinToString("، ") {
                                            "${it.name} (${it.itemIds.size})"
                                        } + " — عناصرها إلى «غير مصنّف»",
                                    checked = selection.dissolveNonPersonFolders,
                                    enabled = report.nonPersonFolders.isNotEmpty(),
                                    tag = "fixall_opt_nonperson"
                                ) {
                                    selection = selection.copy(
                                        dissolveNonPersonFolders = it
                                    )
                                }
                                FixAllCheckRow(
                                    title = "إسنادات ميتة/مكررة: " +
                                        "${report.staleAssignmentCount + report.duplicateAssignmentCount}",
                                    subtitle = "ميتة ${report.staleAssignmentCount} • " +
                                        "مكررة ${report.duplicateAssignmentCount}",
                                    checked = selection.cleanStaleAssignments &&
                                        selection.dedupeAssignments,
                                    enabled = report.staleAssignmentCount +
                                        report.duplicateAssignmentCount > 0,
                                    tag = "fixall_opt_assignments"
                                ) {
                                    selection = selection.copy(
                                        cleanStaleAssignments = it,
                                        dedupeAssignments = it
                                    )
                                }
                                FixAllCheckRow(
                                    title = "نقل مقترح لغير مصنّف: " +
                                        "${report.proposedMoves.size}",
                                    subtitle = report.proposedMoves.take(3)
                                        .joinToString("، ") {
                                            "«${it.itemTitle}» ← ${it.toFolderName}"
                                        } + if (report.unclassifiedAudioCount > 0) {
                                            " • غير مصنّف كلياً: " +
                                                "${report.unclassifiedAudioCount}"
                                        } else {
                                            ""
                                        },
                                    checked = selection.applyProposedMoves,
                                    enabled = report.proposedMoves.isNotEmpty(),
                                    tag = "fixall_opt_moves"
                                ) {
                                    selection = selection.copy(
                                        applyProposedMoves = it
                                    )
                                }
                                FixAllCheckRow(
                                    title = "مكررات مؤكدة بالبصمة: " +
                                        "${report.confirmedExtraCount} نسخة زائدة",
                                    subtitle = "في ${report.confirmedDuplicateGroups.size} " +
                                        "مجموعة • مساحة تتحرر: " +
                                        formatBytesArabic(report.reclaimableBytes) +
                                        " • إلى السلة لا حذف نهائي" +
                                        if (report.probableDuplicateGroupCount > 0) {
                                            " • محتملة ${report.probableDuplicateGroupCount}" +
                                                " مجموعة لا تُمسّ هنا"
                                        } else {
                                            ""
                                        },
                                    checked = selection.trashConfirmedDuplicates,
                                    enabled = report.confirmedExtraCount > 0,
                                    tag = "fixall_opt_duplicates"
                                ) {
                                    selection = selection.copy(
                                        trashConfirmedDuplicates = it
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    smartSortViewModel.confirmFixAll(
                                        selection, mediaViewModel
                                    )
                                },
                                modifier = Modifier.testTag("fixall_confirm_button")
                            ) { Text("نفّذ الإصلاح") }
                            OutlinedButton(
                                onClick = { smartSortViewModel.dismissFixAll() }
                            ) { Text("إلغاء") }
                        }
                    }
                }

                is FixAllUiState.DuplicatesReady -> {
                    val groups = current.groups
                    if (groups.isEmpty()) {
                        Text(
                            "لا مكررات: لا بصمات محتوى متطابقة ولا عناوين " +
                                "ومدد متطابقة تستحق النظر.",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.testTag("fixall_no_duplicates")
                        )
                    } else {
                        val confirmed = groups.filter {
                            it.tier == DuplicateTier.CONFIRMED
                        }
                        val probable = groups.filter {
                            it.tier == DuplicateTier.PROBABLE
                        }
                        val freed = groups
                            .filter {
                                it.tier == DuplicateTier.CONFIRMED ||
                                    it.id in selectedProbable
                            }
                            .sumOf {
                                it.reclaimableBytes(
                                    keepers[it.id] ?: it.suggestedKeeperId
                                )
                            }
                        Text(
                            "مؤكدة بالبصمة: ${confirmed.size} مجموعة • " +
                                "محتملة: ${probable.size} • مساحة تتحرر: " +
                                formatBytesArabic(freed),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            "اختر النسخة الباقية في كل مجموعة؛ الزائد ينتقل " +
                                "إلى السلة (تراجع متاح) لا حذفاً نهائياً. " +
                                "المحتملة لا تُحذف إلا بتحديدك صراحة.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                            items(groups, key = { it.id }) { group ->
                                DuplicateGroupRow(
                                    group = group,
                                    keeperId = keepers[group.id]
                                        ?: group.suggestedKeeperId,
                                    probableSelected = group.id in selectedProbable,
                                    onKeeperChange = { itemId ->
                                        smartSortViewModel.setDuplicateKeeper(
                                            group.id, itemId
                                        )
                                    },
                                    onProbableToggle = { checked ->
                                        selectedProbable = if (checked) {
                                            selectedProbable + group.id
                                        } else {
                                            selectedProbable - group.id
                                        }
                                    }
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    smartSortViewModel.deleteSelectedDuplicates(
                                        selectedProbable, mediaViewModel
                                    )
                                },
                                modifier = Modifier
                                    .testTag("fixall_delete_duplicates_button")
                            ) { Text("انقل الزائد إلى السلة") }
                            OutlinedButton(
                                onClick = { smartSortViewModel.dismissFixAll() }
                            ) { Text("إلغاء") }
                        }
                    }
                }

                is FixAllUiState.Done -> {
                    LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                        items(current.lines) { line ->
                            Text(
                                "• $line",
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(vertical = 2.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (current.canUndo) {
                            OutlinedButton(
                                onClick = {
                                    smartSortViewModel.undoFixAll(mediaViewModel)
                                },
                                modifier = Modifier.testTag("fixall_undo_button")
                            ) { Text("تراجع كامل") }
                        }
                        Button(
                            onClick = {
                                smartSortViewModel.dismissFixAll()
                                onDismiss()
                            }
                        ) { Text("تم") }
                    }
                }

                is FixAllUiState.Error -> {
                    Text(
                        current.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("fixall_error")
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { smartSortViewModel.dismissFixAll() }) {
                        Text("حسناً")
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun FixAllCheckRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    tag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(vertical = 4.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(
            checked = checked && enabled,
            onCheckedChange = onCheckedChange,
            enabled = enabled
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = if (enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
            if (subtitle.isNotBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun DuplicateGroupRow(
    group: DuplicateGroup,
    keeperId: String,
    probableSelected: Boolean,
    onKeeperChange: (String) -> Unit,
    onProbableToggle: (Boolean) -> Unit
) {
    Column(modifier = Modifier.padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (group.tier == DuplicateTier.PROBABLE) {
                Checkbox(
                    checked = probableSelected,
                    onCheckedChange = onProbableToggle,
                    modifier = Modifier.testTag("fixall_probable_${group.id}")
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    group.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    (if (group.tier == DuplicateTier.CONFIRMED) {
                        "مؤكدة ببصمة المحتوى"
                    } else {
                        "محتملة (عنوان ومدة) — تأكد بعينك"
                    }) + " • ${group.entries.size} نسخ • " +
                        (if (group.mediaType == MediaType.VIDEO) "فيديو" else "صوت") +
                        " • تتحرر " +
                        formatBytesArabic(group.reclaimableBytes(keeperId)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        group.entries.forEach { entry ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onKeeperChange(entry.item.id) }
                    .padding(start = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(
                    selected = entry.item.id == keeperId,
                    onClick = { onKeeperChange(entry.item.id) }
                )
                Text(
                    (if (entry.item.id == keeperId) "الباقية: " else "إلى السلة: ") +
                        entry.item.folderPath.ifBlank { entry.item.mediaUri } +
                        " • " + formatBytesArabic(entry.sizeBytes) +
                        if (entry.item.isFavorite) " • مفضلة" else "",
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private fun formatBackupDate(ms: Long): String =
    if (ms <= 0) {
        "تاريخ غير معروف"
    } else {
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(Date(ms))
    }

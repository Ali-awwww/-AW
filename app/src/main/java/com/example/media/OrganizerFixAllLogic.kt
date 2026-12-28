package com.example.media

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * دفعة 6 (اقتراحات علي 2026-12-27): «أصلح كل شيء» +
 * كشف المكررات بالبصمة + نسخة احتياطية لخطة التنظيم.
 *
 * هذا الملف منطق نقي قابل للاختبار بلا أندرويد:
 * - التقرير يُبنى ويُعرَض قبل أي تنفيذ؛ بناؤه لا يعدّل شيئاً.
 * - التنفيذ خطة صريحة من التقرير + اختيار المستخدم،
 *   ونتيجته مجلدات جديدة + سطور نتيجة لكل فعل.
 * - التراجع/الاستعادة من لقطة [OrganizerPlanBackup]
 *   كاملة، والتحقق بعدها يصرّح بما تعذّر.
 * - المكررات: مؤكدة ببصمة محتوى متطابقة فقط؛
 *   «محتملة» بالعنوان والمدة لا تُحذف تلقائياً أبداً.
 *   بصمة الصوت (المتحدث) ليست بصمة ملف: محاضرتان
 *   للشيخ نفسه ليستا مكررتين، فلا تدخل هنا.
 */

// ---------------------------------------------------------------------
// المكررات بالبصمة
// ---------------------------------------------------------------------

/** عنصر مرشح للمكررات مع حجمه وبصمة محتواه إن حُسبت. */
data class DuplicateEntry(
    val item: MediaItemData,
    /** حجم الملف بالبايت؛ -1 = غير معروف. */
    val sizeBytes: Long = -1L,
    /** SHA-256 لمحتوى الملف؛ null = لم تُحسب/تعذّرت. */
    val contentHash: String? = null
)

enum class DuplicateTier {
    /** بصمة محتوى متطابقة — الملف نفسه يقيناً. */
    CONFIRMED,

    /** عنوان ومدة متطابقان بلا بصمة حاسمة — يحتاج عين المستخدم. */
    PROBABLE
}

data class DuplicateGroup(
    val id: String,
    val tier: DuplicateTier,
    val entries: List<DuplicateEntry>,
    /** النسخة الباقية المقترحة تلقائياً؛ للمستخدم تغييرها. */
    val suggestedKeeperId: String
) {
    val title: String get() = entries.first().item.title
    val mediaType: MediaType get() = entries.first().item.mediaType
    val extraCount: Int get() = entries.size - 1

    /** مساحة تتحرر بحذف غير الباقية (الأحجام المعروفة فقط). */
    fun reclaimableBytes(keeperId: String): Long =
        entries.filter { it.item.id != keeperId && it.sizeBytes > 0 }
            .sumOf { it.sizeBytes }

    /** كم نسخة زائدة حجمها غير معروف فلا تدخل الحساب. */
    fun unknownSizeExtras(keeperId: String): Int =
        entries.count { it.item.id != keeperId && it.sizeBytes <= 0 }
}

/** عنوان موحَّد لمطابقة المكررات المحتملة. */
internal fun duplicateTitleKey(title: String): String =
    stripMediaExtension(title)
        .lowercase(Locale.ROOT)
        .replace(Regex("[\\s\\-_•·|()\\[\\]]+"), " ")
        .trim()

/**
 * اختيار النسخة الباقية: المفضلة أولاً (قرار مستخدم)،
 * ثم الأفضل جودة (بايت/ثانية، وإلا الحجم)، ثم الأقدم
 * إضافة للمكتبة (0 = غير مسجّل فيُعامل الأحدث)، ثم
 * المحلي، ثم المعرّف حسماً حتمياً.
 */
internal fun suggestedDuplicateKeeper(entries: List<DuplicateEntry>): String =
    entries.maxWithOrNull(
        compareBy<DuplicateEntry> { it.item.isFavorite }
            .thenBy {
                if (it.sizeBytes > 0 && it.item.durationMs > 0) {
                    it.sizeBytes * 1000L / it.item.durationMs
                } else {
                    it.sizeBytes
                }
            }
            .thenBy {
                if (it.item.addedAtMs > 0) -it.item.addedAtMs else Long.MIN_VALUE
            }
            .thenBy { it.item.isLocal }
            .thenBy { it.item.id }
    )?.item?.id.orEmpty()

/**
 * مجموعات المكررات: مؤكدة ببصمة المحتوى، ومحتملة
 * بالعنوان والمدة (نافذة ثانيتين) لمن لا بصمة حاسمة
 * له. عناصر مجموعة مؤكدة لا تدخل محتملة فلا يُحذف
 * عنصر مرتين. إن حُسبت بصمات الكل واختلفت فليست
 * مكررة ولو تطابق العنوان والمدة.
 */
fun findDuplicateGroups(entries: List<DuplicateEntry>): List<DuplicateGroup> {
    val distinct = entries.distinctBy { it.item.mediaType to it.item.id }
    val confirmed = distinct
        .filter { !it.contentHash.isNullOrBlank() }
        .groupBy { it.item.mediaType to it.contentHash }
        .values
        .filter { it.size > 1 }
    val confirmedIds = confirmed.flatten().map { it.item.id }.toSet()

    // تجميع بالعنوان ثم عناقيد مدة متقاربة (نافذة ثانيتين
    // من بداية العنقود) — لا حدود قسمة مصطنعة تفصل
    // مدتين متطابقتين عملياً عند حدّ فاصل.
    val probable = distinct
        .filter { it.item.id !in confirmedIds }
        .filter { it.item.durationMs > 0 && duplicateTitleKey(it.item.title).isNotBlank() }
        .groupBy { it.item.mediaType to duplicateTitleKey(it.item.title) }
        .values
        .flatMap { sameTitle ->
            val sorted = sameTitle.sortedBy { it.item.durationMs }
            val clusters = mutableListOf<MutableList<DuplicateEntry>>()
            for (entry in sorted) {
                val current = clusters.lastOrNull()
                if (current == null ||
                    entry.item.durationMs - current.first().item.durationMs > 2000L
                ) {
                    clusters += mutableListOf(entry)
                } else {
                    current += entry
                }
            }
            clusters
        }
        .filter { group ->
            group.size > 1 &&
                // بصمات محسوبة للكل ومختلفة = ملفات مختلفة يقيناً.
                !group.all { !it.contentHash.isNullOrBlank() }
        }

    fun toGroup(tier: DuplicateTier, group: List<DuplicateEntry>, index: Int) =
        DuplicateGroup(
            id = "${tier.name.lowercase(Locale.ROOT)}-$index-" +
                group.map { it.item.id }.sorted().joinToString(",").hashCode(),
            tier = tier,
            entries = group.sortedBy { it.item.id },
            suggestedKeeperId = suggestedDuplicateKeeper(group)
        )

    return confirmed.mapIndexed { i, g -> toGroup(DuplicateTier.CONFIRMED, g, i) } +
        probable.mapIndexed { i, g -> toGroup(DuplicateTier.PROBABLE, g, i) }
}

/** تنسيق حجم عربي قصير للعرض. */
fun formatBytesArabic(bytes: Long): String = when {
    bytes < 0 -> "غير معروف"
    bytes < 1024 -> "$bytes بايت"
    bytes < 1024 * 1024 -> "%.1f ك.ب".format(Locale.ROOT, bytes / 1024.0)
    bytes < 1024L * 1024 * 1024 ->
        "%.1f م.ب".format(Locale.ROOT, bytes / (1024.0 * 1024))
    else -> "%.2f غ.ب".format(Locale.ROOT, bytes / (1024.0 * 1024 * 1024))
}

// ---------------------------------------------------------------------
// تقرير «أصلح كل شيء»
// ---------------------------------------------------------------------

/** نقل مقترح لغير مصنّف إلى مجلد شخص قائم يطابق اسمه. */
data class ProposedMove(
    val itemId: String,
    val itemTitle: String,
    val fromFolderId: String?,
    val toFolderId: String,
    val toFolderName: String,
    val reason: String
)

data class FixAllReport(
    val emptyFolders: List<AiPersonFolder>,
    /** مجلدات اسمها ليس اسم شخص (عام/قناة) وغير يدوية. */
    val nonPersonFolders: List<AiPersonFolder>,
    /** إسنادات لعناصر لم تعد في المكتبة. */
    val staleAssignmentCount: Int,
    /** عناصر مسندة لأكثر من مجلد. */
    val duplicateAssignmentCount: Int,
    /** صوتيات بلا مجلد أو في «غير مصنّف». */
    val unclassifiedAudioCount: Int,
    val proposedMoves: List<ProposedMove>,
    val confirmedDuplicateGroups: List<DuplicateGroup>,
    val probableDuplicateGroupCount: Int
) {
    val confirmedExtraCount: Int
        get() = confirmedDuplicateGroups.sumOf { it.extraCount }
    val reclaimableBytes: Long
        get() = confirmedDuplicateGroups.sumOf {
            it.reclaimableBytes(it.suggestedKeeperId)
        }
    val totalIssues: Int
        get() = emptyFolders.size + nonPersonFolders.size +
            staleAssignmentCount + duplicateAssignmentCount +
            proposedMoves.size + confirmedExtraCount
    val isClean: Boolean get() = totalIssues == 0
}

/** هل اسم المجلد اسم شخص حقيقي لا وصفاً عاماً/قناة؟ */
internal fun isPersonFolderName(name: String): Boolean =
    name != AI_UNASSIGNED_FOLDER_NAME &&
        personSignalKey(normalizePersonName(name)).isNotBlank()

/**
 * بناء تقرير الإصلاح — قراءة فقط، لا يعدّل المجلدات
 * ولا المكتبة. التنفيذ قرار لاحق بتأكيد واحد.
 */
fun buildFixAllReport(
    folders: List<AiPersonFolder>,
    audios: List<MediaItemData>,
    videos: List<MediaItemData>,
    duplicateGroups: List<DuplicateGroup> = emptyList()
): FixAllReport {
    val validIds = (audios + videos).map { it.id }.toSet()
    val assignmentCounts = folders.flatMap { it.itemIds }
        .groupingBy { it }.eachCount()
    val stale = assignmentCounts.keys.count { it !in validIds }
    // إسنادات زائدة عن الأول (داخل مجلد أو عبر مجلدات).
    val duplicated = assignmentCounts.values.sumOf { it - 1 }

    val unassignedFolder = folders.firstOrNull {
        it.name == AI_UNASSIGNED_FOLDER_NAME
    }
    // مصنّف = في مجلد شخص أو مجلد يدوي؛ مجلد غير شخص
    // لا يصنّف عناصره ولو ضمّها.
    val assignedIds = folders
        .filter {
            it.id != unassignedFolder?.id &&
                (isPersonFolderName(it.name) ||
                    it.matchSource == AiAudioMatchSource.MANUAL)
        }
        .flatMap { it.itemIds }.toSet()
    val unclassified = audios.filter { it.id !in assignedIds }

    // نقل مقترح: غير مصنّف (أو في مجلد غير شخص) اسمُه
    // المحلول يطابق مجلد شخص قائماً بمفتاحه القانوني.
    val personFoldersByKey = folders
        .filter { isPersonFolderName(it.name) }
        .associateBy { canonicalPersonKey(it.name) }
        .filterKeys { it.isNotBlank() }
    val nonPersonIds = folders
        .filter {
            it.matchSource != AiAudioMatchSource.MANUAL &&
                it.name != AI_UNASSIGNED_FOLDER_NAME &&
                !isPersonFolderName(it.name)
        }
        .map { it.id }.toSet()
    val folderOfItem = mutableMapOf<String, AiPersonFolder>()
    for (folder in folders) {
        for (id in folder.itemIds) folderOfItem.putIfAbsent(id, folder)
    }
    val proposed = audios.mapNotNull { item ->
        val current = folderOfItem[item.id]
        val needsMove = current == null ||
            current.id == unassignedFolder?.id ||
            current.id in nonPersonIds
        if (!needsMove) return@mapNotNull null
        val (resolvedName, _) = resolveArtistName(item)
        if (resolvedName.isBlank()) return@mapNotNull null
        val target = personFoldersByKey[canonicalPersonKey(resolvedName)]
            ?: return@mapNotNull null
        if (target.id == current?.id) return@mapNotNull null
        ProposedMove(
            itemId = item.id,
            itemTitle = item.title,
            fromFolderId = current?.id,
            toFolderId = target.id,
            toFolderName = target.name,
            reason = "الاسم «$resolvedName» يطابق مجلد «${target.name}»"
        )
    }

    return FixAllReport(
        emptyFolders = folders.filter { it.itemIds.isEmpty() },
        nonPersonFolders = folders.filter { it.id in nonPersonIds },
        staleAssignmentCount = stale,
        duplicateAssignmentCount = duplicated,
        unclassifiedAudioCount = unclassified.size,
        proposedMoves = proposed,
        confirmedDuplicateGroups = duplicateGroups
            .filter { it.tier == DuplicateTier.CONFIRMED },
        probableDuplicateGroupCount = duplicateGroups
            .count { it.tier == DuplicateTier.PROBABLE }
    )
}

/** اختيارات المستخدم في تقرير الإصلاح (تأكيد واحد). */
data class FixAllSelection(
    val removeEmptyFolders: Boolean = true,
    val dissolveNonPersonFolders: Boolean = true,
    val cleanStaleAssignments: Boolean = true,
    val dedupeAssignments: Boolean = true,
    val applyProposedMoves: Boolean = true,
    /** نقل النسخ الزائدة المؤكدة إلى السلة (لا حذف نهائي). */
    val trashConfirmedDuplicates: Boolean = true
)

data class FixAllOutcome(
    val foldersAfter: List<AiPersonFolder>,
    val resultLines: List<String>,
    val removedFolderCount: Int,
    val dissolvedFolderCount: Int,
    val movedCount: Int,
    val cleanedAssignmentCount: Int
)

/**
 * تطبيق خطة الإصلاح على المجلدات (نقي). ترتيب آمن:
 * إزالة تكرار الإسناد (اليدوي يبقى) ← تنظيف الميت ←
 * النقل المقترح ← حلّ غير الشخص (الباقي إلى «غير
 * مصنّف» لا ضياع) ← حذف الفارغ أخيراً. نقل الملفات
 * الفيزيائي للمكررات خارج هذه الدالة (سلة + تراجع).
 */
fun applyFixAllPlan(
    folders: List<AiPersonFolder>,
    report: FixAllReport,
    selection: FixAllSelection,
    validItemIds: Set<String>
): FixAllOutcome {
    var current = folders.map { it.copy(itemIds = it.itemIds.distinct()) }
    val lines = mutableListOf<String>()
    var cleaned = 0

    if (selection.dedupeAssignments) {
        val seen = mutableSetOf<String>()
        // اليدوي أولاً فيحتفظ بإسناده عند التكرار.
        val ordered = current.sortedBy {
            it.matchSource != AiAudioMatchSource.MANUAL
        }
        val keptById = ordered.associate { folder ->
            folder.id to folder.itemIds.filter { seen.add(it) }
        }
        val removed = current.sumOf { it.itemIds.size } -
            keptById.values.sumOf { it.size }
        if (removed > 0) {
            cleaned += removed
            lines += "أُزيل $removed إسناد مكرر (بقي العنصر في مجلد واحد)."
        }
        current = current.map { it.copy(itemIds = keptById[it.id].orEmpty()) }
    }

    if (selection.cleanStaleAssignments) {
        val before = current.sumOf { it.itemIds.size }
        current = current.map { folder ->
            folder.copy(itemIds = folder.itemIds.filter { it in validItemIds })
        }
        val removed = before - current.sumOf { it.itemIds.size }
        if (removed > 0) {
            cleaned += removed
            lines += "نُظّف $removed إسناد لعناصر لم تعد في المكتبة."
        }
    }

    var moved = 0
    if (selection.applyProposedMoves && report.proposedMoves.isNotEmpty()) {
        val movesByItem = report.proposedMoves.associateBy { it.itemId }
        val targetIds = report.proposedMoves.map { it.toFolderId }.toSet()
        current = current.map { folder ->
            val without = folder.itemIds.filter { id ->
                val move = movesByItem[id]
                move == null || move.toFolderId == folder.id
            }
            val incoming = report.proposedMoves
                .filter { it.toFolderId == folder.id }
                .map { it.itemId }
                .filter { it in validItemIds && it !in without }
            if (folder.id in targetIds) {
                moved += incoming.size
                folder.copy(itemIds = without + incoming)
            } else {
                folder.copy(itemIds = without)
            }
        }
        if (moved > 0) lines += "نُقل $moved مقطعاً غير مصنّف إلى مجلدات أصحابها."
    }

    var dissolved = 0
    if (selection.dissolveNonPersonFolders &&
        report.nonPersonFolders.isNotEmpty()
    ) {
        val dissolveIds = report.nonPersonFolders.map { it.id }.toSet()
        val orphans = current.filter { it.id in dissolveIds }
            .flatMap { it.itemIds }.distinct()
        dissolved = current.count { it.id in dissolveIds }
        current = current.filterNot { it.id in dissolveIds }
        if (orphans.isNotEmpty()) {
            val existing = current.firstOrNull {
                it.name == AI_UNASSIGNED_FOLDER_NAME
            }
            current = if (existing != null) {
                current.map { folder ->
                    if (folder.id == existing.id) {
                        folder.copy(
                            itemIds = (folder.itemIds + orphans).distinct()
                        )
                    } else {
                        folder
                    }
                }
            } else {
                current + AiPersonFolder(
                    id = "fixall-unassigned",
                    name = AI_UNASSIGNED_FOLDER_NAME,
                    itemIds = orphans,
                    matchSource = AiAudioMatchSource.METADATA_ONLY,
                    summary = "عناصر من مجلدات غير أشخاص حلّها «أصلح كل شيء»",
                    createdAtMs = System.currentTimeMillis()
                )
            }
        }
        if (dissolved > 0) {
            lines += "حُلّ $dissolved مجلد غير شخص" +
                if (orphans.isNotEmpty()) {
                    " ونُقلت عناصره (${orphans.size}) إلى «$AI_UNASSIGNED_FOLDER_NAME»."
                } else {
                    "."
                }
        }
    }

    var removedFolders = 0
    if (selection.removeEmptyFolders) {
        val before = current.size
        current = current.filter { it.itemIds.isNotEmpty() }
        removedFolders = before - current.size
        if (removedFolders > 0) lines += "حُذف $removedFolders مجلد فارغ."
    }

    if (lines.isEmpty()) lines += "لا شيء يحتاج إصلاحاً في المجلدات."
    return FixAllOutcome(
        foldersAfter = current,
        resultLines = lines,
        removedFolderCount = removedFolders,
        dissolvedFolderCount = dissolved,
        movedCount = moved,
        cleanedAssignmentCount = cleaned
    )
}

// ---------------------------------------------------------------------
// نسخة احتياطية لخطة التنظيم + استعادة موثّقة
// ---------------------------------------------------------------------

/** مسار عنصر وقت النسخ: للتحقق بعد الاستعادة وللنقل الفيزيائي. */
data class BackupItemPath(
    val itemId: String,
    val title: String,
    val mediaUri: String,
    val folderPath: String,
    val mediaType: MediaType
)

/**
 * لقطة خطة التنظيم كاملة: المجلدات بإسناداتها، قرارات
 * مجلد الشخص اليدوية، ومسارات العناصر. تُنشأ تلقائياً
 * قبل أي نقل/حذف فيزيائي، ويستعيدها المستخدم بضغطة.
 */
data class OrganizerPlanBackup(
    val id: String,
    val createdAtMs: Long,
    val label: String,
    val folders: List<AiPersonFolder>,
    val personOverrides: PersonOverrides,
    val itemPaths: List<BackupItemPath>
) {
    val assignedCount: Int get() = folders.sumOf { it.itemIds.size }
}

fun buildOrganizerPlanBackup(
    id: String,
    createdAtMs: Long,
    label: String,
    folders: List<AiPersonFolder>,
    personOverrides: PersonOverrides,
    items: List<MediaItemData>
): OrganizerPlanBackup = OrganizerPlanBackup(
    id = id,
    createdAtMs = createdAtMs,
    label = label,
    folders = folders.map { it.copy(itemIds = it.itemIds.toList()) },
    personOverrides = personOverrides,
    itemPaths = items.map {
        BackupItemPath(it.id, it.title, it.mediaUri, it.folderPath, it.mediaType)
    }
)

fun encodeOrganizerPlanBackup(backup: OrganizerPlanBackup): String {
    val root = JSONObject()
        .put("v", 1)
        .put("id", backup.id)
        .put("createdAtMs", backup.createdAtMs)
        .put("label", backup.label)
        .put(
            "folders",
            JSONArray().apply {
                backup.folders.forEach { folder ->
                    put(
                        JSONObject()
                            .put("id", folder.id)
                            .put("name", folder.name)
                            .put("matchSource", folder.matchSource.name)
                            .put("summary", folder.summary)
                            .put("createdAtMs", folder.createdAtMs)
                            .put("itemIds", JSONArray(folder.itemIds))
                    )
                }
            }
        )
        .put(
            "personOverrides",
            JSONArray(encodePersonOverrides(backup.personOverrides).toList())
        )
        .put(
            "itemPaths",
            JSONArray().apply {
                backup.itemPaths.forEach { path ->
                    put(
                        JSONObject()
                            .put("itemId", path.itemId)
                            .put("title", path.title)
                            .put("mediaUri", path.mediaUri)
                            .put("folderPath", path.folderPath)
                            .put("mediaType", path.mediaType.name)
                    )
                }
            }
        )
    return root.toString()
}

/** فك نسخة؛ تالف/ناقص الهوية = null صريح لا نسخة نصفية. */
fun decodeOrganizerPlanBackup(raw: String): OrganizerPlanBackup? =
    runCatching {
        val root = JSONObject(raw)
        val id = root.optString("id").takeIf { it.isNotBlank() }
            ?: return null
        val foldersArr = root.optJSONArray("folders") ?: JSONArray()
        val folders = buildList {
            for (i in 0 until foldersArr.length()) {
                val obj = foldersArr.optJSONObject(i) ?: continue
                val folderId = obj.optString("id").takeIf { it.isNotBlank() }
                    ?: continue
                val name = obj.optString("name").takeIf { it.isNotBlank() }
                    ?: continue
                val idsArr = obj.optJSONArray("itemIds") ?: JSONArray()
                add(
                    AiPersonFolder(
                        id = folderId,
                        name = name,
                        itemIds = buildList {
                            for (j in 0 until idsArr.length()) {
                                idsArr.optString(j)
                                    .takeIf { it.isNotBlank() }?.let(::add)
                            }
                        }.distinct(),
                        matchSource = runCatching {
                            AiAudioMatchSource.valueOf(
                                obj.optString("matchSource")
                            )
                        }.getOrDefault(AiAudioMatchSource.METADATA_ONLY),
                        summary = obj.optString("summary", ""),
                        createdAtMs = obj.optLong("createdAtMs", 0L)
                    )
                )
            }
        }
        val overridesArr = root.optJSONArray("personOverrides") ?: JSONArray()
        val overrides = decodePersonOverrides(
            buildSet {
                for (i in 0 until overridesArr.length()) {
                    overridesArr.optString(i)
                        .takeIf { it.isNotBlank() }?.let(::add)
                }
            }
        )
        val pathsArr = root.optJSONArray("itemPaths") ?: JSONArray()
        val paths = buildList {
            for (i in 0 until pathsArr.length()) {
                val obj = pathsArr.optJSONObject(i) ?: continue
                val itemId = obj.optString("itemId")
                    .takeIf { it.isNotBlank() } ?: continue
                add(
                    BackupItemPath(
                        itemId = itemId,
                        title = obj.optString("title", ""),
                        mediaUri = obj.optString("mediaUri", ""),
                        folderPath = obj.optString("folderPath", ""),
                        mediaType = runCatching {
                            MediaType.valueOf(obj.optString("mediaType"))
                        }.getOrDefault(MediaType.AUDIO)
                    )
                )
            }
        }
        OrganizerPlanBackup(
            id = id,
            createdAtMs = root.optLong("createdAtMs", 0L),
            label = root.optString("label", ""),
            folders = folders,
            personOverrides = overrides,
            itemPaths = paths
        )
    }.getOrNull()

/** نتيجة التحقق بعد الاستعادة: نجاح كامل أو جزئي مصرَّح به. */
data class RestoreVerification(
    val folderCount: Int,
    val restoredAssignmentCount: Int,
    /** عناصر مسندة في النسخة لم تعد في المكتبة (ملفها غائب). */
    val missingItems: List<BackupItemPath>,
    /** مجلدات لم تطابق النسخة بعد الاستعادة. */
    val mismatchedFolderNames: List<String>
) {
    val isComplete: Boolean
        get() = missingItems.isEmpty() && mismatchedFolderNames.isEmpty()

    fun summaryArabic(): String = buildString {
        append("استُعيد $folderCount مجلداً و$restoredAssignmentCount إسناداً")
        if (isComplete) {
            append(" — تحقق كامل.")
        } else {
            append(". تعذّر جزئياً:")
            if (missingItems.isNotEmpty()) {
                append(
                    " ${missingItems.size} عنصر لم يعد في المكتبة" +
                        " (${missingItems.take(3).joinToString("، ") { it.title }})"
                )
            }
            if (mismatchedFolderNames.isNotEmpty()) {
                append(
                    " مجلدات غير مطابقة: " +
                        mismatchedFolderNames.take(3).joinToString("، ")
                )
            }
            append(".")
        }
    }
}

/**
 * تحقق الاستعادة بمقارنة الحالة الفعلية بعدها بالنسخة
 * وبوجود العناصر في المكتبة الآن — لا نجاح ادعائي.
 */
fun verifyOrganizerRestore(
    backup: OrganizerPlanBackup,
    foldersAfter: List<AiPersonFolder>,
    currentItemIds: Set<String>
): RestoreVerification {
    val afterById = foldersAfter.associateBy { it.id }
    val mismatched = backup.folders.filter { expected ->
        val actual = afterById[expected.id]
        actual == null || actual.name != expected.name ||
            actual.itemIds.toSet() != expected.itemIds.toSet()
    }.map { it.name }
    val pathsById = backup.itemPaths.associateBy { it.itemId }
    val missing = backup.folders.flatMap { it.itemIds }.distinct()
        .filter { it !in currentItemIds }
        .map { id ->
            pathsById[id] ?: BackupItemPath(id, id, "", "", MediaType.AUDIO)
        }
    return RestoreVerification(
        folderCount = foldersAfter.size,
        restoredAssignmentCount = foldersAfter.sumOf { it.itemIds.size },
        missingItems = missing,
        mismatchedFolderNames = mismatched
    )
}

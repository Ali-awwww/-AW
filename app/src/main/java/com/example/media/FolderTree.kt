package com.example.media

/**
 * الجولة 22 (حزمة D) — تصفح مجلد هرمي اختياري داخل
 * الاستماع (بند خطة التفوق 5): شجرة مجلدات حقيقية من
 * مسارات العناصر نفسها — `RELATIVE_PATH` المحفوظ في
 * [MediaItemData.folderPath] من مسح MediaStore، أو مسار
 * الملف المستخرج من رابط الاستيراد (SAF/`file://`) عبر
 * [extractMediaPath] — لا مجلد مخترَع أبداً: عنصر بلا
 * مسار معروف (تنزيل قديم برابط محتوى، رابط بث) يذهب
 * إلى «بلا مسار معروف» بعدّاده الصادق، لا إلى مجلد
 * متوهَّم.
 *
 * - البناء تمريرة واحدة بفهرسة HashMap لكل مستوى
 *   (بحث الابن O(1)) وعدّادات تُراكَم على المسار أثناء
 *   الإدراج، فمكتبة بعشرات الآلاف لا تكلّف إلا
 *   O(مجموع أجزاء المسارات). يُبنى خارج الخيط الرئيسي
 *   في الشاشة (نمط الألبومات/مجلد الشخص).
 * - الفرز بلكنة عربية (`Collator`) للمجلدات والمقاطع
 *   معاً، وكسر تعادل بنقاط الشفرة فالترتيب حتمي.
 * - أسماء المجلدات بمفتاحها الحرفي: «Music» و«music»
 *   مجلدان كما هما على القرص، لا دمج صامت.
 * - فصل الصوت/الفيديو مسؤولية المستدعي: شاشة الاستماع
 *   تمرّر الصوتيات وحدها فعدّاداتها صوتية صادقة.
 */

/**
 * عقدة مجلد في الشجرة. الجذر [path] فارغ و[name] فارغ؛
 * مقاطعه المباشرة ملفات جذر التخزين نفسه.
 */
data class FolderNode(
    /** اسم هذا المجلد وحده (آخر جزء)؛ "" للجذر. */
    val name: String,
    /** أجزاء المسار من الجذر إلى هذا المجلد. */
    val path: List<String>,
    /** المجلدات الفرعية المباشرة، مرتبة بلكنة عربية. */
    val children: List<FolderNode>,
    /** مقاطع هذا المستوى وحده (لا الفروع)، مرتبة بالعنوان. */
    val directItems: List<MediaItemData>,
    /** كل مقاطع المجلد شاملاً فروعه. */
    val totalCount: Int,
    /** مدة كل مقاطع المجلد شاملاً فروعه (مللي ثانية). */
    val totalDurationMs: Long
) {
    /** مقاطع المستوى وحده. */
    val directCount: Int get() = directItems.size

    /** مدة مقاطع المستوى وحده. */
    val directDurationMs: Long
        get() = directItems.sumOf { it.durationMs.coerceAtLeast(0L) }
}

/** نتيجة بناء الشجرة: الجذر + من لا مسار معروف لهم. */
data class FolderTree(
    val root: FolderNode,
    /** عناصر بلا مسار معروف، مرتبة بالعنوان — لا تُخفى. */
    val unknownItems: List<MediaItemData>
) {
    /** عناصر لها مسار حقيقي في الشجرة. */
    val knownCount: Int get() = root.totalCount
}

/**
 * أجزاء مجلد العنصر من الجذر، أو null إن لم يُعرَف
 * مساره. قائمة فارغة = ملف في جذر التخزين نفسه
 * (`RELATIVE_PATH` = «/» صراحة، أو مسار ملف في الجذر).
 *
 * الأولوية: [MediaItemData.folderPath] (RELATIVE_PATH
 * من المسح — الحقيقة كما قرأها النظام) ثم مسار الملف
 * من الرابط (استيراد SAF/`file://`/مسار عارٍ)، مع قصّ
 * جذر التخزين الداخلي (`/storage/emulated/0`) فيلتقي
 * المستورد مع الممسوح في المجلد نفسه. مجلد تخزين آخر
 * (بطاقة SD) يبقى جزؤه الأول اسم وحدته فلا يندمج
 * «Music» البطاقة مع «Music» الداخلي صامتاً.
 */
fun folderSegmentsForItem(item: MediaItemData): List<String>? {
    val relative = item.folderPath.trim().replace('\\', '/')
    if (relative.isNotEmpty()) {
        val segments = relative.split('/')
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "." && it != ".." }
        // الجولة 24 (حزمة D): مسار مطلق تسلّل إلى
        // folderPath (نسخة احتياطية/استيراد قديم) كان
        // يبني شجرة storage/emulated/0 منفصلة عن
        // مجلدات المسح النسبية للملفات نفسها.
        return stripStorageRoot(segments)
    }
    val path = extractMediaPath(item.mediaUri)
        ?: item.mediaUri.trim().takeIf { it.startsWith("/") }
        ?: return null
    val segments = percentDecodePath(path).split('/')
        .map { it.trim() }
        .filter { it.isNotEmpty() && it != "." && it != ".." }
    if (segments.isEmpty()) return null
    // آخر جزء اسم الملف — المجلد ما قبله.
    return stripStorageRoot(segments.dropLast(1))
}

/** قصّ جذر التخزين من أجزاء مجلد (داخلي يُقصّ، وبطاقة تبقى باسمها). */
private fun stripStorageRoot(dir: List<String>): List<String> = when {
    dir.size >= 3 && dir[0] == "storage" &&
        dir[1] == "emulated" && dir[2].all { it.isDigit() } ->
        dir.drop(3)
    dir.size >= 2 && dir[0] == "storage" ->
        // وحدة أخرى: اسمها جزء أول صريح.
        listOf(dir[1]) + dir.drop(2)
    else -> dir
}

/** فكّ ترميز %XX في مسار `file://` (لا `+` — اسم ملف لا نموذج). */
private fun percentDecodePath(path: String): String {
    if ('%' !in path) return path
    val bytes = java.io.ByteArrayOutputStream(path.length)
    var i = 0
    while (i < path.length) {
        val c = path[i]
        if (c == '%' && i + 2 < path.length) {
            val hex = path.substring(i + 1, i + 3).toIntOrNull(16)
            if (hex != null) {
                bytes.write(hex)
                i += 3
                continue
            }
        }
        bytes.write(c.toString().toByteArray(Charsets.UTF_8))
        i++
    }
    return String(bytes.toByteArray(), Charsets.UTF_8)
}

/** بانٍ مؤقت أثناء الإدراج — يُجمَّد عقدةً ثابتة في النهاية. */
private class FolderNodeBuilder(
    val name: String,
    val path: List<String>
) {
    val childrenByName = HashMap<String, FolderNodeBuilder>()
    val directItems = ArrayList<MediaItemData>()
    var totalCount = 0
    var totalDurationMs = 0L

    fun freeze(): FolderNode = FolderNode(
        name = name,
        path = path,
        // تزيين بالمفتاح مرة لكل عنصر قبل الفرز —
        // بحث خريطة عند كل مقارنة كان يلتهم مكسب
        // المفاتيح نفسها (قياس الجولة 24).
        children = childrenByName.values
            .map { it.freeze() }
            .map { it to cachedCollationKey(it.name) }
            .sortedWith { a, b ->
                compareKeys(a.second, a.first.name, b.second, b.first.name)
            }
            .map { it.first },
        directItems = directItems
            .map { it to cachedCollationKey(it.title) }
            .sortedWith { a, b ->
                compareKeys(a.second, a.first.title, b.second, b.first.title)
            }
            .map { it.first },
        totalCount = totalCount,
        totalDurationMs = totalDurationMs
    )
}

/**
 * الجولة 24 (أداء): مقارنة بمفاتيح تجميع مخبّأة لبناء
 * واحد بدل `collator.compare` الكاملة عند كل مقارنة
 * من مقارنات الفرز (العناوين تتكرر والمقارنات
 * n log n). كسر التعادل بنقاط الشفرة كما كان،
 * فالترتيب حرفياً نفسه.
 */
private fun compareKeys(
    keyA: java.text.CollationKey,
    a: String,
    keyB: java.text.CollationKey,
    b: String
): Int {
    val byLocale = keyA.compareTo(keyB)
    return if (byLocale != 0) byLocale else a.compareTo(b)
}

/**
 * يبني الشجرة من [items] بتمريرة واحدة مفهرسة.
 * العدّادات والمدد تُراكَم على كل عقدة في مسار
 * العنصر أثناء إدراجه، فلا إعادة جمع عند العرض.
 */
fun buildFolderTree(items: List<MediaItemData>): FolderTree {
    val root = FolderNodeBuilder("", emptyList())
    val unknown = ArrayList<MediaItemData>()
    for (item in items) {
        val segments = folderSegmentsForItem(item)
        if (segments == null) {
            unknown.add(item)
            continue
        }
        // الجولة 24: مدة سالبة (وسم تالف) لا تُنقص
        // مجموع مجلدها كأنها مدة حقيقية بالسالب.
        val duration = item.durationMs.coerceAtLeast(0L)
        var node = root
        node.totalCount++
        node.totalDurationMs += duration
        for ((depth, segment) in segments.withIndex()) {
            node = node.childrenByName.getOrPut(segment) {
                FolderNodeBuilder(segment, segments.subList(0, depth + 1))
            }
            node.totalCount++
            node.totalDurationMs += duration
        }
        node.directItems.add(item)
    }
    return FolderTree(
        root = root.freeze(),
        unknownItems = unknown
            .map { it to cachedCollationKey(it.title) }
            .sortedWith { a, b ->
                compareKeys(a.second, a.first.title, b.second, b.first.title)
            }
            .map { it.first }
    )
}

/** العقدة عند [path]، أو null إن اختفى المجلد من المكتبة. */
fun folderNodeAt(root: FolderNode, path: List<String>): FolderNode? {
    var node = root
    for (segment in path) {
        node = node.children.firstOrNull { it.name == segment }
            ?: return null
    }
    return node
}

/**
 * طابور تشغيل مجلد بترتيب معروض صادق وحتمي:
 * [includeSubfolders] = مقاطع المستوى أولاً بترتيب
 * عنوانها المعروض، ثم كل فرع بترتيب عرضه (عمقاً
 * أولاً)؛ وبدونها مقاطع المستوى وحده. العدد الموعود
 * في زر «تشغيل الكل» هو حجم هذه القائمة نفسه.
 */
fun folderPlayQueue(
    node: FolderNode,
    includeSubfolders: Boolean
): List<MediaItemData> {
    if (!includeSubfolders || node.children.isEmpty()) {
        return node.directItems
    }
    val queue = ArrayList<MediaItemData>(node.totalCount)
    fun append(current: FolderNode) {
        queue.addAll(current.directItems)
        for (child in current.children) append(child)
    }
    append(node)
    return queue
}

/** عدد طابور [folderPlayQueue] دون بنائه — لزرّي التشغيل والخلط. */
fun folderQueueCount(node: FolderNode, includeSubfolders: Boolean): Int =
    if (includeSubfolders) node.totalCount else node.directCount

/**
 * أقرب مسار ما زال موجوداً: إن حُذف المجلد الحالي من
 * المكتبة أثناء التصفح يصعد التنقّل لأقرب أب حي بدل
 * شاشة ميتة أو قفزة للجذر بلا تفسير.
 */
fun nearestExistingFolderPath(
    root: FolderNode,
    path: List<String>
): List<String> {
    var node = root
    var depth = 0
    for (segment in path) {
        val next = node.children.firstOrNull { it.name == segment }
            ?: break
        node = next
        depth++
    }
    return path.subList(0, depth)
}

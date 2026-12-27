package com.example.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.MediaStore
import java.io.File
import java.io.FileOutputStream

/**
 * v1.0.16 (عيب الأيقونة/الصورة — P2 الشريحة 2) — ذاكرة ملفات
 * الغلاف على القرص: `<cacheDir>/artwork/` فقط (السابقة:
 * `partial_downloads` تحت `cacheDir` نفسها).
 *
 * - التسمية عبر `artworkCacheFileName` (معقّمة، لا نص مستخدم
 *   يصل إلى مسار أبداً)؛ الصيغة JPEG جودة 85 دائماً.
 * - الكتابة عبر ملف مؤقت + إعادة تسمية — لا يظهر اسم نهائي
 *   نصف مكتوب لـ Coil أبداً.
 * - كل دالة تبتلع الاستثناءات وتعيد null / لا تفعل شيئاً:
 *   فشل الغلاف لا يُسقط الاستيراد أبداً (`artworkUri = ""`).
 * - المتصل دائماً على `Dispatchers.IO`؛ لا استدعاء من الخيط
 *   الرئيسي.
 * - قد يمسح النظام `cacheDir` تحت ضغط التخزين — ملف مفقود
 *   حالة عادية: Coil يفشل في التحميل فيظهر احتياط الأيقونة،
 *   بلا انهيار وبلا إعادة استخراج عند العرض.
 */
fun artworkDir(context: Context): File =
    File(context.cacheDir, "artwork").apply { mkdirs() }

/**
 * الجولة 21 (حزمة C، باقي P0-9) — الغلاف اليدوي اختيار
 * مستخدم لا ذاكرة مؤقتة: كان يعيش في `cacheDir` فيضيع
 * حين يطهّر النظام الذاكرة تحت ضغط التخزين أو يمسحها
 * المستخدم، قبل أي نسخ احتياطي. الآن في تخزين دائم
 * (`filesDir/manual_artwork/`) ويدخل النسخ الاحتياطي
 * ونسخ أندرويد التلقائي بقواعده. حدّ صادق: حذف بيانات
 * التطبيق أو إلغاء تثبيته بلا نسخ احتياطي يفقده ككل
 * بيانات التطبيق.
 */
fun manualArtworkDir(context: Context): File =
    File(context.filesDir, "manual_artwork").apply { mkdirs() }

/** مجلد نوع الغلاف: اليدوي دائم، والتلقائي ذاكرة مؤقتة. */
fun artworkDirForKind(context: Context, kind: ArtworkKind): File =
    if (kind == ArtworkKind.MANUAL) manualArtworkDir(context)
    else artworkDir(context)

/**
 * ترحيل أغلفة يدوية قديمة من `cacheDir/artwork/` إلى
 * التخزين الدائم: نسخ لا نقل — الرابط المحفوظ القديم
 * يبقى يعمل حتى تعيد المصالحة توجيهه، والنسخة الدائمة
 * موجودة إن طُهّرت الذاكرة قبلها. موجود أصلاً لا يُدهس
 * (الأحدث مكتوب في الدائم مباشرة). يعيد عدد المنسوخ.
 * على IO فقط.
 */
fun migrateLegacyManualArtwork(context: Context): Int {
    return try {
        val legacy = artworkDir(context)
        val durable = manualArtworkDir(context)
        val files = legacy.listFiles()?.filter {
            it.isFile && isManualArtworkUri("file:///${it.name}")
        } ?: return 0
        var copied = 0
        for (file in files) {
            val target = File(durable, file.name)
            if (target.isFile) continue
            val ok = runCatching {
                val tmp = File(durable, "${file.name}.tmp")
                file.copyTo(tmp, overwrite = true)
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
                target.isFile && target.length() == file.length()
            }.getOrDefault(false)
            if (ok) copied++
        }
        copied
    } catch (_: Exception) {
        0
    }
}

/**
 * يكتب بايتات صورة (مضمّنة غالباً PNG/WebP/BMP) كـ JPEG في
 * الذاكرة: يُفكّ الترميز بـ `inJustDecodeBounds` +
 * `inSampleSize` فلا يُفكّ أبداً بالحجم الكامل (لا OOM من
 * صورة 3000×3000)، ثم يُصغَّر إن بقي الضلع الأطول فوق
 * `maxDimensionPx` (512 للفن المضمّن). صورة تالفة أو غير
 * قابلة للفكّ → null. يعيد رابط `file://` للملف النهائي.
 */
fun writeArtworkBytes(
    context: Context,
    kind: ArtworkKind,
    itemId: String,
    bytes: ByteArray,
    maxDimensionPx: Int
): String? {
    // كراش LMK: مصدر غلاف عملاق يُرفض قبل أي فكّ —
    // الهدف 512px وسقف المصدر 8MiB (MemoryBudget)؛
    // المضمّن المرفوض يسقط للمجاور في cacheAudioArtwork.
    if (!artworkSourceBytesAcceptable(bytes.size.toLong())) return null
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val sampleSize = sampleSizeForBounds(bounds.outWidth, bounds.outHeight, maxDimensionPx)
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        writeBitmapToCache(context, kind, itemId, bitmap, maxDimensionPx)
    } catch (_: OutOfMemoryError) {
        // v1.0.17 (O2): نفاد الذاكرة عند الفكّ — عملياً لا يصل
        // إليه (الحدود + inSampleSize يقيّدان كل تخصيص)، لكن
        // إن وصل فالنتيجة "" لا انهيار الاستيراد.
        null
    } catch (_: Exception) {
        null
    }
}

/**
 * يكتب Bitmap جاهزاً (مصغّر فيديو من `generateVideoThumbnail`)
 * كـ JPEG في الذاكرة. مشترك مع `writeArtworkBytes` في النواة
 * نفسها (تصغير + مؤقت + إعادة تسمية + إخلاء).
 *
 * v1.0.17 (516/A3): النواة تتملّك `bitmap` — تُدوَّره بعد
 * الضغط؛ المتصل لا يستعمله بعد الاستدعاء (المتصلان
 * الوحيدان يمرّران صورة مولّدة محلياً لغرض الكتابة وحده).
 */
fun writeArtworkBitmap(
    context: Context,
    kind: ArtworkKind,
    itemId: String,
    bitmap: Bitmap,
    maxDimensionPx: Int
): String? {
    return try {
        writeBitmapToCache(context, kind, itemId, bitmap, maxDimensionPx)
    } catch (_: Exception) {
        null
    }
}

/** يحذف ملف غلاف عنصر (النوعان كل على حدة) — بأفضل جهد، بلا استثناء. */
fun deleteArtworkFile(context: Context, kind: ArtworkKind, itemId: String) {
    try {
        File(
            artworkDirForKind(context, kind),
            artworkCacheFileName(kind, itemId)
        ).delete()
        if (kind == ArtworkKind.MANUAL) {
            // نسخة قديمة في الذاكرة المؤقتة قبل الترحيل
            // تُحذف معها، فلا تعود عند ترحيل لاحق.
            File(
                artworkDir(context),
                artworkCacheFileName(kind, itemId)
            ).delete()
        }
    } catch (_: Exception) {
    }
}

/**
 * يكنس ملفات الغلاف اليتيمة بعد مسح MediaStore: يحذف كل ملف
 * يطابق نمط التسمية تماماً (`art_<id>.jpg` / `vthumb_<id>.jpg`
 * / `manual_<id>.jpg` — v1.0.18، 521: اليدوي اليتيم يُكنس
 * أيضاً، فالإعفاء من الإخلاء لا من الكنس) ومعرّفه ليس في
 * `liveItemIds` (بعد تعقيم المعرّفات الحية نفسها، فمعرّف كان
 * يحتاج تعقيماً لا يُحذف خطأً). اسم لا يطابق النمط يُبقى —
 * عند الشك يُبقى الملف؛ ملف يتيم باقٍ تسترده الإخلاء، أما
 * ملف حي يُحذف خطأً فيُعاد توليده فقط.
 */
fun sweepStaleArtworkFiles(
    context: Context,
    liveItemIds: Set<String>,
    // الجولة 26 (حزمة D): فحص قبل كل حذف — استعادة
    // بدأت أثناء الكنس تجعل معرّفاته الحية بالية،
    // والاستمرار يحذف أغلفة يدوية كتبتها للتو.
    // الإيقاف آمن: يتيم باقٍ يكنسه المسح التالي.
    shouldContinue: () -> Boolean = { true }
) {
    try {
        // الترحيل قبل الكنس: يدوي قديم حيّ يصل الدائم
        // أولاً، واليتيم يُكنس من المجلدين معاً.
        migrateLegacyManualArtwork(context)
        val liveSanitized = liveItemIds.map { sanitizeArtworkId(it) }.toSet()
        for (dir in listOf(artworkDir(context), manualArtworkDir(context))) {
            val files = dir.listFiles() ?: continue
            for (file in files) {
                if (!shouldContinue()) return
                val id = artworkCacheFileId(file.name) ?: continue
                if (id !in liveSanitized) {
                    runCatching { file.delete() }
                }
            }
        }
    } catch (_: Exception) {
    }
}

/**
 * يُخلي الذاكرة: إن تجاوز العدد [MAX_ARTWORK_CACHE_FILES]
 * أو الحجم 50MB يُحذف الأقدم (`lastModified`) أولاً حتى
 * يتحقق الحدان معاً (`selectArtworkEvictions`).
 *
 * v1.0.18 (521): كل ملفات ‎.jpg‎ تمرَّر إلى المنتقي وهو
 * وحده يقرر القابل للإخلاء ([isEvictableArtworkFile]) —
 * اليدوي لا يُحذف ولا يُحسَب في الحدّين.
 *
 * الجولة 5: الإخلاء دفعي — مسح المجلد كله + stat لكل ملف
 * بعد كل كتابة كان يدفع ثمنه كل مصغّر أثناء التمرير.
 * الفحص الفعلي كل 32 كتابة؛ تجاوز مؤقت بحدود 31 ملفاً
 * فوق السقف لا أثر له مع سقف الحجم القائم.
 */
private val artworkWritesSinceEvictCheck =
    java.util.concurrent.atomic.AtomicInteger(0)

fun evictArtworkIfNeeded(context: Context) {
    if (artworkWritesSinceEvictCheck.incrementAndGet() < 32) return
    artworkWritesSinceEvictCheck.set(0)
    try {
        val dir = artworkDir(context)
        val files = dir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".jpg") }
            ?: return
        val holders = files.map {
            ArtworkCacheFile(it.name, it.length(), it.lastModified())
        }
        val toEvict = selectArtworkEvictions(
            holders, MAX_ARTWORK_CACHE_FILES, MAX_ARTWORK_CACHE_BYTES
        )
        for (victim in toEvict) {
            runCatching { File(dir, victim.name).delete() }
        }
    } catch (_: Exception) {
    }
}

/**
 * v1.0.18 (521) — يقرأ دفقاً كاملاً بسقف بايتات: يعيد
 * البايتات إن كان الحجم ≤ `maxBytes`، وإلا null — بلا
 * تخصيص غير محدود من صورة عملاقة (الحارس نفسه المستعمل
 * للغلاف المجاور: `MAX_SIBLING_COVER_BYTES`).
 * قابلة لاختبار الوحدة بـ `ByteArrayInputStream`.
 */
fun readCappedBytes(input: java.io.InputStream, maxBytes: Long): ByteArray? {
    return try {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > maxBytes) return null
            out.write(buf, 0, n)
        }
        out.toByteArray()
    } catch (_: Exception) {
        null
    }
}

/**
 * v1.0.18 (521) — رابط `file://` لملف غلاف عنصر إن وُجد
 * على القرص، وإلا null. تُستعمل عند إزالة غلاف يدوي:
 * الصورة القديمة (`art_` للمضمّن/المجاور، `vthumb_` لمصغّر
 * الفيديو) لم يمسّها الكتابة اليدوية فتعود هي لا إعادة
 * توليد.
 */
fun artworkFileUriIfExists(context: Context, kind: ArtworkKind, itemId: String): String? {
    return try {
        val name = artworkCacheFileName(kind, itemId)
        val file = File(artworkDirForKind(context, kind), name)
        if (file.isFile) return Uri.fromFile(file).toString()
        if (kind == ArtworkKind.MANUAL) {
            // قديم في الذاكرة المؤقتة: يُرحَّل الآن ويُعاد
            // رابط الدائم، فلا يبقى اختيار المستخدم رهن
            // تطهير النظام.
            val legacy = File(artworkDir(context), name)
            if (legacy.isFile) {
                migrateLegacyManualArtwork(context)
                if (file.isFile) return Uri.fromFile(file).toString()
                return Uri.fromFile(legacy).toString()
            }
        }
        null
    } catch (_: Exception) {
        null
    }
}

/**
 * عامل `inSampleSize` (قوة 2) بحيث يبقى الضلع الأطول بعد
 * الفكّ ≤ `maxDimensionPx` — فلا يُفكّ الحجم الكامل أبداً.
 */
private fun sampleSizeForBounds(width: Int, height: Int, maxDimensionPx: Int): Int {
    val longest = maxOf(width, height)
    var sample = 1
    while (longest / sample > maxDimensionPx) sample *= 2
    return sample
}

/** النواة المشتركة: تصغير + كتابة مؤقتة + إعادة تسمية + إخلاء. */
private fun writeBitmapToCache(
    context: Context,
    kind: ArtworkKind,
    itemId: String,
    bitmap: Bitmap,
    maxDimensionPx: Int
): String? {
    val dir = artworkDirForKind(context, kind)
    val finalFile = File(dir, artworkCacheFileName(kind, itemId))
    val tempFile = File(dir, "${finalFile.name}.tmp")
    var scaled: Bitmap? = null
    try {
        val longest = maxOf(bitmap.width, bitmap.height)
        val toWrite = if (longest > maxDimensionPx) {
            val scale = maxDimensionPx.toFloat() / longest.toFloat()
            val scaledBitmap = Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1),
                true
            )
            scaled = scaledBitmap
            scaledBitmap
        } else {
            bitmap
        }
        FileOutputStream(tempFile).use { out ->
            if (!toWrite.compress(Bitmap.CompressFormat.JPEG, 85, out)) return null
        }
        // v1.0.17 (O3): إعادة التسمية أولاً ثم الحذف — على
        // Android (ext4/f2fs) `renameTo` يستبدل ذرياً فينجح
        // التسمية الأولى ولا يعمل الحذف أبداً؛ وعلى نظام ملفات
        // يرفض الاستبدال يُحذف الهدف ثم تُعاد المحاولة مرة
        // واحدة. القديم كان يحذف الهدف أولاً، فإن فشلت إعادة
        // التسمية بعدها ضاع الغلاف السابق.
        if (!tempFile.renameTo(finalFile)) {
            runCatching { finalFile.delete() }
            if (!tempFile.renameTo(finalFile)) return null
        }
        if (kind != ArtworkKind.MANUAL) {
            evictArtworkIfNeeded(context)
        }
        return Uri.fromFile(finalFile).toString()
    } catch (_: OutOfMemoryError) {
        // v1.0.17 (O2): كـ `writeArtworkBytes` أعلاه.
        return null
    } catch (_: Exception) {
        return null
    } finally {
        runCatching { tempFile.delete() }
        scaled?.let { runCatching { it.recycle() } }
        // v1.0.17 (516/A3): تدوير bitmap الإدخال بعد الضغط —
        // النواة تتملّك الصورة (انظر KDoc في
        // `writeArtworkBitmap`): المتصلان يمرّران صورة
        // مفكوكة/مولّدة محلياً لغرض الكتابة وحده ولا
        // يستعملانها بعد الاستدعاء. عند عدم التصغير يكون
        // `toWrite` هو الإدخال نفسه فتُدوَّر الصورة الوحيدة؛
        // وعند التصغير يُدوَّر الإدخال هنا والنسخة المصغّرة
        // في السطر أعلاه.
        runCatching { bitmap.recycle() }
    }
}

/**
 * v1.0.17 (255) — الحد الأقصى لحجم ملف غلاف مجاور يُقرأ:
 * حارس ضد ملف عملاق باسم `folder.jpg` يبتلع الذاكرة
 * عند قراءته كاملاً. كراش LMK: خُفّض من 20MB إلى
 * سقف مصدر الغلاف الموحّد 8MiB (MemoryBudget) —
 * الهدف 512px وغلاف حقيقي أصغر من ذلك بكثير.
 */
const val MAX_SIBLING_COVER_BYTES: Long = MAX_ARTWORK_SOURCE_BYTES

/**
 * v1.0.17 (255) — يحلّ رابط وسائط إلى مسار ملف مطلق، بأفضل
 * جهد، لخطوة الغلاف المجاور: (أ) `extractMediaPath` (رابط
 * `file://` أو مستند/شجرة SAF يفكّ ترميزه إلى مسار)؛ (ب) إن
 * لم يحلّ وكان الرابط `content://media/…` (صف ممسوح)،
 * استعلام عمود DATA بأفضل جهد — العمود مهمل في API 29+
 * وقد يعيد null فتُتخطى خطوة المجاور، والمضمّن ما زال يعمل.
 * أي فشل → null. لا يُستدعى إلا على `Dispatchers.IO`.
 */
fun resolveAudioFilePath(context: Context, mediaUri: String): String? {
    extractMediaPath(mediaUri)?.let { return it }
    if (!mediaUri.startsWith("content://media/")) return null
    return try {
        context.contentResolver.query(
            Uri.parse(mediaUri),
            arrayOf(MediaStore.Audio.Media.DATA),
            null, null, null
        )?.use { cursor ->
            if (!cursor.moveToFirst()) return null
            val idx = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
            if (idx == -1) return null
            cursor.getString(idx)?.trim()?.takeIf { it.isNotBlank() }
        }
    } catch (_: Exception) {
        null
    }
}

/**
 * v1.0.17 (255) — بايتات ملف الغلاف المجاور لملف صوتي
 * (`folder.jpg` أولاً ثم `cover.jpg`، بلا حساسية لحالة
 * الأحرف — الدرز النقي `siblingCoverFileName`)، أو null إن
 * لم يوجد أو تجاوز الحدّ أو فشلت قراءته. لا يُستدعى إلا على
 * `Dispatchers.IO`.
 */
fun siblingCoverBytes(audioFilePath: String): ByteArray? {
    return try {
        val parent = File(audioFilePath).parentFile ?: return null
        val names = parent.list()?.toList() ?: return null
        val coverName = siblingCoverFileName(names) ?: return null
        val coverFile = File(parent, coverName)
        if (!coverFile.isFile || coverFile.length() > MAX_SIBLING_COVER_BYTES) return null
        // قراءة بسقف لا readBytes: ملف نما بين فحص
        // الطول والقراءة لا يتجاوز السقف في الذاكرة.
        coverFile.inputStream().use { stream ->
            readCappedBytes(stream, MAX_SIBLING_COVER_BYTES)
        }
    } catch (_: Exception) {
        null
    }
}

/**
 * v1.0.17 (517/A4 + 255) — مساعد واحد لسلسلة غلاف الصوت
 * كاملة، تستعمله مواضع الاستيراد الأربعة وتمريرة «جلب
 * الأغلفة المفقودة»: صورة مضمّنة → `folder.jpg`/`cover.jpg`
 * مجاور → `""`. يعيد رابط `file://` أو `""` — لا null أبداً.
 * لا يُستدعى إلا على `Dispatchers.IO` (يفتح الملفات).
 * صوت فقط: فيديو يبقى `""` عند موضع الاستدعاء — المصغّر
 * الكسول/الحماسي يغطيه.
 */
fun cacheAudioArtwork(
    context: Context,
    itemId: String,
    metadata: ImportMetadata?,
    mediaUri: String
): String {
    metadata?.embeddedPicture?.let { bytes ->
        writeArtworkBytes(context, ArtworkKind.EMBEDDED, itemId, bytes, 512)?.let { return it }
    }
    resolveAudioFilePath(context, mediaUri)?.let { path ->
        siblingCoverBytes(path)?.let { bytes ->
            writeArtworkBytes(context, ArtworkKind.EMBEDDED, itemId, bytes, 512)?.let { return it }
        }
    }
    return ""
}

/**
 * v1.0.17 (254) — يحذف كل ملفات ذاكرة الغلاف في
 * `<cacheDir>/artwork/` ويعيد عدد المحذوفات (0 عند الفشل).
 * المجلد لا يحوي إلا ملفات `art_`/`vthumb_` الخاصة بنا
 * بالبناء، فلا يمسّ شيئاً آخر — لا قوائم تشغيل ولا سجلاً
 * ولا بيانات مكتبة، لا داخل المجلد ولا خارجه. بأفضل جهد،
 * بلا استثناء. لا يُستدعى إلا على `Dispatchers.IO`.
 */
fun clearArtworkCacheFiles(
    context: Context,
    // الجولة 28 (حزمة A): تقدم الحذف نفسه (مفحوص من
    // إجمالي ملفات المجلد) — كان يُبلَّغ بعد انتهاء
    // الحذف كله فموت عملية أثناء حذف آلاف الملفات
    // بلا دليل تقدم. مخنّق كل 16 ملفاً وآخر مرة.
    onProgress: (examined: Int, totalFiles: Int) -> Unit = { _, _ -> }
): Int {
    return try {
        // الجولة 21: اليدوي ليس ذاكرة مؤقتة — «مسح ذاكرة
        // الغلاف» كان يحذف اختيار المستخدم وروابطه.
        // يُمسح التلقائي القابل للإخلاء حصراً، واليدوي
        // (الدائم والقديم في الذاكرة) يبقى حتى يزيله
        // المستخدم من عنصره.
        migrateLegacyManualArtwork(context)
        val dir = artworkDir(context)
        val files = dir.listFiles() ?: return 0
        var deleted = 0
        for ((index, file) in files.withIndex()) {
            if (file.isFile && isEvictableArtworkFile(file.name) &&
                runCatching { file.delete() }.getOrDefault(false)
            ) {
                deleted++
            }
            if ((index + 1) % 16 == 0) {
                onProgress(index + 1, files.size)
            }
        }
        onProgress(files.size, files.size)
        deleted
    } catch (_: Exception) {
        0
    }
}

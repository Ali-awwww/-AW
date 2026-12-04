package com.example.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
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
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val sampleSize = sampleSizeForBounds(bounds.outWidth, bounds.outHeight, maxDimensionPx)
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        writeBitmapToCache(context, kind, itemId, bitmap, maxDimensionPx)
    } catch (_: Exception) {
        null
    }
}

/**
 * يكتب Bitmap جاهزاً (مصغّر فيديو من `generateVideoThumbnail`)
 * كـ JPEG في الذاكرة. مشترك مع `writeArtworkBytes` في النواة
 * نفسها (تصغير + مؤقت + إعادة تسمية + إخلاء).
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
        File(artworkDir(context), artworkCacheFileName(kind, itemId)).delete()
    } catch (_: Exception) {
    }
}

/**
 * يكنس ملفات الغلاف اليتيمة بعد مسح MediaStore: يحذف كل ملف
 * يطابق نمط التسمية تماماً (`art_<id>.jpg` / `vthumb_<id>.jpg`
 * حيث الوسط من `[A-Za-z0-9._-]+` فقط) ومعرّفه ليس في
 * `liveItemIds` (بعد تعقيم المعرّفات الحية نفسها، فمعرّف كان
 * يحتاج تعقيماً لا يُحذف خطأً). اسم لا يطابق النمط يُبقى —
 * عند الشك يُبقى الملف؛ ملف يتيم باقٍ تسترده الإخلاء، أما
 * ملف حي يُحذف خطأً فيُعاد توليده فقط.
 */
fun sweepStaleArtworkFiles(context: Context, liveItemIds: Set<String>) {
    try {
        val dir = artworkDir(context)
        val liveSanitized = liveItemIds.map { sanitizeArtworkId(it) }.toSet()
        val files = dir.listFiles() ?: return
        for (file in files) {
            val name = file.name
            val middle = when {
                name.matches(Regex("art_[A-Za-z0-9._-]+\\.jpg")) ->
                    name.removePrefix("art_").removeSuffix(".jpg")
                name.matches(Regex("vthumb_[A-Za-z0-9._-]+\\.jpg")) ->
                    name.removePrefix("vthumb_").removeSuffix(".jpg")
                else -> null
            } ?: continue
            if (middle !in liveSanitized) {
                runCatching { file.delete() }
            }
        }
    } catch (_: Exception) {
    }
}

/**
 * يُخلي الذاكرة بعد كل كتابة ناجحة: إن تجاوز العدد 200 ملف
 * أو الحجم 50MB يُحذف الأقدم (`lastModified`) أولاً حتى
 * يتحقق الحدان معاً (`selectArtworkEvictions`).
 */
fun evictArtworkIfNeeded(context: Context) {
    try {
        val dir = artworkDir(context)
        val files = dir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".jpg") &&
                (it.name.startsWith("art_") || it.name.startsWith("vthumb_"))
            }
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
    val dir = artworkDir(context)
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
        // إعادة التسمية فوق ملف موجود سلوكها يعتمد على نظام
        // الملفات — يُحذف الهدف أولاً ليكون الاستبدال مضموناً.
        runCatching { finalFile.delete() }
        if (!tempFile.renameTo(finalFile)) return null
        evictArtworkIfNeeded(context)
        return Uri.fromFile(finalFile).toString()
    } catch (_: Exception) {
        return null
    } finally {
        runCatching { tempFile.delete() }
        scaled?.let { runCatching { it.recycle() } }
    }
}

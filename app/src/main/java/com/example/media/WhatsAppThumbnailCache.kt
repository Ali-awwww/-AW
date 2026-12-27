package com.example.media

import android.graphics.Bitmap
import kotlinx.coroutines.sync.Semaphore

/**
 * كاش مصغّرات فيديو حالات واتساب بعمر العملية،
 * بسقف بايتات [WHATSAPP_THUMBNAIL_CACHE_BYTES]
 * (كان 90 بالعدد ≈ 49MiB — انظر MemoryBudget).
 * يُفرَّغ عند ضغط الذاكرة من AwApp.onTrimMemory،
 * وتوليد جديد بعده يعيد بناء ما يُعرض فقط.
 */
object WhatsAppThumbnailCache {
    private val cache = ByteBoundedLruCache<String, Bitmap>(
        maxBytes = WHATSAPP_THUMBNAIL_CACHE_BYTES,
        sizeOf = { bitmap ->
            // allocationByteCount يحسب الصفوف المبطّنة
            // فعلاً؛ byteCount احتياط لقيم شاذة.
            val allocated = bitmap.allocationByteCount
            if (allocated > 0) {
                allocated.toLong()
            } else {
                bitmap.byteCount.toLong()
            }
        }
    )

    /**
     * حدّ تزامن التوليد: شبكة حالات كاملة كانت
     * تطلق توليداً لكل بطاقة ظاهرة معاً على IO
     * (مفكّات فيديو أصلية متزامنة بلا سقف).
     * الانتظار على الرخصة قابل للإلغاء عند مغادرة
     * البطاقة الشاشة؛ التوليد الحاجب نفسه قصير.
     */
    val generationSemaphore =
        Semaphore(WHATSAPP_THUMBNAIL_MAX_CONCURRENT)

    fun get(uri: String): Bitmap? = cache.get(uri)

    fun put(uri: String, bitmap: Bitmap) {
        cache.put(uri, bitmap)
    }

    fun clear() = cache.clear()

    fun currentBytes(): Long = cache.currentBytes()
}

package com.example.media

import android.graphics.Bitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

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

    /**
     * روابط فشل إطارها فعلاً (ملف تالف/غير مقروء):
     * بلا تذكّرها كل تمرير يعيد فكّاً فاشلاً للبطاقة
     * نفسها. سقف عدد صريح ويُفرَّغ مع الكاش عند ضغط
     * الذاكرة، فمحاولة جديدة بعدها ممكنة.
     */
    private val failedUris = LinkedHashSet<String>()

    fun get(uri: String): Bitmap? = cache.get(uri)

    fun put(uri: String, bitmap: Bitmap) {
        synchronized(failedUris) { failedUris.remove(uri) }
        cache.put(uri, bitmap)
    }

    fun isFailed(uri: String): Boolean =
        synchronized(failedUris) { uri in failedUris }

    fun markFailed(uri: String) {
        synchronized(failedUris) {
            failedUris.add(uri)
            while (failedUris.size >
                WHATSAPP_THUMBNAIL_MAX_FAILED
            ) {
                failedUris.remove(failedUris.first())
            }
        }
    }

    fun clear() {
        cache.clear()
        synchronized(failedUris) { failedUris.clear() }
    }

    fun currentBytes(): Long = cache.currentBytes()

    fun size(): Int = cache.size()
}

/** سقف روابط الفشل المتذكّرة (نصوص فقط، بلا Bitmap). */
const val WHATSAPP_THUMBNAIL_MAX_FAILED = 128

/**
 * حالة مصغّرة فيديو حالة كما تراها البطاقة: التحميل
 * والفشل حالتان مختلفتان — كانتا null واحدة فبدت
 * البطاقة فارغة في الحالتين (لقطة علي 2026-12-27).
 */
sealed interface WhatsAppThumbnailState {
    data object Loading : WhatsAppThumbnailState
    data class Ready(val bitmap: Bitmap) :
        WhatsAppThumbnailState
    data object Failed : WhatsAppThumbnailState
}

/** الحالة الابتدائية من الكاش بلا أي توليد. */
fun whatsAppThumbnailInitialState(
    uri: String
): WhatsAppThumbnailState =
    WhatsAppThumbnailCache.get(uri)?.let {
        WhatsAppThumbnailState.Ready(it)
    } ?: if (WhatsAppThumbnailCache.isFailed(uri)) {
        WhatsAppThumbnailState.Failed
    } else {
        WhatsAppThumbnailState.Loading
    }

/**
 * تحميل مصغّرة حالة واحدة كسولاً عند ظهور بطاقتها:
 * كاش أولاً، ثم رخصة من سيمافور التزامن (2 كما في
 * v1.0.81)، ثم [generate] على IO عند المتصل.
 * مغادرة الخلية تلغي الانتظار على الرخصة فلا يبدأ
 * توليد أصلاً، والإلغاء أثناء التوليد الحاجب يمنع
 * تخزين نتيجته وعرضها — البطاقة غادرت. الفشل
 * يُتذكّر بسقف فلا يُعاد فكّه عند كل تمرير.
 */
suspend fun loadWhatsAppThumbnail(
    uri: String,
    generate: suspend () -> Bitmap?
): WhatsAppThumbnailState {
    WhatsAppThumbnailCache.get(uri)?.let {
        return WhatsAppThumbnailState.Ready(it)
    }
    if (WhatsAppThumbnailCache.isFailed(uri)) {
        return WhatsAppThumbnailState.Failed
    }
    return WhatsAppThumbnailCache.generationSemaphore
        .withPermit {
            // بطاقة أخرى قد تكون ولّدتها أثناء الانتظار.
            WhatsAppThumbnailCache.get(uri)?.let {
                return@withPermit WhatsAppThumbnailState.Ready(it)
            }
            if (WhatsAppThumbnailCache.isFailed(uri)) {
                return@withPermit WhatsAppThumbnailState.Failed
            }
            currentCoroutineContext().ensureActive()
            val bitmap = try {
                generate()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            // أُلغي أثناء فكّ حاجب: لا تخزين ولا عرض.
            currentCoroutineContext().ensureActive()
            if (bitmap == null) {
                WhatsAppThumbnailCache.markFailed(uri)
                WhatsAppThumbnailState.Failed
            } else {
                WhatsAppThumbnailCache.put(uri, bitmap)
                WhatsAppThumbnailState.Ready(bitmap)
            }
        }
}

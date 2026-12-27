package com.example

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.memory.MemoryCache
import com.abumuadh.crashreporter.CrashReporter
import com.example.media.COIL_MEMORY_CACHE_BYTES
import com.example.media.WhatsAppThumbnailCache
import com.example.media.shouldClearImageCaches

/**
 * كراش LMK (قتل النظام لنفاد الذاكرة): كاش صور
 * Coil بسقف بايتات صريح بدل افتراضي 25% من
 * الـheap، وتفريغ كاشات الصور كلها عند ضغط
 * الذاكرة/إخفاء الواجهة فلا تحتجز العملية
 * عشرات الميغابايتات في الخلفية حتى يقتلها
 * النظام. الصور تُعاد من ملفاتها عند العرض.
 */
class AwApp : Application(), ImageLoaderFactory {

    @Volatile
    private var imageLoader: ImageLoader? = null

    override fun onCreate() {
        super.onCreate()
        CrashReporter.install(this, "aw", BuildConfig.VERSION_NAME)
    }

    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .memoryCache {
                MemoryCache.Builder(this)
                    // Coil 2.7: maxSizeBytes يقبل Int.
                    .maxSizeBytes(COIL_MEMORY_CACHE_BYTES.toInt())
                    .build()
            }
            .build()
            .also { imageLoader = it }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (!shouldClearImageCaches(level)) return
        // لا إنشاء محمّل لم يوجد بعد لمجرد تفريغه.
        imageLoader?.memoryCache?.clear()
        WhatsAppThumbnailCache.clear()
    }

    override fun onLowMemory() {
        super.onLowMemory()
        imageLoader?.memoryCache?.clear()
        WhatsAppThumbnailCache.clear()
    }
}

package com.example.media

/**
 * v1.0.24 — سجل المستخرجات (خطة SnapTube §8 خطوة 4):
 * مستخرج واحد لكل موقع، والمرسِل يجرّب المستخرجات
 * المسجَّلة بالترتيب (SnapTube `ExtractorRegistry`).
 *
 * المواقع المدعومة الآن:
 * - Facebook: `FacebookExtractor` (HTML + DASH + تضمين).
 * - Instagram: `InstagramExtractor` (HTML العامة).
 * - TikTok: `TikTokExtractor` (HTML العامة).
 * YouTube مرفوض صراحةً في هذا الإصدار (قرار v1.0.22 —
 * `YOUTUBE_REFUSED`)؛ وX/Twitter وصفحة منصة غير مدعومة
 * تُرفَضان برسالة المنصة نفسها.
 *
 * التسجيل نفسه خالصٌ بلا شبكة — يُختبر باختبارات وحدة
 * عادية. الاستخراج الفعلي يجري في `MediaPlayerViewModel`
 * (فيسبوك/إنستغرام/تيك توك) أو في المستخرج نفسه.
 */

enum class ExtractorSite {
    FACEBOOK,
    INSTAGRAM,
    TIKTOK
}

/**
 * موقع الرابط من المنصة المكتشَفة: فيسبوك/إنستغرام/
 * تيك توك → مستخرجها؛ YouTube → `null` (مرفوض صراحةً
 * في هذا الإصدار)؛ X أو غيرها → `null` (غير مدعومة).
 * `fb.watch` و`ig.me` و`tt.site` روابط قصيرة تُحلّ
 * أولاً في `resolveLinkRedirects`، لكنها تُصنَّف هنا
 * أيضاً بالمنصة نفسها إن وصلت قبل الحلّ.
 */
fun extractorSiteForPlatform(platform: String?): ExtractorSite? = when (platform) {
    "Facebook" -> ExtractorSite.FACEBOOK
    "Instagram" -> ExtractorSite.INSTAGRAM
    "TikTok" -> ExtractorSite.TIKTOK
    else -> null
}

/** هل للمنصة مستخرج مسجَّل (أي: هل تُحاوَل أم تُرفَض فوراً)؟ */
fun hasRegisteredExtractor(platform: String?): Boolean =
    extractorSiteForPlatform(platform) != null

/** أسماء المواقع المسجَّلة في السجل (لعرضها في واجهة أو سجل). */
fun registeredExtractorSites(): List<ExtractorSite> =
    listOf(ExtractorSite.FACEBOOK, ExtractorSite.INSTAGRAM, ExtractorSite.TIKTOK)

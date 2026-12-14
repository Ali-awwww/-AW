package com.example.media

/**
 * سجل المستخرجات (خطة SnapTube §8 خطوة 4): مستخرج واحد
 * لكل موقع، والمرسِل يجرّب المستخرجات المسجَّلة بالترتيب.
 *
 * المواقع المدعومة:
 * - Facebook / Instagram / TikTok (منذ v1.0.24).
 * - YouTube وX وTelegram وReddit وVimeo وDailymotion
 *   وSoundCloud وPinterest وSnapchat وThreads
 *   (أمر علي 2026-12-12: «دعم جميع المنصات ليس فقط
 *   فيس بوك» — يوتيوب كان مرفوضاً صراحةً ففُعِّل).
 *
 * التسجيل نفسه خالصٌ بلا شبكة — يُختبر باختبارات وحدة
 * عادية. الاستخراج الفعلي في ملفات المستخرجات،
 * والتوزيع في `MediaPlayerViewModel`.
 */

enum class ExtractorSite {
    FACEBOOK,
    INSTAGRAM,
    TIKTOK,
    YOUTUBE,
    X_TWITTER,
    TELEGRAM,
    REDDIT,
    VIMEO,
    DAILYMOTION,
    SOUNDCLOUD,
    PINTEREST,
    SNAPCHAT,
    THREADS,
    ARCHIVE_ORG,
    STREAMABLE,
    RUMBLE,
    OK_RU,
    IMGUR,
    KWAI,
    LINKEDIN,
    BANDCAMP,
    GOOGLE_DRIVE,
    DROPBOX,
    BLUESKY,
    MASTODON,
    PEERTUBE,
    RUTUBE,
    COUB,
    HEARTHIS,
    BITCHUTE,
    DTUBE,
    VK_VIDEO,
    VOCAROO,
    IFUNNY,
    TENOR,
    APARAT,
    BILIBILI,
    KICK,
    APPLE_PODCASTS,
    SPREAKER,
    PODBEAN
}

/** موقع الرابط من المنصة المكتشَفة؛ null لغير المدعومة. */
fun extractorSiteForPlatform(platform: String?): ExtractorSite? = when (platform) {
    "Facebook" -> ExtractorSite.FACEBOOK
    "Instagram" -> ExtractorSite.INSTAGRAM
    "TikTok" -> ExtractorSite.TIKTOK
    "YouTube" -> ExtractorSite.YOUTUBE
    "X / Twitter" -> ExtractorSite.X_TWITTER
    "Telegram" -> ExtractorSite.TELEGRAM
    "Reddit" -> ExtractorSite.REDDIT
    "Vimeo" -> ExtractorSite.VIMEO
    "Dailymotion" -> ExtractorSite.DAILYMOTION
    "SoundCloud" -> ExtractorSite.SOUNDCLOUD
    "Pinterest" -> ExtractorSite.PINTEREST
    "Snapchat" -> ExtractorSite.SNAPCHAT
    "Threads" -> ExtractorSite.THREADS
    "Archive.org" -> ExtractorSite.ARCHIVE_ORG
    "Streamable" -> ExtractorSite.STREAMABLE
    "Rumble" -> ExtractorSite.RUMBLE
    "OK.ru" -> ExtractorSite.OK_RU
    "Imgur" -> ExtractorSite.IMGUR
    "Kwai" -> ExtractorSite.KWAI
    "LinkedIn" -> ExtractorSite.LINKEDIN
    "Bandcamp" -> ExtractorSite.BANDCAMP
    "Google Drive" -> ExtractorSite.GOOGLE_DRIVE
    "Dropbox" -> ExtractorSite.DROPBOX
    "Bluesky" -> ExtractorSite.BLUESKY
    "Mastodon" -> ExtractorSite.MASTODON
    "PeerTube" -> ExtractorSite.PEERTUBE
    "Rutube" -> ExtractorSite.RUTUBE
    "Coub" -> ExtractorSite.COUB
    "HearThis" -> ExtractorSite.HEARTHIS
    "BitChute" -> ExtractorSite.BITCHUTE
    "DTube" -> ExtractorSite.DTUBE
    "VK Video" -> ExtractorSite.VK_VIDEO
    "Vocaroo" -> ExtractorSite.VOCAROO
    "iFunny" -> ExtractorSite.IFUNNY
    "Tenor" -> ExtractorSite.TENOR
    "Aparat" -> ExtractorSite.APARAT
    "Bilibili" -> ExtractorSite.BILIBILI
    "Kick" -> ExtractorSite.KICK
    "Apple Podcasts" -> ExtractorSite.APPLE_PODCASTS
    "Spreaker" -> ExtractorSite.SPREAKER
    "Podbean" -> ExtractorSite.PODBEAN
    else -> null
}

/** هل للمنصة مستخرج مسجَّل (أي: هل تُحاوَل أم تُرفَض فوراً)؟ */
fun hasRegisteredExtractor(platform: String?): Boolean =
    extractorSiteForPlatform(platform) != null


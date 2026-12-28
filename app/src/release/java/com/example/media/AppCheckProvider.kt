package com.example.media

import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory

private const val TAG = "AppCheckInit"

/**
 * release فقط: مزوّد Play Integrity — المزوّد الصحيح لتطبيق
 * أندرويد أصلي موزّع خارج Google Play أيضاً، بشرط تسجيل
 * بصمة شهادة التوقيع في Firebase Console وإعدادات توزيع
 * خارج Play المناسبة هناك.
 *
 * كان release يركّب reCAPTCHA بمفتاح موقع إرث AI Studio،
 * فرفض Firebase AI Logic كل توكن بـ«App Check token is
 * invalid» على هاتف علي (v1.0.82). لا مفتاح موقع هنا بعد
 * اليوم، ولا مزوّد تصحيحي في release إطلاقاً (3071).
 */
internal fun installVariantAppCheckProvider(
    @Suppress("UNUSED_PARAMETER") context: Context,
    @Suppress("UNUSED_PARAMETER") intent: Intent?
) {
    FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
        PlayIntegrityAppCheckProviderFactory.getInstance()
    )
    Log.d(TAG, "PlayIntegrityAppCheckProviderFactory installed.")
}

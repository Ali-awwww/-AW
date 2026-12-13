package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageButton
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * الجولة 21 (حزمة E): لقطة ويدجت الشاشة الرئيسية
 * بحالتين — فارغ، وجارٍ بعنوان عربي طويل — بنفس
 * بوابة لقطات ScreenshotTest (`-Dscreenshots=true`)
 * فلا تعمل في الاختبارات العادية. قبل الجولة لم
 * يكن للويدجت وجود أصلاً فلا لقطة «قبل».
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ar-rSY-w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetScreenshotTest {

    private fun capture(
        name: String,
        title: String,
        subtitle: String,
        playing: Boolean
    ) {
        assumeTrue(
            "screenshots gated",
            System.getProperty("screenshots") == "true"
        )
        val context =
            ApplicationProvider.getApplicationContext<Context>()
        val root = LayoutInflater.from(context).inflate(
            R.layout.widget_home_player, null
        )
        root.findViewById<TextView>(R.id.widget_title).text = title
        root.findViewById<TextView>(R.id.widget_subtitle).text =
            subtitle
        root.findViewById<ImageButton>(R.id.widget_toggle)
            .setImageResource(
                if (playing) {
                    android.R.drawable.ic_media_pause
                } else {
                    android.R.drawable.ic_media_play
                }
            )
        val width = 1080
        val height = 240
        root.measure(
            View.MeasureSpec.makeMeasureSpec(
                width, View.MeasureSpec.EXACTLY
            ),
            View.MeasureSpec.makeMeasureSpec(
                height, View.MeasureSpec.EXACTLY
            )
        )
        root.layout(0, 0, width, height)
        val bitmap = Bitmap.createBitmap(
            width, height, Bitmap.Config.ARGB_8888
        )
        root.draw(Canvas(bitmap))
        val outDir = File("screenshots-out").apply { mkdirs() }
        FileOutputStream(File(outDir, "$name.png")).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
    }

    @Test
    fun widgetEmpty() {
        capture(
            "widget-home-empty",
            "مشغل AW",
            "تحميل • استماع • تشغيل",
            playing = false
        )
    }

    @Test
    fun widgetPlaying() {
        capture(
            "widget-home-playing",
            "محاضرة في الصبر والثبات — الجزء الأول",
            "الشيخ سمير مصطفى",
            playing = true
        )
    }
}

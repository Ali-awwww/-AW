package com.example.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

/**
 * زجاج هادئ (حكم علي 2026-12-26: الحيوي مشتّت
 * جداً): أسطح منخفضة التشبع بلون تمييز واحد،
 * وتباين النص الأساسي AA بعد تركيبها فوق الخلفية.
 */
class VividGlass20261223Test {

    private fun contrast(a: Color, b: Color): Double {
        val la = a.luminance().toDouble()
        val lb = b.luminance().toDouble()
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    /** تشبع تقريبي: فرق أعلى قناة وأدناها. */
    private fun saturation(color: Color): Float =
        maxOf(color.red, color.green, color.blue) -
            minOf(color.red, color.green, color.blue)

    @Test
    fun calmSurfacesKeepAaAndLowSaturation() {
        for ((name, scheme) in listOf(
            "dark" to DarkColorScheme,
            "light" to LightColorScheme
        )) {
            val containers = listOf(
                scheme.surfaceContainerLow,
                scheme.surfaceContainer,
                scheme.surfaceContainerHigh,
                scheme.surfaceContainerHighest,
                scheme.surfaceVariant,
                scheme.secondaryContainer,
                scheme.tertiaryContainer
            )
            for (container in containers) {
                assertTrue(
                    "$name container saturation $container",
                    saturation(container) <= 0.16f
                )
                val effective =
                    container.compositeOver(scheme.background)
                assertTrue(
                    "$name onSurface $container",
                    contrast(scheme.onSurface, effective) >= 4.5
                )
            }
            for (role in listOf(
                scheme.primary, scheme.secondary, scheme.tertiary
            )) {
                assertTrue(
                    "$name role saturation $role",
                    saturation(role) <= 0.45f
                )
            }
            assertTrue(
                "$name primary",
                contrast(scheme.onPrimary, scheme.primary) >= 4.5
            )
            assertTrue(
                "$name secondary",
                contrast(scheme.onSecondary, scheme.secondary) >= 4.5
            )
            assertTrue(
                "$name tertiary",
                contrast(scheme.onTertiary, scheme.tertiary) >= 4.5
            )
        }
    }
}

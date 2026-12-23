package com.example.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

/**
 * زجاج ملون حيوي (2026-12-23): الأسطح شفافة ملونة لا
 * سوداء معتمة، وتباين النص الأساسي والثانوي AA بعد
 * تركيبها فوق الخلفية وأقوى توهج Aurora محتمل.
 */
class VividGlass20261223Test {

    private fun contrast(a: Color, b: Color): Double {
        val la = a.luminance().toDouble()
        val lb = b.luminance().toDouble()
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    @Test
    fun vividSurfacesAreTranslucentAndKeepAa() {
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
                    "$name container must stay translucent: $container",
                    container.alpha < 0.95f
                )
                // أقوى خلفية محتملة: توهج بنفسجي فوق الأساس.
                val glowBg = Color(0xFF7C3AED).copy(alpha = 0.38f)
                    .compositeOver(scheme.background)
                val effective = container.compositeOver(glowBg)
                assertTrue(
                    "$name onSurface $container",
                    contrast(scheme.onSurface, effective) >= 4.5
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

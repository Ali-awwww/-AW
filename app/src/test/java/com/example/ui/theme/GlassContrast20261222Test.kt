package com.example.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

/**
 * واجهة زجاجية (2026-12-22): الحاويات شفافة، فالتباين
 * يُقاس بعد تركيبها فوق الخلفية لا على لونها الخام —
 * نص أساسي وثانوي فوق كل حاوية في الداكن والفاتح
 * بحد WCAG AA 4.5 على الأقل.
 */
class GlassContrast20261222Test {

    private fun contrast(a: Color, b: Color): Double {
        val la = a.luminance().toDouble()
        val lb = b.luminance().toDouble()
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    @Test
    fun glassContainersKeepAaContrastDarkAndLight() {
        for ((name, scheme) in listOf(
            "dark" to DarkColorScheme,
            "light" to LightColorScheme
        )) {
            val containers = listOf(
                scheme.surfaceContainerLow,
                scheme.surfaceContainer,
                scheme.surfaceContainerHigh,
                scheme.surfaceContainerHighest,
                scheme.surfaceVariant
            )
            for (container in containers) {
                val effective = container.compositeOver(scheme.background)
                assertTrue(
                    "$name onSurface $container",
                    contrast(scheme.onSurface, effective) >= 4.5
                )
                assertTrue(
                    "$name onSurfaceVariant $container",
                    contrast(scheme.onSurfaceVariant, effective) >= 4.5
                )
            }
            assertTrue(
                "$name primary",
                contrast(scheme.onPrimary, scheme.primary) >= 4.5
            )
        }
    }
}

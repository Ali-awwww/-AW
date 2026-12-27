package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.media.OrganizerMood
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal data class MoodPalette(
    val orbPrimary: Color,
    val orbSecondary: Color,
    val orbAccent: Color,
    val energyAlpha: Float,
    val borderTint: Color
)

@Composable
internal fun rememberAnimatedMoodPalette(mood: OrganizerMood): MoodPalette {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    val target = remember(mood, isDark) {
        when (mood) {
            OrganizerMood.IDLE -> MoodPalette(
                orbPrimary = if (isDark) Color(0xFF3FA6C4) else Color(0xFF38A3C7),
                orbSecondary = if (isDark) Color(0xFF4F5FD1) else Color(0xFF6B7AE8),
                orbAccent = if (isDark) Color(0xFF2F6F8F) else Color(0xFF7EC8E3),
                energyAlpha = if (isDark) 0.20f else 0.16f,
                borderTint = if (isDark) Color(0xFF8FD8E8) else Color(0xFF1E7E96)
            )
            OrganizerMood.THINKING -> MoodPalette(
                orbPrimary = Color(0xFF38D4FF),
                orbSecondary = Color(0xFF8C62FF),
                orbAccent = Color(0xFF4B8BFF),
                energyAlpha = if (isDark) 0.40f else 0.28f,
                borderTint = Color(0xFF6CE0FF)
            )
            OrganizerMood.TOOL_RUNNING -> MoodPalette(
                orbPrimary = Color(0xFF2FE3B8),
                orbSecondary = Color(0xFF38B6FF),
                orbAccent = Color(0xFFFFC15E),
                energyAlpha = if (isDark) 0.38f else 0.26f,
                borderTint = Color(0xFF4BECC2)
            )
            OrganizerMood.SUCCESS -> MoodPalette(
                orbPrimary = Color(0xFF3AD99B),
                orbSecondary = Color(0xFF56D4E8),
                orbAccent = Color(0xFF26A69A),
                energyAlpha = if (isDark) 0.34f else 0.24f,
                borderTint = Color(0xFF5AE6AF)
            )
            OrganizerMood.ERROR -> MoodPalette(
                orbPrimary = Color(0xFFFF6E7D),
                orbSecondary = Color(0xFFFFA057),
                orbAccent = Color(0xFFB83A5E),
                energyAlpha = if (isDark) 0.30f else 0.22f,
                borderTint = Color(0xFFFF8A96)
            )
        }
    }

    val colorSpec = tween<Color>(durationMillis = 850, easing = FastOutSlowInEasing)
    val floatSpec = tween<Float>(durationMillis = 700, easing = FastOutSlowInEasing)

    val p by animateColorAsState(target.orbPrimary, animationSpec = colorSpec, label = "orbPrimary")
    val s by animateColorAsState(target.orbSecondary, animationSpec = colorSpec, label = "orbSecondary")
    val a by animateColorAsState(target.orbAccent, animationSpec = colorSpec, label = "orbAccent")
    val e by animateFloatAsState(target.energyAlpha, animationSpec = floatSpec, label = "energyAlpha")
    val b by animateColorAsState(target.borderTint, animationSpec = colorSpec, label = "borderTint")

    return MoodPalette(
        orbPrimary = p,
        orbSecondary = s,
        orbAccent = a,
        energyAlpha = e,
        borderTint = b
    )
}

/**
 * Full-bleed living aurora glass background whose ambient colors and breathing
 * intensity shift smoothly according to the Gemini model's live state.
 */
@Composable
internal fun OrganizerGlassBackground(
    mood: OrganizerMood,
    palette: MoodPalette,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val bgBase = MaterialTheme.colorScheme.background
    val isDark = bgBase.luminance() < 0.5f

    val infiniteTransition = rememberInfiniteTransition(label = "auroraTransition")
    val orbit by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 16000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "auroraOrbit"
    )
    val pulse by infiniteTransition.animateFloat(
        initialValue = 0.88f,
        targetValue = 1.16f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "auroraPulse"
    )
    val activeBoost by animateFloatAsState(
        targetValue = when (mood) {
            OrganizerMood.THINKING, OrganizerMood.TOOL_RUNNING -> 1f
            OrganizerMood.SUCCESS -> 0.65f
            OrganizerMood.ERROR -> 0.55f
            OrganizerMood.IDLE -> 0.2f
        },
        animationSpec = tween(700),
        label = "activeBoost"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bgBase)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val maxDim = size.maxDimension
            val breath = 1f + (pulse - 1f) * (0.4f + activeBoost * 0.8f)

            // Subtle deep atmospheric vertical wash
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        palette.orbSecondary.copy(alpha = if (isDark) 0.10f else 0.08f),
                        bgBase,
                        palette.orbPrimary.copy(alpha = if (isDark) 0.07f else 0.05f)
                    )
                )
            )

            // Primary floating orb (top-end shifting toward center while thinking)
            val center1 = Offset(
                x = w * (0.76f + 0.18f * cos(orbit) * (0.5f + activeBoost * 0.7f)),
                y = h * (0.14f + 0.09f * sin(orbit * 1.2f) + activeBoost * 0.08f)
            )
            val radius1 = maxDim * 0.58f * breath
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        palette.orbPrimary.copy(alpha = palette.energyAlpha),
                        palette.orbPrimary.copy(alpha = palette.energyAlpha * 0.35f),
                        Color.Transparent
                    ),
                    center = center1,
                    radius = radius1
                ),
                radius = radius1,
                center = center1
            )

            // Secondary floating orb (mid-start violet / blue counterbalance)
            val center2 = Offset(
                x = w * (0.16f + 0.20f * sin(orbit * 0.85f + 1.1f)),
                y = h * (0.42f + 0.14f * cos(orbit * 0.9f))
            )
            val radius2 = maxDim * 0.54f * (2f - breath * 0.9f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        palette.orbSecondary.copy(alpha = palette.energyAlpha * 0.92f),
                        palette.orbSecondary.copy(alpha = palette.energyAlpha * 0.28f),
                        Color.Transparent
                    ),
                    center = center2,
                    radius = radius2
                ),
                radius = radius2,
                center = center2
            )

            // Accent orb rising gently behind the floating composer capsule
            val center3 = Offset(
                x = w * (0.52f + 0.26f * cos(orbit * 1.4f + 2.4f)),
                y = h * (0.86f + 0.05f * sin(orbit * 1.1f))
            )
            val radius3 = maxDim * 0.50f * breath
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        palette.orbAccent.copy(alpha = palette.energyAlpha * 0.85f),
                        Color.Transparent
                    ),
                    center = center3,
                    radius = radius3
                ),
                radius = radius3,
                center = center3
            )

            // Delicate top edge horizon highlight
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.White.copy(alpha = if (isDark) 0.04f else 0.35f),
                        Color.Transparent
                    ),
                    startY = 0f,
                    endY = h * 0.18f
                )
            )
        }

        content()
    }
}

/**
 * Frosted glass card/bubble modifier with translucent fill, specular diagonal border,
 * and subtle elevation shadow tuned for dark & light themes.
 */
@Composable
internal fun Modifier.organizerGlass(
    shape: Shape,
    tint: Color? = null,
    borderTint: Color = Color.White,
    borderAlphaTop: Float = 0.24f,
    borderAlphaBottom: Float = 0.07f,
    fillAlphaTop: Float = 0.12f,
    fillAlphaBottom: Float = 0.05f,
    elevation: Dp = 8.dp
): Modifier {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val baseFill = tint ?: if (isDark) Color(0xFF151C28) else Color.White
    val fillBrush = Brush.linearGradient(
        colors = listOf(
            baseFill.copy(alpha = if (isDark) (0.56f + fillAlphaTop) else 0.80f),
            baseFill.copy(alpha = if (isDark) (0.42f + fillAlphaBottom) else 0.62f)
        )
    )
    val specularBrush = Brush.linearGradient(
        colors = listOf(
            borderTint.copy(alpha = if (isDark) borderAlphaTop else 0.85f),
            Color.White.copy(alpha = if (isDark) 0.08f else 0.45f),
            borderTint.copy(alpha = if (isDark) borderAlphaBottom else 0.18f)
        )
    )
    return this
        .shadow(elevation, shape, clip = false)
        .clip(shape)
        .background(fillBrush, shape)
        .border(1.dp, specularBrush, shape)
}

/**
 * Luminous animated AI orb used in the welcome hero and next to assistant messages.
 */
@Composable
internal fun OrganizerAiOrb(
    mood: OrganizerMood,
    palette: MoodPalette,
    size: Dp,
    iconSize: Dp,
    modifier: Modifier = Modifier
) {
    val isActive = mood == OrganizerMood.THINKING || mood == OrganizerMood.TOOL_RUNNING
    val infiniteTransition = rememberInfiniteTransition(label = "aiOrbTransition")
    val spin by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isActive) 2800 else 11000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "aiOrbSpin"
    )
    val breathScale by infiniteTransition.animateFloat(
        initialValue = 0.96f,
        targetValue = if (isActive) 1.08f else 1.02f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isActive) 950 else 2800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "aiOrbScale"
    )

    Box(
        modifier = modifier
            .size(size)
            .scale(breathScale)
            .drawBehind {
                // Outer luminous halo
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            palette.orbPrimary.copy(alpha = if (isActive) 0.42f else 0.22f),
                            Color.Transparent
                        ),
                        radius = this.size.maxDimension * 0.72f
                    ),
                    radius = this.size.maxDimension * 0.72f
                )
                // Sweeping glowing ring
                rotate(degrees = spin) {
                    drawCircle(
                        brush = Brush.sweepGradient(
                            colors = listOf(
                                palette.orbPrimary.copy(alpha = 0.85f),
                                palette.orbSecondary.copy(alpha = 0.70f),
                                Color.White.copy(alpha = 0.25f),
                                palette.orbPrimary.copy(alpha = 0.85f)
                            )
                        ),
                        radius = (this.size.minDimension / 2f) - 1.dp.toPx(),
                        style = Stroke(width = 1.6.dp.toPx())
                    )
                }
            }
            .clip(CircleShape)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        palette.orbPrimary.copy(alpha = 0.28f),
                        palette.orbSecondary.copy(alpha = 0.28f)
                    )
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Default.AutoAwesome,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.94f),
            modifier = Modifier.size(iconSize)
        )
    }
}

/**
 * Staggered glowing wave dots displayed inside the frosted thinking pill.
 */
@Composable
internal fun ThinkingWaveDots(
    color: Color,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "thinkingDots")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "dotsPhase"
    )
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(3) { index ->
            val wave = ((sin(phase - index * 0.9f) + 1f) / 2f)
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .scale(0.65f + wave * 0.55f)
                    .clip(CircleShape)
                    .background(color.copy(alpha = 0.42f + wave * 0.58f))
            )
        }
    }
}

/**
 * Smooth entrance animation for chat bubbles and cards so new replies glide into view.
 */
@Composable
internal fun AnimatedChatEntry(
    content: @Composable () -> Unit
) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(220)) +
            slideInVertically(
                animationSpec = spring(
                    dampingRatio = 0.82f,
                    stiffness = Spring.StiffnessMediumLow
                ),
                initialOffsetY = { it / 3 }
            ) +
            scaleIn(
                initialScale = 0.96f,
                animationSpec = tween(220, easing = FastOutSlowInEasing)
            )
    ) {
        content()
    }
}

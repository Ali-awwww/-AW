package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Professional Monochrome (Black & White) Material 3 Tonal Palette
val MonoWhite = Color(0xFFFFFFFF)
val MonoBlack = Color(0xFF000000)

val PurePrimary = Color(0xFFFFFFFF)
val OnPurePrimary = Color(0xFF000000)
val PrimaryContainer = Color(0xFFE0E0E0)
val OnPrimaryContainer = Color(0xFF0D0D0D)

val SecondaryGray = Color(0xFFB8B8B8)
val OnSecondaryGray = Color(0xFF000000)
val SecondaryContainer = Color(0xFF262626)
val OnSecondaryContainer = Color(0xFFF2F2F2)

// الجولة 29 (حزمة E): كان #9E9E9E — تباينه على أعلى
// سطح (#383838) 4.377 دون WCAG AA 4.5 للنصوص؛ #A8A8A8
// يعطي 4.931 ويبقى رمادياً أحادياً.
val TertiarySubtle = Color(0xFFA8A8A8)
val OnTertiarySubtle = Color(0xFF000000)
val TertiaryContainer = Color(0xFF333333)
val OnTertiaryContainer = Color(0xFFFFFFFF)

val SurfaceBase = Color(0xFF0A0A0A)
val SurfaceContainerLowest = Color(0xFF000000)
val SurfaceContainerLow = Color(0xFF141414)
val SurfaceContainer = Color(0xFF1E1E1E)
val SurfaceContainerHigh = Color(0xFF2A2A2A)
val SurfaceContainerHighest = Color(0xFF383838)

// الجولة 30 (حزمة E): كان #3A3A3A — حدود الحقول
// والرقائق على سطح #141414 بتباين 1.47 فتكاد تختفي؛
// رُفع إلى #5F5F5F (~2.9).
// الجولة 33 (حزمة E): #5F5F5F على بطاقات الإعدادات
// #2A2A2A بتباين 2.25 دون WCAG 1.4.11 (3:1 لحدود
// مكوّنات الواجهة)؛ #737373 يعطي 3.03 هناك و3.52
// على #1E1E1E، وoutline #7D7D7D يعطي 3.49 على
// #2A2A2A فيبقى أقوى من outlineVariant.
val OutlineSubtle = Color(0xFF737373)
val OutlineStrong = Color(0xFF7D7D7D)

// الجولة 32 (حزمة E): تمييز بطاقة مختارة/جارية بحاوية
// فاتحة شفافة — alpha 0.35–0.45 كان يخلط #E0E0E0 على
// أسطح داكنة فينتج رمادياً وسطياً (~#6A–#7C) نصّه
// الثانوي #B0B0B0 بتباين 1.9–2.5 وحتى الأبيض 4.17،
// دون WCAG AA 4.5. عند 0.14 الخلفية ~#43 على أفتح
// سطح حاوٍ (#2A2A2A) فالثانوي ~4.6 والأبيض ~10.5،
// والتمييز باقٍ ظاهراً فوق surfaceContainer (#1E1E1E)
// مع حدود البطاقات.
const val HighlightContainerAlpha = 0.14f

val OnSurfacePrimary = Color(0xFFFAFAFA)
val OnSurfaceSecondary = Color(0xFFB0B0B0)
val OnSurfaceMuted = Color(0xFF808080)

// الجولة 29 (حزمة E): كان #FF5252 — نص خطأ bodySmall
// على بطاقات surfaceVariant (#2A2A2A) بتباين 4.498 دون
// 4.5، وعلى أعلى سطح 3.675؛ #FF7A7A يعطي 5.685 و4.644.
val ErrorMonochrome = Color(0xFFFF7A7A)
val OnErrorMonochrome = Color(0xFF000000)
val ErrorContainerMono = Color(0xFF3D1515)
val OnErrorContainerMono = Color(0xFFFFD9D9)

// Semantic aliases
val NeonCyan = PurePrimary
val NeonViolet = SecondaryGray
val NeonPink = TertiarySubtle

val DarkBackground = SurfaceBase
val DarkSurface = SurfaceContainerLow
val DarkSurfaceElevated = SurfaceContainer
val DarkSurfaceBorder = OutlineSubtle

val TextPrimary = OnSurfacePrimary
val TextSecondary = OnSurfaceSecondary
val TextMuted = OnSurfaceMuted

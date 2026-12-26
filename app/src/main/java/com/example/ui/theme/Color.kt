package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// زجاج هادئ (حكم علي 2026-12-26: الحيوي مشتّت جداً):
// لون تمييز واحد سماوي خافت، وأسطح رمادية/كحلية
// منخفضة التشبع، وحدود رقيقة بلا توهجات متنافسة.
val MonoWhite = Color(0xFFFFFFFF)
val MonoBlack = Color(0xFF000000)

val PurePrimary = Color(0xFF8FD8E8)
val OnPurePrimary = Color(0xFF06222B)
val PrimaryContainer = Color(0xFF1D4A57)
val OnPrimaryContainer = Color(0xFFDFF3F8)

val SecondaryGray = Color(0xFFB9C4D6)
val OnSecondaryGray = Color(0xFF1A2233)
val SecondaryContainer = Color(0xFF273142)
val OnSecondaryContainer = Color(0xFFE4EAF4)

// الجولة 29 (حزمة E): كان #9E9E9E — تباينه على أعلى
// سطح (#383838) 4.377 دون WCAG AA 4.5 للنصوص؛ #A8A8A8
// يعطي 4.931 ويبقى رمادياً أحادياً.
val TertiarySubtle = Color(0xFFAFC3D9)
val OnTertiarySubtle = Color(0xFF16202F)
val TertiaryContainer = Color(0xFF232E3F)
val OnTertiaryContainer = Color(0xFFE2EAF4)

val SurfaceBase = Color(0xFF0B0E14)
val SurfaceContainerLowest = Color(0xFF0E1219)
val SurfaceContainerLow = Color(0xFF131922)
val SurfaceContainer = Color(0xFF171E29)
val SurfaceContainerHigh = Color(0xFF1E2634)
val SurfaceContainerHighest = Color(0xFF273243)

// الجولة 30 (حزمة E): كان #3A3A3A — حدود الحقول
// والرقائق على سطح #141414 بتباين 1.47 فتكاد تختفي؛
// رُفع إلى #5F5F5F (~2.9).
// الجولة 33 (حزمة E): #5F5F5F على بطاقات الإعدادات
// #2A2A2A بتباين 2.25 دون WCAG 1.4.11 (3:1 لحدود
// مكوّنات الواجهة)؛ #737373 يعطي 3.03 هناك و3.52
// على #1E1E1E، وoutline #7D7D7D يعطي 3.49 على
// #2A2A2A فيبقى أقوى من outlineVariant.
val OutlineSubtle = Color(0xFF7E8CA3)
val OutlineStrong = Color(0xFF9AA8BF)

// الجولة 32 (حزمة E): تمييز بطاقة مختارة/جارية بحاوية
// فاتحة شفافة — alpha 0.35–0.45 كان يخلط #E0E0E0 على
// أسطح داكنة فينتج رمادياً وسطياً (~#6A–#7C) نصّه
// الثانوي #B0B0B0 بتباين 1.9–2.5 وحتى الأبيض 4.17،
// دون WCAG AA 4.5. عند 0.14 الخلفية ~#43 على أفتح
// سطح حاوٍ (#2A2A2A) فالثانوي ~4.6 والأبيض ~10.5،
// والتمييز باقٍ ظاهراً فوق surfaceContainer (#1E1E1E)
// مع حدود البطاقات.
const val HighlightContainerAlpha = 0.30f

val OnSurfacePrimary = Color(0xFFF2F5F9)
val OnSurfaceSecondary = Color(0xFFC2CBD9)
val OnSurfaceMuted = Color(0xFF98A4B8)

// الجولة 29 (حزمة E): كان #FF5252 — نص خطأ bodySmall
// على بطاقات surfaceVariant (#2A2A2A) بتباين 4.498 دون
// 4.5، وعلى أعلى سطح 3.675؛ #FF7A7A يعطي 5.685 و4.644.
val ErrorMonochrome = Color(0xFFFF8A8A)
val OnErrorMonochrome = Color(0xFF000000)
val ErrorContainerMono = Color(0xFF3E1E24)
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

package com.example.teleprompter_xw.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

// 品牌色：薛哥口播工作台的"影棚黄"
val BrandYellow = Color(0xFFFFD400)
/** 亮色主题下的品牌黄替代色：深琥珀（黄系），在浅色背景上保证可读性 */
val BrandYellowDark = Color(0xFF7A6000)
val StudioOnBrand = Color(0xFF141414)

// ---------- 暗色（影棚）方案 ----------
val StudioBackground = Color(0xFF0E0F12)
val StudioSurface = Color(0xFF17181D)
val StudioSurfaceHigh = Color(0xFF22242B)
val StudioOnBackground = Color(0xFFEDEDEF)
val StudioOnSurfaceVariant = Color(0xFF9AA0A8)

private val StudioColorScheme = darkColorScheme(
    primary = BrandYellow,
    onPrimary = StudioOnBrand,
    primaryContainer = Color(0xFF3A3200),
    onPrimaryContainer = BrandYellow,
    secondary = StudioSurfaceHigh,
    onSecondary = StudioOnBackground,
    secondaryContainer = StudioSurfaceHigh,
    onSecondaryContainer = StudioOnBackground,
    background = StudioBackground,
    onBackground = StudioOnBackground,
    surface = StudioSurface,
    onSurface = StudioOnBackground,
    surfaceVariant = StudioSurfaceHigh,
    onSurfaceVariant = StudioOnSurfaceVariant,
    outline = Color(0xFF3C3F47),
    surfaceContainer = Color(0xFF1C1E23),
    surfaceContainerHigh = Color(0xFF23252C),
    error = Color(0xFFFF6B6B)
)

// ---------- 亮色（日光）方案 ----------
val DayBackground = Color(0xFFF7F7F4)
val DaySurface = Color(0xFFF0F0EC)
val DaySurfaceHigh = Color(0xFFE4E4DF)
val DayOnBackground = Color(0xFF1C1C1E)
val DayOnSurfaceVariant = Color(0xFF5F6368)

private val DayColorScheme = lightColorScheme(
    primary = BrandYellow,
    onPrimary = StudioOnBrand,
    primaryContainer = Color(0xFFFFE95C),
    onPrimaryContainer = StudioOnBrand,
    secondary = DaySurfaceHigh,
    onSecondary = DayOnBackground,
    secondaryContainer = DaySurfaceHigh,
    onSecondaryContainer = DayOnBackground,
    background = DayBackground,
    onBackground = DayOnBackground,
    surface = DaySurface,
    onSurface = DayOnBackground,
    surfaceVariant = DaySurfaceHigh,
    onSurfaceVariant = DayOnSurfaceVariant,
    outline = Color(0xFFD5D5D0),
    surfaceContainer = Color(0xFFF0F0EC),
    surfaceContainerHigh = Color(0xFFE9E9E4),
    error = Color(0xFFD84040)
)

/** Google 风格圆角体系：小控件 10 / 卡片 14 / 大容器 18 / 大弹层 24 */
private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun Teleprompter_xwTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    // 品牌黄贯穿明暗两套方案，跟随系统深浅色切换
    MaterialTheme(
        colorScheme = if (darkTheme) StudioColorScheme else DayColorScheme,
        typography = Typography,
        shapes = AppShapes,
        content = content
    )
}

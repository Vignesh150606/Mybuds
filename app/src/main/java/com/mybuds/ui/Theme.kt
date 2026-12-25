package com.mybuds.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Deep blue ink on cool neutrals. Every role is set, or Material fills the gaps with its own purple.
private val Light = lightColorScheme(
    primary = Color(0xFF1B4B66),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFCBE3F1),
    onPrimaryContainer = Color(0xFF0A2C40),
    inversePrimary = Color(0xFF9CCBE6),
    secondary = Color(0xFF456070),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFCBE3F1),
    onSecondaryContainer = Color(0xFF0A2C40),
    tertiary = Color(0xFF3B6470),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFCBE8EE),
    onTertiaryContainer = Color(0xFF0B313B),
    background = Color(0xFFEDF1F3),
    onBackground = Color(0xFF14191C),
    surface = Color(0xFFEDF1F3),
    onSurface = Color(0xFF14191C),
    surfaceVariant = Color(0xFFDCE3E7),
    onSurfaceVariant = Color(0xFF48545B),
    surfaceTint = Color(0xFF1B4B66),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceDim = Color(0xFFD3DADE),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFBFCFD),
    surfaceContainer = Color(0xFFFBFCFD),
    surfaceContainerHigh = Color(0xFFF6F8F9),
    surfaceContainerHighest = Color(0xFFDFE6EA),
    inverseSurface = Color(0xFF293035),
    inverseOnSurface = Color(0xFFEDF1F3),
    outline = Color(0xFF6E7B83),
    outlineVariant = Color(0xFFC9D2D7),
    error = Color(0xFFAB2B23),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFADAD5),
    onErrorContainer = Color(0xFF5C120C),
    scrim = Color(0xFF000000),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF9CCBE6),
    onPrimary = Color(0xFF06344B),
    primaryContainer = Color(0xFF1F4A62),
    onPrimaryContainer = Color(0xFFCBE3F1),
    inversePrimary = Color(0xFF1B4B66),
    secondary = Color(0xFFB0C9D7),
    onSecondary = Color(0xFF1B333F),
    secondaryContainer = Color(0xFF1F4A62),
    onSecondaryContainer = Color(0xFFCBE3F1),
    tertiary = Color(0xFFA5CDD9),
    onTertiary = Color(0xFF07353F),
    tertiaryContainer = Color(0xFF234C57),
    onTertiaryContainer = Color(0xFFCBE8EE),
    background = Color(0xFF0E1214),
    onBackground = Color(0xFFE0E5E8),
    surface = Color(0xFF0E1214),
    onSurface = Color(0xFFE0E5E8),
    surfaceVariant = Color(0xFF2B3338),
    onSurfaceVariant = Color(0xFFABB7BE),
    surfaceTint = Color(0xFF9CCBE6),
    surfaceBright = Color(0xFF343C41),
    surfaceDim = Color(0xFF0E1214),
    surfaceContainerLowest = Color(0xFF1A2023),
    surfaceContainerLow = Color(0xFF1A2023),
    surfaceContainer = Color(0xFF1A2023),
    surfaceContainerHigh = Color(0xFF22292D),
    surfaceContainerHighest = Color(0xFF30393E),
    inverseSurface = Color(0xFFE0E5E8),
    inverseOnSurface = Color(0xFF293035),
    outline = Color(0xFF86939B),
    outlineVariant = Color(0xFF38434A),
    error = Color(0xFFFFB4A9),
    onError = Color(0xFF5C120C),
    errorContainer = Color(0xFF6E2019),
    onErrorContainer = Color(0xFFFADAD5),
    scrim = Color(0xFF000000),
)

/** Blue for left and red for right, as on hi-fi leads. Used only for telling the buds apart. */
@Immutable
class Sides(val left: Color, val right: Color) {
    fun of(side: Side) = if (side == Side.LEFT) left else right
}

/** The ground behind the buds in each noise mode. */
@Immutable
class Grounds(val anc: Color, val off: Color, val transparency: Color)

/** On the buds themselves, under a white letter. */
internal val BadgeColors = Sides(Color(0xFF1C6CB0), Color(0xFFC63D2C))
private val DarkSides = Sides(Color(0xFF6DB3EC), Color(0xFFF58372))
internal val LocalSides = staticCompositionLocalOf { BadgeColors }
internal val LocalGrounds = staticCompositionLocalOf { LightGrounds }

internal val LocalFinish = staticCompositionLocalOf { Finish.GRAY }

private val LightGrounds = Grounds(Color(0xFFB1CADA), Color(0xFFD3D9DC), Color(0xFFC4E6EC))
private val DarkGrounds = Grounds(Color(0xFF17344A), Color(0xFF272D31), Color(0xFF255763))

// The phone's own typeface, with weight doing the work.
// All in sp: text fields blend two of these, and mixing sp with em crashes.
private val Type = Typography().run {
    copy(
        displaySmall = displaySmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.72).sp),
        headlineMedium = headlineMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.56).sp),
        headlineSmall = headlineSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.36).sp),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.22).sp),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
        titleSmall = titleSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
        bodyLarge = bodyLarge.copy(letterSpacing = 0.sp),
        bodyMedium = bodyMedium.copy(letterSpacing = 0.sp),
        labelLarge = labelLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
    )
}

private val Corners = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun MybudsTheme(dark: Boolean = isSystemInDarkTheme(), finish: Finish = Finish.GRAY, content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalGrounds provides if (dark) DarkGrounds else LightGrounds,
        LocalSides provides if (dark) DarkSides else BadgeColors,
        LocalFinish provides finish,
    ) {
        MaterialTheme(colorScheme = if (dark) Dark else Light, shapes = Corners, typography = Type, content = content)
    }
}

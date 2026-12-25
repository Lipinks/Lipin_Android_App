package com.example.helloworld

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Lipin's teal into indigo, kept for the one highlight on a page and the sign-in and lock screens. */
val HeroGradient = listOf(Color(0xFF0B7A70), Color(0xFF2B5C9E), Color(0xFF3F3DAE))

// One shape for everything of a kind, so screens line up.
val CARD_SHAPE = RoundedCornerShape(22.dp)
val TILE_SHAPE = RoundedCornerShape(14.dp)
val CHIP_SHAPE = RoundedCornerShape(12.dp)

private val LightColors = lightColorScheme(
    primary = Color(0xFF0B7A70),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD9F3EE),
    onPrimaryContainer = Color(0xFF07433D),
    secondary = Color(0xFF4F46E5),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE7E8FF),
    onSecondaryContainer = Color(0xFF2B2680),
    background = Color(0xFFF4F6F8),
    onBackground = Color(0xFF10161D),
    surface = Color.White,
    onSurface = Color(0xFF10161D),
    surfaceVariant = Color(0xFFF0F3F5),
    onSurfaceVariant = Color(0xFF576270),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color(0xFFF4F6F8),
    surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Color(0xFFE6EAEE),
    outline = Color(0xFFB9C2CC),
    outlineVariant = Color(0xFFE3E8EC),
    error = Color(0xFFC92A2A),
    errorContainer = Color(0xFFFDE8E6),
    onErrorContainer = Color(0xFF7A1C1C),
    inverseSurface = Color(0xFF1C242D),
    inverseOnSurface = Color(0xFFF1F4F7),
    inversePrimary = Color(0xFF62DDCD),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF4FD6C5),
    onPrimary = Color(0xFF00231F),
    primaryContainer = Color(0xFF103C39),
    onPrimaryContainer = Color(0xFFBCF4EB),
    secondary = Color(0xFFA9B1FF),
    onSecondary = Color(0xFF17174A),
    secondaryContainer = Color(0xFF272B57),
    onSecondaryContainer = Color(0xFFDFE2FF),
    background = Color(0xFF0A0E13),
    onBackground = Color(0xFFE8EDF2),
    surface = Color(0xFF12181F),
    onSurface = Color(0xFFE8EDF2),
    surfaceVariant = Color(0xFF1B232C),
    onSurfaceVariant = Color(0xFF9BA8B5),
    surfaceContainerLowest = Color(0xFF0A0E13),
    surfaceContainerLow = Color(0xFF12181F),
    surfaceContainer = Color(0xFF161D25),
    surfaceContainerHigh = Color(0xFF19212A),
    surfaceContainerHighest = Color(0xFF26313C),
    outline = Color(0xFF475463),
    outlineVariant = Color(0xFF222C36),
    error = Color(0xFFFF8A80),
    errorContainer = Color(0xFF451C1C),
    onErrorContainer = Color(0xFFFFD9D5),
    inverseSurface = Color(0xFFE8EDF2),
    inverseOnSurface = Color(0xFF161D25),
    inversePrimary = Color(0xFF0B7A70),
)

/** Colours with a fixed meaning in Lipin, chosen separately for light and dark. */
@Immutable
data class LipinColors(
    val isDark: Boolean,
    val income: Color,
    val expense: Color,
    /** Everything for a day is filled in. */
    val done: Color,
    val onDone: Color,
    /** Something is still missing. */
    val pending: Color,
    val pendingContainer: Color,
    val onPendingContainer: Color,
    val wakeUp: Color,
    val sleep: Color,
    val sleepHours: Color,
    val officeIn: Color,
    val officeOut: Color,
    val happy: Color,
    val se: Color,
    /** For telling categories and payment modes apart. The first eight pass the colour-blind check in this order. */
    val series: List<Color>,
)

private val LightLipin = LipinColors(
    isDark = false,
    income = Color(0xFF12803C),
    expense = Color(0xFFCF1F48),
    done = Color(0xFF2563EB),
    onDone = Color.White,
    pending = Color(0xFFB56A00),
    pendingContainer = Color(0xFFFFF1D9),
    onPendingContainer = Color(0xFF7A4600),
    wakeUp = Color(0xFFC77700),
    sleep = Color(0xFF4F5BD5),
    sleepHours = Color(0xFF7A4DD8),
    officeIn = Color(0xFF0E9384),
    officeOut = Color(0xFFD6336C),
    happy = Color(0xFFFFE3A8),
    se = Color(0xFFCDE9FB),
    series = listOf(
        Color(0xFF4F5BD5), Color(0xFF0E9384), Color(0xFFC77700), Color(0xFFD6336C),
        Color(0xFF7A4DD8), Color(0xFF3C8F3C), Color(0xFF1C7EC2), Color(0xFFB8478F),
        Color(0xFF6B7785), Color(0xFFA8560F), Color(0xFF2E3A8C), Color(0xFF0A5F56),
        Color(0xFF8F1F47), Color(0xFF7D8B1E),
    ),
)

private val DarkLipin = LipinColors(
    isDark = true,
    income = Color(0xFF5BD68A),
    expense = Color(0xFFFF8099),
    done = Color(0xFF6BA1FF),
    onDone = Color(0xFF04163A),
    pending = Color(0xFFF0AE45),
    pendingContainer = Color(0xFF33270F),
    onPendingContainer = Color(0xFFFFD795),
    wakeUp = Color(0xFFD18B1F),
    sleep = Color(0xFF8390F5),
    sleepHours = Color(0xFFA583F0),
    officeIn = Color(0xFF2BB3A1),
    officeOut = Color(0xFFE8608C),
    happy = Color(0xFF5A4413),
    se = Color(0xFF174460),
    series = listOf(
        Color(0xFF8390F5), Color(0xFF2BB3A1), Color(0xFFD18B1F), Color(0xFFE8608C),
        Color(0xFFA583F0), Color(0xFF5BAE5B), Color(0xFF4A9FE0), Color(0xFFD070AD),
        Color(0xFF93A0AE), Color(0xFFC98253), Color(0xFF6472C9), Color(0xFF4F9C92),
        Color(0xFFC25B7F), Color(0xFFA3B04A),
    ),
)

private val LocalLipinColors = staticCompositionLocalOf { LightLipin }

/** Lipin's own colours, next to Material's. */
val MaterialTheme.lipin: LipinColors
    @Composable @ReadOnlyComposable get() = LocalLipinColors.current

val HeroBrush: Brush = Brush.linearGradient(HeroGradient)

/** Digits all equally wide, so times and amounts line up. */
private const val EVEN_DIGITS = "tnum"

private val LipinType = Typography().run {
    fun TextStyle.set(size: Double, line: Int, weight: FontWeight, spacing: Double = 0.0) = copy(
        fontSize = size.sp,
        lineHeight = line.sp,
        fontWeight = weight,
        letterSpacing = spacing.sp,
        fontFeatureSettings = EVEN_DIGITS,
    )
    copy(
        displaySmall = displaySmall.set(34.0, 40, FontWeight.Bold, -0.6),
        headlineLarge = headlineLarge.set(30.0, 36, FontWeight.Bold, -0.5),
        headlineMedium = headlineMedium.set(25.0, 30, FontWeight.Bold, -0.4),
        headlineSmall = headlineSmall.set(22.0, 28, FontWeight.Bold, -0.3),
        titleLarge = titleLarge.set(19.0, 25, FontWeight.SemiBold, -0.2),
        titleMedium = titleMedium.set(16.0, 22, FontWeight.SemiBold, -0.1),
        titleSmall = titleSmall.set(14.0, 20, FontWeight.SemiBold),
        bodyLarge = bodyLarge.set(16.0, 23, FontWeight.Normal),
        bodyMedium = bodyMedium.set(14.0, 20, FontWeight.Normal),
        bodySmall = bodySmall.set(12.5, 17, FontWeight.Normal),
        labelLarge = labelLarge.set(14.0, 19, FontWeight.Medium),
        labelMedium = labelMedium.set(12.0, 16, FontWeight.Medium),
        labelSmall = labelSmall.set(11.0, 14, FontWeight.Medium),
    )
}

private val LipinShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = CHIP_SHAPE,
    medium = TILE_SHAPE,
    large = CARD_SHAPE,
    extraLarge = RoundedCornerShape(28.dp),
)

/** Follows the phone's light/dark setting. */
@Composable
fun RoutineTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    CompositionLocalProvider(LocalLipinColors provides if (dark) DarkLipin else LightLipin) {
        MaterialTheme(
            colorScheme = if (dark) DarkColors else LightColors,
            typography = LipinType,
            shapes = LipinShapes,
        ) {
            // Text straight on the page, outside any card, in the page's own text colour.
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground, content = content)
        }
    }
}

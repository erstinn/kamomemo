package io.github.erstinn.kamomemo.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.erstinn.kamomemo.resources.Res
import io.github.erstinn.kamomemo.resources.mplus_rounded_extrabold
import io.github.erstinn.kamomemo.resources.mplus_rounded_medium
import org.jetbrains.compose.resources.Font

/** Duckling Pond. */
object Pond {
    /** Primary buttons, and whatever is selected. */
    val DucklingYellow = Color(0xFFFFD85C)
    val DucklingShade = Color(0xFFE9B93A)

    /** Icons and accents. */
    val ApricotBeak = Color(0xFFFF985C)
    val ApricotShade = Color(0xFFDE7638)

    /** Cards and panels. */
    val PondBlue = Color(0xFFBDE9F5)
    val PondShade = Color(0xFF85CBE0)

    /** Success. */
    val LilyMint = Color(0xFFA6DFC5)
    val LilyShade = Color(0xFF7DC2A3)

    /** Background. */
    val Vanilla = Color(0xFFFFF9E9)
    val VanillaShade = Color(0xFFE9E1C8)

    /** Text and outlines. */
    val DeepTeal = Color(0xFF173F42)
    val SoftTeal = Color(0xFF4A6668)
}

@Composable
private fun rounded() = FontFamily(
    Font(Res.font.mplus_rounded_medium, FontWeight.Medium),
    Font(Res.font.mplus_rounded_extrabold, FontWeight.ExtraBold),
)

/** Asking for Japanese keeps characters missing from the font from being drawn in their Chinese form. */
private fun FontFamily.style(size: Int, line: Int, weight: FontWeight = FontWeight.Medium) = TextStyle(
    fontFamily = this,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = line.sp,
    localeList = LocaleList("ja-JP"),
)

private fun FontFamily.typography() = Typography(
    displaySmall = style(34, 42, FontWeight.ExtraBold),
    headlineMedium = style(28, 36, FontWeight.ExtraBold),
    headlineSmall = style(24, 32, FontWeight.ExtraBold),
    titleLarge = style(21, 28, FontWeight.ExtraBold),
    titleMedium = style(17, 24, FontWeight.ExtraBold),
    titleSmall = style(14, 20, FontWeight.ExtraBold),
    bodyLarge = style(17, 26),
    bodyMedium = style(15, 22),
    bodySmall = style(13, 18),
    labelLarge = style(16, 22, FontWeight.ExtraBold),
    labelMedium = style(13, 18, FontWeight.ExtraBold),
    labelSmall = style(11, 15),
)

private val colors = lightColorScheme(
    primary = Pond.DucklingYellow,
    onPrimary = Pond.DeepTeal,
    primaryContainer = Pond.DucklingYellow,
    onPrimaryContainer = Pond.DeepTeal,
    secondary = Pond.ApricotBeak,
    onSecondary = Pond.DeepTeal,
    secondaryContainer = Pond.PondBlue,
    onSecondaryContainer = Pond.DeepTeal,
    tertiary = Pond.LilyMint,
    onTertiary = Pond.DeepTeal,
    background = Pond.Vanilla,
    onBackground = Pond.DeepTeal,
    surface = Pond.Vanilla,
    onSurface = Pond.DeepTeal,
    surfaceVariant = Pond.PondBlue,
    onSurfaceVariant = Pond.SoftTeal,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Color.White,
    outline = Pond.SoftTeal,
    outlineVariant = Pond.VanillaShade,
)

@Composable
fun KamoTheme(content: @Composable () -> Unit) {
    val font = rounded()
    // The palette is a sunny one, so there is no dark variant.
    MaterialTheme(
        colorScheme = colors,
        typography = remember(font) { font.typography() },
        shapes = Shapes(
            small = RoundedCornerShape(12.dp),
            medium = RoundedCornerShape(18.dp),
            large = RoundedCornerShape(24.dp),
            extraLarge = RoundedCornerShape(28.dp),
        ),
        content = content,
    )
}

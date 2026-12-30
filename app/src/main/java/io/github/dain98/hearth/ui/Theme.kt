package io.github.dain98.hearth.ui

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import io.github.dain98.hearth.R

/** Indigo-dyed linen. Any other colour only ever stands for a housemate. */
val Cloth = Color(0xFF171F42)
val Fold = Color(0xFF202A55)
val Seam = Color(0xFF3B477C)
val Linen = Color(0xFFEEF0F8)
val Faded = Color(0xFFB1BADE)

fun thread(hex: String) = runCatching { Color(0xFF000000 or hex.drop(1).toLong(16)) }.getOrDefault(Faded)

private val Zilla = FontFamily(Font(R.font.zilla_slab_regular, FontWeight.Normal), Font(R.font.zilla_slab_semibold, FontWeight.SemiBold))
private fun style(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontFamily = Zilla, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp)

val Body = style(18, 26)
val Small = style(16, 22).copy(color = Faded)
val Strong = style(18, 24, FontWeight.SemiBold)
val Heading = style(22, 28, FontWeight.SemiBold)
val Headline = style(28, 34, FontWeight.SemiBold)

@Composable
fun HearthTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = darkColorScheme(
        primary = Linen, onPrimary = Cloth, secondary = Linen, onSecondary = Cloth, secondaryContainer = Seam, onSecondaryContainer = Linen,
        background = Cloth, onBackground = Linen, surface = Cloth, onSurface = Linen, onSurfaceVariant = Faded, surfaceVariant = Fold,
        surfaceContainer = Fold, surfaceContainerHigh = Fold, surfaceContainerHighest = Fold, surfaceContainerLow = Fold,
        outline = Seam, outlineVariant = Seam, error = Linen, onError = Cloth, tertiary = Linen, onTertiary = Cloth,
    ),
    typography = Typography().run {
        copy(
            headlineLarge = headlineLarge.copy(fontFamily = Zilla), titleLarge = titleLarge.copy(fontFamily = Zilla), titleMedium = titleMedium.copy(fontFamily = Zilla),
            bodyLarge = Body, bodyMedium = bodyMedium.copy(fontFamily = Zilla), bodySmall = bodySmall.copy(fontFamily = Zilla),
            labelLarge = Strong.copy(fontSize = 16.sp), labelMedium = labelMedium.copy(fontFamily = Zilla), labelSmall = labelSmall.copy(fontFamily = Zilla),
        )
    },
) {
    CompositionLocalProvider(LocalContentColor provides Linen, LocalTextStyle provides Body, content = content)
}

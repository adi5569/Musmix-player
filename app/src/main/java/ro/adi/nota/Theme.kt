package ro.adi.nota

import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.ColorScheme
import androidx.core.graphics.ColorUtils

// Accent portocaliu pentru telefoanele fără Dynamic Color (sub Android 12).
private val LightColors = lightColorScheme(
    primary = Color(0xFF9A4600),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDBC8),
    onPrimaryContainer = Color(0xFF321300),
    secondaryContainer = Color(0xFFFFDBC8),
    onSecondaryContainer = Color(0xFF2B160A),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFFB68B),
    onPrimary = Color(0xFF522300),
    primaryContainer = Color(0xFF753400),
    onPrimaryContainer = Color(0xFFFFDBC8),
    secondaryContainer = Color(0xFF5C4032),
    onSecondaryContainer = Color(0xFFFFDBC8),
)

private fun tone(hue: Float, saturation: Float, lightness: Float) =
    Color(ColorUtils.HSLToColor(floatArrayOf(hue, saturation, lightness)))

private fun accentColors(accent: Accent, dark: Boolean): ColorScheme {
    val h = accent.hue ?: return if (dark) DarkColors else LightColors
    return if (dark) {
        darkColorScheme(
            primary = tone(h, 0.9f, 0.78f),
            onPrimary = tone(h, 0.9f, 0.14f),
            primaryContainer = tone(h, 0.7f, 0.28f),
            onPrimaryContainer = tone(h, 0.9f, 0.9f),
            secondaryContainer = tone(h, 0.4f, 0.27f),
            onSecondaryContainer = tone(h, 0.6f, 0.9f),
        )
    } else {
        lightColorScheme(
            primary = tone(h, 0.75f, 0.32f),
            onPrimary = Color.White,
            primaryContainer = tone(h, 0.9f, 0.88f),
            onPrimaryContainer = tone(h, 0.9f, 0.12f),
            secondaryContainer = tone(h, 0.7f, 0.88f),
            onSecondaryContainer = tone(h, 0.6f, 0.14f),
        )
    }
}

// One UI 9: fundal gri deschis cu carduri albe, sau negru cu carduri gri închis; accent albastru Samsung.
private fun oneUiColors(dark: Boolean): ColorScheme = if (dark) {
    darkColorScheme(
        primary = Color(0xFF6EA8FF),
        onPrimary = Color(0xFF00255A),
        primaryContainer = Color(0xFF1E3A66),
        onPrimaryContainer = Color(0xFFD6E4FF),
        secondaryContainer = Color(0xFF263447),
        onSecondaryContainer = Color(0xFFD6E4FA),
        background = Color.Black,
        surface = Color.Black,
        surfaceContainerLowest = Color.Black,
        surfaceContainerLow = Color(0xFF121214),
        surfaceContainer = Color(0xFF1B1B1D),
        surfaceContainerHigh = Color(0xFF242427),
        surfaceContainerHighest = Color(0xFF2E2E32),
    )
} else {
    lightColorScheme(
        primary = Color(0xFF2E7BEB),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFD9E8FF),
        onPrimaryContainer = Color(0xFF0A2547),
        secondaryContainer = Color(0xFFDCE8FA),
        onSecondaryContainer = Color(0xFF10243D),
        background = Color(0xFFF4F4F6),
        surface = Color(0xFFF4F4F6),
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = Color(0xFFFAFAFB),
        surfaceContainer = Color.White,
        surfaceContainerHigh = Color(0xFFEBEBEF),
        surfaceContainerHighest = Color(0xFFE2E2E7),
    )
}

/** Colțuri mari și rotunjite, ca în One UI. */
private val OneUiShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(22.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp),
)

@Composable
fun MusixTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val settings = Settings.get(context)
    val dark = when (settings.theme) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val oneUi = settings.appTheme == AppTheme.ONEUI
    var colors = when {
        Build.VERSION.SDK_INT >= 31 && settings.dynamicColor ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        oneUi -> oneUiColors(dark)
        else -> accentColors(settings.accent, dark)
    }
    if (oneUi) {
        // Suprafețele One UI, peste culorile alese (inclusiv Material You).
        val base = oneUiColors(dark)
        colors = colors.copy(
            background = base.background, surface = base.surface,
            surfaceContainerLowest = base.surfaceContainerLowest, surfaceContainerLow = base.surfaceContainerLow,
            surfaceContainer = base.surfaceContainer, surfaceContainerHigh = base.surfaceContainerHigh,
            surfaceContainerHighest = base.surfaceContainerHighest,
        )
    }
    if (dark && settings.pureBlack) {
        colors = colors.copy(background = Color.Black, surface = Color.Black, surfaceContainerLowest = Color.Black)
    }

    // Pictogramele din barele de sistem urmează tema aleasă, nu pe cea a telefonului.
    val activity = context as? ComponentActivity
    DisposableEffect(activity, dark) {
        val bars = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark }
        activity?.enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        onDispose {}
    }
    val typography = if (oneUi) {
        val t = MaterialTheme.typography
        t.copy(
            headlineSmall = t.headlineSmall.copy(fontWeight = FontWeight.Medium),
            titleLarge = t.titleLarge.copy(fontWeight = FontWeight.Medium),
            titleMedium = t.titleMedium.copy(fontWeight = FontWeight.Medium),
        )
    } else MaterialTheme.typography
    MaterialTheme(
        colorScheme = colors,
        shapes = if (oneUi) OneUiShapes else MaterialTheme.shapes,
        typography = typography,
        content = content,
    )
}

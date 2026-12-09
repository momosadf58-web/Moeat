package de.mo.moeat.ui

import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.intl.LocaleList as TextLocales
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.*
import de.mo.moeat.R
import java.util.Locale

/** The variable Fraunces file defaults to weight 900 and WONK 1; both instances pin calmer axes. */
@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun fraunces(weight: Int, opticalSize: Float) = FontFamily(Font(R.font.fraunces, FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight), FontVariation.Setting("opsz", opticalSize),
        FontVariation.Setting("WONK", 0f), FontVariation.Setting("SOFT", 50f))))
/** Large titles. */
internal val Fraunces = fraunces(520, 72f)
/** Card titles (18 sp and smaller). */
internal val FrauncesText = fraunces(480, 24f)
internal val LocalLanguage = compositionLocalOf { "de" }
internal val LocalSaffron = compositionLocalOf { Color(0xFFD9A441) }

/** Keeps the Activity as base (dialogs, startActivity) and only swaps the resources for the app language. */
internal fun Context.localized(language: String): Context {
    val resources = createConfigurationContext(Configuration(resources.configuration).apply {
        val locale = Locale.forLanguageTag(language)
        setLocales(LocaleList(locale))
        setLayoutDirection(locale)
    }).resources
    return object : android.content.ContextWrapper(this) {
        override fun getResources(): android.content.res.Resources = resources
    }
}

// Every role is set so no Material default (lilac) can leak in. Selection uses Salbei, borders Fladen.
private val dark = darkColorScheme(
    primary = Color(0xFFAFC9A0), onPrimary = Color(0xFF173018),
    primaryContainer = Color(0xFF344735), onPrimaryContainer = Color(0xFFE0F1D5), inversePrimary = Color(0xFF3E5A3E),
    secondary = Color(0xFFAFC9A0), onSecondary = Color(0xFF173018),
    secondaryContainer = Color(0xFF2A2E2B), onSecondaryContainer = Color(0xFFECE6DA),
    tertiary = Color(0xFFD9A441), onTertiary = Color(0xFF2E2008),
    tertiaryContainer = Color(0xFF4A3A1A), onTertiaryContainer = Color(0xFFF3DDB0),
    background = Color(0xFF121413), onBackground = Color(0xFFECE6DA),
    surface = Color(0xFF1B1E1C), onSurface = Color(0xFFECE6DA),
    surfaceVariant = Color(0xFF2A2E2B), onSurfaceVariant = Color(0xFFA8A69E), surfaceTint = Color.Transparent,
    inverseSurface = Color(0xFFECE6DA), inverseOnSurface = Color(0xFF1B1E1C),
    error = Color(0xFFE08A6D), onError = Color(0xFF33180E),
    errorContainer = Color(0xFF4A2418), onErrorContainer = Color(0xFFF6D2C5),
    outline = Color(0xFFA8A69E), outlineVariant = Color(0xFF2A2E2B), scrim = Color.Black,
    surfaceBright = Color(0xFF2A2E2B), surfaceDim = Color(0xFF121413),
    surfaceContainerLowest = Color(0xFF0E100F), surfaceContainerLow = Color(0xFF171A18),
    surfaceContainer = Color(0xFF1B1E1C), surfaceContainerHigh = Color(0xFF2A2E2B),
    surfaceContainerHighest = Color(0xFF333834),
)
private val light = lightColorScheme(
    primary = Color(0xFF3E5A3E), onPrimary = Color.White,
    primaryContainer = Color(0xFFD7E6CE), onPrimaryContainer = Color(0xFF173018), inversePrimary = Color(0xFFAFC9A0),
    secondary = Color(0xFF3E5A3E), onSecondary = Color.White,
    secondaryContainer = Color(0xFFE8E1D4), onSecondaryContainer = Color(0xFF1F2320),
    tertiary = Color(0xFF8F5A1E), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF3DDB0), onTertiaryContainer = Color(0xFF3A2608),
    background = Color(0xFFF4EFE6), onBackground = Color(0xFF1F2320),
    surface = Color(0xFFFFFDF8), onSurface = Color(0xFF1F2320),
    surfaceVariant = Color(0xFFE8E1D4), onSurfaceVariant = Color(0xFF5E625B), surfaceTint = Color.Transparent,
    inverseSurface = Color(0xFF1F2320), inverseOnSurface = Color(0xFFF4EFE6),
    error = Color(0xFFA23B2F), onError = Color.White,
    errorContainer = Color(0xFFF6D2C5), onErrorContainer = Color(0xFF410E08),
    outline = Color(0xFF5E625B), outlineVariant = Color(0xFFE8E1D4), scrim = Color.Black,
    surfaceBright = Color(0xFFFFFDF8), surfaceDim = Color(0xFFE8E1D4),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFAF6EE),
    surfaceContainer = Color(0xFFFFFDF8), surfaceContainerHigh = Color(0xFFE8E1D4),
    surfaceContainerHighest = Color(0xFFDDD5C6),
)

internal val LocalDarkMode = compositionLocalOf { true }

/** Selected chips and day circles (DESIGN.md, Farben): Salbei of the current mode, so the fill stands out on both backgrounds. */
internal val Sage: Color @Composable @ReadOnlyComposable get() = if (LocalDarkMode.current) Color(0xFFAFC9A0) else Color(0xFF3E5A3E)
internal val OnSage: Color @Composable @ReadOnlyComposable get() = if (LocalDarkMode.current) Color(0xFF173018) else Color.White

@Composable
internal fun MoeatTheme(theme: String = "system", content: @Composable () -> Unit) {
    val base = LocalContext.current
    val system = LocalConfiguration.current
    val context = remember(base, system) { base.localized("de") }
    val systemDark = isSystemInDarkTheme() ||
        (system.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_UNDEFINED
    val darkMode = when (theme) { "light" -> false; "dark" -> true; else -> systemDark }
    val locales = TextLocales("de")
    fun style(size: Int, serif: Boolean = false): TextStyle {
        val sp = size
        val family = if (size > 18) Fraunces else FrauncesText
        return TextStyle(
            fontFamily = if (serif) family else FontFamily.Default,
            fontWeight = if (serif) FontWeight(if (size > 18) 520 else 480) else FontWeight.Normal,
            fontSize = sp.sp, lineHeight = (sp * if (serif) 1.25 else 1.4).sp, localeList = locales,
            // No automatic hyphenation: it split titles badly ("Lin-sen", "knusp-rigen"). Whole words wrap instead.
            hyphens = Hyphens.None,
            lineBreak = if (serif) LineBreak.Heading else LineBreak.Unspecified,
        )
    }
    // The status and navigation bar icons follow the app's own light or dark mode, not only the phone's.
    val view = androidx.compose.ui.platform.LocalView.current
    if (!view.isInEditMode) SideEffect {
        (base as? android.app.Activity)?.window?.let { window ->
            androidx.core.view.WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkMode
                isAppearanceLightNavigationBars = !darkMode
            }
        }
    }
    CompositionLocalProvider(
        LocalContext provides context, LocalConfiguration provides context.resources.configuration,
        LocalLayoutDirection provides LayoutDirection.Ltr,
        LocalLanguage provides "de", LocalDarkMode provides darkMode, LocalSaffron provides if (darkMode) Color(0xFFD9A441) else Color(0xFF8F5A1E),
    ) {
        MaterialTheme(
            colorScheme = if (darkMode) dark else light,
            typography = Typography(
                headlineLarge = style(32, true), headlineMedium = style(28, true),
                titleLarge = style(22, true), titleMedium = style(18, true), titleSmall = style(16, true),
                bodyLarge = style(16), bodyMedium = style(14), bodySmall = style(12),
                labelLarge = style(14), labelMedium = style(12), labelSmall = style(12),
            ),
            shapes = Shapes(
                small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(20.dp),
                large = RoundedCornerShape(28.dp),
            ),
            content = content,
        )
    }
}

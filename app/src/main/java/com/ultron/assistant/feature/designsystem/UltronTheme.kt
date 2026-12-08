package com.ultron.assistant.feature.designsystem

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

// Warm paper off-white palette: soft alabaster canvas reduces LED glare while keeping crisp >= 4.5:1 contrast.
private val PaperCanvas = Color(0xFFF5F4EF)
private val PaperElevated = Color(0xFFFAF9F5)
private val PaperMuted = Color(0xFFECEAE2)
private val PaperBorder = Color(0xFFE1DED4)
private val PaperInk = Color(0xFF1F1E1B)
private val PaperInkSecondary = Color(0xFF615E56)
private val SlateAccent = Color(0xFF35537A)
private val SlateContainer = Color(0xFFE3ECF5)
private val SlateInk = Color(0xFF162840)
private val SageAccent = Color(0xFF3B6652)
private val SageContainer = Color(0xFFE2EDE7)
private val CodeSlate = Color(0xFF23252A)
private val CodeText = Color(0xFFECEDF0)

// Matching warm charcoal dark mode without pure #000000 smear or harsh #FFFFFF halation.
private val CharcoalCanvas = Color(0xFF161614)
private val CharcoalElevated = Color(0xFF1F1E1B)
private val CharcoalMuted = Color(0xFF292824)
private val CharcoalBorder = Color(0xFF35342F)
private val ChalkInk = Color(0xFFE6E3DC)
private val ChalkInkSecondary = Color(0xFFA8A49B)
private val SlateAccentDark = Color(0xFFA2C0E8)
private val SlateContainerDark = Color(0xFF26384F)

private val LightColours = lightColorScheme(
    primary = SlateAccent,
    onPrimary = PaperElevated,
    primaryContainer = SlateContainer,
    onPrimaryContainer = SlateInk,
    secondary = SageAccent,
    onSecondary = PaperElevated,
    secondaryContainer = SageContainer,
    onSecondaryContainer = Color(0xFF162E23),
    background = PaperCanvas,
    onBackground = PaperInk,
    surface = PaperCanvas,
    onSurface = PaperInk,
    surfaceContainerLowest = PaperElevated,
    surfaceContainerLow = Color(0xFFF7F6F1),
    surfaceContainer = Color(0xFFF1EFE8),
    surfaceContainerHigh = PaperMuted,
    surfaceContainerHighest = Color(0xFFE5E2D8),
    surfaceVariant = PaperMuted,
    onSurfaceVariant = PaperInkSecondary,
    outline = Color(0xFFC7C3B7),
    outlineVariant = PaperBorder,
    inverseSurface = CodeSlate,
    inverseOnSurface = CodeText,
    error = Color(0xFFB44332),
    onError = PaperElevated,
    errorContainer = Color(0xFFF6E5E2),
    onErrorContainer = Color(0xFF5C1D14)
)

private val DarkColours = darkColorScheme(
    primary = SlateAccentDark,
    onPrimary = Color(0xFF10243C),
    primaryContainer = SlateContainerDark,
    onPrimaryContainer = Color(0xFFD6E6FA),
    secondary = Color(0xFF8EC2AA),
    onSecondary = Color(0xFF102A1F),
    secondaryContainer = Color(0xFF233B30),
    onSecondaryContainer = Color(0xFFCDE8DA),
    background = CharcoalCanvas,
    onBackground = ChalkInk,
    surface = CharcoalCanvas,
    onSurface = ChalkInk,
    surfaceContainerLowest = Color(0xFF121210),
    surfaceContainerLow = CharcoalElevated,
    surfaceContainer = Color(0xFF24231F),
    surfaceContainerHigh = CharcoalMuted,
    surfaceContainerHighest = Color(0xFF31302B),
    surfaceVariant = CharcoalMuted,
    onSurfaceVariant = ChalkInkSecondary,
    outline = Color(0xFF56544D),
    outlineVariant = CharcoalBorder,
    inverseSurface = Color(0xFF2A2C32),
    inverseOnSurface = CodeText,
    error = Color(0xFFFFB4A8),
    onError = Color(0xFF64180F),
    errorContainer = Color(0xFF7D271B),
    onErrorContainer = Color(0xFFFFDAD4)
)

@Composable
fun UltronTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColour: Boolean = false,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current

    val colours = when {
        dynamicColour && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && darkTheme ->
            dynamicDarkColorScheme(context)

        dynamicColour && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            dynamicLightColorScheme(context)

        darkTheme -> DarkColours
        else -> LightColours
    }

    MaterialTheme(
        colorScheme = colours,
        typography = UltronTypography,
        content = content
    )
}

package it.rfmariano.denaro.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext

val LocalDenaroColors = staticCompositionLocalOf { LightExtendedColors }

/** Denaro semantic colors (positive / warning) for the current theme. */
val MaterialTheme.denaroColors: DenaroExtendedColors
    @Composable
    @ReadOnlyComposable
    get() = LocalDenaroColors.current

fun supportsDynamicColor(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

internal fun resolveDenaroColorScheme(
    useDarkTheme: Boolean,
    amoledBlack: Boolean,
    dynamicColorScheme: ColorScheme? = null,
): ColorScheme = when {
    dynamicColorScheme != null ->
        if (useDarkTheme && amoledBlack) dynamicColorScheme.toAmoledBlack() else dynamicColorScheme

    useDarkTheme && amoledBlack -> AmoledDarkColorScheme
    useDarkTheme -> DarkColorScheme
    else -> LightColorScheme
}

internal fun denaroPreviewColorSchemes(
    context: android.content.Context,
    dynamicColor: Boolean,
    amoledBlack: Boolean,
): Pair<ColorScheme, ColorScheme> {
    val useDynamic = dynamicColor && supportsDynamicColor()
    val light = resolveDenaroColorScheme(
        useDarkTheme = false,
        amoledBlack = false,
        dynamicColorScheme = if (useDynamic) dynamicLightColorScheme(context) else null,
    )
    val dark = resolveDenaroColorScheme(
        useDarkTheme = true,
        amoledBlack = amoledBlack,
        dynamicColorScheme = if (useDynamic) dynamicDarkColorScheme(context) else null,
    )
    return light to dark
}

@Composable
fun DenaroTheme(
    darkTheme: Boolean? = null,
    dynamicColor: Boolean = false,
    amoledBlack: Boolean = false,
    content: @Composable () -> Unit,
) {
    val useDarkTheme = darkTheme ?: isSystemInDarkTheme()
    val context = LocalContext.current
    val colorScheme = remember(context, useDarkTheme, dynamicColor, amoledBlack) {
        val dynamicScheme = if (dynamicColor && supportsDynamicColor()) {
            if (useDarkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        } else {
            null
        }
        resolveDenaroColorScheme(
            useDarkTheme = useDarkTheme,
            amoledBlack = amoledBlack,
            dynamicColorScheme = dynamicScheme,
        )
    }
    CompositionLocalProvider(
        LocalDenaroColors provides if (useDarkTheme) DarkExtendedColors else LightExtendedColors,
    ) {
        MaterialExpressiveTheme(
            colorScheme = colorScheme,
            motionScheme = MotionScheme.expressive(),
            typography = Typography,
            content = content,
        )
    }
}

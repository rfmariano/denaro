package it.rfmariano.denaro.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DenaroThemeTest {
    @Test
    fun amoledBlackDoesNotModifyLightTheme() {
        val scheme = resolveDenaroColorScheme(
            useDarkTheme = false,
            amoledBlack = true,
        )

        assertEquals(LightColorScheme, scheme)
    }

    @Test
    fun darkThemeWithoutAmoledReturnsStandardDarkScheme() {
        val scheme = resolveDenaroColorScheme(
            useDarkTheme = true,
            amoledBlack = false,
        )

        assertEquals(DarkColorScheme, scheme)
    }

    @Test
    fun amoledDarkThemeUsesPureBlackBaseSurfacesAndSteppedContainers() {
        val scheme = resolveDenaroColorScheme(
            useDarkTheme = true,
            amoledBlack = true,
        )

        assertEquals(AmoledDarkColorScheme, scheme)
        assertEquals(Color.Black, scheme.background)
        assertEquals(Color.Black, scheme.surface)
        assertEquals(Color.Black, scheme.surfaceDim)
        assertEquals(Color.Black, scheme.surfaceContainerLowest)

        assertEquals(DarkColorScheme.primary, scheme.primary)
        assertEquals(DarkColorScheme.primaryContainer, scheme.primaryContainer)
        assertEquals(DarkColorScheme.onSurface, scheme.onSurface)
        assertEquals(DarkColorScheme.error, scheme.error)

        assertTrue(scheme.surface.luminance() < scheme.surfaceContainerLow.luminance())
        assertTrue(scheme.surfaceContainerLow.luminance() < scheme.surfaceContainer.luminance())
        assertTrue(scheme.surfaceContainer.luminance() < scheme.surfaceContainerHigh.luminance())
        assertTrue(
            scheme.surfaceContainerHigh.luminance() < scheme.surfaceContainerHighest.luminance(),
        )
        assertTrue(scheme.surfaceContainerHighest.luminance() < scheme.surfaceBright.luminance())
    }

    @Test
    fun amoledBlackPreservesDynamicDarkAccentColors() {
        val dynamicDark = darkColorScheme(
            primary = Color(0xFFD0BCFF),
            primaryContainer = Color(0xFF4F378B),
            secondary = Color(0xFFCCC2DC),
            background = Color(0xFF141218),
            surface = Color(0xFF141218),
            onSurface = Color(0xFFE6E0E9),
        )
        val scheme = resolveDenaroColorScheme(
            useDarkTheme = true,
            amoledBlack = true,
            dynamicColorScheme = dynamicDark,
        )

        assertEquals(Color.Black, scheme.background)
        assertEquals(Color.Black, scheme.surface)
        assertEquals(Color.Black, scheme.surfaceDim)
        assertEquals(Color.Black, scheme.surfaceContainerLowest)
        assertEquals(dynamicDark.primary, scheme.primary)
        assertEquals(dynamicDark.primaryContainer, scheme.primaryContainer)
        assertEquals(dynamicDark.secondary, scheme.secondary)
        assertEquals(dynamicDark.onSurface, scheme.onSurface)
    }

    @Test
    fun amoledBlackDoesNotModifyDynamicLightScheme() {
        val dynamicLight = lightColorScheme(
            primary = Color(0xFF6750A4),
            background = Color(0xFFFEF7FF),
            surface = Color(0xFFFEF7FF),
        )
        val scheme = resolveDenaroColorScheme(
            useDarkTheme = false,
            amoledBlack = true,
            dynamicColorScheme = dynamicLight,
        )

        assertEquals(dynamicLight, scheme)
    }
}

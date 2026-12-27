package app.crate.player.ui

import android.content.Context
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.test.core.app.ApplicationProvider
import app.crate.player.settings.Appearance
import app.crate.player.settings.ColourPair
import app.crate.player.settings.Colours
import app.crate.player.settings.Strength
import app.crate.player.settings.Strengths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class SchemesTest {
    private fun check(name: String, scheme: ColorScheme) {
        fun atLeast(wanted: Float, what: String, a: Color, b: Color) =
            assertTrue("$name: $what is ${contrast(a, b)}", contrast(a, b) >= wanted - 0.01f)
        with(scheme) {
            for ((place, behind) in listOf("background" to surface, "bar" to bar, "soft button" to soft)) {
                atLeast(4.5f, "text on $place", onSurface, behind)
                atLeast(4.5f, "dim text on $place", onSurfaceVariant, behind)
                atLeast(3f, "accent on $place", if (behind == soft) accentOnSoft else primary, behind)
            }
            atLeast(4.5f, "text on the main button", onPrimary, primary)
            atLeast(4.5f, "icon on a tile", onPrimaryContainer, primaryContainer)
            atLeast(4.5f, "message", inverseOnSurface, inverseSurface)
            atLeast(4.5f, "undo", inversePrimary, inverseSurface)
        }
    }

    /** Not for colours of the user's own: two of the same lightness can still be told apart by their hue. */
    private fun checkSliders(name: String, scheme: ColorScheme) = with(scheme) {
        for (behind in listOf(surface, bar)) {
            val seen = contrast(mix(behind, empty, empty.alpha), behind)
            assertTrue("$name: empty slider is $seen", seen >= 1.25f)
        }
    }

    private fun everyVersion(check: (dark: Boolean, strength: Strength, black: Boolean, name: String) -> Unit) {
        for (strength in Strength.entries) {
            check(false, strength, false, "light $strength")
            check(true, strength, false, "dark $strength")
            check(true, strength, true, "black $strength")
        }
    }

    @Test
    fun anyCustomColoursAreReadable() {
        val steps = listOf(0x00, 0x55, 0xAA, 0xFF)
        val all = steps.flatMap { r -> steps.flatMap { g -> steps.map { b -> r shl 16 or (g shl 8) or b } } }
        everyVersion { dark, strength, black, name ->
            for (second in all) for (main in all) {
                check("$name $main $second", customScheme(ColourPair(main, second), dark, strength, black))
            }
        }
    }

    @Test
    fun monochromeIsReadableAndTrulyGrey() = everyVersion { dark, strength, black, name ->
        val scheme = monochromeScheme(dark, strength, black)
        check(name, scheme)
        checkSliders(name, scheme)
        with(scheme) {
            for (colour in listOf(primary, onPrimary, primaryContainer, surface, bar, soft, surfaceContainerHighest, onSurface, onSurfaceVariant, inverseSurface)) {
                val argb = colour.toArgb()
                assertTrue(name, argb and 0xFF == (argb shr 8 and 0xFF) && argb and 0xFF == (argb shr 16 and 0xFF))
            }
        }
    }

    @Test
    fun wallpaperColoursAreReadable() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        everyVersion { dark, strength, black, name ->
            val strengths = Strengths(colourDark = strength, colourLight = strength)
            val scheme = schemeFor(Appearance(Colours.MaterialYou, pureBlack = black, strengths = strengths), dark, context)
            check(name, scheme)
            checkSliders(name, scheme)
        }
    }

    @Test
    fun matchesTheBrief() {
        assertEquals(Color(0xFF090909), monochromeScheme(dark = true, Strength.High, black = false).surface)
        assertEquals(Color(0xFF454545), monochromeScheme(dark = false, Strength.Medium, black = false).primary)
        assertEquals(Color.Black, monochromeScheme(dark = true, Strength.Low, black = true).surface)
        val custom = customScheme(ColourPair(0xFF8A65, 0x2A9D8F), dark = true, Strength.Medium, black = false)
        assertEquals(Color(0xFFFF8A65).toArgb(), custom.primary.toArgb())
    }
}

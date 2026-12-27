package app.crate.player.ui

import android.content.Context
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import app.crate.player.settings.Appearance
import app.crate.player.settings.ColourPair
import app.crate.player.settings.Colours
import app.crate.player.settings.Strength

/** The tab bar, the mini player and everything that slides up from the bottom. */
val ColorScheme.bar: Color get() = surfaceContainer

/** Buttons that aren't the main one, and the row of the song that is playing. */
val ColorScheme.soft: Color get() = surfaceContainerHigh

/**
 * The empty part of a slider, and a switch that is off. See-through, because [soft] would vanish on the
 * bars, on cards and on the cover behind now playing.
 */
val ColorScheme.empty: Color get() = primary.copy(alpha = 0.3f)

/**
 * Buttons that are on, on top of a blurred cover, which shines through a little. The plain container colour
 * vanishes on covers that are about as light, so it goes towards the icon's colour while the icon stays clear.
 */
val ColorScheme.overCover: Color
    get() {
        val clearer = mix(primaryContainer, onPrimaryContainer, 0.18f)
        return (if (contrast(clearer, onPrimaryContainer) >= READABLE) clearer else primaryContainer).copy(alpha = 0.8f)
    }

/** The main colour for text on [soft], or the normal text colour where that would be hard to read. */
val ColorScheme.accentOnSoft: Color get() = if (contrast(primary, soft) >= READABLE) primary else onSurface

fun schemeFor(appearance: Appearance, dark: Boolean, context: Context): ColorScheme {
    val strength = appearance.strengths.of(appearance.colours, dark)
    val black = dark && appearance.pureBlack
    return when (appearance.colours) {
        Colours.MaterialYou -> wallpaperScheme(context, dark, strength, black)
        Colours.Custom -> customScheme(appearance.custom, dark, strength, black)
        Colours.Monochrome -> monochromeScheme(dark, strength, black)
    }
}

/** How much of the container colour goes into the bars and the soft buttons. */
private class Spread(val bar: Float, val soft: Float)

private fun spread(strength: Strength) = when (strength) {
    Strength.VeryLow -> Spread(0.1f, 0.3f)
    Strength.Low -> Spread(0.22f, 0.42f)
    Strength.FairlyLow -> Spread(0.32f, 0.52f)
    Strength.Medium -> Spread(0.42f, 0.62f)
    Strength.FairlyHigh -> Spread(0.54f, 0.73f)
    Strength.High -> Spread(0.66f, 0.84f)
    Strength.VeryHigh -> Spread(0.78f, 0.95f)
}

/** Android's own wallpaper colours. Medium leaves the background as Android hands it out. */
private fun wallpaperScheme(context: Context, dark: Boolean, strength: Strength, black: Boolean): ColorScheme {
    val given = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    val surface = when {
        black -> Color.Black
        strength < Strength.Medium -> mix(
            given.surface,
            greyLike(given.surface),
            when (strength) {
                Strength.VeryLow -> 1f
                Strength.Low -> 0.7f
                else -> 0.35f
            },
        )
        strength > Strength.Medium -> {
            val much = when (strength) {
                Strength.FairlyHigh -> 0.5f
                Strength.High -> 1f
                else -> 1.5f
            }
            mix(given.surface, given.primaryContainer, much * if (dark) 0.16f else 0.3f)
        }
        else -> given.surface
    }
    val spread = spread(strength)
    // With some wallpapers the text would be hard to read on this.
    val container = readable(given.primaryContainer, given.onSurfaceVariant, surface, READABLE)
    return given.copy(
        surface = surface,
        background = surface,
        surfaceContainer = mix(surface, container, spread.bar),
        surfaceContainerHigh = mix(surface, container, spread.soft),
    )
}

/** Two colours of the user's own. Whatever they are, everything stays readable. */
fun customScheme(pair: ColourPair, dark: Boolean, strength: Strength, black: Boolean): ColorScheme {
    val main = Color(0xFF000000 or pair.main.toLong())
    val second = Color(0xFF000000 or pair.second.toLong())
    val tint = when (strength) {
        Strength.VeryLow -> 0f
        Strength.Low -> 0.025f
        Strength.FairlyLow -> if (dark) 0.047f else 0.037f
        Strength.Medium -> if (dark) 0.07f else 0.05f
        Strength.FairlyHigh -> if (dark) 0.11f else 0.09f
        Strength.High -> if (dark) 0.15f else 0.13f
        Strength.VeryHigh -> if (dark) 0.21f else 0.2f
    }
    val base = if (dark) Color(0xFF0C0D10) else Color(0xFFFBFBFD)
    val surface = if (black) Color.Black else mix(base, second, tint)
    val text = mix(if (dark) Color(0xFFEDEEF2) else Color(0xFF17181C), second, 0.05f)
    val dim = mix(if (dark) Color(0xFFB4B7BE) else Color(0xFF4E5057), second, 0.08f)
    val away = if (dark) Color.White else Color.Black

    val primary = readable(main, surface, away, if (dark) 6f else 5.2f)
    val onContainer = if (dark) mix(second, Color.White, 0.82f) else mix(second, Color.Black, 0.76f)
    // Very light or very dark colours are taken back towards the background until text can be read on them.
    val container = readable(
        if (dark) mix(second, base, 0.5f) else mix(second, Color.White, 0.66f),
        against = dim,
        towards = if (dark) Color.Black else Color.White,
        wanted = READABLE,
    )
    val inverse = if (dark) mix(Color(0xFFE3E5EA), second, 0.06f) else mix(Color(0xFF2B2D33), second, 0.1f)
    return scheme(
        dark = dark,
        spread = spread(strength),
        primary = primary,
        onPrimary = if (dark) mix(primary, Color.Black, 0.82f) else Color.White,
        container = container,
        onContainer = onContainer,
        surface = surface,
        highest = mix(surface, container, 0.9f),
        text = text,
        dim = dim,
        inverse = inverse,
        onInverse = if (dark) Color(0xFF17181C) else Color(0xFFF4F5F8),
        inversePrimary = readable(main, inverse, if (dark) Color.Black else Color.White, 5.2f),
    )
}

/** Greys from the brief, all of them without a tint. */
fun monochromeScheme(dark: Boolean, strength: Strength, black: Boolean): ColorScheme {
    val greys = greysFor(strength, dark)
    return scheme(
        dark = dark,
        // The strength is already in the greys.
        spread = spread(Strength.Medium),
        primary = grey(greys.primary),
        onPrimary = grey(greys.onPrimary),
        container = grey(greys.container),
        onContainer = grey(greys.onContainer),
        surface = if (black) Color.Black else grey(greys.surface),
        highest = grey(greys.highest),
        text = grey(greys.text),
        dim = grey(greys.dim),
        inverse = if (dark) grey(0xE4) else grey(0x2A),
        onInverse = if (dark) grey(0x14) else grey(0xF5),
        inversePrimary = if (dark) grey(0x14) else grey(0xF5),
    )
}

private fun between(a: Strength, b: Strength, dark: Boolean): Greys {
    val one = greysFor(a, dark)
    val other = greysFor(b, dark)
    fun half(of: (Greys) -> Int) = (of(one) + of(other)) / 2
    return Greys(
        half(Greys::primary), half(Greys::onPrimary), half(Greys::container), half(Greys::onContainer),
        half(Greys::surface), half(Greys::highest), half(Greys::text), half(Greys::dim),
    )
}

private fun greysFor(strength: Strength, dark: Boolean): Greys = when (strength) {
    // Even softer than what the brief has, and still readable.
    Strength.VeryLow -> if (dark) {
        Greys(0xC2, 0x24, 0x56, 0xEA, 0x2E, 0x52, 0xD2, 0xB8)
    } else {
        Greys(0x6A, 0xFF, 0xC2, 0x2E, 0xE1, 0xBE, 0x36, 0x50)
    }
    Strength.FairlyLow -> between(Strength.Low, Strength.Medium, dark)
    Strength.FairlyHigh -> between(Strength.Medium, Strength.High, dark)
    // As far as black and white go.
    Strength.VeryHigh -> if (dark) {
        Greys(0xFF, 0x00, 0x3A, 0xFF, 0x00, 0x30, 0xFF, 0xB4)
    } else {
        Greys(0x00, 0xFF, 0xC4, 0x00, 0xFF, 0xC0, 0x00, 0x42)
    }
    Strength.Low -> if (dark) {
        Greys(0xC9, 0x1E, 0x50, 0xE4, 0x26, 0x4A, 0xD6, 0xAB)
    } else {
        Greys(0x66, 0xFF, 0xCA, 0x2B, 0xE9, 0xC6, 0x33, 0x5A)
    }
    Strength.Medium -> if (dark) {
        Greys(0xF2, 0x12, 0x42, 0xFF, 0x14, 0x35, 0xE4, 0xA0)
    } else {
        Greys(0x45, 0xFF, 0xD6, 0x2A, 0xF5, 0xCD, 0x26, 0x5C)
    }
    Strength.High -> if (dark) {
        Greys(0xFF, 0x0A, 0x33, 0xFF, 0x09, 0x2A, 0xF4, 0xA6)
    } else {
        Greys(0x00, 0xFF, 0xD2, 0x00, 0xFF, 0xCF, 0x0A, 0x57)
    }
}

private class Greys(
    val primary: Int,
    val onPrimary: Int,
    val container: Int,
    val onContainer: Int,
    val surface: Int,
    val highest: Int,
    val text: Int,
    val dim: Int,
)

/** Fills in every colour, so that nothing falls back to Material's own purple. */
private fun scheme(
    dark: Boolean,
    spread: Spread,
    primary: Color,
    onPrimary: Color,
    container: Color,
    onContainer: Color,
    surface: Color,
    highest: Color,
    text: Color,
    dim: Color,
    inverse: Color,
    onInverse: Color,
    inversePrimary: Color,
): ColorScheme {
    val bar = mix(surface, container, spread.bar)
    val soft = mix(surface, container, spread.soft)
    return (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = container,
        onPrimaryContainer = onContainer,
        inversePrimary = inversePrimary,
        secondary = primary,
        onSecondary = onPrimary,
        secondaryContainer = container,
        onSecondaryContainer = onContainer,
        tertiary = primary,
        onTertiary = onPrimary,
        tertiaryContainer = container,
        onTertiaryContainer = onContainer,
        background = surface,
        onBackground = text,
        surface = surface,
        onSurface = text,
        surfaceVariant = soft,
        onSurfaceVariant = dim,
        surfaceTint = primary,
        inverseSurface = inverse,
        inverseOnSurface = onInverse,
        outline = dim,
        outlineVariant = highest,
        surfaceBright = highest,
        surfaceDim = surface,
        surfaceContainerLowest = surface,
        surfaceContainerLow = mix(surface, bar, 0.5f),
        surfaceContainer = bar,
        surfaceContainerHigh = soft,
        surfaceContainerHighest = highest,
    )
}

/** What normal text needs to be comfortable to read. */
const val READABLE = 4.5f

fun contrast(a: Color, b: Color): Float {
    val one = a.luminance() + 0.05f
    val other = b.luminance() + 0.05f
    return maxOf(one, other) / minOf(one, other)
}

/** Moves [colour] in small steps [towards] another until it stands out enough [against] a third. */
fun readable(colour: Color, against: Color, towards: Color, wanted: Float): Color {
    for (step in 0..50) {
        val moved = mix(colour, towards, step / 50f)
        if (contrast(moved, against) >= wanted) return moved
    }
    return towards
}

/** How opaque [surface] has to lie over a cover for dim text to stay readable on any picture. */
fun ColorScheme.fadeOverCover(): Float {
    val worst = if (surface.luminance() < 0.5f) Color.White else Color.Black
    for (percent in 78..96 step 2) {
        if (contrast(mix(worst, surface, percent / 100f), onSurfaceVariant) >= READABLE) return percent / 100f
    }
    return 0.96f
}

fun mix(a: Color, b: Color, amount: Float) = Color(
    red = a.red + (b.red - a.red) * amount,
    green = a.green + (b.green - a.green) * amount,
    blue = a.blue + (b.blue - a.blue) * amount,
)

private fun grey(value: Int) = Color(value, value, value)

private fun greyLike(colour: Color): Color {
    val level = colour.red * 0.299f + colour.green * 0.587f + colour.blue * 0.114f
    return Color(level, level, level)
}

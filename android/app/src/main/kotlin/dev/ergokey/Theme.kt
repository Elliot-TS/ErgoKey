package dev.ergokey

import android.content.Context
import android.content.res.Configuration

/**
 * Colours for the keyboard, the fit screen and the settings. Pure data, so a theme can later come from
 * a file; `system` picks Slate or Light from Android's night mode.
 */
class Theme(
    val id: String,
    val name: String,
    val dark: Boolean,
    val background: Int,
    val key: Int,
    val keyRim: Int,
    val keyLit: Int,
    val keyText: Int,
    val hintLetter: Int,
    val hintSymbol: Int,
    val chip: Int,
    val chipText: Int,
    val accent: Int,
    val trail: Int,
    val bubble: Int,
    val bubbleText: Int,
    val panel: Int,
    val text: Int,
    val textDim: Int,
    /** Text on a pressed key. */
    val keyLitText: Int = keyText,
)

object Themes {
    const val SYSTEM = "system"

    private fun c(v: Long) = v.toInt()

    val midnight = Theme(
        "midnight", "Midnight", true,
        background = c(0xFF1B1E23), key = c(0xFF3A3F47), keyRim = c(0xFF505762), keyLit = c(0xFF7FB2FF), keyText = c(0xFFFFFFFF),
        hintLetter = c(0xFFE3E9F2), hintSymbol = c(0xFFA0A7B1), chip = c(0xFF2A3038), chipText = c(0xFFE8EAED),
        accent = c(0xFF7FB2FF), trail = c(0xCC9AB6D1), bubble = c(0xFFEAF1F8), bubbleText = c(0xFF14181E),
        panel = c(0xFF262A31), text = c(0xFFE8EAED), textDim = c(0xFFA0A7B1),
        keyLitText = c(0xFF14181E),
    )
    val light = Theme(
        "light", "Light", false,
        background = c(0xFFE9ECF1), key = c(0xFFFFFFFF), keyRim = c(0xFFC2C9D4), keyLit = c(0xFF2F6FEB), keyText = c(0xFF1B1F24),
        hintLetter = c(0xFF2A3340), hintSymbol = c(0xFF5A6270), chip = c(0xFFD8DDE6), chipText = c(0xFF1B1F24),
        accent = c(0xFF2F6FEB), trail = c(0xCC2F6FEB), bubble = c(0xFF1B1F24), bubbleText = c(0xFFF5F7FA),
        panel = c(0xFFFFFFFF), text = c(0xFF1B1F24), textDim = c(0xFF5A6270),
        keyLitText = c(0xFFFFFFFF),
    )
    val black = Theme(
        "black", "Black", true,
        background = c(0xFF000000), key = c(0xFF1A1A1A), keyRim = c(0xFF333333), keyLit = c(0xFF5C9DFF), keyText = c(0xFFFFFFFF),
        hintLetter = c(0xFFE0E0E0), hintSymbol = c(0xFF9A9A9A), chip = c(0xFF161616), chipText = c(0xFFEEEEEE),
        accent = c(0xFF5C9DFF), trail = c(0xCC7FA6E0), bubble = c(0xFFEEEEEE), bubbleText = c(0xFF111111),
        panel = c(0xFF0E0E0E), text = c(0xFFEEEEEE), textDim = c(0xFF9A9A9A),
        keyLitText = c(0xFF0A0A0A),
    )
    val sand = Theme(
        "sand", "Sand", false,
        background = c(0xFFEFE7DA), key = c(0xFFFBF6EC), keyRim = c(0xFFCDBFA8), keyLit = c(0xFFC9731C), keyText = c(0xFF2B2118),
        hintLetter = c(0xFF3B2E22), hintSymbol = c(0xFF6F6150), chip = c(0xFFDDD1BD), chipText = c(0xFF2B2118),
        accent = c(0xFFC9731C), trail = c(0xCCC9731C), bubble = c(0xFF2B2118), bubbleText = c(0xFFF6EFE2),
        panel = c(0xFFFBF6EC), text = c(0xFF2B2118), textDim = c(0xFF6F6150),
        keyLitText = c(0xFF1E150C),
    )
    val forest = Theme(
        "forest", "Forest", true,
        background = c(0xFF14201A), key = c(0xFF27382F), keyRim = c(0xFF3C5648), keyLit = c(0xFF6FD39A), keyText = c(0xFFF2FAF5),
        hintLetter = c(0xFFDDEBE2), hintSymbol = c(0xFF9DB5A8), chip = c(0xFF1F2E26), chipText = c(0xFFE6F2EA),
        accent = c(0xFF6FD39A), trail = c(0xCC8FD1A8), bubble = c(0xFFE6F2EA), bubbleText = c(0xFF10201A),
        panel = c(0xFF1B2B23), text = c(0xFFE6F2EA), textDim = c(0xFF9DB5A8),
        keyLitText = c(0xFF0E1A14),
    )

    /** The logo's own colours: slate blue-grey, a green swipe, an orange start and white end. */
    val slate = Theme(
        "slate", "Slate", true,
        background = c(0xFF262D3A), key = c(0xFF47536B), keyRim = c(0xFF5F6D88), keyLit = c(0xFFE68E5C), keyText = c(0xFFFFFFFF),
        hintLetter = c(0xFFE8ECF4), hintSymbol = c(0xFFA3AEC2), chip = c(0xFF313A4A), chipText = c(0xFFE8ECF4),
        accent = c(0xFF5DBB9B), trail = c(0xCC5DBB9B), bubble = c(0xFFFFFFFF), bubbleText = c(0xFF1E2530),
        panel = c(0xFF2F384A), text = c(0xFFE8ECF4), textDim = c(0xFFA3AEC2),
        keyLitText = c(0xFF1E2530),
    )

    /** The themes a person can pick, after "follow the system". */
    val all = listOf(slate, midnight, light, black, sand, forest)

    /** Any unknown id (including a damaged setting) gives Slate, the default. */
    fun byId(id: String?): Theme = all.firstOrNull { it.id == id } ?: slate

    fun resolve(context: Context, id: String?): Theme {
        if (id != SYSTEM) return byId(id)
        val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        return if (night) slate else light
    }
}

/**
 * Colours of the fan menus, derived from a theme. On a dark theme the segments are a calm raised grey with light text
 * (a white segment would glare in low light); on a light theme they are near-white, tinted by the theme, over a darker
 * backdrop and with a soft shadow. The selected segment is the accent. With no border, the fill and the shadow have to
 * stand apart from the keys behind.
 */
class FanColours(theme: Theme) {
    val fill: Int = if (theme.dark) mix(theme.background, theme.text, 0.15f) else mix(theme.background, 0xFFFFFFFF.toInt(), 0.88f)
    val text: Int = theme.text
    /** The backdrop that dims the keys while a fan is open: stronger on light themes, so near-white segments lift off. */
    val scrim: Int = if (theme.dark) 0xA0000000.toInt() else 0x59000000
    val hot: Int = theme.accent
    val hotText: Int = if (contrast(0xFF10141A.toInt(), hot) >= contrast(0xFFFFFFFF.toInt(), hot)) 0xFF10141A.toInt() else 0xFFFFFFFF.toInt()

    companion object {
        fun mix(a: Int, b: Int, t: Float): Int {
            fun ch(shift: Int) = ((((a shr shift) and 0xFF) * (1 - t)) + (((b shr shift) and 0xFF) * t)).toInt()
            return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
        }

        fun luminance(c: Int): Double {
            fun f(v: Int): Double { val x = v / 255.0; return if (x <= 0.03928) x / 12.92 else Math.pow((x + 0.055) / 1.055, 2.4) }
            return 0.2126 * f((c shr 16) and 0xFF) + 0.7152 * f((c shr 8) and 0xFF) + 0.0722 * f(c and 0xFF)
        }

        fun contrast(a: Int, b: Int): Double {
            val x = luminance(a); val y = luminance(b)
            return (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05)
        }
    }
}

package dev.ergokey

import android.content.Context
import android.content.res.Configuration

/**
 * Colours for the keyboard, the fit screen and the settings. Pure data, so a theme can later come from
 * a file; `system` picks Midnight or Light from Android's night mode.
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
)

object Themes {
    const val SYSTEM = "system"

    private fun c(v: Long) = v.toInt()

    val midnight = Theme(
        "midnight", "Midnight", true,
        background = c(0xFF1B1E23), key = c(0xFF3A3F47), keyRim = c(0xFF505762), keyLit = c(0xFF6C7A89), keyText = c(0xFFFFFFFF),
        hintLetter = c(0xFFE3E9F2), hintSymbol = c(0xFF8FB0DC), chip = c(0xFF2A3038), chipText = c(0xFFE8EAED),
        accent = c(0xFF7FB2FF), trail = c(0xCC9AB6D1), bubble = c(0xFFEAF1F8), bubbleText = c(0xFF14181E),
        panel = c(0xFF262A31), text = c(0xFFE8EAED), textDim = c(0xFFA0A7B1),
    )
    val light = Theme(
        "light", "Light", false,
        background = c(0xFFE9ECF1), key = c(0xFFFFFFFF), keyRim = c(0xFFC2C9D4), keyLit = c(0xFFAFC6F5), keyText = c(0xFF1B1F24),
        hintLetter = c(0xFF2A3340), hintSymbol = c(0xFF3D63B0), chip = c(0xFFD8DDE6), chipText = c(0xFF1B1F24),
        accent = c(0xFF2F6FEB), trail = c(0xCC2F6FEB), bubble = c(0xFF1B1F24), bubbleText = c(0xFFF5F7FA),
        panel = c(0xFFFFFFFF), text = c(0xFF1B1F24), textDim = c(0xFF5A6270),
    )
    val black = Theme(
        "black", "Black", true,
        background = c(0xFF000000), key = c(0xFF1A1A1A), keyRim = c(0xFF333333), keyLit = c(0xFF4A5A6A), keyText = c(0xFFFFFFFF),
        hintLetter = c(0xFFE0E0E0), hintSymbol = c(0xFF7FA6E0), chip = c(0xFF161616), chipText = c(0xFFEEEEEE),
        accent = c(0xFF5C9DFF), trail = c(0xCC7FA6E0), bubble = c(0xFFEEEEEE), bubbleText = c(0xFF111111),
        panel = c(0xFF0E0E0E), text = c(0xFFEEEEEE), textDim = c(0xFF9A9A9A),
    )
    val sand = Theme(
        "sand", "Sand", false,
        background = c(0xFFEFE7DA), key = c(0xFFFBF6EC), keyRim = c(0xFFCDBFA8), keyLit = c(0xFFE3B97A), keyText = c(0xFF2B2118),
        hintLetter = c(0xFF3B2E22), hintSymbol = c(0xFF9A5B1A), chip = c(0xFFDDD1BD), chipText = c(0xFF2B2118),
        accent = c(0xFFC9731C), trail = c(0xCCC9731C), bubble = c(0xFF2B2118), bubbleText = c(0xFFF6EFE2),
        panel = c(0xFFFBF6EC), text = c(0xFF2B2118), textDim = c(0xFF6F6150),
    )
    val forest = Theme(
        "forest", "Forest", true,
        background = c(0xFF14201A), key = c(0xFF27382F), keyRim = c(0xFF3C5648), keyLit = c(0xFF4F8068), keyText = c(0xFFF2FAF5),
        hintLetter = c(0xFFDDEBE2), hintSymbol = c(0xFF8FD1A8), chip = c(0xFF1F2E26), chipText = c(0xFFE6F2EA),
        accent = c(0xFF6FD39A), trail = c(0xCC8FD1A8), bubble = c(0xFFE6F2EA), bubbleText = c(0xFF10201A),
        panel = c(0xFF1B2B23), text = c(0xFFE6F2EA), textDim = c(0xFF9DB5A8),
    )

    /** The themes a person can pick, after "follow the system". */
    val all = listOf(midnight, light, black, sand, forest)

    /** Any unknown id (including a damaged setting) gives Midnight. */
    fun byId(id: String?): Theme = all.firstOrNull { it.id == id } ?: midnight

    fun resolve(context: Context, id: String?): Theme {
        if (id != SYSTEM) return byId(id)
        val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        return if (night) midnight else light
    }
}

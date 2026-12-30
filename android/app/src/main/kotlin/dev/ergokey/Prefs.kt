package dev.ergokey

import android.content.Context

/**
 * Settings the keyboard and the app share. Until the settings screen (M2) this is only the
 * real width of the screen: Android's reported pixel density is often wrong, so the user
 * calibrates it against a ruler, as in the layout designer.
 */
object Prefs {
    private const val FILE = "ergokey"
    private const val SCREEN_WIDTH_MM = "screen_width_mm"
    const val MIN_WIDTH_MM = 59f
    const val MAX_WIDTH_MM = 200f

    /** What Android claims, used until the user calibrates. */
    fun reportedScreenWidthMm(context: Context): Float {
        val m = context.resources.displayMetrics
        return shortSidePx(context) / (m.xdpi / 25.4f)
    }

    /** The screen's short side in pixels: the width in portrait, whatever the rotation. */
    fun shortSidePx(context: Context): Int {
        val m = context.resources.displayMetrics
        return minOf(m.widthPixels, m.heightPixels)
    }

    fun screenWidthMm(context: Context): Float {
        val saved = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getFloat(SCREEN_WIDTH_MM, 0f)
        return if (saved in MIN_WIDTH_MM..MAX_WIDTH_MM) saved else reportedScreenWidthMm(context)
    }

    fun setScreenWidthMm(context: Context, mm: Float) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putFloat(SCREEN_WIDTH_MM, mm).apply()
    }

    private const val LAYOUT = "layout_file"
    /** The layouts the keyboard can switch between. Only these names are ever opened. */
    val LAYOUTS = listOf("QWERTY.json", "12-key.json")

    fun layoutFile(context: Context): String {
        val saved = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(LAYOUT, null)
        return if (saved in LAYOUTS) saved!! else LAYOUTS[0]
    }

    fun setLayoutFile(context: Context, name: String) {
        if (name in LAYOUTS) context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(LAYOUT, name).apply()
    }
}

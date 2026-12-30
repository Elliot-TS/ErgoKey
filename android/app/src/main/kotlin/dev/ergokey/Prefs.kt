package dev.ergokey

import android.content.Context

/**
 * Settings the keyboard and the app share: the layout, hand, feedback, swipe timing and the real
 * width of the screen (Android's reported pixel density is often wrong, so the user calibrates
 * it against a ruler, as in the layout designer). Nothing here is typed text.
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
    /** The chosen layout; only names [LayoutStore] hands out are ever accepted. */
    fun layoutFile(context: Context): String {
        val saved = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(LAYOUT, null)
        return if (saved != null && LayoutStore.isKnown(context, saved)) saved else LayoutStore.BUNDLED[0]
    }

    fun setLayoutFile(context: Context, name: String) {
        if (LayoutStore.isKnown(context, name)) context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(LAYOUT, name).apply()
    }

    private fun prefs(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    const val MIN_STROKE_MS = 100
    const val MAX_STROKE_MS = 600
    const val DEFAULT_STROKE_MS = 200

    /** A theme id from [Themes], or [Themes.SYSTEM]; a missing or unknown saved value means follow the system. */
    fun themeId(context: Context): String {
        val v = prefs(context).getString("theme", Themes.SYSTEM)
        return if (v == Themes.SYSTEM || Themes.all.any { it.id == v }) v!! else Themes.SYSTEM
    }
    fun setThemeId(context: Context, id: String) {
        if (id == Themes.SYSTEM || Themes.all.any { it.id == id }) prefs(context).edit().putString("theme", id).apply()
    }
    fun theme(context: Context): Theme = Themes.resolve(context, themeId(context))

    /** Open the suggestion fan when a word swipe pauses at its end. */
    fun fanSuggestions(context: Context) = prefs(context).getBoolean("fan_suggestions", true)
    fun setFanSuggestions(context: Context, v: Boolean) = prefs(context).edit().putBoolean("fan_suggestions", v).apply()

    const val MIN_HOLD_MS = 250
    const val MAX_HOLD_MS = 800
    /** How long a pause or hold lasts before a fan opens. */
    fun holdMs(context: Context) = prefs(context).getInt("hold_ms", 380).coerceIn(MIN_HOLD_MS, MAX_HOLD_MS)
    fun setHoldMs(context: Context, v: Int) = prefs(context).edit().putInt("hold_ms", v.coerceIn(MIN_HOLD_MS, MAX_HOLD_MS)).apply()

    fun leftHanded(context: Context) = prefs(context).getBoolean("left_handed", false)
    fun setLeftHanded(context: Context, v: Boolean) = prefs(context).edit().putBoolean("left_handed", v).apply()

    fun haptics(context: Context) = prefs(context).getBoolean("haptics", true)
    fun setHaptics(context: Context, v: Boolean) = prefs(context).edit().putBoolean("haptics", v).apply()

    fun trail(context: Context) = prefs(context).getBoolean("trail", true)
    fun setTrail(context: Context, v: Boolean) = prefs(context).edit().putBoolean("trail", v).apply()

    fun hints(context: Context) = prefs(context).getBoolean("hints", true)
    fun setHints(context: Context, v: Boolean) = prefs(context).edit().putBoolean("hints", v).apply()

    fun preview(context: Context) = prefs(context).getBoolean("preview", true)
    fun setPreview(context: Context, v: Boolean) = prefs(context).edit().putBoolean("preview", v).apply()

    /** A straight move slower than this is a word swipe, not a flick. */
    fun strokeMs(context: Context) = prefs(context).getInt("stroke_ms", DEFAULT_STROKE_MS).coerceIn(MIN_STROKE_MS, MAX_STROKE_MS)
    fun setStrokeMs(context: Context, v: Int) =
        prefs(context).edit().putInt("stroke_ms", v.coerceIn(MIN_STROKE_MS, MAX_STROKE_MS)).apply()

    /** The fit of one hand (scale, turn, shift); anything missing or not a number gives no fit. */
    fun fit(context: Context, left: Boolean): uniffi.ergokey_ffi.Fit {
        val p = prefs(context)
        val k = if (left) "fit_l_" else "fit_r_"
        val v = listOf("scale", "rot", "ox", "oy").map { p.getFloat(k + it, Float.NaN) }
        if (v.any { !it.isFinite() }) return uniffi.ergokey_ffi.fitIdentity()
        return uniffi.ergokey_ffi.Fit(v[0].toDouble(), v[1].toDouble(), v[2].toDouble(), v[3].toDouble())
    }

    fun setFit(context: Context, left: Boolean, f: uniffi.ergokey_ffi.Fit) {
        val k = if (left) "fit_l_" else "fit_r_"
        val vals = listOf(f.scale, f.rotationDeg, f.offsetX, f.offsetY)
        if (vals.any { !it.isFinite() }) return
        prefs(context).edit()
            .putFloat(k + "scale", vals[0].toFloat()).putFloat(k + "rot", vals[1].toFloat())
            .putFloat(k + "ox", vals[2].toFloat()).putFloat(k + "oy", vals[3].toFloat()).apply()
    }

    fun resetFit(context: Context, left: Boolean) {
        val k = if (left) "fit_l_" else "fit_r_"
        prefs(context).edit().remove(k + "scale").remove(k + "rot").remove(k + "ox").remove(k + "oy").apply()
    }
}

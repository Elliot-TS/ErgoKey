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

    /** The chosen mapping of a layout file ("" is the file's own default); only ids the file offers are used by [LayoutStore.newEngine]. */
    fun mapping(context: Context, layoutFile: String): String =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString("mapping.$layoutFile", "").orEmpty().take(32)

    fun setMapping(context: Context, layoutFile: String, id: String) {
        val e = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
        if (id.isEmpty()) e.remove("mapping.$layoutFile") // a new file in a slot never inherits an old choice
        else if (LayoutStore.isKnown(context, layoutFile)) e.putString("mapping.$layoutFile", id.take(32))
        e.apply()
    }

    private fun prefs(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    const val MIN_STROKE_MS = 100
    const val MAX_STROKE_MS = 600
    const val DEFAULT_STROKE_MS = 200

    /** A theme id from [Themes], or [Themes.SYSTEM]; a missing or unknown saved value means Slate. */
    fun themeId(context: Context): String {
        val v = prefs(context).getString("theme", "slate")
        return if (v == Themes.SYSTEM || Themes.all.any { it.id == v }) v!! else "slate"
    }
    fun setThemeId(context: Context, id: String) {
        if (id == Themes.SYSTEM || Themes.all.any { it.id == id }) prefs(context).edit().putString("theme", id).apply()
    }
    fun theme(context: Context): Theme = Themes.resolve(context, themeId(context))

    const val MIN_HOLD_MS = 300
    const val MAX_HOLD_MS = 800
    /** How long a space key is held before the menu fan opens. */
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

    // Typing behaviour. Each is a plain on/off or a small whole number; nothing here is typed text.
    fun autoCapitalise(context: Context) = prefs(context).getBoolean("auto_caps", true)
    fun setAutoCapitalise(context: Context, v: Boolean) = prefs(context).edit().putBoolean("auto_caps", v).apply()

    /** Whether a dead-key mark (` ´ ^ ~ ¨ and so on) may decorate the letter before it. Off: a mark always types as itself. */
    fun decorations(context: Context) = prefs(context).getBoolean("decorations", true)
    fun setDecorations(context: Context, v: Boolean) = prefs(context).edit().putBoolean("decorations", v).apply()

    /** Whether a mark typed after a letter and a space replaces that space (letter, space, mark gives the letter and the mark side by side). */
    fun markEatsSpace(context: Context) = prefs(context).getBoolean("mark_eats_space", true)
    fun setMarkEatsSpace(context: Context, v: Boolean) = prefs(context).edit().putBoolean("mark_eats_space", v).apply()

    /** Two spaces after a letter or digit give a full stop and a space. */
    fun doubleSpacePeriod(context: Context) = prefs(context).getBoolean("double_space_period", true)
    fun setDoubleSpacePeriod(context: Context, v: Boolean) = prefs(context).edit().putBoolean("double_space_period", v).apply()

    /** The input method the voice action switches to: its id, or empty for the first one that says it is voice. */
    fun voiceIme(context: Context) = prefs(context).getString("voice_ime", "") ?: ""
    fun setVoiceIme(context: Context, id: String) = prefs(context).edit().putString("voice_ime", id).apply()

    /** Learn a word for the personal dictionary when a swipe is replaced by a typed word. */
    fun learnWords(context: Context) = prefs(context).getBoolean("learn_words", true)
    fun setLearnWords(context: Context, v: Boolean) = prefs(context).edit().putBoolean("learn_words", v).apply()

    /** The two-spaces-after-a-sentence convention. */
    fun twoSpaces(context: Context) = prefs(context).getBoolean("two_spaces", false)
    fun setTwoSpaces(context: Context, v: Boolean) = prefs(context).edit().putBoolean("two_spaces", v).apply()

    fun swipeTyping(context: Context) = prefs(context).getBoolean("swipe_typing", true)
    fun setSwipeTyping(context: Context, v: Boolean) = prefs(context).edit().putBoolean("swipe_typing", v).apply()

    /** How big the dart characters are drawn: 0 small, 1 normal, 2 large. */
    fun hintSize(context: Context) = prefs(context).getInt("hint_size", 1).coerceIn(0, 2)
    fun setHintSize(context: Context, v: Int) = prefs(context).edit().putInt("hint_size", v.coerceIn(0, 2)).apply()

    /**
     * The fit of one hand on one keyboard (scale, turn, shift); anything missing or not a number gives
     * no fit. It belongs to the keyboard file, so each keyboard keeps its own.
     */
    fun fit(context: Context, left: Boolean, layoutFile: String): uniffi.ergokey_ffi.Fit {
        val p = prefs(context)
        val k = fitKey(layoutFile, left)
        val v = listOf("scale", "rot", "ox", "oy").map { p.getFloat(k + it, Float.NaN) }
        if (v.any { !it.isFinite() }) return uniffi.ergokey_ffi.fitIdentity()
        return uniffi.ergokey_ffi.Fit(v[0].toDouble(), v[1].toDouble(), v[2].toDouble(), v[3].toDouble())
    }

    fun setFit(context: Context, left: Boolean, layoutFile: String, f: uniffi.ergokey_ffi.Fit) {
        val vals = listOf(f.scale, f.rotationDeg, f.offsetX, f.offsetY)
        if (vals.any { !it.isFinite() } || !LayoutStore.isKnown(context, layoutFile)) return
        val k = fitKey(layoutFile, left)
        prefs(context).edit()
            .putFloat(k + "scale", vals[0].toFloat()).putFloat(k + "rot", vals[1].toFloat())
            .putFloat(k + "ox", vals[2].toFloat()).putFloat(k + "oy", vals[3].toFloat()).apply()
    }

    /** Forget a keyboard's fit: one hand, or both when [left] is null (also used when a keyboard is deleted). */
    fun resetFit(context: Context, layoutFile: String, left: Boolean? = null) {
        val e = prefs(context).edit()
        for (l in if (left == null) listOf(false, true) else listOf(left)) {
            val k = fitKey(layoutFile, l)
            for (n in listOf("scale", "rot", "ox", "oy")) e.remove(k + n)
        }
        e.apply()
    }

    private fun fitKey(layoutFile: String, left: Boolean) = "fit.$layoutFile." + (if (left) "l." else "r.")
}

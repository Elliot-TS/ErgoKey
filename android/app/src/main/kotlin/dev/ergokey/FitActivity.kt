package dev.ergokey

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import uniffi.ergokey_ffi.Engine
import uniffi.ergokey_ffi.Fit
import uniffi.ergokey_ffi.fitIdentity

/**
 * Adjust fit: the real keyboard view, full screen, with touches moving it instead of typing. One
 * finger drags, two fingers pinch to resize and twist to turn, and handles on a box around the keyboard resize and turn it. The fit belongs to the current
 * hand and is saved when the screen is left; the layout file itself is never changed.
 */
class FitActivity : Activity() {
    private lateinit var keyboard: KeyboardView
    private lateinit var readout: TextView
    private lateinit var engine: Engine
    private var left = false
    private var layoutFile = LayoutStore.BUNDLED[0]

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        left = Prefs.leftHanded(this)
        val name = Prefs.layoutFile(this)
        layoutFile = name
        engine = try {
            LayoutStore.newEngine(this, name, null)
        } catch (e: Exception) {
            finish()
            return
        }
        keyboard = KeyboardView(this, engine, Prefs.screenWidthMm(this), {}, {}, object : MenuHost {
            override fun openSettings() = Unit
            override fun openFit() = Unit
            override fun chooseWord(i: Int, variant: Int) = Unit
        }).also {
            it.fitMode = true
            it.leftHanded = left
            it.theme = Prefs.theme(this)
            it.hintSize = Prefs.hintSize(this)
            it.showHints = Prefs.hints(this)
            it.fit = Prefs.fit(this, left, layoutFile)
            it.onFitChanged = { _ -> refresh() }
        }
        val theme = Prefs.theme(this)
        val ui = Ui(this, theme)
        val pad = ui.dp(14)
        readout = ui.text("", 13f, theme.text, true).apply {
            background = ui.shape(theme.panel, 14, if (theme.dark) 0x33FFFFFF else 0x22000000)
            setPadding(ui.dp(12), ui.dp(6), ui.dp(12), ui.dp(6))
        }
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(ui.button("Reset") { keyboard.fit = fitIdentity(); refresh() }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = ui.dp(8) })
            addView(ui.button("Done", true) { finish() }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        val steps = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            fun step(label: String, desc: String, scale: Double, turn: Double) = addView(
                ui.button(label) { keyboard.nudge(scale, turn) }.apply { contentDescription = desc; minWidth = 0; minimumWidth = 0 },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = ui.dp(6) },
            )
            step("\u2212", "Smaller", 1 / 1.05, 0.0)
            step("+", "Larger", 1.05, 0.0)
            step("\u21BA", "Turn left", 1.0, 3.0)
            step("\u21BB", "Turn right", 1.0, -3.0)
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad * 2, pad, 0)
            addView(ui.text(if (this@FitActivity.left) "Adjust fit (left hand)" else "Adjust fit (right hand)", 22f, theme.text, true).apply { isAccessibilityHeading = true })
            addView(ui.text("Drag to move. Pinch and twist, or drag a corner to resize and the round handle to turn.", 13f, theme.textDim), ui.lp(top = 2, bottom = 8))
            addView(readout, ui.lp(bottom = 8))
            addView(steps, ui.lp(bottom = 8))
            addView(buttons)
        }
        val root = FrameLayout(this).apply {
            setBackgroundColor(theme.background)
            addView(keyboard, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            addView(top, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP))
        }
        setContentView(root)
        refresh()
    }

    /** Keys in real millimetres, so the size can be judged against a ruler. */
    private fun refresh() {
        val f: Fit = keyboard.fit
        readout.text = "Keys %.1f mm   size %d%%   turn %.0f°".format(
            java.util.Locale.ROOT, engine.keySizeMm(f), Math.round(f.scale * 100), f.rotationDeg,
        )
    }

    override fun onPause() {
        super.onPause()
        if (::keyboard.isInitialized) Prefs.setFit(this, left, layoutFile, keyboard.fit)
    }
}

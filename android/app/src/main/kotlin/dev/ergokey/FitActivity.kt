package dev.ergokey

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import uniffi.ergokey_ffi.Engine
import uniffi.ergokey_ffi.Fit
import uniffi.ergokey_ffi.fitIdentity

/**
 * Adjust fit: the real keyboard view, full screen, with touches moving it instead of typing. One
 * finger drags, two fingers pinch to resize and twist to turn. The fit belongs to the current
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
            Engine(LayoutStore.read(this, name) ?: error("unknown layout"), null)
        } catch (e: Exception) {
            finish()
            return
        }
        keyboard = KeyboardView(this, engine, Prefs.screenWidthMm(this), {}, {}, object : MenuHost {
            override fun keyboards() = emptyList<Pair<String, String>>()
            override fun currentKeyboard() = ""
            override fun chooseKeyboard(file: String) = Unit
            override fun openSettings() = Unit
            override fun openFit() = Unit
            override fun chooseWord(i: Int) = Unit
        }).also {
            it.fitMode = true
            it.leftHanded = left
            it.theme = Prefs.theme(this)
            it.hintSize = Prefs.hintSize(this)
            it.showHints = Prefs.hints(this)
            it.fit = Prefs.fit(this, left, layoutFile)
            it.onFitChanged = { _ -> refresh() }
        }
        val pad = (12 * resources.displayMetrics.density).toInt()
        readout = TextView(this).apply { textSize = 14f; setTextColor(Prefs.theme(this@FitActivity).text) }
        val hint = TextView(this).apply {
            text = "One finger moves the keyboard. Two fingers resize and turn it."
            textSize = 12f; setTextColor(Prefs.theme(this@FitActivity).textDim)
        }
        val pivot = Button(this).apply {
            text = "Turn about: corner"
            setOnClickListener {
                keyboard.pivotCentre = !keyboard.pivotCentre
                text = if (keyboard.pivotCentre) "Turn about: centre" else "Turn about: corner"
            }
        }
        val reset = Button(this).apply {
            text = "Reset"
            setOnClickListener { keyboard.fit = fitIdentity(); refresh() }
        }
        val done = Button(this).apply { text = "Done"; setOnClickListener { finish() } }
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(pivot); addView(reset); addView(done)
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad * 3, pad, 0)
            addView(TextView(this@FitActivity).apply {
                text = if (this@FitActivity.left) "Adjust fit (left hand)" else "Adjust fit (right hand)"
                textSize = 18f; setTextColor(Prefs.theme(this@FitActivity).text)
            })
            addView(hint); addView(readout); addView(buttons)
        }
        val root = FrameLayout(this).apply {
            setBackgroundColor(Prefs.theme(this@FitActivity).background)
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

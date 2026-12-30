package dev.ergokey

import android.app.Activity
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Settings and a text box to try the keyboard in. Changes apply the next time the keyboard opens.
 * The screen width makes keys come out at their designed size: hold a ruler to the bar and
 * change the width until the bar measures 30 mm.
 */
class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setPadding(0, 0, 0, 0)
        }
        val wrap = LinearLayout.LayoutParams.WRAP_CONTENT
        val match = ViewGroup.LayoutParams.MATCH_PARENT

        root.addView(EditText(this).apply { hint = "Try ErgoKey here" }, LinearLayout.LayoutParams(match, wrap))

        fun heading(t: String) = TextView(this).apply { text = t; textSize = 16f; setPadding(pad, pad, pad, 0) }
        fun check(t: String, on: Boolean, set: (Boolean) -> Unit) = CheckBox(this).apply {
            text = t; isChecked = on; setPadding(pad, 0, pad, 0)
            setOnCheckedChangeListener { _, v -> set(v) }
        }

        root.addView(heading("Layout"), LinearLayout.LayoutParams(match, wrap))
        val layoutGroup = RadioGroup(this).apply { setPadding(pad, 0, pad, 0); isSaveEnabled = false }
        val names = mapOf("QWERTY.json" to "QWERTY (with numbers layer)", "12-key.json" to "12 keys")
        for (file in Prefs.LAYOUTS) {
            layoutGroup.addView(RadioButton(this).apply {
                text = names[file] ?: file; id = View.generateViewId(); tag = file
                isChecked = file == Prefs.layoutFile(this@MainActivity)
            })
        }
        layoutGroup.setOnCheckedChangeListener { g, id ->
            (g.findViewById<View>(id)?.tag as? String)?.let { Prefs.setLayoutFile(this, it) }
        }
        root.addView(layoutGroup, LinearLayout.LayoutParams(match, wrap))
        root.addView(check("Left-handed (mirror the keyboard)", Prefs.leftHanded(this)) { Prefs.setLeftHanded(this, it) }, LinearLayout.LayoutParams(match, wrap))
        root.addView(check("Haptic feedback (also needs Android touch feedback on)", Prefs.haptics(this)) { Prefs.setHaptics(this, it) }, LinearLayout.LayoutParams(match, wrap))
        root.addView(check("Show what a dart will type", Prefs.preview(this)) { Prefs.setPreview(this, it) }, LinearLayout.LayoutParams(match, wrap))
        root.addView(check("Show the swipe trail", Prefs.trail(this)) { Prefs.setTrail(this, it) }, LinearLayout.LayoutParams(match, wrap))

        val speed = TextView(this).apply { setPadding(pad, pad, pad, 0) }
        fun speedText(ms: Int) { speed.text = "A slow straight move counts as a word swipe after $ms ms (flick quicker than this)" }
        speedText(Prefs.strokeMs(this))
        root.addView(speed, LinearLayout.LayoutParams(match, wrap))
        val seek = SeekBar(this).apply {
            max = Prefs.MAX_STROKE_MS - Prefs.MIN_STROKE_MS
            progress = Prefs.strokeMs(this@MainActivity) - Prefs.MIN_STROKE_MS
            setPadding(pad, 0, pad, 0)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    speedText(p + Prefs.MIN_STROKE_MS)
                }
                override fun onStartTrackingTouch(s: SeekBar?) = Unit
                override fun onStopTrackingTouch(s: SeekBar?) {
                    Prefs.setStrokeMs(this@MainActivity, (s?.progress ?: return) + Prefs.MIN_STROKE_MS)
                }
            })
        }
        root.addView(seek, LinearLayout.LayoutParams(match, wrap))

        val label = TextView(this).apply {
            text = "Screen width in mm (hold a ruler to the bar below; it should be 30 mm long)"
            setPadding(pad, pad, pad, 0)
        }
        root.addView(label, LinearLayout.LayoutParams(match, wrap))

        val widthBox = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText("%.1f".format(java.util.Locale.ROOT, Prefs.screenWidthMm(this@MainActivity)))
            setSelectAllOnFocus(true)
        }
        root.addView(widthBox, LinearLayout.LayoutParams(match, wrap).apply { setMargins(pad, 0, pad, 0) })

        val bar = View(this).apply { setBackgroundColor(0xFFFFFFFF.toInt()) }
        root.addView(bar, LinearLayout.LayoutParams(0, (6 * resources.displayMetrics.density).toInt()).apply { setMargins(0, pad, 0, 0) })

        fun update(mm: Float) {
            val screenPx = Prefs.shortSidePx(this)
            bar.layoutParams = (bar.layoutParams as LinearLayout.LayoutParams).apply { width = (30f * screenPx / mm).toInt() }
            bar.requestLayout()
        }
        update(Prefs.screenWidthMm(this))

        widthBox.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) {
                val mm = s?.toString()?.replace(',', '.')?.toFloatOrNull() ?: return
                if (mm in Prefs.MIN_WIDTH_MM..Prefs.MAX_WIDTH_MM) {
                    Prefs.setScreenWidthMm(this@MainActivity, mm)
                    update(mm)
                }
            }
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
        })
        setContentView(root)
    }
}

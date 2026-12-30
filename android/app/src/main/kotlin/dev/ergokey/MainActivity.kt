package dev.ergokey

import android.app.Activity
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Placeholder until the settings screen (M2): a text box to try the keyboard in, and the real
 * screen width so keys come out at their designed size. Hold a ruler to the bar and change the
 * width until the bar measures 30 mm; the keyboard picks it up the next time it opens.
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

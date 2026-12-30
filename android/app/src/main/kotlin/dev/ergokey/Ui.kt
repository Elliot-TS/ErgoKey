package dev.ergokey

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView

/** A few themed building blocks for the settings screens, so they look alike and stay short. */
class Ui(val context: Context, val t: Theme) {
    private val density = context.resources.displayMetrics.density
    fun dp(v: Int) = (v * density).toInt()

    private val match = ViewGroup.LayoutParams.MATCH_PARENT
    private val wrap = ViewGroup.LayoutParams.WRAP_CONTENT

    fun shape(color: Int, radiusDp: Int, strokeColor: Int? = null) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
        if (strokeColor != null) setStroke(dp(1), strokeColor)
    }

    /** Layout parameters that fill the width with the usual gaps between items. */
    fun lp(top: Int = 0, bottom: Int = 0, side: Int = 0) =
        LinearLayout.LayoutParams(match, wrap).apply { setMargins(dp(side), dp(top), dp(side), dp(bottom)) }

    fun text(s: String, sp: Float, color: Int = t.text, bold: Boolean = false) = TextView(context).apply {
        text = s; textSize = sp; setTextColor(color)
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
    }

    /** A rounded panel that groups related rows. */
    fun card(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = shape(t.panel, 16, if (t.dark) null else 0x14000000)
        setPadding(dp(16), dp(14), dp(16), dp(14))
    }

    fun section(title: String) = text(title.uppercase(java.util.Locale.ROOT), 12f, t.accent, true).apply {
        letterSpacing = 0.08f
        setPadding(dp(8), 0, 0, dp(6))
    }

    /** Title and a dimmer explanation, stacked. */
    fun labels(title: String, subtitle: String?): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        addView(text(title, 16f))
        if (!subtitle.isNullOrEmpty()) addView(text(subtitle, 13f, t.textDim))
    }

    fun divider() = View(context).apply { setBackgroundColor(if (t.dark) 0x22FFFFFF else 0x14000000) }
        .also { it.layoutParams = LinearLayout.LayoutParams(match, 1).apply { setMargins(0, dp(10), 0, dp(10)) } }

    fun toggle(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit): View {
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val sw = Switch(context).apply {
            isChecked = checked
            val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
            thumbTintList = ColorStateList(states, intArrayOf(t.accent, t.textDim))
            trackTintList = ColorStateList(states, intArrayOf((t.accent and 0x00FFFFFF) or 0x66000000, (t.textDim and 0x00FFFFFF) or 0x33000000))
            setOnCheckedChangeListener { _, v -> onChange(v) }
        }
        row.addView(labels(title, subtitle), LinearLayout.LayoutParams(0, wrap, 1f).apply { marginEnd = dp(12) })
        row.addView(sw)
        row.setOnClickListener { sw.toggle() }
        row.setPadding(0, dp(4), 0, dp(4))
        return row
    }

    fun slider(title: String, describe: (Int) -> String, min: Int, max: Int, value: Int, onDone: (Int) -> Unit): View {
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(4), 0, dp(4)) }
        val label = text(describe(value), 13f, t.textDim)
        box.addView(text(title, 16f)); box.addView(label)
        box.addView(SeekBar(context).apply {
            this.max = max - min; progress = value - min
            progressTintList = ColorStateList.valueOf(t.accent); thumbTintList = ColorStateList.valueOf(t.accent)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) { label.text = describe(p + min) }
                override fun onStartTrackingTouch(s: SeekBar?) = Unit
                override fun onStopTrackingTouch(s: SeekBar?) { onDone((s?.progress ?: return) + min) }
            })
        }, lp())
        return box
    }

    /** A row of exclusive choices, drawn as one rounded strip. */
    fun segmented(title: String, options: List<String>, selected: Int, onSelect: (Int) -> Unit): View {
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(4), 0, dp(4)) }
        box.addView(text(title, 16f))
        val strip = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; background = shape(t.background, 12) }
        val cells = ArrayList<TextView>()
        fun paint(sel: Int) = cells.forEachIndexed { i, c ->
            c.background = if (i == sel) shape(t.accent, 12) else null
            c.setTextColor(if (i == sel) (if (t.dark) 0xFF10141A.toInt() else 0xFFFFFFFF.toInt()) else t.text)
        }
        options.forEachIndexed { i, name ->
            val c = text(name, 14f).apply { gravity = Gravity.CENTER; setPadding(dp(8), dp(9), dp(8), dp(9)); setOnClickListener { paint(i); onSelect(i) } }
            cells.add(c)
            strip.addView(c, LinearLayout.LayoutParams(0, wrap, 1f))
        }
        paint(selected)
        box.addView(strip, lp(top = 6))
        return box
    }

    fun button(label: String, primary: Boolean = false, onClick: () -> Unit) = Button(context).apply {
        text = label; isAllCaps = false; textSize = 15f
        setTextColor(if (primary) (if (t.dark) 0xFF10141A.toInt() else 0xFFFFFFFF.toInt()) else t.text)
        background = if (primary) shape(t.accent, 12) else shape(t.background, 12, if (t.dark) 0x33FFFFFF else 0x22000000)
        setPadding(dp(16), 0, dp(16), 0)
        minHeight = dp(44); minimumHeight = dp(44)
        stateListAnimator = null
        setOnClickListener { onClick() }
    }
}

package dev.ergokey

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.widget.Toast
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
import uniffi.ergokey_ffi.LayoutReport
import uniffi.ergokey_ffi.inspectLayout

/**
 * Settings and a text box to try the keyboard in. Changes apply the next time the keyboard opens.
 * The screen width makes keys come out at their designed size: hold a ruler to the bar and
 * change the width until the bar measures 30 mm.
 */
class MainActivity : Activity() {
    private var refreshLayouts: () -> Unit = {}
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
        fun fillLayouts() {
            layoutGroup.setOnCheckedChangeListener(null)
            layoutGroup.removeAllViews()
            val current = Prefs.layoutFile(this)
            for (file in LayoutStore.all(this)) {
                layoutGroup.addView(RadioButton(this).apply {
                    text = LayoutStore.title(this@MainActivity, file); id = View.generateViewId(); tag = file
                    isChecked = file == current
                    if (!LayoutStore.isBundled(file)) setOnLongClickListener { confirmDelete(file) { fillLayouts() }; true }
                })
            }
            layoutGroup.setOnCheckedChangeListener { g, id ->
                (g.findViewById<View>(id)?.tag as? String)?.let { Prefs.setLayoutFile(this, it) }
            }
        }
        refreshLayouts = ::fillLayouts
        fillLayouts()
        root.addView(layoutGroup, LinearLayout.LayoutParams(match, wrap))
        root.addView(heading("Theme"), LinearLayout.LayoutParams(match, wrap))
        val themes = RadioGroup(this).apply { setPadding(pad, 0, pad, 0) }
        (listOf(Themes.SYSTEM to "Follow the system") + Themes.all.map { it.id to it.name }).forEach { (id, label) ->
            themes.addView(RadioButton(this).apply {
                text = label; tag = id; this.id = View.generateViewId()
                isChecked = Prefs.themeId(this@MainActivity) == id
            })
        }
        themes.setOnCheckedChangeListener { g, i -> (g.findViewById<View>(i)?.tag as? String)?.let { Prefs.setThemeId(this, it) } }
        root.addView(themes, LinearLayout.LayoutParams(match, wrap))
        root.addView(android.widget.Button(this).apply {
            text = "Adjust fit\u2026"
            setOnClickListener { startActivity(Intent(this@MainActivity, FitActivity::class.java)) }
        }, LinearLayout.LayoutParams(wrap, wrap).apply { setMargins(pad, 0, pad, 0) })
        root.addView(android.widget.Button(this).apply {
            text = "Import a layout file\u2026"
            setOnClickListener {
                startActivityForResult(
                    Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                        .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/json", "text/plain", "application/octet-stream")),
                    REQUEST_IMPORT,
                )
            }
        }, LinearLayout.LayoutParams(wrap, wrap).apply { setMargins(pad, 0, pad, 0) })
        root.addView(TextView(this).apply {
            text = "Long-press an imported layout to delete it."
            textSize = 12f; setPadding(pad, 0, pad, 0)
        }, LinearLayout.LayoutParams(match, wrap))
        root.addView(check("Left-handed (mirror the keyboard)", Prefs.leftHanded(this)) { Prefs.setLeftHanded(this, it) }, LinearLayout.LayoutParams(match, wrap))
        root.addView(check("Haptic feedback (also needs Android touch feedback on)", Prefs.haptics(this)) { Prefs.setHaptics(this, it) }, LinearLayout.LayoutParams(match, wrap))
        root.addView(check("Show dart characters on the keys", Prefs.hints(this)) { Prefs.setHints(this, it) }, LinearLayout.LayoutParams(match, wrap))
        root.addView(check("Show what a dart will type", Prefs.preview(this)) { Prefs.setPreview(this, it) }, LinearLayout.LayoutParams(match, wrap))
        root.addView(check("Show the swipe trail", Prefs.trail(this)) { Prefs.setTrail(this, it) }, LinearLayout.LayoutParams(match, wrap))
        root.addView(check("Pause at the end of a swipe to see other words", Prefs.fanSuggestions(this)) { Prefs.setFanSuggestions(this, it) }, LinearLayout.LayoutParams(match, wrap))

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

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode != REQUEST_IMPORT || resultCode != RESULT_OK || uri == null) return
        importFrom(uri)
    }

    /** Read a chosen file off the main thread (a provider may be slow), then judge it on the main thread. */
    private fun importFrom(uri: Uri) {
        Toast.makeText(this, "Reading the file\u2026", Toast.LENGTH_SHORT).show()
        Thread {
            val text = try {
                contentResolver.openInputStream(uri)?.use { LayoutStore.readBounded(it) }
            } catch (e: Exception) {
                null
            }
            val report = try { text?.let { inspectLayout(it) } } catch (e: Exception) { null }
            runOnUiThread { if (!isDestroyed) judge(text, report) }
        }.start()
    }

    private fun judge(text: String?, report: LayoutReport?) {
        if (text == null || report == null) {
            info("Cannot import", "The file could not be read, or it is larger than ${LayoutStore.MAX_BYTES / 1024} KiB.")
            return
        }
        if (!report.ok) {
            info("This layout was refused", report.errors.take(3).joinToString("\n") { "\u2022 $it" }.take(600))
            return
        }
        val typed = if (report.enteredTexts.isEmpty()) {
            "No key types more than one character."
        } else {
            "These keys type more than one character:\n" +
                report.enteredTexts.take(20).joinToString("\n") { "\u2022 \u201C$it\u201D" } +
                if (report.enteredTexts.size > 20) "\n\u2022 and ${report.enteredTexts.size - 20} more" else ""
        }
        val name = report.name.ifBlank { "Unnamed layout" }
        val warn = if (report.warnings.isEmpty()) "" else "\n\n${report.warnings.size} warning(s), for example: ${report.warnings.first()}"
        val dialog = AlertDialog.Builder(this)
            .setTitle("Import \u201C$name\u201D?")
            .setMessage("$typed$warn\n\nA layout cannot send newlines after other text, and every file is checked again each time it loads.")
            .setPositiveButton("Import") { _, _ ->
                val saved = LayoutStore.saveNew(this, text)
                if (saved == null) {
                    info("Cannot import", "The layout could not be saved. You can keep up to ${LayoutStore.MAX_CUSTOM} imported layouts; delete one first.")
                } else {
                    Prefs.setLayoutFile(this, saved)
                    refreshLayouts()
                    Toast.makeText(this, "Imported and selected", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .create()
        dialog.show()
        dialog.window?.decorView?.filterTouchesWhenObscured = true // no tapping through an overlay
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus() // Cancel is the default
    }

    private fun confirmDelete(file: String, done: () -> Unit) {
        AlertDialog.Builder(this)
            .setTitle("Delete ${LayoutStore.title(this, file)}?")
            .setPositiveButton("Delete") { _, _ ->
                LayoutStore.delete(this, file)
                if (Prefs.layoutFile(this) == file) Prefs.setLayoutFile(this, LayoutStore.BUNDLED[0])
                done()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun info(title: String, message: String) {
        AlertDialog.Builder(this).setTitle(title).setMessage(message).setPositiveButton("OK", null).show()
    }

    private companion object {
        const val REQUEST_IMPORT = 41
    }
}

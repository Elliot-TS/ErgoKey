package dev.ergokey

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Bundle
import android.text.InputFilter
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsetsController
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import uniffi.ergokey_ffi.EditKey
import uniffi.ergokey_ffi.EditSlot
import uniffi.ergokey_ffi.MappingEditor

/**
 * Change what a keyboard's keys type (character mapping). The keys never move. Presets are read-only: editing one starts
 * from a copy of it. Every change goes through the core's checks (length, no control or hidden characters, a newline
 * only as a whole key), and a key that would type more than one character asks first. A mapping can be exported as a file.
 */
class MappingActivity : Activity() {
    private lateinit var ui: Ui
    private lateinit var theme: Theme
    private lateinit var layout: String
    private lateinit var editor: MappingEditor
    private lateinit var view: MappingView
    private lateinit var bar: LinearLayout
    private lateinit var tabs: LinearLayout
    private var mapping = ""
    private var page = "base"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        layout = intent.getStringExtra(EXTRA_LAYOUT) ?: LayoutStore.BUNDLED[0]
        val text = LayoutStore.read(this, layout)
        editor = try { MappingEditor(text ?: error("unknown layout"), LayoutStore.userMappings(this, layout)) } catch (e: Exception) { finish(); return }
        theme = Prefs.theme(this)
        ui = Ui(this, theme)
        window.setBackgroundDrawable(ColorDrawable(theme.background))
        window.insetsController?.setSystemBarsAppearance(
            if (theme.dark) 0 else WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
        )
        mapping = LayoutStore.currentMapping(this, layout)?.id ?: editor.defaultMapping()
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(14), ui.dp(10), ui.dp(14), ui.dp(20)) }
        col.addView(ui.text("What the keys type", 24f, theme.text, true), ui.lp(top = 6, bottom = 4))
        col.addView(ui.text("Tap a key to change its tap. Flick toward a dart to change that dart. Hold a key to set its long press. Keys never move, and your fit stays.", 13f, theme.textDim), ui.lp(bottom = 10))
        bar = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(bar, ui.lp(bottom = 8))
        tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        col.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(tabs) }, ui.lp(bottom = 6))
        view = MappingView(this, theme) { key, slot -> onSlot(key, slot) }
        col.addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(420)))
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            addView(col, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        })
        refresh()
    }

    /** Text for inside a dialog: the dialog follows the system theme, so it keeps the default colour. */
    private fun plain(s: String, sp: Float) = TextView(this).apply { text = s; textSize = sp; alpha = 0.75f }

    private fun isUser(id: String) = USER.matches(id)
    private fun nameOf(id: String) = editor.mappings().firstOrNull { it.id == id }?.name ?: id

    private fun refresh() {
        bar.removeAllViews()
        val inUse = Prefs.mapping(this, layout).ifEmpty { editor.defaultMapping() } == mapping
        val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row1.addView(
            ui.labels(nameOf(mapping), listOfNotNull(if (isUser(mapping)) "Yours" else "Preset", if (inUse) "In use" else null).joinToString(" · ")),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        row1.addView(ui.button("Mapping…") { chooseMapping() })
        bar.addView(row1)
        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun add(b: View) = row2.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = ui.dp(6) })
        if (!inUse) add(ui.button("Use this", true) { Prefs.setMapping(this, layout, mapping); refresh() })
        add(ui.button("Copy") { askName("Copy of ${nameOf(mapping)}".take(32), "Name the copy") { copy(it) } })
        if (isUser(mapping)) {
            add(ui.button("Rename") { askName(nameOf(mapping), "Rename") { rename(it) } })
            add(ui.button("Delete") { confirmDelete() })
        }
        add(ui.button("Export") { export() })
        bar.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(row2) }, ui.lp(top = 8))
        tabs.removeAllViews()
        val pages = editor.pages()
        if (pages.none { it.id == page }) page = "base"
        if (pages.size > 1) for (p in pages) {
            tabs.addView(ui.button(p.title, p.id == page) { page = p.id; refresh() }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = ui.dp(6) })
        }
        view.show(editor.keys(mapping, page), editor.keyDiameter(page))
    }

    private fun chooseMapping() {
        val all = editor.mappings()
        AlertDialog.Builder(this)
            .setTitle("Mapping")
            .setSingleChoiceItems(all.map { (if (isUser(it.id)) "★ " else "") + it.name }.toTypedArray(), all.indexOfFirst { it.id == mapping }) { d, i ->
                mapping = all[i].id; d.dismiss(); refresh()
            }
            .setNegativeButton("Cancel", null)
            .create().also { it.show(); it.window?.decorView?.filterTouchesWhenObscured = true }
    }

    private fun slotOf(key: EditKey, slot: Int): EditSlot = when {
        slot == -1 -> key.tap
        slot == -2 -> key.hold
        else -> key.darts[slot]
    }

    private fun slotName(key: EditKey, slot: Int) = when {
        slot == -1 -> "Tap on key ${key.tap.text}".trim()
        slot == -2 -> "Hold on key ${key.tap.text}".trim()
        else -> "Dart ${arrow(key.darts[slot].angle)} on key ${key.tap.text}".trim()
    }

    /** Change one thing a key does: its tap, one dart, or its long press. */
    private fun onSlot(key: EditKey, slot: Int) {
        if (!isUser(mapping)) {
            AlertDialog.Builder(this)
                .setTitle("Presets are read-only")
                .setMessage("Make your own copy of “${nameOf(mapping)}” and change that.")
                .setPositiveButton("Make a copy") { _, _ -> askName("My ${nameOf(mapping)}".take(32), "Name the copy") { copy(it) } }
                .setNegativeButton("Cancel", null)
                .create().also { it.show(); it.window?.decorView?.filterTouchesWhenObscured = true }
            return
        }
        val cur = slotOf(key, slot)
        val choices = editor.actionChoices()
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0) }
        val group = android.widget.RadioGroup(this)
        val kinds = ArrayList<String>()
        fun option(kind: String, label: String) {
            kinds.add(kind)
            group.addView(android.widget.RadioButton(this).apply { id = 1000 + kinds.size - 1; text = label })
        }
        option("text", "Types text")
        option("action", "Does an action")
        option("none", "Does nothing")
        if (slot == -2) option("default", "Default for this key")
        box.addView(group)
        val field = EditText(this).apply {
            setText(if (cur.kind == "text" || cur.kind == "accent") cur.text else ""); setSelectAllOnFocus(true); isSingleLine = true; isSaveEnabled = false
            filters = arrayOf(InputFilter.LengthFilter(MAX_CHARS))
            hint = "the text to type" // dialogs use the system theme, so the field keeps its own colours
            backgroundTintList = android.content.res.ColorStateList.valueOf(theme.accent)
        }
        box.addView(field)
        val spinner = android.widget.Spinner(this).apply {
            adapter = android.widget.ArrayAdapter(this@MappingActivity, android.R.layout.simple_spinner_dropdown_item, choices.map { it.title })
            setSelection(maxOf(0, choices.indexOfFirst { it.id == cur.action }))
        }
        box.addView(spinner)
        val note = plain(if (slot == -2) "A long press replaces the tap while the finger stays down." else "", 12f)
        box.addView(note, ui.lp(top = 6))
        fun show() {
            val k = kinds.getOrNull(group.checkedRadioButtonId - 1000)
            field.visibility = if (k == "text") View.VISIBLE else View.GONE
            spinner.visibility = if (k == "action") View.VISIBLE else View.GONE
        }
        group.setOnCheckedChangeListener { _, _ -> show() }
        group.check(1000 + maxOf(0, kinds.indexOf(when (cur.kind) { "accent" -> "text"; "none" -> "none"; else -> cur.kind })))
        show()
        AlertDialog.Builder(this)
            .setTitle(slotName(key, slot))
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Save") { _, _ ->
                val kind = kinds.getOrNull(group.checkedRadioButtonId - 1000) ?: return@setPositiveButton
                saveSlot(key, slot, cur, kind, field.text.toString(), choices.getOrNull(spinner.selectedItemPosition)?.id ?: "")
            }
            .setNegativeButton("Cancel", null)
            .create().also { it.show(); it.window?.decorView?.filterTouchesWhenObscured = true }
    }

    /** Apply one slot's change; text that would type more than one character is shown and confirmed first. */
    private fun saveSlot(key: EditKey, slot: Int, cur: EditSlot, kind: String, text: String, action: String) {
        val apply = {
            try {
                when (kind) {
                    "text" -> if (!(cur.kind in listOf("text", "accent") && cur.text == text)) editor.setText(mapping, page, key.id, slot, text)
                    "action" -> if (!(cur.kind == "action" && cur.action == action)) editor.setAction(mapping, page, key.id, slot, "action", action)
                    "none" -> if (cur.kind != "none") editor.setAction(mapping, page, key.id, slot, "none", "")
                    "default" -> if (cur.kind != "default") editor.setAction(mapping, page, key.id, slot, "default", "")
                }
                persist()
            } catch (e: Exception) {
                Toast.makeText(this, e.message ?: "That is not allowed", Toast.LENGTH_LONG).show()
            }
            refresh()
        }
        if (kind != "text" || text.codePointCount(0, text.length) <= 1) { apply(); return }
        AlertDialog.Builder(this)
            .setTitle("Type more than one character?")
            .setMessage("• “${text.take(8)}”\n\nThis will type all of it at once. A newline mixed with other text is never allowed.")
            .setPositiveButton("Keep") { _, _ -> apply() }
            .setNegativeButton("Cancel", null)
            .create().also { it.show(); it.window?.decorView?.filterTouchesWhenObscured = true; it.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus() }
    }

    private fun freeId(): String? {
        val used = LayoutStore.usedUserSlots(this, layout)
        return (1..LayoutStore.MAX_USER_MAPPINGS).filter { it !in used }.map { "user-$it" }.firstOrNull { id -> editor.mappings().none { it.id == id } }
    }

    private fun copy(name: String) {
        val id = freeId() ?: run { info("Too many mappings", "A keyboard can hold up to ${LayoutStore.MAX_USER_MAPPINGS} mappings in all. Delete one of yours first."); return }
        try {
            editor.duplicate(mapping, id, name.trim().ifEmpty { "My mapping" })
            mapping = id
            persist()
        } catch (e: Exception) { info("Cannot copy", e.message ?: "") }
        refresh()
    }

    private fun rename(name: String) {
        try { editor.rename(mapping, name.trim().ifEmpty { "My mapping" }); persist() } catch (e: Exception) { info("Cannot rename", e.message ?: "") }
        refresh()
    }

    private fun confirmDelete() {
        AlertDialog.Builder(this)
            .setTitle("Delete “${nameOf(mapping)}”?")
            .setPositiveButton("Delete") { _, _ ->
                try {
                    val gone = mapping
                    editor.remove(gone)
                    if (Prefs.mapping(this, layout) == gone) Prefs.setMapping(this, layout, "")
                    userSlot(gone)?.let { LayoutStore.saveUserMapping(this, layout, it, null) }
                    mapping = editor.defaultMapping()
                } catch (e: Exception) { info("Cannot delete", e.message ?: "") }
                refresh()
            }
            .setNegativeButton("Cancel", null)
            .create().also { it.show(); it.window?.decorView?.filterTouchesWhenObscured = true; it.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus() }
    }

    private fun userSlot(id: String): Int? = USER.matchEntire(id)?.groupValues?.get(1)?.toIntOrNull()

    /** Write one user mapping to its small file (only that one; other slots are never touched). */
    private fun persist(id: String = mapping) {
        val n = userSlot(id) ?: return
        val f = editor.mappingFile(id)
        if (f.isNotEmpty()) LayoutStore.saveUserMapping(this, layout, n, f)
    }

    private fun askName(initial: String, title: String, then: (String) -> Unit) {
        val e = EditText(this).apply {
            setText(initial); setSelectAllOnFocus(true); isSingleLine = true; isSaveEnabled = false
            filters = arrayOf(InputFilter.LengthFilter(32))
            backgroundTintList = android.content.res.ColorStateList.valueOf(theme.accent)
        }
        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(LinearLayout(this).apply { setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0); addView(e, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)) })
            .setPositiveButton("OK") { _, _ -> then(e.text.toString()) }
            .setNegativeButton("Cancel", null)
            .create().also { it.show(); it.window?.decorView?.filterTouchesWhenObscured = true }
    }

    private fun export() {
        startActivityForResult(
            Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json")
                .putExtra(Intent.EXTRA_TITLE, "ergokey-mapping-$mapping.json"),
            REQUEST_EXPORT,
        )
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val uri: Uri = data?.data ?: return
        if (requestCode != REQUEST_EXPORT || resultCode != RESULT_OK) return
        val text = editor.mappingFile(mapping)
        Thread {
            val ok = try { contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) } != null } catch (e: Exception) { false }
            runOnUiThread { if (!isDestroyed) Toast.makeText(this, if (ok) "Exported" else "Could not write the file", Toast.LENGTH_SHORT).show() }
        }.start()
    }

    private fun info(title: String, message: String) {
        AlertDialog.Builder(this).setTitle(title).setMessage(message).setPositiveButton("OK", null).create().also { it.show(); it.window?.decorView?.filterTouchesWhenObscured = true }
    }

    private fun arrow(deg: Double): String {
        val a = ((Math.round(deg / 45.0).toInt() % 8) + 8) % 8
        return arrayOf("→", "↗", "↑", "↖", "←", "↙", "↓", "↘")[a]
    }

    companion object {
        const val EXTRA_LAYOUT = "layout"
        const val REQUEST_EXPORT = 42
        const val MAX_CHARS = 8
        private val USER = Regex("user-([1-8])")
    }
}

/**
 * The keyboard drawn large: each key shows its tap, its darts near the edge they point to and its long press at the
 * bottom. Tap a key for its tap, flick toward a dart for that dart, hold for the long press; each is reported as a slot
 * (-1 tap, -2 hold, otherwise the dart's index).
 */
class MappingView(context: android.content.Context, private val theme: Theme, private val onSlot: (EditKey, Int) -> Unit) : View(context) {
    private var keys: List<EditKey> = emptyList()
    private var radius = 3.0
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private var x0 = 0.0; private var y1 = 0.0; private var s = 1f; private var ox = 0f; private var oy = 0f

    fun show(k: List<EditKey>, diameter: Double) { keys = k; radius = diameter / 2; invalidate() }

    private fun layoutScale() {
        if (keys.isEmpty()) return
        x0 = keys.minOf { it.x } - radius; val x1 = keys.maxOf { it.x } + radius
        val y0 = keys.minOf { it.y } - radius; y1 = keys.maxOf { it.y } + radius
        s = minOf((width - 16f) / (x1 - x0).toFloat(), (height - 16f) / (y1 - y0).toFloat())
        ox = (width - (x1 - x0).toFloat() * s) / 2; oy = (height - (y1 - y0).toFloat() * s) / 2
    }
    private fun px(x: Double) = ox + ((x - x0) * s).toFloat()
    private fun py(y: Double) = oy + ((y1 - y) * s).toFloat()

    override fun onDraw(c: Canvas) {
        layoutScale()
        val r = (radius * s).toFloat()
        for (k in keys) {
            fill.color = theme.key; c.drawCircle(px(k.x), py(k.y), r * 0.95f, fill)
            fill.color = theme.keyRim; fill.style = Paint.Style.STROKE; fill.strokeWidth = 2f; c.drawCircle(px(k.x), py(k.y), r * 0.95f, fill); fill.style = Paint.Style.FILL
            txt.color = theme.keyText; txt.textSize = r * 0.8f
            c.drawText(k.tap.text, px(k.x), py(k.y) + txt.textSize * 0.35f, txt)
            txt.color = theme.hintSymbol; txt.textSize = r * 0.38f
            for (d in k.darts) {
                if (d.text.isEmpty()) continue
                val a = Math.toRadians(d.angle)
                c.drawText(d.text.take(3), px(k.x) + (Math.cos(a) * r * 0.66).toFloat(), py(k.y) - (Math.sin(a) * r * 0.66).toFloat() + txt.textSize * 0.35f, txt)
            }
            if (k.hold.kind != "none" && k.hold.text.isNotEmpty()) {
                txt.color = theme.accent; txt.textSize = r * 0.3f
                c.drawText("\u2193" + k.hold.text.take(3), px(k.x), py(k.y) + r * 0.62f, txt)
            }
        }
    }

    private var down: EditKey? = null
    private var downX = 0f
    private var downY = 0f
    private var longPressed = false
    private val longPress = Runnable {
        val k = down ?: return@Runnable
        longPressed = true
        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        onSlot(k, -2)
    }

    private fun keyAt(x: Float, y: Float): EditKey? {
        val hit = keys.minByOrNull { Math.hypot((px(it.x) - x).toDouble(), (py(it.y) - y).toDouble()) } ?: return null
        return if (Math.hypot((px(hit.x) - x).toDouble(), (py(hit.y) - y).toDouble()) <= radius * s) hit else null
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                down = keyAt(e.x, e.y); downX = e.x; downY = e.y; longPressed = false
                if (down != null) postDelayed(longPress, 500)
            }
            MotionEvent.ACTION_MOVE -> if (Math.hypot((e.x - downX).toDouble(), (e.y - downY).toDouble()) > radius * s * 0.3) removeCallbacks(longPress)
            MotionEvent.ACTION_CANCEL -> { removeCallbacks(longPress); down = null }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                val k = down; down = null
                if (k == null || longPressed) return true
                performClick()
                val dx = (e.x - downX).toDouble(); val dy = -(e.y - downY).toDouble()
                if (Math.hypot(dx, dy) > radius * s * 0.45 && k.darts.isNotEmpty()) {
                    val a = Math.toDegrees(Math.atan2(dy, dx))
                    val i = k.darts.indices.minByOrNull { Math.abs(((k.darts[it].angle - a + 540) % 360) - 180) } ?: return true
                    onSlot(k, i)
                } else onSlot(k, -1)
            }
        }
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }
}

package dev.ergokey

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsetsController
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import uniffi.ergokey_ffi.EngineException
import uniffi.ergokey_ffi.LayoutEditor
import uniffi.ergokey_ffi.ShapeView

/**
 * Edit the shape of a keyboard (decision 0012): drag keys, add and delete them, change the key size. The keys are drawn
 * at the size they really are on this phone, anchored to the bottom right like the keyboard. The core checks every
 * change and refuses one that would make a file the import would refuse; the key then stays where it was and the
 * reason is shown. Saving makes a keyboard of one's own (a preset is never changed).
 */
class LayoutEditActivity : Activity() {
    private lateinit var editor: LayoutEditor
    private lateinit var canvas: ShapeEditView
    private lateinit var status: TextView
    private lateinit var ui: Ui
    private lateinit var theme: Theme
    private lateinit var undoBtn: android.widget.Button
    private lateinit var redoBtn: android.widget.Button
    private lateinit var deleteBtn: android.widget.Button
    private lateinit var addBtn: android.widget.Button
    private lateinit var tabs: LinearLayout
    private var layoutFile = ""
    private var page = "base"
    private var edited = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        layoutFile = intent.getStringExtra(EXTRA_LAYOUT).orEmpty()
        val text = LayoutStore.read(this, layoutFile)
        editor = try {
            LayoutEditor(text ?: error("no such keyboard"), LayoutStore.userMappings(this, layoutFile))
        } catch (e: Exception) {
            android.widget.Toast.makeText(this, (e as? EngineException)?.let { shapeReason(it) } ?: "This keyboard cannot be edited.", android.widget.Toast.LENGTH_LONG).show()
            finish()
            return
        }
        theme = Prefs.theme(this)
        ui = Ui(this, theme)
        window.setBackgroundDrawable(ColorDrawable(theme.background))
        window.insetsController?.setSystemBarsAppearance(
            if (theme.dark) 0 else WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
        )
        val pxPerMm = resources.displayMetrics.widthPixels / Prefs.screenWidthMm(this)
        canvas = ShapeEditView(this, theme, editor, pxPerMm, ::message, ::changed, ::refreshButtons)
        status = ui.text("", 13f, theme.textDim).apply { minLines = 2; accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(8))
        }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(
            ui.text("Edit shape", 22f, theme.text, true).apply { isAccessibilityHeading = true },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        top.addView(ui.button("Save", true) { save() }.apply { minWidth = 0; minimumWidth = 0 })
        col.addView(top, ui.lp(bottom = 4))
        tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        col.addView(tabs, ui.lp(bottom = 4))
        col.addView(canvas, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        col.addView(status, ui.lp(top = 4))

        fun row(vararg b: android.widget.Button) = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            b.forEach { addView(it.apply { minWidth = 0; minimumWidth = 0 }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = ui.dp(6) }) }
        }
        undoBtn = ui.button("Undo") { if (editor.undo()) { canvas.reload(); message("Undone."); refreshButtons() } }
        redoBtn = ui.button("Redo") { if (editor.redo()) { canvas.reload(); message("Redone."); refreshButtons() } }
        addBtn = ui.button("Add key") { canvas.adding = !canvas.adding; refreshButtons(); message(if (canvas.adding) "Tap where the new key goes." else "") }
        deleteBtn = ui.button("Delete") { deleteSelected() }
        col.addView(row(undoBtn, redoBtn, addBtn, deleteBtn), ui.lp(top = 4))
        val nudge = row(
            ui.button("←") { canvas.nudge(-0.5, 0.0) },
            ui.button("↑") { canvas.nudge(0.0, 0.5) },
            ui.button("↓") { canvas.nudge(0.0, -0.5) },
            ui.button("→") { canvas.nudge(0.5, 0.0) },
        )
        val more = row(ui.button("Darts") { dartsDialog() }, ui.button("Size") { sizeDialog() }, ui.button("Fit") { canvas.toggleZoom() })
        nudge.getChildAt(0).contentDescription = "Nudge left half a millimetre"
        nudge.getChildAt(1).contentDescription = "Nudge up half a millimetre"
        nudge.getChildAt(2).contentDescription = "Nudge down half a millimetre"
        nudge.getChildAt(3).contentDescription = "Nudge right half a millimetre"
        col.addView(nudge, ui.lp(top = 6))
        col.addView(more, ui.lp(top = 6))
        setContentView(android.widget.FrameLayout(this).apply { fitsSystemWindows = true; addView(col, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT) })
        fillTabs()
        canvas.setPage(page)
        refreshButtons()
        message("Drag a key to move it. Keys are shown at their real size; you can nudge the chosen key.")
    }

    private fun fillTabs() {
        tabs.removeAllViews()
        val pages = editor.pages()
        if (pages.size < 2) return
        for (p in pages) {
            tabs.addView(
                ui.button(p.title, p.id == page) { page = p.id; canvas.setPage(page); fillTabs(); refreshButtons() }.apply { minWidth = 0; minimumWidth = 0 },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = ui.dp(6) },
            )
        }
    }

    private fun message(s: String) { status.text = s }

    /** The canvas changed something. */
    private fun changed() { edited = true; refreshButtons() }

    private fun refreshButtons() {
        undoBtn.isEnabled = editor.canUndo(); undoBtn.alpha = if (undoBtn.isEnabled) 1f else 0.5f
        redoBtn.isEnabled = editor.canRedo(); redoBtn.alpha = if (redoBtn.isEnabled) 1f else 0.5f
        val sel = canvas.selected != null
        deleteBtn.isEnabled = sel; deleteBtn.alpha = if (sel) 1f else 0.5f
        addBtn.text = if (canvas.adding) "Adding…" else "Add key"
    }

    private fun deleteSelected() {
        val id = canvas.selected ?: return
        try {
            editor.checkpoint()
            editor.deleteKey(page, id)
            canvas.selected = null
            canvas.reload()
            changed()
            message("Key deleted. Undo brings it back.")
        } catch (e: EngineException) {
            editor.discardCheckpoint()
            message(reason(e))
        }
    }

    /** The darts of the chosen key: add, remove, and turn each by steps or type its angle; a small compass shows them. */
    private fun dartsDialog() {
        val id = canvas.selected ?: run { message("Choose a key first."); return }
        val key = editor.view(page).keys.firstOrNull { it.id == id } ?: return
        val angles = key.darts.toMutableList()
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(20), ui.dp(8), ui.dp(20), ui.dp(8)) }
        val compass = object : View(this) {
            private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = ui.dp(3).toFloat(); strokeCap = Paint.Cap.ROUND }
            override fun onDraw(c: Canvas) {
                val cx = width / 2f; val cy = height / 2f; val r = minOf(cx, cy) - ui.dp(6)
                p.color = theme.keyRim; c.drawCircle(cx, cy, r * 0.55f, p)
                p.color = theme.accent
                angles.forEach { a ->
                    val rad = Math.toRadians(a)
                    c.drawLine(cx + (Math.cos(rad) * r * 0.6).toFloat(), cy - (Math.sin(rad) * r * 0.6).toFloat(), cx + (Math.cos(rad) * r).toFloat(), cy - (Math.sin(rad) * r).toFloat(), p)
                }
            }
        }.apply { contentDescription = "Dart directions of the key" }
        box.addView(compass, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(120)))
        val rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val note = ui.text("", 12f, theme.textDim)
        fun norm(a: Double) = ((a % 360.0) + 360.0) % 360.0
        fun show(a: Double) = if (a == Math.rint(a)) "%.0f".format(java.util.Locale.ROOT, a) else "%.1f".format(java.util.Locale.ROOT, a)
        val shown = mutableListOf<String>()
        // Take what was typed in the angle fields, but only fields that were really changed (so 22.5 is not rounded).
        fun commit() {
            for (i in 0 until minOf(rows.childCount, angles.size)) {
                val t = ((rows.getChildAt(i) as? LinearLayout)?.getChildAt(2) as? EditText)?.text?.toString()?.trim() ?: continue
                if (t != shown.getOrNull(i)) t.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }?.let { angles[i] = norm(it) }
            }
        }
        fun refresh() {
            rows.removeAllViews()
            shown.clear()
            angles.forEachIndexed { i, a ->
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                row.addView(ui.text("${i + 1}", 14f, theme.textDim), LinearLayout.LayoutParams(ui.dp(22), ViewGroup.LayoutParams.WRAP_CONTENT))
                fun step(label: String, d: Double, desc: String) = row.addView(
                    ui.button(label) { commit(); angles[i] = norm(angles[i] + d); refresh() }.apply { minWidth = 0; minimumWidth = 0; contentDescription = desc },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT),
                )
                step("−15", -15.0, "Dart ${i + 1}: turn clockwise 15 degrees")
                row.addView(EditText(this).apply {
                    shown.add(show(a)); setText(shown[i])
                    inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_SIGNED or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
                    isSingleLine = true; gravity = Gravity.CENTER; setTextColor(theme.text)
                    contentDescription = "Dart ${i + 1} angle in degrees"
                }, LinearLayout.LayoutParams(ui.dp(64), ViewGroup.LayoutParams.WRAP_CONTENT))
                step("+15", 15.0, "Dart ${i + 1}: turn anticlockwise 15 degrees")
                row.addView(ui.button("\u2715") { commit(); angles.removeAt(i); refresh() }.apply { minWidth = 0; minimumWidth = 0; contentDescription = "Remove dart ${i + 1}" })
                rows.addView(row)
            }
            val lost = editor.dartsLost(page, id, angles.size.toUInt())
            note.text = if (angles.size < key.darts.size && lost > 0u) "Labels are kept by position: this change drops the last $lost label(s) and the rest keep their order." else "Angles are degrees, counter-clockwise from the right (0 right, 90 up)."
            compass.invalidate()
        }
        refresh()
        box.addView(rows)
        box.addView(note, ui.lp(top = 4))
        val tools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tools.addView(ui.button("Add dart") {
            commit()
            if (angles.size >= 8) { note.text = "A key can have at most 8 darts." } else {
                // the middle of the widest gap between the darts, so the new one starts clear of the others
                val sorted = angles.map { norm(it) }.sorted()
                val a = if (sorted.isEmpty()) 90.0 else sorted.indices.maxByOrNull { i -> (if (i + 1 < sorted.size) sorted[i + 1] else sorted[0] + 360.0) - sorted[i] }!!.let { i ->
                    norm(sorted[i] + ((if (i + 1 < sorted.size) sorted[i + 1] else sorted[0] + 360.0) - sorted[i]) / 2)
                }
                angles.add(a); refresh()
            }
        }.apply { minWidth = 0; minimumWidth = 0 }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = ui.dp(6) })
        tools.addView(ui.button("Spread evenly") {
            commit()
            if (angles.isNotEmpty()) { val n = angles.size; val start = angles[0]; for (i in 0 until n) angles[i] = norm(start + 360.0 * i / n); refresh() }
        }.apply { minWidth = 0; minimumWidth = 0 }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        box.addView(tools, ui.lp(top = 6))
        AlertDialog.Builder(this).setTitle("Darts").setView(ScrollView(this).apply { addView(box) })
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Apply") { d, _ ->
                commit()
                if (angles == key.darts) { message("No change."); return@setPositiveButton }
                try {
                    editor.checkpoint()
                    editor.setDarts(page, id, angles)
                    canvas.reload(); changed()
                    val warn = editor.problems().firstOrNull()
                    message(warn ?: "Darts changed. A new dart types nothing until you map it.")
                } catch (e: EngineException) {
                    editor.discardCheckpoint()
                    message(reason(e))
                }
            }
            .create().also { it.show(); it.window?.decorView?.filterTouchesWhenObscured = true }
    }

    private fun sizeDialog() {
        val v = editor.view(page)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(20), ui.dp(8), ui.dp(20), ui.dp(8)) }
        fun apply(change: () -> Unit) {
            try {
                editor.checkpoint()
                change()
                canvas.reload(); changed()
            } catch (e: EngineException) {
                editor.discardCheckpoint()
                canvas.reload(); refreshButtons()
                message(reason(e))
            }
        }
        box.addView(ui.slider("Key size", { "%.1f mm".format(java.util.Locale.ROOT, it / 10.0) }, 40, 160, (v.keyDiameter * 10).toInt().coerceIn(40, 160)) { t ->
            apply { editor.setKeyDiameter(page, t / 10.0) }
        })
        box.addView(ui.slider("Flick distance", { "%.1f mm".format(java.util.Locale.ROOT, it / 10.0) }, 5, 80, (v.swipeThreshold * 10).toInt().coerceIn(5, 80)) { t ->
            apply { editor.setSwipeThreshold(page, t / 10.0) }
        })
        AlertDialog.Builder(this).setTitle("Size").setView(box).setPositiveButton("Done", null).show()
    }

    private fun reason(e: EngineException) = shapeReason(e)

    /** Save as a keyboard of one's own: a copy, or (for one's own keyboard) over it. Never a preset. */
    private fun save() {
        val problems = editor.problems()
        val name = EditText(this).apply {
            setText(editor.name().ifBlank { "My keyboard" }.let { if (LayoutStore.isBundled(layoutFile)) "My $it" else it }.take(32))
            isSingleLine = true
            filters = arrayOf(android.text.InputFilter.LengthFilter(32))
        }
        val own = !LayoutStore.isBundled(layoutFile)
        val b = AlertDialog.Builder(this).setTitle("Save").setView(name)
            .setMessage(if (problems.isNotEmpty()) problems.first() else "Name the keyboard.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save as new") { _, _ -> finishSave(name.text.toString().trim(), false) }
        if (own) b.setNeutralButton("Replace this one") { _, _ -> finishSave(name.text.toString().trim(), true) }
        b.create().also { it.show(); it.window?.decorView?.filterTouchesWhenObscured = true }
    }

    private fun finishSave(name: String, replace: Boolean) {
        if (name.isEmpty()) { message("Give the keyboard a name."); return }
        try {
            if (replace) {
                if (!LayoutStore.replace(this, layoutFile, editor.fileAs(editor.id(), name))) { message("Could not save."); return }
            } else {
                val id = "my-" + java.lang.Long.toString(System.currentTimeMillis(), 36)
                val saved = LayoutStore.saveNew(this, editor.fileAs(id, name))
                if (saved == null) { message("You can keep up to ${LayoutStore.MAX_CUSTOM} keyboards of your own and imported ones; delete one first."); return }
                Prefs.setMapping(this, saved, Prefs.mapping(this, layoutFile))
                for (left in listOf(false, true)) Prefs.setFit(this, left, saved, Prefs.fit(this, left, layoutFile))
                Prefs.setLayoutFile(this, saved)
            }
            edited = false
            finish()
        } catch (e: EngineException) {
            message(reason(e))
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (!edited) { @Suppress("DEPRECATION") super.onBackPressed(); return }
        AlertDialog.Builder(this).setTitle("Leave without saving?").setMessage("Your changes to the shape will be lost.")
            .setPositiveButton("Leave") { _, _ -> edited = false; finish() }
            .setNegativeButton("Keep editing", null).show()
    }

    companion object { const val EXTRA_LAYOUT = "layout" }
}

/** What to tell the person when the core refuses a shape change. */
fun shapeReason(e: EngineException): String {
    val m = (e.message ?: "").substringAfter(": ")
    return when {
        m.contains("overlap") -> "There is no room there: keys cannot overlap."
        m.contains("way back to base") || m.contains("no keys") -> "A page needs at least one key, and every extra page needs a key back to the base keys."
        m.contains("at most") || m.contains("too many") -> "That is more than a keyboard may have."
        m.isBlank() -> "That change is not allowed."
        else -> m.take(200)
    }
}

/**
 * The keys of one page at real size (pixels per millimetre), the bottom right of the reference screen at the bottom
 * right of the view. Drag a key to move it, drag empty space to pan; in adding mode a tap puts a new key there.
 */
@SuppressLint("ViewConstructor")
class ShapeEditView(
    context: Context,
    private val theme: Theme,
    private val editor: LayoutEditor,
    private val lifeSize: Float,
    private val say: (String) -> Unit,
    private val changed: () -> Unit,
    private val selectionChanged: () -> Unit,
) : View(context) {
    var selected: String? = null
    var adding = false
    private var page = "base"
    private var shape: ShapeView = editor.view("base")
    private var screen = editor.screenMm()
    private var zoomFit = false
    private var panX = 0f
    private var panY = 0f
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val dp = resources.displayMetrics.density

    private var grabbed: String? = null
    private var grabDx = 0.0
    private var grabDy = 0.0
    private var lastX = 0.0
    private var lastY = 0.0
    private var checkpointed = false
    private var downX = 0f
    private var downY = 0f
    private var panning = false
    private var moved = false
    private var pointer = -1
    private var frozen: DoubleArray? = null

    init { contentDescription = "Keyboard shape editor" }

    fun setPage(p: String) { page = p; selected = null; reload() }

    fun reload() {
        shape = editor.view(page); screen = editor.screenMm()
        if (selected != null && shape.keys.none { it.id == selected }) selected = null // undone or redone away
        invalidate()
    }

    fun toggleZoom() { zoomFit = !zoomFit; panX = 0f; panY = 0f; invalidate(); say(if (zoomFit) "Zoomed to fit the keys." else "Real size.") }

    /** Pixels per millimetre now. */
    private fun scale(): Float {
        if (!zoomFit || shape.keys.isEmpty()) return lifeSize
        val b = box()
        return minOf((width - 24 * dp) / (b[1] - b[0]).coerceAtLeast(1.0).toFloat(), (height - 24 * dp) / (b[3] - b[2]).coerceAtLeast(1.0).toFloat())
    }

    // The keys' bounding box in millimetres, including their radius.
    private fun box(): DoubleArray {
        frozen?.let { return it } // the view does not re-scale under a finger
        val r = shape.keyDiameter / 2
        return doubleArrayOf(shape.keys.minOf { it.x } - r, shape.keys.maxOf { it.x } + r, shape.keys.minOf { it.y } - r, shape.keys.maxOf { it.y } + r)
    }

    // Millimetre to pixel. Zoomed to fit, the keys are centred; at real size the bottom right of the screen is the bottom right of the view.
    private fun originX(s: Float): Float = if (zoomFit && shape.keys.isNotEmpty()) {
        val b = box()
        (width - (b[1] - b[0]).toFloat() * s) / 2 - b[0].toFloat() * s + panX
    } else width - screen[0].toFloat() * s + panX - 8 * dp

    private fun originY(s: Float): Float = if (zoomFit && shape.keys.isNotEmpty()) {
        val b = box()
        (height - (b[3] - b[2]).toFloat() * s) / 2 + b[3].toFloat() * s + panY
    } else height - 8 * dp + panY

    private fun px(x: Double, s: Float) = originX(s) + (x * s).toFloat()
    private fun py(y: Double, s: Float) = originY(s) - (y * s).toFloat()
    private fun mmX(px: Float, s: Float) = ((px - originX(s)) / s).toDouble()
    private fun mmY(py: Float, s: Float) = ((originY(s) - py) / s).toDouble()

    override fun onDraw(c: Canvas) {
        val s = scale()
        c.drawColor(theme.background)
        // the reference screen and a 10 mm grid
        line.color = if (theme.dark) 0x22FFFFFF else 0x22000000
        line.strokeWidth = 1f
        line.pathEffect = null
        var gx = 0.0
        while (gx <= screen[0]) { c.drawLine(px(gx, s), py(0.0, s), px(gx, s), py(screen[1], s), line); gx += 10.0 }
        var gy = 0.0
        while (gy <= screen[1]) { c.drawLine(px(0.0, s), py(gy, s), px(screen[0], s), py(gy, s), line); gy += 10.0 }
        line.color = theme.textDim; line.strokeWidth = 2f; line.pathEffect = DashPathEffect(floatArrayOf(10f, 8f), 0f)
        c.drawRect(px(0.0, s), py(screen[1], s), px(screen[0], s), py(0.0, s), line)
        line.pathEffect = null
        val r = (shape.keyDiameter / 2 * s).toFloat()
        for (k in shape.keys) {
            val cx = px(k.x, s); val cy = py(k.y, s)
            val sel = k.id == selected
            fill.color = if (sel) theme.keyLit else theme.key
            c.drawCircle(cx, cy, r * 0.97f, fill)
            line.color = if (sel) theme.accent else theme.keyRim; line.strokeWidth = if (sel) 4f else 2f
            c.drawCircle(cx, cy, r * 0.97f, line)
            // dart directions as short ticks
            line.color = theme.hintSymbol; line.strokeWidth = 3f
            for (a in k.darts) {
                val rad = Math.toRadians(a)
                c.drawLine(cx + (Math.cos(rad) * r * 0.62).toFloat(), cy - (Math.sin(rad) * r * 0.62).toFloat(), cx + (Math.cos(rad) * r * 0.92).toFloat(), cy - (Math.sin(rad) * r * 0.92).toFloat(), line)
            }
            text.color = if (sel) theme.keyLitText else theme.keyText
            text.textSize = r * 0.8f
            c.drawText(k.caption.take(3), cx, cy + text.textSize * 0.35f, text)
        }
    }

    private fun keyAt(x: Float, y: Float): String? {
        val s = scale()
        val r = (shape.keyDiameter / 2 * s).toFloat()
        return shape.keys.filter { Math.hypot((px(it.x, s) - x).toDouble(), (py(it.y, s) - y).toDouble()) <= r * 1.15 }
            .minByOrNull { Math.hypot((px(it.x, s) - x).toDouble(), (py(it.y, s) - y).toDouble()) }?.id
    }

    private fun snap(v: Double) = Math.round(v * 2.0) / 2.0

    /** Nudge the chosen key by a step in millimetres. */
    fun nudge(dx: Double, dy: Double) {
        val id = selected ?: run { say("Choose a key first."); return }
        val k = shape.keys.firstOrNull { it.id == id } ?: return
        tryMove(id, k.x + dx, k.y + dy, true)
    }

    private fun tryMove(id: String, x: Double, y: Double, checkpointNow: Boolean = false): Boolean {
        val first = !checkpointed || checkpointNow
        try {
            if (first) editor.checkpoint()
            editor.moveKey(page, id, x, y)
            checkpointed = true
            reload(); changed(); say("")
            return true
        } catch (e: EngineException) {
            if (first) editor.discardCheckpoint() // a refused first move leaves nothing to undo
            say(shapeReason(e))
            return false
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val s = scale()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pointer = e.getPointerId(0)
                frozen = if (zoomFit && shape.keys.isNotEmpty()) box() else null
                downX = e.x; downY = e.y; moved = false; checkpointed = false; panning = false
                val id = keyAt(e.x, e.y)
                if (id != null && !adding) {
                    selected = id; grabbed = id
                    val k = shape.keys.first { it.id == id }
                    grabDx = k.x - mmX(e.x, s); grabDy = k.y - mmY(e.y, s)
                    lastX = k.x; lastY = k.y
                    changedSelection()
                } else {
                    grabbed = null
                    if (!adding) panning = true
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> return true // one finger at a time
            MotionEvent.ACTION_MOVE -> {
                if (e.findPointerIndex(pointer) != 0) return true // another finger took over: wait for all to lift
                if (Math.hypot((e.x - downX).toDouble(), (e.y - downY).toDouble()) > 6 * dp) moved = true
                val g = grabbed
                if (g != null && moved) {
                    val x = snap(mmX(e.x, s) + grabDx); val y = snap(mmY(e.y, s) + grabDy)
                    if (x != lastX || y != lastY) {
                        if (tryMove(g, x, y)) { lastX = x; lastY = y }
                    }
                } else if (panning && moved) {
                    panX += e.x - downX; panY += e.y - downY
                    downX = e.x; downY = e.y
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (adding && !moved) {
                    val x = snap(mmX(e.x, s)); val y = snap(mmY(e.y, s))
                    try {
                        editor.checkpoint()
                        val id = editor.addKey(page, x, y)
                        selected = id; adding = false
                        reload(); changed(); changedSelection(); say("Key added. It types nothing until you map it.")
                    } catch (ex: EngineException) {
                        editor.discardCheckpoint()
                        say(shapeReason(ex))
                    }
                } else if (grabbed == null && !moved) {
                    selected = null; changedSelection()
                }
                grabbed = null; panning = false; frozen = null
                invalidate()
                return true
            }
            MotionEvent.ACTION_CANCEL -> { grabbed = null; panning = false; frozen = null; return true }
        }
        return super.onTouchEvent(e)
    }

    private fun changedSelection() = selectionChanged()
}

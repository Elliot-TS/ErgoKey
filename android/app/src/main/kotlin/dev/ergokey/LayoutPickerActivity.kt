package dev.ergokey

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsetsController
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import uniffi.ergokey_ffi.LayoutReport
import uniffi.ergokey_ffi.inspectLayout

/**
 * Choose a keyboard: presets and imported ones, each with a picture of its shape. Import a layout file here
 * (the core judges it first and a dialog lists what it can type), delete imported ones, search when the list is long.
 * Imported files are untrusted (decision 0007).
 */
class LayoutPickerActivity : Activity() {
    private lateinit var ui: Ui
    private lateinit var theme: Theme
    private lateinit var list: LinearLayout
    private var query = ""
    private val rows = ArrayList<Pair<String, View>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        theme = Prefs.theme(this)
        ui = Ui(this, theme)
        window.setBackgroundDrawable(ColorDrawable(theme.background))
        window.insetsController?.setSystemBarsAppearance(
            if (theme.dark) 0 else WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
        )
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.dp(14), ui.dp(10), ui.dp(14), ui.dp(28))
        }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(ui.text("Keyboards", 24f, theme.text, true), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(ui.button("Import") { pickFile() })
        col.addView(top, ui.lp(top = 6, bottom = 12))
        if (LayoutStore.all(this).size >= SEARCH_FROM) {
            col.addView(EditText(this).apply {
                hint = "Search keyboards"
                setTextColor(theme.text); setHintTextColor(theme.textDim)
                backgroundTintList = android.content.res.ColorStateList.valueOf(theme.accent)
                isSaveEnabled = false
                addTextChangedListener(object : TextWatcher {
                    override fun afterTextChanged(s: Editable?) { query = s?.toString().orEmpty().trim().lowercase(java.util.Locale.ROOT); applyQuery() }
                    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                })
            }, ui.lp(bottom = 10))
        }
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(list, ui.lp())
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            addView(col, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        })
        fill()
    }

    override fun onResume() {
        super.onResume()
        if (::list.isInitialized) fill() // a shape saved on the edit screen shows up, and the keyboard in use is marked
    }

    /** Searching only hides rows; engines and previews are built once per list change, not per keystroke. */
    private fun applyQuery() {
        for ((file, v) in rows) {
            v.visibility = if (query.isEmpty() || LayoutStore.title(this, file).lowercase(java.util.Locale.ROOT).contains(query)) View.VISIBLE else View.GONE
        }
    }

    private fun fill() {
        list.removeAllViews()
        rows.clear()
        val current = Prefs.layoutFile(this)
        val all = LayoutStore.all(this)
        val presets = all.filter { LayoutStore.isBundled(it) }
        val imported = all.filter { !LayoutStore.isBundled(it) }
        if (presets.isNotEmpty()) {
            list.addView(ui.section("Presets"), ui.lp(top = 4))
            presets.forEach { f -> val v = row(f, f == current); rows.add(f to v); list.addView(v, ui.lp(bottom = 8)) }
        }
        list.addView(ui.section("Mine and imported"), ui.lp(top = 12))
        if (imported.isEmpty()) {
            list.addView(
                ui.text("None yet. Make one with Edit shape on any keyboard, or import a layout file (up to ${LayoutStore.MAX_CUSTOM} in all).", 13f, theme.textDim),
                ui.lp(top = 2, side = 8),
            )
        }
        imported.forEach { f -> val v = row(f, f == current); rows.add(f to v); list.addView(v, ui.lp(bottom = 8)) }
        applyQuery()
    }

    private fun row(file: String, selected: Boolean): View {
        val engine = LayoutStore.engine(this, file)
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(theme.panel)
                cornerRadius = ui.dp(16).toFloat()
                setStroke(ui.dp(2), if (selected) theme.accent else android.graphics.Color.TRANSPARENT)
            }
            setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10))
            if (engine != null) setOnClickListener { Prefs.setLayoutFile(this@LayoutPickerActivity, file); finish() } // a broken file cannot be chosen
        }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(ShapePreview(this, engine, theme), LinearLayout.LayoutParams(ui.dp(64), ui.dp(64)).apply { marginEnd = ui.dp(12) })
        val detail = try {
            engine?.let { "%d keys · %.1f mm keys".format(java.util.Locale.ROOT, it.keys("base").size, it.keyDiameter("base")) } ?: "Cannot be loaded"
        } catch (e: Exception) { "Cannot be loaded" }
        head.addView(ui.labels(LayoutStore.title(this, file), if (selected) "In use · $detail" else detail), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(head)
        val maps = LayoutStore.mappings(this, file)
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun action(label: String, description: String = label, onClick: () -> Unit) =
            actions.addView(ui.button(label, onClick = onClick).apply { minWidth = 0; minimumWidth = 0; contentDescription = description }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = ui.dp(6) })
        if (engine != null) {
            action("Keys", "Edit keys") { startActivity(Intent(this, MappingActivity::class.java).putExtra(MappingActivity.EXTRA_LAYOUT, file)) }
            action("Shape", "Edit shape") { startActivity(Intent(this, LayoutEditActivity::class.java).putExtra(LayoutEditActivity.EXTRA_LAYOUT, file)) }
        }
        if (maps.size > 1) action("Mapping") { chooseMapping(file, maps) }
        if (!LayoutStore.isBundled(file)) action("Delete") { confirmDelete(file) }
        if (actions.childCount > 0) card.addView(actions, ui.lp(top = 8))
        return card
    }

    /** A second step: which mapping (what the keys type) this keyboard uses. The shape and the fit stay. */
    private fun chooseMapping(file: String, maps: List<uniffi.ergokey_ffi.MappingInfo>) {
        val current = LayoutStore.currentMapping(this, file)
        AlertDialog.Builder(this)
            .setTitle("What the keys type")
            .setSingleChoiceItems(maps.map { it.name }.toTypedArray(), maps.indexOfFirst { it.id == current?.id }) { d, i ->
                Prefs.setMapping(this, file, maps[i].id)
                d.dismiss()
                fill()
            }
            .setNegativeButton("Cancel", null)
            .create().also {
                it.show()
                it.window?.decorView?.filterTouchesWhenObscured = true
            }
    }

    private fun pickFile() {
        startActivityForResult(
            Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/json", "text/plain", "application/octet-stream")),
            REQUEST_IMPORT,
        )
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode != REQUEST_IMPORT || resultCode != RESULT_OK || uri == null) return
        importFrom(uri)
    }

    /** Read a chosen file off the main thread (a provider may be slow), then judge it on the main thread. */
    private fun importFrom(uri: Uri) {
        Toast.makeText(this, "Reading the file…", Toast.LENGTH_SHORT).show()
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
            info("This layout was refused", report.errors.take(3).joinToString("\n") { "• $it" }.take(600))
            return
        }
        val typed = if (report.enteredTexts.isEmpty()) {
            "No key types more than one character."
        } else {
            "These keys type more than one character:\n" +
                report.enteredTexts.take(20).joinToString("\n") { "• “$it”" } +
                if (report.enteredTexts.size > 20) "\n• and ${report.enteredTexts.size - 20} more" else ""
        }
        val name = report.name.ifBlank { "Unnamed layout" }
        val warn = if (report.warnings.isEmpty()) "" else "\n\n${report.warnings.size} warning(s), for example: ${report.warnings.first()}"
        val dialog = AlertDialog.Builder(this)
            .setTitle("Import “$name”?")
            .setMessage("$typed$warn\n\nA layout cannot send newlines after other text, and every file is checked again each time it loads.")
            .setPositiveButton("Import") { _, _ ->
                val saved = LayoutStore.saveNew(this, text)
                if (saved == null) {
                    info("Cannot import", "The layout could not be saved. You can keep up to ${LayoutStore.MAX_CUSTOM} keyboards of your own and imported ones; delete one first.")
                } else {
                    Prefs.setLayoutFile(this, saved)
                    Toast.makeText(this, "Imported and selected", Toast.LENGTH_SHORT).show()
                    fill()
                }
            }
            .setNegativeButton("Cancel", null)
            .create()
        dialog.show()
        dialog.window?.decorView?.filterTouchesWhenObscured = true // no tapping through an overlay
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus() // Cancel is the default
    }

    private fun confirmDelete(file: String) {
        AlertDialog.Builder(this)
            .setTitle("Delete ${LayoutStore.title(this, file)}?")
            .setMessage("Its saved fit goes with it.")
            .setPositiveButton("Delete") { _, _ ->
                Prefs.resetFit(this, file)
                Prefs.setMapping(this, file, "")
                if (Prefs.layoutFile(this) == file) Prefs.setLayoutFile(this, LayoutStore.BUNDLED[0])
                LayoutStore.delete(this, file)
                fill()
            }
            .setNegativeButton("Cancel", null)
            .create().also {
                it.show()
                it.window?.decorView?.filterTouchesWhenObscured = true
                it.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus()
            }
    }

    private fun info(title: String, message: String) {
        AlertDialog.Builder(this).setTitle(title).setMessage(message).setPositiveButton("OK", null).show()
    }

    private companion object {
        const val REQUEST_IMPORT = 41
        const val SEARCH_FROM = 5 // search appears when the list is long enough to need it
    }
}

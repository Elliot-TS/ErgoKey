package dev.ergokey

import android.app.Activity
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.ViewGroup
import android.view.WindowInsetsController
import android.widget.LinearLayout
import android.widget.ScrollView

/** What the app promises about privacy, and the licences of what it contains. Plain text, no network, nothing to enter. */
class AboutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val theme = Prefs.theme(this)
        val ui = Ui(this, theme)
        window.setBackgroundDrawable(ColorDrawable(theme.background))
        window.insetsController?.setSystemBarsAppearance(
            if (theme.dark) 0 else WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
        )
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.dp(14), ui.dp(10), ui.dp(14), ui.dp(28)) }
        col.addView(ui.text("Privacy and licences", 24f, theme.text, true).apply { isAccessibilityHeading = true }, ui.lp(top = 6, bottom = 12))

        val version = try { packageManager.getPackageInfo(packageName, 0).let { "Version ${it.versionName} (${it.longVersionCode})" } } catch (e: Exception) { "" }
        if (version.isNotEmpty()) col.addView(ui.text(version, 13f, theme.textDim), ui.lp(bottom = 8))
        col.addView(ui.section("What ErgoKey does with what you type"), ui.lp())
        val privacy = ui.card()
        for (line in listOf(
            "It has no network access. The app does not ask Android for the internet permission, so it cannot send anything anywhere.",
            "It stores no typed text and writes no keystrokes to any log. There is no recording feature. The one list it keeps is your personal dictionary: words you taught it, kept on this phone only, shown in the app where you can remove them.",
            "Password fields, and fields it cannot recognise, get no suggestions, no word swiping, no key highlights and no preview.",
            "It reads only a character or two before the cursor, to place spaces and combine accents, and never keeps what it read.",
            "Your keyboard shape, fit, mappings and settings stay on this phone and are left out of backups.",
            "Layout and mapping files you import are checked first: limited in size, with no hidden characters, and no key can type a newline after other text.",
        )) privacy.addView(ui.text("\u2022  $line", 14f, theme.text), ui.lp(bottom = 8))
        col.addView(privacy, ui.lp(bottom = 16))

        col.addView(ui.section("Licences"), ui.lp())
        val lic = ui.card()
        fun item(title: String, body: String) {
            lic.addView(ui.text(title, 15f, theme.text, true), ui.lp(top = 6))
            lic.addView(ui.text(body, 13f, theme.textDim), ui.lp(top = 2, bottom = 6))
        }
        item("ErgoKey", "Free software under the GNU General Public License, version 3. The source is at github.com/Elliot-TS/ErgoKey.")
        item("Word list", "Word frequencies come from the wordfreq project by Robyn Speer (github.com/rspeer/wordfreq). The data is licensed CC BY-SA 4.0; the list in this app is derived from it and is shared under the same licence, creativecommons.org/licenses/by-sa/4.0. Changes: the 40,000 most common words, limited to plain lowercase letters with one inner apostrophe, with web junk removed.")
        item("UniFFI", "Mozilla\u2019s binding generator, Mozilla Public License 2.0.")
        item("JNA", "Java Native Access, Apache License 2.0 (also available under LGPL 2.1).")
        item("Rust libraries", "serde, serde_json and thiserror are used by the core, each under MIT or Apache License 2.0. The full list of Rust crates is in core/Cargo.lock in the source.")
        col.addView(lic, ui.lp())
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            addView(col, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        })
    }
}

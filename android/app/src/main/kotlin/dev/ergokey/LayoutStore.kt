package dev.ergokey

import android.content.Context
import java.io.File
import java.io.InputStream
import uniffi.ergokey_ffi.inspectLayout

/**
 * The layouts the keyboard can use: two bundled ones and up to [MAX_CUSTOM] imported ones.
 *
 * Imported files are never opened by a name the user or the file chose: they are saved under
 * names this class generates (`custom-1.json` to `custom-8.json`) in the app's private storage,
 * and only those names are ever read back. Every file, bundled or imported, is parsed again by the
 * core's hardened parser (size, key count, text length and character rules) when it is loaded.
 */
object LayoutStore {
    val BUNDLED = listOf("QWERTY.json", "12-key.json")
    const val MAX_CUSTOM = 8
    /** Same limit as the core's `MAX_FILE_BYTES`; the core enforces it again. */
    const val MAX_BYTES = 256 * 1024

    private val CUSTOM = Regex("custom-[1-8]\\.json")
    private val SHORT = mapOf("QWERTY.json" to "Q", "12-key.json" to "12")
    private val TITLE = mapOf("QWERTY.json" to "QWERTY (with numbers layer)", "12-key.json" to "12 keys")

    private fun dir(context: Context) = File(context.filesDir, "layouts")
    private fun file(context: Context, name: String) = File(dir(context), name)

    fun isBundled(name: String) = name in BUNDLED

    /** Whether a name is one this store hands out and, for imported ones, the file is there. */
    fun isKnown(context: Context, name: String) =
        isBundled(name) || (CUSTOM.matches(name) && file(context, name).isFile)

    /** Every usable layout, bundled first. */
    fun all(context: Context): List<String> =
        BUNDLED + (1..MAX_CUSTOM).map { "custom-$it.json" }.filter { file(context, it).isFile }

    /** The text of a layout, or null if the name is unknown or the file is too big. */
    fun read(context: Context, name: String): String? {
        if (!isKnown(context, name)) return null
        return if (isBundled(name)) {
            context.assets.open(name).use { readBounded(it) }
        } else {
            file(context, name).inputStream().use { readBounded(it) }
        }
    }

    /** At most [MAX_BYTES] bytes of UTF-8 text; null when the stream holds more. */
    fun readBounded(stream: InputStream): String? {
        val bytes = stream.readNBytes(MAX_BYTES + 1)
        return if (bytes.size > MAX_BYTES) null else String(bytes, Charsets.UTF_8)
    }

    fun title(context: Context, name: String): String {
        TITLE[name]?.let { return it }
        val n = read(context, name)?.let { inspectLayout(it).name }.orEmpty()
        return if (n.isNotBlank()) "$n (imported)" else "Imported layout"
    }

    /** The few characters on the keyboard's layout button. */
    fun shortLabel(context: Context, name: String): String {
        SHORT[name]?.let { return it }
        val n = read(context, name)?.let { inspectLayout(it).name }.orEmpty().trim()
        return if (n.isNotEmpty()) n.take(2).uppercase() else "★"
    }

    /** Save a layout the core has already accepted under a fresh generated name; null if all slots are used. */
    fun saveNew(context: Context, text: String): String? {
        val d = dir(context)
        d.mkdirs()
        val name = (1..MAX_CUSTOM).map { "custom-$it.json" }.firstOrNull { !file(context, it).exists() } ?: return null
        val tmp = File(d, "$name.tmp")
        tmp.writeText(text, Charsets.UTF_8)
        return if (tmp.renameTo(file(context, name))) name else null.also { tmp.delete() }
    }

    fun delete(context: Context, name: String) {
        if (CUSTOM.matches(name)) file(context, name).delete()
    }
}

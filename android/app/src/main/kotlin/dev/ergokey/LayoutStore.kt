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
        return try {
            if (isBundled(name)) context.assets.open(name).use { readBounded(it) }
            else file(context, name).inputStream().use { readBounded(it) }
        } catch (e: java.io.IOException) {
            null
        }
    }

    /** An engine for a layout with the chosen mapping (the file's default if that is gone); throws if the layout is unusable. */
    fun newEngine(context: Context, name: String, words: uniffi.ergokey_ffi.Words?): uniffi.ergokey_ffi.Engine {
        val text = read(context, name) ?: error("unknown or oversize layout")
        val id = Prefs.mapping(context, name)
        if (id.isNotEmpty()) {
            try { return uniffi.ergokey_ffi.Engine.withMapping(text, id, words) } catch (e: Exception) { /* fall back to the default */ }
        }
        return uniffi.ergokey_ffi.Engine(text, words)
    }

    private class Maps(val stamp: Long, val list: List<uniffi.ergokey_ffi.MappingInfo>, val default: String)
    private val mapsCache = HashMap<String, Maps>()

    /** Mappings and default of a layout, parsed once per file version (the picker and main screen ask often); never throws. */
    private fun maps(context: Context, name: String): Maps {
        val stamp = try { file(context, name).lastModified() } catch (e: Exception) { 0L }
        synchronized(mapsCache) { mapsCache[name]?.takeIf { it.stamp == stamp }?.let { return it } }
        val m = try {
            val r = read(context, name)?.let { inspectLayout(it) }
            Maps(stamp, r?.mappings.orEmpty(), r?.defaultMapping.orEmpty())
        } catch (e: Exception) {
            Maps(stamp, emptyList(), "")
        }
        synchronized(mapsCache) { mapsCache[name] = m }
        return m
    }

    /** The mappings a layout offers. */
    fun mappings(context: Context, name: String): List<uniffi.ergokey_ffi.MappingInfo> = maps(context, name).list

    /** The mapping in use: the chosen one if the file offers it, else the file's default. */
    fun currentMapping(context: Context, name: String): uniffi.ergokey_ffi.MappingInfo? {
        val m = maps(context, name)
        val id = Prefs.mapping(context, name)
        return m.list.firstOrNull { it.id == id } ?: m.list.firstOrNull { it.id == m.default } ?: m.list.firstOrNull()
    }

    /** An engine for a layout without a word list (previews, the fit screen); null if it cannot be loaded. */
    fun engine(context: Context, name: String): uniffi.ergokey_ffi.Engine? = try {
        newEngine(context, name, null)
    } catch (e: Exception) {
        null
    }

    /** At most [MAX_BYTES] bytes of UTF-8 text; null when the stream holds more. */
    fun readBounded(stream: InputStream): String? {
        // Not readNBytes(int): that is API 33 and the minimum is 30.
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (out.size() <= MAX_BYTES) {
            val n = stream.read(buf, 0, minOf(buf.size, MAX_BYTES + 1 - out.size()))
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return if (out.size() > MAX_BYTES) null else String(out.toByteArray(), Charsets.UTF_8)
    }

    private class Meta(val stamp: Long, val title: String, val short: String)
    private val metaCache = HashMap<String, Meta>()

    /** Title and button label of an imported layout, parsed once per file version; never throws. */
    private fun meta(context: Context, name: String): Meta {
        val stamp = try { file(context, name).lastModified() } catch (e: Exception) { 0L }
        synchronized(metaCache) {
            metaCache[name]?.takeIf { it.stamp == stamp }?.let { return it }
        }
        val n = try {
            read(context, name)?.let { inspectLayout(it).name }.orEmpty().trim()
        } catch (e: Exception) {
            ""
        }
        val m = Meta(
            stamp,
            if (n.isNotEmpty()) "$n (imported)" else "Imported layout",
            if (n.isNotEmpty()) String(Character.toChars(n.codePointAt(0))).uppercase(java.util.Locale.ROOT) else "\u2605",
        )
        synchronized(metaCache) { metaCache[name] = m }
        return m
    }

    fun title(context: Context, name: String): String = TITLE[name] ?: meta(context, name).title

    /** The few characters on the keyboard's layout button. */
    fun shortLabel(context: Context, name: String): String = SHORT[name] ?: meta(context, name).short

    /** Save a layout the core has already accepted under a fresh generated name; null if all slots are used. */
    fun saveNew(context: Context, text: String): String? {
        val d = dir(context)
        d.mkdirs()
        d.listFiles { f -> f.name.endsWith(".tmp") }?.forEach { it.delete() }
        val name = (1..MAX_CUSTOM).map { "custom-$it.json" }.firstOrNull { !file(context, it).exists() } ?: return null
        Prefs.setMapping(context, name, "")
        Prefs.resetFit(context, name) // a new file never inherits the fit of an earlier one in its slot
        val tmp = File(d, "$name.tmp")
        return try {
            tmp.outputStream().use { out ->
                out.write(text.toByteArray(Charsets.UTF_8))
                out.fd.sync()
            }
            if (tmp.renameTo(file(context, name))) name else null.also { tmp.delete() }
        } catch (e: Exception) {
            tmp.delete()
            null
        }
    }

    fun delete(context: Context, name: String) {
        if (CUSTOM.matches(name)) file(context, name).delete()
    }
}

package dev.ergokey

import android.content.Context
import uniffi.ergokey_ffi.Words
import java.io.File

/**
 * The words the person taught the keyboard (decision 0011). One lowercase word per line in a private file of the
 * app: never sent anywhere (the app has no network permission), left out of backups, shown and editable in the app.
 * The core checks every word again before it reaches the decoder.
 */
object PersonalDictionary {
    const val MAX_WORDS = 2000
    private const val FILE = "personal_words.txt"

    private fun file(context: Context) = File(context.filesDir, FILE)

    /** The words, in the order they were added. */
    @Synchronized
    fun words(context: Context): List<String> = try {
        val f = file(context)
        if (f.length() > 100_000) emptyList() else if (f.exists()) f.readLines().map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(MAX_WORDS) else emptyList()
    } catch (e: Exception) {
        emptyList()
    }

    /** Writes to a temporary file and renames it, so a failure never leaves half a list. False if it could not. */
    private fun save(context: Context, list: List<String>): Boolean = try {
        val tmp = File(context.filesDir, "$FILE.tmp")
        tmp.writeText(list.joinToString("\n", postfix = if (list.isEmpty()) "" else "\n"))
        tmp.renameTo(file(context))
    } catch (e: Exception) {
        false
    }

    /** Adds a word if the core accepts it and there is room. True if it is now in the list. */
    @Synchronized
    fun add(context: Context, words: Words, word: String): Boolean {
        val w = word.trim()
        if (!words.canKeep(w)) return false
        val list = words(context)
        if (w in list) return true
        if (list.size >= MAX_WORDS) return false
        if (!save(context, list + w)) return false
        load(context, words)
        return true
    }

    @Synchronized
    fun remove(context: Context, words: Words?, word: String) {
        save(context, words(context) - word)
        if (words != null) load(context, words)
    }

    @Synchronized
    fun clear(context: Context, words: Words?) {
        file(context).delete()
        if (words != null) load(context, words)
    }

    /** Changes when the file changes, so the keyboard can pick up edits made in the app. */
    fun stamp(context: Context): Long = file(context).let { if (it.exists()) it.lastModified() * 31 + it.length() else 0L }

    /** Hands the words to the decoder's word list. */
    @Synchronized
    fun load(context: Context, words: Words) = words.setPersonal(words(context).joinToString("\n"))
}

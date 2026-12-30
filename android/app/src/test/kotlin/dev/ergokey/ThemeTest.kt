package dev.ergokey

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeTest {
    private fun lum(c: Int): Double {
        fun ch(v: Int): Double { val s = v / 255.0; return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4) }
        return 0.2126 * ch((c shr 16) and 255) + 0.7152 * ch((c shr 8) and 255) + 0.0722 * ch(c and 255)
    }
    private fun contrast(a: Int, b: Int): Double {
        val (hi, lo) = lum(a).let { x -> lum(b).let { y -> maxOf(x, y) to minOf(x, y) } }
        return (hi + 0.05) / (lo + 0.05)
    }

    @Test fun idsAreUniqueAndNeverSystem() {
        val ids = Themes.all.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(Themes.SYSTEM !in ids)
    }

    @Test fun unknownIdsGiveMidnight() {
        assertEquals("midnight", Themes.byId(null).id)
        assertEquals("midnight", Themes.byId("nonsense").id)
        assertEquals("sand", Themes.byId("sand").id)
    }

    @Test fun everyThemeIsReadable() {
        for (t in Themes.all) {
            assertTrue("${t.id} key text", contrast(t.keyText, t.key) >= 7.0)
            assertTrue("${t.id} letter hints", contrast(t.hintLetter, t.key) >= 4.5)
            assertTrue("${t.id} symbol hints", contrast(t.hintSymbol, t.key) >= 3.0)
            assertTrue("${t.id} chip text", contrast(t.chipText, t.chip) >= 4.5)
            assertTrue("${t.id} bubble text", contrast(t.bubbleText, t.bubble) >= 7.0)
            assertTrue("${t.id} settings text", contrast(t.text, t.panel) >= 7.0)
            assertTrue("${t.id} dim text", contrast(t.textDim, t.panel) >= 4.5)
            assertTrue("${t.id} key stands out", contrast(t.key, t.background) >= 1.1)
        }
    }
}

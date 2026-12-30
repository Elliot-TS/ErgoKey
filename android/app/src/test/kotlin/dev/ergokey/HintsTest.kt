package dev.ergokey

import org.junit.Assert.assertEquals
import org.junit.Test

class HintsTest {
    private fun near(a: Float, b: Float) = assertEquals(a, b, 1e-5f)

    @Test fun rightIsRightAndUpIsUpOnTheScreen() {
        val r = Hints.direction(0.0, false)
        near(1f, r.first); near(0f, r.second)
        val u = Hints.direction(90.0, false)
        near(0f, u.first); near(-1f, u.second) // screen y points down, so up is negative
    }

    @Test fun leftHandedFlipsOnlyX() {
        val r = Hints.direction(30.0, false)
        val l = Hints.direction(30.0, true)
        near(-r.first, l.first); near(r.second, l.second)
    }

    @Test fun shortenCountsCodePoints() {
        assertEquals("abc", Hints.shorten("abc"))
        assertEquals("ab\u2026", Hints.shorten("abcd"))
        val smile = String(Character.toChars(0x1F600))
        assertEquals(smile + smile + "\u2026", Hints.shorten(smile + smile + smile + smile))
    }
}

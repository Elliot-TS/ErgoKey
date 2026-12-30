package dev.ergokey

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FanTest {
    private fun fan(n: Int, base: Double = 90.0, kids: Int = 0): Fan {
        val items = (0 until n).map { i ->
            FanItem("w$i", children = (0 until kids).map { FanItem("c$i$it") })
        }
        return Fan(items, 500f, 500f, 10f, base)
    }

    @Test fun normWrapsIntoHalfOpenRange() {
        assertEquals(180.0, FanGeometry.norm(-180.0), 1e-9)
        assertEquals(-170.0, FanGeometry.norm(190.0), 1e-9)
        assertEquals(10.0, FanGeometry.norm(370.0), 1e-9)
        assertEquals(20.0, FanGeometry.gap(350.0, 10.0), 1e-9)
    }

    @Test fun spreadIsCentredAndEvenlySpaced() {
        val c = FanGeometry.spread(3, 90.0, 90.0)
        assertEquals(60.0, c[0], 1e-9); assertEquals(90.0, c[1], 1e-9); assertEquals(120.0, c[2], 1e-9)
        assertEquals(90.0, FanGeometry.spread(1, 90.0, 150.0)[0], 1e-9)
    }

    @Test fun middleOutPutsTheBestInTheMiddle() {
        val three = FanGeometry.middleOut(listOf("a", "b", "c"))
        assertEquals("a", three[1])
        assertEquals(setOf("a", "b", "c"), three.toSet())
        val five = FanGeometry.middleOut(listOf(1, 2, 3, 4, 5))
        assertEquals(1, five[2])
        assertEquals(setOf(1, 2, 3, 4, 5), five.toSet())
    }

    @Test fun insideTheDeadZoneNothingIsChosen() {
        val f = fan(3)
        f.update(500f, 495f)
        assertNull(f.chosen())
    }

    @Test fun movingTowardAnItemChoosesIt() {
        val f = fan(3, base = 90.0)
        f.update(500f, 500f - 130f) // straight up: the middle item
        assertEquals("w1", f.chosen()?.label)
        val left = fan(3, base = 90.0)
        left.update(500f - 120f, 500f - 70f) // up and to the left: angle about 150, past the left end
        assertTrue(left.chosen() == null || left.chosen()?.label == "w2")
    }

    @Test fun farPastTheEndsChoosesNothing() {
        val f = fan(3, base = 90.0)
        f.update(500f, 500f + 130f) // straight down, 180 degrees from the middle
        assertNull(f.chosen())
    }

    @Test fun theSecondRingPicksAChildOutAlonePicksTheItem() {
        val f = fan(3, base = 90.0, kids = 2)
        assertEquals(f.itemX(0), f.itemCentre(0).first, 0f)
        f.update(500f, 500f - 140f) // ring one, middle item
        assertEquals("w1", f.chosen()?.label)
        f.update(500f, 500f - 330f) // far out, same direction: children centred on the item, two kids split it
        assertTrue(f.chosen()?.label?.startsWith("c1") == true)
        val noKids = fan(3, base = 90.0)
        noKids.update(500f, 500f - 140f)
        noKids.update(500f, 500f - 330f)
        assertEquals("w1", noKids.chosen()?.label)
    }

    @Test fun updateReportsOnlyRealChanges() {
        val f = fan(3)
        assertEquals(true, f.update(500f, 360f))
        assertEquals(false, f.update(501f, 359f))
    }

    @Test fun facingTurnsAwayFromAnEdge() {
        // A fan facing straight down from the bottom edge must turn until it is inside a 1000x1000 view.
        val out = { x: Float, y: Float -> maxOf(0f, -x) + maxOf(0f, x - 1000f) + maxOf(0f, -y) + maxOf(0f, y - 1000f) }
        val f = Fan.facing(-90.0, { b -> Fan(listOf(FanItem("a"), FanItem("b"), FanItem("c")), 500f, 900f, 10f, b) }, out)
        for (i in f.items.indices) assertEquals(0f, out(f.itemX(i), f.itemY(i)), 0.001f)
    }

    @Test fun whenNothingFitsTheLeastOverflowWins() {
        // A strip 20 px tall: every facing overflows; the one chosen must not be worse than facing straight up.
        val out = { x: Float, y: Float -> maxOf(0f, -x) + maxOf(0f, x - 1000f) + maxOf(0f, -y) + maxOf(0f, y - 20f) }
        fun total(f: Fan) = f.items.indices.sumOf { i -> f.itemCentre(i).let { out(it.first, it.second).toDouble() } }
        val chosen = Fan.facing(90.0, { b -> Fan(listOf(FanItem("a"), FanItem("b"), FanItem("c")), 500f, 10f, 10f, b) }, out)
        val up = Fan(listOf(FanItem("a"), FanItem("b"), FanItem("c")), 500f, 10f, 10f, 90.0)
        assertTrue(total(chosen) <= total(up))
    }
}

package dev.ergokey

import org.junit.Assert.assertEquals
import org.junit.Test

/** The point of the keyboard under the fingers is the pivot of a two-finger turn, so both fingers stay locked to it. */
class FitGestureTest {
    private fun toDevice(scale: Double, rot: Double, ox: Double, oy: Double, x: Double, y: Double): Pair<Double, Double> {
        val th = Math.toRadians(rot)
        return Pair(scale * (Math.cos(th) * x - Math.sin(th) * y) + ox, scale * (Math.sin(th) * x + Math.cos(th) * y) + oy)
    }

    @Test fun anchorPointUnderInvertsTheFit() {
        for ((s, r) in listOf(1.0 to 0.0, 1.4 to 33.0, 0.7 to -61.0, 2.0 to 89.0)) {
            val (px, py) = Pair(12.5, -7.25)
            val d = toDevice(s, r, 20.0, -30.0, px, py)
            val back = FitMath.anchorPointUnder(s, r, 20.0, -30.0, d.first, d.second)
            assertEquals(px, back.first, 1e-9)
            assertEquals(py, back.second, 1e-9)
        }
    }

    /** Scale and turn about that point, then follow the middle: both fingers land on their new positions. */
    @Test fun twoFingersStayOnTheirPoints() {
        val s = 1.2; val r = 15.0; val ox = 20.0; val oy = 30.0
        val a = Pair(10.0, 12.0); val b = Pair(40.0, 5.0) // keyboard points under the fingers
        val da = toDevice(s, r, ox, oy, a.first, a.second); val db = toDevice(s, r, ox, oy, b.first, b.second)
        val mx = (da.first + db.first) / 2; val my = (da.second + db.second) / 2
        val k = 1.3; val turn = 25.0
        val p = FitMath.anchorPointUnder(s, r, ox, oy, mx, my)
        // scale and turn about p keeping p where it is on the device, then move the middle by (7, -4)
        val s2 = s * k; val r2 = r + turn
        val before = toDevice(s, r, ox, oy, p.first, p.second)
        val after = toDevice(s2, r2, ox, oy, p.first, p.second)
        val ox2 = ox + before.first - after.first + 7.0; val oy2 = oy + before.second - after.second - 4.0
        val ra = toDevice(s2, r2, ox2, oy2, a.first, a.second); val rb = toDevice(s2, r2, ox2, oy2, b.first, b.second)
        // The fingers' vector scaled by k and turned by `turn`, their middle moved by (7, -4).
        val v0 = Pair(db.first - da.first, db.second - da.second)
        val t = Math.toRadians(turn)
        val v1 = Pair(k * (Math.cos(t) * v0.first - Math.sin(t) * v0.second), k * (Math.sin(t) * v0.first + Math.cos(t) * v0.second))
        assertEquals(mx + 7.0 - v1.first / 2, ra.first, 1e-9); assertEquals(my - 4.0 - v1.second / 2, ra.second, 1e-9)
        assertEquals(mx + 7.0 + v1.first / 2, rb.first, 1e-9); assertEquals(my - 4.0 + v1.second / 2, rb.second, 1e-9)
    }
}

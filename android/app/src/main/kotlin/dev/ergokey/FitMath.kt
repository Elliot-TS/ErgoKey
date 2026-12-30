package dev.ergokey

/** Plain maths for the fit gestures, apart from the view so it can be tested. */
object FitMath {
    /**
     * The anchor-frame point that a fit `d = scale * R(rotationDeg) * r + offset` puts at the device point `(dx, dy)`
     * (millimetres): `r = R(-rotation) * (d - offset) / scale`.
     */
    fun anchorPointUnder(scale: Double, rotationDeg: Double, offsetX: Double, offsetY: Double, dx: Double, dy: Double): Pair<Double, Double> {
        val th = Math.toRadians(rotationDeg)
        val x = dx - offsetX
        val y = dy - offsetY
        return Pair((Math.cos(th) * x + Math.sin(th) * y) / scale, (-Math.sin(th) * x + Math.cos(th) * y) / scale)
    }
}

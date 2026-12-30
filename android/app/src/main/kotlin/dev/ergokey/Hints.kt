package dev.ergokey

/** Small pure helpers for drawing dart hints, kept apart from the view so they can be unit tested. */
object Hints {
    /**
     * The unit direction on screen of a dart. Layout angles run counter-clockwise from the right
     * with y up; the screen's y points down; mirroring for the left hand turns a into 180 - a, and the fit's rotation is added after.
     */
    fun direction(angleDegrees: Double, leftHanded: Boolean, rotationDegrees: Double = 0.0): Pair<Float, Float> {
        // Mirror first (180 - a), then turn with the keyboard, as the fit does.
        val a = Math.toRadians((if (leftHanded) 180.0 - angleDegrees else angleDegrees) + rotationDegrees)
        return Pair(Math.cos(a).toFloat(), (-Math.sin(a)).toFloat())
    }

    /** At most three characters (counted as whole code points), with an ellipsis when cut. */
    fun shorten(label: String): String {
        val n = label.codePointCount(0, label.length)
        if (n <= 3) return label
        return label.substring(0, label.offsetByCodePoints(0, 2)) + "\u2026"
    }
}

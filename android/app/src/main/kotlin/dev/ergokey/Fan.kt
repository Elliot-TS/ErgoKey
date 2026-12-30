package dev.ergokey

/**
 * The fan: a partial pie that opens at a key or at the end of a swipe, on the side away from the thumb,
 * so nothing above the keyboard is needed. Move the finger toward an item and lift to choose it. A second
 * ring opens beyond an item that has children: out and then sideways picks a child, out alone picks the item.
 *
 * Angles are degrees, counter-clockwise from the right, with y up (like the layouts). This class never touches
 * Android types so the geometry can be unit tested.
 */
class FanItem(
    val label: String,
    /** What is chosen when it differs from the label (a long word is shown shortened). */
    val value: String = label,
    val children: List<FanItem> = emptyList(),
    val marked: Boolean = false,
    val action: () -> Unit = {},
)

object FanGeometry {
    /** An angle brought into (-180, 180]. */
    fun norm(a: Double): Double {
        var x = a % 360.0
        if (x > 180.0) x -= 360.0 else if (x <= -180.0) x += 360.0
        return x
    }

    fun gap(a: Double, b: Double) = Math.abs(norm(a - b))

    /** How much of the circle [n] items use: a fixed slice each, within limits. */
    fun spanFor(n: Int, perItem: Double, max: Double): Double = minOf(max, perItem * maxOf(n, 2))

    /** Centre angles of [n] equal wedges spread over [span] around [base]. */
    fun spread(n: Int, base: Double, span: Double): DoubleArray {
        if (n <= 0) return DoubleArray(0)
        if (n == 1) return doubleArrayOf(base)
        val w = span / n
        return DoubleArray(n) { base - span / 2 + w * (it + 0.5) }
    }

    /** The wedge nearest [angle], or -1 when it is more than [slack] degrees past the end of the fan. */
    fun nearest(angle: Double, centres: DoubleArray, wedge: Double, slack: Double = 12.0): Int {
        var best = -1
        var bestGap = Double.MAX_VALUE
        for (i in centres.indices) {
            val g = gap(angle, centres[i])
            if (g < bestGap) { bestGap = g; best = i }
        }
        return if (best >= 0 && bestGap <= wedge / 2 + slack) best else -1
    }

    /** Put the first item in the middle and the rest alternately to each side. */
    fun <T> middleOut(list: List<T>): List<T> {
        if (list.size < 3) return list
        val out = arrayOfNulls<Any>(list.size)
        val mid = (list.size - 1) / 2
        out[mid] = list[0]
        var left = mid - 1
        var right = mid + 1
        for (i in 1 until list.size) {
            if (i % 2 == 1 && right < list.size || left < 0) out[right++] = list[i] else out[left--] = list[i]
        }
        @Suppress("UNCHECKED_CAST")
        return out.toList() as List<T>
    }
}

class Fan(
    val items: List<FanItem>,
    val cx: Float,
    val cy: Float,
    /** Pixels per millimetre: the fan is sized in real millimetres. */
    private val mm: Float,
    /** Direction the middle of the fan faces, in degrees. */
    val base: Double,
) {
    val inner = 7f * mm
    private val split = 27f * mm
    private val ringR = 19f * mm
    private val stagger = 8f * mm
    private val childR = 37f * mm

    val span = FanGeometry.spanFor(items.size, 34.0, 150.0)
    val wedge = span / maxOf(items.size, 2)
    val centres = FanGeometry.spread(items.size, base, span)

    var parent = -1
        private set
    var child = -1
        private set

    // Positions are worked out once, so drawing a frame allocates nothing.
    private val ix = FloatArray(items.size)
    private val iy = FloatArray(items.size)
    private val ir = FloatArray(items.size)
    private val kr: Array<FloatArray>
    private val kx: Array<FloatArray>
    private val ky: Array<FloatArray>

    init {
        for (i in items.indices) {
            val r = ringR + if (items.size > 2 && i % 2 == 1) stagger else 0f
            ir[i] = r
            ix[i] = px(centres[i], r); iy[i] = py(centres[i], r)
        }
        kx = Array(items.size) { p -> FloatArray(items[p].children.size) }
        ky = Array(items.size) { p -> FloatArray(items[p].children.size) }
        kr = Array(items.size) { p -> FloatArray(items[p].children.size) }
        for (p in items.indices) {
            val cc = childCentres(p)
            for (j in cc.indices) {
                val r = childR + if (cc.size > 2 && j % 2 == 1) stagger else 0f
                kr[p][j] = r
                kx[p][j] = px(cc[j], r); ky[p][j] = py(cc[j], r)
            }
        }
    }

    private fun px(angle: Double, r: Float) = cx + (r * Math.cos(Math.toRadians(angle))).toFloat()
    private fun py(angle: Double, r: Float) = cy - (r * Math.sin(Math.toRadians(angle))).toFloat()

    private fun childCentres(p: Int): DoubleArray {
        val m = items[p].children.size
        return FanGeometry.spread(m, centres[p], FanGeometry.spanFor(m, 34.0, 120.0))
    }

    /** Move the finger; true when the selection changed. */
    fun update(x: Float, y: Float): Boolean {
        val dx = x - cx
        val dy = y - cy
        val dist = Math.hypot(dx.toDouble(), dy.toDouble())
        val oldP = parent
        val oldC = child
        if (dist < inner) {
            parent = -1; child = -1
        } else {
            val angle = Math.toDegrees(Math.atan2(-dy.toDouble(), dx.toDouble()))
            if (dist < split || parent < 0) {
                parent = FanGeometry.nearest(angle, centres, wedge)
                child = -1
            } else if (items[parent].children.isNotEmpty()) {
                val cc = childCentres(parent)
                child = FanGeometry.nearest(angle, cc, FanGeometry.spanFor(cc.size, 34.0, 120.0) / maxOf(cc.size, 2))
            }
        }
        return parent != oldP || child != oldC
    }

    /** The item that lifting now would choose, or null (nothing selected). */
    fun chosen(): FanItem? = when {
        parent < 0 -> null
        child >= 0 -> items[parent].children[child]
        else -> items[parent]
    }

    /** Where item [i] is drawn, in pixels. Neighbours alternate between two radii so wide labels do not collide. */
    fun itemX(i: Int) = ix[i]
    fun itemY(i: Int) = iy[i]
    fun childX(p: Int, j: Int) = kx[p][j]
    fun childY(p: Int, j: Int) = ky[p][j]
    /** Radius and angle of an item's label, and the angular width of a petal, for drawing the pie. */
    fun itemRadius(i: Int) = ir[i]
    fun childRadius(p: Int, j: Int) = kr[p][j]
    fun childAngle(p: Int, j: Int) = childCentres(p)[j]
    fun childWedge(p: Int): Double { val m = items[p].children.size; return FanGeometry.spanFor(m, 34.0, 120.0) / maxOf(m, 2) }
    val split_ get() = split

    fun itemCentre(i: Int): Pair<Float, Float> = Pair(ix[i], iy[i])

    companion object {
        /**
         * Choose the facing so the whole fan stays inside the view: start away from the thumb's corner and turn
         * in steps. [overflow] says how far (in pixels, 0 when inside) a label centre lies outside the view; the
         * first facing with no overflow wins, otherwise the one with the least total (second-ring items count half).
         */
        fun facing(awayFromAnchor: Double, build: (Double) -> Fan, overflow: (Float, Float) -> Float): Fan {
            var best: Fan? = null
            var bestCost = Float.MAX_VALUE
            for (off in listOf(0.0, 15.0, -15.0, 30.0, -30.0, 45.0, -45.0, 60.0, -60.0, 75.0, -75.0, 90.0, -90.0, 120.0, -120.0, 150.0, -150.0, 180.0)) {
                val f = build(FanGeometry.norm(awayFromAnchor + off))
                var cost = 0f
                for (i in f.items.indices) {
                    cost += overflow(f.itemX(i), f.itemY(i))
                    // The second ring matters too, though a little less: it only opens on demand.
                    for (j in f.items[i].children.indices) cost += 0.5f * overflow(f.childX(i, j), f.childY(i, j))
                }
                if (cost == 0f) return f
                if (cost < bestCost) { bestCost = cost; best = f }
            }
            return best ?: build(awayFromAnchor)
        }
    }
}

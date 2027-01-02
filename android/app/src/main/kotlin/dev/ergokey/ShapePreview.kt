package dev.ergokey

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import uniffi.ergokey_ffi.Engine

/** A small picture of a keyboard's shape: one dot per key of the base page, scaled to fit. */
class ShapePreview(context: Context, engine: Engine?, private val theme: Theme) : View(context) {
    private val pts: List<Pair<Double, Double>>
    private val radius: Double
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        val keys = try { engine?.keys("base") } catch (e: Exception) { null }.orEmpty()
        pts = keys.map { it.x to it.y }
        radius = try { (engine?.keyDiameter("base") ?: 6.0) / 2 } catch (e: Exception) { 3.0 }
    }

    override fun onDraw(canvas: Canvas) {
        if (pts.isEmpty()) return
        val x0 = pts.minOf { it.first } - radius; val x1 = pts.maxOf { it.first } + radius
        val y0 = pts.minOf { it.second } - radius; val y1 = pts.maxOf { it.second } + radius
        val pad = width * 0.06f
        val s = minOf((width - 2 * pad) / (x1 - x0), (height - 2 * pad) / (y1 - y0)).toFloat()
        val ox = (width - (x1 - x0).toFloat() * s) / 2
        val oy = (height - (y1 - y0).toFloat() * s) / 2
        dot.color = theme.keyRim
        for ((x, y) in pts) canvas.drawCircle(ox + ((x - x0) * s).toFloat(), oy + ((y1 - y) * s).toFloat(), (radius * s * 0.92).toFloat(), dot)
    }
}

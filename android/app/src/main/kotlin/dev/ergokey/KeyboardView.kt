package dev.ergokey

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.SparseArray
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import uniffi.ergokey_ffi.Engine
import uniffi.ergokey_ffi.KeyView
import uniffi.ergokey_ffi.Output

/**
 * Draws the keys of the active layer and turns each touch into a core call.
 *
 * Layout millimetres map to pixels anchored at the bottom-right of the area above the
 * navigation bar, as the layout format specifies: px = W - (screenWidth - x) * scale, where
 * the scale makes the real screen width equal `screenWidthMm`. y is measured up from the
 * bottom of that area, so keys keep the height above the bottom that the layout gives them.
 * Every finger is tracked on its own, so fast typing with overlapping touches works.
 */
@SuppressLint("ViewConstructor")
class KeyboardView(
    context: Context,
    private val engine: Engine,
    screenWidthMm: Float,
    private val emit: (Output) -> Unit,
) : View(context) {
    private class Press(val key: Int, val downX: Double, val downY: Double)

    private var layer = "base"
    private val screenW = engine.screenMm()[0]
    private var screenMm = screenWidthMm
    private var pxPerMm = 1f

    // Cached so drawing does not cross the FFI boundary every frame.
    private val keyCache = HashMap<String, List<KeyView>>()
    private val diameterCache = HashMap<String, Double>()
    private fun keys(): List<KeyView> = keyCache.getOrPut(layer) { engine.keys(layer) }
    private fun diameter(): Double = diameterCache.getOrPut(layer) { engine.keyDiameter(layer) }

    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF3A3F47.toInt() }
    /** Password field: keys do not light up, so a screen recording shows nothing about what is typed. */
    var secure = false
        set(value) { field = value; invalidate() }

    private val pressedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF6C7A89.toInt() }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        textAlign = Paint.Align.CENTER
    }

    private val presses = SparseArray<Press>()

    /** The view spans the layout's own bottom (y = 0) up to just above the highest key of any layer. */
    private val loMm = 0.0
    private val hiMm = engine.yRangeMm()[1] + 2.0

    private var navInset = 0

    init {
        setOnApplyWindowInsetsListener { _, insets ->
            val bottom = insets.getInsets(WindowInsets.Type.navigationBars()).bottom
            if (bottom != navInset) {
                navInset = bottom
                requestLayout()
            }
            insets
        }
    }

    /** Return to the base layer, e.g. when a new text field is focused. */
    fun resetLayer() {
        presses.clear()
        if (layer != "base") layer = "base"
        invalidate()
    }

    /** Change the real screen width, e.g. after calibration. */
    fun setScreenWidthMm(mm: Float) {
        if (mm != screenMm) {
            screenMm = mm
            requestLayout()
            invalidate()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        pxPerMm = Prefs.shortSidePx(context) / screenMm
        val h = ((hiMm - loMm) * pxPerMm).toInt() + navInset
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), h)
    }

    private fun toPxX(x: Double) = width - ((screenW - x) * pxPerMm).toFloat()
    private fun toPxY(y: Double) = height - navInset - ((y - loMm) * pxPerMm).toFloat()
    private fun toMmX(px: Float) = screenW - (width - px) / pxPerMm.toDouble()
    private fun toMmY(py: Float) = loMm + (height - navInset - py) / pxPerMm.toDouble()

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(0xFF1B1E23.toInt())
        val radius = (diameter() / 2 * pxPerMm).toFloat()
        textPaint.textSize = radius * 0.9f
        val pressed = HashSet<Int>()
        for (i in 0 until presses.size()) pressed.add(presses.valueAt(i).key)
        keys().forEachIndexed { i, k ->
            val cx = toPxX(k.x)
            val cy = toPxY(k.y)
            canvas.drawCircle(cx, cy, radius * 0.97f, if (!secure && i in pressed) pressedPaint else keyPaint)
            canvas.drawText(k.label, cx, cy + textPaint.textSize / 3, textPaint)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = e.actionIndex
                val x = toMmX(e.getX(i))
                val y = toMmY(e.getY(i))
                val key = engine.hit(layer, x, y)
                if (key >= 0) presses.put(e.getPointerId(i), Press(key, x, y))
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val i = e.actionIndex
                val id = e.getPointerId(i)
                val p = presses.get(id)
                presses.remove(id)
                if (p != null) {
                    val out = engine.resolve(layer, p.key, toMmX(e.getX(i)) - p.downX, toMmY(e.getY(i)) - p.downY)
                    if (out is Output.SwitchLayer) {
                        presses.clear()
                        layer = out.name
                    } else {
                        emit(out)
                    }
                }
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                presses.clear()
                invalidate()
            }
        }
        return true
    }
}

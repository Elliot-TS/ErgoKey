package dev.ergokey

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import uniffi.ergokey_ffi.Engine
import uniffi.ergokey_ffi.Output

/**
 * Draws the keys of the active layer and turns a touch into a core call.
 *
 * Layout millimetres are mapped to pixels anchored at the bottom-right of the view,
 * as the layout format specifies: px = W - (screenWidth - x) * scale.
 */
@SuppressLint("ViewConstructor")
class KeyboardView(
    context: Context,
    layoutJson: String,
    private val emit: (Output) -> Unit,
) : View(context) {
    private val engine = Engine(layoutJson)
    private var layer = "base"
    private val screenW = engine.screenMm()[0]
    private val pxPerMm = context.resources.displayMetrics.xdpi / 25.4f

    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF3A3F47.toInt() }
    private val pressedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF6C7A89.toInt() }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        textAlign = Paint.Align.CENTER
    }

    private var pressedKey = -1
    private var downX = 0.0
    private var downY = 0.0

    /** Margin (mm) around the keys. The range covers every layer so the view never resizes. */
    private val margin = 2.0
    private val loMm = engine.yRangeMm()[0] - margin
    private val hiMm = engine.yRangeMm()[1] + margin

    private fun navBarInset(): Int =
        rootWindowInsets?.getInsets(WindowInsets.Type.navigationBars())?.bottom ?: 0

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val h = ((hiMm - loMm) * pxPerMm).toInt() + navBarInset()
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), h)
    }

    // Keys are anchored to the bottom-right of the area above the navigation bar.
    private fun toPxX(x: Double) = width - ((screenW - x) * pxPerMm).toFloat()
    private fun toPxY(y: Double) = height - navBarInset() - ((y - loMm) * pxPerMm).toFloat()
    private fun toMmX(px: Float) = screenW - (width - px) / pxPerMm.toDouble()
    private fun toMmY(py: Float) = loMm + (height - navBarInset() - py) / pxPerMm.toDouble()

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(0xFF1B1E23.toInt())
        val radius = (engine.keyDiameter(layer) / 2 * pxPerMm).toFloat()
        textPaint.textSize = radius * 0.9f
        engine.keys(layer).forEachIndexed { i, k ->
            val cx = toPxX(k.x)
            val cy = toPxY(k.y)
            canvas.drawCircle(cx, cy, radius * 0.92f, if (i == pressedKey) pressedPaint else keyPaint)
            canvas.drawText(k.label, cx, cy + textPaint.textSize / 3, textPaint)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = toMmX(e.x)
                downY = toMmY(e.y)
                pressedKey = engine.hit(layer, downX, downY)
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                if (pressedKey >= 0) {
                    val out = engine.resolve(layer, pressedKey, toMmX(e.x) - downX, toMmY(e.y) - downY)
                    if (out is Output.SwitchLayer) {
                        layer = out.name
                    } else {
                        emit(out)
                    }
                }
                pressedKey = -1
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                pressedKey = -1
                invalidate()
            }
        }
        return true
    }
}

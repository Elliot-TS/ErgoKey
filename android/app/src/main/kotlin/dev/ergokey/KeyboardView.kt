package dev.ergokey

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.HapticFeedbackConstants
import android.graphics.RectF
import android.util.SparseArray
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import uniffi.ergokey_ffi.Engine
import uniffi.ergokey_ffi.Gesture
import uniffi.ergokey_ffi.GestureOptions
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
    private val emitWord: (List<String>) -> Unit,
    private val onPickCandidate: (Int) -> Unit,
    private val onToggleLayout: () -> Unit,
) : View(context) {
    private class Press(val key: Int) {
        val xs = ArrayList<Double>()
        val ys = ArrayList<Double>()
        val ts = ArrayList<Double>()
    }

    /** Mirror the layout for the left hand: anchored bottom-left, flipped. The core never knows. */
    var leftHanded = false
        set(value) {
            if (field == value) return
            field = value
            presses.clear()
            bandPointer = -1
            bandPress = -2
            invalidate()
        }
    var haptics = true
    var showTrail = true
    var showPreview = true
    var showHints = true
    var strokeMs = 200.0

    /** Letters are drawn as capitals while shift is on. */
    var shifted = false
        set(value) { field = value; invalidate() }

    /** Text on the layout switch button at the top right. */
    var toggleLabel = "12"
        set(value) { field = value; invalidate() }

    private var candidates: List<String> = emptyList()
    private val chipRects = ArrayList<RectF>()
    private var toggleRect = RectF()
    private var bandPress = -2 // -2 none, -1 layout button, 0.. a chip
    private var bandPointer = -1
    private var bandWord: String? = null

    /** Alternatives for the word just swiped; empty hides them. */
    fun setCandidates(list: List<String>) {
        candidates = list.take(5)
        invalidate()
    }

    private val chipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2A3038.toInt() }
    private val chipTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE8EAED.toInt() }

    /** Swiping words is allowed (off in password and no-learning fields). */
    var strokesEnabled = false
    private val maxSamples = 4000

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
    private val bandMm = 8.0 // the strip above the keys: candidate chips and the layout button
    private val hiMm = engine.yRangeMm()[1] + 2.0 + bandMm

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

    /** Show a named layer (e.g. numbers) if the layout has it. */
    fun showLayer(name: String) {
        if (!engine.hasLayer(name)) return
        presses.clear()
        layer = name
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

    private fun toPxX(x: Double) = if (leftHanded) ((screenW - x) * pxPerMm).toFloat() else width - ((screenW - x) * pxPerMm).toFloat()
    private fun toPxY(y: Double) = height - navInset - ((y - loMm) * pxPerMm).toFloat()
    private fun toMmX(px: Float) = if (leftHanded) screenW - px / pxPerMm.toDouble() else screenW - (width - px) / pxPerMm.toDouble()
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
            val lit = (!secure && i in pressed) || (!secure && shifted && k.label == "\u21E7")
            canvas.drawCircle(cx, cy, radius * 0.97f, if (lit) pressedPaint else keyPaint)
            if (showHints) drawHints(canvas, k, cx, cy, radius)
            val label = if (shifted && k.label.length == 1) k.label.uppercase() else k.label
            // A caption wider than the key (an imported layout's word) shrinks to fit.
            val full = textPaint.textSize
            val wide = textPaint.measureText(label)
            if (wide > radius * 1.7f) textPaint.textSize = full * radius * 1.7f / wide
            canvas.drawText(label, cx, cy + textPaint.textSize / 3, textPaint)
            textPaint.textSize = full
        }
        drawTrail(canvas)
        drawBand(canvas)
        drawPreview(canvas)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = e.actionIndex
                if (e.getY(i) <= bandPx()) {
                    if (bandPointer == -1) {
                        bandPress = bandHit(e.getX(i), e.getY(i))
                        bandWord = candidates.getOrNull(bandPress)
                        bandPointer = e.getPointerId(i)
                    }
                    return true
                }
                val x = toMmX(e.getX(i))
                val y = toMmY(e.getY(i))
                val key = engine.hit(layer, x, y)
                if (key >= 0) {
                    val p = Press(key)
                    add(p, x, y, e.eventTime)
                    if (haptics) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    presses.put(e.getPointerId(i), p)
                }
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until e.pointerCount) {
                    val p = presses.get(e.getPointerId(i)) ?: continue
                    for (h in 0 until e.historySize) {
                        add(p, toMmX(e.getHistoricalX(i, h)), toMmY(e.getHistoricalY(i, h)), e.getHistoricalEventTime(h))
                    }
                    add(p, toMmX(e.getX(i)), toMmY(e.getY(i)), e.eventTime)
                }
                if ((showTrail || showPreview) && !secure && presses.size() > 0) invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val i = e.actionIndex
                val id = e.getPointerId(i)
                if (id == bandPointer) {
                    val hit = bandHit(e.getX(i), e.getY(i))
                    if (hit == bandPress && hit != -2) {
                        // The chip must still hold the word it held when the finger went down.
                        if (hit == -1) onToggleLayout() else if (candidates.getOrNull(hit) == bandWord) onPickCandidate(hit)
                    }
                    bandPointer = -1
                    bandPress = -2
                    return true
                }
                val p = presses.get(id)
                presses.remove(id)
                if (p != null) {
                    add(p, toMmX(e.getX(i)), toMmY(e.getY(i)), e.eventTime)
                    finish(p)
                }
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                presses.clear()
                bandPointer = -1
                bandPress = -2
                invalidate()
            }
        }
        return true
    }

    private fun add(p: Press, x: Double, y: Double, t: Long) {
        if (p.xs.size >= maxSamples) {
            // Keep the newest point as the last one, so the release position is never lost.
            val n = p.xs.size - 1
            p.xs[n] = x; p.ys[n] = y; p.ts[n] = t.toDouble()
            return
        }
        p.xs.add(x); p.ys.add(y); p.ts.add(t.toDouble())
    }

    /** Hand the finished touch to the core and act on what it decided. */
    private fun finish(p: Press) {
        val options = GestureOptions(strokes = strokesEnabled, strokeMs = strokeMs, maxWords = 5u)
        when (val g = engine.gesture(layer, p.xs, p.ys, p.ts, options)) {
            is Gesture.Nothing -> Unit
            is Gesture.Word -> emitWord(g.candidates)
            is Gesture.Key -> {
                val out = g.output
                if (out is Output.SwitchLayer) {
                    presses.clear()
                    layer = out.name
                } else {
                    emit(out)
                }
            }
        }
    }

    private fun bandPx() = (bandMm * pxPerMm).toFloat()

    /** Candidate chips on the left, the layout button on the right. */
    private fun drawBand(canvas: Canvas) {
        val h = bandPx()
        val pad = h * 0.12f
        chipTextPaint.textSize = h * 0.42f
        chipTextPaint.textAlign = Paint.Align.CENTER
        val bw = h * 1.3f
        toggleRect = if (leftHanded) RectF(pad, pad, pad + bw, h - pad) else RectF(width - bw - pad, pad, width - pad, h - pad)
        canvas.drawRoundRect(toggleRect, h / 4, h / 4, chipPaint)
        canvas.drawText(toggleLabel, toggleRect.centerX(), toggleRect.centerY() + chipTextPaint.textSize / 3, chipTextPaint)
        chipRects.clear()
        var x = if (leftHanded) toggleRect.right + pad else pad
        val limit = if (leftHanded) width - pad else toggleRect.left - pad
        for (c in if (secure) emptyList() else candidates) {
            val w = chipTextPaint.measureText(c) + h * 0.7f
            if (x + w > limit) break
            val r = RectF(x, pad, x + w, h - pad)
            chipRects.add(r)
            canvas.drawRoundRect(r, h / 4, h / 4, chipPaint)
            canvas.drawText(c, r.centerX(), r.centerY() + chipTextPaint.textSize / 3, chipTextPaint)
            x += w + pad
        }
    }

    /** Which band control is at a point: -1 layout button, 0.. a chip, -2 nothing. */
    private fun bandHit(x: Float, y: Float): Int {
        if (y > bandPx()) return -2
        if (toggleRect.contains(x, y)) return -1
        return chipRects.indexOfFirst { it.contains(x, y) }.let { if (it < 0) -2 else it }
    }

    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xCC9AB6D1.toInt()
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    /** The path of each finger that is swiping a word. Not drawn in password fields. */
    private fun drawTrail(canvas: Canvas) {
        if (!showTrail || secure || !strokesEnabled) return
        trailPaint.strokeWidth = pxPerMm * 1.2f
        for (i in 0 until presses.size()) {
            val p = presses.valueAt(i)
            if (p.xs.size < 3) continue
            val path = Path()
            val from = maxOf(0, p.xs.size - 300)
            path.moveTo(toPxX(p.xs[from]), toPxY(p.ys[from]))
            for (j in from + 1 until p.xs.size) path.lineTo(toPxX(p.xs[j]), toPxY(p.ys[j]))
            canvas.drawPath(path, trailPaint)
        }
    }

    private val bubblePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFEAF1F8.toInt() }
    private val bubbleText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF14181E.toInt()
        textAlign = Paint.Align.CENTER
    }

    /** What a dart would type, in a bubble above the finger. Never shown in password fields. */
    private fun drawPreview(canvas: Canvas) {
        if (!showPreview || secure) return
        for (i in 0 until presses.size()) {
            val p = presses.valueAt(i)
            val n = p.xs.size
            if (n < 2) continue
            val dx = p.xs[n - 1] - p.xs[0]
            val dy = p.ys[n - 1] - p.ys[0]
            // A slow move is a word swipe, not a dart: no bubble then.
            if (strokesEnabled && p.ts[n - 1] - p.ts[0] > strokeMs) continue
            val tap = engine.resolve(layer, p.key, 0.0, 0.0)
            val out = engine.resolve(layer, p.key, dx, dy)
            if (out == tap) continue // still a tap: nothing different to show
            val raw = when (out) {
                is Output.Text -> if (shifted) out.text.uppercase() else out.text
                is Output.Accent -> out.mark + out.text
                is Output.Backspace -> "\u232B"
                is Output.Shift -> "\u21E7"
                is Output.Cursor -> when (out.name) {
                    "left" -> "\u2190"; "right" -> "\u2192"; "up" -> "\u2191"; "down" -> "\u2193"
                    else -> out.name
                }
                is Output.SwitchLayer -> out.name
                is Output.Nothing -> continue
            }
            val text = if (raw.length > 6) raw.take(5) + "\u2026" else raw
            if (text.isBlank()) continue
            val d = (diameter() * pxPerMm).toFloat()
            bubbleText.textSize = d * 0.6f
            val w = minOf(width.toFloat(), maxOf(d * 1.1f, bubbleText.measureText(text) + d * 0.5f))
            val cx = toPxX(p.xs[n - 1]).coerceIn(w / 2, maxOf(w / 2, width - w / 2))
            // Above the finger, but never over the candidate band; below the finger if there is no room.
            var cy = toPxY(p.ys[n - 1]) - d * 1.4f
            if (cy - d * 0.55f < bandPx()) cy = toPxY(p.ys[n - 1]) + d * 1.4f
            val r = RectF(cx - w / 2, cy - d * 0.55f, cx + w / 2, cy + d * 0.55f)
            canvas.drawRoundRect(r, d / 4, d / 4, bubblePaint)
            canvas.drawText(text, cx, cy + bubbleText.textSize / 3, bubbleText)
        }
    }

    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF8FB0DC.toInt()
        textAlign = Paint.Align.CENTER
    }
    private val chevronPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF8FB0DC.toInt()
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val chevronPath = Path()

    /**
     * What each dart types, set toward its direction inside the key, with a small arrow head near
     * the rim. These are the layout's own captions, not what is being typed, so they are drawn in
     * password fields too (the preview and trail, which do reveal input, are not).
     */
    private fun drawHints(canvas: Canvas, k: KeyView, cx: Float, cy: Float, radius: Float) {
        if (k.darts.isEmpty()) return
        val size = radius * 0.46f
        chevronPaint.strokeWidth = radius * 0.08f
        for (d in k.darts) {
            val dir = Hints.direction(d.angle, leftHanded)
            val ux = dir.first
            val uy = dir.second
            var text = Hints.shorten(d.label)
            if (shifted && text.codePointCount(0, text.length) == 1) text = text.uppercase()
            if (text.isBlank()) continue
            hintPaint.textSize = size
            val wide = hintPaint.measureText(text)
            val cap = radius * (if (Math.abs(ux) > 0.7f) 0.5f else 0.7f) // sideways darts have less room
            if (wide > cap) hintPaint.textSize = size * cap / wide
            val dist = radius * 0.6f
            canvas.drawText(text, cx + ux * dist, cy + uy * dist + hintPaint.textSize / 3, hintPaint)
            // A small arrow head on the rim, pointing outwards.
            val rr = radius * 0.9f
            val px = cx + ux * rr
            val py = cy + uy * rr
            val e = radius * 0.08f
            val nx = -uy
            val ny = ux
            chevronPath.reset()
            chevronPath.moveTo(px - ux * e + nx * e, py - uy * e + ny * e)
            chevronPath.lineTo(px, py)
            chevronPath.lineTo(px - ux * e - nx * e, py - uy * e - ny * e)
            canvas.drawPath(chevronPath, chevronPaint)
        }
    }
}

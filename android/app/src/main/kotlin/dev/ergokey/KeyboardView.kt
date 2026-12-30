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
import uniffi.ergokey_ffi.Fit
import uniffi.ergokey_ffi.fitIdentity
import uniffi.ergokey_ffi.fitRotatedAbout
import uniffi.ergokey_ffi.fitScaledAbout
import uniffi.ergokey_ffi.fitTranslated
import uniffi.ergokey_ffi.Gesture
import uniffi.ergokey_ffi.GestureOptions
import uniffi.ergokey_ffi.KeyView
import uniffi.ergokey_ffi.Output

/**
 * Draws the keys of the active layer and turns each touch into a core call.
 *
 * Layout millimetres go through the user's fit (scale, turn, shift: `Engine.fitMatrix`) to device
 * millimetres measured from the bottom-right corner (bottom-left for the left hand) of the area
 * above the navigation bar, then to pixels, where the scale makes the real screen width equal
 * `screenWidthMm`. Touches take the way back (`fitInverseMatrix`), so the core only ever sees
 * layout millimetres. With `fitMode` the same view is the fit screen: touches move the keyboard.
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
            recompute()
            presses.clear()
            bandPointer = -1
            bandPress = -2
            invalidate()
        }
    /** The user's fit for the current hand; the setter brings it inside its limits. */
    var fit: Fit = fitIdentity()
        set(value) {
            field = engine.fitFitted(value, leftHanded, screenMm.toDouble(), areaHeightMm())
            recompute()
            requestLayout()
            invalidate()
        }

    /** The fit screen: the view fills its parent, has no candidate band, and touches move the keyboard. */
    var fitMode = false
    var onFitChanged: ((Fit) -> Unit)? = null
    var pivotCentre = false

    private var fwd = engine.fitMatrix(fitIdentity(), false).toDoubleArray()
    private var inv = engine.fitInverseMatrix(fitIdentity(), false).toDoubleArray()

    private fun areaHeightMm(): Double {
        if (fitMode && height > 0 && pxPerMm > 0f) return (height - navInset) / pxPerMm.toDouble()
        // The typing keyboard may never take more than 60% of the screen, whatever the saved fit.
        val m = context.resources.displayMetrics
        val mm = maxOf(m.widthPixels, m.heightPixels) * 0.6 / (Prefs.shortSidePx(context) / screenMm.toDouble())
        return minOf(MAX_HEIGHT_MM, mm)
    }

    /** Only portrait phones use the fit (docs/product-spec.md): in landscape the keyboard is unfitted. */
    private fun landscape() = context.resources.displayMetrics.let { it.widthPixels > it.heightPixels }

    /** What is drawn and touched with: the fit, or none in landscape outside the fit screen. */
    private var eff: Fit = fitIdentity()

    private fun recompute() {
        eff = if (landscape() && !fitMode) fitIdentity() else fit
        fwd = engine.fitMatrix(eff, leftHanded).toDoubleArray()
        inv = engine.fitInverseMatrix(eff, leftHanded).toDoubleArray()
        hiMm = engine.fitExtentMm(eff, leftHanded)[3] + 2.0 + if (fitMode) 0.0 else bandMm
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

    private val chipPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val chipTextPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33000000 }
    private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    /** Colours; changing it repaints. */
    var theme: Theme = Themes.midnight
        set(value) { field = value; applyTheme(); invalidate() }

    /** Swiping words is allowed (off in password and no-learning fields). */
    var strokesEnabled = false
    private val maxSamples = 4000
    private companion object { const val MAX_HEIGHT_MM = 150.0 }

    private var layer = "base"
    private var screenMm = screenWidthMm
    private var pxPerMm = 1f

    // Cached so drawing does not cross the FFI boundary every frame.
    private val keyCache = HashMap<String, List<KeyView>>()
    private val diameterCache = HashMap<String, Double>()
    private fun keys(): List<KeyView> = keyCache.getOrPut(layer) { engine.keys(layer) }
    private fun diameter(): Double = diameterCache.getOrPut(layer) { engine.keyDiameter(layer) }

    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    /** Password field: keys do not light up, so a screen recording shows nothing about what is typed. */
    var secure = false
        set(value) { field = value; invalidate() }

    private val pressedPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }

    private val presses = SparseArray<Press>()

    /** The view spans the layout's own bottom (y = 0) up to just above the highest key of any layer. */
    private val loMm = 0.0
    private val bandMm = 8.0 // the strip above the keys: candidate chips and the layout button
    private var hiMm = engine.yRangeMm()[1] + 2.0 + bandMm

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

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // The fit screen knows its real height only now: bring the fit inside it.
        if (fitMode) fit = fit
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        pxPerMm = Prefs.shortSidePx(context) / screenMm
        val h = if (fitMode) MeasureSpec.getSize(heightMeasureSpec) else ((hiMm - loMm) * pxPerMm).toInt() + navInset
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), h)
    }

    // Device millimetres (from the anchor corner, y up) and pixels.
    private fun devX(px: Float) = if (leftHanded) px / pxPerMm.toDouble() else (px - width) / pxPerMm.toDouble()
    private fun devY(py: Float) = (height - navInset - py) / pxPerMm.toDouble()
    private fun pxX(d: Double) = if (leftHanded) (d * pxPerMm).toFloat() else width + (d * pxPerMm).toFloat()
    private fun pxY(d: Double) = height - navInset - (d * pxPerMm).toFloat()

    // Layout millimetres and pixels, through the fit.
    private fun toPxX(x: Double, y: Double) = pxX(fwd[0] * x + fwd[2] * y + fwd[4])
    private fun applyTheme() {
        val t = theme
        keyPaint.color = t.key; pressedPaint.color = t.keyLit; rimPaint.color = t.keyRim
        textPaint.color = t.keyText; chipPaint.color = t.chip; chipTextPaint.color = t.chipText
        accentPaint.color = t.accent; trailPaint.color = t.trail
        bubblePaint.color = t.bubble; bubbleText.color = t.bubbleText
        shadowPaint.color = if (t.dark) 0x55000000 else 0x22000000
    }

    private fun toPxY(x: Double, y: Double) = pxY(fwd[1] * x + fwd[3] * y + fwd[5])
    private fun toMmX(px: Float, py: Float): Double {
        val dx = devX(px); val dy = devY(py)
        return inv[0] * dx + inv[2] * dy + inv[4]
    }
    private fun toMmY(px: Float, py: Float): Double {
        val dx = devX(px); val dy = devY(py)
        return inv[1] * dx + inv[3] * dy + inv[5]
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(theme.background)
        val radius = (diameter() / 2 * pxPerMm * eff.scale).toFloat()
        textPaint.textSize = radius * 0.9f
        rimPaint.strokeWidth = maxOf(1f, radius * 0.05f)
        accentPaint.strokeWidth = maxOf(1.5f, radius * 0.09f)
        val pressed = HashSet<Int>()
        for (i in 0 until presses.size()) pressed.add(presses.valueAt(i).key)
        keys().forEachIndexed { i, k ->
            val cx = toPxX(k.x, k.y)
            val cy = toPxY(k.x, k.y)
            val lit = (!secure && i in pressed) || (!secure && shifted && k.label == "\u21E7")
            val shaded = radius * 0.97f
            canvas.drawCircle(cx, cy + radius * 0.07f, shaded, shadowPaint)
            canvas.drawCircle(cx, cy, shaded * (if (lit) 1.03f else 1f), if (lit) pressedPaint else keyPaint)
            canvas.drawCircle(cx, cy, shaded * (if (lit) 1.03f else 1f), rimPaint)
            if (!secure && shifted && k.label == "\u21E7") {
                accentPaint.color = if (lit) theme.keyText else theme.accent
                canvas.drawCircle(cx, cy, shaded * 0.86f, accentPaint)
            }
            if (showHints) drawHints(canvas, k, cx, cy, radius, lit)
            val label = if (shifted && k.label.length == 1) k.label.uppercase() else k.label
            // A caption wider than the key (an imported layout's word) shrinks to fit.
            val full = textPaint.textSize
            val wide = textPaint.measureText(label)
            if (wide > radius * 1.7f) textPaint.textSize = full * radius * 1.7f / wide
            canvas.drawText(label, cx, cy + textPaint.textSize / 3, textPaint)
            textPaint.textSize = full
        }
        if (fitMode) return
        drawTrail(canvas)
        drawBand(canvas)
        drawPreview(canvas)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (fitMode) return fitTouch(e)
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
                val x = toMmX(e.getX(i), e.getY(i))
                val y = toMmY(e.getX(i), e.getY(i))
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
                        add(p, toMmX(e.getHistoricalX(i, h), e.getHistoricalY(i, h)), toMmY(e.getHistoricalX(i, h), e.getHistoricalY(i, h)), e.getHistoricalEventTime(h))
                    }
                    add(p, toMmX(e.getX(i), e.getY(i)), toMmY(e.getX(i), e.getY(i)), e.eventTime)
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
                    add(p, toMmX(e.getX(i), e.getY(i)), toMmY(e.getX(i), e.getY(i)), e.eventTime)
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
        val options = GestureOptions(strokes = strokesEnabled, strokeMs = strokeMs, maxWords = 5u, fitScale = eff.scale)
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
            path.moveTo(toPxX(p.xs[from], p.ys[from]), toPxY(p.xs[from], p.ys[from]))
            for (j in from + 1 until p.xs.size) path.lineTo(toPxX(p.xs[j], p.ys[j]), toPxY(p.xs[j], p.ys[j]))
            canvas.drawPath(path, trailPaint)
        }
    }

    private val bubblePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bubbleText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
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
            val tap = engine.resolve(layer, p.key, 0.0, 0.0, eff.scale)
            val out = engine.resolve(layer, p.key, dx, dy, eff.scale)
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
            val d = (diameter() * pxPerMm * eff.scale).toFloat()
            bubbleText.textSize = d * 0.6f
            val w = minOf(width.toFloat(), maxOf(d * 1.1f, bubbleText.measureText(text) + d * 0.5f))
            // The thumb comes from the corner it is anchored to, so the part of the screen just past a key,
            // seen from that corner, is the part the thumb does not cover: put the bubble there.
            val key = keys()[p.key]
            val kx = toPxX(key.x, key.y)
            val ky = toPxY(key.x, key.y)
            val ax = if (leftHanded) 0f else width.toFloat()
            val ay = (height - navInset).toFloat()
            var rx = kx - ax
            var ry = ky - ay
            val len = Math.hypot(rx.toDouble(), ry.toDouble()).toFloat()
            if (len < 1f) { rx = 0f; ry = -1f } else { rx /= len; ry /= len }
            val reach = d * 1.45f
            var bx = kx + rx * reach
            var by = ky + ry * reach
            if (by - d * 0.55f < bandPx()) {
                // Past the key would cover the suggestion chips and the layout button: put it beside the key,
                // on the side away from the anchor corner, just below the band.
                bx = kx + (if (leftHanded) 1f else -1f) * (d * 1.5f)
                by = maxOf(ky, bandPx() + d * 0.6f)
            }
            val cx = bx.coerceIn(w / 2, maxOf(w / 2, width - w / 2))
            val cy = by.coerceAtLeast(bandPx() + d * 0.55f)
            val r = RectF(cx - w / 2, cy - d * 0.55f, cx + w / 2, cy + d * 0.55f)
            canvas.drawRoundRect(r, d / 4, d / 4, bubblePaint)
            canvas.drawText(text, cx, cy + bubbleText.textSize / 3, bubbleText)
        }
    }

    // ---- The fit screen: drag to move, pinch to resize, twist to turn. ----

    private val fp = FloatArray(4)
    private var fn = 0

    /** Remember where up to two fingers are, leaving out the one at index [skip]. */
    private fun grab(e: MotionEvent, skip: Int): Int {
        var n = 0
        for (i in 0 until e.pointerCount) {
            if (i == skip || n == 2) continue
            fp[n * 2] = e.getX(i); fp[n * 2 + 1] = e.getY(i)
            n++
        }
        return n
    }

    private fun fitTouch(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> fn = grab(e, -1)
            MotionEvent.ACTION_POINTER_UP -> fn = grab(e, e.actionIndex)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> fn = 0
            MotionEvent.ACTION_MOVE -> {
                val old = fp.copyOf()
                val before = fn
                fn = grab(e, -1)
                if (fn == before && fn > 0) adjust(old, fn)
            }
        }
        return true
    }

    private fun adjust(old: FloatArray, n: Int) {
        var f = fit
        if (n == 2) {
            val pivot = engine.fitPivot(leftHanded, pivotCentre)
            val v0x = devX(old[2]) - devX(old[0]); val v0y = devY(old[3]) - devY(old[1])
            val v1x = devX(fp[2]) - devX(fp[0]); val v1y = devY(fp[3]) - devY(fp[1])
            val l0 = Math.hypot(v0x, v0y); val l1 = Math.hypot(v1x, v1y)
            if (l0 > 1.0 && l1 > 1.0) {
                f = fitScaledAbout(f, pivot[0], pivot[1], f.scale * l1 / l0)
                var turn = Math.toDegrees(Math.atan2(v1y, v1x) - Math.atan2(v0y, v0x))
                if (turn > 180) turn -= 360 else if (turn <= -180) turn += 360
                f = fitRotatedAbout(f, pivot[0], pivot[1], f.rotationDeg + turn)
            }
        }
        val ox = (0 until n).sumOf { devX(old[it * 2]) } / n
        val oy = (0 until n).sumOf { devY(old[it * 2 + 1]) } / n
        val nx = (0 until n).sumOf { devX(fp[it * 2]) } / n
        val ny = (0 until n).sumOf { devY(fp[it * 2 + 1]) } / n
        fit = fitTranslated(f, nx - ox, ny - oy)
        onFitChanged?.invoke(fit)
    }

    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    /**
     * What each dart types, as plain characters set toward its direction inside the key (letters
     * bright, symbols and digits blue), like images/twelve-key-dark.svg. These are the layout's own
     * captions, not what is being typed, so they are drawn in password fields too (the preview
     * bubble and the trail, which do reveal input, are not).
     */
    private fun drawHints(canvas: Canvas, k: KeyView, cx: Float, cy: Float, radius: Float, lit: Boolean) {
        if (k.darts.isEmpty()) return
        val size = radius * 0.5f
        for (d in k.darts) {
            val dir = Hints.direction(d.angle, leftHanded, eff.rotationDeg)
            val ux = dir.first
            val uy = dir.second
            var text = Hints.shorten(d.label)
            if (shifted && text.codePointCount(0, text.length) == 1) text = text.uppercase()
            if (text.isBlank() || text == "\u00B7") continue // actions without a glyph (cursor moves) show nothing
            hintPaint.color = if (lit) theme.keyText else if (text.codePointAt(0).let { Character.isLetter(it) }) theme.hintLetter else theme.hintSymbol
            hintPaint.textSize = size
            val wide = hintPaint.measureText(text)
            val cap = radius * (if (Math.abs(ux) > 0.7f) 0.55f else 0.75f) // sideways darts have less room
            if (wide > cap) hintPaint.textSize = size * cap / wide
            val dist = radius * 0.66f
            canvas.drawText(text, cx + ux * dist, cy + uy * dist + hintPaint.textSize / 3, hintPaint)
        }
    }

    // Last, so every paint above exists first.
    init { applyTheme() }
}

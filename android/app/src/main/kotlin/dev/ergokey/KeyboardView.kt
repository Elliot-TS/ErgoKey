package dev.ergokey

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Typeface
import android.graphics.Paint
import android.graphics.Path
import android.view.HapticFeedbackConstants
import android.graphics.RectF
import android.text.TextPaint
import android.text.TextUtils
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

/** What the keyboard's menu fan can ask of the app around it. */
interface MenuHost {
    fun openSettings()
    fun openFit()
    /** Replace the word just swiped by alternative [i]: [variant] 0 as typed, 1 capitalised, 2 upper case. */
    fun chooseWord(i: Int, variant: Int)
}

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
    private val host: MenuHost,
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
            abortInteraction()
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

    /** The fit screen: the view fills its parent, has nothing above the keys, and touches move the keyboard. */
    var fitMode = false
    var onFitChanged: ((Fit) -> Unit)? = null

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
        hiMm = engine.fitExtentMm(eff, leftHanded)[3] + if (fitMode) 0.0 else marginMm
    }

    var haptics = true
    var showTrail = true
    var showPreview = true
    var showHints = true
    /** 0 small, 1 normal, 2 large dart characters. */
    var hintSize = 1
        set(value) { field = value.coerceIn(0, 2); invalidate() }
    var strokeMs = 200.0

    /** Letters are drawn as capitals while shift is on. */
    var shifted = false
        set(value) { field = value; invalidate() }

    private var candidates: List<String> = emptyList()

    /** Alternatives for the word just swiped, offered by the menu fan; empty when there are none. */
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
        set(value) { if (field && !value) abortInteraction(); field = value }
    private val maxSamples = 4000
    private companion object { const val MAX_HEIGHT_MM = 150.0; const val NOTICE_MS = 5000L }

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
        set(value) { if (!field && value) abortInteraction(); field = value; invalidate() }

    private val pressedPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }

    private val presses = SparseArray<Press>()

    /** The view spans the layout's own bottom (y = 0) up to just above the highest key of any layer. */
    private val loMm = 0.0
    private val marginMm = 1.5 // nothing sits above the keys: the window is the keys and a thin margin
    private var hiMm = engine.yRangeMm()[1] + marginMm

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
        abortInteraction()
        if (layer != "base") layer = "base"
        invalidate()
    }

    /** Show a named layer (e.g. numbers) if the layout has it. */
    fun showLayer(name: String) {
        if (!engine.hasLayer(name)) return
        abortInteraction()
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
        fc = FanColours(theme)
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
            textPaint.color = if (lit) theme.keyLitText else theme.keyText
            val shaded = radius * 0.97f
            canvas.drawCircle(cx, cy + radius * 0.07f, shaded, shadowPaint)
            canvas.drawCircle(cx, cy, shaded * (if (lit) 1.03f else 1f), if (lit) pressedPaint else keyPaint)
            canvas.drawCircle(cx, cy, shaded * (if (lit) 1.03f else 1f), rimPaint)
            if (!secure && shifted && k.label == "\u21E7") {
                accentPaint.color = if (lit) theme.keyLitText else theme.accent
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
        if (fitMode) { drawFitBox(canvas); return }
        drawTrail(canvas)
        drawPreview(canvas)
        drawFan(canvas)
        drawNotice(canvas)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (fitMode) return fitTouch(e)
        if (noticeTouch(e)) return true
        if (fan != null) return fanTouch(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = e.actionIndex
                val x = toMmX(e.getX(i), e.getY(i))
                val y = toMmY(e.getX(i), e.getY(i))
                val key = engine.hit(layer, x, y)
                if (key >= 0) {
                    val p = Press(key)
                    add(p, x, y, e.eventTime)
                    if (haptics) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    presses.put(e.getPointerId(i), p)
                    if (engine.holdOutput(layer, key) !is Output.Nothing) startHold(e.getPointerId(i), e.getX(i), e.getY(i))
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
                if (holdPointer >= 0) {
                    val idx = e.findPointerIndex(holdPointer)
                    if (idx < 0 || moved(e.getX(idx), e.getY(idx), holdX, holdY) > 2.0f * pxPerMm) cancelHold()
                }
                if ((showTrail || showPreview) && !secure && presses.size() > 0) invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val i = e.actionIndex
                val id = e.getPointerId(i)
                if (id == holdPointer) cancelHold()
                val p = presses.get(id)
                presses.remove(id)
                if (p != null) {
                    add(p, toMmX(e.getX(i), e.getY(i)), toMmY(e.getX(i), e.getY(i)), e.eventTime)
                    finish(p)
                }
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                cancelHold()
                presses.clear()
                invalidate()
            }
        }
        return true
    }

    // ---- The fan: a menu on a held space (the swipe's other words, fit, settings). ----

    /** Hold a space key this long, in milliseconds, before the fan opens. */
    var holdMs = 380

    private var fan: Fan? = null
    private var fanPointer = -1

    private var holdPointer = -1
    private var holdX = 0f
    private var holdY = 0f
    private val holdRunnable = Runnable { fireHold() }

    private fun moved(x: Float, y: Float, x0: Float, y0: Float) = Math.hypot((x - x0).toDouble(), (y - y0).toDouble()).toFloat()

    /** The hold timer ran out with the finger still down and still: do what holding that key is set to do. */
    private fun fireHold() {
        val id = holdPointer
        val p = presses.get(id) ?: return
        holdPointer = -1
        val out = engine.holdOutput(layer, p.key)
        if (out is Output.Nothing) return
        if (out is Output.Menu) { openMenuAt(holdX, holdY, id); return }
        // The long press replaces the tap: nothing more happens when the finger lifts.
        presses.remove(id)
        if (haptics) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        act(out)
        invalidate()
    }

    /** Carry out what a tap, flick or long press resolved to. */
    private fun act(out: Output) {
        when (out) {
            is Output.SwitchLayer -> { presses.clear(); layer = out.name }
            is Output.Menu -> openMenuAt(lastX, lastY)
            else -> emit(out)
        }
    }

    private var lastX = 0f
    private var lastY = 0f

    private fun startHold(id: Int, x: Float, y: Float) {
        holdPointer = id; holdX = x; holdY = y
        removeCallbacks(holdRunnable)
        postDelayed(holdRunnable, holdMs.toLong())
    }

    private fun cancelHold() {
        holdPointer = -1
        removeCallbacks(holdRunnable)
    }

    private fun shorten(s: String, n: Int) = if (s.codePointCount(0, s.length) <= n) s else s.substring(0, s.offsetByCodePoints(0, n - 1)) + "\u2026"

    private fun buildFan(items: List<FanItem>, cx: Float, cy: Float): Fan {
        val ax = if (leftHanded) 0f else width.toFloat()
        val ay = (height - navInset).toFloat()
        val away = if (moved(cx, cy, ax, ay) < 4f * pxPerMm) (if (leftHanded) 45.0 else 135.0)
        else Math.toDegrees(Math.atan2(-(cy - ay).toDouble(), (cx - ax).toDouble()))
        // Always straight away from the thumb's corner, like the key arcs, and always centred where the thumb pressed.
        fanOpenX = cx; fanOpenY = cy; fanArmed = false
        return Fan(items, cx, cy, pxPerMm, away)
    }

    /**
     * The menu on a held space. After a word swipe it offers that swipe's other words, each with its capitalised and
     * upper-case forms as a second ring (never in password or no-learning fields), then Fit and Settings. Switching
     * keyboard is done in the app. The swipe itself is typed straight away, so a wrong word is fixed afterwards.
     */
    /** Open the menu at a point. With a finger (its [id]) the fan follows it; without one it waits for the next touch. */
    private fun openMenuAt(cx: Float, cy: Float, id: Int = -1) {
        val items = ArrayList<FanItem>()
        if (!secure && strokesEnabled) {
            val words = candidates.take(4)
            // The first is the word already typed; the best sits in the middle of the fan, the others either side.
            val order = FanGeometry.middleOut(words.indices.toList())
            items.add(FanItem("Fit", action = { host.openFit() }))
            for (i in order) {
                items.add(
                    FanItem(
                        shorten(words[i], 12),
                        action = { host.chooseWord(i, 0) },
                        children = listOf(
                            FanItem("Aa", action = { host.chooseWord(i, 1) }),
                            FanItem("AA", action = { host.chooseWord(i, 2) }),
                        ),
                    ),
                )
            }
            items.add(FanItem("Settings", action = { host.openSettings() }))
        } else {
            items.add(FanItem("Fit", action = { host.openFit() }))
            items.add(FanItem("Settings", action = { host.openSettings() }))
        }
        // Centred on where the finger is, so a thumb resting at the edge of a big key does not start on an item.
        fan = buildFan(items, cx, cy)
        fanPointer = id
        presses.clear()
        if (haptics) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        invalidate()
    }

    // ---- A small notice at the top (a word added to the dictionary); tapping it undoes. ----

    private var notice: String? = null
    private var noticeUndo: (() -> Unit)? = null
    private val noticeRect = RectF()
    private var noticeDown = false
    private val noticeHide = Runnable { hideNotice() }

    /** Shows [text] for a few seconds at the top of the keyboard; a tap on it runs [undo] and hides it. */
    fun showNotice(text: String, undo: () -> Unit) {
        notice = text; noticeUndo = undo; noticeDown = false
        removeCallbacks(noticeHide); postDelayed(noticeHide, NOTICE_MS)
        announceForAccessibility("$text. Tap to undo.")
        invalidate()
    }

    fun hideNotice() {
        removeCallbacks(noticeHide)
        notice = null; noticeUndo = null; noticeDown = false
        invalidate()
    }

    private fun drawNotice(canvas: Canvas) {
        val text = notice ?: return
        val d = resources.displayMetrics.density
        chipTextPaint.textSize = 14f * d
        chipTextPaint.textAlign = Paint.Align.CENTER
        val full = "$text \u00B7 tap to undo"
        val h = 36f * d
        val top = 4f * d
        // Sit in the empty corner on the side away from the thumb, never over a key: only as wide as the gap
        // before the first key that reaches into this band.
        val radius = (diameter() / 2 * pxPerMm * eff.scale).toFloat()
        var left = 4f * d
        var right = width - 4f * d
        for (k in keys()) {
            val cx = toPxX(k.x, k.y)
            val cy = toPxY(k.x, k.y)
            if (cy + radius < top || cy - radius > top + h) continue
            if (leftHanded) left = maxOf(left, cx + radius + 6f * d) else right = minOf(right, cx - radius - 6f * d)
        }
        val avail = maxOf(right - left, 0f)
        val w = minOf(avail, chipTextPaint.measureText(full) + 28f * d).coerceAtLeast(minOf(avail, 76f * d))
        if (w < 40f * d) { noticeRect.setEmpty(); return }
        if (leftHanded) noticeRect.set(right - w, top, right, top + h) else noticeRect.set(left, top, left + w, top + h)
        canvas.drawRoundRect(noticeRect, h / 2, h / 2, chipPaint)
        val s = if (chipTextPaint.measureText(full) > w - 20f * d) TextUtils.ellipsize(full, TextPaint(chipTextPaint), w - 20f * d, TextUtils.TruncateAt.END).toString() else full
        canvas.drawText(s, noticeRect.centerX(), noticeRect.centerY() + chipTextPaint.textSize / 3, chipTextPaint)
    }

    /** A touch that starts on the notice belongs to it; any other touch dismisses it and types as usual. */
    private fun noticeTouch(e: MotionEvent): Boolean {
        if (notice == null || noticeRect.isEmpty) return false
        val slop = 8 * resources.displayMetrics.density
        val inside = e.x >= noticeRect.left - slop && e.x <= noticeRect.right + slop && e.y >= noticeRect.top - slop && e.y <= noticeRect.bottom + slop
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            if (inside) { noticeDown = true; return true }
            hideNotice()
            return false
        }
        if (!noticeDown) return false
        if (e.actionMasked == MotionEvent.ACTION_UP) {
            val undo = noticeUndo
            hideNotice()
            if (inside) undo?.invoke()
        } else if (e.actionMasked == MotionEvent.ACTION_CANCEL) {
            noticeDown = false
        }
        return true
    }

    /** Drop every touch, timer and fan, e.g. when the field, layer or hand changes under the finger. */
    private fun abortInteraction() {
        cancelHold(); presses.clear(); closeFan(); hideNotice()
    }

    override fun onDetachedFromWindow() {
        abortInteraction()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility != VISIBLE) abortInteraction()
    }

    private fun closeFan() {
        fan = null; fanPointer = -1
        invalidate()
    }

    private var fanOpenX = 0f
    private var fanOpenY = 0f
    private var fanArmed = false

    /** Selecting starts only once the finger has travelled a little from where the fan opened (resting and jitter choose nothing). */
    private fun armed(x: Float, y: Float): Boolean {
        if (!fanArmed && moved(x, y, fanOpenX, fanOpenY) >= 2.5f * pxPerMm) fanArmed = true
        return fanArmed
    }

    private fun fanTouch(e: MotionEvent): Boolean {
        val f = fan ?: return true
        if (fanPointer < 0) {
            // A fan opened by a tap has no finger yet: the next touch picks from it, or anywhere else closes it.
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                    fanPointer = e.getPointerId(e.actionIndex)
                    fanArmed = true
                    f.update(e.getX(e.actionIndex), e.getY(e.actionIndex))
                    invalidate()
                }
                MotionEvent.ACTION_CANCEL -> closeFan()
            }
            return true
        }
        val idx = e.findPointerIndex(fanPointer)
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> if (idx >= 0 && armed(e.getX(idx), e.getY(idx)) && f.update(e.getX(idx), e.getY(idx))) {
                if (haptics) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> if (e.getPointerId(e.actionIndex) == fanPointer) {
                if (armed(e.getX(e.actionIndex), e.getY(e.actionIndex))) f.update(e.getX(e.actionIndex), e.getY(e.actionIndex))
                val chosen = f.chosen()
                closeFan()
                chosen?.action?.invoke()
            }
            MotionEvent.ACTION_CANCEL -> closeFan()
        }
        return true
    }

    private val fanFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fanText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        letterSpacing = 0.02f
    }
    private val fanTextBold = Typeface.create(Typeface.create("sans-serif-medium", Typeface.NORMAL), 700, false)
    private val fanTextNormal = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private var fc = FanColours(Themes.midnight)
    private val segment = Path()
    private val segBox = RectF()

    /**
     * One ring segment between radii [r0] and [r1] around [angle], [width] degrees wide. The gap to the neighbours
     * is a constant [gap] pixels at every radius (the edges are parallel lines, not equal angles).
     */
    private fun segmentPath(f: Fan, r0: Float, r1: Float, angle: Double, width: Double, gap: Float) {
        val d = gap / 2f
        // Angular inset of the edge line at radius r: asin(d / r).
        fun inset(r: Float) = Math.toDegrees(Math.asin((d / r).toDouble().coerceIn(0.0, 1.0)))
        val s1 = angle - width / 2 + inset(r1); val e1 = angle + width / 2 - inset(r1)
        val s0 = angle - width / 2 + inset(r0); val e0 = angle + width / 2 - inset(r0)
        segment.reset()
        if (e1 <= s1 || e0 <= s0 || r1 <= r0) return
        fun x(r: Float, a: Double) = f.cx + (r * Math.cos(Math.toRadians(a))).toFloat()
        fun y(r: Float, a: Double) = f.cy - (r * Math.sin(Math.toRadians(a))).toFloat()
        segment.moveTo(x(r1, e1), y(r1, e1))
        segBox.set(f.cx - r1, f.cy - r1, f.cx + r1, f.cy + r1)
        segment.arcTo(segBox, (-e1).toFloat(), (e1 - s1).toFloat()) // Android angles run clockwise on screen
        segment.lineTo(x(r0, s0), y(r0, s0))
        segBox.set(f.cx - r0, f.cy - r0, f.cx + r0, f.cy + r0)
        segment.arcTo(segBox, (-s0).toFloat(), -(e0 - s0).toFloat())
        segment.close()
    }

    /**
     * A ring segment with a constant gap to its neighbours and rounded corners. The corners are rounded by shrinking
     * the shape by the corner radius and then stroking it with a round join of twice that width, which keeps the
     * inner and outer edges true arcs (a corner-rounding path effect would flatten the short inner arc into a V).
     */
    private fun drawSegment(canvas: Canvas, f: Fan, r0: Float, r1: Float, angle: Double, width: Double, hot: Boolean) {
        val rc = 1.0f * pxPerMm
        segmentPath(f, r0 + rc, r1 - rc, angle, width, f.gap + 2 * rc)
        fanFill.color = if (hot) fc.hot else fc.fill
        fanFill.alpha = if (hot) 255 else 242
        fanFill.style = Paint.Style.FILL_AND_STROKE
        fanFill.strokeWidth = 2 * rc
        fanFill.strokeJoin = Paint.Join.ROUND
        canvas.drawPath(segment, fanFill)
        fanFill.style = Paint.Style.FILL
        fanFill.alpha = 255
    }

    private fun drawFan(canvas: Canvas) {
        val f = fan ?: return
        // Dim the keys so the fan reads as one object.
        canvas.drawColor(fc.scrim)
        fanFill.setShadowLayer(1.8f * pxPerMm, 0f, 0.6f * pxPerMm, 0x55000000)
        for (i in f.items.indices) {
            drawSegment(canvas, f, f.ring1Inner, f.split, f.centres[i], f.wedge, i == f.parent && f.child < 0)
        }
        if (f.parent >= 0) {
            val kids = f.items[f.parent].children
            val cw = f.childWedge(f.parent)
            for (j in kids.indices) {
                drawSegment(canvas, f, f.ring2Inner, f.outer, f.childAngle(f.parent, j), cw, j == f.child)
            }
        }
        // The hub: lifting here chooses the default.
        fanFill.color = fc.fill; fanFill.alpha = 242
        canvas.drawCircle(f.cx, f.cy, f.inner, fanFill)
        fanFill.color = fc.hot; fanFill.alpha = 255
        canvas.drawCircle(f.cx, f.cy, 1.3f * pxPerMm, fanFill)
        fanFill.clearShadowLayer()
        val len1 = f.split - f.ring1Inner
        for (i in f.items.indices) {
            fanLabel(canvas, f.items[i].label, f.itemX(i), f.itemY(i), f.centres[i], len1, i == f.parent && f.child < 0)
        }
        if (f.parent >= 0) {
            val kids = f.items[f.parent].children
            val len2 = f.outer - f.ring2Inner
            for (j in kids.indices) {
                fanLabel(canvas, kids[j].label, f.childX(f.parent, j), f.childY(f.parent, j), f.childAngle(f.parent, j), len2, j == f.child)
            }
        }
    }

    /**
     * A label along its spoke, reading outward (turned over on the left so it is never upside down), centred in
     * the segment with the same padding all round: it shrinks to fit rather than touching the ends.
     */
    private fun fanLabel(canvas: Canvas, label: String, x: Float, y: Float, angle: Double, length: Float, hot: Boolean) {
        val pad = 2.2f * pxPerMm
        var size = 3.5f * pxPerMm
        fanText.typeface = if (hot) fanTextBold else fanTextNormal
        fanText.textSize = size
        val w = fanText.measureText(label)
        val room = length - 2 * pad
        if (w > room) { size *= room / w; fanText.textSize = maxOf(size, 2.2f * pxPerMm) }
        size = fanText.textSize
        var rot = -angle
        rot = ((rot + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
        if (rot > 90.0 || rot < -90.0) rot += 180.0
        fanText.color = if (hot) fc.hotText else fc.text
        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(rot.toFloat())
        canvas.drawText(label, 0f, -(fanText.ascent() + fanText.descent()) / 2f, fanText)
        canvas.restore()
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
                lastX = toPxX(p.xs.last(), p.ys.last()); lastY = toPxY(p.xs.last(), p.ys.last())
                act(g.output)
            }
        }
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

    /** Milliseconds spent moving: the same rule as the core's (gaps capped at 40 ms, the finger resting at the end left out). */
    private fun movingMs(p: Press): Double {
        val n = p.xs.size
        val bx = p.xs[n - 1]; val by = p.ys[n - 1]
        var last = 0
        for (i in n - 1 downTo 0) if (Math.hypot(p.xs[i] - bx, p.ys[i] - by) > 1.0) { last = i + 1; break }
        var ms = 0.0
        for (i in 1..minOf(last, n - 1)) ms += (p.ts[i] - p.ts[i - 1]).coerceIn(0.0, 40.0)
        return ms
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
            // A slow move is a word swipe, not a dart: no bubble then. Time counts only while the finger moves, as in the
            // core, so holding a flick in place keeps the bubble (lifting still types the dart).
            if (strokesEnabled && movingMs(p) > strokeMs) continue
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
                is Output.Menu -> "\u2261"
                is Output.DeleteWord -> "\u232B\u232B"
                is Output.Command -> if (out.name == "capsLock") "\u21EA" else out.name.take(5)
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
            val cx = (kx + rx * reach).coerceIn(w / 2, maxOf(w / 2, width - w / 2))
            val cy = (ky + ry * reach).coerceAtLeast(d * 0.55f)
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

    // ---- Handles on the box around the keyboard: drag a corner to resize about the opposite corner, the round
    // handle above the box to turn about its centre. Pinch and twist still work anywhere else. ----

    private val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dp = context.resources.displayMetrics.density

    private val corners = FloatArray(8)
    private val turnPos = FloatArray(2)
    private val boxPath = android.graphics.Path()
    private val dash = android.graphics.DashPathEffect(floatArrayOf(10 * dp, 6 * dp), 0f)
    private var box = DoubleArray(4) // layout-mm x0, y0, x1, y1 of the keys plus a margin, for [boxLayer]
    private var boxLayer = ""

    /** Box corners in pixels (bottom-left, bottom-right, top-right, top-left of the keyboard as drawn), reused each call. */
    private fun boxCorners(): FloatArray? {
        val ks = keys()
        if (ks.isEmpty()) return null
        if (boxLayer != layer) {
            val r = diameter() / 2 + 0.8
            box = doubleArrayOf(ks.minOf { it.x } - r, ks.minOf { it.y } - r, ks.maxOf { it.x } + r, ks.maxOf { it.y } + r)
            boxLayer = layer
        }
        val x0 = box[0]; val y0 = box[1]; val x1 = box[2]; val y1 = box[3]
        corners[0] = toPxX(x0, y0); corners[1] = toPxY(x0, y0)
        corners[2] = toPxX(x1, y0); corners[3] = toPxY(x1, y0)
        corners[4] = toPxX(x1, y1); corners[5] = toPxY(x1, y1)
        corners[6] = toPxX(x0, y1); corners[7] = toPxY(x0, y1)
        return corners
    }

    /** The turn handle: above the middle of the top edge, away from the box centre; reused each call. */
    private fun turnHandle(b: FloatArray): FloatArray {
        val mx = (b[4] + b[6]) / 2; val my = (b[5] + b[7]) / 2
        val cx = (b[0] + b[4]) / 2; val cy = (b[1] + b[5]) / 2
        val dx = mx - cx; val dy = my - cy
        val l = Math.hypot(dx.toDouble(), dy.toDouble()).toFloat().coerceAtLeast(1f)
        val off = 34 * dp
        turnPos[0] = mx + dx / l * off; turnPos[1] = my + dy / l * off
        return turnPos
    }

    private fun drawFitBox(c: Canvas) {
        val b = boxCorners() ?: return
        boxPaint.color = theme.accent; boxPaint.strokeWidth = 2 * dp
        boxPaint.pathEffect = dash
        boxPath.rewind()
        boxPath.moveTo(b[0], b[1]); boxPath.lineTo(b[2], b[3]); boxPath.lineTo(b[4], b[5]); boxPath.lineTo(b[6], b[7]); boxPath.close()
        c.drawPath(boxPath, boxPaint)
        boxPaint.pathEffect = null
        handlePaint.color = theme.accent
        for (i in 0 until 4) c.drawCircle(b[i * 2], b[i * 2 + 1], 9 * dp, handlePaint)
        val t = turnHandle(b)
        c.drawLine((b[4] + b[6]) / 2, (b[5] + b[7]) / 2, t[0], t[1], boxPaint)
        c.drawCircle(t[0], t[1], 12 * dp, handlePaint)
        handlePaint.color = theme.background
        c.drawCircle(t[0], t[1], 5 * dp, handlePaint)
    }

    /** 0..3 a corner, 4 the turn handle, -1 none; and the finger that holds it. */
    private var grabbed = -1
    private var grabbedId = -1

    private fun handleAt(x: Float, y: Float): Int {
        val b = boxCorners() ?: return -1
        val reach = 30 * dp
        val t = turnHandle(b)
        if (Math.hypot((x - t[0]).toDouble(), (y - t[1]).toDouble()) <= reach) return 4
        for (i in 0 until 4) if (Math.hypot((x - b[i * 2]).toDouble(), (y - b[i * 2 + 1]).toDouble()) <= reach) return i
        return -1
    }

    /**
     * Follow the finger with the grabbed handle. The change is measured from where the handle really is now, not from the
     * finger's last position, so when the fit is held back by its limits the handle stays put and catches up with the
     * finger instead of drifting away from it.
     */
    private fun dragHandle(x: Float, y: Float) {
        val b = boxCorners() ?: return
        var f = fit
        if (grabbed == 4) {
            val cx = (b[0] + b[4]) / 2; val cy = (b[1] + b[5]) / 2
            val t = turnHandle(b)
            val a0 = Math.atan2(-(t[1] - cy).toDouble(), (t[0] - cx).toDouble())
            val a1 = Math.atan2(-(y - cy).toDouble(), (x - cx).toDouble())
            var turn = Math.toDegrees(a1 - a0)
            if (turn > 180) turn -= 360 else if (turn <= -180) turn += 360
            val (px, py) = FitMath.anchorPointUnder(f.scale, f.rotationDeg, f.offsetX, f.offsetY, devX(cx), devY(cy))
            f = fitRotatedAbout(f, px, py, f.rotationDeg + turn)
        } else {
            val o = (grabbed + 2) % 4
            val ox = b[o * 2]; val oy = b[o * 2 + 1]
            val d0 = Math.hypot((b[grabbed * 2] - ox).toDouble(), (b[grabbed * 2 + 1] - oy).toDouble())
            val d1 = Math.hypot((x - ox).toDouble(), (y - oy).toDouble())
            if (d0 > 8 * dp && d1 > 8 * dp) {
                val (px, py) = FitMath.anchorPointUnder(f.scale, f.rotationDeg, f.offsetX, f.offsetY, devX(ox), devY(oy))
                f = fitScaledAbout(f, px, py, f.scale * d1 / d0)
            }
        }
        fit = f
        onFitChanged?.invoke(fit)
    }

    /** Resize and turn about the middle of the keyboard, for the step buttons (a way to adjust without dragging). */
    fun nudge(scaleFactor: Double, turnDeg: Double) {
        val b = boxCorners() ?: return
        val cx = (b[0] + b[4]) / 2; val cy = (b[1] + b[5]) / 2
        var f = fit
        val (px, py) = FitMath.anchorPointUnder(f.scale, f.rotationDeg, f.offsetX, f.offsetY, devX(cx), devY(cy))
        f = fitScaledAbout(f, px, py, f.scale * scaleFactor)
        f = fitRotatedAbout(f, px, py, f.rotationDeg + turnDeg)
        fit = f
        onFitChanged?.invoke(fit)
    }

    private fun fitTouch(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            grabbed = handleAt(e.x, e.y)
            if (grabbed >= 0) { grabbedId = e.getPointerId(0); fn = 0; return true }
        }
        if (grabbed >= 0) {
            when (e.actionMasked) {
                MotionEvent.ACTION_MOVE -> e.findPointerIndex(grabbedId).let { if (it >= 0) dragHandle(e.getX(it), e.getY(it)) }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> grabbed = -1
                MotionEvent.ACTION_POINTER_UP -> if (e.getPointerId(e.actionIndex) == grabbedId) grabbed = -1
            }
            return true
        }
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

    /**
     * Move, resize and turn the keyboard so the fingers stay on the same points of it, as on a map. With two fingers the
     * keyboard turns and scales about the point of it that lies under the middle of the fingers' old positions, then
     * follows the middle; that similarity maps both old finger positions exactly onto the new ones (limits aside).
     */
    private fun adjust(old: FloatArray, n: Int) {
        var f = fit
        val ox = (0 until n).sumOf { devX(old[it * 2]) } / n
        val oy = (0 until n).sumOf { devY(old[it * 2 + 1]) } / n
        val nx = (0 until n).sumOf { devX(fp[it * 2]) } / n
        val ny = (0 until n).sumOf { devY(fp[it * 2 + 1]) } / n
        if (n == 2) {
            val v0x = devX(old[2]) - devX(old[0]); val v0y = devY(old[3]) - devY(old[1])
            val v1x = devX(fp[2]) - devX(fp[0]); val v1y = devY(fp[3]) - devY(fp[1])
            val l0 = Math.hypot(v0x, v0y); val l1 = Math.hypot(v1x, v1y)
            if (l0 > 1.0 && l1 > 1.0) {
                // The anchor-frame point now under the old midpoint of the fingers.
                val (px, py) = FitMath.anchorPointUnder(f.scale, f.rotationDeg, f.offsetX, f.offsetY, ox, oy)
                f = fitScaledAbout(f, px, py, f.scale * l1 / l0)
                var turn = Math.toDegrees(Math.atan2(v1y, v1x) - Math.atan2(v0y, v0x))
                if (turn > 180) turn -= 360 else if (turn <= -180) turn += 360
                f = fitRotatedAbout(f, px, py, f.rotationDeg + turn)
            }
        }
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
        val size = radius * (0.42f + 0.08f * hintSize)
        for (d in k.darts) {
            val dir = Hints.direction(d.angle, leftHanded, eff.rotationDeg)
            val ux = dir.first
            val uy = dir.second
            var text = Hints.shorten(d.label)
            if (shifted && text.codePointCount(0, text.length) == 1) text = text.uppercase()
            if (text.isBlank() || text == "\u00B7") continue // actions without a glyph (cursor moves) show nothing
            hintPaint.color = if (lit) theme.keyLitText else if (text.codePointAt(0).let { Character.isLetter(it) }) theme.hintLetter else theme.hintSymbol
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

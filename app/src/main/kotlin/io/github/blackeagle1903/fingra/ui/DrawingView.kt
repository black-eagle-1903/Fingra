package io.github.blackeagle1903.fingra.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import io.github.blackeagle1903.fingra.model.Document
import io.github.blackeagle1903.fingra.model.Stroke
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The drawing surface: an infinite canvas that is drawn on with one finger and panned/zoomed
 * with two fingers.
 *
 * Coordinates: strokes live in "world" space. screen = world * scale + translation.
 *
 * Touch rules (designed for finger-only drawing on a small tablet):
 *  - First finger draws. If a second finger lands within [GESTURE_GRACE_MS] the stroke is
 *    discarded and the two fingers pan/zoom instead.
 *  - A finger that lands later during a stroke (e.g. a resting palm) is ignored.
 *  - Touches that look palm-sized are ignored when palm rejection is on.
 *  - The pen width is a *screen* width: zoom in before writing to get thinner lines.
 *
 * Performance notes: no allocations in onDraw except the lazily cached stroke paths.
 */
class DrawingView(context: Context) : View(context) {

    enum class Tool { PEN, ERASER }

    interface Listener {
        /** Strokes were added/removed (content changed). */
        fun onDocumentChanged()

        /** Only the pan/zoom position changed. */
        fun onViewChanged()

        /** Undo/redo availability may have changed. */
        fun onHistoryChanged()

        /** A finger started drawing (used to auto-hide the toolbar). */
        fun onDrawStarted()

        /** The zoom level changed (percent, 100 = one screen pixel per world unit). */
        fun onZoomChanged(percent: Int)
    }

    private enum class Mode { IDLE, DRAWING, GESTURE, WAIT }

    private val density = resources.displayMetrics.density

    var listener: Listener? = null

    var document: Document = Document()
        set(value) {
            field = value
            scale = value.viewScale.coerceIn(MIN_SCALE, MAX_SCALE)
            tx = value.viewTx
            ty = value.viewTy
            cancelInteraction()
            notifyZoom()
            invalidate()
        }

    var tool = Tool.PEN
    var penColor = Color.BLACK

    /** Pen width in screen pixels. */
    var penWidthPx = 2f * density

    var palmRejection = true
    var inputEnabled = true

    /**
     * Low-pass factor for incoming points: 1 = raw input, smaller = smoother but laggier.
     * Removes fingertip jitter; the final raw point is always added so strokes end where the finger lifted.
     */
    var smoothingAlpha = 0.5f

    /** The pen draws this many screen pixels above the fingertip so the finger does not hide the line. */
    var penOffsetPx = 0f

    var gridEnabled = true
        set(value) {
            field = value
            invalidate()
        }

    private var scale = 1f
    private var tx = 0f
    private var ty = 0f

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val gridPaint = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f
        color = GRID_COLOR
    }
    private val cursorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
        color = 0xAA5F6368.toInt()
    }

    // Touch state.
    private var mode = Mode.IDLE
    private val tracked = HashSet<Int>()
    private val ignored = HashSet<Int>()
    private var drawId = -1
    private var strokeStartTime = 0L
    private var activeTool = Tool.PEN
    private var current: Stroke? = null
    private var lastWx = 0f
    private var lastWy = 0f
    private var filteredWx = 0f
    private var filteredWy = 0f
    private var rawWx = 0f
    private var rawWy = 0f
    private var showHead = false
    private var headSx = 0f
    private var headSy = 0f
    private var lastNotifiedPercent = -1
    private val pendingErase = LinkedHashSet<Stroke>()
    private var showEraser = false
    private var eraserSx = 0f
    private var eraserSy = 0f
    private var g0 = -1
    private var g1 = -1
    private var lastCx = 0f
    private var lastCy = 0f
    private var lastDist = 0f

    // ---------------------------------------------------------------- public actions

    fun undo() {
        cancelInteraction()
        if (document.undo()) afterHistoryChange()
    }

    fun redo() {
        cancelInteraction()
        if (document.redo()) afterHistoryChange()
    }

    fun clearPage() {
        cancelInteraction()
        document.clearAll()
        afterHistoryChange()
    }

    /** Frames all strokes in the view, or resets the view when the page is empty. */
    fun fitToContent() {
        val strokes = document.strokes
        if (strokes.isEmpty() || width == 0 || height == 0) {
            scale = 1f
            tx = 0f
            ty = 0f
        } else {
            val box = RectF(strokes[0].bounds)
            for (i in 1 until strokes.size) box.union(strokes[i].bounds)
            val margin = 32f * density
            val bw = max(box.width(), 1f)
            val bh = max(box.height(), 1f)
            scale = min((width - 2 * margin) / bw, (height - 2 * margin) / bh)
                .coerceIn(MIN_SCALE, 4f)
            tx = width / 2f - box.centerX() * scale
            ty = height / 2f - box.centerY() * scale
        }
        storeView()
        notifyZoom()
        listener?.onViewChanged()
        invalidate()
    }

    fun currentScale(): Float = scale

    /** Sets the zoom level around the center of the view. */
    fun zoomTo(target: Float) {
        val cx = width / 2f
        val cy = height / 2f
        val wx = (cx - tx) / scale
        val wy = (cy - ty) / scale
        scale = target.coerceIn(MIN_SCALE, MAX_SCALE)
        tx = cx - wx * scale
        ty = cy - wy * scale
        storeView()
        notifyZoom()
        listener?.onViewChanged()
        invalidate()
    }

    private fun notifyZoom() {
        val percent = (scale * 100f).roundToInt()
        if (percent != lastNotifiedPercent) {
            lastNotifiedPercent = percent
            listener?.onZoomChanged(percent)
        }
    }

    /** Commits a stroke that is in progress (used when the app goes to the background). */
    fun flushPendingStroke() {
        if (mode == Mode.DRAWING) finishStroke()
        resetTracking()
    }

    // ---------------------------------------------------------------- drawing

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(PAPER_COLOR)
        if (gridEnabled) drawGrid(canvas)

        val left = -tx / scale
        val top = -ty / scale
        val right = (width - tx) / scale
        val bottom = (height - ty) / scale

        canvas.save()
        canvas.translate(tx, ty)
        canvas.scale(scale, scale)
        val erasing = pendingErase.isNotEmpty()
        val strokes = document.strokes
        for (i in strokes.indices) {
            val s = strokes[i]
            val pad = s.width / 2f
            val b = s.bounds
            if (b.right + pad < left || b.left - pad > right ||
                b.bottom + pad < top || b.top - pad > bottom
            ) continue
            if (erasing && pendingErase.contains(s)) continue
            drawStroke(canvas, s)
        }
        current?.let { drawStroke(canvas, it) }
        canvas.restore()

        if (showEraser) canvas.drawCircle(eraserSx, eraserSy, ERASER_RADIUS_DP * density, cursorPaint)
        if (showHead) canvas.drawCircle(headSx, headSy, HEAD_RING_DP * density, cursorPaint)
    }

    private fun drawStroke(canvas: Canvas, s: Stroke) {
        strokePaint.color = s.color
        strokePaint.strokeWidth = s.width
        canvas.drawPath(s.path(), strokePaint)
    }

    private fun drawGrid(canvas: Canvas) {
        val step = GRID_DP * density * scale
        if (step < MIN_GRID_STEP_PX) return
        var x = ((tx % step) + step) % step
        while (x < width) {
            canvas.drawLine(x, 0f, x, height.toFloat(), gridPaint)
            x += step
        }
        var y = ((ty % step) + step) % step
        while (y < height) {
            canvas.drawLine(0f, y, width.toFloat(), y, gridPaint)
            y += step
        }
    }

    // ---------------------------------------------------------------- touch handling

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!inputEnabled) return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                resetTracking()
                pointerDown(e, e.actionIndex)
            }
            MotionEvent.ACTION_POINTER_DOWN -> pointerDown(e, e.actionIndex)
            MotionEvent.ACTION_MOVE -> pointerMove(e)
            MotionEvent.ACTION_POINTER_UP -> pointerUp(e, e.actionIndex)
            MotionEvent.ACTION_UP -> {
                pointerUp(e, e.actionIndex)
                resetTracking()
            }
            MotionEvent.ACTION_CANCEL -> cancelInteraction()
        }
        return true
    }

    private fun pointerDown(e: MotionEvent, index: Int) {
        val id = e.getPointerId(index)
        if (palmRejection && isPalm(e, index)) {
            ignored.add(id)
            return
        }
        when (mode) {
            Mode.IDLE -> {
                tracked.add(id)
                startStroke(e, index)
            }
            Mode.DRAWING -> {
                if (e.eventTime - strokeStartTime <= GESTURE_GRACE_MS) {
                    abortStroke()
                    tracked.add(id)
                    startGesture(e)
                } else {
                    ignored.add(id) // e.g. a palm touching down mid-stroke
                }
            }
            else -> ignored.add(id)
        }
    }

    private fun pointerMove(e: MotionEvent) {
        when (mode) {
            Mode.DRAWING -> {
                val i = e.findPointerIndex(drawId)
                if (i < 0) return
                for (h in 0 until e.historySize) {
                    extendStroke(e.getHistoricalX(i, h), e.getHistoricalY(i, h) - penOffsetPx)
                }
                extendStroke(e.getX(i), e.getY(i) - penOffsetPx)
                invalidate()
            }
            Mode.GESTURE -> updateGesture(e)
            else -> Unit
        }
    }

    private fun pointerUp(e: MotionEvent, index: Int) {
        val id = e.getPointerId(index)
        if (ignored.remove(id)) return
        if (!tracked.remove(id)) return
        when (mode) {
            Mode.DRAWING -> {
                finishStroke()
                mode = if (tracked.isEmpty()) Mode.IDLE else Mode.WAIT
            }
            Mode.GESTURE -> {
                if (id == g0 || id == g1) {
                    mode = Mode.WAIT
                    listener?.onViewChanged()
                }
            }
            else -> Unit
        }
        if (tracked.isEmpty()) mode = Mode.IDLE
    }

    private fun isPalm(e: MotionEvent, index: Int): Boolean {
        val major = e.getTouchMajor(index)
        if (major <= 0f) return false // device does not report contact size
        val limitPx = PALM_MM / 25.4f * resources.displayMetrics.xdpi
        return major > limitPx
    }

    private fun resetTracking() {
        tracked.clear()
        ignored.clear()
        mode = Mode.IDLE
        drawId = -1
        g0 = -1
        g1 = -1
    }

    private fun cancelInteraction() {
        abortStroke()
        resetTracking()
        invalidate()
    }

    // ---------------------------------------------------------------- strokes and eraser

    private fun startStroke(e: MotionEvent, index: Int) {
        mode = Mode.DRAWING
        drawId = e.getPointerId(index)
        strokeStartTime = e.eventTime
        activeTool = tool
        val sx = e.getX(index)
        val sy = e.getY(index) - penOffsetPx
        val wx = toWorldX(sx)
        val wy = toWorldY(sy)
        lastWx = wx
        lastWy = wy
        filteredWx = wx
        filteredWy = wy
        rawWx = wx
        rawWy = wy
        if (activeTool == Tool.PEN) {
            val s = Stroke(penColor, penWidthPx / scale)
            s.add(wx, wy)
            current = s
            showHead = penOffsetPx > 0f
            headSx = sx
            headSy = sy
        } else {
            pendingErase.clear()
            showEraser = true
            eraserSx = sx
            eraserSy = sy
            eraseAt(wx, wy)
        }
        listener?.onDrawStarted()
        invalidate()
    }

    private fun extendStroke(sx: Float, sy: Float) {
        val wx = toWorldX(sx)
        val wy = toWorldY(sy)
        if (activeTool == Tool.PEN) {
            val s = current ?: return
            rawWx = wx
            rawWy = wy
            headSx = sx
            headSy = sy
            filteredWx += smoothingAlpha * (wx - filteredWx)
            filteredWy += smoothingAlpha * (wy - filteredWy)
            val dx = filteredWx - lastWx
            val dy = filteredWy - lastWy
            val minDist = MIN_POINT_DISTANCE_PX / scale
            if (dx * dx + dy * dy < minDist * minDist) return
            s.add(filteredWx, filteredWy)
            lastWx = filteredWx
            lastWy = filteredWy
        } else {
            eraserSx = sx
            eraserSy = sy
            val radius = ERASER_RADIUS_DP * density / scale
            val dist = hypot(wx - lastWx, wy - lastWy)
            val steps = max(1, ceil(dist / (radius / 2f)).toInt())
            for (k in 1..steps) {
                val t = k / steps.toFloat()
                eraseAt(lastWx + (wx - lastWx) * t, lastWy + (wy - lastWy) * t)
            }
            lastWx = wx
            lastWy = wy
        }
    }

    private fun eraseAt(wx: Float, wy: Float) {
        val radius = ERASER_RADIUS_DP * density / scale
        for (s in document.strokes) {
            if (s.hits(wx, wy, radius)) pendingErase.add(s)
        }
    }

    private fun finishStroke() {
        if (activeTool == Tool.PEN) {
            val s = current
            current = null
            if (s != null && s.pointCount > 0) {
                // Smoothing lags behind the finger; finish exactly where the finger lifted.
                if (rawWx != lastWx || rawWy != lastWy) s.add(rawWx, rawWy)
                s.trim()
                document.addStroke(s)
                listener?.onDocumentChanged()
                listener?.onHistoryChanged()
            }
            showHead = false
        } else {
            showEraser = false
            if (pendingErase.isNotEmpty()) {
                document.removeStrokes(ArrayList(pendingErase))
                pendingErase.clear()
                listener?.onDocumentChanged()
                listener?.onHistoryChanged()
            }
        }
        invalidate()
    }

    private fun abortStroke() {
        current = null
        pendingErase.clear()
        showEraser = false
        showHead = false
    }

    private fun afterHistoryChange() {
        invalidate()
        listener?.onDocumentChanged()
        listener?.onHistoryChanged()
    }

    // ---------------------------------------------------------------- pan / zoom

    private fun startGesture(e: MotionEvent) {
        val ids = tracked.toIntArray()
        g0 = ids[0]
        g1 = ids[1]
        mode = Mode.GESTURE
        rebaseGesture(e)
    }

    private fun rebaseGesture(e: MotionEvent) {
        val i0 = e.findPointerIndex(g0)
        val i1 = e.findPointerIndex(g1)
        if (i0 < 0 || i1 < 0) return
        lastCx = (e.getX(i0) + e.getX(i1)) / 2f
        lastCy = (e.getY(i0) + e.getY(i1)) / 2f
        lastDist = hypot(e.getX(i0) - e.getX(i1), e.getY(i0) - e.getY(i1))
    }

    private fun updateGesture(e: MotionEvent) {
        val i0 = e.findPointerIndex(g0)
        val i1 = e.findPointerIndex(g1)
        if (i0 < 0 || i1 < 0) return
        val cx = (e.getX(i0) + e.getX(i1)) / 2f
        val cy = (e.getY(i0) + e.getY(i1)) / 2f
        val dist = hypot(e.getX(i0) - e.getX(i1), e.getY(i0) - e.getY(i1))
        if (lastDist > 1f && dist > 1f) {
            // Keep the world point that was under the previous focus under the new focus.
            val wx = (lastCx - tx) / scale
            val wy = (lastCy - ty) / scale
            scale = (scale * dist / lastDist).coerceIn(MIN_SCALE, MAX_SCALE)
            tx = cx - wx * scale
            ty = cy - wy * scale
        }
        lastCx = cx
        lastCy = cy
        lastDist = dist
        storeView()
        notifyZoom()
        invalidate()
    }

    private fun storeView() {
        document.viewScale = scale
        document.viewTx = tx
        document.viewTy = ty
    }

    private fun toWorldX(sx: Float) = (sx - tx) / scale

    private fun toWorldY(sy: Float) = (sy - ty) / scale

    private companion object {
        const val MIN_SCALE = 0.1f
        const val MAX_SCALE = 16f
        const val GESTURE_GRACE_MS = 150L
        const val MIN_POINT_DISTANCE_PX = 0.7f
        const val ERASER_RADIUS_DP = 12f
        const val HEAD_RING_DP = 7f
        const val PALM_MM = 16f
        const val GRID_DP = 32f
        const val MIN_GRID_STEP_PX = 10f
        const val PAPER_COLOR = 0xFFFFFDF8.toInt()
        const val GRID_COLOR = 0xFFE1E6EE.toInt()
    }
}

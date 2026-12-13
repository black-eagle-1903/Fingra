package io.github.blackeagle1903.fingra.model

import android.graphics.Path
import android.graphics.RectF

/**
 * One freehand stroke.
 *
 * Points are stored in *world* coordinates as a flat array (x0, y0, x1, y1, ...).
 * [width] is also in world units, so zooming in before writing produces a visually thinner line.
 */
class Stroke(val color: Int, val width: Float) {

    private var pts = FloatArray(64)

    var pointCount = 0
        private set

    /** Bounding box of the points (does not include the pen width). */
    val bounds = RectF()

    private var cachedPath: Path? = null

    fun add(x: Float, y: Float) {
        if (pointCount * 2 + 2 > pts.size) pts = pts.copyOf(pts.size * 2)
        pts[pointCount * 2] = x
        pts[pointCount * 2 + 1] = y
        if (pointCount == 0) bounds.set(x, y, x, y) else bounds.union(x, y)
        pointCount++
        cachedPath = null
    }

    fun x(i: Int): Float = pts[i * 2]

    fun y(i: Int): Float = pts[i * 2 + 1]

    /** Releases spare capacity once the stroke is finished. */
    fun trim() {
        val needed = maxOf(pointCount * 2, 2)
        if (pts.size > needed) pts = pts.copyOf(needed)
    }

    /** Returns a smoothed path (quadratic curves through segment midpoints). Cached. */
    fun path(): Path {
        cachedPath?.let { return it }
        val p = Path()
        when {
            pointCount == 0 -> Unit
            pointCount == 1 -> {
                // A zero-length segment with round caps renders as a dot.
                p.moveTo(x(0), y(0))
                p.lineTo(x(0) + 0.01f, y(0))
            }
            else -> {
                p.moveTo(x(0), y(0))
                for (i in 1 until pointCount - 1) {
                    val mx = (x(i) + x(i + 1)) / 2f
                    val my = (y(i) + y(i + 1)) / 2f
                    p.quadTo(x(i), y(i), mx, my)
                }
                p.lineTo(x(pointCount - 1), y(pointCount - 1))
            }
        }
        cachedPath = p
        return p
    }

    /** True if the circle (px, py, radius) touches this stroke. All values in world units. */
    fun hits(px: Float, py: Float, radius: Float): Boolean {
        val r = radius + width / 2f
        if (px < bounds.left - r || px > bounds.right + r ||
            py < bounds.top - r || py > bounds.bottom + r
        ) return false
        if (pointCount == 1) {
            val dx = px - x(0)
            val dy = py - y(0)
            return dx * dx + dy * dy <= r * r
        }
        val r2 = r * r
        for (i in 0 until pointCount - 1) {
            if (segmentDistanceSquared(px, py, x(i), y(i), x(i + 1), y(i + 1)) <= r2) return true
        }
        return false
    }

    private fun segmentDistanceSquared(
        px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float
    ): Float {
        val abx = bx - ax
        val aby = by - ay
        val len2 = abx * abx + aby * aby
        var t = if (len2 == 0f) 0f else ((px - ax) * abx + (py - ay) * aby) / len2
        t = t.coerceIn(0f, 1f)
        val cx = ax + t * abx
        val cy = ay + t * aby
        val dx = px - cx
        val dy = py - cy
        return dx * dx + dy * dy
    }
}

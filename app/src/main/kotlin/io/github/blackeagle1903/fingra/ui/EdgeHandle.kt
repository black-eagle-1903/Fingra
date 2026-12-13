package io.github.blackeagle1903.fingra.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View

/**
 * Small semi-transparent tab at the screen edge. It stays visible while the toolbar is hidden;
 * tapping it brings the toolbar back.
 */
class EdgeHandle(context: Context) : View(context) {

    /** True when the toolbar (and therefore this handle) is on the right edge. */
    var onRight = false
        set(value) {
            field = value
            invalidate()
        }

    private val density = resources.displayMetrics.density

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99303846.toInt() }
    private val arrow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
        strokeWidth = 3f * density
        strokeCap = Paint.Cap.ROUND
    }

    init {
        contentDescription = "Show toolbar"
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val r = w
        // Draw an oversized rounded rect so only the corners facing the canvas are rounded.
        if (onRight) canvas.drawRoundRect(0f, 0f, w + r, h, r, r, bgPaint)
        else canvas.drawRoundRect(-r, 0f, w, h, r, r, bgPaint)

        val cx = w / 2f
        val cy = h / 2f
        val s = 7f * density
        // Chevron points toward the canvas side where the toolbar will slide in from.
        val dir = if (onRight) -1f else 1f
        canvas.drawLine(cx - dir * s / 2f, cy - s, cx + dir * s / 2f, cy, arrow)
        canvas.drawLine(cx + dir * s / 2f, cy, cx - dir * s / 2f, cy + s, arrow)
    }
}

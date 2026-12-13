package io.github.blackeagle1903.fingra.ui

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import io.github.blackeagle1903.fingra.R

/**
 * Vertical tool strip. Built in code (no XML layouts, no extra libraries) to stay lightweight.
 * It sits beside the canvas, never on top of it, so resting a hand on it cannot draw.
 */
class ToolbarView(context: Context, private val callbacks: Callbacks) : ScrollView(context) {

    interface Callbacks {
        fun onToolSelected(tool: DrawingView.Tool)
        fun onColorSelected(index: Int)
        fun onSizeClicked()
        fun onUndo()
        fun onRedo()
        fun onFit()
        fun onZoomCycle()
        fun onMenu()
    }

    private val density = resources.displayMetrics.density
    private val penButton: Button
    private val eraserButton: Button
    private val undoButton: Button
    private val redoButton: Button
    private val zoomButton: Button
    private val swatches = ArrayList<View>()
    private var selectedColor = 0

    init {
        setBackgroundColor(BACKGROUND)
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }

        penButton = addButton(column, R.string.tool_pen) { callbacks.onToolSelected(DrawingView.Tool.PEN) }
        eraserButton = addButton(column, R.string.tool_eraser) { callbacks.onToolSelected(DrawingView.Tool.ERASER) }

        for (i in COLORS.indices) {
            val swatch = View(context)
            val lp = LinearLayout.LayoutParams(dp(36), dp(36))
            lp.gravity = android.view.Gravity.CENTER_HORIZONTAL
            lp.topMargin = dp(6)
            swatch.setOnClickListener { callbacks.onColorSelected(i) }
            column.addView(swatch, lp)
            swatches.add(swatch)
        }

        addButton(column, R.string.action_size) { callbacks.onSizeClicked() }.also { spaceAbove(it) }
        undoButton = addButton(column, R.string.action_undo) { callbacks.onUndo() }.also { spaceAbove(it) }
        redoButton = addButton(column, R.string.action_redo) { callbacks.onRedo() }
        addButton(column, R.string.action_fit) { callbacks.onFit() }.also { spaceAbove(it) }
        zoomButton = addButton(column, R.string.zoom_fmt) { callbacks.onZoomCycle() }
        addButton(column, R.string.action_menu) { callbacks.onMenu() }

        addView(column, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setTool(DrawingView.Tool.PEN)
        setColorIndex(0)
        setHistoryState(canUndo = false, canRedo = false)
    }

    fun setTool(tool: DrawingView.Tool) {
        style(penButton, tool == DrawingView.Tool.PEN)
        style(eraserButton, tool == DrawingView.Tool.ERASER)
    }

    fun setColorIndex(index: Int) {
        selectedColor = index.coerceIn(0, COLORS.size - 1)
        for (i in swatches.indices) {
            val d = GradientDrawable()
            d.shape = GradientDrawable.OVAL
            d.setColor(COLORS[i])
            if (i == selectedColor) d.setStroke(dp(3), ACCENT) else d.setStroke(dp(1), 0xFFB0B4BC.toInt())
            swatches[i].background = d
        }
    }

    fun setZoomPercent(percent: Int) {
        zoomButton.text = context.getString(R.string.zoom_fmt, percent)
    }

    fun setHistoryState(canUndo: Boolean, canRedo: Boolean) {
        undoButton.isEnabled = canUndo
        undoButton.alpha = if (canUndo) 1f else 0.4f
        redoButton.isEnabled = canRedo
        redoButton.alpha = if (canRedo) 1f else 0.4f
    }

    private fun addButton(parent: LinearLayout, labelRes: Int, onClick: () -> Unit): Button {
        val b = Button(context)
        b.setText(labelRes)
        b.isAllCaps = false
        b.textSize = 13f
        b.minHeight = dp(52)
        b.minimumHeight = dp(52)
        b.setPadding(dp(2), 0, dp(2), 0)
        b.setOnClickListener { onClick() }
        style(b, false)
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.topMargin = dp(6)
        parent.addView(b, lp)
        return b
    }

    private fun spaceAbove(v: View) {
        (v.layoutParams as LinearLayout.LayoutParams).topMargin = dp(16)
    }

    private fun style(b: Button, selected: Boolean) {
        val d = GradientDrawable()
        d.cornerRadius = dp(10).toFloat()
        d.setColor(if (selected) ACCENT else 0xFFE1E4EB.toInt())
        b.background = d
        b.setTextColor(if (selected) Color.WHITE else 0xFF1F2430.toInt())
    }

    private fun dp(v: Int): Int = (v * density + 0.5f).toInt()

    companion object {
        /** Pen palette: black, blue, red, green, purple. */
        val COLORS = intArrayOf(
            0xFF1A1A1A.toInt(),
            0xFF1565C0.toInt(),
            0xFFC62828.toInt(),
            0xFF2E7D32.toInt(),
            0xFF6A1B9A.toInt()
        )
        const val ACCENT = 0xFF1565C0.toInt()
        const val BACKGROUND = 0xFFF2F3F7.toInt()
        const val WIDTH_DP = 84
    }
}

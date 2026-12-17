package ir.tipstopnetwork.tipvoice.service

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View

/**
 * Bottom-centre ✕ shown while the bubble is dragged; dropping the bubble on it
 * hides the bubble for this keyboard session only. Drawn by hand (no icon font)
 * in TipsTopNetwork brand tokens; highlights when the bubble is over it.
 */
class DismissTargetView(context: Context) : View(context) {

    var highlighted: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val crossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val density = resources.displayMetrics.density
        val cx = width / 2f
        val cy = height / 2f
        val radius = minOf(width, height) / 2f - 3f * density
        // Brand dark surface; error red fill when the bubble is over the target.
        fillPaint.color = if (highlighted) ERROR_COLOR else SURFACE_COLOR
        canvas.drawCircle(cx, cy, radius, fillPaint)
        ringPaint.color = if (highlighted) ERROR_COLOR else ACCENT_COLOR
        ringPaint.strokeWidth = 2f * density
        canvas.drawCircle(cx, cy, radius, ringPaint)
        crossPaint.color = TEXT_COLOR
        crossPaint.strokeWidth = 4f * density
        val arm = radius * 0.42f
        canvas.drawLine(cx - arm, cy - arm, cx + arm, cy + arm, crossPaint)
        canvas.drawLine(cx + arm, cy - arm, cx - arm, cy + arm, crossPaint)
    }

    companion object {
        private const val SURFACE_COLOR = 0xFF131C2E.toInt()
        private const val ACCENT_COLOR = 0xFF2196F3.toInt()
        private const val ERROR_COLOR = 0xFFFF3344.toInt()
        private const val TEXT_COLOR = 0xFFE8EEF7.toInt()
    }
}

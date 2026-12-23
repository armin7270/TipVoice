package ir.tipstopnetwork.tipvoice.service

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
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
        // Liquid-glass brand disc: dark-blue gradient with a soft cyan glow;
        // error-red gradient when the bubble is over the target.
        fillPaint.shader = LinearGradient(
            cx, cy - radius, cx, cy + radius,
            if (highlighted) ERROR_LIGHT else GLASS_TOP,
            if (highlighted) ERROR_COLOR else GLASS_BOTTOM,
            Shader.TileMode.CLAMP,
        )
        fillPaint.setShadowLayer(10f * density, 0f, 3f * density, GLOW_COLOR)
        canvas.drawCircle(cx, cy, radius, fillPaint)
        fillPaint.shader = null
        fillPaint.clearShadowLayer()
        ringPaint.shader = LinearGradient(
            cx - radius, cy - radius, cx + radius, cy + radius,
            CYAN_COLOR, ACCENT_COLOR, Shader.TileMode.CLAMP,
        )
        ringPaint.strokeWidth = 2f * density
        canvas.drawCircle(cx, cy, radius, ringPaint)
        ringPaint.shader = null
        crossPaint.shader = LinearGradient(
            cx - radius, cy - radius, cx + radius, cy + radius,
            TEXT_COLOR, ICE_COLOR, Shader.TileMode.CLAMP,
        )
        crossPaint.strokeWidth = 4f * density
        val arm = radius * 0.42f
        canvas.drawLine(cx - arm, cy - arm, cx + arm, cy + arm, crossPaint)
        canvas.drawLine(cx + arm, cy - arm, cx - arm, cy + arm, crossPaint)
        crossPaint.shader = null
    }

    companion object {
        private const val GLASS_TOP = 0xE61B2A4A.toInt()
        private const val GLASS_BOTTOM = 0xE6071A3A.toInt()
        private const val ACCENT_COLOR = 0xFF2563EB.toInt()
        private const val CYAN_COLOR = 0xFF22D3EE.toInt()
        private const val GLOW_COLOR = 0x6638BDF8
        private const val ERROR_COLOR = 0xFFFF3344.toInt()
        private const val ERROR_LIGHT = 0xFFFF6B79.toInt()
        private const val ICE_COLOR = 0xFFC9EFFF.toInt()
        private const val TEXT_COLOR = 0xFFE8EEF7.toInt()
    }
}

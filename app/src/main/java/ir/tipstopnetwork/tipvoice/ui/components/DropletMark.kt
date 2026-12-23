package ir.tipstopnetwork.tipvoice.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.dp
import ir.tipstopnetwork.tipvoice.service.BubbleView

/**
 * Compose version of the floating bubble (same round disc, brand-blue glass and seven white bars as
 * `BubbleView`), used for live previews inside the app. Never a square: it is only the droplet.
 *
 * @param scale 1f is the default overlay size (56 x 56 dp)
 * @param dot 0f full disc with bars .. 1f small bar-less dot (the "shrunk when idle" look)
 */
@Composable
fun DropletMark(
    modifier: Modifier = Modifier,
    scale: Float = 1f,
    alpha: Float = 1f,
    dot: Float = 0f,
    barLevels: List<Float> = BubbleView.BAR_BASE.map { it * 0.6f },
) {
    val w = BubbleView.DROP_W_DP
    val h = BubbleView.DROP_H_DP
    Canvas(modifier.size((w * 1.4f * scale).dp, (h * 1.4f * scale).dp)) {
        val dotK = 1f - dot * (1f - 0.42f)
        val cx = size.width / 2f
        val cy = size.height / 2f
        val dw = w * density * scale * dotK
        val dh = h * density * scale * dotK
        val path = Path().apply {
            // Same round disc as BubbleView.buildDrop, in a 100 x 100 box.
            addOval(androidx.compose.ui.geometry.Rect(2f, 2f, 98f, 98f))
        }
        // Raised glossy Stitch disc: #3B82F6 -> #2563EB -> #004AC6.
        val top = Color(0xFF3B82F6)
        val middle = Color(0xFF2563EB)
        val bottom = Color(0xFF004AC6)
        withTransform({
            translate(cx, cy)
            scale(dw / 96f, dh / 96f, pivot = Offset.Zero)
            translate(-50f, -50f)
        }) {
            drawPath(path, Brush.verticalGradient(listOf(top, middle, bottom), startY = 2f, endY = 98f), alpha = alpha)
            drawPath(
                path,
                Brush.verticalGradient(
                    listOf(Color(0x59FFFFFF), Color(0x14FFFFFF)),
                    startY = 2f, endY = 98f
                ),
                alpha = alpha,
                style = Stroke(width = 1.2f * 96f / dw * density)
            )
        }
        if (dot < 0.5f) {
            val u = dw / 100f
            val peak = Path().apply {
                moveTo(cx - 22f * u, cy - 16f * u); lineTo(cx - 10f * u, cy - 34f * u); lineTo(cx, cy - 16f * u); close()
                moveTo(cx - 4f * u, cy - 16f * u); lineTo(cx + 12f * u, cy - 42f * u); lineTo(cx + 26f * u, cy - 16f * u); close()
            }
            drawPath(peak, Color(0xFFC9EFFF).copy(alpha = alpha * (1f - dot)))
        }
        val barAlpha = alpha * (1f - dot)
        if (barAlpha > 0.01f) {
            val bw = dw * 0.064f
            val gap = dw * 0.115f
            val maxH = dh * 0.34f
            val midY = cy + dh * 0.16f
            val n = barLevels.size
            for (i in 0 until n) {
                val x = cx + (i - (n - 1) / 2f) * gap
                val bh = (barLevels[i] * maxH).coerceAtLeast(bw)
                drawLine(
                    Color.White.copy(alpha = barAlpha),
                    Offset(x, midY - bh / 2f + bw / 2f),
                    Offset(x, midY + bh / 2f - bw / 2f),
                    strokeWidth = bw,
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

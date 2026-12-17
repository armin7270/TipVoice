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
import ir.tipstopnetwork.tipvoice.ui.theme.Hd

/**
 * Compose version of the floating droplet (same silhouette, aqua glass and seven white bars as
 * `BubbleView`), used for live previews inside the app. Never a square: it is only the droplet.
 *
 * @param scale 1f is the default overlay size (46 x 56 dp)
 * @param dot 0f full droplet with bars .. 1f small bar-less dot (the "shrunk when idle" look)
 */
@Composable
fun DropletMark(
    modifier: Modifier = Modifier,
    scale: Float = 1f,
    alpha: Float = 1f,
    dot: Float = 0f,
    barLevels: List<Float> = BubbleView.BAR_BASE.map { it * 0.6f },
) {
    val night = Hd.colors.isDark
    val w = BubbleView.DROP_W_DP
    val h = BubbleView.DROP_H_DP
    Canvas(modifier.size((w * 1.4f * scale).dp, (h * 1.4f * scale).dp)) {
        val dotK = 1f - dot * (1f - 0.42f)
        val cx = size.width / 2f
        val cy = size.height / 2f
        val dw = w * density * scale * dotK
        val dh = h * density * scale * dotK
        val path = Path().apply {
            // Same cubic outline as BubbleView.buildDrop, in a 100 x 100 box.
            moveTo(50f, 2f)
            cubicTo(74f, 2f, 92f, 38f, 92f, 62f)
            cubicTo(92f, 82f, 76f, 94f, 60f, 98f)
            cubicTo(56f, 99f, 52f, 99f, 48f, 97f)
            cubicTo(26f, 92f, 8f, 80f, 8f, 62f)
            cubicTo(8f, 38f, 26f, 2f, 50f, 2f)
            close()
        }
        val top = if (night) Color(0xFF7FE0CC) else Color(0xFFCFF5EC)
        val bottom = if (night) Color(0xFF2FA791) else Color(0xFF86DCC9)
        withTransform({
            translate(cx, cy)
            scale(dw / 84f, dh / 96f, pivot = Offset.Zero)
            translate(-50f, -50f)
        }) {
            drawPath(path, Brush.verticalGradient(listOf(top, bottom), startY = 2f, endY = 98f), alpha = alpha)
            drawPath(
                path,
                Brush.verticalGradient(
                    listOf(Color(0xB3FFFFFF), if (night) Color(0x22FFFFFF) else Color(0x55FFFFFF)),
                    startY = 2f, endY = 98f
                ),
                alpha = alpha,
                style = Stroke(width = 1.2f * 84f / dw * density)
            )
        }
        val barAlpha = alpha * (1f - dot)
        if (barAlpha > 0.01f) {
            val bw = dw * 0.064f
            val gap = dw * 0.115f
            val maxH = dh * 0.52f
            val midY = cy + dh * 0.04f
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

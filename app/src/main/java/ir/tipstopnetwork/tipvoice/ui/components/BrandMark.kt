package ir.tipstopnetwork.tipvoice.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ir.tipstopnetwork.tipvoice.ui.theme.Hd

/**
 * The single TipsTopNetwork brand mark: the icy-blue double peak on deep brand blue.
 * Geometry is the exact brand SVG (brand/svg/logo-peak.svg, 512 box):
 * small peak (83.5,406) (187,226) (269.8,406) in #9BE7FB -> #35B6E9,
 * large peak (200.8,406) (283.6,106) (428.5,406) in #FFFFFF -> #C9EFFF,
 * soft glow #38BDF8. Never draw a second logo; reuse this everywhere.
 */
object BrandColors {
    val DeepTop = Color(0xFF0B2A5B)
    val DeepBottom = Color(0xFF071A3A)
    val SmallTop = Color(0xFF9BE7FB)
    val SmallBottom = Color(0xFF35B6E9)
    val LargeTop = Color(0xFFFFFFFF)
    val LargeBottom = Color(0xFFC9EFFF)
    val Glow = Color(0xFF38BDF8)
}

/** Just the double peak, drawn with Canvas in the 512-unit brand box. */
@Composable
fun PeakMark(modifier: Modifier = Modifier, size: Dp = 28.dp) {
    Canvas(
        modifier
            .size(size)
            .semantics { contentDescription = "TipsTopNetwork" }
    ) {
        val k = this.size.minDimension / 512f
        fun peak(points: List<Pair<Float, Float>>): Path = Path().apply {
            moveTo(points[0].first * k, points[0].second * k)
            lineTo(points[1].first * k, points[1].second * k)
            lineTo(points[2].first * k, points[2].second * k)
            close()
        }
        val small = peak(listOf(83.5f to 406f, 187f to 226f, 269.8f to 406f))
        val large = peak(listOf(200.8f to 406f, 283.6f to 106f, 428.5f to 406f))
        // Soft glow: translucent #38BDF8 strokes under the peaks (no blur in Canvas).
        val glowStroke = Stroke(width = 26f * k)
        drawPath(small, BrandColors.Glow.copy(alpha = 0.28f), style = glowStroke)
        drawPath(large, BrandColors.Glow.copy(alpha = 0.28f), style = glowStroke)
        drawPath(
            small,
            Brush.verticalGradient(
                listOf(BrandColors.SmallTop, BrandColors.SmallBottom),
                startY = 226f * k, endY = 406f * k,
            ),
        )
        drawPath(
            large,
            Brush.verticalGradient(
                listOf(BrandColors.LargeTop, BrandColors.LargeBottom),
                startY = 106f * k, endY = 406f * k,
            ),
        )
    }
}

/**
 * Full brand lockup: peak on a deep-blue Liquid Glass tile next to the wordmarks.
 * [compact] shows only "TipVoice" (headers); the full form adds "TipsTopNetwork".
 */
@Composable
fun BrandMark(modifier: Modifier = Modifier, compact: Boolean = false) {
    val tile = if (compact) 34.dp else 44.dp
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(tile)
                .clip(RoundedCornerShape(12.dp))
                .background(Brush.verticalGradient(listOf(BrandColors.DeepTop, BrandColors.DeepBottom)))
                .border(1.dp, BrandColors.Glow.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                .padding(tile * 0.16f),
            contentAlignment = Alignment.Center,
        ) {
            PeakMark(size = tile * 0.68f)
        }
        Spacer(Modifier.width(10.dp))
        Column {
            Text(
                "TipVoice",
                style = if (compact) MaterialTheme.typography.titleMedium
                        else MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = Hd.colors.textPrimary,
            )
            if (!compact) {
                Text(
                    "TipsTopNetwork",
                    style = MaterialTheme.typography.labelMedium,
                    color = Hd.colors.textSecondary,
                )
            }
        }
    }
}

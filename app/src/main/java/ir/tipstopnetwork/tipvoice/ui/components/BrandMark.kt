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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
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
 * Full brand lockup: the unified peak on the raised glossy blue disc from the
 * approved Stitch design, next to the wordmarks. [compact] is for headers.
 */
@Composable
fun BrandMark(modifier: Modifier = Modifier, compact: Boolean = false) {
    val tile = if (compact) 44.dp else 96.dp
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        BrandDisc(size = tile)
        Spacer(Modifier.width(if (compact) 12.dp else 16.dp))
        Column {
            Text(
                "TipVoice",
                style = if (compact) MaterialTheme.typography.headlineSmall
                        else MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
                color = Hd.colors.textPrimary,
            )
            Text(
                if (compact) ir.tipstopnetwork.tipvoice.ui.t("ساخته TipsTopNetwork", "by TipsTopNetwork")
                else ir.tipstopnetwork.tipvoice.ui.t("از مجموعه TipsTopNetwork", "by TipsTopNetwork"),
                style = MaterialTheme.typography.bodyMedium,
                color = Hd.colors.textSecondary,
            )
        }
    }
}

/** Raised glossy blue disc carrying the one TipsTopNetwork peak. */
@Composable
fun BrandDisc(size: androidx.compose.ui.unit.Dp = 44.dp, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(size)
            .shadow(10.dp, CircleShape, clip = false, ambientColor = Color(0xFF3B82F6).copy(alpha = 0.35f), spotColor = Color(0xFF3B82F6).copy(alpha = 0.35f))
            .clip(CircleShape)
            .background(Brush.verticalGradient(listOf(Color(0xFF3B82F6), Color(0xFF2563EB), Color(0xFF004AC6))))
            .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.35f), Color.White.copy(alpha = 0.08f))), CircleShape)
            .padding(size * 0.18f),
        contentAlignment = Alignment.Center,
    ) {
        PeakMark(size = size * 0.64f)
    }
}

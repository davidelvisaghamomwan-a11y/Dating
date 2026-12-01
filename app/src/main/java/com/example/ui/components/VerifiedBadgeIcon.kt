package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

val KindredVerifiedBlue = Color(0xFF0095F6)

/**
 * Instagram / Kindred style scalloped blue checkmark badge.
 */
@Composable
fun VerifiedBadgeIcon(
    modifier: Modifier = Modifier,
    size: Dp = 16.dp,
    badgeColor: Color = KindredVerifiedBlue,
    checkColor: Color = Color.White
) {
    val cd = stringResource(R.string.verified_badge_cd)
    Canvas(
        modifier = modifier
            .size(size)
            .semantics {
                contentDescription = cd
            }
    ) {
        val w = this.size.width
        val h = this.size.height
        val cx = w / 2f
        val cy = h / 2f
        val outerR = minOf(w, h) * 0.49f
        val innerR = outerR * 0.77f
        val lobes = 12
        val totalSamples = lobes * 6

        val sealPath = Path()
        for (i in 0 until totalSamples) {
            val angle = (i.toDouble() / totalSamples) * 2.0 * PI
            val wave = (cos(angle * lobes) + 1.0) * 0.5
            val r = innerR + (outerR - innerR) * wave.toFloat()
            val x = cx + r * cos(angle).toFloat()
            val y = cy + r * sin(angle).toFloat()
            if (i == 0) sealPath.moveTo(x, y) else sealPath.lineTo(x, y)
        }
        sealPath.close()
        drawPath(path = sealPath, color = badgeColor)

        val checkPath = Path().apply {
            moveTo(w * 0.30f, h * 0.52f)
            lineTo(w * 0.44f, h * 0.66f)
            lineTo(w * 0.72f, h * 0.36f)
        }
        drawPath(
            path = checkPath,
            color = checkColor,
            style = Stroke(
                width = (minOf(w, h) * 0.135f).coerceAtLeast(1.6f),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )
    }
}

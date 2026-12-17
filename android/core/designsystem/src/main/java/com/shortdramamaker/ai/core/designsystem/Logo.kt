package com.shortdramamaker.ai.core.designsystem

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Original logo mark: clapperboard with a play button and AI sparkles (vector, no assets). */
@Composable
fun AppLogoMark(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val grad = Brush.linearGradient(listOf(SdmColors.ElectricPurple, SdmColors.VibrantPink), Offset.Zero, Offset(w, h))
        // board
        drawRoundRect(grad, topLeft = Offset(w * 0.06f, h * 0.30f), size = Size(w * 0.80f, h * 0.62f),
            cornerRadius = CornerRadius(w * 0.12f))
        // clapper stick with stripes
        val stick = Path().apply {
            moveTo(w * 0.06f, h * 0.26f); lineTo(w * 0.80f, h * 0.10f); lineTo(w * 0.84f, h * 0.24f)
            lineTo(w * 0.10f, h * 0.40f); close()
        }
        drawPath(stick, grad)
        for (i in 0..2) {
            val x = w * (0.20f + i * 0.20f)
            drawLine(Color.White.copy(alpha = 0.85f), Offset(x, h * 0.36f - i * h * 0.044f),
                Offset(x + w * 0.08f, h * 0.20f - i * h * 0.044f), strokeWidth = w * 0.04f)
        }
        // play button
        val play = Path().apply {
            moveTo(w * 0.36f, h * 0.45f); lineTo(w * 0.62f, h * 0.61f); lineTo(w * 0.36f, h * 0.77f); close()
        }
        drawPath(play, Color.White)
        sparkle(Offset(w * 0.88f, h * 0.10f), w * 0.10f, SdmColors.Cyan)
        sparkle(Offset(w * 0.95f, h * 0.36f), w * 0.06f, Color.White)
    }
}

private fun DrawScope.sparkle(c: Offset, r: Float, color: Color) {
    val p = Path().apply {
        moveTo(c.x, c.y - r); quadraticTo(c.x, c.y, c.x + r, c.y); quadraticTo(c.x, c.y, c.x, c.y + r)
        quadraticTo(c.x, c.y, c.x - r, c.y); quadraticTo(c.x, c.y, c.x, c.y - r); close()
    }
    drawPath(p, color)
}

@Composable
fun AppLogo(modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        AppLogoMark(Modifier.size(32.dp))
        Spacer(Modifier.width(8.dp))
        Text("Short Drama Maker", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
    }
}

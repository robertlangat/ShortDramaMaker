package com.shortdramamaker.ai.core.designsystem

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private val STYLE_PALETTES = mapOf(
    "cinematic_realistic" to listOf(Color(0xFF1E1B4B), Color(0xFF8B5CF6), Color(0xFFF59E0B)),
    "photorealistic_drama" to listOf(Color(0xFF292524), Color(0xFFA8A29E), Color(0xFFE7E5E4)),
    "cartoon_3d" to listOf(Color(0xFF22D3EE), Color(0xFFEC4899), Color(0xFFFDE047)),
    "cartoon_2d" to listOf(Color(0xFFFACC15), Color(0xFFF472B6), Color(0xFF60A5FA)),
    "anime_inspired" to listOf(Color(0xFF3B0764), Color(0xFFEC4899), Color(0xFF93C5FD)),
    "african_cartoon" to listOf(Color(0xFFB45309), Color(0xFFFACC15), Color(0xFF16A34A)),
    "clay" to listOf(Color(0xFFFB923C), Color(0xFFFDE68A), Color(0xFF84CC16)),
    "comic_book" to listOf(Color(0xFFDC2626), Color(0xFFFACC15), Color(0xFF1D4ED8)),
    "watercolour" to listOf(Color(0xFFBAE6FD), Color(0xFFFBCFE8), Color(0xFFD9F99D)),
    "stop_motion" to listOf(Color(0xFF78350F), Color(0xFFD97706), Color(0xFFFEF3C7)),
    "fantasy_cinematic" to listOf(Color(0xFF312E81), Color(0xFF22D3EE), Color(0xFFE879F9)),
    "documentary" to listOf(Color(0xFF374151), Color(0xFF9CA3AF), Color(0xFFFCD34D)),
    "romantic_cinematic" to listOf(Color(0xFF831843), Color(0xFFF9A8D4), Color(0xFFFDE68A)),
    "comedy_animation" to listOf(Color(0xFF16A34A), Color(0xFFFACC15), Color(0xFFF97316)),
    "black_and_white" to listOf(Color(0xFF0A0A0A), Color(0xFF737373), Color(0xFFF5F5F5)),
    "childrens_animation" to listOf(Color(0xFF38BDF8), Color(0xFFA3E635), Color(0xFFFDA4AF)),
)

/** Original generated preview art for each visual style (no third-party imagery). */
@Composable
fun StyleThumbnail(style: String, label: String, modifier: Modifier = Modifier, selected: Boolean = false) {
    val colors = STYLE_PALETTES[style] ?: listOf(SdmColors.ElectricPurple, SdmColors.VibrantPink, SdmColors.Cyan)
    Box(modifier.clip(RoundedCornerShape(16.dp))) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.verticalGradient(listOf(colors[0], colors[1])))
            drawCircle(colors[2].copy(alpha = 0.9f), radius = size.minDimension * 0.18f,
                center = Offset(size.width * 0.72f, size.height * 0.28f))
            // hills / silhouette
            drawCircle(colors[0].copy(alpha = 0.85f), radius = size.width * 0.55f,
                center = Offset(size.width * 0.15f, size.height * 1.15f))
            drawCircle(colors[0].copy(alpha = 0.65f), radius = size.width * 0.5f,
                center = Offset(size.width * 0.95f, size.height * 1.2f))
            // a simple figure
            drawCircle(Color.White.copy(alpha = 0.9f), radius = size.minDimension * 0.07f,
                center = Offset(size.width * 0.42f, size.height * 0.52f))
            drawRoundRect(Color.White.copy(alpha = 0.9f), topLeft = Offset(size.width * 0.36f, size.height * 0.6f),
                size = androidx.compose.ui.geometry.Size(size.width * 0.12f, size.height * 0.22f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(12f))
            if (selected) drawRect(SdmColors.Cyan, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 10f))
        }
        Text(label, color = Color.White, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.BottomStart).padding(8.dp))
    }
}

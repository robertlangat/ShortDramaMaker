package com.shortdramamaker.ai.feature.authentication

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.shortdramamaker.ai.core.designsystem.GradientButton
import com.shortdramamaker.ai.core.designsystem.SdmColors
import kotlinx.coroutines.launch

private data class Slide(val title: String, val body: String, val art: Int)

private val SLIDES = listOf(
    Slide("Turn Your Ideas Into Movies", "Type or speak a story idea. AI writes the script, scenes and dialogue.", 0),
    Slide("Create Characters and Bring Them to Life", "Design characters once and keep their look and voice in every episode.", 1),
    Slide("Generate, Edit and Share Your Drama", "Fine-tune any scene, then export for TikTok, Reels, Shorts and more.", 2),
)

@Composable
fun OnboardingScreen(onFinished: () -> Unit) {
    val pager = rememberPagerState { SLIDES.size }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding().padding(24.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onFinished) { Text("Skip") }
        }
        HorizontalPager(pager, modifier = Modifier.weight(1f)) { page ->
            val s = SLIDES[page]
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center) {
                OnboardingArt(s.art, Modifier.fillMaxWidth(0.85f).aspectRatio(1f))
                Spacer(Modifier.height(32.dp))
                Text(s.title, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                Text(s.body, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalArrangement = Arrangement.Center) {
            repeat(SLIDES.size) { i ->
                val w by animateFloatAsState(if (pager.currentPage == i) 24f else 8f, label = "dot")
                Box(Modifier.padding(4.dp).height(8.dp).width(w.dp).clip(CircleShape)
                    .background(if (pager.currentPage == i) SdmColors.ElectricPurple else MaterialTheme.colorScheme.outline))
            }
        }
        GradientButton(
            text = if (pager.currentPage == SLIDES.lastIndex) "Get started" else "Next",
            onClick = {
                if (pager.currentPage == SLIDES.lastIndex) onFinished()
                else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) }
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Original vector illustrations for each onboarding slide. */
@Composable
private fun OnboardingArt(kind: Int, modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width; val h = size.height
        drawCircle(Brush.radialGradient(listOf(SdmColors.ElectricPurple.copy(alpha = 0.5f), Color.Transparent),
            center = Offset(w / 2, h / 2), radius = w / 2), radius = w / 2)
        when (kind) {
            0 -> { // idea bulb turning into a film strip
                drawCircle(SdmColors.VibrantPink, radius = w * 0.16f, center = Offset(w * 0.35f, h * 0.38f))
                drawRect(SdmColors.Cyan, Offset(w * 0.30f, h * 0.52f), Size(w * 0.10f, h * 0.08f))
                for (i in 0..3) {
                    drawRoundRect(Color.White.copy(alpha = 0.9f), Offset(w * (0.52f + i * 0.0f), h * (0.25f + i * 0.13f)),
                        Size(w * 0.30f, h * 0.10f), androidx.compose.ui.geometry.CornerRadius(14f))
                    drawRect(SdmColors.ElectricPurple, Offset(w * 0.55f, h * (0.27f + i * 0.13f)), Size(w * 0.24f, h * 0.06f))
                }
            }
            1 -> { // two characters
                listOf(0.33f to SdmColors.ElectricPurple, 0.67f to SdmColors.VibrantPink).forEach { (x, c) ->
                    drawCircle(c, radius = w * 0.11f, center = Offset(w * x, h * 0.38f))
                    drawRoundRect(c, Offset(w * (x - 0.13f), h * 0.52f), Size(w * 0.26f, h * 0.28f),
                        androidx.compose.ui.geometry.CornerRadius(40f))
                }
                drawCircle(SdmColors.Cyan, radius = w * 0.04f, center = Offset(w * 0.5f, h * 0.22f))
            }
            else -> { // phone with play + share arrows
                drawRoundRect(Color.White.copy(alpha = 0.95f), Offset(w * 0.32f, h * 0.15f), Size(w * 0.36f, h * 0.7f),
                    androidx.compose.ui.geometry.CornerRadius(40f))
                drawRect(Brush.linearGradient(listOf(SdmColors.ElectricPurple, SdmColors.VibrantPink)),
                    Offset(w * 0.35f, h * 0.2f), Size(w * 0.30f, h * 0.58f))
                val p = androidx.compose.ui.graphics.Path().apply {
                    moveTo(w * 0.45f, h * 0.42f); lineTo(w * 0.58f, h * 0.49f); lineTo(w * 0.45f, h * 0.56f); close()
                }
                drawPath(p, Color.White)
                drawCircle(SdmColors.Cyan, radius = w * 0.05f, center = Offset(w * 0.8f, h * 0.3f))
                drawCircle(SdmColors.Cyan, radius = w * 0.05f, center = Offset(w * 0.2f, h * 0.7f))
            }
        }
    }
}

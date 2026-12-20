package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.GovBlueLight
import com.example.ui.theme.GovBlue
import kotlin.math.sin

@Composable
fun WaveformVisualizer(
    isAnalyzing: Boolean,
    amplitude: Float = 0.5f,
    modifier: Modifier = Modifier,
    height: Dp = 80.dp,
    waveColor1: Color = GovBlue,
    waveColor2: Color = GovBlueLight
) {
    val infiniteTransition = rememberInfiniteTransition(label = "waveform_anim")
    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * Math.PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "phase"
    )

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
    ) {
        val barCount = 36
        val barSpacing = size.width / barCount
        val barWidth = barSpacing * 0.55f
        val centerY = size.height / 2f
        val maxBarHeight = size.height * 0.85f

        val brush = Brush.verticalGradient(
            colors = listOf(waveColor1, waveColor2, waveColor1.copy(alpha = 0.6f))
        )

        for (i in 0 until barCount) {
            val normalizedX = i.toFloat() / barCount
            val dynamicFactor = if (isAnalyzing) {
                val wave1 = sin(normalizedX * 10f + phase)
                val wave2 = sin(normalizedX * 6f - phase * 0.8f)
                val combined = (wave1 + wave2) / 2f
                val base = 0.18f + amplitude * 0.6f
                (base + (combined * 0.35f * (0.4f + amplitude))).coerceIn(0.08f, 1f)
            } else {
                0.12f
            }

            val currentHeight = maxBarHeight * dynamicFactor
            val x = i * barSpacing + (barSpacing - barWidth) / 2f
            val top = centerY - currentHeight / 2f

            drawRoundRect(
                brush = brush,
                topLeft = Offset(x, top),
                size = Size(barWidth, currentHeight),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
        }
    }
}

package com.example.localmic.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.localmic.LocalMicService
import kotlin.math.PI
import kotlin.math.sin as ksin

private val TwoPi = (2f * PI.toFloat())
private fun sinF(v: Float): Float = ksin(v.toDouble()).toFloat()

@Composable
fun WaveVisualizer(modifier: Modifier = Modifier) {
    val serviceState by LocalMicService.state.collectAsStateWithLifecycle()
    val isRunning = serviceState.isRunning
    val sensitivityGain = 10.0f
    val audioLevel = (serviceState.audioLevel * sensitivityGain).coerceIn(0f, 1f)
    val animatedAudioLevel by animateFloatAsState(
        targetValue = if (isRunning) audioLevel else 0f,
        label = "audioLevel",
    )
    val waveAlpha by animateFloatAsState(
        targetValue = if (isRunning) 1f else 0f,
        label = "waveAlpha",
        animationSpec = tween(durationMillis = 1000),
    )

    val wavePhase = remember { Animatable(0f) }
    LaunchedEffect(isRunning) {
        if (isRunning) {
            wavePhase.animateTo(
                targetValue = TwoPi,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 4000, easing = LinearEasing),
                )
            )
        } else {
            wavePhase.snapTo(0f)
        }
    }

    val activeColor = MaterialTheme.colorScheme.primary
    val mutedColor = MaterialTheme.colorScheme.outline
    
    val color by animateColorAsState(
        targetValue = if (serviceState.isGated) mutedColor else activeColor,
        label = "waveColor"
    )

    Canvas(modifier = modifier) {
        if (waveAlpha > 0f) {
            val waveAmplitude = maxOf(animatedAudioLevel, 0.03f) * size.height * 0.12f
            val centerY = size.height * 0.55f
            val freqMul = 1.5f
            val phaseOff = 0f

            val fillPath = Path().apply {
                moveTo(0f, size.height)
                val step = if (size.width > 600) 4 else 3
                for (x in 0..size.width.toInt() step step) {
                    val baseAngle = x * freqMul * TwoPi / size.width
                    val y = centerY + (
                        0.7f * sinF(baseAngle + wavePhase.value + phaseOff) +
                        0.3f * sinF(baseAngle * 0.5f + wavePhase.value * 0.7f + phaseOff)
                    ) * waveAmplitude
                    lineTo(x.toFloat(), y)
                }
                lineTo(size.width, size.height)
                close()
            }

            drawPath(
                fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(color.copy(alpha = waveAlpha), Color.Transparent),
                    startY = centerY - waveAmplitude,
                    endY = size.height * 0.85f,
                )
            )

            val strokePath = Path().apply {
                val step = if (size.width > 600) 4 else 3
                var first = true
                for (x in 0..size.width.toInt() step step) {
                    val baseAngle = x * freqMul * TwoPi / size.width
                    val y = centerY + (
                        0.7f * sinF(baseAngle + wavePhase.value + phaseOff) +
                        0.3f * sinF(baseAngle * 0.5f + wavePhase.value * 0.7f + phaseOff)
                    ) * waveAmplitude
                    if (first) {
                        moveTo(x.toFloat(), y)
                        first = false
                    } else {
                        lineTo(x.toFloat(), y)
                    }
                }
            }

            drawPath(
                strokePath,
                color = color,
                alpha = 0.35f * waveAlpha,
                style = Stroke(
                    width = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                )
            )
        }
    }
}

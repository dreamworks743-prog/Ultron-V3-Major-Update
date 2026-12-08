package com.ultron.assistant.feature.designsystem

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class EmblemState {
    IDLE,
    LISTENING,
    THINKING,
    EXECUTING,
    SPEAKING
}

/**
 * Calm circular Ultron emblem supporting state-reactive Compose animations driven
 * strictly by live runtime activity.
 */
@Composable
fun UltronLogo(
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    emblemState: EmblemState = EmblemState.IDLE,
    micLevel: Float = 0f
) {
    val infinite = rememberInfiniteTransition(label = "ultronEmblemPulse")
    val gentlePulse by infinite.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (emblemState) {
                    EmblemState.EXECUTING -> 650
                    EmblemState.THINKING -> 850
                    EmblemState.SPEAKING -> 900
                    else -> 1800
                },
                easing = FastOutSlowInEasing
            ),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseScale"
    )
    val micNorm = ((micLevel + 2f) / 12f).coerceIn(0f, 1f)
    val targetHalo = when (emblemState) {
        EmblemState.LISTENING -> 1.04f + micNorm * 0.22f
        EmblemState.THINKING, EmblemState.EXECUTING, EmblemState.SPEAKING -> gentlePulse
        EmblemState.IDLE -> 1.0f
    }
    val haloScale by animateFloatAsState(
        targetValue = targetHalo,
        animationSpec = spring(stiffness = 380f, dampingRatio = 0.78f),
        label = "emblemHaloScale"
    )

    val colors = MaterialTheme.colorScheme
    val accent = when (emblemState) {
        EmblemState.EXECUTING -> colors.secondary
        EmblemState.IDLE, EmblemState.LISTENING, EmblemState.THINKING, EmblemState.SPEAKING -> colors.primary
    }

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        if (emblemState != EmblemState.IDLE) {
            Box(
                modifier = Modifier
                    .size(size)
                    .scale(haloScale)
                    .background(
                        color = accent.copy(alpha = 0.14f),
                        shape = CircleShape
                    )
            )
        }
        Surface(
            modifier = Modifier.size(size * 0.84f),
            shape = CircleShape,
            color = accent,
            border = BorderStroke(1.dp, accent.copy(alpha = 0.35f))
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = "U",
                    color = colors.onPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = (size.value * 0.40f).sp
                )
            }
        }
    }
}

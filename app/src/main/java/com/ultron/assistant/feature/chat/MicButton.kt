package com.ultron.assistant.feature.chat

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.unit.dp

/**
 * Hold to talk. Disabled rather than hidden when voice is unavailable, with the
 * reason surfaced on tap, so the user learns why instead of wondering.
 */
@Composable
fun MicButton(
    listening: Boolean,
    enabled: Boolean,
    level: Float,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onUnavailable: () -> Unit
) {
    val scale by animateFloatAsState(
        targetValue = if (listening) 1f + (level.coerceIn(0f, 10f) / 40f) else 1f,
        label = "micPulse"
    )

    FilledTonalIconButton(
        modifier = Modifier.size(48.dp).scale(scale),
        onClick = {
            when {
                !enabled -> onUnavailable()
                listening -> onStop()
                else -> onStart()
            }
        },
        colors = if (listening) {
            IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer
            )
        } else {
            IconButtonDefaults.filledTonalIconButtonColors()
        }
    ) {
        Icon(
            imageVector = if (enabled) Icons.Filled.Mic else Icons.Filled.MicOff,
            contentDescription = when {
                !enabled -> "Voice input unavailable"
                listening -> "Stop listening"
                else -> "Start voice input"
            }
        )
    }
}

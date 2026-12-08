package com.ultron.assistant.feature.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

internal data class VoiceHudPresentation(
    val title: String,
    val subtitle: String,
    val latencyLabel: String?
)

internal fun buildVoiceHudPresentation(
    listening: Boolean,
    speaking: Boolean,
    continuousVoiceMode: Boolean,
    partialText: String?,
    lastVoiceAudioDelayMs: Long?
): VoiceHudPresentation {
    val title = when {
        listening -> "Listening"
        speaking -> "Speaking reply"
        continuousVoiceMode -> "Hands-free ready"
        else -> "Voice"
    }
    val subtitle = when {
        listening && !partialText.isNullOrBlank() -> partialText.trim()
        listening -> "Speak naturally · say \"stop\" to pause"
        speaking -> if (continuousVoiceMode) {
            "Will listen again when finished"
        } else {
            "Tap Stop to interrupt"
        }
        continuousVoiceMode -> "Tap Mic to start continuous conversation"
        else -> ""
    }
    val latency = lastVoiceAudioDelayMs?.takeIf { it > 0L }?.let { "${it}ms audio" }
    return VoiceHudPresentation(title = title, subtitle = subtitle, latencyLabel = latency)
}

/**
 * Calm, eye-comfortable Jarvis voice status HUD with Compose-native audio-reactive ring,
 * live partial transcript preview, measured speech-to-audio badge, and hands-free toggle.
 */
@Composable
fun JarvisVoiceHud(
    listening: Boolean,
    speaking: Boolean,
    continuousVoiceMode: Boolean,
    micLevel: Float,
    partialText: String?,
    lastVoiceAudioDelayMs: Long?,
    onStartListening: () -> Unit,
    onToggleContinuous: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = listening || speaking || continuousVoiceMode,
        enter = fadeIn(tween(180)) + expandVertically(tween(200)),
        exit = fadeOut(tween(150)) + shrinkVertically(tween(180)),
        modifier = modifier
    ) {
        val presentation = buildVoiceHudPresentation(
            listening = listening,
            speaking = speaking,
            continuousVoiceMode = continuousVoiceMode,
            partialText = partialText,
            lastVoiceAudioDelayMs = lastVoiceAudioDelayMs
        )

        val infinite = rememberInfiniteTransition(label = "jarvisVoiceOrb")
        val speakPulse by infinite.animateFloat(
            initialValue = 1.0f,
            targetValue = 1.16f,
            animationSpec = infiniteRepeatable(
                animation = tween(900, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "speakPulse"
        )
        val normalizedMic = ((micLevel + 2f) / 12f).coerceIn(0f, 1f)
        val targetScale = when {
            listening -> 1.0f + normalizedMic * 0.28f
            speaking -> speakPulse
            else -> 1.0f
        }
        val ringScale by animateFloatAsState(
            targetValue = targetScale,
            animationSpec = spring(stiffness = 420f, dampingRatio = 0.72f),
            label = "micRingScale"
        )

        val colors = MaterialTheme.colorScheme
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            shape = RoundedCornerShape(18.dp),
            color = colors.surfaceVariant.copy(alpha = 0.55f),
            border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.65f)),
            tonalElevation = 0.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier.size(42.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .scale(ringScale)
                            .background(
                                color = colors.primary.copy(
                                    alpha = when {
                                        listening -> 0.18f
                                        speaking -> 0.14f
                                        else -> 0.08f
                                    }
                                ),
                                shape = CircleShape
                            )
                    )
                    Surface(
                        modifier = Modifier.size(30.dp),
                        shape = CircleShape,
                        color = if (listening || speaking) colors.primaryContainer else colors.surface
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = when {
                                    listening -> Icons.Rounded.Mic
                                    speaking -> Icons.AutoMirrored.Rounded.VolumeUp
                                    else -> Icons.Rounded.GraphicEq
                                },
                                contentDescription = presentation.title,
                                tint = if (listening || speaking) colors.onPrimaryContainer else colors.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = presentation.title,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                            maxLines = 1
                        )
                        if (presentation.latencyLabel != null) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = colors.surface
                            ) {
                                Text(
                                    text = presentation.latencyLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    maxLines = 1
                                )
                            }
                        }
                    }
                    if (presentation.subtitle.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(1.dp))
                        Text(
                            text = presentation.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = continuousVoiceMode,
                        onClick = onToggleContinuous,
                        label = { Text("Loop") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.AllInclusive,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = colors.primaryContainer,
                            selectedLabelColor = colors.onPrimaryContainer,
                            selectedLeadingIconColor = colors.onPrimaryContainer
                        )
                    )

                    if (listening || speaking) {
                        FilledTonalIconButton(
                            onClick = onStop,
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = colors.errorContainer,
                                contentColor = colors.onErrorContainer
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Stop,
                                contentDescription = "Stop voice"
                            )
                        }
                    } else {
                        FilledTonalIconButton(onClick = onStartListening) {
                            Icon(
                                imageVector = Icons.Rounded.Mic,
                                contentDescription = "Start voice conversation"
                            )
                        }
                    }
                }
            }
        }
    }
}

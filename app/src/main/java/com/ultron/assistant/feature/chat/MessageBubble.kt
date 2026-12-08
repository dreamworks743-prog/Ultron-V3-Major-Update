package com.ultron.assistant.feature.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ultron.assistant.domain.model.Message
import com.ultron.assistant.domain.model.MessageRole
import com.ultron.assistant.domain.model.MessageState
import kotlinx.coroutines.delay

@Composable
fun MessageBubble(
    message: Message,
    generating: Boolean,
    thinkingText: String?,
    ttftMs: Long?,
    speaking: Boolean,
    tokensPerSecond: Double? = null,
    onRetry: () -> Unit,
    onCopy: (String) -> Unit,
    onShare: (String) -> Unit,
    onSpeak: () -> Unit,
    onStopSpeaking: () -> Unit,
    onEdit: () -> Unit
) {
    val fromUser = message.role == MessageRole.USER
    if (fromUser) {
        UserMessageBubble(
            message = message,
            onCopy = { onCopy(message.content) },
            onEdit = onEdit
        )
    } else {
        AssistantMessageBlock(
            message = message,
            generating = generating,
            thinkingText = thinkingText,
            ttftMs = ttftMs,
            speaking = speaking,
            tokensPerSecond = tokensPerSecond,
            onRetry = onRetry,
            onCopy = { onCopy(message.content) },
            onShare = { onShare(message.content) },
            onSpeak = onSpeak,
            onStopSpeaking = onStopSpeaking
        )
    }
}

@Composable
private fun UserMessageBubble(
    message: Message,
    onCopy: () -> Unit,
    onEdit: () -> Unit
) {
    var showActions by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.End
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .clip(
                    RoundedCornerShape(
                        topStart = 20.dp,
                        topEnd = 20.dp,
                        bottomStart = 20.dp,
                        bottomEnd = 6.dp
                    )
                )
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                    shape = RoundedCornerShape(
                        topStart = 20.dp,
                        topEnd = 20.dp,
                        bottomStart = 20.dp,
                        bottomEnd = 6.dp
                    )
                )
                .clickable { showActions = !showActions }
                .padding(horizontal = 16.dp, vertical = 11.dp)
        ) {
            Text(
                text = message.content,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        AnimatedVisibility(visible = showActions) {
            Row(
                modifier = Modifier.padding(top = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                ActionIcon(
                    icon = Icons.Outlined.ContentCopy,
                    label = "Copy message",
                    onClick = {
                        onCopy()
                        showActions = false
                    }
                )
                ActionIcon(
                    icon = Icons.Outlined.Edit,
                    label = "Edit and resend",
                    onClick = {
                        onEdit()
                        showActions = false
                    }
                )
            }
        }
    }
}

@Composable
private fun AssistantMessageBlock(
    message: Message,
    generating: Boolean,
    thinkingText: String?,
    ttftMs: Long?,
    speaking: Boolean,
    tokensPerSecond: Double?,
    onRetry: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onSpeak: () -> Unit,
    onStopSpeaking: () -> Unit
) {
    var copied by remember { mutableStateOf(false) }
    var thinkingExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1_800)
            copied = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 680.dp)
            .padding(vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        val headerMeta = remember(message.modelId, message.durationMs, message.tokensOut, ttftMs, generating) {
            buildMetaLabel(message, ttftMs, generating)
        }
        if (headerMeta != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = headerMeta,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (!thinkingText.isNullOrBlank()) {
            ThoughtAccordion(
                thinkingText = thinkingText,
                expanded = thinkingExpanded,
                streaming = generating && message.content.isBlank(),
                onToggle = { thinkingExpanded = !thinkingExpanded }
            )
        }

        if (message.content.isNotBlank()) {
            RichMessageText(message.content)
        }

        if (tokensPerSecond != null && tokensPerSecond > 0.0 && generating) {
            Text(
                text = "\u26a1 ${"%.1f".format(tokensPerSecond)} tok/s",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }

        if (generating && message.content.isBlank()) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(vertical = 4.dp)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = if (!thinkingText.isNullOrBlank()) "Reasoning…" else "Responding…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (message.toolCalls.isNotEmpty()) {
            message.toolCalls.forEach { proposal ->
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                ) {
                    Text(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        text = "Tool proposed: ${proposal.toolName}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }

        when (message.state) {
            MessageState.PARTIAL -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Stopped before completion",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                    if (!generating) {
                        TextButton(onClick = onRetry) {
                            Text("Retry")
                        }
                    }
                }
            }
            MessageState.FAILED -> {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.errorContainer
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = message.errorMessage ?: "Response failed",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        TextButton(onClick = onRetry) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Text("Retry")
                            }
                        }
                    }
                }
            }
            else -> Unit
        }

        if (!generating && message.state != MessageState.FAILED && message.content.isNotBlank()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                ActionIcon(
                    icon = if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                    label = if (copied) "Copied" else "Copy reply",
                    onClick = {
                        onCopy()
                        copied = true
                    }
                )
                ActionIcon(
                    icon = if (speaking) Icons.Outlined.Stop else Icons.AutoMirrored.Outlined.VolumeUp,
                    label = if (speaking) "Stop reading" else "Read aloud",
                    onClick = if (speaking) onStopSpeaking else onSpeak
                )
                ActionIcon(
                    icon = Icons.Outlined.Share,
                    label = "Share reply",
                    onClick = onShare
                )
                ActionIcon(
                    icon = Icons.Outlined.Refresh,
                    label = "Regenerate",
                    onClick = onRetry
                )
            }
        }
    }
}

@Composable
private fun ThoughtAccordion(
    thinkingText: String,
    expanded: Boolean,
    streaming: Boolean,
    onToggle: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (streaming) "Thinking…" else "Thought process",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Icon(
                    imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = if (expanded) "Collapse thoughts" else "Expand thoughts",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }

            AnimatedVisibility(visible = expanded) {
                Text(
                    modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    text = thinkingText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ActionIcon(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(40.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
    }
}

private fun formatModelLabel(rawId: String?): String? {
    if (rawId.isNullOrBlank()) return null
    return when {
        rawId == "ultron-instant" -> "Instant"
        rawId == "@auto" -> "Auto"
        rawId == "@ollama_cloud" -> "Ollama Cloud"
        rawId.startsWith("@ollama_cloud/") -> "Ollama Cloud · ${rawId.removePrefix("@ollama_cloud/")}"
        rawId == "@groq" -> "Groq"
        rawId.startsWith("@groq/") -> "Groq · ${rawId.removePrefix("@groq/")}"
        rawId == "@cerebras" -> "Cerebras"
        rawId.startsWith("@cerebras/") -> "Cerebras · ${rawId.removePrefix("@cerebras/")}"
        rawId == "@openrouter" -> "OpenRouter"
        rawId.startsWith("@openrouter/") -> "OpenRouter · ${rawId.removePrefix("@openrouter/")}"
        rawId == "@gemini" -> "Gemini"
        rawId.startsWith("@gemini/") -> "Gemini · ${rawId.removePrefix("@gemini/")}"
        rawId == "@nvidia" -> "NVIDIA"
        rawId.startsWith("@nvidia/") -> "NVIDIA · ${rawId.removePrefix("@nvidia/")}"
        else -> rawId.removePrefix("@").replaceFirstChar { it.uppercase() }
    }
}

private fun buildMetaLabel(
    message: Message,
    ttftMs: Long?,
    generating: Boolean
): String? {
    val modelShort = formatModelLabel(message.modelId)
    val parts = mutableListOf<String>()
    if (!modelShort.isNullOrBlank()) parts += modelShort
    if (ttftMs != null && generating) {
        parts += "%.1fs TTFT".format(ttftMs / 1000.0)
    }
    if (!generating && message.durationMs != null && message.durationMs > 0) {
        parts += "%.1fs".format(message.durationMs / 1000.0)
    }
    if (!generating && message.tokensPerSecond != null) {
        parts += "%.0f tok/s".format(message.tokensPerSecond)
    }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" • ")
}

package com.ultron.assistant.feature.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ultron.assistant.domain.model.Message
import com.ultron.assistant.feature.designsystem.EmblemState
import com.ultron.assistant.feature.designsystem.UltronLogo
import kotlinx.coroutines.launch

@Composable
fun MessageList(
    messages: List<Message>,
    generating: Boolean,
    speaking: Boolean,
    liveThinkingByMessageId: Map<String, String>,
    liveTtftMsByMessageId: Map<String, Long>,
    liveSpeedByMessageId: Map<String, Double> = emptyMap(),
    onRetry: (String) -> Unit,
    onCopy: (String) -> Unit,
    onShare: (String) -> Unit,
    onSpeak: (String) -> Unit,
    onStopSpeaking: () -> Unit,
    onEdit: (Message) -> Unit,
    onStarterPrompt: (String) -> Unit,
    emblemState: EmblemState = EmblemState.IDLE,
    micLevel: Float = 0f
) {
    if (messages.isEmpty()) {
        EmptyConversation(
            emblemState = emblemState,
            micLevel = micLevel,
            onStarterPrompt = onStarterPrompt
        )
        return
    }

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    val nearBottom by remember {
        derivedStateOf {
            val layout = listState.layoutInfo
            val lastVisible = layout.visibleItemsInfo.lastOrNull()?.index ?: 0
            layout.totalItemsCount == 0 || lastVisible >= layout.totalItemsCount - 2
        }
    }

    // Only auto-follow when a new message is added, or while streaming near bottom.
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    LaunchedEffect(messages.lastOrNull()?.content?.length) {
        if (generating && nearBottom && messages.isNotEmpty()) {
            listState.scrollToItem(messages.lastIndex)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = listState,
            verticalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(
                horizontal = 16.dp,
                vertical = 18.dp
            )
        ) {
            items(
                items = messages,
                key = Message::id
            ) { message ->
                val isLast = message.id == messages.lastOrNull()?.id
                MessageBubble(
                    message = message,
                    generating = generating && isLast,
                    thinkingText = liveThinkingByMessageId[message.id],
                    ttftMs = liveTtftMsByMessageId[message.id],
                    tokensPerSecond = liveSpeedByMessageId[message.id],
                    speaking = speaking,
                    onRetry = { onRetry(message.id) },
                    onCopy = onCopy,
                    onShare = onShare,
                    onSpeak = { onSpeak(message.id) },
                    onStopSpeaking = onStopSpeaking,
                    onEdit = { onEdit(message) }
                )
            }
        }

        AnimatedVisibility(
            visible = !nearBottom,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 12.dp)
        ) {
            SmallFloatingActionButton(
                onClick = {
                    scope.launch {
                        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
                    }
                },
                shape = CircleShape,
                containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                contentColor = MaterialTheme.colorScheme.onSurface
            ) {
                Icon(
                    imageVector = Icons.Outlined.ArrowDownward,
                    contentDescription = "Scroll to latest",
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmptyConversation(
    emblemState: EmblemState,
    micLevel: Float,
    onStarterPrompt: (String) -> Unit
) {
    val starters = remember {
        listOf(
            "How's your new body?" to "Hey Ultron, how's your new body?",
            "Device status" to "/device",
            "Current time" to "/time",
            "5m timer" to "/timer 5m",
            "My memory" to "/memory",
            "Commands" to "/help",
            "Brainstorm" to "Give me 5 practical, original ideas for:"
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.widthIn(max = 460.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            UltronLogo(
                size = 64.dp,
                emblemState = emblemState,
                micLevel = micLevel
            )

            Text(
                text = "What can I help you with?",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface
            )

            Text(
                text = "Ask anything. Speak naturally. Private on your device.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(8.dp))

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                starters.forEach { (title, prompt) ->
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.clickable { onStarterPrompt(prompt) }
                    ) {
                        Row(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
    }
}

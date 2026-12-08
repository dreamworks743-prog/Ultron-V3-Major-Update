package com.ultron.assistant.feature.chat

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.ultron.assistant.domain.model.Message
import com.ultron.assistant.domain.model.MessageRole
import com.ultron.assistant.domain.model.MessageState
import com.ultron.assistant.feature.designsystem.UltronTheme
import org.junit.Rule
import org.junit.Test

class MessageBubbleTest {

    @get:Rule
    val compose = createComposeRule()

    private fun message(
        content: String,
        state: MessageState
    ) = Message(
        id = "m1",
        conversationId = "c1",
        role = MessageRole.ASSISTANT,
        content = content,
        state = state,
        seq = 1,
        modelId = "llama3.2",
        runId = "r1",
        tokensIn = null,
        tokensOut = null,
        durationMs = null,
        errorCode = null,
        errorMessage = null,
        toolCalls = emptyList(),
        createdAt = 0,
        updatedAt = 0
    )

    @Test
    fun partialMessageShowsRetry() {
        compose.setContent {
            UltronTheme {
                MessageBubble(
                    message = message("Partial answer", MessageState.PARTIAL),
                    generating = false,
                    thinkingText = null,
                    ttftMs = null,
                    speaking = false,
                    onRetry = {},
                    onCopy = {},
                    onShare = {},
                    onSpeak = {},
                    onStopSpeaking = {},
                    onEdit = {}
                )
            }
        }

        compose.onNodeWithText("Partial answer").assertIsDisplayed()
        compose.onNodeWithText("Retry").assertIsDisplayed()
    }

    @Test
    fun fencedCodeIsRendered() {
        compose.setContent {
            UltronTheme {
                MessageBubble(
                    message = message(
                        "Example:\n```kotlin\nval x = 1\n```",
                        MessageState.COMPLETE
                    ),
                    generating = false,
                    thinkingText = null,
                    ttftMs = null,
                    speaking = false,
                    onRetry = {},
                    onCopy = {},
                    onShare = {},
                    onSpeak = {},
                    onStopSpeaking = {},
                    onEdit = {}
                )
            }
        }

        compose.onNodeWithText("kotlin").assertIsDisplayed()
        compose.onNodeWithText("val x = 1").assertIsDisplayed()
    }
}

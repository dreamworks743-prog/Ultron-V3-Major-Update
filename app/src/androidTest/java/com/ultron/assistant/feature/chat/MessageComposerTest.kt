package com.ultron.assistant.feature.chat

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.ultron.assistant.feature.designsystem.UltronTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class MessageComposerTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun emptyComposerCannotSend() {
        compose.setContent {
            UltronTheme {
                MessageComposer(
                    text = "",
                    generating = false,
                    sendEnabled = false,
                    attachments = emptyList(),
                    toolsOn = false,
                    fastMode = true,
                    editing = false,
                    listening = false,
                    micLevel = 0f,
                    onTextChanged = {},
                    onSend = {},
                    onStop = {},
                    onPickImage = {},
                    onRemoveAttachment = {},
                    onToggleTools = {},
                    onToggleFastMode = {},
                    onCancelEdit = {},
                    onMicStart = {},
                    onMicStop = {},
                    onMicUnavailable = {}
                )
            }
        }

        compose
            .onNodeWithContentDescription("Send message")
            .assertIsNotEnabled()
    }

    @Test
    fun generatingComposerShowsStop() {
        compose.setContent {
            UltronTheme {
                MessageComposer(
                    text = "",
                    generating = true,
                    sendEnabled = false,
                    attachments = emptyList(),
                    toolsOn = false,
                    fastMode = true,
                    editing = false,
                    listening = false,
                    micLevel = 0f,
                    onTextChanged = {},
                    onSend = {},
                    onStop = {},
                    onPickImage = {},
                    onRemoveAttachment = {},
                    onToggleTools = {},
                    onToggleFastMode = {},
                    onCancelEdit = {},
                    onMicStart = {},
                    onMicStop = {},
                    onMicUnavailable = {}
                )
            }
        }

        compose
            .onNodeWithContentDescription("Stop response")
            .assertIsEnabled()
    }

    @Test
    fun sendActionRunsOnce() {
        var sends = 0

        compose.setContent {
            UltronTheme {
                MessageComposer(
                    text = "Hello",
                    generating = false,
                    sendEnabled = true,
                    attachments = emptyList(),
                    toolsOn = false,
                    fastMode = true,
                    editing = false,
                    listening = false,
                    micLevel = 0f,
                    onTextChanged = {},
                    onSend = { sends++ },
                    onStop = {},
                    onPickImage = {},
                    onRemoveAttachment = {},
                    onToggleTools = {},
                    onToggleFastMode = {},
                    onCancelEdit = {},
                    onMicStart = {},
                    onMicStop = {},
                    onMicUnavailable = {}
                )
            }
        }

        compose.onNodeWithContentDescription("Send message").performClick()
        assertEquals(1, sends)
    }
}

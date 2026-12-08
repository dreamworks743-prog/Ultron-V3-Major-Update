package com.ultron.assistant.feature.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.ultron.assistant.domain.model.Attachment

@Composable
fun MessageComposer(
    text: String,
    generating: Boolean,
    sendEnabled: Boolean,
    attachments: List<Attachment>,
    toolsOn: Boolean,
    fastMode: Boolean,
    editing: Boolean,
    listening: Boolean,
    micLevel: Float,
    onTextChanged: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onPickImage: () -> Unit,
    onRemoveAttachment: (String) -> Unit,
    onToggleTools: () -> Unit,
    onToggleFastMode: () -> Unit,
    onCancelEdit: () -> Unit,
    onMicStart: () -> Unit,
    onMicStop: () -> Unit,
    onMicUnavailable: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .imePadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (editing) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Editing earlier message",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    TextButton(onClick = onCancelEdit) {
                        Text("Cancel")
                    }
                }
            }
        }

        if (toolsOn || !fastMode) {
            Row(
                modifier = Modifier.padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (toolsOn) {
                    InputChip(
                        selected = true,
                        onClick = onToggleTools,
                        label = { Text("Tools on") },
                        leadingIcon = {
                            Icon(Icons.Outlined.Build, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        trailingIcon = {
                            Icon(Icons.Outlined.Close, contentDescription = "Turn off tools", modifier = Modifier.size(16.dp))
                        }
                    )
                }
                if (!fastMode) {
                    InputChip(
                        selected = true,
                        onClick = onToggleFastMode,
                        label = { Text("Deep thinking") },
                        leadingIcon = {
                            Icon(Icons.Outlined.Psychology, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        trailingIcon = {
                            Icon(Icons.Outlined.Close, contentDescription = "Switch to fast replies", modifier = Modifier.size(16.dp))
                        }
                    )
                }
            }
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                AttachmentRow(attachments = attachments, onRemove = onRemoveAttachment)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.Bottom
                ) {
                    Box {
                        IconButton(
                            enabled = !generating,
                            onClick = { menuExpanded = true }
                        ) {
                            Icon(Icons.Outlined.Add, contentDescription = "Attachments and options")
                        }

                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Attach image") },
                                leadingIcon = { Icon(Icons.Outlined.AddPhotoAlternate, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onPickImage()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(if (toolsOn) "Disable device & web tools" else "Enable device & web tools") },
                                leadingIcon = { Icon(Icons.Outlined.Build, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onToggleTools()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(if (fastMode) "Switch to Deep thinking" else "Switch to Fast replies") },
                                leadingIcon = {
                                    Icon(
                                        if (fastMode) Icons.Outlined.Psychology else Icons.Outlined.Bolt,
                                        contentDescription = null
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    onToggleFastMode()
                                }
                            )
                        }
                    }

                    TextField(
                        modifier = Modifier.weight(1f),
                        value = text,
                        onValueChange = {
                            if (it.length <= MAX_COMPOSER_CHARS) onTextChanged(it)
                        },
                        placeholder = {
                            Text(
                                text = if (listening) "Listening…" else "Ask anything…",
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        minLines = 1,
                        maxLines = 6,
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            disabledContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                            disabledIndicatorColor = Color.Transparent
                        )
                    )

                    MicButton(
                        listening = listening,
                        enabled = !generating,
                        level = micLevel,
                        onStart = onMicStart,
                        onStop = onMicStop,
                        onUnavailable = onMicUnavailable
                    )

                    FilledIconButton(
                        modifier = Modifier.padding(start = 2.dp, bottom = 2.dp),
                        shape = CircleShape,
                        enabled = generating || sendEnabled,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        onClick = if (generating) onStop else onSend
                    ) {
                        Icon(
                            imageVector = if (generating) Icons.Filled.Stop else Icons.Filled.ArrowUpward,
                            contentDescription = if (generating) "Stop response" else "Send message"
                        )
                    }
                }
            }
        }
    }
}

private const val MAX_COMPOSER_CHARS = 100_000

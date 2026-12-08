package com.ultron.assistant.feature.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.EventNote
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ultron.assistant.domain.model.Conversation
import com.ultron.assistant.feature.designsystem.UltronLogo

@Composable
fun ConversationDrawer(
    state: ChatUiState,
    onAction: (ChatAction) -> Unit,
    onOpenMemory: () -> Unit = {},
    onOpenActivity: () -> Unit = {},
    onOpenPermissions: () -> Unit = {},
    onOpenDeveloperStudio: () -> Unit = {},
    onOpenSuperIntelligence: () -> Unit,
    onOpenSettings: () -> Unit
) {
    var renaming by remember { mutableStateOf<Conversation?>(null) }
    var renameDraft by remember { mutableStateOf("") }

    ModalDrawerSheet(
        modifier = Modifier
            .fillMaxHeight()
            .widthIn(max = 360.dp),
        drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest
    ) {
        Row(
            modifier = Modifier.padding(20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            UltronLogo()
            Column {
                Text("Ultron", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Personal AI assistant",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        FilledTonalButton(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            onClick = {
                onAction(ChatAction.NewConversation)
            }
        ) {
            Icon(Icons.Outlined.Add, contentDescription = null)
            Text("  New conversation")
        }

        OutlinedTextField(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            value = state.conversationSearch,
            onValueChange = {
                onAction(ChatAction.SearchConversations(it))
            },
            singleLine = true,
            leadingIcon = {
                Icon(Icons.Outlined.Search, contentDescription = null)
            },
            placeholder = {
                Text("Search conversations")
            }
        )

        LazyColumn(modifier = Modifier.weight(1f)) {
            items(
                items = state.visibleConversations,
                key = Conversation::id
            ) { conversation ->
                ConversationItem(
                    conversation = conversation,
                    selected = conversation.id == state.selectedConversationId,
                    onSelect = {
                        onAction(ChatAction.SelectConversation(conversation.id))
                    },
                    onRename = {
                        renaming = conversation
                        renameDraft = conversation.title
                    },
                    onDelete = {
                        onAction(ChatAction.DeleteConversation(conversation.id))
                    }
                )
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        NavigationDrawerItem(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
            selected = false,
            onClick = onOpenMemory,
            icon = { Icon(Icons.Outlined.Psychology, contentDescription = null) },
            label = { Text("Memory & Rules") }
        )

        NavigationDrawerItem(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
            selected = false,
            onClick = onOpenActivity,
            icon = { Icon(Icons.AutoMirrored.Outlined.EventNote, contentDescription = null) },
            label = { Text("Activity & Plans") }
        )

        NavigationDrawerItem(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
            selected = false,
            onClick = onOpenPermissions,
            icon = { Icon(Icons.Outlined.Security, contentDescription = null) },
            label = { Text("Permissions & Safety") }
        )

        NavigationDrawerItem(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
            selected = false,
            onClick = onOpenDeveloperStudio,
            icon = { Icon(Icons.Outlined.Build, contentDescription = null) },
            label = { Text("Developer Studio") }
        )

        NavigationDrawerItem(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
            selected = false,
            onClick = onOpenSuperIntelligence,
            icon = {
                Icon(Icons.Outlined.AutoAwesome, contentDescription = null)
            },
            label = {
                Text("Super Intelligence")
            }
        )

        NavigationDrawerItem(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
            selected = false,
            onClick = onOpenSettings,
            icon = {
                Icon(Icons.Outlined.Settings, contentDescription = null)
            },
            label = {
                Text("Settings")
            }
        )
    }

    renaming?.let { target ->
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Rename conversation") },
            text = {
                OutlinedTextField(
                    value = renameDraft,
                    onValueChange = { renameDraft = it },
                    singleLine = true,
                    label = { Text("Title") }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (renameDraft.isNotBlank()) {
                            onAction(ChatAction.RenameConversation(target.id, renameDraft))
                        }
                        renaming = null
                    }
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { renaming = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun ConversationItem(
    conversation: Conversation,
    selected: Boolean,
    onSelect: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    NavigationDrawerItem(
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
        selected = selected,
        onClick = onSelect,
        label = {
            Column {
                Text(
                    text = conversation.title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                conversation.lastMessagePreview?.let {
                    Text(
                        text = it,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        badge = {
            Row(horizontalArrangement = Arrangement.spacedBy(0.dp)) {
                IconButton(onClick = onRename, modifier = Modifier.size(36.dp)) {
                    Icon(
                        Icons.Outlined.Edit,
                        contentDescription = "Rename ${conversation.title}",
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
                    Icon(
                        Icons.Outlined.Delete,
                        contentDescription = "Delete ${conversation.title}",
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    )
}

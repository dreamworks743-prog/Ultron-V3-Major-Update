package com.ultron.assistant.feature.cron

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ultron.assistant.data.cron.CronTaskStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun CronRoute(
    onBack: () -> Unit,
    viewModel: CronViewModel = hiltViewModel()
) {
    val state = viewModel.state.collectAsStateWithLifecycle().value
    CronTasksScreen(
        state = state,
        onAdd = viewModel::addDraft,
        onUpdate = viewModel::updateDraft,
        onSave = viewModel::saveDraft,
        onCancelDraft = viewModel::removeDraft,
        onToggle = viewModel::toggle,
        onRunNow = viewModel::runNow,
        onEdit = viewModel::edit,
        onRemove = viewModel::remove,
        onToggleBriefing = viewModel::toggleMorningBriefing,
        onBack = onBack
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CronTasksScreen(
    state: CronUiState,
    onAdd: () -> Unit,
    onUpdate: (String, (CronDraft) -> CronDraft) -> Unit,
    onSave: (String) -> Unit,
    onCancelDraft: (String) -> Unit,
    onToggle: (String) -> Unit,
    onRunNow: (String) -> Unit,
    onEdit: (String) -> Unit,
    onRemove: (String) -> Unit,
    onToggleBriefing: () -> Unit,
    onBack: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Scheduled tasks") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onAdd,
                icon = { Icon(Icons.Outlined.Add, contentDescription = null) },
                text = { Text("New task") }
            )
        },
        contentWindowInsets = WindowInsets.safeDrawing
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text(
                    "Ultron can run a prompt on a schedule, with or without Telegram delivery. Tasks use the same tools and memory as a normal chat.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Morning briefing", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Every day at 8:00, Ultron checks your calendar, unread messages and active tasks, then reads you a short briefing.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = state.briefingEnabled, onCheckedChange = { onToggleBriefing() })
                    }
                }
            }
            items(state.drafts, key = { it.id }) { draft ->
                DraftCard(
                    draft = draft,
                    onUpdate = { transform -> onUpdate(draft.id, transform) },
                    onSave = { onSave(draft.id) },
                    onCancel = { onCancelDraft(draft.id) }
                )
            }
            items(state.tasks, key = { it.id }) { task ->
                TaskCard(
                    task = task,
                    onToggle = { onToggle(task.id) },
                    onRunNow = { onRunNow(task.id) },
                    onEdit = { onEdit(task.id) },
                    onRemove = { onRemove(task.id) }
                )
            }
            if (state.tasks.isEmpty() && state.drafts.isEmpty()) {
                item {
                    Text(
                        "No scheduled tasks yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun TaskCard(
    task: CronTaskRow,
    onToggle: () -> Unit,
    onRunNow: () -> Unit,
    onEdit: () -> Unit,
    onRemove: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        )
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        task.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "${if (task.type == CronTaskStore.ONE_SHOT) "once" else "every ${task.scheduleLabel}"}" +
                            if (task.relayToTelegram) " · Telegram" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = task.isActive, onCheckedChange = { onToggle() })
            }
            Text(
                task.prompt,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 8.dp)
            )
            task.lastRunAt?.let { at ->
                Text(
                    "Last run ${formatTime(at)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IconButton(onClick = onRunNow) {
                    Icon(Icons.Outlined.PlayArrow, contentDescription = "Run now")
                }
                IconButton(onClick = onEdit) {
                    Icon(Icons.Outlined.Edit, contentDescription = "Edit")
                }
                IconButton(onClick = onRemove) {
                    Icon(Icons.Outlined.Delete, contentDescription = "Delete")
                }
            }
        }
    }
}

@Composable
private fun DraftCard(
    draft: CronDraft,
    onUpdate: ((CronDraft) -> CronDraft) -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        )
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = draft.title,
                onValueChange = { value -> onUpdate { it.copy(title = value) } },
                label = { Text("Title") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = draft.prompt,
                onValueChange = { value -> onUpdate { it.copy(prompt = value) } },
                label = { Text("Prompt") },
                minLines = 3,
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    CronTaskStore.EVERY_30M to "30m",
                    CronTaskStore.HOURLY to "1h",
                    CronTaskStore.DAILY to "1d"
                ).forEach { (value, label) ->
                    OutlinedButton(
                        onClick = { onUpdate { it.copy(schedule = value, oneShot = false) } },
                        enabled = draft.schedule != value || draft.oneShot
                    ) { Text(label) }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("One-shot", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Switch(
                    checked = draft.oneShot,
                    onCheckedChange = { value -> onUpdate { it.copy(oneShot = value) } }
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Send to Telegram", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Switch(
                    checked = draft.relayToTelegram,
                    onCheckedChange = { value -> onUpdate { it.copy(relayToTelegram = value) } }
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onCancel) { Text("Cancel") }
                TextButton(onClick = onSave, enabled = draft.prompt.isNotBlank()) { Text("Save") }
            }
        }
    }
}

private fun formatTime(at: Long): String =
    SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(at))

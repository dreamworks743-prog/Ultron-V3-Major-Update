package com.ultron.assistant.feature.runs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.ultron.assistant.domain.run.RunTimelineEntry
import com.ultron.assistant.domain.run.TimelineSeverity
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun RunTimelineScreen(
    state: RunTimelineUiState,
    onBack: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Run timeline") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                }
            )
        }
    ) { padding ->
        if (state.loading) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                verticalArrangement = Arrangement.Center
            ) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            state.run?.let { run ->
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = run.state.name.replace('_', ' '),
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = run.modelId ?: "No model selected",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "${run.modelCalls} model calls • " +
                                "${run.toolCalls} tool calls • " +
                                "${run.inputTokens + run.outputTokens} tokens",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    HorizontalDivider()
                }
            }

            items(
                items = state.entries,
                key = RunTimelineEntry::id
            ) { entry ->
                TimelineRow(entry)
                HorizontalDivider(
                    modifier = Modifier.padding(start = 72.dp)
                )
            }
        }
    }
}

@Composable
private fun TimelineRow(entry: RunTimelineEntry) {
    val colour = when (entry.severity) {
        TimelineSeverity.INFO -> MaterialTheme.colorScheme.primary
        TimelineSeverity.WARNING -> MaterialTheme.colorScheme.tertiary
        TimelineSeverity.ERROR -> MaterialTheme.colorScheme.error
        TimelineSeverity.SUCCESS -> Color(0xFF2E7D32)
    }

    val icon = when (entry.severity) {
        TimelineSeverity.INFO -> Icons.Filled.Info
        TimelineSeverity.WARNING -> Icons.Filled.HourglassTop
        TimelineSeverity.ERROR -> Icons.Filled.Error
        TimelineSeverity.SUCCESS -> Icons.Filled.CheckCircle
    }

    ListItem(
        leadingContent = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colour
            )
        },
        headlineContent = { Text(entry.summary) },
        supportingContent = {
            Column {
                entry.stage?.let { Text("Stage: $it") }
                entry.detail?.let { Text(it) }
                Text(
                    text = formatTime(entry.createdAt),
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
    )
}

private fun formatTime(epochMillis: Long): String =
    DateTimeFormatter.ofPattern("HH:mm:ss.SSS")
        .withZone(ZoneId.systemDefault())
        .format(Instant.ofEpochMilli(epochMillis))

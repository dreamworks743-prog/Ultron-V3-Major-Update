package com.ultron.assistant.feature.diagnostics

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsRoute(
    onBack: () -> Unit,
    onOpenRun: (String) -> Unit,
    viewModel: DiagnosticsViewModel = hiltViewModel()
) {
    val state = viewModel.state.collectAsStateWithLifecycle().value
    val format = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Runs and diagnostics") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp)
        ) {
            item { Text("Runs in this conversation", style = MaterialTheme.typography.titleMedium) }
            if (state.runs.isEmpty()) {
                item { Text("No runs yet.", modifier = Modifier.padding(vertical = 8.dp)) }
            }
            items(state.runs, key = { it.id }) { run ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenRun(run.id) }
                        .padding(vertical = 10.dp)
                ) {
                    Text("${run.state.name} - ${format.format(Date(run.startedAt))}")
                    Text(
                        "${run.modelId ?: "no model"} - ${run.modelCalls} model call(s), ${run.toolCalls} tool call(s)",
                        style = MaterialTheme.typography.bodySmall
                    )
                    run.failureMessage?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
                HorizontalDivider()
            }

            item {
                Text(
                    "Crash log (kept on this device, secrets redacted)",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 24.dp)
                )
            }
            if (state.crashes.isEmpty()) {
                item { Text("No crashes recorded.", modifier = Modifier.padding(vertical = 8.dp)) }
            }
            items(state.crashes, key = { it.id }) { crash ->
                Column(modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
                    Text("${format.format(Date(crash.occurredAt))} - ${crash.exceptionType.substringAfterLast('.')}")
                    Text(
                        "v${crash.appVersion}, Android API ${crash.androidVersion}, ${crash.device}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    crash.message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
                HorizontalDivider()
            }
        }
    }
}

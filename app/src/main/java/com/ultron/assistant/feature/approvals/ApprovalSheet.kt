package com.ultron.assistant.feature.approvals

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ultron.assistant.domain.approval.ApprovalRequest
import com.ultron.assistant.domain.tools.RiskLevel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApprovalSheet(
    request: ApprovalRequest,
    onApprove: () -> Unit,
    onDeny: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text("Approval needed", style = MaterialTheme.typography.headlineSmall)

            Text(request.humanSummary, style = MaterialTheme.typography.bodyLarge)

            Text(
                text = "Tool: ${request.toolId} • ${riskLabel(request.risk)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(modifier = Modifier.weight(1f), onClick = onDeny) {
                    Text("Decline")
                }
                Button(modifier = Modifier.weight(1f), onClick = onApprove) {
                    Text("Approve")
                }
            }
        }
    }
}

private fun riskLabel(risk: RiskLevel): String = when (risk) {
    RiskLevel.READ_ONLY -> "reads data"
    RiskLevel.REVERSIBLE_WRITE -> "creates something reversible"
    RiskLevel.EXTERNAL -> "contacts the internet"
    RiskLevel.DESTRUCTIVE -> "overwrites or deletes"
    RiskLevel.SENSITIVE -> "sensitive"
    RiskLevel.PROHIBITED -> "prohibited"
}

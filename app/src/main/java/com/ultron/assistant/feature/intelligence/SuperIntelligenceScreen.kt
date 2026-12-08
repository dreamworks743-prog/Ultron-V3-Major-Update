package com.ultron.assistant.feature.intelligence

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RocketLaunch
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ultron.assistant.domain.intelligence.BodyConfidence
import com.ultron.assistant.domain.intelligence.BodyItem
import com.ultron.assistant.domain.intelligence.BodyReport
import com.ultron.assistant.domain.intelligence.CapabilityActionKind
import com.ultron.assistant.domain.intelligence.CapabilityAvailability
import com.ultron.assistant.domain.intelligence.FindingSeverity
import com.ultron.assistant.domain.intelligence.ProblemSeverity
import com.ultron.assistant.domain.intelligence.ReadinessLevel
import com.ultron.assistant.domain.intelligence.SelfTestCheck
import com.ultron.assistant.domain.intelligence.SelfTestEvidence
import com.ultron.assistant.domain.intelligence.SelfTestOverallStatus
import com.ultron.assistant.domain.intelligence.SelfTestProblem
import com.ultron.assistant.domain.intelligence.SelfTestResult
import com.ultron.assistant.domain.intelligence.VerifiedCapability
import com.ultron.assistant.domain.intelligence.WorthKnowingFinding
import java.text.DateFormat
import java.util.Date

@Composable
fun SuperIntelligenceRoute(
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onInvestigateInChat: () -> Unit,
    viewModel: SuperIntelligenceViewModel = hiltViewModel()
) {
    val state = viewModel.state.collectAsStateWithLifecycle().value
    SuperIntelligenceScreen(
        state = state,
        onAction = viewModel::onAction,
        onBack = onBack,
        onOpenSettings = onOpenSettings,
        onInvestigateInChat = { prompt ->
            viewModel.onAction(SuperIntelligenceAction.InvestigateInChat(prompt))
            onInvestigateInChat()
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SuperIntelligenceScreen(
    state: SuperIntelligenceUiState,
    onAction: (SuperIntelligenceAction) -> Unit,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onInvestigateInChat: (String) -> Unit
) {
    val micPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { onAction(SuperIntelligenceAction.RunFreshCheck) }

    val notifPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { onAction(SuperIntelligenceAction.RunFreshCheck) }

    val dispatchAction: (CapabilityActionKind, String?) -> Unit = { kind, prompt ->
        when (kind) {
            CapabilityActionKind.REQUEST_MIC -> micPermission.launch(Manifest.permission.RECORD_AUDIO)
            CapabilityActionKind.REQUEST_NOTIFICATIONS -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    onOpenSettings()
                }
            }
            CapabilityActionKind.OPEN_SETTINGS -> onOpenSettings()
            CapabilityActionKind.SETUP_LOCAL_OLLAMA,
            CapabilityActionKind.RECONNECT_LOCAL -> onAction(SuperIntelligenceAction.SetupLocalOllama)
            CapabilityActionKind.OPEN_ANTIGEM -> onAction(SuperIntelligenceAction.OpenAntiGem)
            CapabilityActionKind.NONE -> prompt?.let(onInvestigateInChat)
        }
    }

    val snapshot = state.snapshot

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text("Super Intelligence")
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        enabled = !snapshot.isChecking && state.selfTest.running.not(),
                        onClick = { onAction(SuperIntelligenceAction.RunFreshCheck) }
                    ) {
                        if (snapshot.isChecking) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(Icons.Outlined.Refresh, contentDescription = "Run fresh check")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            /* ---------- A. Overall readiness ---------- */
            item {
                ReadinessCard(
                    state = state,
                    onRunFreshCheck = { onAction(SuperIntelligenceAction.RunFreshCheck) },
                    onCancelLocalSetup = { onAction(SuperIntelligenceAction.CancelLocalSetup) },
                    onDismissError = { onAction(SuperIntelligenceAction.DismissSetupError) }
                )
            }

            /* ---------- B. Your capabilities ---------- */
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeading("Your capabilities", "What Ultron can do right now")
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column {
                            snapshot.capabilities.forEachIndexed { index, cap ->
                                CapabilityRow(
                                    capability = cap,
                                    onActionClick = { dispatchAction(cap.actionKind, null) }
                                )
                                if (index < snapshot.capabilities.lastIndex) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                                }
                            }
                        }
                    }
                }
            }

            /* ---------- C. Something worth knowing ---------- */
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeading("Something worth knowing", "Honest checks and helpful actions")
                    if (snapshot.findings.isEmpty() && snapshot.hasVerifiedYet) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Text(
                                modifier = Modifier.padding(16.dp),
                                text = "Everything looks clear. There are no missing essentials or unresolved issues right now.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            snapshot.findings.forEach { finding ->
                                FindingCard(
                                    finding = finding,
                                    onAction = {
                                        dispatchAction(finding.actionKind, finding.chatInvestigationPrompt)
                                    }
                                )
                            }
                        }
                    }
                }
            }

            /* ---------- D. Getting better ---------- */
            if (snapshot.improvements.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionHeading("Getting better", "Recent improvements for you")
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                snapshot.improvements.forEachIndexed { idx, item ->
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Outlined.TrendingUp,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier
                                                .padding(top = 2.dp)
                                                .size(18.dp)
                                        )
                                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                text = item.title,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Medium
                                            )
                                            Text(
                                                text = item.userBenefit,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    if (idx < snapshot.improvements.lastIndex) {
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            /* ---------- E. Memory and privacy transparency ---------- */
            item {
                Column(
                    modifier = Modifier.padding(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SectionHeading("Memory & privacy", "What Ultron remembers and can access")
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Lock,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Stored privately on this phone",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            snapshot.privacy.rememberedCategories.forEach { category ->
                                Text(
                                    text = "• $category",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                            Text(
                                text = "Active permissions: ${snapshot.privacy.activePermissions.joinToString(", ")}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (snapshot.privacy.storageSummary.isNotBlank()) {
                                Text(
                                    text = snapshot.privacy.storageSummary,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            OutlinedButton(onClick = onOpenSettings) {
                                Text("Manage controls & data")
                            }
                        }
                    }
                }
            }

            /* ---------- F. How's your new body? ---------- */
            item {
                BodyReportCard(
                    state = state.bodyReport,
                    onGenerate = { onAction(SuperIntelligenceAction.GenerateBodyReport) }
                )
            }

            /* ---------- G. Test yourself ---------- */
            item {
                SelfTestCard(
                    state = state.selfTest,
                    onRun = { onAction(SuperIntelligenceAction.RunSelfTest) },
                    onDismiss = { onAction(SuperIntelligenceAction.DismissSelfTest) },
                    onInvestigateInChat = onInvestigateInChat,
                    onOpenSettings = onOpenSettings
                )
            }
        }
    }
}

/* ========================================================================
   BODY REPORT CARD — "How's your new body?"
   ======================================================================== */

@Composable
private fun BodyReportCard(
    state: BodyReportUiState,
    onGenerate: () -> Unit
) {
    val report = state.report

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SectionHeading("How's your new body?", "Ultron's honest self-report")

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilledTonalButton(
                enabled = !state.generating,
                onClick = onGenerate
            ) {
                if (state.generating) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = null
                    )
                    Text("Generate self-report")
                }
            }

            if (report != null) {
                Text(
                    text = "v${report.versionName} (${report.versionCode})",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        state.error?.let { error ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.errorContainer
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        modifier = Modifier.weight(1f),
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
        }

        if (report != null) {
            // Summary line
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = report.summaryLine,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Generated ${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(report.generatedAt))}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Known section
            BodySectionCard(
                title = report.known.title,
                subtitle = report.known.subtitle,
                items = report.known.items,
                icon = Icons.Outlined.Info,
                tint = MaterialTheme.colorScheme.primary
            )

            // Tested section
            BodySectionCard(
                title = report.tested.title,
                subtitle = report.tested.subtitle,
                items = report.tested.items,
                icon = Icons.Outlined.CheckCircle,
                tint = Color(0xFF2E6B47)
            )

            // Assumed section
            BodySectionCard(
                title = report.assumed.title,
                subtitle = report.assumed.subtitle,
                items = report.assumed.items,
                icon = Icons.Outlined.ErrorOutline,
                tint = Color(0xFF9E6118)
            )

            // Broken section
            BodySectionCard(
                title = report.broken.title,
                subtitle = report.broken.subtitle,
                items = report.broken.items,
                icon = Icons.Outlined.ErrorOutline,
                tint = Color(0xFF9F3B36)
            )

            // Opportunities section
            BodySectionCard(
                title = report.opportunities.title,
                subtitle = report.opportunities.subtitle,
                items = report.opportunities.items,
                icon = Icons.AutoMirrored.Outlined.TrendingUp,
                tint = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun BodySectionCard(
    title: String,
    subtitle: String,
    items: List<com.ultron.assistant.domain.intelligence.BodyItem>,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium
                )
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            items.forEach { item ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val (badgeText, badgeBg, badgeFg) = when (item.confidence) {
                        BodyConfidence.KNOWN -> Triple("Known", Color(0xFFE9F2EB), Color(0xFF275B3C))
                        BodyConfidence.TESTED -> Triple("Tested", Color(0xFFE8F5E9), Color(0xFF1B5E20))
                        BodyConfidence.ASSUMED -> Triple("Assumed", Color(0xFFF3E5F5), Color(0xFF6A1B9A))
                    }
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = badgeBg
                    ) {
                        Text(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall,
                            color = badgeFg
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = item.detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        item.metadata?.let { meta ->
                            Text(
                                text = meta,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (item.isProblem) {
                        Icon(
                            imageVector = Icons.Outlined.ErrorOutline,
                            contentDescription = "Problem",
                            tint = Color(0xFF9F3B36),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                if (item != items.last()) {
                    HorizontalDivider(
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                    )
                }
            }
        }
    }
}

/* ========================================================================
   SELF TEST CARD — "Test yourself"
   ======================================================================== */

@Composable
private fun SelfTestCard(
    state: SelfTestUiState,
    onRun: () -> Unit,
    onDismiss: () -> Unit,
    onInvestigateInChat: (String) -> Unit,
    onOpenSettings: () -> Unit
) {
    val result = state.result

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SectionHeading("Test yourself", "Examine my source, run tests, find problems")

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilledTonalButton(
                enabled = !state.running,
                onClick = onRun
            ) {
                if (state.running) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                    Icon(
                        imageVector = Icons.Outlined.Science,
                        contentDescription = null
                    )
                    Text("Run self-test")
                }
            }

            if (result != null) {
                Text(
                    text = when (result.overallStatus) {
                        SelfTestOverallStatus.ALL_PASS -> "All checks passed"
                        SelfTestOverallStatus.SOME_FAIL -> "Some checks failed"
                        SelfTestOverallStatus.CRITICAL_FAIL -> "Critical failures"
                        SelfTestOverallStatus.PARTIAL_SKIP -> "Some checks skipped"
                        SelfTestOverallStatus.NO_TESTS_RUN -> "No tests run"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = when (result.overallStatus) {
                        SelfTestOverallStatus.ALL_PASS -> Color(0xFF1B5E20)
                        SelfTestOverallStatus.SOME_FAIL -> Color(0xFF8C5314)
                        SelfTestOverallStatus.CRITICAL_FAIL -> Color(0xFF9F3B36)
                        SelfTestOverallStatus.PARTIAL_SKIP -> Color(0xFF9E6118)
                        SelfTestOverallStatus.NO_TESTS_RUN -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        }

        state.error?.let { error ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.errorContainer
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        modifier = Modifier.weight(1f),
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
        }

        if (state.running) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                progress = { 0.5f }
            )
            Text(
                text = "Examining source code, environment, and running tests…",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (result != null) {
            // Checks summary
            val passed = result.checks.count { it.evidence == SelfTestEvidence.VERIFIED }
            val failed = result.checks.count { it.evidence == SelfTestEvidence.FAILED }
            val skipped = result.checks.count { it.evidence == SelfTestEvidence.SKIPPED }
            val assumed = result.checks.count { it.evidence == SelfTestEvidence.ASSUMED }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SummaryChip("Passed", passed, Color(0xFF1B5E20))
                SummaryChip("Failed", failed, Color(0xFF9F3B36))
                SummaryChip("Skipped", skipped, Color(0xFF9E6118))
                SummaryChip("Assumed", assumed, Color(0xFF6A1B9A))
            }

            // Problems
            if (result.problems.isNotEmpty()) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Problems found (${result.problems.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    result.problems.forEach { problem ->
                        SelfTestProblemRow(
                            problem = problem,
                            onInvestigateInChat = onInvestigateInChat,
                            onOpenSettings = onOpenSettings
                        )
                    }
                }
            } else {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Text(
                        modifier = Modifier.padding(16.dp),
                        text = "No problems found. All checks passed or were skipped due to environment limitations.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Antigravity prompt
            result.antigravityPrompt?.let { prompt ->
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Antigravity fix prompt",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerLowest
                    ) {
                        Text(
                            modifier = Modifier.padding(14.dp),
                            text = prompt.take(2000),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(
                        onClick = { onInvestigateInChat(prompt) }
                    ) {
                        Text("Send fix prompt to Antigravity chat")
                    }
                }
            }

            // Fix verification (if comparing with previous)
            state.verification?.let { verification ->
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Fix verification vs previous run",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        color = if (verification.allFixed) Color(0xFFE8F5E9) else Color(0xFFF3E5F5),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (verification.allFixed) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.CheckCircle,
                                        contentDescription = null,
                                        tint = Color(0xFF1B5E20),
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "All previously identified problems are now fixed.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = Color(0xFF1B5E20)
                                    )
                                }
                            } else {
                                if (verification.fixed.isNotEmpty()) {
                                    Text(
                                        text = "Fixed (${verification.fixed.size}):",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Color(0xFF1B5E20)
                                    )
                                    verification.fixed.forEach { fixed ->
                                        Text(
                                            text = "✓ ${fixed.title}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                if (verification.stillBroken.isNotEmpty()) {
                                    Text(
                                        text = "Still broken (${verification.stillBroken.size}):",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Color(0xFF9F3B36)
                                    )
                                    verification.stillBroken.forEach { broken ->
                                        Text(
                                            text = "✗ ${broken.title}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                if (verification.newProblems.isNotEmpty()) {
                                    Text(
                                        text = "New problems (${verification.newProblems.size}):",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Color(0xFF9E6118)
                                    )
                                    verification.newProblems.forEach { new ->
                                        Text(
                                            text = "⚠ ${new.title}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (result != null && !state.running) {
            OutlinedButton(onClick = onDismiss) {
                Text("Dismiss results")
            }
        }
    }
}

@Composable
private fun SummaryChip(label: String, count: Int, color: Color) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = color.copy(alpha = 0.1f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = color
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SelfTestProblemRow(
    problem: SelfTestProblem,
    onInvestigateInChat: (String) -> Unit,
    onOpenSettings: () -> Unit
) {
    val (icon, tint) = when (problem.severity) {
        ProblemSeverity.MINOR -> Icons.Outlined.Info to MaterialTheme.colorScheme.primary
        ProblemSeverity.MODERATE -> Icons.Outlined.Info to Color(0xFF9E6118)
        ProblemSeverity.MAJOR -> Icons.Outlined.ErrorOutline to Color(0xFF9F3B36)
        ProblemSeverity.CRITICAL -> Icons.Outlined.ErrorOutline to Color(0xFF9F3B36)
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = problem.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = "[${problem.severity.name}]",
                    style = MaterialTheme.typography.labelSmall,
                    color = tint
                )
            }
            Text(
                text = problem.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Evidence: ${problem.evidence.label}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                problem.suggestedFix?.let { fix ->
                    OutlinedButton(onClick = { onInvestigateInChat("Fix: $fix") }) {
                        Text("Get fix help")
                    }
                }
            }
        }
    }
}

/* ========================================================================
   EXISTING COMPONENTS (unchanged from original)
   ======================================================================== */

@Composable
private fun ReadinessCard(
    state: SuperIntelligenceUiState,
    onRunFreshCheck: () -> Unit,
    onCancelLocalSetup: () -> Unit,
    onDismissError: () -> Unit
) {
    val readiness = state.snapshot.readiness
    val (dotColor, containerColor) = when (readiness.level) {
        ReadinessLevel.READY -> Color(0xFF2E6B47) to Color(0xFFEDF4EE)
        ReadinessLevel.NEEDS_ATTENTION -> Color(0xFF9E6118) to Color(0xFFFBF3E6)
        ReadinessLevel.DEGRADED -> Color(0xFF9F3B36) to Color(0xFFF9ECEA)
        ReadinessLevel.UNVERIFIED -> MaterialTheme.colorScheme.primary to MaterialTheme.colorScheme.surfaceContainerLowest
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = containerColor,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Text(
                    text = readiness.headline,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Text(
                text = readiness.subheadline,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            val setup = state.localSetup
            if (setup.running) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LinearProgressIndicator(
                        progress = { setup.fraction ?: 0.1f },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = listOfNotNull(setup.title, setup.detail).joinToString(" — "),
                        style = MaterialTheme.typography.bodySmall
                    )
                    TextButton(onClick = onCancelLocalSetup) { Text("Cancel") }
                }
            } else if (setup.error != null) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.errorContainer
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            modifier = Modifier.weight(1f),
                            text = setup.error,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        TextButton(onClick = onDismissError) { Text("Dismiss") }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val timeText = readiness.verifiedAt?.let {
                    "Last checked ${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(it))}"
                } ?: "Not checked yet"
                Text(
                    text = timeText,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FilledTonalButton(
                    enabled = !state.snapshot.isChecking,
                    onClick = onRunFreshCheck
                ) {
                    Text(if (state.snapshot.isChecking) "Checking…" else "Run fresh check")
                }
            }
        }
    }
}

@Composable
private fun CapabilityRow(
    capability: VerifiedCapability,
    onActionClick: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    val (badgeText, badgeBg, badgeFg) = when (capability.availability) {
        CapabilityAvailability.AVAILABLE -> Triple("Available", Color(0xFFE9F2EB), Color(0xFF275B3C))
        CapabilityAvailability.LIMITED -> Triple("Limited", Color(0xFFFBF1DF), Color(0xFF8C5314))
        CapabilityAvailability.UNAVAILABLE -> Triple("Unavailable", Color(0xFFF8EAE8), Color(0xFF93332E))
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { expanded = !expanded }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                modifier = Modifier.weight(1f),
                text = capability.title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = badgeBg
                ) {
                    Text(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        text = badgeText,
                        style = MaterialTheme.typography.labelMedium,
                        color = badgeFg
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = if (expanded) "Hide details" else "Show details",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Text(
            text = capability.plainSummary,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier.padding(top = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = capability.progressDetail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                val actionLabel = actionLabelFor(capability.actionKind)
                if (actionLabel != null) {
                    OutlinedButton(onClick = onActionClick) {
                        Text(actionLabel)
                    }
                }
            }
        }
    }
}

@Composable
private fun FindingCard(
    finding: WorthKnowingFinding,
    onAction: () -> Unit
) {
    val icon = when (finding.severity) {
        FindingSeverity.ISSUE -> Icons.Outlined.ErrorOutline
        FindingSeverity.ATTENTION -> Icons.Outlined.Info
        FindingSeverity.OPPORTUNITY -> Icons.Outlined.CheckCircle
    }
    val tint = when (finding.severity) {
        FindingSeverity.ISSUE -> Color(0xFF9F3B36)
        FindingSeverity.ATTENTION -> Color(0xFF9E6118)
        FindingSeverity.OPPORTUNITY -> MaterialTheme.colorScheme.primary
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = finding.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Text(
                text = finding.explanation,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(onClick = onAction) {
                Text(finding.actionLabel)
            }
        }
    }
}

@Composable
private fun SectionHeading(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun actionLabelFor(kind: CapabilityActionKind): String? = when (kind) {
    CapabilityActionKind.REQUEST_MIC -> "Allow microphone"
    CapabilityActionKind.REQUEST_NOTIFICATIONS -> "Allow notifications"
    CapabilityActionKind.OPEN_SETTINGS -> "Open settings"
    CapabilityActionKind.SETUP_LOCAL_OLLAMA -> "Set up local Ollama"
    CapabilityActionKind.RECONNECT_LOCAL -> "Reconnect local Ollama"
    CapabilityActionKind.OPEN_ANTIGEM -> "Open AntiGem"
    CapabilityActionKind.NONE -> null
}

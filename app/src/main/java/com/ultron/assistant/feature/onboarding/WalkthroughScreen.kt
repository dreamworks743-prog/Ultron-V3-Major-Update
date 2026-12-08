package com.ultron.assistant.feature.onboarding

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ultron.assistant.core.common.UltronEmoji

/**
 * First-run walkthrough — one screen per setup step. Each step is ticked off
 * when the user finishes it. Nothing is enabled silently: mic, wake word,
 * voice ID, default assistant, and battery/background are all opt-in.
 *
 * Steps:
 * 1. Welcome — what Ultron is and isn't
 * 2. Mic permission — voice input is optional, app degrades to text-only
 * 3. Wake word — opt-in, visible indicator, one-tap pause
 * 4. Voice ID — opt-in, local only, delete anytime
 * 5. Default assistant — user chooses in system settings
 * 6. Battery & background — foreground service while a run is active
 * 7. Done — all steps ticked, Ultron is ready
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WalkthroughScreen(
    onBack: () -> Unit,
    onComplete: () -> Unit,
    viewModel: WalkthroughViewModel = hiltViewModel()
) {
    val state = viewModel.state.collectAsStateWithLifecycle().value

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "Step ${state.currentStep + 1} of ${state.totalSteps}",
                        style = MaterialTheme.typography.titleMedium
                    )
                },
                navigationIcon = {
                    if (state.currentStep > 0) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Step title and description
            Text(
                text = state.current.title,
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = state.current.description,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Step-specific content
            when (state.currentStep) {
                0 -> WelcomeContent()
                1 -> MicPermissionContent(state, viewModel)
                2 -> WakeWordContent(state, viewModel)
                3 -> VoiceIdContent(state, viewModel)
                4 -> DefaultAssistantContent(state, viewModel)
                5 -> BatteryBackgroundContent(state, viewModel)
                6 -> DoneContent(viewModel)
            }

            // Step checklist (all steps)
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Progress",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                state.stepStates.forEach { step ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = if (step.done) "Done" else "Pending",
                            tint = if (step.done) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outline
                            }
                        )
                        Text(
                            text = step.label,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // Navigation buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (state.currentStep > 0) {
                    IconButton(onClick = { viewModel.previousStep() }) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Previous step")
                    }
                }
                if (!state.isLastStep) {
                    androidx.compose.material3.Button(
                        onClick = { viewModel.nextStep() },
                        enabled = state.currentStepComplete
                    ) {
                        Text("Next →")
                    }
                } else {
                    androidx.compose.material3.Button(
                        onClick = { onComplete() },
                        enabled = state.currentStepComplete
                    ) {
                        Text("Finish setup")
                    }
                }
            }

            state.error?.let { error ->
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun WelcomeContent() {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("${UltronEmoji.ULTRON} Welcome to Ultron", style = MaterialTheme.typography.titleMedium)
        Text(
            "Ultron is a trust-first, user-in-control AI assistant. Everything runs " +
                "locally unless you choose a cloud provider. No agents, no silent " +
                "background actions, no invisible mic or screen capture.",
            style = MaterialTheme.typography.bodyMedium
        )
    }
}

@Composable
private fun MicPermissionContent(state: WalkthroughUiState, viewModel: WalkthroughViewModel) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("${UltronEmoji.MIC} Voice input", style = MaterialTheme.typography.titleMedium)
        Text(
            "Ultron can listen when you tap the mic. Voice input is optional — " +
                "the app works fully in text-only mode. You can enable the wake word " +
                "and always-on listening later, or never.",
            style = MaterialTheme.typography.bodyMedium
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            androidx.compose.material3.Switch(
                checked = state.micEnabled,
                onCheckedChange = { viewModel.setMicEnabled(it) }
            )
            Text("Allow voice input (optional)")
        }
    }
}

@Composable
private fun WakeWordContent(state: WalkthroughUiState, viewModel: WalkthroughViewModel) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("${UltronEmoji.EAR} Wake word — \"Hey Ultron\"", style = MaterialTheme.typography.titleMedium)
        Text(
            "Wake word is opt-in. When enabled, a visible indicator shows whenever " +
                "the detector is armed, and you can pause or stop it with one tap. " +
                "Ultron never auto-starts listening.",
            style = MaterialTheme.typography.bodyMedium
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            androidx.compose.material3.Switch(
                checked = state.wakeWordEnabled,
                onCheckedChange = { viewModel.setWakeWordEnabled(it) }
            )
            Text("Enable wake word (opt-in)")
        }
    }
}

@Composable
private fun VoiceIdContent(state: WalkthroughUiState, viewModel: WalkthroughViewModel) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("${UltronEmoji.VOICE} Voice ID — speaker verification", style = MaterialTheme.typography.titleMedium)
        Text(
            "Voice ID is opt-in and local only. You record 5–8 phrases so Ultron " +
                "responds only to your voice. Enrollment data never leaves your phone. " +
                "You can delete it at any time.",
            style = MaterialTheme.typography.bodyMedium
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            androidx.compose.material3.Switch(
                checked = state.voiceIdEnabled,
                onCheckedChange = { viewModel.setVoiceIdEnabled(it) }
            )
            Text("Enroll my voice (opt-in)")
        }
    }
}

@Composable
private fun DefaultAssistantContent(state: WalkthroughUiState, viewModel: WalkthroughViewModel) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("${UltronEmoji.DEVICE} Default assistant", style = MaterialTheme.typography.titleMedium)
        Text(
            "You can register Ultron as your default digital assistant (long-press " +
                "home or gesture). The choice is yours — Ultron never sets itself " +
                "silently.",
            style = MaterialTheme.typography.bodyMedium
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            androidx.compose.material3.Switch(
                checked = state.defaultAssistantEnabled,
                onCheckedChange = { viewModel.setDefaultAssistantEnabled(it) }
            )
            Text("Register as default assistant (opt-in)")
        }
    }
}

@Composable
private fun BatteryBackgroundContent(state: WalkthroughUiState, viewModel: WalkthroughViewModel) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("${UltronEmoji.BATTERY} Battery & background", style = MaterialTheme.typography.titleMedium)
        Text(
            "A foreground service runs only while a generation is in progress, so " +
                "long responses finish even if you leave the app. It stops itself " +
                "when the run completes.",
            style = MaterialTheme.typography.bodyMedium
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            androidx.compose.material3.Switch(
                checked = state.backgroundEnabled,
                onCheckedChange = { viewModel.setBackgroundEnabled(it) }
            )
            Text("Allow background runs")
        }
    }
}

@Composable
private fun DoneContent(viewModel: WalkthroughViewModel) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("${UltronEmoji.HEART} All set!", style = MaterialTheme.typography.titleMedium)
        Text(
            "Ultron is ready. You can change any of these settings anytime in " +
                "Settings. Ultron will reply with ${UltronEmoji.HEART}.",
            style = MaterialTheme.typography.bodyMedium
        )
    }
}

/** A single walkthrough step's completion state. */
data class WalkthroughStepState(
    val step: Int,
    val label: String,
    val done: Boolean
)

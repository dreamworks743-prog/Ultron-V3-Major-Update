package com.ultron.assistant.feature.permissions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ultron.assistant.core.permission.PermissionChecker
import com.ultron.assistant.core.permission.UltronPermission
import com.ultron.assistant.core.settings.SettingsRepository
import com.ultron.assistant.data.termux.TermuxBridge
import com.ultron.assistant.domain.policy.AuditEvent
import com.ultron.assistant.domain.policy.AuditRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class RuntimePermissionStatus(
    val permission: UltronPermission,
    val title: String,
    val description: String,
    val granted: Boolean
)

data class PermissionsUiState(
    val runtimePermissions: List<RuntimePermissionStatus> = emptyList(),
    val termuxInstalled: Boolean = false,
    val termuxDirectReady: Boolean = false,
    val allowlistedHostCount: Int = 0,
    val auditEvents: List<AuditEvent> = emptyList()
)

@HiltViewModel
class PermissionsViewModel @Inject constructor(
    private val permissionChecker: PermissionChecker,
    private val termux: TermuxBridge,
    private val settings: SettingsRepository,
    auditRepository: AuditRepository
) : ViewModel() {

    private val refreshTick = MutableStateFlow(0)

    val state: StateFlow<PermissionsUiState> = combine(
        refreshTick,
        settings.settings,
        auditRepository.observeRecent(80)
    ) { _, appSettings, events ->
        PermissionsUiState(
            runtimePermissions = listOf(
                RuntimePermissionStatus(
                    permission = UltronPermission.MICROPHONE,
                    title = "Microphone",
                    description = "Voice input & hands-free conversation",
                    granted = permissionChecker.isGranted(UltronPermission.MICROPHONE)
                ),
                RuntimePermissionStatus(
                    permission = UltronPermission.NOTIFICATIONS,
                    title = "Notifications",
                    description = "Keep active long replies visible safely",
                    granted = permissionChecker.isGranted(UltronPermission.NOTIFICATIONS)
                ),
                RuntimePermissionStatus(
                    permission = UltronPermission.CONTACTS,
                    title = "Contacts",
                    description = "Call and message people by name",
                    granted = permissionChecker.isGranted(UltronPermission.CONTACTS)
                ),
                RuntimePermissionStatus(
                    permission = UltronPermission.PHONE_CALL,
                    title = "Phone",
                    description = "Place calls directly instead of opening the dialer",
                    granted = permissionChecker.isGranted(UltronPermission.PHONE_CALL)
                ),
                RuntimePermissionStatus(
                    permission = UltronPermission.SMS,
                    title = "SMS",
                    description = "Send text messages you dictate",
                    granted = permissionChecker.isGranted(UltronPermission.SMS)
                )
            ),
            termuxInstalled = termux.installed(),
            termuxDirectReady = termux.canRunDirect(),
            allowlistedHostCount = appSettings.fetchAllowlist.size,
            auditEvents = events
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        PermissionsUiState()
    )

    fun refresh() {
        refreshTick.value += 1
    }
}

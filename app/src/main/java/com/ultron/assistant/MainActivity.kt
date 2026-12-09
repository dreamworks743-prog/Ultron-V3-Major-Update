package com.ultron.assistant

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.ultron.assistant.core.settings.DarkModePreference
import com.ultron.assistant.core.settings.SettingsRepository
import com.ultron.assistant.core.settings.UltronSettings
import com.ultron.assistant.data.intelligence.PendingChatPromptBus
import com.ultron.assistant.domain.share.ShareTargetHandler
import com.ultron.assistant.feature.designsystem.UltronTheme
import com.ultron.assistant.feature.navigation.UltronRoot
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var settingsRepository: SettingsRepository
    @Inject lateinit var shareTargetHandler: ShareTargetHandler
    @Inject lateinit var pendingChatPromptBus: PendingChatPromptBus

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handleIncomingIntent(intent)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        )

        setContent {
            val appSettings by settingsRepository.settings.collectAsStateWithLifecycle(
                initialValue = UltronSettings()
            )
            val isDark = when (appSettings.darkMode) {
                DarkModePreference.LIGHT -> false
                DarkModePreference.DARK -> true
                DarkModePreference.SYSTEM -> isSystemInDarkTheme()
            }

            LaunchedEffect(isDark) {
                val style = if (isDark) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }

            UltronTheme(darkTheme = isDark) {
                UltronRoot()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    /**
     * Share → Ultron and select-text → Ultron. Text lands in the composer
     * unsent; images and PDF pages become attachments. Nothing is sent
     * automatically, so the user always reviews first.
     */
    private fun handleIncomingIntent(incoming: Intent?) {
        if (incoming == null) return
        val action = incoming.action ?: return
        if (action !in setOf(
                Intent.ACTION_SEND,
                Intent.ACTION_SEND_MULTIPLE,
                Intent.ACTION_PROCESS_TEXT
            )
        ) return

        lifecycleScope.launch {
            val shared = shareTargetHandler.read(incoming)
            if (shared == null || shared.isEmpty) return@launch
            shared.text?.let(pendingChatPromptBus::enqueueDraft)
            if (shared.images.isNotEmpty()) pendingChatPromptBus.enqueueAttachments(shared.images)
        }
    }
}

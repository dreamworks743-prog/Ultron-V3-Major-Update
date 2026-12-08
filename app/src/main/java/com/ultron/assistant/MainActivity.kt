package com.ultron.assistant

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
import com.ultron.assistant.core.settings.DarkModePreference
import com.ultron.assistant.core.settings.SettingsRepository
import com.ultron.assistant.core.settings.UltronSettings
import com.ultron.assistant.feature.designsystem.UltronTheme
import com.ultron.assistant.feature.navigation.UltronRoot
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var settingsRepository: SettingsRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
}

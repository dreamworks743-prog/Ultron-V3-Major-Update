package com.ultron.assistant.core.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.ultron.assistant.core.common.UltronLog
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

data class ApiKeys(
    val gemini: String = "",
    val nvidia: String = "",
    val groq: String = "",
    val cerebras: String = "",
    val ollamaCloud: String = "",
    val openRouter: String = "",
    val openai: String = "",
    val anthropic: String = "",
    val opencode: String = "",
    val custom: String = ""
) {
    val hasGemini: Boolean get() = gemini.isNotBlank()
    val hasNvidia: Boolean get() = nvidia.isNotBlank()
    val hasGroq: Boolean get() = groq.isNotBlank()
    val hasCerebras: Boolean get() = cerebras.isNotBlank()
    val hasOllamaCloud: Boolean get() = ollamaCloud.isNotBlank()
    val hasOpenRouter: Boolean get() = openRouter.isNotBlank()
    val hasOpenai: Boolean get() = openai.isNotBlank()
    val hasAnthropic: Boolean get() = anthropic.isNotBlank()
    val hasOpencode: Boolean get() = opencode.isNotBlank()
    val hasCustom: Boolean get() = custom.isNotBlank()
    val hasAnyCloud: Boolean
        get() = hasGemini || hasNvidia || hasGroq || hasCerebras || hasOllamaCloud ||
            hasOpenRouter || hasOpenai || hasAnthropic || hasOpencode || hasCustom
}

/**
 * API keys, encrypted at rest with a hardware-backed Android Keystore master
 * key. Keys never enter DataStore, logs, the data export or the crash log.
 *
 * If the encrypted file cannot be opened (for example after a restore onto a
 * different device, which invalidates the Keystore key), the store reports
 * [storageError] and behaves as empty instead of crashing. The error is shown
 * in Settings so a missing key is explained, not silently ignored.
 */
@Singleton
class SecretStore @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val prefs: SharedPreferences? = open()

    private val _keys = MutableStateFlow(read())
    val keys: StateFlow<ApiKeys> = _keys.asStateFlow()

    @Volatile
    var storageError: String? = if (prefs == null) {
        "Secure storage is unavailable on this device, so API keys cannot be saved."
    } else null
        private set

    fun current(): ApiKeys = _keys.value

    /** Returns false when the value could not be persisted. */
    fun setGeminiKey(value: String): Boolean = write(KEY_GEMINI, value.trim())

    fun setNvidiaKey(value: String): Boolean = write(KEY_NVIDIA, value.trim())

    fun setGroqKey(value: String): Boolean = write(KEY_GROQ, value.trim())

    fun setCerebrasKey(value: String): Boolean = write(KEY_CEREBRAS, value.trim())

    fun setOllamaCloudKey(value: String): Boolean = write(KEY_OLLAMA_CLOUD, value.trim())

    fun setOpenRouterKey(value: String): Boolean = write(KEY_OPENROUTER, value.trim())

    fun setOpenaiKey(value: String): Boolean = write(KEY_OPENAI, value.trim())

    fun setAnthropicKey(value: String): Boolean = write(KEY_ANTHROPIC, value.trim())

    fun setOpencodeKey(value: String): Boolean = write(KEY_OPENCODE, value.trim())

    fun setCustomKey(value: String): Boolean = write(KEY_CUSTOM, value.trim())

    fun clearAll() {
        prefs?.edit()?.clear()?.apply()
        _keys.value = ApiKeys()
    }

    private fun write(name: String, value: String): Boolean {
        val store = prefs ?: return false
        val saved = store.edit().putString(name, value).commit()
        _keys.value = read()
        return saved
    }

    private fun read(): ApiKeys = ApiKeys(
        gemini = prefs?.getString(KEY_GEMINI, "").orEmpty(),
        nvidia = prefs?.getString(KEY_NVIDIA, "").orEmpty(),
        groq = prefs?.getString(KEY_GROQ, "").orEmpty(),
        cerebras = prefs?.getString(KEY_CEREBRAS, "").orEmpty(),
        ollamaCloud = prefs?.getString(KEY_OLLAMA_CLOUD, "").orEmpty(),
        openRouter = prefs?.getString(KEY_OPENROUTER, "").orEmpty(),
        openai = prefs?.getString(KEY_OPENAI, "").orEmpty(),
        anthropic = prefs?.getString(KEY_ANTHROPIC, "").orEmpty(),
        opencode = prefs?.getString(KEY_OPENCODE, "").orEmpty(),
        custom = prefs?.getString(KEY_CUSTOM, "").orEmpty()
    )

    private fun open(): SharedPreferences? = try {
        val master = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            FILE,
            master,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    } catch (t: Throwable) {
        UltronLog.e(TAG, t) { "encrypted preferences unavailable" }
        null
    }

    companion object {
        const val TAG = "SecretStore"
        private const val FILE = "ultron_secrets"
        private const val KEY_GEMINI = "gemini_api_key"
        private const val KEY_NVIDIA = "nvidia_api_key"
        private const val KEY_GROQ = "groq_api_key"
        private const val KEY_CEREBRAS = "cerebras_api_key"
        private const val KEY_OLLAMA_CLOUD = "ollama_cloud_api_key"
        private const val KEY_OPENROUTER = "openrouter_api_key"
        private const val KEY_OPENAI = "openai_api_key"
        private const val KEY_ANTHROPIC = "anthropic_api_key"
        private const val KEY_OPENCODE = "opencode_api_key"
        private const val KEY_CUSTOM = "custom_api_key"
    }
}

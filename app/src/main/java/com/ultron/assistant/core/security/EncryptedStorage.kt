package com.ultron.assistant.core.security

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Encrypted at-rest storage using Android Keystore + AES-256-GCM.
 *
 * Every value is encrypted before it hits SharedPreferences. Keys live in the
 * TEE-backed Android Keystore (never in plaintext). This is Ultron's
 * "encrypted vault" for conversations, memories, API keys, and settings at
 * rest — user-controlled, device-bound, and wiped by delete-everything.
 *
 * No remote backup of keys. No cloud sync. If the phone is lost, the data is
 * unrecoverable without the device's own credential store.
 */
@Singleton
class EncryptedStorage @Inject constructor(
    @ApplicationContext private val context: Context
) {

    private val prefs by lazy {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "ultron_encrypted_vault",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    /** Store a string value, encrypted at rest. */
    fun putString(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }

    /** Read a string value, decrypted from the keystore. Returns null if absent. */
    fun getString(key: String): String? = prefs.getString(key, null)

    /** Remove a value. */
    fun remove(key: String) {
        prefs.edit().remove(key).apply()
    }

    /** Clear every key — used by delete-everything for true secure deletion. */
    fun clearAll() {
        prefs.edit().clear().apply()
    }

    companion object {
        const val KEY_API_KEY_GEMINI = "enc_api_key_gemini"
        const val KEY_API_KEY_NVIDIA = "enc_api_key_nvidia"
        const val KEY_SETTINGS_JSON = "enc_settings_json"
        const val KEY_USER_MEMORIES_JSON = "enc_user_memories_json"
    }
}

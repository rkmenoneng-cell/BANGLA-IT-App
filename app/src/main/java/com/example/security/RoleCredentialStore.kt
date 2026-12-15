package com.example.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

data class SavedRoleCredentials(
    val role: String,
    val username: String = "",
    val password: String = ""
) {
    val isComplete: Boolean
        get() = username.isNotBlank() && password.isNotBlank()
}

/**
 * Stores login credentials separately for Customer ("customer") and Agent ("agent") roles
 * using EncryptedSharedPreferences backed by an AES256_GCM Android Keystore MasterKey.
 */
class RoleCredentialStore(context: Context) {

    companion object {
        private const val PREF_FILE_NAME = "banglait_secure_role_creds"

        const val ROLE_CUSTOMER = "customer"
        const val ROLE_AGENT = "agent"

        const val KEY_CUSTOMER_USERNAME = "cred_customer_username"
        const val KEY_CUSTOMER_PASSWORD = "cred_customer_password"
        const val KEY_AGENT_USERNAME = "cred_agent_username"
        const val KEY_AGENT_PASSWORD = "cred_agent_password"

        fun normalizeRole(raw: String?): String = when (raw?.trim()?.lowercase()) {
            ROLE_CUSTOMER -> ROLE_CUSTOMER
            else -> ROLE_AGENT
        }
    }

    private val appContext = context.applicationContext
    private val encryptedPrefs: SharedPreferences? = createEncryptedPrefsSafely()

    private fun createEncryptedPrefsSafely(): SharedPreferences? {
        return try {
            buildEncryptedPrefs()
        } catch (_: Exception) {
            // Recover cleanly if KeyStore key was invalidated (e.g., after device backup restore)
            runCatching {
                appContext.deleteSharedPreferences(PREF_FILE_NAME)
                buildEncryptedPrefs()
            }.getOrNull()
        }
    }

    private fun buildEncryptedPrefs(): SharedPreferences {
        val masterKey = MasterKey.Builder(appContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        return EncryptedSharedPreferences.create(
            appContext,
            PREF_FILE_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    private fun keysForRole(role: String): Pair<String, String> {
        return if (normalizeRole(role) == ROLE_CUSTOMER) {
            KEY_CUSTOMER_USERNAME to KEY_CUSTOMER_PASSWORD
        } else {
            KEY_AGENT_USERNAME to KEY_AGENT_PASSWORD
        }
    }

    fun saveCredentials(role: String, username: String, password: String): Boolean {
        val cleanUser = username.trim()
        val cleanPass = password
        if (cleanUser.isBlank() || cleanPass.isBlank()) return false
        val prefs = encryptedPrefs ?: return false
        val (userKey, passKey) = keysForRole(role)
        prefs.edit()
            .putString(userKey, cleanUser)
            .putString(passKey, cleanPass)
            .apply()
        return true
    }

    fun getCredentials(role: String): SavedRoleCredentials {
        val normalized = normalizeRole(role)
        val prefs = encryptedPrefs ?: return SavedRoleCredentials(role = normalized)
        val (userKey, passKey) = keysForRole(normalized)
        val user = prefs.getString(userKey, "").orEmpty()
        val pass = prefs.getString(passKey, "").orEmpty()
        return SavedRoleCredentials(
            role = normalized,
            username = user,
            password = pass
        )
    }

    fun clearCredentials(role: String) {
        val prefs = encryptedPrefs ?: return
        val (userKey, passKey) = keysForRole(role)
        prefs.edit()
            .remove(userKey)
            .remove(passKey)
            .apply()
    }

    fun clearAllCredentials() {
        val prefs = encryptedPrefs ?: return
        prefs.edit()
            .remove(KEY_CUSTOMER_USERNAME)
            .remove(KEY_CUSTOMER_PASSWORD)
            .remove(KEY_AGENT_USERNAME)
            .remove(KEY_AGENT_PASSWORD)
            .apply()
    }
}

package com.abyss.manager.data.local

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Credentials live only here: AES-256 encrypted preferences backed by the Android Keystore.
 * Nothing secret is ever compiled into the APK.
 */
class SecureStore(private val context: Context) {
    private val prefs: SharedPreferences = create()

    private fun create(): SharedPreferences {
        fun build(): SharedPreferences {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            return EncryptedSharedPreferences.create(
                context,
                FILE,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        }
        return try {
            build()
        } catch (e: Exception) {
            // Keystore invalidated (restore, lock-screen change...): start clean rather than crash.
            context.deleteSharedPreferences(FILE)
            build()
        }
    }

    val apiKey: String? get() = prefs.getString(K_API_KEY, null)
    val jwt: String? get() = prefs.getString(K_JWT, null)
    val email: String? get() = prefs.getString(K_EMAIL, null)

    fun setApiKey(key: String) {
        prefs.edit().putString(K_API_KEY, key.trim()).apply()
    }

    fun setJwt(token: String, expiresInSec: Long, email: String?) {
        prefs.edit()
            .putString(K_JWT, token)
            .putLong(K_JWT_EXP, System.currentTimeMillis() + expiresInSec * 1000L)
            .putString(K_EMAIL, email)
            .apply()
    }

    fun jwtExpired(): Boolean {
        val exp = prefs.getLong(K_JWT_EXP, 0L)
        return exp != 0L && System.currentTimeMillis() >= exp
    }

    fun clearJwt() {
        prefs.edit().remove(K_JWT).remove(K_JWT_EXP).apply()
    }

    fun clearAll() {
        prefs.edit().clear().apply()
    }

    private companion object {
        const val FILE = "abyss_secure_prefs"
        const val K_API_KEY = "api_key"
        const val K_JWT = "jwt"
        const val K_JWT_EXP = "jwt_exp"
        const val K_EMAIL = "email"
    }
}

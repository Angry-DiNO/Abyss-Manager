package com.abyss.manager.data.local

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.abyss.manager.data.network.ApiClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

enum class ThemeMode { SYSTEM, LIGHT, DARK }
enum class AuthMode { API_KEY, PROXY_JWT }

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val authMode: AuthMode = AuthMode.API_KEY,
    val apiBase: String = ApiClient.DEFAULT_API_BASE,
    val uploadBase: String = ApiClient.DEFAULT_UPLOAD_BASE,
    val defaultFolderId: String? = null,
    val defaultFolderName: String? = null,
    val gridView: Boolean = false,
    val playbackTemplate: String = "",
)

private val Context.dataStore by preferencesDataStore(name = "abyss_settings")

class SettingsStore(private val context: Context, scope: CoroutineScope) {
    private val kTheme = stringPreferencesKey("theme")
    private val kDynamic = booleanPreferencesKey("dynamic")
    private val kAuthMode = stringPreferencesKey("auth_mode")
    private val kApiBase = stringPreferencesKey("api_base")
    private val kUploadBase = stringPreferencesKey("upload_base")
    private val kFolderId = stringPreferencesKey("default_folder_id")
    private val kFolderName = stringPreferencesKey("default_folder_name")
    private val kGrid = booleanPreferencesKey("grid")
    private val kPlayback = stringPreferencesKey("playback_template")

    val flow: Flow<AppSettings> = context.dataStore.data.map { it.toSettings() }

    /** Synchronous snapshot for interceptors / workers. Kept fresh by the collector below. */
    @Volatile
    var current: AppSettings = runBlocking { flow.first() }
        private set

    init {
        scope.launch { flow.collect { current = it } }
    }

    private fun Preferences.toSettings() = AppSettings(
        themeMode = this[kTheme]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.SYSTEM,
        dynamicColor = this[kDynamic] ?: true,
        authMode = this[kAuthMode]?.let { runCatching { AuthMode.valueOf(it) }.getOrNull() } ?: AuthMode.API_KEY,
        apiBase = this[kApiBase] ?: ApiClient.DEFAULT_API_BASE,
        uploadBase = this[kUploadBase] ?: ApiClient.DEFAULT_UPLOAD_BASE,
        defaultFolderId = this[kFolderId],
        defaultFolderName = this[kFolderName],
        gridView = this[kGrid] ?: false,
        playbackTemplate = this[kPlayback] ?: "",
    )

    private suspend fun mutate(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.dataStore.edit { block(it) }
        current = context.dataStore.data.first().toSettings()
    }

    suspend fun setTheme(mode: ThemeMode) = mutate { it[kTheme] = mode.name }
    suspend fun setDynamicColor(on: Boolean) = mutate { it[kDynamic] = on }
    suspend fun setAuthMode(mode: AuthMode) = mutate { it[kAuthMode] = mode.name }
    suspend fun setApiBase(v: String) = mutate { it[kApiBase] = v.trim() }
    suspend fun setUploadBase(v: String) = mutate { it[kUploadBase] = v.trim() }
    suspend fun setGrid(on: Boolean) = mutate { it[kGrid] = on }
    suspend fun setPlaybackTemplate(v: String) = mutate { it[kPlayback] = v.trim() }
    suspend fun setDefaultFolder(id: String?, name: String?) = mutate {
        if (id == null) {
            it.remove(kFolderId)
            it.remove(kFolderName)
        } else {
            it[kFolderId] = id
            it[kFolderName] = name ?: id
        }
    }
}

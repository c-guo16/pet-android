package com.example.pet_android.data.repository

import android.content.Context
import com.example.pet_android.BuildConfig
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

/** DataStore instance shared across the app. */
private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "pet_settings")

/**
 * Repository for persisting user settings via DataStore Preferences.
 */
class SettingsRepository(private val context: Context) {

    companion object {
        private val WS_URL_KEY = stringPreferencesKey("ws_url")
        private val DEVICE_ID_KEY = stringPreferencesKey("device_id")
        private val FAMILY_ROLE_KEY = stringPreferencesKey("family_role")
        private val DISPLAY_NAME_KEY = stringPreferencesKey("display_name")
        private val BAIDU_API_KEY = stringPreferencesKey("baidu_api_key")
        private val BAIDU_SECRET_KEY = stringPreferencesKey("baidu_secret_key")
        private val WEATHER_PUSH_TIME_KEY = stringPreferencesKey("weather_push_time")
        const val DEFAULT_WS_URL = "ws://localhost:8767/ws"
        const val DEFAULT_API_TOKEN = "pet_default_token_2026"
        val DEFAULT_BAIDU_API_KEY = BuildConfig.BAIDU_API_KEY
        val DEFAULT_BAIDU_SECRET_KEY = BuildConfig.BAIDU_SECRET_KEY
    }

    /** Observe the current WebSocket URL (emits DEFAULT_WS_URL if not set). */
    val wsUrlFlow: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[WS_URL_KEY] ?: DEFAULT_WS_URL
    }

    /** Observe the device ID (unique per installation). */
    val deviceIdFlow: Flow<String?> = context.dataStore.data.map { prefs ->
        prefs[DEVICE_ID_KEY]
    }

    /** Observe the family role (e.g. "son", "mother", "father"). */
    val familyRoleFlow: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[FAMILY_ROLE_KEY] ?: ""
    }

    /** Observe the display name (how agent should address this user). */
    val displayNameFlow: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[DISPLAY_NAME_KEY] ?: ""
    }

    /** Observe the Baidu Speech API Key (falls back to built-in default). */
    val baiduApiKeyFlow: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[BAIDU_API_KEY] ?: DEFAULT_BAIDU_API_KEY
    }

    /** Observe the Baidu Speech Secret Key (falls back to built-in default). */
    val baiduSecretKeyFlow: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[BAIDU_SECRET_KEY] ?: DEFAULT_BAIDU_SECRET_KEY
    }

    /** Observe the weather push time (e.g. "07:00", "07:30"). Empty string means disabled. */
    val weatherPushTimeFlow: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[WEATHER_PUSH_TIME_KEY] ?: ""
    }

    /**
     * Get or create a unique device ID for this installation.
     * Generated once on first launch and persisted across app restarts.
     * Used to uniquely identify this device when connecting to the same agent
     * from multiple phones, preventing userId collisions.
     */
    suspend fun getOrCreateDeviceId(): String {
        val existing = context.dataStore.data.first()[DEVICE_ID_KEY]
        if (existing != null) return existing

        // Generate a short unique suffix (first 8 chars of UUID)
        val newId = UUID.randomUUID().toString().take(8)
        context.dataStore.edit { prefs ->
            prefs[DEVICE_ID_KEY] = newId
        }
        return newId
    }

    /** Save a new WebSocket URL. */
    suspend fun setWsUrl(url: String) {
        context.dataStore.edit { prefs ->
            prefs[WS_URL_KEY] = url
        }
    }

    /** Reset WebSocket URL to default. */
    suspend fun resetWsUrl() {
        context.dataStore.edit { prefs ->
            prefs.remove(WS_URL_KEY)
        }
    }

    /** Save the family profile (role + display name). */
    suspend fun setFamilyProfile(role: String, displayName: String) {
        context.dataStore.edit { prefs ->
            prefs[FAMILY_ROLE_KEY] = role
            prefs[DISPLAY_NAME_KEY] = displayName
        }
    }

    /** Get the current family profile synchronously. */
    suspend fun getFamilyProfile(): Pair<String, String> {
        val prefs = context.dataStore.data.first()
        val role = prefs[FAMILY_ROLE_KEY] ?: ""
        val displayName = prefs[DISPLAY_NAME_KEY] ?: ""
        return Pair(role, displayName)
    }

    /** Save Baidu Speech API credentials. */
    suspend fun setBaiduSpeechKeys(apiKey: String, secretKey: String) {
        context.dataStore.edit { prefs ->
            prefs[BAIDU_API_KEY] = apiKey
            prefs[BAIDU_SECRET_KEY] = secretKey
        }
    }

    /** Save the weather push time (e.g. "07:00", "07:30", or "" to disable). */
    suspend fun setWeatherPushTime(time: String) {
        context.dataStore.edit { prefs ->
            prefs[WEATHER_PUSH_TIME_KEY] = time
        }
    }

    /** Get Baidu Speech API credentials synchronously. */
    suspend fun getBaiduSpeechKeys(): Pair<String, String> {
        val prefs = context.dataStore.data.first()
        val apiKey = prefs[BAIDU_API_KEY] ?: ""
        val secretKey = prefs[BAIDU_SECRET_KEY] ?: ""
        return Pair(apiKey, secretKey)
    }
}

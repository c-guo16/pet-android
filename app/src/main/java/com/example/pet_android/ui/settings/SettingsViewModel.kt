package com.example.pet_android.ui.settings

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.pet_android.data.repository.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

/**
 * Mapping from family role key to the Chinese label used as SenderName.
 * Agent will see this label in the Sender metadata and identify the user.
 */
private val ROLE_DISPLAY_NAME_MAP = mapOf(
    "son" to "儿子",
    "mother" to "母亲",
    "father" to "父亲"
)

/**
 * ViewModel for the Settings screen.
 * Manages WebSocket URL editing, validation, and persistence.
 */
class SettingsViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        private const val TAG = "SettingsViewModel"
    }

    val settingsRepository = SettingsRepository(application)

    private val _wsUrl = MutableStateFlow("")
    val wsUrl: StateFlow<String> = _wsUrl.asStateFlow()

    private val _urlError = MutableStateFlow<String?>(null)
    val urlError: StateFlow<String?> = _urlError.asStateFlow()

    private val _isSaved = MutableStateFlow(false)
    val isSaved: StateFlow<Boolean> = _isSaved.asStateFlow()

    private val _familyRole = MutableStateFlow("")
    val familyRole: StateFlow<String> = _familyRole.asStateFlow()

    private val _familySaved = MutableStateFlow(false)
    val familySaved: StateFlow<Boolean> = _familySaved.asStateFlow()

    private val _baiduApiKey = MutableStateFlow("")
    val baiduApiKey: StateFlow<String> = _baiduApiKey.asStateFlow()

    private val _baiduSecretKey = MutableStateFlow("")
    val baiduSecretKey: StateFlow<String> = _baiduSecretKey.asStateFlow()

    private val _baiduSaved = MutableStateFlow(false)
    val baiduSaved: StateFlow<Boolean> = _baiduSaved.asStateFlow()

    private val _weatherPushTime = MutableStateFlow("")
    val weatherPushTime: StateFlow<String> = _weatherPushTime.asStateFlow()

    private val _weatherPushTimeSaved = MutableStateFlow(false)
    val weatherPushTimeSaved: StateFlow<Boolean> = _weatherPushTimeSaved.asStateFlow()

    init {
        viewModelScope.launch {
            settingsRepository.wsUrlFlow.collect { url ->
                _wsUrl.value = url
            }
        }
        viewModelScope.launch {
            settingsRepository.familyRoleFlow.collect { role ->
                _familyRole.value = role
            }
        }
        viewModelScope.launch {
            settingsRepository.baiduApiKeyFlow.collect { key ->
                _baiduApiKey.value = key
            }
        }
        viewModelScope.launch {
            settingsRepository.baiduSecretKeyFlow.collect { key ->
                _baiduSecretKey.value = key
            }
        }
        viewModelScope.launch {
            settingsRepository.weatherPushTimeFlow.collect { time ->
                _weatherPushTime.value = time
            }
        }
    }

    fun updateUrl(url: String) {
        _wsUrl.value = url
        _urlError.value = null
        _isSaved.value = false
    }

    fun validateAndSave(): Boolean {
        val url = _wsUrl.value.trim()

        // Validate URL format
        if (!url.startsWith("ws://") && !url.startsWith("wss://")) {
            _urlError.value = "URL 必须以 ws:// 或 wss:// 开头"
            return false
        }

        if (url.length < 8) {
            _urlError.value = "URL 格式无效"
            return false
        }

        _urlError.value = null
        viewModelScope.launch {
            settingsRepository.setWsUrl(url)
            _isSaved.value = true
        }
        return true
    }

    fun updateFamilyRole(role: String) {
        _familyRole.value = role
        _familySaved.value = false
    }

    /**
     * Save the selected family role, auto-mapping it to a display name
     * that the agent will see in Sender metadata.
     */
    fun saveFamilyProfile(): Boolean {
        val role = _familyRole.value.trim()
        if (role.isBlank()) return false
        val displayName = ROLE_DISPLAY_NAME_MAP[role] ?: role
        viewModelScope.launch {
            settingsRepository.setFamilyProfile(role, displayName)
            _familySaved.value = true
        }
        return true
    }

    fun resetToDefault() {
        viewModelScope.launch {
            settingsRepository.resetWsUrl()
            _wsUrl.value = SettingsRepository.DEFAULT_WS_URL
            _urlError.value = null
            _isSaved.value = true
        }
    }

    // ─── Baidu Speech Config ────────────────────────────────────────

    fun updateBaiduApiKey(key: String) {
        _baiduApiKey.value = key
        _baiduSaved.value = false
    }

    fun updateBaiduSecretKey(key: String) {
        _baiduSecretKey.value = key
        _baiduSaved.value = false
    }

    /**
     * Save Baidu Speech API credentials.
     * Returns true if both keys are non-empty and saved successfully.
     */
    fun saveBaiduKeys(): Boolean {
        val apiKey = _baiduApiKey.value.trim()
        val secretKey = _baiduSecretKey.value.trim()
        if (apiKey.isBlank() || secretKey.isBlank()) return false
        viewModelScope.launch {
            settingsRepository.setBaiduSpeechKeys(apiKey, secretKey)
            _baiduSaved.value = true
        }
        return true
    }

    // ─── Push Test ──────────────────────────────────────────────────

    /** State for weather push test: null = idle, "loading" = in progress, "success:..." or "error:..." */
    private val _pushTestState = MutableStateFlow<String?>(null)
    val pushTestState: StateFlow<String?> = _pushTestState.asStateFlow()

    /**
     * Trigger a weather push test by calling the pet-channel HTTP API.
     * The API will use the stored location (lat/lng) for the familyRole to query weather
     * via the daily-weather-push skill, then push the result via JPush.
     */
    fun testWeatherPush() {
        _pushTestState.value = "loading"
        viewModelScope.launch {
            try {
                val role = settingsRepository.familyRoleFlow.first()
                if (role.isBlank()) {
                    _pushTestState.value = "error:请先在设置中选择家庭身份"
                    return@launch
                }

                val wsUrl = settingsRepository.wsUrlFlow.first()
                // Convert ws://host:port/ws to http://host:port/api/push/weather-test
                val httpBaseUrl = wsUrl
                    .replace("wss://", "https://")
                    .replace("ws://", "http://")
                    .removeSuffix("/ws")
                val apiUrl = "$httpBaseUrl/api/push/weather-test"

                val requestBody = JSONObject().apply {
                    put("token", SettingsRepository.DEFAULT_API_TOKEN)
                    put("familyRole", role)
                }

                val result = withContext(Dispatchers.IO) {
                    val url = URL(apiUrl)
                    val conn = url.openConnection() as HttpURLConnection
                    conn.requestMethod = "POST"
                    conn.setRequestProperty("Content-Type", "application/json")
                    conn.doOutput = true
                    conn.connectTimeout = 30000
                    conn.readTimeout = 60000 // Agent may take time to query weather

                    OutputStreamWriter(conn.outputStream).use { writer ->
                        writer.write(requestBody.toString())
                        writer.flush()
                    }

                    val responseCode = conn.responseCode
                    val responseBody = if (responseCode in 200..299) {
                        conn.inputStream.bufferedReader().readText()
                    } else {
                        conn.errorStream?.bufferedReader()?.readText() ?: "HTTP $responseCode"
                    }
                    conn.disconnect()
                    Pair(responseCode, responseBody)
                }

                val (code, body) = result
                if (code in 200..299) {
                    val json = JSONObject(body)
                    val weather = json.optString("weather", "")
                    _pushTestState.value = "success:$weather"
                    Log.d(TAG, "Weather push test success: $weather")
                } else {
                    val json = try { JSONObject(body) } catch (e: Exception) { null }
                    val error = json?.optString("error") ?: body
                    _pushTestState.value = "error:$error"
                    Log.e(TAG, "Weather push test failed: $code $error")
                }
            } catch (e: Exception) {
                _pushTestState.value = "error:${e.message}"
                Log.e(TAG, "Weather push test exception", e)
            }
        }
    }

    fun clearPushTestState() {
        _pushTestState.value = null
    }

    // ─── Weather Push Time ──────────────────────────────────────────

    fun updateWeatherPushTime(time: String) {
        _weatherPushTime.value = time
        _weatherPushTimeSaved.value = false
    }

    /**
     * Save the weather push time. The value is synced to the backend
     * immediately via the update_settings WebSocket message.
     */
    fun saveWeatherPushTime(): Boolean {
        val time = _weatherPushTime.value
        viewModelScope.launch {
            settingsRepository.setWeatherPushTime(time)
            _weatherPushTimeSaved.value = true
        }
        return true
    }
}

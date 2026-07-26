package com.example.pet_android.ui.chat

import android.content.Context
import android.util.Log
import com.example.pet_android.data.network.AudioRecorder
import com.example.pet_android.data.network.BaiduSpeechService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Speech recognition helper powered by Baidu Speech REST API.
 *
 * Replaces the previous Android-native SpeechRecognizer implementation
 * to avoid dependency on Google services / network issues in China.
 *
 * Flow:
 * 1. User taps mic → [startListening] → starts PCM recording
 * 2. User taps stop → [stopListening] → stops recording, sends audio to Baidu API
 * 3. Baidu returns text → [onResult] callback fires
 *
 * Exposes state as [StateFlow]s for easy Compose integration.
 */
class SpeechRecognizerHelper(private val context: Context) {

    companion object {
        private const val TAG = "SpeechRecognizerHelper"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val audioRecorder = AudioRecorder(context)
    private val baiduService = BaiduSpeechService()

    // Baidu API credentials (set before calling startListening)
    var apiKey: String = ""
    var secretKey: String = ""
    var deviceId: String = "pet_android_default"

    private val _isListening = MutableStateFlow(false)
    /** Whether the recorder is currently capturing audio. */
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _partialResult = MutableStateFlow("")
    /** Status text shown while recording/processing. */
    val partialResult: StateFlow<String> = _partialResult.asStateFlow()

    private val _finalResult = MutableStateFlow("")
    /** Final recognized text after Baidu API returns. */
    val finalResult: StateFlow<String> = _finalResult.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    /** Error message if recognition fails, null otherwise. */
    val error: StateFlow<String?> = _error.asStateFlow()

    /** Callback invoked when a final result is available. */
    var onResult: ((String) -> Unit)? = null

    /**
     * Check if Baidu speech recognition is properly configured.
     */
    fun isAvailable(): Boolean {
        return apiKey.isNotBlank() && secretKey.isNotBlank()
    }

    /**
     * Start recording audio for speech recognition.
     */
    fun startListening(language: String = "zh-CN") {
        if (_isListening.value) {
            Log.w(TAG, "Already listening, ignoring startListening call")
            return
        }

        if (!isAvailable()) {
            _error.value = "请先在设置中配置百度语音 API Key"
            Log.e(TAG, "Baidu Speech API not configured (apiKey or secretKey is empty)")
            return
        }

        // Reset state
        _partialResult.value = ""
        _finalResult.value = ""
        _error.value = null

        val started = audioRecorder.startRecording()
        if (!started) {
            _error.value = "录音启动失败，请检查麦克风权限"
            Log.e(TAG, "Failed to start AudioRecorder")
            return
        }

        _isListening.value = true
        _partialResult.value = "正在录音..."
        Log.d(TAG, "Started listening (Baidu Speech, language=$language)")
    }

    /**
     * Stop recording and send audio to Baidu for recognition.
     */
    fun stopListening() {
        if (!_isListening.value) {
            Log.w(TAG, "Not listening, ignoring stopListening call")
            return
        }

        _partialResult.value = "正在识别..."
        Log.d(TAG, "Stopping recording, sending to Baidu...")

        scope.launch {
            try {
                val pcmData = audioRecorder.stopRecording()
                _isListening.value = false

                if (pcmData == null || pcmData.isEmpty()) {
                    _error.value = "未录到音频，请重试"
                    _partialResult.value = ""
                    Log.w(TAG, "No audio data captured")
                    return@launch
                }

                // Check minimum audio length (~0.5s at 16kHz 16-bit mono = 16000 bytes)
                val durationSec = pcmData.size / (AudioRecorder.SAMPLE_RATE * 2.0)
                Log.d(TAG, "Audio captured: ${pcmData.size} bytes (${String.format("%.1f", durationSec)}s)")

                if (durationSec < 0.3) {
                    _error.value = "录音时间太短，请重试"
                    _partialResult.value = ""
                    Log.w(TAG, "Audio too short: ${durationSec}s")
                    return@launch
                }

                // Send to Baidu Speech API
                val text = baiduService.recognizeWithAuth(
                    pcmData = pcmData,
                    apiKey = apiKey,
                    secretKey = secretKey,
                    deviceId = deviceId
                )

                _partialResult.value = ""

                if (text.isNullOrBlank()) {
                    _error.value = "未识别到语音，请重试"
                    Log.w(TAG, "Baidu returned empty result")
                    return@launch
                }

                Log.d(TAG, "Final result: $text")
                _finalResult.value = text
                onResult?.invoke(text)

            } catch (e: Exception) {
                _isListening.value = false
                _partialResult.value = ""
                _error.value = "语音识别失败: ${e.message}"
                Log.e(TAG, "Recognition failed", e)
            }
        }
    }

    /**
     * Cancel the current recording without producing a result.
     */
    fun cancel() {
        audioRecorder.release()
        _isListening.value = false
        _partialResult.value = ""
    }

    /**
     * Release all resources. Call this when the helper is no longer needed.
     */
    fun destroy() {
        cancel()
        baiduService.clearTokenCache()
    }
}

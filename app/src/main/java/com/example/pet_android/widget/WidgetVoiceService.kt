package com.example.pet_android.widget

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.IBinder
import android.util.Log
import android.widget.RemoteViews
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.example.pet_android.MainActivity
import com.example.pet_android.R
import com.example.pet_android.data.network.AudioRecorder
import com.example.pet_android.data.network.BaiduSpeechService
import com.example.pet_android.data.repository.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * BroadcastReceiver that handles mic button clicks from the widget.
 * Toggles recording on/off by starting/commanding WidgetVoiceService.
 */
class WidgetVoiceReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_TOGGLE_VOICE = "com.example.pet_android.ACTION_TOGGLE_VOICE"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_TOGGLE_VOICE) return
        Log.d("WidgetVoiceReceiver", "Mic button clicked, forwarding to service")

        val serviceIntent = Intent(context, WidgetVoiceService::class.java).apply {
            action = ACTION_TOGGLE_VOICE
        }
        context.startForegroundService(serviceIntent)
    }
}

/**
 * Foreground Service that handles voice recording for the widget.
 * No UI window is shown — the user just taps the mic button on the widget
 * to start recording, and taps again to stop. Status is shown by updating
 * the widget's input bar hint text.
 *
 * Flow:
 * 1. First tap  → start recording, update widget hint to "🔴 正在录音..."
 * 2. Second tap → stop recording, recognize via Baidu Speech API,
 *                 send result to MainActivity as widget_message
 */
class WidgetVoiceService : Service() {

    companion object {
        private const val TAG = "WidgetVoiceService"
        private const val CHANNEL_ID = "widget_voice_channel"
        private const val NOTIFICATION_ID = 2002

        @Volatile
        var isRecording = false
            private set
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var audioRecorder: AudioRecorder? = null
    private val baiduService = BaiduSpeechService()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == WidgetVoiceReceiver.ACTION_TOGGLE_VOICE) {
            // Must call startForeground immediately
            startForeground(NOTIFICATION_ID, buildNotification())

            if (!isRecording) {
                startRecording()
            } else {
                stopRecordingAndRecognize()
            }
        }
        return START_NOT_STICKY
    }

    private fun startRecording() {
        // Check permission
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            Log.e(TAG, "RECORD_AUDIO permission not granted")
            Toast.makeText(this, "需要麦克风权限，请先打开APP授权", Toast.LENGTH_SHORT).show()
            stopSelf()
            return
        }

        audioRecorder = AudioRecorder(this)
        val started = audioRecorder!!.startRecording()
        if (!started) {
            Log.e(TAG, "Failed to start recording")
            Toast.makeText(this, "录音启动失败", Toast.LENGTH_SHORT).show()
            stopSelf()
            return
        }

        isRecording = true
        Log.d(TAG, "Recording started from widget")

        // Update widget hint to show recording state
        updateWidgetHint("🔴 正在录音...再点麦克风停止")
        // Update mic icon tint to indicate recording
        updateMicRecordingState(true)
    }

    private fun stopRecordingAndRecognize() {
        if (!isRecording) {
            stopSelf()
            return
        }

        isRecording = false
        updateWidgetHint("正在识别语音...")
        updateMicRecordingState(false)

        scope.launch {
            try {
                val pcmData = audioRecorder?.stopRecording()
                audioRecorder?.release()
                audioRecorder = null

                if (pcmData == null || pcmData.isEmpty()) {
                    Log.w(TAG, "No audio data captured")
updateWidgetHint("和丸山彩聊聊天吧！")
                    Toast.makeText(this@WidgetVoiceService, "未录到音频", Toast.LENGTH_SHORT).show()
                    stopSelf()
                    return@launch
                }

                val durationSec = pcmData.size / (AudioRecorder.SAMPLE_RATE * 2.0)
                Log.d(TAG, "Audio: ${pcmData.size} bytes (${String.format("%.1f", durationSec)}s)")

                if (durationSec < 0.3) {
updateWidgetHint("和丸山彩聊聊天吧！")
                    Toast.makeText(this@WidgetVoiceService, "录音时间太短", Toast.LENGTH_SHORT).show()
                    stopSelf()
                    return@launch
                }

                // Get Baidu API credentials
                val settingsRepo = SettingsRepository(applicationContext)
                val apiKey = settingsRepo.baiduApiKeyFlow.first()
                val secretKey = settingsRepo.baiduSecretKeyFlow.first()
                val deviceId = settingsRepo.deviceIdFlow.first() ?: "pet_android_default"

                if (apiKey.isBlank() || secretKey.isBlank()) {
updateWidgetHint("和丸山彩聊聊天吧！")
                    Toast.makeText(this@WidgetVoiceService, "请先配置百度语音API", Toast.LENGTH_SHORT).show()
                    stopSelf()
                    return@launch
                }

                // Recognize
                val text = baiduService.recognizeWithAuth(pcmData, apiKey, secretKey, deviceId)

                if (text.isNullOrBlank()) {
updateWidgetHint("和丸山彩聊聊天吧！")
                    Toast.makeText(this@WidgetVoiceService, "未识别到语音", Toast.LENGTH_SHORT).show()
                    stopSelf()
                    return@launch
                }

                Log.d(TAG, "Recognized: $text")

                // Reset widget hint
updateWidgetHint("和丸山彩聊聊天吧！")

                // Send to MainActivity, same as text input
                val mainIntent = Intent(this@WidgetVoiceService, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(WidgetInputActivity.EXTRA_WIDGET_MESSAGE, text)
                    putExtra(WidgetInputActivity.EXTRA_AGENT_ID, "aya")
                }
                startActivity(mainIntent)
                stopSelf()

            } catch (e: Exception) {
                Log.e(TAG, "Recognition failed", e)
updateWidgetHint("和丸山彩聊聊天吧！")
                Toast.makeText(this@WidgetVoiceService, "语音识别失败", Toast.LENGTH_SHORT).show()
                stopSelf()
            }
        }
    }

    /**
     * Update the widget's input bar hint text to reflect current state.
     */
    private fun updateWidgetHint(hint: String) {
        try {
            val mgr = AppWidgetManager.getInstance(this)
            val ids = mgr.getAppWidgetIds(
                ComponentName(this, PetWidgetProvider::class.java)
            )
            for (id in ids) {
                val views = RemoteViews(packageName, R.layout.widget_webp)
                views.setTextViewText(R.id.widget_input_bar, "")
                views.setCharSequence(R.id.widget_input_bar, "setHint", hint)
                mgr.partiallyUpdateAppWidget(id, views)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to update widget hint", e)
        }
    }

    /**
     * Update the mic button appearance to indicate recording state.
     * When recording, we change the mic icon tint to red.
     */
    private fun updateMicRecordingState(recording: Boolean) {
        try {
            val mgr = AppWidgetManager.getInstance(this)
            val ids = mgr.getAppWidgetIds(
                ComponentName(this, PetWidgetProvider::class.java)
            )
            for (id in ids) {
                val views = RemoteViews(packageName, R.layout.widget_webp)
                if (recording) {
                    // Red tint when recording
                    views.setInt(R.id.widget_mic_btn, "setColorFilter", 0xFFFF0000.toInt())
                } else {
                    // Clear tint (restore original)
                    views.setInt(R.id.widget_mic_btn, "setColorFilter", 0)
                }
                mgr.partiallyUpdateAppWidget(id, views)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to update mic state", e)
        }
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "语音录入",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Widget voice recording service"
            setShowBadge(false)
        }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("语音录入")
            .setContentText(if (isRecording) "正在录音..." else "正在识别...")
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isRecording) {
            isRecording = false
            audioRecorder?.release()
            audioRecorder = null
updateWidgetHint("和丸山彩聊聊天吧！")
            updateMicRecordingState(false)
        }
        scope.cancel()
    }
}
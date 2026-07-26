package com.example.pet_android.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.Toast
import com.example.pet_android.data.repository.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

/**
 * BroadcastReceiver that triggers weather push directly from the widget
 * without opening the main app. Runs the HTTP request in a coroutine scope.
 */
class WidgetWeatherReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_WEATHER_PUSH = "com.example.pet_android.ACTION_WIDGET_WEATHER_PUSH"
        private const val TAG = "WidgetWeatherReceiver"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_WEATHER_PUSH) return

        Log.i(TAG, "Weather push triggered from widget")

        val pendingResult = goAsync()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

        scope.launch {
            try {
                val settingsRepo = SettingsRepository(context.applicationContext)
                val role = settingsRepo.familyRoleFlow.first()
                if (role.isBlank()) {
                    Toast.makeText(context, "请先在设置中选择家庭身份", Toast.LENGTH_SHORT).show()
                    pendingResult.finish()
                    return@launch
                }

                Toast.makeText(context, "正在查询天气...", Toast.LENGTH_SHORT).show()

                val wsUrl = settingsRepo.wsUrlFlow.first()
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
                    conn.readTimeout = 60000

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
                    Toast.makeText(context, "天气推送成功！请查看通知栏", Toast.LENGTH_SHORT).show()
                    Log.i(TAG, "Widget weather push success")
                } else {
                    val json = try { JSONObject(body) } catch (e: Exception) { null }
                    val error = json?.optString("error") ?: body
                    Toast.makeText(context, "天气查询失败: $error", Toast.LENGTH_SHORT).show()
                    Log.e(TAG, "Widget weather push failed: $code $body")
                }
            } catch (e: Exception) {
                Toast.makeText(context, "天气查询出错: ${e.message}", Toast.LENGTH_SHORT).show()
                Log.e(TAG, "Widget weather push exception", e)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
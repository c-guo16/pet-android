package com.example.pet_android

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.pet_android.data.location.LocationService
import com.example.pet_android.ui.chat.ChatViewModel
import com.example.pet_android.ui.chat.GroupChatViewModel
import com.example.pet_android.ui.navigation.AppNavigation
import com.example.pet_android.ui.theme.PetandroidTheme
import com.example.pet_android.widget.PetLauncherDetector
import com.example.pet_android.data.repository.SettingsRepository
import com.example.pet_android.widget.WidgetInputActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.app.AlarmManager
import android.app.NotificationChannel
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

class MainActivity : ComponentActivity() {

    companion object {
        private const val TAG = "MainActivity"

        // Widget action constants
        const val EXTRA_WIDGET_ACTION = "widget_action"
        const val ACTION_OPEN_KASUMI = "open_kasumi"
        const val ACTION_WEATHER_PUSH = "weather_push"
        const val ACTION_GROUP_CHAT = "group_chat"

        /**
         * Pending message from widget input. ChatScreen observes this
         * to auto-send the message once the UI is ready.
         */
        private val _pendingWidgetMessage = MutableStateFlow<String?>(null)
        val pendingWidgetMessage: StateFlow<String?> = _pendingWidgetMessage.asStateFlow()

        /**
         * Pending navigation target from widget buttons.
         * AppNavigation observes this to navigate to the correct screen.
         */
        private val _pendingNavigation = MutableStateFlow<String?>(null)
        val pendingNavigation: StateFlow<String?> = _pendingNavigation.asStateFlow()

        fun consumePendingWidgetMessage(): String? {
            val msg = _pendingWidgetMessage.value
            _pendingWidgetMessage.value = null
            return msg
        }

        fun consumePendingNavigation(): String? {
            val nav = _pendingNavigation.value
            _pendingNavigation.value = null
            return nav
        }
    }

    private var chatViewModel: ChatViewModel? = null
    private var groupChatViewModel: GroupChatViewModel? = null
    private lateinit var locationService: LocationService

    // Launcher for requesting POST_NOTIFICATIONS permission (Android 13+)
    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
            if (isGranted) {
                Log.i(TAG, "Notification permission granted")
            } else {
                Log.w(TAG, "Notification permission denied. Push notifications will not be displayed.")
            }
        }

    // Launcher for requesting location permission
    private val locationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { permissions ->
            val fineGranted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] ?: false
            val coarseGranted = permissions[Manifest.permission.ACCESS_COARSE_LOCATION] ?: false
            if (fineGranted || coarseGranted) {
                Log.i(TAG, "Location permission granted (fine=$fineGranted, coarse=$coarseGranted)")
                // Fetch and send location now that permission is granted
                fetchAndSendLocation()
            } else {
                Log.w(TAG, "Location permission denied. Weather push will use default city.")
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        locationService = LocationService(this)

        // Request notification permission for Android 13+ (API 33+)
        requestNotificationPermission()

        setContent {
            PetandroidTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    val vm: ChatViewModel = viewModel()
                    val groupVm: GroupChatViewModel = viewModel()
                    chatViewModel = vm
                    groupChatViewModel = groupVm
                    AppNavigation(chatViewModel = vm, groupChatViewModel = groupVm)
                }
            }
        }

        // Handle widget message intent
        handleWidgetIntent(intent)

        // Handle lifecycle: reconnect only if connections were lost
        // (e.g. server disconnected, network change). Since we no longer
        // disconnect in onStop(), this is just a safety net.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                chatViewModel?.reconnectIfNeeded()
                groupChatViewModel?.reconnectIfNeeded()
            }
        }

        // Request location permission and fetch location
        requestLocationPermission()

        // Check and prompt for usage stats permission (needed for launcher detection)
        checkUsageStatsPermission()

        // Check and prompt for exact alarm permission (needed for reliable polling)
        checkExactAlarmPermission()

        // Check and prompt for battery optimization exemption (critical for Honor/Huawei)
        checkBatteryOptimization()

        // Prompt user to hide the keepalive notification channel
        promptHideKeepaliveNotification()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleWidgetIntent(intent)
    }

    /**
     * Handle intent from widget input or widget shortcut buttons.
     */
    private fun handleWidgetIntent(intent: Intent?) {
        if (intent == null) return

        // Handle widget shortcut button actions
        val widgetAction = intent.getStringExtra(EXTRA_WIDGET_ACTION)
        if (widgetAction != null) {
            Log.i(TAG, "Widget action received: $widgetAction")
            intent.removeExtra(EXTRA_WIDGET_ACTION)

            when (widgetAction) {
                ACTION_OPEN_KASUMI -> {
                    // Navigate to Kasumi agent chat via pending navigation
                    _pendingNavigation.value = "chat_kasumi"
                }
                ACTION_WEATHER_PUSH -> {
                    // Weather push is now handled directly by WidgetWeatherReceiver
                    // without opening the app. This is a fallback.
                    triggerWeatherPush()
                }
                ACTION_GROUP_CHAT -> {
                    // Navigate to group chat screen
                    _pendingNavigation.value = "group_chat"
                }
            }
            return
        }

        // Handle widget input message
        val message = intent.getStringExtra(WidgetInputActivity.EXTRA_WIDGET_MESSAGE) ?: return
        val agentId = intent.getStringExtra(WidgetInputActivity.EXTRA_AGENT_ID) ?: "aya"

        Log.i(TAG, "Widget message received: '$message' for agent '$agentId'")

        // Switch to the target agent
        chatViewModel?.selectAgent(agentId)

        // Store the pending message for ChatScreen to pick up and send
        _pendingWidgetMessage.value = message

        // Clear the extras so it doesn't re-trigger on config change
        intent.removeExtra(WidgetInputActivity.EXTRA_WIDGET_MESSAGE)
        intent.removeExtra(WidgetInputActivity.EXTRA_AGENT_ID)
    }

    /**
     * Trigger a weather push test from the widget button.
     * Reuses the same API as SettingsViewModel.testWeatherPush().
     */
    private fun triggerWeatherPush() {
        lifecycleScope.launch {
            try {
                val settingsRepo = SettingsRepository(applicationContext)
                val role = settingsRepo.familyRoleFlow.first()
                if (role.isBlank()) {
                    Toast.makeText(this@MainActivity, "请先在设置中选择家庭身份", Toast.LENGTH_SHORT).show()
                    return@launch
                }

                Toast.makeText(this@MainActivity, "正在查询天气...", Toast.LENGTH_SHORT).show()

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
                    val json = JSONObject(body)
                    val weather = json.optString("weather", "查询成功")
                    Toast.makeText(this@MainActivity, "天气推送成功！", Toast.LENGTH_SHORT).show()
                    Log.i(TAG, "Widget weather push success: $weather")
                } else {
                    Toast.makeText(this@MainActivity, "天气查询失败", Toast.LENGTH_SHORT).show()
                    Log.e(TAG, "Widget weather push failed: $code $body")
                }
            } catch (e: Exception) {
                Toast.makeText(this@MainActivity, "天气查询出错: ${e.message}", Toast.LENGTH_SHORT).show()
                Log.e(TAG, "Widget weather push exception", e)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Notification clearing is now handled by ChatScreen's DisposableEffect,
        // which clears only the current agent's notifications on resume and agent switch.
        // Refresh location each time app comes to foreground
        if (locationService.hasLocationPermission()) {
            fetchAndSendLocation()
        }
    }

    override fun onStop() {
        super.onStop()
        // WebSocket connections are NO LONGER disconnected here.
        // They are managed at the application level (PetApplication singleton)
        // and kept alive by the foreground PetFloatingService, so the app
        // can continue receiving AI replies even when in the background.
    }

    /**
     * Request POST_NOTIFICATIONS permission on Android 13+ (API 33+).
     * On lower API levels, notification permission is granted by default.
     */
    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            when {
                ContextCompat.checkSelfPermission(
                    this, Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED -> {
                    Log.d(TAG, "Notification permission already granted")
                }
                shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) -> {
                    // User previously denied; still request again, they can choose
                    Log.d(TAG, "Showing notification permission rationale")
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                else -> {
                    // First time requesting
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }
    }

    /**
     * Request location permissions.
     * If already granted, immediately fetch and send location.
     */
    private fun requestLocationPermission() {
        val fineGranted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarseGranted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (fineGranted || coarseGranted) {
            Log.d(TAG, "Location permission already granted")
            fetchAndSendLocation()
        } else {
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    /**
     * Check if the PACKAGE_USAGE_STATS permission is granted.
     * Only prompt the user once per session.
     */
    private fun checkUsageStatsPermission() {
        if (PetLauncherDetector.hasUsageStatsPermission(this)) {
            Log.i(TAG, "UsageStats permission already granted")
            getSharedPreferences("pet_prefs", MODE_PRIVATE)
                .edit()
                .putBoolean("usage_stats_prompted", false)
                .apply()
            return
        }

        val prefs = getSharedPreferences("pet_prefs", MODE_PRIVATE)
        val alreadyPrompted = prefs.getBoolean("usage_stats_prompted", false)
        if (alreadyPrompted) {
            Log.i(TAG, "UsageStats permission not granted, but user was already prompted — skipping")
            return
        }

        Log.w(TAG, "UsageStats permission not granted, prompting user (first time)")
        prefs.edit().putBoolean("usage_stats_prompted", true).apply()

        Toast.makeText(
            this,
            "请开启\"桌宠虾\"使用情况访问权限，以便仅在桌面时显示桌宠、节省电量",
            Toast.LENGTH_LONG
        ).show()
        try {
            val intent = android.content.Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
            intent.flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK
            startActivity(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to open usage access settings", e)
        }
    }

    /**
     * Check if the SCHEDULE_EXACT_ALARM permission is granted (Android 12+).
     * Exact alarms are required for reliable 1-second polling that can penetrate
     * the Process Freezer. Without this, the system throttles alarms to ~9 min intervals.
     */
    private fun checkExactAlarmPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            Log.d(TAG, "Exact alarm permission not needed (pre-Android 12)")
            return
        }

        val alarmManager = getSystemService(ALARM_SERVICE) as AlarmManager
        if (alarmManager.canScheduleExactAlarms()) {
            Log.i(TAG, "Exact alarm permission already granted")
            getSharedPreferences("pet_prefs", MODE_PRIVATE)
                .edit()
                .putBoolean("exact_alarm_prompted", false)
                .apply()
            return
        }

        val prefs = getSharedPreferences("pet_prefs", MODE_PRIVATE)
        val alreadyPrompted = prefs.getBoolean("exact_alarm_prompted", false)
        if (alreadyPrompted) {
            Log.i(TAG, "Exact alarm permission not granted, but user was already prompted — skipping")
            return
        }

        Log.w(TAG, "Exact alarm permission not granted, prompting user (first time)")
        prefs.edit().putBoolean("exact_alarm_prompted", true).apply()

        Toast.makeText(
            this,
            "请开启\"桌宠虾\"精确闹钟权限，以便桌宠动画能稳定运行",
            Toast.LENGTH_LONG
        ).show()
        try {
            val intent = Intent(
                Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                android.net.Uri.parse("package:$packageName")
            )
            startActivity(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to open exact alarm permission settings", e)
        }
    }

    /**
     * Check if the app is excluded from battery optimization.
     * This is CRITICAL on Honor/Huawei devices where aggressive battery management
     * freezes background processes even with foreground services.
     *
     * Two steps:
     * 1. Request Android's standard "Ignore Battery Optimizations" whitelist
     * 2. On Honor/Huawei devices, also guide user to the OEM-specific
     *    "App Launch Manager" (自启动管理) settings
     */
    private fun checkBatteryOptimization() {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        if (pm.isIgnoringBatteryOptimizations(packageName)) {
            Log.i(TAG, "Battery optimization already disabled for this app")
            // Still check Honor/Huawei specific settings
            checkHonorAutoLaunch()
            return
        }

        val prefs = getSharedPreferences("pet_prefs", MODE_PRIVATE)
        val alreadyPrompted = prefs.getBoolean("battery_opt_prompted", false)
        if (alreadyPrompted) {
            Log.i(TAG, "Battery optimization not disabled, but user was already prompted — skipping")
            return
        }

        Log.w(TAG, "Battery optimization enabled, requesting exemption")
        prefs.edit().putBoolean("battery_opt_prompted", true).apply()

        // Use the direct ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS intent
        // which shows a system dialog (no need to navigate to settings)
        try {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = android.net.Uri.parse("package:$packageName")
            }
            startActivity(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to request battery optimization exemption", e)
            // Fallback: open battery optimization settings page
            try {
                val fallbackIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                startActivity(fallbackIntent)
            } catch (e2: Exception) {
                Log.e(TAG, "Failed to open battery optimization settings", e2)
            }
        }
    }

    /**
     * On Honor/Huawei devices, the standard battery optimization whitelist is NOT enough.
     * These OEMs have their own "App Launch Manager" (应用启动管理) that independently
     * controls whether an app can auto-start, run in background, and stay alive.
     *
     * We need to guide the user to this OEM-specific settings page.
     */
    private fun checkHonorAutoLaunch() {
        val manufacturer = Build.MANUFACTURER.lowercase()
        if (manufacturer != "honor" && manufacturer != "huawei") {
            return
        }

        val prefs = getSharedPreferences("pet_prefs", MODE_PRIVATE)
        val alreadyPrompted = prefs.getBoolean("honor_autolaunch_prompted", false)
        if (alreadyPrompted) {
            return
        }

        Log.w(TAG, "Honor/Huawei device detected, prompting for App Launch Manager")
        prefs.edit().putBoolean("honor_autolaunch_prompted", true).apply()

        Toast.makeText(
            this,
            "荣耀/华为手机请在【应用启动管理】中将【桌宠虾】设为【手动管理】，并开启自启动、关联启动、后台活动三个开关",
            Toast.LENGTH_LONG
        ).show()

        // Try to open Honor/Huawei's App Launch Manager directly
        val intentsToTry = listOf(
            // Honor (newer)
            Intent().setClassName(
                "com.hihonor.systemmanager",
                "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"
            ),
            // Huawei / Honor (older)
            Intent().setClassName(
                "com.huawei.systemmanager",
                "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"
            ),
            // Huawei alternative
            Intent().setClassName(
                "com.huawei.systemmanager",
                "com.huawei.systemmanager.optimize.process.ProtectActivity"
            )
        )

        for (intent in intentsToTry) {
            try {
                intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
                if (intent.resolveActivity(packageManager) != null) {
                    startActivity(intent)
                    Log.i(TAG, "Opened Honor/Huawei App Launch Manager: ${intent.component}")
                    return
                }
            } catch (e: Exception) {
                Log.d(TAG, "Failed to open ${intent.component}: ${e.message}")
            }
        }

        // Fallback: open general app info settings
        Log.w(TAG, "Could not find Honor/Huawei App Launch Manager, opening app info")
        try {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = android.net.Uri.parse("package:$packageName")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            startActivity(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to open app info settings", e)
        }
    }

    /**
     * Prompt the user to disable the keepalive notification channel so that
     * the "桌宠运行中" notification is completely hidden from the notification tray.
     *
     * The foreground service continues to work normally even after the user
     * disables the notification channel — only the visible notification is suppressed.
     *
     * This prompt is shown only once. If the channel is already disabled, skip silently.
     */
    private fun promptHideKeepaliveNotification() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        val channel = nm.getNotificationChannel("pet_keepalive_channel")

        // Channel not yet created (service hasn't started yet) — skip for now,
        // will be prompted next time the app opens after the service has run.
        if (channel == null) {
            Log.d(TAG, "Keepalive notification channel not yet created, skipping prompt")
            return
        }

        // Channel already disabled by user — nothing to do
        if (channel.importance == NotificationManager.IMPORTANCE_NONE) {
            Log.d(TAG, "Keepalive notification channel already disabled by user")
            return
        }

        // Only prompt once
        val prefs = getSharedPreferences("pet_prefs", MODE_PRIVATE)
        val alreadyPrompted = prefs.getBoolean("hide_notification_prompted", false)
        if (alreadyPrompted) {
            Log.d(TAG, "User already prompted to hide keepalive notification — skipping")
            return
        }

        Log.i(TAG, "Prompting user to disable keepalive notification channel")
        prefs.edit().putBoolean("hide_notification_prompted", true).apply()

        Toast.makeText(
            this,
            "建议关闭\"桌宠保活\"通知渠道，隐藏\"桌宠运行中\"提示（不影响桌宠正常运行）",
            Toast.LENGTH_LONG
        ).show()

        try {
            val intent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                putExtra(Settings.EXTRA_CHANNEL_ID, "pet_keepalive_channel")
            }
            startActivity(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to open notification channel settings", e)
            // Fallback: open app notification settings
            try {
                val fallbackIntent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                }
                startActivity(fallbackIntent)
            } catch (e2: Exception) {
                Log.e(TAG, "Failed to open app notification settings", e2)
            }
        }
    }

    /**
     * Fetch the current location and send it to the backend via WebSocket.
     */
    private fun fetchAndSendLocation() {
        lifecycleScope.launch {
            val location = locationService.getCurrentLocation()
            if (location != null) {
                Log.i(TAG, "Location obtained: lat=${location.latitude}, lng=${location.longitude}, city=${location.city}")
                chatViewModel?.updateLocation(location.latitude, location.longitude, location.city)
            } else {
                Log.w(TAG, "Failed to obtain location")
            }
        }
    }

}
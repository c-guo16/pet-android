package com.example.pet_android.widget

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.pet_android.MainActivity
import com.example.pet_android.PetApplication
import com.example.pet_android.R

/**
 * Foreground service that keeps the process alive for the desktop pet widget.
 *
 * Responsibilities:
 * - Hosts [PetLauncherDetector] which polls the foreground app every 1 second.
 * - When on launcher → widget animation runs; when in another app → animation paused.
 * - Prepares widget animation resources on startup.
 * - Provides START_STICKY + AlarmManager restart as a safety net.
 *
 * Keep-alive relies on the user granting battery optimization exemption
 * and auto-start permission in system settings.
 */
class PetFloatingService : Service() {

    companion object {
        private const val TAG = "PetService"
        private const val NOTIFICATION_ID = 1001
        private const val CHANNEL_ID = "pet_keepalive_channel"

        fun start(context: Context) {
            try {
                val intent = Intent(context, PetFloatingService::class.java)
                context.startForegroundService(intent)
                Log.e(TAG, "Service start requested")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start service", e)
            }
        }

        fun stop(context: Context) {
            try {
                val intent = Intent(context, PetFloatingService::class.java)
                context.stopService(intent)
                Log.e(TAG, "Service stop requested")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to stop service", e)
            }
        }
    }

    /**
     * BroadcastReceiver for screen on/off events.
     * Screen OFF → pause widget animation.
     * Screen ON → let PetLauncherDetector decide whether to resume.
     */
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    Log.e(TAG, "Screen OFF — pausing widget animation")
                    if (!PetWidgetProvider.isPausedState()) {
                        PetWidgetProvider.pauseAnimation()
                    }
                }
                Intent.ACTION_SCREEN_ON -> {
                    if (!PetLauncherDetector.hasUsageStatsPermission(applicationContext)) {
                        Log.w(TAG, "Screen ON — UsageStats not granted")
                    } else {
                        Log.e(TAG, "Screen ON — performing immediate check")
                        PetLauncherDetector.immediateCheck()
                    }
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Log.e(TAG, "onCreate")
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification())

        // Register screen on/off receiver
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        registerReceiver(screenReceiver, filter)
        Log.e(TAG, "Screen state receiver registered")

        // Prepare widget animation resources (decode WebP, allocate bitmap)
        // so that when PetLauncherDetector detects the launcher, the widget
        // animation can start immediately.
        val widgetIds = PetWidgetProvider.getWidgetIds(applicationContext)
        if (widgetIds.isNotEmpty()) {
            Log.e(TAG, "Widget(s) found: ${widgetIds.toList()}, preparing animation")
            PetWidgetProvider.prepareAnimation(applicationContext)
        } else {
            Log.e(TAG, "No widgets found, skipping animation preparation")
        }

        // Start launcher detection for widget animation control
        if (PetLauncherDetector.hasUsageStatsPermission(applicationContext)) {
            PetLauncherDetector.start(applicationContext)
            Log.e(TAG, "PetLauncherDetector started")
        } else {
            Log.w(TAG, "UsageStats permission not granted — widget animation stays paused")
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.e(TAG, "onStartCommand (intent=${intent?.action}, flags=$flags)")

        // Self-healing: check if detector is not running OR its poll loop is dead
        if (!PetLauncherDetector.isRunning() || !PetLauncherDetector.isAlive()) {
            val reason = if (!PetLauncherDetector.isRunning()) "not running" else "heartbeat stale"
            Log.e(TAG, "Detector $reason in onStartCommand, re-initializing...")
            if (PetLauncherDetector.hasUsageStatsPermission(applicationContext)) {
                PetLauncherDetector.forceRestart(applicationContext)
                Log.e(TAG, "PetLauncherDetector force-restarted from onStartCommand")
            }
        } else {
            // Perform an immediate check to ensure widget animation state is correct
            PetLauncherDetector.immediateCheck()
        }

        return START_STICKY
    }

    override fun onDestroy() {
        Log.e(TAG, "onDestroy — disconnecting WebSockets and scheduling restart")

        // Disconnect all WebSocket connections since the service is being destroyed
        try {
            PetApplication.chatRepository?.disconnectAll()
            PetApplication.groupChatRepository?.disconnectAll()
            Log.e(TAG, "WebSocket connections disconnected")
        } catch (e: Exception) {
            Log.e(TAG, "Error disconnecting WebSockets", e)
        }

        PetLauncherDetector.stop()
        Log.e(TAG, "PetLauncherDetector stopped")

        try {
            unregisterReceiver(screenReceiver)
            Log.e(TAG, "Screen state receiver unregistered")
        } catch (e: Exception) {
            Log.e(TAG, "Error unregistering receiver", e)
        }

        // Schedule restart via AlarmManager as a safety net
        scheduleRestart()

        super.onDestroy()
    }

    /**
     * Called when the user swipes the app away from the recent tasks list.
     * Schedule a restart so the widget animation service comes back.
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        Log.e(TAG, "onTaskRemoved — scheduling restart")
        scheduleRestart()
        super.onTaskRemoved(rootIntent)
    }

    // ==================== Restart Scheduling ====================

    /**
     * Schedule a restart of this service using AlarmManager.
     * This is a safety net: if the system kills the service, it will be restarted
     * after a short delay.
     */
    private fun scheduleRestart() {
        try {
            val restartIntent = Intent(this, PetFloatingService::class.java).apply {
                action = "RESTART_SERVICE"
            }
            val pendingIntent = PendingIntent.getForegroundService(
                this, 9999, restartIntent,
                PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE
            )
            val alarmManager = getSystemService(ALARM_SERVICE) as AlarmManager
            val triggerAt = SystemClock.elapsedRealtime() + 3000 // Restart after 3 seconds
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S
                && !alarmManager.canScheduleExactAlarms()
            ) {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    triggerAt,
                    pendingIntent
                )
            } else {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    triggerAt,
                    pendingIntent
                )
            }
            Log.e(TAG, "Restart scheduled via AlarmManager in 3s")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to schedule restart", e)
        }
    }

    // ==================== Notification ====================

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "桌宠保活",
            NotificationManager.IMPORTANCE_MIN
        ).apply {
            description = "Keeps the desktop pet widget alive"
            setShowBadge(false)
        }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(): android.app.Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this, 0, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("桌宠运行中")
            .setContentText("桌宠小组件动画运行中")
            .setSmallIcon(R.mipmap.ic_launcher_foreground)
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .build()
    }
}

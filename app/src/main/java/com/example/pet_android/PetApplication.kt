package com.example.pet_android

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.util.Log
import cn.jpush.android.api.JPushInterface
import com.example.pet_android.data.local.ChatDatabase
import com.example.pet_android.data.repository.ChatHistoryRepository
import com.example.pet_android.data.repository.ChatRepository
import com.example.pet_android.data.repository.SettingsRepository
import com.example.pet_android.notification.ChatNotificationHelper
import com.example.pet_android.widget.PetFloatingService

/**
 * Application class that initializes JPush SDK for push notifications,
 * starts the pet widget animation service, and holds application-level singletons.
 */
class PetApplication : Application() {

    companion object {
        private const val TAG = "PetApplication"
        /** Cached JPush Registration ID, accessible from anywhere. */
        var jpushRegistrationId: String? = null

        /**
         * Whether the app is currently in the foreground (at least one Activity is started).
         * Used by ChatRepository to decide whether to send local notifications
         * for incoming AI replies.
         */
        @Volatile
        var isAppInForeground: Boolean = false
            private set

        /** Application context, available globally for notification sending. */
        var appContext: android.content.Context? = null
            private set

        /**
         * Application-level ChatRepository singleton for solo chat.
         * Shared between ChatViewModel and PetFloatingService so that
         * WebSocket connections survive Activity lifecycle changes.
         */
        var chatRepository: ChatRepository? = null
            private set

        /**
         * Application-level ChatRepository singleton for group chat.
         * Separate instance because group chat uses different userId patterns.
         */
        var groupChatRepository: ChatRepository? = null
            private set

        /** Application-level SettingsRepository singleton. */
        var settingsRepository: SettingsRepository? = null
            private set

        /** Application-level ChatHistoryRepository singleton. */
        var historyRepository: ChatHistoryRepository? = null
            private set
    }

    override fun onCreate() {
        super.onCreate()

        // Initialize JPush SDK
        val isDebug = (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        JPushInterface.setDebugMode(isDebug)
        JPushInterface.init(this)

        val registrationId = JPushInterface.getRegistrationID(this)
        jpushRegistrationId = registrationId.takeIf { it.isNotBlank() }
        Log.e(TAG, "=== PetApplication onCreate ===")
        Log.e(TAG, "JPush initialized. RegistrationID: $registrationId")
        Log.e(TAG, "isDebug: $isDebug")

        // Initialize application-level singletons
        val settings = SettingsRepository(this)
        settingsRepository = settings

        val chatDb = ChatDatabase.getInstance(this)
        val history = ChatHistoryRepository(chatDb.conversationDao(), chatDb.messageDao())
        historyRepository = history

        chatRepository = ChatRepository(settings, history)
        groupChatRepository = ChatRepository(settings)
        Log.e(TAG, "Application-level ChatRepository singletons initialized")

        // Store application context for global access (e.g. notifications)
        appContext = applicationContext

        // Restore persisted reminder alarms (re-register AlarmManager alarms after process restart)
        com.example.pet_android.alarm.ReminderAlarmManager.restoreFromPrefs()

        // Initialize chat notification channel
        ChatNotificationHelper.createChannelIfNeeded(this)

        // Register activity lifecycle callbacks to track foreground/background state
        registerActivityLifecycleCallbacks(AppLifecycleTracker())

        // Start pet widget animation service
        try {
            PetFloatingService.start(this)
            Log.e(TAG, "PetFloatingService started")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start PetFloatingService", e)
        }
    }

    /**
     * Tracks the number of started Activities to determine if the app is in the foreground.
     * When startedCount > 0, the app is visible to the user.
     * When startedCount == 0, the app is in the background.
     */
    private class AppLifecycleTracker : ActivityLifecycleCallbacks {
        private var startedCount = 0

        override fun onActivityStarted(activity: Activity) {
            startedCount++
            if (startedCount == 1) {
                isAppInForeground = true
                Log.d(TAG, "App entered foreground")
            }
        }

        override fun onActivityStopped(activity: Activity) {
            startedCount--
            if (startedCount <= 0) {
                startedCount = 0
                isAppInForeground = false
                Log.d(TAG, "App entered background")
            }
        }

        // Unused callbacks
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
        override fun onActivityResumed(activity: Activity) {}
        override fun onActivityPaused(activity: Activity) {}
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
        override fun onActivityDestroyed(activity: Activity) {}
    }
}

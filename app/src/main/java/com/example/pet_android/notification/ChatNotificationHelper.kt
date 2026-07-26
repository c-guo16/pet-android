package com.example.pet_android.notification

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import cn.jpush.android.api.JPushInterface
import com.example.pet_android.MainActivity
import com.example.pet_android.R
import com.example.pet_android.data.model.Agent
import com.example.pet_android.widget.PetWidgetProvider

/**
 * Helper class for sending local notifications when the app receives
 * AI chat replies while in the background.
 *
 * These notifications trigger the system to display a badge (red dot)
 * on the app's launcher icon — similar to how WeChat shows unread indicators.
 *
 * The notification is automatically cleared when the user opens the app
 * (see [MainActivity.clearBadgeAndNotifications]).
 *
 * Supports:
 * - Per-agent unread count: same agent's multiple messages show "N条新消息" in title
 * - Multi-agent: different agents get separate notifications (unique notification IDs)
 * - Badge count: reflects total unread count across all agents
 */
object ChatNotificationHelper {

    private const val TAG = "ChatNotification"
    private const val CHANNEL_ID = "chat_reply_channel"
    private const val CHANNEL_NAME = "聊天消息"
    private const val CHANNEL_DESC = "AI agent chat reply notifications"

    /** Base notification ID. Each agent gets a unique ID to avoid overwriting. */
    private const val NOTIFICATION_ID_BASE = 2000

    private var channelCreated = false

    /** Per-agent unread message count. */
    private val unreadCounts = mutableMapOf<String, Int>()

    /** Per-agent latest message text (for display in notification body). */
    private val latestMessages = mutableMapOf<String, String>()

    /** Total unread count across all agents, used for badge number. */
    private val totalUnread: Int
        get() = unreadCounts.values.sum()

    /**
     * Whether there are any unread messages across all agents.
     * Used by the desktop widget to show/hide the music note indicator.
     */
    fun hasUnread(): Boolean = unreadCounts.values.any { it > 0 }

    /**
     * Initialize the notification channel. Safe to call multiple times.
     * Must be called before sending any notifications.
     */
    fun createChannelIfNeeded(context: Context) {
        if (channelCreated) return

        val channel = NotificationChannel(
            CHANNEL_ID,
            CHANNEL_NAME,
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = CHANNEL_DESC
            enableLights(true)
            enableVibration(true)
            setShowBadge(true) // Enable badge (red dot) on launcher icon
        }

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(channel)
        channelCreated = true
        Log.d(TAG, "Notification channel created: $CHANNEL_ID")
    }

    /**
     * Send a local notification for an AI chat reply received in the background.
     *
     * When the same agent sends multiple messages:
     * - Title shows "🎀 丸山彩 (3条新消息)"
     * - Body shows the latest message content
     * - Badge count reflects total unread across all agents
     *
     * @param context Application context.
     * @param agentId The agent that sent the reply.
     * @param messageText The reply text content (will be truncated for display).
     */
    fun notifyReply(context: Context, agentId: String, messageText: String) {
        createChannelIfNeeded(context)

        // Increment unread count for this agent and store latest message
        val agentUnread = (unreadCounts[agentId] ?: 0) + 1
        unreadCounts[agentId] = agentUnread
        latestMessages[agentId] = messageText

        val agent = Agent.findById(agentId)
        val agentName = agent?.displayName ?: agentId
        val agentEmoji = agent?.emoji ?: "💬"

        // Build the notification title — append count if more than 1 unread
        val title = if (agentUnread > 1) {
            "$agentEmoji $agentName (${agentUnread}条新消息)"
        } else {
            "$agentEmoji $agentName"
        }

        // Build the notification body — show latest message, truncated
        val body = if (messageText.length > 200) {
            messageText.substring(0, 200) + "..."
        } else {
            messageText
        }

        // Intent to open the app when the notification is tapped
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context, agentId.hashCode(), openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(body)
            .setSmallIcon(R.mipmap.ic_launcher_foreground)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true) // Dismiss when tapped
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setNumber(totalUnread) // Badge count reflects total unread across all agents
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(body)
            )
            .build()

        // Use a unique notification ID per agent so multiple agents don't overwrite each other
        val notificationId = NOTIFICATION_ID_BASE + (agentId.hashCode() and 0x7FFFFFFF) % 1000
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(notificationId, notification)

        // Update launcher icon badge number via JPush API
        // (Android's setNumber() only works on stock Pixel launcher;
        //  JPush covers Huawei, Xiaomi, OPPO, Honor, vivo, etc.)
        updateBadge(context)

        Log.d(TAG, "Notification sent for agent $agentId (id=$notificationId, agentUnread=$agentUnread, totalUnread=$totalUnread): ${body.take(50)}")

        // Refresh desktop widget to show unread music note indicator
        PetWidgetProvider.refreshUnreadNote(context)
    }

    /**
     * Send a local notification for an AI image reply received in the background.
     */
    fun notifyImageReply(context: Context, agentId: String, caption: String?) {
        val displayText = if (caption.isNullOrBlank()) "[图片]" else "[图片] $caption"
        notifyReply(context, agentId, displayText)
    }

    /**
     * Clear notifications and unread count for a specific agent.
     * Called when the user opens/switches to that agent's chat.
     * Also updates the badge number to reflect remaining unread.
     *
     * @param context Application context.
     * @param agentId The agent whose notifications should be cleared.
     */
    fun clearForAgent(context: Context, agentId: String) {
        val hadUnread = (unreadCounts[agentId] ?: 0) > 0
        unreadCounts.remove(agentId)
        latestMessages.remove(agentId)

        if (hadUnread) {
            // Cancel this agent's notification
            val notificationId = NOTIFICATION_ID_BASE + (agentId.hashCode() and 0x7FFFFFFF) % 1000
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(notificationId)

            // Update badge to reflect remaining unread count
            updateBadge(context)

            Log.d(TAG, "Cleared notification for agent $agentId, remaining totalUnread=$totalUnread")

            // Refresh desktop widget to hide music note indicator if no more unread
            PetWidgetProvider.refreshUnreadNote(context)
        }
    }

    /**
     * Clear all chat reply notifications and reset unread counters.
     * Called when the app is fully closed or as a fallback.
     */
    fun clearAll(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancelAll()
        unreadCounts.clear()
        latestMessages.clear()
        updateBadge(context)

        // Refresh desktop widget to hide music note indicator
        PetWidgetProvider.refreshUnreadNote(context)

        Log.d(TAG, "All notifications cleared, unread counters reset")
    }

    /**
     * Update the launcher badge number to reflect current total unread count.
     * Uses JPush badge API for broad device compatibility (Huawei, Xiaomi, OPPO, etc.).
     */
    private fun updateBadge(context: Context) {
        try {
            JPushInterface.setBadgeNumber(context, totalUnread)
            Log.d(TAG, "Badge updated to $totalUnread")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to update badge number", e)
        }
    }
}

package com.example.pet_android.push

import android.content.Context
import android.content.Intent
import android.util.Log
import cn.jpush.android.api.CmdMessage
import cn.jpush.android.api.CustomMessage
import cn.jpush.android.api.JPushInterface
import cn.jpush.android.api.JPushMessage
import cn.jpush.android.api.NotificationMessage
import cn.jpush.android.service.JPushMessageReceiver
import com.example.pet_android.PetApplication
import com.example.pet_android.alarm.ReminderAlarmManager
import com.example.pet_android.data.model.ChatMessage
import com.example.pet_android.data.model.ChatMode
import com.example.pet_android.data.model.MessageType
import com.example.pet_android.notification.ChatNotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Receiver for JPush push notification events.
 *
 * Handles:
 * - Notification received (display in system tray)
 * - Notification clicked (open app)
 * - Custom messages (silent data push)
 * - Registration ID callback
 * - Outbound reply persistence (write to Room DB so messages appear in chat)
 */
class PushMessageReceiver : JPushMessageReceiver() {

    companion object {
        private const val TAG = "PushMessageReceiver"

        /** Coroutine scope for fire-and-forget DB writes from the receiver. */
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    /**
     * Called when a notification is received and displayed in the system tray.
     *
     * For outbound_reply notifications (e.g. cron/scheduled messages from the server),
     * the extras contain the full message body. We persist it to the local Room
     * database so it appears in the chat history when the user opens the app.
     */
    override fun onNotifyMessageArrived(context: Context, message: NotificationMessage) {
        Log.i(TAG, "[JPush] onNotifyMessageArrived: title=${message.notificationTitle}, content=${message.notificationContent?.take(80)}, extras=${message.notificationExtras?.take(200)}")

        // Try to persist outbound reply messages to local chat history
        try {
            val extrasStr = message.notificationExtras
            if (extrasStr.isNullOrBlank()) {
                Log.w(TAG, "[JPush] notification extras is blank, cannot trigger reminder alarm")
                return
            }
            val extras = JSONObject(extrasStr)
            val type = extras.optString("type", "")
            Log.i(TAG, "[JPush] notification parsed: type=$type, agentId=${extras.optString("agentId")}, cronAlarmId=${extras.optString("cronAlarmId")}")
            run {
                if (type == "outbound_reply") {
                    val fullText = extras.optString("fullText", "")
                    val agentId = extras.optString("agentId", "")
                    val msgType = extras.optString("messageType", "TEXT")

                    if (fullText.isNotBlank() && agentId.isNotBlank()) {
                        val cronAlarmId = extras.optString("cronAlarmId", "")
                        persistOutboundMessage(context, agentId, fullText, msgType, cronAlarmId)
                        Log.i(TAG, "[JPush] outbound reply queued: agentId=$agentId, textLen=${fullText.length}, cronAlarmId=${cronAlarmId.ifBlank { "<none>" }}")
                    } else {
                        Log.w(TAG, "[JPush] outbound_reply missing fullText or agentId (fullTextBlank=${fullText.isBlank()}, agentIdBlank=${agentId.isBlank()})")
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse/persist outbound reply from notification extras", e)
        }
    }

    /**
     * Persist an outbound reply message (from cron/announce) to the local Room database.
     * Also injects the message into the in-memory list (if ChatRepository is alive)
     * and triggers a local notification via ChatNotificationHelper.
     */
    private fun persistOutboundMessage(context: Context, agentId: String, text: String, messageType: String, cronAlarmId: String = "") {
        val historyRepo = PetApplication.historyRepository
        if (historyRepo == null) {
            Log.w(TAG, "historyRepository is null, cannot persist outbound message")
            return
        }

        val msgTypeEnum = try {
            MessageType.valueOf(messageType)
        } catch (_: Exception) {
            MessageType.TEXT
        }

        val chatMessage = ChatMessage(
            agentId = agentId,
            text = text,
            isUser = false,
            messageType = msgTypeEnum,
            isComplete = true,
            mode = ChatMode.SOLO
        )

        // Check if this message matches a pending local reminder alarm.
        // Priority 1: Precise match by cronAlarmId (from pet-channel's CRON_REMINDER tag parsing)
        // Priority 2: Fuzzy match by agentId + time window + text (fallback)
        val matchedAlarm = if (cronAlarmId.isNotBlank()) {
            val precise = ReminderAlarmManager.onReminderMessageReceivedById(cronAlarmId)
            if (precise) {
                Log.i(TAG, "Outbound message matched alarm precisely: cronAlarmId=$cronAlarmId")
            } else {
                Log.w(TAG, "Outbound message has cronAlarmId=$cronAlarmId but NO matching pending alarm; reminder sound will NOT be played via precise path")
            }
            precise
        } else {
            Log.w(TAG, "Outbound message has NO cronAlarmId, falling back to fuzzy match (agentId=$agentId)")
            val fuzzy = ReminderAlarmManager.onReminderMessageReceived(agentId, text)
            if (fuzzy) {
                Log.i(TAG, "Outbound message matched alarm via fuzzy fallback: agentId=$agentId")
            } else {
                Log.w(TAG, "Outbound message fuzzy fallback also missed; reminder sound will NOT play. agentId=$agentId")
            }
            fuzzy
        }

        // Inject into in-memory message list if ChatRepository is alive
        // (covers the case where app process is alive but WebSocket is disconnected)
        try {
            PetApplication.chatRepository?.injectOutboundMessage(agentId, chatMessage)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to inject outbound message into memory", e)
        }

        // Trigger local notification (badge, unread count, system notification)
        try {
            ChatNotificationHelper.notifyReply(context, agentId, text)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to send local notification for outbound message", e)
        }

        // Persist to Room database (fire-and-forget)
        scope.launch {
            try {
                val latestConv = historyRepo.loadLatestConversationMessages(agentId)
                val convId = latestConv?.first ?: java.util.UUID.randomUUID().toString()

                historyRepo.saveMessage(agentId, convId, chatMessage, "SOLO")
                Log.d(TAG, "Outbound message persisted: agentId=$agentId, convId=$convId, textLen=${text.length}")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to persist outbound message to Room DB", e)
            }
        }
    }

    /**
     * Called when the user taps a notification in the system tray.
     */
    override fun onNotifyMessageOpened(context: Context, message: NotificationMessage) {
        Log.d(TAG, "Notification opened: title=${message.notificationTitle}")
        // Launch the main activity when notification is tapped
        try {
            val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)
            intent?.let {
            it.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                // Pass notification extras so the app can navigate accordingly
                message.notificationExtras?.let { extras ->
                    it.putExtra("jpush_extras", extras)
                }
                context.startActivity(it)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to open activity from notification", e)
        }
    }

    /**
     * Called when a notification is dismissed by the user.
     */
    override fun onNotifyMessageDismiss(context: Context, message: NotificationMessage) {
        Log.d(TAG, "Notification dismissed: title=${message.notificationTitle}")
    }

    /**
     * Called when the device successfully registers with JPush and receives a Registration ID.
     * This ID can be used for targeted push from the server side.
     */
    override fun onRegister(context: Context, registrationId: String) {
        Log.i(TAG, "JPush Registration ID: $registrationId")
        // Update the cached Registration ID so subsequent auth messages include it
        if (registrationId.isNotBlank()) {
            PetApplication.jpushRegistrationId = registrationId
            Log.i(TAG, "Updated PetApplication.jpushRegistrationId = $registrationId")
        }
    }

    /**
     * Called when a custom message (silent push) is received.
     * These messages are NOT displayed in the notification tray automatically.
     *
     * For outbound_reply messages (e.g. cron/scheduled messages), the extras
     * contain the full message body. We persist it to Room DB, inject into
     * memory, and trigger a local notification — same as onNotifyMessageArrived
     * but without the system-generated notification (avoiding duplicates).
     */
    override fun onMessage(context: Context, customMessage: CustomMessage) {
        Log.i(TAG, "[JPush] onMessage: title=${customMessage.title}, content=${customMessage.message?.take(80)}, extra=${customMessage.extra?.take(200)}")

        // Handle outbound_reply custom messages (cron/announce delivery)
        try {
            val extrasStr = customMessage.extra
            if (extrasStr.isNullOrBlank()) {
                Log.w(TAG, "[JPush] custom message extra is blank")
                return
            }
            val extras = JSONObject(extrasStr)
            val type = extras.optString("type", "")
            Log.i(TAG, "[JPush] custom message parsed: type=$type, agentId=${extras.optString("agentId")}, cronAlarmId=${extras.optString("cronAlarmId")}")
            run {
                if (type == "outbound_reply") {
                    val fullText = extras.optString("fullText", "")
                    val agentId = extras.optString("agentId", "")
                    val msgType = extras.optString("messageType", "TEXT")

                    if (fullText.isNotBlank() && agentId.isNotBlank()) {
                        val cronAlarmId = extras.optString("cronAlarmId", "")
                        persistOutboundMessage(context, agentId, fullText, msgType, cronAlarmId)
                        Log.i(TAG, "[JPush] outbound reply (custom msg) queued: agentId=$agentId, textLen=${fullText.length}, cronAlarmId=${cronAlarmId.ifBlank { "<none>" }}")
                    } else {
                        Log.w(TAG, "[JPush] custom msg outbound_reply missing fullText or agentId")
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse/persist outbound reply from custom message extras", e)
        }
    }

    /**
     * Called when a command result is received from JPush server.
     */
    override fun onCommandResult(context: Context, cmdMessage: CmdMessage) {
        Log.d(TAG, "Command result: cmd=${cmdMessage.cmd}, errorCode=${cmdMessage.errorCode}")
    }

    /**
     * Callback for tag/alias operations.
     */
    override fun onTagOperatorResult(context: Context, jPushMessage: JPushMessage) {
        Log.d(TAG, "Tag operation result: errorCode=${jPushMessage.errorCode}, tags=${jPushMessage.tags}")
    }

    override fun onAliasOperatorResult(context: Context, jPushMessage: JPushMessage) {
        Log.d(TAG, "Alias operation result: errorCode=${jPushMessage.errorCode}, alias=${jPushMessage.alias}")
    }

    /**
     * Called when the notification permission check result is available (Android 13+).
     */
    override fun onNotificationSettingsCheck(context: Context, isOn: Boolean, source: Int) {
        Log.d(TAG, "Notification settings check: isOn=$isOn, source=$source")
        if (!isOn) {
            Log.w(TAG, "Notification permission is OFF. Push notifications will not be displayed.")
        }
    }
}

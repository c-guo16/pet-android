package com.example.pet_android.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * BroadcastReceiver that fires when a fallback reminder alarm triggers.
 *
 * This is the "safety net" — if JPush didn't deliver the cron reminder
 * within the grace period, AlarmManager fires this receiver to ensure
 * the user still gets notified with a sound and local notification.
 */
class ReminderAlarmReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "ReminderAlarmReceiver"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ReminderAlarmManager.ACTION_REMINDER_ALARM) {
            Log.w(TAG, "Unexpected action: ${intent.action}")
            return
        }

        val alarmId = intent.getStringExtra(ReminderAlarmManager.EXTRA_ALARM_ID) ?: run {
            Log.w(TAG, "Missing alarm_id in intent")
            return
        }
        val agentId = intent.getStringExtra(ReminderAlarmManager.EXTRA_AGENT_ID) ?: ""
        val reminderText = intent.getStringExtra(ReminderAlarmManager.EXTRA_REMINDER_TEXT) ?: "你有一条提醒"

        Log.i(TAG, "Fallback alarm received: id=$alarmId, agentId=$agentId, text=${reminderText.take(50)}")

        // Delegate to ReminderAlarmManager to handle the alarm
        ReminderAlarmManager.onAlarmFired(alarmId, agentId, reminderText)
    }
}

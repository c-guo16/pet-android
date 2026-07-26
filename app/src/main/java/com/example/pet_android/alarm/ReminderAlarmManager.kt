package com.example.pet_android.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.example.pet_android.PetApplication
import com.example.pet_android.data.model.WsIncomingMessage.AlarmSchedule
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters
import java.util.concurrent.ConcurrentHashMap

/**
 * Manages local reminder alarms as a fallback mechanism for cron-based push notifications.
 *
 * When the agent creates a cron task, pet-channel sends a `local_alarm` WebSocket message
 * containing the trigger time, reminder text, and a structured schedule rule.
 * This manager:
 *  - Schedules a local AlarmManager alarm as a safety net (fires 40s after target if JPush fails).
 *  - Persists all pending reminders to SharedPreferences so they survive process restarts.
 *  - After each alarm fires (or is matched by JPush), automatically schedules the next
 *    occurrence based on the schedule rule — enabling infinite offline operation.
 */
object ReminderAlarmManager {

    private const val TAG = "ReminderAlarmManager"

    /** Grace period after the target time before the fallback alarm fires (milliseconds). */
    private const val GRACE_PERIOD_MS = 40_000L

    private const val PREFS_NAME = "reminder_alarms"
    private const val PREFS_KEY_REMINDERS = "pending_reminders"

    /** Action string for the fallback alarm broadcast. */
    const val ACTION_REMINDER_ALARM = "com.example.pet_android.ACTION_REMINDER_ALARM"

    /** Intent extra keys. */
    const val EXTRA_ALARM_ID = "alarm_id"
    const val EXTRA_AGENT_ID = "agent_id"
    const val EXTRA_REMINDER_TEXT = "reminder_text"

    private val gson = Gson()

    /**
     * Data class holding information about a pending reminder alarm.
     * Persisted to SharedPreferences as JSON.
     */
    data class ReminderInfo(
        val alarmId: String,
        val triggerAtMillis: Long,
        val agentId: String,
        val reminderText: String,
        /** Keyword extracted from reminderText for fuzzy matching with JPush messages. */
        val matchKeyword: String,
        /** Structured schedule for self-renewal. Null means one-time alarm. */
        val scheduleJson: String? = null   // serialized AlarmSchedule as JSON tag+payload
    )

    /** In-memory map of alarmId -> ReminderInfo for all pending (not yet fired) reminders. */
    private val pendingReminders = ConcurrentHashMap<String, ReminderInfo>()

    // ─── Persistence ────────────────────────────────────────────────────────────

    private fun saveToPrefs() {
        val context = PetApplication.appContext ?: return
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val json = gson.toJson(pendingReminders.values.toList())
        prefs.edit().putString(PREFS_KEY_REMINDERS, json).apply()
    }

    /**
     * Load persisted reminders from SharedPreferences and re-register AlarmManager alarms.
     * Should be called once on app startup (e.g. from Application.onCreate or MainActivity).
     */
    fun restoreFromPrefs() {
        val context = PetApplication.appContext ?: return
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val json = prefs.getString(PREFS_KEY_REMINDERS, null) ?: return
        try {
            val type = object : TypeToken<List<ReminderInfo>>() {}.type
            val list: List<ReminderInfo> = gson.fromJson(json, type) ?: return
            val now = System.currentTimeMillis()
            for (info in list) {
                if (info.triggerAtMillis + GRACE_PERIOD_MS > now) {
                    // Still in the future — restore the AlarmManager alarm
                    pendingReminders[info.alarmId] = info
                    setAlarmManagerAlarm(info)
                    Log.i(TAG, "Restored alarm: id=${info.alarmId}, triggerAt=${info.triggerAtMillis}")
                } else {
                    // Already past — compute next occurrence and reschedule
                    Log.i(TAG, "Alarm ${info.alarmId} already past, computing next trigger")
                    scheduleNext(info, now)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to restore reminders from prefs", e)
        }
    }

    // ─── Schedule ────────────────────────────────────────────────────────────────

    /**
     * Schedule a local reminder alarm.
     * Called when the WebSocket receives a `local_alarm` message from pet-channel.
     */
    fun scheduleReminder(
        alarmId: String,
        triggerAtMillis: Long,
        agentId: String,
        reminderText: String,
        schedule: AlarmSchedule? = null
    ) {
        val keyword = extractMatchKeyword(reminderText)
        val scheduleJson = schedule?.let { serializeSchedule(it) }

        val info = ReminderInfo(
            alarmId = alarmId,
            triggerAtMillis = triggerAtMillis,
            agentId = agentId,
            reminderText = reminderText,
            matchKeyword = keyword,
            scheduleJson = scheduleJson
        )
        pendingReminders[alarmId] = info
        saveToPrefs()
        setAlarmManagerAlarm(info)
        Log.i(TAG, "Scheduled alarm: id=$alarmId, targetTime=$triggerAtMillis, agentId=$agentId, schedule=${schedule?.javaClass?.simpleName}, text=${reminderText.take(50)}")
    }

    private fun setAlarmManagerAlarm(info: ReminderInfo) {
        val context = PetApplication.appContext ?: run {
            Log.w(TAG, "Cannot schedule alarm: appContext is null")
            return
        }
        val fallbackTime = info.triggerAtMillis + GRACE_PERIOD_MS
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

        val intent = Intent(context, ReminderAlarmReceiver::class.java).apply {
            action = ACTION_REMINDER_ALARM
            putExtra(EXTRA_ALARM_ID, info.alarmId)
            putExtra(EXTRA_AGENT_ID, info.agentId)
            putExtra(EXTRA_REMINDER_TEXT, info.reminderText)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            info.alarmId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (alarmManager.canScheduleExactAlarms()) {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, fallbackTime, pendingIntent)
                } else {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, fallbackTime, pendingIntent)
                    Log.w(TAG, "Exact alarm permission not granted, using inexact alarm for ${info.alarmId}")
                }
            } else {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, fallbackTime, pendingIntent)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to schedule alarm: ${info.alarmId}", e)
            pendingReminders.remove(info.alarmId)
            saveToPrefs()
        }
    }

    // ─── Self-renewal ────────────────────────────────────────────────────────────

    /**
     * After an alarm fires or is matched by JPush, schedule the next occurrence
     * based on the stored schedule rule.
     */
    private fun scheduleNext(info: ReminderInfo, afterMs: Long = System.currentTimeMillis()) {
        val schedule = info.scheduleJson?.let { deserializeSchedule(it) } ?: return
        val nextMs = computeNextTrigger(schedule, afterMs) ?: run {
            Log.i(TAG, "No next trigger for alarm ${info.alarmId} (schedule exhausted)")
            return
        }
        // Generate a new alarmId for the next occurrence (same base name)
        val baseId = info.alarmId.substringBefore("-next-").substringBefore("-cron-")
        val newAlarmId = baseId + "-next-" + nextMs
        val newInfo = info.copy(alarmId = newAlarmId, triggerAtMillis = nextMs)
        pendingReminders[newAlarmId] = newInfo
        saveToPrefs()
        setAlarmManagerAlarm(newInfo)
        Log.i(TAG, "Scheduled next occurrence: id=$newAlarmId, triggerAt=$nextMs")
    }

    /**
     * Compute the next trigger epoch ms for a given schedule, strictly after [afterMs].
     * Returns null if the schedule is one-time or the trigger list is exhausted.
     */
    private fun computeNextTrigger(schedule: AlarmSchedule, afterMs: Long): Long? {
        return when (schedule) {
            is AlarmSchedule.Once -> null

            is AlarmSchedule.Interval -> afterMs + schedule.everyMs

            is AlarmSchedule.Hourly -> {
                val tz = ZoneId.of(schedule.tz)
                var candidate = ZonedDateTime.now(tz)
                    .withMinute(schedule.minute).withSecond(0).withNano(0)
                // Advance to the next :MM that is strictly after afterMs
                val afterZdt = ZonedDateTime.ofInstant(
                    java.time.Instant.ofEpochMilli(afterMs), tz)
                if (!candidate.isAfter(afterZdt)) candidate = candidate.plusHours(1)
                while (!candidate.isAfter(afterZdt)) candidate = candidate.plusHours(1)
                candidate.toInstant().toEpochMilli()
            }

            is AlarmSchedule.Daily -> {
                val tz = ZoneId.of(schedule.tz)
                val afterZdt = ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(afterMs), tz)
                var candidate = afterZdt.withHour(schedule.hour).withMinute(schedule.minute)
                    .withSecond(0).withNano(0)
                if (!candidate.isAfter(afterZdt)) candidate = candidate.plusDays(1)
                candidate.toInstant().toEpochMilli()
            }

            is AlarmSchedule.Weekly -> {
                val tz = ZoneId.of(schedule.tz)
                val afterZdt = ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(afterMs), tz)
                // Find the nearest future day-of-week match
                var best: ZonedDateTime? = null
                for (dow in schedule.daysOfWeek) {
                    // Convert 0=Sun..6=Sat to Java DayOfWeek (1=Mon..7=Sun)
                    val javaDow = if (dow == 0) DayOfWeek.SUNDAY else DayOfWeek.of(dow)
                    var candidate = afterZdt.with(TemporalAdjusters.nextOrSame(javaDow))
                        .withHour(schedule.hour).withMinute(schedule.minute).withSecond(0).withNano(0)
                    if (!candidate.isAfter(afterZdt)) {
                        candidate = afterZdt.with(TemporalAdjusters.next(javaDow))
                            .withHour(schedule.hour).withMinute(schedule.minute).withSecond(0).withNano(0)
                    }
                    if (best == null || candidate.isBefore(best)) best = candidate
                }
                best?.toInstant()?.toEpochMilli()
            }

            is AlarmSchedule.Monthly -> {
                val tz = ZoneId.of(schedule.tz)
                val afterZdt = ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(afterMs), tz)
                var candidate = try {
                    afterZdt.withDayOfMonth(schedule.dayOfMonth)
                        .withHour(schedule.hour).withMinute(schedule.minute).withSecond(0).withNano(0)
                } catch (e: Exception) {
                    // Day doesn't exist in this month (e.g. Feb 30) — skip to next month
                    afterZdt.plusMonths(1).withDayOfMonth(1)
                        .withHour(schedule.hour).withMinute(schedule.minute).withSecond(0).withNano(0)
                }
                if (!candidate.isAfter(afterZdt)) {
                    candidate = candidate.plusMonths(1)
                    // Re-clamp day for the new month
                    val maxDay = candidate.toLocalDate().lengthOfMonth()
                    if (schedule.dayOfMonth > maxDay) {
                        candidate = candidate.withDayOfMonth(maxDay)
                    } else {
                        candidate = candidate.withDayOfMonth(schedule.dayOfMonth)
                    }
                }
                candidate.toInstant().toEpochMilli()
            }

            is AlarmSchedule.TriggerList -> {
                val afterIso = java.time.Instant.ofEpochMilli(afterMs).toString()
                val next = schedule.nextTriggers.firstOrNull { it > afterIso }
                next?.let { java.time.OffsetDateTime.parse(it).toInstant().toEpochMilli() }
            }
        }
    }

    // ─── JPush / WS matching ─────────────────────────────────────────────────────

    /**
     * Called when a JPush/WS outbound_reply message is received with a precise alarmId.
     * Fires the reminder immediately and schedules the next occurrence.
     */
    fun onReminderMessageReceivedById(alarmId: String): Boolean {
        if (alarmId.isBlank()) {
            Log.w(TAG, "onReminderMessageReceivedById called with blank alarmId (pending size=${pendingReminders.size})")
            return false
        }

        val info = pendingReminders[alarmId]
        if (info == null) {
            Log.w(TAG, "No pending reminder for alarmId=$alarmId. Current pending ids=${pendingReminders.keys.toList()} (size=${pendingReminders.size})")
            return false
        }

        Log.i(TAG, "Precise match: alarmId=$alarmId, agentId=${info.agentId}, playing reminder sound")
        ReminderSoundPlayer.playReminderSound()
        cancelAlarm(alarmId)
        pendingReminders.remove(alarmId)
        saveToPrefs()

        // Schedule next occurrence
        scheduleNext(info)

        return true
    }

    /**
     * Fallback: Called when a JPush outbound_reply message is received WITHOUT a cronAlarmId.
     * Uses agentId + time window + text matching as a best-effort fallback.
     */
    fun onReminderMessageReceived(agentId: String, messageText: String): Boolean {
        if (pendingReminders.isEmpty()) {
            Log.w(TAG, "Fuzzy match requested but pendingReminders is empty. agentId=$agentId, textLen=${messageText.length}")
            return false
        }

        val now = System.currentTimeMillis()
        val matchedEntries = pendingReminders.entries.filter { (_, info) ->
            info.agentId == agentId &&
            now >= info.triggerAtMillis - 60_000L &&
            now <= info.triggerAtMillis + GRACE_PERIOD_MS + 30_000L &&
            (info.matchKeyword.isBlank() || messageText.contains(info.matchKeyword))
        }

        if (matchedEntries.isEmpty()) {
            Log.w(TAG, "Fuzzy match no hit: agentId=$agentId, now=$now, pending=${pendingReminders.values.map { "${it.alarmId}@${it.triggerAtMillis}(agent=${it.agentId},kw=${it.matchKeyword.take(10)})" }}")
            return false
        }

        for ((alarmId, info) in matchedEntries) {
            Log.i(TAG, "Fuzzy match (fallback): alarmId=$alarmId, agentId=$agentId")
            ReminderSoundPlayer.playReminderSound()
            cancelAlarm(alarmId)
            pendingReminders.remove(alarmId)
            scheduleNext(info)
        }
        saveToPrefs()

        return true
    }

    /**
     * Called when the fallback AlarmManager alarm fires (via ReminderAlarmReceiver).
     * This means JPush did NOT deliver the message within the grace period.
     */
    fun onAlarmFired(alarmId: String, agentId: String, reminderText: String) {
        Log.i(TAG, "Fallback alarm fired: id=$alarmId, agentId=$agentId")

        val info = pendingReminders.remove(alarmId)
        saveToPrefs()

        ReminderSoundPlayer.playReminderSound()

        val context = PetApplication.appContext ?: return
        com.example.pet_android.notification.ChatNotificationHelper.notifyReply(
            context, agentId, "⏰ $reminderText"
        )

        // Schedule next occurrence using stored schedule rule
        if (info != null) {
            scheduleNext(info)
        }
    }

    // ─── Cancel ──────────────────────────────────────────────────────────────────

    /**
     * Cancel a scheduled fallback alarm and remove it from persistence.
     */
    fun cancelReminder(alarmId: String) {
        pendingReminders.remove(alarmId)
        saveToPrefs()
        cancelAlarm(alarmId)
        Log.i(TAG, "Cancelled reminder: id=$alarmId")
    }

    private fun cancelAlarm(alarmId: String) {
        val context = PetApplication.appContext ?: return
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ReminderAlarmReceiver::class.java).apply {
            action = ACTION_REMINDER_ALARM
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            alarmId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.cancel(pendingIntent)
        Log.d(TAG, "Cancelled AlarmManager alarm: id=$alarmId")
    }

    // ─── Schedule serialization ──────────────────────────────────────────────────

    private fun serializeSchedule(schedule: AlarmSchedule): String {
        val tag = when (schedule) {
            is AlarmSchedule.Once -> "once"
            is AlarmSchedule.Interval -> "interval"
            is AlarmSchedule.Daily -> "daily"
            is AlarmSchedule.Weekly -> "weekly"
            is AlarmSchedule.Monthly -> "monthly"
            is AlarmSchedule.Hourly -> "hourly"
            is AlarmSchedule.TriggerList -> "list"
        }
        return gson.toJson(mapOf("kind" to tag, "data" to gson.toJson(schedule)))
    }

    private fun deserializeSchedule(json: String): AlarmSchedule? {
        return try {
            val map = gson.fromJson(json, Map::class.java)
            val kind = map["kind"] as? String ?: return null
            val dataJson = map["data"] as? String ?: return null
            when (kind) {
                "once" -> AlarmSchedule.Once
                "interval" -> gson.fromJson(dataJson, AlarmSchedule.Interval::class.java)
                "daily" -> gson.fromJson(dataJson, AlarmSchedule.Daily::class.java)
                "weekly" -> gson.fromJson(dataJson, AlarmSchedule.Weekly::class.java)
                "monthly" -> gson.fromJson(dataJson, AlarmSchedule.Monthly::class.java)
                "hourly" -> gson.fromJson(dataJson, AlarmSchedule.Hourly::class.java)
                "list" -> gson.fromJson(dataJson, AlarmSchedule.TriggerList::class.java)
                else -> null
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to deserialize schedule: $json", e)
            null
        }
    }

    // ─── Helpers ─────────────────────────────────────────────────────────────────

    private fun extractMatchKeyword(text: String): String {
        var cleaned = text
            .replace(Regex("^提醒用户[：:]\\s*"), "")
            .replace(Regex("^⏰\\s*"), "")
            .trim()
        if (cleaned.length <= 3) return cleaned
        return if (cleaned.length > 20) cleaned.substring(0, 20) else cleaned
    }

    /** Get the count of currently pending reminders (for debugging). */
    fun pendingCount(): Int = pendingReminders.size
}

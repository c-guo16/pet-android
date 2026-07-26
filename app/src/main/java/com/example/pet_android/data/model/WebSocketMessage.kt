package com.example.pet_android.data.model

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * WebSocket message types used in the OpenClaw pet-channel protocol.
 */
object WsMessageType {
    const val AUTH = "auth"
    const val MESSAGE = "message"
    const val IMAGE_BATCH_START = "image_batch_start"
    const val IMAGE_BATCH_END = "image_batch_end"
    const val IMAGE_BATCH_UPLOADED = "image_batch_uploaded"
    const val NEW_CONVERSATION = "new_conversation"
    const val UPDATE_LOCATION = "update_location"
    const val UPDATE_SETTINGS = "update_settings"
    const val AUTH_SUCCESS = "auth_success"
    const val REPLY = "reply"
    const val REPLY_END = "reply_end"
    const val STREAM_DELTA = "stream_delta"
    const val STREAM_BLOCK = "stream_block"
    const val TOOL_STATUS = "tool_status"
    const val IMAGE_ACK = "image_ack"
    const val IMAGE_BATCH_UPLOADED_ACK = "image_batch_uploaded_ack"
    const val IMAGE_REPLY = "image_reply"
    const val IMAGES_REPLY = "images_reply"
    const val FILE_REPLY = "file_reply"
    const val FILES_REPLY = "files_reply"
    const val NEW_CONVERSATION_ACK = "new_conversation_ack"
    const val ERROR = "error"
    const val LOCAL_ALARM = "local_alarm"
    const val LIST_CRON_JOBS = "list_cron_jobs"
    const val CRON_JOBS_REPLY = "cron_jobs_reply"
}

/**
 * Outgoing: authentication message.
 */
data class WsAuthMessage(
    val type: String = WsMessageType.AUTH,
    val token: String,
    val userId: String,
    val familyRole: String? = null,
    val displayName: String? = null,
    val jpushRegistrationId: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val city: String? = null,
    val weatherPushTime: String? = null
)

/**
 * Outgoing: user text message.
 */
data class WsTextMessage(
    val type: String = WsMessageType.MESSAGE,
    val text: String
)

/**
 * Outgoing: user message with an image (base64 data URI).
 */
data class WsImageMessage(
    val type: String = WsMessageType.MESSAGE,
    val text: String,
    val image: String
)

/**
 * Outgoing: signal to start a batch of images.
 */
data class WsImageBatchStartMessage(
    val type: String = WsMessageType.IMAGE_BATCH_START,
    val count: Int
)

/**
 * Outgoing: signal to end a batch of images.
 */
data class WsImageBatchEndMessage(
    val type: String = WsMessageType.IMAGE_BATCH_END
)

/**
 * Outgoing: notify server that images were uploaded via HTTP.
 * @param text Optional accompanying text from the user (sent together with images).
 */
data class WsImageBatchUploadedMessage(
    val type: String = WsMessageType.IMAGE_BATCH_UPLOADED,
    val count: Int,
    val batchId: String,
    val text: String = ""
)

/**
 * Outgoing: request to start a new conversation (reset session).
 */
data class WsNewConversationMessage(
    val type: String = WsMessageType.NEW_CONVERSATION
)

/**
 * Outgoing: update user's location for weather push.
 */
data class WsUpdateLocationMessage(
    val type: String = WsMessageType.UPDATE_LOCATION,
    val latitude: Double,
    val longitude: Double,
    val city: String? = null
)

/**
 * Outgoing: update user settings (familyRole, displayName, weatherPushTime) without reconnection.
 */
data class WsUpdateSettingsMessage(
    val type: String = WsMessageType.UPDATE_SETTINGS,
    val familyRole: String? = null,
    val displayName: String? = null,
    val weatherPushTime: String? = null
)

/**
 * Outgoing: request a snapshot of all scheduled cron jobs on the server.
 */
data class WsListCronJobsMessage(
    val type: String = WsMessageType.LIST_CRON_JOBS
)

/**
 * Incoming: parsed WebSocket message from the server.
 * Uses a sealed class hierarchy for type-safe message handling.
 */
sealed class WsIncomingMessage {
    /** auth_success: {type, sessionKey, agentId} */
    data class AuthSuccess(
        val sessionKey: String?,
        val agentId: String?
    ) : WsIncomingMessage()

    /** reply: {type, text, done, cronAlarmId?} */
    data class Reply(
        val text: String,
        val done: Boolean,
        val cronAlarmId: String? = null
    ) : WsIncomingMessage()

    /** reply_end: {type} — marks the end of a reply round */
    data object ReplyEnd : WsIncomingMessage()

    /** stream_delta: {type, text, runId} */
    data class StreamDelta(
        val text: String,
        val runId: String?
    ) : WsIncomingMessage()

    /** stream_block: {type, text} */
    data class StreamBlock(
        val text: String
    ) : WsIncomingMessage()

    /** tool_status: {type, text} */
    data class ToolStatus(
        val text: String
    ) : WsIncomingMessage()

    /** image_ack: {type, index, total} — server acknowledged receipt of an image in a batch */
    data class ImageAck(
        val index: Int,
        val total: Int
    ) : WsIncomingMessage()

    /** image_batch_uploaded_ack: server confirmed receipt of HTTP-uploaded batch */
    data class ImageBatchUploadedAck(
        val count: Int,
        val batchId: String?
    ) : WsIncomingMessage()

    /** image_reply: server sent a single image as an HTTP URL. */
    data class ImageReply(
        val url: String,
        val filename: String?,
        val caption: String?,
        val agentId: String?
    ) : WsIncomingMessage()

    /** images_reply: server sent multiple images as HTTP URLs in one message. */
    data class ImagesReply(
        val images: List<ImageEntry>,
        val caption: String?,
        val agentId: String?
    ) : WsIncomingMessage() {
        data class ImageEntry(val url: String, val filename: String?)
    }

    /**
     * file_reply: server sent a single non-image file as an HTTP URL.
     * Carries mimeType + size so the client can render a typed file card
     * (icon by mime, "12.3 MB" label) without an extra HEAD request.
     */
    data class FileReply(
        val url: String,
        val filename: String,
        val mimeType: String,
        val size: Long,
        val caption: String?,
        val agentId: String?
    ) : WsIncomingMessage()

    /** files_reply: server sent multiple files as HTTP URLs in one message. */
    data class FilesReply(
        val files: List<FileEntry>,
        val caption: String?,
        val agentId: String?
    ) : WsIncomingMessage() {
        data class FileEntry(
            val url: String,
            val filename: String,
            val mimeType: String,
            val size: Long
        )
    }

    /** new_conversation_ack: server confirmed session was reset */
    data class NewConversationAck(
        val agentId: String?,
        val sessionKey: String?
    ) : WsIncomingMessage()

    /** error: {type, error} */
    data class Error(
        val error: String
    ) : WsIncomingMessage()

    /** local_alarm: {type, alarmId, triggerAt, agentId, reminderText, schedule?} — schedule a local fallback alarm */
    data class LocalAlarm(
        val alarmId: String,
        val triggerAt: String,
        val agentId: String?,
        val reminderText: String,
        val schedule: AlarmSchedule? = null
    ) : WsIncomingMessage()

    /**
     * Structured schedule rule for local alarm self-renewal.
     * Allows the Android client to compute the next trigger time without a server round-trip.
     */
    sealed class AlarmSchedule {
        /** One-time alarm, no renewal. */
        object Once : AlarmSchedule()
        /** Fixed interval: next = last + everyMs. */
        data class Interval(val everyMs: Long) : AlarmSchedule()
        /** Every day at HH:MM in the given timezone. */
        data class Daily(val hour: Int, val minute: Int, val tz: String) : AlarmSchedule()
        /** Specific days of week at HH:MM (0=Sun..6=Sat). */
        data class Weekly(val daysOfWeek: List<Int>, val hour: Int, val minute: Int, val tz: String) : AlarmSchedule()
        /** Specific day of month at HH:MM. */
        data class Monthly(val dayOfMonth: Int, val hour: Int, val minute: Int, val tz: String) : AlarmSchedule()
        /** Every hour at :MM. */
        data class Hourly(val minute: Int, val tz: String) : AlarmSchedule()
        /** Precomputed trigger list (complex cron fallback). */
        data class TriggerList(val nextTriggers: List<String>) : AlarmSchedule()
    }

    /** cron_jobs_reply: {type, jobs[], error?} — snapshot of scheduled cron jobs */
    data class CronJobsReply(
        val jobs: List<CronJobInfo>,
        val error: String? = null
    ) : WsIncomingMessage() {
        /** Sanitized per-job payload as returned by pet-channel. */
        data class CronJobInfo(
            val id: String,
            val name: String,
            val agentId: String?,
            val enabled: Boolean,
            val scheduleKind: String,
            val scheduleAt: String?,
            val scheduleEveryMs: Long?,
            val scheduleExpr: String?,
            val scheduleTz: String?,
            val payloadKind: String,
            val payloadText: String,
            val deliveryMode: String,
            val deliveryChannel: String?,
            val nextRunAtMs: Long?,
            val lastRunAtMs: Long?,
            val lastRunStatus: String?,
            val createdAtMs: Long?
        )
    }

    /** Unknown or unrecognized message type. */
    data class Unknown(
        val rawType: String,
        val rawJson: String
    ) : WsIncomingMessage()

    companion object {
        private val gson = Gson()

        /**
         * Parse a raw JSON string into a typed [WsIncomingMessage].
         */
        fun parse(json: String): WsIncomingMessage {
            return try {
                val obj = JsonParser.parseString(json).asJsonObject
                val type = obj.get("type")?.asString ?: return Unknown("null", json)
                when (type) {
                    WsMessageType.AUTH_SUCCESS -> AuthSuccess(
                        sessionKey = obj.getStringOrNull("sessionKey"),
                        agentId = obj.getStringOrNull("agentId")
                    )
                    WsMessageType.REPLY -> Reply(
                        text = obj.getStringOrNull("text") ?: "",
                        done = obj.get("done")?.asBoolean ?: false,
                        cronAlarmId = obj.getStringOrNull("cronAlarmId")
                    )
                    WsMessageType.REPLY_END -> ReplyEnd
                    WsMessageType.STREAM_DELTA -> StreamDelta(
                        text = obj.getStringOrNull("text") ?: "",
                        runId = obj.getStringOrNull("runId")
                    )
                    WsMessageType.STREAM_BLOCK -> StreamBlock(
                        text = obj.getStringOrNull("text") ?: ""
                    )
                    WsMessageType.TOOL_STATUS -> ToolStatus(
                        text = obj.getStringOrNull("text") ?: ""
                    )
                    WsMessageType.IMAGE_ACK -> ImageAck(
                        index = obj.get("index")?.asInt ?: 0,
                        total = obj.get("total")?.asInt ?: 0
                    )
                    WsMessageType.IMAGE_BATCH_UPLOADED_ACK -> ImageBatchUploadedAck(
                        count = obj.get("count")?.asInt ?: 0,
                        batchId = obj.getStringOrNull("batchId")
                    )
                    WsMessageType.IMAGE_REPLY -> ImageReply(
                        url = obj.getStringOrNull("url") ?: "",
                        filename = obj.getStringOrNull("filename"),
                        caption = obj.getStringOrNull("caption"),
                        agentId = obj.getStringOrNull("agentId")
                    )
                    WsMessageType.IMAGES_REPLY -> {
                        val imagesArray = obj.getAsJsonArray("images")
                        val entries = imagesArray?.map { elem ->
                            val imgObj = elem.asJsonObject
                            ImagesReply.ImageEntry(
                                url = imgObj.getStringOrNull("url") ?: "",
                                filename = imgObj.getStringOrNull("filename")
                            )
                        } ?: emptyList()
                        ImagesReply(
                            images = entries,
                            caption = obj.getStringOrNull("caption"),
                            agentId = obj.getStringOrNull("agentId")
                        )
                    }
                    WsMessageType.FILE_REPLY -> FileReply(
                        url = obj.getStringOrNull("url") ?: "",
                        filename = obj.getStringOrNull("filename") ?: "file",
                        mimeType = obj.getStringOrNull("mimeType") ?: "application/octet-stream",
                        size = obj.get("size")?.let { if (it.isJsonNull) 0L else it.asLong } ?: 0L,
                        caption = obj.getStringOrNull("caption"),
                        agentId = obj.getStringOrNull("agentId")
                    )
                    WsMessageType.FILES_REPLY -> {
                        val filesArray = obj.getAsJsonArray("files")
                        val entries = filesArray?.map { elem ->
                            val f = elem.asJsonObject
                            FilesReply.FileEntry(
                                url = f.getStringOrNull("url") ?: "",
                                filename = f.getStringOrNull("filename") ?: "file",
                                mimeType = f.getStringOrNull("mimeType") ?: "application/octet-stream",
                                size = f.get("size")?.let { if (it.isJsonNull) 0L else it.asLong } ?: 0L
                            )
                        } ?: emptyList()
                        FilesReply(
                            files = entries,
                            caption = obj.getStringOrNull("caption"),
                            agentId = obj.getStringOrNull("agentId")
                        )
                    }
                    WsMessageType.NEW_CONVERSATION_ACK -> NewConversationAck(
                        agentId = obj.getStringOrNull("agentId"),
                        sessionKey = obj.getStringOrNull("sessionKey")
                    )
                    WsMessageType.ERROR -> Error(
                        error = obj.getStringOrNull("error") ?: "Unknown error"
                    )
                    WsMessageType.LOCAL_ALARM -> {
                        val scheduleObj = obj.getAsJsonObject("schedule")
                        val parsedSchedule: AlarmSchedule? = if (scheduleObj != null) {
                            when (scheduleObj.getStringOrNull("kind")) {
                                "once" -> AlarmSchedule.Once
                                "interval" -> {
                                    val ms = scheduleObj.get("everyMs")?.let { if (it.isJsonNull) null else it.asLong }
                                    if (ms != null) AlarmSchedule.Interval(ms) else null
                                }
                                "daily" -> {
                                    val h = scheduleObj.get("hour")?.asInt
                                    val mi = scheduleObj.get("minute")?.asInt
                                    val tz = scheduleObj.getStringOrNull("tz") ?: "Asia/Shanghai"
                                    if (h != null && mi != null) AlarmSchedule.Daily(h, mi, tz) else null
                                }
                                "weekly" -> {
                                    val h = scheduleObj.get("hour")?.asInt
                                    val mi = scheduleObj.get("minute")?.asInt
                                    val tz = scheduleObj.getStringOrNull("tz") ?: "Asia/Shanghai"
                                    val dows = scheduleObj.getAsJsonArray("daysOfWeek")?.map { it.asInt } ?: emptyList()
                                    if (h != null && mi != null && dows.isNotEmpty()) AlarmSchedule.Weekly(dows, h, mi, tz) else null
                                }
                                "monthly" -> {
                                    val dom = scheduleObj.get("dayOfMonth")?.asInt
                                    val h = scheduleObj.get("hour")?.asInt
                                    val mi = scheduleObj.get("minute")?.asInt
                                    val tz = scheduleObj.getStringOrNull("tz") ?: "Asia/Shanghai"
                                    if (dom != null && h != null && mi != null) AlarmSchedule.Monthly(dom, h, mi, tz) else null
                                }
                                "hourly" -> {
                                    val mi = scheduleObj.get("minute")?.asInt
                                    val tz = scheduleObj.getStringOrNull("tz") ?: "Asia/Shanghai"
                                    if (mi != null) AlarmSchedule.Hourly(mi, tz) else null
                                }
                                "list" -> {
                                    val triggers = scheduleObj.getAsJsonArray("nextTriggers")?.map { it.asString } ?: emptyList()
                                    if (triggers.isNotEmpty()) AlarmSchedule.TriggerList(triggers) else null
                                }
                                else -> null
                            }
                        } else null
                        LocalAlarm(
                            alarmId = obj.getStringOrNull("alarmId") ?: "",
                            triggerAt = obj.getStringOrNull("triggerAt") ?: "",
                            agentId = obj.getStringOrNull("agentId"),
                            reminderText = obj.getStringOrNull("reminderText") ?: "",
                            schedule = parsedSchedule
                        )
                    }
                    WsMessageType.CRON_JOBS_REPLY -> {
                        val jobsArray = obj.getAsJsonArray("jobs")
                        val entries = jobsArray?.mapNotNull { elem ->
                            val jobObj = elem.asJsonObject
                            val schedule = jobObj.getAsJsonObject("schedule")
                            val payload = jobObj.getAsJsonObject("payload")
                            val delivery = jobObj.getAsJsonObject("delivery")
                            CronJobsReply.CronJobInfo(
                                id = jobObj.getStringOrNull("id") ?: "",
                                name = jobObj.getStringOrNull("name") ?: "",
                                agentId = jobObj.getStringOrNull("agentId"),
                                enabled = jobObj.get("enabled")?.asBoolean ?: true,
                                scheduleKind = schedule?.getStringOrNull("kind") ?: "unknown",
                                scheduleAt = schedule?.getStringOrNull("at"),
                                scheduleEveryMs = schedule?.get("everyMs")?.let {
                                    if (it.isJsonNull) null else it.asLong
                                },
                                scheduleExpr = schedule?.getStringOrNull("expr"),
                                scheduleTz = schedule?.getStringOrNull("tz"),
                                payloadKind = payload?.getStringOrNull("kind") ?: "unknown",
                                payloadText = payload?.getStringOrNull("text") ?: "",
                                deliveryMode = delivery?.getStringOrNull("mode") ?: "none",
                                deliveryChannel = delivery?.getStringOrNull("channel"),
                                nextRunAtMs = jobObj.get("nextRunAtMs")?.let {
                                    if (it.isJsonNull) null else it.asLong
                                },
                                lastRunAtMs = jobObj.get("lastRunAtMs")?.let {
                                    if (it.isJsonNull) null else it.asLong
                                },
                                lastRunStatus = jobObj.getStringOrNull("lastRunStatus"),
                                createdAtMs = jobObj.get("createdAtMs")?.let {
                                    if (it.isJsonNull) null else it.asLong
                                }
                            )
                        } ?: emptyList()
                        CronJobsReply(
                            jobs = entries,
                            error = obj.getStringOrNull("error")
                        )
                    }
                    else -> Unknown(type, json)
                }
            } catch (e: Exception) {
                Unknown("parse_error", json)
            }
        }

        private fun JsonObject.getStringOrNull(key: String): String? {
            val element = get(key) ?: return null
            return if (element.isJsonNull) null else element.asString
        }
    }
}

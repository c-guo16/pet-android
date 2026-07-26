package com.example.pet_android.data.model

import java.util.UUID

/**
 * Chat mode: single agent or group chat.
 */
enum class ChatMode {
    /** One-on-one chat with a single agent. */
    SOLO,
    /** Group chat with all agents. */
    GROUP
}

/**
 * Types of chat messages that can appear in the conversation.
 */
enum class MessageType {
    /** Normal text message (user or final agent reply). */
    TEXT,
    /** Streaming delta — incremental text being received. */
    STREAM_DELTA,
    /** Streaming block — agent's reasoning/thinking process. */
    STREAM_BLOCK,
    /** Tool call status update. */
    TOOL_STATUS,
    /** Image batch — user sent multiple images at once. */
    IMAGE_BATCH,
    /** Image reply — agent sent one or more images to the user. */
    IMAGE_REPLY,
    /** File reply — agent sent one or more generic files (non-image) to the user. */
    FILE_REPLY,
    /** Collapsed thinking process — aggregated STREAM_BLOCK + TOOL_STATUS after reply ends. */
    THINKING_PROCESS,
    /** Error message. */
    ERROR
}

/**
 * Represents a single message in the chat conversation.
 */
data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val agentId: String,
    val text: String,
    val isUser: Boolean,
    val timestamp: Long = System.currentTimeMillis(),
    val messageType: MessageType = MessageType.TEXT,
    /** Whether the streaming reply is complete (for agent messages). */
    val isComplete: Boolean = true,
    /** Chat mode this message belongs to (solo or group). */
    val mode: ChatMode = ChatMode.SOLO,
    /** Optional image URI for single image messages (content:// URI string for local preview). */
    val imageUri: String? = null,
    /** Optional list of image URIs for batch image messages. */
    val imageUris: List<String>? = null,
    /** Optional list of HTTP URLs for agent image replies (from server). */
    val agentImageUrls: List<String>? = null,
    /**
     * Optional list of generic file attachments for an agent file_reply / files_reply
     * message. Each entry carries its own URL, filename, mime, size — the UI uses
     * these to render a typed file card without needing to HEAD the URL first.
     */
    val agentFiles: List<AgentFile>? = null,
    /** Aggregated thinking steps (for THINKING_PROCESS type). Each entry is a Pair(label, text). */
    val thinkingSteps: List<Pair<String, String>>? = null,
    /** Batch upload progress text (e.g. "Sending 3/5"). */
    val batchProgress: String? = null
)

/**
 * One file attached to an agent FILE_REPLY message.
 *
 * - [url]: absolute or relative download URL (relative paths are resolved against
 *   the active WebSocket host, same convention as agent image URLs).
 * - [filename]: display name shown on the file card.
 * - [mimeType]: used to pick the icon and the "open with" intent type.
 * - [size]: in bytes; 0 means unknown (rendered as "—").
 */
data class AgentFile(
    val url: String,
    val filename: String,
    val mimeType: String,
    val size: Long
)

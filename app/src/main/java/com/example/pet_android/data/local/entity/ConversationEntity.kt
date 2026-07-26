package com.example.pet_android.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Represents a saved conversation session in the local database.
 */
@Entity(tableName = "conversations")
data class ConversationEntity(
    @PrimaryKey val conversationId: String,
    /** Agent ID this conversation belongs to (e.g. "aya", "kasumi"). */
    val agentId: String,
    /** Chat mode: "SOLO" or "GROUP". */
    val mode: String,
    /** Auto-generated title from the first user message. */
    val title: String,
    /** Timestamp when the conversation was created. */
    val createdAt: Long,
    /** Timestamp of the last message in this conversation. */
    val updatedAt: Long,
    /** Total number of messages in this conversation. */
    val messageCount: Int = 0
)

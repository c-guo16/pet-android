package com.example.pet_android.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Represents a single message stored in the local database.
 * Images are not persisted — they are replaced with a [图片] placeholder.
 */
@Entity(
    tableName = "messages",
    foreignKeys = [ForeignKey(
        entity = ConversationEntity::class,
        parentColumns = ["conversationId"],
        childColumns = ["conversationId"],
        onDelete = ForeignKey.CASCADE
    )],
    indices = [Index("conversationId")]
)
data class MessageEntity(
    @PrimaryKey val id: String,
    /** FK -> conversations.conversationId */
    val conversationId: String,
    /** Agent ID (e.g. "aya", "kasumi", or "user" for group chat user messages). */
    val agentId: String,
    /** Text content. Images are replaced with [图片] placeholder. */
    val text: String,
    /** Whether this message was sent by the user. */
    val isUser: Boolean,
    /** Message timestamp in millis. */
    val timestamp: Long,
    /** MessageType enum name (TEXT, IMAGE_BATCH, IMAGE_REPLY, ERROR, etc.). */
    val messageType: String
)

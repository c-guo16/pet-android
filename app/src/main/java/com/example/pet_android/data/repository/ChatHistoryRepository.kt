package com.example.pet_android.data.repository

import com.example.pet_android.data.local.dao.ConversationDao
import com.example.pet_android.data.local.dao.MessageDao
import com.example.pet_android.data.local.entity.ConversationEntity
import com.example.pet_android.data.local.entity.MessageEntity
import android.util.Log
import com.example.pet_android.data.model.ChatMessage
import com.example.pet_android.data.model.ChatMode
import com.example.pet_android.data.model.MessageType
import kotlinx.coroutines.flow.Flow
import java.util.UUID

/**
 * Repository for reading/writing chat history to the local Room database.
 * Handles ChatMessage <-> MessageEntity conversion with [图片] placeholder for images.
 */
class ChatHistoryRepository(
    private val conversationDao: ConversationDao,
    private val messageDao: MessageDao
) {
    /** Get all conversations ordered by most recent. */
    fun getAllConversations(): Flow<List<ConversationEntity>> =
        conversationDao.getAllConversations()

    /** Get conversations for a specific agent. */
    fun getConversationsByAgent(agentId: String): Flow<List<ConversationEntity>> =
        conversationDao.getConversationsByAgent(agentId)

    /** Get messages for a specific conversation. */
    fun getMessages(conversationId: String): Flow<List<MessageEntity>> =
        messageDao.getMessagesByConversation(conversationId)

    /** Delete a conversation (messages cascade-deleted). */
    suspend fun deleteConversation(conversationId: String) {
        conversationDao.delete(conversationId)
    }

    /** Delete multiple conversations by IDs (messages cascade-deleted). */
    suspend fun deleteConversations(conversationIds: List<String>) {
        conversationDao.deleteByIds(conversationIds)
    }

    /** Delete all conversations. */
    suspend fun deleteAllConversations() {
        conversationDao.deleteAll()
    }

    /**
     * Load the most recent conversation's messages for a given agent.
     * Returns a Pair of (conversationId, messages) or null if no conversation exists.
     * Used to restore chat UI state when the app is reopened (e.g. from push notification).
     */
    suspend fun loadLatestConversationMessages(agentId: String): Pair<String, List<ChatMessage>>? {
        val conversation = conversationDao.getLatestConversationByAgent(agentId) ?: return null
        val entities = messageDao.getMessagesByConversationOnce(conversation.conversationId)
        if (entities.isEmpty()) return null

        val messages = entities.map { entity ->
            ChatMessage(
                id = entity.id,
                agentId = entity.agentId,
                text = entity.text,
                isUser = entity.isUser,
                timestamp = entity.timestamp,
                messageType = try { MessageType.valueOf(entity.messageType) } catch (_: Exception) { MessageType.TEXT },
                isComplete = true,
                mode = ChatMode.SOLO
            )
        }
        return Pair(conversation.conversationId, messages)
    }

    /**
     * Save a single message to the database, creating or updating the conversation as needed.
     * Images are replaced with [图片] placeholder.
     *
     * @param agentId The agent this conversation belongs to.
     * @param conversationId The current conversation ID.
     * @param message The ChatMessage to persist.
     * @param mode "SOLO" or "GROUP".
     * @return The conversation ID (same as input).
     */
    suspend fun saveMessage(
        agentId: String,
        conversationId: String,
        message: ChatMessage,
        mode: String = "SOLO"
    ) {
        Log.d(TAG, "saveMessage: agentId=$agentId, convId=$conversationId, msgId=${message.id}, isUser=${message.isUser}, type=${message.messageType}")

        // Convert ChatMessage to MessageEntity with image placeholder
        val entity = message.toEntity(conversationId)
        Log.d(TAG, "Entity created: id=${entity.id}, text='${entity.text.take(50)}', type=${entity.messageType}")

        // Ensure conversation exists BEFORE inserting message (FK constraint)
        val existing = conversationDao.getConversation(conversationId)
        if (existing == null) {
            // New conversation — use first user message as title
            val title = if (message.isUser) {
                message.text.take(50).ifBlank { "[新对话]" }
            } else {
                "[新对话]"
            }
            conversationDao.insertIfNotExists(
                ConversationEntity(
                    conversationId = conversationId,
                    agentId = agentId,
                    mode = mode,
                    title = title,
                    createdAt = message.timestamp,
                    updatedAt = message.timestamp,
                    messageCount = 0 // will be updated after insert
                )
            )
            Log.d(TAG, "New conversation created: id=$conversationId, title='$title'")
        }

        // Now insert the message (conversation FK is guaranteed to exist)
        messageDao.insert(entity)
        Log.d(TAG, "Message inserted into DB")

        // Update messageCount based on actual DB count (always accurate)
        val actualCount = messageDao.countByConversation(conversationId)
        val conv = conversationDao.getConversation(conversationId)!!
        conversationDao.update(
            conv.copy(
                updatedAt = message.timestamp,
                messageCount = actualCount
            )
        )
        Log.d(TAG, "Conversation updated: actualMsgCount=$actualCount")
    }

    /**
     * Update the conversation title with the first user message text.
     * Called when the first user message is sent in a conversation.
     */
    suspend fun updateConversationTitle(conversationId: String, title: String) {
        val existing = conversationDao.getConversation(conversationId) ?: return
        if (existing.title == "[新对话]") {
            conversationDao.update(existing.copy(title = title.take(50).ifBlank { "[新对话]" }))
        }
    }

    companion object {
        private const val TAG = "ChatHistoryRepo"

        /**
         * Convert a ChatMessage to a MessageEntity.
         * Image / file attachments are replaced with [图片] / [文件] placeholder
         * text — the local history list shows a one-line preview only and does
         * not re-render media. The live message stream still has the full
         * AgentFile metadata; persistence is intentionally lossy here.
         */
        fun ChatMessage.toEntity(conversationId: String): MessageEntity {
            val displayText = when {
                // User sent image(s) only, no text
                text.isBlank() && (!imageUri.isNullOrEmpty() || !imageUris.isNullOrEmpty()) -> "[图片]"
                // User sent text + image(s)
                !imageUri.isNullOrEmpty() || !imageUris.isNullOrEmpty() -> {
                    val cleanText = text.let { if (it == "[Image]") "" else it }
                    if (cleanText.isBlank()) "[图片]" else "$cleanText\n[图片]"
                }
                // Agent replied with image(s) only
                !agentImageUrls.isNullOrEmpty() && text.isBlank() -> "[图片]"
                // Agent replied with text + image(s)
                !agentImageUrls.isNullOrEmpty() -> "$text\n[图片]"
                // Agent replied with file(s) only
                !agentFiles.isNullOrEmpty() && text.isBlank() -> {
                    val first = agentFiles.firstOrNull()?.filename
                    if (agentFiles.size == 1 && !first.isNullOrBlank()) "[文件] $first"
                    else "[文件] ${agentFiles.size} 个"
                }
                // Agent replied with text + file(s)
                !agentFiles.isNullOrEmpty() -> "$text\n[文件]"
                // Pure text
                else -> text
            }

            return MessageEntity(
                id = id,
                conversationId = conversationId,
                agentId = agentId,
                text = displayText,
                isUser = isUser,
                timestamp = timestamp,
                messageType = messageType.name
            )
        }
    }
}

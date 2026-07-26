package com.example.pet_android.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.pet_android.data.local.entity.ConversationEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ConversationDao {

    /** Get all conversations ordered by most recent first. */
    @Query("SELECT * FROM conversations ORDER BY updatedAt DESC")
    fun getAllConversations(): Flow<List<ConversationEntity>>

    /** Get conversations for a specific agent. */
    @Query("SELECT * FROM conversations WHERE agentId = :agentId ORDER BY updatedAt DESC")
    fun getConversationsByAgent(agentId: String): Flow<List<ConversationEntity>>

    /** Get the most recent conversation for a specific agent (suspend, non-Flow). */
    @Query("SELECT * FROM conversations WHERE agentId = :agentId ORDER BY updatedAt DESC LIMIT 1")
    suspend fun getLatestConversationByAgent(agentId: String): ConversationEntity?

    /** Get a single conversation by ID. */
    @Query("SELECT * FROM conversations WHERE conversationId = :id")
    suspend fun getConversation(id: String): ConversationEntity?

    /** Insert a new conversation (ignore if already exists). */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfNotExists(conversation: ConversationEntity): Long

    /** Update an existing conversation. */
    @Update
    suspend fun update(conversation: ConversationEntity)

    /** Delete a conversation by ID (messages cascade-deleted). */
    @Query("DELETE FROM conversations WHERE conversationId = :id")
    suspend fun delete(id: String)

    /** Delete multiple conversations by IDs (messages cascade-deleted). */
    @Query("DELETE FROM conversations WHERE conversationId IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)

    /** Delete all conversations. */
    @Query("DELETE FROM conversations")
    suspend fun deleteAll()
}

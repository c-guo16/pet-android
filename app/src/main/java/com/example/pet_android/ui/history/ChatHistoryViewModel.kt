package com.example.pet_android.ui.history

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.pet_android.data.local.ChatDatabase
import com.example.pet_android.data.local.entity.ConversationEntity
import com.example.pet_android.data.local.entity.MessageEntity
import com.example.pet_android.data.repository.ChatHistoryRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * ViewModel for the chat history screen.
 * Provides conversation list, detail message viewing, and multi-select deletion.
 */
class ChatHistoryViewModel(application: Application) : AndroidViewModel(application) {

    private val chatDatabase = ChatDatabase.getInstance(application)
    private val historyRepository = ChatHistoryRepository(
        chatDatabase.conversationDao(),
        chatDatabase.messageDao()
    )

    /** All conversations ordered by most recent. */
    val conversations: StateFlow<List<ConversationEntity>> =
        historyRepository.getAllConversations()
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Currently selected conversation ID for detail view. */
    private val _selectedConversationId = MutableStateFlow<String?>(null)
    val selectedConversationId: StateFlow<String?> = _selectedConversationId.asStateFlow()

    // ─── Multi-select mode ──────────────────────────────────────────

    /** Whether multi-select mode is active. */
    private val _isSelectionMode = MutableStateFlow(false)
    val isSelectionMode: StateFlow<Boolean> = _isSelectionMode.asStateFlow()

    /** Set of currently selected conversation IDs. */
    private val _selectedIds = MutableStateFlow<Set<String>>(emptySet())
    val selectedIds: StateFlow<Set<String>> = _selectedIds.asStateFlow()

    /** Messages for the currently selected conversation. */
    val detailMessages: StateFlow<List<MessageEntity>> =
        _selectedConversationId.flatMapLatest { convId ->
            Log.d(TAG, "flatMapLatest triggered: convId=$convId")
            if (convId != null) {
                historyRepository.getMessages(convId)
                    .onEach { msgs -> Log.d(TAG, "Room emitted ${msgs.size} messages for convId=$convId") }
            } else {
                kotlinx.coroutines.flow.flowOf(emptyList())
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Enter multi-select mode starting with the given conversation. */
    fun enterSelectionMode(conversationId: String) {
        _isSelectionMode.value = true
        _selectedIds.value = setOf(conversationId)
    }

    /** Toggle selection of a conversation in multi-select mode. */
    fun toggleSelection(conversationId: String) {
        val current = _selectedIds.value.toMutableSet()
        if (current.contains(conversationId)) {
            current.remove(conversationId)
        } else {
            current.add(conversationId)
        }
        _selectedIds.value = current
        // Exit selection mode if nothing is selected
        if (current.isEmpty()) {
            _isSelectionMode.value = false
        }
    }

    /** Exit multi-select mode and clear selection. */
    fun exitSelectionMode() {
        _isSelectionMode.value = false
        _selectedIds.value = emptySet()
    }

    /** Delete all selected conversations. */
    fun deleteSelectedConversations() {
        val ids = _selectedIds.value.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            historyRepository.deleteConversations(ids)
            exitSelectionMode()
        }
    }

    /** Select a conversation to view its messages. */
    fun selectConversation(conversationId: String) {
        Log.d(TAG, "selectConversation: $conversationId (prev=${_selectedConversationId.value})")
        _selectedConversationId.value = conversationId
    }

    /** Clear the selected conversation (go back to list). */
    fun clearSelection() {
        _selectedConversationId.value = null
    }

    /** Delete a single conversation. */
    fun deleteConversation(conversationId: String) {
        viewModelScope.launch {
            historyRepository.deleteConversation(conversationId)
        }
    }

    /** Delete all conversations. */
    fun deleteAllConversations() {
        viewModelScope.launch {
            historyRepository.deleteAllConversations()
        }
    }

    companion object {
        private const val TAG = "ChatHistoryVM"
    }
}

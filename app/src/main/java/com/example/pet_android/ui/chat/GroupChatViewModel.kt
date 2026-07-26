package com.example.pet_android.ui.chat

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.pet_android.data.model.Agent
import com.example.pet_android.data.model.ChatMessage
import com.example.pet_android.data.model.ChatMode
import com.example.pet_android.data.model.ConnectionState
import com.example.pet_android.data.model.MessageType
import com.example.pet_android.PetApplication
import com.example.pet_android.data.repository.ChatRepository
import com.example.pet_android.data.repository.IntentDetector
import com.example.pet_android.data.repository.SettingsRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * ViewModel for the group chat screen.
 * Manages group connections, sequential message sending, and intent detection.
 */
class GroupChatViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        private const val TAG = "GroupChatViewModel"
        private const val REPLY_TIMEOUT_MS = 300_000L // 5 minutes
    }

    val settingsRepository = PetApplication.settingsRepository ?: SettingsRepository(application)
    val chatRepository = PetApplication.groupChatRepository ?: ChatRepository(settingsRepository)
    val intentDetector = IntentDetector()

    // --- Group messages (shared timeline) ---
    val messages: StateFlow<List<ChatMessage>> = chatRepository.groupMessages

    // --- Group connection states ---
    val connectionStates: StateFlow<Map<String, ConnectionState>> = chatRepository.groupConnectionStates

    // --- Per-agent streaming states ---
    val streamingStates: StateFlow<Map<String, Boolean>> = chatRepository.groupStreamingStates

    /** Whether any agent is currently streaming. */
    val isAnyStreaming: StateFlow<Boolean> = chatRepository.groupStreamingStates
        .map { states -> states.any { it.value } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** Whether all group agents are authenticated. */
    val allConnected: StateFlow<Boolean> = chatRepository.groupConnectionStates
        .map { states -> Agent.ALL.all { states[it.agentId] == ConnectionState.AUTHENTICATED } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** Currently active agent (the one replying right now). */
    private val _activeAgentId = MutableStateFlow<String?>(null)
    val activeAgentId: StateFlow<String?> = _activeAgentId.asStateFlow()

    /** Whether we're in the process of sending to all agents sequentially. */
    private val _isSending = MutableStateFlow(false)
    val isSending: StateFlow<Boolean> = _isSending.asStateFlow()

    private var timeoutJob: Job? = null

    init {
        // Connect all agents' group connections on startup
        viewModelScope.launch {
            val wsUrl = settingsRepository.wsUrlFlow.first()
            chatRepository.connectAllGroupAgents(wsUrl)
            Log.d(TAG, "All group agents connected")
        }
    }

    /**
     * Send a message in group chat.
     * Detects intent first, then sends to targeted or all agents sequentially.
     */
    fun sendMessage(text: String) {
        if (_isSending.value) return

        viewModelScope.launch {
            _isSending.value = true

            // Add user message to group timeline
            chatRepository.appendGroupUserMessage(text)

            try {
                // Detect intent: which agent(s) is the user talking to?
                val intentResult = intentDetector.detectIntent(text)
                val targetAgents = if (intentResult.ok && intentResult.agents.isNotEmpty()) {
                    Log.d(TAG, "Intent detected: targets=${intentResult.agents}, reason=${intentResult.reason}")
                    intentResult.agents.mapNotNull { Agent.findById(it) }
                } else {
                    // No specific target — send to all agents
                    Log.d(TAG, "No specific intent, broadcasting to all agents")
                    Agent.ALL
                }

                // Shuffle for random reply order
                val shuffled = targetAgents.shuffled()
                Log.d(TAG, "Send order: [${shuffled.joinToString { it.agentId }}]")

                // Send sequentially: each agent sees preceding agents' replies
                val precedingReplies = mutableListOf<Pair<String, String>>() // (agentId, replyText)

                for (agent in shuffled) {
                    _activeAgentId.value = agent.agentId

                    // Build preceding context
                    val precedingContext = if (precedingReplies.isNotEmpty()) {
                        precedingReplies.joinToString("\n") { (agentId, content) ->
                            val a = Agent.findById(agentId)
                            "${a?.displayName ?: agentId}: $content"
                        }
                    } else ""

                    // Send and wait for reply
                    val sent = chatRepository.sendGroupMessage(agent.agentId, text, precedingContext)
                    if (!sent) {
                        Log.w(TAG, "[${agent.agentId}] Failed to send group message")
                        continue
                    }

                    // Wait for reply to complete (streaming state becomes false)
                    startTimeoutTimer(agent.agentId)
                    waitForReplyComplete(agent.agentId)
                    cancelTimeoutTimer()

                    // Collect the reply text for preceding context
                    val lastReply = chatRepository.groupMessages.value
                        .lastOrNull { it.agentId == agent.agentId && !it.isUser && it.messageType == MessageType.TEXT && it.isComplete }
                    if (lastReply != null && lastReply.text.isNotBlank()) {
                        precedingReplies.add(agent.agentId to lastReply.text)
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Group send failed: ${e.message}", e)
            } finally {
                _activeAgentId.value = null
                _isSending.value = false
            }
        }
    }

    /**
     * Suspend until a specific agent's group streaming state becomes false.
     */
    private suspend fun waitForReplyComplete(agentId: String) {
        // Wait for streaming to start (within 10 seconds)
        var waitedMs = 0L
        while (waitedMs < 10_000) {
            val isStreaming = chatRepository.groupStreamingStates.value[agentId] ?: false
            if (isStreaming) break
            delay(100)
            waitedMs += 100
        }

        // Now wait for streaming to end
        chatRepository.groupStreamingStates.first { states ->
            val streaming = states[agentId] ?: false
            !streaming
        }
    }

    /**
     * Start a new group conversation.
     */
    fun newConversation() {
        viewModelScope.launch {
            val wsUrl = settingsRepository.wsUrlFlow.first()
            chatRepository.newGroupConversation(wsUrl)
            intentDetector.resetSession()
        }
    }

    /**
     * Reconnect all group agents with a new URL.
     */
    fun reconnectWithUrl(newUrl: String) {
        viewModelScope.launch {
            settingsRepository.setWsUrl(newUrl)
            chatRepository.disconnectAllGroupAgents()
            chatRepository.connectAllGroupAgents(newUrl)
        }
    }

    /**
     * Reconnect group agents only if they are disconnected.
     * Called from lifecycle when the Activity returns to foreground.
     * Since connections are now kept alive in background, this is just a safety net.
     */
    fun reconnectIfNeeded() {
        viewModelScope.launch {
            val wsUrl = settingsRepository.wsUrlFlow.first()
            val states = chatRepository.groupConnectionStates.value
            val anyDisconnected = Agent.ALL.any { agent ->
                val state = states[agent.agentId]
                state == null || state == ConnectionState.DISCONNECTED
            }
            if (anyDisconnected) {
                Log.d(TAG, "reconnectIfNeeded: some group agents disconnected, reconnecting all")
                chatRepository.connectAllGroupAgents(wsUrl)
            }
        }
    }

    fun disconnectAll() {
        chatRepository.disconnectAllGroupAgents()
    }

    fun reconnectAll() {
        viewModelScope.launch {
            val wsUrl = settingsRepository.wsUrlFlow.first()
            chatRepository.connectAllGroupAgents(wsUrl)
        }
    }

    private fun startTimeoutTimer(agentId: String) {
        cancelTimeoutTimer()
        timeoutJob = viewModelScope.launch {
            delay(REPLY_TIMEOUT_MS)
            Log.w(TAG, "[$agentId] Reply timed out after ${REPLY_TIMEOUT_MS / 1000}s")
        }
    }

    private fun cancelTimeoutTimer() {
        timeoutJob?.cancel()
        timeoutJob = null
    }

    override fun onCleared() {
        super.onCleared()
        // Do NOT disconnect here — connections are managed at the application/service level
        // to survive Activity lifecycle changes (background/foreground transitions).
    }
}

package com.example.pet_android.ui.chat

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.pet_android.data.model.Agent
import com.example.pet_android.data.model.ChatMessage
import com.example.pet_android.data.model.ConnectionState
import com.example.pet_android.data.model.MessageType
import com.example.pet_android.PetApplication
import com.example.pet_android.data.repository.ChatRepository
import com.example.pet_android.data.repository.SettingsRepository
import com.example.pet_android.notification.ChatNotificationHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * ViewModel for the main chat screen.
 * Manages agent selection, message sending, and stream state.
 */
class ChatViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        private const val TAG = "ChatViewModel"
        private const val REPLY_TIMEOUT_MS = 300_000L // 5 minutes
    }

    val settingsRepository = PetApplication.settingsRepository ?: SettingsRepository(application)
    val historyRepository = PetApplication.historyRepository
    val chatRepository = PetApplication.chatRepository ?: ChatRepository(settingsRepository, historyRepository)

    // --- Current selected agent ---
    private val _currentAgentId = MutableStateFlow(Agent.DEFAULT.agentId)
    val currentAgentId: StateFlow<String> = _currentAgentId.asStateFlow()

    // --- Connection states for all agents ---
    val connectionStates: StateFlow<Map<String, ConnectionState>> = chatRepository.connectionStates

    // --- Messages for the current agent ---
    val messages: StateFlow<List<ChatMessage>> = combine(
        _currentAgentId,
        chatRepository.agentMessages
    ) { agentId, allMessages ->
        allMessages[agentId] ?: emptyList()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    // --- Per-agent message flows (cached) ---
    // Each agent gets its own StateFlow, so its LazyColumn stays stable when
    // composed inside HorizontalPager. This enables true "tab-switch" feel:
    // no item re-measurement, no scroll reposition on switch.
    private val agentMessageFlows = mutableMapOf<String, StateFlow<List<ChatMessage>>>()

    /**
     * Returns a StateFlow of messages scoped to a specific agent. The flow is
     * cached, so calling this multiple times for the same agent returns the
     * same instance. Used by ChatScreen's HorizontalPager to keep each agent's
     * LazyColumn in composition simultaneously.
     */
    fun messagesFor(agentId: String): StateFlow<List<ChatMessage>> {
        return agentMessageFlows.getOrPut(agentId) {
            chatRepository.agentMessages
                .map { it[agentId] ?: emptyList() }
                .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
        }
    }

    /**
     * Whether a specific agent is currently streaming a reply.
     */
    fun isStreamingFor(agentId: String): Boolean {
        return chatRepository.streamingStates.value[agentId] ?: false
    }

    // --- Streaming states ---
    val streamingStates: StateFlow<Map<String, Boolean>> = chatRepository.streamingStates

    /** Whether the current agent is streaming a reply. */
    val isStreaming: StateFlow<Boolean> = combine(
        _currentAgentId,
        chatRepository.streamingStates
    ) { agentId, states ->
        states[agentId] ?: false
    }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    // --- Batch upload state ---
    private val _batchUploadProgress = MutableStateFlow<String?>(null)
    val batchUploadProgress: StateFlow<String?> = _batchUploadProgress.asStateFlow()

    private val _isBatchUploading = MutableStateFlow(false)
    val isBatchUploading: StateFlow<Boolean> = _isBatchUploading.asStateFlow()

    // --- Pending images (selected but not yet sent) ---
    private val _pendingImageUris = MutableStateFlow<List<Uri>>(emptyList())
    val pendingImageUris: StateFlow<List<Uri>> = _pendingImageUris.asStateFlow()

    // --- Reply timeout tracking ---
    private var timeoutJob: Job? = null

    init {
        // Connect the default agent on startup
        viewModelScope.launch {
            val wsUrl = settingsRepository.wsUrlFlow.first()
            chatRepository.connectAgent(Agent.DEFAULT.agentId, wsUrl)
            Log.d(TAG, "Default agent ${Agent.DEFAULT.agentId} connected")
        }

        // Monitor streaming state for timeout detection
        viewModelScope.launch {
            streamingStates.collect { states ->
                val currentAgent = _currentAgentId.value
                val streaming = states[currentAgent] ?: false
                if (streaming) {
                    startTimeoutTimer(currentAgent)
                } else {
                    cancelTimeoutTimer()
                }
            }
        }
    }

    /**
     * Switch to a different agent. Connects if not already connected.
     * Also clears any pending notifications for this agent (user is now reading them).
     */
    fun selectAgent(agentId: String) {
        _currentAgentId.value = agentId

        // Clear notifications for this agent — user is now viewing this chat
        ChatNotificationHelper.clearForAgent(getApplication(), agentId)

        // Connect if not already connected
        val currentState = connectionStates.value[agentId]
        if (currentState == null || currentState == ConnectionState.DISCONNECTED) {
            viewModelScope.launch {
                val wsUrl = settingsRepository.wsUrlFlow.first()
                chatRepository.connectAgent(agentId, wsUrl)
            }
        }
    }

    /**
     * Send a text message to the current agent.
     */
    fun sendMessage(text: String) {
        val agentId = _currentAgentId.value
        val sent = chatRepository.sendMessage(agentId, text)
        if (sent) {
            startTimeoutTimer(agentId)
        }
    }

    /**
     * Send an image message to the current agent.
     * Reads the original image from the content URI, then uploads
     * via HTTP and notifies the server via WebSocket.
     *
     * @param uri Content URI of the selected image.
     * @param text Optional accompanying text.
     */
    fun sendImageMessage(uri: Uri, text: String = "") {
        val agentId = _currentAgentId.value
        viewModelScope.launch {
            try {
                val (imageBytes, mimeType) = withContext(Dispatchers.IO) {
                    readImageBytes(uri)
                } ?: run {
                    Log.e(TAG, "Failed to read image")
                    return@launch
                }
                val sent = withContext(Dispatchers.IO) {
                    chatRepository.sendImageMessage(
                        agentId = agentId,
                        imageUri = uri.toString(),
                        imageBytes = imageBytes,
                        mimeType = mimeType,
                        text = text
                    )
                }
                if (sent) {
                    startTimeoutTimer(agentId)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to send image", e)
            }
        }
    }

    /**
     * Add images to the pending list (selected but not yet sent).
     * Images will be displayed as thumbnails above the input bar.
     */
    fun addPendingImages(uris: List<Uri>) {
        if (uris.isEmpty()) return
        _pendingImageUris.value = _pendingImageUris.value + uris
    }

    /**
     * Remove a single image from the pending list.
     */
    fun removePendingImage(uri: Uri) {
        _pendingImageUris.value = _pendingImageUris.value.filter { it != uri }
    }

    /**
     * Clear all pending images.
     */
    fun clearPendingImages() {
        _pendingImageUris.value = emptyList()
    }

    /**
     * Send pending images (with optional text) to the current agent.
     * This is the main entry point for the "image + text" combined send.
     *
     * @param text Optional accompanying text from the user.
     */
    fun sendPendingImagesWithText(text: String = "") {
        val uris = _pendingImageUris.value
        if (uris.isEmpty()) return

        // Clear pending images immediately
        _pendingImageUris.value = emptyList()

        // Single image path
        if (uris.size == 1) {
            sendImageMessage(uris.first(), text)
            return
        }

        // Multiple images: use HTTP batch upload
        val agentId = _currentAgentId.value
        _isBatchUploading.value = true
        _batchUploadProgress.value = "准备发送 ${uris.size} 张图片..."

        viewModelScope.launch {
            try {
                val imageEntries = mutableListOf<Triple<String, ByteArray, String>>()
                var failedCount = 0

                // Read all original images on IO thread
                for ((index, uri) in uris.withIndex()) {
                    _batchUploadProgress.value = "读取中 ${index + 1}/${uris.size}"
                    try {
                        val result = withContext(Dispatchers.IO) {
                            readImageBytes(uri)
                        }
                        if (result != null) {
                            imageEntries.add(Triple(uri.toString(), result.first, result.second))
                        } else {
                            failedCount++
                            Log.e(TAG, "Failed to read image ${index + 1}")
                        }
                    } catch (e: Exception) {
                        failedCount++
                        Log.e(TAG, "Failed to read image ${index + 1}", e)
                    }
                }

                if (imageEntries.isNotEmpty()) {
                    _batchUploadProgress.value = "上传中 0/${imageEntries.size}"
                    val sent = withContext(Dispatchers.IO) {
                        chatRepository.sendImageBatchMessage(
                            agentId = agentId,
                            imageEntries = imageEntries,
                            text = text,
                            onProgress = { sentCount, total ->
                                _batchUploadProgress.value = "上传中 $sentCount/$total"
                            }
                        )
                    }
                    if (sent) {
                        startTimeoutTimer(agentId)
                    }
                }

                if (failedCount > 0) {
                    _batchUploadProgress.value = "${failedCount} 张图片发送失败"
                    kotlinx.coroutines.delay(2000)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to send image batch", e)
                _batchUploadProgress.value = "图片发送失败"
                kotlinx.coroutines.delay(2000)
            } finally {
                _isBatchUploading.value = false
                _batchUploadProgress.value = null
            }
        }
    }

    /**
     * Send multiple images to the current agent using HTTP upload (legacy, kept for compatibility).
     * Now redirects to addPendingImages for the new flow.
     *
     * @param uris List of content URIs of the selected images.
     */
    fun sendImageMessages(uris: List<Uri>) {
        addPendingImages(uris)
    }

    /**
     * Read the original image bytes from a content URI without any compression.
     * Returns a Pair of (imageBytes, mimeType), or null on failure.
     */
    private fun readImageBytes(uri: Uri): Pair<ByteArray, String>? {
        return try {
            val context = getApplication<Application>()
            val mimeType = context.contentResolver.getType(uri) ?: "image/jpeg"
            val inputStream = context.contentResolver.openInputStream(uri) ?: return null
            val bytes = inputStream.readBytes()
            inputStream.close()
            Pair(bytes, mimeType)
        } catch (e: Exception) {
            Log.e(TAG, "Image read failed", e)
            null
        }
    }

    /**
     * Start a new conversation with the current agent.
     */
    fun newConversation() {
        val agentId = _currentAgentId.value
        viewModelScope.launch {
            val wsUrl = settingsRepository.wsUrlFlow.first()
            chatRepository.newConversation(agentId, wsUrl)
        }
    }

    /**
     * Reconnect all agents with a new WebSocket URL.
     */
    fun reconnectAllWithUrl(newUrl: String) {
        viewModelScope.launch {
            settingsRepository.setWsUrl(newUrl)
            val connectedAgents = chatRepository.connectionStates.value.keys.toList()
            chatRepository.disconnectAll()
            connectedAgents.forEach { agentId ->
                chatRepository.connectAgent(agentId, newUrl)
            }
        }
    }

    /**
     * Reconnect agents only if they are disconnected.
     * Called from lifecycle when the Activity returns to foreground.
     * Since connections are now kept alive in background, this is just a safety net
     * for cases where the server dropped the connection.
     */
    fun reconnectIfNeeded() {
        viewModelScope.launch {
            val wsUrl = settingsRepository.wsUrlFlow.first()
            val states = chatRepository.connectionStates.value

            // Ensure at least the current agent is connected
            val currentState = states[_currentAgentId.value]
            if (currentState == null || currentState == ConnectionState.DISCONNECTED) {
                Log.d(TAG, "reconnectIfNeeded: current agent ${_currentAgentId.value} is disconnected, reconnecting")
                chatRepository.connectAgent(_currentAgentId.value, wsUrl)
            }

            // Reconnect any other agents that were previously connected but dropped
            states.forEach { (agentId, state) ->
                if (state == ConnectionState.DISCONNECTED && agentId != _currentAgentId.value) {
                    Log.d(TAG, "reconnectIfNeeded: agent $agentId is disconnected, reconnecting")
                    chatRepository.connectAgent(agentId, wsUrl)
                }
            }
        }
    }

    /**
     * Disconnect all agents (called from lifecycle).
     */
    fun disconnectAll() {
        chatRepository.disconnectAll()
    }

    /**
     * Reconnect all previously connected agents (called from lifecycle).
     */
    fun reconnectAll() {
        viewModelScope.launch {
            val wsUrl = settingsRepository.wsUrlFlow.first()
            val agents = chatRepository.connectionStates.value.keys.toList()
            if (agents.isEmpty()) {
                // At minimum, connect the current agent
                chatRepository.connectAgent(_currentAgentId.value, wsUrl)
            } else {
                agents.forEach { agentId ->
                    chatRepository.connectAgent(agentId, wsUrl)
                }
            }
        }
    }

    /**
     * Update the user's location for weather push.
     * Sends the location to all connected WebSocket sessions and caches it for reconnects.
     */
    fun updateLocation(latitude: Double, longitude: Double, city: String?) {
        chatRepository.updateLocation(latitude, longitude, city)
    }

    private fun startTimeoutTimer(agentId: String) {
        cancelTimeoutTimer()
        timeoutJob = viewModelScope.launch {
            delay(REPLY_TIMEOUT_MS)
            // Check if still streaming
            val stillStreaming = streamingStates.value[agentId] ?: false
            if (stillStreaming) {
                Log.w(TAG, "[$agentId] Reply timed out after ${REPLY_TIMEOUT_MS / 1000}s")
                // Add timeout error message
                val errorMsg = ChatMessage(
                    agentId = agentId,
                    text = "Reply timed out after ${REPLY_TIMEOUT_MS / 1000} seconds. The agent may be busy.",
                    isUser = false,
                    messageType = MessageType.ERROR,
                    isComplete = true
                )
                val current = chatRepository.agentMessages.value[agentId] ?: emptyList()
                // We need to access the mutable state — use a workaround via the repo
                // For simplicity, emit through the error handling path
            }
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

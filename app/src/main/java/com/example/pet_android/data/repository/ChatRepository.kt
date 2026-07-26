package com.example.pet_android.data.repository

import android.util.Log
import com.example.pet_android.PetApplication
import com.example.pet_android.data.model.Agent
import com.example.pet_android.data.model.AgentFile
import com.example.pet_android.data.model.ChatMessage
import com.example.pet_android.data.model.ChatMode
import com.example.pet_android.data.model.ConnectionState
import com.example.pet_android.data.model.MessageType
import com.example.pet_android.data.model.WsIncomingMessage
import com.example.pet_android.notification.ChatNotificationHelper
import com.example.pet_android.data.network.ImageUploadService
import com.example.pet_android.data.websocket.ChatWebSocket
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * Manages multiple WebSocket connections (solo + group per agent) and aggregates
 * chat messages for each agent into observable state.
 */
class ChatRepository(
    private val settingsRepository: SettingsRepository,
    private val historyRepository: ChatHistoryRepository? = null
) {
    companion object {
        private const val TAG = "ChatRepository"
        private const val CONNECTION_ERROR_DEDUP_WINDOW_MS = 60_000L // 1 minute
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Per-agent current conversation ID for history persistence. */
    private val currentConversationIds = mutableMapOf<String, String>()

    /** HTTP image upload service — avoids sending large base64 over WebSocket. */
    private val imageUploadService = ImageUploadService()

    /**
     * Unique device identifier used to generate per-device userIds.
     * Ensures multiple phones connecting to the same agent get distinct sessions.
     */
    private val deviceId: String = runBlocking { settingsRepository.getOrCreateDeviceId() }

    /** Cached family profile loaded at init time. Updated when settings change. */
    private var familyRole: String
    private var familyDisplayName: String

    /** Cached location data for weather push. Updated via updateLocation(). */
    private var cachedLatitude: Double? = null
    private var cachedLongitude: Double? = null
    private var cachedCity: String? = null

    /** Cached weather push time from settings. */
    private var cachedWeatherPushTime: String? = null

    init {
        // Load family profile synchronously to ensure it's available before connectAgent()
        val (role, name) = runBlocking { settingsRepository.getFamilyProfile() }
        familyRole = role
        familyDisplayName = name
        val pushTime = runBlocking { settingsRepository.weatherPushTimeFlow.first() }
        cachedWeatherPushTime = pushTime.ifBlank { null }
        Log.d(TAG, "Family profile loaded: role=$familyRole, displayName=$familyDisplayName, weatherPushTime=$cachedWeatherPushTime")
    }

    /**
     * Reload family profile from settings. Call this when settings are changed.
     */
    fun reloadFamilyProfile() {
        scope.launch {
            val (role, name) = settingsRepository.getFamilyProfile()
            familyRole = role
            familyDisplayName = name
            val pushTime = settingsRepository.weatherPushTimeFlow.first()
            cachedWeatherPushTime = pushTime.ifBlank { null }
            Log.d(TAG, "Family profile reloaded: role=$familyRole, displayName=$familyDisplayName, weatherPushTime=$cachedWeatherPushTime")
        }
    }

    /**
     * Send an update_settings message to all connected WebSocket sessions.
     * This allows settings changes (familyRole, displayName, weatherPushTime)
     * to take effect immediately without requiring a reconnection.
     */
    fun sendSettingsUpdate() {
        val role = familyRole.ifBlank { null }
        val name = familyDisplayName.ifBlank { null }
        val pushTime = cachedWeatherPushTime
        Log.d(TAG, "Sending settings update to all connections: role=$role, displayName=$name, weatherPushTime=$pushTime")

        // Update all solo connections
        for ((agentId, ws) in soloConnections) {
            ws.updateCachedSettings(role, name, pushTime)
            ws.sendSettingsUpdate(role, name, pushTime)
        }
        // Update all group connections
        for ((agentId, ws) in groupConnections) {
            ws.updateCachedSettings(role, name, pushTime)
            ws.sendSettingsUpdate(role, name, pushTime)
        }
    }

    // ─── Solo connections (single chat) ───────────────────────────────────

    /** Per-agent solo WebSocket instances. */
    private val soloConnections = mutableMapOf<String, ChatWebSocket>()

    /** Per-agent solo userId. */
    private val soloUserIds = mutableMapOf<String, String>()

    /** Per-agent solo connection state. */
    private val _connectionStates = MutableStateFlow<Map<String, ConnectionState>>(emptyMap())
    val connectionStates: StateFlow<Map<String, ConnectionState>> = _connectionStates.asStateFlow()

    /** Per-agent solo message lists. */
    private val _agentMessages = MutableStateFlow<Map<String, List<ChatMessage>>>(emptyMap())
    val agentMessages: StateFlow<Map<String, List<ChatMessage>>> = _agentMessages.asStateFlow()

    /** Per-agent solo streaming state. */
    private val _streamingStates = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val streamingStates: StateFlow<Map<String, Boolean>> = _streamingStates.asStateFlow()

    private val soloStreamingMessageIds = mutableMapOf<String, String>()

    /**
     * Dedup guard: tracks the last final reply text per agent to prevent
     * duplicate messages caused by server-side race conditions (e.g.
     * outbound.sendText arriving after the deliver callback).
     */
    private data class LastReplyInfo(val text: String, val timestamp: Long)
    private val lastSoloReplyInfo = mutableMapOf<String, LastReplyInfo>()

    /**
     * Tracks the last connection error timestamp per agent to suppress
     * repeated "Connection failed" / "Unable to connect" messages in the UI.
     * Only one connection error message is shown per agent within the dedup window.
     */
    private val lastConnectionErrorTimestamp = mutableMapOf<String, Long>()

    /** HTTP base URL derived from the WebSocket URL, used to resolve relative media paths. */
    private var httpBaseUrl: String = "http://localhost:8767"

    // ─── Group connections (group chat) ───────────────────────────────────

    /** Per-agent group WebSocket instances. */
    private val groupConnections = mutableMapOf<String, ChatWebSocket>()

    /** Per-agent group userId. */
    private val groupUserIds = mutableMapOf<String, String>()

    /** Per-agent group connection state. */
    private val _groupConnectionStates = MutableStateFlow<Map<String, ConnectionState>>(emptyMap())
    val groupConnectionStates: StateFlow<Map<String, ConnectionState>> = _groupConnectionStates.asStateFlow()

    /** Shared group message list (all agents' messages in one timeline). */
    private val _groupMessages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val groupMessages: StateFlow<List<ChatMessage>> = _groupMessages.asStateFlow()

    /** Per-agent group streaming state. */
    private val _groupStreamingStates = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val groupStreamingStates: StateFlow<Map<String, Boolean>> = _groupStreamingStates.asStateFlow()

    private val groupStreamingMessageIds = mutableMapOf<String, String>()

    // ─── Cron jobs snapshot ───────────────────────────────────────────────

    /**
     * Latest cron jobs snapshot returned by the server. Null means
     * "not yet fetched". Shared across all agents — the list is global.
     */
    private val _cronJobsSnapshot = MutableStateFlow<WsIncomingMessage.CronJobsReply?>(null)
    val cronJobsSnapshot: StateFlow<WsIncomingMessage.CronJobsReply?> = _cronJobsSnapshot.asStateFlow()

    /** Loading flag for the cron jobs list. */
    private val _cronJobsLoading = MutableStateFlow(false)
    val cronJobsLoading: StateFlow<Boolean> = _cronJobsLoading.asStateFlow()

    /**
     * Request the current list of scheduled cron jobs via any available
     * authenticated WebSocket connection. Results are emitted into
     * [cronJobsSnapshot]. Returns true if a request was sent.
     */
    fun requestCronJobs(): Boolean {
        val ws = pickAuthenticatedWebSocket()
        if (ws == null) {
            Log.w(TAG, "requestCronJobs: no authenticated WebSocket available")
            return false
        }
        _cronJobsLoading.value = true
        val sent = ws.sendListCronJobs()
        if (!sent) {
            _cronJobsLoading.value = false
        }
        return sent
    }

    /**
     * Pick any authenticated WebSocket (prefer solo). The cron list is a
     * global server-side state, so any connection works.
     */
    private fun pickAuthenticatedWebSocket(): ChatWebSocket? {
        val soloAuthed = soloConnections.values.firstOrNull {
            it.connectionState.value == ConnectionState.AUTHENTICATED
        }
        if (soloAuthed != null) return soloAuthed
        return groupConnections.values.firstOrNull {
            it.connectionState.value == ConnectionState.AUTHENTICATED
        }
    }

    // ─── External message injection (for JPush outbound persistence) ─────

    /**
     * Inject a message into the in-memory message list for a given agent.
     * Called by PushMessageReceiver when an outbound_reply JPush notification
     * arrives while the app process is alive but WebSocket is disconnected.
     * The message is NOT persisted here (caller is responsible for Room writes).
     */
    fun injectOutboundMessage(agentId: String, message: ChatMessage) {
        val current = _agentMessages.value[agentId] ?: emptyList()
        _agentMessages.value = _agentMessages.value + (agentId to (current + message))
        Log.d(TAG, "[$agentId] Injected outbound message into memory: id=${message.id}, textLen=${message.text.length}")
    }

    // ─── Solo connection API ──────────────────────────────────────────────

    /**
     * Connect a specific agent's solo connection.
     */
    fun connectAgent(agentId: String, wsUrl: String) {
        // Derive HTTP base URL from WebSocket URL (ws://host:port/ws -> http://host:port)
        updateHttpBaseUrl(wsUrl)

        if (soloConnections.containsKey(agentId)) {
            Log.d(TAG, "Agent $agentId solo already connected, disconnecting first")
            disconnectAgent(agentId)
        }

        val userId = soloUserIds.getOrPut(agentId) { "$agentId-solo-$deviceId" }
        val ws = ChatWebSocket(agentId)
        soloConnections[agentId] = ws

        if (_agentMessages.value[agentId] == null) {
            _agentMessages.value = _agentMessages.value + (agentId to emptyList())
        }

        // Restore messages from local Room database if the in-memory list is empty.
        // This handles the case where the app is reopened (e.g. from push notification)
        // and the ViewModel was recreated with an empty message list.
        if ((_agentMessages.value[agentId] ?: emptyList()).isEmpty() && historyRepository != null) {
            scope.launch {
                try {
                    val result = historyRepository.loadLatestConversationMessages(agentId)
                    if (result != null) {
                        val (convId, messages) = result
                        // Only restore if still empty (avoid race with incoming messages)
                        if ((_agentMessages.value[agentId] ?: emptyList()).isEmpty()) {
                            _agentMessages.value = _agentMessages.value + (agentId to messages)
                            currentConversationIds[agentId] = convId
                            Log.d(TAG, "[$agentId] Restored ${messages.size} messages from history (convId=$convId)")
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "[$agentId] Failed to restore messages from history", e)
                }
            }
        }

        // Collect events for solo connection
        scope.launch { ws.connectionState.collect { state -> _connectionStates.value = _connectionStates.value + (agentId to state) } }
        scope.launch { ws.authSuccessFlow.collect { Log.d(TAG, "[$agentId-solo] Auth success") } }
        scope.launch { ws.streamDeltaFlow.collect { delta -> handleSoloStreamDelta(agentId, delta) } }
        scope.launch { ws.replyFlow.collect { reply -> handleSoloReply(agentId, reply) } }
        scope.launch { ws.replyEndFlow.collect { handleSoloReplyEnd(agentId) } }
        scope.launch { ws.streamBlockFlow.collect { block -> handleSoloStreamBlock(agentId, block) } }
        scope.launch { ws.toolStatusFlow.collect { status -> handleSoloToolStatus(agentId, status) } }
        scope.launch { ws.errorFlow.collect { error -> handleSoloError(agentId, error) } }
        scope.launch { ws.imageReplyFlow.collect { reply -> handleSoloImageReply(agentId, reply) } }
        scope.launch { ws.imagesReplyFlow.collect { reply -> handleSoloImagesReply(agentId, reply) } }
        scope.launch { ws.fileReplyFlow.collect { reply -> handleSoloFileReply(agentId, reply) } }
        scope.launch { ws.filesReplyFlow.collect { reply -> handleSoloFilesReply(agentId, reply) } }
        scope.launch { ws.cronJobsReplyFlow.collect { reply -> handleCronJobsReply(reply) } }

        ws.connect(wsUrl, SettingsRepository.DEFAULT_API_TOKEN, userId,
            familyRole.ifBlank { null }, familyDisplayName.ifBlank { null },
            cachedLatitude, cachedLongitude, cachedCity, cachedWeatherPushTime)
    }

    fun disconnectAgent(agentId: String) {
        soloConnections[agentId]?.disconnect()
        soloConnections.remove(agentId)
        _connectionStates.value = _connectionStates.value + (agentId to ConnectionState.DISCONNECTED)
    }

    fun disconnectAll() {
        soloConnections.keys.toList().forEach { disconnectAgent(it) }
        groupConnections.keys.toList().forEach { disconnectGroupAgent(it) }
    }

    fun sendMessage(agentId: String, text: String): Boolean {
        val ws = soloConnections[agentId] ?: return false
        val userMsg = ChatMessage(agentId = agentId, text = text, isUser = true, messageType = MessageType.TEXT, mode = ChatMode.SOLO)
        appendSoloMessage(agentId, userMsg)
        soloStreamingMessageIds.remove(agentId)
        _streamingStates.value = _streamingStates.value + (agentId to true)
        return ws.sendMessage(text)
    }

    /**
     * Send a single image message to the agent's solo connection via HTTP upload.
     * Uploads the original image via HTTP, then notifies the server via WebSocket.
     * @param imageUri Local content URI string for local preview.
     * @param imageBytes Original image bytes to upload.
     * @param mimeType The MIME type of the image (e.g. "image/jpeg", "image/png").
     * @param text Optional accompanying text.
     */
    fun sendImageMessage(agentId: String, imageUri: String, imageBytes: ByteArray, mimeType: String = "image/jpeg", text: String = ""): Boolean {
        val ws = soloConnections[agentId] ?: return false
        val displayText = text.ifBlank { "[Image]" }
        val userMsg = ChatMessage(
            agentId = agentId, text = displayText, isUser = true,
            messageType = MessageType.TEXT, mode = ChatMode.SOLO,
            imageUri = imageUri
        )
        appendSoloMessage(agentId, userMsg)
        soloStreamingMessageIds.remove(agentId)
        _streamingStates.value = _streamingStates.value + (agentId to true)

        // Upload image via HTTP
        val batchId = "single-${System.currentTimeMillis()}"
        val userId = soloUserIds[agentId] ?: return false
        val ext = if (mimeType.contains("png")) "png" else "jpg"
        val filename = "img_${System.currentTimeMillis()}.$ext"

        val result = imageUploadService.uploadImage(
            httpBaseUrl = httpBaseUrl,
            token = SettingsRepository.DEFAULT_API_TOKEN,
            userId = userId,
            batchId = batchId,
            imageBytes = imageBytes,
            mimeType = mimeType,
            filename = filename
        )

        if (result.success) {
            Log.d(TAG, "[$agentId] HTTP uploaded single image: ${result.filename} (${result.fileSize} bytes)")
            // Notify server via WebSocket to dispatch to Agent
            ws.sendImageBatchUploaded(1, batchId, text)
            return true
        } else {
            Log.e(TAG, "[$agentId] Failed to upload single image: ${result.error}")
            return false
        }
    }

    /**
     * Send a batch of images to the agent's solo connection via HTTP upload.
     * Uses HTTP multipart upload for each image, then notifies the server
     * via WebSocket to dispatch the batch to the Agent.
     *
     * @param imageEntries List of triples (localUri, originalImageBytes, mimeType).
     * @param text Optional accompanying text.
     * @param onProgress Called with (sentCount, total) after each image is uploaded.
     * @return true if the batch was initiated successfully.
     */
    fun sendImageBatchMessage(
        agentId: String,
        imageEntries: List<Triple<String, ByteArray, String>>,
        text: String = "",
        onProgress: ((Int, Int) -> Unit)? = null
    ): Boolean {
        val ws = soloConnections[agentId] ?: return false
        val count = imageEntries.size

        // Add a summary user message bubble with all image thumbnails
        val displayText = text.ifBlank { "已发送 ${count} 张图片" }
        val uris = imageEntries.map { it.first }
        val userMsg = ChatMessage(
            agentId = agentId,
            text = displayText,
            isUser = true,
            messageType = MessageType.IMAGE_BATCH,
            mode = ChatMode.SOLO,
            imageUris = uris
        )
        appendSoloMessage(agentId, userMsg)

        soloStreamingMessageIds.remove(agentId)
        _streamingStates.value = _streamingStates.value + (agentId to true)

        // Generate a batch ID for this upload
        val batchId = "batch-${System.currentTimeMillis()}-${(Math.random() * 10000).toInt()}"
        val userId = soloUserIds[agentId] ?: return false

        // Upload each image via HTTP
        var sentCount = 0
        for ((index, entry) in imageEntries.withIndex()) {
            val (_, imageBytes, mimeType) = entry
            val ext = if (mimeType.contains("png")) "png" else "jpg"
            val filename = "img_${System.currentTimeMillis()}_${index}.$ext"

            val result = imageUploadService.uploadImage(
                httpBaseUrl = httpBaseUrl,
                token = SettingsRepository.DEFAULT_API_TOKEN,
                userId = userId,
                batchId = batchId,
                imageBytes = imageBytes,
                mimeType = mimeType,
                filename = filename
            )

            if (result.success) {
                sentCount++
                onProgress?.invoke(sentCount, count)
                Log.d(TAG, "[$agentId] HTTP uploaded image $sentCount/$count: ${result.filename} (${result.fileSize} bytes)")
            } else {
                Log.w(TAG, "[$agentId] Failed to upload image ${index + 1}/$count: ${result.error}")
            }
        }

        // Notify server via WebSocket that images are uploaded and ready
        if (sentCount > 0) {
            ws.sendImageBatchUploaded(sentCount, batchId, text)
        }

        val failedCount = count - sentCount
        if (failedCount > 0) {
            Log.w(TAG, "[$agentId] Batch completed with $failedCount failures out of $count")
        }

        return sentCount > 0
    }

    fun newConversation(agentId: String, wsUrl: String) {
        // Reset conversation ID so next message starts a new conversation in history
        currentConversationIds.remove(agentId)

        // Clear local UI state
        _agentMessages.value = _agentMessages.value + (agentId to emptyList())
        soloStreamingMessageIds.remove(agentId)
        _streamingStates.value = _streamingStates.value + (agentId to false)

        // Send new_conversation signal to server to reset the session transcript.
        // userId stays the same (e.g. "kasumi-solo") so the binding rule keeps matching.
        val ws = soloConnections[agentId]
        if (ws != null) {
            val sent = ws.sendNewConversation()
            if (sent) {
                Log.d(TAG, "[$agentId] New conversation requested via WebSocket signal")
            } else {
                // Connection not ready — reconnect and retry
                Log.w(TAG, "[$agentId] Cannot send new_conversation, reconnecting...")
                disconnectAgent(agentId)
                connectAgent(agentId, wsUrl)
            }
        } else {
            // No existing connection — just connect fresh
            Log.d(TAG, "[$agentId] No existing connection, connecting fresh")
            connectAgent(agentId, wsUrl)
        }
    }

    // ─── Group connection API ─────────────────────────────────────────────

    /**
     * Connect a specific agent's group connection.
     */
    fun connectGroupAgent(agentId: String, wsUrl: String) {
        if (groupConnections.containsKey(agentId)) {
            Log.d(TAG, "Agent $agentId group already connected, disconnecting first")
            disconnectGroupAgent(agentId)
        }

        val userId = groupUserIds.getOrPut(agentId) { "$agentId-group-$deviceId" }
        val ws = ChatWebSocket(agentId)
        groupConnections[agentId] = ws

        // Collect events for group connection
        scope.launch { ws.connectionState.collect { state -> _groupConnectionStates.value = _groupConnectionStates.value + (agentId to state) } }
        scope.launch { ws.authSuccessFlow.collect { Log.d(TAG, "[$agentId-group] Auth success") } }
        scope.launch { ws.streamDeltaFlow.collect { delta -> handleGroupStreamDelta(agentId, delta) } }
        scope.launch { ws.replyFlow.collect { reply -> handleGroupReply(agentId, reply) } }
        scope.launch { ws.replyEndFlow.collect { handleGroupReplyEnd(agentId) } }
        scope.launch { ws.streamBlockFlow.collect { block -> handleGroupStreamBlock(agentId, block) } }
        scope.launch { ws.toolStatusFlow.collect { status -> handleGroupToolStatus(agentId, status) } }
        scope.launch { ws.errorFlow.collect { error -> handleGroupError(agentId, error) } }
        scope.launch { ws.imageReplyFlow.collect { reply -> handleGroupImageReply(agentId, reply) } }
        scope.launch { ws.imagesReplyFlow.collect { reply -> handleGroupImagesReply(agentId, reply) } }
        scope.launch { ws.fileReplyFlow.collect { reply -> handleGroupFileReply(agentId, reply) } }
        scope.launch { ws.filesReplyFlow.collect { reply -> handleGroupFilesReply(agentId, reply) } }
        scope.launch { ws.cronJobsReplyFlow.collect { reply -> handleCronJobsReply(reply) } }

        ws.connect(wsUrl, SettingsRepository.DEFAULT_API_TOKEN, userId,
            familyRole.ifBlank { null }, familyDisplayName.ifBlank { null },
            cachedLatitude, cachedLongitude, cachedCity, cachedWeatherPushTime)
    }

    /**
     * Connect all agents' group connections.
     */
    fun connectAllGroupAgents(wsUrl: String) {
        Agent.ALL.forEach { agent -> connectGroupAgent(agent.agentId, wsUrl) }
    }

    fun disconnectGroupAgent(agentId: String) {
        groupConnections[agentId]?.disconnect()
        groupConnections.remove(agentId)
        _groupConnectionStates.value = _groupConnectionStates.value + (agentId to ConnectionState.DISCONNECTED)
    }

    fun disconnectAllGroupAgents() {
        groupConnections.keys.toList().forEach { disconnectGroupAgent(it) }
    }

    /**
     * Update the cached location and send it to all connected WebSocket sessions.
     * Called when the app obtains a fresh location fix.
     */
    fun updateLocation(latitude: Double, longitude: Double, city: String?) {
        cachedLatitude = latitude
        cachedLongitude = longitude
        cachedCity = city
        Log.d(TAG, "Location updated: lat=$latitude, lng=$longitude, city=$city")

        // Send location update to all connected solo sessions
        for ((agentId, ws) in soloConnections) {
            ws.updateCachedLocation(latitude, longitude, city)
            ws.sendLocationUpdate(latitude, longitude, city)
        }
        // Send location update to all connected group sessions
        for ((agentId, ws) in groupConnections) {
            ws.updateCachedLocation(latitude, longitude, city)
            ws.sendLocationUpdate(latitude, longitude, city)
        }
    }

    /**
     * Send a message to a specific agent's group connection with optional preceding context.
     * Used for sequential group chat where later agents see earlier agents' replies.
     *
     * @return true if the message was sent
     */
    fun sendGroupMessage(agentId: String, text: String, precedingContext: String = ""): Boolean {
        val ws = groupConnections[agentId] ?: return false

        val fullMessage = if (precedingContext.isNotBlank()) {
            "$text\n\n[以下是群聊中其他人刚才的回复，仅供参考]\n$precedingContext\n[以上是其他人的回复。请你也回复主人的消息]"
        } else {
            text
        }

        // Mark this agent as streaming in group
        groupStreamingMessageIds.remove(agentId)
        _groupStreamingStates.value = _groupStreamingStates.value + (agentId to true)

        Log.d(TAG, "[$agentId-group] Sending message: textLen=${text.length}, precedingCtxLen=${precedingContext.length}")
        return ws.sendMessage(fullMessage)
    }

    /**
     * Add user message to the group message list.
     */
    fun appendGroupUserMessage(text: String) {
        val userMsg = ChatMessage(
            agentId = "user",
            text = text,
            isUser = true,
            messageType = MessageType.TEXT,
            mode = ChatMode.GROUP
        )
        _groupMessages.value = _groupMessages.value + userMsg
    }

    /**
     * Clear group chat messages and reset all group connections.
     */
    fun newGroupConversation(wsUrl: String) {
        _groupMessages.value = emptyList()
        groupStreamingMessageIds.clear()
        _groupStreamingStates.value = emptyMap()

        // Send new_conversation signal to all group agents to reset session transcripts.
        // userId stays the same (e.g. "kasumi-group") so the binding rule keeps matching.
        Agent.ALL.forEach { agent ->
            val ws = groupConnections[agent.agentId]
            if (ws != null) {
                val sent = ws.sendNewConversation()
                if (sent) {
                    Log.d(TAG, "[${agent.agentId}-group] New conversation requested via WebSocket signal")
                } else {
                    Log.w(TAG, "[${agent.agentId}-group] Cannot send new_conversation, reconnecting...")
                    disconnectGroupAgent(agent.agentId)
                    connectGroupAgent(agent.agentId, wsUrl)
                }
            } else {
                connectGroupAgent(agent.agentId, wsUrl)
            }
        }
    }

    /**
     * Check if all group agents are authenticated.
     */
    fun areAllGroupAgentsAuthenticated(): Boolean {
        return Agent.ALL.all { agent ->
            _groupConnectionStates.value[agent.agentId] == ConnectionState.AUTHENTICATED
        }
    }

    /**
     * Check if any group agent is currently streaming.
     */
    fun isAnyGroupAgentStreaming(): Boolean {
        return _groupStreamingStates.value.any { it.value }
    }

    // ─── Solo message handling ────────────────────────────────────────────

    private fun handleSoloStreamDelta(agentId: String, delta: WsIncomingMessage.StreamDelta) {
        // Server sends accumulated full text in delta.text, not incremental fragments
        val msgId = soloStreamingMessageIds.getOrPut(agentId) { java.util.UUID.randomUUID().toString() }

        val currentMessages = _agentMessages.value[agentId] ?: emptyList()
        val existingIdx = currentMessages.indexOfLast { it.id == msgId }
        val streamMsg = ChatMessage(
            id = msgId, agentId = agentId, text = delta.text,
            isUser = false, messageType = MessageType.STREAM_DELTA, isComplete = false, mode = ChatMode.SOLO
        )
        val updatedMessages = if (existingIdx >= 0) {
            currentMessages.toMutableList().apply { set(existingIdx, streamMsg) }
        } else {
            currentMessages + streamMsg
        }
        _agentMessages.value = _agentMessages.value + (agentId to updatedMessages)
    }

    private fun handleSoloReply(agentId: String, reply: WsIncomingMessage.Reply) {
        if (reply.done) {
            // Dedup guard: skip if the same text was received very recently (within 10s)
            val now = System.currentTimeMillis()
            val lastInfo = lastSoloReplyInfo[agentId]
            if (lastInfo != null && lastInfo.text == reply.text && (now - lastInfo.timestamp) < 10_000) {
                Log.w(TAG, "[$agentId-solo] Duplicate final reply suppressed (same text within ${now - lastInfo.timestamp}ms), textLen=${reply.text.length}")
                return
            }
            lastSoloReplyInfo[agentId] = LastReplyInfo(reply.text, now)

            val msgId = soloStreamingMessageIds[agentId]
            Log.d(TAG, "[$agentId-solo] Final reply received: textLen=${reply.text.length}, streamingMsgId=$msgId")
            val currentMessages = _agentMessages.value[agentId] ?: emptyList()
            val finalMsg = ChatMessage(
                id = msgId ?: java.util.UUID.randomUUID().toString(), agentId = agentId,
                text = reply.text, isUser = false, messageType = MessageType.TEXT, isComplete = true, mode = ChatMode.SOLO
            )
            val updatedMessages = if (msgId != null) {
                val idx = currentMessages.indexOfLast { it.id == msgId }
                if (idx >= 0) currentMessages.toMutableList().apply { set(idx, finalMsg) }
                else currentMessages + finalMsg
            } else {
                currentMessages + finalMsg
            }
            _agentMessages.value = _agentMessages.value + (agentId to updatedMessages)

            // Persist final agent reply to history
            persistMessage(agentId, finalMsg)

            // Send local notification if app is in background
            notifyIfInBackground(agentId, reply.text)
        }
    }

    private fun handleSoloReplyEnd(agentId: String) {
        Log.d(TAG, "[$agentId-solo] Reply round ended")
        soloStreamingMessageIds.remove(agentId)
        _streamingStates.value = _streamingStates.value + (agentId to false)

        // Thinking messages are no longer shown in UI, skip collapsing.
    }

    private fun handleSoloStreamBlock(agentId: String, block: WsIncomingMessage.StreamBlock) {
        // Thinking/stream-block messages are hidden in UI — skip appending.
        Log.d(TAG, "[$agentId-solo] Stream block (hidden): ${block.text.take(80)}")
    }

    private fun handleSoloToolStatus(agentId: String, status: WsIncomingMessage.ToolStatus) {
        // Tool status messages are hidden in UI — skip appending.
        Log.d(TAG, "[$agentId-solo] Tool status (hidden): ${status.text.take(80)}")
    }

    private fun handleSoloError(agentId: String, error: WsIncomingMessage.Error) {
        // Suppress repeated connection error messages within the dedup window
        val isConnectionError = error.error.contains("Unable to connect") ||
                error.error.contains("Connection failed")
        if (isConnectionError) {
            val now = System.currentTimeMillis()
            val lastTs = lastConnectionErrorTimestamp[agentId]
            if (lastTs != null && (now - lastTs) < CONNECTION_ERROR_DEDUP_WINDOW_MS) {
                Log.d(TAG, "[$agentId] Suppressed duplicate connection error: ${error.error.take(60)}")
                return
            }
            lastConnectionErrorTimestamp[agentId] = now
        }
        appendSoloMessage(agentId, ChatMessage(agentId = agentId, text = error.error, isUser = false, messageType = MessageType.ERROR, isComplete = true, mode = ChatMode.SOLO))
        _streamingStates.value = _streamingStates.value + (agentId to false)
    }

    private fun handleSoloImageReply(agentId: String, reply: WsIncomingMessage.ImageReply) {
        Log.d(TAG, "[$agentId-solo] Image reply received: filename=${reply.filename}")
        val msg = ChatMessage(
            agentId = agentId,
            text = reply.caption ?: "",
            isUser = false,
            messageType = MessageType.IMAGE_REPLY,
            isComplete = true,
            mode = ChatMode.SOLO,
            agentImageUrls = listOf(resolveMediaUrl(reply.url))
        )
        appendSoloMessage(agentId, msg)

        // Send local notification if app is in background
        notifyImageIfInBackground(agentId, reply.caption)
    }

    private fun handleSoloImagesReply(agentId: String, reply: WsIncomingMessage.ImagesReply) {
        Log.d(TAG, "[$agentId-solo] Images reply received: count=${reply.images.size}")
        val imageUrls = reply.images.map { resolveMediaUrl(it.url) }
        val msg = ChatMessage(
            agentId = agentId,
            text = reply.caption ?: "",
            isUser = false,
            messageType = MessageType.IMAGE_REPLY,
            isComplete = true,
            mode = ChatMode.SOLO,
            agentImageUrls = imageUrls
        )
        appendSoloMessage(agentId, msg)

        // Send local notification if app is in background
        notifyImageIfInBackground(agentId, reply.caption)
    }

    private fun handleSoloFileReply(agentId: String, reply: WsIncomingMessage.FileReply) {
        Log.d(TAG, "[$agentId-solo] File reply received: filename=${reply.filename}, mime=${reply.mimeType}, size=${reply.size}")
        val msg = ChatMessage(
            agentId = agentId,
            text = reply.caption ?: "",
            isUser = false,
            messageType = MessageType.FILE_REPLY,
            isComplete = true,
            mode = ChatMode.SOLO,
            agentFiles = listOf(
                AgentFile(
                    url = resolveMediaUrl(reply.url),
                    filename = reply.filename,
                    mimeType = reply.mimeType,
                    size = reply.size
                )
            )
        )
        appendSoloMessage(agentId, msg)

        // Reuse the image-style background notification: file replies are
        // semantically the same "agent sent you something" event.
        notifyImageIfInBackground(agentId, reply.caption ?: reply.filename)
    }

    private fun handleSoloFilesReply(agentId: String, reply: WsIncomingMessage.FilesReply) {
        Log.d(TAG, "[$agentId-solo] Files reply received: count=${reply.files.size}")
        val files = reply.files.map { f ->
            AgentFile(
                url = resolveMediaUrl(f.url),
                filename = f.filename,
                mimeType = f.mimeType,
                size = f.size
            )
        }
        val msg = ChatMessage(
            agentId = agentId,
            text = reply.caption ?: "",
            isUser = false,
            messageType = MessageType.FILE_REPLY,
            isComplete = true,
            mode = ChatMode.SOLO,
            agentFiles = files
        )
        appendSoloMessage(agentId, msg)
        notifyImageIfInBackground(agentId, reply.caption)
    }

    private fun appendSoloMessage(agentId: String, message: ChatMessage) {
        val current = _agentMessages.value[agentId] ?: emptyList()
        _agentMessages.value = _agentMessages.value + (agentId to (current + message))

        // Persist user messages, image replies, and file replies to history
        // (agent text replies are persisted in handleSoloReply).
        // ERROR messages (e.g. connection failures) are NOT persisted — they are transient UI-only.
        if (message.isUser ||
            message.messageType == MessageType.IMAGE_REPLY ||
            message.messageType == MessageType.FILE_REPLY) {
            persistMessage(agentId, message)
        }
    }

    /**
     * Persist a message to the local history database (fire-and-forget on IO scope).
     * Automatically manages conversation IDs — creates a new conversation if needed.
     */
    private fun persistMessage(agentId: String, message: ChatMessage) {
        val repo = historyRepository
        if (repo == null) {
            Log.w(TAG, "[$agentId] historyRepository is null, skipping persist")
            return
        }
        scope.launch {
            try {
                val isNewConv = !currentConversationIds.containsKey(agentId)
                val convId = currentConversationIds.getOrPut(agentId) {
                    java.util.UUID.randomUUID().toString()
                }
                Log.d(TAG, "[$agentId] Persisting message: id=${message.id}, isUser=${message.isUser}, type=${message.messageType}, convId=$convId, isNewConv=$isNewConv, textLen=${message.text.length}")
                repo.saveMessage(agentId, convId, message, "SOLO")
                Log.d(TAG, "[$agentId] Message persisted successfully")
                // Update title with first user message
                if (message.isUser && message.text.isNotBlank()) {
                    repo.updateConversationTitle(convId, message.text)
                    Log.d(TAG, "[$agentId] Conversation title updated: ${message.text.take(30)}")
                }
            } catch (e: Exception) {
                Log.e(TAG, "[$agentId] Failed to persist message to history", e)
            }
        }
    }

    // ─── Group message handling ───────────────────────────────────────────

    private fun handleGroupStreamDelta(agentId: String, delta: WsIncomingMessage.StreamDelta) {
        // Server sends accumulated full text in delta.text, not incremental fragments
        val msgId = groupStreamingMessageIds.getOrPut(agentId) { java.util.UUID.randomUUID().toString() }

        val currentMessages = _groupMessages.value
        val existingIdx = currentMessages.indexOfLast { it.id == msgId }
        val streamMsg = ChatMessage(
            id = msgId, agentId = agentId, text = delta.text,
            isUser = false, messageType = MessageType.STREAM_DELTA, isComplete = false, mode = ChatMode.GROUP
        )
        _groupMessages.value = if (existingIdx >= 0) {
            currentMessages.toMutableList().apply { set(existingIdx, streamMsg) }
        } else {
            currentMessages + streamMsg
        }
    }

    private fun handleGroupReply(agentId: String, reply: WsIncomingMessage.Reply) {
        if (reply.done) {
            val msgId = groupStreamingMessageIds[agentId]
            val currentMessages = _groupMessages.value
            val finalMsg = ChatMessage(
                id = msgId ?: java.util.UUID.randomUUID().toString(), agentId = agentId,
                text = reply.text, isUser = false, messageType = MessageType.TEXT, isComplete = true, mode = ChatMode.GROUP
            )
            _groupMessages.value = if (msgId != null) {
                val idx = currentMessages.indexOfLast { it.id == msgId }
                if (idx >= 0) currentMessages.toMutableList().apply { set(idx, finalMsg) }
                else currentMessages + finalMsg
            } else {
                currentMessages + finalMsg
            }
        }
    }

    private fun handleGroupReplyEnd(agentId: String) {
        Log.d(TAG, "[$agentId-group] Reply round ended")
        groupStreamingMessageIds.remove(agentId)
        _groupStreamingStates.value = _groupStreamingStates.value + (agentId to false)

        // Thinking messages are no longer shown in UI, skip collapsing.
    }

    private fun handleGroupStreamBlock(agentId: String, block: WsIncomingMessage.StreamBlock) {
        // Thinking/stream-block messages are hidden in UI — skip appending.
        Log.d(TAG, "[$agentId-group] Stream block (hidden): ${block.text.take(80)}")
    }

    private fun handleGroupToolStatus(agentId: String, status: WsIncomingMessage.ToolStatus) {
        // Tool status messages are hidden in UI — skip appending.
        Log.d(TAG, "[$agentId-group] Tool status (hidden): ${status.text.take(80)}")
    }

    private fun handleGroupError(agentId: String, error: WsIncomingMessage.Error) {
        // Suppress repeated connection error messages within the dedup window
        val isConnectionError = error.error.contains("Unable to connect") ||
                error.error.contains("Connection failed")
        if (isConnectionError) {
            val now = System.currentTimeMillis()
            val key = "${agentId}-group"
            val lastTs = lastConnectionErrorTimestamp[key]
            if (lastTs != null && (now - lastTs) < CONNECTION_ERROR_DEDUP_WINDOW_MS) {
                Log.d(TAG, "[$agentId-group] Suppressed duplicate connection error: ${error.error.take(60)}")
                return
            }
            lastConnectionErrorTimestamp[key] = now
        }
        _groupMessages.value = _groupMessages.value + ChatMessage(
            agentId = agentId, text = error.error, isUser = false,
            messageType = MessageType.ERROR, isComplete = true, mode = ChatMode.GROUP
        )
        _groupStreamingStates.value = _groupStreamingStates.value + (agentId to false)
    }

    private fun handleGroupImageReply(agentId: String, reply: WsIncomingMessage.ImageReply) {
        Log.d(TAG, "[$agentId-group] Image reply received: filename=${reply.filename}")
        _groupMessages.value = _groupMessages.value + ChatMessage(
            agentId = agentId,
            text = reply.caption ?: "",
            isUser = false,
            messageType = MessageType.IMAGE_REPLY,
            isComplete = true,
            mode = ChatMode.GROUP,
            agentImageUrls = listOf(resolveMediaUrl(reply.url))
        )
    }

    private fun handleGroupImagesReply(agentId: String, reply: WsIncomingMessage.ImagesReply) {
        Log.d(TAG, "[$agentId-group] Images reply received: count=${reply.images.size}")
        _groupMessages.value = _groupMessages.value + ChatMessage(
            agentId = agentId,
            text = reply.caption ?: "",
            isUser = false,
            messageType = MessageType.IMAGE_REPLY,
            isComplete = true,
            mode = ChatMode.GROUP,
            agentImageUrls = reply.images.map { resolveMediaUrl(it.url) }
        )
    }

    private fun handleGroupFileReply(agentId: String, reply: WsIncomingMessage.FileReply) {
        Log.d(TAG, "[$agentId-group] File reply received: filename=${reply.filename}, size=${reply.size}")
        _groupMessages.value = _groupMessages.value + ChatMessage(
            agentId = agentId,
            text = reply.caption ?: "",
            isUser = false,
            messageType = MessageType.FILE_REPLY,
            isComplete = true,
            mode = ChatMode.GROUP,
            agentFiles = listOf(
                AgentFile(
                    url = resolveMediaUrl(reply.url),
                    filename = reply.filename,
                    mimeType = reply.mimeType,
                    size = reply.size
                )
            )
        )
    }

    private fun handleGroupFilesReply(agentId: String, reply: WsIncomingMessage.FilesReply) {
        Log.d(TAG, "[$agentId-group] Files reply received: count=${reply.files.size}")
        _groupMessages.value = _groupMessages.value + ChatMessage(
            agentId = agentId,
            text = reply.caption ?: "",
            isUser = false,
            messageType = MessageType.FILE_REPLY,
            isComplete = true,
            mode = ChatMode.GROUP,
            agentFiles = reply.files.map { f ->
                AgentFile(
                    url = resolveMediaUrl(f.url),
                    filename = f.filename,
                    mimeType = f.mimeType,
                    size = f.size
                )
            }
        )
    }

    // ─── Cron jobs reply handling ───────────────────────────────────────

    /**
     * Handle an incoming cron_jobs_reply by publishing it into the shared
     * snapshot StateFlow. Because the cron store is global, only the most
     * recent reply is kept.
     */
    private fun handleCronJobsReply(reply: WsIncomingMessage.CronJobsReply) {
        Log.d(TAG, "Cron jobs snapshot updated: count=${reply.jobs.size}, error=${reply.error}")
        _cronJobsSnapshot.value = reply
        _cronJobsLoading.value = false
    }

    // ─── Background notification helpers ──────────────────────────────────

    /**
     * Send a local notification for a text reply if the app is in the background.
     * This triggers the system to show a badge (red dot) on the launcher icon.
     */
    private fun notifyIfInBackground(agentId: String, text: String) {
        if (!PetApplication.isAppInForeground) {
            val context = PetApplication.appContext
            if (context != null) {
                ChatNotificationHelper.notifyReply(context, agentId, text)
            } else {
                Log.w(TAG, "[$agentId] Cannot send notification: appContext is null")
            }
        }
    }

    /**
     * Send a local notification for an image reply if the app is in the background.
     */
    private fun notifyImageIfInBackground(agentId: String, caption: String?) {
        if (!PetApplication.isAppInForeground) {
            val context = PetApplication.appContext
            if (context != null) {
                ChatNotificationHelper.notifyImageReply(context, agentId, caption)
            } else {
                Log.w(TAG, "[$agentId] Cannot send image notification: appContext is null")
            }
        }
    }

    // ─── Thinking process collapsing ──────────────────────────────────────

    /**
     * Collapse consecutive STREAM_BLOCK and TOOL_STATUS messages (from the latest
     * reply round) into a single THINKING_PROCESS message for solo chat.
     * Only collapses trailing thinking messages that appear after the last
     * user message or final TEXT reply.
     */
    private fun collapseThinkingMessages(agentId: String) {
        val currentMessages = _agentMessages.value[agentId] ?: return
        val collapsed = collapseThinkingInList(currentMessages, agentId)
        if (collapsed !== currentMessages) {
            _agentMessages.value = _agentMessages.value + (agentId to collapsed)
        }
    }

    /**
     * Collapse consecutive STREAM_BLOCK and TOOL_STATUS messages for group chat.
     */
    private fun collapseGroupThinkingMessages(agentId: String) {
        val currentMessages = _groupMessages.value
        val collapsed = collapseThinkingInList(currentMessages, agentId)
        if (collapsed !== currentMessages) {
            _groupMessages.value = collapsed
        }
    }

    /**
     * Scan the message list and collapse all consecutive runs of STREAM_BLOCK/TOOL_STATUS
     * messages from the given agentId into single THINKING_PROCESS messages.
     * Preserves message ordering — non-thinking messages are kept in place.
     */
    private fun collapseThinkingInList(messages: List<ChatMessage>, agentId: String): List<ChatMessage> {
        if (messages.isEmpty()) return messages

        val result = mutableListOf<ChatMessage>()
        var pendingThinkingSteps = mutableListOf<Pair<String, String>>()
        var pendingAgentId = agentId
        var firstThinkingTimestamp = 0L

        fun flushPending() {
            if (pendingThinkingSteps.isNotEmpty()) {
                result.add(
                    ChatMessage(
                        agentId = pendingAgentId,
                        text = "${pendingThinkingSteps.size} 个步骤",
                        isUser = false,
                        timestamp = firstThinkingTimestamp,
                        messageType = MessageType.THINKING_PROCESS,
                        isComplete = true,
                        mode = if (result.any { it.mode == ChatMode.GROUP }) ChatMode.GROUP else ChatMode.SOLO,
                        thinkingSteps = pendingThinkingSteps.toList()
                    )
                )
                pendingThinkingSteps = mutableListOf()
            }
        }

        for (msg in messages) {
            val isThinking = !msg.isUser && msg.agentId == agentId &&
                    (msg.messageType == MessageType.STREAM_BLOCK || msg.messageType == MessageType.TOOL_STATUS)
            if (isThinking) {
                if (pendingThinkingSteps.isEmpty()) {
                    firstThinkingTimestamp = msg.timestamp
                }
                val label = if (msg.messageType == MessageType.STREAM_BLOCK) "💭 思考" else "🔧 工具调用"
                pendingThinkingSteps.add(label to msg.text)
            } else {
                flushPending()
                result.add(msg)
            }
        }
        flushPending()

        // Only return new list if something was actually collapsed
        return if (result.size < messages.size) result else messages
    }

    // ─── Media URL helpers ────────────────────────────────────────────────

    /**
     * Derive HTTP base URL from WebSocket URL.
     * e.g. "ws://192.168.1.100:8767/ws" -> "http://192.168.1.100:8767"
     * e.g. "wss://example.com:8767/ws" -> "https://example.com:8767"
     */
    private fun updateHttpBaseUrl(wsUrl: String) {
        try {
            val httpUrl = wsUrl
                .replace(Regex("^wss://"), "https://")
                .replace(Regex("^ws://"), "http://")
                .replace(Regex("/ws$"), "")  // remove trailing /ws path
            httpBaseUrl = httpUrl
            Log.d(TAG, "HTTP base URL derived: $httpBaseUrl")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to derive HTTP base URL from $wsUrl", e)
        }
    }

    /**
     * Resolve a media URL that may be relative (e.g. "/media/abc123")
     * into a full HTTP URL using the server's base URL.
     * If the URL is already absolute (starts with http), return as-is.
     */
    private fun resolveMediaUrl(url: String): String {
        return if (url.startsWith("http://") || url.startsWith("https://")) {
            url
        } else {
            httpBaseUrl + url
        }
    }
}

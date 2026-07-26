package com.example.pet_android.data.websocket

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.util.Log
import com.example.pet_android.PetApplication
import com.example.pet_android.data.model.ConnectionState
import com.example.pet_android.data.model.WsAuthMessage
import com.example.pet_android.data.model.WsImageBatchEndMessage
import com.example.pet_android.data.model.WsImageBatchStartMessage
import com.example.pet_android.data.model.WsImageBatchUploadedMessage
import com.example.pet_android.data.model.WsImageMessage
import com.example.pet_android.data.model.WsIncomingMessage
import com.example.pet_android.data.model.WsListCronJobsMessage
import com.example.pet_android.data.model.WsNewConversationMessage
import com.example.pet_android.data.model.WsTextMessage
import com.example.pet_android.data.model.WsUpdateLocationMessage
import com.example.pet_android.data.model.WsUpdateSettingsMessage
import com.example.pet_android.alarm.ReminderAlarmManager
import com.google.gson.Gson
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.Timer
import java.util.TimerTask
import java.util.concurrent.TimeUnit

/**
 * Single-agent WebSocket connection to OpenClaw pet-channel.
 *
 * Handles connection, authentication, message sending/receiving,
 * and automatic reconnection with exponential backoff.
 */
class ChatWebSocket(
    private val agentId: String
) {
    companion object {
        private const val TAG = "ChatWebSocket"
        private const val MAX_RECONNECT_ATTEMPTS = 5
        private const val RECONNECT_BASE_DELAY_MS = 3000L
        private const val HEARTBEAT_INTERVAL_MS = 180_000L // 3 minutes

        /**
         * Check if the device currently has network connectivity.
         */
        private fun isNetworkAvailable(): Boolean {
            val context = PetApplication.appContext ?: return true // assume available if no context
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }
    }

    private val gson = Gson()
    private val client = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS) // No read timeout for WebSocket
        .build()

    private var webSocket: WebSocket? = null
    private var reconnectAttempts = 0
    private var reconnectTimer: Timer? = null
    private var currentUrl: String? = null
    private var currentToken: String? = null
    private var currentUserId: String? = null
    private var currentFamilyRole: String? = null
    private var currentDisplayName: String? = null
    private var currentLatitude: Double? = null
    private var currentLongitude: Double? = null
    private var currentCity: String? = null
    private var currentWeatherPushTime: String? = null
    private var intentionalDisconnect = false
    private var heartbeatTimer: Timer? = null
    private var waitingForNetwork = false
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    // --- Connection state ---
    private val _connectionState = MutableStateFlow(ConnectionState.DISCONNECTED)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    // --- Incoming message flows ---
    private val _authSuccessFlow = MutableSharedFlow<WsIncomingMessage.AuthSuccess>(extraBufferCapacity = 1)
    val authSuccessFlow: SharedFlow<WsIncomingMessage.AuthSuccess> = _authSuccessFlow.asSharedFlow()

    private val _replyFlow = MutableSharedFlow<WsIncomingMessage.Reply>(extraBufferCapacity = 16)
    val replyFlow: SharedFlow<WsIncomingMessage.Reply> = _replyFlow.asSharedFlow()

    private val _replyEndFlow = MutableSharedFlow<WsIncomingMessage.ReplyEnd>(extraBufferCapacity = 1)
    val replyEndFlow: SharedFlow<WsIncomingMessage.ReplyEnd> = _replyEndFlow.asSharedFlow()

    private val _streamDeltaFlow = MutableSharedFlow<WsIncomingMessage.StreamDelta>(extraBufferCapacity = 64)
    val streamDeltaFlow: SharedFlow<WsIncomingMessage.StreamDelta> = _streamDeltaFlow.asSharedFlow()

    private val _streamBlockFlow = MutableSharedFlow<WsIncomingMessage.StreamBlock>(extraBufferCapacity = 8)
    val streamBlockFlow: SharedFlow<WsIncomingMessage.StreamBlock> = _streamBlockFlow.asSharedFlow()

    private val _toolStatusFlow = MutableSharedFlow<WsIncomingMessage.ToolStatus>(extraBufferCapacity = 8)
    val toolStatusFlow: SharedFlow<WsIncomingMessage.ToolStatus> = _toolStatusFlow.asSharedFlow()

    private val _errorFlow = MutableSharedFlow<WsIncomingMessage.Error>(extraBufferCapacity = 4)
    val errorFlow: SharedFlow<WsIncomingMessage.Error> = _errorFlow.asSharedFlow()

    private val _imageAckFlow = MutableSharedFlow<WsIncomingMessage.ImageAck>(extraBufferCapacity = 16)
    val imageAckFlow: SharedFlow<WsIncomingMessage.ImageAck> = _imageAckFlow.asSharedFlow()

    private val _imageBatchUploadedAckFlow = MutableSharedFlow<WsIncomingMessage.ImageBatchUploadedAck>(extraBufferCapacity = 4)
    val imageBatchUploadedAckFlow: SharedFlow<WsIncomingMessage.ImageBatchUploadedAck> = _imageBatchUploadedAckFlow.asSharedFlow()

    private val _imageReplyFlow = MutableSharedFlow<WsIncomingMessage.ImageReply>(extraBufferCapacity = 8)
    val imageReplyFlow: SharedFlow<WsIncomingMessage.ImageReply> = _imageReplyFlow.asSharedFlow()

    private val _imagesReplyFlow = MutableSharedFlow<WsIncomingMessage.ImagesReply>(extraBufferCapacity = 8)
    val imagesReplyFlow: SharedFlow<WsIncomingMessage.ImagesReply> = _imagesReplyFlow.asSharedFlow()

    // Generic-file reply flows. Mirror the shape of imageReply / imagesReply but
    // carry mimeType + size so the UI layer can render a typed file card without
    // an extra HEAD request for content metadata.
    private val _fileReplyFlow = MutableSharedFlow<WsIncomingMessage.FileReply>(extraBufferCapacity = 8)
    val fileReplyFlow: SharedFlow<WsIncomingMessage.FileReply> = _fileReplyFlow.asSharedFlow()

    private val _filesReplyFlow = MutableSharedFlow<WsIncomingMessage.FilesReply>(extraBufferCapacity = 8)
    val filesReplyFlow: SharedFlow<WsIncomingMessage.FilesReply> = _filesReplyFlow.asSharedFlow()

    private val _newConversationAckFlow = MutableSharedFlow<WsIncomingMessage.NewConversationAck>(extraBufferCapacity = 1)
    val newConversationAckFlow: SharedFlow<WsIncomingMessage.NewConversationAck> = _newConversationAckFlow.asSharedFlow()

    private val _localAlarmFlow = MutableSharedFlow<WsIncomingMessage.LocalAlarm>(extraBufferCapacity = 4)
    val localAlarmFlow: SharedFlow<WsIncomingMessage.LocalAlarm> = _localAlarmFlow.asSharedFlow()

    private val _cronJobsReplyFlow = MutableSharedFlow<WsIncomingMessage.CronJobsReply>(extraBufferCapacity = 2)
    val cronJobsReplyFlow: SharedFlow<WsIncomingMessage.CronJobsReply> = _cronJobsReplyFlow.asSharedFlow()

    // --- Public API ---

    /**
     * Establish WebSocket connection and send auth on open.
     */
    fun connect(
        url: String,
        token: String,
        userId: String,
        familyRole: String? = null,
        displayName: String? = null,
        latitude: Double? = null,
        longitude: Double? = null,
        city: String? = null,
        weatherPushTime: String? = null
    ) {
        if (_connectionState.value == ConnectionState.CONNECTING ||
            _connectionState.value == ConnectionState.AUTHENTICATED
        ) {
            Log.d(TAG, "[$agentId] Already connected/connecting, skipping")
            return
        }

        currentUrl = url
        currentToken = token
        currentUserId = userId
        currentFamilyRole = familyRole
        currentDisplayName = displayName
        currentLatitude = latitude
        currentLongitude = longitude
        currentCity = city
        currentWeatherPushTime = weatherPushTime
        intentionalDisconnect = false
        reconnectAttempts = 0

        _connectionState.value = ConnectionState.CONNECTING
        Log.d(TAG, "[$agentId] Connecting to $url...")

        val request = Request.Builder().url(url).build()
        webSocket = client.newWebSocket(request, createListener())
    }

    /**
     * Disconnect from the server. Stops reconnect timer and heartbeat.
     */
    fun disconnect() {
        Log.d(TAG, "[$agentId] Disconnecting...")
        intentionalDisconnect = true
        cancelReconnect()
        stopHeartbeat()
        unregisterNetworkCallback()
        webSocket?.close(1000, "Client disconnect")
        webSocket = null
        _connectionState.value = ConnectionState.DISCONNECTED
    }

    /**
     * Send a text message to the agent.
     * @return true if the message was sent, false if not connected/authenticated.
     */
    fun sendMessage(text: String): Boolean {
        if (_connectionState.value != ConnectionState.AUTHENTICATED) {
            Log.w(TAG, "[$agentId] Cannot send message: not authenticated (state=${_connectionState.value})")
            return false
        }
        val msg = WsTextMessage(text = text)
        val json = gson.toJson(msg)
        val sent = webSocket?.send(json) ?: false
        if (sent) {
            Log.d(TAG, "[$agentId] Sent message: textLen=${text.length}")
        } else {
            Log.w(TAG, "[$agentId] Failed to send message")
        }
        return sent
    }

    /**
     * Send an image message to the agent.
     * @param text Accompanying text (can be empty).
     * @param imageBase64 Base64-encoded data URI (e.g. "data:image/jpeg;base64,...").
     * @return true if the message was sent, false if not connected/authenticated.
     */
    fun sendImageMessage(text: String, imageBase64: String): Boolean {
        if (_connectionState.value != ConnectionState.AUTHENTICATED) {
            Log.w(TAG, "[$agentId] Cannot send image: not authenticated (state=${_connectionState.value})")
            return false
        }
        val msg = WsImageMessage(text = text, image = imageBase64)
        val json = gson.toJson(msg)
        val sent = webSocket?.send(json) ?: false
        if (sent) {
            Log.d(TAG, "[$agentId] Sent image message: textLen=${text.length}, imageLen=${imageBase64.length}")
        } else {
            Log.w(TAG, "[$agentId] Failed to send image message")
        }
        return sent
    }

    /**
     * Send an image batch start signal.
     * @param count Number of images in the batch.
     * @return true if the message was sent.
     */
    fun sendImageBatchStart(count: Int): Boolean {
        if (_connectionState.value != ConnectionState.AUTHENTICATED) {
            Log.w(TAG, "[$agentId] Cannot send batch start: not authenticated")
            return false
        }
        val msg = WsImageBatchStartMessage(count = count)
        val json = gson.toJson(msg)
        val sent = webSocket?.send(json) ?: false
        if (sent) {
            Log.d(TAG, "[$agentId] Sent image_batch_start: count=$count")
        }
        return sent
    }

    /**
     * Send an image batch end signal.
     * @return true if the message was sent.
     */
    fun sendImageBatchEnd(): Boolean {
        if (_connectionState.value != ConnectionState.AUTHENTICATED) {
            Log.w(TAG, "[$agentId] Cannot send batch end: not authenticated")
            return false
        }
        val msg = WsImageBatchEndMessage()
        val json = gson.toJson(msg)
        val sent = webSocket?.send(json) ?: false
        if (sent) {
            Log.d(TAG, "[$agentId] Sent image_batch_end")
        }
        return sent
    }

    /**
     * Send a new_conversation signal to reset the session on the server.
     * @return true if the message was sent.
     */
    fun sendNewConversation(): Boolean {
        if (_connectionState.value != ConnectionState.AUTHENTICATED) {
            Log.w(TAG, "[$agentId] Cannot send new_conversation: not authenticated (state=${_connectionState.value})")
            return false
        }
        val msg = WsNewConversationMessage()
        val json = gson.toJson(msg)
        val sent = webSocket?.send(json) ?: false
        if (sent) {
            Log.d(TAG, "[$agentId] Sent new_conversation")
        } else {
            Log.w(TAG, "[$agentId] Failed to send new_conversation")
        }
        return sent
    }

    /**
     * Send a location update to the server.
     * @return true if the message was sent.
     */
    fun sendLocationUpdate(latitude: Double, longitude: Double, city: String? = null): Boolean {
        if (_connectionState.value != ConnectionState.AUTHENTICATED) {
            Log.w(TAG, "[$agentId] Cannot send location update: not authenticated")
            return false
        }
        val msg = WsUpdateLocationMessage(
            latitude = latitude,
            longitude = longitude,
            city = city
        )
        val json = gson.toJson(msg)
        val sent = webSocket?.send(json) ?: false
        if (sent) {
            Log.d(TAG, "[$agentId] Sent location update: lat=$latitude, lng=$longitude, city=$city")
        }
        return sent
    }

    /**
     * Send a settings update to the server (familyRole, displayName, weatherPushTime).
     * Allows settings to take effect immediately without reconnection.
     * @return true if the message was sent.
     */
    fun sendSettingsUpdate(
        familyRole: String? = null,
        displayName: String? = null,
        weatherPushTime: String? = null
    ): Boolean {
        if (_connectionState.value != ConnectionState.AUTHENTICATED) {
            Log.w(TAG, "[$agentId] Cannot send settings update: not authenticated")
            return false
        }
        val msg = WsUpdateSettingsMessage(
            familyRole = familyRole,
            displayName = displayName,
            weatherPushTime = weatherPushTime
        )
        val json = gson.toJson(msg)
        val sent = webSocket?.send(json) ?: false
        if (sent) {
            Log.d(TAG, "[$agentId] Sent settings update: familyRole=$familyRole, displayName=$displayName, weatherPushTime=$weatherPushTime")
        }
        return sent
    }

    /**
     * Update cached settings fields (used on next reconnect).
     */
    fun updateCachedSettings(
        familyRole: String?,
        displayName: String?,
        weatherPushTime: String?
    ) {
        currentFamilyRole = familyRole
        currentDisplayName = displayName
        currentWeatherPushTime = weatherPushTime
    }

    /**
     * Update the cached location data (used on next reconnect).
     */
    fun updateCachedLocation(latitude: Double?, longitude: Double?, city: String?) {
        currentLatitude = latitude
        currentLongitude = longitude
        currentCity = city
    }

    /**
     * Notify the server that images were uploaded via HTTP and are ready to be dispatched.
     * @param count Number of images uploaded in this batch.
     * @param batchId Batch identifier used during HTTP upload.
     * @param text Optional accompanying text from the user.
     * @return true if the message was sent.
     */
    fun sendImageBatchUploaded(count: Int, batchId: String, text: String = ""): Boolean {
        if (_connectionState.value != ConnectionState.AUTHENTICATED) {
            Log.w(TAG, "[$agentId] Cannot send image_batch_uploaded: not authenticated")
            return false
        }
        val msg = WsImageBatchUploadedMessage(count = count, batchId = batchId, text = text)
        val json = gson.toJson(msg)
        val sent = webSocket?.send(json) ?: false
        if (sent) {
            Log.d(TAG, "[$agentId] Sent image_batch_uploaded: count=$count, batchId=$batchId, textLen=${text.length}")
        }
        return sent
    }

    /**
     * Request the current list of scheduled cron jobs from the server.
     * The reply will be delivered via [cronJobsReplyFlow].
     * @return true if the request was sent.
     */
    fun sendListCronJobs(): Boolean {
        if (_connectionState.value != ConnectionState.AUTHENTICATED) {
            Log.w(TAG, "[$agentId] Cannot request cron jobs: not authenticated")
            return false
        }
        val msg = WsListCronJobsMessage()
        val json = gson.toJson(msg)
        val sent = webSocket?.send(json) ?: false
        if (sent) {
            Log.d(TAG, "[$agentId] Sent list_cron_jobs")
        }
        return sent
    }

    // --- Private helpers ---

    private fun createListener(): WebSocketListener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            Log.d(TAG, "[$agentId] WebSocket opened")
            _connectionState.value = ConnectionState.CONNECTED
            reconnectAttempts = 0
            authenticate()
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val msg = WsIncomingMessage.parse(text)
            dispatchMessage(msg)
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            Log.d(TAG, "[$agentId] WebSocket closing: code=$code reason=$reason")
            webSocket.close(code, reason)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            Log.d(TAG, "[$agentId] WebSocket closed: code=$code reason=$reason")
            _connectionState.value = ConnectionState.DISCONNECTED
            if (!intentionalDisconnect) {
                scheduleReconnect()
            }
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            Log.e(TAG, "[$agentId] WebSocket failure: ${t.message}")
            _connectionState.value = ConnectionState.DISCONNECTED
            // Don't emit error to UI during reconnect attempts — only log it.
            // The final "max attempts reached" error will be shown to the user.
            if (!intentionalDisconnect) {
                scheduleReconnect()
            }
        }
    }

    private fun authenticate() {
        val token = currentToken ?: return
        val userId = currentUserId ?: return
        // Get cached JPush Registration ID for push notifications
        val jpushRegId = PetApplication.jpushRegistrationId
        val authMsg = WsAuthMessage(
            token = token,
            userId = userId,
            familyRole = currentFamilyRole,
            displayName = currentDisplayName,
            jpushRegistrationId = jpushRegId,
            latitude = currentLatitude,
            longitude = currentLongitude,
            city = currentCity,
            weatherPushTime = currentWeatherPushTime
        )
        val json = gson.toJson(authMsg)
        webSocket?.send(json)
        Log.d(TAG, "[$agentId] Auth message sent (userId=$userId, displayName=$currentDisplayName, jpushId=${jpushRegId ?: "none"})")
    }

    private fun dispatchMessage(msg: WsIncomingMessage) {
        when (msg) {
            is WsIncomingMessage.AuthSuccess -> {
                Log.d(TAG, "[$agentId] Auth success: sessionKey=${msg.sessionKey}")
                _connectionState.value = ConnectionState.AUTHENTICATED
                _authSuccessFlow.tryEmit(msg)
                startHeartbeat()
            }
            is WsIncomingMessage.Reply -> {
                _replyFlow.tryEmit(msg)
                // When a cron reminder reply arrives via WS with a cronAlarmId,
                // trigger precise alarm matching (play sound + cancel fallback alarm)
                if (msg.done && !msg.cronAlarmId.isNullOrBlank()) {
                    val matched = ReminderAlarmManager.onReminderMessageReceivedById(msg.cronAlarmId)
                    if (matched) {
                        Log.i(TAG, "[$agentId] WS reply matched alarm precisely: cronAlarmId=${msg.cronAlarmId}")
                    }
                }
            }
            is WsIncomingMessage.ReplyEnd -> {
                _replyEndFlow.tryEmit(msg)
            }
            is WsIncomingMessage.StreamDelta -> {
                _streamDeltaFlow.tryEmit(msg)
            }
            is WsIncomingMessage.StreamBlock -> {
                _streamBlockFlow.tryEmit(msg)
            }
            is WsIncomingMessage.ToolStatus -> {
                _toolStatusFlow.tryEmit(msg)
            }
            is WsIncomingMessage.Error -> {
                Log.e(TAG, "[$agentId] Server error: ${msg.error}")
                _errorFlow.tryEmit(msg)
            }
            is WsIncomingMessage.ImageAck -> {
                Log.d(TAG, "[$agentId] Image ack: ${msg.index}/${msg.total}")
                _imageAckFlow.tryEmit(msg)
            }
            is WsIncomingMessage.ImageBatchUploadedAck -> {
                Log.d(TAG, "[$agentId] Image batch uploaded ack: count=${msg.count}, batchId=${msg.batchId}")
                _imageBatchUploadedAckFlow.tryEmit(msg)
            }
            is WsIncomingMessage.ImageReply -> {
                Log.d(TAG, "[$agentId] Image reply: filename=${msg.filename}, captionLen=${msg.caption?.length ?: 0}")
                _imageReplyFlow.tryEmit(msg)
            }
            is WsIncomingMessage.ImagesReply -> {
                Log.d(TAG, "[$agentId] Images reply: count=${msg.images.size}, captionLen=${msg.caption?.length ?: 0}")
                _imagesReplyFlow.tryEmit(msg)
            }
            is WsIncomingMessage.FileReply -> {
                Log.d(TAG, "[$agentId] File reply: filename=${msg.filename}, mime=${msg.mimeType}, size=${msg.size}")
                _fileReplyFlow.tryEmit(msg)
            }
            is WsIncomingMessage.FilesReply -> {
                Log.d(TAG, "[$agentId] Files reply: count=${msg.files.size}, captionLen=${msg.caption?.length ?: 0}")
                _filesReplyFlow.tryEmit(msg)
            }
            is WsIncomingMessage.NewConversationAck -> {
                Log.d(TAG, "[$agentId] New conversation ack: agentId=${msg.agentId}, sessionKey=${msg.sessionKey}")
                _newConversationAckFlow.tryEmit(msg)
            }
            is WsIncomingMessage.LocalAlarm -> {
                Log.i(TAG, "[$agentId] Local alarm received: alarmId=${msg.alarmId}, triggerAt=${msg.triggerAt}, text=${msg.reminderText.take(50)}")
                _localAlarmFlow.tryEmit(msg)
                // Schedule the local alarm immediately
                handleLocalAlarm(msg)
            }
            is WsIncomingMessage.CronJobsReply -> {
                Log.d(TAG, "[$agentId] Cron jobs reply: count=${msg.jobs.size}, error=${msg.error}")
                _cronJobsReplyFlow.tryEmit(msg)
            }
            is WsIncomingMessage.Unknown -> {
                Log.w(TAG, "[$agentId] Unknown message type: ${msg.rawType}")
            }
        }
    }

    private fun scheduleReconnect() {
        // If no network is available, don't burn through reconnect attempts.
        // Instead, register a network callback and wait for connectivity to return.
        if (!isNetworkAvailable()) {
            Log.d(TAG, "[$agentId] No network available, waiting for connectivity...")
            waitForNetwork()
            return
        }

        if (reconnectAttempts >= MAX_RECONNECT_ATTEMPTS) {
            Log.w(TAG, "[$agentId] Max reconnect attempts reached ($MAX_RECONNECT_ATTEMPTS)")
            _errorFlow.tryEmit(
                WsIncomingMessage.Error("Unable to connect to server after $MAX_RECONNECT_ATTEMPTS attempts. Will retry when network is available.")
            )
            // Even after max attempts, register network listener so we can auto-recover
            waitForNetwork()
            return
        }
        reconnectAttempts++
        val delay = RECONNECT_BASE_DELAY_MS * reconnectAttempts
        Log.d(TAG, "[$agentId] Reconnecting in ${delay}ms (attempt $reconnectAttempts/$MAX_RECONNECT_ATTEMPTS)")

        cancelReconnect()
        reconnectTimer = Timer().apply {
            schedule(object : TimerTask() {
                override fun run() {
                    val url = currentUrl ?: return
                    val token = currentToken ?: return
                    val userId = currentUserId ?: return
                    connect(url, token, userId, currentFamilyRole, currentDisplayName,
                        currentLatitude, currentLongitude, currentCity, currentWeatherPushTime)
                }
            }, delay)
        }
    }

    /**
     * Register a system network callback to automatically reconnect
     * when the device regains network connectivity.
     * Avoids burning through reconnect attempts while offline.
     */
    private fun waitForNetwork() {
        if (waitingForNetwork) return // already registered
        val context = PetApplication.appContext ?: return
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return

        waitingForNetwork = true
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                Log.d(TAG, "[$agentId] Network available again, attempting reconnect")
                unregisterNetworkCallback()
                // Reset reconnect attempts since this is a fresh network event
                reconnectAttempts = 0
                val url = currentUrl ?: return
                val token = currentToken ?: return
                val userId = currentUserId ?: return
                connect(url, token, userId, currentFamilyRole, currentDisplayName,
                    currentLatitude, currentLongitude, currentCity, currentWeatherPushTime)
            }
        }
        networkCallback = callback

        try {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(request, callback)
            Log.d(TAG, "[$agentId] Registered network callback, waiting for connectivity")
        } catch (e: Exception) {
            Log.e(TAG, "[$agentId] Failed to register network callback: ${e.message}")
            waitingForNetwork = false
            networkCallback = null
        }
    }

    /**
     * Unregister the network connectivity callback.
     */
    private fun unregisterNetworkCallback() {
        if (!waitingForNetwork) return
        val context = PetApplication.appContext ?: return
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        networkCallback?.let {
            try {
                cm.unregisterNetworkCallback(it)
            } catch (e: Exception) {
                Log.w(TAG, "[$agentId] Failed to unregister network callback: ${e.message}")
            }
        }
        networkCallback = null
        waitingForNetwork = false
    }

    private fun cancelReconnect() {
        reconnectTimer?.cancel()
        reconnectTimer = null
    }

    /**
     * Start periodic heartbeat pings to keep the WebSocket connection alive.
     * Prevents NAT timeout from silently dropping the connection when the app is in background.
     */
    private fun startHeartbeat() {
        stopHeartbeat()
        heartbeatTimer = Timer().apply {
            schedule(object : TimerTask() {
                override fun run() {
                    try {
                        val sent = webSocket?.send("{\"type\":\"ping\"}")
                        if (sent == true) {
                            Log.d(TAG, "[$agentId] Heartbeat ping sent")
                        } else {
                            Log.w(TAG, "[$agentId] Heartbeat ping failed (ws null or closed)")
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "[$agentId] Heartbeat ping exception: ${e.message}")
                    }
                }
            }, HEARTBEAT_INTERVAL_MS, HEARTBEAT_INTERVAL_MS)
        }
        Log.d(TAG, "[$agentId] Heartbeat started (interval=${HEARTBEAT_INTERVAL_MS / 1000}s)")
    }

    private fun stopHeartbeat() {
        heartbeatTimer?.cancel()
        heartbeatTimer = null
    }

    /**
     * Handle a local_alarm message from pet-channel by scheduling a local AlarmManager alarm.
     * Parses the ISO 8601 triggerAt time and delegates to ReminderAlarmManager.
     */
    private fun handleLocalAlarm(alarm: WsIncomingMessage.LocalAlarm) {
        if (alarm.alarmId.isBlank() || alarm.triggerAt.isBlank()) {
            Log.w(TAG, "[$agentId] Invalid local_alarm: missing alarmId or triggerAt")
            return
        }

        try {
            // Parse ISO 8601 datetime to epoch millis
            val triggerAtMillis = java.time.OffsetDateTime.parse(alarm.triggerAt)
                .toInstant()
                .toEpochMilli()

            val effectiveAgentId = alarm.agentId ?: agentId

            ReminderAlarmManager.scheduleReminder(
                alarmId = alarm.alarmId,
                triggerAtMillis = triggerAtMillis,
                agentId = effectiveAgentId,
                reminderText = alarm.reminderText,
                schedule = alarm.schedule
            )
            Log.i(TAG, "[$agentId] Local alarm scheduled: id=${alarm.alarmId}, triggerAt=$triggerAtMillis, agentId=$effectiveAgentId")
        } catch (e: Exception) {
            Log.e(TAG, "[$agentId] Failed to parse/schedule local alarm: ${alarm.triggerAt}", e)
        }
    }
}

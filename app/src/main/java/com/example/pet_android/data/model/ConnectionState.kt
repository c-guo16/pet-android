package com.example.pet_android.data.model

/**
 * Represents the WebSocket connection state for an agent.
 */
enum class ConnectionState {
    /** Not connected to the server. */
    DISCONNECTED,
    /** Currently attempting to connect. */
    CONNECTING,
    /** WebSocket connection established, but not yet authenticated. */
    CONNECTED,
    /** Successfully authenticated with the server. */
    AUTHENTICATED
}

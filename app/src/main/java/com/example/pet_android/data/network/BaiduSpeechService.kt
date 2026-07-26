package com.example.pet_android.data.network

import android.util.Base64
import android.util.Log
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * Baidu Speech-to-Text REST API client.
 *
 * Uses the short audio recognition API (< 60s):
 * https://ai.baidu.com/ai-doc/SPEECH/ek38lxj1u
 *
 * Flow:
 * 1. Obtain an access token via [fetchAccessToken] using API Key + Secret Key.
 * 2. Send PCM audio to [recognize] and get the transcribed text.
 *
 * The access token is cached and refreshed automatically when expired.
 */
class BaiduSpeechService {

    companion object {
        private const val TAG = "BaiduSpeechService"

        /** Token endpoint */
        private const val TOKEN_URL = "https://aip.baidubce.com/oauth/2.0/token"

        /** Short audio recognition endpoint */
        private const val ASR_URL = "https://vop.baidu.com/server_api"

        /** Token validity: Baidu tokens last 30 days, we refresh at 29 days */
        private const val TOKEN_REFRESH_MARGIN_MS = 29L * 24 * 60 * 60 * 1000
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val gson = Gson()

    // Cached token
    private var cachedToken: String? = null
    private var tokenExpireTime: Long = 0

    // ─── Data classes for JSON parsing ──────────────────────────────

    data class TokenResponse(
        @SerializedName("access_token") val accessToken: String?,
        @SerializedName("expires_in") val expiresIn: Long?,
        @SerializedName("error") val error: String?,
        @SerializedName("error_description") val errorDescription: String?
    )

    data class AsrRequest(
        @SerializedName("format") val format: String = "pcm",
        @SerializedName("rate") val rate: Int = 16000,
        @SerializedName("channel") val channel: Int = 1,
        @SerializedName("cuid") val cuid: String,
        @SerializedName("token") val token: String,
        @SerializedName("speech") val speech: String,  // Base64 encoded audio
        @SerializedName("len") val len: Int,            // Raw audio byte length
        @SerializedName("dev_pid") val devPid: Int = 1537  // Mandarin + punctuation
    )

    data class AsrResponse(
        @SerializedName("err_no") val errNo: Int?,
        @SerializedName("err_msg") val errMsg: String?,
        @SerializedName("result") val result: List<String>?
    )

    // ─── Public API ─────────────────────────────────────────────────

    /**
     * Fetch or return a cached Baidu access token.
     *
     * @param apiKey    Baidu API Key (from console)
     * @param secretKey Baidu Secret Key (from console)
     * @return access token string, or null on failure
     */
    suspend fun fetchAccessToken(apiKey: String, secretKey: String): String? =
        withContext(Dispatchers.IO) {
            // Return cached token if still valid
            if (cachedToken != null && System.currentTimeMillis() < tokenExpireTime) {
                return@withContext cachedToken
            }

            Log.d(TAG, "Fetching new Baidu access token...")

            val formBody = FormBody.Builder()
                .add("grant_type", "client_credentials")
                .add("client_id", apiKey)
                .add("client_secret", secretKey)
                .build()

            val request = Request.Builder()
                .url(TOKEN_URL)
                .post(formBody)
                .build()

            try {
                val response = client.newCall(request).execute()
                val body = response.body?.string()

                if (!response.isSuccessful || body == null) {
                    Log.e(TAG, "Token request failed: HTTP ${response.code}, body=$body")
                    return@withContext null
                }

                val tokenResp = gson.fromJson(body, TokenResponse::class.java)

                if (tokenResp.error != null) {
                    Log.e(TAG, "Token error: ${tokenResp.error} - ${tokenResp.errorDescription}")
                    return@withContext null
                }

                cachedToken = tokenResp.accessToken
                tokenExpireTime = System.currentTimeMillis() +
                        (tokenResp.expiresIn ?: 2592000) * 1000 - TOKEN_REFRESH_MARGIN_MS

                Log.d(TAG, "Access token obtained, expires in ${tokenResp.expiresIn}s")
                return@withContext cachedToken
            } catch (e: Exception) {
                Log.e(TAG, "Failed to fetch access token", e)
                return@withContext null
            }
        }

    /**
     * Recognize speech from raw PCM audio data.
     *
     * @param pcmData   Raw PCM audio bytes (16kHz, mono, 16-bit)
     * @param token     Baidu access token
     * @param deviceId  Unique device identifier (used as cuid)
     * @return recognized text, or null on failure
     */
    suspend fun recognize(pcmData: ByteArray, token: String, deviceId: String): String? =
        withContext(Dispatchers.IO) {
            Log.d(TAG, "Sending ${pcmData.size} bytes for recognition...")

            val base64Audio = Base64.encodeToString(pcmData, Base64.NO_WRAP)

            val asrRequest = AsrRequest(
                cuid = deviceId,
                token = token,
                speech = base64Audio,
                len = pcmData.size
            )

            val jsonBody = gson.toJson(asrRequest)
            val requestBody = jsonBody.toRequestBody("application/json".toMediaType())

            val request = Request.Builder()
                .url(ASR_URL)
                .post(requestBody)
                .header("Content-Type", "application/json")
                .build()

            try {
                val response = client.newCall(request).execute()
                val body = response.body?.string()

                if (!response.isSuccessful || body == null) {
                    Log.e(TAG, "ASR request failed: HTTP ${response.code}, body=$body")
                    return@withContext null
                }

                val asrResp = gson.fromJson(body, AsrResponse::class.java)

                if (asrResp.errNo != null && asrResp.errNo != 0) {
                    Log.e(TAG, "ASR error: ${asrResp.errNo} - ${asrResp.errMsg}")
                    return@withContext null
                }

                val text = asrResp.result?.firstOrNull()
                Log.d(TAG, "Recognition result: $text")
                return@withContext text
            } catch (e: Exception) {
                Log.e(TAG, "Failed to recognize speech", e)
                return@withContext null
            }
        }

    /**
     * Convenience method: fetch token + recognize in one call.
     */
    suspend fun recognizeWithAuth(
        pcmData: ByteArray,
        apiKey: String,
        secretKey: String,
        deviceId: String
    ): String? {
        val token = fetchAccessToken(apiKey, secretKey)
        if (token == null) {
            Log.e(TAG, "Cannot recognize: failed to obtain access token")
            return null
        }
        return recognize(pcmData, token, deviceId)
    }

    /**
     * Clear the cached token (e.g. when API keys change).
     */
    fun clearTokenCache() {
        cachedToken = null
        tokenExpireTime = 0
    }
}

package com.example.pet_android.data.repository

import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * A single cloud image entry returned by the backend API.
 */
data class CloudImage(
    @SerializedName("url") val url: String,
    @SerializedName("thumbnailUrl") val thumbnailUrl: String,
    @SerializedName("filename") val filename: String,
    @SerializedName("dateFolder") val dateFolder: String,
    @SerializedName("keywords") val keywords: List<String>,
    @SerializedName("savedAt") val savedAt: String,
    @SerializedName("fileSize") val fileSize: Long,
    @SerializedName("owner") val owner: String = ""
)

/**
 * Response from DELETE /api/cloud/images.
 */
data class CloudDeleteResponse(
    @SerializedName("success") val success: Boolean,
    @SerializedName("deletedCount") val deletedCount: Int,
    @SerializedName("failedCount") val failedCount: Int,
    @SerializedName("errors") val errors: List<String>? = null
)

/**
 * Paginated response from GET /api/cloud/images.
 */
data class CloudImagesResponse(
    @SerializedName("images") val images: List<CloudImage>,
    @SerializedName("total") val total: Int,
    @SerializedName("page") val page: Int,
    @SerializedName("pageSize") val pageSize: Int,
    @SerializedName("totalPages") val totalPages: Int
)

/**
 * Repository for fetching cloud gallery images from the pet-channel HTTP API.
 *
 * The base URL is derived from the WebSocket URL configured in [SettingsRepository]:
 *   ws://host:port/ws  →  http://host:port
 */
class CloudGalleryRepository(
    private val settingsRepository: SettingsRepository
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val gson = Gson()

    /**
     * Derive the HTTP base URL from the WebSocket URL.
     * e.g. "ws://192.168.1.5:8767/ws" → "http://192.168.1.5:8767"
     */
    private fun getHttpBaseUrl(wsUrl: String): String {
        return wsUrl
            .replace("wss://", "https://")
            .replace("ws://", "http://")
            .removeSuffix("/ws")
            .removeSuffix("/")
    }

    /**
     * Fetch a page of cloud gallery images.
     *
     * @param wsUrl the current WebSocket URL (used to derive the HTTP base)
     * @param page 1-based page number
     * @param pageSize number of images per page (max 50)
     * @param member family member folder name (e.g. "son", "mother", "father"). If empty, returns all members' images.
     * @return [CloudImagesResponse] on success
     * @throws IOException on network errors
     * @throws IllegalStateException if response parsing fails
     */
    suspend fun fetchCloudImages(
        wsUrl: String,
        page: Int = 1,
        pageSize: Int = 20,
        member: String = ""
    ): CloudImagesResponse = withContext(Dispatchers.IO) {
        val baseUrl = getHttpBaseUrl(wsUrl)
        val memberQuery = if (member.isNotBlank()) "&member=$member" else ""
        val url = "$baseUrl/api/cloud/images?page=$page&pageSize=$pageSize$memberQuery"

        val request = Request.Builder()
            .url(url)
            .get()
            .build()

        val response = client.newCall(request).execute()
        if (!response.isSuccessful) {
            throw IOException("HTTP ${response.code}: ${response.message}")
        }

        val body = response.body?.string()
            ?: throw IOException("Empty response body")

        gson.fromJson(body, CloudImagesResponse::class.java)
            ?: throw IllegalStateException("Failed to parse cloud images response")
    }

    /**
     * Delete cloud images by sending a DELETE request with image identifiers.
     *
     * @param wsUrl the current WebSocket URL (used to derive the HTTP base)
     * @param images list of images to delete, each identified by filename, owner, and savedAt
     * @return [CloudDeleteResponse] on success
     * @throws IOException on network errors
     */
    suspend fun deleteCloudImages(
        wsUrl: String,
        images: List<CloudImage>
    ): CloudDeleteResponse = withContext(Dispatchers.IO) {
        val baseUrl = getHttpBaseUrl(wsUrl)
        val url = "$baseUrl/api/cloud/images"

        val jsonBody = gson.toJson(mapOf(
            "images" to images.map { mapOf(
                "filename" to it.filename,
                "owner" to it.owner,
                "savedAt" to it.savedAt
            )}
        ))

        val request = Request.Builder()
            .url(url)
            .delete(jsonBody.toRequestBody("application/json".toMediaType()))
            .build()

        val response = client.newCall(request).execute()
        if (!response.isSuccessful) {
            throw IOException("HTTP ${response.code}: ${response.message}")
        }

        val body = response.body?.string()
            ?: throw IOException("Empty response body")

        gson.fromJson(body, CloudDeleteResponse::class.java)
            ?: throw IllegalStateException("Failed to parse delete response")
    }

    /**
     * Build the full HTTP URL for a media token path.
     * e.g. "/media/abc123" → "http://192.168.1.5:8767/media/abc123"
     */
    fun buildMediaUrl(wsUrl: String, tokenPath: String): String {
        val baseUrl = getHttpBaseUrl(wsUrl)
        return "$baseUrl$tokenPath"
    }
}

package com.example.pet_android.data.network

import android.util.Log
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Service for uploading images to the pet-channel server via HTTP multipart/form-data.
 * This avoids sending large base64-encoded images over WebSocket, which can cause
 * connection instability (TCP buffer overflow, "Software caused connection abort").
 */
class ImageUploadService {

    companion object {
        private const val TAG = "ImageUploadService"
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    /**
     * Upload a single image to the server via HTTP POST multipart/form-data.
     *
     * @param httpBaseUrl Base URL of the server (e.g. "http://192.168.1.100:8767")
     * @param token API token for authentication
     * @param userId The userId of the uploading client
     * @param batchId Optional batch identifier for grouping images
     * @param imageBytes The raw image bytes (JPEG or PNG)
     * @param mimeType The MIME type of the image (e.g. "image/jpeg")
     * @param filename The filename for the upload
     * @return UploadResult with success status and server response
     */
    fun uploadImage(
        httpBaseUrl: String,
        token: String,
        userId: String,
        batchId: String,
        imageBytes: ByteArray,
        mimeType: String = "image/jpeg",
        filename: String = "image.jpg"
    ): UploadResult {
        val url = "$httpBaseUrl/api/upload-image"

        val requestBody = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("token", token)
            .addFormDataPart("userId", userId)
            .addFormDataPart("batchId", batchId)
            .addFormDataPart(
                "image",
                filename,
                imageBytes.toRequestBody(mimeType.toMediaType())
            )
            .build()

        val request = Request.Builder()
            .url(url)
            .post(requestBody)
            .build()

        return try {
            val response = client.newCall(request).execute()
            val responseBody = response.body?.string() ?: "{}"

            if (response.isSuccessful) {
                val json = JSONObject(responseBody)
                UploadResult(
                    success = json.optBoolean("success", false),
                    filePath = json.optString("filePath", ""),
                    filename = json.optString("filename", ""),
                    fileSize = json.optLong("fileSize", 0),
                    error = null
                )
            } else {
                val json = try { JSONObject(responseBody) } catch (_: Exception) { JSONObject() }
                val error = json.optString("error", "HTTP ${response.code}")
                Log.e(TAG, "Upload failed: $error (HTTP ${response.code})")
                UploadResult(success = false, error = error)
            }
        } catch (e: IOException) {
            Log.e(TAG, "Upload failed: ${e.message}", e)
            UploadResult(success = false, error = "Network error: ${e.message}")
        } catch (e: Exception) {
            Log.e(TAG, "Upload failed: ${e.message}", e)
            UploadResult(success = false, error = "Upload error: ${e.message}")
        }
    }

    /**
     * Result of an image upload operation.
     */
    data class UploadResult(
        val success: Boolean,
        val filePath: String = "",
        val filename: String = "",
        val fileSize: Long = 0,
        val error: String? = null
    )
}
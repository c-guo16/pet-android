package com.example.pet_android.util

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Helper for saving images to the device's gallery (Pictures/PetAndroid/).
 * Uses MediaStore API (no extra permissions needed on Android 10+).
 */
object ImageDownloadHelper {

    private const val TAG = "ImageDownloadHelper"
    private const val ALBUM_NAME = "PetAndroid"

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    /**
     * Save an image from an HTTP URL to the device gallery.
     *
     * @param context Android context
     * @param imageUrl Full HTTP/HTTPS URL of the image
     * @param filename Optional filename (without extension). Auto-generated if null.
     * @return true if saved successfully
     */
    suspend fun saveImageFromUrl(
        context: Context,
        imageUrl: String,
        filename: String? = null
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder().url(imageUrl).build()
            val response = httpClient.newCall(request).execute()

            if (!response.isSuccessful) {
                Log.e(TAG, "HTTP download failed: ${response.code}")
                return@withContext false
            }

            val body = response.body ?: run {
                Log.e(TAG, "Empty response body")
                return@withContext false
            }

            val contentType = body.contentType()?.toString() ?: "image/jpeg"
            val bytes = body.bytes()

            val ext = when {
                contentType.contains("png") -> "png"
                contentType.contains("webp") -> "webp"
                contentType.contains("gif") -> "gif"
                else -> "jpg"
            }

            val displayName = filename ?: "pet_${System.currentTimeMillis()}"
            saveToMediaStore(context, bytes, "$displayName.$ext", contentType)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save image from URL", e)
            false
        }
    }

    /**
     * Save an image from a content:// URI to the device gallery.
     *
     * @param context Android context
     * @param uri Content URI of the image
     * @param filename Optional filename (without extension). Auto-generated if null.
     * @return true if saved successfully
     */
    suspend fun saveImageFromUri(
        context: Context,
        uri: Uri,
        filename: String? = null
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val mimeType = context.contentResolver.getType(uri) ?: "image/jpeg"
            val inputStream = context.contentResolver.openInputStream(uri) ?: run {
                Log.e(TAG, "Cannot open input stream for URI: $uri")
                return@withContext false
            }

            val bytes = inputStream.readBytes()
            inputStream.close()

            val ext = when {
                mimeType.contains("png") -> "png"
                mimeType.contains("webp") -> "webp"
                mimeType.contains("gif") -> "gif"
                else -> "jpg"
            }

            val displayName = filename ?: "pet_${System.currentTimeMillis()}"
            saveToMediaStore(context, bytes, "$displayName.$ext", mimeType)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save image from URI", e)
            false
        }
    }

    /**
     * Save an image from a base64 data URL to the device gallery.
     *
     * @param context Android context
     * @param dataUrl Base64 data URL (e.g. "data:image/jpeg;base64,...")
     * @param filename Optional filename (without extension). Auto-generated if null.
     * @return true if saved successfully
     */
    suspend fun saveImageFromDataUrl(
        context: Context,
        dataUrl: String,
        filename: String? = null
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            // If it's an HTTP URL, delegate to saveImageFromUrl
            if (dataUrl.startsWith("http://") || dataUrl.startsWith("https://")) {
                return@withContext saveImageFromUrl(context, dataUrl, filename)
            }

            val match = Regex("^data:(image/[^;]+);base64,(.+)$").find(dataUrl)
            if (match == null) {
                Log.e(TAG, "Invalid data URL format")
                return@withContext false
            }

            val mimeType = match.groupValues[1]
            val base64Content = match.groupValues[2]
            val bytes = android.util.Base64.decode(base64Content, android.util.Base64.DEFAULT)

            val ext = when {
                mimeType.contains("png") -> "png"
                mimeType.contains("webp") -> "webp"
                mimeType.contains("gif") -> "gif"
                else -> "jpg"
            }

            val displayName = filename ?: "pet_${System.currentTimeMillis()}"
            saveToMediaStore(context, bytes, "$displayName.$ext", mimeType)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save image from data URL", e)
            false
        }
    }

    /**
     * Write image bytes to MediaStore (Pictures/PetAndroid/).
     */
    private fun saveToMediaStore(
        context: Context,
        bytes: ByteArray,
        displayName: String,
        mimeType: String
    ): Boolean {
        val contentValues = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, mimeType)
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$ALBUM_NAME")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }

        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)
            ?: run {
                Log.e(TAG, "Failed to create MediaStore entry")
                return false
            }

        return try {
            resolver.openOutputStream(uri)?.use { outputStream ->
                outputStream.write(bytes)
            } ?: run {
                Log.e(TAG, "Failed to open output stream")
                resolver.delete(uri, null, null)
                return false
            }

            // Mark as complete
            contentValues.clear()
            contentValues.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, contentValues, null, null)

            Log.d(TAG, "Image saved: $displayName (${bytes.size} bytes)")
            true
        } catch (e: IOException) {
            Log.e(TAG, "Failed to write image to MediaStore", e)
            resolver.delete(uri, null, null)
            false
        }
    }
}

package com.example.pet_android.util

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Downloads remote files served by the pet-channel `/media/<token>` endpoint
 * (and any other HTTP URL we receive) into the app's cache directory, then
 * hands the local file back to the caller so we can open it with a
 * FileProvider-backed Intent.
 *
 * Why we do this instead of handing the URL to the system via ACTION_VIEW:
 *  - Some vendor ROMs (HyperOS / HarmonyOS file-receive dialogs, etc.) get
 *    stuck on "正在准备文件" when asked to open an http:// URL on a private
 *    LAN / reverse-proxy host, even though the App's own OkHttp stack can
 *    reach the same URL just fine. Downloading ourselves bypasses the entire
 *    vendor download path and keeps the UX consistent.
 *  - We already control the OkHttp client config (timeouts, trust, etc.)
 *    that's known to work with the user's reverse proxy — reusing it here
 *    guarantees the file download behaves identically to image loading.
 *
 * The cache is content-addressed by URL + original filename, so tapping the
 * same file card twice only downloads once. Files land in
 * `cacheDir/agent-files/` which Android can reclaim when the device is low
 * on space; users don't need to manually clean anything up.
 */
object FileDownloader {
    private const val TAG = "FileDownloader"
    private const val CACHE_SUBDIR = "agent-files"

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    /**
     * Download [url] to the app cache and return the local [File]. If the
     * file already exists (same URL + filename) and is non-empty, return it
     * directly without re-fetching. Runs on the IO dispatcher internally.
     *
     * @throws IOException if the request fails or the response is not 2xx.
     */
    suspend fun download(
        context: Context,
        url: String,
        filename: String
    ): File = withContext(Dispatchers.IO) {
        val cacheRoot = File(context.cacheDir, CACHE_SUBDIR).apply { mkdirs() }

        // Scope each download under a URL-derived directory so two files with
        // the same user-facing filename but different URLs never collide.
        val keyDir = File(cacheRoot, urlKey(url)).apply { mkdirs() }
        val safeName = sanitizeFilename(filename)
        val dest = File(keyDir, safeName)

        if (dest.exists() && dest.length() > 0) {
            Log.d(TAG, "cache hit: $dest (${dest.length()} bytes)")
            return@withContext dest
        }

        Log.d(TAG, "downloading $url → $dest")
        val request = Request.Builder().url(url).build()
        client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IOException("HTTP ${resp.code} ${resp.message}")
            }
            val body = resp.body ?: throw IOException("Empty response body")
            // Stream to a .part sibling then atomic-rename, so a half-written
            // file never looks like a valid cached copy on the next open.
            val partFile = File(keyDir, "$safeName.part")
            body.byteStream().use { input ->
                partFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            if (!partFile.renameTo(dest)) {
                // Some FS (rare) refuse rename-over; fall back to copy+delete.
                partFile.inputStream().use { i -> dest.outputStream().use { o -> i.copyTo(o) } }
                partFile.delete()
            }
        }

        Log.d(TAG, "downloaded ${dest.length()} bytes to $dest")
        dest
    }

    /**
     * Clear all cached downloads. Not wired into any UI right now; kept as
     * an escape hatch for future "清理缓存" functionality.
     */
    fun clearCache(context: Context) {
        val cacheRoot = File(context.cacheDir, CACHE_SUBDIR)
        if (cacheRoot.exists()) {
            cacheRoot.deleteRecursively()
        }
    }

    /**
     * Derive a short, filesystem-safe key from a URL so we can give each
     * unique URL its own cache subdirectory without dealing with path
     * escaping for query strings, tokens, etc.
     */
    private fun urlKey(url: String): String {
        val md = MessageDigest.getInstance("SHA-1")
        val digest = md.digest(url.toByteArray(Charsets.UTF_8))
        // First 12 hex chars are plenty to avoid collisions in a local cache.
        return digest.joinToString("") { "%02x".format(it) }.take(12)
    }

    /**
     * Strip characters that Android filesystems or file pickers dislike
     * (slashes, colons, null bytes, control chars) while keeping the
     * extension intact so ACTION_VIEW can still sniff the right app to open
     * with.
     */
    private fun sanitizeFilename(name: String): String {
        val cleaned = name
            .replace(Regex("[\\\\/:*?\"<>|\u0000-\u001F]"), "_")
            .trim()
            .trim('.')
        return cleaned.ifEmpty { "download" }
    }
}

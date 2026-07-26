package com.example.pet_android.data.network

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/**
 * Records PCM audio at 16kHz mono 16-bit, the format required by Baidu Speech REST API.
 *
 * Usage:
 * 1. Call [startRecording] to begin capturing audio.
 * 2. Call [stopRecording] to stop and get the raw PCM byte array.
 * 3. Call [release] when done.
 */
class AudioRecorder(private val context: Context) {

    companion object {
        private const val TAG = "AudioRecorder"
        const val SAMPLE_RATE = 16000
        private const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
        private const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT
    }

    private var audioRecord: AudioRecord? = null
    private var isRecording = false
    private var recordingThread: Thread? = null
    private val audioBuffer = ByteArrayOutputStream()

    /**
     * Start recording audio. Returns true if recording started successfully.
     */
    fun startRecording(): Boolean {
        if (isRecording) {
            Log.w(TAG, "Already recording, ignoring startRecording call")
            return true
        }

        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            Log.e(TAG, "RECORD_AUDIO permission not granted")
            return false
        }

        val bufferSize = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT)
        if (bufferSize == AudioRecord.ERROR || bufferSize == AudioRecord.ERROR_BAD_VALUE) {
            Log.e(TAG, "Invalid buffer size: $bufferSize")
            return false
        }

        try {
            audioRecord = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                CHANNEL_CONFIG,
                AUDIO_FORMAT,
                bufferSize * 2
            )

            if (audioRecord?.state != AudioRecord.STATE_INITIALIZED) {
                Log.e(TAG, "AudioRecord failed to initialize")
                audioRecord?.release()
                audioRecord = null
                return false
            }

            audioBuffer.reset()
            audioRecord?.startRecording()
            isRecording = true

            // Read audio data in a background thread
            recordingThread = Thread {
                val buffer = ByteArray(bufferSize)
                while (isRecording) {
                    val bytesRead = audioRecord?.read(buffer, 0, buffer.size) ?: -1
                    if (bytesRead > 0) {
                        synchronized(audioBuffer) {
                            audioBuffer.write(buffer, 0, bytesRead)
                        }
                    }
                }
            }.apply {
                name = "AudioRecorderThread"
                start()
            }

            Log.d(TAG, "Recording started (sampleRate=$SAMPLE_RATE, bufferSize=$bufferSize)")
            return true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start recording", e)
            audioRecord?.release()
            audioRecord = null
            isRecording = false
            return false
        }
    }

    /**
     * Stop recording and return the captured PCM audio data.
     * Returns null if no audio was captured.
     */
    suspend fun stopRecording(): ByteArray? = withContext(Dispatchers.IO) {
        if (!isRecording) {
            Log.w(TAG, "Not recording, ignoring stopRecording call")
            return@withContext null
        }

        isRecording = false

        try {
            recordingThread?.join(2000)
        } catch (e: InterruptedException) {
            Log.w(TAG, "Recording thread interrupted", e)
        }
        recordingThread = null

        try {
            audioRecord?.stop()
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping AudioRecord", e)
        }

        audioRecord?.release()
        audioRecord = null

        val data = synchronized(audioBuffer) {
            audioBuffer.toByteArray()
        }

        Log.d(TAG, "Recording stopped, captured ${data.size} bytes (${data.size / (SAMPLE_RATE * 2.0)}s)")

        if (data.isEmpty()) null else data
    }

    /**
     * Whether the recorder is currently capturing audio.
     */
    fun isRecording(): Boolean = isRecording

    /**
     * Release all resources.
     */
    fun release() {
        isRecording = false
        try {
            recordingThread?.join(1000)
        } catch (_: InterruptedException) {}
        recordingThread = null
        audioRecord?.release()
        audioRecord = null
        audioBuffer.reset()
    }
}

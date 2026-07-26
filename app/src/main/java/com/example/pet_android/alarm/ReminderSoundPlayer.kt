package com.example.pet_android.alarm

import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.example.pet_android.PetApplication

/**
 * Plays the system alarm/notification ringtone when a reminder fires.
 *
 * Uses [RingtoneManager] to get the default alarm sound and plays it
 * for a limited duration (10 seconds) to avoid annoying the user.
 */
object ReminderSoundPlayer {

    private const val TAG = "ReminderSoundPlayer"

    /** Maximum duration to play the reminder sound (milliseconds). */
    private const val MAX_PLAY_DURATION_MS = 10_000L

    private var currentRingtone: Ringtone? = null
    private val handler = Handler(Looper.getMainLooper())

    /**
     * Play the system alarm ringtone.
     * If a ringtone is already playing, it will be stopped first.
     * The sound automatically stops after [MAX_PLAY_DURATION_MS].
     */
    fun playReminderSound() {
        val context = PetApplication.appContext ?: run {
            Log.w(TAG, "Cannot play sound: appContext is null")
            return
        }

        // Stop any currently playing ringtone
        stopSound()

        try {
            // Try alarm sound first, fall back to notification sound
            var uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            var ringtone = RingtoneManager.getRingtone(context, uri)

            if (ringtone == null) {
                uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ringtone = RingtoneManager.getRingtone(context, uri)
            }

            if (ringtone == null) {
                Log.w(TAG, "No alarm or notification ringtone available")
                return
            }

            // Set audio attributes for alarm usage
            ringtone.audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()

            currentRingtone = ringtone
            ringtone.play()
            Log.i(TAG, "Reminder sound started playing")

            // Auto-stop after max duration
            handler.postDelayed({
                stopSound()
            }, MAX_PLAY_DURATION_MS)

        } catch (e: Exception) {
            Log.e(TAG, "Failed to play reminder sound", e)
        }
    }

    /**
     * Stop the currently playing ringtone, if any.
     */
    fun stopSound() {
        try {
            currentRingtone?.let {
                if (it.isPlaying) {
                    it.stop()
                    Log.d(TAG, "Reminder sound stopped")
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error stopping ringtone", e)
        }
        currentRingtone = null
        handler.removeCallbacksAndMessages(null)
    }
}

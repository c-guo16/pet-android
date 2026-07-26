package com.example.pet_android.ui.cron

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.pet_android.PetApplication
import com.example.pet_android.data.model.WsIncomingMessage
import com.example.pet_android.data.repository.ChatRepository
import com.example.pet_android.data.repository.SettingsRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * ViewModel for the scheduled cron jobs screen.
 * Reads the global cron job snapshot from [ChatRepository] and exposes
 * a refresh action that triggers a server-side list request.
 */
class CronJobsViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        private const val TAG = "CronJobsViewModel"
        private const val REFRESH_TIMEOUT_MS = 10_000L
    }

    private val settingsRepository =
        PetApplication.settingsRepository ?: SettingsRepository(application)
    private val chatRepository =
        PetApplication.chatRepository
            ?: ChatRepository(settingsRepository, PetApplication.historyRepository)

    /** Latest snapshot from the server. Null means "never fetched yet". */
    val snapshot: StateFlow<WsIncomingMessage.CronJobsReply?> = chatRepository.cronJobsSnapshot

    /** Loading flag while waiting for the server reply. */
    val loading: StateFlow<Boolean> = chatRepository.cronJobsLoading

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    init {
        // Trigger an initial refresh on first entry into the screen.
        refresh()
    }

    /**
     * Request a fresh snapshot from the server via the repository.
     * If no authenticated WebSocket is available, an error message is surfaced.
     */
    fun refresh() {
        _errorMessage.value = null
        val sent = chatRepository.requestCronJobs()
        if (!sent) {
            _errorMessage.value = "当前未连接到服务器，无法获取定时任务列表"
            Log.w(TAG, "refresh: no authenticated WebSocket")
            return
        }
        // Auto-clear loading after timeout in case no reply arrives
        viewModelScope.launch {
            delay(REFRESH_TIMEOUT_MS)
            if (loading.value) {
                _errorMessage.value = "请求超时，请稍后重试"
                // Loading flag is owned by the repository; we can't reset it here
                // cleanly, but a subsequent reply will flip it back to false.
            }
        }
    }

    /** Clear the currently displayed error, typically after it has been shown. */
    fun clearError() {
        _errorMessage.value = null
    }
}

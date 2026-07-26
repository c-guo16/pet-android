package com.example.pet_android.ui.gallery

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.pet_android.data.repository.CloudGalleryRepository
import com.example.pet_android.data.repository.CloudImage
import com.example.pet_android.data.repository.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * UI state for the cloud gallery screen.
 */
data class CloudGalleryUiState(
    val images: List<CloudImage> = emptyList(),
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val isRefreshing: Boolean = false,
    val isDeleting: Boolean = false,
    val error: String? = null,
    val currentPage: Int = 0,
    val totalPages: Int = 0,
    val total: Int = 0,
    val hasMore: Boolean = true,
    val selectionMode: Boolean = false,
    val selectedImages: Set<String> = emptySet() // key = "filename|savedAt"
)

/**
 * ViewModel for the cloud gallery screen.
 * Manages paginated loading of cloud images from the backend API.
 */
class CloudGalleryViewModel(application: Application) : AndroidViewModel(application) {

    private val settingsRepository = SettingsRepository(application)
    private val cloudGalleryRepository = CloudGalleryRepository(settingsRepository)

    private val _uiState = MutableStateFlow(CloudGalleryUiState())
    val uiState: StateFlow<CloudGalleryUiState> = _uiState.asStateFlow()

    private val pageSize = 20

    /** Resolved family role used as the member filter for cloud API. */
    private var currentMember: String = ""

    /** Generate a unique key for a CloudImage for selection tracking. */
    private fun imageKey(image: CloudImage): String = "${image.filename}|${image.savedAt}"

    init {
        loadFirstPage()
    }

    /**
     * Load the first page of images (initial load).
     */
    fun loadFirstPage() {
        if (_uiState.value.isLoading) return

        _uiState.value = _uiState.value.copy(
            isLoading = true,
            error = null
        )

        viewModelScope.launch {
            try {
                val wsUrl = settingsRepository.wsUrlFlow.first()
                // Resolve family role for member filtering
                currentMember = settingsRepository.familyRoleFlow.first()
                val response = cloudGalleryRepository.fetchCloudImages(
                    wsUrl = wsUrl,
                    page = 1,
                    pageSize = pageSize,
                    member = currentMember
                )
                _uiState.value = CloudGalleryUiState(
                    images = response.images,
                    isLoading = false,
                    currentPage = response.page,
                    totalPages = response.totalPages,
                    total = response.total,
                    hasMore = response.page < response.totalPages
                )
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    error = e.message ?: "Failed to load images"
                )
            }
        }
    }

    /**
     * Load the next page of images (triggered by scroll-to-bottom).
     */
    fun loadNextPage() {
        val state = _uiState.value
        if (state.isLoadingMore || !state.hasMore) return

        _uiState.value = state.copy(isLoadingMore = true)

        viewModelScope.launch {
            try {
                val wsUrl = settingsRepository.wsUrlFlow.first()
                val nextPage = state.currentPage + 1
                val response = cloudGalleryRepository.fetchCloudImages(
                    wsUrl = wsUrl,
                    page = nextPage,
                    pageSize = pageSize,
                    member = currentMember
                )
                _uiState.value = _uiState.value.copy(
                    images = _uiState.value.images + response.images,
                    isLoadingMore = false,
                    currentPage = response.page,
                    totalPages = response.totalPages,
                    total = response.total,
                    hasMore = response.page < response.totalPages
                )
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isLoadingMore = false,
                    error = e.message ?: "Failed to load more images"
                )
            }
        }
    }

    /**
     * Refresh the gallery from the beginning (pull-to-refresh).
     */
    fun refresh() {
        _uiState.value = _uiState.value.copy(
            isRefreshing = true,
            error = null
        )

        viewModelScope.launch {
            try {
                val wsUrl = settingsRepository.wsUrlFlow.first()
                // Re-read family role in case it changed
                currentMember = settingsRepository.familyRoleFlow.first()
                val response = cloudGalleryRepository.fetchCloudImages(
                    wsUrl = wsUrl,
                    page = 1,
                    pageSize = pageSize,
                    member = currentMember
                )
                _uiState.value = CloudGalleryUiState(
                    images = response.images,
                    isRefreshing = false,
                    currentPage = response.page,
                    totalPages = response.totalPages,
                    total = response.total,
                    hasMore = response.page < response.totalPages
                )
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isRefreshing = false,
                    error = e.message ?: "Failed to refresh images"
                )
            }
        }
    }

    /**
     * Build the full HTTP URL for a cloud image's media token path.
     */
    suspend fun buildMediaUrl(tokenPath: String): String {
        val wsUrl = settingsRepository.wsUrlFlow.first()
        return cloudGalleryRepository.buildMediaUrl(wsUrl, tokenPath)
    }

    // ── Selection mode ──────────────────────────────────────────────

    /**
     * Enter selection mode (triggered by long-press on an image).
     */
    fun enterSelectionMode(image: CloudImage) {
        _uiState.value = _uiState.value.copy(
            selectionMode = true,
            selectedImages = setOf(imageKey(image))
        )
    }

    /**
     * Toggle selection of an image.
     */
    fun toggleImageSelection(image: CloudImage) {
        val key = imageKey(image)
        val current = _uiState.value.selectedImages.toMutableSet()
        if (current.contains(key)) {
            current.remove(key)
        } else {
            current.add(key)
        }
        // Exit selection mode if nothing is selected
        if (current.isEmpty()) {
            _uiState.value = _uiState.value.copy(
                selectionMode = false,
                selectedImages = emptySet()
            )
        } else {
            _uiState.value = _uiState.value.copy(selectedImages = current)
        }
    }

    /**
     * Check if an image is currently selected.
     */
    fun isImageSelected(image: CloudImage): Boolean {
        return _uiState.value.selectedImages.contains(imageKey(image))
    }

    /**
     * Exit selection mode and clear all selections.
     */
    fun exitSelectionMode() {
        _uiState.value = _uiState.value.copy(
            selectionMode = false,
            selectedImages = emptySet()
        )
    }

    /**
     * Select all currently loaded images.
     */
    fun selectAll() {
        _uiState.value = _uiState.value.copy(
            selectedImages = _uiState.value.images.map { imageKey(it) }.toSet()
        )
    }

    /**
     * Delete all selected images from the cloud.
     */
    fun deleteSelectedImages() {
        val state = _uiState.value
        if (state.selectedImages.isEmpty() || state.isDeleting) return

        val selectedKeys = state.selectedImages
        val imagesToDelete = state.images.filter { selectedKeys.contains(imageKey(it)) }

        if (imagesToDelete.isEmpty()) return

        _uiState.value = state.copy(isDeleting = true)

        viewModelScope.launch {
            try {
                val wsUrl = settingsRepository.wsUrlFlow.first()
                val response = cloudGalleryRepository.deleteCloudImages(wsUrl, imagesToDelete)

                if (response.success) {
                    // Remove deleted images from local state
                    val remainingImages = state.images.filter { !selectedKeys.contains(imageKey(it)) }
                    _uiState.value = _uiState.value.copy(
                        images = remainingImages,
                        total = _uiState.value.total - response.deletedCount,
                        isDeleting = false,
                        selectionMode = false,
                        selectedImages = emptySet(),
                        error = null
                    )
                } else {
                    _uiState.value = _uiState.value.copy(
                        isDeleting = false,
                        error = "删除失败"
                    )
                }
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isDeleting = false,
                    error = e.message ?: "删除失败"
                )
            }
        }
    }
}

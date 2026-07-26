package com.example.pet_android.ui.gallery

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import android.widget.Toast
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import com.example.pet_android.data.repository.CloudImage
import com.example.pet_android.util.ImageDownloadHelper
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope


/**
 * Cloud gallery screen displaying uploaded images in a grid layout,
 * grouped by date, with pull-to-refresh and infinite scroll pagination.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CloudGalleryScreen(
    viewModel: CloudGalleryViewModel,
    onNavigateBack: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    val gridState = rememberLazyGridState()

    // Full-screen image preview state
    var previewImageUrl by remember { mutableStateOf<String?>(null) }
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current

    // Delete confirmation dialog state
    var showDeleteConfirmDialog by remember { mutableStateOf(false) }

    // Auto-refresh when entering the screen (ViewModel is cached at Activity level,
    // so init{} only runs once; this ensures fresh data on every navigation)
    LaunchedEffect(Unit) {
        if (!uiState.isLoading && !uiState.isRefreshing) {
            viewModel.refresh()
        }
    }

    // Detect when user scrolls near the bottom to trigger loading more
    val shouldLoadMore by remember {
        derivedStateOf {
            val layoutInfo = gridState.layoutInfo
            val totalItems = layoutInfo.totalItemsCount
            val lastVisibleItem = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            lastVisibleItem >= totalItems - 6 // Load more when 6 items from the end
        }
    }

    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore && uiState.hasMore && !uiState.isLoadingMore && !uiState.isLoading) {
            viewModel.loadNextPage()
        }
    }

    // Group images by dateFolder for section headers
    val groupedImages = remember(uiState.images) {
        uiState.images.groupBy { it.dateFolder }.toSortedMap(compareByDescending { it })
    }

    // Build a flat list of items: headers + images
    val flatItems = remember(groupedImages) {
        val items = mutableListOf<GalleryItem>()
        for ((dateFolder, images) in groupedImages) {
            items.add(GalleryItem.Header(dateFolder, images.size))
            images.forEach { items.add(GalleryItem.Image(it)) }
        }
        items
    }

    // Handle back press to exit selection mode first
    androidx.activity.compose.BackHandler(enabled = uiState.selectionMode) {
        viewModel.exitSelectionMode()
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            if (uiState.selectionMode) {
                // Selection mode top bar
                TopAppBar(
                    title = {
                        Text(
                            text = "已选择 ${uiState.selectedImages.size} 张",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold
                            )
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = { viewModel.exitSelectionMode() }) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "取消选择"
                            )
                        }
                    },
                    actions = {
                        // Select all button
                        TextButton(onClick = { viewModel.selectAll() }) {
                            Text("全选")
                        }
                        // Delete button
                        IconButton(
                            onClick = { showDeleteConfirmDialog = true },
                            enabled = uiState.selectedImages.isNotEmpty() && !uiState.isDeleting
                        ) {
                            if (uiState.isDeleting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.error
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = "删除",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.3f)
                    )
                )
            } else {
                // Normal top bar
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = "云端相册 ☁️",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold
                                )
                            )
                            if (uiState.total > 0) {
                                Text(
                                    text = "${uiState.total} 张照片",
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                )
                            }
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onNavigateBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "返回"
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                )
            }
        }
    ) { paddingValues ->
        PullToRefreshBox(
            isRefreshing = uiState.isRefreshing,
            onRefresh = { viewModel.refresh() },
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            when {
                // Initial loading
                uiState.isLoading && uiState.images.isEmpty() -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(40.dp)
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = "加载中...",
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            )
                        }
                    }
                }

                // Error with no images loaded
                uiState.error != null && uiState.images.isEmpty() -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "😔",
                                fontSize = 48.sp
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = uiState.error ?: "加载失败",
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    color = MaterialTheme.colorScheme.error
                                ),
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 32.dp)
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            TextButton(onClick = { viewModel.loadFirstPage() }) {
                                Text("重试")
                            }
                        }
                    }
                }

                // Empty state
                !uiState.isLoading && uiState.images.isEmpty() -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "☁️",
                                fontSize = 48.sp
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = "云端还没有照片",
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "上传图片并保存到云盘后会在这里展示",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                )
                            )
                        }
                    }
                }

                // Image grid
                else -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        state = gridState,
                        contentPadding = PaddingValues(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        for (item in flatItems) {
                            when (item) {
                                is GalleryItem.Header -> {
                                    item(
                                        span = { GridItemSpan(maxLineSpan) },
                                        key = "header-${item.dateFolder}"
                                    ) {
                                        DateSectionHeader(
                                            dateFolder = item.dateFolder,
                                            count = item.count
                                        )
                                    }
                                }
                                is GalleryItem.Image -> {
                                    item(key = "img-${item.cloudImage.savedAt}-${item.cloudImage.filename}") {
                                        CloudImageThumbnail(
                                            image = item.cloudImage,
                                            viewModel = viewModel,
                                            isSelectionMode = uiState.selectionMode,
                                            isSelected = viewModel.isImageSelected(item.cloudImage),
                                            onClick = { fullUrl ->
                                                if (uiState.selectionMode) {
                                                    viewModel.toggleImageSelection(item.cloudImage)
                                                } else {
                                                    previewImageUrl = fullUrl
                                                }
                                            },
                                            onLongClick = {
                                                if (!uiState.selectionMode) {
                                                    viewModel.enterSelectionMode(item.cloudImage)
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        // Loading more indicator
                        if (uiState.isLoadingMore) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(24.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }

                        // "No more" indicator
                        if (!uiState.hasMore && uiState.images.isNotEmpty()) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Text(
                                    text = "— 已经到底了 —",
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                    ),
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Delete confirmation dialog
    if (showDeleteConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirmDialog = false },
            title = { Text("确认删除") },
            text = {
                Text("确定要删除选中的 ${uiState.selectedImages.size} 张图片吗？\n\n此操作不可撤销，图片将从云盘中永久删除。")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirmDialog = false
                        viewModel.deleteSelectedImages()
                    }
                ) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirmDialog = false }) {
                    Text("取消")
                }
            }
        )
    }

    // Show toast when delete completes with error
    LaunchedEffect(uiState.error, uiState.isDeleting) {
        if (!uiState.isDeleting && uiState.error != null && uiState.images.isNotEmpty()) {
            Toast.makeText(context, uiState.error, Toast.LENGTH_SHORT).show()
        }
    }

    // Full-screen image preview dialog
    if (previewImageUrl != null) {
        FullScreenImagePreview(
            imageUrl = previewImageUrl!!,
            onDismiss = { previewImageUrl = null },
            onDownload = { url ->
                coroutineScope.launch {
                    val success = ImageDownloadHelper.saveImageFromUrl(context, url)
                    val msg = if (success) "图片已保存到相册" else "保存失败"
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }
            }
        )
    }
}

/**
 * Sealed class representing items in the flat gallery grid list.
 */
private sealed class GalleryItem {
    data class Header(val dateFolder: String, val count: Int) : GalleryItem()
    data class Image(val cloudImage: CloudImage) : GalleryItem()
}

/**
 * Date section header displayed as a full-width row in the grid.
 */
@Composable
private fun DateSectionHeader(dateFolder: String, count: Int) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp)
    ) {
        Text(
            text = "📅 $dateFolder",
            style = MaterialTheme.typography.titleSmall.copy(
                fontWeight = FontWeight.Bold
            )
        )
        Text(
            text = "$count 张",
            style = MaterialTheme.typography.bodySmall.copy(
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
            )
        )
    }
}

/**
 * A single image thumbnail in the gallery grid with selection support.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CloudImageThumbnail(
    image: CloudImage,
    viewModel: CloudGalleryViewModel,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onClick: (String) -> Unit,
    onLongClick: () -> Unit
) {
    var thumbUrl by remember { mutableStateOf<String?>(null) }
    var fullUrl by remember { mutableStateOf<String?>(null) }

    // Resolve both thumbnail URL and full URL when the composable enters composition
    LaunchedEffect(image.url, image.thumbnailUrl) {
        thumbUrl = viewModel.buildMediaUrl(image.thumbnailUrl)
        fullUrl = viewModel.buildMediaUrl(image.url)
    }

    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .then(
                if (isSelected) {
                    Modifier.border(
                        width = 3.dp,
                        color = MaterialTheme.colorScheme.primary,
                        shape = RoundedCornerShape(8.dp)
                    )
                } else Modifier
            )
            .combinedClickable(
                onClick = { fullUrl?.let { onClick(it) } },
                onLongClick = onLongClick
            )
    ) {
        if (thumbUrl != null) {
            AsyncImage(
                model = thumbUrl,
                contentDescription = image.keywords.joinToString(", "),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            // Placeholder while resolving URL
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        // Selection overlay and checkbox
        if (isSelectionMode) {
            // Semi-transparent overlay when selected
            if (isSelected) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.2f))
                )
            }

            // Selection indicator (top-right corner)
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
            ) {
                if (isSelected) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = "已选择",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .size(24.dp)
                            .background(
                                color = Color.White,
                                shape = CircleShape
                            )
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .border(
                                width = 2.dp,
                                color = Color.White.copy(alpha = 0.8f),
                                shape = CircleShape
                            )
                    )
                }
            }
        }
    }
}

/**
 * Full-screen image preview dialog with tap-to-dismiss and long-press-to-download.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FullScreenImagePreview(
    imageUrl: String,
    onDismiss: () -> Unit,
    onDownload: (String) -> Unit = {}
) {
    var isLoading by remember { mutableStateOf(true) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.9f))
                .combinedClickable(
                    onClick = { onDismiss() },
                    onLongClick = { onDownload(imageUrl) }
                ),
            contentAlignment = Alignment.Center
        ) {
            // Loading indicator shown while original image is loading
            if (isLoading) {
                CircularProgressIndicator(
                    color = MaterialTheme.colorScheme.inversePrimary,
                    modifier = Modifier.size(40.dp)
                )
            }

            AsyncImage(
                model = imageUrl,
                contentDescription = "Full-screen preview",
                contentScale = ContentScale.Fit,
                onSuccess = { isLoading = false },
                onError = { isLoading = false },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
            )

        }
    }
}

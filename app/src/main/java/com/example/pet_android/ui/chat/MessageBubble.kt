package com.example.pet_android.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.pet_android.data.model.Agent
import com.example.pet_android.data.model.AgentFile
import com.example.pet_android.data.model.ChatMessage
import com.example.pet_android.data.model.MessageType
import com.example.pet_android.ui.theme.AgentBubbleColor
import com.example.pet_android.ui.theme.AyaBubbleTint
import com.example.pet_android.ui.theme.ChisatoBubbleTint
import com.example.pet_android.ui.theme.ErrorBubbleColor
import com.example.pet_android.ui.theme.ErrorTextColor
import com.example.pet_android.ui.theme.KasumiBubbleTint
import com.example.pet_android.ui.theme.LocalAccentColor
import com.example.pet_android.ui.theme.NeutralHairline
import com.example.pet_android.ui.theme.NeutralInk
import com.example.pet_android.ui.theme.NeutralInkSoft
import com.example.pet_android.ui.theme.NeutralMuted
import com.example.pet_android.ui.theme.NeutralSurfaceAlt
import com.example.pet_android.ui.theme.ThanosBubbleTint
import com.example.pet_android.ui.theme.ThinkingBlockColor
import com.example.pet_android.ui.theme.UserAvatarBg
import com.example.pet_android.ui.theme.UserBubbleColor
import android.widget.Toast
import android.net.Uri
import android.content.Intent
import androidx.compose.ui.graphics.vector.ImageVector
import coil.compose.AsyncImage
import com.example.pet_android.util.FileDownloader
import com.example.pet_android.util.ImageDownloadHelper
import androidx.core.content.FileProvider
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineScope
import java.io.File
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * Renders a single chat message bubble.
 * Handles user messages, agent replies, stream blocks, tool status, and errors.
 */
@Composable
fun MessageBubble(
    message: ChatMessage,
    modifier: Modifier = Modifier
) {
    val agent = Agent.findById(message.agentId)

    // Full-screen image preview state shared across all bubble types
    var previewImageModel by remember { mutableStateOf<Any?>(null) }
    var previewIsDataUrl by remember { mutableStateOf(false) }
    val previewCoroutineScope = rememberCoroutineScope()
    val previewContext = LocalContext.current

    when (message.messageType) {
        MessageType.TEXT, MessageType.STREAM_DELTA -> {
            if (message.isUser) {
                UserMessageBubble(message, modifier, onImageClick = { model ->
                    previewImageModel = model
                    previewIsDataUrl = false
                })
            } else {
                AgentMessageBubble(message, agent, modifier)
            }
        }
        MessageType.IMAGE_BATCH -> {
            ImageBatchBubble(message, modifier, onImageClick = { model ->
                previewImageModel = model
                previewIsDataUrl = false
            })
        }
        MessageType.IMAGE_REPLY -> {
            AgentImageReplyBubble(message, agent, modifier, onImageClick = { model, isDataUrl ->
                previewImageModel = model
                previewIsDataUrl = isDataUrl
            })
        }
        MessageType.FILE_REPLY -> {
            AgentFileReplyBubble(message, agent, modifier)
        }
        // STREAM_BLOCK, TOOL_STATUS, THINKING_PROCESS —hidden (no UI)
        MessageType.STREAM_BLOCK -> { /* no-op */ }
        MessageType.TOOL_STATUS -> { /* no-op */ }
        MessageType.THINKING_PROCESS -> { /* no-op */ }
        MessageType.ERROR -> {
            ErrorBubble(message, modifier)
        }
    }

    // Full-screen image preview dialog
    if (previewImageModel != null) {
        FullScreenImagePreviewDialog(
            imageModel = previewImageModel!!,
            isDataUrl = previewIsDataUrl,
            onDismiss = { previewImageModel = null },
            onDownload = { model, isData ->
                previewCoroutineScope.launch {
                    val success = when {
                        isData -> ImageDownloadHelper.saveImageFromDataUrl(
                            previewContext, model as String
                        )
                        model is String && model.startsWith("http") -> ImageDownloadHelper.saveImageFromUrl(
                            previewContext, model
                        )
                        model is String -> ImageDownloadHelper.saveImageFromUri(
                            previewContext, Uri.parse(model)
                        )
                        else -> false
                    }
                    val msg = if (success) "图片已保存到相册" else "保存失败"
                    Toast.makeText(previewContext, msg, Toast.LENGTH_SHORT).show()
                }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun UserMessageBubble(
    message: ChatMessage,
    modifier: Modifier = Modifier,
    onImageClick: (Any) -> Unit = {}
) {
    val clipboardManager = LocalClipboardManager.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()
    var showImageMenu by remember { mutableStateOf(false) }

    val accent = LocalAccentColor.current
    // Pick readable text color on top of the accent (white, unless accent is bright like gold)
    val luminance = 0.299f * accent.red + 0.587f * accent.green + 0.114f * accent.blue
    val onAccent = if (luminance > 0.65f) Color(0xFF1F1F23) else Color.White

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.Bottom
    ) {
        // User bubble area — no avatar needed in minimal style
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .widthIn(max = 280.dp),
            horizontalAlignment = Alignment.End
        ) {
            // Display image if present
            if (message.imageUri != null) {
                Box {
                    AsyncImage(
                        model = message.imageUri,
                        contentDescription = "Sent image",
                        modifier = Modifier
                            .widthIn(max = 280.dp)
                            .heightIn(max = 200.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .combinedClickable(
                                onClick = { message.imageUri?.let { onImageClick(it) } },
                                onLongClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    showImageMenu = true
                                }
                            ),
                        contentScale = ContentScale.Fit
                    )
                    DropdownMenu(
                        expanded = showImageMenu,
                        onDismissRequest = { showImageMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("\u2B07\uFE0F \u4FDD\u5B58\u5230\u76F8\u518C") },
                            onClick = {
                                showImageMenu = false
                                coroutineScope.launch {
                                    val success = ImageDownloadHelper.saveImageFromUri(
                                        context, Uri.parse(message.imageUri)
                                    )
                                    val msg = if (success) "\u56FE\u7247\u5DF2\u4FDD\u5B58\u5230\u76F8\u518C" else "\u4FDD\u5B58\u5931\u8D25"
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                }
                            }
                        )
                    }
                }
                if (message.text.isNotBlank() && message.text != "[Image]") {
                    Spacer(modifier = Modifier.height(4.dp))
                }
            }

            // Display text (skip if it's just the placeholder)
            if (message.text.isNotBlank() && message.text != "[Image]") {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .background(accent.copy(alpha = 0.88f))
                        .combinedClickable(
                            onClick = {},
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                clipboardManager.setText(AnnotatedString(message.text))
                                Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
                            }
                        )
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = message.text,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            color = onAccent,
                            lineHeight = 20.sp
                        )
                    )
                }
            } else if (message.imageUri == null) {
                // Fallback: show text even if it's "[Image]" when no image URI
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .background(accent.copy(alpha = 0.88f))
                        .combinedClickable(
                            onClick = {},
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                clipboardManager.setText(AnnotatedString(message.text))
                                Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
                            }
                        )
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = message.text,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            color = onAccent,
                            lineHeight = 20.sp
                        )
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun ImageBatchBubble(
    message: ChatMessage,
    modifier: Modifier = Modifier,
    onImageClick: (Any) -> Unit = {}
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.End
    ) {
        Column(
            modifier = Modifier.widthIn(max = 280.dp),
            horizontalAlignment = Alignment.End
        ) {
            // Image thumbnail grid
            val imageUris = message.imageUris ?: emptyList()
            if (imageUris.isNotEmpty()) {
                FlowRow(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(UserBubbleColor.copy(alpha = 0.1f))
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    // Show max 6 thumbnails, with a "+N" overlay on the last one if more
                    val maxShow = 6
                    val showUris = imageUris.take(maxShow)
                    val remaining = imageUris.size - maxShow

                    showUris.forEachIndexed { index, uri ->
                        var showMenu by remember { mutableStateOf(false) }
                        Box(
                            modifier = Modifier
                                .size(80.dp)
                                .clip(RoundedCornerShape(8.dp))
                        ) {
                            AsyncImage(
                                model = uri,
                                contentDescription = "Image ${index + 1}",
                                modifier = Modifier
                                    .size(80.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .combinedClickable(
                                        onClick = { onImageClick(uri) },
                                        onLongClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            showMenu = true
                                        }
                                    ),
                                contentScale = ContentScale.Crop
                            )
                            // Show "+N more" overlay on last thumbnail
                            if (index == maxShow - 1 && remaining > 0) {
                                Box(
                                    modifier = Modifier
                                        .size(80.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color.Black.copy(alpha = 0.5f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "+$remaining",
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            color = Color.White,
                                            fontWeight = FontWeight.Bold
                                        )
                                    )
                                }
                            }
                            DropdownMenu(
                                expanded = showMenu,
                                onDismissRequest = { showMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("\u2B07\uFE0F \u4FDD\u5B58\u5230\u76F8\u518C") },
                                    onClick = {
                                        showMenu = false
                                        coroutineScope.launch {
                                            val success = ImageDownloadHelper.saveImageFromUri(
                                                context, Uri.parse(uri)
                                            )
                                            val msg = if (success) "\u56FE\u7247\u5DF2\u4FDD\u5B58\u5230\u76F8\u518C" else "\u4FDD\u5B58\u5931\u8D25"
                                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
            }

            // Summary text bubble
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp, 4.dp, 16.dp, 16.dp))
                    .background(UserBubbleColor.copy(alpha = 0.80f))
                    .padding(12.dp)
            ) {
                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodyMedium.copy(color = Color.White)
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AgentMessageBubble(
    message: ChatMessage,
    agent: Agent?,
    modifier: Modifier = Modifier
) {
    val clipboardManager = LocalClipboardManager.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val accent = LocalAccentColor.current
    // Per-agent tint for the bubble. We want Live2D to softly show through the
    // message surface (glassy / translucent card feel) rather than a hard white
    // panel that blocks the character art behind. So we use a translucent wash:
    //   1. compositeOverWhite gives a readable pastel base so text stays legible
    //   2. .copy(alpha = 0.78f) then lets ~22% of the Live2D background bleed
    //      through — enough to feel integrated, not so much that text is muddy.
    val bubbleBg = accent.copy(alpha = 0.14f)
        .compositeOverWhite()
        .copy(alpha = 0.78f)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.Start,
        verticalAlignment = Alignment.Top
    ) {
        // Small circular avatar bubble — shows the agent's portrait image.
        // Gives each message a clear "who is speaking" anchor. Falls back to
        // an accent-tinted emoji circle if the agent is unknown.
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = 0.22f)),
            contentAlignment = Alignment.Center
        ) {
            if (agent != null) {
                Image(
                    painter = painterResource(id = agent.avatarRes),
                    contentDescription = agent.displayName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Text(
                    text = "\uD83E\uDD16",
                    fontSize = 18.sp
                )
            }
        }

        Spacer(modifier = Modifier.width(8.dp))

        Column(
            modifier = Modifier.weight(1f, fill = false).widthIn(max = 300.dp)
        ) {
            // Agent name — colored with the accent so each agent "owns" their reply.
            Text(
                text = agent?.displayName ?: message.agentId,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp,
                    color = accent,
                    letterSpacing = 0.3.sp
                ),
                modifier = Modifier.padding(start = 4.dp, bottom = 4.dp)
            )

            // Message body — soft accent-tinted bubble with a distinctive top-left corner.
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 18.dp, bottomEnd = 18.dp, bottomStart = 18.dp))
                    .background(bubbleBg)
                    .combinedClickable(
                        onClick = {},
                        onLongClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            clipboardManager.setText(AnnotatedString(message.text))
                            Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
                        }
                    )
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                if (message.isComplete && message.messageType == MessageType.TEXT) {
                    MarkdownText(
                        text = message.text,
                        color = NeutralInk
                    )
                } else {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = message.text,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                color = NeutralInk,
                                lineHeight = 22.sp
                            )
                        )
                        if (!message.isComplete) {
                            BlinkingCursor()
                        }
                    }
                }
            }
        }
    }
}

/**
 * Flattens a semi-transparent color over a white base. Used so a 10%-alpha accent
 * becomes a crisp solid wash that reads well on top of the Live2D background.
 */
private fun Color.compositeOverWhite(): Color {
    val a = alpha
    return Color(
        red = red * a + 1f * (1f - a),
        green = green * a + 1f * (1f - a),
        blue = blue * a + 1f * (1f - a),
        alpha = 1f
    )
}

@Composable
private fun BlinkingCursor() {
    val accent = LocalAccentColor.current
    val infiniteTransition = rememberInfiniteTransition(label = "cursor")
    val alpha by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(500),
            repeatMode = RepeatMode.Reverse
        ),
        label = "cursorAlpha"
    )

    Text(
        text = "▌",
        style = MaterialTheme.typography.bodyMedium.copy(
            color = accent
        ),
        modifier = Modifier
            .alpha(alpha)
            .padding(start = 2.dp)
    )
}

@Composable
private fun CollapsibleBlock(
    title: String,
    content: String,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(ThinkingBlockColor)
                .clickable { expanded = !expanded }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium.copy(
                    color = Color(0xFF757575)
                ),
                modifier = Modifier.weight(1f)
            )
            Icon(
imageVector = if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                contentDescription = if (expanded) "折叠" else "展开",
                tint = Color(0xFF757575),
                modifier = Modifier.size(20.dp)
            )
        }

        AnimatedVisibility(visible = expanded) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ThinkingBlockColor.copy(alpha = 0.5f))
                    .padding(12.dp)
            ) {
                Text(
                    text = content,
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = Color(0xFF616161),
                        lineHeight = 18.sp
                    )
                )
            }
        }
    }
}

/**
 * Collapsed thinking process block: shows all STREAM_BLOCK + TOOL_STATUS steps
 * from a reply round in a single expandable card.
 */
@Composable
private fun ThinkingProcessBlock(
    steps: List<Pair<String, String>>,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
    ) {
        // Header row —always visible
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(ThinkingBlockColor)
                .clickable { expanded = !expanded }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.Psychology,
                contentDescription = null,
                tint = Color(0xFF757575),
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "思考过程",
                style = MaterialTheme.typography.labelMedium.copy(
                    color = Color(0xFF757575)
                )
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "(${steps.size} 个步骤)",
                style = MaterialTheme.typography.labelSmall.copy(
                    color = Color(0xFF9E9E9E)
                ),
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                contentDescription = if (expanded) "折叠" else "展开",
                tint = Color(0xFF757575),
                modifier = Modifier.size(20.dp)
            )
        }

        // Expandable content —each step listed
        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ThinkingBlockColor.copy(alpha = 0.5f))
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                steps.forEachIndexed { index, (label, text) ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.White.copy(alpha = 0.6f))
                            .padding(8.dp)
                    ) {
                        Text(
                            text = "${index + 1}. $label",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Medium,
                                color = Color(0xFF616161)
                            )
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = text,
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = Color(0xFF757575),
                                lineHeight = 16.sp
                            ),
                            maxLines = 8,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ErrorBubble(message: ChatMessage, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.Start
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = 300.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(ErrorBubbleColor.copy(alpha = 0.80f))
                .padding(12.dp)
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Icon(
                    imageVector = Icons.Filled.ErrorOutline,
                    contentDescription = null,
                    tint = ErrorTextColor,
                    modifier = Modifier
                        .size(16.dp)
                        // Slight top nudge so the icon optical-aligns with the
                        // first line of the body text (cap-height vs icon centre).
                        .padding(top = 1.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodySmall.copy(color = ErrorTextColor)
                )
            }
        }
    }
}

/**
 * Renders an agent image reply bubble (single or multiple images).
 * Images are received as base64 data URLs from the server.
 * Long-press on any image to save it to the device gallery.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun AgentImageReplyBubble(
    message: ChatMessage,
    agent: Agent?,
    modifier: Modifier = Modifier,
    onImageClick: (Any, Boolean) -> Unit = { _, _ -> }
) {
    val imageDataUrls = message.agentImageUrls ?: return
    val clipboardManager = LocalClipboardManager.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()
    val agentThemeColor = agent?.themeColor ?: MaterialTheme.colorScheme.primary
    val bubbleColor = when (agent?.agentId) {
        "aya" -> AyaBubbleTint
        "chisato" -> ChisatoBubbleTint.copy(alpha = 0.35f)
        "kasumi" -> KasumiBubbleTint
        "thanos" -> ThanosBubbleTint.copy(alpha = 0.35f)
        else -> AgentBubbleColor
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.Start,
        verticalAlignment = Alignment.Top
    ) {
        // Agent themed avatar — portrait image on a tinted circle.
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(agentThemeColor.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center
        ) {
            if (agent != null) {
                Image(
                    painter = painterResource(id = agent.avatarRes),
                    contentDescription = agent.displayName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Text(
                    text = "\uD83E\uDD16",
                    fontSize = 18.sp
                )
            }
        }

        Spacer(modifier = Modifier.width(8.dp))

        Column(
            modifier = Modifier
                .widthIn(max = 280.dp)
        ) {
            // Agent name label with theme color
            Text(
                text = agent?.displayName ?: message.agentId,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    color = agentThemeColor.copy(alpha = 0.9f)
                ),
                modifier = Modifier.padding(bottom = 2.dp, start = 4.dp)
            )

            // Caption text (if any)
            if (message.text.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp, 18.dp, 18.dp, 18.dp))
                        .background(bubbleColor.copy(alpha = 0.82f))
                        .combinedClickable(
                            onClick = {},
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                clipboardManager.setText(AnnotatedString(message.text))
                                Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
                            }
                        )
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    MarkdownText(
                        text = message.text,
                        color = Color(0xFF333333)
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
            }

            // Single image: show larger, with long-press to save
            if (imageDataUrls.size == 1) {
                var showMenu by remember { mutableStateOf(false) }
                Box {
                    AsyncImage(
                        model = imageDataUrls[0],
                        contentDescription = "Agent image",
                        modifier = Modifier
                            .widthIn(max = 280.dp)
                            .heightIn(max = 300.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .combinedClickable(
                                onClick = { onImageClick(imageDataUrls[0], true) },
                                onLongClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    showMenu = true
                                }
                            ),
                        contentScale = ContentScale.Fit
                    )
                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("⬇\uFE0F 保存到相册") },
                            onClick = {
                                showMenu = false
                                coroutineScope.launch {
                                    val success = ImageDownloadHelper.saveImageFromDataUrl(
                                        context, imageDataUrls[0]
                                    )
                                    val msg = if (success) "图片已保存到相册" else "保存失败"
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                }
                            }
                        )
                    }
                }
            } else {
                // Multiple images: thumbnail grid
                FlowRow(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(AgentBubbleColor.copy(alpha = 0.3f))
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val maxShow = 6
                    val showUrls = imageDataUrls.take(maxShow)
                    val remaining = imageDataUrls.size - maxShow

                    showUrls.forEachIndexed { index, dataUrl ->
                        var showMenu by remember { mutableStateOf(false) }
                        Box(
                            modifier = Modifier
                                .size(80.dp)
                                .clip(RoundedCornerShape(8.dp))
                        ) {
                            AsyncImage(
                                model = dataUrl,
                                contentDescription = "Agent image ${index + 1}",
                                modifier = Modifier
                                    .size(80.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .combinedClickable(
                                        onClick = { onImageClick(dataUrl, true) },
                                        onLongClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            showMenu = true
                                        }
                                    ),
                                contentScale = ContentScale.Crop
                            )
                            // Show "+N more" overlay on last thumbnail
                            if (index == maxShow - 1 && remaining > 0) {
                                Box(
                                    modifier = Modifier
                                        .size(80.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color.Black.copy(alpha = 0.5f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "+$remaining",
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            color = Color.White,
                                            fontWeight = FontWeight.Bold
                                        )
                                    )
                                }
                            }
                            DropdownMenu(
                                expanded = showMenu,
                                onDismissRequest = { showMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("⬇\uFE0F 保存到相册") },
                                    onClick = {
                                        showMenu = false
                                        coroutineScope.launch {
                                            val success = ImageDownloadHelper.saveImageFromDataUrl(
                                                context, dataUrl
                                            )
                                            val msg = if (success) "图片已保存到相册" else "保存失败"
                                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Full-screen image preview dialog with tap-to-dismiss and long-press-to-save.
 * Reusable across all bubble types in the chat screen.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FullScreenImagePreviewDialog(
    imageModel: Any,
    isDataUrl: Boolean = false,
    onDismiss: () -> Unit,
    onDownload: (Any, Boolean) -> Unit = { _, _ -> }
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
                .background(Color.Black.copy(alpha = 0.9f))
                .combinedClickable(
                    onClick = { onDismiss() },
                    onLongClick = { onDownload(imageModel, isDataUrl) }
                ),
            contentAlignment = Alignment.Center
        ) {
            // Loading indicator
            if (isLoading) {
                CircularProgressIndicator(
                    color = Color.White.copy(alpha = 0.7f),
                    modifier = Modifier.size(40.dp)
                )
            }

            AsyncImage(
                model = imageModel,
                contentDescription = "Full-screen preview",
                contentScale = ContentScale.Fit,
                onSuccess = { isLoading = false },
                onError = { isLoading = false },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
            )

            // Hint text at the bottom
            Text(
                text = "长按保存图片",
                style = MaterialTheme.typography.bodySmall.copy(
                    color = Color.White.copy(alpha = 0.5f)
                ),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 48.dp)
            )
        }
    }
}


// ============================================================================
//  Agent file reply (generic non-image attachments)
// ============================================================================

/**
 * Renders an agent's file_reply / files_reply message as a list of tappable
 * file cards. Each card shows a mime-derived icon, the filename, and a
 * human-readable size; tapping fires Intent.ACTION_VIEW so the system handles
 * download/preview, exactly like opening a link in the browser.
 *
 * We deliberately do NOT implement an in-app downloader for the first cut:
 *   - the system download manager already shows progress in the notification
 *     shade and survives app backgrounding,
 *   - and this keeps the surface tiny so we can iterate quickly once we see
 *     real-world usage.
 */
@Composable
private fun AgentFileReplyBubble(
    message: ChatMessage,
    agent: Agent?,
    modifier: Modifier = Modifier
) {
    val files = message.agentFiles ?: return
    if (files.isEmpty()) return
    val context = LocalContext.current

    val agentThemeColor = agent?.themeColor ?: MaterialTheme.colorScheme.primary
    val bubbleTint = when (message.agentId) {
        "aya" -> AyaBubbleTint
        "chisato" -> ChisatoBubbleTint.copy(alpha = 0.35f)
        "kasumi" -> KasumiBubbleTint
        "thanos" -> ThanosBubbleTint.copy(alpha = 0.35f)
        else -> AgentBubbleColor
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.Start,
        verticalAlignment = Alignment.Top
    ) {
        // Agent themed avatar — same circle treatment as other agent bubbles
        // so a file reply still reads as "this agent is talking".
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(agentThemeColor.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center
        ) {
            if (agent != null) {
                Image(
                    painter = painterResource(id = agent.avatarRes),
                    contentDescription = agent.displayName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Text(
                    text = "\uD83E\uDD16",
                    fontSize = 18.sp
                )
            }
        }

        Spacer(modifier = Modifier.width(8.dp))

        Column(modifier = Modifier.widthIn(max = 280.dp)) {
            Text(
                text = agent?.displayName ?: message.agentId,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    color = agentThemeColor.copy(alpha = 0.9f)
                ),
                modifier = Modifier.padding(bottom = 2.dp, start = 4.dp)
            )

            // One card per file. Stacked vertically with a small gap so a
            // multi-file batch reads as a list, not a single mega-card.
            //
            // Each card owns its own "is downloading" flag so tapping multiple
            // files in quick succession shows independent spinners. The
            // download itself runs in the screen-scoped CoroutineScope; if the
            // user navigates away mid-download, the coroutine is cancelled
            // and we simply don't open anything — no leaked state.
            val downloadScope = rememberCoroutineScope()
            files.forEachIndexed { index, file ->
                if (index > 0) Spacer(modifier = Modifier.height(6.dp))
                var isDownloading by remember(file.url) { mutableStateOf(false) }
                FileAttachmentCard(
                    file = file,
                    bubbleTint = bubbleTint,
                    accentColor = agentThemeColor,
                    isDownloading = isDownloading,
                    onClick = {
                        if (isDownloading) return@FileAttachmentCard
                        startDownloadAndOpen(
                            scope = downloadScope,
                            context = context,
                            file = file,
                            onStart = { isDownloading = true },
                            onDone = { isDownloading = false }
                        )
                    }
                )
            }

            // Caption shown UNDER the file cards (rather than mixed in), so
            // a single file with no caption produces a clean compact card.
            if (message.text.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodySmall.copy(color = NeutralInkSoft),
                    modifier = Modifier.padding(start = 4.dp, end = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun FileAttachmentCard(
    file: AgentFile,
    bubbleTint: Color,
    accentColor: Color,
    onClick: () -> Unit,
    isDownloading: Boolean = false
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp, 14.dp, 14.dp, 14.dp))
            .background(bubbleTint.copy(alpha = 0.82f))
            .clickable(enabled = !isDownloading) { onClick() }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Swap the file-type icon for a spinner while the download is in
        // flight so the card communicates "something is happening" without
        // changing layout width.
        if (isDownloading) {
            CircularProgressIndicator(
                modifier = Modifier.size(24.dp),
                color = accentColor.copy(alpha = 0.85f),
                strokeWidth = 2.5.dp
            )
        } else {
            Icon(
                imageVector = iconForMime(file.mimeType, file.filename),
                contentDescription = null,
                tint = accentColor.copy(alpha = 0.85f),
                modifier = Modifier.size(28.dp)
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f, fill = false)) {
            Text(
                text = file.filename,
                style = MaterialTheme.typography.bodyMedium.copy(
                    color = NeutralInk,
                    fontWeight = FontWeight.Medium
                ),
                maxLines = 2
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = if (isDownloading) "下载中…" else formatFileSize(file.size),
                style = MaterialTheme.typography.bodySmall.copy(
                    color = NeutralMuted,
                    fontSize = 11.sp
                )
            )
        }
    }
}

/**
 * Pick a Material icon based on mime type, falling back to filename extension
 * when the mime is generic (octet-stream is common for tools that don't
 * sniff content). The mapping intentionally collapses many types into a few
 * buckets so the chat surface stays visually consistent — pdf is its own
 * thing, archives one, audio one, video one, everything else is "document".
 */
private fun iconForMime(mime: String, filename: String): ImageVector {
    val lowerMime = mime.lowercase()
    val ext = filename.substringAfterLast('.', "").lowercase()
    return when {
        lowerMime == "application/pdf" || ext == "pdf" -> Icons.Filled.PictureAsPdf
        lowerMime.startsWith("audio/") || ext in listOf("mp3", "wav", "ogg", "m4a", "flac") -> Icons.Filled.Audiotrack
        lowerMime.startsWith("video/") || ext in listOf("mp4", "mov", "avi", "mkv", "webm") -> Icons.Filled.Movie
        ext in listOf("zip", "rar", "7z", "tar", "gz", "bz2") -> Icons.Filled.FolderZip
        ext in listOf("doc", "docx", "txt", "md", "rtf", "odt", "xls", "xlsx", "csv", "ppt", "pptx") -> Icons.Filled.Description
        else -> Icons.Filled.InsertDriveFile
    }
}

/**
 * Human-readable file size. Returns an em dash for unknown (0) sizes so the
 * caller doesn't have to special-case the layout.
 */
private fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return "—"
    val kb = 1024.0
    val mb = kb * 1024
    val gb = mb * 1024
    return when {
        bytes < kb -> "$bytes B"
        bytes < mb -> String.format("%.0f KB", bytes / kb)
        bytes < gb -> String.format("%.1f MB", bytes / mb)
        else -> String.format("%.2f GB", bytes / gb)
    }
}

/**
 * Kick off a coroutine that downloads [file] into the app cache (or reuses
 * the cached copy) and then hands the local file to the system via
 * [openLocalFile]. Runs in the caller-supplied [scope] so it follows the
 * usual Compose lifecycle — if the user leaves the chat mid-download, the
 * coroutine is simply cancelled and we don't try to open anything.
 *
 * Why not just ACTION_VIEW the remote URL? On some vendor ROMs the system
 * file-receive dialog hangs on "正在准备文件" when asked to fetch a LAN /
 * reverse-proxy URL, even though the App's own OkHttp client can download
 * the exact same URL without issue (images work fine for the same reason).
 * Downloading here in-process bypasses the vendor path entirely.
 */
private fun startDownloadAndOpen(
    scope: CoroutineScope,
    context: android.content.Context,
    file: AgentFile,
    onStart: () -> Unit,
    onDone: () -> Unit
) {
    onStart()
    scope.launch {
        try {
            val localFile = FileDownloader.download(context, file.url, file.filename)
            openLocalFile(context, localFile, file.mimeType)
        } catch (e: Exception) {
            Toast.makeText(
                context,
                "下载失败：${e.message ?: "未知错误"}",
                Toast.LENGTH_SHORT
            ).show()
        } finally {
            onDone()
        }
    }
}

/**
 * Hand a locally-cached file off to whatever app the user has installed for
 * that mime type. We go through [FileProvider] to get a grantable content://
 * URI (Android 7+ blocks file:// URIs crossing app boundaries).
 *
 * If the mime is blank or "application/octet-stream", we still call
 * ACTION_VIEW but without forcing a mime — that lets the chooser fall back
 * to whatever handlers have registered for the URI itself. If there's no
 * handler at all (e.g. no PDF reader installed for a .pdf), we catch the
 * ActivityNotFoundException and surface a friendly toast.
 */
private fun openLocalFile(
    context: android.content.Context,
    localFile: File,
    mimeType: String
) {
    try {
        val authority = context.packageName + ".fileprovider"
        val uri = FileProvider.getUriForFile(context, authority, localFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            if (mimeType.isNotBlank() && mimeType != "application/octet-stream") {
                setDataAndType(uri, mimeType)
            } else {
                data = uri
            }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (e: android.content.ActivityNotFoundException) {
        Toast.makeText(context, "没有可以打开此文件的应用", Toast.LENGTH_SHORT).show()
    } catch (e: Exception) {
        Toast.makeText(context, "无法打开：${e.message ?: "未知错误"}", Toast.LENGTH_SHORT).show()
    }
}

// ============================================================================
//  Time divider (WeChat-style)
// ============================================================================

/**
 * Minimum gap between two adjacent messages that triggers a new time divider.
 * Mirrors WeChat's behaviour: under 5 minutes we silently group; past that, we
 * render a fresh timestamp above the next message.
 */
const val TIME_DIVIDER_THRESHOLD_MS: Long = 5 * 60 * 1000L

/**
 * A centred, low-contrast time label used as a separator inside the message
 * list — same visual language as WeChat's grey timestamp lines. The text is
 * intentionally formatted relative to "now" (HH:mm today, "昨天 HH:mm",
 * weekday for this week, full date for older messages) so users can read it
 * at a glance without doing date math in their head.
 */
@Composable
fun ChatTimeDivider(timestamp: Long) {
    // Layout: [hairline ─────] [pill HH:mm pill] [───── hairline]
    //
    // The two side rules give the timestamp a clear "section break" feel
    // (so the eye treats it as a separator, not as content), while the
    // semi-transparent pill keeps the label legible no matter what's behind
    // the chat — Live2D background, the Thanos still, or just plain surface.
    // Using NeutralSurfaceAlt @ ~70% alpha gives a soft frosted-glass look
    // that defers to the chat content instead of competing with it.
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp, horizontal = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .height(1.dp)
                .background(NeutralHairline.copy(alpha = 0.7f))
        )
        Box(
            modifier = Modifier
                .padding(horizontal = 10.dp)
                .clip(RoundedCornerShape(50))
                .background(NeutralSurfaceAlt.copy(alpha = 0.72f))
                .padding(horizontal = 10.dp, vertical = 3.dp)
        ) {
            Text(
                text = formatChatTimestamp(timestamp),
                color = NeutralMuted,
                fontSize = 11.sp,
                fontWeight = FontWeight.Normal
            )
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .height(1.dp)
                .background(NeutralHairline.copy(alpha = 0.7f))
        )
    }
}

/**
 * Formats a millis timestamp the way a chat user expects to see it — relative
 * to "now" rather than as an absolute date string. Buckets:
 *   - same calendar day  → "HH:mm"
 *   - yesterday          → "昨天 HH:mm"
 *   - within last 7 days → "星期X HH:mm"
 *   - same year, older   → "M月d日 HH:mm"
 *   - different year     → "yyyy年M月d日 HH:mm"
 *
 * We compute everything via java.util.Calendar comparisons (day-of-year + year)
 * instead of subtracting milliseconds, so DST transitions and "midnight just
 * passed" cases produce intuitive labels rather than off-by-one bugs.
 */
private fun formatChatTimestamp(timestamp: Long): String {
    val now = java.util.Calendar.getInstance()
    val then = java.util.Calendar.getInstance().apply { timeInMillis = timestamp }

    val hh = then.get(java.util.Calendar.HOUR_OF_DAY).toString().padStart(2, '0')
    val mm = then.get(java.util.Calendar.MINUTE).toString().padStart(2, '0')
    val hm = "$hh:$mm"

    val sameYear = now.get(java.util.Calendar.YEAR) == then.get(java.util.Calendar.YEAR)
    val dayDiff = if (sameYear) {
        now.get(java.util.Calendar.DAY_OF_YEAR) - then.get(java.util.Calendar.DAY_OF_YEAR)
    } else {
        // crossed year boundary → definitely "older than this week"
        Int.MAX_VALUE
    }

    return when {
        dayDiff == 0 -> hm
        dayDiff == 1 -> "昨天 $hm"
        dayDiff in 2..6 -> "${weekdayLabel(then.get(java.util.Calendar.DAY_OF_WEEK))} $hm"
        sameYear -> "${then.get(java.util.Calendar.MONTH) + 1}月${then.get(java.util.Calendar.DAY_OF_MONTH)}日 $hm"
        else -> "${then.get(java.util.Calendar.YEAR)}年${then.get(java.util.Calendar.MONTH) + 1}月${then.get(java.util.Calendar.DAY_OF_MONTH)}日 $hm"
    }
}

private fun weekdayLabel(dayOfWeek: Int): String = when (dayOfWeek) {
    java.util.Calendar.SUNDAY -> "星期日"
    java.util.Calendar.MONDAY -> "星期一"
    java.util.Calendar.TUESDAY -> "星期二"
    java.util.Calendar.WEDNESDAY -> "星期三"
    java.util.Calendar.THURSDAY -> "星期四"
    java.util.Calendar.FRIDAY -> "星期五"
    java.util.Calendar.SATURDAY -> "星期六"
    else -> ""
}


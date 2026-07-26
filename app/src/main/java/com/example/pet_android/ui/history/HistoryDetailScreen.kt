package com.example.pet_android.ui.history

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import android.util.Log
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.pet_android.data.local.entity.MessageEntity
import com.example.pet_android.data.model.Agent
import com.example.pet_android.ui.chat.MarkdownText
import com.example.pet_android.ui.theme.AgentBubbleColor
import com.example.pet_android.ui.theme.ErrorBubbleColor
import com.example.pet_android.ui.theme.ErrorTextColor
import com.example.pet_android.ui.theme.UserBubbleColor

/**
 * Read-only detail view for a historical conversation.
 * Displays all messages with [图片] placeholders rendered as image icons.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryDetailScreen(
    viewModel: ChatHistoryViewModel,
    conversationId: String,
    onNavigateBack: () -> Unit
) {
    // Trigger loading messages for this conversation (only when conversationId changes)
    LaunchedEffect(conversationId) {
        Log.d("HistoryDetail", "LaunchedEffect: selecting conversation $conversationId")
        viewModel.selectConversation(conversationId)
    }

    val messages by viewModel.detailMessages.collectAsState()
    Log.d("HistoryDetail", "Recompose: conversationId=$conversationId, messages.size=${messages.size}")
    val conversations by viewModel.conversations.collectAsState()
    val conversation = conversations.find { it.conversationId == conversationId }
    val agent = conversation?.let { Agent.findById(it.agentId) }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = conversation?.title ?: "对话详情",
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.Bold
                            ),
                            maxLines = 1
                        )
                        if (agent != null) {
                            Text(
                                text = "${agent.emoji} ${agent.displayName} · ${messages.size} 条消息",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = {
                        viewModel.clearSelection()
                        onNavigateBack()
                    }) {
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
    ) { paddingValues ->
        if (messages.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "暂无消息",
                    style = MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
                verticalArrangement = Arrangement.Top
            ) {
                items(messages, key = { it.id }) { message ->
                    HistoryMessageBubble(message = message)
                }
                item { Spacer(modifier = Modifier.height(16.dp)) }
            }
        }
    }
}

/**
 * Renders a single history message bubble.
 * Handles [图片] placeholder rendering with a grey image icon card.
 */
@Composable
private fun HistoryMessageBubble(message: MessageEntity) {
    val agent = Agent.findById(message.agentId)

    when {
        message.messageType == "ERROR" -> HistoryErrorBubble(message)
        message.isUser -> HistoryUserBubble(message)
        else -> HistoryAgentBubble(message, agent)
    }
}

@Composable
private fun HistoryUserBubble(message: MessageEntity) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.End
    ) {
        Column(
            modifier = Modifier.widthIn(max = 280.dp),
            horizontalAlignment = Alignment.End
        ) {
            val parts = splitImagePlaceholder(message.text)
            for (part in parts) {
                if (part == IMAGE_PLACEHOLDER) {
                    ImagePlaceholderCard()
                    Spacer(modifier = Modifier.height(4.dp))
                } else if (part.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp, 4.dp, 16.dp, 16.dp))
                            .background(UserBubbleColor.copy(alpha = 0.80f))
                            .padding(12.dp)
                    ) {
                        Text(
                            text = part.trim(),
                            style = MaterialTheme.typography.bodyMedium.copy(color = Color.White)
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                }
            }
        }
    }
}

@Composable
private fun HistoryAgentBubble(message: MessageEntity, agent: Agent?) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.Start,
        verticalAlignment = Alignment.Top
    ) {
        // Agent portrait avatar
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.80f)),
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
                    text = "🤖",
                    fontSize = 18.sp
                )
            }
        }

        Column(
            modifier = Modifier
                .padding(start = 8.dp)
                .widthIn(max = 280.dp)
        ) {
            // Agent name label
            Text(
                text = agent?.displayName ?: message.agentId,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                modifier = Modifier.padding(bottom = 2.dp, start = 4.dp)
            )

            val parts = splitImagePlaceholder(message.text)
            for (part in parts) {
                if (part == IMAGE_PLACEHOLDER) {
                    ImagePlaceholderCard()
                    Spacer(modifier = Modifier.height(4.dp))
                } else if (part.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp, 16.dp, 16.dp, 16.dp))
                            .background(AgentBubbleColor.copy(alpha = 0.80f))
                            .padding(12.dp)
                    ) {
                        MarkdownText(
                            text = part.trim(),
                            color = Color(0xFF333333)
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                }
            }
        }
    }
}

@Composable
private fun HistoryErrorBubble(message: MessageEntity) {
    Row(
        modifier = Modifier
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
            Text(
                text = "⚠️ ${message.text}",
                style = MaterialTheme.typography.bodySmall.copy(color = ErrorTextColor)
            )
        }
    }
}

/**
 * Grey placeholder card shown in place of images in history.
 */
@Composable
private fun ImagePlaceholderCard() {
    Box(
        modifier = Modifier
            .size(120.dp, 80.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color.LightGray.copy(alpha = 0.3f)),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "🖼️",
                fontSize = 24.sp
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "[图片]",
                style = MaterialTheme.typography.labelSmall.copy(
                    color = Color.Gray
                )
            )
        }
    }
}

private const val IMAGE_PLACEHOLDER = "[图片]"

/**
 * Split message text into parts, separating [图片] placeholders from regular text.
 * Returns a list where each element is either a text segment or the IMAGE_PLACEHOLDER constant.
 */
private fun splitImagePlaceholder(text: String): List<String> {
    if (!text.contains(IMAGE_PLACEHOLDER)) return listOf(text)

    val result = mutableListOf<String>()
    var remaining = text
    while (remaining.contains(IMAGE_PLACEHOLDER)) {
        val idx = remaining.indexOf(IMAGE_PLACEHOLDER)
        if (idx > 0) {
            result.add(remaining.substring(0, idx))
        }
        result.add(IMAGE_PLACEHOLDER)
        remaining = remaining.substring(idx + IMAGE_PLACEHOLDER.length)
    }
    if (remaining.isNotBlank()) {
        result.add(remaining)
    }
    return result
}

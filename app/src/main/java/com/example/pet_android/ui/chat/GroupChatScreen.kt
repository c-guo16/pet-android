package com.example.pet_android.ui.chat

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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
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
import com.example.pet_android.data.model.ConnectionState
import com.example.pet_android.ui.theme.StatusConnected
import com.example.pet_android.ui.theme.StatusConnecting
import com.example.pet_android.ui.theme.StatusDisconnected

/**
 * Group chat screen where messages from all agents are shown in a single timeline.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupChatScreen(
    viewModel: GroupChatViewModel,
    onNavigateBack: () -> Unit
) {
    val messages by viewModel.messages.collectAsState()
    val connectionStates by viewModel.connectionStates.collectAsState()
    val isAnyStreaming by viewModel.isAnyStreaming.collectAsState()
    val isSending by viewModel.isSending.collectAsState()
    val activeAgentId by viewModel.activeAgentId.collectAsState()
    val allConnected by viewModel.allConnected.collectAsState()

    var inputText by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    // Auto-scroll to bottom when new messages arrive
    LaunchedEffect(messages.size, messages.lastOrNull()?.text) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Text(
                            text = "群聊 💬",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold
                            )
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onNavigateBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "返回"
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = { viewModel.newConversation() }) {
                            Icon(
                                imageVector = Icons.Filled.Add,
                                contentDescription = "新群聊"
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                )

                // Agent connection status bar
                GroupAgentStatusBar(connectionStates = connectionStates)
            }
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .imePadding()
        ) {
            // Message list
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = if (messages.isEmpty()) Arrangement.Center else Arrangement.Top
            ) {
                if (messages.isEmpty()) {
                    item {
                        GroupEmptyHint()
                    }
                } else {
                    // Same WeChat-style sparse time markers as the solo chat:
                    // emit a divider above the first message and whenever two
                    // adjacent messages are more than TIME_DIVIDER_THRESHOLD_MS
                    // apart. Keeping the rule identical across solo & group
                    // makes the whole app feel like one coherent chat surface.
                    itemsIndexed(messages, key = { _, m -> m.id }) { index, message ->
                        val prev = messages.getOrNull(index - 1)
                        val showDivider = prev == null ||
                            (message.timestamp - prev.timestamp) >= TIME_DIVIDER_THRESHOLD_MS
                        if (showDivider) {
                            ChatTimeDivider(message.timestamp)
                        }
                        MessageBubble(message = message)
                    }

                    // Active typing indicator
                    if (isAnyStreaming || isSending) {
                        item {
                            val agent = activeAgentId?.let { Agent.findById(it) }
                            GroupTypingIndicator(agent = agent, isSending = isSending)
                        }
                    }
                }
            }

            // Input area
            GroupChatInputBar(
                inputText = inputText,
                onInputChange = { inputText = it },
                onSend = {
                    if (inputText.isNotBlank()) {
                        viewModel.sendMessage(inputText.trim())
                        inputText = ""
                    }
                },
                isConnected = allConnected,
                isSending = isSending
            )
        }
    }
}

/**
 * Shows connection status for all agents as colored dots.
 */
@Composable
private fun GroupAgentStatusBar(
    connectionStates: Map<String, ConnectionState>
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Agent.ALL.forEach { agent ->
            val state = connectionStates[agent.agentId]
            val isOnline = state == ConnectionState.AUTHENTICATED
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        if (isOnline)
                            agent.themeColor.copy(alpha = 0.12f)
                        else
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    )
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Small circular avatar — dims to grayscale-ish alpha when offline
                // so the online/offline state is still legible at a glance.
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(
                            if (isOnline)
                                agent.themeColor.copy(alpha = 0.25f)
                            else
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.15f)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(id = agent.avatarRes),
                        contentDescription = agent.displayName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .alpha(if (isOnline) 1f else 0.45f)
                    )
                }
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = agent.displayName,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = if (isOnline) FontWeight.Bold else FontWeight.Normal,
                        fontSize = 11.sp,
                        color = if (isOnline)
                            agent.themeColor.copy(alpha = 0.9f)
                        else
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                    )
                )
                Spacer(modifier = Modifier.width(4.dp))
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(
                            when (state) {
                                ConnectionState.AUTHENTICATED -> StatusConnected
                                ConnectionState.CONNECTING, ConnectionState.CONNECTED -> StatusConnecting
                                else -> StatusDisconnected
                            }
                        )
                )
            }
        }
    }
}

@Composable
private fun GroupEmptyHint() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "🎀🦢⭐🟣",
            fontSize = 36.sp
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "开始群聊吧！",
            style = MaterialTheme.typography.bodyLarge.copy(
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "所有角色都会看到你的消息并回复。\n你可以 @某个角色来单独和 TA 对话。",
            style = MaterialTheme.typography.bodySmall.copy(
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
            )
        )
    }
}

@Composable
private fun GroupTypingIndicator(
    agent: Agent?,
    isSending: Boolean
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Small avatar prefix when we know which agent is typing.
        // Falls back to an emoji chip for the generic routing / processing states.
        if (agent != null) {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(agent.themeColor.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = agent.avatarRes),
                    contentDescription = agent.displayName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "${agent.displayName} 正在输入...",
                style = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    fontWeight = FontWeight.Medium
                )
            )
        } else {
            val text = if (isSending) "🔄 正在路由消息..." else "✨ 处理中..."
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    fontWeight = FontWeight.Medium
                )
            )
        }
    }
}

@Composable
private fun GroupChatInputBar(
    inputText: String,
    onInputChange: (String) -> Unit,
    onSend: () -> Unit,
    isConnected: Boolean,
    isSending: Boolean
) {
    val canSend = isConnected && !isSending && inputText.isNotBlank()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        OutlinedTextField(
            value = inputText,
            onValueChange = onInputChange,
            modifier = Modifier.weight(1f),
            placeholder = {
                Text(
                    text = when {
                        !isConnected -> "连接中..."
                        isSending -> "角色回复中..."
                        else -> "向所有角色发消息..."
                    },
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            enabled = isConnected && !isSending,
            shape = RoundedCornerShape(24.dp),
            maxLines = 4,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
            )
        )

        Spacer(modifier = Modifier.width(8.dp))

        IconButton(
            onClick = onSend,
            enabled = canSend,
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(
                    if (canSend)
                        MaterialTheme.colorScheme.primary
                    else
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
                )
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.Send,
                contentDescription = "发送到群聊",
                tint = if (canSend) Color.White
                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
            )
        }
    }
}

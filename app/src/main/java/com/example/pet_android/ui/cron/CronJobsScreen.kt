package com.example.pet_android.ui.cron

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.pet_android.data.model.WsIncomingMessage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Read-only list of all scheduled cron jobs. Shared across every agent.
 * Opened from the settings page.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CronJobsScreen(
    viewModel: CronJobsViewModel,
    onNavigateBack: () -> Unit
) {
    val snapshot by viewModel.snapshot.collectAsState()
    val loading by viewModel.loading.collectAsState()
    val errorMessage by viewModel.errorMessage.collectAsState()

    // Auto-refresh once when the screen is entered, so the list is always
    // up to date without requiring the user to tap the refresh button.
    LaunchedEffect(Unit) {
        viewModel.refresh()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "定时提醒",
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
                    IconButton(
                        onClick = { viewModel.refresh() },
                        enabled = !loading
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = "刷新"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { paddingValues ->
        CronJobsContent(
            paddingValues = paddingValues,
            snapshot = snapshot,
            loading = loading,
            errorMessage = errorMessage
        )
    }
}

@Composable
private fun CronJobsContent(
    paddingValues: PaddingValues,
    snapshot: WsIncomingMessage.CronJobsReply?,
    loading: Boolean,
    errorMessage: String?
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(paddingValues)
    ) {
        when {
            // First-load spinner
            snapshot == null && loading -> {
                CenteredLoading()
            }
            // Error state (no data yet)
            snapshot == null && errorMessage != null -> {
                CenteredMessage(
                    text = errorMessage,
                    isError = true
                )
            }
            // Have data
            snapshot != null -> {
                val jobs = snapshot.jobs
                if (jobs.isEmpty()) {
                    CenteredMessage(
                        text = snapshot.error ?: "暂无定时任务",
                        isError = snapshot.error != null
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(jobs, key = { it.id.ifBlank { it.hashCode().toString() } }) { job ->
                            CronJobCard(job)
                        }
                    }
                }
            }
            // Initial idle state before first request finishes (should be rare)
            else -> {
                CenteredLoading()
            }
        }
    }
}

@Composable
private fun CenteredLoading() {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        CircularProgressIndicator()
    }
}

@Composable
private fun CenteredMessage(text: String, isError: Boolean) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium.copy(
                color = if (isError)
                    MaterialTheme.colorScheme.error
                else
                    MaterialTheme.colorScheme.onSurfaceVariant
            )
        )
    }
}

@Composable
private fun CronJobCard(job: WsIncomingMessage.CronJobsReply.CronJobInfo) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            // Title row: name + disabled badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = job.name.ifBlank { "未命名任务" },
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.SemiBold
                    ),
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (!job.enabled) {
                    Text(
                        text = "已暂停",
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = MaterialTheme.colorScheme.error
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Schedule summary (big line)
            Text(
                text = formatSchedule(job),
                style = MaterialTheme.typography.bodyMedium.copy(
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium
                )
            )

            Spacer(modifier = Modifier.height(4.dp))

            // Next run time
            job.nextRunAtMs?.let { next ->
                Text(
                    text = "下次：${formatEpoch(next)}",
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
            }

            // Payload text preview
            if (job.payloadText.isNotBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = job.payloadText,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 4
                )
            }

            // Meta row: agent + last run status
            val metaParts = mutableListOf<String>()
            job.agentId?.takeIf { it.isNotBlank() }?.let { metaParts.add("Agent：$it") }
            job.lastRunAtMs?.let {
                val status = when (job.lastRunStatus) {
                    "ok" -> "成功"
                    "error" -> "失败"
                    "skipped" -> "已跳过"
                    else -> "已执行"
                }
                metaParts.add("上次 ${formatEpoch(it)}（$status）")
            }
            if (metaParts.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = metaParts.joinToString("  •  "),
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
            }
        }
    }
}

/**
 * Human-readable schedule description for UI display.
 */
private fun formatSchedule(job: WsIncomingMessage.CronJobsReply.CronJobInfo): String {
    return when (job.scheduleKind) {
        "at" -> {
            val at = job.scheduleAt ?: return "一次性任务"
            "一次性：${formatIso(at)}"
        }
        "every" -> {
            val ms = job.scheduleEveryMs ?: return "周期任务"
            "每 ${formatDuration(ms)} 执行一次"
        }
        "cron" -> {
            val expr = job.scheduleExpr ?: return "Cron 表达式"
            val tz = job.scheduleTz?.let { "（$it）" } ?: ""
            "Cron：$expr$tz"
        }
        else -> "未知类型"
    }
}

private fun formatDuration(ms: Long): String {
    if (ms <= 0) return "0 秒"
    val totalSec = ms / 1000
    val days = totalSec / 86400
    val hours = (totalSec % 86400) / 3600
    val minutes = (totalSec % 3600) / 60
    val seconds = totalSec % 60
    val parts = mutableListOf<String>()
    if (days > 0) parts.add("${days} 天")
    if (hours > 0) parts.add("${hours} 小时")
    if (minutes > 0) parts.add("${minutes} 分钟")
    if (seconds > 0 && days == 0L && hours == 0L) parts.add("${seconds} 秒")
    return if (parts.isEmpty()) "0 秒" else parts.joinToString("")
}

private fun formatEpoch(ms: Long): String {
    if (ms <= 0) return "-"
    return try {
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        sdf.format(Date(ms))
    } catch (e: Exception) {
        "-"
    }
}

private fun formatIso(iso: String): String {
    return try {
        val dt = java.time.OffsetDateTime.parse(iso)
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        sdf.format(Date(dt.toInstant().toEpochMilli()))
    } catch (e: Exception) {
        iso
    }
}

package com.example.pet_android.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * Family role options for the identity selector.
 */
data class FamilyRoleOption(
    val key: String,
    val label: String
)

private val FAMILY_ROLE_OPTIONS = listOf(
    FamilyRoleOption("son", "儿子"),
    FamilyRoleOption("mother", "母亲"),
    FamilyRoleOption("father", "父亲")
)

/**
 * Settings screen for configuring the WebSocket server URL and family identity.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onNavigateBack: () -> Unit,
    onUrlSaved: (String) -> Unit,
    onFamilyProfileSaved: (() -> Unit)? = null,
    onWeatherPushTimeSaved: (() -> Unit)? = null
) {
    val wsUrl by viewModel.wsUrl.collectAsState()
    val urlError by viewModel.urlError.collectAsState()
    val isSaved by viewModel.isSaved.collectAsState()
    val familyRole by viewModel.familyRole.collectAsState()
    val familySaved by viewModel.familySaved.collectAsState()
    val baiduApiKey by viewModel.baiduApiKey.collectAsState()
    val baiduSecretKey by viewModel.baiduSecretKey.collectAsState()
    val baiduSaved by viewModel.baiduSaved.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "设置",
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
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(16.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Text(
                text = "WebSocket 服务器",
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.SemiBold
                )
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "配置 WebSocket 地址以连接到 OpenClaw 服务器。",
                style = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = wsUrl,
                onValueChange = { viewModel.updateUrl(it) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("WebSocket 地址") },
                placeholder = { Text("ws://host:port/ws") },
                isError = urlError != null,
                supportingText = {
                    when {
                        urlError != null -> Text(
                            text = urlError!!,
                            color = MaterialTheme.colorScheme.error
                        )
                        isSaved -> Text(
                            text = "✓ 保存成功",
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp)
            )

            Spacer(modifier = Modifier.height(16.dp))

            Button(
                onClick = {
                    if (viewModel.validateAndSave()) {
                        onUrlSaved(wsUrl)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary
                )
            ) {
                Text("保存并重连")
            }

            Spacer(modifier = Modifier.height(8.dp))

            OutlinedButton(
                onClick = { viewModel.resetToDefault() },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("恢复默认")
            }

            Spacer(modifier = Modifier.height(24.dp))

            HorizontalDivider()

            Spacer(modifier = Modifier.height(24.dp))

            // ─── Family Identity Section ──────────────────────────────────
            Text(
                text = "家庭身份",
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.SemiBold
                )
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "选择你在家庭中的身份，桌宠会根据身份来认识你。",
                style = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Segmented selector: 3 filter chips in a row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FAMILY_ROLE_OPTIONS.forEach { option ->
                    FilterChip(
                        selected = familyRole == option.key,
                        onClick = { viewModel.updateFamilyRole(option.key) },
                        label = { Text(option.label) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Status text
            if (familySaved) {
                Text(
                    text = "✓ 保存成功（已同步到服务器）",
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.primary
                    )
                )
                Spacer(modifier = Modifier.height(8.dp))
            }

            Button(
                onClick = {
                    if (viewModel.saveFamilyProfile()) {
                        onFamilyProfileSaved?.invoke()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                enabled = familyRole.isNotBlank(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary
                )
            ) {
                Text("保存身份")
            }

            Spacer(modifier = Modifier.height(24.dp))

            HorizontalDivider()

            Spacer(modifier = Modifier.height(24.dp))

            // ─── Baidu Speech Section ─────────────────────────────────────
            Text(
                text = "百度语音识别",
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.SemiBold
                )
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "配置百度语音 API 密钥以启用语音输入功能。可在 ai.baidu.com 免费申请。",
                style = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = baiduApiKey,
                onValueChange = { viewModel.updateBaiduApiKey(it) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("API Key") },
                placeholder = { Text("输入百度语音 API Key") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp)
            )

            Spacer(modifier = Modifier.height(8.dp))

            OutlinedTextField(
                value = baiduSecretKey,
                onValueChange = { viewModel.updateBaiduSecretKey(it) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Secret Key") },
                placeholder = { Text("输入百度语音 Secret Key") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp)
            )

            Spacer(modifier = Modifier.height(12.dp))

            if (baiduSaved) {
                Text(
                    text = "✓ 保存成功",
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.primary
                    )
                )
                Spacer(modifier = Modifier.height(8.dp))
            }

            Button(
                onClick = { viewModel.saveBaiduKeys() },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                enabled = baiduApiKey.isNotBlank() && baiduSecretKey.isNotBlank(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary
                )
            ) {
                Text("保存语音配置")
            }

            Spacer(modifier = Modifier.height(24.dp))

            HorizontalDivider()

            Spacer(modifier = Modifier.height(24.dp))

            // ─── Weather Push Time Section ────────────────────────────────
            val weatherPushTime by viewModel.weatherPushTime.collectAsState()
            val weatherPushTimeSaved by viewModel.weatherPushTimeSaved.collectAsState()

            Text(
                text = "每日天气推送",
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.SemiBold
                )
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "设置每天自动推送天气的时间（整点或半点）。选择「关闭」则不自动推送。保存后需重连生效。",
                style = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Time options: off + every half hour from 06:00 to 09:00 (common morning times)
            val timeOptions = listOf(
                "" to "关闭",
                "06:00" to "06:00",
                "06:30" to "06:30",
                "07:00" to "07:00",
                "07:30" to "07:30",
                "08:00" to "08:00",
                "08:30" to "08:30",
                "09:00" to "09:00"
            )

            // Display as a flow layout with filter chips (2 rows)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                timeOptions.take(4).forEach { (value, label) ->
                    FilterChip(
                        selected = weatherPushTime == value,
                        onClick = { viewModel.updateWeatherPushTime(value) },
                        label = { Text(label, style = MaterialTheme.typography.bodySmall) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                timeOptions.drop(4).forEach { (value, label) ->
                    FilterChip(
                        selected = weatherPushTime == value,
                        onClick = { viewModel.updateWeatherPushTime(value) },
                        label = { Text(label, style = MaterialTheme.typography.bodySmall) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (weatherPushTimeSaved) {
                Text(
                    text = "✓ 保存成功（已同步到服务器）",
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.primary
                    )
                )
                Spacer(modifier = Modifier.height(8.dp))
            }

            Button(
                onClick = {
                    if (viewModel.saveWeatherPushTime()) {
                        onWeatherPushTimeSaved?.invoke()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary
                )
            ) {
                Text(if (weatherPushTime.isBlank()) "保存（关闭自动推送）" else "保存推送时间")
            }

            Spacer(modifier = Modifier.height(24.dp))

            HorizontalDivider()

            Spacer(modifier = Modifier.height(24.dp))

            // ─── Push Notification Test Section ───────────────────────────
            val pushTestState by viewModel.pushTestState.collectAsState()

            Text(
                text = "推送测试",
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.SemiBold
                )
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "测试天气推送功能。点击按钮后，服务器会根据你上报的位置查询今日天气（含穿衣、雨具、活动建议），并通过极光推送发送到手机通知栏。",
                style = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )

            Spacer(modifier = Modifier.height(12.dp))

            Button(
                onClick = {
                    viewModel.clearPushTestState()
                    viewModel.testWeatherPush()
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                enabled = pushTestState != "loading",
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.tertiary
                )
            ) {
                Text(
                    if (pushTestState == "loading") "正在查询天气并推送..." else "🌅 测试今日天气推送"
                )
            }

            // Show push test result
            when {
                pushTestState?.startsWith("success:") == true -> {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "✓ 推送成功！天气信息：${pushTestState!!.removePrefix("success:")}",
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.primary
                        )
                    )
                }
                pushTestState?.startsWith("error:") == true -> {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "✗ 推送失败：${pushTestState!!.removePrefix("error:")}",
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.error
                        )
                    )
                }
            }
        }
    }
}
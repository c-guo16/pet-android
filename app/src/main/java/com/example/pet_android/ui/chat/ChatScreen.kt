package com.example.pet_android.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.scrollBy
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.absoluteValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.Manifest
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import coil.compose.AsyncImage
import com.example.pet_android.R
import com.example.pet_android.data.model.Agent
import com.example.pet_android.data.model.ConnectionState
import com.example.pet_android.data.repository.SettingsRepository
import com.example.pet_android.notification.ChatNotificationHelper
import com.example.pet_android.ui.live2d.Live2DView
import com.example.pet_android.ui.theme.AccentRevealController
import com.example.pet_android.ui.theme.GlassWhite
import com.example.pet_android.ui.theme.LocalAccentColor
import com.example.pet_android.ui.theme.LocalAccentReveal
import com.example.pet_android.ui.theme.NeutralHairline
import com.example.pet_android.ui.theme.NeutralInk
import com.example.pet_android.ui.theme.NeutralInkSoft
import com.example.pet_android.ui.theme.NeutralMuted
import com.example.pet_android.ui.theme.NeutralSurface
import com.example.pet_android.ui.theme.NeutralSurfaceAlt
import com.example.pet_android.ui.theme.StatusConnected
import com.example.pet_android.ui.theme.StatusConnecting
import com.example.pet_android.ui.theme.StatusDisconnected
import com.example.pet_android.ui.theme.TabInactiveBg
import com.example.pet_android.MainActivity
import androidx.compose.runtime.CompositionLocalProvider

/**
 * Single source of truth for the agent-switch animation duration.
 * The pager slide, the accent-color crossfade, and the per-page fade/lift all
 * read this so they finish on the same beat — that synchronisation is what
 * makes the whole transition feel like ONE motion instead of three.
 */
private const val AGENT_SWITCH_DURATION_MS = 260

/**
 * Duration of the radial "accent reveal" wipe that paints the new agent's
 * theme colour outwards from the tapped tab. Intentionally a touch longer
 * than [AGENT_SWITCH_DURATION_MS] so the wave is legible — the eye reads a
 * radial sweep slower than a flat crossfade. Decoupled from the pager so
 * the chat content can settle quickly while the colour wash finishes its
 * own arc, which is the Material Motion recommendation (let each object
 * move on its own clock).
 */
private const val AGENT_SWITCH_REVEAL_MS = 420

/**
 * Tiny passthrough wrapper so we can attach the per-page graphicsLayer modifier
 * without sprinkling layout primitives into the call site. Keeps the page
 * content composable focused on its own concerns.
 */
@Composable
private fun HorizontalPagerPage(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Box(modifier = modifier) { content() }
}

/**
 * Main chat screen with Agent tab bar, message list, and input field.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    viewModel: ChatViewModel,
    onNavigateToSettings: () -> Unit,
    onNavigateToGroupChat: () -> Unit = {},
    onNavigateToCloudGallery: () -> Unit = {},
    onNavigateToChatHistory: () -> Unit = {},
    onNavigateToCronJobs: () -> Unit = {}
) {
    val context = LocalContext.current
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val drawerScope = rememberCoroutineScope()
    val currentAgentId by viewModel.currentAgentId.collectAsState()
    val connectionStates by viewModel.connectionStates.collectAsState()
    val isStreaming by viewModel.isStreaming.collectAsState()
    val isBatchUploading by viewModel.isBatchUploading.collectAsState()
    val batchUploadProgress by viewModel.batchUploadProgress.collectAsState()
    val pendingImageUris by viewModel.pendingImageUris.collectAsState()

    var inputText by remember { mutableStateOf("") }

    // --- Speech recognition ---
    val speechHelper = remember { SpeechRecognizerHelper(context) }
    val isVoiceListening by speechHelper.isListening.collectAsState()
    val partialVoiceResult by speechHelper.partialResult.collectAsState()
    val voiceError by speechHelper.error.collectAsState()

    // Load Baidu Speech API credentials from settings
    val settingsRepo = remember { SettingsRepository(context) }
    val baiduApiKey by settingsRepo.baiduApiKeyFlow.collectAsState(initial = "")
    val baiduSecretKey by settingsRepo.baiduSecretKeyFlow.collectAsState(initial = "")
    val deviceId by settingsRepo.deviceIdFlow.collectAsState(initial = "pet_android")

    // Keep speech helper credentials in sync with settings
    LaunchedEffect(baiduApiKey, baiduSecretKey, deviceId) {
        speechHelper.apiKey = baiduApiKey
        speechHelper.secretKey = baiduSecretKey
        speechHelper.deviceId = deviceId ?: "pet_android"
    }

    // When a final result arrives, send it directly to the AI
    LaunchedEffect(Unit) {
        speechHelper.onResult = { recognizedText ->
            if (recognizedText.isNotBlank()) {
                viewModel.sendMessage(recognizedText.trim())
            }
        }
    }

    // Show toast on voice recognition error
    LaunchedEffect(voiceError) {
        voiceError?.let { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }

    // Clean up speech recognizer when leaving the screen
    DisposableEffect(Unit) {
        onDispose { speechHelper.destroy() }
    }

    // Track whether audio permission has been granted
    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }

    // Permission launcher for RECORD_AUDIO
    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasAudioPermission = granted
        if (granted) {
            // Permission just granted, start listening immediately
            speechHelper.startListening()
        } else {
            Toast.makeText(context, "需要麦克风权限才能使用语音输入", Toast.LENGTH_SHORT).show()
        }
    }

    // Multi-image photo picker launcher
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.sendImageMessages(uris)
        }
    }

    // Clear notifications for the current agent whenever the user views this chat.
    // This handles all entry paths: app launch from icon, switching agents, returning from background.
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(currentAgentId, lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                ChatNotificationHelper.clearForAgent(context, currentAgentId)
            }
        }
        // Clear immediately when agent changes (user switches tab while app is in foreground)
        ChatNotificationHelper.clearForAgent(context, currentAgentId)
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // When the user switches agent, the page is a different composable that
    // already holds its own LazyColumn + LazyListState, so there is NO scroll
    // repositioning happening on the shared list anymore (that was the root
    // cause of the old "rapid scroll from top" effect). Each page manages its
    // own scroll state via rememberSaveable inside ChatMessagesPage below.

    // Handle pending message from widget input.
    // Must wait for WebSocket to be AUTHENTICATED before sending,
    // because the app may have just been launched by the widget intent
    // and the connection is still being established.
    val pendingWidgetMsg by MainActivity.pendingWidgetMessage.collectAsState()
    LaunchedEffect(pendingWidgetMsg, connectionStates, currentAgentId) {
        val msg = pendingWidgetMsg
        if (!msg.isNullOrBlank()) {
            val state = connectionStates[currentAgentId]
            if (state == ConnectionState.AUTHENTICATED) {
                // Connection ready — send immediately
                MainActivity.consumePendingWidgetMessage()
                viewModel.sendMessage(msg)
            }
            // else: not yet connected — this LaunchedEffect will re-run
            // when connectionStates changes (key in the parameter list),
            // so the message will be sent once authenticated.
        }
    }

    // Smoothly animate the accent color when the user switches between agents.
    // Everything reading LocalAccentColor (tab underline, send button, user bubble,
    // focus border...) will transition together. Duration is kept in sync with the
    // pager page-switch animation below so accent color, tab indicator, and chat
    // page content all settle on the same beat — that's what makes the whole
    // transition feel cohesive instead of three independent animations.
    val targetAccent = Agent.findById(currentAgentId)?.themeColor ?: MaterialTheme.colorScheme.primary
    val animatedAccent by animateColorAsState(
        targetValue = targetAccent,
        animationSpec = tween(durationMillis = AGENT_SWITCH_DURATION_MS),
        label = "accentColor"
    )

    // Controller for the radial "accent reveal" wipe. Survives recomposition
    // so the per-tab centres reported via onGloballyPositioned aren't lost.
    // Note: the actual wipe is rendered *inside* the header band itself
    // (see HeaderAccentBackground below) so it can repaint just the
    // accent gradient without ever covering the chat content underneath.
    val revealController = remember { AccentRevealController() }

    CompositionLocalProvider(
        LocalAccentColor provides animatedAccent,
        LocalAccentReveal provides revealController
    ) {
    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ChatDrawerContent(
                currentAgent = Agent.findById(currentAgentId),
                currentConnectionState = connectionStates[currentAgentId],
                onNavigateToGroupChat = {
                    drawerScope.launch { drawerState.close() }
                    onNavigateToGroupChat()
                },
                onNavigateToChatHistory = {
                    drawerScope.launch { drawerState.close() }
                    onNavigateToChatHistory()
                },
                onNavigateToCloudGallery = {
                    drawerScope.launch { drawerState.close() }
                    onNavigateToCloudGallery()
                },
                onNavigateToCronJobs = {
                    drawerScope.launch { drawerState.close() }
                    onNavigateToCronJobs()
                },
                onNavigateToSettings = {
                    drawerScope.launch { drawerState.close() }
                    onNavigateToSettings()
                }
            )
        }
    ) {
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        containerColor = Color.Transparent,
        topBar = {
            // Top header stack. The accent gradient (diagonal wash, top-left →
            // bottom-right) is rendered by HeaderAccentBackground, which paints
            // it as TWO layers — an "old colour" base and a "new colour" radial
            // reveal clipped to a circle that grows from the tapped tab. This
            // way the colour appears to spread out from the tab instead of
            // crossfading uniformly, *without* covering any header content
            // (TopAppBar / tabs are drawn on top of both layers as foreground).
            // Crucially, nothing below the header (Live2D, messages) is ever
            // touched: the wipe lives entirely inside this band.
            HeaderAccentBackground(
                accent = animatedAccent,
                revealController = revealController
            ) {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = {
                            drawerScope.launch { drawerState.open() }
                        }) {
                            Icon(
                                imageVector = Icons.Filled.Menu,
                                contentDescription = "菜单",
                                tint = NeutralInk
                            )
                        }
                    },
                    title = {
                        val agent = Agent.findById(currentAgentId)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            // Tiny accent dot next to the name — subtle reminder of
                            // whose chat you're in, reinforces per-agent theming.
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(animatedAccent)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = agent?.displayName ?: "桌宠",
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 0.2.sp,
                                    color = NeutralInk
                                )
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = { viewModel.newConversation() }) {
                            Icon(
                                imageVector = Icons.Filled.Add,
                                contentDescription = "新对话",
                                tint = NeutralInkSoft
                            )
                        }
                        IconButton(onClick = onNavigateToSettings) {
                            Icon(
                                imageVector = Icons.Filled.Settings,
                                contentDescription = "设置",
                                tint = NeutralInkSoft
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent
                    )
                )

                // Minimal agent tab row
                AgentTabRow(
                    agents = Agent.ALL,
                    currentAgentId = currentAgentId,
                    connectionStates = connectionStates,
                    onAgentSelected = { viewModel.selectAgent(it.agentId) }
                )

                // Hairline divider to separate header from content
                HorizontalDivider(
                    thickness = 1.dp,
                    color = NeutralHairline
                )
            } // end of HeaderAccentBackground
        }
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            // Background layer: both Live2D and Thanos image stay in composition
            // to avoid WebView pool destruction/recreation lag when switching agents.

            // Live2D layer (always alive, hidden when Thanos is active)
            Live2DView(
                agentId = currentAgentId,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(if (currentAgentId == "thanos") 0f else 1f)
            )

            // Thanos static background (only visible when Thanos is active)
            if (currentAgentId == "thanos") {
                Image(
                    painter = painterResource(id = R.drawable.thanos_background),
                    contentDescription = "灭霸背景",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.TopCenter
                )
            }

            // Foreground layer: messages + input (affected by imePadding)
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding()
            ) {
                // Message list — HorizontalPager with one page per agent.
                // All pages stay in composition (beyondViewportPageCount = agents.size),
                // so switching agents is instant: no list re-measurement, no scroll
                // reposition flash. User-swipe is disabled; tab taps drive the pager.
                val agents = Agent.ALL
                val initialPage = remember {
                    agents.indexOfFirst { it.agentId == currentAgentId }.coerceAtLeast(0)
                }
                val pagerState = rememberPagerState(
                    initialPage = initialPage,
                    pageCount = { agents.size }
                )

                // Sync: when currentAgentId changes (via tab click), animate the
                // pager to that page so the chat content slides in lockstep with
                // the tab indicator and accent color. To keep the motion calm
                // even when the user jumps across many tabs at once, we first
                // teleport the pager to a position one page away from the target
                // and then animate the final hop. End result: every switch looks
                // like a single, consistent "slide one page over" — never a
                // dizzy fast-scroll through intermediate agents.
                LaunchedEffect(currentAgentId) {
                    val target = agents.indexOfFirst { it.agentId == currentAgentId }
                        .coerceAtLeast(0)
                    val current = pagerState.currentPage
                    if (current != target) {
                        if ((current - target).absoluteValue > 1) {
                            // Snap to a neighbour first so the animated hop is
                            // always exactly one page wide.
                            val staging = if (target > current) target - 1 else target + 1
                            pagerState.scrollToPage(staging)
                        }
                        pagerState.animateScrollToPage(
                            page = target,
                            animationSpec = tween(durationMillis = AGENT_SWITCH_DURATION_MS)
                        )
                    }
                }

                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    userScrollEnabled = false,
                    // Keep every other agent's page in composition so switching
                    // is truly instant — and, just as importantly, so each
                    // agent's LazyColumn scroll position survives no matter
                    // how far the user roams across tabs. Must be < pageCount,
                    // so use size - 1.
                    beyondViewportPageCount = (agents.size - 1).coerceAtLeast(0),
                    key = { index -> agents[index].agentId }
                ) { pageIndex ->
                    val pageAgentId = agents[pageIndex].agentId
                    // Per-page entrance polish: while the pager glides between
                    // agents, fade the off-screen page out and lift it slightly
                    // upward, so the new agent's chat materialises rather than
                    // just sliding flatly in. `pageOffset` is 0 when the page is
                    // perfectly centred, ±1 when it's a full page away.
                    val density = LocalDensity.current
                    val liftPx = with(density) { 6.dp.toPx() }
                    HorizontalPagerPage(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val pageOffset = (
                                    (pagerState.currentPage - pageIndex) +
                                        pagerState.currentPageOffsetFraction
                                ).absoluteValue.coerceIn(0f, 1f)
                                // Crossfade: fully visible at centre, ~30% at edges.
                                alpha = 1f - 0.7f * pageOffset
                                // Subtle vertical lift for the outgoing page —
                                // pairs nicely with the horizontal slide and
                                // echoes the accent-color tween's easing.
                                translationY = liftPx * pageOffset
                            }
                    ) {
                        ChatMessagesPage(
                            agentId = pageAgentId,
                            viewModel = viewModel,
                            isCurrentAgent = pageAgentId == currentAgentId,
                            isStreamingForThisAgent = isStreaming && pageAgentId == currentAgentId
                        )
                    }
                }

                // Batch upload progress indicator
                if (isBatchUploading && batchUploadProgress != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f))
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CloudUpload,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = batchUploadProgress!!,
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        )
                    }
                }

                // Pending images preview (above input bar)
                if (pendingImageUris.isNotEmpty()) {
                    PendingImagesPreview(
                        imageUris = pendingImageUris,
                        onRemoveImage = { uri -> viewModel.removePendingImage(uri) },
                        onClearAll = { viewModel.clearPendingImages() }
                    )
                }

                // Input area
                ChatInputBar(
                    inputText = if (isVoiceListening && partialVoiceResult.isNotBlank())
                        "${inputText.takeIf { it.isNotBlank() }?.let { "$it " } ?: ""}$partialVoiceResult"
                    else
                        inputText,
                    onInputChange = { inputText = it },
                    onSend = {
                        val hasPendingImages = pendingImageUris.isNotEmpty()
                        val hasText = inputText.isNotBlank()
                        if (hasPendingImages) {
                            // Send images + optional text together
                            viewModel.sendPendingImagesWithText(inputText.trim())
                            inputText = ""
                        } else if (hasText) {
                            // Text only
                            viewModel.sendMessage(inputText.trim())
                            inputText = ""
                        }
                    },
                    onPickImage = {
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    isConnected = connectionStates[currentAgentId] == ConnectionState.AUTHENTICATED,
                    isStreaming = isStreaming,
                    isBatchUploading = isBatchUploading,
                    isVoiceListening = isVoiceListening,
                    hasPendingImages = pendingImageUris.isNotEmpty(),
                    onVoiceStart = {
                        if (hasAudioPermission) {
                            speechHelper.startListening()
                        } else {
                            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    },
                    onVoiceStop = {
                        if (isVoiceListening) {
                            speechHelper.stopListening()
                        }
                    }
                )
            }
        }
    }
    } // end of ModalNavigationDrawer
    } // end of CompositionLocalProvider
}

/**
 * A single page inside the chat HorizontalPager — holds one agent's full
 * message list + its own LazyListState. Kept in composition even when not
 * the active page, so tab switches feel instant.
 */
@Composable
private fun ChatMessagesPage(
    agentId: String,
    viewModel: ChatViewModel,
    isCurrentAgent: Boolean,
    isStreamingForThisAgent: Boolean
) {
    // Each agent has its own cached message flow; reading it here means this
    // page only re-renders when THIS agent's messages change, not when any
    // other agent receives a message.
    val pageMessages by viewModel.messagesFor(agentId).collectAsState()

    // Each page owns its own LazyListState. Because the page stays in
    // composition even when off-screen (beyondViewportPageCount = agents.size),
    // the state — including measured item sizes and scroll offset — survives
    // tab switches. Result: switching back lands exactly where you left off,
    // with zero re-measurement flash.
    val pageListState = rememberLazyListState()

    // Track whether we've already auto-scrolled to bottom on first composition.
    // We want a single "jump to latest" on first reveal; after that, only new
    // messages arriving while this IS the current agent should auto-scroll.
    var hasInitiallyScrolled by remember(agentId) { mutableStateOf(false) }

    // First-time scroll to bottom once messages are loaded.
    LaunchedEffect(pageMessages.size) {
        if (!hasInitiallyScrolled && pageMessages.isNotEmpty()) {
            pageListState.scrollToItem(pageMessages.size - 1, Int.MAX_VALUE)
            hasInitiallyScrolled = true
        }
    }

    // When new messages arrive AND this page is the currently-viewed agent,
    // smoothly follow them to the bottom. We don't auto-scroll background
    // pages — that way their scroll state stays frozen where the user left it.
    //
    // IMPORTANT: keep `isCurrentAgent` OUT of the key list. Otherwise simply
    // switching tabs (size unchanged) re-triggers this effect and produces a
    // visible "scroll jump" every time the user changes agent. We only want
    // to follow when the message count actually grows.
    var lastSeenSize by remember(agentId) { mutableStateOf(pageMessages.size) }
    LaunchedEffect(pageMessages.size) {
        val grew = pageMessages.size > lastSeenSize
        lastSeenSize = pageMessages.size
        if (grew && isCurrentAgent && hasInitiallyScrolled && pageMessages.isNotEmpty()) {
            pageListState.animateScrollToItem(pageMessages.size - 1)
        }
    }

    LazyColumn(
        state = pageListState,
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Top
    ) {
        if (pageMessages.isNotEmpty()) {
            // WeChat-style sparse time markers: we DON'T tag a timestamp on every
            // bubble (would feel noisy and break the "page of conversation" rhythm
            // people expect). Instead, walk the list pairwise and only emit a
            // ChatTimeDivider when the gap from the previous message exceeds
            // TIME_DIVIDER_THRESHOLD_MS — plus always one above the very first
            // message so users have anchor for "when did this conversation start".
            // The divider's label is the timestamp of the message BELOW it, which
            // matches WeChat's semantics ("everything below this line happened
            // around <time>").
            itemsIndexed(pageMessages, key = { _, m -> m.id }) { index, message ->
                val prev = pageMessages.getOrNull(index - 1)
                val showDivider = prev == null ||
                    (message.timestamp - prev.timestamp) >= TIME_DIVIDER_THRESHOLD_MS
                if (showDivider) {
                    ChatTimeDivider(message.timestamp)
                }
                MessageBubble(message = message)
            }

            if (isStreamingForThisAgent) {
                item {
                    TypingIndicator(agent = Agent.findById(agentId))
                }
            }
        }
    }
}

/**
 * Left navigation drawer: shows current agent header and secondary feature entries
 * (group chat, chat history, cloud gallery, cron jobs, settings).
 */
@Composable
private fun ChatDrawerContent(
    currentAgent: Agent?,
    currentConnectionState: ConnectionState?,
    onNavigateToGroupChat: () -> Unit,
    onNavigateToChatHistory: () -> Unit,
    onNavigateToCloudGallery: () -> Unit,
    onNavigateToCronJobs: () -> Unit,
    onNavigateToSettings: () -> Unit
) {
    ModalDrawerSheet {
        // Header: current agent avatar + connection status
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 24.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(
                            (currentAgent?.themeColor ?: MaterialTheme.colorScheme.primary)
                                .copy(alpha = 0.18f)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (currentAgent != null) {
                        androidx.compose.foundation.Image(
                            painter = painterResource(id = currentAgent.avatarRes),
                            contentDescription = currentAgent.displayName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Text(
                            text = "\uD83E\uDD16",
                            fontSize = 28.sp
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = currentAgent?.displayName ?: "桌宠",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold
                        )
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(
                                    when (currentConnectionState) {
                                        ConnectionState.AUTHENTICATED -> StatusConnected
                                        ConnectionState.CONNECTING, ConnectionState.CONNECTED -> StatusConnecting
                                        else -> StatusDisconnected
                                    }
                                )
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = when (currentConnectionState) {
                                ConnectionState.AUTHENTICATED -> "在线"
                                ConnectionState.CONNECTING, ConnectionState.CONNECTED -> "连接中"
                                else -> "离线"
                            },
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )
                    }
                }
            }
        }

        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 12.dp),
            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)
        )

        Spacer(modifier = Modifier.height(8.dp))

        // Primary feature entries
        NavigationDrawerItem(
            icon = {
                Icon(
                    imageVector = Icons.Filled.Forum,
                    contentDescription = null
                )
            },
            label = { Text("群聊") },
            selected = false,
            onClick = onNavigateToGroupChat,
            modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
        )
        NavigationDrawerItem(
            icon = {
                Icon(
                    imageVector = Icons.Filled.History,
                    contentDescription = null
                )
            },
            label = { Text("聊天历史") },
            selected = false,
            onClick = onNavigateToChatHistory,
            modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
        )
        NavigationDrawerItem(
            icon = {
                Icon(
                    imageVector = Icons.Filled.PhotoLibrary,
                    contentDescription = null
                )
            },
            label = { Text("云相册") },
            selected = false,
            onClick = onNavigateToCloudGallery,
            modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
        )
        NavigationDrawerItem(
            icon = {
                Icon(
                    imageVector = Icons.Filled.Alarm,
                    contentDescription = null
                )
            },
            label = { Text("定时提醒") },
            selected = false,
            onClick = onNavigateToCronJobs,
            modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
        )

        Spacer(modifier = Modifier.height(8.dp))

        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 12.dp),
            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)
        )

        Spacer(modifier = Modifier.height(8.dp))

        NavigationDrawerItem(
            icon = {
                Icon(
                    imageVector = Icons.Filled.Settings,
                    contentDescription = null
                )
            },
            label = { Text("设置") },
            selected = false,
            onClick = onNavigateToSettings,
            modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AgentTabRow(
    agents: List<Agent>,
    currentAgentId: String,
    connectionStates: Map<String, ConnectionState>,
    onAgentSelected: (Agent) -> Unit
) {
    val selectedIndex = agents.indexOfFirst { it.agentId == currentAgentId }.coerceAtLeast(0)
    val accent = LocalAccentColor.current
    val reveal = LocalAccentReveal.current

    ScrollableTabRow(
        selectedTabIndex = selectedIndex,
        containerColor = Color.Transparent,
        edgePadding = 16.dp,
        divider = {},
        indicator = { tabPositions ->
            // Slim animated underline matching the accent color
            if (selectedIndex < tabPositions.size) {
                TabRowDefaults.SecondaryIndicator(
                    modifier = Modifier.tabIndicatorOffset(tabPositions[selectedIndex]),
                    height = 2.dp,
                    color = accent
                )
            }
        }
    ) {
        agents.forEach { agent ->
            val isSelected = agent.agentId == currentAgentId
            val state = connectionStates[agent.agentId]
            val textColor by animateColorAsState(
                targetValue = if (isSelected) NeutralInk else NeutralMuted,
                animationSpec = tween(250),
                label = "tabTextColor"
            )
            Tab(
                selected = isSelected,
                onClick = {
                    // Fire the radial accent reveal *before* changing the
                    // selected agent, so the overlay's origin is anchored
                    // to the just-tapped tab. The colour painted in the
                    // wipe is the destination agent's theme colour.
                    if (agent.agentId != currentAgentId) {
                        reveal.trigger(agent.agentId, agent.themeColor)
                    }
                    onAgentSelected(agent)
                },
                modifier = Modifier
                    .padding(horizontal = 2.dp)
                    .onGloballyPositioned { coords ->
                        // Publish this tab's centre in root-window coords.
                        // The overlay subtracts its own root-position to
                        // convert into local draw coords.
                        val pos = coords.positionInRoot()
                        val size = coords.size
                        reveal.reportTabCenter(
                            agent.agentId,
                            Offset(
                                pos.x + size.width / 2f,
                                pos.y + size.height / 2f
                            )
                        )
                    },
                text = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = agent.displayName,
                            fontSize = 14.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = textColor,
                            letterSpacing = 0.3.sp
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .size(6.dp)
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
            )
        }
    }
}

@Composable
private fun EmptyConversationHint(agent: Agent) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(agent.themeColor.copy(alpha = 0.15f)),
            contentAlignment = Alignment.Center
        ) {
            androidx.compose.foundation.Image(
                painter = painterResource(id = agent.avatarRes),
                contentDescription = agent.displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "和 ${agent.displayName} 开始聊天吧！",
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "在下方输入消息，发送图片，或者按住麦克风语音输入",
            style = MaterialTheme.typography.bodySmall.copy(
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
            )
        )
    }
}

@Composable
private fun TypingIndicator(agent: Agent?) {
    val accent = LocalAccentColor.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Small accent-colored pulsing dot
        val infiniteTransition = rememberInfiniteTransition(label = "typing")
        val alpha by infiniteTransition.animateFloat(
            initialValue = 0.3f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(700),
                repeatMode = RepeatMode.Reverse
            ),
            label = "typingAlpha"
        )
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = alpha))
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = "${agent?.displayName ?: "助手"} 正在输入",
            style = MaterialTheme.typography.bodySmall.copy(
                color = NeutralMuted,
                fontWeight = FontWeight.Normal,
                letterSpacing = 0.2.sp
            )
        )
    }
}

@Composable
private fun PendingImagesPreview(
    imageUris: List<Uri>,
    onRemoveImage: (Uri) -> Unit,
    onClearAll: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f))
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "\uD83D\uDCCE ${imageUris.size} \u5F20\u56FE\u7247\u5DF2\u9009\u4E2D",
                style = MaterialTheme.typography.bodySmall.copy(
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
            Text(
                text = "\u6E05\u7A7A",
                style = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.Medium
                ),
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .clickable { onClearAll() }
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            imageUris.forEach { uri ->
                Box(
                    modifier = Modifier.size(64.dp)
                ) {
                    AsyncImage(
                        model = uri,
                        contentDescription = "Pending image",
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(8.dp)),
                        contentScale = ContentScale.Crop
                    )
                    // Remove button (top-right corner)
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.6f))
                            .clickable { onRemoveImage(uri) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "\u2715",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatInputBar(
    inputText: String,
    onInputChange: (String) -> Unit,
    onSend: () -> Unit,
    onPickImage: () -> Unit,
    isConnected: Boolean,
    isStreaming: Boolean,
    isBatchUploading: Boolean = false,
    isVoiceListening: Boolean = false,
    hasPendingImages: Boolean = false,
    onVoiceStart: () -> Unit = {},
    onVoiceStop: () -> Unit = {}
) {
    val accent = LocalAccentColor.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(NeutralSurface.copy(alpha = 0.94f))
            .navigationBarsPadding()
    ) {
        // Hairline divider above input bar
        HorizontalDivider(thickness = 1.dp, color = NeutralHairline)

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            // Center-align everything vertically: the text field grows from
            // the middle as the user types more lines, and the round icon
            // buttons (image / mic / send) sit on the same horizontal axis as
            // the text. This is what makes the input row read as a single
            // tidy strip instead of three different baselines as before.
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Image picker button — flat icon, circular tap target
            IconButton(
                onClick = onPickImage,
                enabled = isConnected && !isBatchUploading,
                modifier = Modifier.size(44.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Image,
                    contentDescription = "选择图片",
                    tint = NeutralInk,
                    modifier = Modifier
                        .size(22.dp)
                        .alpha(if (isConnected && !isBatchUploading) 0.85f else 0.35f)
                )
            }

            // Voice input button — flat icon, pulses accent color while listening
            val voiceEnabled = isConnected && !isBatchUploading
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .then(
                        if (voiceEnabled) {
                            Modifier.pointerInput(Unit) {
                                detectTapGestures(
                                    onPress = {
                                        onVoiceStart()
                                        tryAwaitRelease()
                                        onVoiceStop()
                                    }
                                )
                            }
                        } else {
                            Modifier
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                val pulseAlpha = if (isVoiceListening) {
                    val infiniteTransition = rememberInfiniteTransition(label = "voicePulse")
                    val alpha by infiniteTransition.animateFloat(
                        initialValue = 0.5f,
                        targetValue = 1f,
                        animationSpec = infiniteRepeatable(
                            animation = tween(600),
                            repeatMode = RepeatMode.Reverse
                        ),
                        label = "pulseAlpha"
                    )
                    alpha
                } else {
                    if (voiceEnabled) 0.85f else 0.35f
                }
                Icon(
                    imageVector = Icons.Filled.Mic,
                    contentDescription = if (isVoiceListening) "正在录音" else "语音输入",
                    // While listening, tint with the agent's accent color so
                    // it's visually obvious what's happening; otherwise default
                    // to neutral ink to match the image picker beside it.
                    tint = if (isVoiceListening) accent else NeutralInk,
                    modifier = Modifier
                        .size(22.dp)
                        .alpha(pulseAlpha)
                )
            }

            Spacer(modifier = Modifier.width(4.dp))

            // Text field — soft gray capsule, accent-colored focus border
            OutlinedTextField(
                value = inputText,
                onValueChange = onInputChange,
                modifier = Modifier.weight(1f),
                placeholder = {
                    Text(
                        text = if (isConnected) "输入消息..." else "未连接",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            color = NeutralMuted
                        )
                    )
                },
                enabled = isConnected,
                shape = RoundedCornerShape(22.dp),
                maxLines = 4,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = NeutralInk),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = accent,
                    unfocusedBorderColor = Color.Transparent,
                    disabledBorderColor = Color.Transparent,
                    focusedContainerColor = NeutralSurfaceAlt,
                    unfocusedContainerColor = NeutralSurfaceAlt,
                    disabledContainerColor = NeutralSurfaceAlt.copy(alpha = 0.6f),
                    cursorColor = accent
                )
            )

            Spacer(modifier = Modifier.width(6.dp))

            // Send button — filled with accent color when active. Same 44dp
            // diameter as the icon buttons on the left, so the whole row reads
            // as a perfectly balanced strip.
            val canSend = isConnected && !isBatchUploading && (inputText.isNotBlank() || hasPendingImages)
            val sendBg by animateColorAsState(
                targetValue = if (canSend) accent else NeutralSurfaceAlt,
                animationSpec = tween(250),
                label = "sendBg"
            )
            IconButton(
                onClick = onSend,
                enabled = canSend,
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(sendBg)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Send,
                    contentDescription = "发送",
                    tint = if (canSend) contrastingOn(accent) else NeutralMuted,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/**
 * Returns black or white depending on what reads best on top of the given color.
 * Useful for agents like Kasumi whose theme color (gold) doesn't contrast with white.
 */
private fun contrastingOn(bg: Color): Color {
    // Perceptual luminance approximation
    val luminance = 0.299f * bg.red + 0.587f * bg.green + 0.114f * bg.blue
    return if (luminance > 0.65f) Color(0xFF1F1F23) else Color.White
}

/**
 * Header background that paints the agent's accent gradient as a wash
 * underneath the TopAppBar + AgentTabRow, *and* renders an in-band
 * radial reveal animation when the user switches agents.
 *
 * Implementation (rewritten to avoid a subtle BlendMode pitfall):
 *
 *   Layer 0 (back):  linear gradient using the previous agent's colour.
 *                    Acts as the "what the user is leaving behind".
 *   Layer 1 (front): linear gradient using the new agent's colour,
 *                    drawn into a Box that is **clipped to a circle
 *                    centred on the tapped tab**. The circle's radius
 *                    is animated 0 → cover-band-corner. Because we
 *                    clip the box itself (via Modifier.clip(GenericShape)),
 *                    the gradient simply doesn't exist outside the
 *                    circle — no BlendMode needed, works on every GPU.
 *   Layer 2 (top):   the actual header content (TopAppBar / tabs /
 *                    divider). Drawn unmodified above both gradients
 *                    so users always see icons / text clearly during
 *                    the wipe.
 *
 * Why not the previous DstIn approach: drawWithContent first calls
 * drawContent() (= draws the full new-colour gradient), then issues a
 * drawCircle with BlendMode.DstIn. When progress is near zero the
 * circle has zero radius and effectively no-ops, leaving the full
 * gradient on screen — exactly the "instant weird colour" symptom we
 * observed. Clipping the layout itself avoids that ordering trap.
 */
@Composable
private fun HeaderAccentBackground(
    accent: Color,
    revealController: AccentRevealController,
    content: @Composable () -> Unit
) {
    // The colour we were last steady at. While a reveal is in flight
    // this stays as the *previous* accent so layer 0 visibly differs
    // from layer 1, which is what makes the spread readable.
    var baseColor by remember { mutableStateOf(accent) }

    val reveal = revealController.current

    // Where the band lives in the root window — needed to translate
    // tab centres (reported in root coords) into local draw coords.
    var bandRootOffset by remember { mutableStateOf(Offset.Zero) }

    // Animate progress 0 → 1 on every new reveal id.
    val progress = remember(reveal?.id) { androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(reveal?.id) {
        if (reveal != null) {
            progress.snapTo(0f)
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = AGENT_SWITCH_REVEAL_MS,
                    easing = androidx.compose.animation.core.FastOutSlowInEasing
                )
            )
            // Reveal finished — promote the new colour to the new base
            // and clear the controller so we don't keep redrawing.
            baseColor = reveal.color
            revealController.consume(reveal.id)
        }
    }

    // Safety net: if no reveal ever fires (e.g. agent changed via some
    // other path, or the tab centre wasn't reported in time), still
    // keep the back layer in step with the steady accent so we never
    // get stuck on a stale colour.
    androidx.compose.runtime.LaunchedEffect(accent) {
        if (revealController.current == null) {
            baseColor = accent
        }
    }

    // Helper: build the diagonal three-stop wash for a given colour.
    fun gradientFor(c: Color): Brush = Brush.linearGradient(
        colors = listOf(
            c.copy(alpha = 0.38f),
            c.copy(alpha = 0.16f),
            c.copy(alpha = 0.05f)
        )
    )

    // Pulled inside this composable so the reveal can replace the WHOLE
    // header visual (base + tint) inside its growing circle, instead of
    // just adding another translucent tint layer on top of an already
    // translucent layer 0 (which produced a muddy mid-tone during the
    // animation, even though the steady-state colour looked correct).
    val headerBaseSurface = NeutralSurface.copy(alpha = 0.96f)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { coords ->
                bandRootOffset = coords.positionInRoot()
            }
    ) {
        // Layer 0: full "steady" header background for the OLD agent —
        // surface + tint, exactly like what the user sees when no
        // reveal is in flight. Layer 1 will replace this in-circle.
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(headerBaseSurface)
                .background(gradientFor(baseColor))
        )

        // Layer 1: full "steady" header background for the NEW agent,
        // clipped to a circle that grows from the tapped tab. Critically,
        // we paint the surface base first inside the clip — without it,
        // the translucent new-colour gradient would simply add to the
        // already-painted layer 0 underneath, producing a third, mixed
        // colour during the animation. By painting the same opaque-ish
        // surface first, the in-circle pixels are a clean copy of the
        // new agent's steady header, identical to what users see after
        // the animation finishes.
        // Reusable scratch path for the reveal clip. Recreating a Path on
        // every frame is fine semantically but produces ~60 short-lived
        // allocations per second during the animation, which on cold start
        // (where the GC and JIT are still warming up) shows up as occasional
        // dropped frames. Reusing one Path per HeaderAccentBackground
        // instance eliminates that allocation churn entirely.
        val revealPath = remember { androidx.compose.ui.graphics.Path() }

        if (reveal != null) {
            val originX = reveal.originPx.x - bandRootOffset.x
            val originY = reveal.originPx.y - bandRootOffset.y
            val t = progress.value.coerceIn(0f, 1f)
            val revealBrush = gradientFor(reveal.color)

            Box(
                modifier = Modifier
                    .matchParentSize()
                    .drawBehind {
                        val w = size.width
                        val h = size.height
                        if (w <= 0f || h <= 0f) return@drawBehind

                        val dx = maxOf(originX, w - originX)
                        val dy = maxOf(originY, h - originY)
                        val maxRadius = kotlin.math.sqrt(dx * dx + dy * dy)
                        val radius = maxRadius * t
                        if (radius <= 0f) return@drawBehind

                        revealPath.reset()
                        revealPath.addOval(
                            androidx.compose.ui.geometry.Rect(
                                left = originX - radius,
                                top = originY - radius,
                                right = originX + radius,
                                bottom = originY + radius
                            )
                        )
                        clipPath(revealPath) {
                            // 1. Repaint the surface base inside the
                            //    circle so we DON'T see-through to
                            //    layer 0's translucent surface +
                            //    tint — this is what fixes the muddy
                            //    mid-animation tone.
                            drawRect(color = headerBaseSurface)
                            // 2. Now lay the new agent's tint on top.
                            drawRect(brush = revealBrush)
                        }
                    }
            )
        }

        // Layer 2: the actual header content. Sits above both
        // gradient layers and is never clipped, masked, or composited
        // by the reveal animation.
        Column { content() }
    }
}

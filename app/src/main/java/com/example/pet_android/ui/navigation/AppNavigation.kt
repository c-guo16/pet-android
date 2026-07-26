package com.example.pet_android.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.pet_android.MainActivity
import com.example.pet_android.ui.chat.ChatScreen
import com.example.pet_android.ui.chat.ChatViewModel
import com.example.pet_android.ui.chat.GroupChatScreen
import com.example.pet_android.ui.chat.GroupChatViewModel
import com.example.pet_android.ui.cron.CronJobsScreen
import com.example.pet_android.ui.cron.CronJobsViewModel
import com.example.pet_android.ui.gallery.CloudGalleryScreen
import com.example.pet_android.ui.gallery.CloudGalleryViewModel
import com.example.pet_android.ui.history.ChatHistoryScreen
import com.example.pet_android.ui.history.ChatHistoryViewModel
import com.example.pet_android.ui.history.HistoryDetailScreen
import com.example.pet_android.ui.settings.SettingsScreen
import com.example.pet_android.ui.settings.SettingsViewModel

/**
 * Navigation routes for the app.
 */
object Routes {
    const val CHAT = "chat"
    const val GROUP_CHAT = "group_chat"
    const val SETTINGS = "settings"
    const val CLOUD_GALLERY = "cloud_gallery"
    const val CHAT_HISTORY = "chat_history"
    const val HISTORY_DETAIL = "history_detail"
    const val CRON_JOBS = "cron_jobs"
}

/**
 * Root navigation composable. Sets up the NavHost with chat, group chat, settings, and cloud gallery screens.
 */
@Composable
fun AppNavigation(
    chatViewModel: ChatViewModel = viewModel(),
    groupChatViewModel: GroupChatViewModel = viewModel(),
    settingsViewModel: SettingsViewModel = viewModel(),
    cloudGalleryViewModel: CloudGalleryViewModel = viewModel(),
    chatHistoryViewModel: ChatHistoryViewModel = viewModel()
) {
    val navController = rememberNavController()

    // Observe pending navigation from widget buttons
    val pendingNav by MainActivity.pendingNavigation.collectAsState()
    LaunchedEffect(pendingNav) {
        val target = pendingNav ?: return@LaunchedEffect
        MainActivity.consumePendingNavigation()
        when (target) {
            "group_chat" -> navController.navigate(Routes.GROUP_CHAT) {
                launchSingleTop = true
            }
            "chat_kasumi" -> {
                // Switch to Kasumi agent and navigate to chat screen
                chatViewModel.selectAgent("kasumi")
                navController.navigate(Routes.CHAT) {
                    popUpTo(Routes.CHAT) { inclusive = true }
                    launchSingleTop = true
                }
            }
        }
    }

    NavHost(
        navController = navController,
        startDestination = Routes.CHAT
    ) {
        composable(Routes.CHAT) {
            ChatScreen(
                viewModel = chatViewModel,
                onNavigateToSettings = {
                    navController.navigate(Routes.SETTINGS)
                },
                onNavigateToGroupChat = {
                    navController.navigate(Routes.GROUP_CHAT)
                },
                onNavigateToCloudGallery = {
                    navController.navigate(Routes.CLOUD_GALLERY)
                },
                onNavigateToChatHistory = {
                    navController.navigate(Routes.CHAT_HISTORY)
                },
                onNavigateToCronJobs = {
                    navController.navigate(Routes.CRON_JOBS)
                }
            )
        }

        composable(Routes.GROUP_CHAT) {
            GroupChatScreen(
                viewModel = groupChatViewModel,
                onNavigateBack = {
                    navController.popBackStack()
                }
            )
        }

        composable(Routes.SETTINGS) {
            SettingsScreen(
                viewModel = settingsViewModel,
                onNavigateBack = {
                    navController.popBackStack()
                },
                onUrlSaved = { newUrl ->
                    chatViewModel.reconnectAllWithUrl(newUrl)
                    groupChatViewModel.reconnectWithUrl(newUrl)
                },
                onFamilyProfileSaved = {
                    chatViewModel.chatRepository.reloadFamilyProfile()
                    chatViewModel.chatRepository.sendSettingsUpdate()
                },
                onWeatherPushTimeSaved = {
                    chatViewModel.chatRepository.reloadFamilyProfile()
                    chatViewModel.chatRepository.sendSettingsUpdate()
                }
            )
        }

        composable(Routes.CRON_JOBS) {
            // Scoped to this nav entry so that init { refresh() } fires on every
            // fresh navigation, not just at app startup.
            val cronJobsViewModel: CronJobsViewModel = viewModel()
            CronJobsScreen(
                viewModel = cronJobsViewModel,
                onNavigateBack = {
                    navController.popBackStack()
                }
            )
        }

        composable(Routes.CLOUD_GALLERY) {
            CloudGalleryScreen(
                viewModel = cloudGalleryViewModel,
                onNavigateBack = {
                    navController.popBackStack()
                }
            )
        }

        composable(Routes.CHAT_HISTORY) {
            ChatHistoryScreen(
                viewModel = chatHistoryViewModel,
                onNavigateBack = {
                    navController.popBackStack()
                },
                onOpenConversation = { conversationId ->
                    navController.navigate("${Routes.HISTORY_DETAIL}/$conversationId")
                }
            )
        }

        composable("${Routes.HISTORY_DETAIL}/{conversationId}") { backStackEntry ->
            val conversationId = backStackEntry.arguments?.getString("conversationId") ?: return@composable
            HistoryDetailScreen(
                viewModel = chatHistoryViewModel,
                conversationId = conversationId,
                onNavigateBack = {
                    navController.popBackStack()
                }
            )
        }
    }
}

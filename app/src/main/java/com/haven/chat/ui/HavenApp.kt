// =====================================================================
// HavenApp.kt  (app/src/main/java/com/haven/chat/ui/)
// WHAT: The ROOT of the whole app UI. It joins everything:
//         - four pages with navigation: "chat", "settings", "privacy" and
//           "models"
//         - the side drawer, which slides over the chat page
//         - the ViewModels (chat data, settings data, memories data, models)
// WHO CALLS IT: MainActivity calls HavenApp() once.
// =====================================================================
package com.haven.chat.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.haven.chat.engine.EngineManager
import com.haven.chat.ui.chat.ChatScreen
import com.haven.chat.ui.chat.ChatViewModel
import com.haven.chat.ui.drawer.DrawerContent
import com.haven.chat.ui.models.ModelsScreen
import com.haven.chat.ui.models.ModelsViewModel
import com.haven.chat.ui.about.AboutScreen
import com.haven.chat.ui.storage.StorageScreen
import com.haven.chat.ui.storage.StorageViewModel
import com.haven.chat.ui.privacy.PrivacyScreen
import com.haven.chat.ui.privacy.PrivacyViewModel
import com.haven.chat.ui.settings.SettingsScreen
import com.haven.chat.ui.settings.SettingsViewModel
import kotlinx.coroutines.launch
import java.io.File

private const val ROUTE_CHAT = "chat"
private const val ROUTE_SETTINGS = "settings"
private const val ROUTE_PRIVACY = "privacy"
private const val ROUTE_MODELS = "models"
private const val ROUTE_STORAGE = "storage"
private const val ROUTE_ABOUT = "about"

@Composable
fun HavenApp() {
    val navController = rememberNavController()

    val settingsViewModel: SettingsViewModel = viewModel()
    val chatViewModel: ChatViewModel = viewModel()

    val chats by chatViewModel.chats.collectAsState()
    var searchText by rememberSaveable { mutableStateOf("") }
    var askedForModel by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (!askedForModel && !File(settingsViewModel.settings.modelPath).exists()) {
            askedForModel = true
            navController.navigate(ROUTE_MODELS)
        }
    }

    NavHost(navController = navController, startDestination = ROUTE_CHAT) {

        // ================= PAGE 1: CHAT (with the drawer) =================
        composable(ROUTE_CHAT) {
            val drawerState = rememberDrawerState(DrawerValue.Closed)
            val scope = rememberCoroutineScope()

            ModalNavigationDrawer(
                drawerState = drawerState,
                drawerContent = {
                    ModalDrawerSheet(
                        drawerContainerColor = MaterialTheme.colorScheme.background,
                        windowInsets = WindowInsets(0.dp, 0.dp, 0.dp, 0.dp)
                    ) {
                        DrawerContent(
                            chats = chats,
                            currentChatId = chatViewModel.currentChatId,
                            query = searchText,
                            onQueryChange = { text ->
                                searchText = text
                                chatViewModel.setSearchQuery(text)
                            },
                            engineBusy = EngineManager.isBusy,
                            threads = settingsViewModel.settings.threads,
                            onNewChatClick = {
                                if (!EngineManager.isBusy) {
                                    chatViewModel.startNewChat()
                                    scope.launch { drawerState.close() }
                                }
                            },
                            onChatClick = { chatId ->
                                if (!EngineManager.isBusy) {
                                    chatViewModel.openChat(chatId)
                                    scope.launch { drawerState.close() }
                                }
                            },
                            onRenameChat = { chatId, title ->
                                chatViewModel.renameChat(chatId, title)
                            },
                            onDeleteChat = { chatId ->
                                chatViewModel.deleteChat(chatId)
                            },
                            onSaveAndDeleteChat = { chatId ->
                                chatViewModel.deleteChatSavingMemories(chatId)
                                scope.launch { drawerState.close() }
                            },
                            onSettingsClick = {
                                scope.launch { drawerState.close() }
                                navController.navigate(ROUTE_SETTINGS)
                            },
                            onPrivacyClick = {
                                scope.launch { drawerState.close() }
                                navController.navigate(ROUTE_PRIVACY)
                            },
                            onModelsClick = {
                                scope.launch { drawerState.close() }
                                navController.navigate(ROUTE_MODELS)
                            },
                            onStorageClick = {
                                scope.launch { drawerState.close() }
                                navController.navigate(ROUTE_STORAGE)
                            },
                            onAboutClick = {
                                scope.launch { drawerState.close() }
                                navController.navigate(ROUTE_ABOUT)
                            },
                            onCloseClick = {
                                scope.launch { drawerState.close() }
                            }
                        )
                    }
                }
            ) {
                ChatScreen(
                    messages = chatViewModel.messages,
                    modelStatus = chatViewModel.modelStatus,
                    onSend = { text -> chatViewModel.sendMessage(text) },
                    onMenuClick = { scope.launch { drawerState.open() } },
                    onNewChatClick = { chatViewModel.startNewChat() },
                    onOptionsClick = { navController.navigate(ROUTE_SETTINGS) },
                    onStatusClick = {
                        val s = EngineManager.state
                        if (s == EngineManager.State.NOT_LOADED || s == EngineManager.State.ERROR) {
                            if (File(settingsViewModel.settings.modelPath).exists()) {
                                settingsViewModel.loadModel()
                            } else {
                                navController.navigate(ROUTE_MODELS)
                            }
                        }
                    },
                    isGenerating = EngineManager.state == EngineManager.State.THINKING,
                    onStop = { chatViewModel.stopGenerating() },
                    namingDialogVisible = chatViewModel.namingDialogVisible,
                    onWaitNaming = { chatViewModel.waitForNaming() },
                    onCancelNaming = { chatViewModel.cancelNaming() },
                    onRememberClick = { chatViewModel.rememberPersonalThings() },
                    memoryJob = chatViewModel.memoryJob,
                    onCancelMemory = { chatViewModel.cancelMemoryJob() },
                    onDismissMemory = { chatViewModel.dismissMemoryJob() },
                    draftText = chatViewModel.draftText,
                    onDraftChange = { chatViewModel.updateDraft(it) }
                )
            }
        }

        // ================= PAGE 2: SETTINGS =================
        composable(ROUTE_SETTINGS) {
            SettingsScreen(
                initial = settingsViewModel.settings,
                onBack = { navController.popBackStack() },
                onSaveAndReload = { newSettings ->
                    settingsViewModel.saveSettings(newSettings)
                    navController.popBackStack()
                },
                onLoadModel = { draft -> settingsViewModel.saveSettings(draft) },
                onManageModels = { navController.navigate(ROUTE_MODELS) }
            )
        }

        // ================= PAGE 3: PRIVACY & LOCAL DATA =================
        composable(ROUTE_PRIVACY) {
            val privacyViewModel: PrivacyViewModel = viewModel()
            val memories by privacyViewModel.memories.collectAsState()

            PrivacyScreen(
                memories = memories,
                problem = privacyViewModel.problem,
                onBack = { navController.popBackStack() },
                onUpdateMemory = { id, question, answer, tags ->
                    privacyViewModel.updateMemory(id, question, answer, tags)
                },
                onDeleteMemory = { id -> privacyViewModel.deleteMemory(id) },
                onDeleteAll = { privacyViewModel.deleteAllMemories() },
                onClearProblem = { privacyViewModel.clearProblem() }
            )
        }

        // ================= PAGE 5: STORAGE & CACHE =================
        composable(ROUTE_STORAGE) {
            val storageViewModel: StorageViewModel = viewModel()
            StorageScreen(
                vm = storageViewModel,
                onBack = { navController.popBackStack() }
            )
        }

        // ================= PAGE 6: ABOUT HAVEN =================
        composable(ROUTE_ABOUT) {
            AboutScreen(onBack = { navController.popBackStack() })
        }

        // ================= PAGE 4: MODEL MANAGEMENT =================
        composable(ROUTE_MODELS) {
            val modelsViewModel: ModelsViewModel = viewModel()
            modelsViewModel.bind(settingsViewModel)

            ModelsScreen(
                vm = modelsViewModel,
                onBack = { navController.popBackStack() }
            )
        }
    }
}
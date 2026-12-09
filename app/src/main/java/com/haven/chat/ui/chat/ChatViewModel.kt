// =====================================================================
// ChatViewModel.kt  (app/src/main/java/com/haven/chat/ui/chat/)
// WHAT: The "brain" of the chat screen. It OWNS the data (message list,
//       model status, unsent input draft) and the actions (send, new chat,
//       open chat...).
// =====================================================================
package com.haven.chat.ui.chat

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.haven.chat.data.ChatMessage
import com.haven.chat.data.ChatRepository
import com.haven.chat.data.ChatSummary
import com.haven.chat.data.MemoryRepository
import com.haven.chat.data.Role
import com.haven.chat.engine.DeepSearch
import com.haven.chat.engine.EngineManager
import com.haven.chat.engine.IndexResult
import com.haven.chat.engine.MemoryExtractor
import com.haven.chat.engine.MemoryIndexer
import com.haven.chat.engine.MemoryJobResult
import com.haven.chat.engine.MemorySearch
import com.haven.chat.ui.settings.AppSettings
import com.haven.chat.ui.settings.SettingsViewModel
import com.haven.chat.ui.settings.effectiveMemoryPrompt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File

class MemoryJobUi(
    val running: Boolean,
    val checked: Int = 0,
    val total: Int = 0,
    val saved: Int = 0,
    val message: String? = null,
    val indexing: Boolean = false
)

class ChatViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = ChatRepository(application)
    private val memoryRepo = MemoryRepository(application)
    private val extractor = MemoryExtractor(repo, memoryRepo)
    private val indexer = MemoryIndexer(memoryRepo)

    // Persists unsent input text across Settings navigation and app restarts.
    private val draftPrefs = application.getSharedPreferences("haven_drafts", Context.MODE_PRIVATE)

    var messages by mutableStateOf<List<ChatMessage>>(emptyList())
        private set

    var currentChatId by mutableStateOf<Long?>(null)
        private set

    var namingDialogVisible by mutableStateOf(false)
        private set

    var memoryJob by mutableStateOf<MemoryJobUi?>(null)
        private set

    var draftText by mutableStateOf(draftPrefs.getString(KEY_DRAFT, "") ?: "")
        private set

    fun updateDraft(text: String) {
        draftText = text
        draftPrefs.edit().putString(KEY_DRAFT, text).apply()
    }

    val modelStatus: String
        get() = EngineManager.modelName + " \u2022 " + EngineManager.statusText()

    private val searchQuery = MutableStateFlow("")

    @OptIn(ExperimentalCoroutinesApi::class)
    val chats: StateFlow<List<ChatSummary>> = searchQuery
        .flatMapLatest { query -> repo.observeChats(query) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun setSearchQuery(text: String) {
        searchQuery.value = text
    }

    private var nextLocalId: Long = -1L
    private val localOnlyIds = HashSet<Long>()
    private var working = false
    private var pendingText: String? = null

    private val isGenerating: Boolean
        get() = EngineManager.state == EngineManager.State.THINKING

    init {
        EngineManager.historyProvider = { historyForEngine(messages) }
    }

    fun sendMessage(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return

        if (isMemoryCommand(clean)) {
            rememberPersonalThings()
            return
        }

        if (working) return

        if (EngineManager.state == EngineManager.State.NAMING) {
            pendingText = clean
            namingDialogVisible = true
            return
        }

        if (isGenerating ||
            EngineManager.state == EngineManager.State.LOADING ||
            EngineManager.state == EngineManager.State.MEMORIZING
        ) return

        working = true

        val userMessage = ChatMessage(id = nextLocalId--, role = Role.USER, text = clean)
        messages = messages + userMessage

        val answerId = nextLocalId--
        messages = messages + ChatMessage(id = answerId, role = Role.ASSISTANT, text = "")

        viewModelScope.launch {
            val isNewChat = currentChatId == null
            val chatId = currentChatId
                ?: repo.createChat(ChatRepository.titleFromFirstMessage(clean))
            currentChatId = chatId

            repo.addMessage(chatId, userMessage)

            val tools = memoryTools(SettingsViewModel.active)

            startGeneration(
                chatId = chatId,
                answerId = answerId,
                userText = clean,
                isFirstExchange = isNewChat,
                tools = tools
            )
        }
    }

    private suspend fun memoryTools(s: AppSettings): List<EngineManager.ToolRunner> {
        val deepReady = s.heavySearch &&
                DeepSearch.filesReady(s.embedderPath, s.rerankerPath) &&
                memoryRepo.vectorCount(MemoryIndexer.embeddingModelName(s.embedderPath)) > 0

        val tools = ArrayList<EngineManager.ToolRunner>()
        if (s.memorySearch) tools.add(memorySearchTool(deepReady))
        if (deepReady) {
            tools.add(DeepSearch(memoryRepo, s.embedderPath, s.rerankerPath).toolRunner())
        }
        return tools
    }

    private fun memorySearchTool(deepAvailable: Boolean): EngineManager.ToolRunner =
        EngineManager.ToolRunner(
            name = MemorySearch.TOOL_NAME,
            description = MemorySearch.TOOL_DESCRIPTION,
            parametersJson = MemorySearch.TOOL_PARAMETERS_JSON,
            run = { argsJson, tokenBudget, countTokens ->
                val all = runBlocking { memoryRepo.allMemories() }
                MemorySearch.run(all, argsJson, tokenBudget, countTokens, deepAvailable)
            }
        )

    private fun startGeneration(
        chatId: Long,
        answerId: Long,
        userText: String,
        isFirstExchange: Boolean,
        tools: List<EngineManager.ToolRunner>
    ) {
        val answerSoFar = StringBuilder()
        val thinkingSoFar = StringBuilder()
        var toolWasUsed = false

        val thinkingOn = SettingsViewModel.active.thinkingEnabled
        val maxReply = SettingsViewModel.active.maxReplyTokens

        EngineManager.generate(
            userText = userText,
            maxNewTokens = maxReply,
            thinking = thinkingOn,

            onThinking = { piece ->
                thinkingSoFar.append(piece)
                updateMessage(answerId) { it.copy(thinking = thinkingSoFar.toString()) }
            },

            onAnswer = { piece ->
                answerSoFar.append(piece)
                updateMessage(answerId) { it.copy(text = answerSoFar.toString()) }
            },

            onDone = { result ->
                val failed = result.error != null
                val emptyStop = !failed && result.answer.isEmpty() && result.stopped

                updateMessage(answerId) { old ->
                    when {
                        failed -> old.copy(text = result.error ?: "")
                        emptyStop -> old.copy(text = "(stopped)")
                        else -> old.copy(
                            text = result.answer.ifEmpty { old.text },
                            thinking = if (toolWasUsed && thinkingSoFar.isNotEmpty()) {
                                thinkingSoFar.toString().trim()
                            } else {
                                result.thinking.ifEmpty { null }
                            },
                            tokensPerSecond = result.tokensPerSecond,
                            tokenCount = result.tokenCount
                        )
                    }
                }

                if (failed || emptyStop) localOnlyIds.add(answerId)

                finishTurn(
                    chatId = chatId,
                    answerId = answerId,
                    userText = userText,
                    cleanFinish = !failed && !result.stopped,
                    isFirstExchange = isFirstExchange
                )
            },

            onRestart = {
                toolWasUsed = true
                answerSoFar.clear()
                if (thinkingSoFar.isNotEmpty()) {
                    thinkingSoFar.append(TOOL_DIVIDER)
                }
                updateMessage(answerId) {
                    it.copy(
                        text = "",
                        thinking = if (thinkingSoFar.isNotEmpty()) thinkingSoFar.toString() else null
                    )
                }
            },

            tools = tools
        )
    }

    private fun finishTurn(
        chatId: Long,
        answerId: Long,
        userText: String,
        cleanFinish: Boolean,
        isFirstExchange: Boolean
    ) {
        viewModelScope.launch {
            val answer = messages.firstOrNull { it.id == answerId }
            if (answer != null && answerId !in localOnlyIds && answer.text.isNotBlank()) {
                repo.addMessage(chatId, answer)
            }

            val wantTitle = isFirstExchange &&
                    cleanFinish &&
                    SettingsViewModel.active.autoNameChats &&
                    answer != null &&
                    answer.text.isNotBlank()

            if (wantTitle && answer != null) {
                startNaming(chatId, userText, answer.text)
            }
            working = false
        }
    }

    private fun startNaming(chatId: Long, firstUserText: String, firstAnswer: String) {
        val systemPrompt = SettingsViewModel.systemPromptOf(SettingsViewModel.active)
        EngineManager.generateTitle(systemPrompt, firstUserText, firstAnswer) { title ->
            viewModelScope.launch {
                if (title != null) repo.renameChat(chatId, title)

                namingDialogVisible = false
                val waiting = pendingText
                pendingText = null
                if (waiting != null) sendMessage(waiting)
            }
        }
    }

    fun waitForNaming() {
        namingDialogVisible = false
    }

    fun cancelNaming() {
        namingDialogVisible = false
        EngineManager.cancelNaming()
    }

    fun stopGenerating() {
        EngineManager.stop()
    }

    fun startNewChat() {
        if (working || EngineManager.isBusy) return
        showEmptyChat()
    }

    fun openChat(chatId: Long) {
        if (working || EngineManager.isBusy) return
        working = true
        viewModelScope.launch {
            val loaded = repo.loadMessages(chatId)

            localOnlyIds.clear()
            pendingText = null
            messages = loaded
            currentChatId = chatId

            val s = SettingsViewModel.active
            EngineManager.openChat(
                systemPrompt = SettingsViewModel.systemPromptOf(s),
                history = historyForEngine(loaded),
                thinking = s.thinkingEnabled
            ) { }

            working = false
        }
    }

    fun renameChat(chatId: Long, title: String) {
        viewModelScope.launch { repo.renameChat(chatId, title) }
    }

    fun deleteChat(chatId: Long) {
        if (working || EngineManager.isBusy) return
        working = true
        viewModelScope.launch {
            try {
                removeChat(chatId)
            } finally {
                working = false
            }
        }
    }

    fun rememberPersonalThings() {
        if (memoryJob != null) return

        if (working || EngineManager.isBusy) {
            memoryJob = MemoryJobUi(
                running = false,
                message = "Gemma is busy. Try again in a moment."
            )
            return
        }

        val chatId = currentChatId
        if (chatId == null) {
            memoryJob = MemoryJobUi(
                running = false,
                message = "This chat has no messages yet, so there is nothing to remember."
            )
            return
        }

        startMemoryJob(chatId, deleteChatAfter = false)
    }

    fun deleteChatSavingMemories(chatId: Long) {
        if (memoryJob != null) return

        if (working || EngineManager.isBusy) {
            memoryJob = MemoryJobUi(
                running = false,
                message = "Gemma is busy. Try again in a moment. The chat was not deleted."
            )
            return
        }

        startMemoryJob(chatId, deleteChatAfter = true)
    }

    private fun canMakeVectors(s: AppSettings): Boolean =
        s.heavySearch && s.embedderPath.isNotBlank() && File(s.embedderPath).exists()

    private fun startMemoryJob(chatId: Long, deleteChatAfter: Boolean) {
        working = true
        memoryJob = MemoryJobUi(running = true)
        val s = SettingsViewModel.active

        viewModelScope.launch {
            val ui: MemoryJobUi = try {
                val result = extractor.run(
                    chatId = chatId,
                    memoryThinking = s.memoryThinking,
                    systemPrompt = SettingsViewModel.systemPromptOf(s),
                    chatThinking = s.thinkingEnabled,
                    restoreHistory = { historyForEngine(messages) },
                    onProgress = { p ->
                        memoryJob = MemoryJobUi(
                            running = true,
                            checked = p.checked,
                            total = p.total,
                            saved = p.saved
                        )
                    },
                    extractionPrompt = effectiveMemoryPrompt(s)
                )

                var indexText = ""
                var indexCancelled = false
                if (result.completed && canMakeVectors(s)) {
                    memoryJob = MemoryJobUi(running = true, saved = result.saved, indexing = true)
                    val index = indexer.run(
                        embedderPath = s.embedderPath,
                        systemPrompt = SettingsViewModel.systemPromptOf(s),
                        chatThinking = s.thinkingEnabled,
                        restoreHistory = { historyForEngine(messages) },
                        onProgress = { done, total ->
                            memoryJob = MemoryJobUi(
                                running = true,
                                checked = done,
                                total = total,
                                saved = result.saved,
                                indexing = true
                            )
                        }
                    )
                    indexText = indexMessage(index)
                    indexCancelled = index.cancelled
                }

                when {
                    !result.completed ->
                        MemoryJobUi(
                            running = false,
                            saved = result.saved,
                            message = memoryMessage(result) +
                                    (if (deleteChatAfter) NOT_DELETED_HINT else "")
                        )

                    !deleteChatAfter ->
                        MemoryJobUi(
                            running = false,
                            saved = result.saved,
                            message = memoryMessage(result) + indexText
                        )

                    indexCancelled ->
                        MemoryJobUi(
                            running = false,
                            saved = result.saved,
                            message = memoryMessage(result) + indexText + NOT_DELETED_HINT
                        )

                    removeChat(chatId) ->
                        MemoryJobUi(
                            running = false,
                            saved = result.saved,
                            message = deletedMessage(result.saved) + indexText
                        )

                    else ->
                        MemoryJobUi(
                            running = false,
                            saved = result.saved,
                            message = "The personal things were saved, but the chat could " +
                                    "not be deleted. Try deleting it again."
                        )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                MemoryJobUi(
                    running = false,
                    message = "Something went wrong: " + (e.message ?: e.javaClass.simpleName) +
                            (if (deleteChatAfter) NOT_DELETED_HINT else "")
                )
            } finally {
                working = false
            }
            memoryJob = ui
        }
    }

    fun cancelMemoryJob() {
        extractor.cancel()
        indexer.cancel()
    }

    fun dismissMemoryJob() {
        if (memoryJob?.running != true) memoryJob = null
    }

    override fun onCleared() {
        EngineManager.historyProvider = null
        EngineManager.stop()
        super.onCleared()
    }

    private suspend fun removeChat(chatId: Long): Boolean {
        try {
            repo.deleteChat(chatId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return false
        }
        try {
            memoryRepo.removeMarker(chatId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
        if (currentChatId == chatId) showEmptyChat()
        return true
    }

    private fun showEmptyChat() {
        localOnlyIds.clear()
        pendingText = null
        messages = emptyList()
        currentChatId = null
        EngineManager.newChat(SettingsViewModel.systemPromptOf(SettingsViewModel.active))
    }

    private fun historyForEngine(list: List<ChatMessage>): List<EngineManager.HistoryItem> {
        return list
            .filter { it.id !in localOnlyIds && it.text.isNotBlank() }
            .map { EngineManager.HistoryItem(isUser = it.role == Role.USER, text = it.text) }
    }

    private fun updateMessage(id: Long, change: (ChatMessage) -> ChatMessage) {
        messages = messages.map { if (it.id == id) change(it) else it }
    }

    private fun isMemoryCommand(text: String): Boolean {
        val t = text.trim().lowercase()
            .trimEnd('.', '!', '?', ' ')
            .replace(Regex("\\s+"), " ")
        return t == MEMORY_COMMAND
    }

    private fun memoriesText(n: Int): String = if (n == 1) "1 memory" else "$n memories"

    private fun memoryMessage(r: MemoryJobResult): String = when {
        r.error != null ->
            "Could not finish: " + r.error +
                    (if (r.saved > 0) "\n" + memoriesText(r.saved) + " saved before the problem." else "")
        r.cancelled ->
            if (r.saved > 0) "Cancelled. " + memoriesText(r.saved) + " saved before you cancelled."
            else "Cancelled. Nothing was saved."
        r.saved == 0 ->
            "Done. No new personal things were found in this chat."
        else ->
            "Done. " + memoriesText(r.saved) + " saved from this chat."
    }

    private fun deletedMessage(saved: Int): String =
        if (saved == 0) "No new personal things were found. The chat was deleted."
        else memoriesText(saved) + " saved. The chat was deleted."

    private fun indexMessage(r: IndexResult): String = when {
        r.error != null -> "\nSearch vectors could not be made: " + r.error
        r.cancelled -> "\nMaking the search vectors was cancelled."
        r.made == 1 -> "\n1 search vector made."
        r.made > 1 -> "\n" + r.made + " search vectors made."
        else -> ""
    }

    companion object {
        const val MEMORY_COMMAND = "remember my personal things from this chat"
        private const val KEY_DRAFT = "input_draft"
        private const val NOT_DELETED_HINT =
            "\nThe chat was NOT deleted. You can try again, or choose \"Delete without saving\"."
        private const val TOOL_DIVIDER = "\n\n---\n\n**Searched memories**\n\n---\n\n"
    }
}
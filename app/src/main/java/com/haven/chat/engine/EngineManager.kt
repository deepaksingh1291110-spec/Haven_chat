// =====================================================================
// EngineManager.kt  (app/src/main/java/com/haven/chat/engine/)
// WHAT: ONE shared object that owns the local inference engines:
//         - llama.cpp (LlamaBridge) for .gguf models
//         - LiteRT-LM (LiteRtEngine) for .litertlm models (GPU & CPU)
//       Both ViewModels (chat and settings) talk to THIS object and
//       never to LlamaBridge or LiteRtEngine directly.
//
// WHY AN "object": In Kotlin, "object" means there is exactly ONE copy
//       in the whole app. Good here, because the device RAM can hold
//       only ONE large model at a time.
//
// THREADS (important, simple rule):
//   - All engine calls run on ONE single background thread ("worker"),
//     one after another.
//   - The screen (UI) runs on the "main" thread. All callbacks given back
//     to the ViewModels are delivered on the main thread.
// =====================================================================
package com.haven.chat.engine

import android.os.Handler
import android.os.Looper
import android.os.Process
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.haven.chat.ChatListener
import com.haven.chat.LlamaBridge
import com.haven.chat.data.ModelFormat
import com.haven.chat.data.ModelStore
import java.io.File
import java.util.concurrent.Executors

object EngineManager {

    // -----------------------------------------------------------------
    // Status of the engine (what the chip shows)
    // -----------------------------------------------------------------
    enum class State {
        NOT_LOADED,   // no model in RAM
        LOADING,      // reading the model file into RAM (can take a while)
        READY,        // model loaded, waiting for a question
        THINKING,     // model is writing an answer right now
        NAMING,       // PHASE 3: model is writing a chat title (hidden, short)
        MEMORIZING,   // PHASE 4: model is finding the personal messages of a chat
        ERROR         // something failed; see errorMessage
    }

    var state by mutableStateOf(State.NOT_LOADED)
        private set

    var errorMessage by mutableStateOf("")
        private set

    var modelName by mutableStateOf("gemma")
        private set

    var answering by mutableStateOf(false)
        private set

    var thinkingSeen by mutableStateOf(false)
        private set

    var searchingMemory by mutableStateOf(false)
        private set

    var modelInfo by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    val modelContextMax: Int?
        get() = modelInfo["n_ctx_train"]?.toIntOrNull()?.takeIf { it > 0 }

    val modelHasThinking: Boolean?
        get() = if (modelInfo.isEmpty()) null else modelInfo["thinking_template"] == "1"

    val modelEffortLevels: List<String>
        get() = modelInfo["effort_levels"]
            ?.split(',')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?: emptyList()

    fun statusText(): String = when (state) {
        State.NOT_LOADED -> "Not loaded"
        State.LOADING -> "Loading..."
        State.READY -> "Ready"
        State.THINKING ->
            if (searchingMemory) "Searching memories..."
            else if (answering) "Writing..."
            else if (thinkingSeen) "Thinking..."
            else "Reading..."
        State.NAMING -> "Naming chat..."
        State.MEMORIZING -> "Saving memories..."
        State.ERROR -> "Error"
    }

    val isBusy: Boolean
        get() = state == State.LOADING || state == State.THINKING ||
                state == State.NAMING || state == State.MEMORIZING

    // -----------------------------------------------------------------
    // PARAMS: how the model picks its next word (and the stop text)
    // -----------------------------------------------------------------
    class Sampling(
        val temp: Float = 0.3f,
        val topK: Int = 40,
        val topP: Float = 0.95f,
        val minP: Float = 0.0f,
        val repeatPenalty: Float = 1.0f,
        val seed: Int = -1,
        val stopSequence: String = "",
        val reasoningEffort: String = ""
    )

    private val JOB_SAMPLING = Sampling()

    @Volatile private var currentSampling = Sampling()

    private fun applySamplingOn(b: LlamaBridge, s: Sampling) {
        b.setSampling(s.temp, s.topK, s.topP, s.minP, s.repeatPenalty, s.seed)
        b.setStopSequence(s.stopSequence.toByteArray(Charsets.UTF_8))
        b.setReasoningEffort(s.reasoningEffort)
    }

    private fun applySamplingOnLiteRt(s: Sampling) {
        LiteRtEngine.setSampling(s.temp, s.topK, s.topP, s.seed)
        LiteRtEngine.setStopSequence(s.stopSequence)
    }

    fun setSampling(s: Sampling) {
        currentSampling = s
        worker.execute {
            try {
                if (isLiteRt) {
                    applySamplingOnLiteRt(s)
                } else {
                    bridge?.let { applySamplingOn(it, s) }
                }
            } catch (t: Throwable) {
                // Sampling is a convenience, not a must.
            }
        }
    }

    // -----------------------------------------------------------------
    // PHASE 3: one old message, handed over by the ChatViewModel
    // -----------------------------------------------------------------
    class HistoryItem(val isUser: Boolean, val text: String)

    @Volatile var historyProvider: (() -> List<HistoryItem>)? = null

    // -----------------------------------------------------------------
    // Result of one generate() call
    // -----------------------------------------------------------------
    class Result(
        val answer: String,
        val thinking: String,
        val tokenCount: Int?,
        val tokensPerSecond: Float?,
        val stopped: Boolean,
        val error: String?
    )

    // -----------------------------------------------------------------
    // PHASE 4: result of one classifyBatch() call
    // -----------------------------------------------------------------
    class BatchResult(
        val items: List<MemoryPrompts.PersonalItem>?,
        val cancelled: Boolean,
        val error: String?
    ) {
        val personal: List<Int>?
            get() = items?.map { it.number }
    }

    // -----------------------------------------------------------------
    // STEP 7: result of embedTexts()
    // -----------------------------------------------------------------
    class EmbedResult(
        val vectors: List<FloatArray>?,
        val cancelled: Boolean,
        val error: String?
    )

    // -----------------------------------------------------------------
    // STEP 7: the model swap handle (used by deep search and embedTexts)
    // -----------------------------------------------------------------
    class SearchSwap internal constructor(
        private val b: LlamaBridge,
        private val threads: Int,
        private val mainIsLiteRt: Boolean,
        private val reloadMain: () -> String?
    ) {
        private var mainFreed = false
        private var auxLoaded = false

        val isStopRequested: Boolean
            get() = stopRequested

        private fun loadAux(path: String, kind: Int): String? {
            if (!mainFreed) {
                if (mainIsLiteRt) {
                    LiteRtEngine.unload()
                } else {
                    b.unload()
                }
                mainFreed = true
            }
            if (auxLoaded) {
                b.unloadAux()
                auxLoaded = false
            }
            if (path.isBlank() || !File(path).exists()) {
                return "Search model file not found: $path"
            }
            return when (val rc = b.loadAux(path, kind, threads)) {
                0 -> {
                    auxLoaded = true
                    null
                }
                1 -> "The search model file could not be loaded (wrong file or not enough RAM)."
                2 -> "The search model loaded but its context could not be created."
                3 -> "Unknown search model kind."
                4 -> "The main model is still loaded, so the search model could not be loaded."
                else -> "Loading the search model failed (code $rc)."
            }
        }

        fun useEmbedder(path: String): String? = loadAux(path, LlamaBridge.KIND_EMBEDDER)

        fun useReranker(path: String): String? = loadAux(path, LlamaBridge.KIND_RERANKER)

        fun embed(text: String): FloatArray? {
            if (!auxLoaded) return null
            return b.embed(text.toByteArray(Charsets.UTF_8))
        }

        fun rerank(query: String, document: String): Float? {
            if (!auxLoaded) return null
            val score = b.rerankScore(query.toByteArray(Charsets.UTF_8), document.toByteArray(Charsets.UTF_8))
            return if (score <= -1e5f) null else score
        }

        internal fun close(): String? {
            if (auxLoaded) {
                try {
                    b.unloadAux()
                } catch (t: Throwable) {
                    // nothing to do
                }
                auxLoaded = false
            }
            if (!mainFreed) return null
            mainFreed = false
            return reloadMain()
        }
    }

    // -----------------------------------------------------------------
    // STEP 6 / STEP 7: a tool that the model may call during generate()
    // -----------------------------------------------------------------
    class ToolRunner(
        val name: String,
        val description: String,
        val parametersJson: String,
        val run: ((argsJson: String, tokenBudget: Int, countTokens: (String) -> Int) -> String)? = null,
        val runDeep: ((argsJson: String, tokenBudget: Int, countTokens: (String) -> Int, swap: SearchSwap) -> String)? = null
    )

    private class ToolOutcome(val text: String, val reloadError: String?)

    // -----------------------------------------------------------------
    // PHASE 3: numbers used when an old chat is put back into context
    // -----------------------------------------------------------------
    private const val REPLY_RESERVE_THINKING = 1000
    private const val REPLY_RESERVE_NORMAL = 500
    private const val NEXT_USER_MESSAGE_ROOM = 300
    private const val PER_MESSAGE_OVERHEAD = 8

    private const val TITLE_MAX_TOKENS = 16
    private const val TITLE_MAX_CHARS = 60
    private const val TITLE_PROMPT =
        "Write a short title for this conversation, at most 6 words, " +
        "in the same language as my first message. " +
        "Reply with the title only: no quotes, no full stop."

    private const val MEMORY_ATTEMPTS = 2
    private const val MAX_TOOL_ROUNDS = 2

    // -----------------------------------------------------------------
    // Private parts
    // -----------------------------------------------------------------
    private val worker = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile private var bridge: LlamaBridge? = null
    @Volatile private var started = false
    @Volatile private var stopRequested = false

    @Volatile private var loadedContext = 0
    @Volatile private var loadedPath = ""
    @Volatile private var loadedThreads = 4
    @Volatile private var loadedFormat: ModelFormat = ModelFormat.GGUF
    @Volatile private var liteRtBackendMode: LiteRtBackendMode = LiteRtBackendMode.AUTO
    @Volatile private var liteRtCacheDir: String? = null

    private val isLiteRt: Boolean
        get() = loadedFormat == ModelFormat.LITERT_LM

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else mainHandler.post(block)
    }

    private inline fun <T> withThreadPriority(priority: Int, block: () -> T): T {
        val prev = try {
            Process.getThreadPriority(Process.myTid())
        } catch (_: Throwable) {
            Process.THREAD_PRIORITY_DEFAULT
        }
        try {
            Process.setThreadPriority(priority)
        } catch (_: Throwable) {
            // ignore on non-Android/restricted environments
        }
        return try {
            block()
        } finally {
            try {
                Process.setThreadPriority(prev)
            } catch (_: Throwable) {
                // ignore
            }
        }
    }

    private fun setState(newState: State, message: String = "") {
        onMain {
            state = newState
            errorMessage = message
            searchingMemory = false
            if (newState != State.THINKING) {
                answering = false
                thinkingSeen = false
            }
        }
    }

    // -----------------------------------------------------------------
    // 1) init / LiteRT configuration
    // -----------------------------------------------------------------
    fun init(nativeLibDir: String, cacheDir: String? = null) {
        if (cacheDir != null) {
            liteRtCacheDir = cacheDir.takeIf { it.isNotBlank() }
        }
        if (started) return
        started = true
        worker.execute {
            try {
                val b = LlamaBridge()
                b.init(nativeLibDir)
                bridge = b
            } catch (t: Throwable) {
                setState(State.ERROR, "Could not start the engine: " + (t.message ?: t.javaClass.simpleName))
            }
        }
    }

    fun setCacheDir(cacheDir: String?) {
        liteRtCacheDir = cacheDir?.takeIf { it.isNotBlank() }
    }

    fun setLiteRtBackend(modeId: String) {
        liteRtBackendMode = LiteRtBackendMode.fromId(modeId)
    }

    // -----------------------------------------------------------------
    // 2) load: auto-detects .gguf (llama.cpp) vs .litertlm (LiteRT-LM)
    // -----------------------------------------------------------------
    fun load(
        path: String,
        contextSize: Int,
        threads: Int,
        systemPrompt: String,
        thinking: Boolean = true,
        sampling: Sampling? = null,
        liteRtBackend: String? = null,
        onDone: (String?) -> Unit
    ) {
        if (isBusy) {
            onDone("The engine is busy. Wait a moment and try again.")
            return
        }

        val file = File(path)
        if (!file.exists()) {
            val msg = "Model file not found: $path"
            setState(State.ERROR, msg)
            onDone(msg)
            return
        }
        if (!file.canRead()) {
            val msg = "Cannot read the model file. Allow \"All files access\" for Haven Chat."
            setState(State.ERROR, msg)
            onDone(msg)
            return
        }

        val format = ModelStore.formatForPath(path) ?: ModelFormat.GGUF
        if (liteRtBackend != null) {
            liteRtBackendMode = LiteRtBackendMode.fromId(liteRtBackend)
        }

        modelName = file.nameWithoutExtension
        setState(State.LOADING)

        if (sampling != null) currentSampling = sampling

        val history: List<HistoryItem> = try {
            historyProvider?.invoke() ?: emptyList()
        } catch (t: Throwable) {
            emptyList()
        }

        worker.execute {
            withThreadPriority(Process.THREAD_PRIORITY_MORE_FAVORABLE) {
                val b = bridge
                if (b == null && format == ModelFormat.GGUF) {
                    val msg = if (errorMessage.isNotEmpty()) errorMessage else "The engine is not started yet. Try again."
                    setState(State.ERROR, msg)
                    onMain { onDone(msg) }
                    return@withThreadPriority
                }
                try {
                    b?.unload()
                    LiteRtEngine.unload()
                    loadedContext = 0
                    onMain { modelInfo = emptyMap() }

                    if (format == ModelFormat.LITERT_LM) {
                        val rc = LiteRtEngine.loadModel(
                            path = path,
                            nCtx = contextSize,
                            threads = threads,
                            cacheDir = liteRtCacheDir,
                            mode = liteRtBackendMode
                        )
                        if (rc != 0) {
                            val detail = LiteRtEngine.lastLogText.takeLast(200).trim()
                            val msg = if (detail.isNotEmpty()) {
                                "Could not load LiteRT-LM model: $detail"
                            } else {
                                "Could not load LiteRT-LM model (code $rc)."
                            }
                            setState(State.ERROR, msg)
                            onMain { onDone(msg) }
                        } else {
                            loadedFormat = ModelFormat.LITERT_LM
                            loadedContext = contextSize
                            loadedPath = path
                            loadedThreads = threads

                            try {
                                applySamplingOnLiteRt(currentSampling)
                            } catch (_: Throwable) {
                            }
                            val facts: Map<String, String> = try {
                                LlamaBridge.parseModelInfo(LiteRtEngine.modelInfoText())
                            } catch (_: Throwable) {
                                emptyMap()
                            }
                            onMain { modelInfo = facts }

                            replayOnWorker(b, systemPrompt, history, thinking)
                            setState(State.READY)
                            onMain { onDone(null) }
                        }
                    } else {
                        val nnBridge = b!!
                        val rc = nnBridge.loadModel(path, contextSize, threads)
                        if (rc != 0) {
                            val why = when (rc) {
                                1 -> "The model file could not be loaded (wrong file or not enough RAM)."
                                2 -> "The model loaded but the context could not be created. Try a smaller context size."
                                else -> "Loading failed (code $rc)."
                            }
                            val msg = (why + " " + nnBridge.lastLog().takeLast(150)).trim()
                            setState(State.ERROR, msg)
                            onMain { onDone(msg) }
                        } else {
                            loadedFormat = ModelFormat.GGUF
                            loadedContext = contextSize
                            loadedPath = path
                            loadedThreads = threads

                            try {
                                applySamplingOn(nnBridge, currentSampling)
                            } catch (_: Throwable) {
                            }
                            val facts: Map<String, String> = try {
                                LlamaBridge.parseModelInfo(nnBridge.modelInfo())
                            } catch (_: Throwable) {
                                emptyMap()
                            }
                            onMain { modelInfo = facts }

                            replayOnWorker(nnBridge, systemPrompt, history, thinking)
                            setState(State.READY)
                            onMain { onDone(null) }
                        }
                    }
                } catch (t: Throwable) {
                    val msg = "Loading failed: " + (t.message ?: t.javaClass.simpleName)
                    setState(State.ERROR, msg)
                    onMain { onDone(msg) }
                }
            }
        }
    }

    // -----------------------------------------------------------------
    // PHASE 3: openChat: put an OLD chat into context
    // -----------------------------------------------------------------
    fun openChat(
        systemPrompt: String,
        history: List<HistoryItem>,
        thinking: Boolean,
        onDone: (Int) -> Unit
    ) {
        when (state) {
            State.READY -> worker.execute {
                val b = bridge
                val n = try {
                    if (isLiteRt || b != null) replayOnWorker(b, systemPrompt, history, thinking) else 0
                } catch (_: Throwable) {
                    0
                }
                onMain { onDone(n) }
            }
            State.NOT_LOADED, State.ERROR -> onDone(0)
            else -> onDone(-1)
        }
    }

    private fun replayOnWorker(
        b: LlamaBridge?,
        systemPrompt: String,
        history: List<HistoryItem>,
        thinking: Boolean
    ): Int {
        if (isLiteRt) {
            LiteRtEngine.resetChat(systemPrompt)
        } else {
            b?.resetChat(systemPrompt.toByteArray(Charsets.UTF_8))
        }
        if (history.isEmpty()) return 0

        val reserve = if (thinking) REPLY_RESERVE_THINKING else REPLY_RESERVE_NORMAL
        var budget = loadedContext - tokensOf(b, systemPrompt) - reserve - NEXT_USER_MESSAGE_ROOM

        val picked = ArrayList<HistoryItem>()
        var i = history.size - 1
        while (i >= 0) {
            val cost = tokensOf(b, history[i].text) + PER_MESSAGE_OVERHEAD
            if (cost > budget) break
            budget -= cost
            picked.add(history[i])
            i--
        }
        picked.reverse()

        val cleaned = ArrayList<HistoryItem>()
        for (m in picked) {
            if (cleaned.isNotEmpty() && cleaned[cleaned.size - 1].isUser == m.isUser) {
                cleaned.removeAt(cleaned.size - 1)
            }
            cleaned.add(m)
        }
        while (cleaned.isNotEmpty() && !cleaned[0].isUser) cleaned.removeAt(0)
        if (cleaned.isNotEmpty() && cleaned[cleaned.size - 1].isUser) {
            cleaned.removeAt(cleaned.size - 1)
        }

        for (m in cleaned) {
            val role = if (m.isUser) "user" else "assistant"
            if (isLiteRt) {
                LiteRtEngine.appendMessage(role, m.text)
            } else {
                b?.appendMessage(role, m.text.toByteArray(Charsets.UTF_8))
            }
        }
        return cleaned.size
    }

    private fun tokensOf(b: LlamaBridge?, text: String): Int {
        if (text.isEmpty()) return 0
        if (isLiteRt) return LiteRtEngine.countTokensApprox(text)
        val n = b?.countTokens(text.toByteArray(Charsets.UTF_8)) ?: -1
        return if (n >= 0) n else text.length / 3 + 1
    }

    private fun reloadMainOnWorker(b: LlamaBridge): String? {
        return try {
            if (isLiteRt) {
                val rc = LiteRtEngine.loadModel(
                    path = loadedPath,
                    nCtx = loadedContext,
                    threads = loadedThreads,
                    cacheDir = liteRtCacheDir,
                    mode = liteRtBackendMode
                )
                if (rc == 0) {
                    try {
                        applySamplingOnLiteRt(currentSampling)
                    } catch (_: Throwable) {
                    }
                    null
                } else {
                    "LiteRT-LM model could not be loaded again after the search: " +
                            LiteRtEngine.lastLogText.takeLast(150).trim()
                }
            } else {
                val rc = b.loadModel(loadedPath, loadedContext, loadedThreads)
                if (rc == 0) {
                    null
                } else {
                    "Gemma could not be loaded again after the search (code $rc). " +
                            b.lastLog().takeLast(150).trim()
                }
            }
        } catch (t: Throwable) {
            "The main model could not be loaded again after the search: " + (t.message ?: t.javaClass.simpleName)
        }
    }

    private fun runToolOnWorker(
        b: LlamaBridge,
        runner: ToolRunner,
        argsJson: String,
        tokenBudget: Int
    ): ToolOutcome {
        val counter: (String) -> Int = { text -> tokensOf(b, text) }

        val deep = runner.runDeep
        if (deep != null) {
            val swap = SearchSwap(b, loadedThreads, isLiteRt) { reloadMainOnWorker(b) }
            val text = try {
                deep(argsJson, tokenBudget, counter, swap)
            } catch (_: Throwable) {
                "The deep search failed. Tell the user you could not look."
            }
            val reloadError = swap.close()
            return ToolOutcome(text, reloadError)
        }

        val light = runner.run
        val text = try {
            if (light != null) light(argsJson, tokenBudget, counter) else "This tool cannot run."
        } catch (_: Throwable) {
            "The search failed. Tell the user you could not look."
        }
        return ToolOutcome(text, null)
    }

    // -----------------------------------------------------------------
    // 3) generate: ask the loaded model one question and stream the answer
    // -----------------------------------------------------------------
    fun generate(
        userText: String,
        maxNewTokens: Int,
        thinking: Boolean,
        onThinking: (String) -> Unit,
        onAnswer: (String) -> Unit,
        onDone: (Result) -> Unit,
        tool: ToolRunner? = null,
        onRestart: () -> Unit = {},
        tools: List<ToolRunner> = emptyList()
    ) {
        if (state != State.READY) {
            val msg = when (state) {
                State.THINKING -> "Gemma is still answering."
                State.NAMING -> "Gemma is still naming the chat. Try again in a moment."
                State.MEMORIZING -> "Gemma is still saving memories. Try again in a moment."
                else -> "No model is loaded. Open Settings and tap Load Model."
            }
            onDone(Result("", "", null, null, false, msg))
            return
        }

        stopRequested = false
        answering = false
        thinkingSeen = false
        setState(State.THINKING)

        worker.execute {
            withThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY) {
                val b = bridge
                if (b == null) {
                    setState(State.ERROR, "The engine is not started.")
                    onMain { onDone(Result("", "", null, null, false, "The engine is not started.")) }
                    return@withThreadPriority
                }

                val listener = object : ChatListener {
                    override fun onDelta(kind: Int, bytes: ByteArray): Boolean {
                        val piece = String(bytes, Charsets.UTF_8)
                        onMain {
                            if (kind == ChatListener.THINKING) {
                                thinkingSeen = true
                                onThinking(piece)
                            } else {
                                answering = true
                                onAnswer(piece)
                            }
                        }
                        return !stopRequested
                    }
                }

                val allTools = listOfNotNull(tool) + tools
                var swapFailure: String? = null
                val usingLiteRt = isLiteRt

                val result: Result = try {
                    if (usingLiteRt) {
                        LiteRtEngine.clearTools()
                        for (t in allTools) {
                            LiteRtEngine.addTool(t.name, t.description, t.parametersJson)
                        }
                    } else {
                        b.clearTools()
                        for (t in allTools) {
                            b.addTool(
                                t.name,
                                t.description.toByteArray(Charsets.UTF_8),
                                t.parametersJson.toByteArray(Charsets.UTF_8)
                            )
                        }
                    }

                    var stats = if (usingLiteRt) {
                        LiteRtEngine.generate(userText, maxNewTokens, thinking, listener)
                    } else {
                        b.generate(userText.toByteArray(Charsets.UTF_8), maxNewTokens, thinking, listener)
                    }

                    var rounds = 0
                    var gaveUp = false
                    while (true) {
                        if (allTools.isEmpty() || stopRequested ||
                            stats.startsWith("ERROR") || stats.startsWith("STOPPED")
                        ) break

                        val calls = if (usingLiteRt) LiteRtEngine.lastToolCalls else b.lastToolCalls()
                        if (calls.isEmpty()) break

                        if (rounds >= MAX_TOOL_ROUNDS) {
                            gaveUp = true
                            break
                        }
                        rounds++

                        onMain {
                            answering = false
                            thinkingSeen = false
                            searchingMemory = true
                            onRestart()
                        }

                        val budget = MemorySearch.tokenBudget(loadedContext)
                        for (call in calls) {
                            val runner = allTools.firstOrNull { it.name == call.name }
                            val text: String
                            if (runner == null) {
                                text = "There is no tool with this name. Answer without it."
                            } else if (stopRequested) {
                                text = "The user pressed Stop. Do not search any more."
                            } else {
                                val outcome = runToolOnWorker(b, runner, call.argumentsJson, budget)
                                text = outcome.text
                                if (outcome.reloadError != null) swapFailure = outcome.reloadError
                            }
                            if (swapFailure == null) {
                                if (usingLiteRt) {
                                    LiteRtEngine.addToolResult(call.name, text)
                                } else {
                                    b.addToolResult(call.id, call.name, text.toByteArray(Charsets.UTF_8))
                                }
                            }
                        }

                        onMain { searchingMemory = false }

                        if (swapFailure != null) break

                        if (stopRequested) {
                            stats = "STOPPED while searching memories"
                            break
                        }

                        stats = if (usingLiteRt) {
                            LiteRtEngine.generate("", maxNewTokens, thinking, listener)
                        } else {
                            b.generate(ByteArray(0), maxNewTokens, thinking, listener)
                        }
                    }

                    val failure = swapFailure
                    when {
                        failure != null ->
                            Result("", "", null, null, false, failure)
                        stats.startsWith("ERROR") ->
                            Result("", "", null, null, false, stats.removePrefix("ERROR:").trim())
                        stats.startsWith("STOPPED") || stopRequested ->
                            Result("", "", null, null, true, null)
                        gaveUp ->
                            Result(
                                "", "", null, null, false,
                                "Gemma kept searching your memories without giving an answer. Try asking again."
                            )
                        usingLiteRt -> {
                            val m = Regex("~(\\d+) tokens ([0-9.]+) t/s").find(stats)
                            Result(
                                answer = LiteRtEngine.lastContent.trim(),
                                thinking = LiteRtEngine.lastReasoning.trim(),
                                tokenCount = m?.groupValues?.get(1)?.toIntOrNull(),
                                tokensPerSecond = m?.groupValues?.get(2)?.toFloatOrNull(),
                                stopped = stopRequested,
                                error = null
                            )
                        }
                        else -> {
                            val m = Regex("answer (\\d+) tokens ([0-9.]+) t/s").find(stats)
                            Result(
                                answer = b.lastAnswer().trim(),
                                thinking = b.lastThinking().trim(),
                                tokenCount = m?.groupValues?.get(1)?.toIntOrNull(),
                                tokensPerSecond = m?.groupValues?.get(2)?.toFloatOrNull(),
                                stopped = stopRequested,
                                error = null
                            )
                        }
                    }
                } catch (t: Throwable) {
                    Result("", "", null, null, false, "Generation failed: " + (t.message ?: t.javaClass.simpleName))
                }

                try {
                    if (usingLiteRt) LiteRtEngine.clearTools() else b.clearTools()
                } catch (_: Throwable) {
                }

                val failureText = swapFailure
                if (failureText != null) setState(State.ERROR, failureText) else setState(State.READY)
                onMain { onDone(result) }
            }
        }
    }

    // -----------------------------------------------------------------
    // PHASE 3: generateTitle: the hidden "give this chat a name" request
    // -----------------------------------------------------------------
    fun generateTitle(
        systemPrompt: String,
        firstUserText: String,
        firstAnswer: String,
        onDone: (String?) -> Unit
    ) {
        if (state != State.READY) {
            onDone(null)
            return
        }

        stopRequested = false
        setState(State.NAMING)

        worker.execute {
            val b = bridge
            val usingLiteRt = isLiteRt
            var title: String? = null

            if (usingLiteRt || b != null) {
                try {
                    try {
                        if (usingLiteRt) applySamplingOnLiteRt(JOB_SAMPLING) else applySamplingOn(b!!, JOB_SAMPLING)
                    } catch (_: Throwable) {
                    }

                    val listener = object : ChatListener {
                        override fun onDelta(kind: Int, bytes: ByteArray): Boolean = !stopRequested
                    }
                    val stats = if (usingLiteRt) {
                        LiteRtEngine.generate(TITLE_PROMPT, TITLE_MAX_TOKENS, false, listener)
                    } else {
                        b!!.generate(
                            TITLE_PROMPT.toByteArray(Charsets.UTF_8),
                            TITLE_MAX_TOKENS,
                            false,
                            listener
                        )
                    }
                    if (!stats.startsWith("ERROR") && !stats.startsWith("STOPPED") && !stopRequested) {
                        val raw = if (usingLiteRt) LiteRtEngine.lastContent else b!!.lastAnswer()
                        title = cleanTitle(raw)
                    }
                } catch (_: Throwable) {
                    title = null
                }

                try {
                    if (usingLiteRt) applySamplingOnLiteRt(currentSampling) else applySamplingOn(b!!, currentSampling)
                } catch (_: Throwable) {
                }

                try {
                    if (usingLiteRt) {
                        LiteRtEngine.resetChat(systemPrompt)
                        LiteRtEngine.appendMessage("user", firstUserText)
                        if (firstAnswer.isNotEmpty()) {
                            LiteRtEngine.appendMessage("assistant", firstAnswer)
                        }
                    } else {
                        b!!.resetChat(systemPrompt.toByteArray(Charsets.UTF_8))
                        b.appendMessage("user", firstUserText.toByteArray(Charsets.UTF_8))
                        if (firstAnswer.isNotEmpty()) {
                            b.appendMessage("assistant", firstAnswer.toByteArray(Charsets.UTF_8))
                        }
                    }
                } catch (_: Throwable) {
                }
            }

            setState(State.READY)
            onMain { onDone(title) }
        }
    }

    fun cancelNaming() {
        stop()
    }

    private fun cleanTitle(raw: String): String? {
        var t = raw.lineSequence().firstOrNull { it.isNotBlank() }?.trim() ?: return null
        t = t.trim('"', '\'', '`', '*', '#', ' ', '\u201C', '\u201D')
        if (t.startsWith("title:", ignoreCase = true)) t = t.substring(6).trim()
        t = t.trim('"', '\'', '`', '*', ' ', '\u201C', '\u201D')
        t = t.trimEnd('.', '!', ' ')
        if (t.length > TITLE_MAX_CHARS) t = t.take(TITLE_MAX_CHARS).trimEnd()
        return if (t.isEmpty()) null else t
    }

    // -----------------------------------------------------------------
    // PHASE 4: memory extraction
    // -----------------------------------------------------------------
    fun startMemorizing(): String? {
        return when (state) {
            State.READY -> {
                stopRequested = false
                setState(State.MEMORIZING)
                null
            }
            State.NOT_LOADED, State.ERROR ->
                "No model is loaded. Open Settings and tap Load Model."
            else ->
                "Gemma is busy. Try again in a moment."
        }
    }

    fun classifyBatch(
        batchMessage: String,
        batchSize: Int,
        thinking: Boolean,
        prompt: String = MemoryPrompts.EXTRACTION_SYSTEM_PROMPT,
        onDone: (BatchResult) -> Unit
    ) {
        if (state != State.MEMORIZING) {
            onDone(BatchResult(null, false, "The memory job was not started."))
            return
        }

        worker.execute {
            val b = bridge
            val usingLiteRt = isLiteRt
            if (!usingLiteRt && b == null) {
                onMain { onDone(BatchResult(null, false, "The engine is not started.")) }
                return@execute
            }

            try {
                if (usingLiteRt) applySamplingOnLiteRt(JOB_SAMPLING) else applySamplingOn(b!!, JOB_SAMPLING)
            } catch (_: Throwable) {
            }

            val result: BatchResult = try {
                var items: List<MemoryPrompts.PersonalItem>? = null
                var error: String? = null
                var cancelled = false
                var attempt = 0

                while (attempt < MEMORY_ATTEMPTS && items == null && error == null && !cancelled) {
                    attempt++

                    if (stopRequested) {
                        cancelled = true
                        break
                    }

                    if (usingLiteRt) {
                        LiteRtEngine.resetChat(prompt)
                    } else {
                        b!!.resetChat(prompt.toByteArray(Charsets.UTF_8))
                    }

                    val listener = object : ChatListener {
                        override fun onDelta(kind: Int, bytes: ByteArray): Boolean = !stopRequested
                    }
                    val stats = if (usingLiteRt) {
                        LiteRtEngine.generate(
                            batchMessage,
                            MemoryPrompts.maxNewTokens(thinking),
                            thinking,
                            listener
                        )
                    } else {
                        b!!.generate(
                            batchMessage.toByteArray(Charsets.UTF_8),
                            MemoryPrompts.maxNewTokens(thinking),
                            thinking,
                            listener
                        )
                    }

                    when {
                        stopRequested || stats.startsWith("STOPPED") ->
                            cancelled = true
                        stats.startsWith("ERROR") ->
                            error = stats.removePrefix("ERROR:").trim()
                        else -> {
                            val raw = if (usingLiteRt) LiteRtEngine.lastContent else b!!.lastAnswer()
                            items = MemoryPrompts.parsePersonalItems(raw, batchSize)
                        }
                    }
                }
                BatchResult(items, cancelled, error)
            } catch (t: Throwable) {
                BatchResult(null, false, "Reading the messages failed: " + (t.message ?: t.javaClass.simpleName))
            }

            try {
                if (usingLiteRt) applySamplingOnLiteRt(currentSampling) else applySamplingOn(b!!, currentSampling)
            } catch (_: Throwable) {
            }

            onMain { onDone(result) }
        }
    }

    fun embedTexts(
        embedderPath: String,
        texts: List<String>,
        onProgress: (Int) -> Unit,
        onDone: (EmbedResult) -> Unit
    ) {
        if (state != State.MEMORIZING) {
            onDone(EmbedResult(null, false, "The memory job was not started."))
            return
        }
        if (texts.isEmpty()) {
            onDone(EmbedResult(emptyList(), false, null))
            return
        }

        worker.execute {
            val b = bridge
            if (b == null) {
                onMain { onDone(EmbedResult(null, false, "The engine is not started.")) }
                return@execute
            }

            val swap = SearchSwap(b, loadedThreads, isLiteRt) { reloadMainOnWorker(b) }
            val vectors = ArrayList<FloatArray>()
            var error: String? = null
            var cancelled = false

            try {
                error = swap.useEmbedder(embedderPath)
                if (error == null) {
                    for ((index, text) in texts.withIndex()) {
                        if (stopRequested) {
                            cancelled = true
                            break
                        }
                        val vector = swap.embed(text)
                        if (vector == null) {
                            error = "The embedding model could not read one of the memories."
                            break
                        }
                        vectors.add(vector)
                        onMain { onProgress(index + 1) }
                    }
                }
            } catch (t: Throwable) {
                error = "Making the search vectors failed: " + (t.message ?: t.javaClass.simpleName)
            }

            val reloadError = swap.close()
            if (reloadError != null) {
                setState(State.ERROR, reloadError)
                onMain { onDone(EmbedResult(null, cancelled, reloadError)) }
                return@execute
            }

            val ok = error == null && !cancelled
            onMain { onDone(EmbedResult(if (ok) vectors else null, cancelled, error)) }
        }
    }

    fun finishMemorizing(
        systemPrompt: String,
        history: List<HistoryItem>,
        thinking: Boolean,
        onDone: () -> Unit
    ) {
        if (state != State.MEMORIZING) {
            onDone()
            return
        }
        worker.execute {
            val b = bridge
            try {
                if (isLiteRt || b != null) replayOnWorker(b, systemPrompt, history, thinking)
            } catch (_: Throwable) {
            }
            setState(State.READY)
            onMain { onDone() }
        }
    }

    fun cancelMemorizing() {
        stop()
    }

    // -----------------------------------------------------------------
    // 4) stop / newChat / unload
    // -----------------------------------------------------------------
    fun stop() {
        stopRequested = true
        if (isLiteRt) {
            LiteRtEngine.stop()
        } else {
            bridge?.stop()
        }
    }

    fun newChat(systemPrompt: String) {
        worker.execute {
            try {
                if (isLiteRt) {
                    LiteRtEngine.resetChat(systemPrompt)
                } else {
                    bridge?.resetChat(systemPrompt.toByteArray(Charsets.UTF_8))
                }
            } catch (_: Throwable) {
            }
        }
    }

    fun unload() {
        worker.execute {
            try {
                bridge?.unload()
            } catch (_: Throwable) {
            }
            try {
                LiteRtEngine.unload()
            } catch (_: Throwable) {
            }
            loadedContext = 0
            loadedPath = ""
            onMain { modelInfo = emptyMap() }
            setState(State.NOT_LOADED)
        }
    }
}
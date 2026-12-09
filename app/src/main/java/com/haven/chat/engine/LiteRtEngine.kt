// =====================================================================
// LiteRtEngine.kt  (app/src/main/java/com/haven/chat/engine/)
// WHAT: Kotlin wrapper around Google's LiteRT-LM SDK for .litertlm models.
//       Mirrors LlamaBridge's lifecycle and streaming contract so
//       EngineManager can transparently run .gguf (llama.cpp) and
//       .litertlm (LiteRT-LM) models, including CPU, GPU, GPU-only
//       models, thinking channels, tool calls, and heavy-search swaps.
//
// THREADING: All methods except stop() are called from EngineManager's
//            single background worker thread.
// =====================================================================
package com.haven.chat.engine

import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.LogSeverity
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.OpenApiTool
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import com.google.ai.edge.litertlm.tool
import com.haven.chat.ChatListener
import com.haven.chat.ToolCall
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean

enum class LiteRtBackendMode(val id: String, val label: String) {
    AUTO("auto", "Auto (GPU \u2192 CPU)"),
    GPU("gpu", "GPU (OpenCL)"),
    CPU("cpu", "CPU");

    companion object {
        fun fromId(id: String?): LiteRtBackendMode =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: AUTO
    }
}

object LiteRtEngine {

    private const val TAG = "haven-litert"

    private var engine: Engine? = null
    private var conversation: Conversation? = null
    private var loadedPath: String = ""
    private var activeBackend: String = ""
    private var lastError: String = ""
    private var lastThinkingEnabled: Boolean? = null

    private var systemPrompt: String = ""
    private val history = mutableListOf<Message>()
    private val registeredTools = mutableListOf<OpenApiTool>()
    private val pendingToolResponses = mutableListOf<Content.ToolResponse>()

    private var temp: Float = 0.3f
    private var topK: Int = 40
    private var topP: Float = 0.95f
    private var seed: Int = -1
    private var stopSequence: String = ""

    private val stopRequested = AtomicBoolean(false)
    private var callCounter: Int = 0

    var lastContent: String = ""
        private set
    var lastReasoning: String = ""
        private set
    var lastToolCalls: List<ToolCall> = emptyList()
        private set

    val isLoaded: Boolean
        get() = engine != null

    val backendLabel: String
        get() = activeBackend

    val lastLogText: String
        get() = lastError

    // -----------------------------------------------------------------
    // LIFECYCLE
    // -----------------------------------------------------------------

    /**
     * Loads a .litertlm model.
     * Returns 0 on success, 1 if the model failed to initialize.
     */
    fun loadModel(
        path: String,
        nCtx: Int,
        threads: Int,
        cacheDir: String?,
        mode: LiteRtBackendMode = LiteRtBackendMode.AUTO
    ): Int {
        unload()
        lastError = ""
        runCatching { Engine.setNativeMinLogSeverity(LogSeverity.WARNING) }

        val candidates: List<Pair<String, Backend>> = when (mode) {
            LiteRtBackendMode.GPU -> listOf("GPU" to Backend.GPU())
            LiteRtBackendMode.CPU -> listOf("CPU" to Backend.CPU(threadCount = threads.coerceIn(1, 16)))
            LiteRtBackendMode.AUTO -> listOf(
                "GPU" to Backend.GPU(),
                "CPU" to Backend.CPU(threadCount = threads.coerceIn(1, 16))
            )
        }

        val errors = mutableListOf<String>()
        for ((name, backend) in candidates) {
            var candidateEngine: Engine? = null
            try {
                val cfg = EngineConfig(
                    modelPath = path,
                    backend = backend,
                    maxNumTokens = nCtx.coerceAtLeast(512),
                    cacheDir = cacheDir?.takeIf { it.isNotBlank() }
                )
                candidateEngine = Engine(cfg)
                candidateEngine.initialize()
                engine = candidateEngine
                loadedPath = path
                activeBackend = name
                Log.i(TAG, "Loaded $path on $name (maxNumTokens=$nCtx)")
                return 0
            } catch (t: Throwable) {
                val msg = t.message ?: t.javaClass.simpleName
                Log.w(TAG, "$name init failed for $path: $msg")
                errors += "$name: $msg"
                runCatching { candidateEngine?.close() }
            }
        }

        lastError = errors.joinToString(" | ")
        return 1
    }

    fun unload() {
        stopRequested.set(true)
        closeConversation()
        val e = engine
        engine = null
        loadedPath = ""
        activeBackend = ""
        if (e != null) {
            runCatching { e.close() }
        }
        lastContent = ""
        lastReasoning = ""
        lastToolCalls = emptyList()
    }

    private fun closeConversation() {
        val c = conversation
        conversation = null
        lastThinkingEnabled = null
        if (c != null) {
            runCatching { c.close() }
        }
    }

    // -----------------------------------------------------------------
    // CHAT STATE & SETTINGS
    // -----------------------------------------------------------------

    fun resetChat(system: String) {
        closeConversation()
        history.clear()
        pendingToolResponses.clear()
        systemPrompt = system
    }

    fun appendMessage(role: String, content: String) {
        if (content.isEmpty()) return
        closeConversation()
        val msg = if (role.equals("assistant", ignoreCase = true) ||
            role.equals("model", ignoreCase = true)
        ) {
            Message.model(content)
        } else {
            Message.user(content)
        }
        history.add(msg)
    }

    fun clearTools() {
        if (registeredTools.isNotEmpty()) {
            closeConversation()
            registeredTools.clear()
        }
    }

    fun addTool(name: String, description: String, parametersJson: String) {
        closeConversation()
        val schemaJson = buildOpenApiToolJson(name, description, parametersJson)
        registeredTools.add(object : OpenApiTool {
            override fun getToolDescriptionJsonString(): String = schemaJson
            override fun execute(paramsJsonString: String): String = "{}"
        })
    }

    fun addToolResult(name: String, content: String) {
        pendingToolResponses.add(Content.ToolResponse(name, content))
    }

    fun setSampling(temp: Float, topK: Int, topP: Float, seed: Int) {
        val changed = this.temp != temp || this.topK != topK || this.topP != topP || this.seed != seed
        this.temp = temp.coerceIn(0f, 5f)
        this.topK = topK.coerceIn(0, 1000)
        this.topP = topP.coerceIn(0.01f, 1f)
        this.seed = seed
        if (changed) {
            closeConversation()
        }
    }

    fun setStopSequence(stop: String) {
        stopSequence = stop
    }

    fun stop() {
        stopRequested.set(true)
        runCatching { conversation?.cancelProcess() }
    }

    /** Approximate token count (used for chat-history window fitting). */
    fun countTokensApprox(text: String): Int =
        if (text.isEmpty()) 0 else ((text.length + 2) / 3).coerceAtLeast(1)

    fun modelInfoText(): String {
        if (engine == null) return ""
        val name = loadedPath.substringAfterLast('/')
        return buildString {
            append("name=").append(name).append('\n')
            append("arch=LiteRT-LM (").append(activeBackend).append(")\n")
            append("has_template=1\n")
            append("thinking_template=1\n")
        }
    }

    // -----------------------------------------------------------------
    // GENERATION
    // -----------------------------------------------------------------

    fun generate(
        userText: String,
        maxNew: Int,
        thinking: Boolean,
        listener: ChatListener
    ): String {
        val eng = engine ?: return "ERROR: no model loaded"
        stopRequested.set(false)
        lastContent = ""
        lastReasoning = ""
        lastToolCalls = emptyList()

        if (conversation == null || lastThinkingEnabled != thinking) {
            closeConversation()
            val sampler = if (temp <= 0f) {
                SamplerConfig(
                    topK = 1,
                    topP = 1.0,
                    temperature = 0.0,
                    seed = if (seed < 0) 0 else seed
                )
            } else {
                SamplerConfig(
                    topK = (if (topK <= 0) 40 else topK).coerceAtLeast(1),
                    topP = topP.toDouble().coerceIn(0.0, 1.0),
                    temperature = temp.toDouble(),
                    seed = if (seed < 0) 0 else seed
                )
            }

            val cfg = ConversationConfig(
                systemInstruction = systemPrompt.takeIf { it.isNotBlank() }?.let { Contents.of(it) },
                initialMessages = history.toList(),
                tools = registeredTools.map { tool(it) },
                automaticToolCalling = false,
                samplerConfig = sampler,
                thinkingConfig = ThinkingConfig(
                    enableThinking = thinking,
                    thinkingTokenBudget = if (thinking) -1 else 0
                ),
                maxOutputToken = maxNew.coerceAtLeast(64)
            )
            conversation = try {
                eng.createConversation(cfg)
            } catch (t: Throwable) {
                lastError = t.message ?: t.javaClass.simpleName
                return "ERROR: could not start LiteRT-LM conversation: $lastError"
            }
            lastThinkingEnabled = thinking
        }

        val conv = conversation ?: return "ERROR: conversation unavailable"
        val outgoing: Message = when {
            pendingToolResponses.isNotEmpty() -> {
                val batch = pendingToolResponses.toList()
                pendingToolResponses.clear()
                Message.tool(Contents.of(batch))
            }
            userText.isNotEmpty() -> {
                history.add(Message.user(userText))
                Message.user(userText)
            }
            else -> return "ERROR: nothing to answer"
        }

        val answerBuf = StringBuilder()
        val thoughtBuf = StringBuilder()
        val collectedCalls = mutableListOf<ToolCall>()
        var streamError: String? = null
        val t0 = System.nanoTime()

        try {
            runBlocking {
                conv.sendMessageStream(outgoing)
                    .catch<Message> { err ->
                        if (err !is CancellationException && !stopRequested.get()) {
                            streamError = err.message ?: err.javaClass.simpleName
                        }
                    }
                    .collect { chunk ->
                        if (stopRequested.get()) return@collect

                        val thoughtDelta = chunk.channels["thought"]
                        if (!thoughtDelta.isNullOrEmpty()) {
                            thoughtBuf.append(thoughtDelta)
                            val keep = listener.onDelta(
                                ChatListener.THINKING,
                                thoughtDelta.toByteArray(Charsets.UTF_8)
                            )
                            if (!keep) {
                                stop()
                                return@collect
                            }
                        }

                        val textDelta = chunk.toString()
                        if (textDelta.isNotEmpty()) {
                            answerBuf.append(textDelta)
                            if (stopSequence.isNotEmpty() && answerBuf.endsWith(stopSequence)) {
                                val trimmedLen = answerBuf.length - stopSequence.length
                                answerBuf.setLength(trimmedLen)
                                stop()
                                return@collect
                            }
                            val keep = listener.onDelta(
                                ChatListener.ANSWER,
                                textDelta.toByteArray(Charsets.UTF_8)
                            )
                            if (!keep) {
                                stop()
                                return@collect
                            }
                        }

                        val chunkCalls = chunk.toolCalls
                        if (chunkCalls.isNotEmpty()) {
                            for (tc in chunkCalls) {
                                collectedCalls.add(
                                    ToolCall(
                                        id = "call_${++callCounter}",
                                        name = tc.name,
                                        argumentsJson = tc.arguments.toString()
                                    )
                                )
                            }
                        }
                    }
            }
        } catch (t: Throwable) {
            if (!stopRequested.get()) {
                streamError = t.message ?: t.javaClass.simpleName
            }
        }

        if (streamError != null) {
            lastError = streamError!!
            return "ERROR: $streamError"
        }

        lastContent = answerBuf.toString().trim()
        lastReasoning = thoughtBuf.toString().trim()
        lastToolCalls = collectedCalls

        if (lastContent.isNotEmpty()) {
            history.add(Message.model(lastContent))
        }

        val elapsedS = ((System.nanoTime() - t0).coerceAtLeast(1L)) / 1_000_000_000.0
        val approxTokens = countTokensApprox(lastContent + lastReasoning)
        val tps = approxTokens / elapsedS
        val stoppedTag = if (stopRequested.get()) " | stopped" else ""
        return String.format(
            java.util.Locale.US,
            "LiteRT-LM (%s) | ~%d tokens %.1f t/s%s",
            activeBackend,
            approxTokens,
            tps,
            stoppedTag
        )
    }

    private fun buildOpenApiToolJson(
        name: String,
        description: String,
        parametersJson: String
    ): String {
        val params = try {
            JSONObject(parametersJson.ifBlank { """{"type":"object","properties":{}}""" })
        } catch (_: Exception) {
            JSONObject("""{"type":"object","properties":{}}""")
        }
        return JSONObject()
            .put("name", name)
            .put("description", description)
            .put("parameters", params)
            .toString()
    }
}
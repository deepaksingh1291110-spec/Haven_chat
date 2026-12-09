// =====================================================================
// SettingsScreen.kt  (app/src/main/java/com/haven/chat/ui/settings/)
// WHAT: The settings screen:
//         top bar:  [back]  Settings            [Save & Reload]
//         card:     Model Configuration (threads, context, thinking,
//                   auto-name chats, memory thinking, memory search,
//                   heavy search)
//         card:     Heavy search models (only when heavy search is ON)
//         card:     Model: MAIN model + LiteRT-LM backend (for .litertlm)
//         button:   Load Model
//         card:     Inference Parameters
//         card:     System Prompt Editor
//         card:     Memory Prompt Editor
// =====================================================================
package com.haven.chat.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.haven.chat.data.ModelFormat
import com.haven.chat.data.ModelStore
import com.haven.chat.data.StoredModel
import com.haven.chat.engine.EngineManager
import com.haven.chat.engine.LiteRtBackendMode
import com.haven.chat.engine.MemoryPrompts
import java.io.File
import kotlin.math.roundToInt

const val DEFAULT_SYSTEM_PROMPT = """You are a helpful assistant with a long-term memory. Today is {today}.

First decide the type of question.
- About the world (history, science, definitions, how things work, who or what something is): answer directly from your own knowledge. Do not call any memory tool.
- About the user (words like my, I, we, our, last time, before, remind me, what did I, earlier, my project): use the memory steps below.

MEMORY STEPS for questions about the user's past (their projects, earlier chats, things they told you before). Follow them in order:
1. Call the tool search_memory with 3-6 short keywords and synonyms. Use the real tool call, never write a call as plain text.
2. Read the result. If it clearly answers the question, answer from it.
3. If it says no memory matched, or the rows do not answer the question, and the tool deep_search_memory is available, call deep_search_memory with a short query in plain words. If that tool is not available, skip this step.
4. If the tools returned nothing useful, say plainly that you have no saved record of it. You may still offer general help, but say clearly that it is general advice and not from the user's past.
Never guess about the user's past.

Example: user asks "how did I fix my counter timing error?"
search_memory says no memory matched -> if deep_search_memory is available, call it with "fix counter timing error" -> answer only from the result, or say you have no record.

COLORED TEXT: You may color words using HTML <span> tags, for example: <span style="color:blue">word</span>. Use straight quotes ("), always close tags with </span>, and color words only when useful.
Allowed colors: red, orange, yellow, gold, lime, green, teal, cyan, blue, purple, pink, magenta, brown, gray, white.
Aliases: aqua = cyan, violet = purple, grey = gray."""

const val DEFAULT_STOP_SEQUENCE = "<|endoftext|>"
const val DEFAULT_MODEL_PATH = ""

private const val MAX_PROMPT_CHARS = 2000
private const val MAX_STOP_CHARS = 100
private const val COLLAPSED_PROMPT_LINES = 6
const val MAX_MEMORY_PROMPT_CHARS = 8000

private val CONTEXT_SIZES = listOf(2048, 4096, 8192, 16384, 32768)

const val DEFAULT_MAX_REPLY_TOKENS = 2048
const val MIN_REPLY_TOKENS = 64
const val MAX_REPLY_TOKENS = 32768

const val DEFAULT_TEMPERATURE = 0.3f
const val MIN_TEMPERATURE = 0f
const val MAX_TEMPERATURE = 5f

const val DEFAULT_TOP_K = 40
const val MIN_TOP_K = 0
const val MAX_TOP_K = 1000

const val DEFAULT_TOP_P = 0.95f
const val MIN_TOP_P = 0.01f
const val MAX_TOP_P = 1f

const val DEFAULT_MIN_P = 0f
const val MIN_MIN_P = 0f
const val MAX_MIN_P = 1f

const val DEFAULT_REPEAT_PENALTY = 1f
const val MIN_REPEAT_PENALTY = 1f
const val MAX_REPEAT_PENALTY = 2f

const val DEFAULT_SEED = -1
const val MIN_SEED = -1
const val MAX_SEED = 999_999_999

data class AppSettings(
    val threads: Int = 4,
    val contextSize: Int = 4096,
    val thinkingEnabled: Boolean = true,
    val modelPath: String = DEFAULT_MODEL_PATH,
    val systemPrompt: String = DEFAULT_SYSTEM_PROMPT,
    val stopSequence: String = DEFAULT_STOP_SEQUENCE,
    val autoNameChats: Boolean = false,
    val maxReplyTokens: Int = DEFAULT_MAX_REPLY_TOKENS,
    val memoryThinking: Boolean = true,
    val memorySearch: Boolean = true,
    val heavySearch: Boolean = false,
    val embedderPath: String = "",
    val rerankerPath: String = "",
    val memoryPrompt: String = "",
    val samplingCustom: Boolean = false,
    val temperature: Float = DEFAULT_TEMPERATURE,
    val topK: Int = DEFAULT_TOP_K,
    val topP: Float = DEFAULT_TOP_P,
    val minP: Float = DEFAULT_MIN_P,
    val repeatPenalty: Float = DEFAULT_REPEAT_PENALTY,
    val seed: Int = DEFAULT_SEED,
    val reasoningEffort: String = "",
    val liteRtBackend: String = "auto"
)

fun effectiveMemoryPrompt(settings: AppSettings): String =
    settings.memoryPrompt.ifBlank { MemoryPrompts.DEFAULT_EXTRACTION_PROMPT }

private fun fmtNum(f: Float): String {
    val i = f.toInt()
    return if (f == i.toFloat()) i.toString() else f.toString()
}

private fun fmtSeed(seed: Int): String = if (seed < 0) "" else seed.toString()

private fun modelFactsLine(facts: Map<String, String>): String {
    val parts = ArrayList<String>()
    facts["name"]?.takeIf { it.isNotBlank() }?.let { parts.add(it) }
    facts["arch"]?.takeIf { it.isNotBlank() }?.let { parts.add(it) }
    facts["n_params"]?.toLongOrNull()?.takeIf { it > 0 }?.let {
        parts.add("%.1f B parameters".format(it / 1_000_000_000.0))
    }
    facts["n_ctx_train"]?.toIntOrNull()?.takeIf { it > 0 }?.let {
        parts.add("trained for up to $it tokens")
    }
    return parts.joinToString("  |  ")
}

private fun recommendedText(facts: Map<String, String>): String {
    val parts = ArrayList<String>()
    facts["sampling.temp"]?.let { parts.add("temperature $it") }
    facts["sampling.top_k"]?.let { parts.add("top-k $it") }
    facts["sampling.top_p"]?.let { parts.add("top-p $it") }
    facts["sampling.min_p"]?.let { parts.add("min-p $it") }
    facts["sampling.penalty_repeat"]?.let { parts.add("repeat penalty $it") }
    return parts.joinToString(", ")
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    initial: AppSettings,
    onBack: () -> Unit,
    onSaveAndReload: (AppSettings) -> Unit,
    onLoadModel: (AppSettings) -> Unit,
    onManageModels: () -> Unit
) {
    var draft by remember { mutableStateOf(initial) }
    var maxReplyText by remember { mutableStateOf(initial.maxReplyTokens.toString()) }

    var tempText by remember { mutableStateOf(fmtNum(initial.temperature)) }
    var topKText by remember { mutableStateOf(initial.topK.toString()) }
    var topPText by remember { mutableStateOf(fmtNum(initial.topP)) }
    var minPText by remember { mutableStateOf(fmtNum(initial.minP)) }
    var repeatText by remember { mutableStateOf(fmtNum(initial.repeatPenalty)) }
    var seedText by remember { mutableStateOf(fmtSeed(initial.seed)) }

    val context = LocalContext.current
    val modelStore = remember { ModelStore(context) }
    var storedModels by remember { mutableStateOf<List<StoredModel>>(emptyList()) }
    LaunchedEffect(Unit) { storedModels = modelStore.list() }

    val ggufModels = remember(storedModels) { storedModels.filter { !it.isLiteRt } }
    val isLiteRtMain = ModelStore.formatForPath(draft.modelPath) == ModelFormat.LITERT_LM
    val mainExists = draft.modelPath.isNotBlank() && File(draft.modelPath).exists()

    val engineState = EngineManager.state
    val facts = EngineManager.modelInfo
    val contextMax = EngineManager.modelContextMax
    val effortLevels = EngineManager.modelEffortLevels

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Settings", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TextButton(onClick = { onSaveAndReload(draft) }) {
                        Text("Save & Reload")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                    navigationIconContentColor = MaterialTheme.colorScheme.onBackground
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {

            // ================= MODEL CONFIGURATION =================
            SettingsCard(title = "Model Configuration") {

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Threads", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        text = "${draft.threads}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Slider(
                    value = draft.threads.toFloat(),
                    onValueChange = { draft = draft.copy(threads = it.roundToInt()) },
                    valueRange = 1f..6f,
                    steps = 4
                )

                Text("Context window", style = MaterialTheme.typography.bodyMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    CONTEXT_SIZES
                        .filter { contextMax == null || it <= contextMax || it == draft.contextSize }
                        .forEach { size ->
                            FilterChip(
                                selected = draft.contextSize == size,
                                onClick = { draft = draft.copy(contextSize = size) },
                                label = { Text("$size") }
                            )
                        }
                }
                if (contextMax != null && draft.contextSize > contextMax) {
                    Text(
                        text = "This model was trained for up to $contextMax tokens. " +
                                "A larger window can give poor answers.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                if (draft.contextSize >= 16384) {
                    Text(
                        text = "${draft.contextSize} needs a phone with a lot of free RAM. " +
                                "The app may be closed by Android.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                } else if (draft.contextSize == 8192) {
                    Text(
                        text = "8192 uses much more RAM. The app may be closed by Android.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                Text("Reasoning", style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = draft.thinkingEnabled,
                        onClick = { draft = draft.copy(thinkingEnabled = true) },
                        label = { Text("Thinking ON") }
                    )
                    FilterChip(
                        selected = !draft.thinkingEnabled,
                        onClick = { draft = draft.copy(thinkingEnabled = false) },
                        label = { Text("Standard") }
                    )
                }
                if (EngineManager.modelHasThinking == false) {
                    Text(
                        text = "This model's chat template does not seem to have a thinking mode.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (draft.thinkingEnabled && effortLevels.isNotEmpty()) {
                    Text("Thinking level", style = MaterialTheme.typography.bodyMedium)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        FilterChip(
                            selected = draft.reasoningEffort.isEmpty(),
                            onClick = { draft = draft.copy(reasoningEffort = "") },
                            label = { Text("Model default") }
                        )
                        effortLevels.forEach { level ->
                            FilterChip(
                                selected = draft.reasoningEffort == level,
                                onClick = { draft = draft.copy(reasoningEffort = level) },
                                label = { Text(level.replaceFirstChar { it.uppercase() }) }
                            )
                        }
                    }
                    Text(
                        text = "Higher levels think longer and write more tokens. " +
                                "If an answer stops early, raise Max reply length below.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (draft.thinkingEnabled && draft.reasoningEffort.isNotEmpty() &&
                    facts.isNotEmpty() && draft.reasoningEffort !in effortLevels
                ) {
                    Text(
                        text = "This model does not use the level \"${draft.reasoningEffort}\". " +
                                "Its default level is used.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                val replyNumber = maxReplyText.toIntOrNull()
                val replyError = replyNumber == null ||
                        replyNumber < MIN_REPLY_TOKENS || replyNumber > MAX_REPLY_TOKENS
                OutlinedTextField(
                    value = maxReplyText,
                    onValueChange = { raw ->
                        val digits = raw.filter { it.isDigit() }.take(5)
                        maxReplyText = digits
                        val n = digits.toIntOrNull()
                        if (n != null && n in MIN_REPLY_TOKENS..MAX_REPLY_TOKENS) {
                            draft = draft.copy(maxReplyTokens = n)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Max reply length (tokens)") },
                    singleLine = true,
                    isError = replyError,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    supportingText = {
                        Text(
                            if (replyError) {
                                "Enter a number from $MIN_REPLY_TOKENS to $MAX_REPLY_TOKENS."
                            } else {
                                "Thinking counts too. Longer replies take longer to write."
                            }
                        )
                    }
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Auto-name chats", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "Gemma writes a short title after the first answer.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = draft.autoNameChats,
                        onCheckedChange = { draft = draft.copy(autoNameChats = it) }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Memory thinking", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "Gemma thinks when it looks for your personal messages. " +
                                    "More accurate, but slower.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = draft.memoryThinking,
                        onCheckedChange = { draft = draft.copy(memoryThinking = it) }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Memory search", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "Gemma may look up your saved memories when you ask " +
                                    "about your own past.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = draft.memorySearch,
                        onCheckedChange = { draft = draft.copy(memorySearch = it) }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Heavy search", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "Deep memory search with two search models. More exact, " +
                                    "but slower: the main model is loaded again for each search.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = draft.heavySearch,
                        onCheckedChange = { draft = draft.copy(heavySearch = it) }
                    )
                }
            }

            // ================= STEP 7: HEAVY SEARCH MODELS =================
            if (draft.heavySearch) {
                SettingsCard(title = "Heavy search models") {
                    Text(
                        text = if (isLiteRtMain) {
                            "Choose two GGUF search models. Heavy search temporarily unloads " +
                                    "your LiteRT-LM model, runs the GGUF search models, then reloads it."
                        } else {
                            "Choose the two GGUF search models from the models you added. " +
                                    "Heavy search stays off until both are chosen."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    ModelPicker(
                        label = "Embedder (bge-m3 GGUF)",
                        currentPath = draft.embedderPath,
                        models = ggufModels,
                        allowNone = true,
                        onPick = { draft = draft.copy(embedderPath = it) }
                    )

                    ModelPicker(
                        label = "Reranker (bge-reranker-v2-m3 GGUF)",
                        currentPath = draft.rerankerPath,
                        models = ggufModels,
                        allowNone = true,
                        onPick = { draft = draft.copy(rerankerPath = it) }
                    )
                }
            }

            // ================= MODEL (MAIN MODEL) =================
            SettingsCard(title = "Model") {
                ModelPicker(
                    label = "Main model (GGUF or LiteRT-LM)",
                    currentPath = draft.modelPath,
                    models = storedModels,
                    allowNone = false,
                    onPick = { draft = draft.copy(modelPath = it) }
                )

                if (isLiteRtMain) {
                    Text("LiteRT-LM Backend", style = MaterialTheme.typography.bodyMedium)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        LiteRtBackendMode.entries.forEach { mode ->
                            FilterChip(
                                selected = draft.liteRtBackend.equals(mode.id, ignoreCase = true),
                                onClick = { draft = draft.copy(liteRtBackend = mode.id) },
                                label = { Text(mode.label) }
                            )
                        }
                    }
                    Text(
                        text = "Auto tries GPU first and falls back to CPU. Use GPU for GPU-only .litertlm models.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (storedModels.isEmpty()) {
                    Text(
                        text = "No models added yet. Tap \"Manage models\" to add one.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedButton(onClick = onManageModels) {
                    Icon(
                        Icons.Outlined.FolderOpen,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Text("  Manage models")
                }
                Text(
                    text = "Adding, renaming and deleting models is done there. " +
                            "Settings you changed here and did not save are lost when you leave.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // ================= LOAD MODEL BUTTON =================
            Button(
                onClick = { onLoadModel(draft) },
                enabled = mainExists &&
                        engineState != EngineManager.State.LOADING &&
                        engineState != EngineManager.State.THINKING &&
                        engineState != EngineManager.State.NAMING &&
                        engineState != EngineManager.State.MEMORIZING,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                if (engineState == EngineManager.State.LOADING) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                    Spacer(Modifier.width(10.dp))
                }
                Text(
                    text = when (engineState) {
                        EngineManager.State.LOADING -> "Loading model..."
                        EngineManager.State.READY -> "Model loaded (tap to reload)"
                        EngineManager.State.THINKING -> "Gemma is answering..."
                        EngineManager.State.NAMING -> "Naming chat..."
                        EngineManager.State.MEMORIZING -> "Saving memories..."
                        else -> "Load Model"
                    },
                    style = MaterialTheme.typography.labelLarge
                )
            }
            if (!mainExists) {
                Text(
                    text = "Choose a main model above to load it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            if (engineState == EngineManager.State.ERROR && EngineManager.errorMessage.isNotEmpty()) {
                Text(
                    text = EngineManager.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            // ================= PARAMS: INFERENCE PARAMETERS =================
            SettingsCard(title = "Inference Parameters") {
                if (facts.isEmpty()) {
                    Text(
                        text = "Load a model to see what its file says about it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    val line = modelFactsLine(facts)
                    if (line.isNotEmpty()) {
                        Text(
                            text = line,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    val recommended = recommendedText(facts)
                    Text(
                        text = if (recommended.isEmpty()) {
                            "This model file has no recommended values, so the built-in ones are used."
                        } else {
                            "This model file recommends: $recommended."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Use my own values", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "OFF: the model's recommended values, or the built-in ones.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = draft.samplingCustom,
                        onCheckedChange = { on ->
                            if (on) {
                                val e = SettingsViewModel.samplingOf(
                                    draft.copy(samplingCustom = false), facts
                                )
                                val t = e.temp.coerceIn(MIN_TEMPERATURE, MAX_TEMPERATURE)
                                val k = e.topK.coerceIn(MIN_TOP_K, MAX_TOP_K)
                                val p = e.topP.coerceIn(MIN_TOP_P, MAX_TOP_P)
                                val m = e.minP.coerceIn(MIN_MIN_P, MAX_MIN_P)
                                val r = e.repeatPenalty.coerceIn(MIN_REPEAT_PENALTY, MAX_REPEAT_PENALTY)
                                draft = draft.copy(
                                    samplingCustom = true,
                                    temperature = t,
                                    topK = k,
                                    topP = p,
                                    minP = m,
                                    repeatPenalty = r
                                )
                                tempText = fmtNum(t)
                                topKText = k.toString()
                                topPText = fmtNum(p)
                                minPText = fmtNum(m)
                                repeatText = fmtNum(r)
                                seedText = fmtSeed(draft.seed)
                            } else {
                                draft = draft.copy(samplingCustom = false)
                            }
                        }
                    )
                }

                if (!draft.samplingCustom) {
                    val e = SettingsViewModel.samplingOf(draft, facts)
                    Text(
                        text = if (isLiteRtMain) {
                            "In use: temperature ${fmtNum(e.temp)}, top-k ${e.topK}, " +
                                    "top-p ${fmtNum(e.topP)}, random seed."
                        } else {
                            "In use: temperature ${fmtNum(e.temp)}, top-k ${e.topK}, " +
                                    "top-p ${fmtNum(e.topP)}, min-p ${fmtNum(e.minP)}, " +
                                    "repeat penalty ${fmtNum(e.repeatPenalty)}, random seed."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                } else {
                    val tempNum = tempText.replace(',', '.').toFloatOrNull()
                    val tempError = tempNum == null ||
                            tempNum < MIN_TEMPERATURE || tempNum > MAX_TEMPERATURE
                    NumberField(
                        label = "Temperature",
                        text = tempText,
                        onText = { raw ->
                            tempText = raw
                            val n = raw.replace(',', '.').toFloatOrNull()
                            if (n != null && n >= MIN_TEMPERATURE && n <= MAX_TEMPERATURE) {
                                draft = draft.copy(temperature = n)
                            }
                        },
                        isError = tempError,
                        hint = "0 = always the same most likely word. Higher = more varied.",
                        error = "Enter a number from ${fmtNum(MIN_TEMPERATURE)} to ${fmtNum(MAX_TEMPERATURE)}.",
                        decimal = true
                    )

                    val topKNum = topKText.toIntOrNull()
                    val topKError = topKNum == null || topKNum < MIN_TOP_K || topKNum > MAX_TOP_K
                    NumberField(
                        label = "Top-k",
                        text = topKText,
                        onText = { raw ->
                            topKText = raw
                            val n = raw.toIntOrNull()
                            if (n != null && n in MIN_TOP_K..MAX_TOP_K) {
                                draft = draft.copy(topK = n)
                            }
                        },
                        isError = topKError,
                        hint = "Only the K most likely words are considered. 0 = off.",
                        error = "Enter a whole number from $MIN_TOP_K to $MAX_TOP_K.",
                        decimal = false
                    )

                    val topPNum = topPText.replace(',', '.').toFloatOrNull()
                    val topPError = topPNum == null || topPNum < MIN_TOP_P || topPNum > MAX_TOP_P
                    NumberField(
                        label = "Top-p",
                        text = topPText,
                        onText = { raw ->
                            topPText = raw
                            val n = raw.replace(',', '.').toFloatOrNull()
                            if (n != null && n >= MIN_TOP_P && n <= MAX_TOP_P) {
                                draft = draft.copy(topP = n)
                            }
                        },
                        isError = topPError,
                        hint = "Keeps the most likely words that make up this share. 1 = off.",
                        error = "Enter a number from ${fmtNum(MIN_TOP_P)} to ${fmtNum(MAX_TOP_P)}.",
                        decimal = true
                    )

                    if (!isLiteRtMain) {
                        val minPNum = minPText.replace(',', '.').toFloatOrNull()
                        val minPError = minPNum == null || minPNum < MIN_MIN_P || minPNum > MAX_MIN_P
                        NumberField(
                            label = "Min-p",
                            text = minPText,
                            onText = { raw ->
                                minPText = raw
                                val n = raw.replace(',', '.').toFloatOrNull()
                                if (n != null && n >= MIN_MIN_P && n <= MAX_MIN_P) {
                                    draft = draft.copy(minP = n)
                                }
                            },
                            isError = minPError,
                            hint = "Drops words far less likely than the best one. 0 = off.",
                            error = "Enter a number from ${fmtNum(MIN_MIN_P)} to ${fmtNum(MAX_MIN_P)}.",
                            decimal = true
                        )

                        val repeatNum = repeatText.replace(',', '.').toFloatOrNull()
                        val repeatError = repeatNum == null ||
                                repeatNum < MIN_REPEAT_PENALTY || repeatNum > MAX_REPEAT_PENALTY
                        NumberField(
                            label = "Repeat penalty",
                            text = repeatText,
                            onText = { raw ->
                                repeatText = raw
                                val n = raw.replace(',', '.').toFloatOrNull()
                                if (n != null && n >= MIN_REPEAT_PENALTY && n <= MAX_REPEAT_PENALTY) {
                                    draft = draft.copy(repeatPenalty = n)
                                }
                            },
                            isError = repeatError,
                            hint = "Above 1 the model avoids repeating itself. 1 = off.",
                            error = "Enter a number from ${fmtNum(MIN_REPEAT_PENALTY)} to ${fmtNum(MAX_REPEAT_PENALTY)}.",
                            decimal = true
                        )
                    }

                    val seedNum = if (seedText.isEmpty()) -1 else seedText.toIntOrNull()
                    val seedError = seedNum == null || seedNum < MIN_SEED || seedNum > MAX_SEED
                    NumberField(
                        label = "Seed",
                        text = seedText,
                        onText = { raw ->
                            seedText = raw
                            val n = if (raw.isEmpty()) -1 else raw.toIntOrNull()
                            if (n != null && n in MIN_SEED..MAX_SEED) {
                                draft = draft.copy(seed = n)
                            }
                        },
                        isError = seedError,
                        hint = "Empty = random every time. A number = a fixed random start.",
                        error = "Leave it empty, or enter a whole number up to $MAX_SEED.",
                        decimal = false
                    )

                    TextButton(onClick = { draft = draft.copy(samplingCustom = false) }) {
                        Text("Use the model's / built-in values")
                    }
                }
            }

            // ================= SYSTEM PROMPT EDITOR =================
            SettingsCard(title = "System Prompt Editor") {
                ExpandablePromptField(
                    value = draft.systemPrompt,
                    onValueChange = {
                        if (it.length <= MAX_PROMPT_CHARS) draft = draft.copy(systemPrompt = it)
                    },
                    label = "Prompt",
                    hint = "Sent at the start of the context window.  " +
                            "${draft.systemPrompt.length} / $MAX_PROMPT_CHARS"
                )
                OutlinedTextField(
                    value = draft.stopSequence,
                    onValueChange = {
                        if (it.length <= MAX_STOP_CHARS) draft = draft.copy(stopSequence = it)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Stop sequence") },
                    singleLine = true,
                    supportingText = {
                        Text("The answer ends when Gemma writes this text. Empty = none.  " +
                                "${draft.stopSequence.length} / $MAX_STOP_CHARS")
                    }
                )
                TextButton(
                    onClick = {
                        draft = draft.copy(
                            systemPrompt = DEFAULT_SYSTEM_PROMPT,
                            stopSequence = DEFAULT_STOP_SEQUENCE
                        )
                    }
                ) {
                    Text("Reset to default")
                }
            }

            // ================= STEP 7: MEMORY PROMPT EDITOR =================
            SettingsCard(title = "Memory Prompt Editor") {
                ExpandablePromptField(
                    value = effectiveMemoryPrompt(draft),
                    onValueChange = {
                        if (it.length <= MAX_MEMORY_PROMPT_CHARS) draft = draft.copy(memoryPrompt = it)
                    },
                    label = "Prompt for finding personal messages and tags",
                    hint = (if (draft.memoryPrompt.isBlank()) "Built-in prompt in use.  "
                    else "Your edited prompt in use.  ") +
                            "${effectiveMemoryPrompt(draft).length} / $MAX_MEMORY_PROMPT_CHARS"
                )
                Text(
                    text = "Keep the reply shape: {\"personal\": [{\"n\": 2, \"tags\": [\"a\", \"b\"]}]}. " +
                            "The app reads exactly that. Press Save & Reload to use your changes.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(
                    onClick = { draft = draft.copy(memoryPrompt = "") },
                    enabled = draft.memoryPrompt.isNotBlank()
                ) {
                    Text("Reset to default")
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        content()
    }
}

@Composable
private fun NumberField(
    label: String,
    text: String,
    onText: (String) -> Unit,
    isError: Boolean,
    hint: String,
    error: String,
    decimal: Boolean
) {
    OutlinedTextField(
        value = text,
        onValueChange = { raw ->
            val allowed = raw.filter { it.isDigit() || (decimal && (it == '.' || it == ',')) }
            onText(allowed.take(10))
        },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        singleLine = true,
        isError = isError,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number
        ),
        supportingText = { Text(if (isError) error else hint) }
    )
}

@Composable
private fun ModelPicker(
    label: String,
    currentPath: String,
    models: List<StoredModel>,
    allowNone: Boolean,
    onPick: (String) -> Unit
) {
    var open by remember { mutableStateOf(false) }

    val current = models.firstOrNull { it.path == currentPath }
    val exists = currentPath.isNotBlank() && File(currentPath).exists()

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium)

        Box {
            OutlinedButton(
                onClick = { open = true },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = when {
                        current != null -> current.displayName
                        currentPath.isBlank() -> "Not chosen"
                        exists -> File(currentPath).name
                        else -> "Missing: " + File(currentPath).name
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
            }
            DropdownMenu(
                expanded = open,
                onDismissRequest = { open = false }
            ) {
                if (allowNone) {
                    DropdownMenuItem(
                        text = { Text("None") },
                        onClick = {
                            open = false
                            onPick("")
                        }
                    )
                }
                models.forEach { model ->
                    val tag = if (model.isLiteRt) "LiteRT-LM" else "GGUF"
                    DropdownMenuItem(
                        text = { Text("${model.displayName}  ($tag, ${ModelStore.formatSize(model.sizeBytes)})") },
                        onClick = {
                            open = false
                            onPick(model.path)
                        }
                    )
                }
                if (models.isEmpty()) {
                    DropdownMenuItem(
                        text = { Text("No models added yet") },
                        enabled = false,
                        onClick = { }
                    )
                }
            }
        }

        val problem = when {
            currentPath.isBlank() -> if (allowNone) "" else "Not chosen yet."
            !exists -> "This file was not found. Choose a model from the list."
            else -> ""
        }
        if (problem.isNotEmpty()) {
            Text(
                text = problem,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
    }
}

@Composable
private fun ExpandablePromptField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    hint: String
) {
    var expanded by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current

    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { if (it.isFocused) expanded = true },
        label = { Text(label) },
        minLines = 3,
        maxLines = if (expanded) Int.MAX_VALUE else COLLAPSED_PROMPT_LINES,
        supportingText = { Text(hint) }
    )
    if (expanded) {
        TextButton(
            onClick = {
                expanded = false
                focusManager.clearFocus()
            }
        ) {
            Text("Show less")
        }
    }
}
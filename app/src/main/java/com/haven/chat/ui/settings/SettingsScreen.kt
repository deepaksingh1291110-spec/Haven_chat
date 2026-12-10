// =====================================================================
// SettingsScreen.kt  (app/src/main/java/com/haven/chat/ui/settings/)
// WHAT: The settings screen, REDESIGNED so it is not one long messy list.
//
//   top bar:   [back]  Settings                       [Save & Reload]
//   card:      MAIN MODEL (always visible): status badge, model picker,
//              LiteRT-LM backend (only for .litertlm), [Manage] [Load model]
//   tabs:      [ Compute ] [ Memory ] [ Prompts ]
//
//     Compute  -> Model configuration (threads, context window, reasoning,
//                 max reply length) and Inference parameters (a clean
//                 read-only grid, or your own values when the switch is on)
//     Memory   -> Chat & memory switches, and the heavy search models
//                 (only when Heavy search is ON)
//     Prompts  -> System prompt + stop sequence, and the Memory prompt
//
// NOTHING ELSE CHANGED: same AppSettings, same constants, same function
//   signature. Only this file needs to be replaced.
//   All the settings still live in ONE draft, so switching tabs never
//   loses what you typed. Nothing is saved until you press Save & Reload
//   (or Load model).
// =====================================================================
package com.haven.chat.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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

// The words shown in the status badge of the Main model card.
private fun engineBadgeText(state: EngineManager.State): String = when (state) {
    EngineManager.State.NOT_LOADED -> "Not loaded"
    EngineManager.State.LOADING -> "Loading..."
    EngineManager.State.READY -> "Ready"
    EngineManager.State.THINKING -> "Answering..."
    EngineManager.State.NAMING -> "Naming chat..."
    EngineManager.State.MEMORIZING -> "Saving memories..."
    EngineManager.State.ERROR -> "Error"
}

// The three tabs, in order.
private val TAB_LABELS = listOf("Compute", "Memory", "Prompts")

// =====================================================================
// THE SCREEN
// =====================================================================
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    initial: AppSettings,
    onBack: () -> Unit,
    onSaveAndReload: (AppSettings) -> Unit,
    onLoadModel: (AppSettings) -> Unit,
    onManageModels: () -> Unit
) {
    // ONE draft for all tabs: nothing is lost when you switch tabs.
    var draft by remember { mutableStateOf(initial) }
    var maxReplyText by remember { mutableStateOf(initial.maxReplyTokens.toString()) }

    var tempText by remember { mutableStateOf(fmtNum(initial.temperature)) }
    var topKText by remember { mutableStateOf(initial.topK.toString()) }
    var topPText by remember { mutableStateOf(fmtNum(initial.topP)) }
    var minPText by remember { mutableStateOf(fmtNum(initial.minP)) }
    var repeatText by remember { mutableStateOf(fmtNum(initial.repeatPenalty)) }
    var seedText by remember { mutableStateOf(fmtSeed(initial.seed)) }

    // Which tab is open (0 = Compute, 1 = Memory, 2 = Prompts).
    var tab by rememberSaveable { mutableStateOf(0) }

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

    val scheme = MaterialTheme.colorScheme

    Scaffold(
        containerColor = scheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Settings", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    FilledTonalButton(
                        onClick = { onSaveAndReload(draft) },
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        modifier = Modifier.padding(end = 8.dp)
                    ) {
                        Icon(
                            Icons.Filled.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Save & Reload", style = MaterialTheme.typography.labelLarge)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = scheme.background,
                    titleContentColor = scheme.onBackground,
                    navigationIconContentColor = scheme.onBackground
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

            // ================= MAIN MODEL (always visible) =================
            MainModelCard(
                modelPath = draft.modelPath,
                models = storedModels,
                isLiteRt = isLiteRtMain,
                mainExists = mainExists,
                engineState = engineState,
                errorText = EngineManager.errorMessage,
                backendId = draft.liteRtBackend,
                onPickModel = { draft = draft.copy(modelPath = it) },
                onPickBackend = { draft = draft.copy(liteRtBackend = it) },
                onManage = onManageModels,
                onLoad = { onLoadModel(draft) }
            )

            // ================= TABS =================
            TabSwitcher(labels = TAB_LABELS, selected = tab, onSelect = { tab = it })

            when (tab) {

                // =============================================================
                // TAB 1: COMPUTE
                // =============================================================
                0 -> {
                    SettingsCard(title = "Model configuration") {

                        // ---- Threads ----
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            FieldHeader("Threads") { ValuePill("${draft.threads}") }
                            Slider(
                                value = draft.threads.toFloat(),
                                onValueChange = { draft = draft.copy(threads = it.roundToInt()) },
                                valueRange = 1f..6f,
                                steps = 4
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                for (n in 1..6) {
                                    Text(
                                        text = "$n",
                                        style = MaterialTheme.typography.bodySmall
                                            .copy(fontFamily = FontFamily.Monospace),
                                        color = scheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        SectionDivider()

                        // ---- Context window ----
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            FieldHeader("Context window") {
                                Text(
                                    "tokens",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.onSurfaceVariant
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                CONTEXT_SIZES
                                    .filter { contextMax == null || it <= contextMax || it == draft.contextSize }
                                    .forEach { size ->
                                        ChoiceChip(
                                            label = "${size / 1024}K",
                                            selected = draft.contextSize == size,
                                            onClick = { draft = draft.copy(contextSize = size) },
                                            modifier = Modifier.weight(1f),
                                            shape = RoundedCornerShape(8.dp),
                                            horizontalPadding = 4.dp,
                                            mono = true
                                        )
                                    }
                            }
                            if (contextMax != null && draft.contextSize > contextMax) {
                                NoticeBox(
                                    "This model was trained for up to $contextMax tokens. " +
                                            "A larger window can give poor answers."
                                )
                            }
                            if (draft.contextSize >= 8192) {
                                NoticeBox(
                                    "${draft.contextSize} tokens uses much more RAM. " +
                                            "Android may close the app in the background."
                                )
                            }
                        }

                        SectionDivider()

                        // ---- Reasoning ----
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            FieldHeader("Reasoning")
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                ChoiceChip(
                                    label = "Thinking ON",
                                    selected = draft.thinkingEnabled,
                                    onClick = { draft = draft.copy(thinkingEnabled = true) },
                                    modifier = Modifier.weight(1f)
                                )
                                ChoiceChip(
                                    label = "Standard",
                                    selected = !draft.thinkingEnabled,
                                    onClick = { draft = draft.copy(thinkingEnabled = false) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (EngineManager.modelHasThinking == false) {
                                HintText("This model's chat template does not seem to have a thinking mode.")
                            }

                            if (draft.thinkingEnabled && effortLevels.isNotEmpty()) {
                                Text(
                                    "Thinking level",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = scheme.onSurface,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    ChoiceChip(
                                        label = "Model default",
                                        selected = draft.reasoningEffort.isEmpty(),
                                        onClick = { draft = draft.copy(reasoningEffort = "") }
                                    )
                                    effortLevels.forEach { level ->
                                        ChoiceChip(
                                            label = level.replaceFirstChar { it.uppercase() },
                                            selected = draft.reasoningEffort == level,
                                            onClick = { draft = draft.copy(reasoningEffort = level) }
                                        )
                                    }
                                }
                                HintText(
                                    "Higher levels think longer and write more tokens. " +
                                            "If an answer stops early, raise Max reply length below."
                                )
                            }
                            if (draft.thinkingEnabled && draft.reasoningEffort.isNotEmpty() &&
                                facts.isNotEmpty() && draft.reasoningEffort !in effortLevels
                            ) {
                                HintText(
                                    "This model does not use the level \"${draft.reasoningEffort}\". " +
                                            "Its default level is used."
                                )
                            }
                        }

                        SectionDivider()

                        // ---- Max reply length ----
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            val replyNumber = maxReplyText.toIntOrNull()
                            val replyError = replyNumber == null ||
                                    replyNumber < MIN_REPLY_TOKENS || replyNumber > MAX_REPLY_TOKENS
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "Max reply length",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = scheme.onSurface
                                )
                                CompactNumberBox(
                                    text = maxReplyText,
                                    onText = { raw ->
                                        val digits = raw.filter { it.isDigit() }.take(5)
                                        maxReplyText = digits
                                        val n = digits.toIntOrNull()
                                        if (n != null && n in MIN_REPLY_TOKENS..MAX_REPLY_TOKENS) {
                                            draft = draft.copy(maxReplyTokens = n)
                                        }
                                    },
                                    isError = replyError,
                                    suffix = "tok",
                                    modifier = Modifier.width(132.dp)
                                )
                            }
                            if (replyError) {
                                Text(
                                    "Enter a number from $MIN_REPLY_TOKENS to $MAX_REPLY_TOKENS.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.error
                                )
                            } else {
                                HintText("Thinking tokens count too. Longer replies take longer to write.")
                            }
                        }
                    }

                    // ---------------- Inference parameters ----------------
                    SettingsCard(title = "Inference parameters") {
                        if (facts.isEmpty()) {
                            HintText("Load a model to read its embedded defaults.")
                        } else {
                            val line = modelFactsLine(facts)
                            if (line.isNotEmpty()) HintText(line)
                            val recommended = recommendedText(facts)
                            HintText(
                                if (recommended.isEmpty()) {
                                    "This model file has no recommended values, so the built-in ones are used."
                                } else {
                                    "This model file recommends: $recommended."
                                }
                            )
                        }

                        SwitchRow(
                            title = "Use my own values",
                            description = "OFF uses the model's recommended values.",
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

                        if (!draft.samplingCustom) {
                            // ---- clean read-only grid ----
                            val e = SettingsViewModel.samplingOf(draft, facts)
                            val items = ArrayList<Pair<String, String>>()
                            items.add("Temp" to fmtNum(e.temp))
                            items.add("Top-K" to e.topK.toString())
                            items.add("Top-P" to fmtNum(e.topP))
                            if (!isLiteRtMain) {
                                items.add("Min-P" to fmtNum(e.minP))
                                items.add("Repeat" to fmtNum(e.repeatPenalty))
                            }
                            items.add("Seed" to (if (e.seed < 0) "Random" else e.seed.toString()))
                            ParamGrid(items)
                        } else {
                            // ---- your own values, two fields per row ----
                            val seedField: @Composable (Modifier) -> Unit = { m ->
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
                                    error = "Empty or a number",
                                    decimal = false,
                                    modifier = m
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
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
                                    error = "${fmtNum(MIN_TEMPERATURE)} to ${fmtNum(MAX_TEMPERATURE)}",
                                    decimal = true,
                                    modifier = Modifier.weight(1f)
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
                                    error = "$MIN_TOP_K to $MAX_TOP_K",
                                    decimal = false,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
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
                                    error = "${fmtNum(MIN_TOP_P)} to ${fmtNum(MAX_TOP_P)}",
                                    decimal = true,
                                    modifier = Modifier.weight(1f)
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
                                        error = "${fmtNum(MIN_MIN_P)} to ${fmtNum(MAX_MIN_P)}",
                                        decimal = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                } else {
                                    seedField(Modifier.weight(1f))
                                }
                            }

                            if (!isLiteRtMain) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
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
                                        error = "${fmtNum(MIN_REPEAT_PENALTY)} to ${fmtNum(MAX_REPEAT_PENALTY)}",
                                        decimal = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    seedField(Modifier.weight(1f))
                                }
                            }

                            HintText(
                                "Temperature: 0 = always the most likely word, higher = more varied. " +
                                        "Top-k: only the K most likely words count (0 = off). " +
                                        "Top-p: keeps the likeliest words that add up to this share (1 = off). " +
                                        (if (isLiteRtMain) "" else
                                            "Min-p: drops words far less likely than the best (0 = off). " +
                                                    "Repeat penalty above 1 avoids repeating (1 = off). ") +
                                        "Seed: empty = random every time."
                            )
                        }
                    }
                }

                // =============================================================
                // TAB 2: MEMORY
                // =============================================================
                1 -> {
                    SettingsCard(title = "Chat & memory") {
                        SwitchRow(
                            title = "Auto-name chats",
                            description = "Model writes a short title after the first answer.",
                            checked = draft.autoNameChats,
                            onCheckedChange = { draft = draft.copy(autoNameChats = it) }
                        )
                        SectionDivider()
                        SwitchRow(
                            title = "Memory thinking",
                            description = "Thinks when looking for your personal messages. " +
                                    "More accurate, but slower.",
                            checked = draft.memoryThinking,
                            onCheckedChange = { draft = draft.copy(memoryThinking = it) }
                        )
                        SectionDivider()
                        SwitchRow(
                            title = "Memory search",
                            description = "Looks up your saved memories when you ask about your own past.",
                            checked = draft.memorySearch,
                            onCheckedChange = { draft = draft.copy(memorySearch = it) }
                        )
                        SectionDivider()
                        SwitchRow(
                            title = "Heavy search",
                            description = "Deep search with two search models. More exact, " +
                                    "but slower: the main model is loaded again for each search.",
                            checked = draft.heavySearch,
                            onCheckedChange = { draft = draft.copy(heavySearch = it) }
                        )
                    }

                    if (draft.heavySearch) {
                        SettingsCard(title = "Heavy search models") {
                            HintText(
                                if (isLiteRtMain) {
                                    "Choose two GGUF search models. Heavy search temporarily unloads " +
                                            "your LiteRT-LM model, runs the GGUF search models, then reloads it."
                                } else {
                                    "Choose the two GGUF search models from the models you added. " +
                                            "Heavy search stays off until both are chosen."
                                }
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
                }

                // =============================================================
                // TAB 3: PROMPTS
                // =============================================================
                else -> {
                    SettingsCard(
                        title = "System prompt",
                        trailing = { CharCounter("${draft.systemPrompt.length} / $MAX_PROMPT_CHARS") }
                    ) {
                        ExpandablePromptField(
                            value = draft.systemPrompt,
                            onValueChange = {
                                if (it.length <= MAX_PROMPT_CHARS) draft = draft.copy(systemPrompt = it)
                            },
                            label = "System prompt",
                            hint = "Sent at the start of the context window."
                        )

                        SectionDivider()

                        FieldHeader("Stop sequence") {
                            CharCounter("${draft.stopSequence.length} / $MAX_STOP_CHARS")
                        }
                        OutlinedTextField(
                            value = draft.stopSequence,
                            onValueChange = {
                                if (it.length <= MAX_STOP_CHARS) draft = draft.copy(stopSequence = it)
                            },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            textStyle = MaterialTheme.typography.bodyMedium
                                .copy(fontFamily = FontFamily.Monospace),
                            supportingText = {
                                Text("The answer ends when Model writes this text. Empty = none.")
                            }
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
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
                    }

                    SettingsCard(
                        title = "Memory prompt",
                        trailing = {
                            CharCounter(
                                "${effectiveMemoryPrompt(draft).length} / $MAX_MEMORY_PROMPT_CHARS"
                            )
                        }
                    ) {
                        ExpandablePromptField(
                            value = effectiveMemoryPrompt(draft),
                            onValueChange = {
                                if (it.length <= MAX_MEMORY_PROMPT_CHARS) {
                                    draft = draft.copy(memoryPrompt = it)
                                }
                            },
                            label = "Prompt for finding personal messages and tags",
                            hint = "Keep the reply shape: " +
                                    "{\"personal\": [{\"n\": 2, \"tags\": [\"a\", \"b\"]}]}. " +
                                    "The app reads exactly that."
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (draft.memoryPrompt.isBlank()) "Built-in prompt in use"
                                else "Your edited prompt in use",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant
                            )
                            TextButton(
                                onClick = { draft = draft.copy(memoryPrompt = "") },
                                enabled = draft.memoryPrompt.isNotBlank()
                            ) {
                                Text("Reset to default")
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

// =====================================================================
// MAIN MODEL CARD
// =====================================================================
@Composable
private fun MainModelCard(
    modelPath: String,
    models: List<StoredModel>,
    isLiteRt: Boolean,
    mainExists: Boolean,
    engineState: EngineManager.State,
    errorText: String,
    backendId: String,
    onPickModel: (String) -> Unit,
    onPickBackend: (String) -> Unit,
    onManage: () -> Unit,
    onLoad: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val cardShape = RoundedCornerShape(20.dp)
    val busy = engineState == EngineManager.State.LOADING ||
            engineState == EngineManager.State.THINKING ||
            engineState == EngineManager.State.NAMING ||
            engineState == EngineManager.State.MEMORIZING

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(scheme.surface)
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.4f), cardShape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // ---- title + status badge ----
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.Psychology,
                contentDescription = null,
                tint = scheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "Main model",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f)
            )
            StatusBadge(engineState)
        }

        // ---- model picker ----
        ModelPicker(
            label = null,
            currentPath = modelPath,
            models = models,
            allowNone = false,
            onPick = onPickModel
        )

        // ---- LiteRT-LM backend (only for .litertlm models) ----
        if (isLiteRt) {
            Text(
                "LiteRT-LM backend",
                style = MaterialTheme.typography.labelLarge,
                color = scheme.onSurface
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LiteRtBackendMode.entries.forEach { mode ->
                    ChoiceChip(
                        label = when (mode) {
                            LiteRtBackendMode.AUTO -> "Auto"
                            LiteRtBackendMode.GPU -> "GPU"
                            LiteRtBackendMode.CPU -> "CPU"
                        },
                        selected = backendId.equals(mode.id, ignoreCase = true),
                        onClick = { onPickBackend(mode.id) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            HintText(
                "Auto tries the GPU first and falls back to the CPU. " +
                        "Choose GPU for GPU-only .litertlm models."
            )
        }

        // ---- buttons ----
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(onClick = onManage, modifier = Modifier.weight(1f)) {
                Icon(
                    Icons.Outlined.FolderOpen,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text("Manage")
            }
            Button(
                onClick = onLoad,
                enabled = mainExists && !busy,
                modifier = Modifier.weight(1f)
            ) {
                if (engineState == EngineManager.State.LOADING) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(
                        imageVector = if (engineState == EngineManager.State.READY) Icons.Filled.Refresh
                        else Icons.Filled.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    when (engineState) {
                        EngineManager.State.LOADING -> "Loading..."
                        EngineManager.State.READY -> "Reload"
                        EngineManager.State.THINKING,
                        EngineManager.State.NAMING,
                        EngineManager.State.MEMORIZING -> "Busy"
                        else -> "Load model"
                    }
                )
            }
        }

        // ---- messages ----
        if (models.isEmpty()) {
            HintText("No models added yet. Tap Manage to add one.")
        } else if (!mainExists) {
            Text(
                "Choose a main model above to load it.",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.error
            )
        }
        if (engineState == EngineManager.State.ERROR && errorText.isNotEmpty()) {
            Text(
                text = errorText,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.error
            )
        }
        HintText("Unsaved edits are lost when you leave Settings.")
    }
}

// The small rounded status label: green-ish "Ready", red "Error", grey otherwise.
@Composable
private fun StatusBadge(state: EngineManager.State) {
    val scheme = MaterialTheme.colorScheme
    val background: Color
    val foreground: Color
    when (state) {
        EngineManager.State.READY -> {
            background = scheme.primaryContainer
            foreground = scheme.onPrimaryContainer
        }
        EngineManager.State.ERROR -> {
            background = scheme.errorContainer
            foreground = scheme.onErrorContainer
        }
        else -> {
            background = scheme.surfaceVariant
            foreground = scheme.onSurfaceVariant
        }
    }
    Text(
        text = engineBadgeText(state),
        style = MaterialTheme.typography.bodySmall,
        color = foreground,
        modifier = Modifier
            .clip(CircleShape)
            .background(background)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    )
}

// =====================================================================
// TABS
// =====================================================================
@Composable
private fun TabSwitcher(
    labels: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(scheme.surface)
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.5f), CircleShape)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        labels.forEachIndexed { index, label ->
            val on = index == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .background(if (on) scheme.primaryContainer else Color.Transparent)
                    .selectable(selected = on, onClick = { onSelect(index) }, role = Role.Tab)
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (on) scheme.onPrimaryContainer else scheme.onSurfaceVariant
                )
            }
        }
    }
}

// =====================================================================
// SMALL BUILDING BLOCKS
// =====================================================================

// A rounded card with a title (and an optional small text on the right).
@Composable
private fun SettingsCard(
    title: String,
    trailing: @Composable (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f)
            )
            trailing?.invoke()
        }
        content()
    }
}

// A thin line between the parts of a card.
@Composable
private fun SectionDivider() {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
}

// A label on the left, and an optional small thing on the right.
@Composable
private fun FieldHeader(title: String, trailing: @Composable (() -> Unit)? = null) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        trailing?.invoke()
    }
}

// The small rounded number next to a slider label.
@Composable
private fun ValuePill(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 12.dp, vertical = 4.dp)
    )
}

// "1802 / 2000" in small monospace.
@Composable
private fun CharCounter(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

// Small grey explanation text.
@Composable
private fun HintText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

// A red-tinted box with a warning icon.
@Composable
private fun NoticeBox(text: String) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(scheme.errorContainer.copy(alpha = 0.4f))
            .border(1.dp, scheme.error.copy(alpha = 0.3f), shape)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(
            imageVector = Icons.Outlined.Warning,
            contentDescription = null,
            tint = scheme.error,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onErrorContainer
        )
    }
}

// A selectable pill (or rounded square) used for context size, reasoning,
// thinking level and the LiteRT-LM backend.
@Composable
private fun ChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = CircleShape,
    horizontalPadding: Dp = 14.dp,
    mono: Boolean = false
) {
    val scheme = MaterialTheme.colorScheme
    val base = MaterialTheme.typography.labelLarge
    Box(
        modifier = modifier
            .clip(shape)
            .background(if (selected) scheme.primaryContainer else scheme.surfaceVariant)
            .border(1.dp, if (selected) scheme.primary else scheme.outlineVariant, shape)
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .padding(horizontal = horizontalPadding, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = if (mono) base.copy(fontFamily = FontFamily.Monospace) else base,
            color = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

// A whole row you can tap: title and explanation on the left, a switch on the right.
@Composable
private fun SwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

// The read-only parameter grid: three small tiles per row.
@Composable
private fun ParamGrid(items: List<Pair<String, String>>) {
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.chunked(3).forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                rowItems.forEach { item ->
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(scheme.surfaceVariant)
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = item.first,
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant
                        )
                        Text(
                            text = item.second,
                            style = MaterialTheme.typography.bodyMedium
                                .copy(fontFamily = FontFamily.Monospace),
                            color = scheme.primary
                        )
                    }
                }
                // Fill the empty places of a short last row, so the tiles keep their size.
                for (k in rowItems.size until 3) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

// A number input for the "own values" fields. Shows the error text only
// when the value is wrong, so the fields stay compact.
@Composable
private fun NumberField(
    label: String,
    text: String,
    onText: (String) -> Unit,
    isError: Boolean,
    error: String,
    decimal: Boolean,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = text,
        onValueChange = { raw ->
            val allowed = raw.filter { it.isDigit() || (decimal && (it == '.' || it == ',')) }
            onText(allowed.take(10))
        },
        modifier = modifier,
        label = { Text(label, maxLines = 1) },
        singleLine = true,
        isError = isError,
        shape = RoundedCornerShape(12.dp),
        keyboardOptions = KeyboardOptions(
            keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number
        ),
        supportingText = if (isError) ({ Text(error) }) else null
    )
}

// A small boxed number input with a unit at its end (for "Max reply length").
@Composable
private fun CompactNumberBox(
    text: String,
    onText: (String) -> Unit,
    isError: Boolean,
    suffix: String,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    BasicTextField(
        value = text,
        onValueChange = onText,
        modifier = modifier,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        textStyle = MaterialTheme.typography.bodyMedium.copy(
            fontFamily = FontFamily.Monospace,
            color = scheme.onSurface
        ),
        cursorBrush = SolidColor(scheme.primary),
        decorationBox = { innerTextField ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(scheme.surfaceVariant)
                    .border(1.dp, if (isError) scheme.error else scheme.outlineVariant, shape)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.weight(1f)) { innerTextField() }
                Spacer(Modifier.width(6.dp))
                Text(
                    text = suffix,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
            }
        }
    )
}

// A drop-down that looks like a text field. label = null hides the title
// (the Main model card already has one).
@Composable
private fun ModelPicker(
    label: String?,
    currentPath: String,
    models: List<StoredModel>,
    allowNone: Boolean,
    onPick: (String) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    var open by remember { mutableStateOf(false) }

    val current = models.firstOrNull { it.path == currentPath }
    val exists = currentPath.isNotBlank() && File(currentPath).exists()

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (label != null) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = scheme.onSurface
            )
        }

        Box {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(scheme.surfaceVariant)
                    .border(1.dp, scheme.outlineVariant, shape)
                    .clickable { open = true }
                    .padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = when {
                        current != null -> current.displayName
                        currentPath.isBlank() -> "Not chosen"
                        exists -> File(currentPath).name
                        else -> "Missing: " + File(currentPath).name
                    },
                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = Icons.Filled.ArrowDropDown,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant
                )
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
                color = scheme.error
            )
        }
    }
}

// A big text box for a prompt. Grows when you tap it; "Show less" folds it again.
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
            .semantics { contentDescription = label }
            .onFocusChanged { if (it.isFocused) expanded = true },
        shape = RoundedCornerShape(12.dp),
        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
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

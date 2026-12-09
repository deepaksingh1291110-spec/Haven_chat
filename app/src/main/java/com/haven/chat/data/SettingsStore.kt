// =====================================================================
// SettingsStore.kt  (app/src/main/java/com/haven/chat/data/)   NEW in Phase 3
// WHAT: Saves the app settings on the phone and reads them back, so they
//       are still there after the app is closed. This fixes the problem
//       "settings and system prompt reset every time I start the app".
//
// HOW:  Android DataStore (Preferences). It is a small file on the phone
//       that holds "key = value" pairs, for example
//           threads = 4
//           system_prompt = "You are a helpful assistant..."
//       DataStore writes the file safely: even if the app is killed in
//       the middle of saving, the file is not broken.
//
// WHO USES IT: SettingsViewModel (next file):
//       - at startup it calls load() to get the saved settings,
//       - on "Save & Reload" / "Load Model" it calls save().
//
// WHAT IS SAVED: every field of AppSettings (see SettingsScreen.kt):
//       threads, contextSize, thinkingEnabled, modelPath, systemPrompt,
//       stopSequence, autoNameChats, maxReplyTokens (the longest reply,
//       typed by the user; added after Phase 3), memoryThinking
//       (PHASE 4: does the memory extraction use thinking?), memorySearch
//       (STEP 6: may Gemma search the saved memories?) and, STEP 7, the
//       heavy search settings: heavySearch, embedderPath, rerankerPath,
//       and memoryPrompt.
//
// IF A VALUE IS MISSING (first start, or a new setting added later), the
// default from AppSettings is used. So adding new settings in future
// updates never breaks old saved data.
//
// PHASE 4 CHANGES (marked "PHASE 4", "STEP 6" and "STEP 7"):
//   - memoryThinking (key "memory_thinking"): whether Gemma uses thinking
//     when it looks for the personal messages of a chat. Default ON.
//   - memorySearch (key "memory_search"): whether Gemma gets the
//     search_memory tool in a chat. Default ON.
//   - STEP 7, heavy search:
//       heavySearch  (key "heavy_search")  the main switch. Default OFF.
//       embedderPath (key "embedder_path") the bge-m3 GGUF file. Default ""
//                    (= none chosen yet).
//       rerankerPath (key "reranker_path") the bge-reranker GGUF file.
//                    Default "" (= none chosen yet).
//       memoryPrompt (key "memory_prompt") the extraction prompt the user
//                    edited in Settings, for trial and error. Default ""
//                    which means "use the built-in prompt" (see
//                    MemoryPrompts.kt). Storing nothing until the user
//                    really edits it means a better built-in prompt in a
//                    later app version is picked up automatically.
//   Old saved files have none of these keys: the defaults are used.
//   NOTE: AppSettings gets these fields in SettingsScreen.kt (the next
//   file). Both files go together.
//
// PARAMS CHANGES (marked "PARAMS"): INFERENCE PARAMETERS.
//   Seven new saved values for HOW Gemma picks its next word:
//       samplingCustom (key "sampling_custom")  false (default) = use the
//                      model's own recommended values if its file has them,
//                      otherwise the built-in ones; true = use the numbers
//                      below, typed or set by the user.
//       temperature    (key "temperature")     0 to 5, default 0.3
//       topK           (key "top_k")           0 to 1000, default 40
//       topP           (key "top_p")           0.01 to 1, default 0.95
//       minP           (key "min_p")           0 to 1, default 0
//       repeatPenalty  (key "repeat_penalty")  1 to 2, default 1
//       seed           (key "seed")            -1 (random) or a number
//   The defaults are the numbers the engine used before, so an old
//   installation behaves exactly as before. Every value that is read is
//   forced into its allowed range (the ranges and defaults are public
//   constants in SettingsScreen.kt, so the screen, this file and the engine
//   agree). Old saved files have none of these keys: the defaults are used.
//   NOTE: AppSettings and the range constants are in SettingsScreen.kt, which
//   is changed in a later step. The three settings files go together.
//
// LEVELS CHANGE (marked "LEVELS"): THINKING LEVEL.
//   One new saved value:
//       reasoningEffort (key "reasoning_effort")  the thinking level for models
//                       that have levels (for example "low" or "high").
//                       "" (default) = the model's own default level.
//   When it is read, only letters are kept (lower case, at most 16), so an odd
//   value in the file can never reach the chat template. Old saved files have
//   no such key: the default "" is used.
//   NOTE: AppSettings gets the field reasoningEffort in SettingsScreen.kt.
//
// "suspend" = a function that may wait (it reads or writes a file). It
//       must be called from a coroutine (background-friendly code).
//       SettingsViewModel does that for us.
// =====================================================================
package com.haven.chat.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.haven.chat.engine.LiteRtBackendMode
import com.haven.chat.ui.settings.AppSettings
import com.haven.chat.ui.settings.MAX_MEMORY_PROMPT_CHARS
import com.haven.chat.ui.settings.MAX_MIN_P
import com.haven.chat.ui.settings.MAX_REPEAT_PENALTY
import com.haven.chat.ui.settings.MAX_REPLY_TOKENS
import com.haven.chat.ui.settings.MAX_SEED
import com.haven.chat.ui.settings.MAX_TEMPERATURE
import com.haven.chat.ui.settings.MAX_TOP_K
import com.haven.chat.ui.settings.MAX_TOP_P
import com.haven.chat.ui.settings.MIN_MIN_P
import com.haven.chat.ui.settings.MIN_REPEAT_PENALTY
import com.haven.chat.ui.settings.MIN_REPLY_TOKENS
import com.haven.chat.ui.settings.MIN_SEED
import com.haven.chat.ui.settings.MIN_TEMPERATURE
import com.haven.chat.ui.settings.MIN_TOP_K
import com.haven.chat.ui.settings.MIN_TOP_P
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import java.io.IOException

// ONE DataStore for the whole app, named "haven_settings".
// (The file on the phone is .../files/datastore/haven_settings.preferences_pb)
// It is declared at the top level, and it must exist only ONCE per app.
// That is why it is written this way and not inside the class.
private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "haven_settings"
)

class SettingsStore(context: Context) {

    // We keep the APPLICATION context (it lives as long as the app does).
    // Keeping a screen's context here would leak memory.
    private val appContext: Context = context.applicationContext

    // The names ("keys") of the saved values. A typo here would silently
    // save to a wrong name, so all of them are written once, in one place.
    private object Keys {
        val THREADS = intPreferencesKey("threads")
        val CONTEXT_SIZE = intPreferencesKey("context_size")
        val THINKING = booleanPreferencesKey("thinking_enabled")
        val MODEL_PATH = stringPreferencesKey("model_path")
        val SYSTEM_PROMPT = stringPreferencesKey("system_prompt")
        val STOP_SEQUENCE = stringPreferencesKey("stop_sequence")
        val AUTO_NAME = booleanPreferencesKey("auto_name_chats")
        val MAX_REPLY = intPreferencesKey("max_reply_tokens")      // longest reply (tokens)
        val MEMORY_THINKING = booleanPreferencesKey("memory_thinking")   // PHASE 4
        val MEMORY_SEARCH = booleanPreferencesKey("memory_search")       // STEP 6
        val HEAVY_SEARCH = booleanPreferencesKey("heavy_search")         // STEP 7
        val EMBEDDER_PATH = stringPreferencesKey("embedder_path")        // STEP 7
        val RERANKER_PATH = stringPreferencesKey("reranker_path")        // STEP 7
        val MEMORY_PROMPT = stringPreferencesKey("memory_prompt")        // STEP 7
        val SAMPLING_CUSTOM = booleanPreferencesKey("sampling_custom")   // PARAMS
        val TEMPERATURE = floatPreferencesKey("temperature")             // PARAMS
        val TOP_K = intPreferencesKey("top_k")                           // PARAMS
        val TOP_P = floatPreferencesKey("top_p")                         // PARAMS
        val MIN_P = floatPreferencesKey("min_p")                         // PARAMS
        val REPEAT_PENALTY = floatPreferencesKey("repeat_penalty")       // PARAMS
        val SEED = intPreferencesKey("seed")                             // PARAMS
        val REASONING_EFFORT = stringPreferencesKey("reasoning_effort")  // LEVELS
        val LITERT_BACKEND = stringPreferencesKey("litert_backend")      // LiteRT-LM
    }

    /**
     * Reads the saved settings. Never throws:
     *   - nothing saved yet        -> the defaults,
     *   - one value missing        -> the default for that value,
     *   - the file cannot be read  -> the defaults.
     */
    suspend fun load(): AppSettings {
        // AppSettings() = an object with all default values.
        val d = AppSettings()

        // ".data" is a Flow (a stream of values). ".first()" takes the
        // current content once. If reading fails with an IO problem we
        // continue with an empty set (= all defaults).
        val p: Preferences = appContext.settingsDataStore.data
            .catch { e ->
                if (e is IOException) emit(emptyPreferences()) else throw e
            }
            .first()

        return AppSettings(
            // coerceIn = keep the number inside the allowed range, in case
            // the file was changed by hand or by an older version.
            threads = (p[Keys.THREADS] ?: d.threads).coerceIn(1, 6),
            contextSize = (p[Keys.CONTEXT_SIZE] ?: d.contextSize).coerceIn(2048, 32768),
            thinkingEnabled = p[Keys.THINKING] ?: d.thinkingEnabled,
            modelPath = p[Keys.MODEL_PATH] ?: d.modelPath,
            systemPrompt = p[Keys.SYSTEM_PROMPT] ?: d.systemPrompt,
            stopSequence = p[Keys.STOP_SEQUENCE] ?: d.stopSequence,
            autoNameChats = p[Keys.AUTO_NAME] ?: d.autoNameChats,
            // Older saved files have no such value yet: then the default (2048) is used.
            maxReplyTokens = (p[Keys.MAX_REPLY] ?: d.maxReplyTokens)
                .coerceIn(MIN_REPLY_TOKENS, MAX_REPLY_TOKENS),
            // PHASE 4: older saved files have no such value yet: then the
            // default (thinking ON) is used.
            memoryThinking = p[Keys.MEMORY_THINKING] ?: d.memoryThinking,
            // STEP 6: older saved files have no such value yet: then the
            // default (search ON) is used.
            memorySearch = p[Keys.MEMORY_SEARCH] ?: d.memorySearch,
            // STEP 7: heavy search. Older files have none of these keys:
            // heavy search OFF, no model files chosen, built-in prompt.
            heavySearch = p[Keys.HEAVY_SEARCH] ?: d.heavySearch,
            embedderPath = p[Keys.EMBEDDER_PATH] ?: d.embedderPath,
            rerankerPath = p[Keys.RERANKER_PATH] ?: d.rerankerPath,
            memoryPrompt = (p[Keys.MEMORY_PROMPT] ?: d.memoryPrompt).take(MAX_MEMORY_PROMPT_CHARS),
            // PARAMS: inference parameters. Older files have none of these
            // keys: the defaults are used (the numbers the engine used
            // before). Each number is forced into its allowed range.
            samplingCustom = p[Keys.SAMPLING_CUSTOM] ?: d.samplingCustom,
            temperature = (p[Keys.TEMPERATURE] ?: d.temperature)
                .coerceIn(MIN_TEMPERATURE, MAX_TEMPERATURE),
            topK = (p[Keys.TOP_K] ?: d.topK).coerceIn(MIN_TOP_K, MAX_TOP_K),
            topP = (p[Keys.TOP_P] ?: d.topP).coerceIn(MIN_TOP_P, MAX_TOP_P),
            minP = (p[Keys.MIN_P] ?: d.minP).coerceIn(MIN_MIN_P, MAX_MIN_P),
            repeatPenalty = (p[Keys.REPEAT_PENALTY] ?: d.repeatPenalty)
                .coerceIn(MIN_REPEAT_PENALTY, MAX_REPEAT_PENALTY),
            seed = (p[Keys.SEED] ?: d.seed).coerceIn(MIN_SEED, MAX_SEED),
            // LEVELS: only letters, lower case, at most 16. Missing = "" (model default).
            reasoningEffort = (p[Keys.REASONING_EFFORT] ?: d.reasoningEffort)
                .filter { it.isLetter() }
                .lowercase()
                .take(16),
            liteRtBackend = LiteRtBackendMode.fromId(p[Keys.LITERT_BACKEND] ?: d.liteRtBackend).id
        )
    }

    /**
     * Saves ALL settings in one go (one write = all values or none).
     * Can throw an IOException if the phone storage is full; the caller
     * ignores that (the settings then still work until the app closes).
     */
    suspend fun save(s: AppSettings) {
        appContext.settingsDataStore.edit { p ->
            p[Keys.THREADS] = s.threads
            p[Keys.CONTEXT_SIZE] = s.contextSize
            p[Keys.THINKING] = s.thinkingEnabled
            p[Keys.MODEL_PATH] = s.modelPath
            p[Keys.SYSTEM_PROMPT] = s.systemPrompt
            p[Keys.STOP_SEQUENCE] = s.stopSequence
            p[Keys.AUTO_NAME] = s.autoNameChats
            p[Keys.MAX_REPLY] = s.maxReplyTokens
            p[Keys.MEMORY_THINKING] = s.memoryThinking      // PHASE 4
            p[Keys.MEMORY_SEARCH] = s.memorySearch          // STEP 6
            p[Keys.HEAVY_SEARCH] = s.heavySearch            // STEP 7
            p[Keys.EMBEDDER_PATH] = s.embedderPath          // STEP 7
            p[Keys.RERANKER_PATH] = s.rerankerPath          // STEP 7
            p[Keys.MEMORY_PROMPT] = s.memoryPrompt          // STEP 7
            p[Keys.SAMPLING_CUSTOM] = s.samplingCustom      // PARAMS
            p[Keys.TEMPERATURE] = s.temperature             // PARAMS
            p[Keys.TOP_K] = s.topK                          // PARAMS
            p[Keys.TOP_P] = s.topP                          // PARAMS
            p[Keys.MIN_P] = s.minP                          // PARAMS
            p[Keys.REPEAT_PENALTY] = s.repeatPenalty        // PARAMS
            p[Keys.SEED] = s.seed                           // PARAMS
            p[Keys.REASONING_EFFORT] = s.reasoningEffort    // LEVELS
            p[Keys.LITERT_BACKEND] = s.liteRtBackend        // LiteRT-LM
        }
    }
}
// =====================================================================
// SettingsViewModel.kt  (app/src/main/java/com/haven/chat/ui/settings/)
// WHAT: Holds the app's settings (AppSettings) so they survive screen
//       changes (rotation, opening and closing the drawer).
//       SettingsScreen edits a draft and calls saveSettings() to commit.
//
// PHASE 2: this file also LOADS THE MODEL. Both buttons end up in
//       EngineManager (the shared owner of the llama.cpp engine):
//         - "Load Model"     -> saveSettings() -> loadModel()
//         - "Save & Reload"  -> saveSettings() -> loadModel()
//       Threads and context size only take effect when the model is
//       loaded again, which is why saving reloads it.
//
// PHASE 3 CHANGES (marked "PHASE 3"): SETTINGS ARE NOW SAVED ON THE PHONE.
//   - At startup the saved settings are read from DataStore (through
//     SettingsStore), so the app opens with your last threads, context,
//     model path, SYSTEM PROMPT, stop sequence, thinking and
//     auto-name values. This fixes "settings reset when I start the app".
//   - Every saveSettings() also writes the settings to the phone.
//   - The class is now an "AndroidViewModel": it receives the Application,
//     which SettingsStore needs to find its file. HavenApp still creates
//     it with viewModel(), nothing to change there.
//   - loadModel() tells the engine whether thinking is on, so the engine
//     keeps the right reply reserve when it puts the open chat back
//     (1000 tokens with thinking, 500 without).
//   - "Engine busy" now also covers NAMING (Gemma writing a chat title).
//
// PRIVATE MODELS (marked "MODELS"): MODEL MANAGEMENT.
//   The Model management screen (ModelsViewModel) changes which model file
//   has which role (main, embedder, reranker). Those roles are the three
//   paths in AppSettings. So this class got ONE new function:
//     applySettings(newSettings, reload)
//   It does what saveSettings() did (use the settings, save them on the
//   phone), but the caller decides whether the MAIN model is loaded again:
//     - reload = true  : the main model path changed (or the file was
//                        renamed): load it again.
//     - reload = false : only the embedder or reranker path changed. Nothing
//                        has to be loaded (they are loaded only while a deep
//                        search runs), and the chat model is left alone.
//   Also new: loadModel() says so in plain words when NO model is chosen
//   (a blank path), instead of the engine's "file not found:" with nothing
//   after it.
//
// PARAMS CHANGES (marked "PARAMS"): INFERENCE PARAMETERS.
//   1) samplingOf(settings, modelFacts): works out the numbers the engine
//      really gets (EngineManager.Sampling), in this order:
//        - "Use my own values" is ON  -> the user's numbers.
//        - it is OFF and the model's GGUF file recommends values
//          (temperature, top-k, top-p, min-p, repeat penalty) -> those.
//          A value the file does not have falls back to the built-in one.
//        - otherwise -> the built-in numbers (the old fixed ones).
//      The stop sequence always comes from the user's setting. The settings
//      screen uses the same function to SHOW the numbers in use.
//   2) The sampling is given to the engine when the model is loaded, and
//      AGAIN when the load is finished (then the facts of the GGUF file are
//      known, so the model's recommended values can be used).
//   3) NO MORE NEEDLESS RELOADS. Changing only things like temperature, the
//      stop text, max reply length or the memory switches does NOT need the
//      model to be read from storage again. saveSettings() now reloads the
//      model only when it must:
//        - the model file, context size, threads or system prompt changed,
//        - or no model is loaded (not loaded, or an error),
//        - or nothing at all changed (then the user tapped "Load Model" or
//          "Save & Reload" on purpose, to load it again: as before).
//      Otherwise the new sampling is handed to the engine at once (it waits
//      until a running answer is done) and nothing is reloaded.
//
// LEVELS CHANGE (marked "LEVELS"): THINKING LEVEL.
//   samplingOf() also hands the engine the thinking level the user chose
//   (AppSettings.reasoningEffort, for models like Spark-X2.6-4B that have
//   levels). It does so only when the loaded model's template really seems
//   to know that level (the key effort_levels in the model facts). Otherwise
//   it sends "" (the model's own default). This protects against a stored
//   level that does not fit the model, for example "medium" for a model that
//   accepts only low and high: that could make the chat template fail.
//   The level is NOT a sampling number: it is used the same way whether
//   "Use my own values" is on or off.
// =====================================================================
package com.haven.chat.ui.settings

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import com.haven.chat.data.SettingsStore
import com.haven.chat.engine.EngineManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.time.LocalDate

class SettingsViewModel(application: Application) : AndroidViewModel(application) {

    // PHASE 3: the object that reads and writes the settings file.
    private val store = SettingsStore(application)

    // PHASE 3: a background "worker scope" used only for saving.
    // It is NOT tied to the screen, so a save that has just started is
    // not cancelled if the screen closes right away.
    // SupervisorJob = one failed save does not break later saves.
    private val saveScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // The settings currently in use. Screens can read, only we can change.
    // (AppSettings is defined in SettingsScreen.kt, same package.)
    // Starts with defaults; init (below) replaces them with the saved ones
    // BEFORE any screen reads them.
    var settings by mutableStateOf(AppSettings())
        private set

    // Result text of the last "Load Model": empty = nothing to say,
    // otherwise a plain-words problem. (No screen shows it yet; the
    // status chip in the chat shows "Error" and we can show this later.)
    var loadMessage by mutableStateOf("")
        private set

    // ----- Shared copy for ChatViewModel -----
    // ChatViewModel is a different class and cannot see this ViewModel,
    // so the settings in use are ALSO kept here, in one shared place.
    companion object {
        // The settings the engine was last given. ChatViewModel reads
        // thinkingEnabled, autoNameChats and the system prompt from here.
        @Volatile
        var active: AppSettings = AppSettings()
            private set

        /** The system prompt with "{today}" replaced by today's date. */
        fun systemPromptOf(s: AppSettings): String =
            s.systemPrompt.replace("{today}", LocalDate.now().toString())

        /**
         * PARAMS: the numbers the engine really gets for these settings.
         *   s      the settings
         *   facts  EngineManager.modelInfo (the facts of the loaded model's
         *          GGUF file; EMPTY when no model is loaded)
         * Order: "Use my own values" ON -> the user's numbers. OFF -> the
         * values the model file recommends (each one that is there), the
         * built-in ones for the rest. The stop text is always the user's.
         * LEVELS: the thinking level is the user's too, but only if the model
         * knows it (see above), else "".
         * The settings screen calls this too, to show the numbers in use.
         */
        fun samplingOf(s: AppSettings, facts: Map<String, String>): EngineManager.Sampling {
            // LEVELS: the thinking levels the model seems to know (empty when
            // no model is loaded or it has none), and the level to send: the
            // user's, only if the model knows it.
            val levels = facts["effort_levels"]
                ?.split(',')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?: emptyList()
            val effort = if (s.reasoningEffort in levels) s.reasoningEffort else ""

            if (s.samplingCustom) {
                return EngineManager.Sampling(
                    temp = s.temperature,
                    topK = s.topK,
                    topP = s.topP,
                    minP = s.minP,
                    repeatPenalty = s.repeatPenalty,
                    seed = s.seed,
                    stopSequence = s.stopSequence,
                    reasoningEffort = effort
                )
            }
            // The built-in numbers are the defaults of AppSettings.
            val d = AppSettings()
            return EngineManager.Sampling(
                temp = facts["sampling.temp"]?.toFloatOrNull() ?: d.temperature,
                // top-k may be written like "64" or "64.0" in the file.
                topK = facts["sampling.top_k"]?.toFloatOrNull()?.toInt() ?: d.topK,
                topP = facts["sampling.top_p"]?.toFloatOrNull() ?: d.topP,
                minP = facts["sampling.min_p"]?.toFloatOrNull() ?: d.minP,
                repeatPenalty = facts["sampling.penalty_repeat"]?.toFloatOrNull() ?: d.repeatPenalty,
                seed = d.seed,
                stopSequence = s.stopSequence,
                reasoningEffort = effort
            )
        }

        /**
         * PARAMS: true when the model must be READ FROM STORAGE AGAIN for
         * [new] to take effect. Only these settings need it: the model file,
         * the context size, the threads and the system prompt. Everything
         * else (sampling, stop text, max reply, switches) is just handed to
         * the engine.
         */
        private fun needsReload(old: AppSettings, new: AppSettings): Boolean =
            old.modelPath != new.modelPath ||
            old.contextSize != new.contextSize ||
            old.threads != new.threads ||
            old.systemPrompt != new.systemPrompt
    }

    // PHASE 3: runs once when this ViewModel is created (app start).
    init {
        // runBlocking = wait here until the file is read. The file is tiny
        // (a few milliseconds), and waiting guarantees that the Settings
        // screen and the chat never see the default values by mistake.
        // If anything goes wrong we simply continue with the defaults.
        val saved: AppSettings = try {
            runBlocking { store.load() }
        } catch (t: Throwable) {
            AppSettings()
        }
        settings = saved
        active = saved
    }

    // Called when the user taps "Save & Reload" (and by "Load Model").
    // PARAMS: reloads the model only when it must (see the notes at the
    // top): a changed model file / context / threads / system prompt, no
    // model loaded, or NOTHING changed (the user wants a reload on purpose).
    fun saveSettings(newSettings: AppSettings) {
        val old = settings
        val reload =
            newSettings == old ||
            EngineManager.state != EngineManager.State.READY ||
            needsReload(old, newSettings)
        applySettings(newSettings, reload)
    }

    /**
     * MODELS (NEW): uses the new settings and saves them on the phone.
     *   reload = true   the MAIN model is loaded again with them (needed when
     *                   the model path, threads, context size... changed).
     *   reload = false  nothing is loaded (for example only the embedder or
     *                   reranker path changed).
     * PARAMS: with reload = false the new sampling numbers and stop text are
     * still handed to the engine (cheap; it waits until a running answer is
     * done).
     * Used by saveSettings() and by the Model management screen.
     */
    fun applySettings(newSettings: AppSettings, reload: Boolean) {
        settings = newSettings
        active = newSettings

        // PHASE 3: write to the phone (in the background).
        // On a write problem (for example storage full) we ignore it: the
        // settings still work until the app is closed.
        saveScope.launch {
            try {
                store.save(newSettings)
            } catch (t: Throwable) {
                // ignore
            }
        }

        if (reload) {
            // New threads / context size / prompt only count after a reload.
            // (loadModel() gives the engine the sampling.)
            loadModel()
        } else {
            // PARAMS: no reload, but the sampling may have changed.
            EngineManager.setSampling(samplingOf(newSettings, EngineManager.modelInfo))
        }
    }

    // Called when the user taps "Load Model" (and by the status chip).
    fun loadModel() {
        // Do not touch the engine while it is loading, answering or
        // naming a chat (PHASE 3: isBusy also covers NAMING).
        if (EngineManager.isBusy) {
            loadMessage = "The engine is busy. Try again in a moment."
            return
        }

        val s = settings
        active = s

        // MODELS: no model chosen at all (a new install, or the chosen model
        // was deleted). Say it in plain words; the engine would only say
        // "file not found:" with an empty name.
        if (s.modelPath.isBlank()) {
            loadMessage = "No model is chosen. Open Model management and add or choose one."
            return
        }
        loadMessage = ""

        // EngineManager loads on a background thread and calls us back
        // on the main thread. null = success, text = the problem.
        EngineManager.load(
            path = s.modelPath,
            contextSize = s.contextSize,
            threads = s.threads,
            systemPrompt = systemPromptOf(s),
            thinking = s.thinkingEnabled,      // PHASE 3: decides the reply reserve
            // PARAMS: the facts of the new model are not known yet, so start
            // with the user's numbers or the built-in ones ...
            sampling = samplingOf(s, emptyMap())
        ) { problem ->
            loadMessage = problem ?: ""
            // PARAMS: ... and when the load worked, the facts are known now
            // (EngineManager.modelInfo): hand the engine the final numbers,
            // which may be the model's recommended ones.
            if (problem == null) {
                EngineManager.setSampling(samplingOf(settings, EngineManager.modelInfo))
            }
        }
    }
}

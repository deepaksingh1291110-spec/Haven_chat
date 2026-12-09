// =====================================================================
// SettingsViewModel.kt  (app/src/main/java/com/haven/chat/ui/settings/)
// WHAT: Holds the app's settings (AppSettings) so they survive screen
//       changes (rotation, opening and closing the drawer).
//       SettingsScreen edits a draft and calls saveSettings() to commit.
//
// PHASE 2: this file also LOADS THE MODEL. Both buttons end up in
//       EngineManager (the shared owner of llama.cpp and LiteRT-LM):
//         - "Load Model"     -> saveSettings() -> loadModel()
//         - "Save & Reload"  -> saveSettings() -> loadModel()
//       Threads, context size, and LiteRT-LM backend only take effect
//       when the model is loaded again, which is why saving reloads it.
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
    private val saveScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    var settings by mutableStateOf(AppSettings())
        private set

    var loadMessage by mutableStateOf("")
        private set

    // ----- Shared copy for ChatViewModel -----
    companion object {
        @Volatile
        var active: AppSettings = AppSettings()
            private set

        /** The system prompt with "{today}" replaced by today's date. */
        fun systemPromptOf(s: AppSettings): String =
            s.systemPrompt.replace("{today}", LocalDate.now().toString())

        fun samplingOf(s: AppSettings, facts: Map<String, String>): EngineManager.Sampling {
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
            val d = AppSettings()
            return EngineManager.Sampling(
                temp = facts["sampling.temp"]?.toFloatOrNull() ?: d.temperature,
                topK = facts["sampling.top_k"]?.toFloatOrNull()?.toInt() ?: d.topK,
                topP = facts["sampling.top_p"]?.toFloatOrNull() ?: d.topP,
                minP = facts["sampling.min_p"]?.toFloatOrNull() ?: d.minP,
                repeatPenalty = facts["sampling.penalty_repeat"]?.toFloatOrNull() ?: d.repeatPenalty,
                seed = d.seed,
                stopSequence = s.stopSequence,
                reasoningEffort = effort
            )
        }

        private fun needsReload(old: AppSettings, new: AppSettings): Boolean =
            old.modelPath != new.modelPath ||
            old.contextSize != new.contextSize ||
            old.threads != new.threads ||
            old.systemPrompt != new.systemPrompt ||
            old.liteRtBackend != new.liteRtBackend
    }

    init {
        EngineManager.setCacheDir(application.cacheDir.absolutePath)
        val saved: AppSettings = try {
            runBlocking { store.load() }
        } catch (t: Throwable) {
            AppSettings()
        }
        settings = saved
        active = saved
        EngineManager.setLiteRtBackend(saved.liteRtBackend)
    }

    fun saveSettings(newSettings: AppSettings) {
        val old = settings
        val reload =
            newSettings == old ||
            EngineManager.state != EngineManager.State.READY ||
            needsReload(old, newSettings)
        applySettings(newSettings, reload)
    }

    fun applySettings(newSettings: AppSettings, reload: Boolean) {
        settings = newSettings
        active = newSettings
        EngineManager.setLiteRtBackend(newSettings.liteRtBackend)

        saveScope.launch {
            try {
                store.save(newSettings)
            } catch (t: Throwable) {
                // ignore
            }
        }

        if (reload) {
            loadModel()
        } else {
            EngineManager.setSampling(samplingOf(newSettings, EngineManager.modelInfo))
        }
    }

    fun loadModel() {
        if (EngineManager.isBusy) {
            loadMessage = "The engine is busy. Try again in a moment."
            return
        }

        val s = settings
        active = s

        if (s.modelPath.isBlank()) {
            loadMessage = "No model is chosen. Open Model management and add or choose one."
            return
        }
        loadMessage = ""

        EngineManager.load(
            path = s.modelPath,
            contextSize = s.contextSize,
            threads = s.threads,
            systemPrompt = systemPromptOf(s),
            thinking = s.thinkingEnabled,
            sampling = samplingOf(s, emptyMap()),
            liteRtBackend = s.liteRtBackend
        ) { problem ->
            loadMessage = problem ?: ""
            if (problem == null) {
                EngineManager.setSampling(samplingOf(settings, EngineManager.modelInfo))
            }
        }
    }
}
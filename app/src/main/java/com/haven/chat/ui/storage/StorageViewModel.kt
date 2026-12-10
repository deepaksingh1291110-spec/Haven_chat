// =====================================================================
// StorageViewModel.kt  (app/src/main/java/com/haven/chat/ui/storage/)   NEW
// WHAT: Measures how much phone storage Haven Chat uses, and what uses it:
//         - the models (each one, from ModelStore)
//         - the app itself (APK + native libraries)
//         - the chats database (haven.db)
//         - the memories database (memories.db)
//         - the cache folder
//         - everything else in the app's private files (settings...)
//       StorageScreen only DRAWS the result.
// WHEN: it measures once when the screen opens. Folders are read on a
//       background thread (a big models folder is just a few file sizes,
//       so it is fast).
// NEVER CRASHES: a problem sets "failed" and the screen says so.
// =====================================================================
package com.haven.chat.ui.storage

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.haven.chat.data.ModelStore
import com.haven.chat.data.StoredModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

// The measured sizes, all in bytes.
class StorageInfo(
    val appBytes: Long,        // APK + native libraries
    val modelsBytes: Long,     // the whole models folder
    val chatsBytes: Long,      // haven.db
    val memoriesBytes: Long,   // memories.db
    val cacheBytes: Long,      // the cache folder
    val otherBytes: Long,      // other private files (settings...)
    val freeBytes: Long,       // free space on the phone
    val models: List<StoredModel>
) {
    val totalBytes: Long
        get() = appBytes + modelsBytes + chatsBytes + memoriesBytes + cacheBytes + otherBytes
}

class StorageViewModel(application: Application) : AndroidViewModel(application) {

    // null = still measuring (or failed, see "failed").
    var info by mutableStateOf<StorageInfo?>(null)
        private set

    // true when the sizes could not be read.
    var failed by mutableStateOf(false)
        private set

    init {
        refresh()
    }

    /** Measures again. */
    fun refresh() {
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { measure() }
                info = result
                failed = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed = true
            }
        }
    }

    private suspend fun measure(): StorageInfo {
        val app = getApplication<Application>()
        val store = ModelStore(app)
        val models = store.list()

        // The app itself: the APK file(s) plus the native libraries on disk.
        val appInfo = app.applicationInfo
        var appBytes = File(appInfo.sourceDir).length()
        appInfo.splitSourceDirs?.forEach { appBytes += File(it).length() }
        appBytes += dirSize(File(appInfo.nativeLibraryDir))

        // The private files folder = models + settings + other.
        val filesDir = app.filesDir
        val modelsBytes = dirSize(File(filesDir, "models"))
        val otherBytes = (dirSize(filesDir) - modelsBytes).coerceAtLeast(0L)

        return StorageInfo(
            appBytes = appBytes,
            modelsBytes = modelsBytes,
            chatsBytes = databaseSize("haven.db"),
            memoriesBytes = databaseSize("memories.db"),
            cacheBytes = dirSize(app.cacheDir),
            otherBytes = otherBytes,
            freeBytes = store.freeSpaceBytes(),
            models = models
        )
    }

    // A database is the main file plus the journal files next to it.
    private fun databaseSize(name: String): Long {
        val base = getApplication<Application>().getDatabasePath(name)
        var sum = 0L
        for (suffix in listOf("", "-wal", "-shm", "-journal")) {
            val f = File(base.path + suffix)
            if (f.exists()) sum += f.length()
        }
        return sum
    }

    // Size of a file, or of everything inside a folder.
    private fun dirSize(f: File): Long {
        if (!f.exists()) return 0L
        if (f.isFile) return f.length()
        var sum = 0L
        f.listFiles()?.forEach { sum += dirSize(it) }
        return sum
    }
}

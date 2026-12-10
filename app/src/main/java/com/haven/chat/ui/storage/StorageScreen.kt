// =====================================================================
// StorageScreen.kt  (app/src/main/java/com/haven/chat/ui/storage/)   NEW
// WHAT: The "Storage & cache" screen:
//         top bar:  [back]  Storage & cache            [refresh]
//         card:     the TOTAL space Haven Chat uses + free space on the phone
//         card:     where the space goes: models, app, chats, memories,
//                   settings and other data, cache (each with a small bar)
//         card:     the models, one row each, with its size
// The numbers come from StorageViewModel. This file only draws them.
// USED BY: HavenApp.kt (the page "storage").
// =====================================================================
package com.haven.chat.ui.storage

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale

// "3.12 GB", "812.4 MB", "40 KB", "0 B".
private fun formatBytes(bytes: Long): String {
    val b = bytes.coerceAtLeast(0L).toDouble()
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
        b >= gb -> String.format(Locale.US, "%.2f GB", b / gb)
        b >= mb -> String.format(Locale.US, "%.1f MB", b / mb)
        b >= kb -> String.format(Locale.US, "%.0f KB", b / kb)
        else -> bytes.coerceAtLeast(0L).toString() + " B"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StorageScreen(
    vm: StorageViewModel,
    onBack: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val info = vm.info

    Scaffold(
        containerColor = scheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Storage & cache", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { vm.refresh() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Measure again")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = scheme.background,
                    titleContentColor = scheme.onBackground,
                    navigationIconContentColor = scheme.onBackground,
                    actionIconContentColor = scheme.onBackground
                )
            )
        }
    ) { innerPadding ->

        // Still measuring, or the measuring failed.
        if (info == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                if (vm.failed) {
                    Text(
                        text = "The sizes could not be read. Tap the refresh icon to try again.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(32.dp)
                    )
                } else {
                    CircularProgressIndicator()
                }
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {

            // ---------- TOTAL ----------
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(scheme.surface)
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "Haven Chat is using",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
                Text(
                    text = formatBytes(info.totalBytes),
                    style = MaterialTheme.typography.headlineMedium,
                    color = scheme.primary
                )
                Text(
                    text = "Free space on the phone: " + formatBytes(info.freeBytes),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
            }

            // ---------- WHERE THE SPACE GOES ----------
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(scheme.surface)
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("Where the space goes", style = MaterialTheme.typography.titleMedium)
                UsageRow("Models", info.modelsBytes, info.totalBytes)
                UsageRow("App (code and libraries)", info.appBytes, info.totalBytes)
                UsageRow("Chats", info.chatsBytes, info.totalBytes)
                UsageRow("Memories", info.memoriesBytes, info.totalBytes)
                UsageRow("Settings and other data", info.otherBytes, info.totalBytes)
                UsageRow("Cache", info.cacheBytes, info.totalBytes)
                Text(
                    text = "Cache is temporary files, for example for faster model loading. " +
                            "Android may remove it when the phone needs space.",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
            }

            // ---------- THE MODELS ----------
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(scheme.surface)
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Models", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = formatBytes(info.modelsBytes),
                        style = MaterialTheme.typography.bodyMedium
                            .copy(fontFamily = FontFamily.Monospace),
                        color = scheme.primary
                    )
                }

                if (info.models.isEmpty()) {
                    Text(
                        text = "No models added yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                }

                info.models.sortedByDescending { it.sizeBytes }.forEachIndexed { index, model ->
                    if (index > 0) {
                        HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.4f))
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = model.displayName,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = formatBytes(model.sizeBytes),
                                style = MaterialTheme.typography.bodyMedium
                                    .copy(fontFamily = FontFamily.Monospace),
                                color = scheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = if (model.isLiteRt) "LiteRT-LM" else "GGUF",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant
                        )
                        LinearProgressIndicator(
                            progress = { fraction(model.sizeBytes, info.modelsBytes) },
                            modifier = Modifier.fillMaxWidth(),
                            trackColor = scheme.surfaceVariant
                        )
                    }
                }

                if (info.models.isNotEmpty()) {
                    Text(
                        text = "Adding a model copies it, so the original file in your " +
                                "file manager uses space too. You can delete the original. " +
                                "Manage models in Model management.",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

// part / whole, always between 0 and 1.
private fun fraction(part: Long, whole: Long): Float =
    if (whole <= 0L) 0f else (part.toFloat() / whole.toFloat()).coerceIn(0f, 1f)

// One line of the breakdown: name, size, and a thin bar for its share.
@Composable
private fun UsageRow(label: String, bytes: Long, total: Long) {
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = label, style = MaterialTheme.typography.bodyMedium)
            Text(
                text = formatBytes(bytes),
                style = MaterialTheme.typography.bodyMedium
                    .copy(fontFamily = FontFamily.Monospace),
                color = scheme.onSurfaceVariant
            )
        }
        LinearProgressIndicator(
            progress = { fraction(bytes, total) },
            modifier = Modifier.fillMaxWidth(),
            trackColor = scheme.surfaceVariant
        )
    }
}

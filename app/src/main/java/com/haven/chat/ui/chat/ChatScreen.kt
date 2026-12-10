// =====================================================================
// ChatScreen.kt  (app/src/main/java/com/haven/chat/ui/chat/)
// WHAT: The full chat screen:
//         top bar:  [menu]   Haven Chat   [remember] [new chat]
//         chip:     gemma4-e2b • Ready   (tap it to load the model)
//         list:     message bubbles (scrolls)
//         bottom:   message input bar
// =====================================================================
package com.haven.chat.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.haven.chat.data.ChatMessage
import com.haven.chat.data.Role
import com.haven.chat.ui.theme.StatusGreen

private val ChipAreaHeight = 52.dp
private val FadeExtraHeight = 32.dp
private const val FadeAlphaTop = 0.96f
private const val FadeAlphaMiddle = 0.85f

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    messages: List<ChatMessage>,
    modelStatus: String,
    onSend: (String) -> Unit,
    onMenuClick: () -> Unit,
    onNewChatClick: () -> Unit,
    onOptionsClick: () -> Unit,
    onStatusClick: () -> Unit = {},
    isGenerating: Boolean = false,
    onStop: () -> Unit = {},
    namingDialogVisible: Boolean = false,
    onWaitNaming: () -> Unit = {},
    onCancelNaming: () -> Unit = {},
    onRememberClick: () -> Unit = {},
    memoryJob: MemoryJobUi? = null,
    onCancelMemory: () -> Unit = {},
    onDismissMemory: () -> Unit = {},
    draftText: String = "",
    onDraftChange: (String) -> Unit = {}
) {
    val listState = rememberLazyListState()

    // True when the user is already at (or very near) the bottom of the list.
    val isAtBottom by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()
            info.totalItemsCount == 0 ||
                (lastVisible != null &&
                 lastVisible.index >= info.totalItemsCount - 1 &&
                 lastVisible.offset + lastVisible.size <= info.viewportEndOffset + 48)
        }
    }

    // Tracks whether streaming should follow the bottom.
    // Scrolling up pauses auto-scroll; scrolling back to the bottom or sending
    // a new message resumes it.
    var autoScroll by remember { mutableStateOf(true) }

    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress && !isAtBottom) {
            autoScroll = false
        }
    }

    LaunchedEffect(isAtBottom) {
        if (isAtBottom) {
            autoScroll = true
        }
    }

    val last = messages.lastOrNull()
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty() && last?.role == Role.USER) {
            autoScroll = true
        }
    }

    LaunchedEffect(messages.size, last?.text?.length, last?.thinking?.length) {
        if (messages.isNotEmpty() && autoScroll) {
            listState.scrollToItem(messages.lastIndex)
            listState.scrollBy(100000f)
        }
    }

    val background = MaterialTheme.colorScheme.background

    Scaffold(
        containerColor = background,

        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = "Haven Chat",
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onMenuClick) {
                        Icon(Icons.Filled.Menu, contentDescription = "Open menu")
                    }
                },
                actions = {
                    IconButton(onClick = onRememberClick) {
                        Icon(Icons.Outlined.Bookmark, contentDescription = "Remember personal things")
                    }
                    IconButton(onClick = onNewChatClick) {
                        Icon(Icons.Outlined.Edit, contentDescription = "New chat")
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                    navigationIconContentColor = MaterialTheme.colorScheme.onBackground,
                    actionIconContentColor = MaterialTheme.colorScheme.onBackground
                )
            )
        },

        bottomBar = {
            ChatInputBar(
                text = draftText,
                onTextChange = onDraftChange,
                onSend = onSend,
                onOptionsClick = onOptionsClick,
                isGenerating = isGenerating,
                onStop = onStop,
                modifier = Modifier
                    .navigationBarsPadding()
                    .imePadding()
            )
        }
    ) { innerPadding ->
        val topBarSpace = innerPadding.calculateTopPadding()

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = innerPadding.calculateBottomPadding())
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    top = topBarSpace + ChipAreaHeight + 8.dp,
                    bottom = 8.dp
                )
            ) {
                items(messages, key = { it.id }) { message ->
                    val isStreamingBubble = isGenerating && message.id == last?.id
                    MessageBubble(message, selectable = !isStreamingBubble)
                }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .height(topBarSpace + ChipAreaHeight + FadeExtraHeight)
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0f to background.copy(alpha = FadeAlphaTop),
                                0.55f to background.copy(alpha = FadeAlphaMiddle),
                                1f to Color.Transparent
                            )
                        )
                    )
            )

            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(top = topBarSpace)
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = modelStatus,
                    style = MaterialTheme.typography.bodyMedium,
                    color = StatusGreen,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onStatusClick)
                        .border(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                            shape = RoundedCornerShape(12.dp)
                        )
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
        }
    }

    if (namingDialogVisible) {
        AlertDialog(
            onDismissRequest = onWaitNaming,
            title = { Text("Model is naming this chat") },
            text = {
                Text(
                    "Your message is ready to send. Wait a few seconds for the " +
                            "title, or cancel the naming and send it now."
                )
            },
            confirmButton = {
                TextButton(onClick = onWaitNaming) { Text("Wait") }
            },
            dismissButton = {
                TextButton(onClick = onCancelNaming) { Text("Cancel") }
            }
        )
    }

    if (memoryJob != null) {
        val job = memoryJob
        if (job.running) {
            AlertDialog(
                onDismissRequest = { },
                title = {
                    Text(if (job.indexing) "Making search vectors" else "Saving personal memories")
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (job.total > 0) {
                            Text(
                                if (job.indexing) {
                                    "Made ${job.checked} of ${job.total} search vectors.\n" +
                                            "Model is loaded again at the end."
                                } else {
                                    "Checked ${job.checked} of ${job.total} of your messages.\n" +
                                            "${job.saved} saved so far."
                                }
                            )
                            LinearProgressIndicator(
                                progress = { job.checked.toFloat() / job.total.toFloat() },
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            Text(
                                if (job.indexing) {
                                    "Model is unloaded and the search model is loading. " +
                                            "This can take a minute."
                                } else {
                                    "Model is reading your messages. " +
                                            "The first step can take a minute."
                                }
                            )
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                },
                confirmButton = { },
                dismissButton = {
                    TextButton(onClick = onCancelMemory) { Text("Cancel") }
                }
            )
        } else {
            AlertDialog(
                onDismissRequest = onDismissMemory,
                title = { Text("Memories") },
                text = { Text(job.message ?: "") },
                confirmButton = {
                    TextButton(onClick = onDismissMemory) { Text("OK") }
                }
            )
        }
    }
}
// =====================================================================
// ChatInputBar.kt  (app/src/main/java/com/haven/chat/ui/chat/)
// WHAT: The rounded message box at the bottom of the chat screen:
//         [ tune icon ] [ Message Haven... ] [ round send / stop button ]
// HOW:  Stateless input bar: the caller (ChatViewModel via ChatScreen)
//       owns and persists the draft text so it survives navigating to
//       Settings or closing the app.
// =====================================================================
package com.haven.chat.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.haven.chat.ui.theme.SendButtonBlue

@Composable
fun ChatInputBar(
    onSend: (String) -> Unit,
    onOptionsClick: () -> Unit,
    modifier: Modifier = Modifier,
    isGenerating: Boolean = false,
    onStop: () -> Unit = {},
    text: String = "",
    onTextChange: (String) -> Unit = {}
) {
    val canSend = text.isNotBlank()

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .clip(RoundedCornerShape(32.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onOptionsClick) {
            Icon(
                imageVector = Icons.Filled.Tune,
                contentDescription = "Options",
                tint = MaterialTheme.colorScheme.onSurface
            )
        }

        TextField(
            value = text,
            onValueChange = onTextChange,
            modifier = Modifier.weight(1f),
            placeholder = {
                Text(
                    text = "Message Haven...",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            maxLines = 5,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                disabledContainerColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                disabledIndicatorColor = Color.Transparent
            )
        )

        FilledIconButton(
            onClick = {
                if (isGenerating) {
                    onStop()
                } else {
                    onSend(text.trim())
                    onTextChange("")
                }
            },
            enabled = isGenerating || canSend,
            modifier = Modifier.size(44.dp),
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = SendButtonBlue,
                contentColor = Color(0xFF062E6F),
                disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant
            )
        ) {
            Icon(
                imageVector = if (isGenerating) Icons.Filled.Stop else Icons.Filled.ArrowUpward,
                contentDescription = if (isGenerating) "Stop" else "Send"
            )
        }
    }
}
package com.hexeditor.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.hexeditor.data.Bookmark

@Composable
fun BookmarksSheet(
    bookmarks: List<Bookmark>,
    onJump: (Long) -> Unit,
    onRemove: (Long) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(16.dp)) {
        Text("Bookmarks", style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.padding(4.dp))
        if (bookmarks.isEmpty()) {
            Text(
                "No bookmarks yet. Long-press the toolbar bookmark icon to add one at the cursor.",
                style = MaterialTheme.typography.bodySmall,
            )
            return@Column
        }
        LazyColumn {
            items(bookmarks, key = { it.offset }) { bm ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = { onJump(bm.offset) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Column(Modifier.fillMaxWidth()) {
                            Text(
                                "0x${bm.offset.toString(16).uppercase()}",
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(bm.label, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    IconButton(onClick = { onRemove(bm.offset) }) {
                        Icon(Icons.Default.Close, "Remove")
                    }
                }
            }
        }
    }
}

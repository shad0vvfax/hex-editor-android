package com.hexeditor.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.hexeditor.data.FileDiff

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DiffSheet(
    title: String,
    summary: FileDiff.Summary?,
    onJump: (Long) -> Unit,
    onClose: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(14.dp)) {
        Row {
            Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = onClose) { Text("Close") }
        }
        Spacer(Modifier.height(8.dp))
        if (summary == null) {
            CircularProgressIndicator()
            return@Column
        }
        Text(
            "${summary.differing} byte${if (summary.differing == 1L) "" else "s"} differ " +
                "over ${summary.regions.size} region${if (summary.regions.size == 1) "" else "s"} " +
                "(sizes ${summary.sizeA} vs ${summary.sizeB})",
            style = MaterialTheme.typography.bodySmall,
        )
        summary.truncatedAt?.let {
            Text(
                "Truncated at 0x${it.toString(16).uppercase()} — more regions exist.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.secondary,
            )
        }
        Spacer(Modifier.height(8.dp))
        HorizontalDivider()
        LazyColumn(Modifier.fillMaxWidth()) {
            items(summary.regions) { r ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .combinedClickable(onClick = { onJump(r.offset) })
                        .padding(vertical = 4.dp, horizontal = 2.dp),
                ) {
                    Text(
                        "0x${r.offset.toString(16).uppercase()}",
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        "${r.length} B",
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                HorizontalDivider()
            }
        }
    }
}

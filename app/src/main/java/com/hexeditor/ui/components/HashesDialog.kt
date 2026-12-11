package com.hexeditor.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.hexeditor.data.Hashes

/**
 * Non-interactive dialog that shows the four common hashes of a range
 * or whole file. [onCopy] is invoked with the same label-to-value pair
 * the row is displaying so the caller can put it on the clipboard.
 */
@Composable
fun HashesDialog(
    title: String,
    result: Hashes.Result?,
    onCopy: (label: String, value: String) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            if (result == null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.width(18.dp).height(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Computing…")
                }
            } else {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    Text(
                        "0x${result.range.first.toString(16).uppercase()}..0x${result.range.last.toString(16).uppercase()}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(8.dp))
                    HashRow("CRC32", result.crc32, onCopy)
                    HashRow("MD5", result.md5, onCopy)
                    HashRow("SHA-1", result.sha1, onCopy)
                    HashRow("SHA-256", result.sha256, onCopy)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
private fun HashRow(label: String, value: String, onCopy: (String, String) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.width(70.dp), style = MaterialTheme.typography.labelMedium)
            TextButton(onClick = { onCopy(label, value) }) { Text("Copy") }
        }
        Text(value, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(6.dp))
    }
}

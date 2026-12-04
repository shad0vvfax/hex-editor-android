package com.hexeditor.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment

@Composable
fun GotoDialog(
    initial: String = "",
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var value by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Go to offset") },
        text = {
            Column {
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    singleLine = true,
                    label = { Text("Offset (hex or 0x…, decimal)") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(value); }) { Text("Go") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun EditByteDialog(
    currentHex: String,
    offset: Long,
    onDismiss: () -> Unit,
    onConfirm: (Byte, advance: Boolean) -> Unit,
) {
    var value by remember { mutableStateOf(currentHex) }
    var advance by remember { mutableStateOf(true) }
    val valid = value.length == 2 && value.all { Character.digit(it, 16) >= 0 }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit byte @ 0x${offset.toString(16).uppercase()}") },
        text = {
            Column {
                OutlinedTextField(
                    value = value,
                    onValueChange = { s ->
                        val filtered = s.filter { Character.digit(it, 16) >= 0 }.take(2).uppercase()
                        value = filtered
                    },
                    singleLine = true,
                    label = { Text("Hex (00..FF)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = advance, onCheckedChange = { advance = it })
                    Text("Advance cursor after edit")
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    val b = Integer.parseInt(value, 16).toByte()
                    onConfirm(b, advance)
                },
            ) { Text("Set") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun FillSelectionDialog(
    selectionSize: Long,
    onDismiss: () -> Unit,
    onFillByte: (Byte) -> Unit,
    onWriteBytes: (ByteArray) -> Unit,
) {
    var mode by remember { mutableStateOf(FillMode.Fill) }
    var value by remember { mutableStateOf("") }

    val cleaned = value.filter { it != ' ' && it != ':' && it != '-' && it != ',' && !it.isWhitespace() }
    val valid = when (mode) {
        FillMode.Fill -> cleaned.length == 2 && cleaned.all { Character.digit(it, 16) >= 0 }
        FillMode.Write -> cleaned.isNotEmpty() && cleaned.length % 2 == 0 &&
            cleaned.all { Character.digit(it, 16) >= 0 }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit $selectionSize byte${if (selectionSize == 1L) "" else "s"}") },
        text = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.FilterChip(
                        selected = mode == FillMode.Fill,
                        onClick = { mode = FillMode.Fill },
                        label = { Text("Fill with byte") },
                    )
                    Spacer(Modifier.width(6.dp))
                    androidx.compose.material3.FilterChip(
                        selected = mode == FillMode.Write,
                        onClick = { mode = FillMode.Write },
                        label = { Text("Write bytes") },
                    )
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = value,
                    onValueChange = { s -> value = s.uppercase() },
                    singleLine = mode == FillMode.Fill,
                    label = {
                        Text(if (mode == FillMode.Fill) "Byte (00..FF)" else "Hex bytes (e.g. DE AD BE EF)")
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (mode == FillMode.Write && selectionSize > 0) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Up to $selectionSize bytes written from the selection start.",
                        style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    val bytes = parseHexBytes(cleaned) ?: return@TextButton
                    if (mode == FillMode.Fill) onFillByte(bytes[0]) else onWriteBytes(bytes)
                },
            ) { Text("Apply") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

enum class FillMode { Fill, Write }

private fun parseHexBytes(cleaned: String): ByteArray? {
    if (cleaned.isEmpty() || cleaned.length % 2 != 0) return null
    val out = ByteArray(cleaned.length / 2)
    var i = 0
    while (i < cleaned.length) {
        val hi = Character.digit(cleaned[i], 16)
        val lo = Character.digit(cleaned[i + 1], 16)
        if (hi < 0 || lo < 0) return null
        out[i / 2] = ((hi shl 4) or lo).toByte()
        i += 2
    }
    return out
}

@Composable
fun BookmarkAddDialog(
    offset: Long,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var value by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Bookmark @ 0x${offset.toString(16).uppercase()}") },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                singleLine = true,
                label = { Text("Label (optional)") },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = { TextButton(onClick = { onConfirm(value) }) { Text("Add") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

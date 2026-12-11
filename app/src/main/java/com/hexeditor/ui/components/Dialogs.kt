package com.hexeditor.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment

@Composable
fun GotoDialog(
    initial: String = "",
    clipboardHint: String? = null,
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
                if (!clipboardHint.isNullOrBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "From clipboard:",
                            style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                            modifier = Modifier.width(110.dp),
                        )
                        TextButton(onClick = { value = clipboardHint }) {
                            Text(clipboardHint, maxLines = 1)
                        }
                    }
                }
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
    initialBytes: ByteArray,
    truncated: Boolean,
    readClipboard: () -> String?,
    onDismiss: () -> Unit,
    onFillByte: (Byte) -> Unit,
    onWriteBytes: (ByteArray) -> Unit,
) {
    val initialHex = remember(initialBytes) {
        initialBytes.joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }
    }
    val initialFirstByte = remember(initialBytes) {
        initialBytes.firstOrNull()?.let { "%02X".format(it.toInt() and 0xFF) } ?: ""
    }
    val initialAscii = remember(initialBytes) {
        buildString(initialBytes.size) {
            for (b in initialBytes) {
                val c = b.toInt() and 0xFF
                append(if (c in 0x20..0x7E) c.toChar() else '.')
            }
        }
    }
    var mode by remember(initialBytes) {
        mutableStateOf(if (initialBytes.isEmpty()) FillMode.Fill else FillMode.Write)
    }
    var fillValue by remember(initialBytes) { mutableStateOf(initialFirstByte) }
    var writeValue by remember(initialBytes) { mutableStateOf(initialHex) }
    var textValue by remember(initialBytes) { mutableStateOf(initialAscii) }

    val value = when (mode) {
        FillMode.Fill -> fillValue
        FillMode.Write -> writeValue
        FillMode.Text -> textValue
    }
    val cleaned = value.filter { it != ' ' && it != ':' && it != '-' && it != ',' && !it.isWhitespace() }
    val valid = when (mode) {
        FillMode.Fill -> cleaned.length == 2 && cleaned.all { Character.digit(it, 16) >= 0 }
        FillMode.Write -> cleaned.isNotEmpty() && cleaned.length % 2 == 0 &&
            cleaned.all { Character.digit(it, 16) >= 0 }
        FillMode.Text -> textValue.isNotEmpty()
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
                        label = { Text("Fill") },
                    )
                    Spacer(Modifier.width(6.dp))
                    androidx.compose.material3.FilterChip(
                        selected = mode == FillMode.Write,
                        onClick = { mode = FillMode.Write },
                        label = { Text("Hex") },
                    )
                    Spacer(Modifier.width(6.dp))
                    androidx.compose.material3.FilterChip(
                        selected = mode == FillMode.Text,
                        onClick = { mode = FillMode.Text },
                        label = { Text("Text") },
                    )
                    Spacer(Modifier.width(6.dp))
                    androidx.compose.material3.TextButton(onClick = {
                        val s = readClipboard()?.trim().orEmpty()
                        if (s.isEmpty()) return@TextButton
                        when (mode) {
                            FillMode.Fill -> fillValue = s.take(2).uppercase()
                            FillMode.Write -> writeValue = s.uppercase()
                            FillMode.Text -> textValue = s
                        }
                    }) { Text("Paste") }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = value,
                    onValueChange = { s ->
                        when (mode) {
                            FillMode.Fill -> fillValue = s.uppercase()
                            FillMode.Write -> writeValue = s.uppercase()
                            FillMode.Text -> textValue = s
                        }
                    },
                    singleLine = mode == FillMode.Fill,
                    maxLines = if (mode == FillMode.Fill) 1 else 6,
                    label = {
                        Text(
                            when (mode) {
                                FillMode.Fill -> "Byte (00..FF)"
                                FillMode.Write -> "Hex bytes (e.g. DE AD BE EF)"
                                FillMode.Text -> "Text (UTF-8)"
                            }
                        )
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (mode != FillMode.Fill && selectionSize > 0) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (truncated)
                            "Prefill shows the first ${initialBytes.size} B of $selectionSize. " +
                                "Bytes you type are written from the selection start."
                        else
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
                    when (mode) {
                        FillMode.Fill -> {
                            val bytes = parseHexBytes(cleaned) ?: return@TextButton
                            onFillByte(bytes[0])
                        }
                        FillMode.Write -> {
                            val bytes = parseHexBytes(cleaned) ?: return@TextButton
                            onWriteBytes(bytes)
                        }
                        FillMode.Text -> {
                            onWriteBytes(textValue.toByteArray(Charsets.UTF_8))
                        }
                    }
                },
            ) { Text("Apply") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

enum class FillMode { Fill, Write, Text }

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

/**
 * Combined app settings: hex font size, bytes-per-row, ASCII column
 * encoding, and light/dark/system theme.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SettingsDialog(
    currentFont: Int,
    minFont: Int,
    maxFont: Int,
    bprChoices: List<Int>,
    currentBpr: Int?,                 // null = Auto
    currentEncoding: com.hexeditor.data.AsciiEncoding,
    currentTheme: com.hexeditor.data.ThemeMode,
    onDismiss: () -> Unit,
    onApply: (
        fontSize: Int,
        bytesPerRow: Int?,
        encoding: com.hexeditor.data.AsciiEncoding,
        theme: com.hexeditor.data.ThemeMode,
    ) -> Unit,
) {
    var fontValue by remember { mutableStateOf(currentFont.toFloat()) }
    var bprValue by remember { mutableStateOf(currentBpr) }
    var encoding by remember { mutableStateOf(currentEncoding) }
    var theme by remember { mutableStateOf(currentTheme) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Settings") },
        text = {
            androidx.compose.foundation.layout.Column(
                Modifier.verticalScrollIfNeeded(),
            ) {
                Text("Hex font size", style = androidx.compose.material3.MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Sample  00 01 02  ABCDEF",
                    style = androidx.compose.material3.MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                        fontSize = fontValue.toInt().sp,
                    ),
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${fontValue.toInt()} sp", modifier = Modifier.width(52.dp))
                    androidx.compose.material3.Slider(
                        value = fontValue,
                        onValueChange = { fontValue = it },
                        valueRange = minFont.toFloat()..maxFont.toFloat(),
                        steps = (maxFont - minFont - 1).coerceAtLeast(0),
                        modifier = Modifier.weight(1f),
                    )
                }

                Spacer(Modifier.height(14.dp))
                Text("Bytes per row", style = androidx.compose.material3.MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(4.dp))
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
                ) {
                    androidx.compose.material3.FilterChip(
                        selected = bprValue == null,
                        onClick = { bprValue = null },
                        label = { Text("Auto") },
                    )
                    for (n in bprChoices) {
                        androidx.compose.material3.FilterChip(
                            selected = bprValue == n,
                            onClick = { bprValue = n },
                            label = { Text(n.toString()) },
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                Text("ASCII column encoding", style = androidx.compose.material3.MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(4.dp))
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
                ) {
                    for (e in com.hexeditor.data.AsciiEncoding.values()) {
                        androidx.compose.material3.FilterChip(
                            selected = encoding == e,
                            onClick = { encoding = e },
                            label = { Text(e.label) },
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                Text("Theme", style = androidx.compose.material3.MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(4.dp))
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
                ) {
                    for (t in com.hexeditor.data.ThemeMode.values()) {
                        androidx.compose.material3.FilterChip(
                            selected = theme == t,
                            onClick = { theme = t },
                            label = { Text(t.label) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onApply(fontValue.toInt(), bprValue, encoding, theme) }) { Text("Apply") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun Modifier.verticalScrollIfNeeded(): Modifier {
    val state = rememberScrollState()
    return this.verticalScroll(state)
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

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
import androidx.compose.ui.unit.sp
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
    initialBytes: ByteArray,
    truncated: Boolean,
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
    // Default to Write mode when we have a prefill (user wants to tweak
    // the existing bytes); Fill mode when the selection is empty.
    // Keyed on the actual prefill so re-opens with a fresh selection
    // always start from the latest bytes rather than a stale draft.
    var mode by remember(initialBytes) {
        mutableStateOf(if (initialBytes.isEmpty()) FillMode.Fill else FillMode.Write)
    }
    // Keep each mode's buffer separate so switching never loses the other one's text.
    var fillValue by remember(initialBytes) { mutableStateOf(initialFirstByte) }
    var writeValue by remember(initialBytes) { mutableStateOf(initialHex) }

    val value = if (mode == FillMode.Fill) fillValue else writeValue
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
                    onValueChange = { s ->
                        val up = s.uppercase()
                        if (mode == FillMode.Fill) fillValue = up else writeValue = up
                    },
                    singleLine = mode == FillMode.Fill,
                    maxLines = if (mode == FillMode.Fill) 1 else 6,
                    label = {
                        Text(if (mode == FillMode.Fill) "Byte (00..FF)" else "Hex bytes (e.g. DE AD BE EF)")
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (mode == FillMode.Write && selectionSize > 0) {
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

/**
 * Combined app settings. For now: hex font size + bytes-per-row.
 * Bytes-per-row "Auto" lets the grid pick the largest row that fits the
 * viewport; a fixed value is honoured even if it needs horizontal scroll.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SettingsDialog(
    currentFont: Int,
    minFont: Int,
    maxFont: Int,
    bprChoices: List<Int>,
    currentBpr: Int?,                 // null = Auto
    onDismiss: () -> Unit,
    onApply: (fontSize: Int, bytesPerRow: Int?) -> Unit,
) {
    var fontValue by remember { mutableStateOf(currentFont.toFloat()) }
    var bprValue by remember { mutableStateOf(currentBpr) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Settings") },
        text = {
            Column {
                Text(
                    "Hex font size",
                    style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
                )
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
                Text(
                    "Bytes per row",
                    style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
                )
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
                Spacer(Modifier.height(4.dp))
                Text(
                    "Fixed rows larger than the screen enable horizontal scroll.",
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onApply(fontValue.toInt(), bprValue) }) { Text("Apply") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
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

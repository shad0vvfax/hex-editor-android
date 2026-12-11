package com.hexeditor.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.hexeditor.data.BitOps

/**
 * Applies a bitwise or structural transform to the current selection.
 * The dialog only collects parameters; the actual edit (and the
 * single-step undo record) is done by the ViewModel.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun BitOpsDialog(
    selectionSize: Long,
    onDismiss: () -> Unit,
    onApply: (BitOps.Kind, key: ByteArray, shift: Int) -> Unit,
) {
    var kind by remember { mutableStateOf(BitOps.Kind.Xor) }
    var keyHex by remember { mutableStateOf("FF") }
    var shift by remember { mutableStateOf("1") }

    val needsKey = kind == BitOps.Kind.Xor || kind == BitOps.Kind.And || kind == BitOps.Kind.Or
    val needsShift = kind == BitOps.Kind.ShiftLeft || kind == BitOps.Kind.ShiftRight
    val keyBytes = remember(keyHex) { parseHex(keyHex) }
    val shiftInt = shift.toIntOrNull() ?: 1
    val valid = when {
        needsKey -> keyBytes != null && keyBytes.isNotEmpty()
        needsShift -> shiftInt in 1..7
        else -> true
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Bitwise / swap on $selectionSize B") },
        text = {
            Column {
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
                ) {
                    chip("XOR", kind == BitOps.Kind.Xor) { kind = BitOps.Kind.Xor }
                    chip("AND", kind == BitOps.Kind.And) { kind = BitOps.Kind.And }
                    chip("OR", kind == BitOps.Kind.Or) { kind = BitOps.Kind.Or }
                    chip("NOT", kind == BitOps.Kind.Not) { kind = BitOps.Kind.Not }
                    chip("≪", kind == BitOps.Kind.ShiftLeft) { kind = BitOps.Kind.ShiftLeft }
                    chip("≫", kind == BitOps.Kind.ShiftRight) { kind = BitOps.Kind.ShiftRight }
                    chip("Reverse", kind == BitOps.Kind.Reverse) { kind = BitOps.Kind.Reverse }
                    chip("Swap 2", kind == BitOps.Kind.SwapU16) { kind = BitOps.Kind.SwapU16 }
                    chip("Swap 4", kind == BitOps.Kind.SwapU32) { kind = BitOps.Kind.SwapU32 }
                    chip("Swap 8", kind == BitOps.Kind.SwapU64) { kind = BitOps.Kind.SwapU64 }
                }
                Spacer(Modifier.height(10.dp))
                if (needsKey) {
                    OutlinedTextField(
                        value = keyHex,
                        onValueChange = { keyHex = it.uppercase() },
                        singleLine = true,
                        label = { Text("Key hex (e.g. 5A, DEADBEEF)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (needsShift) {
                    OutlinedTextField(
                        value = shift,
                        onValueChange = { shift = it.filter { c -> c.isDigit() }.take(1) },
                        singleLine = true,
                        label = { Text("Shift bits (1..7)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Applies in place; one undo step.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = { onApply(kind, keyBytes ?: ByteArray(0), shiftInt) },
            ) { Text("Apply") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun chip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(selected = selected, onClick = onClick, label = { Text(label) })
}

private fun parseHex(input: String): ByteArray? {
    val cleaned = input.filter { !it.isWhitespace() && it != ':' && it != '-' && it != ',' }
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

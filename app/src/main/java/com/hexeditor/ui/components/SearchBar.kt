package com.hexeditor.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.hexeditor.data.Search

enum class SearchMode { Hex, Text }

@Composable
fun SearchBar(
    onClose: () -> Unit,
    onSearch: (bytes: ByteArray, forward: Boolean, caseInsensitive: Boolean) -> Unit,
    onReplaceAll: (needle: ByteArray, replacement: ByteArray, caseInsensitive: Boolean) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var replace by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(SearchMode.Hex) }
    var caseInsensitive by remember { mutableStateOf(false) }
    var showReplace by remember { mutableStateOf(false) }

    fun parse(s: String): ByteArray? = when (mode) {
        SearchMode.Hex -> Search.parseHex(s)
        SearchMode.Text -> s.takeIf { it.isNotEmpty() }?.toByteArray(Charsets.UTF_8)
    }

    Surface(tonalElevation = 2.dp) {
        Column(Modifier.fillMaxWidth().padding(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    label = { Text(if (mode == SearchMode.Hex) "Hex pattern" else "Text") },
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(4.dp))
                IconButton(
                    onClick = { parse(query)?.let { onSearch(it, false, caseInsensitive) } },
                ) { Icon(Icons.Default.ArrowUpward, "Previous") }
                IconButton(
                    onClick = { parse(query)?.let { onSearch(it, true, caseInsensitive) } },
                ) { Icon(Icons.Default.ArrowDownward, "Next") }
                IconButton(onClick = onClose) { Icon(Icons.Default.Close, "Close") }
            }
            if (showReplace) {
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = replace,
                        onValueChange = { replace = it },
                        singleLine = true,
                        label = { Text("Replace with (same length)") },
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(4.dp))
                    androidx.compose.material3.TextButton(onClick = {
                        val n = parse(query) ?: return@TextButton
                        val r = parse(replace) ?: return@TextButton
                        onReplaceAll(n, r, caseInsensitive)
                    }) { Text("All") }
                }
            }
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilterChip(
                    selected = mode == SearchMode.Hex,
                    onClick = { mode = SearchMode.Hex },
                    label = { Text("Hex") },
                )
                Spacer(Modifier.width(6.dp))
                FilterChip(
                    selected = mode == SearchMode.Text,
                    onClick = { mode = SearchMode.Text },
                    label = { Text("Text") },
                )
                Spacer(Modifier.width(12.dp))
                FilterChip(
                    selected = showReplace,
                    onClick = { showReplace = !showReplace },
                    label = { Text("Replace") },
                )
                Spacer(Modifier.width(12.dp))
                if (mode == SearchMode.Text) {
                    Checkbox(checked = caseInsensitive, onCheckedChange = { caseInsensitive = it })
                    Text("Ignore case")
                }
            }
        }
    }
}

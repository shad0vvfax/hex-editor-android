package com.hexeditor.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hexeditor.data.Field

/**
 * Pinned side pane that shows the current file's parsed structure
 * (PNG chunks, ELF headers, PE sections, ZIP entries, …).
 *
 * Tapping a row selects that field's byte range in the hex view.
 */
@Composable
fun StructurePane(
    templateLabel: String?,
    fields: List<Field>,
    busy: Boolean,
    onSelectRange: (Long, Long) -> Unit,
    onReparse: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        tonalElevation = 3.dp,
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Column(Modifier.fillMaxWidth()) {
            // Header bar.
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = templateLabel ?: "Structure",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                if (busy) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "parsing…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onReparse, enabled = templateLabel != null) {
                    Icon(Icons.Default.Refresh, "Re-parse")
                }
                IconButton(onClick = onClose) {
                    Icon(Icons.Default.Close, "Close")
                }
            }

            if (templateLabel == null && !busy) {
                Text(
                    "No template matches this file.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(12.dp),
                )
                return@Column
            }

            // Flatten the tree once, honouring per-node expansion.
            val expanded = remember(fields) { mutableStateMapOf<FieldKey, Boolean>() }
            // Default-expand the first depth so the user sees something.
            remember(fields) {
                fields.forEach { expanded[FieldKey(it.offset, it.size, it.name)] = true }
                true
            }

            val rows = remember(fields, expanded.toMap()) {
                flatten(fields, 0, expanded)
            }

            LazyColumn(
                modifier = Modifier
                    .heightIn(max = 320.dp)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                items(rows, key = { "${it.field.offset}:${it.field.size}:${it.depth}:${it.field.name}" }) { row ->
                    StructureRow(
                        row = row,
                        isExpanded = expanded[row.key] == true,
                        onToggle = {
                            if (row.field.children.isNotEmpty()) {
                                expanded[row.key] = expanded[row.key] != true
                            }
                        },
                        onSelect = {
                            if (row.field.size > 0) {
                                onSelectRange(row.field.offset, row.field.end)
                            }
                        },
                    )
                }
            }
        }
    }
}

private data class FieldKey(val offset: Long, val size: Long, val name: String)
private val Field.key get() = FieldKey(offset, size, name)

private data class FlatRow(val field: Field, val depth: Int) {
    val key get() = field.key
}

private fun flatten(
    fields: List<Field>,
    depth: Int,
    expanded: Map<FieldKey, Boolean>,
): List<FlatRow> {
    val out = ArrayList<FlatRow>(fields.size)
    for (f in fields) {
        out += FlatRow(f, depth)
        if (f.children.isNotEmpty() && expanded[f.key] == true) {
            out += flatten(f.children, depth + 1, expanded)
        }
    }
    return out
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StructureRow(
    row: FlatRow,
    isExpanded: Boolean,
    onToggle: () -> Unit,
    onSelect: () -> Unit,
) {
    val f = row.field
    val hasChildren = f.children.isNotEmpty()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onSelect, onLongClick = onToggle)
            .background(
                if (row.depth == 0) MaterialTheme.colorScheme.surfaceVariant
                else MaterialTheme.colorScheme.surface,
            )
            .padding(
                start = (6 + row.depth * 12).dp,
                end = 8.dp,
                top = 4.dp,
                bottom = 4.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (hasChildren) {
            IconButton(
                onClick = onToggle,
                modifier = Modifier.width(28.dp),
            ) {
                Icon(
                    if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (isExpanded) "Collapse" else "Expand",
                )
            }
        } else {
            Spacer(Modifier.width(28.dp))
        }

        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "0x${f.offset.toString(16).uppercase().padStart(6, '0')}",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    f.name,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = if (row.depth == 0) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (f.value.isNotBlank() || f.note != null) {
                Text(
                    buildString {
                        append(f.value)
                        if (!f.note.isNullOrBlank()) {
                            if (f.value.isNotBlank()) append("  · ")
                            append(f.note)
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (f.size > 0) {
            Text(
                humanSize(f.size),
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun humanSize(n: Long): String = when {
    n < 1024 -> "$n B"
    n < 1024L * 1024 -> "%.1f KB".format(n / 1024.0)
    n < 1024L * 1024 * 1024 -> "%.1f MB".format(n / (1024.0 * 1024))
    else -> "%.2f GB".format(n / (1024.0 * 1024 * 1024))
}

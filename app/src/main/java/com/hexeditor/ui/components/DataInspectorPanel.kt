package com.hexeditor.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.AssistChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hexeditor.data.InspectedValues

/**
 * Pinned inspector that sits below the hex grid. Unlike a modal sheet
 * it doesn't block pointer events in the grid, so you can keep tapping
 * bytes and watch the decoders update live.
 */
@Composable
fun InspectorPane(
    inspected: InspectedValues?,
    onToggleEndian: () -> Unit,
    onClose: () -> Unit,
    maxHeight: Dp = 260.dp,
) {
    Surface(
        tonalElevation = 2.dp,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(Modifier.fillMaxWidth()) {
            HorizontalDivider()
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Data inspector",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onClose) { Icon(Icons.Default.Close, "Close inspector") }
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxHeight)
                    .verticalScroll(rememberScrollState()),
            ) {
                DataInspectorPanel(inspected, onToggleEndian)
            }
        }
    }
}

/** Dense inspector content. Scroll container is managed by its caller. */
@Composable
fun DataInspectorPanel(
    inspected: InspectedValues?,
    onToggleEndian: () -> Unit,
) {
    if (inspected == null) {
        Text("No file open", Modifier.padding(16.dp))
        return
    }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "0x${inspected.offset.toString(16).uppercase()}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontFamily = FontFamily.Monospace,
                )
                if (inspected.selectionSize > 0) {
                    Text(
                        "Selection: ${inspected.selectionSize} byte${if (inspected.selectionSize == 1L) "" else "s"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            AssistChip(
                onClick = onToggleEndian,
                label = { Text(if (inspected.littleEndian) "LE" else "BE") },
                leadingIcon = { Icon(Icons.Default.SwapHoriz, null) },
            )
        }
        Spacer(Modifier.height(4.dp))
        HorizontalDivider()
        Spacer(Modifier.height(6.dp))

        Grid2(
            "binary" to inspected.binary,
            "int8" to inspected.int8,
            "uint8" to inspected.uint8,
            "int16" to inspected.int16,
            "uint16" to inspected.uint16,
            "int32" to inspected.int32,
            "uint32" to inspected.uint32,
            "int64" to inspected.int64,
            "uint64" to inspected.uint64,
            "float32" to inspected.float32,
            "float64" to inspected.float64,
        )
        Spacer(Modifier.height(6.dp))
        HorizontalDivider()
        Spacer(Modifier.height(6.dp))
        LabeledLine("ASCII", inspected.ascii)
        LabeledLine("UTF-8", inspected.utf8)
        LabeledLine("UTF-16", inspected.utf16)

        Spacer(Modifier.height(6.dp))
        HorizontalDivider()
        Spacer(Modifier.height(6.dp))
        LabeledLine("Unix s", inspected.unixEpochSec)
        LabeledLine("Unix ms", inspected.unixEpochMs)
        LabeledLine("FILETIME", inspected.winFiletime)
        LabeledLine("DOS dt", inspected.dosDateTime)
        LabeledLine("Mac s", inspected.macEpochSec)

        Spacer(Modifier.height(6.dp))
        HorizontalDivider()
        Spacer(Modifier.height(6.dp))
        LabeledLine("GUID win", inspected.guidWindows)
        LabeledLine("GUID can", inspected.guidCanonical)

        if (inspected.selectionSize > 0) {
            Spacer(Modifier.height(6.dp))
            HorizontalDivider()
            Spacer(Modifier.height(6.dp))
            LabeledLine("CRC32", inspected.crc32)
            LabeledLine("byte Σ", inspected.byteSum)
        }
    }
}

@Composable
private fun Grid2(vararg pairs: Pair<String, String>) {
    val rows = pairs.toList().chunked(2)
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        for (row in rows) {
            Row(Modifier.fillMaxWidth()) {
                for ((i, pair) in row.withIndex()) {
                    LabeledValue(label = pair.first, value = pair.second, modifier = Modifier.weight(1f))
                    if (i == 0 && row.size > 1) Spacer(Modifier.width(8.dp))
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun LabeledValue(label: String, value: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            modifier = Modifier.width(56.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun LabeledLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
        Text(
            label,
            modifier = Modifier.width(56.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

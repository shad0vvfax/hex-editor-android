package com.hexeditor.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Row
import kotlin.math.ln

/**
 * Byte-frequency histogram. Two chips above the canvas: a log-scale
 * toggle, and an "Ignore 0x00" toggle that rescales the Y axis using
 * only bytes 0x01..0xFF (so a NUL-heavy binary doesn't flatten
 * everything else into a single-pixel floor).
 */
@Composable
fun HistogramDialog(
    title: String,
    counts: IntArray?,
    onDismiss: () -> Unit,
) {
    var log by remember { mutableStateOf(false) }
    var ignoreZero by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                if (counts == null) {
                    CircularProgressIndicator()
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = log,
                            onClick = { log = !log },
                            label = { Text("Log") },
                        )
                        FilterChip(
                            selected = ignoreZero,
                            onClick = { ignoreZero = !ignoreZero },
                            label = { Text("Ignore 0x00") },
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    val total = counts.sum().coerceAtLeast(1)
                    // The bar on the ignored byte can overshoot — we draw it
                    // clipped at the canvas top so you can still see it's
                    // there. `peakAll` keeps the "peak byte" readout honest.
                    val peakAll = counts.max().coerceAtLeast(1)
                    val peakScale = if (ignoreZero)
                        (1 until 256).maxOf { counts[it] }.coerceAtLeast(1)
                    else peakAll
                    val barColor = MaterialTheme.colorScheme.primary
                    val clipColor = MaterialTheme.colorScheme.tertiary
                    val scaleDenom = if (log) ln((peakScale + 1).toDouble()) else peakScale.toDouble()
                    Canvas(Modifier.fillMaxWidth().height(180.dp)) {
                        val w = size.width
                        val h = size.height
                        val bw = w / 256f
                        for (i in 0 until 256) {
                            val raw = counts[i]
                            if (raw <= 0) continue
                            val v = if (log) ln((raw + 1).toDouble()) / scaleDenom
                            else raw.toDouble() / scaleDenom
                            val clipped = v > 1.0
                            val bh = (h * v.coerceAtMost(1.0)).toFloat()
                            drawRect(
                                color = if (clipped) clipColor else barColor,
                                topLeft = Offset(i * bw, h - bh),
                                size = Size(bw.coerceAtLeast(1f), bh),
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "$total bytes, peak byte 0x%02X (%d)".format(
                            counts.indexOf(peakAll), peakAll,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

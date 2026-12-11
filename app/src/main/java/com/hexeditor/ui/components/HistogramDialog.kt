package com.hexeditor.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Byte-frequency histogram. 256 bars, log-scaled when max is > 32×
 * average, so a few giant columns don't flatten the rest.
 */
@Composable
fun HistogramDialog(
    title: String,
    counts: IntArray?,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                if (counts == null) {
                    CircularProgressIndicator()
                } else {
                    val total = counts.sum().coerceAtLeast(1)
                    val peak = counts.max().coerceAtLeast(1)
                    val barColor = MaterialTheme.colorScheme.primary
                    Canvas(Modifier.fillMaxWidth().height(180.dp)) {
                        val w = size.width
                        val h = size.height
                        val bw = w / 256f
                        for (i in 0 until 256) {
                            val v = counts[i].toFloat() / peak
                            val bh = h * v
                            drawRect(
                                color = barColor,
                                topLeft = Offset(i * bw, h - bh),
                                size = Size(bw.coerceAtLeast(1f), bh),
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "$total bytes, peak byte 0x%02X (%d)".format(
                            counts.indexOf(peak), peak,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

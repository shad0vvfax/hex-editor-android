package com.hexeditor.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.collectLatest

private val HEX = "0123456789ABCDEF".toCharArray()

private fun toHexByte(b: Byte): String {
    val v = b.toInt() and 0xFF
    return "${HEX[v ushr 4]}${HEX[v and 0xF]}"
}

private fun toAscii(b: Byte): Char {
    val c = b.toInt() and 0xFF
    return if (c in 0x20..0x7E) c.toChar() else '·'
}

/**
 * Lazy-rendered hex grid. Each row reads its own [bytesPerRow] bytes on
 * composition; LazyColumn recycles composables so only the visible rows
 * perform I/O. Changing [revision] (edits, re-open) invalidates caches.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HexGrid(
    fileSize: Long,
    cursor: Long,
    bytesPerRow: Int,
    revision: Int,
    readRow: suspend (offset: Long, length: Int) -> ByteArray,
    onTapByte: (offset: Long) -> Unit,
    onLongPressByte: (offset: Long) -> Unit,
    onVisibleFirstRow: (Long) -> Unit,
    scrollToOffset: Long?,
    onScrolled: () -> Unit,
) {
    val rowCount = ((fileSize + bytesPerRow - 1) / bytesPerRow).toInt().coerceAtLeast(0)
    val listState = rememberLazyListState()

    LaunchedEffect(scrollToOffset, bytesPerRow) {
        if (scrollToOffset != null) {
            val target = (scrollToOffset / bytesPerRow).toInt()
            listState.scrollToItem(target.coerceAtMost((rowCount - 1).coerceAtLeast(0)))
            onScrolled()
        }
    }

    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex }.collectLatest {
            onVisibleFirstRow(it.toLong() * bytesPerRow)
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
    ) {
        items(count = rowCount, key = { it }) { idx ->
            val fileOffset = idx.toLong() * bytesPerRow
            key(fileOffset, revision) {
                HexRow(
                    fileOffset = fileOffset,
                    bytesPerRow = bytesPerRow,
                    fileSize = fileSize,
                    cursor = cursor,
                    readRow = readRow,
                    onTapByte = onTapByte,
                    onLongPressByte = onLongPressByte,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HexRow(
    fileOffset: Long,
    bytesPerRow: Int,
    fileSize: Long,
    cursor: Long,
    readRow: suspend (offset: Long, length: Int) -> ByteArray,
    onTapByte: (offset: Long) -> Unit,
    onLongPressByte: (offset: Long) -> Unit,
) {
    var data by remember(fileOffset) { mutableStateOf<ByteArray?>(null) }
    LaunchedEffect(fileOffset) {
        data = readRow(fileOffset, bytesPerRow)
    }

    val offsetLabel = fileOffset.toString(16).uppercase().padStart(8, '0')
    val cursorInRow = cursor in fileOffset until (fileOffset + bytesPerRow)
    val rowBg =
        if (cursorInRow) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
        else Color.Transparent

    Row(
        Modifier
            .fillMaxWidth()
            .background(rowBg)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = offsetLabel,
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(10.dp))

        // Hex cells
        Row(verticalAlignment = Alignment.CenterVertically) {
            for (i in 0 until bytesPerRow) {
                val globalOffset = fileOffset + i
                val hasByte = globalOffset < fileSize
                val b = data?.getOrNull(i)
                val display = if (hasByte && b != null) toHexByte(b) else "  "
                val isCursor = hasByte && globalOffset == cursor

                Box(
                    modifier = Modifier
                        .padding(end = if (i == 7) 10.dp else 3.dp)
                        .background(
                            color = if (isCursor) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                            else Color.Transparent,
                            shape = RoundedCornerShape(3.dp),
                        )
                        .combinedClickable(
                            enabled = hasByte,
                            onClick = { onTapByte(globalOffset) },
                            onLongClick = { onLongPressByte(globalOffset) },
                        )
                        .padding(horizontal = 3.dp, vertical = 1.dp),
                ) {
                    Text(
                        text = display,
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = if (isCursor) FontWeight.Bold else FontWeight.Normal,
                        color = if (isCursor) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }

        Spacer(Modifier.width(10.dp))

        // ASCII column
        Row {
            for (i in 0 until bytesPerRow) {
                val globalOffset = fileOffset + i
                val hasByte = globalOffset < fileSize
                val b = data?.getOrNull(i)
                val ch = if (hasByte && b != null) toAscii(b).toString() else " "
                val isCursor = hasByte && globalOffset == cursor
                Box(
                    modifier = Modifier
                        .background(
                            color = if (isCursor) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                            else Color.Transparent,
                        )
                        .combinedClickable(
                            enabled = hasByte,
                            onClick = { onTapByte(globalOffset) },
                            onLongClick = { onLongPressByte(globalOffset) },
                        ),
                ) {
                    Text(
                        text = ch,
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = FontFamily.Monospace,
                        color = if (isCursor) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.secondary,
                    )
                }
            }
        }
    }
}

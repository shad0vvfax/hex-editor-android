package com.hexeditor.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hexeditor.data.ChunkCache
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

private val HEX = "0123456789ABCDEF".toCharArray()

private fun toHexByte(b: Byte): String {
    val v = b.toInt() and 0xFF
    return "${HEX[v ushr 4]}${HEX[v and 0xF]}"
}

private fun toAscii(b: Byte): Char {
    val c = b.toInt() and 0xFF
    return if (c in 0x20..0x7E) c.toChar() else '·'
}

private val MonoStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontSize = 13.sp,
    lineHeight = 15.sp,
)

private const val CHAR_DP = 7.8f
private val ByteCellWidth = (CHAR_DP * 2 + 2).dp
private val AsciiCellWidth = CHAR_DP.dp
private const val GROUP_SIZE = 8

private fun chooseBytesPerRow(availablePx: Float, offsetChars: Int): Int {
    val offsetDp = offsetChars * CHAR_DP + 8f
    val gapBeforeAscii = 8f
    val candidates = intArrayOf(16, 8, 4)
    for (n in candidates) {
        val groups = (n - 1) / GROUP_SIZE
        val needed = offsetDp +
            n * (ByteCellWidth.value + AsciiCellWidth.value) +
            groups * 6f +
            gapBeforeAscii
        if (needed <= availablePx) return n
    }
    return 4
}

/**
 * Lazy-rendered hex grid. Rows read synchronously from [snapshot];
 * [onViewportChanged] fires when the visible range moves so the caller
 * can prefetch a wider cache around it.
 */
@Composable
fun HexGrid(
    fileSize: Long,
    cursor: Long,
    revision: Int,
    cacheVersion: Int,
    cacheSnapshot: () -> ChunkCache.Snapshot,
    onTapByte: (offset: Long) -> Unit,
    onLongPressByte: (offset: Long) -> Unit,
    onBytesPerRowChanged: (Int) -> Unit,
    onViewportChanged: (firstOffset: Long, bytes: Int) -> Unit,
    scrollToOffset: Long?,
    onScrolled: () -> Unit,
) {
    val snap = remember(cacheVersion) { cacheSnapshot() }
    val offsetChars = fileSize.coerceAtLeast(1).toString(16).length.coerceIn(4, 12)

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val widthDp = maxWidth.value
        val bytesPerRow = remember(widthDp, offsetChars) {
            chooseBytesPerRow(widthDp, offsetChars)
        }
        LaunchedEffect(bytesPerRow) { onBytesPerRowChanged(bytesPerRow) }

        val rowCount = ((fileSize + bytesPerRow - 1) / bytesPerRow).toInt().coerceAtLeast(0)
        val listState = rememberLazyListState()

        LaunchedEffect(scrollToOffset, bytesPerRow) {
            if (scrollToOffset != null) {
                val target = (scrollToOffset / bytesPerRow).toInt()
                listState.scrollToItem(target.coerceAtMost((rowCount - 1).coerceAtLeast(0)))
                onScrolled()
            }
        }

        // Prefetch — fires on every change of first-visible row.
        LaunchedEffect(listState, bytesPerRow) {
            snapshotFlow {
                listState.firstVisibleItemIndex to listState.layoutInfo.visibleItemsInfo.size
            }
                .distinctUntilChanged()
                .collectLatest { (first, count) ->
                    val firstOffset = first.toLong() * bytesPerRow
                    val viewportBytes = (count.coerceAtLeast(1) * bytesPerRow)
                    onViewportChanged(firstOffset, viewportBytes)
                }
        }

        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            items(count = rowCount, key = { it }) { idx ->
                val fileOffset = idx.toLong() * bytesPerRow
                HexRow(
                    fileOffset = fileOffset,
                    bytesPerRow = bytesPerRow,
                    offsetChars = offsetChars,
                    fileSize = fileSize,
                    cursor = cursor,
                    snapshot = snap,
                    revision = revision,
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
    offsetChars: Int,
    fileSize: Long,
    cursor: Long,
    snapshot: ChunkCache.Snapshot,
    @Suppress("UNUSED_PARAMETER") revision: Int,
    onTapByte: (offset: Long) -> Unit,
    onLongPressByte: (offset: Long) -> Unit,
) {
    val offsetLabel = fileOffset.toString(16).uppercase().padStart(offsetChars, '0')
    val cursorInRow = cursor in fileOffset until (fileOffset + bytesPerRow)
    val rowBg =
        if (cursorInRow) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        else Color.Transparent

    Row(
        Modifier
            .fillMaxWidth()
            .background(rowBg)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = offsetLabel,
            style = MonoStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(6.dp))

        // Hex cells (sync cache read, no I/O here)
        Row(verticalAlignment = Alignment.CenterVertically) {
            for (i in 0 until bytesPerRow) {
                val globalOffset = fileOffset + i
                val hasByte = globalOffset < fileSize
                val b = if (hasByte) snapshot.byteAt(globalOffset) else null
                val display = if (b != null) toHexByte(b) else if (hasByte) "··" else "  "
                val isCursor = hasByte && globalOffset == cursor

                if (i > 0 && i % GROUP_SIZE == 0) Spacer(Modifier.width(6.dp))

                Box(
                    modifier = Modifier
                        .width(ByteCellWidth)
                        .background(
                            color = if (isCursor) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                            else Color.Transparent,
                            shape = RoundedCornerShape(2.dp),
                        )
                        .combinedClickable(
                            enabled = hasByte,
                            onClick = { onTapByte(globalOffset) },
                            onLongClick = { onLongPressByte(globalOffset) },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = display,
                        style = MonoStyle,
                        fontWeight = if (isCursor) FontWeight.Bold else FontWeight.Normal,
                        color = when {
                            b == null -> MaterialTheme.colorScheme.onSurfaceVariant
                            isCursor -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurface
                        },
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }

        Spacer(Modifier.width(8.dp))

        // ASCII column
        Row {
            for (i in 0 until bytesPerRow) {
                val globalOffset = fileOffset + i
                val hasByte = globalOffset < fileSize
                val b = if (hasByte) snapshot.byteAt(globalOffset) else null
                val ch = if (b != null) toAscii(b).toString() else if (hasByte) "·" else " "
                val isCursor = hasByte && globalOffset == cursor
                Box(
                    modifier = Modifier
                        .width(AsciiCellWidth)
                        .background(
                            color = if (isCursor) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                            else Color.Transparent,
                        )
                        .combinedClickable(
                            enabled = hasByte,
                            onClick = { onTapByte(globalOffset) },
                            onLongClick = { onLongPressByte(globalOffset) },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = ch,
                        style = MonoStyle,
                        color = when {
                            b == null -> MaterialTheme.colorScheme.onSurfaceVariant
                            isCursor -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.secondary
                        },
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

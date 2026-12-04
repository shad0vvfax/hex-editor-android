package com.hexeditor.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hexeditor.data.ChunkCache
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
private val GroupGap = 6.dp

private fun chooseBytesPerRow(availablePx: Float, offsetChars: Int): Int {
    val offsetDp = offsetChars * CHAR_DP + 8f
    val gapBeforeAscii = 8f
    val candidates = intArrayOf(16, 8, 4)
    for (n in candidates) {
        val groups = (n - 1) / GROUP_SIZE
        val needed = offsetDp +
            n * (ByteCellWidth.value + AsciiCellWidth.value) +
            groups * GroupGap.value +
            gapBeforeAscii
        if (needed <= availablePx) return n
    }
    return 4
}

/** Return the byte index inside a hex row for an x-pixel offset. */
private fun hexIndexFromX(x: Float, cellPx: Float, gapPx: Float, n: Int): Int {
    var remaining = x
    for (i in 0 until n) {
        if (i > 0 && i % GROUP_SIZE == 0) {
            if (remaining < gapPx) return (i - 1).coerceAtLeast(0)
            remaining -= gapPx
        }
        if (remaining < cellPx) return i
        remaining -= cellPx
    }
    return n - 1
}

/** Return the byte index inside the ASCII strip for an x-pixel offset. */
private fun asciiIndexFromX(x: Float, cellPx: Float, n: Int): Int {
    val i = (x / cellPx).toInt()
    return i.coerceIn(0, n - 1)
}

/**
 * Lazy-rendered hex grid. Rows read synchronously from a cache snapshot;
 * each row owns at most two pointer-input scopes (hex + ASCII) instead
 * of one per byte, which keeps touch dispatch cheap during fast scroll.
 */
@Composable
fun HexGrid(
    fileSize: Long,
    cursor: Long,
    selectionRange: LongRange?,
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

        val density = LocalDensity.current
        val cellPx = with(density) { ByteCellWidth.toPx() }
        val asciiPx = with(density) { AsciiCellWidth.toPx() }
        val gapPx = with(density) { GroupGap.toPx() }

        val rowCount = ((fileSize + bytesPerRow - 1) / bytesPerRow).toInt().coerceAtLeast(0)
        val listState = rememberLazyListState()

        LaunchedEffect(scrollToOffset, bytesPerRow) {
            if (scrollToOffset != null) {
                val target = (scrollToOffset / bytesPerRow).toInt()
                listState.scrollToItem(target.coerceAtMost((rowCount - 1).coerceAtLeast(0)))
                onScrolled()
            }
        }

        LaunchedEffect(listState, bytesPerRow) {
            snapshotFlow {
                listState.firstVisibleItemIndex to listState.layoutInfo.visibleItemsInfo.size
            }
                .distinctUntilChanged()
                .collect { (first, count) ->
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
                    selectionRange = selectionRange,
                    snapshot = snap,
                    cellPx = cellPx,
                    asciiPx = asciiPx,
                    gapPx = gapPx,
                    onTapByte = onTapByte,
                    onLongPressByte = onLongPressByte,
                )
                // Silence "unused" without rendering it
                @Suppress("UNUSED_EXPRESSION") revision
            }
        }
    }
}

@Composable
private fun HexRow(
    fileOffset: Long,
    bytesPerRow: Int,
    offsetChars: Int,
    fileSize: Long,
    cursor: Long,
    selectionRange: LongRange?,
    snapshot: ChunkCache.Snapshot,
    cellPx: Float,
    asciiPx: Float,
    gapPx: Float,
    onTapByte: (offset: Long) -> Unit,
    onLongPressByte: (offset: Long) -> Unit,
) {
    val offsetLabel = fileOffset.toString(16).uppercase().padStart(offsetChars, '0')
    val rowEnd = fileOffset + bytesPerRow
    val cursorInRow = cursor in fileOffset until rowEnd
    val rowOverlapsSelection =
        selectionRange != null && selectionRange.last >= fileOffset && selectionRange.first < rowEnd
    val rowBg = when {
        cursorInRow -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
        else -> Color.Transparent
    }

    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val selectionTint = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
    val cursorTint = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)

    Row(
        Modifier
            .fillMaxWidth()
            .background(rowBg)
            .padding(horizontal = 6.dp, vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = offsetLabel,
            style = MonoStyle,
            color = onSurfaceVariant,
        )
        Spacer(Modifier.width(6.dp))

        // Hex cells: one pointer-input for the whole strip, not per byte.
        Row(
            modifier = Modifier.pointerInput(bytesPerRow, fileOffset, fileSize, cellPx, gapPx) {
                detectTapGestures(
                    onTap = { pos ->
                        val idx = hexIndexFromX(pos.x, cellPx, gapPx, bytesPerRow)
                        val off = fileOffset + idx
                        if (off < fileSize) onTapByte(off)
                    },
                    onLongPress = { pos ->
                        val idx = hexIndexFromX(pos.x, cellPx, gapPx, bytesPerRow)
                        val off = fileOffset + idx
                        if (off < fileSize) onLongPressByte(off)
                    },
                )
            },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (i in 0 until bytesPerRow) {
                val globalOffset = fileOffset + i
                val hasByte = globalOffset < fileSize
                val b = if (hasByte) snapshot.byteAt(globalOffset) else null
                val display = if (b != null) toHexByte(b) else if (hasByte) "··" else "  "
                val isCursor = hasByte && globalOffset == cursor
                val inSelection =
                    hasByte && rowOverlapsSelection && selectionRange!!.contains(globalOffset)

                if (i > 0 && i % GROUP_SIZE == 0) Spacer(Modifier.width(GroupGap))

                Box(
                    modifier = Modifier
                        .width(ByteCellWidth)
                        .background(
                            color = when {
                                isCursor -> cursorTint
                                inSelection -> selectionTint
                                else -> Color.Transparent
                            },
                            shape = RoundedCornerShape(2.dp),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = display,
                        style = MonoStyle,
                        fontWeight = if (isCursor) FontWeight.Bold else FontWeight.Normal,
                        color = when {
                            b == null -> onSurfaceVariant
                            isCursor -> primary
                            else -> onSurface
                        },
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }

        Spacer(Modifier.width(8.dp))

        // ASCII column: one pointer-input for the whole strip.
        Row(
            modifier = Modifier.pointerInput(bytesPerRow, fileOffset, fileSize, asciiPx) {
                detectTapGestures(
                    onTap = { pos ->
                        val idx = asciiIndexFromX(pos.x, asciiPx, bytesPerRow)
                        val off = fileOffset + idx
                        if (off < fileSize) onTapByte(off)
                    },
                    onLongPress = { pos ->
                        val idx = asciiIndexFromX(pos.x, asciiPx, bytesPerRow)
                        val off = fileOffset + idx
                        if (off < fileSize) onLongPressByte(off)
                    },
                )
            },
        ) {
            for (i in 0 until bytesPerRow) {
                val globalOffset = fileOffset + i
                val hasByte = globalOffset < fileSize
                val b = if (hasByte) snapshot.byteAt(globalOffset) else null
                val ch = if (b != null) toAscii(b).toString() else if (hasByte) "·" else " "
                val isCursor = hasByte && globalOffset == cursor
                val inSelection =
                    hasByte && rowOverlapsSelection && selectionRange!!.contains(globalOffset)
                Box(
                    modifier = Modifier
                        .width(AsciiCellWidth)
                        .background(
                            color = when {
                                isCursor -> cursorTint
                                inSelection -> selectionTint
                                else -> Color.Transparent
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = ch,
                        style = MonoStyle,
                        color = when {
                            b == null -> onSurfaceVariant
                            isCursor -> primary
                            else -> secondary
                        },
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

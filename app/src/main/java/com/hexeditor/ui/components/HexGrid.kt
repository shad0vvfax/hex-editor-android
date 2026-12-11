package com.hexeditor.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hexeditor.data.ChunkCache
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

private val HEX = "0123456789ABCDEF".toCharArray()

private fun toHexByte(b: Byte): String {
    val v = b.toInt() and 0xFF
    return "${HEX[v ushr 4]}${HEX[v and 0xF]}"
}

private fun toAscii(b: Byte): Char {
    val c = b.toInt() and 0xFF
    return if (c in 0x20..0x7E) c.toChar() else '·'
}

private const val GROUP_SIZE = 8

/**
 * [charDp] is one monospaced glyph's width measured at the active font
 * and density. Every length math (hex cell = 3 glyphs, ASCII cell = 1,
 * group gap = 1) is expressed in units of charDp so the layout matches
 * what the text renderer actually draws.
 */
private fun chooseBytesPerRow(availableDp: Float, offsetChars: Int, charDp: Float): Int {
    val candidates = intArrayOf(16, 8, 4)
    for (n in candidates) {
        if (rowContentWidthDp(n, offsetChars, charDp) <= availableDp) return n
    }
    return 4
}

/**
 * Exact width of a fully-populated hex row in dp, incl. row padding.
 * Hex and ASCII cells are both 3 glyphs wide so column i of ASCII
 * sits directly under column i of hex — same per-byte math on both.
 */
private fun rowContentWidthDp(bytesPerRow: Int, offsetChars: Int, charDp: Float): Float {
    val rowPadding = 12f          // horizontal = 6.dp each side
    val offsetDp = offsetChars * charDp + 6f  // offset text + Spacer(6.dp)
    val gapBeforeAscii = 8f
    val cellDp = 3f * charDp
    val groups = (bytesPerRow - 1) / GROUP_SIZE
    // Each strip (hex + ASCII) has the same per-byte width + group-gap pattern.
    val stripDp = bytesPerRow * cellDp + groups * charDp
    return rowPadding + offsetDp + gapBeforeAscii + 2f * stripDp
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
    searchHighlight: LongRange?,
    revision: Int,
    cacheVersion: Int,
    fontSize: Int,
    bytesPerRowOverride: Int?,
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

    val monoStyle = remember(fontSize) {
        TextStyle(
            fontFamily = FontFamily.Monospace,
            fontSize = fontSize.sp,
            lineHeight = (fontSize + 2).sp,
        )
    }

    // Measure the real width of one monospaced glyph at the active style.
    // Everything downstream — bytes-per-row picker, tap-to-byte math —
    // uses this instead of an approximation, so hit-testing lines up
    // with what's actually drawn.
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val charPx = remember(fontSize, density) {
        measurer.measure("0", monoStyle).size.width.toFloat()
    }
    val charDp = with(density) { charPx.toDp().value }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val widthDp = maxWidth.value
        val bytesPerRow = remember(widthDp, offsetChars, charDp, bytesPerRowOverride) {
            bytesPerRowOverride ?: chooseBytesPerRow(widthDp, offsetChars, charDp)
        }
        LaunchedEffect(bytesPerRow) { onBytesPerRowChanged(bytesPerRow) }

        val cellPx = 3f * charPx       // "XX " = 3 glyphs; one ASCII char + 2 spaces = 3 glyphs
        val asciiPx = cellPx           // ASCII column i sits directly under hex column i
        val gapPx = charPx             // extra " " at each group boundary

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

        // If the row's content doesn't fit the viewport (big fonts), the
        // LazyColumn is wrapped in a horizontally scrollable Box and
        // given a fixed row-content width; the vertical scrollbar
        // lives outside that scroll so it stays pinned to the right.
        val scrollbarReserveDp = 28f   // must match HexScrollbar's own width
        val contentViewportDp = (widthDp - scrollbarReserveDp).coerceAtLeast(0f)
        val neededRowDp = rowContentWidthDp(bytesPerRow, offsetChars, charDp)
        val needsHScroll = neededRowDp > contentViewportDp
        val rowWidthDp = if (needsHScroll) neededRowDp else contentViewportDp
        val hScroll = rememberScrollState()

        Row(Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .let { if (needsHScroll) it.horizontalScroll(hScroll) else it },
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.width(rowWidthDp.dp).fillMaxHeight(),
                ) {
                    items(count = rowCount, key = { it }) { idx ->
                        val fileOffset = idx.toLong() * bytesPerRow
                        HexRow(
                            fileOffset = fileOffset,
                            bytesPerRow = bytesPerRow,
                            offsetChars = offsetChars,
                            fileSize = fileSize,
                            cursor = cursor,
                            selectionRange = selectionRange,
                            searchHighlight = searchHighlight,
                            snapshot = snap,
                            monoStyle = monoStyle,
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
            Box(Modifier.width(scrollbarReserveDp.dp).fillMaxHeight()) {
                HexScrollbar(
                    listState = listState,
                    rowCount = rowCount,
                )
            }
        }
    }
}

/**
 * Thin draggable scrollbar overlaid on the right edge of the hex grid.
 * Thumb height is proportional to the visible fraction of the file;
 * tapping or dragging the track jumps to that position. For very large
 * files the thumb never shrinks below 24 dp so it stays grabbable.
 */
@Composable
private fun BoxScope.HexScrollbar(
    listState: LazyListState,
    rowCount: Int,
) {
    if (rowCount <= 0) return
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    var trackHeightPx by remember { mutableStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }

    val visibleCount = listState.layoutInfo.visibleItemsInfo.size.coerceAtLeast(1)
    val firstIdx = listState.firstVisibleItemIndex
    val maxFirst = (rowCount - visibleCount).coerceAtLeast(1)
    val thumbFrac = (visibleCount.toFloat() / rowCount).coerceIn(0.02f, 1f)
    val thumbOffFrac = (firstIdx.toFloat() / maxFirst).coerceIn(0f, 1f)

    val minThumbPx = with(density) { 24.dp.toPx() }
    val thumbHeightPx = (trackHeightPx * thumbFrac).coerceAtLeast(minThumbPx)
    val availableTravel = (trackHeightPx - thumbHeightPx).coerceAtLeast(0f)
    val thumbTopPx = availableTravel * thumbOffFrac

    val trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    val thumbColor = MaterialTheme.colorScheme.primary.copy(
        alpha = if (dragging) 0.85f else 0.55f
    )

    Box(
        modifier = Modifier
            .align(Alignment.CenterEnd)
            .fillMaxHeight()
            .width(28.dp)   // wider tap target
            .onSizeChanged { trackHeightPx = it.height.toFloat() }
            .pointerInput(rowCount, trackHeightPx) {
                if (trackHeightPx <= 0f) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown()
                    dragging = true
                    jumpToY(down.position.y, trackHeightPx, rowCount, listState, scope)
                    down.consume()
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        jumpToY(change.position.y, trackHeightPx, rowCount, listState, scope)
                        change.consume()
                    }
                    dragging = false
                }
            },
    ) {
        // Track (full height, right-aligned).
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .width(8.dp)
                .background(trackColor, RoundedCornerShape(4.dp))
        )
        // Thumb.
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .offset { IntOffset(0, thumbTopPx.roundToInt()) }
                .height(with(density) { thumbHeightPx.toDp() })
                .width(if (dragging) 16.dp else 12.dp)
                .background(thumbColor, RoundedCornerShape(6.dp))
        )
    }
}

private fun jumpToY(
    y: Float,
    trackHeightPx: Float,
    rowCount: Int,
    listState: LazyListState,
    scope: kotlinx.coroutines.CoroutineScope,
) {
    if (trackHeightPx <= 0f || rowCount <= 0) return
    val frac = (y / trackHeightPx).coerceIn(0f, 1f)
    val target = (frac * (rowCount - 1)).toInt().coerceIn(0, rowCount - 1)
    scope.launch { listState.scrollToItem(target) }
}

@Composable
private fun HexRow(
    fileOffset: Long,
    bytesPerRow: Int,
    offsetChars: Int,
    fileSize: Long,
    cursor: Long,
    selectionRange: LongRange?,
    searchHighlight: LongRange?,
    snapshot: ChunkCache.Snapshot,
    monoStyle: TextStyle,
    cellPx: Float,
    asciiPx: Float,
    gapPx: Float,
    onTapByte: (offset: Long) -> Unit,
    onLongPressByte: (offset: Long) -> Unit,
) {
    val offsetLabel = fileOffset.toString(16).uppercase().padStart(offsetChars, '0')
    val rowEnd = fileOffset + bytesPerRow
    val cursorInRow = cursor in fileOffset until rowEnd
    val rowBg = if (cursorInRow)
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
    else Color.Transparent

    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val selectionTint = primary.copy(alpha = 0.25f)
    val cursorTint = primary.copy(alpha = 0.45f)
    val searchTint = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)

    val offsetText = buildAnnotatedString {
        withStyle(SpanStyle(color = onSurfaceVariant)) { append(offsetLabel) }
    }

    // Build the whole hex row as a single AnnotatedString. Each byte is
    // two hex glyphs followed by a space (plus one more space at the
    // group boundary) so the layout aligns with cellPx / gapPx.
    val hexText = buildAnnotatedString {
        for (i in 0 until bytesPerRow) {
            if (i > 0) append(' ')
            if (i > 0 && i % GROUP_SIZE == 0) append(' ')
            val off = fileOffset + i
            val hasByte = off < fileSize
            val b = if (hasByte) snapshot.byteAt(off) else null
            val display = if (b != null) toHexByte(b)
            else if (hasByte) "··"
            else "  "
            val isCursor = hasByte && off == cursor
            val inSel = hasByte && selectionRange != null && off in selectionRange
            val inSrc = hasByte && searchHighlight != null && off in searchHighlight
            val bg = when {
                isCursor -> cursorTint
                inSel -> selectionTint
                inSrc -> searchTint
                else -> Color.Unspecified
            }
            val fg = when {
                b == null -> onSurfaceVariant
                isCursor -> primary
                else -> onSurface
            }
            withStyle(
                SpanStyle(
                    color = fg,
                    background = bg,
                    fontWeight = if (isCursor) FontWeight.Bold else FontWeight.Normal,
                ),
            ) { append(display) }
        }
    }

    // Build ASCII row with the same per-byte spacing as the hex strip so
    // column i of ASCII sits directly under column i of hex. Each byte
    // takes one visible glyph and the two spaces that follow are outside
    // the span, matching how hex uses "XX" + " " for a 3-glyph cell.
    val asciiText = buildAnnotatedString {
        for (i in 0 until bytesPerRow) {
            if (i > 0) append("  ")
            if (i > 0 && i % GROUP_SIZE == 0) append(' ')
            val off = fileOffset + i
            val hasByte = off < fileSize
            val b = if (hasByte) snapshot.byteAt(off) else null
            val ch = if (b != null) toAscii(b).toString()
            else if (hasByte) "·"
            else " "
            val isCursor = hasByte && off == cursor
            val inSel = hasByte && selectionRange != null && off in selectionRange
            val inSrc = hasByte && searchHighlight != null && off in searchHighlight
            val bg = when {
                isCursor -> cursorTint
                inSel -> selectionTint
                inSrc -> searchTint
                else -> Color.Unspecified
            }
            val fg = when {
                b == null -> onSurfaceVariant
                isCursor -> primary
                else -> secondary
            }
            withStyle(SpanStyle(color = fg, background = bg)) { append(ch) }
        }
    }

    Row(
        Modifier
            .fillMaxWidth()
            .background(rowBg)
            .padding(horizontal = 6.dp, vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(text = offsetText, style = monoStyle)
        Spacer(Modifier.width(6.dp))
        BasicText(
            text = hexText,
            style = monoStyle,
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
        )
        Spacer(Modifier.width(8.dp))
        BasicText(
            text = asciiText,
            style = monoStyle,
            modifier = Modifier.pointerInput(bytesPerRow, fileOffset, fileSize, asciiPx, gapPx) {
                detectTapGestures(
                    onTap = { pos ->
                        val idx = hexIndexFromX(pos.x, asciiPx, gapPx, bytesPerRow)
                        val off = fileOffset + idx
                        if (off < fileSize) onTapByte(off)
                    },
                    onLongPress = { pos ->
                        val idx = hexIndexFromX(pos.x, asciiPx, gapPx, bytesPerRow)
                        val off = fileOffset + idx
                        if (off < fileSize) onLongPressByte(off)
                    },
                )
            },
        )
    }
}

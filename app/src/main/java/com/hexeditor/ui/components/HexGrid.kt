package com.hexeditor.ui.components

import androidx.compose.foundation.Canvas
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
import com.hexeditor.data.Overview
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hexeditor.data.AsciiEncoding
import com.hexeditor.data.ByteCharMap
import com.hexeditor.data.ChunkCache
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

private val HEX = "0123456789ABCDEF".toCharArray()

private fun toHexByte(b: Byte): String {
    val v = b.toInt() and 0xFF
    return "${HEX[v ushr 4]}${HEX[v and 0xF]}"
}

private fun toAscii(b: Byte, enc: AsciiEncoding): Char = ByteCharMap.charOf(b, enc)

private const val GROUP_SIZE = 8

/**
 * [charDp] is one monospaced glyph's width measured at the active font
 * and density. Used ONLY for picking bytes-per-row and the total row
 * width in dp; the per-byte tap test uses the real TextLayoutResult.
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
 * sits directly under column i of hex.
 */
private fun rowContentWidthDp(bytesPerRow: Int, offsetChars: Int, charDp: Float): Float {
    val rowPadding = 12f          // horizontal = 6.dp each side
    val offsetDp = offsetChars * charDp + 6f  // offset text + Spacer(6.dp)
    val gapBeforeAscii = 8f
    val cellDp = 3f * charDp
    val groups = (bytesPerRow - 1) / GROUP_SIZE
    // Both strips have identical per-byte width + group-gap pattern.
    val stripDp = bytesPerRow * cellDp + groups * charDp
    return rowPadding + offsetDp + gapBeforeAscii + 2f * stripDp
}

/**
 * Pre-compute char-index → byte-index for a hex row of [n] bytes.
 * Byte visual = "XX" (2 chars) separated by 1 space (plus one extra at
 * every group boundary). Separators map to the byte that precedes them
 * so tapping in a gap still falls to a sensible byte.
 */
private fun buildHexCharToByte(n: Int): IntArray {
    val out = ArrayList<Int>(n * 4)
    for (i in 0 until n) {
        if (i > 0) out.add(i - 1)                       // separator after byte i-1
        if (i > 0 && i % GROUP_SIZE == 0) out.add(i - 1)
        out.add(i)                                      // "X"
        out.add(i)                                      // "X"
    }
    return out.toIntArray()
}

/**
 * Pre-compute char-index → byte-index for an ASCII row of [n] bytes.
 * Byte visual = 1 char, separator = 2 chars (keeps columns aligned
 * with the hex strip), plus 1 extra at each group boundary.
 */
private fun buildAsciiCharToByte(n: Int): IntArray {
    val out = ArrayList<Int>(n * 4)
    for (i in 0 until n) {
        if (i > 0) { out.add(i - 1); out.add(i - 1) }   // 2-char separator
        if (i > 0 && i % GROUP_SIZE == 0) out.add(i - 1)
        out.add(i)                                      // the glyph
    }
    return out.toIntArray()
}

/**
 * Look the tapped byte up through the actual rendered text. Correct
 * regardless of font metrics or sub-pixel rounding, because it asks
 * Compose which character sits under the touch and maps that character
 * back to its byte via the precomputed table.
 */
private fun byteAtPosition(
    layout: TextLayoutResult?,
    mapping: IntArray,
    pos: Offset,
    fallbackByte: Int,
): Int {
    if (layout == null || mapping.isEmpty()) return fallbackByte
    val char = layout.getOffsetForPosition(pos).coerceIn(0, mapping.size - 1)
    return mapping[char]
}

/**
 * Lazy-rendered hex grid. Rows read synchronously from a cache snapshot;
 * each row owns two pointer-input scopes (hex + ASCII) instead of one
 * per byte, which keeps touch dispatch cheap during fast scroll.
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
    asciiEncoding: AsciiEncoding,
    overviewSlots: List<Overview.Slot>,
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

    // charDp is an estimate used for width-fit picks only; tap math
    // bypasses it entirely by reading the real TextLayoutResult.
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

        // char → byte mapping is the same for every row at a given bpr,
        // so compute once and share.
        val hexCharToByte = remember(bytesPerRow) { buildHexCharToByte(bytesPerRow) }
        val asciiCharToByte = remember(bytesPerRow) { buildAsciiCharToByte(bytesPerRow) }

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

        // If the row's content doesn't fit the viewport (big fonts), wrap
        // the LazyColumn in a horizontally scrollable Box and give it a
        // fixed row width; the vertical scrollbar lives outside that
        // scroll so it stays pinned to the right.
        val scrollbarReserveDp = 28f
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
                            hexCharToByte = hexCharToByte,
                            asciiCharToByte = asciiCharToByte,
                            asciiEncoding = asciiEncoding,
                            onTapByte = onTapByte,
                            onLongPressByte = onLongPressByte,
                        )
                        @Suppress("UNUSED_EXPRESSION") revision
                    }
                }
            }
            Box(Modifier.width(scrollbarReserveDp.dp).fillMaxHeight()) {
                HexScrollbar(
                    listState = listState,
                    rowCount = rowCount,
                    overview = overviewSlots,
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
    overview: List<Overview.Slot>,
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
            .width(28.dp)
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
        // Entropy strip sits left of the track; low=cool, high=warm.
        if (overview.isNotEmpty()) {
            Canvas(
                Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxHeight()
                    .width(10.dp),
            ) {
                val h = size.height
                val w = size.width
                val slotH = h / overview.size.coerceAtLeast(1)
                for ((i, s) in overview.withIndex()) {
                    val c = entropyColor(s.entropy)
                    drawRect(
                        color = c,
                        topLeft = androidx.compose.ui.geometry.Offset(0f, i * slotH),
                        size = androidx.compose.ui.geometry.Size(w, slotH.coerceAtLeast(1f)),
                    )
                }
            }
        }
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .width(8.dp)
                .background(trackColor, RoundedCornerShape(4.dp))
        )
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

/** Cool blue (low) → warm red (high), muted so the thumb stays legible. */
private fun entropyColor(e: Float): Color {
    val t = e.coerceIn(0f, 1f)
    val r = (0.25f + 0.65f * t)
    val g = (0.30f + 0.15f * (1f - kotlin.math.abs(t - 0.5f) * 2f))
    val b = (0.65f - 0.55f * t)
    return Color(r, g, b, alpha = 0.55f)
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
    hexCharToByte: IntArray,
    asciiCharToByte: IntArray,
    asciiEncoding: AsciiEncoding,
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

    // Hex strip: each byte = "XX", 1-char separator, extra space at group boundaries.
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

    // ASCII strip: each byte = 1 char, 2-char separator; column i aligns
    // with hex column i so a 3-glyph cell is the tap unit for both strips.
    val asciiText = buildAnnotatedString {
        for (i in 0 until bytesPerRow) {
            if (i > 0) append("  ")
            if (i > 0 && i % GROUP_SIZE == 0) append(' ')
            val off = fileOffset + i
            val hasByte = off < fileSize
            val b = if (hasByte) snapshot.byteAt(off) else null
            val ch = if (b != null) toAscii(b, asciiEncoding).toString()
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

    // Capture each BasicText's layout for pixel-accurate hit testing.
    var hexLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
    var asciiLayout by remember { mutableStateOf<TextLayoutResult?>(null) }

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
            onTextLayout = { hexLayout = it },
            modifier = Modifier.pointerInput(bytesPerRow, fileOffset, fileSize) {
                detectTapGestures(
                    onTap = { pos ->
                        val idx = byteAtPosition(hexLayout, hexCharToByte, pos, bytesPerRow - 1)
                        val off = fileOffset + idx
                        if (off < fileSize) onTapByte(off)
                    },
                    onLongPress = { pos ->
                        val idx = byteAtPosition(hexLayout, hexCharToByte, pos, bytesPerRow - 1)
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
            onTextLayout = { asciiLayout = it },
            modifier = Modifier.pointerInput(bytesPerRow, fileOffset, fileSize) {
                detectTapGestures(
                    onTap = { pos ->
                        val idx = byteAtPosition(asciiLayout, asciiCharToByte, pos, bytesPerRow - 1)
                        val off = fileOffset + idx
                        if (off < fileSize) onTapByte(off)
                    },
                    onLongPress = { pos ->
                        val idx = byteAtPosition(asciiLayout, asciiCharToByte, pos, bytesPerRow - 1)
                        val off = fileOffset + idx
                        if (off < fileSize) onLongPressByte(off)
                    },
                )
            },
        )
    }
}

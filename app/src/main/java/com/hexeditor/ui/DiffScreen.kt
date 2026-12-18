package com.hexeditor.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hexeditor.data.ChunkCache
import com.hexeditor.data.FileDiff
import kotlinx.coroutines.flow.distinctUntilChanged

private val HEX = "0123456789ABCDEF".toCharArray()
private const val GROUP_SIZE = 8

private fun toHexByte(b: Byte): String {
    val v = b.toInt() and 0xFF
    return "${HEX[v ushr 4]}${HEX[v and 0xF]}"
}

/**
 * Side-by-side diff view. One slot = [bytesPerRow] bytes rendered as
 * two stacked hex lines (A above, B below) with differing bytes tinted
 * red (A) and green (B). Fully read-only and detached from the editor's
 * cursor/selection/edit flows.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiffScreen(vm: HexEditorViewModel, onBack: () -> Unit) {
    val summary = vm.diffSummary
    // Back button exits diff mode first; the main screen's BackHandler
    // then takes over and closes the file if back is pressed again.
    BackHandler { onBack() }
    Scaffold(
        topBar = {
            TopAppBar(
                windowInsets = TopAppBarDefaults.windowInsets,
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.Close, "Close diff")
                    }
                },
                title = {
                    Column {
                        Text("Diff", style = MaterialTheme.typography.bodyLarge)
                        if (summary != null) {
                            val tag = if (summary.truncatedAt != null) "+" else ""
                            Text(
                                "${vm.fileName} ↔ ${vm.diffOtherName}  " +
                                    "${summary.regions.size}${tag} changes  " +
                                    "${summary.differing} B",
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                actions = {
                    val onSurface = MaterialTheme.colorScheme.onSurface
                    val btnColors = IconButtonDefaults.iconButtonColors(
                        contentColor = onSurface,
                        disabledContentColor = onSurface.copy(alpha = 0.55f),
                    )
                    IconButton(
                        onClick = { vm.jumpToPrevDiff() },
                        enabled = summary?.regions?.isNotEmpty() == true,
                        colors = btnColors,
                    ) { Icon(Icons.Default.KeyboardArrowUp, "Previous change") }
                    IconButton(
                        onClick = { vm.jumpToNextDiff() },
                        enabled = summary?.regions?.isNotEmpty() == true,
                        colors = btnColors,
                    ) { Icon(Icons.Default.KeyboardArrowDown, "Next change") }
                },
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when {
                vm.diffBusy -> {
                    Column(
                        Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "Comparing…",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                summary == null -> {
                    Text(
                        "No diff loaded.",
                        Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                summary.regions.isEmpty() -> {
                    Column(
                        Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            "Files are identical.",
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
                else -> DiffGrid(vm = vm, summary = summary)
            }
        }
    }
}

@Composable
private fun DiffGrid(vm: HexEditorViewModel, summary: FileDiff.Summary) {
    val maxSize = maxOf(vm.fileSize, vm.diffSizeOther)
    val offsetChars = maxSize.coerceAtLeast(1).toString(16).length.coerceIn(4, 12)
    val fontSize = vm.hexFontSize
    val monoStyle = remember(fontSize) {
        TextStyle(
            fontFamily = FontFamily.Monospace,
            fontSize = fontSize.sp,
            lineHeight = (fontSize + 2).sp,
        )
    }
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val charPx = remember(fontSize, density) {
        measurer.measure("0", monoStyle).size.width.toFloat()
    }
    val charDp = with(density) { charPx.toDp().value }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val widthDp = maxWidth.value
        val bytesPerRow = remember(widthDp, offsetChars, charDp, vm.bytesPerRowOverride) {
            vm.bytesPerRowOverride ?: pickBytesPerRow(widthDp, offsetChars, charDp)
        }
        val rowCount = ((maxSize + bytesPerRow - 1) / bytesPerRow).toInt().coerceAtLeast(0)
        val listState = rememberLazyListState()
        val neededRowDp = rowContentWidthDp(bytesPerRow, offsetChars, charDp)
        val needsHScroll = neededRowDp > widthDp
        val rowWidthDp = if (needsHScroll) neededRowDp else widthDp
        val hScroll = rememberScrollState()

        // Jump requests from the Next/Prev buttons arrive via diffScrollRequest.
        LaunchedEffect(vm.diffScrollRequest, bytesPerRow) {
            val target = vm.diffScrollRequest ?: return@LaunchedEffect
            val rowIdx = (target / bytesPerRow).toInt().coerceAtMost((rowCount - 1).coerceAtLeast(0))
            listState.scrollToItem(rowIdx)
            vm.diffScrollRequest = null
        }

        LaunchedEffect(listState, bytesPerRow) {
            snapshotFlow {
                listState.firstVisibleItemIndex to listState.layoutInfo.visibleItemsInfo.size
            }
                .distinctUntilChanged()
                .collect { (first, count) ->
                    val firstOffset = first.toLong() * bytesPerRow
                    val viewportBytes = count.coerceAtLeast(1) * bytesPerRow
                    vm.ensureCovers(firstOffset, viewportBytes)
                    vm.ensureDiffCovers(firstOffset, viewportBytes)
                }
        }

        val snapA = remember(vm.cacheVersion) { vm.snapshot() }
        val snapB = remember(vm.diffCacheVersionB) { vm.diffSnapshotB() }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .let { if (needsHScroll) it.horizontalScroll(hScroll) else it },
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.width(rowWidthDp.dp).fillMaxHeight(),
            ) {
                items(count = rowCount, key = { it }) { idx ->
                    val fileOffset = idx.toLong() * bytesPerRow
                    val mask = remember(idx, bytesPerRow, summary) {
                        computeRowMask(fileOffset, bytesPerRow, summary.regions)
                    }
                    DiffRow(
                        fileOffset = fileOffset,
                        bytesPerRow = bytesPerRow,
                        offsetChars = offsetChars,
                        sizeA = vm.fileSize,
                        sizeB = vm.diffSizeOther,
                        snapA = snapA,
                        snapB = snapB,
                        diffMask = mask,
                        monoStyle = monoStyle,
                        cursor = vm.cursor,
                        onTap = { off ->
                            vm.cursor = off.coerceIn(0, (maxSize - 1).coerceAtLeast(0))
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun DiffRow(
    fileOffset: Long,
    bytesPerRow: Int,
    offsetChars: Int,
    sizeA: Long,
    sizeB: Long,
    snapA: ChunkCache.Snapshot,
    snapB: ChunkCache.Snapshot,
    diffMask: BooleanArray,
    monoStyle: TextStyle,
    cursor: Long,
    onTap: (Long) -> Unit,
) {
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val cursorInRow = cursor in fileOffset until (fileOffset + bytesPerRow)
    val rowBg = if (cursorInRow)
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
    else Color.Transparent

    // Red for A's changed bytes (removed/original), green for B (added/other).
    val removedBg = Color(0xFFB00020).copy(alpha = 0.35f)
    val addedBg = Color(0xFF2E7D32).copy(alpha = 0.35f)
    val missingFg = onSurfaceVariant.copy(alpha = 0.55f)

    val offsetLabel = fileOffset.toString(16).uppercase().padStart(offsetChars, '0')
    val offsetText = buildAnnotatedString {
        withStyle(SpanStyle(color = onSurfaceVariant)) { append(offsetLabel) }
    }

    val aText = buildHexLine(
        fileOffset, bytesPerRow, sizeA, snapA, diffMask,
        changeBg = removedBg, normalFg = onSurface, missingFg = missingFg,
    )
    val bText = buildHexLine(
        fileOffset, bytesPerRow, sizeB, snapB, diffMask,
        changeBg = addedBg, normalFg = onSurface, missingFg = missingFg,
    )

    Column(
        Modifier
            .fillMaxWidth()
            .background(rowBg)
            .padding(horizontal = 6.dp, vertical = 2.dp)
            .pointerInput(bytesPerRow, fileOffset) {
                detectTapGestures(onTap = { onTap(fileOffset) })
            },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicText(text = offsetText, style = monoStyle)
            Spacer(Modifier.width(6.dp))
            // "A" tag keeps rows distinguishable even without colour vision.
            BasicText(
                text = buildAnnotatedString {
                    withStyle(SpanStyle(color = onSurfaceVariant, fontWeight = FontWeight.Bold)) {
                        append("A ")
                    }
                },
                style = monoStyle,
            )
            BasicText(text = aText, style = monoStyle)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Second line reuses the offset column as blank for alignment.
            BasicText(
                text = buildAnnotatedString {
                    withStyle(SpanStyle(color = Color.Transparent)) { append(offsetLabel) }
                },
                style = monoStyle,
            )
            Spacer(Modifier.width(6.dp))
            BasicText(
                text = buildAnnotatedString {
                    withStyle(SpanStyle(color = onSurfaceVariant, fontWeight = FontWeight.Bold)) {
                        append("B ")
                    }
                },
                style = monoStyle,
            )
            BasicText(text = bText, style = monoStyle)
        }
    }
}

/** Build one coloured hex line for [bytesPerRow] starting at [fileOffset]. */
private fun buildHexLine(
    fileOffset: Long,
    bytesPerRow: Int,
    size: Long,
    snap: ChunkCache.Snapshot,
    diffMask: BooleanArray,
    changeBg: Color,
    normalFg: Color,
    missingFg: Color,
) = buildAnnotatedString {
    for (i in 0 until bytesPerRow) {
        if (i > 0) append(' ')
        if (i > 0 && i % GROUP_SIZE == 0) append(' ')
        val off = fileOffset + i
        val hasByte = off < size
        val b = if (hasByte) snap.byteAt(off) else null
        val display = when {
            b != null -> toHexByte(b)
            hasByte -> "··"
            else -> "--"
        }
        val differs = diffMask[i]
        val bg = if (differs && hasByte) changeBg else Color.Unspecified
        val fg = if (!hasByte) missingFg else normalFg
        withStyle(SpanStyle(color = fg, background = bg)) { append(display) }
    }
}

/** True for every byte index in [fileOffset, fileOffset+bytesPerRow) covered by a Region. */
private fun computeRowMask(
    fileOffset: Long,
    bytesPerRow: Int,
    regions: List<FileDiff.Region>,
): BooleanArray {
    val mask = BooleanArray(bytesPerRow)
    if (regions.isEmpty()) return mask
    val rowEnd = fileOffset + bytesPerRow
    // Binary-search the first region whose end > fileOffset.
    var lo = 0
    var hi = regions.size
    while (lo < hi) {
        val mid = (lo + hi) ushr 1
        if (regions[mid].offset + regions[mid].length <= fileOffset) lo = mid + 1 else hi = mid
    }
    var idx = lo
    while (idx < regions.size && regions[idx].offset < rowEnd) {
        val r = regions[idx]
        val s = maxOf(r.offset, fileOffset)
        val e = minOf(r.offset + r.length, rowEnd)
        var k = s
        while (k < e) {
            mask[(k - fileOffset).toInt()] = true
            k++
        }
        idx++
    }
    return mask
}

private fun pickBytesPerRow(availableDp: Float, offsetChars: Int, charDp: Float): Int {
    for (n in intArrayOf(16, 8, 4)) {
        if (rowContentWidthDp(n, offsetChars, charDp) <= availableDp) return n
    }
    return 4
}

/** Width of one diff row's "offset + A/B tag + hex strip" (no ASCII strip here). */
private fun rowContentWidthDp(bytesPerRow: Int, offsetChars: Int, charDp: Float): Float {
    val rowPadding = 12f
    val offsetDp = offsetChars * charDp + 6f
    val tagDp = 2f * charDp
    val cellDp = 3f * charDp
    val groups = (bytesPerRow - 1) / GROUP_SIZE
    val stripDp = bytesPerRow * cellDp + groups * charDp
    return rowPadding + offsetDp + tagDp + stripDp
}

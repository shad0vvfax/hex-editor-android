package com.hexeditor.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.FindInPage
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.FirstPage
import androidx.compose.material.icons.filled.LastPage
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Redo
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import com.hexeditor.ui.components.BitOpsDialog
import com.hexeditor.ui.components.BookmarkAddDialog
import com.hexeditor.ui.components.BookmarksSheet
import com.hexeditor.ui.components.InspectorPane
import com.hexeditor.ui.components.EditByteDialog
import com.hexeditor.data.Hashes
import com.hexeditor.data.UserPrefs
import com.hexeditor.ui.components.FillSelectionDialog
import com.hexeditor.ui.components.GotoDialog
import com.hexeditor.ui.components.HashesDialog
import com.hexeditor.ui.components.SettingsDialog
import com.hexeditor.ui.components.HexGrid
import com.hexeditor.ui.components.SearchBar
import com.hexeditor.ui.components.SelectionBar
import com.hexeditor.ui.components.StructurePane
import com.hexeditor.ui.components.TemplatesSheet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HexEditorScreen(vm: HexEditorViewModel = viewModel()) {
    val wantDark = when (vm.themeMode) {
        com.hexeditor.data.ThemeMode.LIGHT -> false
        com.hexeditor.data.ThemeMode.DARK -> true
        com.hexeditor.data.ThemeMode.SYSTEM -> androidx.compose.foundation.isSystemInDarkTheme()
    }
    com.hexeditor.ui.theme.HexEditorTheme(darkTheme = wantDark) {
        HexEditorScreenBody(vm)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HexEditorScreenBody(vm: HexEditorViewModel) {
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var showSearch by remember { mutableStateOf(false) }
    var showGoto by remember { mutableStateOf(false) }
    var showEdit by remember { mutableStateOf(false) }
    var showBookmarkAdd by remember { mutableStateOf(false) }
    var showInspector by remember { mutableStateOf(false) }
    var showStructure by remember { mutableStateOf(false) }
    var showBookmarks by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var showFill by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showTemplates by remember { mutableStateOf(false) }
    var showBitOps by remember { mutableStateOf(false) }
    var showHashes by remember { mutableStateOf(false) }
    var hashesResult by remember { mutableStateOf<Hashes.Result?>(null) }
    var hashesTitle by remember { mutableStateOf("") }
    var gotoClipboardHint by remember { mutableStateOf<String?>(null) }
    var showHistogram by remember { mutableStateOf(false) }
    var histogram by remember { mutableStateOf<IntArray?>(null) }
    var histogramTitle by remember { mutableStateOf("") }
    var overview by remember { mutableStateOf<List<com.hexeditor.data.Overview.Slot>>(emptyList()) }
    LaunchedEffect(vm.fileName, vm.revision) {
        overview = if (vm.fileSize > 0) vm.overviewStrip(rows = 128) else emptyList()
    }
    var pendingScroll by remember { mutableStateOf<Long?>(null) }
    var editingCursor by remember { mutableStateOf(0L) }
    var currentHex by remember { mutableStateOf("00") }
    var prefillBytes by remember { mutableStateOf(ByteArray(0)) }
    var prefillTruncated by remember { mutableStateOf(false) }

    val openLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let(vm::open) }

    val saveAsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri -> uri?.let(vm::save) }

    val importTemplateLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let { vm.importUserTemplate(it) } }

    var diffSummary by remember { mutableStateOf<com.hexeditor.data.FileDiff.Summary?>(null) }
    var showDiff by remember { mutableStateOf(false) }
    val diffLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            showDiff = true
            diffSummary = null
            scope.launch {
                diffSummary = vm.diffAgainst(uri)
            }
        }
    }

    val ctx = androidx.compose.ui.platform.LocalContext.current
    fun readClipboardText(): String? {
        val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
            as? android.content.ClipboardManager ?: return null
        val item = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0) ?: return null
        return item.coerceToText(ctx)?.toString()
    }
    fun writeClipboardText(label: String, text: String) {
        val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
            as? android.content.ClipboardManager ?: return
        cm.setPrimaryClip(android.content.ClipData.newPlainText(label, text))
    }

    // Snackbar toasts
    LaunchedEffect(vm.toast) {
        vm.toast?.let {
            snackbar.showSnackbar(it)
            vm.toast = null
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                windowInsets = TopAppBarDefaults.windowInsets,
                title = {
                    Column {
                        Text(
                            vm.fileName.ifBlank { "Hex Editor" },
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (vm.fileSize > 0) {
                            Text(
                                statusLine(vm),
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { openLauncher.launch(arrayOf("*/*")) }) {
                        Icon(Icons.Default.FileOpen, "Open")
                    }
                },
                actions = {
                    val onSurface = MaterialTheme.colorScheme.onSurface
                    // Material 3 defaults the disabled icon colour to a very low
                    // alpha, which is nearly invisible on dark themes. Give it
                    // a floor so disabled toolbar buttons still read as "button".
                    val toolbarColors = IconButtonDefaults.iconButtonColors(
                        contentColor = onSurface,
                        disabledContentColor = onSurface.copy(alpha = 0.55f),
                    )
                    IconButton(
                        onClick = { showSearch = true },
                        enabled = vm.fileSize > 0,
                        colors = toolbarColors,
                    ) { Icon(Icons.Default.FindInPage, "Search") }
                    IconButton(
                        onClick = {
                            // Offer a clipboard-based prefill when it parses
                            // as a plausible offset (hex or decimal number).
                            val cb = readClipboardText()?.trim().orEmpty()
                            gotoClipboardHint = if (looksLikeOffset(cb)) cb else null
                            showGoto = true
                        },
                        enabled = vm.fileSize > 0,
                        colors = toolbarColors,
                    ) { Icon(Icons.Default.Place, "Go to") }
                    IconButton(
                        onClick = { showInspector = !showInspector },
                        enabled = vm.fileSize > 0,
                        colors = IconButtonDefaults.iconButtonColors(
                            contentColor = if (showInspector) MaterialTheme.colorScheme.primary
                            else onSurface,
                            disabledContentColor = onSurface.copy(alpha = 0.55f),
                        ),
                    ) {
                        Icon(Icons.Default.Info, contentDescription = "Data inspector")
                    }
                    IconButton(
                        onClick = { showStructure = !showStructure },
                        enabled = vm.fileSize > 0,
                        colors = IconButtonDefaults.iconButtonColors(
                            contentColor = when {
                                showStructure -> MaterialTheme.colorScheme.primary
                                vm.template != null -> MaterialTheme.colorScheme.tertiary
                                else -> onSurface
                            },
                            disabledContentColor = onSurface.copy(alpha = 0.55f),
                        ),
                    ) {
                        Icon(Icons.Default.AccountTree, contentDescription = "Structure")
                    }
                    IconButton(onClick = { showMenu = true }, colors = toolbarColors) {
                        Icon(Icons.Default.MoreVert, "More")
                    }
                    DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("Edit byte(s) at cursor…") },
                            leadingIcon = { Icon(Icons.Default.Edit, null) },
                            enabled = vm.fileSize > 0,
                            onClick = {
                                showMenu = false
                                if (vm.hasSelection) {
                                    // Multi-byte path: reuse the selection
                                    // edit dialog so the user can retype any
                                    // subrange of what they picked.
                                    scope.launch {
                                        val bytes = vm.readSelectionBytes(maxBytes = 1024)
                                        prefillBytes = bytes
                                        prefillTruncated = vm.selectionSize > bytes.size
                                        showFill = true
                                    }
                                } else {
                                    editingCursor = vm.cursor
                                    scope.launch {
                                        val b = vm.readWindow(vm.cursor, 1)
                                        currentHex = if (b.isNotEmpty())
                                            "%02X".format(b[0].toInt() and 0xFF)
                                        else "00"
                                        showEdit = true
                                    }
                                }
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Start selection at cursor") },
                            leadingIcon = { Icon(Icons.Default.SelectAll, null) },
                            enabled = vm.fileSize > 0,
                            onClick = { vm.startSelection(vm.cursor); showMenu = false },
                        )
                        DropdownMenuItem(
                            text = { Text("Select all") },
                            leadingIcon = { Icon(Icons.Default.SelectAll, null) },
                            enabled = vm.fileSize > 0,
                            onClick = { vm.selectAll(); showMenu = false },
                        )
                        DropdownMenuItem(
                            text = { Text("Jump to start") },
                            leadingIcon = { Icon(Icons.Default.FirstPage, null) },
                            enabled = vm.fileSize > 0,
                            onClick = {
                                vm.moveTo(0L)
                                // Force a scroll even if the cursor was already
                                // at 0 — the LaunchedEffect keyed on cursor
                                // doesn't re-fire without a value change.
                                pendingScroll = 0L
                                showMenu = false
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Jump to end") },
                            leadingIcon = { Icon(Icons.Default.LastPage, null) },
                            enabled = vm.fileSize > 0,
                            onClick = {
                                val end = (vm.fileSize - 1).coerceAtLeast(0)
                                vm.moveTo(end)
                                pendingScroll = end
                                showMenu = false
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Jump to next zero") },
                            enabled = vm.fileSize > 0,
                            onClick = { vm.jumpToNextZero(); showMenu = false },
                        )
                        DropdownMenuItem(
                            text = { Text("Jump to next non-zero") },
                            enabled = vm.fileSize > 0,
                            onClick = { vm.jumpToNextNonZero(); showMenu = false },
                        )
                        DropdownMenuItem(
                            text = { Text("Jump to next edit") },
                            enabled = vm.edits.isDirty,
                            onClick = { vm.jumpToNextEdit(); showMenu = false },
                        )
                        DropdownMenuItem(
                            text = { Text("Jump to previous edit") },
                            enabled = vm.edits.isDirty,
                            onClick = { vm.jumpToPrevEdit(); showMenu = false },
                        )
                        DropdownMenuItem(
                            text = { Text("Undo") },
                            enabled = vm.edits.canUndo,
                            leadingIcon = { Icon(Icons.Default.Undo, null) },
                            onClick = { vm.undo(); showMenu = false },
                        )
                        DropdownMenuItem(
                            text = { Text("Redo") },
                            enabled = vm.edits.canRedo,
                            leadingIcon = { Icon(Icons.Default.Redo, null) },
                            onClick = { vm.redo(); showMenu = false },
                        )
                        DropdownMenuItem(
                            text = { Text("Bookmark at cursor") },
                            leadingIcon = { Icon(Icons.Default.BookmarkAdd, null) },
                            onClick = { showBookmarkAdd = true; showMenu = false },
                            enabled = vm.fileSize > 0,
                        )
                        DropdownMenuItem(
                            text = { Text("Bookmarks…") },
                            leadingIcon = { Icon(Icons.Default.Bookmark, null) },
                            onClick = { showBookmarks = true; showMenu = false },
                        )
                        DropdownMenuItem(
                            text = { Text(if (vm.littleEndian) "Endianness: LE → BE" else "Endianness: BE → LE") },
                            onClick = { vm.toggleEndianness(); showMenu = false },
                        )
                        DropdownMenuItem(
                            text = { Text("Settings…") },
                            leadingIcon = { Icon(Icons.Default.Settings, null) },
                            onClick = { showSettings = true; showMenu = false },
                        )
                        DropdownMenuItem(
                            text = { Text("Templates…") },
                            leadingIcon = { Icon(Icons.Default.AccountTree, null) },
                            onClick = { showTemplates = true; showMenu = false },
                        )
                        DropdownMenuItem(
                            text = { Text("Bitwise / byte swap on selection…") },
                            enabled = vm.hasSelection,
                            onClick = { showBitOps = true; showMenu = false },
                        )
                        DropdownMenuItem(
                            text = { Text(if (vm.hasSelection) "Byte histogram of selection…" else "Byte histogram of file…") },
                            enabled = vm.fileSize > 0,
                            onClick = {
                                showMenu = false
                                histogramTitle = if (vm.hasSelection) "Selection histogram" else "File histogram"
                                histogram = null
                                showHistogram = true
                                scope.launch {
                                    histogram = vm.computeHistogram(vm.selectionRange)
                                }
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(if (vm.hasSelection) "Hashes of selection…" else "Hashes of file…") },
                            enabled = vm.fileSize > 0,
                            onClick = {
                                showMenu = false
                                val label = if (vm.hasSelection) "Selection hashes" else "File hashes"
                                hashesTitle = label
                                hashesResult = null
                                showHashes = true
                                scope.launch {
                                    val r = vm.computeHashes(vm.selectionRange)
                                    hashesResult = r
                                }
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Compare with another file…") },
                            enabled = vm.fileSize > 0,
                            onClick = {
                                showMenu = false
                                diffLauncher.launch(arrayOf("*/*"))
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(if (vm.hasSelection) "Share selection…" else "Share file…") },
                            enabled = vm.fileSize > 0,
                            onClick = {
                                showMenu = false
                                scope.launch {
                                    val intent = vm.buildShareIntent() ?: return@launch
                                    ctx.startActivity(
                                        android.content.Intent.createChooser(intent, "Share")
                                    )
                                }
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Save as…") },
                            leadingIcon = { Icon(Icons.Default.Save, null) },
                            enabled = vm.fileSize > 0,
                            onClick = {
                                saveAsLauncher.launch(vm.fileName)
                                showMenu = false
                            },
                        )
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (showSearch && vm.fileSize > 0) {
                SearchBar(
                    onClose = { showSearch = false },
                    onSearch = { bytes, forward, ci -> vm.search(bytes, forward, ci) },
                    onReplaceAll = { n, r, ci -> vm.replaceAll(n, r, ci) },
                )
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (vm.fileSize == 0L) {
                    EmptyState(
                        recent = vm.recentFiles,
                        onOpen = { openLauncher.launch(arrayOf("*/*")) },
                        onOpenRecent = { r ->
                            runCatching { vm.open(android.net.Uri.parse(r.uri)) }
                        },
                        onClearRecent = { vm.clearRecentFiles() },
                    )
                } else {
                    HexGrid(
                        fileSize = vm.fileSize,
                        cursor = vm.cursor,
                        selectionRange = vm.selectionRange,
                        searchHighlight = vm.searchHighlight,
                        revision = vm.revision,
                        cacheVersion = vm.cacheVersion,
                        fontSize = vm.hexFontSize,
                        bytesPerRowOverride = vm.bytesPerRowOverride,
                        asciiEncoding = vm.asciiEncoding,
                        overviewSlots = overview,
                        cacheSnapshot = { vm.snapshot() },
                        onTapByte = { off ->
                            if (vm.hasSelection) vm.extendSelection(off)
                            else vm.moveTo(off)
                        },
                        onLongPressByte = { off ->
                            // Long-press anchors a new selection at this byte.
                            // From there, taps extend it, or toolbar shortcuts
                            // open the edit dialog.
                            vm.moveTo(off)
                            vm.startSelection(off)
                        },
                        onBytesPerRowChanged = { vm.bytesPerRow = it },
                        onViewportChanged = { first, bytes -> vm.ensureCovers(first, bytes) },
                        scrollToOffset = pendingScroll,
                        onScrolled = { pendingScroll = null },
                    )
                }
            }
            if (showInspector && vm.fileSize > 0) {
                InspectorPane(
                    inspected = vm.inspected,
                    onToggleEndian = vm::toggleEndianness,
                    onClose = { showInspector = false },
                )
            }
            if (showStructure && vm.fileSize > 0) {
                StructurePane(
                    templateLabel = vm.template?.label,
                    fields = vm.templateFields,
                    busy = vm.templateBusy,
                    onSelectRange = { start, end ->
                        vm.selectRange(start, end)
                        // Also force a scroll — vm.moveTo inside selectRange
                        // is a no-op when the cursor already sits on `start`,
                        // which would leave the view stationary even though
                        // the tap chose a new field.
                        pendingScroll = start
                    },
                    onReparse = { vm.reparseTemplate() },
                    onClose = { showStructure = false },
                )
            }
            vm.selectionRange?.let { range ->
                SelectionBar(
                    size = vm.selectionSize,
                    startOffset = range.first,
                    endOffset = range.last,
                    onEdit = {
                        scope.launch {
                            val bytes = vm.readSelectionBytes(maxBytes = 1024)
                            prefillBytes = bytes
                            prefillTruncated = vm.selectionSize > bytes.size
                            showFill = true
                        }
                    },
                    onCopy = { vm.copySelectionAsHex() },
                    onSelectAll = { vm.selectAll() },
                    onClear = { vm.clearSelection() },
                )
            }
        }
    }

    // Auto-scroll to cursor when it changes outside the visible region.
    LaunchedEffect(vm.cursor, vm.revision) {
        pendingScroll = vm.cursor
    }

    if (showGoto) {
        GotoDialog(
            clipboardHint = gotoClipboardHint,
            onDismiss = { showGoto = false },
            onConfirm = { input ->
                if (vm.gotoOffset(input)) showGoto = false
            },
        )
    }
    if (showEdit) {
        EditByteDialog(
            currentHex = currentHex,
            offset = editingCursor,
            onDismiss = { showEdit = false },
            onConfirm = { b, advance ->
                // Edit by explicit offset — passing the cursor would race
                // with the cursor-advance below and write to the wrong byte.
                vm.editByteAt(editingCursor, b)
                vm.moveTo(if (advance && editingCursor + 1 < vm.fileSize) editingCursor + 1 else editingCursor)
                showEdit = false
            },
        )
    }
    if (showFill && vm.hasSelection) {
        FillSelectionDialog(
            selectionSize = vm.selectionSize,
            initialBytes = prefillBytes,
            truncated = prefillTruncated,
            readClipboard = { readClipboardText() },
            onDismiss = { showFill = false },
            onFillByte = { b -> vm.fillSelection(b); showFill = false },
            onWriteBytes = { bytes -> vm.writeBytesIntoSelection(bytes); showFill = false },
        )
    }
    if (showBitOps && vm.hasSelection) {
        BitOpsDialog(
            selectionSize = vm.selectionSize,
            onDismiss = { showBitOps = false },
            onApply = { kind, key, shift ->
                vm.bitOpOnSelection(kind, key, shift)
                showBitOps = false
            },
        )
    }
    if (showHashes) {
        HashesDialog(
            title = hashesTitle,
            result = hashesResult,
            onCopy = { label, value -> writeClipboardText(label, value) },
            onDismiss = { showHashes = false; hashesResult = null },
        )
    }
    if (showHistogram) {
        com.hexeditor.ui.components.HistogramDialog(
            title = histogramTitle,
            counts = histogram,
            onDismiss = { showHistogram = false; histogram = null },
        )
    }
    if (showSettings) {
        SettingsDialog(
            currentFont = vm.hexFontSize,
            minFont = UserPrefs.MIN_FONT,
            maxFont = UserPrefs.MAX_FONT,
            bprChoices = UserPrefs.BPR_CHOICES,
            currentBpr = vm.bytesPerRowOverride,
            currentEncoding = vm.asciiEncoding,
            currentTheme = vm.themeMode,
            onDismiss = { showSettings = false },
            onApply = { fontSize, bpr, enc, theme ->
                vm.changeHexFontSize(fontSize)
                vm.changeBytesPerRowOverride(bpr)
                vm.changeAsciiEncoding(enc)
                vm.changeThemeMode(theme)
                showSettings = false
            },
        )
    }
    if (showBookmarkAdd) {
        BookmarkAddDialog(
            offset = vm.cursor,
            onDismiss = { showBookmarkAdd = false },
            onConfirm = { label ->
                vm.addBookmarkAtCursor(label)
                showBookmarkAdd = false
            },
        )
    }
    // (inspector is rendered inline as a pinned pane; see the Column above)
    if (showBookmarks) {
        val sheetState = rememberModalBottomSheetState()
        // Reading bookmarksVersion here forces a recompose on add/remove
        // so the sheet reflects the live list.
        val items = remember(vm.bookmarksVersion) { vm.bookmarks.items }
        ModalBottomSheet(
            onDismissRequest = { showBookmarks = false },
            sheetState = sheetState,
        ) {
            BookmarksSheet(
                bookmarks = items,
                onJump = {
                    vm.moveTo(it)
                    showBookmarks = false
                },
                onRemove = { vm.bookmarks.remove(it) },
            )
        }
    }
    if (showTemplates) {
        val sheetState = rememberModalBottomSheetState()
        ModalBottomSheet(
            onDismissRequest = { showTemplates = false },
            sheetState = sheetState,
        ) {
            TemplatesSheet(
                activeTemplateId = vm.template?.id,
                userTemplates = vm.userTemplates,
                onImportTemplate = { importTemplateLauncher.launch(arrayOf("*/*")) },
            )
        }
    }
    if (showDiff) {
        val sheetState = rememberModalBottomSheetState()
        ModalBottomSheet(
            onDismissRequest = { showDiff = false },
            sheetState = sheetState,
        ) {
            com.hexeditor.ui.components.DiffSheet(
                title = "Diff vs. other file",
                summary = diffSummary,
                onJump = { off -> vm.moveTo(off); pendingScroll = off; showDiff = false },
                onClose = { showDiff = false },
            )
        }
    }
}

private fun looksLikeOffset(s: String): Boolean {
    val t = s.trim()
    if (t.isEmpty() || t.length > 20) return false
    val hex = if (t.startsWith("0x", ignoreCase = true)) t.drop(2) else t
    return hex.isNotEmpty() && hex.all { Character.digit(it, 16) >= 0 }
}

private fun statusLine(vm: HexEditorViewModel): String {
    val size = vm.fileSize
    val cur = vm.cursor
    val dirty = if (vm.dirty) "● " else ""
    val ro = if (!vm.writable) " RO" else ""
    return "${dirty}0x${cur.toString(16).uppercase()} / 0x${size.toString(16).uppercase()}  ${humanSize(size)}$ro"
}

private fun humanSize(n: Long): String = when {
    n < 1024 -> "$n B"
    n < 1024L * 1024 -> "%.1f KB".format(n / 1024.0)
    n < 1024L * 1024 * 1024 -> "%.1f MB".format(n / (1024.0 * 1024))
    else -> "%.2f GB".format(n / (1024.0 * 1024 * 1024))
}

@Composable
private fun EmptyState(
    recent: List<com.hexeditor.data.RecentFile>,
    onOpen: () -> Unit,
    onOpenRecent: (com.hexeditor.data.RecentFile) -> Unit,
    onClearRecent: () -> Unit,
) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Top,
        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.padding(16.dp))
        Text("Hex Editor", style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.padding(4.dp))
        Text(
            "Open a file to start.",
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(Modifier.padding(8.dp))
        IconButton(onClick = onOpen) {
            Icon(Icons.Default.FileOpen, "Open file")
        }
        if (recent.isNotEmpty()) {
            Spacer(Modifier.padding(16.dp))
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text("Recent", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                androidx.compose.material3.TextButton(onClick = onClearRecent) { Text("Clear") }
            }
            Spacer(Modifier.padding(4.dp))
            Column(Modifier.fillMaxWidth()) {
                for (r in recent) {
                    androidx.compose.material3.TextButton(
                        onClick = { onOpenRecent(r) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(r.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
        }
    }
}

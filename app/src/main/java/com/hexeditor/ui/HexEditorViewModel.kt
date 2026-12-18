package com.hexeditor.ui

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hexeditor.data.AsciiEncoding
import com.hexeditor.data.BitOps
import com.hexeditor.data.Bookmarks
import com.hexeditor.data.BookmarksStore
import com.hexeditor.data.ChunkCache
import com.hexeditor.data.DataInspector
import com.hexeditor.data.EditBuffer
import com.hexeditor.data.Field
import com.hexeditor.data.FileDiff
import com.hexeditor.data.FileTemplate
import com.hexeditor.data.Hashes
import com.hexeditor.data.HexFile
import com.hexeditor.data.InspectedValues
import com.hexeditor.data.Overview
import com.hexeditor.data.RecentFile
import com.hexeditor.data.Search
import com.hexeditor.data.Templates
import com.hexeditor.data.ThemeMode
import com.hexeditor.data.UserPrefs
import com.hexeditor.data.UserTemplates
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class HexEditorViewModel(app: Application) : AndroidViewModel(app) {

    private var file: HexFile? = null
    val edits = EditBuffer()
    val bookmarks = Bookmarks()

    private var currentUri: String? = null

    var userTemplates by mutableStateOf<List<UserTemplates.Loaded>>(emptyList())
        private set

    fun reloadUserTemplates() {
        val loaded = UserTemplates.loadAll(getApplication())
        userTemplates = loaded
        Templates.user = loaded.map { it.template }
    }

    fun importUserTemplate(uri: Uri): Boolean {
        return try {
            val resolver = getApplication<Application>().contentResolver
            val name = resolver.query(uri, null, null, null, null)?.use { c ->
                val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
            } ?: uri.lastPathSegment ?: "template.hxt"
            val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: return false
            UserTemplates.install(getApplication(), name, bytes)
            reloadUserTemplates()
            toast = "Installed template: $name"
            true
        } catch (t: Throwable) {
            toast = "Import failed: ${t.message}"
            false
        }
    }

    var fileName by mutableStateOf("")
        private set
    var fileSize by mutableStateOf(0L)
        private set
    var writable by mutableStateOf(false)
        private set
    var cursor by mutableStateOf(0L)
    var dirty by mutableStateOf(false)
        private set
    var bytesPerRow by mutableStateOf(16)
    var littleEndian by mutableStateOf(true)
    var busy by mutableStateOf(false)
        private set
    var toast by mutableStateOf<String?>(null)
    var inspected by mutableStateOf<InspectedValues?>(null)
        private set

    /** Auto-detected binary template (PNG/ELF/PE/ZIP/…) for the open file. */
    var template by mutableStateOf<FileTemplate?>(null)
        private set
    var templateFields by mutableStateOf<List<Field>>(emptyList())
        private set
    var templateBusy by mutableStateOf(false)
        private set
    private var templateJob: Job? = null

    var selectionAnchor by mutableStateOf<Long?>(null)
        private set
    var selectionEnd by mutableStateOf<Long?>(null)
        private set

    /** Highlighted range of the most recent search hit, cleared on new
     *  file, tap, or a fresh selection. */
    var searchHighlight by mutableStateOf<LongRange?>(null)
        private set

    val hasSelection: Boolean get() = selectionAnchor != null && selectionEnd != null

    val selectionRange: LongRange?
        get() {
            val a = selectionAnchor ?: return null
            val b = selectionEnd ?: return null
            return if (a <= b) a..b else b..a
        }

    val selectionSize: Long
        get() = selectionRange?.let { it.last - it.first + 1 } ?: 0L

    /** Reactive revision — bumped whenever file content or edits change. */
    var revision by mutableStateOf(0)
        private set

    /** Reactive version of the byte cache; changes make rows recompose. */
    var cacheVersion by mutableStateOf(0)
        private set

    private val cache = ChunkCache()
    private var cacheFillJob: Job? = null
    private var pendingFillStart = -1L
    private val chunkBytes = 512 * 1024

    private val prefs = UserPrefs(app)
    private val bookmarksStore = BookmarksStore(app)
    /** Bumped whenever the bookmarks list changes, so UI recomposes. */
    var bookmarksVersion by mutableStateOf(0)
        private set
    var hexFontSize by mutableStateOf(prefs.hexFontSize)
        private set

    /** User-chosen bytes-per-row, or null for auto-fit. */
    var bytesPerRowOverride by mutableStateOf(prefs.bytesPerRowOverride)
        private set

    fun changeHexFontSize(v: Int) {
        val clamped = v.coerceIn(UserPrefs.MIN_FONT, UserPrefs.MAX_FONT)
        hexFontSize = clamped
        prefs.hexFontSize = clamped
    }

    fun changeBytesPerRowOverride(v: Int?) {
        val sanitized = if (v != null && v in UserPrefs.BPR_CHOICES) v else null
        bytesPerRowOverride = sanitized
        prefs.bytesPerRowOverride = sanitized
    }

    var asciiEncoding by mutableStateOf(prefs.asciiEncoding)
        private set

    fun changeAsciiEncoding(e: AsciiEncoding) {
        asciiEncoding = e
        prefs.asciiEncoding = e
    }

    var themeMode by mutableStateOf(prefs.themeMode)
        private set

    fun changeThemeMode(m: ThemeMode) {
        themeMode = m
        prefs.themeMode = m
    }

    var recentFiles by mutableStateOf(prefs.recentFiles)
        private set

    fun clearRecentFiles() {
        prefs.clearRecent()
        recentFiles = emptyList()
    }

    private fun recordRecent(uri: Uri, name: String) {
        prefs.pushRecent(uri.toString(), name)
        recentFiles = prefs.recentFiles
    }

    /** Read the selection as merged bytes (up to [maxBytes]) on IO. */
    suspend fun readSelectionBytes(maxBytes: Int = 1024): ByteArray {
        val f = file ?: return ByteArray(0)
        val range = selectionRange ?: return ByteArray(0)
        val length = minOf((range.last - range.first + 1).toInt(), maxBytes)
        return withContext(Dispatchers.IO) {
            val data = f.read(range.first, length)
            edits.applyTo(data, range.first)
            data
        }
    }

    private var inspectJob: Job? = null

    fun snapshot(): ChunkCache.Snapshot = cache.snapshot()

    fun open(uri: Uri) = viewModelScope.launch {
        busy = true
        try {
            withContext(Dispatchers.IO) {
                try { file?.close() } catch (_: Throwable) {}
                file = HexFile.open(getApplication<Application>().contentResolver, uri)
            }
            file?.let {
                fileName = it.displayName
                fileSize = it.size
                writable = it.writable
                cursor = 0L
                edits.clearDirty()
                // Load this URI's persisted bookmarks (bypass the
                // onChanged callback so we don't immediately resave).
                val cb = bookmarks.onChanged
                bookmarks.onChanged = null
                bookmarks.replaceAll(bookmarksStore.load(uri.toString()))
                bookmarks.onChanged = cb
                currentUri = uri.toString()
                bookmarksVersion++
                dirty = false
                revision++
                selectionAnchor = null
                selectionEnd = null
                searchHighlight = null
                cache.invalidate()
                cacheVersion = cache.version
                ensureCovers(0L, chunkBytes)
                refreshInspector()
                detectTemplate()
                try {
                    getApplication<Application>().contentResolver
                        .takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                } catch (_: Throwable) { }
                recordRecent(uri, it.displayName)
            }
        } catch (t: Throwable) {
            toast = "Failed to open: ${t.message}"
        } finally {
            busy = false
        }
    }

    /**
     * Close the open file and return to the empty state. Used by the
     * system back button so a back press doesn't exit the whole app.
     */
    fun closeFile() {
        if (diffMode) exitDiff()
        cacheFillJob?.cancel(); cacheFillJob = null
        templateJob?.cancel(); templateJob = null
        inspectJob?.cancel(); inspectJob = null
        try { file?.close() } catch (_: Throwable) {}
        file = null
        // Skip the save-on-change round-trip while we tear the list down.
        val cb = bookmarks.onChanged
        bookmarks.onChanged = null
        bookmarks.replaceAll(emptyList())
        bookmarks.onChanged = cb
        currentUri = null
        edits.clearDirty()
        cache.invalidate()
        fileName = ""
        fileSize = 0L
        writable = false
        cursor = 0L
        dirty = false
        selectionAnchor = null
        selectionEnd = null
        searchHighlight = null
        inspected = null
        template = null
        templateFields = emptyList()
        templateBusy = false
        revision++
        cacheVersion = cache.version
        bookmarksVersion++
        pendingFillStart = -1L
    }

    /** Blocking read of a window. Call off the main thread. Used by edit/save paths. */
    suspend fun readWindow(offset: Long, length: Int): ByteArray = withContext(Dispatchers.IO) {
        val f = file ?: return@withContext ByteArray(0)
        val data = f.read(offset, length)
        edits.applyTo(data, offset)
        data
    }

    /**
     * Make sure the cache covers the given viewport, prefetching one chunk
     * around it. Rows then read from the cache synchronously — no disk I/O
     * per scroll frame.
     */
    fun ensureCovers(viewportStart: Long, viewportBytes: Int) {
        val f = file ?: return
        val total = fileSize
        if (total == 0L) return
        val halfMargin = chunkBytes / 4
        val snap = cache.snapshot()
        val wantedStart = (viewportStart - halfMargin).coerceAtLeast(0)
        val wantedEnd = (viewportStart + viewportBytes + halfMargin).coerceAtMost(total)
        // Already covered?
        val probe = snap.byteAt(viewportStart.coerceIn(0, total - 1))
        if (probe != null && wantedStart >= snap.start && wantedEnd <= snap.end) return
        val desiredStart = (viewportStart - chunkBytes / 2).coerceIn(0, (total - 1).coerceAtLeast(0))
        val desiredLen = chunkBytes.toLong().coerceAtMost(total - desiredStart).toInt()
        if (cacheFillJob?.isActive == true && abs(pendingFillStart - desiredStart) < chunkBytes / 4) {
            return // a close-enough fill is already in flight
        }
        cacheFillJob?.cancel()
        pendingFillStart = desiredStart
        cacheFillJob = viewModelScope.launch(Dispatchers.IO) {
            val data = f.read(desiredStart, desiredLen)
            edits.applyTo(data, desiredStart)
            cache.fill(desiredStart, data)
            withContext(Dispatchers.Main) { cacheVersion = cache.version }
        }
    }

    fun moveTo(offset: Long) {
        if (fileSize == 0L) return
        cursor = offset.coerceIn(0, (fileSize - 1).coerceAtLeast(0))
        // A manual tap/goto implicitly dismisses a stale search highlight
        // unless the tap lands inside it (so the user can still see where
        // the match is after viewing the inspector, etc.).
        val hit = searchHighlight
        if (hit != null && cursor !in hit) searchHighlight = null
        refreshInspector()
    }

    fun moveCursor(delta: Long) = moveTo(cursor + delta)

    /**
     * Edit a single byte at the given offset. Taking the offset explicitly
     * avoids a race where the caller advances the cursor after kicking off
     * the edit, which would otherwise make the IO read pick up the new
     * cursor and write to the wrong byte.
     */
    fun editByteAt(offset: Long, newByte: Byte) = viewModelScope.launch {
        val f = file ?: return@launch
        if (offset < 0 || offset >= fileSize) return@launch
        val original = withContext(Dispatchers.IO) {
            val raw = f.read(offset, 1)
            if (raw.isNotEmpty()) raw[0] else newByte
        }
        edits.set(offset, newByte, original)
        dirty = edits.isDirty
        revision++
        if (cache.patchByte(offset, newByte)) cacheVersion = cache.version
        refreshInspector()
    }

    fun undo() {
        val change = edits.undo() ?: return
        dirty = edits.isDirty
        revision++
        var patched = false
        for (op in change.ops) if (cache.patchByte(op.offset, op.from)) patched = true
        if (patched) cacheVersion = cache.version
        refreshInspector()
    }

    fun redo() {
        val change = edits.redo() ?: return
        dirty = edits.isDirty
        revision++
        var patched = false
        for (op in change.ops) if (cache.patchByte(op.offset, op.to)) patched = true
        if (patched) cacheVersion = cache.version
        refreshInspector()
    }

    // ---------------- selection ----------------

    fun startSelection(at: Long) {
        selectionAnchor = at.coerceIn(0, (fileSize - 1).coerceAtLeast(0))
        selectionEnd = selectionAnchor
        searchHighlight = null
        refreshInspector()
    }

    fun extendSelection(to: Long) {
        if (selectionAnchor == null) selectionAnchor = to
        selectionEnd = to.coerceIn(0, (fileSize - 1).coerceAtLeast(0))
        refreshInspector()
    }

    fun clearSelection() {
        selectionAnchor = null
        selectionEnd = null
        refreshInspector()
    }

    fun selectAll() {
        if (fileSize == 0L) return
        selectionAnchor = 0L
        selectionEnd = fileSize - 1
        refreshInspector()
    }

    /** Set the selection to an explicit offset range (used by the structure pane). */
    fun selectRange(start: Long, endInclusive: Long) {
        if (fileSize == 0L) return
        val lo = start.coerceIn(0, fileSize - 1)
        val hi = endInclusive.coerceIn(0, fileSize - 1)
        selectionAnchor = lo
        selectionEnd = hi
        searchHighlight = null
        cursor = lo
        refreshInspector()
    }

    // ---------------- templates ----------------

    private fun detectTemplate() {
        templateJob?.cancel()
        template = null
        templateFields = emptyList()
        templateBusy = true
        val f = file ?: run { templateBusy = false; return }
        templateJob = viewModelScope.launch {
            try {
                val t = Templates.detect(f) ?: run {
                    templateBusy = false
                    return@launch
                }
                template = t
                templateFields = withContext(Dispatchers.Default) { t.parse(f, edits) }
            } catch (t: Throwable) {
                toast = "Template parse failed: ${t.message}"
                templateFields = emptyList()
            } finally {
                templateBusy = false
            }
        }
    }

    /** Re-run the active template parser against the current file + edits. */
    fun reparseTemplate() {
        val t = template ?: return detectTemplate()
        val f = file ?: return
        templateJob?.cancel()
        templateBusy = true
        templateJob = viewModelScope.launch {
            try {
                templateFields = withContext(Dispatchers.Default) { t.parse(f, edits) }
            } catch (err: Throwable) {
                toast = "Template parse failed: ${err.message}"
            } finally {
                templateBusy = false
            }
        }
    }

    /** Fill the current selection (or do nothing if empty) with [b]. */
    fun fillSelection(b: Byte) = viewModelScope.launch {
        val range = selectionRange ?: return@launch
        val f = file ?: return@launch
        val length = (range.last - range.first + 1).toInt()
        val originals = withContext(Dispatchers.IO) { f.read(range.first, length) }
        val triples = ArrayList<Triple<Long, Byte, Byte>>(length)
        for (i in 0 until originals.size) {
            triples.add(Triple(range.first + i, b, originals[i]))
        }
        val change = edits.setBatch(triples)
        dirty = edits.isDirty
        revision++
        if (change != null) {
            var patched = false
            for (op in change.ops) if (cache.patchByte(op.offset, op.to)) patched = true
            if (patched) cacheVersion = cache.version
        }
        refreshInspector()
    }

    /**
     * Overwrite bytes starting at the selection's first offset with [bytes].
     * Stops at the selection's end (truncates) or file end.
     */
    fun writeBytesIntoSelection(bytes: ByteArray) = viewModelScope.launch {
        val range = selectionRange ?: return@launch
        val f = file ?: return@launch
        val length = minOf(bytes.size.toLong(), range.last - range.first + 1).toInt()
        if (length == 0) return@launch
        val originals = withContext(Dispatchers.IO) { f.read(range.first, length) }
        val triples = ArrayList<Triple<Long, Byte, Byte>>(length)
        for (i in 0 until length) {
            triples.add(Triple(range.first + i, bytes[i], originals.getOrElse(i) { bytes[i] }))
        }
        val change = edits.setBatch(triples)
        dirty = edits.isDirty
        revision++
        if (change != null) {
            var patched = false
            for (op in change.ops) if (cache.patchByte(op.offset, op.to)) patched = true
            if (patched) cacheVersion = cache.version
        }
        refreshInspector()
    }

    /** Apply a BitOps transform to the current selection as one undo step. */
    fun bitOpOnSelection(
        kind: BitOps.Kind,
        key: ByteArray = ByteArray(0),
        shift: Int = 1,
    ) = viewModelScope.launch {
        val range = selectionRange ?: return@launch
        val f = file ?: return@launch
        val length = (range.last - range.first + 1).toInt()
        if (length == 0) return@launch
        val originals = withContext(Dispatchers.IO) {
            val d = f.read(range.first, length)
            edits.applyTo(d, range.first)
            d
        }
        val transformed = BitOps.apply(originals, kind, key, shift)
        val triples = ArrayList<Triple<Long, Byte, Byte>>(length)
        for (i in 0 until length) {
            triples.add(Triple(range.first + i, transformed[i], originals[i]))
        }
        val change = edits.setBatch(triples)
        dirty = edits.isDirty
        revision++
        if (change != null) {
            var patched = false
            for (op in change.ops) if (cache.patchByte(op.offset, op.to)) patched = true
            if (patched) cacheVersion = cache.version
        }
        refreshInspector()
    }

    /**
     * Compute hashes (CRC32/MD5/SHA-1/SHA-256) over [range] or the whole
     * file when [range] is null, streaming through the edit overlay.
     */
    suspend fun computeHashes(range: LongRange? = null): Hashes.Result? {
        val f = file ?: return null
        val r = range ?: 0L..(fileSize - 1)
        if (r.first > r.last) return null
        return withContext(Dispatchers.IO) {
            Hashes.compute(r, readWindow = { off, len ->
                val d = f.read(off, len)
                edits.applyTo(d, off)
                d
            })
        }
    }

    /** Copy the current selection to the clipboard as "AA BB CC …". */
    fun copySelectionAsHex() = viewModelScope.launch {
        val range = selectionRange ?: return@launch
        val f = file ?: return@launch
        val length = (range.last - range.first + 1).toInt()
        if (length > 1 * 1024 * 1024) {
            toast = "Selection too large to copy (${length} B)"
            return@launch
        }
        val data = withContext(Dispatchers.IO) {
            val d = f.read(range.first, length)
            edits.applyTo(d, range.first)
            d
        }
        val sb = StringBuilder(data.size * 3)
        for ((i, b) in data.withIndex()) {
            if (i > 0) sb.append(' ')
            sb.append("%02X".format(b.toInt() and 0xFF))
        }
        val cm = getApplication<Application>()
            .getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("hex", sb.toString()))
        toast = "Copied $length byte${if (length == 1) "" else "s"}"
    }

    /**
     * Write the current selection (or whole file if no selection) into
     * a file in the app's cache dir and return an ACTION_SEND Intent
     * for the Android share sheet. Null if the file is unavailable.
     */
    suspend fun buildShareIntent(): Intent? {
        val f = file ?: return null
        val range = selectionRange ?: 0L..(fileSize - 1)
        if (range.first > range.last) return null
        val cacheDir = java.io.File(getApplication<Application>().cacheDir, "share").apply { mkdirs() }
        val baseName = fileName.ifBlank { "export" }
        val outName = if (selectionRange != null)
            "${baseName}.0x${range.first.toString(16).uppercase()}-0x${range.last.toString(16).uppercase()}.bin"
        else "${baseName}.copy"
        val outFile = java.io.File(cacheDir, outName)
        withContext(Dispatchers.IO) {
            outFile.outputStream().use { os ->
                var off = range.first
                val chunk = 64 * 1024
                while (off <= range.last) {
                    val want = minOf(chunk.toLong(), range.last - off + 1).toInt()
                    val d = f.read(off, want)
                    if (d.isEmpty()) break
                    edits.applyTo(d, off)
                    os.write(d)
                    off += d.size
                }
            }
        }
        val uri = androidx.core.content.FileProvider.getUriForFile(
            getApplication(),
            "${getApplication<Application>().packageName}.fileprovider",
            outFile,
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = "application/octet-stream"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun gotoOffset(input: String): Boolean {
        val trimmed = input.trim()
        val value = when {
            trimmed.startsWith("0x", ignoreCase = true) ->
                trimmed.drop(2).toLongOrNull(16)
            trimmed.all { it.isDigit() } -> trimmed.toLongOrNull()
            else -> trimmed.toLongOrNull(16)
        }
        if (value == null || value < 0 || value >= fileSize) {
            toast = "Offset out of range"
            return false
        }
        moveTo(value)
        return true
    }

    /**
     * Replace every match of [needle] with [replacement] throughout the
     * file. Same-size only — it maps to edits.setBatch so the whole
     * replacement is one undo step. Returns the hit count, or -1 when
     * needle / replacement sizes don't match.
     */
    fun replaceAll(
        needle: ByteArray,
        replacement: ByteArray,
        caseInsensitive: Boolean,
    ) = viewModelScope.launch {
        val f = file ?: return@launch
        if (needle.isEmpty()) {
            toast = "Needle is empty"; return@launch
        }
        if (needle.size != replacement.size) {
            toast = "Replace needs the same length as the search pattern"
            return@launch
        }
        busy = true
        try {
            val hits = withContext(Dispatchers.Default) {
                Search.findAll(f, edits, needle, caseInsensitive)
            }
            if (hits.isEmpty()) {
                toast = "Nothing to replace"
                return@launch
            }
            val triples = ArrayList<Triple<Long, Byte, Byte>>(hits.size * needle.size)
            for (h in hits) {
                val orig = withContext(Dispatchers.IO) {
                    val d = f.read(h, needle.size)
                    edits.applyTo(d, h)
                    d
                }
                for (i in replacement.indices) {
                    if (i < orig.size) triples.add(Triple(h + i, replacement[i], orig[i]))
                }
            }
            val change = edits.setBatch(triples)
            dirty = edits.isDirty
            revision++
            if (change != null) {
                var patched = false
                for (op in change.ops) if (cache.patchByte(op.offset, op.to)) patched = true
                if (patched) cacheVersion = cache.version
            }
            refreshInspector()
            toast = "Replaced ${hits.size} match${if (hits.size == 1) "" else "es"}"
        } finally {
            busy = false
        }
    }

    /**
     * Sample [rows] slots evenly across the file for the minimap /
     * entropy strip. The result is cached until [cacheVersion] or
     * [fileName] changes so scroll-driven recompositions are cheap.
     */
    private val overviewCache = HashMap<Int, List<Overview.Slot>>()
    private var overviewCacheKey: Pair<String, Int>? = null
    suspend fun overviewStrip(rows: Int): List<Overview.Slot> {
        val f = file ?: return emptyList()
        if (fileSize <= 0 || rows <= 0) return emptyList()
        val key = fileName to revision
        if (overviewCacheKey != key) {
            overviewCache.clear()
            overviewCacheKey = key
        }
        overviewCache[rows]?.let { return it }
        val slots = withContext(Dispatchers.IO) {
            Overview.computeStrip(fileSize, rows, read = { off, len ->
                val d = f.read(off, len)
                edits.applyTo(d, off)
                d
            })
        }
        overviewCache[rows] = slots
        return slots
    }

    /** Compute a byte histogram for selection (or whole file). */
    suspend fun computeHistogram(range: LongRange? = null): IntArray {
        val f = file ?: return IntArray(256)
        val r = range ?: 0L..(fileSize - 1)
        if (r.first > r.last) return IntArray(256)
        return withContext(Dispatchers.IO) {
            Overview.histogram(r, read = { off, len ->
                val d = f.read(off, len)
                edits.applyTo(d, off)
                d
            })
        }
    }

    /** Scan forward from `cursor + 1` for a byte matching [predicate]. */
    private fun scanForward(predicate: (Byte) -> Boolean) = viewModelScope.launch {
        val f = file ?: return@launch
        val start = (cursor + 1).coerceAtMost(fileSize)
        if (start >= fileSize) { toast = "At end"; return@launch }
        busy = true
        try {
            val found = withContext(Dispatchers.IO) {
                var off = start
                val chunk = 64 * 1024
                while (off < fileSize) {
                    val d = f.read(off, minOf(chunk.toLong(), fileSize - off).toInt())
                    if (d.isEmpty()) break
                    edits.applyTo(d, off)
                    for (i in d.indices) if (predicate(d[i])) return@withContext off + i
                    off += d.size
                }
                -1L
            }
            if (found >= 0) moveTo(found) else toast = "Not found"
        } finally { busy = false }
    }

    fun jumpToNextZero() = scanForward { it == 0.toByte() }
    fun jumpToNextNonZero() = scanForward { it != 0.toByte() }

    /** Walk the edit map for the next / previous edited offset. */
    fun jumpToNextEdit() {
        if (!edits.isDirty) { toast = "No edits yet"; return }
        val next = edits.sortedOffsets().firstOrNull { it > cursor }
        if (next != null) moveTo(next) else toast = "No next edit"
    }
    fun jumpToPrevEdit() {
        if (!edits.isDirty) { toast = "No edits yet"; return }
        val prev = edits.sortedOffsets().lastOrNull { it < cursor }
        if (prev != null) moveTo(prev) else toast = "No previous edit"
    }

    fun search(pattern: ByteArray, forward: Boolean, caseInsensitive: Boolean) =
        viewModelScope.launch {
            val f = file ?: return@launch
            busy = true
            try {
                val found = withContext(Dispatchers.Default) {
                    if (forward) Search.findNext(f, edits, pattern, cursor + 1, caseInsensitive)
                    else Search.findPrev(f, edits, pattern, cursor, caseInsensitive)
                }
                if (found >= 0) {
                    val last = (found + pattern.size - 1).coerceAtMost(fileSize - 1)
                    // Set the highlight BEFORE moveTo so the "tap dismisses
                    // the stale highlight" rule sees the fresh range.
                    searchHighlight = found..last
                    moveTo(found)
                    toast = "Found at 0x${found.toString(16).uppercase()}"
                } else {
                    searchHighlight = null
                    toast = "Not found"
                }
            } finally {
                busy = false
            }
        }

    fun save(uri: Uri) = viewModelScope.launch {
        val f = file ?: return@launch
        busy = true
        try {
            withContext(Dispatchers.IO) {
                HexFile.saveTo(
                    getApplication<Application>().contentResolver,
                    f, edits, uri,
                )
            }
            toast = "Saved"
            edits.clearDirty()
            dirty = false
            // Reopen the saved URI so subsequent edits start from the new baseline
            open(uri).join()
        } catch (t: Throwable) {
            toast = "Save failed: ${t.message}"
        } finally {
            busy = false
        }
    }

    fun toggleEndianness() {
        littleEndian = !littleEndian
        refreshInspector()
    }

    fun addBookmarkAtCursor(label: String?) {
        bookmarks.add(cursor, label.orEmpty().ifBlank { "Mark @ 0x${cursor.toString(16).uppercase()}" })
        toast = "Bookmark added"
    }

    private fun refreshInspector() {
        inspectJob?.cancel()
        val f = file ?: run {
            inspected = null
            return
        }
        val range = selectionRange
        val startOffset = range?.first ?: cursor
        val selSize = if (range != null) range.last - range.first + 1 else 0L
        // Enough bytes for numeric decoders (8) and a decent string preview.
        val wantBytes = if (range != null) selSize.coerceAtMost(256L).toInt() else 8
        inspectJob = viewModelScope.launch {
            val window = withContext(Dispatchers.IO) {
                val data = f.read(startOffset, wantBytes)
                edits.applyTo(data, startOffset)
                data
            }
            inspected = DataInspector.inspect(window, startOffset, littleEndian, selSize)
        }
    }

    // --- Diff mode ----------------------------------------------------
    //
    // Entering diff mode keeps the main editor state intact but swaps
    // the screen for a read-only side-by-side view against a second
    // file. B's bytes are held in their own ChunkCache so A's edit
    // overlay (served by `cache`) and B's raw bytes scroll together
    // without one evicting the other.

    var diffMode by mutableStateOf(false)
        private set
    var diffBusy by mutableStateOf(false)
        private set
    var diffOtherName by mutableStateOf("")
        private set
    var diffSizeOther by mutableStateOf(0L)
        private set
    var diffSummary by mutableStateOf<FileDiff.Summary?>(null)
        private set
    var diffCacheVersionB by mutableStateOf(0)
        private set
    /** Bumped when enterDiff wants the DiffScreen to scroll somewhere. */
    var diffScrollRequest by mutableStateOf<Long?>(null)

    private var diffOther: HexFile? = null
    private val diffCacheB = ChunkCache()
    private var diffFillJob: Job? = null
    private var diffPendingFillStart = -1L

    fun diffSnapshotB(): ChunkCache.Snapshot = diffCacheB.snapshot()

    fun enterDiff(uri: Uri) = viewModelScope.launch {
        val a = file ?: run { toast = "Open a file first"; return@launch }
        diffBusy = true
        try {
            val resolver = getApplication<Application>().contentResolver
            val other = withContext(Dispatchers.IO) { HexFile.open(resolver, uri) }
            try { diffOther?.close() } catch (_: Throwable) {}
            diffOther = other
            diffOtherName = other.displayName
            diffSizeOther = other.size
            diffCacheB.invalidate()
            diffCacheVersionB = diffCacheB.version
            val summary = withContext(Dispatchers.IO) {
                FileDiff.compare(a, edits, other, EditBuffer())
            }
            diffSummary = summary
            diffMode = true
            // Start on the first difference so the view opens with
            // something to look at, not just the header bytes.
            val firstDiff = summary.regions.firstOrNull()?.offset ?: 0L
            cursor = firstDiff.coerceAtMost((fileSize - 1).coerceAtLeast(0))
            diffScrollRequest = cursor
            ensureDiffCovers(firstDiff, chunkBytes)
            ensureCovers(firstDiff, chunkBytes)
        } catch (t: Throwable) {
            toast = "Diff failed: ${t.message}"
        } finally {
            diffBusy = false
        }
    }

    fun exitDiff() {
        diffMode = false
        diffFillJob?.cancel()
        diffFillJob = null
        diffPendingFillStart = -1L
        try { diffOther?.close() } catch (_: Throwable) {}
        diffOther = null
        diffSummary = null
        diffOtherName = ""
        diffSizeOther = 0L
        diffCacheB.invalidate()
        diffCacheVersionB = diffCacheB.version
        diffScrollRequest = null
    }

    fun ensureDiffCovers(viewportStart: Long, viewportBytes: Int) {
        val other = diffOther ?: return
        val total = diffSizeOther
        if (total == 0L) return
        val halfMargin = chunkBytes / 4
        val snap = diffCacheB.snapshot()
        val wantedStart = (viewportStart - halfMargin).coerceAtLeast(0)
        val wantedEnd = (viewportStart + viewportBytes + halfMargin).coerceAtMost(total)
        val probe = snap.byteAt(viewportStart.coerceIn(0, total - 1))
        if (probe != null && wantedStart >= snap.start && wantedEnd <= snap.end) return
        val desiredStart = (viewportStart - chunkBytes / 2).coerceIn(0, (total - 1).coerceAtLeast(0))
        val desiredLen = chunkBytes.toLong().coerceAtMost(total - desiredStart).toInt()
        if (diffFillJob?.isActive == true && abs(diffPendingFillStart - desiredStart) < chunkBytes / 4) {
            return
        }
        diffFillJob?.cancel()
        diffPendingFillStart = desiredStart
        diffFillJob = viewModelScope.launch(Dispatchers.IO) {
            val data = other.read(desiredStart, desiredLen)
            diffCacheB.fill(desiredStart, data)
            withContext(Dispatchers.Main) {
                diffCacheVersionB = diffCacheB.version
                diffPendingFillStart = -1L
            }
        }
    }

    /** Jump the cursor to the start of the next differing region. */
    fun jumpToNextDiff() {
        val regions = diffSummary?.regions ?: return
        if (regions.isEmpty()) { toast = "No differences"; return }
        val c = cursor
        val next = regions.firstOrNull { it.offset > c } ?: regions.first()
        cursor = next.offset
        diffScrollRequest = next.offset
    }

    fun jumpToPrevDiff() {
        val regions = diffSummary?.regions ?: return
        if (regions.isEmpty()) { toast = "No differences"; return }
        val c = cursor
        val prev = regions.lastOrNull { it.offset < c } ?: regions.last()
        cursor = prev.offset
        diffScrollRequest = prev.offset
    }

    override fun onCleared() {
        try { file?.close() } catch (_: Throwable) {}
        try { diffOther?.close() } catch (_: Throwable) {}
        super.onCleared()
    }

    // Must stay at the bottom: wires callbacks that reference properties
    // (bookmarksStore, bookmarksVersion, userTemplates) declared further
    // up, which Kotlin only initializes in source order. An init block
    // placed above them would fire before those property delegates exist
    // and crash on construction with an NPE in the setter.
    init {
        bookmarks.onChanged = {
            bookmarksVersion++
            val u = currentUri
            if (u != null) bookmarksStore.save(u, bookmarks.items)
        }
        reloadUserTemplates()
    }
}

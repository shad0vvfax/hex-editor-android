package com.hexeditor.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hexeditor.data.Bookmarks
import com.hexeditor.data.ChunkCache
import com.hexeditor.data.DataInspector
import com.hexeditor.data.EditBuffer
import com.hexeditor.data.HexFile
import com.hexeditor.data.InspectedValues
import com.hexeditor.data.Search
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class HexEditorViewModel(app: Application) : AndroidViewModel(app) {

    private var file: HexFile? = null
    val edits = EditBuffer()
    val bookmarks = Bookmarks()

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
                bookmarks.clear()
                dirty = false
                revision++
                cache.invalidate()
                cacheVersion = cache.version
                ensureCovers(0L, chunkBytes)
                refreshInspector()
                try {
                    getApplication<Application>().contentResolver
                        .takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                } catch (_: Throwable) { }
            }
        } catch (t: Throwable) {
            toast = "Failed to open: ${t.message}"
        } finally {
            busy = false
        }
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
        if (!snap.read(viewportStart.coerceIn(0, total - 1), 1).isNullOrEmpty()) {
            if (wantedStart >= snap.start && wantedEnd <= snap.end) return
        }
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
        refreshInspector()
    }

    fun moveCursor(delta: Long) = moveTo(cursor + delta)

    fun editByteAtCursor(newByte: Byte) = viewModelScope.launch {
        val f = file ?: return@launch
        val original = withContext(Dispatchers.IO) {
            val existing = edits.get(cursor)
            if (existing != null) {
                // Need the true original; read without overlay
                val raw = f.read(cursor, 1)
                if (raw.isNotEmpty()) raw[0] else newByte
            } else {
                val raw = f.read(cursor, 1)
                if (raw.isNotEmpty()) raw[0] else newByte
            }
        }
        edits.set(cursor, newByte, original)
        dirty = edits.isDirty
        revision++
        if (cache.patchByte(cursor, newByte)) cacheVersion = cache.version
        refreshInspector()
    }

    fun undo() {
        val change = edits.undo() ?: return
        dirty = edits.isDirty
        revision++
        if (cache.patchByte(change.offset, change.from)) cacheVersion = cache.version
        refreshInspector()
    }

    fun redo() {
        val change = edits.redo() ?: return
        dirty = edits.isDirty
        revision++
        if (cache.patchByte(change.offset, change.to)) cacheVersion = cache.version
        refreshInspector()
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
                    moveTo(found)
                    toast = "Found at 0x${found.toString(16).uppercase()}"
                } else {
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
        inspectJob = viewModelScope.launch {
            val window = withContext(Dispatchers.IO) {
                val data = f.read(cursor, 8)
                edits.applyTo(data, cursor)
                data
            }
            inspected = DataInspector.inspect(window, cursor, littleEndian)
        }
    }

    override fun onCleared() {
        try { file?.close() } catch (_: Throwable) {}
        super.onCleared()
    }
}

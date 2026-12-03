package com.hexeditor.data

/**
 * Overlays single-byte overwrites on top of the original file.
 * Supports undo / redo. Same-size edits only (no insert/delete),
 * which keeps all offsets stable and search / goto consistent.
 */
class EditBuffer {
    private val edits = HashMap<Long, Byte>()
    private val original = HashMap<Long, Byte>()
    private val undoStack = ArrayDeque<Change>()
    private val redoStack = ArrayDeque<Change>()

    data class Change(val offset: Long, val from: Byte, val to: Byte)

    val isDirty: Boolean get() = edits.isNotEmpty()
    val editedCount: Int get() = edits.size
    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    fun get(offset: Long): Byte? = edits[offset]

    /** Record [originalByte] so undo can restore it even after save. */
    fun set(offset: Long, newByte: Byte, originalByte: Byte) {
        if (newByte == originalByte) {
            if (edits.remove(offset) != null) {
                undoStack.addLast(Change(offset, originalByte, originalByte))
                redoStack.clear()
            }
            return
        }
        val prev = edits[offset] ?: originalByte
        edits[offset] = newByte
        original.putIfAbsent(offset, originalByte)
        undoStack.addLast(Change(offset, prev, newByte))
        redoStack.clear()
    }

    fun undo(): Change? {
        val change = undoStack.removeLastOrNull() ?: return null
        if (change.from == original[change.offset]) edits.remove(change.offset)
        else edits[change.offset] = change.from
        redoStack.addLast(change)
        return change
    }

    fun redo(): Change? {
        val change = redoStack.removeLastOrNull() ?: return null
        edits[change.offset] = change.to
        undoStack.addLast(change)
        return change
    }

    /** Apply edits to [data], a window starting at [fileOffset]. */
    fun applyTo(data: ByteArray, fileOffset: Long) {
        if (edits.isEmpty()) return
        val end = fileOffset + data.size
        for ((off, b) in edits) {
            if (off in fileOffset until end) {
                data[(off - fileOffset).toInt()] = b
            }
        }
    }

    fun clearDirty() {
        edits.clear()
        original.clear()
        undoStack.clear()
        redoStack.clear()
    }
}

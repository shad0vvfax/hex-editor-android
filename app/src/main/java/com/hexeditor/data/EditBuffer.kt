package com.hexeditor.data

/**
 * Overlays byte overwrites on top of the original file. Supports undo
 * and redo; a batch (e.g. a selection fill) is one undo step. Same-size
 * edits only — offsets stay stable so search and goto remain consistent.
 */
class EditBuffer {
    private val edits = HashMap<Long, Byte>()
    private val original = HashMap<Long, Byte>()
    private val undoStack = ArrayDeque<Change>()
    private val redoStack = ArrayDeque<Change>()

    data class Op(val offset: Long, val from: Byte, val to: Byte)
    data class Change(val ops: List<Op>)

    val isDirty: Boolean get() = edits.isNotEmpty()
    val editedCount: Int get() = edits.size
    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    fun get(offset: Long): Byte? = edits[offset]

    /** Sorted copy of offsets that currently have an edit. */
    fun sortedOffsets(): List<Long> = edits.keys.sorted()

    /** Record a single byte edit. */
    fun set(offset: Long, newByte: Byte, originalByte: Byte): Change? {
        val op = applyOne(offset, newByte, originalByte) ?: return null
        val change = Change(listOf(op))
        undoStack.addLast(change)
        redoStack.clear()
        return change
    }

    /**
     * Record a batch of edits as one undo step. [triples] is a list of
     * (offset, newByte, originalByte). No-op entries are kept out of the
     * change so undo/redo doesn't visit them.
     */
    fun setBatch(triples: List<Triple<Long, Byte, Byte>>): Change? {
        if (triples.isEmpty()) return null
        val ops = ArrayList<Op>(triples.size)
        for ((off, nb, ob) in triples) {
            applyOne(off, nb, ob)?.let(ops::add)
        }
        if (ops.isEmpty()) return null
        val change = Change(ops)
        undoStack.addLast(change)
        redoStack.clear()
        return change
    }

    private fun applyOne(offset: Long, newByte: Byte, originalByte: Byte): Op? {
        val prev = edits[offset] ?: originalByte
        if (newByte == prev) return null
        if (newByte == originalByte) edits.remove(offset)
        else {
            edits[offset] = newByte
            original.putIfAbsent(offset, originalByte)
        }
        return Op(offset, prev, newByte)
    }

    fun undo(): Change? {
        val change = undoStack.removeLastOrNull() ?: return null
        for (op in change.ops) {
            if (op.from == original[op.offset]) edits.remove(op.offset)
            else edits[op.offset] = op.from
        }
        redoStack.addLast(change)
        return change
    }

    fun redo(): Change? {
        val change = redoStack.removeLastOrNull() ?: return null
        for (op in change.ops) {
            if (op.to == original[op.offset]) edits.remove(op.offset)
            else edits[op.offset] = op.to
        }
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

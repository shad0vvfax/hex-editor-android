package com.hexeditor.data

/**
 * A single-chunk sliding cache of file bytes with edits already applied.
 * Rows read from it synchronously; the viewer schedules an async refill
 * when the visible range nears the chunk's edge.
 *
 * Thread-safety: [fill] runs on a background thread; [read]/[contains]
 * are called from the UI thread. Reads and fills do not overlap because
 * fill publishes a new array and start offset atomically via a synchronized
 * block.
 */
class ChunkCache {

    private var chunk: ByteArray = ByteArray(0)
    private var start: Long = 0L

    /** Bumped on every successful fill so Compose can invalidate rows. */
    @Volatile var version: Int = 0
        private set

    @Synchronized
    fun snapshot(): Snapshot = Snapshot(chunk, start, version)

    @Synchronized
    fun invalidate() {
        chunk = ByteArray(0)
        start = 0L
        version++
    }

    /** Replace the cache with [data] starting at [startOffset]. */
    @Synchronized
    fun fill(startOffset: Long, data: ByteArray) {
        chunk = data
        start = startOffset
        version++
    }

    /** Update a single byte in place, if the cache covers it. */
    @Synchronized
    fun patchByte(offset: Long, b: Byte): Boolean {
        if (chunk.isEmpty() || offset < start || offset >= start + chunk.size) return false
        chunk[(offset - start).toInt()] = b
        version++
        return true
    }

    val isEmpty: Boolean get() = chunk.isEmpty()

    /** True if the whole range [offset, offset+length) is cached. */
    @Synchronized
    fun contains(offset: Long, length: Int): Boolean {
        if (chunk.isEmpty()) return false
        return offset >= start && offset + length <= start + chunk.size
    }

    /**
     * Immutable snapshot used by the renderer, so a row can read a slice
     * without holding the cache lock for the whole frame.
     */
    class Snapshot(private val data: ByteArray, val start: Long, val version: Int) {
        val end: Long get() = start + data.size

        fun read(offset: Long, length: Int): ByteArray? {
            if (data.isEmpty() || offset < start || offset + length > end) return null
            val rel = (offset - start).toInt()
            return data.copyOfRange(rel, rel + length)
        }

        /** Non-copying byte access for a single offset. */
        fun byteAt(offset: Long): Byte? {
            if (data.isEmpty() || offset < start || offset >= end) return null
            return data[(offset - start).toInt()]
        }
    }
}

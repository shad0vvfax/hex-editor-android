package com.hexeditor.data

import kotlin.math.ln

/**
 * Low-resolution views of a file used by the minimap / entropy strip
 * and the byte-frequency histogram. The strip samples [rows] slots
 * evenly across the file; each slot's Shannon entropy on a short
 * window is returned in the range 0..1.
 */
object Overview {

    data class Slot(
        val offset: Long,
        val entropy: Float,   // 0..1
        val nullish: Float,   // fraction of 0x00 in sample
        val printable: Float, // fraction of 0x20..0x7E in sample
    )

    fun computeStrip(
        fileSize: Long,
        rows: Int,
        read: (offset: Long, length: Int) -> ByteArray,
        sampleBytes: Int = 1024,
    ): List<Slot> {
        if (fileSize <= 0 || rows <= 0) return emptyList()
        val step = (fileSize.toDouble() / rows).coerceAtLeast(1.0)
        val out = ArrayList<Slot>(rows)
        var i = 0
        while (i < rows) {
            val off = (i * step).toLong().coerceIn(0, fileSize - 1)
            val want = minOf(sampleBytes.toLong(), fileSize - off).toInt()
            val chunk = read(off, want)
            if (chunk.isEmpty()) {
                out.add(Slot(off, 0f, 0f, 0f)); i++; continue
            }
            val hist = IntArray(256)
            var zeros = 0; var printable = 0
            for (b in chunk) {
                val v = b.toInt() and 0xFF
                hist[v]++
                if (v == 0) zeros++
                if (v in 0x20..0x7E) printable++
            }
            val h = shannon(hist, chunk.size)
            out.add(Slot(off, h, zeros / chunk.size.toFloat(), printable / chunk.size.toFloat()))
            i++
        }
        return out
    }

    /** Full histogram of a range, [0,255] counts. */
    fun histogram(
        range: LongRange,
        read: (offset: Long, length: Int) -> ByteArray,
        chunkSize: Int = 128 * 1024,
    ): IntArray {
        val out = IntArray(256)
        var off = range.first
        while (off <= range.last) {
            val want = minOf(chunkSize.toLong(), range.last - off + 1).toInt()
            val chunk = read(off, want)
            if (chunk.isEmpty()) break
            for (b in chunk) out[b.toInt() and 0xFF]++
            off += chunk.size
        }
        return out
    }

    private fun shannon(hist: IntArray, total: Int): Float {
        if (total == 0) return 0f
        var h = 0.0
        val inv = 1.0 / total
        for (c in hist) if (c > 0) {
            val p = c * inv
            h -= p * ln(p)
        }
        // Max entropy of a byte source is ln(256) ≈ 5.545; normalize.
        return (h / 5.545177).toFloat().coerceIn(0f, 1f)
    }
}

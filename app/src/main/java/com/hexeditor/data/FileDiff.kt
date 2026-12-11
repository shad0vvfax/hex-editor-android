package com.hexeditor.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Byte-by-byte diff between two HexFile instances. Returns a capped
 * list of (offset, length) regions where bytes differ. The scan runs
 * in chunks on IO and stops after [maxRegions] to keep the UI snappy
 * on wildly different files.
 */
object FileDiff {

    data class Region(val offset: Long, val length: Long)

    data class Summary(
        val regions: List<Region>,
        val truncatedAt: Long?,
        val differing: Long,
        val compared: Long,
        val sizeA: Long,
        val sizeB: Long,
    )

    suspend fun compare(
        a: HexFile,
        aEdits: EditBuffer,
        b: HexFile,
        bEdits: EditBuffer,
        chunkSize: Int = 128 * 1024,
        maxRegions: Int = 1024,
    ): Summary = withContext(Dispatchers.IO) {
        val compareLen = minOf(a.size, b.size)
        val regions = ArrayList<Region>(32)
        var off = 0L
        var runStart = -1L
        var differing = 0L
        while (off < compareLen && regions.size < maxRegions) {
            val want = minOf(chunkSize.toLong(), compareLen - off).toInt()
            val da = a.read(off, want); aEdits.applyTo(da, off)
            val db = b.read(off, want); bEdits.applyTo(db, off)
            val lim = minOf(da.size, db.size)
            for (i in 0 until lim) {
                if (da[i] != db[i]) {
                    if (runStart < 0) runStart = off + i
                    differing++
                } else if (runStart >= 0) {
                    regions.add(Region(runStart, off + i - runStart))
                    runStart = -1L
                    if (regions.size >= maxRegions) break
                }
            }
            if (lim < want) break
            off += lim
        }
        if (runStart >= 0 && regions.size < maxRegions) {
            regions.add(Region(runStart, off - runStart))
        }
        // Tail: trailing bytes of the longer file are one big region.
        if (a.size != b.size && regions.size < maxRegions) {
            val tailStart = compareLen
            val tailLen = kotlin.math.abs(a.size - b.size)
            regions.add(Region(tailStart, tailLen))
            differing += tailLen
        }
        Summary(
            regions = regions,
            truncatedAt = if (regions.size >= maxRegions) off else null,
            differing = differing,
            compared = compareLen,
            sizeA = a.size,
            sizeB = b.size,
        )
    }
}

package com.hexeditor.data

import java.security.MessageDigest
import java.util.zip.CRC32

/**
 * Streaming hash computation over an edit-overlaid byte source.
 * The caller provides a function that reads a given (offset, length)
 * window with edits already applied; we chunk through the range so
 * big files don't need to live in memory.
 */
object Hashes {

    data class Result(
        val range: LongRange,
        val crc32: String,
        val md5: String,
        val sha1: String,
        val sha256: String,
    )

    /**
     * Compute CRC32, MD5, SHA-1, SHA-256 over bytes in [range].
     * [readWindow] must honour the edit overlay.
     */
    fun compute(
        range: LongRange,
        readWindow: (offset: Long, length: Int) -> ByteArray,
        chunkSize: Int = 128 * 1024,
        onProgress: ((Float) -> Unit)? = null,
    ): Result {
        val crc = CRC32()
        val md5 = MessageDigest.getInstance("MD5")
        val sha1 = MessageDigest.getInstance("SHA-1")
        val sha256 = MessageDigest.getInstance("SHA-256")

        val total = (range.last - range.first + 1).coerceAtLeast(0)
        var off = range.first
        var done = 0L
        while (off <= range.last) {
            val want = minOf(chunkSize.toLong(), range.last - off + 1).toInt()
            val chunk = readWindow(off, want)
            if (chunk.isEmpty()) break
            crc.update(chunk)
            md5.update(chunk)
            sha1.update(chunk)
            sha256.update(chunk)
            off += chunk.size
            done += chunk.size
            if (total > 0) onProgress?.invoke(done.toFloat() / total.toFloat())
        }
        return Result(
            range = range,
            crc32 = "0x%08X".format(crc.value),
            md5 = md5.digest().toHexLower(),
            sha1 = sha1.digest().toHexLower(),
            sha256 = sha256.digest().toHexLower(),
        )
    }

    private fun ByteArray.toHexLower(): String {
        val sb = StringBuilder(size * 2)
        for (b in this) sb.append("%02x".format(b.toInt() and 0xFF))
        return sb.toString()
    }
}

package com.hexeditor.data

object Search {

    /** Parse a hex string like "de ad be:ef" → bytes. Null if invalid. */
    fun parseHex(input: String): ByteArray? {
        val cleaned = input.filter { !it.isWhitespace() && it != ':' && it != '-' && it != ',' }
        if (cleaned.isEmpty() || cleaned.length % 2 != 0) return null
        val out = ByteArray(cleaned.length / 2)
        var i = 0
        while (i < cleaned.length) {
            val hi = Character.digit(cleaned[i], 16)
            val lo = Character.digit(cleaned[i + 1], 16)
            if (hi < 0 || lo < 0) return null
            out[i / 2] = ((hi shl 4) or lo).toByte()
            i += 2
        }
        return out
    }

    /**
     * Find the next occurrence of [needle] in [file] at or after [from].
     * Returns -1 if not found. Overlays [edits] so edited bytes participate
     * in the match.
     */
    fun findNext(
        file: HexFile,
        edits: EditBuffer,
        needle: ByteArray,
        from: Long,
        caseInsensitiveAscii: Boolean = false,
    ): Long {
        if (needle.isEmpty() || from >= file.size) return -1
        val window = 64 * 1024
        val overlap = needle.size - 1
        var pos = from.coerceAtLeast(0)

        val cmp = if (caseInsensitiveAscii) ::equalsCi else ::equalsExact
        while (pos < file.size) {
            val readLen = (window + overlap).coerceAtMost((file.size - pos).toInt())
            val chunk = file.read(pos, readLen)
            if (chunk.isEmpty()) break
            edits.applyTo(chunk, pos)
            val limit = chunk.size - needle.size
            for (i in 0..limit) {
                if (cmp(chunk, i, needle)) return pos + i
            }
            if (chunk.size.toLong() < readLen) break
            pos += window.toLong()
        }
        return -1
    }

    /**
     * Find the previous occurrence of [needle] strictly before [before].
     * Scans backward in overlapping windows. Returns -1 if not found.
     */
    fun findPrev(
        file: HexFile,
        edits: EditBuffer,
        needle: ByteArray,
        before: Long,
        caseInsensitiveAscii: Boolean = false,
    ): Long {
        if (needle.isEmpty() || before <= 0) return -1
        val window = 64 * 1024
        val overlap = needle.size - 1
        var end = before.coerceAtMost(file.size)
        val cmp = if (caseInsensitiveAscii) ::equalsCi else ::equalsExact

        while (end > 0) {
            val start = (end - window).coerceAtLeast(0)
            val readLen = (end - start + overlap).coerceAtMost(file.size - start).toInt()
            val chunk = file.read(start, readLen)
            if (chunk.isEmpty()) break
            edits.applyTo(chunk, start)
            val relEnd = (end - start).toInt().coerceAtMost(chunk.size - needle.size)
            for (i in relEnd downTo 0) {
                if (cmp(chunk, i, needle)) return start + i
            }
            if (start == 0L) break
            end = start
        }
        return -1
    }

    private fun equalsExact(data: ByteArray, at: Int, needle: ByteArray): Boolean {
        for (j in needle.indices) if (data[at + j] != needle[j]) return false
        return true
    }

    private fun equalsCi(data: ByteArray, at: Int, needle: ByteArray): Boolean {
        for (j in needle.indices) {
            val a = data[at + j].toInt() and 0xFF
            val b = needle[j].toInt() and 0xFF
            if (foldAscii(a) != foldAscii(b)) return false
        }
        return true
    }

    private fun foldAscii(b: Int): Int =
        if (b in 'A'.code..'Z'.code) b + 32 else b

    /**
     * Replace every occurrence of [needle] in [file] with [replacement].
     * Needle and replacement must be the same length (the edit model
     * does not change file size yet). Returns the number of hits
     * replaced, or -1 when sizes don't match.
     */
    fun findAll(
        file: HexFile,
        edits: EditBuffer,
        needle: ByteArray,
        caseInsensitiveAscii: Boolean = false,
    ): List<Long> {
        if (needle.isEmpty()) return emptyList()
        val hits = ArrayList<Long>()
        var pos = 0L
        while (true) {
            val h = findNext(file, edits, needle, pos, caseInsensitiveAscii)
            if (h < 0) break
            hits.add(h)
            pos = h + needle.size
        }
        return hits
    }
}

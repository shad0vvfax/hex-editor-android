package com.hexeditor.data

/** POSIX / GNU tar archive: fixed 512 B block headers followed by file data. */
object TarTemplate : FileTemplate {
    override val id = "tar"
    override val label = "tar archive"

    override fun matches(header: ByteArray): Boolean {
        if (header.size < 263) return false
        val m = ByteArray(5)
        for (i in 0 until 5) m[i] = header[257 + i]
        return m[0] == 'u'.code.toByte() && m[1] == 's'.code.toByte() &&
            m[2] == 't'.code.toByte() && m[3] == 'a'.code.toByte() &&
            m[4] == 'r'.code.toByte()
    }

    override suspend fun parse(file: HexFile, edits: EditBuffer): List<Field> {
        val r = TemplateReader(file, edits, littleEndian = true)
        val out = ArrayList<Field>()
        var off = 0L
        var count = 0
        val limit = 2048
        while (off + 512 <= r.size && count < limit) {
            // Two consecutive zero blocks mark end-of-archive.
            if (isZeroBlock(r, off)) {
                if (off + 1024 <= r.size && isZeroBlock(r, off + 512)) {
                    out += Field("End-of-archive", off, 1024, "two zero blocks")
                }
                break
            }
            val name = r.asciiz(off, 100)
            val mode = r.asciiz(off + 100, 8)
            val uid = r.asciiz(off + 108, 8)
            val gid = r.asciiz(off + 116, 8)
            val sizeStr = r.bytes(off + 124, 12)
                .toString(Charsets.US_ASCII).trim().trim('\u0000').trim()
            val size = sizeStr.toLongOrNull(8) ?: 0L
            val mtime = r.asciiz(off + 136, 12)
            val chksum = r.asciiz(off + 148, 8)
            val typeflag = r.u8(off + 156)
            val linkname = r.asciiz(off + 157, 100)
            val magic = r.asciiz(off + 257, 6)
            val version = r.bytes(off + 263, 2).toString(Charsets.US_ASCII)
            val uname = r.asciiz(off + 265, 32)
            val gname = r.asciiz(off + 297, 32)
            val devmajor = r.asciiz(off + 329, 8)
            val devminor = r.asciiz(off + 337, 8)
            val prefix = r.asciiz(off + 345, 155)
            val dataBlocks = ((size + 511) / 512) * 512

            val kids = listOf(
                Field("name", off, 100, name),
                Field("mode", off + 100, 8, mode),
                Field("uid", off + 108, 8, uid),
                Field("gid", off + 116, 8, gid),
                Field("size", off + 124, 12, "$size ($sizeStr octal)"),
                Field("mtime", off + 136, 12, mtime, note = "octal unix time"),
                Field("chksum", off + 148, 8, chksum),
                Field("typeflag", off + 156, 1, typeflagName(typeflag)),
                Field("linkname", off + 157, 100, linkname),
                Field("magic", off + 257, 6, magic),
                Field("version", off + 263, 2, "\"$version\""),
                Field("uname", off + 265, 32, uname),
                Field("gname", off + 297, 32, gname),
                Field("devmajor", off + 329, 8, devmajor),
                Field("devminor", off + 337, 8, devminor),
                Field("prefix", off + 345, 155, prefix),
            )
            out += Field(
                "· ${if (name.isBlank()) "(empty name)" else name}",
                off, 512L + dataBlocks,
                "${typeflagName(typeflag)}  size=$size",
                note = if (dataBlocks > 0) "data@${hexBE(off + 512, 4)}" else null,
                children = kids,
            )
            off += 512 + dataBlocks
            count++
        }
        return out
    }

    private suspend fun isZeroBlock(r: TemplateReader, at: Long): Boolean {
        val b = r.bytes(at, 512)
        for (i in b.indices) if (b[i] != 0.toByte()) return false
        return true
    }

    private fun typeflagName(t: Int) = when (t.toChar()) {
        '0', '\u0000' -> "file"
        '1' -> "hardlink"
        '2' -> "symlink"
        '3' -> "char dev"
        '4' -> "block dev"
        '5' -> "directory"
        '6' -> "FIFO"
        '7' -> "contiguous"
        'x' -> "pax extended"
        'g' -> "pax global"
        'L' -> "GNU long name"
        'K' -> "GNU long link"
        else -> "type='${t.toChar()}'"
    }
}

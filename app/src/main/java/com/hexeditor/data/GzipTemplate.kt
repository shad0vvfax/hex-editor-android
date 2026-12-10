package com.hexeditor.data

/** GZIP member header + DEFLATE body + trailer (CRC32, ISIZE). */
object GzipTemplate : FileTemplate {
    override val id = "gzip"
    override val label = "gzip stream"

    override fun matches(header: ByteArray): Boolean =
        header.size >= 3 &&
            header[0] == 0x1F.toByte() &&
            header[1] == 0x8B.toByte() &&
            header[2] == 0x08.toByte() // DEFLATE is the only method in the wild

    override suspend fun parse(file: HexFile, edits: EditBuffer): List<Field> {
        val r = TemplateReader(file, edits, littleEndian = true)
        val out = ArrayList<Field>()
        val flg = r.u8(3)
        val mtime = r.u32(4)
        val xfl = r.u8(8)
        val os = r.u8(9)

        val hdrKids = ArrayList<Field>()
        hdrKids += Field("magic", 0, 2, "1F 8B")
        hdrKids += Field("CM", 2, 1, "8 (DEFLATE)")
        hdrKids += Field("FLG", 3, 1, flagsStr(flg))
        hdrKids += Field("MTIME", 4, 4, mtime.toString())
        hdrKids += Field("XFL", 8, 1, xfl.toString())
        hdrKids += Field("OS", 9, 1, osName(os))
        out += Field("GZIP header", 0, 10, "flags=${flagsStr(flg)}", children = hdrKids)

        var off = 10L
        if (flg and 0x04 != 0 && off + 2 <= r.size) {
            val xlen = r.u16(off)
            out += Field("FEXTRA", off, 2L + xlen, "$xlen B of extra")
            off += 2 + xlen
        }
        if (flg and 0x08 != 0) {
            val name = r.asciiz(off, 256)
            val len = name.length + 1
            out += Field("FNAME", off, len.toLong(), "\"$name\"")
            off += len
        }
        if (flg and 0x10 != 0) {
            val cmt = r.asciiz(off, 1024)
            val len = cmt.length + 1
            out += Field("FCOMMENT", off, len.toLong(), "\"$cmt\"")
            off += len
        }
        if (flg and 0x02 != 0) {
            out += Field("FHCRC", off, 2, hexBE(r.u16(off).toLong(), 2))
            off += 2
        }

        val trailerOff = r.size - 8
        if (trailerOff > off) {
            out += Field("DEFLATE stream", off, trailerOff - off, "${trailerOff - off} B compressed")
            val crc = r.u32(trailerOff)
            val isize = r.u32(trailerOff + 4)
            out += Field(
                "Trailer", trailerOff, 8,
                "crc=${hexBE(crc, 4)}  isize=$isize",
                children = listOf(
                    Field("CRC32", trailerOff, 4, hexBE(crc, 4)),
                    Field("ISIZE", trailerOff + 4, 4, "$isize bytes uncompressed"),
                ),
            )
        }
        return out
    }

    private fun flagsStr(f: Int) = buildString {
        if (f == 0) append("none") else {
            if (f and 0x01 != 0) append("TEXT ")
            if (f and 0x02 != 0) append("HCRC ")
            if (f and 0x04 != 0) append("EXTRA ")
            if (f and 0x08 != 0) append("NAME ")
            if (f and 0x10 != 0) append("COMMENT ")
            append("(0x%02X)".format(f))
        }
    }.trim()

    private fun osName(os: Int) = when (os) {
        0 -> "FAT/Win"; 1 -> "Amiga"; 2 -> "VMS"; 3 -> "Unix"; 4 -> "VM/CMS"
        5 -> "Atari"; 6 -> "HPFS"; 7 -> "Mac"; 11 -> "NTFS"; 13 -> "Acorn RISCOS"
        255 -> "unknown"; else -> os.toString()
    }
}

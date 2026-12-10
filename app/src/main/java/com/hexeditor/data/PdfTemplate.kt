package com.hexeditor.data

/** PDF: header, trailer scan, xref offset, catalog + info dict pointers. */
object PdfTemplate : FileTemplate {
    override val id = "pdf"
    override val label = "PDF document"

    override fun matches(header: ByteArray): Boolean =
        header.size >= 5 &&
            header[0] == '%'.code.toByte() &&
            header[1] == 'P'.code.toByte() &&
            header[2] == 'D'.code.toByte() &&
            header[3] == 'F'.code.toByte() &&
            header[4] == '-'.code.toByte()

    override suspend fun parse(file: HexFile, edits: EditBuffer): List<Field> {
        val r = TemplateReader(file, edits, littleEndian = true)
        val out = ArrayList<Field>()

        // Header line: "%PDF-x.y\n" plus an optional binary comment line.
        val headEnd = findByte(r, 0L, 32, '\n'.code.toByte()).let { if (it < 0) 32L else it + 1 }
        val headTxt = r.bytes(0, headEnd.toInt().coerceAtMost(32)).toString(Charsets.US_ASCII).trim()
        out += Field("Header", 0, headEnd, headTxt)

        // Tail: last 64 KiB holds trailer + xref offset + %%EOF.
        val tailSize = minOf(r.size, 65536L).toInt()
        val tailStart = r.size - tailSize
        val tail = r.bytes(tailStart, tailSize)
        val tailStr = tail.toString(Charsets.US_ASCII)
        val eofIdx = tailStr.lastIndexOf("%%EOF")
        val startxrefIdx = tailStr.lastIndexOf("startxref")
        val trailerIdx = tailStr.lastIndexOf("trailer")

        if (startxrefIdx >= 0) {
            val afterKw = startxrefIdx + "startxref".length
            val numStr = tailStr.substring(afterKw).trim().takeWhile { it.isDigit() }
            val xrefOff = numStr.toLongOrNull() ?: -1L
            out += Field(
                "startxref", tailStart + startxrefIdx,
                (afterKw + numStr.length - startxrefIdx).toLong(),
                "xref @ $xrefOff",
            )
            if (xrefOff in 0 until r.size) {
                val xrefHead = r.bytes(xrefOff, 32).toString(Charsets.US_ASCII).trim()
                out += Field("xref table / stream", xrefOff, 32,
                    xrefHead.take(32))
            }
        }
        if (trailerIdx >= 0) {
            val endIdx = tailStr.indexOf(">>", trailerIdx).let { if (it < 0) tailSize else it + 2 }
            out += Field(
                "trailer dict", tailStart + trailerIdx, (endIdx - trailerIdx).toLong(),
                tailStr.substring(trailerIdx, endIdx).take(96).replace('\n', ' '),
            )
        }
        if (eofIdx >= 0) {
            out += Field("%%EOF", tailStart + eofIdx, 5, "end-of-file")
        }
        return out
    }

    private suspend fun findByte(r: TemplateReader, start: Long, length: Int, b: Byte): Long {
        val d = r.bytes(start, length)
        for (i in d.indices) if (d[i] == b) return start + i
        return -1L
    }
}

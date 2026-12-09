package com.hexeditor.data

/**
 * PNG (RFC 2083). 8-byte signature, then chunks:
 *   length (BE u32) | type (4 ascii) | data (length bytes) | crc (BE u32)
 */
object PngTemplate : FileTemplate {
    override val id = "png"
    override val label = "PNG image"

    private val MAGIC = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    )

    override fun matches(header: ByteArray): Boolean {
        if (header.size < MAGIC.size) return false
        for (i in MAGIC.indices) if (header[i] != MAGIC[i]) return false
        return true
    }

    override suspend fun parse(file: HexFile, edits: EditBuffer): List<Field> {
        val r = TemplateReader(file, edits, littleEndian = false)
        val out = ArrayList<Field>()
        out += Field("Signature", 0, 8, "89 PNG")

        var off = 8L
        var count = 0
        while (off + 12 <= r.size && count < 128) {
            val length = r.u32(off)
            val type = r.asciiz(off + 4, 4)
            val dataOff = off + 8
            val dataLen = length
            val crcOff = dataOff + dataLen
            if (crcOff + 4 > r.size) break
            val chunkTotal = 12L + dataLen

            val children = ArrayList<Field>()
            children += Field("length", off, 4, length.toString())
            children += Field("type", off + 4, 4, type)
            if (dataLen > 0) children += dataField(r, type, dataOff, dataLen)
            children += Field("crc", crcOff, 4, hexBE(r.u32(crcOff), 4))

            out += Field(
                name = "chunk  $type",
                offset = off,
                size = chunkTotal,
                value = "$dataLen B",
                note = chunkNote(type),
                children = children,
            )
            if (type == "IEND") break
            off += chunkTotal
            count++
        }
        return out
    }

    private suspend fun dataField(r: TemplateReader, type: String, off: Long, len: Long): Field =
        when (type) {
            "IHDR" -> {
                val w = r.u32(off)
                val h = r.u32(off + 4)
                val bitDepth = r.u8(off + 8)
                val colorType = r.u8(off + 9)
                val interlace = r.u8(off + 12)
                Field(
                    "data", off, len,
                    "${w}x${h} depth=$bitDepth color=$colorType interlace=$interlace",
                    children = listOf(
                        Field("width", off, 4, w.toString()),
                        Field("height", off + 4, 4, h.toString()),
                        Field("bit depth", off + 8, 1, bitDepth.toString()),
                        Field("color type", off + 9, 1, colorName(colorType)),
                        Field("compression", off + 10, 1, r.u8(off + 10).toString()),
                        Field("filter", off + 11, 1, r.u8(off + 11).toString()),
                        Field("interlace", off + 12, 1, interlace.toString()),
                    )
                )
            }
            "tEXt" -> {
                val txt = r.asciiz(off, len.coerceAtMost(256).toInt())
                Field("data", off, len, txt)
            }
            else -> Field("data", off, len, "…")
        }

    private fun colorName(c: Int) = when (c) {
        0 -> "0 (greyscale)"
        2 -> "2 (RGB)"
        3 -> "3 (palette)"
        4 -> "4 (greyscale+α)"
        6 -> "6 (RGBA)"
        else -> c.toString()
    }

    private fun chunkNote(type: String): String? = when (type) {
        "IHDR" -> "image header"
        "PLTE" -> "palette"
        "IDAT" -> "image data"
        "IEND" -> "end of file"
        "tEXt", "zTXt", "iTXt" -> "text metadata"
        "gAMA" -> "gamma"
        "cHRM" -> "chromaticities"
        "pHYs" -> "physical pixel dimensions"
        "tIME" -> "last modification"
        else -> null
    }
}

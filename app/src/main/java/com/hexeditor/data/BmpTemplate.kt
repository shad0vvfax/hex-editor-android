package com.hexeditor.data

/** Windows BMP: file header (14 B) + DIB header (usually BITMAPINFOHEADER, 40 B). */
object BmpTemplate : FileTemplate {
    override val id = "bmp"
    override val label = "BMP image"

    override fun matches(header: ByteArray): Boolean =
        header.size >= 14 &&
            header[0] == 'B'.code.toByte() && header[1] == 'M'.code.toByte()

    override suspend fun parse(file: HexFile, edits: EditBuffer): List<Field> {
        val r = TemplateReader(file, edits, littleEndian = true)
        val out = ArrayList<Field>()

        val fileSize = r.u32(2)
        val pixelOff = r.u32(10)
        out += Field(
            "BITMAPFILEHEADER", 0, 14,
            "size=$fileSize  bits@${hexBE(pixelOff, 4)}",
            children = listOf(
                Field("bfType", 0, 2, "BM"),
                Field("bfSize", 2, 4, fileSize.toString()),
                Field("bfReserved1", 6, 2, hex2(r.u16(6))),
                Field("bfReserved2", 8, 2, hex2(r.u16(8))),
                Field("bfOffBits", 10, 4, hexBE(pixelOff, 4)),
            ),
        )

        val dibSize = r.u32(14)
        val dibKids = ArrayList<Field>()
        dibKids += Field("size", 14, 4, "$dibSize  (${dibName(dibSize)})")
        if (dibSize >= 40) {
            val w = r.u32(18).toInt()
            val h = r.u32(22).toInt()
            val planes = r.u16(26)
            val bpp = r.u16(28)
            val comp = r.u32(30)
            val imgSize = r.u32(34)
            dibKids += Field("width", 18, 4, w.toString())
            dibKids += Field("height", 22, 4, h.toString())
            dibKids += Field("planes", 26, 2, planes.toString())
            dibKids += Field("bitsPerPixel", 28, 4, bpp.toString())
            dibKids += Field("compression", 30, 4, compression(comp))
            dibKids += Field("imageSize", 34, 4, imgSize.toString())
            dibKids += Field("xPelsPerMeter", 38, 4, r.u32(38).toString())
            dibKids += Field("yPelsPerMeter", 42, 4, r.u32(42).toString())
            dibKids += Field("colorsUsed", 46, 4, r.u32(46).toString())
            dibKids += Field("colorsImportant", 50, 4, r.u32(50).toString())
            out += Field(
                "DIB header", 14, dibSize,
                "${w}×${h}  ${bpp}bpp  ${compression(comp)}",
                children = dibKids,
            )
        } else {
            out += Field("DIB header", 14, dibSize, "unknown variant", children = dibKids)
        }

        val pixelSize = (fileSize - pixelOff).coerceAtLeast(0)
        if (pixelSize > 0 && pixelOff < r.size) {
            out += Field("Pixel data", pixelOff, pixelSize, "${pixelSize} bytes")
        }
        return out
    }

    private fun dibName(s: Long) = when (s) {
        12L -> "BITMAPCOREHEADER"
        40L -> "BITMAPINFOHEADER"
        52L -> "BITMAPV2INFOHEADER"
        56L -> "BITMAPV3INFOHEADER"
        108L -> "BITMAPV4HEADER"
        124L -> "BITMAPV5HEADER"
        else -> "variant"
    }

    private fun compression(c: Long) = when (c) {
        0L -> "BI_RGB"; 1L -> "BI_RLE8"; 2L -> "BI_RLE4"; 3L -> "BI_BITFIELDS"
        4L -> "BI_JPEG"; 5L -> "BI_PNG"; 6L -> "BI_ALPHABITFIELDS"
        else -> "0x${c.toString(16)}"
    }

    private fun hex2(v: Int) = "0x%04X".format(v)
}

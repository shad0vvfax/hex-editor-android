package com.hexeditor.data

/** GIF87a / GIF89a: logical screen + GCT + stream of blocks. */
object GifTemplate : FileTemplate {
    override val id = "gif"
    override val label = "GIF image"

    override fun matches(header: ByteArray): Boolean =
        header.size >= 6 &&
            header[0] == 'G'.code.toByte() &&
            header[1] == 'I'.code.toByte() &&
            header[2] == 'F'.code.toByte() &&
            header[3] == '8'.code.toByte() &&
            (header[4] == '7'.code.toByte() || header[4] == '9'.code.toByte()) &&
            header[5] == 'a'.code.toByte()

    override suspend fun parse(file: HexFile, edits: EditBuffer): List<Field> {
        val r = TemplateReader(file, edits, littleEndian = true)
        val out = ArrayList<Field>()
        val sig = r.bytes(0, 6).toString(Charsets.US_ASCII)
        out += Field("Signature", 0, 6, sig)

        val width = r.u16(6)
        val height = r.u16(8)
        val packed = r.u8(10)
        val bgIndex = r.u8(11)
        val aspect = r.u8(12)
        val gctFlag = packed and 0x80 != 0
        val gctSize = if (gctFlag) 3 * (1 shl ((packed and 0x07) + 1)) else 0

        out += Field(
            "Logical screen", 6, 7,
            "${width}×${height}  GCT=${if (gctFlag) "yes" else "no"}",
            children = listOf(
                Field("width", 6, 2, width.toString()),
                Field("height", 8, 2, height.toString()),
                Field("packed", 10, 1, hex2(packed)),
                Field("bg color index", 11, 1, bgIndex.toString()),
                Field("pixel aspect", 12, 1, aspect.toString()),
            ),
        )
        if (gctFlag) out += Field("Global color table", 13, gctSize.toLong(), "${gctSize / 3} colors")

        var off = 13L + gctSize
        var frames = 0
        val limit = 1024
        var step = 0
        while (off < r.size && step < limit) {
            val lbl = r.u8(off)
            when (lbl) {
                0x2C -> {
                    // Image descriptor (10 bytes) + optional LCT + LZW data blocks.
                    if (off + 10 > r.size) break
                    val iw = r.u16(off + 5)
                    val ih = r.u16(off + 7)
                    val ip = r.u8(off + 9)
                    val lctFlag = ip and 0x80 != 0
                    val lctSize = if (lctFlag) 3 * (1 shl ((ip and 0x07) + 1)) else 0
                    var end = off + 10 + lctSize + 1  // + LZW min code size byte
                    end = skipSubBlocks(r, end)
                    out += Field("Image descriptor #${frames++}", off, end - off, "${iw}×${ih}")
                    off = end
                }
                0x21 -> {
                    // Extension: 0x21, label, then sub-blocks.
                    if (off + 2 > r.size) break
                    val extLbl = r.u8(off + 1)
                    var end = off + 2
                    end = skipSubBlocks(r, end)
                    out += Field("Extension ${extName(extLbl)}", off, end - off, hex2(extLbl))
                    off = end
                }
                0x3B -> {
                    out += Field("Trailer", off, 1, "end")
                    break
                }
                else -> {
                    out += Field("Unknown block", off, 1, hex2(lbl))
                    break
                }
            }
            step++
        }
        return out
    }

    private suspend fun skipSubBlocks(r: TemplateReader, start: Long): Long {
        var p = start
        val cap = r.size
        var guard = 0
        while (p < cap && guard < 100_000) {
            val n = r.u8(p)
            p += 1
            if (n == 0) break
            p += n
            guard++
        }
        return p
    }

    private fun extName(l: Int) = when (l) {
        0xF9 -> "Graphic Control"
        0xFE -> "Comment"
        0x01 -> "Plain Text"
        0xFF -> "Application"
        else -> "0x${"%02X".format(l)}"
    }

    private fun hex2(v: Int) = "0x%02X".format(v)
}

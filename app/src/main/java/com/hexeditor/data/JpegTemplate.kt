package com.hexeditor.data

/** JPEG marker stream (FF xx), highlights APP segments and points at EXIF. */
object JpegTemplate : FileTemplate {
    override val id = "jpeg"
    override val label = "JPEG image"

    override fun matches(header: ByteArray): Boolean =
        header.size >= 3 &&
            header[0] == 0xFF.toByte() &&
            header[1] == 0xD8.toByte() &&
            header[2] == 0xFF.toByte()

    override suspend fun parse(file: HexFile, edits: EditBuffer): List<Field> {
        val r = TemplateReader(file, edits, littleEndian = false)
        val out = ArrayList<Field>()
        out += Field("SOI", 0, 2, "Start of Image  FF D8")

        var off = 2L
        var seenSof = false
        val limit = 1024
        var count = 0
        while (off < r.size - 1 && count < limit) {
            if (r.u8(off) != 0xFF) break
            // Skip fill 0xFF bytes.
            var marker = off + 1
            while (marker < r.size && r.u8(marker) == 0xFF) marker++
            if (marker >= r.size) break
            val m = r.u8(marker)
            // Standalone markers with no payload.
            if (m == 0xD9) { out += Field("EOI", marker - 1, 2, "End of Image"); break }
            if (m == 0x01 || m in 0xD0..0xD7) {
                out += Field(markerName(m), marker - 1, 2, hex2(m))
                off = marker + 1
                count++
                continue
            }
            // Variable-length segment: 2-byte length (incl. itself) follows.
            if (marker + 3 > r.size) break
            val segLen = r.u16(marker + 1)
            val segOff = marker - 1
            val segSize = (2 + segLen).toLong().coerceAtMost(r.size - segOff)
            val extra = when (m) {
                in 0xE0..0xEF -> {
                    val tag = r.asciiz(marker + 3, 16)
                    "APP${m - 0xE0}  \"$tag\""
                }
                in 0xC0..0xCF -> {
                    if (m != 0xC4 && m != 0xC8 && m != 0xCC) {
                        seenSof = true
                        // SOF: precision(u8), height(u16), width(u16), components(u8)
                        val height = r.u16(marker + 4)
                        val width = r.u16(marker + 6)
                        val comps = r.u8(marker + 8)
                        "${width}×${height}  ${comps}c  SOF${m - 0xC0}"
                    } else markerName(m)
                }
                0xDA -> "SOS  (compressed data follows)"
                else -> markerName(m)
            }
            out += Field(markerName(m), segOff, segSize, extra)
            // SOS starts an opaque scan; skip ahead by scanning for the next
            // non-RSTn marker. Cheap guard: jump past the header and let the
            // outer loop find the next FF-non-FF sequence.
            if (m == 0xDA) {
                off = segOff + segSize
            } else {
                off = segOff + segSize
            }
            count++
        }
        if (!seenSof) out += Field("note", 0, 0, "No SOF segment seen in first $limit markers")
        return out
    }

    private fun markerName(m: Int) = when (m) {
        0xC0 -> "SOF0 (baseline)"; 0xC1 -> "SOF1"; 0xC2 -> "SOF2 (progressive)"
        0xC3 -> "SOF3"; 0xC4 -> "DHT"; 0xC8 -> "JPG"; 0xCC -> "DAC"
        0xD8 -> "SOI"; 0xD9 -> "EOI"; 0xDA -> "SOS"; 0xDB -> "DQT"
        0xDC -> "DNL"; 0xDD -> "DRI"; 0xDE -> "DHP"; 0xDF -> "EXP"
        0xFE -> "COM"
        in 0xE0..0xEF -> "APP${m - 0xE0}"
        in 0xD0..0xD7 -> "RST${m - 0xD0}"
        else -> "0xFF ${hex2(m)}"
    }

    private fun hex2(v: Int) = "%02X".format(v)
}

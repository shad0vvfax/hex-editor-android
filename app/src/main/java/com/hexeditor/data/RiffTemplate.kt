package com.hexeditor.data

/** RIFF container — covers WAV, AVI and WebP with one parser. */
object RiffTemplate : FileTemplate {
    override val id = "riff"
    override val label = "RIFF (WAV/AVI/WebP)"

    override fun matches(header: ByteArray): Boolean =
        header.size >= 12 &&
            header[0] == 'R'.code.toByte() && header[1] == 'I'.code.toByte() &&
            header[2] == 'F'.code.toByte() && header[3] == 'F'.code.toByte()

    override suspend fun parse(file: HexFile, edits: EditBuffer): List<Field> {
        val r = TemplateReader(file, edits, littleEndian = true)
        val out = ArrayList<Field>()
        val fileSize = r.u32(4)
        val form = r.bytes(8, 4).toString(Charsets.US_ASCII)
        out += Field(
            "RIFF header", 0, 12,
            "form=\"$form\"  size=$fileSize",
            children = listOf(
                Field("ckID", 0, 4, "RIFF"),
                Field("ckSize", 4, 4, fileSize.toString()),
                Field("formType", 8, 4, form),
            ),
        )
        val kids = walk(r, 12L, (8 + fileSize).coerceAtMost(r.size))
        out += Field("Chunks", 12, (8 + fileSize - 12).coerceAtMost(r.size - 12), form, children = kids)
        return out
    }

    private suspend fun walk(r: TemplateReader, start: Long, end: Long): List<Field> {
        val out = ArrayList<Field>()
        var off = start
        var guard = 0
        while (off + 8 <= end && guard < 4096) {
            val id = r.bytes(off, 4).toString(Charsets.US_ASCII)
            val size = r.u32(off + 4)
            val totalSize = 8L + size + (size and 1L)  // chunks are padded to even length
            val payloadStart = off + 8
            val payloadEnd = (payloadStart + size).coerceAtMost(end)
            val isList = id == "LIST" || id == "RIFF"
            val extra = when (id) {
                "LIST", "RIFF" -> {
                    val sub = r.bytes(payloadStart, 4).toString(Charsets.US_ASCII)
                    "list type=\"$sub\""
                }
                "fmt " -> {
                    val fmt = r.u16(payloadStart)
                    val ch = r.u16(payloadStart + 2)
                    val sr = r.u32(payloadStart + 4)
                    val bits = r.u16(payloadStart + 14)
                    "fmt=$fmt ch=$ch sr=$sr bits=$bits"
                }
                "data" -> "${size} B audio data"
                "VP8 ", "VP8L", "VP8X" -> "WebP codec: $id"
                "ICCP" -> "ICC profile (${size} B)"
                "EXIF" -> "EXIF metadata"
                "XMP " -> "XMP metadata"
                "strh" -> "AVI stream header"
                "strf" -> "AVI stream format"
                "movi" -> "AVI movie data"
                else -> ""
            }
            val kids = if (isList && payloadEnd > payloadStart + 4) {
                walk(r, payloadStart + 4, payloadEnd)
            } else emptyList()
            out += Field("[$id]", off, totalSize, extra, children = kids)
            off += totalSize
            guard++
        }
        return out
    }
}

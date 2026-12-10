package com.hexeditor.data

/** ISO BMFF (MP4/MOV/3GP/HEIC/HEIF/AVIF): box tree. */
object Mp4Template : FileTemplate {
    override val id = "mp4"
    override val label = "ISO BMFF (MP4/MOV/HEIC…)"

    override fun matches(header: ByteArray): Boolean {
        if (header.size < 12) return false
        // Box 0 type at bytes 4..7 should be "ftyp" (most files) or similar
        // top-level box names.
        val b4 = header[4].toInt() and 0xFF
        val b5 = header[5].toInt() and 0xFF
        val b6 = header[6].toInt() and 0xFF
        val b7 = header[7].toInt() and 0xFF
        return (b4 == 'f'.code && b5 == 't'.code && b6 == 'y'.code && b7 == 'p'.code) ||
            (b4 == 's'.code && b5 == 't'.code && b6 == 'y'.code && b7 == 'p'.code) ||
            (b4 == 'm'.code && b5 == 'o'.code && b6 == 'o'.code && b7 == 'v'.code) ||
            (b4 == 'f'.code && b5 == 'r'.code && b6 == 'e'.code && b7 == 'e'.code) ||
            (b4 == 'm'.code && b5 == 'd'.code && b6 == 'a'.code && b7 == 't'.code) ||
            (b4 == 's'.code && b5 == 'k'.code && b6 == 'i'.code && b7 == 'p'.code) ||
            (b4 == 'w'.code && b5 == 'i'.code && b6 == 'd'.code && b7 == 'e'.code)
    }

    override suspend fun parse(file: HexFile, edits: EditBuffer): List<Field> {
        val r = TemplateReader(file, edits, littleEndian = false)
        return walk(r, 0L, r.size, depth = 0)
    }

    private suspend fun walk(r: TemplateReader, start: Long, end: Long, depth: Int): List<Field> {
        val out = ArrayList<Field>()
        var off = start
        var guard = 0
        while (off + 8 <= end && guard < 2048) {
            var size = r.u32(off)
            val type = r.bytes(off + 4, 4).toString(Charsets.US_ASCII)
            var headerBytes = 8L
            if (size == 1L) {
                size = r.u64(off + 8)
                headerBytes = 16L
            } else if (size == 0L) {
                size = end - off
            }
            if (size < headerBytes) break
            val payloadStart = off + headerBytes
            val payloadEnd = (off + size).coerceAtMost(end)
            val extra = when (type) {
                "ftyp", "styp" -> {
                    val major = r.bytes(payloadStart, 4).toString(Charsets.US_ASCII)
                    val minor = r.u32(payloadStart + 4)
                    "major=\"$major\"  minor=$minor"
                }
                "mvhd" -> {
                    val ver = r.u8(payloadStart)
                    val timescale = if (ver == 1) r.u32(payloadStart + 20) else r.u32(payloadStart + 12)
                    val duration = if (ver == 1) r.u64(payloadStart + 24) else r.u32(payloadStart + 16)
                    "timescale=$timescale  dur=$duration"
                }
                "hdlr" -> {
                    val h = r.bytes(payloadStart + 8, 4).toString(Charsets.US_ASCII)
                    "handler=\"$h\""
                }
                "tkhd" -> {
                    val ver = r.u8(payloadStart)
                    val trackId = if (ver == 1) r.u32(payloadStart + 20) else r.u32(payloadStart + 12)
                    "track=$trackId"
                }
                else -> ""
            }
            val kids = if (isContainer(type) && payloadEnd > payloadStart) {
                walk(r, payloadStart, payloadEnd, depth + 1)
            } else emptyList()
            out += Field("[$type]", off, size, extra, children = kids)
            off += size
            guard++
        }
        return out
    }

    private fun isContainer(type: String) = when (type) {
        "moov", "trak", "mdia", "minf", "stbl", "edts", "dinf", "udta",
        "meta", "ipco", "iprp", "iinf", "iref", "mvex", "moof", "traf",
        "mfra", "sinf", "schi", "encv", "enca" -> true
        else -> false
    }
}

package com.hexeditor.data

/** ZIP container: scans EOCD from the tail, walks central directory. Covers APK/JAR/DOCX/XLSX. */
object ZipTemplate : FileTemplate {
    override val id = "zip"
    override val label = "ZIP archive (APK/JAR/…)"

    override fun matches(header: ByteArray): Boolean =
        header.size >= 4 &&
            header[0] == 'P'.code.toByte() && header[1] == 'K'.code.toByte() &&
            (header[2].toInt() == 3 && header[3].toInt() == 4 ||
                header[2].toInt() == 5 && header[3].toInt() == 6 ||
                header[2].toInt() == 7 && header[3].toInt() == 8)

    override suspend fun parse(file: HexFile, edits: EditBuffer): List<Field> {
        val r = TemplateReader(file, edits, littleEndian = true)
        val out = ArrayList<Field>()
        val size = r.size

        // Find EOCD: scan last 64 KiB + 22 bytes for signature 0x06054b50.
        val eocdWindow = (minOf(size, 65557L)).toInt()
        val tailStart = size - eocdWindow
        val tail = r.bytes(tailStart, eocdWindow)
        var eocdOff = -1L
        var i = tail.size - 22
        while (i >= 0) {
            if (tail[i] == 0x50.toByte() && tail[i + 1] == 0x4B.toByte() &&
                tail[i + 2] == 0x05.toByte() && tail[i + 3] == 0x06.toByte()) {
                eocdOff = tailStart + i
                break
            }
            i--
        }

        // Front: Local file header (first entry) for a quick sanity breadcrumb.
        if (size >= 30) {
            val sig = r.u32(0)
            if (sig == 0x04034b50L) {
                val method = r.u16(8)
                val nameLen = r.u16(26)
                val extraLen = r.u16(28)
                val name = r.bytes(30, nameLen.coerceAtMost(256))
                    .toString(Charsets.UTF_8)
                out += Field(
                    "First local header", 0, (30 + nameLen + extraLen).toLong(),
                    "name=$name  method=${zipMethod(method)}",
                )
            }
        }

        if (eocdOff < 0) {
            out += Field("EOCD not found", 0, 0, "truncated or not a zip")
            return out
        }

        val thisDisk = r.u16(eocdOff + 4)
        val diskWithCd = r.u16(eocdOff + 6)
        val diskEntries = r.u16(eocdOff + 8)
        val totalEntries = r.u16(eocdOff + 10)
        val cdSize = r.u32(eocdOff + 12)
        val cdOffset = r.u32(eocdOff + 16)
        val commentLen = r.u16(eocdOff + 20)

        out += Field(
            "End of central directory", eocdOff, 22L + commentLen,
            "entries=$totalEntries  cd@${hexBE(cdOffset, 4)}  cdSize=$cdSize",
            children = listOf(
                Field("Signature", eocdOff, 4, "PK\\x05\\x06"),
                Field("DiskNumber", eocdOff + 4, 2, thisDisk.toString()),
                Field("DiskWithCd", eocdOff + 6, 2, diskWithCd.toString()),
                Field("DiskEntries", eocdOff + 8, 2, diskEntries.toString(), note = "entries on this disk"),
                Field("TotalEntries", eocdOff + 10, 2, totalEntries.toString()),
                Field("CentralDirSize", eocdOff + 12, 4, cdSize.toString()),
                Field("CentralDirOffset", eocdOff + 16, 4, hexBE(cdOffset, 4)),
                Field("CommentLength", eocdOff + 20, 2, commentLen.toString()),
            ),
        )

        // Central directory entries (cap for UI sanity).
        val limit = totalEntries.coerceAtMost(512)
        val entries = ArrayList<Field>()
        var cur = cdOffset
        for (idx in 0 until limit) {
            if (cur + 46 > size) break
            if (r.u32(cur) != 0x02014b50L) break
            val cMethod = r.u16(cur + 10)
            val cCompressed = r.u32(cur + 20)
            val cUncompressed = r.u32(cur + 24)
            val nameLen = r.u16(cur + 28)
            val extraLen = r.u16(cur + 30)
            val commLen = r.u16(cur + 32)
            val localOff = r.u32(cur + 42)
            val nameBytes = r.bytes(cur + 46, nameLen.coerceAtMost(512))
            val name = nameBytes.toString(Charsets.UTF_8)
            val totalLen = 46L + nameLen + extraLen + commLen
            entries += Field(
                "· $name",
                cur, totalLen,
                "${zipMethod(cMethod)}  $cCompressed/$cUncompressed B  local=${hexBE(localOff, 4)}",
                note = "goto local header",
            )
            cur += totalLen
        }
        out += Field(
            "Central directory", cdOffset.toLong(), cdSize,
            "$totalEntries entries${if (limit < totalEntries) " (showing $limit)" else ""}",
            children = entries,
        )

        return out
    }

    private fun zipMethod(m: Int) = when (m) {
        0 -> "STORE"; 8 -> "DEFLATE"; 9 -> "DEFLATE64"
        12 -> "BZIP2"; 14 -> "LZMA"; 95 -> "XZ"; 93 -> "ZSTD"
        else -> "method=$m"
    }
}

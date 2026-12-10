package com.hexeditor.data

/** MBR partition table (LBA 0) + optional GPT header at LBA 1. */
object MbrGptTemplate : FileTemplate {
    override val id = "mbr"
    override val label = "MBR / GPT disk image"

    override fun matches(header: ByteArray): Boolean {
        if (header.size < 512) return false
        // Boot signature 0x55AA at offsets 510..511.
        return (header[510].toInt() and 0xFF) == 0x55 &&
            (header[511].toInt() and 0xFF) == 0xAA
    }

    override suspend fun parse(file: HexFile, edits: EditBuffer): List<Field> {
        val r = TemplateReader(file, edits, littleEndian = true)
        val out = ArrayList<Field>()
        val parts = ArrayList<Field>()
        var hasProtective = false
        for (i in 0 until 4) {
            val base = 446L + i * 16
            val status = r.u8(base)
            val chsBegin = r.bytes(base + 1, 3)
            val type = r.u8(base + 4)
            val chsEnd = r.bytes(base + 5, 3)
            val lbaStart = r.u32(base + 8)
            val lbaCount = r.u32(base + 12)
            if (type == 0xEE) hasProtective = true
            parts += Field(
                "Partition $i",
                base, 16,
                if (type == 0) "empty" else "type=${partitionType(type)}  lba=$lbaStart..${lbaStart + lbaCount}",
                note = if (status == 0x80) "bootable" else null,
                children = listOf(
                    Field("status", base, 1,
                        "${hexByte(status)}  ${if (status == 0x80) "bootable" else ""}".trim()),
                    Field("chs_begin", base + 1, 3, bytesHex(chsBegin)),
                    Field("type", base + 4, 1, "${hexByte(type)}  ${partitionType(type)}"),
                    Field("chs_end", base + 5, 3, bytesHex(chsEnd)),
                    Field("lba_start", base + 8, 4, "$lbaStart (${hexBE(lbaStart, 4)})"),
                    Field("lba_count", base + 12, 4, "$lbaCount sectors"),
                ),
            )
        }
        out += Field(
            "MBR", 0, 512,
            if (hasProtective) "protective MBR for GPT" else "classic MBR",
            children = listOf(
                Field("Boot code", 0, 446, "unparsed"),
            ) + parts + Field("boot signature", 510, 2, "55 AA"),
        )

        // GPT header at LBA 1 (offset 512).
        if (r.size >= 1024) {
            val sig = r.bytes(512, 8).toString(Charsets.US_ASCII)
            if (sig == "EFI PART") {
                val rev = r.u32(520)
                val hdrSize = r.u32(524)
                val myLba = r.u64(536)
                val altLba = r.u64(544)
                val firstUsable = r.u64(552)
                val lastUsable = r.u64(560)
                val partEntryLba = r.u64(584)
                val partEntries = r.u32(592).toInt()
                val partEntrySize = r.u32(596)
                val headerCrc = r.u32(528)
                val reservedZero = r.u32(532)
                val diskGuid = r.bytes(568, 16)
                val partArrayCrc = r.u32(600)
                out += Field(
                    "GPT header", 512, hdrSize.coerceAtMost(512),
                    "rev=${revStr(rev)}  entries=$partEntries × $partEntrySize B",
                    children = listOf(
                        Field("Signature", 512, 8, "EFI PART"),
                        Field("Revision", 520, 4, revStr(rev)),
                        Field("HeaderSize", 524, 4, hdrSize.toString()),
                        Field("HeaderCRC32", 528, 4, hexBE(headerCrc, 4)),
                        Field("Reserved", 532, 4, hexBE(reservedZero, 4), note = "must be zero"),
                        Field("MyLBA", 536, 8, myLba.toString()),
                        Field("AlternateLBA", 544, 8, altLba.toString()),
                        Field("FirstUsableLBA", 552, 8, firstUsable.toString()),
                        Field("LastUsableLBA", 560, 8, lastUsable.toString()),
                        Field("DiskGUID", 568, 16, formatGuid(diskGuid)),
                        Field("PartitionEntryLBA", 584, 8, partEntryLba.toString()),
                        Field("NumberOfPartitionEntries", 592, 4, partEntries.toString()),
                        Field("SizeOfPartitionEntry", 596, 4, partEntrySize.toString()),
                        Field("PartitionEntryArrayCRC32", 600, 4, hexBE(partArrayCrc, 4)),
                    ),
                )
                // Partition entries (cap for sanity — a real GPT has 128 reserved slots).
                val tableOff = partEntryLba * 512
                val entriesKids = ArrayList<Field>()
                val limit = partEntries.coerceAtMost(128)
                for (i in 0 until limit) {
                    val base = tableOff + i * partEntrySize
                    if (base + 128 > r.size) break
                    val typeGuid = r.bytes(base, 16)
                    if (allZero(typeGuid)) continue
                    val firstLba = r.u64(base + 32)
                    val lastLba = r.u64(base + 40)
                    val name = decodeUtf16le(r.bytes(base + 56, 72))
                    entriesKids += Field(
                        "· ${name.ifBlank { "entry $i" }}",
                        base, partEntrySize.toLong(),
                        "lba=$firstLba..$lastLba",
                        note = formatGuid(typeGuid),
                    )
                }
                if (entriesKids.isNotEmpty()) {
                    out += Field(
                        "GPT partitions", tableOff,
                        partEntries.toLong() * partEntrySize,
                        "${entriesKids.size} used",
                        children = entriesKids,
                    )
                }
            }
        }
        return out
    }

    private fun revStr(rev: Long) =
        "%d.%d".format((rev shr 16) and 0xFFFF, rev and 0xFFFF)

    private fun allZero(b: ByteArray): Boolean {
        for (x in b) if (x != 0.toByte()) return false
        return true
    }

    private fun decodeUtf16le(b: ByteArray): String {
        val sb = StringBuilder(b.size / 2)
        var i = 0
        while (i + 1 < b.size) {
            val c = (b[i].toInt() and 0xFF) or ((b[i + 1].toInt() and 0xFF) shl 8)
            if (c == 0) break
            sb.append(c.toChar())
            i += 2
        }
        return sb.toString()
    }

    private fun formatGuid(b: ByteArray): String {
        if (b.size < 16) return "—"
        fun u(i: Int) = b[i].toInt() and 0xFF
        val d1 = (u(3).toLong() shl 24) or (u(2).toLong() shl 16) or
            (u(1).toLong() shl 8) or u(0).toLong()
        val d2 = (u(5) shl 8) or u(4)
        val d3 = (u(7) shl 8) or u(6)
        return "%08X-%04X-%04X-%02X%02X-%02X%02X%02X%02X%02X%02X".format(
            d1, d2, d3, u(8), u(9), u(10), u(11), u(12), u(13), u(14), u(15),
        )
    }

    private fun hexByte(v: Int) = "0x%02X".format(v and 0xFF)

    private fun bytesHex(b: ByteArray): String =
        b.joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }

    private fun partitionType(t: Int) = when (t) {
        0x00 -> "empty"
        0x01 -> "FAT12"
        0x04, 0x06, 0x0E -> "FAT16"
        0x05, 0x0F -> "Extended"
        0x07 -> "NTFS/exFAT/HPFS"
        0x0B, 0x0C -> "FAT32"
        0x82 -> "Linux swap"
        0x83 -> "Linux"
        0x8E -> "Linux LVM"
        0xA5 -> "FreeBSD"
        0xA8 -> "Apple UFS"
        0xAB -> "Apple boot"
        0xAF -> "Apple HFS+"
        0xEE -> "GPT protective"
        0xEF -> "EFI System"
        0xFD -> "Linux RAID"
        else -> "0x%02X".format(t)
    }
}

package com.hexeditor.data

/** TrueType / OpenType font: offset table + table directory. */
object TtfOtfTemplate : FileTemplate {
    override val id = "ttf"
    override val label = "TrueType / OpenType font"

    override fun matches(header: ByteArray): Boolean {
        if (header.size < 4) return false
        val a = header[0].toInt() and 0xFF
        val b = header[1].toInt() and 0xFF
        val c = header[2].toInt() and 0xFF
        val d = header[3].toInt() and 0xFF
        // TrueType sfnt version 1.0
        if (a == 0x00 && b == 0x01 && c == 0x00 && d == 0x00) return true
        // "OTTO" → CFF-based OpenType
        if (a == 'O'.code && b == 'T'.code && c == 'T'.code && d == 'O'.code) return true
        // "ttcf" → TrueType Collection
        if (a == 't'.code && b == 't'.code && c == 'c'.code && d == 'f'.code) return true
        // "true" / "typ1" (legacy)
        if (a == 't'.code && b == 'r'.code && c == 'u'.code && d == 'e'.code) return true
        return false
    }

    override suspend fun parse(file: HexFile, edits: EditBuffer): List<Field> {
        val r = TemplateReader(file, edits, littleEndian = false)
        val sig = r.bytes(0, 4).toString(Charsets.US_ASCII)
        if (sig == "ttcf") return parseCollection(r)
        return listOf(parseFont(r, 0L))
    }

    private suspend fun parseCollection(r: TemplateReader): List<Field> {
        val version = r.u32(4)
        val n = r.u32(8).toInt()
        val out = ArrayList<Field>()
        out += Field("TTC header", 0, 12L + n * 4,
            "nFonts=$n  version=${"%d.%d".format(version shr 16, version and 0xFFFFL)}")
        for (i in 0 until n.coerceAtMost(64)) {
            val off = r.u32(12 + i.toLong() * 4)
            out += parseFont(r, off).copy(name = "Font $i @ ${hexBE(off, 4)}")
        }
        return out
    }

    private suspend fun parseFont(r: TemplateReader, start: Long): Field {
        val sfnt = r.u32(start)
        val numTables = r.u16(start + 4)
        val searchRange = r.u16(start + 6)
        val entrySelector = r.u16(start + 8)
        val rangeShift = r.u16(start + 10)
        val label = when (sfnt) {
            0x00010000L -> "TrueType (1.0)"
            0x4F54544FL -> "OpenType / CFF  (OTTO)"
            0x74727565L -> "legacy TrueType (true)"
            else -> "sfnt=${hexBE(sfnt, 4)}"
        }
        val dirSize = numTables * 16L
        val tableKids = ArrayList<Field>()
        for (i in 0 until numTables.coerceAtMost(64)) {
            val entry = start + 12 + i * 16L
            val tag = r.bytes(entry, 4).toString(Charsets.US_ASCII)
            val checksum = r.u32(entry + 4)
            val offset = r.u32(entry + 8)
            val length = r.u32(entry + 12)
            tableKids += Field(
                "[$tag]",
                entry, 16,
                "off=${hexBE(offset, 4)}  len=$length  cksum=${hexBE(checksum, 4)}",
                note = tableNote(tag),
            )
        }
        return Field(
            "Font header + table directory",
            start, 12 + dirSize,
            "$label  tables=$numTables",
            children = listOf(
                Field("sfnt version", start, 4, label),
                Field("numTables", start + 4, 2, numTables.toString()),
                Field("searchRange", start + 6, 2, searchRange.toString()),
                Field("entrySelector", start + 8, 2, entrySelector.toString()),
                Field("rangeShift", start + 10, 2, rangeShift.toString()),
            ) + tableKids,
        )
    }

    private fun tableNote(tag: String) = when (tag.trim()) {
        "cmap" -> "character → glyph index"
        "glyf" -> "glyph outlines (TrueType)"
        "head" -> "font header"
        "hhea" -> "horizontal header"
        "hmtx" -> "horizontal metrics"
        "loca" -> "glyph index → offset"
        "maxp" -> "maximum profile"
        "name" -> "names (family, style…)"
        "post" -> "PostScript info"
        "OS/2" -> "OS/2 + Windows metrics"
        "CFF" -> "Compact Font Format outlines"
        "GSUB" -> "glyph substitution"
        "GPOS" -> "glyph positioning"
        "kern" -> "kerning"
        else -> null
    }
}

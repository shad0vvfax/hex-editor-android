package com.hexeditor.data

/** Mach-O (macOS / iOS) binary: single-arch header or FAT wrapper. */
object MachOTemplate : FileTemplate {
    override val id = "macho"
    override val label = "Mach-O binary"

    override fun matches(header: ByteArray): Boolean {
        if (header.size < 4) return false
        val a = header[0].toInt() and 0xFF
        val b = header[1].toInt() and 0xFF
        val c = header[2].toInt() and 0xFF
        val d = header[3].toInt() and 0xFF
        // Single-arch little-endian host (common for modern macOS/iOS).
        if (a == 0xCE && b == 0xFA && c == 0xED && d == 0xFE) return true
        if (a == 0xCF && b == 0xFA && c == 0xED && d == 0xFE) return true
        // Single-arch big-endian (legacy PowerPC).
        if (a == 0xFE && b == 0xED && c == 0xFA && d == 0xCE) return true
        if (a == 0xFE && b == 0xED && c == 0xFA && d == 0xCF) return true
        // FAT (universal) — big-endian magic.
        if (a == 0xCA && b == 0xFE && c == 0xBA && d == 0xBE) return true
        if (a == 0xCA && b == 0xFE && c == 0xBA && d == 0xBF) return true
        return false
    }

    override suspend fun parse(file: HexFile, edits: EditBuffer): List<Field> {
        val r = TemplateReader(file, edits, littleEndian = true)
        val raw4 = r.bytes(0, 4)
        val tag = (raw4[0].toInt() and 0xFF shl 24) or
            (raw4[1].toInt() and 0xFF shl 16) or
            (raw4[2].toInt() and 0xFF shl 8) or
            (raw4[3].toInt() and 0xFF)
        return when (tag) {
            0xCAFEBABE.toInt(), 0xCAFEBABF.toInt() -> parseFat(r, is64 = tag == 0xCAFEBABF.toInt())
            0xFEEDFACE.toInt() -> parseMach(r.withEndian(false), is64 = false)
            0xFEEDFACF.toInt() -> parseMach(r.withEndian(false), is64 = true)
            0xCEFAEDFE.toInt() -> parseMach(r.withEndian(true), is64 = false)
            0xCFFAEDFE.toInt() -> parseMach(r.withEndian(true), is64 = true)
            else -> listOf(Field("Unknown Mach-O magic", 0, 4, hexBE(tag.toLong() and 0xFFFFFFFFL, 4)))
        }
    }

    private suspend fun parseFat(r: TemplateReader, is64: Boolean): List<Field> {
        val fr = r.withEndian(false) // FAT headers are always big-endian
        val out = ArrayList<Field>()
        val nArch = fr.u32(4).toInt()
        out += Field(
            "FAT header", 0, 8,
            "${if (is64) "FAT64" else "FAT32"}  nfat_arch=$nArch",
        )
        val entry = if (is64) 32 else 20
        val archKids = ArrayList<Field>()
        for (i in 0 until nArch.coerceAtMost(16)) {
            val base = 8L + i.toLong() * entry
            if (base + entry > fr.size) break
            val cputype = fr.u32(base)
            val cpusub = fr.u32(base + 4)
            val off = if (is64) fr.u64(base + 8) else fr.u32(base + 8)
            val sz = if (is64) fr.u64(base + 16) else fr.u32(base + 12)
            val align = if (is64) fr.u32(base + 24) else fr.u32(base + 16)
            val reserved = if (is64) fr.u32(base + 28) else -1L
            val kids = ArrayList<Field>()
            kids += Field("cputype", base, 4, cputypeName(cputype))
            kids += Field("cpusubtype", base + 4, 4, hex2(cpusub))
            if (is64) {
                kids += Field("offset", base + 8, 8, hexBE(off, 4))
                kids += Field("size", base + 16, 8, sz.toString())
                kids += Field("align (log2)", base + 24, 4, align.toString())
                kids += Field("reserved", base + 28, 4, hex2(reserved))
            } else {
                kids += Field("offset", base + 8, 4, hexBE(off, 4))
                kids += Field("size", base + 12, 4, sz.toString())
                kids += Field("align (log2)", base + 16, 4, align.toString())
            }
            archKids += Field(
                "arch $i  ${cputypeName(cputype)}",
                base, entry.toLong(),
                "off=${hexBE(off, 4)}  size=$sz",
                children = kids,
            )
        }
        out += Field("Architectures", 8, nArch.toLong() * entry, "$nArch slices", children = archKids)
        return out
    }

    private suspend fun parseMach(r: TemplateReader, is64: Boolean): List<Field> {
        val out = ArrayList<Field>()
        val cputype = r.u32(4)
        val cpusub = r.u32(8)
        val filetype = r.u32(12)
        val ncmds = r.u32(16).toInt()
        val sizeofcmds = r.u32(20).toInt()
        val flags = r.u32(24)
        val hdrSize = if (is64) 32L else 28L
        val hdrKids = ArrayList<Field>().apply {
            add(Field("magic", 0, 4, if (is64) "FEEDFACF" else "FEEDFACE"))
            add(Field("cputype", 4, 4, cputypeName(cputype)))
            add(Field("cpusubtype", 8, 4, hex2(cpusub)))
            add(Field("filetype", 12, 4, filetypeName(filetype)))
            add(Field("ncmds", 16, 4, ncmds.toString()))
            add(Field("sizeofcmds", 20, 4, sizeofcmds.toString()))
            add(Field("flags", 24, 4, machFlags(flags)))
            if (is64) add(Field("reserved", 28, 4, hex2(r.u32(28))))
        }
        out += Field(
            "Mach header${if (is64) "_64" else ""}", 0, hdrSize,
            "${cputypeName(cputype)}  ${filetypeName(filetype)}  ncmds=$ncmds",
            children = hdrKids,
        )
        // Load commands.
        var off = hdrSize
        val cmds = ArrayList<Field>()
        val limit = ncmds.coerceAtMost(256)
        for (i in 0 until limit) {
            if (off + 8 > r.size) break
            val cmd = r.u32(off)
            val cmdSize = r.u32(off + 4).toInt().coerceAtLeast(8)
            val name = loadCmdName(cmd)
            val extra = when (cmd and 0x7FFFFFFFL) {
                1L, 0x19L -> {
                    val segName = r.asciiz(off + 8, 16)
                    val vmaddr = if (cmd == 0x19L) r.u64(off + 24) else r.u32(off + 24)
                    val vmsize = if (cmd == 0x19L) r.u64(off + 32) else r.u32(off + 28)
                    "\"$segName\"  vmaddr=${hexBE(vmaddr, 4)}  vmsize=$vmsize"
                }
                0xCL -> "dylib: " + r.asciiz(off + r.u32(off + 8), 128)
                0xEL -> "dylinker: " + r.asciiz(off + r.u32(off + 8), 128)
                else -> ""
            }
            cmds += Field("$name  #$i", off, cmdSize.toLong(), extra)
            off += cmdSize
        }
        out += Field("Load commands", hdrSize, sizeofcmds.toLong(), "$ncmds cmds", children = cmds)
        return out
    }

    private fun TemplateReader.withEndian(le: Boolean): TemplateReader =
        also { it.littleEndian = le }

    private fun cputypeName(t: Long): String = when (t and 0xFFFFFFFFL) {
        7L -> "i386"
        7L or 0x01000000L -> "x86_64"
        12L -> "arm"
        12L or 0x01000000L -> "arm64"
        12L or 0x02000000L -> "arm64_32"
        18L -> "ppc"
        18L or 0x01000000L -> "ppc64"
        else -> "cpu=0x${t.toString(16)}"
    }

    private fun filetypeName(t: Long) = when (t) {
        1L -> "OBJECT"; 2L -> "EXECUTE"; 3L -> "FVMLIB"; 4L -> "CORE"
        5L -> "PRELOAD"; 6L -> "DYLIB"; 7L -> "DYLINKER"; 8L -> "BUNDLE"
        9L -> "DYLIB_STUB"; 10L -> "DSYM"; 11L -> "KEXT_BUNDLE"
        else -> "filetype=$t"
    }

    private fun loadCmdName(cmd: Long) = when (cmd and 0x7FFFFFFFL) {
        1L -> "LC_SEGMENT"; 2L -> "LC_SYMTAB"; 5L -> "LC_UNIXTHREAD"
        0xBL -> "LC_DYSYMTAB"; 0xCL -> "LC_LOAD_DYLIB"; 0xDL -> "LC_ID_DYLIB"
        0xEL -> "LC_LOAD_DYLINKER"; 0xFL -> "LC_ID_DYLINKER"
        0x19L -> "LC_SEGMENT_64"; 0x1BL -> "LC_UUID"; 0x1DL -> "LC_CODE_SIGNATURE"
        0x1FL -> "LC_ENCRYPTION_INFO"; 0x22L -> "LC_DYLD_INFO"
        0x24L -> "LC_VERSION_MIN_MACOSX"; 0x25L -> "LC_VERSION_MIN_IPHONEOS"
        0x26L -> "LC_FUNCTION_STARTS"; 0x28L -> "LC_MAIN"
        0x29L -> "LC_DATA_IN_CODE"; 0x2AL -> "LC_SOURCE_VERSION"
        0x32L -> "LC_BUILD_VERSION"
        0x80000022L -> "LC_DYLD_INFO_ONLY"
        0x80000028L -> "LC_MAIN"
        else -> "LC_0x${cmd.toString(16)}"
    }

    private fun hex2(v: Long) = "0x%X".format(v)

    private fun machFlags(f: Long): String {
        val parts = ArrayList<String>()
        if (f and 0x1L != 0L) parts += "NOUNDEFS"
        if (f and 0x4L != 0L) parts += "DYLDLINK"
        if (f and 0x8L != 0L) parts += "BINDATLOAD"
        if (f and 0x10L != 0L) parts += "PREBOUND"
        if (f and 0x20L != 0L) parts += "SPLIT_SEGS"
        if (f and 0x80L != 0L) parts += "TWOLEVEL"
        if (f and 0x200000L != 0L) parts += "PIE"
        if (f and 0x400000L != 0L) parts += "DEAD_STRIPPABLE_DYLIB"
        if (f and 0x4000000L != 0L) parts += "APP_EXTENSION_SAFE"
        return "0x${f.toString(16)}  ${parts.joinToString("|")}".trim()
    }
}

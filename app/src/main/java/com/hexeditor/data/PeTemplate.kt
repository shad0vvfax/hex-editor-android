package com.hexeditor.data

/** PE/EXE/DLL: DOS stub → PE signature → COFF header → optional header → sections. */
object PeTemplate : FileTemplate {
    override val id = "pe"
    override val label = "PE executable (EXE/DLL)"

    override fun matches(header: ByteArray): Boolean =
        header.size >= 2 && header[0] == 'M'.code.toByte() && header[1] == 'Z'.code.toByte()

    override suspend fun parse(file: HexFile, edits: EditBuffer): List<Field> {
        val r = TemplateReader(file, edits, littleEndian = true)
        val out = ArrayList<Field>()

        val eLfanew = r.u32(0x3C)
        out += Field(
            "DOS header (MZ)", 0, 64,
            "e_lfanew=${hexBE(eLfanew, 4)}",
            children = listOf(
                Field("e_magic", 0x00, 2, "MZ (5A4D)"),
                Field("e_cblp", 0x02, 2, r.u16(0x02).toString(), note = "bytes in last page"),
                Field("e_cp", 0x04, 2, r.u16(0x04).toString(), note = "pages in file"),
                Field("e_crlc", 0x06, 2, r.u16(0x06).toString(), note = "relocations"),
                Field("e_cparhdr", 0x08, 2, r.u16(0x08).toString(), note = "size of header (paragraphs)"),
                Field("e_minalloc", 0x0A, 2, r.u16(0x0A).toString(), note = "min paragraphs"),
                Field("e_maxalloc", 0x0C, 2, r.u16(0x0C).toString(), note = "max paragraphs"),
                Field("e_ss", 0x0E, 2, hexBE(r.u16(0x0E).toLong(), 2), note = "initial SS"),
                Field("e_sp", 0x10, 2, hexBE(r.u16(0x10).toLong(), 2), note = "initial SP"),
                Field("e_csum", 0x12, 2, hexBE(r.u16(0x12).toLong(), 2), note = "checksum"),
                Field("e_ip", 0x14, 2, hexBE(r.u16(0x14).toLong(), 2), note = "initial IP"),
                Field("e_cs", 0x16, 2, hexBE(r.u16(0x16).toLong(), 2), note = "initial CS"),
                Field("e_lfarlc", 0x18, 2, hexBE(r.u16(0x18).toLong(), 2), note = "reloc table offset"),
                Field("e_ovno", 0x1A, 2, r.u16(0x1A).toString(), note = "overlay number"),
                Field("e_res", 0x1C, 8, "reserved (4 words)"),
                Field("e_oemid", 0x24, 2, r.u16(0x24).toString(), note = "OEM identifier"),
                Field("e_oeminfo", 0x26, 2, r.u16(0x26).toString(), note = "OEM info"),
                Field("e_res2", 0x28, 20, "reserved (10 words)"),
                Field("e_lfanew", 0x3C, 4, hexBE(eLfanew, 4), note = "offset of PE header"),
            ),
        )

        if (eLfanew <= 0 || eLfanew + 24 > r.size) return out

        val peSig = r.u32(eLfanew)
        if (peSig != 0x00004550L) {
            out += Field("PE signature (missing)", eLfanew, 4, hexBE(peSig, 4))
            return out
        }
        out += Field("PE signature", eLfanew, 4, "PE\\0\\0")

        val coff = eLfanew + 4
        val machine = r.u16(coff)
        val numSections = r.u16(coff + 2)
        val timeDate = r.u32(coff + 4)
        val sizeOfOptional = r.u16(coff + 16)
        val chars = r.u16(coff + 18)

        out += Field(
            "COFF header", coff, 20,
            "${machineName(machine)}  sections=$numSections",
            children = listOf(
                Field("Machine", coff, 2, machineName(machine)),
                Field("NumberOfSections", coff + 2, 2, numSections.toString()),
                Field("TimeDateStamp", coff + 4, 4, timeDate.toString()),
                Field("PointerToSymbolTable", coff + 8, 4, hexBE(r.u32(coff + 8), 4)),
                Field("NumberOfSymbols", coff + 12, 4, r.u32(coff + 12).toString()),
                Field("SizeOfOptionalHeader", coff + 16, 2, sizeOfOptional.toString()),
                Field("Characteristics", coff + 18, 2, hexBE(chars.toLong(), 2)),
            ),
        )

        val opt = coff + 20
        if (sizeOfOptional > 0 && opt + sizeOfOptional <= r.size) {
            val magic = r.u16(opt)
            val is64 = magic == 0x20B
            val optLabel = when (magic) {
                0x10B -> "PE32"; 0x20B -> "PE32+"; 0x107 -> "ROM"
                else -> "magic=0x${magic.toString(16)}"
            }
            // Offset where the Windows-specific block starts: PE32 has
            // BaseOfData (4 B); PE32+ does not.
            val winBase = opt + if (is64) 24 else 28
            // Offset where the data directories start (after all Windows
            // fields). PE32 Windows block is 68 B; PE32+ is 88 B.
            val dirBase = winBase + if (is64) 88 else 68
            val numRva = r.u32(dirBase - 4).toInt().coerceAtLeast(0)

            val optKids = ArrayList<Field>()
            // Standard fields.
            optKids += Field("Magic", opt, 2, optLabel)
            optKids += Field("MajorLinkerVersion", opt + 2, 1, r.u8(opt + 2).toString())
            optKids += Field("MinorLinkerVersion", opt + 3, 1, r.u8(opt + 3).toString())
            optKids += Field("SizeOfCode", opt + 4, 4, r.u32(opt + 4).toString())
            optKids += Field("SizeOfInitializedData", opt + 8, 4, r.u32(opt + 8).toString())
            optKids += Field("SizeOfUninitializedData", opt + 12, 4, r.u32(opt + 12).toString())
            optKids += Field("AddressOfEntryPoint", opt + 16, 4, hexBE(r.u32(opt + 16), 4))
            optKids += Field("BaseOfCode", opt + 20, 4, hexBE(r.u32(opt + 20), 4))
            if (!is64) optKids += Field("BaseOfData", opt + 24, 4, hexBE(r.u32(opt + 24), 4))
            // Windows-specific fields.
            if (is64) {
                optKids += Field("ImageBase", winBase, 8, hexBE(r.u64(winBase), 8))
            } else {
                optKids += Field("ImageBase", winBase, 4, hexBE(r.u32(winBase), 4))
            }
            // After ImageBase, the layout is the same for both.
            val w = if (is64) winBase + 8 else winBase + 4
            optKids += Field("SectionAlignment", w, 4, r.u32(w).toString())
            optKids += Field("FileAlignment", w + 4, 4, r.u32(w + 4).toString())
            optKids += Field("MajorOperatingSystemVersion", w + 8, 2, r.u16(w + 8).toString())
            optKids += Field("MinorOperatingSystemVersion", w + 10, 2, r.u16(w + 10).toString())
            optKids += Field("MajorImageVersion", w + 12, 2, r.u16(w + 12).toString())
            optKids += Field("MinorImageVersion", w + 14, 2, r.u16(w + 14).toString())
            optKids += Field("MajorSubsystemVersion", w + 16, 2, r.u16(w + 16).toString())
            optKids += Field("MinorSubsystemVersion", w + 18, 2, r.u16(w + 18).toString())
            optKids += Field("Win32VersionValue", w + 20, 4, hexBE(r.u32(w + 20), 4))
            optKids += Field("SizeOfImage", w + 24, 4, r.u32(w + 24).toString())
            optKids += Field("SizeOfHeaders", w + 28, 4, r.u32(w + 28).toString())
            optKids += Field("CheckSum", w + 32, 4, hexBE(r.u32(w + 32), 4))
            optKids += Field("Subsystem", w + 36, 2, subsystem(r.u16(w + 36)))
            optKids += Field("DllCharacteristics", w + 38, 2, dllCharacteristics(r.u16(w + 38)))
            if (is64) {
                optKids += Field("SizeOfStackReserve", w + 40, 8, r.u64(w + 40).toString())
                optKids += Field("SizeOfStackCommit", w + 48, 8, r.u64(w + 48).toString())
                optKids += Field("SizeOfHeapReserve", w + 56, 8, r.u64(w + 56).toString())
                optKids += Field("SizeOfHeapCommit", w + 64, 8, r.u64(w + 64).toString())
                optKids += Field("LoaderFlags", w + 72, 4, hexBE(r.u32(w + 72), 4))
                optKids += Field("NumberOfRvaAndSizes", w + 76, 4, numRva.toString())
            } else {
                optKids += Field("SizeOfStackReserve", w + 40, 4, r.u32(w + 40).toString())
                optKids += Field("SizeOfStackCommit", w + 44, 4, r.u32(w + 44).toString())
                optKids += Field("SizeOfHeapReserve", w + 48, 4, r.u32(w + 48).toString())
                optKids += Field("SizeOfHeapCommit", w + 52, 4, r.u32(w + 52).toString())
                optKids += Field("LoaderFlags", w + 56, 4, hexBE(r.u32(w + 56), 4))
                optKids += Field("NumberOfRvaAndSizes", w + 60, 4, numRva.toString())
            }
            // Data directories (16 entries, 8 B each: VirtualAddress + Size).
            val dirsPresent = numRva.coerceAtMost(16)
            val dirKids = ArrayList<Field>()
            for (i in 0 until dirsPresent) {
                val entry = dirBase + i.toLong() * 8
                if (entry + 8 > r.size) break
                val rva = r.u32(entry)
                val size = r.u32(entry + 4)
                dirKids += Field(
                    "[$i] ${dataDirectoryName(i)}",
                    entry, 8,
                    "rva=${hexBE(rva, 4)}  size=$size",
                )
            }
            if (dirKids.isNotEmpty()) {
                optKids += Field(
                    "DataDirectory", dirBase, dirsPresent.toLong() * 8,
                    "$dirsPresent entries", children = dirKids,
                )
            }
            out += Field("Optional header", opt, sizeOfOptional.toLong(), optLabel, children = optKids)
        }

        val secStart = opt + sizeOfOptional
        if (numSections > 0 && secStart + numSections * 40L <= r.size) {
            val secs = ArrayList<Field>()
            for (i in 0 until numSections.coerceAtMost(96)) {
                val base = secStart + i.toLong() * 40
                val name = r.bytes(base, 8)
                    .takeWhile { it.toInt() != 0 }
                    .toByteArray()
                    .toString(Charsets.US_ASCII)
                val vSize = r.u32(base + 8)
                val vAddr = r.u32(base + 12)
                val rSize = r.u32(base + 16)
                val rPtr = r.u32(base + 20)
                val secChars = r.u32(base + 36)
                secs += Field(
                    "§ ${name.ifBlank { "(unnamed)" }}",
                    base, 40,
                    "vaddr=${hexBE(vAddr, 4)}  rsize=$rSize  rptr=${hexBE(rPtr, 4)}",
                    note = sectionFlags(secChars) + "  vsize=$vSize",
                )
            }
            out += Field(
                "Section table", secStart, numSections.toLong() * 40,
                "$numSections × 40 B",
                children = secs,
            )
        }

        return out
    }

    private fun machineName(m: Int) = when (m) {
        0x014c -> "x86 (i386)"
        0x0200 -> "Itanium"
        0x8664 -> "x86-64 (AMD64)"
        0x01c0 -> "ARM"
        0x01c4 -> "ARMNT (Thumb-2)"
        0xaa64 -> "ARM64"
        else -> "machine=0x${m.toString(16)}"
    }

    private fun subsystem(s: Int) = when (s) {
        1 -> "NATIVE"; 2 -> "GUI"; 3 -> "CUI"; 5 -> "OS/2"; 7 -> "POSIX"
        9 -> "WinCE GUI"; 10 -> "EFI application"; 11 -> "EFI boot driver"
        12 -> "EFI runtime driver"; 13 -> "EFI ROM"; 14 -> "Xbox"; 16 -> "Windows boot"
        else -> s.toString()
    }

    private fun dataDirectoryName(i: Int) = when (i) {
        0 -> "Export Table"
        1 -> "Import Table"
        2 -> "Resource Table"
        3 -> "Exception Table"
        4 -> "Certificate Table"
        5 -> "Base Relocation Table"
        6 -> "Debug"
        7 -> "Architecture"
        8 -> "Global Ptr"
        9 -> "TLS Table"
        10 -> "Load Config Table"
        11 -> "Bound Import"
        12 -> "IAT"
        13 -> "Delay Import Descriptor"
        14 -> "CLR Runtime Header"
        15 -> "Reserved"
        else -> "entry $i"
    }

    private fun dllCharacteristics(f: Int): String {
        val parts = ArrayList<String>()
        if (f and 0x0020 != 0) parts += "HIGH_ENTROPY_VA"
        if (f and 0x0040 != 0) parts += "DYNAMIC_BASE"
        if (f and 0x0080 != 0) parts += "FORCE_INTEGRITY"
        if (f and 0x0100 != 0) parts += "NX_COMPAT"
        if (f and 0x0200 != 0) parts += "NO_ISOLATION"
        if (f and 0x0400 != 0) parts += "NO_SEH"
        if (f and 0x0800 != 0) parts += "NO_BIND"
        if (f and 0x1000 != 0) parts += "APPCONTAINER"
        if (f and 0x2000 != 0) parts += "WDM_DRIVER"
        if (f and 0x4000 != 0) parts += "GUARD_CF"
        if (f and 0x8000 != 0) parts += "TERMINAL_SERVER_AWARE"
        return "0x%04X  ${parts.joinToString("|").ifBlank { "" }}".format(f).trim()
    }

    private fun sectionFlags(f: Long): String {
        val sb = StringBuilder()
        if (f and 0x20L != 0L) sb.append('C')     // code
        if (f and 0x40L != 0L) sb.append('I')     // init data
        if (f and 0x80L != 0L) sb.append('U')     // uninit data
        if (f and 0x40000000L != 0L) sb.append('R')
        if (f and 0x80000000L.toLong() != 0L) sb.append('W')
        if (f and 0x20000000L != 0L) sb.append('X')
        return if (sb.isEmpty()) "" else "[$sb]"
    }
}

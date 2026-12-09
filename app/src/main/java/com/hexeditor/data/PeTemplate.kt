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
                Field("e_magic", 0, 2, "MZ"),
                Field("e_lfanew", 0x3C, 4, hexBE(eLfanew, 4)),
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
            val optKids = ArrayList<Field>()
            optKids += Field("Magic", opt, 2, optLabel)
            optKids += Field("MajorLinkerVersion", opt + 2, 1, r.u8(opt + 2).toString())
            optKids += Field("MinorLinkerVersion", opt + 3, 1, r.u8(opt + 3).toString())
            optKids += Field("SizeOfCode", opt + 4, 4, r.u32(opt + 4).toString())
            optKids += Field("SizeOfInitializedData", opt + 8, 4, r.u32(opt + 8).toString())
            optKids += Field("SizeOfUninitializedData", opt + 12, 4, r.u32(opt + 12).toString())
            optKids += Field("AddressOfEntryPoint", opt + 16, 4, hexBE(r.u32(opt + 16), 4))
            optKids += Field("BaseOfCode", opt + 20, 4, hexBE(r.u32(opt + 20), 4))
            if (is64) {
                optKids += Field("ImageBase", opt + 24, 8, hexBE(r.u64(opt + 24), 8))
            } else {
                optKids += Field("BaseOfData", opt + 24, 4, hexBE(r.u32(opt + 24), 4))
                optKids += Field("ImageBase", opt + 28, 4, hexBE(r.u32(opt + 28), 4))
            }
            optKids += Field("SectionAlignment", opt + 32, 4, r.u32(opt + 32).toString())
            optKids += Field("FileAlignment", opt + 36, 4, r.u32(opt + 36).toString())
            optKids += Field("Subsystem", opt + if (is64) 68 else 68, 2, subsystem(r.u16(opt + 68)))
            optKids += Field("DllCharacteristics", opt + 70, 2, hexBE(r.u16(opt + 70).toLong(), 2))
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

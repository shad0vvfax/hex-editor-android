package com.hexeditor.data

/** ELF header + program headers + section headers. 32- and 64-bit. */
object ElfTemplate : FileTemplate {
    override val id = "elf"
    override val label = "ELF binary"

    override fun matches(header: ByteArray): Boolean =
        header.size >= 4 && header[0] == 0x7F.toByte() &&
            header[1] == 'E'.code.toByte() &&
            header[2] == 'L'.code.toByte() &&
            header[3] == 'F'.code.toByte()

    override suspend fun parse(file: HexFile, edits: EditBuffer): List<Field> {
        val raw = TemplateReader(file, edits)
        val classByte = raw.u8(4)       // 1 = 32-bit, 2 = 64-bit
        val dataByte = raw.u8(5)        // 1 = LE, 2 = BE
        val r = TemplateReader(file, edits, littleEndian = dataByte != 2)
        val is64 = classByte == 2

        val out = ArrayList<Field>()
        val hdrSize = if (is64) 64L else 52L

        val identChildren = listOf(
            Field("EI_MAG0..3", 0, 4, "7F 'E' 'L' 'F'"),
            Field("EI_CLASS", 4, 1, if (is64) "2 (64-bit)" else "1 (32-bit)"),
            Field("EI_DATA", 5, 1, if (dataByte == 2) "2 (big-endian)" else "1 (little-endian)"),
            Field("EI_VERSION", 6, 1, r.u8(6).toString()),
            Field("EI_OSABI", 7, 1, osAbi(r.u8(7))),
            Field("EI_ABIVERSION", 8, 1, r.u8(8).toString()),
            Field("EI_PAD", 9, 7, "padding (7 bytes)"),
        )
        out += Field("e_ident", 0, 16, "", children = identChildren)

        val eType = r.u16(16)
        val eMachine = r.u16(18)
        val eVersion = r.u32(20)
        val entry: Long
        val phoff: Long
        val shoff: Long
        val ehsize: Int
        val phentsize: Int
        val phnum: Int
        val shentsize: Int
        val shnum: Int
        val shstrndx: Int

        if (is64) {
            entry = r.u64(24)
            phoff = r.u64(32)
            shoff = r.u64(40)
            ehsize = r.u16(52)
            phentsize = r.u16(54)
            phnum = r.u16(56)
            shentsize = r.u16(58)
            shnum = r.u16(60)
            shstrndx = r.u16(62)
        } else {
            entry = r.u32(24)
            phoff = r.u32(28)
            shoff = r.u32(32)
            ehsize = r.u16(40)
            phentsize = r.u16(42)
            phnum = r.u16(44)
            shentsize = r.u16(46)
            shnum = r.u16(48)
            shstrndx = r.u16(50)
        }

        val hdrChildren = ArrayList<Field>()
        hdrChildren += Field("e_type", 16, 2, eTypeName(eType))
        hdrChildren += Field("e_machine", 18, 2, eMachineName(eMachine))
        hdrChildren += Field("e_version", 20, 4, eVersion.toString())
        if (is64) {
            hdrChildren += Field("e_entry", 24, 8, hexBE(entry, 8))
            hdrChildren += Field("e_phoff", 32, 8, hexBE(phoff, 8))
            hdrChildren += Field("e_shoff", 40, 8, hexBE(shoff, 8))
            hdrChildren += Field("e_flags", 48, 4, hexBE(r.u32(48), 4))
            hdrChildren += Field("e_ehsize", 52, 2, ehsize.toString())
            hdrChildren += Field("e_phentsize", 54, 2, phentsize.toString())
            hdrChildren += Field("e_phnum", 56, 2, phnum.toString())
            hdrChildren += Field("e_shentsize", 58, 2, shentsize.toString())
            hdrChildren += Field("e_shnum", 60, 2, shnum.toString())
            hdrChildren += Field("e_shstrndx", 62, 2, shstrndx.toString())
        } else {
            hdrChildren += Field("e_entry", 24, 4, hexBE(entry, 4))
            hdrChildren += Field("e_phoff", 28, 4, hexBE(phoff, 4))
            hdrChildren += Field("e_shoff", 32, 4, hexBE(shoff, 4))
            hdrChildren += Field("e_flags", 36, 4, hexBE(r.u32(36), 4))
            hdrChildren += Field("e_ehsize", 40, 2, ehsize.toString())
            hdrChildren += Field("e_phentsize", 42, 2, phentsize.toString())
            hdrChildren += Field("e_phnum", 44, 2, phnum.toString())
            hdrChildren += Field("e_shentsize", 46, 2, shentsize.toString())
            hdrChildren += Field("e_shnum", 48, 2, shnum.toString())
            hdrChildren += Field("e_shstrndx", 50, 2, shstrndx.toString())
        }
        out += Field("ELF header", 0, hdrSize, "$eType/${eMachineName(eMachine)}", children = hdrChildren)

        // Program headers
        if (phoff > 0 && phnum > 0) {
            val phs = ArrayList<Field>()
            for (i in 0 until phnum.coerceAtMost(64)) {
                val base = phoff + i.toLong() * phentsize
                if (base + phentsize > r.size) break
                val pType = r.u32(base)
                val pOff: Long; val pVaddr: Long; val pFilesz: Long; val pFlags: Long
                if (is64) {
                    pFlags = r.u32(base + 4)
                    pOff = r.u64(base + 8)
                    pVaddr = r.u64(base + 16)
                    pFilesz = r.u64(base + 32)
                } else {
                    pOff = r.u32(base + 4)
                    pVaddr = r.u32(base + 8)
                    pFilesz = r.u32(base + 16)
                    pFlags = r.u32(base + 24)
                }
                phs += Field(
                    "PH $i  ${phType(pType)}",
                    base, phentsize.toLong(),
                    "off=${hexBE(pOff, 4)} vaddr=${hexBE(pVaddr, 4)} size=$pFilesz",
                    note = pFlagsStr(pFlags),
                )
            }
            out += Field(
                "Program headers", phoff, phnum.toLong() * phentsize,
                "$phnum × $phentsize B",
                children = phs,
            )
        }

        // Section headers (names resolved via .shstrtab when available).
        if (shoff > 0 && shnum > 0) {
            val strtabOff = if (shstrndx in 0 until shnum) {
                val base = shoff + shstrndx.toLong() * shentsize
                if (is64) r.u64(base + 24) else r.u32(base + 16)
            } else -1L

            val shs = ArrayList<Field>()
            for (i in 0 until shnum.coerceAtMost(256)) {
                val base = shoff + i.toLong() * shentsize
                if (base + shentsize > r.size) break
                val nameIdx = r.u32(base)
                val type = r.u32(base + 4)
                val secOff: Long; val secSize: Long
                if (is64) {
                    secOff = r.u64(base + 24)
                    secSize = r.u64(base + 32)
                } else {
                    secOff = r.u32(base + 16)
                    secSize = r.u32(base + 20)
                }
                val name = if (strtabOff >= 0) r.asciiz(strtabOff + nameIdx, 64) else "[$i]"
                shs += Field(
                    "§ ${if (name.isBlank()) "(unnamed)" else name}",
                    base, shentsize.toLong(),
                    "off=${hexBE(secOff, 4)}  size=$secSize",
                    note = shTypeName(type),
                )
            }
            out += Field(
                "Section headers", shoff, shnum.toLong() * shentsize,
                "$shnum × $shentsize B",
                children = shs,
            )
        }

        return out
    }

    private fun osAbi(v: Int) = when (v) {
        0 -> "0 (System V)"; 3 -> "3 (Linux)"; 9 -> "9 (FreeBSD)"
        else -> v.toString()
    }
    private fun eTypeName(t: Int) = when (t) {
        0 -> "0 NONE"; 1 -> "1 REL"; 2 -> "2 EXEC"; 3 -> "3 DYN"; 4 -> "4 CORE"
        else -> t.toString()
    }
    private fun eMachineName(m: Int) = when (m) {
        3 -> "x86"; 40 -> "ARM"; 62 -> "x86-64"; 183 -> "AArch64"; 243 -> "RISC-V"
        else -> "machine=$m"
    }
    private fun phType(t: Long) = when (t) {
        1L -> "LOAD"; 2L -> "DYNAMIC"; 3L -> "INTERP"; 4L -> "NOTE"; 6L -> "PHDR"
        7L -> "TLS"; 0x6474e550L -> "GNU_EH_FRAME"; 0x6474e551L -> "GNU_STACK"
        0x6474e552L -> "GNU_RELRO"
        else -> "0x${t.toString(16)}"
    }
    private fun pFlagsStr(f: Long): String {
        val sb = StringBuilder()
        if (f and 4L != 0L) sb.append('R') else sb.append('-')
        if (f and 2L != 0L) sb.append('W') else sb.append('-')
        if (f and 1L != 0L) sb.append('X') else sb.append('-')
        return sb.toString()
    }
    private fun shTypeName(t: Long) = when (t) {
        0L -> "NULL"; 1L -> "PROGBITS"; 2L -> "SYMTAB"; 3L -> "STRTAB"
        4L -> "RELA"; 5L -> "HASH"; 6L -> "DYNAMIC"; 7L -> "NOTE"
        8L -> "NOBITS"; 9L -> "REL"; 11L -> "DYNSYM"
        else -> "0x${t.toString(16)}"
    }
}

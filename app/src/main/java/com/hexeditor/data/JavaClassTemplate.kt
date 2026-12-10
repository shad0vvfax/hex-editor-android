package com.hexeditor.data

/** Java `.class` file: CAFEBABE header, constant pool, class metadata. */
object JavaClassTemplate : FileTemplate {
    override val id = "javaclass"
    override val label = "Java .class"

    override fun matches(header: ByteArray): Boolean {
        if (header.size < 10) return false
        val cafebabe = header[0] == 0xCA.toByte() &&
            header[1] == 0xFE.toByte() &&
            header[2] == 0xBA.toByte() &&
            header[3] == 0xBE.toByte()
        if (!cafebabe) return false
        // Disambiguate from Mach-O FAT: Java's major_version is small and in a
        // known range (JDK 1.1 → 24 is 45..68). Mach-O fat's nfat_arch is
        // typically ≤ 32 but has no version ties — this test mis-flags fat
        // binaries only in the very narrow major=45..68 window, rare enough
        // that the order of templates (JavaClass before Mach-O) handles it.
        val major = ((header[6].toInt() and 0xFF) shl 8) or (header[7].toInt() and 0xFF)
        return major in 45..80
    }

    override suspend fun parse(file: HexFile, edits: EditBuffer): List<Field> {
        val r = TemplateReader(file, edits, littleEndian = false)
        val out = ArrayList<Field>()
        val minor = r.u16(4)
        val major = r.u16(6)
        val poolCount = r.u16(8)
        out += Field(
            "Header", 0, 10,
            "JDK=${jdkName(major)}  pool=${poolCount - 1}",
            children = listOf(
                Field("magic", 0, 4, "CAFEBABE"),
                Field("minor_version", 4, 2, minor.toString()),
                Field("major_version", 6, 2, "$major (${jdkName(major)})"),
                Field("constant_pool_count", 8, 2, poolCount.toString()),
            ),
        )

        // Walk the constant pool so we can resolve class / super names.
        val poolOff = 10L
        val slots = HashMap<Int, Pair<Long, Long>>()
        val slotTags = HashMap<Int, Int>()
        val slotValues = HashMap<Int, Any>()
        var cur = poolOff
        var i = 1
        while (i < poolCount && cur < r.size) {
            val tag = r.u8(cur)
            val start = cur
            val len: Long = when (tag) {
                1 -> { // Utf8
                    val L = r.u16(cur + 1)
                    slotValues[i] = r.bytes(cur + 3, L).toString(Charsets.UTF_8)
                    (3 + L).toLong()
                }
                3, 4 -> 5L            // Integer, Float
                5, 6 -> 9L            // Long, Double take two slots — we skip i+1 below
                7, 8, 19, 20 -> 3L    // Class, String, Module, Package: u16 name idx
                9, 10, 11, 12, 17, 18 -> 5L  // {Field,Method,InterfaceMethod}ref, NameAndType, Dynamic, InvokeDynamic
                15 -> 4L              // MethodHandle
                16 -> 3L              // MethodType
                else -> 1L            // unknown — try to continue
            }
            slots[i] = start to (start + len)
            slotTags[i] = tag
            if (tag == 7) slotValues[i] = r.u16(cur + 1) // name_index
            cur = start + len
            i += if (tag == 5 || tag == 6) 2 else 1
        }
        out += Field("Constant pool", poolOff, cur - poolOff, "${poolCount - 1} entries")

        // After the pool: access_flags, this_class, super_class, interfaces_count…
        if (cur + 8 <= r.size) {
            val access = r.u16(cur)
            val thisClass = r.u16(cur + 2)
            val superClass = r.u16(cur + 4)
            val ifaces = r.u16(cur + 6)
            val fieldsOff = cur + 8 + ifaces * 2L
            val className = classNameFromPool(slotValues, thisClass)
            val superName = classNameFromPool(slotValues, superClass)
            out += Field(
                "Class info", cur, 8L + ifaces * 2,
                "$className extends $superName",
                children = listOf(
                    Field("access_flags", cur, 2, accessFlags(access)),
                    Field("this_class", cur + 2, 2, "#$thisClass → $className"),
                    Field("super_class", cur + 4, 2, "#$superClass → $superName"),
                    Field("interfaces_count", cur + 6, 2, ifaces.toString()),
                ),
            )
            if (fieldsOff + 2 <= r.size) {
                val fields = r.u16(fieldsOff)
                out += Field("fields_count", fieldsOff, 2, fields.toString())
            }
        }
        return out
    }

    private fun classNameFromPool(values: Map<Int, Any>, slot: Int): String {
        val nameIdx = values[slot] as? Int ?: return "#$slot"
        val name = values[nameIdx] as? String ?: return "#$slot"
        return name
    }

    private fun jdkName(major: Int) = when (major) {
        45 -> "JDK 1.1"; 46 -> "1.2"; 47 -> "1.3"; 48 -> "1.4"
        49 -> "5"; 50 -> "6"; 51 -> "7"; 52 -> "8"; 53 -> "9"
        54 -> "10"; 55 -> "11"; 56 -> "12"; 57 -> "13"; 58 -> "14"
        59 -> "15"; 60 -> "16"; 61 -> "17"; 62 -> "18"; 63 -> "19"
        64 -> "20"; 65 -> "21"; 66 -> "22"; 67 -> "23"; 68 -> "24"
        else -> "major=$major"
    }

    private fun accessFlags(f: Int): String {
        val parts = ArrayList<String>()
        if (f and 0x0001 != 0) parts += "PUBLIC"
        if (f and 0x0010 != 0) parts += "FINAL"
        if (f and 0x0020 != 0) parts += "SUPER"
        if (f and 0x0200 != 0) parts += "INTERFACE"
        if (f and 0x0400 != 0) parts += "ABSTRACT"
        if (f and 0x1000 != 0) parts += "SYNTHETIC"
        if (f and 0x2000 != 0) parts += "ANNOTATION"
        if (f and 0x4000 != 0) parts += "ENUM"
        if (f and 0x8000 != 0) parts += "MODULE"
        return parts.joinToString("|").ifBlank { "0x%04X".format(f) }
    }
}

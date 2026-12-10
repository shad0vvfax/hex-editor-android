package com.hexeditor.data

/** Android DEX (Dalvik Executable) header + id/def tables. */
object DexTemplate : FileTemplate {
    override val id = "dex"
    override val label = "Android DEX"

    override fun matches(header: ByteArray): Boolean =
        header.size >= 8 &&
            header[0] == 'd'.code.toByte() &&
            header[1] == 'e'.code.toByte() &&
            header[2] == 'x'.code.toByte() &&
            header[3] == '\n'.code.toByte() &&
            header[7] == 0.toByte()

    override suspend fun parse(file: HexFile, edits: EditBuffer): List<Field> {
        val r = TemplateReader(file, edits, littleEndian = true)
        val out = ArrayList<Field>()
        val version = r.bytes(4, 3).toString(Charsets.US_ASCII).trim()
        val checksum = r.u32(8)
        val fileSize = r.u32(32)
        val headerSize = r.u32(36)
        val endianTag = r.u32(40)
        val linkSize = r.u32(44)
        val linkOff = r.u32(48)
        val mapOff = r.u32(52)
        val stringIdsSize = r.u32(56)
        val stringIdsOff = r.u32(60)
        val typeIdsSize = r.u32(64)
        val typeIdsOff = r.u32(68)
        val protoIdsSize = r.u32(72)
        val protoIdsOff = r.u32(76)
        val fieldIdsSize = r.u32(80)
        val fieldIdsOff = r.u32(84)
        val methodIdsSize = r.u32(88)
        val methodIdsOff = r.u32(92)
        val classDefsSize = r.u32(96)
        val classDefsOff = r.u32(100)
        val dataSize = r.u32(104)
        val dataOff = r.u32(108)

        val hdrKids = listOf(
            Field("magic", 0, 8, "dex\\n$version\\0"),
            Field("checksum", 8, 4, hexBE(checksum, 4), note = "adler32 of rest of file"),
            Field("signature", 12, 20, "SHA-1 of rest of file"),
            Field("file_size", 32, 4, fileSize.toString()),
            Field("header_size", 36, 4, headerSize.toString()),
            Field("endian_tag", 40, 4, if (endianTag == 0x12345678L) "LE (0x12345678)" else hexBE(endianTag, 4)),
            Field("link_size", 44, 4, linkSize.toString()),
            Field("link_off", 48, 4, hexBE(linkOff, 4)),
            Field("map_off", 52, 4, hexBE(mapOff, 4)),
            Field("string_ids_size", 56, 4, stringIdsSize.toString()),
            Field("string_ids_off", 60, 4, hexBE(stringIdsOff, 4)),
            Field("type_ids_size", 64, 4, typeIdsSize.toString()),
            Field("type_ids_off", 68, 4, hexBE(typeIdsOff, 4)),
            Field("proto_ids_size", 72, 4, protoIdsSize.toString()),
            Field("proto_ids_off", 76, 4, hexBE(protoIdsOff, 4)),
            Field("field_ids_size", 80, 4, fieldIdsSize.toString()),
            Field("field_ids_off", 84, 4, hexBE(fieldIdsOff, 4)),
            Field("method_ids_size", 88, 4, methodIdsSize.toString()),
            Field("method_ids_off", 92, 4, hexBE(methodIdsOff, 4)),
            Field("class_defs_size", 96, 4, classDefsSize.toString()),
            Field("class_defs_off", 100, 4, hexBE(classDefsOff, 4)),
            Field("data_size", 104, 4, dataSize.toString()),
            Field("data_off", 108, 4, hexBE(dataOff, 4)),
        )
        out += Field("DEX header", 0, 112, "version=$version  size=$fileSize", children = hdrKids)

        out += Field(
            "string_ids", stringIdsOff, stringIdsSize * 4, "$stringIdsSize entries",
            note = "4-byte offsets into data"
        )
        out += Field(
            "type_ids", typeIdsOff, typeIdsSize * 4, "$typeIdsSize entries",
            note = "indices into string_ids"
        )
        out += Field(
            "proto_ids", protoIdsOff, protoIdsSize * 12, "$protoIdsSize entries",
            note = "12 B each"
        )
        out += Field(
            "field_ids", fieldIdsOff, fieldIdsSize * 8, "$fieldIdsSize entries",
            note = "8 B each"
        )
        out += Field(
            "method_ids", methodIdsOff, methodIdsSize * 8, "$methodIdsSize entries",
            note = "8 B each"
        )
        out += Field(
            "class_defs", classDefsOff, classDefsSize * 32, "$classDefsSize classes",
            note = "32 B each"
        )
        out += Field("data", dataOff, dataSize, "$dataSize bytes")
        if (mapOff in 0..r.size) {
            out += Field("map_list", mapOff, 0, "see data section")
        }
        return out
    }
}

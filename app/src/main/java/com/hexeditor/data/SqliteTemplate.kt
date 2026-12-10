package com.hexeditor.data

/** SQLite 3 database header (100 bytes, big-endian integers). */
object SqliteTemplate : FileTemplate {
    override val id = "sqlite"
    override val label = "SQLite database"

    private val MAGIC = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)

    override fun matches(header: ByteArray): Boolean {
        if (header.size < MAGIC.size) return false
        for (i in MAGIC.indices) if (header[i] != MAGIC[i]) return false
        return true
    }

    override suspend fun parse(file: HexFile, edits: EditBuffer): List<Field> {
        val r = TemplateReader(file, edits, littleEndian = false)
        val out = ArrayList<Field>()
        val pageSizeRaw = r.u16(16)
        val pageSize = if (pageSizeRaw == 1) 65536 else pageSizeRaw
        val writeV = r.u8(18)
        val readV = r.u8(19)
        val reserved = r.u8(20)
        val maxFrac = r.u8(21)
        val minFrac = r.u8(22)
        val leafFrac = r.u8(23)
        val fileChg = r.u32(24)
        val dbPages = r.u32(28)
        val freelistFirst = r.u32(32)
        val freelistCount = r.u32(36)
        val schemaCookie = r.u32(40)
        val schemaFormat = r.u32(44)
        val cacheSize = r.u32(48)
        val largestRoot = r.u32(52)
        val encoding = r.u32(56)
        val userVersion = r.u32(60)
        val incrVacuum = r.u32(64)
        val appId = r.u32(68)
        val versionValid = r.u32(92)
        val sqliteVersion = r.u32(96)

        val kids = listOf(
            Field("magic", 0, 16, "SQLite format 3\\0"),
            Field("page size", 16, 2, "$pageSize"),
            Field("file format write", 18, 1, writeV.toString()),
            Field("file format read", 19, 1, readV.toString()),
            Field("reserved space", 20, 1, reserved.toString()),
            Field("max embedded payload frac", 21, 1, maxFrac.toString()),
            Field("min embedded payload frac", 22, 1, minFrac.toString()),
            Field("leaf payload frac", 23, 1, leafFrac.toString()),
            Field("file change counter", 24, 4, fileChg.toString()),
            Field("database size (pages)", 28, 4, dbPages.toString()),
            Field("freelist: first page", 32, 4, freelistFirst.toString()),
            Field("freelist: total pages", 36, 4, freelistCount.toString()),
            Field("schema cookie", 40, 4, schemaCookie.toString()),
            Field("schema format", 44, 4, schemaFormat.toString()),
            Field("default page cache size", 48, 4, cacheSize.toString()),
            Field("largest root btree", 52, 4, largestRoot.toString()),
            Field("text encoding", 56, 4, encodingName(encoding)),
            Field("user version", 60, 4, userVersion.toString()),
            Field("incremental vacuum", 64, 4, incrVacuum.toString()),
            Field("application id", 68, 4, hexBE(appId, 4)),
            Field("reserved zero", 72, 20, "zero padding"),
            Field("version-valid-for", 92, 4, versionValid.toString()),
            Field("SQLITE_VERSION_NUMBER", 96, 4,
                "%d (%s)".format(sqliteVersion, versionNumberToString(sqliteVersion))),
        )
        out += Field(
            "SQLite header", 0, 100,
            "pageSize=$pageSize  pages=$dbPages  enc=${encodingName(encoding)}",
            children = kids,
        )
        // Rough data map: everything else is a chain of pages of size `pageSize`.
        out += Field("Pages", 100, r.size - 100, "page ≤ $pageSize B")
        return out
    }

    private fun encodingName(e: Long) = when (e) {
        1L -> "1 (UTF-8)"
        2L -> "2 (UTF-16le)"
        3L -> "3 (UTF-16be)"
        else -> e.toString()
    }

    private fun versionNumberToString(n: Long): String {
        if (n <= 0) return "?"
        val major = n / 1_000_000
        val minor = (n / 1000) % 1000
        val patch = n % 1000
        return "$major.$minor.$patch"
    }
}

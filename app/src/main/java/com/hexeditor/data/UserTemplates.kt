package com.hexeditor.data

import android.content.Context
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Loads user-authored templates from the app's private files dir.
 * Templates use a tiny line-based format so power users can add their
 * own without rebuilding the APK. Example:
 *
 *   name=My Format
 *   id=myformat
 *   magic=7F 45 4C 46
 *   le=true
 *   group Header
 *     u32  magic   "Magic number"
 *     u16  version "Version"
 *     str  name 8  "Name"
 *     skip 4       "Reserved"
 *   end
 *
 * Supported types: u8, u16, u32, u64, i8, i16, i32, i64, str <n>, skip <n>.
 * Magic-prefix matching runs against the first bytes of the file.
 */
object UserTemplates {

    data class Loaded(
        val template: FileTemplate,
        val source: File,
    )

    fun templatesDir(ctx: Context): File =
        File(ctx.filesDir, "templates").apply { mkdirs() }

    fun loadAll(ctx: Context): List<Loaded> {
        val dir = templatesDir(ctx)
        val out = ArrayList<Loaded>()
        for (f in dir.listFiles { _, name -> name.endsWith(".hxt", ignoreCase = true) } ?: emptyArray()) {
            runCatching { parse(f) }.getOrNull()?.let { out.add(Loaded(it, f)) }
        }
        return out
    }

    fun install(ctx: Context, filename: String, bytes: ByteArray): File {
        val safe = filename.replace(Regex("[^A-Za-z0-9._-]"), "_")
            .ifBlank { "template.hxt" }
        val file = if (safe.endsWith(".hxt", ignoreCase = true)) safe else "$safe.hxt"
        val out = File(templatesDir(ctx), file)
        out.writeBytes(bytes)
        return out
    }

    private enum class FieldKind { U8, U16, U32, U64, I8, I16, I32, I64, Str, Skip }
    private data class ParsedField(val kind: FieldKind, val label: String, val size: Int)

    private fun parse(file: File): FileTemplate {
        var name = file.nameWithoutExtension
        var _id = file.nameWithoutExtension.lowercase()
        var magic: ByteArray? = null
        var little = true
        val groups = mutableListOf<Pair<String, MutableList<ParsedField>>>()
        var currentGroup: MutableList<ParsedField>? = null

        fun topLevel(): MutableList<ParsedField> {
            if (currentGroup == null) {
                val g = mutableListOf<ParsedField>()
                groups.add("Fields" to g)
                currentGroup = g
            }
            return currentGroup!!
        }

        for (rawLine in file.readLines()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            when {
                line.startsWith("name=", ignoreCase = true) -> name = line.substringAfter('=').trim()
                line.startsWith("id=", ignoreCase = true) -> _id = line.substringAfter('=').trim().lowercase()
                line.startsWith("magic=", ignoreCase = true) ->
                    magic = parseHexBytes(line.substringAfter('='))
                line.startsWith("le=", ignoreCase = true) ->
                    little = line.substringAfter('=').trim().equals("true", ignoreCase = true)
                line.startsWith("group ", ignoreCase = true) -> {
                    val g = mutableListOf<ParsedField>()
                    groups.add(line.substringAfter(' ').trim() to g)
                    currentGroup = g
                }
                line.equals("end", ignoreCase = true) -> currentGroup = null
                else -> parseField(line)?.let { topLevel().add(it) }
            }
        }

        val header = magic
        val label = name
        val id2 = _id
        val le = little
        val _groups = groups.toList()

        return object : FileTemplate {
            override val id: String = id2
            override val label: String = label
            override fun matches(h: ByteArray): Boolean {
                val m = header ?: return false
                if (h.size < m.size) return false
                for (i in m.indices) if (h[i] != m[i]) return false
                return true
            }
            override suspend fun parse(file: HexFile, edits: EditBuffer): List<Field> {
                val reader = TemplateReader(file, edits, littleEndian = le)
                val out = mutableListOf<Field>()
                var cursor = 0L
                for ((gname, gfields) in _groups) {
                    val startAt = cursor
                    val children = mutableListOf<Field>()
                    for (pf in gfields) {
                        val fieldStart = cursor
                        val (text, consumed) = readField(reader, pf, cursor)
                        children.add(Field(pf.label, fieldStart, consumed.toLong(), text))
                        cursor += consumed
                    }
                    out.add(Field(gname, startAt, cursor - startAt, "", children = children))
                }
                return out
            }
        }
    }

    private suspend fun readField(r: TemplateReader, pf: ParsedField, at: Long): Pair<String, Int> {
        return when (pf.kind) {
            FieldKind.U8 -> r.u8(at).toString() to 1
            FieldKind.U16 -> r.u16(at).toString() to 2
            FieldKind.U32 -> r.u32(at).toString() to 4
            FieldKind.U64 -> r.u64(at).toString() to 8
            FieldKind.I8 -> {
                val b = r.bytes(at, 1); val v = if (b.isEmpty()) 0 else b[0].toInt(); (v).toString() to 1
            }
            FieldKind.I16 -> {
                val b = r.bytes(at, 2); if (b.size < 2) "0" to 2 else
                    ByteBuffer.wrap(b).order(r.order()).short.toInt().toString() to 2
            }
            FieldKind.I32 -> {
                val b = r.bytes(at, 4); if (b.size < 4) "0" to 4 else
                    ByteBuffer.wrap(b).order(r.order()).int.toString() to 4
            }
            FieldKind.I64 -> {
                val b = r.bytes(at, 8); if (b.size < 8) "0" to 8 else
                    ByteBuffer.wrap(b).order(r.order()).long.toString() to 8
            }
            FieldKind.Str -> {
                val b = r.bytes(at, pf.size)
                String(b, Charsets.ISO_8859_1).trimEnd('\u0000') to pf.size
            }
            FieldKind.Skip -> "<skip ${pf.size}>" to pf.size
        }
    }

    private fun parseField(line: String): ParsedField? {
        val tokens = line.split(Regex("\\s+")).toMutableList()
        if (tokens.isEmpty()) return null
        val typ = tokens.removeAt(0).lowercase()
        val kind = when (typ) {
            "u8" -> FieldKind.U8; "u16" -> FieldKind.U16; "u32" -> FieldKind.U32; "u64" -> FieldKind.U64
            "i8" -> FieldKind.I8; "i16" -> FieldKind.I16; "i32" -> FieldKind.I32; "i64" -> FieldKind.I64
            "str" -> FieldKind.Str
            "skip" -> FieldKind.Skip
            else -> return null
        }
        val size: Int
        val name: String
        when (kind) {
            FieldKind.Str -> {
                val nm = tokens.removeAt(0)
                val sz = tokens.removeAt(0).toIntOrNull() ?: return null
                name = unquote(tokens.joinToString(" ").ifEmpty { nm })
                size = sz
            }
            FieldKind.Skip -> {
                val sz = tokens.removeAt(0).toIntOrNull() ?: return null
                size = sz
                name = unquote(tokens.joinToString(" ").ifEmpty { "Padding" })
            }
            else -> {
                val nm = tokens.removeAt(0)
                size = 0
                name = unquote(tokens.joinToString(" ").ifEmpty { nm })
            }
        }
        return ParsedField(kind, name, size)
    }

    private fun unquote(s: String): String = s.trim().trim('"')

    private fun parseHexBytes(s: String): ByteArray? {
        val cleaned = s.filter { !it.isWhitespace() && it != ':' && it != '-' && it != ',' }
        if (cleaned.isEmpty() || cleaned.length % 2 != 0) return null
        val out = ByteArray(cleaned.length / 2)
        var i = 0
        while (i < cleaned.length) {
            val hi = Character.digit(cleaned[i], 16)
            val lo = Character.digit(cleaned[i + 1], 16)
            if (hi < 0 || lo < 0) return null
            out[i / 2] = ((hi shl 4) or lo).toByte()
            i += 2
        }
        return out
    }
}

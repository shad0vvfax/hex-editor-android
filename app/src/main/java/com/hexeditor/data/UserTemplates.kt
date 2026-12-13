package com.hexeditor.data

import android.content.Context
import java.io.File
import java.nio.ByteBuffer

/**
 * Loads user-authored templates from the app's private files dir.
 * Templates use a small line-based DSL — sequential fields, named
 * groups, loops, conditionals, and absolute/relative seeks — so power
 * users can parse non-trivial formats (chunked containers, offset
 * tables, variant headers) without rebuilding the APK.
 *
 * The full reference lives at docs/templates.md in the repository.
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
            runCatching { parseTemplate(f) }.getOrNull()?.let { out.add(Loaded(it, f)) }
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

    // ---- AST ----------------------------------------------------------
    // Node kinds that the parser produces and the executor walks.

    private enum class FieldKind { U8, U16, U32, U64, I8, I16, I32, I64, X8, X16, X32, X64, Str }

    private sealed class Node
    private data class FieldN(val kind: FieldKind, val label: String, val size: Int, val name: String?) : Node()
    private data class SkipN(val amount: Expr) : Node()
    private data class AtN(val addr: Expr, val relative: Boolean) : Node()
    private data class GroupN(val label: String, val body: List<Node>) : Node()
    private data class LoopN(val count: Expr, val body: List<Node>) : Node()
    private data class WhileN(val cond: Cond, val body: List<Node>) : Node()
    private data class IfN(val cond: Cond, val thenBody: List<Node>, val elseBody: List<Node>) : Node()
    private object BreakN : Node()

    private sealed class Expr
    private data class Lit(val v: Long) : Expr()
    private data class Ref(val name: String) : Expr()

    private enum class Op { EQ, NE, LT, LE, GT, GE, BIT }
    private data class Cond(val lhs: Expr, val op: Op, val rhs: Expr)

    // ---- Parser -------------------------------------------------------

    private class LineScanner(private val lines: List<String>) {
        var i = 0
        fun hasNext() = i < lines.size
        fun next(): String = lines[i++]
    }

    private class Parsed(
        val name: String,
        val id: String,
        val magic: ByteArray?,
        val littleEndian: Boolean,
        val body: List<Node>,
    )

    private fun parseTemplate(file: File): FileTemplate {
        var name = file.nameWithoutExtension
        var id = file.nameWithoutExtension.lowercase()
        var magic: ByteArray? = null
        var little = true

        // Strip comments + blanks once; the block parser walks the result.
        val raw = file.readLines().map { it.trim() }
        val cleaned = ArrayList<String>(raw.size)
        for (line in raw) {
            if (line.isEmpty() || line.startsWith("#")) continue
            when {
                line.startsWith("name=", ignoreCase = true) ->
                    name = line.substringAfter('=').trim()
                line.startsWith("id=", ignoreCase = true) ->
                    id = line.substringAfter('=').trim().lowercase()
                line.startsWith("magic=", ignoreCase = true) ->
                    magic = parseHexBytes(line.substringAfter('='))
                line.startsWith("le=", ignoreCase = true) ->
                    little = line.substringAfter('=').trim().equals("true", ignoreCase = true)
                else -> cleaned.add(line)
            }
        }

        val sc = LineScanner(cleaned)
        val (body, _) = parseBlock(sc, setOf())  // no stop token at top level
        val parsed = Parsed(name, id, magic, little, body)
        return buildTemplate(parsed)
    }

    /**
     * Parse a block of nodes until we hit one of [stopTokens] (or EOF).
     * Returns (nodes, stopping keyword — empty at EOF).
     */
    private fun parseBlock(sc: LineScanner, stopTokens: Set<String>): Pair<List<Node>, String> {
        val out = ArrayList<Node>()
        while (sc.hasNext()) {
            val line = sc.next()
            val first = line.substringBefore(' ').lowercase()
            if (first in stopTokens) return out to first
            when (first) {
                "group" -> {
                    val label = line.substringAfter(' ').trim().ifEmpty { "Group" }
                    val (body, _) = parseBlock(sc, setOf("end"))
                    out.add(GroupN(label, body))
                }
                "loop" -> {
                    val expr = parseExpr(line.substringAfter(' ').trim())
                        ?: throw IllegalArgumentException("loop: missing count")
                    val (body, _) = parseBlock(sc, setOf("end"))
                    out.add(LoopN(expr, body))
                }
                "while" -> {
                    val cond = parseCond(line.substringAfter(' ').trim())
                        ?: throw IllegalArgumentException("while: bad condition")
                    val (body, _) = parseBlock(sc, setOf("end"))
                    out.add(WhileN(cond, body))
                }
                "if" -> {
                    val cond = parseCond(line.substringAfter(' ').trim())
                        ?: throw IllegalArgumentException("if: bad condition")
                    val (thenBody, stop) = parseBlock(sc, setOf("else", "end"))
                    val elseBody: List<Node> = if (stop == "else") {
                        val (eb, _) = parseBlock(sc, setOf("end"))
                        eb
                    } else emptyList()
                    out.add(IfN(cond, thenBody, elseBody))
                }
                "break" -> out.add(BreakN)
                "at" -> {
                    val rest = line.substringAfter(' ').trim()
                    val relative = rest.startsWith("+")
                    val expr = parseExpr(if (relative) rest.drop(1).trim() else rest)
                        ?: throw IllegalArgumentException("at: bad address")
                    out.add(AtN(expr, relative))
                }
                "skip" -> {
                    val rest = line.substringAfter(' ').trim()
                    // Keep legacy behaviour: `skip N "label"` emits a padding
                    // field; `skip <expr>` without a label just advances.
                    val tokens = rest.split(Regex("\\s+"), limit = 2)
                    val amt = parseExpr(tokens[0])
                        ?: throw IllegalArgumentException("skip: bad amount")
                    if (amt is Lit) {
                        val label = if (tokens.size > 1) unquote(tokens[1]) else "Padding"
                        out.add(FieldN(FieldKind.Str, label, amt.v.toInt().coerceAtLeast(0), null))
                    } else {
                        out.add(SkipN(amt))
                    }
                }
                else -> parseField(line)?.let { out.add(it) }
            }
        }
        return out to ""
    }

    /** `<type> [<name>] [size] ["label"]` → FieldN. A bare quoted first
     *  token is treated as the label with no variable name. */
    private fun parseField(line: String): FieldN? {
        val tokens = line.split(Regex("\\s+")).toMutableList()
        if (tokens.isEmpty()) return null
        val typ = tokens.removeAt(0).lowercase()
        val base = when (typ) {
            "u8" -> FieldKind.U8;  "u16" -> FieldKind.U16; "u32" -> FieldKind.U32; "u64" -> FieldKind.U64
            "i8" -> FieldKind.I8;  "i16" -> FieldKind.I16; "i32" -> FieldKind.I32; "i64" -> FieldKind.I64
            "x8" -> FieldKind.X8;  "x16" -> FieldKind.X16; "x32" -> FieldKind.X32; "x64" -> FieldKind.X64
            "str" -> FieldKind.Str
            else -> return null
        }
        if (tokens.isEmpty()) return null
        val varName: String? = if (tokens[0].startsWith("\"")) null
        else tokens.removeAt(0)
        val size = if (base == FieldKind.Str) {
            if (tokens.isEmpty()) return null
            tokens.removeAt(0).toIntOrNull() ?: return null
        } else 0
        val label = when {
            tokens.isNotEmpty() -> unquote(tokens.joinToString(" "))
            varName != null -> varName
            else -> "Field"
        }
        return FieldN(base, label, size, varName)
    }

    private fun parseExpr(s: String): Expr? {
        val t = s.trim()
        if (t.isEmpty()) return null
        val n = parseNumber(t)
        if (n != null) return Lit(n)
        if (t.all { it.isLetterOrDigit() || it == '_' }) return Ref(t)
        return null
    }

    private fun parseNumber(t: String): Long? {
        val lower = t.lowercase()
        return runCatching {
            when {
                lower.startsWith("0x") -> java.lang.Long.parseLong(lower.drop(2), 16)
                lower.startsWith("-0x") -> -java.lang.Long.parseLong(lower.drop(3), 16)
                else -> lower.toLong()
            }
        }.getOrNull()
    }

    /** `LHS OP RHS`. OP is one of `== != < <= > >= &`. */
    private fun parseCond(s: String): Cond? {
        // Order matters: match 2-char ops before single-char.
        val ops = listOf("==" to Op.EQ, "!=" to Op.NE, "<=" to Op.LE, ">=" to Op.GE,
                         "<" to Op.LT, ">" to Op.GT, "&" to Op.BIT)
        for ((sym, op) in ops) {
            val idx = s.indexOf(sym)
            if (idx > 0) {
                val lhs = parseExpr(s.substring(0, idx).trim()) ?: return null
                val rhs = parseExpr(s.substring(idx + sym.length).trim()) ?: return null
                return Cond(lhs, op, rhs)
            }
        }
        return null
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

    // ---- Executor -----------------------------------------------------

    private class BreakSignal : RuntimeException() {
        override fun fillInStackTrace() = this  // cheap — control flow only
    }

    private class ExecCtx(
        val reader: TemplateReader,
        var cursor: Long,
        val vars: HashMap<String, Long> = HashMap(),
        var fieldsLeft: Int = 100_000,
        var depthLeft: Int = 32,
    )

    private fun buildTemplate(p: Parsed): FileTemplate = object : FileTemplate {
        override val id: String = p.id
        override val label: String = p.name
        override fun matches(header: ByteArray): Boolean {
            val m = p.magic ?: return false
            if (header.size < m.size) return false
            for (i in m.indices) if (header[i] != m[i]) return false
            return true
        }
        override suspend fun parse(file: HexFile, edits: EditBuffer): List<Field> {
            val reader = TemplateReader(file, edits, littleEndian = p.littleEndian)
            val ctx = ExecCtx(reader = reader, cursor = 0L)
            val out = ArrayList<Field>()
            execute(p.body, ctx, out)
            return out
        }
    }

    private suspend fun execute(nodes: List<Node>, ctx: ExecCtx, out: MutableList<Field>) {
        if (ctx.depthLeft <= 0) return
        ctx.depthLeft--
        try {
            for (n in nodes) execOne(n, ctx, out)
        } finally {
            ctx.depthLeft++
        }
    }

    private suspend fun execOne(n: Node, ctx: ExecCtx, out: MutableList<Field>) {
        when (n) {
            is FieldN -> execField(n, ctx, out)
            is SkipN -> ctx.cursor += eval(n.amount, ctx)
            is AtN -> {
                val v = eval(n.addr, ctx)
                ctx.cursor = if (n.relative) ctx.cursor + v else v
            }
            is GroupN -> {
                val startAt = ctx.cursor
                val children = ArrayList<Field>()
                execute(n.body, ctx, children)
                if (ctx.fieldsLeft > 0) {
                    out.add(Field(n.label, startAt, ctx.cursor - startAt, "", children = children))
                    ctx.fieldsLeft--
                }
            }
            is LoopN -> {
                val count = eval(n.count, ctx).toInt().coerceIn(0, 10_000)
                var i = 0
                try {
                    while (i < count) { execute(n.body, ctx, out); i++ }
                } catch (_: BreakSignal) { /* exit loop */ }
            }
            is WhileN -> {
                var iter = 0
                try {
                    while (iter < 10_000 && evalCond(n.cond, ctx)) {
                        val before = ctx.cursor
                        execute(n.body, ctx, out)
                        // Must advance cursor each iteration — otherwise a
                        // typo can lock the parser.
                        if (ctx.cursor == before) break
                        iter++
                    }
                } catch (_: BreakSignal) { /* exit loop */ }
            }
            is IfN -> {
                val body = if (evalCond(n.cond, ctx)) n.thenBody else n.elseBody
                execute(body, ctx, out)
            }
            is BreakN -> throw BreakSignal()
        }
    }

    private suspend fun execField(f: FieldN, ctx: ExecCtx, out: MutableList<Field>) {
        if (ctx.fieldsLeft <= 0) return
        ctx.fieldsLeft--
        val r = ctx.reader
        val at = ctx.cursor
        val (text, consumed, value) = when (f.kind) {
            FieldKind.U8  -> { val v = r.u8(at).toLong();  Triple(v.toString(), 1, v) }
            FieldKind.U16 -> { val v = r.u16(at).toLong(); Triple(v.toString(), 2, v) }
            FieldKind.U32 -> { val v = r.u32(at);          Triple(v.toString(), 4, v) }
            FieldKind.U64 -> { val v = r.u64(at);          Triple(v.toString(), 8, v) }
            FieldKind.X8  -> { val v = r.u8(at).toLong();  Triple(fmtHex(v, 1), 1, v) }
            FieldKind.X16 -> { val v = r.u16(at).toLong(); Triple(fmtHex(v, 2), 2, v) }
            FieldKind.X32 -> { val v = r.u32(at);          Triple(fmtHex(v, 4), 4, v) }
            FieldKind.X64 -> { val v = r.u64(at);          Triple(fmtHex(v, 8), 8, v) }
            FieldKind.I8  -> { val b = r.bytes(at, 1); val v = if (b.isEmpty()) 0L else b[0].toLong(); Triple(v.toString(), 1, v) }
            FieldKind.I16 -> { val b = r.bytes(at, 2); val v = if (b.size < 2) 0L else ByteBuffer.wrap(b).order(r.order()).short.toLong(); Triple(v.toString(), 2, v) }
            FieldKind.I32 -> { val b = r.bytes(at, 4); val v = if (b.size < 4) 0L else ByteBuffer.wrap(b).order(r.order()).int.toLong(); Triple(v.toString(), 4, v) }
            FieldKind.I64 -> { val b = r.bytes(at, 8); val v = if (b.size < 8) 0L else ByteBuffer.wrap(b).order(r.order()).long; Triple(v.toString(), 8, v) }
            FieldKind.Str -> {
                val b = r.bytes(at, f.size)
                val s = String(b, Charsets.ISO_8859_1).trimEnd('\u0000')
                // No variable value for strings (would need a hash).
                Triple(s, f.size, 0L)
            }
        }
        if (f.name != null && f.kind != FieldKind.Str) ctx.vars[f.name] = value
        out.add(Field(f.label, at, consumed.toLong(), text))
        ctx.cursor += consumed
    }

    private fun eval(e: Expr, ctx: ExecCtx): Long = when (e) {
        is Lit -> e.v
        is Ref -> when (e.name.lowercase()) {
            "cursor" -> ctx.cursor
            "filesize" -> ctx.reader.size
            else -> ctx.vars[e.name] ?: 0L
        }
    }

    private fun evalCond(c: Cond, ctx: ExecCtx): Boolean {
        val a = eval(c.lhs, ctx); val b = eval(c.rhs, ctx)
        return when (c.op) {
            Op.EQ -> a == b
            Op.NE -> a != b
            Op.LT -> a < b
            Op.LE -> a <= b
            Op.GT -> a > b
            Op.GE -> a >= b
            Op.BIT -> (a and b) != 0L
        }
    }

    private fun fmtHex(v: Long, bytes: Int): String =
        "0x" + v.toString(16).uppercase().padStart(bytes * 2, '0')
}

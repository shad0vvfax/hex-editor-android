package com.hexeditor.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** One named region in a parsed binary. Tree-shaped. */
data class Field(
    val name: String,
    val offset: Long,
    val size: Long,
    val value: String,
    val note: String? = null,
    val children: List<Field> = emptyList(),
) {
    val end: Long get() = offset + size - 1
}

/**
 * A hand-coded parser for one file format. Must be cheap to [matches]
 * (it only sees the first ~64 bytes); [parse] may read more, but has
 * to return quickly or in bounded time so the UI can show results.
 */
interface FileTemplate {
    val id: String
    val label: String
    fun matches(header: ByteArray): Boolean
    suspend fun parse(file: HexFile, edits: EditBuffer): List<Field>
}

/** Convenience reader with endian-aware integer reads, overlaying edits. */
class TemplateReader(
    private val file: HexFile,
    private val edits: EditBuffer,
    var littleEndian: Boolean = true,
) {
    val size: Long get() = file.size

    suspend fun bytes(offset: Long, length: Int): ByteArray = withContext(Dispatchers.IO) {
        if (offset < 0 || offset >= file.size || length <= 0) return@withContext ByteArray(0)
        val clamped = length.coerceAtMost((file.size - offset).toInt())
        val data = file.read(offset, clamped)
        edits.applyTo(data, offset)
        data
    }

    suspend fun u8(offset: Long): Int {
        val b = bytes(offset, 1)
        return if (b.isEmpty()) 0 else b[0].toInt() and 0xFF
    }

    suspend fun u16(offset: Long): Int {
        val b = bytes(offset, 2)
        if (b.size < 2) return 0
        val bb = ByteBuffer.wrap(b).order(order())
        return bb.short.toInt() and 0xFFFF
    }

    suspend fun u32(offset: Long): Long {
        val b = bytes(offset, 4)
        if (b.size < 4) return 0
        val bb = ByteBuffer.wrap(b).order(order())
        return bb.int.toLong() and 0xFFFFFFFFL
    }

    suspend fun u64(offset: Long): Long {
        val b = bytes(offset, 8)
        if (b.size < 8) return 0
        return ByteBuffer.wrap(b).order(order()).long
    }

    suspend fun asciiz(offset: Long, maxLen: Int): String {
        val b = bytes(offset, maxLen)
        val zero = b.indexOfFirst { it == 0.toByte() }
        val end = if (zero >= 0) zero else b.size
        val sb = StringBuilder(end)
        for (i in 0 until end) {
            val c = b[i].toInt() and 0xFF
            sb.append(if (c in 0x20..0x7E) c.toChar() else '·')
        }
        return sb.toString()
    }

    fun order() = if (littleEndian) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN
}

object Templates {
    val all: List<FileTemplate> = listOf(
        PngTemplate,
        ElfTemplate,
        PeTemplate,
        ZipTemplate,
    )

    suspend fun detect(file: HexFile): FileTemplate? {
        val header = withContext(Dispatchers.IO) { file.read(0L, 64) }
        return all.firstOrNull { it.matches(header) }
    }
}

internal fun hexBE(n: Long, bytes: Int = 4): String =
    "0x${n.toString(16).uppercase().padStart(bytes * 2, '0')}"

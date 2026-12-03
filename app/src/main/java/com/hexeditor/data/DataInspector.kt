package com.hexeditor.data

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

/** Decoded views of the bytes starting at the cursor. */
data class InspectedValues(
    val offset: Long,
    val binary: String,
    val int8: String,
    val uint8: String,
    val int16: String,
    val uint16: String,
    val int32: String,
    val uint32: String,
    val int64: String,
    val uint64: String,
    val float32: String,
    val float64: String,
    val ascii: String,
    val utf8: String,
    val utf16: String,
    val littleEndian: Boolean,
)

object DataInspector {

    fun inspect(window: ByteArray, offset: Long, littleEndian: Boolean): InspectedValues {
        val order = if (littleEndian) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN
        val bb = ByteBuffer.wrap(window).order(order)

        fun have(n: Int) = window.size >= n

        val b0 = if (window.isNotEmpty()) window[0].toInt() and 0xFF else -1
        val bin = if (b0 >= 0) b0.toString(2).padStart(8, '0') else "—"
        val int8 = if (window.isNotEmpty()) window[0].toInt().toString() else "—"
        val uint8 = if (b0 >= 0) b0.toString() else "—"
        val int16 = if (have(2)) bb.getShort(0).toInt().toString() else "—"
        val uint16 = if (have(2)) (bb.getShort(0).toInt() and 0xFFFF).toString() else "—"
        val int32 = if (have(4)) bb.getInt(0).toString() else "—"
        val uint32 = if (have(4)) (bb.getInt(0).toLong() and 0xFFFFFFFFL).toString() else "—"
        val int64 = if (have(8)) bb.getLong(0).toString() else "—"
        val uint64 = if (have(8)) java.lang.Long.toUnsignedString(bb.getLong(0)) else "—"
        val f32 = if (have(4)) prettyFloat(bb.getFloat(0).toDouble()) else "—"
        val f64 = if (have(8)) prettyFloat(bb.getDouble(0)) else "—"

        val ascii = asciiString(window, maxBytes = 16)
        val utf8 = utf8String(window, maxBytes = 32)
        val utf16 = utf16String(window, maxBytes = 32, littleEndian)

        return InspectedValues(
            offset = offset,
            binary = bin,
            int8 = int8, uint8 = uint8,
            int16 = int16, uint16 = uint16,
            int32 = int32, uint32 = uint32,
            int64 = int64, uint64 = uint64,
            float32 = f32, float64 = f64,
            ascii = ascii, utf8 = utf8, utf16 = utf16,
            littleEndian = littleEndian,
        )
    }

    private fun prettyFloat(v: Double): String {
        if (v.isNaN()) return "NaN"
        if (v.isInfinite()) return if (v > 0) "+Inf" else "-Inf"
        return "%g".format(v)
    }

    private fun asciiString(data: ByteArray, maxBytes: Int): String {
        if (data.isEmpty()) return "—"
        val n = data.size.coerceAtMost(maxBytes)
        val sb = StringBuilder(n)
        for (i in 0 until n) {
            val c = data[i].toInt() and 0xFF
            sb.append(if (c in 0x20..0x7E) c.toChar() else '·')
        }
        return sb.toString()
    }

    private fun utf8String(data: ByteArray, maxBytes: Int): String {
        if (data.isEmpty()) return "—"
        val slice = data.copyOf(data.size.coerceAtMost(maxBytes))
        return runCatching { String(slice, StandardCharsets.UTF_8).replace('\u0000', '·') }
            .getOrDefault("—")
    }

    private fun utf16String(data: ByteArray, maxBytes: Int, little: Boolean): String {
        if (data.size < 2) return "—"
        val slice = data.copyOf((data.size and 1.inv()).coerceAtMost(maxBytes))
        val cs = if (little) StandardCharsets.UTF_16LE else StandardCharsets.UTF_16BE
        return runCatching { String(slice, cs).replace('\u0000', '·') }
            .getOrDefault("—")
    }
}

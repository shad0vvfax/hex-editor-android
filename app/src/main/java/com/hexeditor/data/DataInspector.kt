package com.hexeditor.data

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.TimeZone
import java.util.zip.CRC32

/** Decoded views of the bytes starting at [offset]. */
data class InspectedValues(
    val offset: Long,
    val selectionSize: Long,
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
    val crc32: String,
    val byteSum: String,
    val unixEpochSec: String,
    val unixEpochMs: String,
    val winFiletime: String,
    val dosDateTime: String,
    val macEpochSec: String,
    val guidWindows: String,
    val guidCanonical: String,
    val littleEndian: Boolean,
)

object DataInspector {

    fun inspect(
        window: ByteArray,
        offset: Long,
        littleEndian: Boolean,
        selectionSize: Long = 0,
    ): InspectedValues {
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

        val isSel = selectionSize > 0
        val asciiCap = if (isSel) 64 else 16
        val utf8Cap = if (isSel) 128 else 32
        val utf16Cap = if (isSel) 128 else 32

        val ascii = asciiString(window, maxBytes = asciiCap)
        val utf8 = utf8String(window, maxBytes = utf8Cap)
        val utf16 = utf16String(window, maxBytes = utf16Cap, littleEndian)

        val crc = if (isSel && window.isNotEmpty()) {
            val c = CRC32().apply { update(window) }
            "0x%08X".format(c.value)
        } else "—"

        val sum = if (isSel && window.isNotEmpty()) {
            var s = 0L
            for (b in window) s += (b.toInt() and 0xFF)
            s.toString()
        } else "—"

        // Date/time decoders, all using the uint32/int64 at offset 0 of
        // the window. UTC is shown to keep the inspector reproducible.
        val unixSec = if (have(4)) prettyDate((bb.getInt(0).toLong() and 0xFFFFFFFFL) * 1000L) else "—"
        val unixMs = if (have(8)) prettyDate(bb.getLong(0)) else "—"
        val filetime = if (have(8)) prettyFiletime(bb.getLong(0)) else "—"
        val dosDT = if (have(4)) prettyDosDateTime(bb.getInt(0)) else "—"
        val macEp = if (have(4)) prettyDate(((bb.getInt(0).toLong() and 0xFFFFFFFFL) - MAC_UNIX_DELTA_SEC) * 1000L) else "—"

        val guidWin = if (have(16)) guidFrom(window, mixed = true) else "—"
        val guidCanon = if (have(16)) guidFrom(window, mixed = false) else "—"

        return InspectedValues(
            offset = offset,
            selectionSize = selectionSize,
            binary = bin,
            int8 = int8, uint8 = uint8,
            int16 = int16, uint16 = uint16,
            int32 = int32, uint32 = uint32,
            int64 = int64, uint64 = uint64,
            float32 = f32, float64 = f64,
            ascii = ascii, utf8 = utf8, utf16 = utf16,
            crc32 = crc, byteSum = sum,
            unixEpochSec = unixSec,
            unixEpochMs = unixMs,
            winFiletime = filetime,
            dosDateTime = dosDT,
            macEpochSec = macEp,
            guidWindows = guidWin,
            guidCanonical = guidCanon,
            littleEndian = littleEndian,
        )
    }

    private val UTC_FMT = SimpleDateFormat("yyyy-MM-dd HH:mm:ss 'UTC'").apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }
    // Seconds between 1970-01-01 (Unix) and 1904-01-01 (classic Mac).
    private const val MAC_UNIX_DELTA_SEC = -2082844800L
    // 100ns ticks between 1601-01-01 (FILETIME) and 1970-01-01 (Unix).
    private const val FILETIME_UNIX_DELTA = 11644473600L
    // Only accept dates inside this plausible range (year 1970..2300).
    private val PLAUSIBLE_MS = 0L..(10_000_000_000_000L)

    private fun prettyDate(ms: Long): String {
        if (ms !in PLAUSIBLE_MS) return "—"
        return UTC_FMT.format(Date(ms))
    }

    private fun prettyFiletime(ticks: Long): String {
        if (ticks <= 0) return "—"
        val ms = ticks / 10_000L - FILETIME_UNIX_DELTA * 1000L
        return prettyDate(ms)
    }

    /** DOS date (hi u16) + time (lo u16), MS-DOS packed layout. */
    private fun prettyDosDateTime(raw: Int): String {
        val time = raw and 0xFFFF
        val date = (raw ushr 16) and 0xFFFF
        val sec = (time and 0x1F) * 2
        val min = (time ushr 5) and 0x3F
        val hour = (time ushr 11) and 0x1F
        val day = date and 0x1F
        val month = (date ushr 5) and 0x0F
        val year = ((date ushr 9) and 0x7F) + 1980
        if (year < 1980 || year > 2107 || month !in 1..12 || day !in 1..31) return "—"
        return "%04d-%02d-%02d %02d:%02d:%02d".format(year, month, day, hour, min, sec)
    }

    /** Windows mixed-endian (Data1/2/3 little, Data4 big) vs canonical. */
    private fun guidFrom(w: ByteArray, mixed: Boolean): String {
        fun u(i: Int) = w[i].toInt() and 0xFF
        return if (mixed) {
            "%02X%02X%02X%02X-%02X%02X-%02X%02X-%02X%02X-%02X%02X%02X%02X%02X%02X".format(
                u(3), u(2), u(1), u(0),
                u(5), u(4),
                u(7), u(6),
                u(8), u(9),
                u(10), u(11), u(12), u(13), u(14), u(15),
            )
        } else {
            "%02X%02X%02X%02X-%02X%02X-%02X%02X-%02X%02X-%02X%02X%02X%02X%02X%02X".format(
                u(0), u(1), u(2), u(3),
                u(4), u(5),
                u(6), u(7),
                u(8), u(9),
                u(10), u(11), u(12), u(13), u(14), u(15),
            )
        }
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

package com.hexeditor.data

/**
 * Pure byte transforms used by the selection-wide editing commands.
 * All ops are in place on a copy of the selection's bytes; the
 * ViewModel feeds the result through EditBuffer.setBatch so each
 * run is one undo step.
 */
object BitOps {

    enum class Kind { Xor, And, Or, Not, ShiftLeft, ShiftRight, Reverse, SwapU16, SwapU32, SwapU64 }

    /**
     * Apply [kind] to [data] with the optional [key] / [shift]. [key] is
     * repeated across the data when it's shorter. Returns a new array;
     * the caller is responsible for diffing it against the originals for
     * the undo record.
     */
    fun apply(
        data: ByteArray,
        kind: Kind,
        key: ByteArray = ByteArray(0),
        shift: Int = 1,
    ): ByteArray {
        val out = data.copyOf()
        when (kind) {
            Kind.Xor -> keyed(out, key) { a, b -> (a xor b) }
            Kind.And -> keyed(out, key) { a, b -> (a and b) }
            Kind.Or  -> keyed(out, key) { a, b -> (a or b) }
            Kind.Not -> for (i in out.indices) out[i] = (out[i].toInt().inv() and 0xFF).toByte()
            Kind.ShiftLeft -> shiftLeft(out, shift.coerceIn(0, 7))
            Kind.ShiftRight -> shiftRight(out, shift.coerceIn(0, 7))
            Kind.Reverse -> for (i in 0 until out.size / 2) {
                val j = out.size - 1 - i
                val t = out[i]; out[i] = out[j]; out[j] = t
            }
            Kind.SwapU16 -> swapBytes(out, 2)
            Kind.SwapU32 -> swapBytes(out, 4)
            Kind.SwapU64 -> swapBytes(out, 8)
        }
        return out
    }

    private inline fun keyed(data: ByteArray, key: ByteArray, op: (Int, Int) -> Int) {
        if (key.isEmpty()) return
        for (i in data.indices) {
            val a = data[i].toInt() and 0xFF
            val b = key[i % key.size].toInt() and 0xFF
            data[i] = (op(a, b) and 0xFF).toByte()
        }
    }

    private fun shiftLeft(data: ByteArray, n: Int) {
        if (n == 0) return
        var carry = 0
        for (i in data.indices.reversed()) {
            val v = data[i].toInt() and 0xFF
            data[i] = (((v shl n) or carry) and 0xFF).toByte()
            carry = (v ushr (8 - n)) and 0xFF
        }
    }

    private fun shiftRight(data: ByteArray, n: Int) {
        if (n == 0) return
        var carry = 0
        for (i in data.indices) {
            val v = data[i].toInt() and 0xFF
            data[i] = (((v ushr n) or (carry shl (8 - n))) and 0xFF).toByte()
            carry = v and ((1 shl n) - 1)
        }
    }

    private fun swapBytes(data: ByteArray, unit: Int) {
        var i = 0
        while (i + unit <= data.size) {
            for (j in 0 until unit / 2) {
                val a = i + j; val b = i + unit - 1 - j
                val t = data[a]; data[a] = data[b]; data[b] = t
            }
            i += unit
        }
    }
}

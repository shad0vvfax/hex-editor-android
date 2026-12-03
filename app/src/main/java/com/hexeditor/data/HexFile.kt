package com.hexeditor.data

import android.content.ContentResolver
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * Random-access view over a file identified by a content:// URI (SAF).
 * Reads via a FileChannel obtained from a ParcelFileDescriptor; closes
 * cleanly with [close]. Thread-safe for single-reader access from a
 * background dispatcher.
 */
class HexFile private constructor(
    private val pfd: ParcelFileDescriptor,
    private val fis: FileInputStream,
    private val channel: FileChannel,
    val size: Long,
    val displayName: String,
    val uri: Uri,
    val writable: Boolean,
) : AutoCloseable {

    @Synchronized
    fun read(offset: Long, length: Int): ByteArray {
        if (offset >= size) return ByteArray(0)
        val clamped = length.coerceAtMost((size - offset).toInt()).coerceAtLeast(0)
        if (clamped == 0) return ByteArray(0)
        val buf = ByteBuffer.allocate(clamped)
        channel.position(offset)
        var read = 0
        while (read < clamped) {
            val n = channel.read(buf)
            if (n <= 0) break
            read += n
        }
        return buf.array().copyOf(read)
    }

    @Synchronized
    override fun close() {
        try { channel.close() } catch (_: Throwable) {}
        try { fis.close() } catch (_: Throwable) {}
        try { pfd.close() } catch (_: Throwable) {}
    }

    companion object {
        fun open(resolver: ContentResolver, uri: Uri): HexFile {
            val pfd = resolver.openFileDescriptor(uri, "r")
                ?: throw IllegalStateException("Unable to open file")
            val fis = FileInputStream(pfd.fileDescriptor)
            val channel = fis.channel
            val size = channel.size()

            var name = uri.lastPathSegment ?: "file"
            try {
                resolver.query(uri, null, null, null, null)?.use { c ->
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0 && c.moveToFirst()) {
                        name = c.getString(idx) ?: name
                    }
                }
            } catch (_: Throwable) { /* keep fallback */ }

            val writable = try {
                resolver.openFileDescriptor(uri, "w")?.close(); true
            } catch (_: Throwable) { false }

            return HexFile(pfd, fis, channel, size, name, uri, writable)
        }

        /**
         * Write the full merged content (original + edits) to [destUri].
         * Streams in chunks and applies [edits] on the fly.
         */
        fun saveTo(
            resolver: ContentResolver,
            source: HexFile,
            edits: EditBuffer,
            destUri: Uri,
        ) {
            val chunk = 64 * 1024
            resolver.openOutputStream(destUri, "wt")?.use { out ->
                val fos = out as? FileOutputStream
                var offset = 0L
                while (offset < source.size) {
                    val data = source.read(offset, chunk)
                    if (data.isEmpty()) break
                    edits.applyTo(data, offset)
                    out.write(data)
                    offset += data.size
                }
                fos?.fd?.sync()
                out.flush()
            } ?: throw IllegalStateException("Unable to open destination for writing")
        }
    }
}

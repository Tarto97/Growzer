package com.example.downloads

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Thread-safe persistent single temporary file (.growzerpart) supporting concurrent
 * positional random-access writes via FileChannel. Each segment writes strictly to
 * its disjoint byte range, eliminating temporary-file merge memory spikes and allowing
 * safe crash recovery without deleting valid bytes.
 */
class RandomAccessTempStorage(
    val tempFile: File,
    val destinationFile: File
) : Closeable {

    private val lock = Any()
    private var raf: RandomAccessFile? = null
    private var channel: FileChannel? = null

    fun open(preallocateLength: Long = -1L) {
        synchronized(lock) {
            tempFile.parentFile?.let { if (!it.exists()) it.mkdirs() }
            if (raf != null) return
            val file = RandomAccessFile(tempFile, "rw")
            raf = file
            channel = file.channel
            if (preallocateLength > 0L && file.length() < preallocateLength) {
                file.setLength(preallocateLength)
            }
        }
    }

    fun writeAt(offset: Long, data: ByteArray, length: Int) {
        if (length <= 0) return
        val ch = synchronized(lock) {
            channel ?: run {
                open()
                channel!!
            }
        }
        val buf = ByteBuffer.wrap(data, 0, length)
        var pos = offset
        while (buf.hasRemaining()) {
            val written = ch.write(buf, pos)
            if (written <= 0) throw IllegalStateException("Zero bytes written at offset $pos")
            pos += written
        }
    }

    fun flush() {
        synchronized(lock) {
            channel?.force(false)
        }
    }

    fun physicalLength(): Long = synchronized(lock) {
        try {
            channel?.size() ?: if (tempFile.exists()) tempFile.length() else 0L
        } catch (_: Exception) {
            if (tempFile.exists()) tempFile.length() else 0L
        }
    }

    fun truncate(length: Long) {
        synchronized(lock) {
            if (length >= 0L) {
                channel?.truncate(length)
            }
        }
    }

    fun commitToDestination(): File {
        synchronized(lock) {
            channel?.force(true)
            closeInternal()
            destinationFile.parentFile?.let { if (!it.exists()) it.mkdirs() }
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                try {
                    Files.move(
                        tempFile.toPath(),
                        destinationFile.toPath(),
                        StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE
                    )
                    return destinationFile
                } catch (_: Exception) {
                    try {
                        Files.move(
                            tempFile.toPath(),
                            destinationFile.toPath(),
                            StandardCopyOption.REPLACE_EXISTING
                        )
                        return destinationFile
                    } catch (_: Exception) {
                        // Fall through to POSIX rename/copy fallback below
                    }
                }
            }
            if (destinationFile.exists()) destinationFile.delete()
            if (!tempFile.renameTo(destinationFile)) {
                tempFile.inputStream().use { input ->
                    destinationFile.outputStream().use { output ->
                        input.copyTo(output, bufferSize = 32 * 1024)
                    }
                }
                tempFile.delete()
            }
            return destinationFile
        }
    }

    fun deleteTempFile() {
        synchronized(lock) {
            closeInternal()
            if (tempFile.exists()) tempFile.delete()
        }
    }

    override fun close() {
        synchronized(lock) {
            closeInternal()
        }
    }

    private fun closeInternal() {
        runCatching { channel?.close() }
        runCatching { raf?.close() }
        channel = null
        raf = null
    }

    companion object {
        fun tempFileFor(destination: File): File =
            File(destination.parentFile, "${destination.name}.growzerpart")
    }
}

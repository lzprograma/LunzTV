package com.ivor.openstream.data.downloads.ldc

import java.io.File
import java.io.RandomAccessFile
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * LDC-01 random-access container for downloaded media.
 *
 * Each block is compressed independently and kept only when compression makes it smaller.
 * This makes already-compressed H.264/H.265/AV1 data remain byte-for-byte intact instead of
 * expanding it, while allowing the player adapter to inflate only the block being read.
 *
 * IMPORTANT: this codec is intended for completed local downloads / offline playback only.
 * Do not pass online stream/cache files through it.
 */
object LdcOfflineContainer {
    private const val MAGIC = 0x4C444331 // "LDC1"
    private const val VERSION = 1
    const val DEFAULT_BLOCK_SIZE = 1024 * 1024
    private const val MIN_BLOCK_SIZE = 64 * 1024
    private const val MAX_BLOCK_SIZE = 8 * 1024 * 1024
    private const val ENTRY_BYTES = 8 + 4 + 4 + 1 + 4
    private const val HEADER_BYTES = 4 + 4 + 4 + 8 + 4
    private const val METHOD_RAW = 0
    private const val METHOD_DEFLATE = 1

    private data class Entry(
        val offset: Long,
        val storedLength: Int,
        val rawLength: Int,
        val method: Int,
        val crc32: Int
    )

    data class Result(
        val originalBytes: Long,
        val storedBytes: Long,
        val blocks: Int
    ) {
        val savedBytes: Long get() = (originalBytes - storedBytes).coerceAtLeast(0)
        val savedPercent: Int
            get() = if (originalBytes == 0L) 0 else ((savedBytes * 100) / originalBytes).toInt()
    }

    /**
     * Converts [source] into an indexed LDC file. Writes to a sibling temporary file and only
     * replaces [destination] after the complete container has been flushed successfully.
     */
    @Synchronized
    fun compress(
        source: File,
        destination: File,
        blockSize: Int = DEFAULT_BLOCK_SIZE
    ): Result {
        require(blockSize in MIN_BLOCK_SIZE..MAX_BLOCK_SIZE) { "Invalid LDC block size" }
        require(source.isFile) { "Source file does not exist" }
        require(source.absoluteFile != destination.absoluteFile) { "Source and destination must differ" }

        val length = source.length()
        val countLong = if (length == 0L) 0L else (length + blockSize - 1L) / blockSize
        require(countLong <= Int.MAX_VALUE) { "Media file has too many blocks" }
        val count = countLong.toInt()
        val parent = destination.absoluteFile.parentFile ?: error("Destination has no parent")
        if (!parent.exists() && !parent.mkdirs()) error("Cannot create destination directory")
        val temp = File(parent, destination.name + ".ldc-tmp")
        if (temp.exists() && !temp.delete()) error("Cannot clear temporary LDC file")

        try {
            RandomAccessFile(temp, "rw").use { output ->
                output.setLength(0)
                output.writeInt(MAGIC)
                output.writeInt(VERSION)
                output.writeInt(blockSize)
                output.writeLong(length)
                output.writeInt(count)

                // Reserve the fixed-size index. Entries are filled after block payloads are written.
                val indexStart = output.filePointer
                repeat(count) { output.write(ByteArray(ENTRY_BYTES)) }
                val entries = ArrayList<Entry>(count)

                source.inputStream().buffered().use { input ->
                    var remaining = length
                    val rawBuffer = ByteArray(blockSize)
                    while (remaining > 0) {
                        val wanted = minOf(blockSize.toLong(), remaining).toInt()
                        var readTotal = 0
                        while (readTotal < wanted) {
                            val read = input.read(rawBuffer, readTotal, wanted - readTotal)
                            if (read < 0) throw IllegalStateException("Source changed while LDC was being created")
                            readTotal += read
                        }

                        val raw = rawBuffer.copyOf(wanted)
                        val compressed = deflate(raw)
                        val useCompressed = compressed.size < raw.size
                        val payload = if (useCompressed) compressed else raw
                        val crc = CRC32().apply { update(raw) }.value.toInt()
                        entries += Entry(
                            offset = output.filePointer,
                            storedLength = payload.size,
                            rawLength = raw.size,
                            method = if (useCompressed) METHOD_DEFLATE else METHOD_RAW,
                            crc32 = crc
                        )
                        output.write(payload)
                        remaining -= wanted
                    }
                }

                output.seek(indexStart)
                entries.forEach { entry ->
                    output.writeLong(entry.offset)
                    output.writeInt(entry.storedLength)
                    output.writeInt(entry.rawLength)
                    output.writeByte(entry.method)
                    output.writeInt(entry.crc32)
                }
                output.fd.sync()
            }

            if (destination.exists() && !destination.delete()) error("Cannot replace destination")
            if (!temp.renameTo(destination)) error("Cannot finalize LDC container")
            return Result(length, destination.length(), count)
        } catch (error: Throwable) {
            temp.delete()
            throw error
        }
    }

    /** Reads an arbitrary byte range without inflating unrelated blocks. */
    fun readRange(container: File, position: Long, length: Int): ByteArray {
        require(position >= 0L) { "Negative read position" }
        require(length >= 0) { "Negative read length" }
        RandomAccessFile(container, "r").use { input ->
            val header = readHeader(input)
            if (position >= header.originalLength || length == 0) return ByteArray(0)
            val requestedEnd = minOf(header.originalLength, position + length.toLong())
            require(requestedEnd >= position) { "Read range overflow" }
            val firstBlock = (position / header.blockSize).toInt()
            val lastBlock = ((requestedEnd - 1) / header.blockSize).toInt()
            val result = ByteArray((requestedEnd - position).toInt())
            var outputOffset = 0

            for (blockNumber in firstBlock..lastBlock) {
                val entry = readEntry(input, blockNumber)
                val raw = readBlock(input, entry)
                val blockStart = blockNumber.toLong() * header.blockSize
                val copyStart = maxOf(position, blockStart)
                val copyEnd = minOf(requestedEnd, blockStart + entry.rawLength)
                val from = (copyStart - blockStart).toInt()
                val amount = (copyEnd - copyStart).toInt()
                raw.copyInto(result, outputOffset, from, from + amount)
                outputOffset += amount
            }
            return result
        }
    }

    /** Restores the original media bytes to [destination]. */
    fun decompress(container: File, destination: File) {
        RandomAccessFile(container, "r").use { input ->
            val header = readHeader(input)
            destination.parentFile?.let { if (!it.exists() && !it.mkdirs()) error("Cannot create output directory") }
            val temp = File(destination.absoluteFile.parentFile, destination.name + ".ldc-tmp")
            try {
                temp.outputStream().buffered().use { output ->
                    repeat(header.blockCount) { index ->
                        output.write(readBlock(input, readEntry(input, index)))
                    }
                }
                if (destination.exists() && !destination.delete()) error("Cannot replace output")
                if (!temp.renameTo(destination)) error("Cannot finalize restored media")
            } catch (error: Throwable) {
                temp.delete()
                throw error
            }
        }
    }

    fun isLdcFile(file: File): Boolean = runCatching {
        RandomAccessFile(file, "r").use { it.readInt() == MAGIC }
    }.getOrDefault(false)

    private data class Header(val blockSize: Int, val originalLength: Long, val blockCount: Int)

    private fun readHeader(input: RandomAccessFile): Header {
        require(input.length() >= HEADER_BYTES) { "Truncated LDC header" }
        require(input.readInt() == MAGIC) { "Not an LDC-01 container" }
        require(input.readInt() == VERSION) { "Unsupported LDC version" }
        val blockSize = input.readInt()
        val originalLength = input.readLong()
        val blockCount = input.readInt()
        require(blockSize in MIN_BLOCK_SIZE..MAX_BLOCK_SIZE) { "Invalid LDC block size" }
        require(originalLength >= 0L && blockCount >= 0) { "Invalid LDC dimensions" }
        val expectedCount = if (originalLength == 0L) 0L else (originalLength + blockSize - 1L) / blockSize
        require(expectedCount == blockCount.toLong()) { "Invalid LDC index size" }
        require(HEADER_BYTES.toLong() + blockCount.toLong() * ENTRY_BYTES <= input.length()) { "Truncated LDC index" }
        return Header(blockSize, originalLength, blockCount)
    }

    private fun readEntry(input: RandomAccessFile, index: Int): Entry {
        require(index >= 0)
        input.seek(HEADER_BYTES.toLong() + index.toLong() * ENTRY_BYTES)
        val entry = Entry(input.readLong(), input.readInt(), input.readInt(), input.readUnsignedByte(), input.readInt())
        val payloadEnd = entry.offset + entry.storedLength
        require(entry.offset >= HEADER_BYTES && entry.storedLength > 0 && payloadEnd <= input.length()) {
            "Invalid LDC block location"
        }
        require(entry.rawLength in 1..MAX_BLOCK_SIZE) { "Invalid LDC block length" }
        require(entry.method == METHOD_RAW || entry.method == METHOD_DEFLATE) { "Unknown LDC compression method" }
        if (entry.method == METHOD_RAW) require(entry.storedLength == entry.rawLength) { "Invalid raw LDC block" }
        return entry
    }

    private fun readBlock(input: RandomAccessFile, entry: Entry): ByteArray {
        val stored = ByteArray(entry.storedLength)
        input.seek(entry.offset)
        input.readFully(stored)
        val raw = when (entry.method) {
            METHOD_RAW -> stored
            METHOD_DEFLATE -> inflate(stored, entry.rawLength)
            else -> error("Unknown LDC compression method")
        }
        require(raw.size == entry.rawLength) { "LDC block length mismatch" }
        val crc = CRC32().apply { update(raw) }.value.toInt()
        require(crc == entry.crc32) { "LDC block checksum mismatch" }
        return raw
    }

    private fun deflate(raw: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.BEST_SPEED)
        return try {
            deflater.setInput(raw)
            deflater.finish()
            val output = java.io.ByteArrayOutputStream(raw.size)
            val buffer = ByteArray(16 * 1024)
            while (!deflater.finished()) {
                val count = deflater.deflate(buffer)
                if (count <= 0 && deflater.needsInput()) break
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        } finally {
            deflater.end()
        }
    }

    private fun inflate(stored: ByteArray, expectedLength: Int): ByteArray {
        val inflater = Inflater()
        return try {
            inflater.setInput(stored)
            val output = ByteArray(expectedLength)
            var offset = 0
            while (!inflater.finished() && offset < output.size) {
                val count = inflater.inflate(output, offset, output.size - offset)
                if (count == 0 && (inflater.needsInput() || inflater.needsDictionary())) break
                offset += count
            }
            require(inflater.finished() && offset == expectedLength) { "Corrupt compressed LDC block" }
            output
        } finally {
            inflater.end()
        }
    }
}

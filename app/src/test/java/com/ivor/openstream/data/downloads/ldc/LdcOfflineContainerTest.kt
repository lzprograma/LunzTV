package com.ivor.openstream.data.downloads.ldc

import java.io.File
import java.nio.file.Files
import java.util.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LdcOfflineContainerTest {
    @Test
    fun roundTripsAndSupportsRandomAccessAcrossBlockBoundaries() {
        val directory = Files.createTempDirectory("ldc-test").toFile()
        try {
            val source = File(directory, "source.bin")
            val encoded = File(directory, "movie.ldc")
            val restored = File(directory, "restored.bin")
            val bytes = ByteArray(LdcOfflineContainer.DEFAULT_BLOCK_SIZE * 2 + 913)
            Random(42).nextBytes(bytes)
            source.writeBytes(bytes)

            val result = LdcOfflineContainer.compress(source, encoded)
            assertEquals(bytes.size.toLong(), result.originalBytes)
            assertTrue(LdcOfflineContainer.isLdcFile(encoded))
            assertArrayEquals(bytes.copyOfRange(900_000, 1_300_000), LdcOfflineContainer.readRange(encoded, 900_000, 400_000))
            LdcOfflineContainer.decompress(encoded, restored)
            assertArrayEquals(bytes, restored.readBytes())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun doesNotCompressIncompressiblePayloadAndReportsNoSavings() {
        val directory = Files.createTempDirectory("ldc-video-test").toFile()
        try {
            val source = File(directory, "video.bin")
            val encoded = File(directory, "video.ldc")
            val bytes = ByteArray(700_000)
            Random(7).nextBytes(bytes)
            source.writeBytes(bytes)

            val result = LdcOfflineContainer.compress(source, encoded)
            assertEquals(bytes.size.toLong(), result.storedBytes - 24L - result.blocks * 21L)
            assertEquals(0, result.savedPercent)
        } finally {
            directory.deleteRecursively()
        }
    }
}

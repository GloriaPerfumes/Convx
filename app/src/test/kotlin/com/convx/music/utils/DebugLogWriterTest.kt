package com.convx.music.utils

import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DebugLogWriterTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `writes are asynchronous and stay ordered`() {
        val file = File(temp.root, "logs/diagnostic.txt")
        val writer = DebugLogWriter(file)
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        try {
            writer.enqueue {
                started.countDown()
                release.await(5, TimeUnit.SECONDS)
                "first\n"
            }
            assertTrue(started.await(5, TimeUnit.SECONDS))
            writer.enqueue { "second\n" }
            assertFalse(file.exists())
        } finally {
            release.countDown()
            writer.close()
            assertTrue(writer.awaitTermination(5_000))
        }
        assertEquals("first\nsecond\n", file.readText())
    }

    @Test
    fun `rotation retains the preceding log file`() {
        val file = File(temp.root, "diagnostic.txt")
        val writer = DebugLogWriter(file, maxFileBytes = 8)
        writer.enqueue { "1234\n" }
        writer.enqueue { "5678\n" }
        writer.close()
        assertTrue(writer.awaitTermination(5_000))
        assertEquals("1234\n", File(temp.root, "diagnostic.txt.old").readText())
        assertEquals("5678\n", file.readText())
    }

    @Test
    fun `a full queue skips debug entries instead of blocking and records the count`() {
        val file = File(temp.root, "diagnostic.txt")
        val writer = DebugLogWriter(file, queueCapacity = 1)
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        try {
            writer.enqueue {
                started.countDown()
                release.await(5, TimeUnit.SECONDS)
                "first\n"
            }
            assertTrue(started.await(5, TimeUnit.SECONDS))
            writer.enqueue { "queued\n" }
            writer.enqueue { "overflow\n" }
        } finally {
            release.countDown()
            writer.close()
            assertTrue(writer.awaitTermination(5_000))
        }
        val result = file.readText()
        assertTrue(result.contains("first\n"))
        assertTrue(result.contains("queued\n"))
        assertTrue(result.contains("1 entries skipped"))
        assertFalse(result.contains("overflow\n"))
    }
}

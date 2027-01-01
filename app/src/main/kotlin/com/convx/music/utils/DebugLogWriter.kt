/**
 * Convx Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.convx.music.utils

import java.io.File
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Process-local, serial debug-log writer. A bounded queue keeps a slow disk from
 * blocking playback or the UI. Timber's logcat tree and crash reports are unchanged.
 */
internal class DebugLogWriter(
    private val file: File,
    private val maxFileBytes: Long = 5L * 1024 * 1024,
    queueCapacity: Int = 1024,
) : AutoCloseable {
    private val dropped = AtomicInteger()
    private val executor = ThreadPoolExecutor(
        1,
        1,
        0L,
        TimeUnit.MILLISECONDS,
        ArrayBlockingQueue<Runnable>(queueCapacity),
        { task ->
            Thread(task, "GlowDebugLog").apply {
                isDaemon = true
                priority = Thread.NORM_PRIORITY - 1
            }
        },
        { _, _ -> dropped.incrementAndGet() },
    )

    /** Queues formatting and all file operations without waiting for the worker. */
    fun enqueue(format: () -> String) {
        executor.execute {
            try {
                val missed = dropped.getAndSet(0)
                val line = if (missed > 0) {
                    "[Glow debug log: $missed entries skipped while the writer was busy]\n" + format()
                } else {
                    format()
                }
                val bytes = line.toByteArray(Charsets.UTF_8)
                file.parentFile?.mkdirs()
                if (file.exists() && file.length() + bytes.size > maxFileBytes) {
                    val old = File(file.parentFile, "${file.name}.old")
                    old.delete()
                    file.renameTo(old)
                }
                file.appendBytes(bytes)
            } catch (_: Exception) {
                // Diagnostics must not crash the application or its worker.
            }
        }
    }

    /** Stop accepting new logs but allow the queued writes to finish. */
    override fun close() {
        executor.shutdown()
    }

    internal fun awaitTermination(timeoutMillis: Long): Boolean =
        executor.awaitTermination(timeoutMillis, TimeUnit.MILLISECONDS)
}

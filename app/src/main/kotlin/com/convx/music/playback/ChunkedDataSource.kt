/**
 * Convx Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.convx.music.playback

import android.net.Uri
import java.io.EOFException
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener

/** Uses bounded ranges to avoid googlevideo's sustained-request throttling. */
@UnstableApi
class ChunkedDataSource(private val upstream: DataSource) : DataSource {

    class Factory(private val upstream: DataSource.Factory) : DataSource.Factory {
        override fun createDataSource() = ChunkedDataSource(upstream.createDataSource())
    }

    private var spec: DataSpec? = null
    private var chunked = false
    private var position = 0L
    private var remaining = C.LENGTH_UNSET.toLong()
    private var pieceLeft = 0L
    private var opened = false

    override fun addTransferListener(transferListener: TransferListener) =
        upstream.addTransferListener(transferListener)

    override fun open(dataSpec: DataSpec): Long {
        spec = dataSpec
        chunked = dataSpec.uri.isGoogleVideoUrl()
        if (!chunked) {
            opened = true
            return upstream.open(dataSpec)
        }
        position = dataSpec.position
        remaining = dataSpec.length
        openPiece()
        val total = upstream.contentRangeLength()
        val available = when {
            total != null -> (total - dataSpec.position).coerceAtLeast(0L)
            else -> C.LENGTH_UNSET.toLong()
        }
        if (available != C.LENGTH_UNSET.toLong()) {
            remaining = if (remaining == C.LENGTH_UNSET.toLong()) available else minOf(remaining, available)
        }
        return remaining
    }

    private fun openPiece(): Long {
        val wanted = if (remaining == C.LENGTH_UNSET.toLong()) CHUNK_BYTES else minOf(CHUNK_BYTES, remaining)
        val piece = requireNotNull(spec).buildUpon().setPosition(position).setLength(wanted).build()
        opened = true
        val length = upstream.open(piece)
        pieceLeft = if (length == C.LENGTH_UNSET.toLong()) wanted else minOf(wanted, length)
        upstream.contentRangeLength()?.let { total ->
            val available = (total - position).coerceAtLeast(0L)
            remaining = if (remaining == C.LENGTH_UNSET.toLong()) available else minOf(remaining, available)
            pieceLeft = minOf(pieceLeft, available)
        }
        if (pieceLeft == 0L && remaining != 0L) throw EOFException("Empty audio range at $position")
        return pieceLeft
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (!chunked) return upstream.read(buffer, offset, length)
        while (true) {
            if (remaining == 0L) return C.RESULT_END_OF_INPUT
            if (!opened) {
                val next = try {
                    openPiece()
                } catch (e: HttpDataSource.InvalidResponseCodeException) {
                    val total = e.headerFields.entries.firstOrNull { it.key.equals("Content-Range", ignoreCase = true) }?.value?.firstOrNull()?.substringAfterLast('/')?.trim()?.toLongOrNull()
                    if (e.responseCode == 416 && total == position && remaining <= 0) return C.RESULT_END_OF_INPUT
                    throw e
                }
                if (next == 0L) return C.RESULT_END_OF_INPUT
            }
            val read = upstream.read(buffer, offset, minOf(length.toLong(), pieceLeft).toInt())
            if (read == C.RESULT_END_OF_INPUT) {
                if (pieceLeft > 0) throw EOFException("Incomplete audio range at $position")
                upstream.close()
                opened = false
                continue
            }
            position += read
            pieceLeft -= read
            if (remaining != C.LENGTH_UNSET.toLong()) remaining -= read
            if (pieceLeft == 0L) {
                upstream.close()
                opened = false
            }
            return read
        }
    }

    override fun getUri(): Uri? = upstream.uri ?: spec?.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() {
        try {
            if (opened) upstream.close()
        } finally {
            opened = false
            spec = null
            pieceLeft = 0
            remaining = C.LENGTH_UNSET.toLong()
        }
    }

    private companion object {
        const val CHUNK_BYTES = 512L * 1024
    }
}

internal fun Uri.isGoogleVideoUrl(): Boolean =
    scheme == "https" && (host == "googlevideo.com" || host.orEmpty().endsWith(".googlevideo.com"))

@UnstableApi
internal fun DataSource.contentRangeLength(): Long? = responseHeaders.entries
    .firstOrNull { it.key.equals("Content-Range", ignoreCase = true) }
    ?.value?.firstOrNull()?.substringAfterLast('/', "")?.trim()?.toLongOrNull()

/**
 * Convx Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */
package com.convx.music.playback

import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import com.convx.music.R
import java.io.EOFException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

internal fun httpDownloadFailureMessageId(status: Int): Int = when (status) {
    401, 403 -> R.string.audio_download_not_permitted
    404, 410 -> R.string.audio_download_unavailable
    416 -> R.string.audio_download_incomplete
    429 -> R.string.audio_download_rate_limited
    in 500..599 -> R.string.audio_download_server_error
    else -> R.string.audio_download_generic_error
}

/** Give a useful, localized reason without disclosing exception strings. */
@UnstableApi
internal fun downloadFailureMessageId(error: Throwable?): Int {
    val causes = generateSequence(error) { it.cause }.take(12).toList()
    val response = causes.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()
    return when {
        response != null -> httpDownloadFailureMessageId(response.responseCode)
        causes.any { it is EOFException } -> R.string.audio_download_incomplete
        causes.any { it is SecurityException } -> R.string.audio_download_permission_error
        causes.any {
            it is SocketTimeoutException || it is UnknownHostException || it is ConnectException ||
                it is SocketException || it is SSLException
        } -> R.string.audio_download_network_error
        causes.any { it is IOException } -> R.string.audio_download_io_error
        else -> R.string.audio_download_generic_error
    }
}

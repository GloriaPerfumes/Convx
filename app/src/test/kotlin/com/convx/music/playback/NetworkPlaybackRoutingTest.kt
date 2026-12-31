package com.convx.music.playback

import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import com.convx.music.R
import com.convx.storage.domain.NetworkMediaUri
import java.io.EOFException
import java.io.IOException
import java.net.SocketTimeoutException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@UnstableApi
class NetworkPlaybackRoutingTest {
    @Test fun smbTrackReachesTheRemoteDataSourceWithoutYouTubeResolution() {
        val mediaId = NetworkMediaUri.create("smb-nas", "Artist/Album/Song.flac")
        assertTrue("SMB playback must bypass the outer YouTube resolver", isDirectMediaSource(mediaId))
    }

    @Test fun webDavTrackReachesTheRemoteDataSourceWithoutYouTubeResolution() {
        val mediaId = NetworkMediaUri.create("webdav-cloud", "Artist/Album/Song.mp3")
        assertTrue("WebDAV playback must bypass the outer YouTube resolver", isDirectMediaSource(mediaId))
    }

    @Test fun ordinaryVideoIdsStillUseTheResolverAndDeviceFilesBypassIt() {
        assertFalse(isDirectMediaSource("youtubeVideo"))
        assertTrue(isDirectMediaSource("content://media/external/audio/media/1"))
        assertTrue(isDirectMediaSource("file:///storage/emulated/0/Music/song.mp3"))
    }

    @Test fun distinguishesUnavailableAudioAndProviderRestrictions() {
        assertEquals(R.string.audio_download_not_permitted, httpDownloadFailureMessageId(403))
        assertEquals(R.string.audio_download_unavailable, httpDownloadFailureMessageId(404))
        assertEquals(R.string.audio_download_incomplete, httpDownloadFailureMessageId(416))
        assertEquals(R.string.audio_download_rate_limited, httpDownloadFailureMessageId(429))
        assertEquals(R.string.audio_download_server_error, httpDownloadFailureMessageId(503))
    }

    @Test fun recognizesWrappedNetworkAndIncompleteTransferErrors() {
        assertEquals(R.string.audio_download_network_error, downloadFailureMessageId(IOException(SocketTimeoutException())))
        assertEquals(R.string.audio_download_incomplete, downloadFailureMessageId(IOException(EOFException())))
        assertEquals(R.string.audio_download_generic_error, downloadFailureMessageId(null))
    }

    @Test fun wholeFileTransferChecksReportedLengthWithoutChangingExplicitRequests() {
        val unknown = C.LENGTH_UNSET.toLong()
        assertEquals(1234L, expectedTransferLength(unknown, 1234L))
        assertEquals(456L, expectedTransferLength(456L, 1234L))
        assertEquals(unknown, expectedTransferLength(unknown, unknown))
        assertEquals(0L, expectedTransferLength(unknown, 0L))
    }
}

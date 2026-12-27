package com.amresalehin.emregallery.files.explorer

import androidx.media3.common.PlaybackException
import com.amresalehin.emregallery.core.media.PlaybackSourceResolver
import com.amresalehin.emregallery.core.media.PlaybackSourceType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackSourceResolverTest {

    @Test
    fun resolveDetectsHlsDashAndProgressiveIgnoringQueryParams() {
        assertEquals(
            PlaybackSourceType.HLS,
            PlaybackSourceResolver.resolve("https://cdn.example.com/live/master.m3u8?token=abc")
        )
        assertEquals(
            PlaybackSourceType.DASH,
            PlaybackSourceResolver.resolve("https://cdn.example.com/vod/manifest.mpd?sig=123")
        )
        assertEquals(
            PlaybackSourceType.PROGRESSIVE,
            PlaybackSourceResolver.resolve("http://127.0.0.1:8080/gdrive/movie.mkv?ts=1")
        )
    }

    @Test
    fun prefersLibVlcForUnsupportedNetworkProtocolsOnly() {
        assertTrue(PlaybackSourceResolver.prefersLibVlc("rtsp://192.168.1.5:554/stream"))
        assertTrue(PlaybackSourceResolver.prefersLibVlc("smb://nas/movies/film.mkv"))
        assertTrue(PlaybackSourceResolver.prefersLibVlc("ftp://files.local/clip.avi"))
        assertFalse(PlaybackSourceResolver.prefersLibVlc("http://127.0.0.1:8080/rclone/video.mp4"))
        assertFalse(PlaybackSourceResolver.prefersLibVlc("file:///storage/emulated/0/Movies/test.mkv"))
        assertFalse(PlaybackSourceResolver.prefersLibVlc("/storage/emulated/0/Movies/test.mkv"))
    }

    @Test
    fun shouldAttemptLibVlcFallbackTriggersOnCodecAndContainerErrorsOnly() {
        assertTrue(
            PlaybackSourceResolver.shouldAttemptLibVlcFallback(
                PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
                "/storage/emulated/0/Movies/sample.mkv"
            )
        )
        assertTrue(
            PlaybackSourceResolver.shouldAttemptLibVlcFallback(
                PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
                "http://127.0.0.1:8080/video.avi"
            )
        )
        assertFalse(
            PlaybackSourceResolver.shouldAttemptLibVlcFallback(
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                "http://127.0.0.1:8080/video.mp4"
            )
        )
        assertFalse(
            PlaybackSourceResolver.shouldAttemptLibVlcFallback(
                PlaybackException.ERROR_CODE_DECODING_FAILED,
                "widevine://license.example.com/stream"
            )
        )
    }
}

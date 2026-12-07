package com.ghostpanter.jsottplayer.player

import android.content.Context
import android.net.Uri
import android.os.Build
import com.ghostpanter.jsottplayer.data.DecoderMode
import com.google.android.exoplayer2.C
import com.google.android.exoplayer2.DefaultLoadControl
import com.google.android.exoplayer2.DefaultRenderersFactory
import com.google.android.exoplayer2.ExoPlayer
import com.google.android.exoplayer2.MediaItem
import com.google.android.exoplayer2.PlaybackException
import com.google.android.exoplayer2.mediacodec.MediaCodecInfo
import com.google.android.exoplayer2.mediacodec.MediaCodecSelector
import com.google.android.exoplayer2.source.DefaultMediaSourceFactory
import com.google.android.exoplayer2.upstream.DefaultDataSource
import com.google.android.exoplayer2.upstream.DefaultHttpDataSource
import com.google.android.exoplayer2.util.MimeTypes

object PlayerEngine {
    const val USER_AGENT = "IPTVPlayer/1.0 (Linux; Android)"
    const val MIN_BUFFER_MS = 15_000
    const val MAX_BUFFER_MS = 60_000
    /** Start playback as soon as ~0.5s is buffered (t111 item 3). */
    const val PLAYBACK_BUFFER_MS = 500
    const val REBUFFER_MS = 1_500
    /** Retained media behind the playhead for local timeshift (pause / seek). */
    const val BACK_BUFFER_MS = 90_000
    const val LIVE_EDGE_TOLERANCE_MS = 2_500
    const val SEEK_STEP_MS = 10_000

    fun create(context: Context, mode: DecoderMode, timeoutMs: Int): ExoPlayer {
        val renderers = DefaultRenderersFactory(context.applicationContext)
            .setEnableDecoderFallback(true)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
            .setMediaCodecSelector(selectorFor(mode))

        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(USER_AGENT)
            .setConnectTimeoutMs(timeoutMs)
            .setReadTimeoutMs(timeoutMs)
            .setAllowCrossProtocolRedirects(true)
        val dataSource = DefaultDataSource.Factory(context.applicationContext, http)
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSource)

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                MIN_BUFFER_MS,
                MAX_BUFFER_MS,
                PLAYBACK_BUFFER_MS,
                REBUFFER_MS
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .setBackBuffer(BACK_BUFFER_MS, true)
            .build()

        return ExoPlayer.Builder(context.applicationContext, renderers)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .build()
    }

    fun mediaItem(url: String): MediaItem {
        val builder = MediaItem.Builder().setUri(Uri.parse(url))
        if (url.contains(".m3u8", ignoreCase = true)) {
            builder.setMimeType(MimeTypes.APPLICATION_M3U8)
        }
        // Live: stay near the edge; do not wait on a large target offset.
        builder.setLiveConfiguration(
            MediaItem.LiveConfiguration.Builder()
                .setTargetOffsetMs(3_000)
                .setMinOffsetMs(1_000)
                .setMaxOffsetMs(12_000)
                .build()
        )
        return builder.build()
    }

    fun isLikely4k(name: String, group: String, url: String): Boolean {
        val blob = "$name $group $url".lowercase()
        return blob.contains("4k") || blob.contains("uhd") || blob.contains("2160")
    }

    fun shouldAvoid4kByDefault(): Boolean = Build.VERSION.SDK_INT < 23

    fun describeError(error: PlaybackException): String {
        val cause = error.cause
        val raw = (cause?.message ?: error.message ?: "").lowercase()
        return when {
            error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
                raw.contains("timeout") -> "TIMEOUT"
            error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                raw.contains("unable to connect") || raw.contains("failed to connect") -> "NETWORK"
            error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "SOURCE"
            error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
                error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ||
                raw.contains("decoder") || raw.contains("mediacodec") -> "DECODER"
            error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED && raw.contains("ssl") -> "TLS"
            raw.contains("ssl") || raw.contains("tls") || raw.contains("cert") -> "TLS"
            else -> "SOURCE"
        }
    }

    private fun selectorFor(mode: DecoderMode): MediaCodecSelector {
        if (mode == DecoderMode.AUTO) return MediaCodecSelector.DEFAULT
        return MediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
            val all = MediaCodecSelector.DEFAULT.getDecoderInfos(
                mimeType,
                requiresSecureDecoder,
                requiresTunnelingDecoder
            )
            if (mode == DecoderMode.SOFTWARE) {
                val soft = all.filter { isSoftware(it) }
                if (soft.isNotEmpty()) soft else all
            } else {
                val hard = all.filter { !isSoftware(it) }
                if (hard.isNotEmpty()) hard else all
            }
        }
    }

    private fun isSoftware(info: MediaCodecInfo): Boolean {
        return try {
            val method = info.javaClass.getMethod("isSoftwareOnly")
            method.invoke(info) as Boolean
        } catch (_: Exception) {
            val name = info.name.lowercase()
            name.startsWith("omx.google.") ||
                name.startsWith("c2.android.") ||
                name.contains("ffmpeg") ||
                name.contains("software")
        }
    }
}

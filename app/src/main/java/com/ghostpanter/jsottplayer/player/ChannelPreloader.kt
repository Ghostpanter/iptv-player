package com.ghostpanter.jsottplayer.player

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.ghostpanter.jsottplayer.data.Channel
import com.ghostpanter.jsottplayer.data.DecoderMode
import com.google.android.exoplayer2.C
import com.google.android.exoplayer2.DefaultLoadControl
import com.google.android.exoplayer2.DefaultRenderersFactory
import com.google.android.exoplayer2.ExoPlayer
import com.google.android.exoplayer2.PlaybackException
import com.google.android.exoplayer2.Player
import com.google.android.exoplayer2.source.DefaultMediaSourceFactory
import com.google.android.exoplayer2.upstream.DefaultDataSource
import com.google.android.exoplayer2.upstream.DefaultHttpDataSource
import com.google.android.exoplayer2.video.PlaceholderSurface

/**
 * Silently preloads the previous and next channels in the current zap list so
 * channel-up/down can start sooner. Caps at two background players with a
 * small forward buffer; skips when memory looks tight or the stream is 4K on
 * a low-end device. (Unchanged from the f3e30403 build except that it uses
 * pre-resolved URLs and records why it skipped, for the debug HUD.)
 */
class ChannelPreloader(private val appContext: Context) {
    private val handler = Handler(Looper.getMainLooper())
    private var mode: DecoderMode = DecoderMode.AUTO
    private var timeoutMs: Int = 15_000
    private var dummySurface: PlaceholderSurface? = null
    private val slots = arrayOfNulls<Slot>(2)
    private var generation = 0
    private var enabled = true

    /** Debug aid: last reason a preload was not started / not usable. */
    @Volatile
    var lastReason: String = "idle"
        private set

    private data class Slot(
        var key: String,
        var url: String,
        var player: ExoPlayer,
        var ready: Boolean = false
    )

    fun configure(mode: DecoderMode, timeoutMs: Int) {
        this.mode = mode
        this.timeoutMs = timeoutMs
    }

    fun setEnabled(value: Boolean) {
        enabled = value
        if (!value) clear()
    }

    /** Call after the current channel reaches STATE_READY / isPlaying. */
    fun schedule(prev: Channel?, next: Channel?) {
        if (!enabled) {
            lastReason = "disabled"
            clear()
            return
        }
        if (!memoryOk()) {
            lastReason = "skip:low-memory"
            clear()
            return
        }
        val gen = ++generation
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({
            if (gen != generation) return@postDelayed
            retarget(listOfNotNull(prev, next).distinctBy { it.key })
        }, SETTLE_MS)
    }

    fun cancelPending() {
        generation++
        handler.removeCallbacksAndMessages(null)
    }

    /**
     * If [key] is already buffered in a preload slot, detach that player for
     * reuse as the main player. Returns null when not ready.
     */
    fun takeReady(key: String): ExoPlayer? {
        for (i in slots.indices) {
            val s = slots[i] ?: continue
            if (s.key == key) {
                if (!s.ready) {
                    lastReason = "miss:not-ready-yet"
                    return null
                }
                slots[i] = null
                try {
                    s.player.setVideoSurface(null)
                } catch (_: Exception) {
                }
                s.player.volume = 1f
                lastReason = "hit"
                return s.player
            }
        }
        if (lastReason == "hit" || lastReason == "idle") lastReason = "miss:not-preloaded"
        return null
    }

    fun clear() {
        generation++
        handler.removeCallbacksAndMessages(null)
        for (i in slots.indices) {
            releaseSlot(i)
        }
        releaseSurface()
    }

    fun release() {
        clear()
    }

    private fun retarget(wanted: List<Channel>) {
        // Drop slots that are no longer needed.
        for (i in slots.indices) {
            val s = slots[i] ?: continue
            if (wanted.none { it.key == s.key }) {
                releaseSlot(i)
            }
        }
        for (ch in wanted) {
            if (PlayerEngine.isLikely4k(ch.name, ch.group, ch.playUrl) &&
                PlayerEngine.shouldAvoid4kByDefault()
            ) {
                lastReason = "skip:4k-low-end"
                continue
            }
            if (slots.any { it?.key == ch.key }) continue
            val free = slots.indexOfFirst { it == null }
            if (free < 0) break
            if (!memoryOk()) {
                lastReason = "skip:low-memory"
                break
            }
            startSlot(free, ch)
        }
    }

    private fun startSlot(index: Int, channel: Channel) {
        releaseSlot(index)
        val p = try {
            createPreloadPlayer()
        } catch (e: Exception) {
            Log.w(TAG, "preload create failed", e)
            lastReason = "skip:create-failed"
            return
        }
        val surface = ensureSurface()
        if (surface != null) {
            try {
                p.setVideoSurface(surface)
            } catch (_: Exception) {
            }
        }
        p.volume = 0f
        p.playWhenReady = true
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                val s = slots[index] ?: return
                if (s.player !== p) return
                if (playbackState == Player.STATE_READY) {
                    s.ready = true
                    // Hold near live edge without growing a huge buffer.
                    try {
                        if (p.isCurrentMediaItemLive) {
                            p.seekToDefaultPosition()
                        }
                    } catch (_: Exception) {
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                // Silent: drop the failed slot; zap will open normally.
                lastReason = "skip:preload-error"
                if (slots[index]?.player === p) releaseSlot(index)
            }
        })
        try {
            val url = StreamUrlCache.peek(channel.playUrl)
            p.setMediaItem(PlayerEngine.mediaItem(url))
            p.prepare()
            slots[index] = Slot(channel.key, url, p, ready = false)
            lastReason = "preloading"
        } catch (e: Exception) {
            Log.w(TAG, "preload prepare failed", e)
            lastReason = "skip:prepare-failed"
            try {
                p.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun createPreloadPlayer(): ExoPlayer {
        val renderers = DefaultRenderersFactory(appContext)
            .setEnableDecoderFallback(true)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(PlayerEngine.USER_AGENT)
            .setConnectTimeoutMs(timeoutMs)
            .setReadTimeoutMs(timeoutMs)
            .setAllowCrossProtocolRedirects(true)
        val dataSource = DefaultDataSource.Factory(appContext, http)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                PRELOAD_MIN_MS,
                PRELOAD_MAX_MS,
                PRELOAD_PLAYBACK_MS,
                PRELOAD_REBUFFER_MS
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .setBackBuffer(0, false)
            .setTargetBufferBytes(PRELOAD_TARGET_BYTES)
            .build()
        return ExoPlayer.Builder(appContext, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSource))
            .setLoadControl(loadControl)
            .build()
            .also {
                // Prefer a lower bitrate track when the playlist offers choices.
                try {
                    it.trackSelectionParameters = it.trackSelectionParameters
                        .buildUpon()
                        .setMaxVideoBitrate(PRELOAD_MAX_BITRATE)
                        .setForceHighestSupportedBitrate(false)
                        .build()
                } catch (_: Exception) {
                }
                it.setWakeMode(C.WAKE_MODE_NONE)
            }
    }

    private fun ensureSurface(): PlaceholderSurface? {
        val existing = dummySurface
        if (existing != null) return existing
        return try {
            PlaceholderSurface.newInstanceV17(appContext, false).also { dummySurface = it }
        } catch (e: Exception) {
            Log.w(TAG, "PlaceholderSurface unavailable", e)
            null
        }
    }

    private fun releaseSurface() {
        try {
            dummySurface?.release()
        } catch (_: Exception) {
        }
        dummySurface = null
    }

    private fun releaseSlot(index: Int) {
        val s = slots[index] ?: return
        slots[index] = null
        try {
            s.player.setVideoSurface(null)
        } catch (_: Exception) {
        }
        try {
            s.player.release()
        } catch (_: Exception) {
        }
    }

    private fun memoryOk(): Boolean {
        val rt = Runtime.getRuntime()
        val max = rt.maxMemory()
        val used = rt.totalMemory() - rt.freeMemory()
        val free = max - used
        // Need headroom for two small players + main.
        if (max < LOW_HEAP_MAX) return false
        if (free < MIN_FREE_BYTES) return false
        return enabled
    }

    companion object {
        private const val TAG = "ChannelPreloader"
        private const val SETTLE_MS = 700L
        private const val PRELOAD_MIN_MS = 2_000
        private const val PRELOAD_MAX_MS = 8_000
        private const val PRELOAD_PLAYBACK_MS = 1_000
        private const val PRELOAD_REBUFFER_MS = 2_000
        private const val PRELOAD_TARGET_BYTES = 2 * 1024 * 1024
        private const val PRELOAD_MAX_BITRATE = 2_500_000
        private const val LOW_HEAP_MAX = 96L * 1024L * 1024L
        private const val MIN_FREE_BYTES = 48L * 1024L * 1024L
    }
}
